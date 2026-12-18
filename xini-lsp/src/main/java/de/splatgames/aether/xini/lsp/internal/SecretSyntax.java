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

package de.splatgames.aether.xini.lsp.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.entry.KeyPathView;
import de.splatgames.aether.xini.syntax.view.entry.ModifierView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import de.splatgames.aether.xini.syntax.view.entry.TypeAnnotationView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Finds the text of secret values by the syntax tree alone, including entries that recovery left malformed.
 *
 * <p>The model reports the value positions it understood. A malformed secret entry, such as a line with no delimiter
 * after the {@code secret} modifier, is not understood by it, and the parser may take the value text for a key. This
 * walk covers those entries too: in an entry that is secret, by its own modifier or by the section it sits in, the
 * value is everything after the delimiter; when there is no delimiter it is everything after the key name, which for
 * an entry with an unrecognized modifier is the text after that modifier and for an entry with a type annotation the
 * text after the annotation's colon. The ranges lie within
 * one line unless the value spans several.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class SecretSyntax {

    /**
     * Number of syntax nodes between cancellation polls.
     */
    private static final int POLL_INTERVAL = 256;

    /**
     * Prevents construction of the static helper.
     *
     * @throws AssertionError always
     */
    private SecretSyntax() {
        throw new AssertionError("no instances");
    }

    /**
     * Lists the ranges of secret value text in a parsed file.
     *
     * @param root parsed file root
     * @param cancellation active cancellation
     * @return the non-empty ranges, in document order, possibly adjacent
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static List<TextRange> valueRanges(@NotNull final SyntaxNode root,
                                              @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<TextRange> found = new ArrayList<>();
        final ArrayDeque<SyntaxNode> pending = new ArrayDeque<>();
        final ArrayDeque<Boolean> secretSection = new ArrayDeque<>();
        pending.push(root);
        secretSection.push(Boolean.FALSE);
        int nodeCount = 0;
        while (!pending.isEmpty()) {
            if (nodeCount++ % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final SyntaxNode node = pending.pop();
            boolean secret = secretSection.pop();
            final XiniKind kind = XiniKind.of(node.kind());
            if (kind == XiniKind.SECTION && hasSecret(new SectionView(node).modifiers())) {
                secret = true;
            } else if (kind == XiniKind.ENTRY) {
                final TextRange range = valueRange(new EntryView(node), secret);
                if (range != null) {
                    found.add(range);
                }
            }
            for (int index = node.elementCount() - 1; index >= 0; index--) {
                final SyntaxElement element = node.element(index);
                if (element instanceof SyntaxNode child) {
                    pending.push(child);
                    secretSection.push(secret);
                }
            }
        }
        found.sort((left, right) -> Integer.compare(left.start(), right.start()));
        return found;
    }

    /**
     * Reports whether a range overlaps one of the value ranges.
     *
     * @param ranges ranges from {@link #valueRanges(SyntaxNode, Cancellation)}, disjoint and in document order
     * @param start inclusive start offset
     * @param end exclusive end offset
     * @return whether the range shares a position with a value range
     * @throws NullPointerException if {@code ranges} is {@code null}
     */
    public static boolean overlaps(@NotNull final List<TextRange> ranges, final int start, final int end) {
        Objects.requireNonNull(ranges, "ranges");
        int low = 0;
        int high = ranges.size() - 1;
        int candidate = -1;
        while (low <= high) {
            final int middle = (low + high) >>> 1;
            if (ranges.get(middle).start() < end) {
                candidate = middle;
                low = middle + 1;
            } else {
                high = middle - 1;
            }
        }
        return candidate >= 0 && ranges.get(candidate).end() > start;
    }

    /**
     * Finds the value range of one entry.
     *
     * @param entry parsed entry
     * @param inSecretSection whether the entry's section is secret
     * @return the range of the value text, or {@code null} when the entry is not secret or has none
     */
    @Nullable
    private static TextRange valueRange(@NotNull final EntryView entry, final boolean inSecretSection) {
        final boolean secret = inSecretSection || hasSecret(entry.modifiers());
        if (!secret) {
            return null;
        }
        final int end = entry.syntax().range().end();
        final SyntaxToken delimiter = entry.delimiter();
        final int start;
        if (delimiter != null) {
            start = delimiter.range().end();
        } else {
            int after = -1;
            for (final ModifierView modifier : entry.modifiers()) {
                if (!modifier.isWellFormed()) {
                    after = modifier.syntax().range().end();
                    break;
                }
            }
            final TypeAnnotationView annotation = entry.type();
            if (after >= 0) {
                start = after;
            } else if (annotation != null) {
                start = afterColon(annotation);
            } else {
                start = inSecretSection ? afterFirstWord(entry) : -1;
            }
        }
        return start < 0 || start >= end ? null : TextRange.of(start, end);
    }

    /**
     * Finds where the text after the colon of a type annotation begins.
     *
     * <p>An entry with an annotation and no delimiter, such as {@code secret p: string text}, may hold its value
     * in the annotation, so the annotation's text counts as the value.
     *
     * @param annotation the annotation of a delimiter-free entry
     * @return the offset after the annotation's colon, or its start when it has no colon
     */
    private static int afterColon(@NotNull final TypeAnnotationView annotation) {
        final SyntaxToken colon = annotation.syntax().firstToken();
        return colon != null && colon.kind().equals(XiniKind.COLON.kind()) ? colon.range().end()
                : annotation.syntax().range().start();
    }

    /**
     * Finds where the text after the first word of a delimiter-free key lies.
     *
     * @param entry parsed entry
     * @return the offset where the text after the first word of the key begins, or {@code -1} when there is none
     */
    private static int afterFirstWord(@NotNull final EntryView entry) {
        final KeyPathView path = entry.keyPath();
        final SyntaxToken first = path == null ? entry.syntax().firstToken() : path.syntax().firstToken();
        if (first == null) {
            return -1;
        }
        final String text = first.text();
        for (int index = 0; index < text.length(); index++) {
            if (Character.isWhitespace(text.charAt(index))) {
                return first.range().start() + index;
            }
        }
        return first.range().end();
    }

    /**
     * Reports whether a modifier list holds the {@code secret} modifier.
     *
     * @param modifiers the modifiers of an entry or section
     * @return whether one of them is {@code secret}
     */
    private static boolean hasSecret(@NotNull final List<ModifierView> modifiers) {
        for (final ModifierView modifier : modifiers) {
            if (modifier.keyword() == XiniKind.SECRET) {
                return true;
            }
        }
        return false;
    }
}
