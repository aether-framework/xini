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

package de.splatgames.aether.xini.model.internal.entry;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.internal.condition.SymbolReferences;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.entry.ModifierView;
import de.splatgames.aether.xini.syntax.view.value.ComputedValueView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.List;
import java.util.Objects;

/**
 * Counts active computed values, functions, checks, and script blocks through conditional branches.
 *
 * <p>The iterative item walk preserves source order without descending into values. Inactive forms are omitted because
 * they cannot run in any script mode. The syntax tree bounds the work, and cancellation is polled at least every 1,024
 * visited items. The helper is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScriptForms {

    /**
     * Words that name the kind of an item, behind its modifiers.
     */
    @NotNull private static final KindSet ITEM_KEYWORDS = XiniKind.KINDS.setOf(XiniKind.KW_FN, XiniKind.KW_CHECK,
            XiniKind.KW_SCRIPT);

    /**
     * Carries a total and the first form in source order.
     *
     * @param count number of direct script forms
     * @param first span of the opening token of the earliest form, or {@code null} when empty; the key of a computed
     *              value that has an unknown modifier
     * @param outside span that names the earliest form without touching its value: the key of a computed value, or the
     *                same as {@code first} for an item; {@code null} when empty
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Count(@Range(from = 0, to = Integer.MAX_VALUE) int count, @Nullable Span first,
                        @Nullable Span outside) {
        /**
         * Finds where a message may point.
         *
         * @param masked positions of the file that no message may show
         * @return {@link #first()}, or {@link #outside()} when the first form lies in a masked position
         * @throws NullPointerException if {@code masked} is {@code null} or the file has no form
         * @since 0.2.0
         */
        @NotNull
        public Span shown(@NotNull final List<Span> masked) {
            Objects.requireNonNull(masked, "masked");
            final Span open = Objects.requireNonNull(this.first, "first");
            for (final Span range : masked) {
                if (range.start() < open.end() && open.start() < range.end()) {
                    return Objects.requireNonNull(this.outside, "outside");
                }
            }
            return open;
        }
    }

    /**
     * Prevents instantiation of the static helper.
     */
    private ScriptForms() {
        throw new AssertionError("no instances");
    }

    /**
     * Counts active computed values, functions, checks and script blocks in one file.
     *
     * @param view typed file root
     * @param text complete source text containing the view
     * @param active evaluated active-item index
     * @param cancellation cooperative token
     * @return immutable count and the span of the opening token of the earliest form: the opening mark of a computed
     *         value or the keyword of an item
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static Count count(@NotNull final FileView view, @NotNull final String text,
                       @NotNull final ActiveItems active, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(active, "active");
        Objects.requireNonNull(cancellation, "cancellation");
        final Counter counter = new Counter(cancellation);
        for (final ItemWalk.Step step : ItemWalk.steps(view, active, cancellation)) {
            counter.inspect();
            if (step instanceof final ItemWalk.Entries entries && entries.active()) {
                for (final EntryView entry : entries.entries()) {
                    counter.inspect();
                    if (entry.value() instanceof final ComputedValueView computed
                            && SymbolReferences.classify(computed, text, active.symbols(), cancellation)
                            .reference() == null) {
                        final SyntaxToken open = computed.open();
                        final Span delimiter = Objects.requireNonNull(entry.delimiter(), "computed delimiter").span();
                        final Span key = entry.keyPath() == null ? delimiter : entry.keyPath().syntax().span();
                        // an unknown modifier can be a mistyped `secret`, so nothing behind the key is shown then
                        counter.add(open == null ? delimiter : hasUnknownModifier(entry) ? key : open.span(), key);
                    }
                }
            } else if (step instanceof final ItemWalk.ScriptItem item && item.active()) {
                final SyntaxToken keyword = item.node().token(ITEM_KEYWORDS);
                final Span span = keyword == null ? item.node().span() : keyword.span();
                counter.add(span, span);
            }
        }
        return new Count(counter.count, counter.first, counter.outside);
    }

    /**
     * Reports whether a modifier before the key of an entry is a word that is no modifier.
     *
     * @param entry the entry
     * @return {@code true} if it has such a word
     * @since 0.2.0
     */
    private static boolean hasUnknownModifier(@NotNull final EntryView entry) {
        for (final ModifierView modifier : entry.modifiers()) {
            if (modifier.keyword() == null) {
                return true;
            }
        }
        return false;
    }

    /**
     * Holds state confined to one iterative count.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Counter {
        /**
         * Cooperative token.
         */
        @NotNull
        private final Cancellation cancellation;
        /**
         * Number of steps and entries inspected for cancellation polling.
         */
        private long inspected;
        /**
         * Number of forms seen.
         */
        private int count;
        /**
         * Earliest form span.
         */
        @Nullable
        private Span first;
        /**
         * Span that names the earliest form without touching its value.
         *
         * @since 0.2.0
         */
        @Nullable
        private Span outside;

        /**
         * Creates one confined counter.
         *
         * @param cancellation cooperative token
         */
        private Counter(@NotNull final Cancellation cancellation) {
            this.cancellation = cancellation;
        }

        /**
         * Polls cancellation for one visited step or entry.
         */
        private void inspect() {
            if ((this.inspected & 1_023L) == 0L) {
                this.cancellation.checkCancelled();
            }
            this.inspected++;
        }

        /**
         * Adds one form while retaining the smallest source offset.
         *
         * @param span span of the opening token of the form
         * @param beside span that names the form without touching its value
         */
        private void add(@NotNull final Span span, @NotNull final Span beside) {
            if (this.first == null || span.range().start() < this.first.range().start()) {
                this.first = span;
                this.outside = beside;
            }
            if (this.count < Integer.MAX_VALUE) {
                this.count++;
            }
        }
    }
}
