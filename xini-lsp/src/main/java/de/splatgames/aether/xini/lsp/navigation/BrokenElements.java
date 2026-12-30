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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.TokenAtOffset;
import de.splatgames.aether.xini.lsp.analysis.XiniEditorLoad;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.syntax.diagnostic.MissingPieces;
import de.splatgames.aether.xini.syntax.diagnostic.XiniPreprocessSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniTypeSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniValueSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The elements of one document that hold a syntax error, so that a feature can leave their recovered names out.
 *
 * <p>An element is the smallest entry, section header, directive, unit declaration or script item around the error. Two
 * errors reach further, because they leave open which section a key belongs to: a malformed section header covers its
 * whole section, and an entry in an undetermined section covers what follows it up to the next header. Inside a script
 * block an error at the first token of an item covers the item in front of it too, since that one may lack its end.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class BrokenElements {

    /**
     * The kinds of the nodes whose children are elements of their own.
     */
    @NotNull
    private static final Set<XiniKind> CONTAINERS = EnumSet.of(XiniKind.FILE, XiniKind.HEADER, XiniKind.ROOT_SECTION,
            XiniKind.SECTION, XiniKind.CONDITIONAL_GROUP, XiniKind.IF_BRANCH, XiniKind.ELIF_BRANCH,
            XiniKind.ELSE_BRANCH, XiniKind.SCRIPT_BLOCK, XiniKind.IMPL_DECL);

    /**
     * The ranges of the elements in the document's unit.
     */
    @NotNull
    private final List<TextRange> ranges;

    /**
     * Creates the result.
     *
     * @param ranges the ranges of the elements
     */
    private BrokenElements(@NotNull final List<TextRange> ranges) {
        this.ranges = ranges;
    }

    /**
     * Finds the broken elements of the requesting document.
     *
     * <p>The document keeps its own syntax errors. Those of its scripts come from a second parse, which reports them
     * through its query together with everything the query depends on, so only syntax codes in the document's own unit
     * count there.
     *
     * @param load the load of the provider call
     * @param document the parsed requesting document
     * @return the broken elements, none for a document without a syntax error
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static BrokenElements of(@NotNull final NavigationLoad load, @NotNull final XiniDocument document) {
        return of(load, load.document(), document);
    }

    /**
     * Finds the broken elements of any file of a load.
     *
     * @param load the load that read the file
     * @param resource the file
     * @param document the parsed file
     * @return the broken elements, none for a file without a syntax error
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @NotNull
    static BrokenElements of(@NotNull final NavigationLoad load, @NotNull final ResourceId resource,
                             @NotNull final XiniDocument document) {
        Objects.requireNonNull(load, "load");
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(document, "document");
        final XiniEditorLoad model = load.load();
        final FileKey file = new FileKey(model.key(), resource);
        final List<Diagnostic> errors = syntaxErrors(model, resource, document);
        if (errors.isEmpty()) {
            return new BrokenElements(List.of());
        }
        final SyntaxTree scripts = model.evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX, file).tree();
        final SyntaxNode root = (scripts == null ? document.syntax() : scripts).root();
        final List<TextRange> found = new ArrayList<>();
        for (final Diagnostic error : errors) {
            load.cancellation().checkCancelled();
            final Span span = error.anchorSpan();
            if (span != null && span.unit().equals(document.unit().id())) {
                add(root, span, error.code() == XiniPreprocessSyntaxCodes.UNDETERMINED_SECTION, found);
            }
        }
        return new BrokenElements(List.copyOf(found));
    }

    /**
     * Collects the syntax errors of one file: those of the document and those of the scripts in it.
     *
     * @param load the load that read the file
     * @param file the file
     * @param document the parsed file
     * @return the errors of the document, then those of its scripts
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @NotNull
    static List<Diagnostic> syntaxErrors(@NotNull final XiniEditorLoad load, @NotNull final ResourceId file,
                                         @NotNull final XiniDocument document) {
        Objects.requireNonNull(load, "load");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(document, "document");
        final List<Diagnostic> errors = new ArrayList<>(document.diagnostics().errors());
        for (final Diagnostic diagnostic : load.evaluator().accumulated(XiniScriptQueries.SCRIPT_SYNTAX,
                new FileKey(load.key(), file), Accumulator.DIAGNOSTICS)) {
            load.cancellation().checkCancelled();
            final Span span = diagnostic.anchorSpan();
            if (diagnostic.severity() == Severity.ERROR && isScriptSyntax(diagnostic.code()) && span != null
                    && span.unit().equals(document.unit().id())) {
                errors.add(diagnostic);
            }
        }
        return errors.stream().map(MissingPieces::atLineEnd).toList();
    }

    /**
     * Reports whether no element is broken.
     *
     * @return whether the file has no syntax error
     * @since 0.2.0
     */
    boolean isEmpty() {
        return this.ranges.isEmpty();
    }

    /**
     * Reports whether a place lies in a broken element.
     *
     * @param span a span of the document's unit
     * @return whether the span touches a character of a broken element
     */
    boolean covers(@NotNull final Span span) {
        for (final TextRange range : this.ranges) {
            if (span.start() < range.end() && range.start() < span.end()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Adds the range that one error makes uncertain.
     *
     * @param root the root of the document's syntax
     * @param span the place of the error
     * @param undetermined whether the section of the place is undetermined
     * @param found the ranges so far
     */
    private static void add(@NotNull final SyntaxNode root, @NotNull final Span span, final boolean undetermined,
                            @NotNull final List<TextRange> found) {
        final SyntaxNode element = elementAt(root, span);
        if (element == null) {
            found.add(root.fullRange());
            return;
        }
        final SyntaxNode parent = element.parent();
        if (parent == null) {
            found.add(element.fullRange());
            return;
        }
        if (element.kind().equals(XiniKind.SECTION_HEADER.kind())) {
            found.add(parent.fullRange());
            return;
        }
        int start = element.range().start();
        int end = element.range().end();
        final XiniKind container = XiniKind.of(parent.kind());
        if (undetermined) {
            end = undeterminedEnd(parent, start);
        } else if ((container == XiniKind.SCRIPT_BODY || container == XiniKind.IMPL_DECL) && span.start() <= start) {
            final SyntaxNode previous = element.previousSibling();
            start = previous == null ? start : previous.range().start();
        }
        found.add(TextRange.of(start, end));
    }

    /**
     * Finds the element around an error: the one of the token at its start, or of the last token before it when
     * something is missing there.
     *
     * @param root the root of the document's syntax
     * @param span the place of the error
     * @return the element, or {@code null} when no token is near the place
     */
    @Nullable
    private static SyntaxNode elementAt(@NotNull final SyntaxNode root, @NotNull final Span span) {
        final TextRange bounds = root.fullRange();
        if (span.start() < bounds.start() || span.start() > bounds.end()) {
            return null;
        }
        final TokenAtOffset touching = root.tokenAtOffset(span.start());
        SyntaxToken token = span.isEmpty() && touching.left() != null ? touching.left() : touching.right();
        if (token != null && token.range().start() > span.start()) {
            // the place lies in the blank text in front of the token
            token = token.previousToken() == null ? token : token.previousToken();
        }
        while (token != null && token.range().isEmpty() && token.previousToken() != null) {
            token = token.previousToken();
        }
        SyntaxNode node = token == null ? null : token.parent();
        while (node != null && node.parent() != null && !isContainer(node.parent())) {
            node = node.parent();
        }
        return node;
    }

    /**
     * Reports whether the children of a node are elements of their own. The body of a script block is one; the body of
     * a computed value belongs to its entry.
     *
     * @param node a node
     * @return whether the node is a container
     */
    private static boolean isContainer(@NotNull final SyntaxNode node) {
        final SyntaxNode parent = node.parent();
        return CONTAINERS.contains(XiniKind.of(node.kind())) || node.kind().equals(XiniKind.SCRIPT_BODY.kind())
                && parent != null && parent.kind().equals(XiniKind.SCRIPT_BLOCK.kind());
    }

    /**
     * Finds where the next section starts behind an entry.
     *
     * @param parent the node that holds the entry
     * @param start the start offset of the entry
     * @return the offset where the next section of the same node starts, or the end of the node
     */
    private static int undeterminedEnd(@NotNull final SyntaxNode parent, final int start) {
        for (final SyntaxNode child : parent.children(XiniKind.SECTION.kind())) {
            if (child.range().start() > start) {
                return child.range().start();
            }
        }
        return parent.fullRange().end();
    }

    /**
     * Reports whether a code belongs to the syntax of scripts, of the values and of the types in them.
     *
     * @param code a diagnostic code, or {@code null}
     * @return whether the code is a syntax code
     */
    private static boolean isScriptSyntax(@Nullable final DiagnosticCode code) {
        return code instanceof XiniScriptSyntaxCodes || code instanceof XiniValueSyntaxCodes
                || code instanceof XiniTypeSyntaxCodes;
    }
}
