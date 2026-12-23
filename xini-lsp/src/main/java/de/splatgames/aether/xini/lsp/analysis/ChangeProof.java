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

package de.splatgames.aether.xini.lsp.analysis;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.hir.HirExpr;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Finds out what a change does to a file, by loading the changed text in memory.
 *
 * <p>A removal holds when the load of the changed text reports no message that the load of the text before did not, and
 * when every expression that is left has the type it had. Messages and expressions of the text before are looked for
 * where they stand after the change; a block that began with the removed text begins with what follows it.
 *
 * <p>The only new messages that a change may bring are those about another unused name: what only the removed text
 * used is the next one to remove.
 *
 * <p>A repair holds when the load reports the mistake less often and nothing new. The types may differ, because the
 * mistake can have hidden them.
 *
 * <p>A load runs no script, so whether the removed text could fail or do something is for the caller to know.
 *
 * <h2>Cost</h2>
 * The load is shared with the other requests at the document, so only what depends on the change is computed again. The
 * first question also collects the messages and types of the text before.
 *
 * <h2>Thread safety</h2>
 * An instance serves one request on one thread and has to be closed.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ChangeProof implements AutoCloseable {

    /**
     * Codes of the messages about a name that nothing uses.
     */
    @NotNull
    private static final Set<String> UNUSED = Set.of("XINI2801", "XINI7202");

    /**
     * The context of the request.
     */
    @NotNull
    private final FeatureContext context;

    /**
     * The load of the document, or {@code null} before the first question and after a load that failed.
     */
    @Nullable
    private XiniEditorLoad load;

    /**
     * What the load says about the text of the editor, or {@code null} before the first question.
     */
    @Nullable
    private Meaning before;

    /**
     * Creates the checks of one request.
     *
     * @param context the context of the request
     * @throws NullPointerException if {@code context} is {@code null}
     */
    ChangeProof(@NotNull final FeatureContext context) {
        this.context = Objects.requireNonNull(context, "context");
    }

    /**
     * Checks one removal.
     *
     * @param edits the edits on the text of the editor, which do not overlap
     * @return whether the rest of the file means the same without the removed text
     * @throws NullPointerException if {@code edits} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    boolean holds(@NotNull final List<TextEdit> edits) {
        final Places places = Places.of(this.context.text().asString(), Objects.requireNonNull(edits, "edits"));
        final Meaning after = this.after(places);
        return after != null && this.before != null && places.addsNoMessage(this.before, after)
                && places.addsNoType(this.before, after);
    }

    /**
     * Checks one repair.
     *
     * @param edits the edits on the text of the editor, which do not overlap
     * @param code the code of the mistake
     * @return whether the mistake is reported less often and nothing else is new
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    boolean repairs(@NotNull final List<TextEdit> edits, @NotNull final String code) {
        Objects.requireNonNull(code, "code");
        final Places places = Places.of(this.context.text().asString(), Objects.requireNonNull(edits, "edits"));
        final Meaning after = this.after(places);
        return after != null && this.before != null && after.count(code) < this.before.count(code)
                && places.addsNoMessage(this.before, after);
    }

    /**
     * Finds the types that expressions have in a changed text.
     *
     * @param edits the edits on the text of the editor, which do not overlap
     * @param expressions the ranges of the expressions in the text of the editor
     * @return the types in the same order; {@code null} for an expression that the check did not reach
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    List<@Nullable String> types(@NotNull final List<TextEdit> edits, @NotNull final List<TextRange> expressions) {
        final Places places = Places.of(this.context.text().asString(), Objects.requireNonNull(edits, "edits"));
        final Meaning after = this.after(places);
        final List<@Nullable String> types = new ArrayList<>(expressions.size());
        for (final TextRange expression : expressions) {
            final int start = places.after(expression.start(), false);
            final int end = places.after(expression.end(), true);
            String type = null;
            for (final Typed typed : after == null ? List.<Typed>of() : after.types()) {
                if (typed.start() == start && typed.end() == end) {
                    type = typed.type();
                }
            }
            types.add(type);
        }
        final XiniEditorLoad current = this.load();
        if (current.isLoaded()) {
            // whoever asks next still finds the text of the editor
            final boolean _ = current.replaceText(this.context.text().asString());
        }
        return types;
    }

    /**
     * Opens the load of the text in the editor. It holds a changed text after a check of a removal or a repair.
     *
     * @return the load, which this object closes
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    XiniEditorLoad load() {
        if (this.load == null) {
            this.load = XiniEditorLoad.openShared(this.context, this.context.path());
        }
        return this.load;
    }

    /**
     * Loads the changed text.
     *
     * @param places the changed text
     * @return what the load says about it, or {@code null} when it cannot be loaded
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    private Meaning after(@NotNull final Places places) {
        final XiniEditorLoad current = this.load();
        if (this.before == null) {
            this.before = this.meaning(current);
        }
        return current.isLoaded() && current.replaceText(places.text()) ? this.meaning(current) : null;
    }

    /**
     * Gives the load back.
     */
    @Override
    public void close() {
        if (this.load != null) {
            this.load.close();
        }
    }

    /**
     * Collects the messages of a load and the types of its expressions.
     *
     * @param current the load
     * @return what the load says; nothing for an empty load
     */
    @NotNull
    private Meaning meaning(@NotNull final XiniEditorLoad current) {
        final Meaning meaning = new Meaning(new ArrayList<>(), new ArrayList<>());
        final XiniDocument document = current.isLoaded() ? current.graph().root() : null;
        if (document == null) {
            return meaning;
        }
        final Set<Diagnostic> messages = new LinkedHashSet<>(current.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, current.key(), Accumulator.DIAGNOSTICS));
        messages.addAll(current.evaluator().accumulated(
                XiniScriptQueries.SCRIPT_CHECK, current.key(), Accumulator.DIAGNOSTICS));
        for (final Diagnostic message : messages) {
            this.context.cancellation().checkCancelled();
            final Span span = message.anchorSpan();
            meaning.messages().add(new Message(String.valueOf(message.code()), message.message().toPlainString(),
                    span == null ? -1 : span.start(), span != null && span.unit().equals(document.unit().id())));
        }
        for (final HirExpr body : UnusedNames.bodies(current)) {
            final BodyUses _ = BodyUses.of(body, new HashSet<>(), new HashMap<>(),
                    this.context.cancellation()::checkCancelled, expression -> meaning.types().add(new Typed(
                            expression.span().start(), expression.span().end(), expression.type().toString())));
        }
        return meaning;
    }

    /**
     * What a load says about a file.
     *
     * @param messages the messages
     * @param types the expressions with their types
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Meaning(@NotNull List<Message> messages, @NotNull List<Typed> types) {

        /**
         * Counts the messages with a code.
         *
         * @param code the code
         * @return how many there are
         */
        private long count(@NotNull final String code) {
            return this.messages.stream().filter(message -> message.code().equals(code)).count();
        }
    }

    /**
     * A message.
     *
     * @param code its code
     * @param text its text
     * @param start where it stands, or -1 for a message without a place
     * @param isOwn whether it stands in the changed file
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Message(@NotNull String code, @NotNull String text, int start, boolean isOwn) {
    }

    /**
     * An expression with its type.
     *
     * @param start the start of the expression
     * @param end the end of the expression
     * @param type the type
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Typed(int start, int end, @NotNull String type) {
    }

    /**
     * Finds the places of a text in the changed text.
     *
     * @param text the changed text
     * @param edits the edits, ascending
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Places(@NotNull String text, @NotNull List<TextEdit> edits) {

        /**
         * Applies edits.
         *
         * @param text the text before
         * @param edits the edits, which do not overlap
         * @return the places
         */
        @NotNull
        private static Places of(@NotNull final String text, @NotNull final List<TextEdit> edits) {
            final List<TextEdit> sorted = new ArrayList<>(edits);
            sorted.sort(Comparator.comparingInt(edit -> edit.span().start()));
            final StringBuilder changed = new StringBuilder(text);
            for (final TextEdit edit : sorted.reversed()) {
                changed.replace(edit.span().start(), edit.span().end(), edit.replacement());
            }
            return new Places(changed.toString(), sorted);
        }

        /**
         * Reports whether the changed text says nothing that the text before does not, but for unused names.
         *
         * @param before what the load says about the text before
         * @param after what it says about the changed text
         * @return whether there is no new message other than about an unused name
         */
        private boolean addsNoMessage(@NotNull final Meaning before, @NotNull final Meaning after) {
            final Map<Message, Integer> known = new HashMap<>();
            for (final Message message : before.messages()) {
                known.merge(message.isOwn() ? new Message(message.code(), message.text(),
                        this.first(this.after(message.start(), false)), true) : message, 1, Integer::sum);
            }
            for (final Message message : after.messages()) {
                final Message placed = message.isOwn() ? new Message(message.code(), message.text(),
                        this.first(message.start()), true) : message;
                if (!UNUSED.contains(message.code()) && known.merge(placed, -1, Integer::sum) < 0) {
                    return false;
                }
            }
            return true;
        }

        /**
         * Reports whether every expression of the changed text has the type it had.
         *
         * @param before what the load says about the text before
         * @param after what it says about the changed text
         * @return whether there is no new type
         */
        private boolean addsNoType(@NotNull final Meaning before, @NotNull final Meaning after) {
            final Set<Typed> types = new HashSet<>();
            for (final Typed typed : before.types()) {
                types.add(new Typed(this.first(this.after(typed.start(), false)),
                        this.last(this.after(typed.end(), true)), typed.type()));
            }
            return after.types().stream().allMatch(typed -> types.contains(
                    new Typed(this.first(typed.start()), this.last(typed.end()), typed.type())));
        }

        /**
         * Finds where a place of the text before is.
         *
         * @param offset the offset before
         * @param isEnd whether it is the end of a range, which then lies behind a replacement
         * @return the offset in the changed text
         */
        private int after(final int offset, final boolean isEnd) {
            int shift = 0;
            for (final TextEdit edit : this.edits) {
                final int start = edit.span().start();
                if (offset < start || isEnd && offset == start) {
                    break;
                }
                if (offset < edit.span().end()) {
                    return start + shift + (isEnd ? edit.replacement().length() : 0);
                }
                shift += edit.replacement().length() - edit.span().length();
            }
            return offset + shift;
        }

        /**
         * Goes forward to the next sign that is no blank and in no comment.
         *
         * @param offset an offset in the changed text
         * @return the offset of the sign, or the length of the text
         */
        private int first(final int offset) {
            int place = offset;
            while (place >= 0 && place < this.text.length()) {
                if (Character.isWhitespace(this.text.charAt(place))) {
                    place++;
                } else if (this.text.startsWith("//", place)) {
                    final int end = this.text.indexOf('\n', place);
                    place = end < 0 ? this.text.length() : end;
                } else if (this.text.startsWith("/*", place)) {
                    final int end = this.text.indexOf("*/", place + 2);
                    place = end < 0 ? this.text.length() : end + 2;
                } else {
                    break;
                }
            }
            return place;
        }

        /**
         * Goes back over blanks.
         *
         * @param offset an offset in the changed text
         * @return the end of the last sign before it
         */
        private int last(final int offset) {
            int place = offset;
            while (place > 0 && Character.isWhitespace(this.text.charAt(place - 1))) {
                place--;
            }
            return place;
        }
    }
}
