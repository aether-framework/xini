/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.xini.script.internal.item;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.lex.literal.EscapeSyntax;
import de.splatgames.aether.nodes.lex.literal.Escapes;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.LineColumn;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.library.LibraryModules;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.load.IncludePathCheck;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.script.audit.AuditedInclude;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.condition.ConditionalBranchView;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.HeaderView;
import de.splatgames.aether.xini.syntax.view.directive.IncludeDirectiveView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Finds the include directives that the loader refused before it made a request of them.
 *
 * <p>The loader reads the path of an {@code #include} directive and checks its spelling against the path rules. A
 * directive whose path breaks them is reported as an error and never becomes a request, so the load keeps no edge for
 * it. The audit must still list it, so the directives are read again here, the direct ones of the header and
 * the ones in the taken branches of conditional groups, and a failed row is returned for every one whose path the rules
 * refuse. A directive with a malformed escape or with trailing arguments is reported under other codes and is not a
 * refused path; it gets no row here.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class RefusedIncludes {

    /**
     * Number of elements between cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * The escapes of a quoted path, the same as those of every quoted text of the language.
     */
    @NotNull
    private static final EscapeSyntax ESCAPES = EscapeSyntax.none()
            .withSimple('b', '\b')
            .withSimple('t', '\t')
            .withSimple('n', '\n')
            .withSimple('f', '\f')
            .withSimple('r', '\r')
            .withSimple('s', ' ')
            .withSimple('0', '\0')
            .withSimple('"', '"')
            .withSimple('\'', '\'')
            .withSimple('\\', '\\')
            .withUnicode4()
            .withUnicodeBraced();

    /**
     * Prevents construction of the utility class.
     */
    private RefusedIncludes() {
        throw new AssertionError("no instances");
    }

    /**
     * Lists the refused include directives of one document.
     *
     * @param document the document
     * @param active the activity of the conditional groups of the document
     * @param cancellation cooperative cancellation token
     * @return one failed row per refused directive, in source order
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static List<AuditedInclude> of(@NotNull final XiniDocument document, @NotNull final ActiveItems active,
                                   @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(active, "active");
        Objects.requireNonNull(cancellation, "cancellation");
        final XiniFileImage image = document.image();
        final FileView file = document.view();
        if (image == null || file == null || document.level() == XiniLevel.INI) {
            return List.of();
        }
        final List<AuditedInclude> rows = new ArrayList<>();
        final HeaderView header = file.header();
        if (header == null) {
            return List.of();
        }
        final long[] visited = {0L};
        if (scan(document, header.syntax(), true, active, rows, cancellation, visited)) {
            final SectionView root = file.rootSection();
            if (root != null) {
                scan(document, root.syntax(), false, active, rows, cancellation, visited);
            }
        }
        rows.sort(java.util.Comparator.comparingInt(AuditedInclude::offset));
        return rows;
    }

    /**
     * Walks a container and the conditional groups below it.
     *
     * @param document the document
     * @param start the header or the root section
     * @param header whether the container is the header, whose direct directives count and whose first error ends the
     *     walk
     * @param active the activity of the groups
     * @param rows the destination
     * @param cancellation cooperative cancellation token
     * @param visited shared counter of visited elements
     * @return {@code false} when a direct error of the header ended the walk
     */
    private static boolean scan(@NotNull final XiniDocument document, @NotNull final SyntaxNode start,
                                final boolean header, @NotNull final ActiveItems active,
                                @NotNull final List<AuditedInclude> rows, @NotNull final Cancellation cancellation,
                                @NotNull final long[] visited) {
        final ArrayDeque<SyntaxNode> stack = new ArrayDeque<>();
        final ArrayDeque<Boolean> grouped = new ArrayDeque<>();
        stack.push(start);
        grouped.push(false);
        while (!stack.isEmpty()) {
            final SyntaxNode node = stack.pop();
            final boolean inside = grouped.pop();
            final List<SyntaxNode> later = new ArrayList<>();
            for (int index = 0; index < node.elementCount(); index++) {
                if ((visited[0]++ & (POLL_INTERVAL - 1)) == 0) {
                    cancellation.checkCancelled();
                }
                final SyntaxElement element = node.element(index);
                if (!(element instanceof final SyntaxNode child)) {
                    continue;
                }
                final XiniKind kind = XiniKind.of(child.kind());
                if (kind == XiniKind.ERROR && header && node == start) {
                    return false;
                }
                if (kind == XiniKind.INCLUDE_DIRECTIVE) {
                    refused(document, new IncludeDirectiveView(child), inside, active, rows);
                } else if (kind == XiniKind.CONDITIONAL_GROUP || ConditionalBranchView.TYPE.accepts(child.kind())) {
                    later.add(child);
                }
            }
            for (int index = later.size() - 1; index >= 0; index--) {
                stack.push(later.get(index));
                grouped.push(true);
            }
        }
        return true;
    }

    /**
     * Adds the row of a directive when its path is refused.
     *
     * @param document the document
     * @param directive the directive
     * @param inside whether the directive is in a conditional group
     * @param active the activity of the groups
     * @param rows the destination
     */
    private static void refused(@NotNull final XiniDocument document, @NotNull final IncludeDirectiveView directive,
                                final boolean inside, @NotNull final ActiveItems active,
                                @NotNull final List<AuditedInclude> rows) {
        final SyntaxToken keyword = directive.keyword();
        final SyntaxToken path = directive.path();
        if (path == null || !directive.trailing().isEmpty()
                || inside && (keyword == null || !active.isActive(keyword.range().start()))) {
            return;
        }
        final String written = decode(path);
        if (written != null && LibraryModules.isAvailable(document.detection())
                && written.startsWith(LibraryModules.SCHEME + ':')
                && isLibraryModule(written.substring(LibraryModules.SCHEME.length() + 1))) {
            return;
        }
        final boolean reserved = written != null && isReserved(written);
        if (written == null
                || !reserved && !(XiniResolvers.checkIncludePath(written) instanceof IncludePathCheck.Rejected)) {
            return;
        }
        final int offset = directive.syntax().range().start();
        final LineColumn position = document.unit().text().lines().lineColumn(offset, ColumnUnit.CODE_POINT);
        final XiniFileImage image = Objects.requireNonNull(document.image(), "image");
        rows.add(new AuditedInclude(image.resource(), offset, position.line() + 1, position.column() + 1, written,
                written, directive.isOptional(), AuditedInclude.Outcome.FAILED, null,
                reserved ? IncludeEdgeInfo.Failure.RESERVED_SCHEME : IncludeEdgeInfo.Failure.INVALID_REQUEST));
    }

    /**
     * Reports whether a module id names a module of the standard library that a file at version 1.1 includes, or one
     * that is always loaded and whose include is only a warning.
     *
     * @param id the text after {@code xini:}
     * @return {@code true} for a module the include reader accepts
     */
    private static boolean isLibraryModule(@NotNull final String id) {
        return LibraryModules.isIncludable(id) || LibraryModules.isAlwaysLoaded(id);
    }

    /**
     * Decodes the text of a path token.
     *
     * @param path the quoted token
     * @return the path as written, or {@code null} for a malformed escape
     */
    @Nullable
    private static String decode(@NotNull final SyntaxToken path) {
        final String text = path.text();
        if (text.length() < 2) {
            return null;
        }
        if (path.kind().equals(XiniKind.RAW_STRING.kind())) {
            return text.substring(1, text.length() - 1);
        }
        final boolean[] malformed = {false};
        final String decoded = Escapes.decode(text, 1, text.length() - 1, ESCAPES,
                (problemStart, problemEnd, problem) -> malformed[0] = true);
        return malformed[0] ? null : decoded;
    }

    /**
     * Reports whether an include target starts with the reserved prefix {@code xini:}, matched in ASCII and without
     * regard to case. The same rule is applied by the include reader of the model module, whose helper
     * {@code IncludeRouting.isReservedScheme} is internal to that module and so repeated here; keep the two in step.
     *
     * @param written the decoded include text
     * @return {@code true} when the text starts with the reserved prefix
     */
    private static boolean isReserved(@NotNull final String written) {
        if (written.length() < 5 || written.charAt(4) != ':') {
            return false;
        }
        final String scheme = "xini";
        for (int index = 0; index < scheme.length(); index++) {
            final char c = written.charAt(index);
            final char lower = c >= 'A' && c <= 'Z' ? (char) (c + ('a' - 'A')) : c;
            if (lower != scheme.charAt(index)) {
                return false;
            }
        }
        return true;
    }
}
