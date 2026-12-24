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
 * Finds out what a change of a file would mean, by loading the changed text in memory.
 *
 * <p>A removal holds when the load of the changed text reports no message that the load of the text before did not, and
 * when every expression that is left has the type it had. Messages and expressions of the text before are looked for
 * where they stand after the change; a block that began with the removed text begins with what follows it.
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
        return after != null && places.holds(Objects.requireNonNull(this.before, "before"), after);
    }

    /**
     * Checks a rewritten expression.
     *
     * <p>It holds when the load of the changed text reports no message that the load of the text before did not, and
     * when the checker knows the new expression to have the wanted type.
     *
     * @param edits the edits on the text of the editor, which do not overlap; the new expression ends where
     *              the last one ends
     * @param type the type that the new expression has to have
     * @return whether the changed text loads and the expression has the type
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    boolean yields(@NotNull final List<TextEdit> edits, @NotNull final String type) {
        Objects.requireNonNull(type, "type");
        final Places places = Places.of(this.context.text().asString(), Objects.requireNonNull(edits, "edits"));
        final Meaning after = this.after(places);
        if (after == null || !places.addsNoMessage(Objects.requireNonNull(this.before, "before"), after)) {
            return false;
        }
        final int end = places.after(places.edits().getLast().span().end(), true);
        return after.types().stream().anyMatch(typed -> typed.end() == end && typed.type().equals(type));
    }

    /**
     * Loads the changed text, and first the text before.
     *
     * @param places the changed text
     * @return what the changed text means, or {@code null} when it cannot be loaded
     */
    @Nullable
    private Meaning after(@NotNull final Places places) {
        if (this.before == null) {
            this.load = XiniEditorLoad.openForHelp(this.context);
            this.before = this.meaning(this.load);
        }
        final XiniEditorLoad current = this.load;
        if (current == null || !current.isLoaded() || !current.replaceText(places.text())) {
            return null;
        }
        return this.meaning(current);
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
         * Reports whether the changed text says nothing that the text before does not.
         *
         * @param before what the load says about the text before
         * @param after what it says about the changed text
         * @return whether there is no new message and no new type
         */
        private boolean holds(@NotNull final Meaning before, @NotNull final Meaning after) {
            if (!this.addsNoMessage(before, after)) {
                return false;
            }
            final Set<Typed> types = new HashSet<>();
            for (final Typed typed : before.types()) {
                types.add(new Typed(this.first(this.after(typed.start(), false)),
                        this.last(this.after(typed.end(), true)), typed.type()));
            }
            return after.types().stream().allMatch(typed -> types.contains(
                    new Typed(this.first(typed.start()), this.last(typed.end()), typed.type())));
        }

        /**
         * Reports whether the changed text has no message that the text before does not have.
         *
         * @param before what the load says about the text before
         * @param after what it says about the changed text
         * @return whether there is no new message
         */
        private boolean addsNoMessage(@NotNull final Meaning before, @NotNull final Meaning after) {
            final Map<Message, Integer> known = new HashMap<>();
            for (final Message message : before.messages()) {
                known.merge(message.isOwn() ? new Message(message.code(), message.text(),
                        this.first(this.after(message.start(), false)), true) : message, 1, Integer::sum);
            }
            for (final Message message : after.messages()) {
                if (known.merge(message.isOwn() ? new Message(message.code(), message.text(),
                        this.first(message.start()), true) : message, -1, Integer::sum) < 0) {
                    return false;
                }
            }
            return true;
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
