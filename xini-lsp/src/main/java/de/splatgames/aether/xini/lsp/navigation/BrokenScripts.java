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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Takes the scripts with errors out of a text for as long as it is formatted, so that they alone keep their layout.
 *
 * <p>The formatter leaves the whole section around an error as it is. In a file that does not allow scripts, a value
 * such as {@code ${HOME:-/tmp}} is no script at all and must not keep the scripts beside it from their layout. Each
 * script with an error is replaced by a correct declaration or value of the same length, which keeps every offset, and
 * comes back afterwards. Instances are immutable.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class BrokenScripts {

    /**
     * The text as it is read without the structure of its scripts.
     */
    @NotNull
    private final XiniParse plain;

    /**
     * The text with the replacements.
     */
    @NotNull
    private final XiniParse replaced;

    /**
     * The scripts with errors in the order of the text.
     */
    @NotNull
    private final List<Part> parts;

    /**
     * Creates the replaced form of a text.
     *
     * @param plain the text as it is read without the structure of its scripts
     * @param replaced the text with the replacements
     * @param parts the scripts with errors in the order of the text
     */
    private BrokenScripts(@NotNull final XiniParse plain, @NotNull final XiniParse replaced,
                          @NotNull final List<Part> parts) {
        this.plain = plain;
        this.replaced = replaced;
        this.parts = List.copyOf(parts);
    }

    /**
     * Replaces the scripts with errors in a text.
     *
     * @param plain the text as it is read without the structure of its scripts
     * @param scripts the same text with that structure
     * @param cancellation token that ends the work
     * @return the replaced form, or {@code null} when no replacement takes every script error out of the text
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    static BrokenScripts of(@NotNull final XiniParse plain, @NotNull final XiniParse scripts,
                            @NotNull final Cancellation cancellation) {
        final Set<Integer> known = Set.copyOf(XiniFormatting.errors(plain));
        final TreeSet<Integer> errors = new TreeSet<>(XiniFormatting.errors(scripts));
        errors.removeAll(known);
        final String text = plain.tree().text();
        final StringBuilder changed = new StringBuilder(text);
        final List<Part> parts = new ArrayList<>();
        final Deque<SyntaxNode> open = new ArrayDeque<>();
        open.push(plain.tree().root());
        while (!open.isEmpty()) {
            cancellation.checkCancelled();
            final SyntaxNode node = open.pop();
            final XiniKind kind = XiniKind.of(node.kind());
            final boolean value = kind == XiniKind.COMPUTED_VALUE;
            if (!value && kind != XiniKind.SCRIPT_BLOCK && kind != XiniKind.FN_ITEM && kind != XiniKind.CHECK_ITEM) {
                node.children().reversed().forEach(open::push);
                continue;
            }
            final TextRange range = node.range();
            final Integer error = errors.ceiling(range.start());
            if (error != null && error <= range.end()) {
                final String replacement = replacement(text, range.end() - range.start(), value);
                if (replacement == null) {
                    return null;
                }
                changed.replace(range.start(), range.end(), replacement);
                parts.add(new Part(range, error, !value, replacement));
            }
        }
        if (parts.isEmpty()) {
            return null;
        }
        final XiniParse replaced = scripts.language().parse(
                SourceUnit.standalone(SourceText.of(plain.unit().name(), changed.toString())), cancellation);
        return known.containsAll(XiniFormatting.errors(replaced)) ? new BrokenScripts(plain, replaced, parts) : null;
    }

    /**
     * Returns the text to format.
     *
     * @return the text with the replacements, whose offsets are those of the text itself
     */
    @NotNull
    XiniParse replaced() {
        return this.replaced;
    }

    /**
     * Puts the scripts back.
     *
     * @param formatted the formatted form of {@link #replaced()}
     * @param cancellation token that ends the work
     * @return the formatted text, or {@code null} when it would differ from the text in more than its layout
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    String restore(@NotNull final String formatted, @NotNull final Cancellation cancellation) {
        final String text = this.plain.tree().text();
        final StringBuilder restored = new StringBuilder();
        int done = 0;
        for (final Part part : this.parts) {
            cancellation.checkCancelled();
            final int at = formatted.indexOf(part.replacement(), done);
            if (at < 0) {
                return null;
            }
            restored.append(formatted, done, at).append(text, part.range().start(), part.range().end());
            done = at + part.replacement().length();
        }
        final String result = restored.append(formatted, done, formatted.length()).toString();
        final XiniParse after = this.plain.language().parse(
                SourceUnit.standalone(SourceText.of(this.plain.unit().name(), result)), cancellation);
        return SelectionCheck.sameContent(this.plain, after, cancellation) ? result : null;
    }

    /**
     * Finds the error of the first script that keeps its layout.
     *
     * <p>A value does not count: its line is formatted, and without permission for scripts it is an ordinary text.
     *
     * @param removed number of blanks that the text of the editor has in front of this one
     * @param selected the selected lines, or {@code null} for the whole text
     * @return its offset in the text of the editor, or -1 when no selected script has an error
     */
    int error(final int removed, @Nullable final List<TextRange> selected) {
        return this.parts.stream()
                .filter(part -> part.item() && (selected == null || SelectedLines.touches(
                        part.range().start() + removed, part.range().end() + removed, selected)))
                .mapToInt(part -> part.error() + removed).findFirst().orElse(-1);
    }

    /**
     * Returns a correct text that takes the place of a script.
     *
     * @param text the whole text, which must not hold the replacement already
     * @param length length of the script
     * @param value whether it is a value and not a declaration
     * @return the replacement, or {@code null} when the script is too short for one
     */
    @Nullable
    private static String replacement(@NotNull final String text, final int length, final boolean value) {
        for (char letter = 'z'; letter >= 'a'; letter--) {
            final String head = value ? "\"" : "check " + letter + " = \"";
            final int filler = length - head.length() - 1;
            if (filler < 1) {
                return null;
            }
            final String replacement = head + String.valueOf(letter).repeat(filler) + '"';
            if (!text.contains(replacement)) {
                return replacement;
            }
        }
        return null;
    }

    /**
     * A script with an error.
     *
     * @param range its place in the text
     * @param error offset of its first error
     * @param item whether it is a declaration and not a value
     * @param replacement what stands in its place while the text is formatted
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Part(@NotNull TextRange range, int error, boolean item, @NotNull String replacement) {
    }
}
