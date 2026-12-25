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
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.syntax.diagnostic.MissingPieces;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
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
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
 * <p>A repair holds when the load reports the mistake less often and nothing new. The types of expressions may differ,
 * because the mistake can have hidden them.
 *
 * <p>A key can lose a modifier or its type without any message. So after both kinds of change every key and function
 * of the file has the modifiers and the declared types that it had, and a repair loses none of them. Only a declaration
 * whose type the change itself writes may have another one.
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
     * Blanks in a type.
     */
    @NotNull
    private static final Pattern BLANKS = Pattern.compile("\\s+");

    /**
     * Code of the message about an item that nothing uses, which is never the trace of another mistake. An unused
     * variable is one when a pattern spells a constant or a variant in lower case.
     */
    private static final String UNUSED_ITEM = "XINI7202";

    /**
     * Codes of the messages about a name that nothing uses.
     */
    @NotNull
    private static final Set<String> UNUSED = Set.of("XINI2801", UNUSED_ITEM);

    /**
     * Code of the note about a missing version line, which stands at the start of the file whatever is inserted there.
     */
    private static final String NO_VERSION = "XINI0005";

    /**
     * Code of the error about a value whose type is {@code never}.
     */
    private static final String NO_TYPE = "XINI2308";

    /**
     * Code of the error about a {@code match} that lacks an arm.
     */
    private static final String MISSING_ARMS = "XINI2401";

    /**
     * Codes of the errors about a value of another type than its place asks for.
     */
    @NotNull
    private static final Set<String> MISMATCHES = Set.of("XINI1102", "XINI2301");

    /**
     * The type of what leaves its place, as a {@code return} does.
     */
    private static final String NEVER = "never";

    /**
     * What stands for a value that the user has yet to write.
     */
    static final String TODO = "todo()";

    /**
     * The context of the request.
     */
    @NotNull
    private final DiskContext context;

    /**
     * The limits of the request.
     */
    @NotNull
    private final ProofTime time;

    /**
     * The results of earlier requests.
     */
    @NotNull
    private final CheckedChanges checked;

    /**
     * Keeps the other changes when one fails.
     */
    @NotNull
    private final FixGuard guard;

    /**
     * The load of the document, or {@code null} before the first question and after a load that failed.
     */
    @Nullable
    private XiniEditorLoad load;

    /**
     * The state of the workspace that the results belong to, or {@code null} before the first check.
     */
    @Nullable
    private CheckedChanges.State state;

    /**
     * What the load says about the text of the editor, or {@code null} before the first question.
     */
    @Nullable
    private Meaning before;

    /**
     * The file without the keys that no change has to do with, or {@code null} before the first change and for a file
     * that has too few of them.
     */
    @Nullable
    private Excerpt excerpt;

    /**
     * The load of the shorter text, or {@code null} without one.
     */
    @Nullable
    private XiniEditorLoad shortLoad;

    /**
     * What an earlier request computed for that load, or {@code null} without one and while the load is open.
     */
    @Nullable
    private LoadState shortState;

    /**
     * What that load says about the shorter text, or {@code null} without one.
     */
    @Nullable
    private Meaning shortBefore;

    /**
     * Whether the file was searched for keys that can be left out.
     */
    private boolean isShortened;

    /**
     * Whether the load holds a changed text.
     */
    private boolean isChanged;

    /**
     * Creates the checks of one request.
     *
     * @param context the context of the request
     * @param time the limits of the request
     * @param checked the results of earlier requests, which receives those of this one
     * @param guard keeps the other changes when one fails
     * @throws NullPointerException if an argument is {@code null}
     */
    ChangeProof(@NotNull final DiskContext context, @NotNull final ProofTime time,
                @NotNull final CheckedChanges checked, @NotNull final FixGuard guard) {
        this.context = Objects.requireNonNull(context, "context");
        this.time = Objects.requireNonNull(time, "time");
        this.checked = Objects.requireNonNull(checked, "checked");
        this.guard = Objects.requireNonNull(guard, "guard");
    }

    /**
     * Returns what keeps the other changes when one fails.
     *
     * @return the guard of the request
     */
    @NotNull
    FixGuard guard() {
        return this.guard;
    }

    /**
     * Returns the limits, which the checks of removals and repairs respect themselves.
     *
     * @return the limits of the request
     */
    @NotNull
    ProofTime time() {
        return this.time;
    }

    /**
     * Reports whether the text of the editor has a message in a range that may be the cause of another mistake.
     *
     * @param code a code that does not count, as those about unused items
     * @param range the range
     * @return whether another message begins there
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    boolean hasOther(@NotNull final String code, @NotNull final TextRange range) {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(range, "range");
        return this.before().messages().stream().anyMatch(message -> message.isOwn() && !message.code().equals(code)
                && !message.code().equals(UNUSED_ITEM) && message.start() >= range.start()
                && message.start() < range.end());
    }

    /**
     * Reports whether the text of the editor has a message with a code.
     *
     * @param code the code
     * @return whether it has one, wherever it stands
     * @throws NullPointerException if {@code code} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    boolean reports(@NotNull final String code) {
        return this.before().count(Objects.requireNonNull(code, "code")) > 0;
    }

    /**
     * Reports whether a branch that the preprocessor leaves out has a word in it.
     *
     * @param word the word
     * @return whether one of the files of the load has it there
     * @throws NullPointerException if {@code word} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    boolean isInactive(@NotNull final Pattern word) {
        Objects.requireNonNull(word, "word");
        final XiniEditorLoad current = this.load();
        for (final XiniDocument document : current.isLoaded() ? current.graph().documents() : List.<XiniDocument>of()) {
            this.context.cancellation().checkCancelled();
            final String text = document.text();
            final Matcher matcher = word.matcher(text);
            for (final TextRange range : current.evaluator().get(XiniModelQueries.ACTIVE_ITEMS,
                    new FileKey(current.key(), document.unit().resource())).inactiveRanges()) {
                if (matcher.region(range.start(), Math.min(range.end(), text.length())).find()) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Reports whether a key that takes over a part of a value has to be marked {@code secret} itself.
     *
     * @param entry the range of the entry with the value
     * @return whether the entry or another declaration of its key is marked; {@code false} when only its section is,
     *         which marks the new key as well
     * @throws NullPointerException if {@code entry} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    boolean isSecret(@NotNull final TextRange entry) {
        Objects.requireNonNull(entry, "entry");
        final XiniEditorLoad current = this.load();
        if (!current.isLoaded()) {
            return false;
        }
        final Declaration key = current.evaluator().get(XiniModelQueries.FILE_ENTRIES, current.rootFile())
                .declarations().stream().filter(one -> one.keySpan().start() >= entry.start()
                        && one.keySpan().end() <= entry.end()).findFirst().orElse(null);
        for (final XiniDocument document : key == null ? List.<XiniDocument>of() : current.graph().documents()) {
            this.context.cancellation().checkCancelled();
            for (final Declaration one : current.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                    new FileKey(current.key(), document.unit().resource())).declarations()) {
                if (one.path().equals(key.path()) && (one.modifiers().contains(XiniModifier.SECRET)
                        || one.isSecret() && !key.isSecret())) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Checks one removal, unless an earlier request did or the time is over.
     *
     * @param edits the edits on the text of the editor, which do not overlap
     * @return whether the rest of the file is known to mean the same without the removed text
     * @throws NullPointerException if {@code edits} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    boolean holds(@NotNull final List<TextEdit> edits) {
        Objects.requireNonNull(edits, "edits");
        return this.check(edits, "", () -> {
            final Change change = this.change(edits);
            return change != null && change.addsNoMessage() && change.addsNoType(null) && change.keepsKeys(false);
        });
    }

    /**
     * Checks a change that takes a variable away and leaves its value in the place of its uses, unless an earlier
     * request did or the time is over.
     *
     * @param edits the edits on the text of the editor, which do not overlap
     * @param value where the value is in the text of the editor
     * @return whether the value is known to have the type there that it had at the variable, and the rest of the file
     *         to mean the same
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    boolean moves(@NotNull final List<TextEdit> edits, @NotNull final TextRange value) {
        Objects.requireNonNull(edits, "edits");
        Objects.requireNonNull(value, "value");
        return this.check(edits, "move", () -> {
            final String text = this.context.text().asString();
            final Set<Part> parts = new HashSet<>();
            for (final Typed typed : this.before().types()) {
                if (typed.start() >= value.start() && typed.end() <= value.end()) {
                    final String part = text.substring(typed.start(), typed.end());
                    parts.add(new Part(part, typed.type()));
                    parts.add(new Part("(" + part + ")", typed.type()));
                }
            }
            final Change change = this.change(edits);
            return change != null && change.addsNoMessage() && change.addsNoType(parts) && change.keepsKeys(true);
        });
    }

    /**
     * Checks one repair, unless an earlier request did or the time is over.
     *
     * @param edits the edits on the text of the editor, which do not overlap
     * @param code the code of the mistake
     * @return whether the mistake is known to be reported less often and nothing else to be new
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    boolean repairs(@NotNull final List<TextEdit> edits, @NotNull final String code) {
        Objects.requireNonNull(edits, "edits");
        return this.check(edits, Objects.requireNonNull(code, "code"), () -> {
            final Change change = this.change(edits);
            return change != null && change.after().count(code) < change.before().count(code)
                    && change.addsNoMessage() && change.keepsKeys(true);
        });
    }

    /**
     * Checks a change that repairs nothing, unless an earlier request did or the time is over.
     *
     * @param edits the edits on the text of the editor, which do not overlap
     * @return whether the changed text is known to have no new message and the keys it had
     * @throws NullPointerException if {@code edits} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    boolean isHarmless(@NotNull final List<TextEdit> edits) {
        Objects.requireNonNull(edits, "edits");
        return this.check(edits, "add", () -> {
            final Change change = this.change(edits);
            return change != null && change.addsNoMessage() && change.keepsKeys(true);
        });
    }

    /**
     * Finds out whether another name has a type that its place does not take, unless the time is over.
     *
     * <p>Another mistake that comes to light with the right name does not count, such as a wrong argument of the
     * function that is now called.
     *
     * @param edits the one edit that writes the other name into the text of the editor
     * @return whether the name is known not to fit; {@code false} too when there was no time to check
     * @throws NullPointerException if {@code edits} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    boolean misfits(@NotNull final List<TextEdit> edits) {
        Objects.requireNonNull(edits, "edits");
        return this.check(edits, "fit", () -> {
            final Change change = this.change(edits);
            if (change == null) {
                return false;
            }
            final Places places = change.places();
            final Span name = places.edits().getFirst().span();
            return change.after().isMismatch(places.after(name.start(), false), places.after(name.end(), true))
                    && !change.before().isMismatch(name.start(), name.end());
        });
    }

    /**
     * Takes the result of an earlier request, or checks a change if there is time for it.
     *
     * @param edits the edits
     * @param code the code of the mistake, an empty text for a removal, {@code as} and the type of a conversion, 
     *             {@code fit} for another name, or {@code add} for a change that repairs nothing
     * @param check the check
     * @return whether the change is good; {@code false} when nobody knows
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private boolean check(@NotNull final List<TextEdit> edits, @NotNull final String code,
                          @NotNull final BooleanSupplier check) {
        final Boolean known = this.checked.result(this.state(), edits, code);
        if (known != null || !this.time.begin()) {
            return Boolean.TRUE.equals(known);
        }
        final boolean isGood = check.getAsBoolean();
        this.checked.remember(this.state(), edits, code, isGood);
        return isGood;
    }

    /**
     * Checks a rewritten expression.
     *
     * <p>It holds when the load of the changed text reports no message that the load of the text before did not, when
     * every key keeps its modifiers and its type, and when the checker knows the new expression to have the wanted
     * type.
     *
     * @param edits the edits on the text of the editor, which do not overlap; the new expression ends where
     *              the last one ends
     * @param type the type that the new expression has to have
     * @return whether the changed text loads and the expression has the type; {@code false} too when there was no
     * time to check
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    boolean yields(@NotNull final List<TextEdit> edits, @NotNull final String type) {
        Objects.requireNonNull(edits, "edits");
        return this.check(edits, "as " + Objects.requireNonNull(type, "type"), () -> {
            final Change change = this.change(edits);
            if (change == null || !change.addsNoMessage() || !change.keepsKeys(true)) {
                return false;
            }
            final Places places = change.places();
            final int end = places.after(places.edits().getLast().span().end(), true);
            return change.after().types().stream().anyMatch(typed -> typed.end() == end && typed.type().equals(type));
        });
    }

    /**
     * Finds the type that an expression has in the text of the editor.
     *
     * @param expression the range of the expression
     * @return the type, or {@code null} when the check did not reach it
     * @throws NullPointerException if {@code expression} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    String type(@NotNull final TextRange expression) {
        Objects.requireNonNull(expression, "expression");
        return this.before().types().stream().filter(typed -> typed.start() == expression.start()
                && typed.end() == expression.end()).map(Typed::type).findFirst().orElse(null);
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
        final Change change = this.change(Objects.requireNonNull(edits, "edits"));
        final List<@Nullable String> types = new ArrayList<>(expressions.size());
        for (final TextRange expression : expressions) {
            String type = null;
            for (final Typed typed : change == null ? List.<Typed>of() : change.after().types()) {
                if (typed.start() == change.place(expression.start(), false)
                        && typed.end() == change.place(expression.end(), true)) {
                    type = typed.type();
                }
            }
            types.add(type);
        }
        return types;
    }

    /**
     * Finds the arms that a change makes necessary, unless the time is over.
     *
     * @param edits the edits on the text of the editor, which do not overlap
     * @return edits on the text of the editor that add the arms, for every {@code match} that lacks others than before;
     *         {@code null} when nobody knows
     * @throws NullPointerException if {@code edits} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    List<TextEdit> arms(@NotNull final List<TextEdit> edits) {
        final List<TextEdit> known = this.checked.arms(this.state(), Objects.requireNonNull(edits, "edits"));
        if (known != null || !this.time.begin()) {
            return known;
        }
        final List<TextEdit> found = this.missing(edits);
        this.checked.rememberArms(this.state(), edits, found);
        return found;
    }

    /**
     * Loads a changed text and collects the arms that it lacks.
     *
     * @param edits the edits on the text of the editor, which do not overlap
     * @return edits on the text of the editor that add them
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private List<TextEdit> missing(@NotNull final List<TextEdit> edits) {
        final Change change = this.change(edits);
        if (change == null) {
            return List.of();
        }
        final XiniEditorLoad current = change.load();
        final Span whole = Span.of(Objects.requireNonNull(current.graph().root()).unit().id(), 0, 0);
        final Set<String> known = new HashSet<>();
        change.before().messages().forEach(
                message -> known.add(change.places().after(message.start(), false) + message.text()));
        final List<TextEdit> arms = new ArrayList<>();
        for (final Diagnostic message : current.evaluator().accumulated(
                XiniScriptQueries.SCRIPT_CHECK, current.key(), Accumulator.DIAGNOSTICS)) {
            final Span span = message.anchorSpan();
            if (String.valueOf(message.code()).equals(MISSING_ARMS) && span != null && span.unit().equals(whole.unit())
                    && !message.suggestions().isEmpty()
                    && !known.contains(span.start() + message.message().toPlainString())) {
                for (final TextEdit arm : message.suggestions().getFirst().edits()) {
                    arms.add(TextEdit.replace(Span.of(this.context.unit().id(), change.original(arm.span().start()),
                            change.original(arm.span().end())), arm.replacement()));
                }
            }
        }
        return arms;
    }

    /**
     * Opens the load of the text in the editor, or puts that text back after a check.
     *
     * @return the load, which this object closes; it holds the text of the editor until the next check
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    XiniEditorLoad load() {
        if (this.load == null) {
            this.load = XiniEditorLoad.openForHelp(this.context);
        }
        if (this.isChanged) {
            this.isChanged = false;
            final boolean _ = this.load.replaceText(this.context.text().asString());
        }
        return this.load;
    }

    /**
     * Returns the closed files whose text on disk the host does not have.
     *
     * @return the names of the files that the load reads or misses
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    Set<String> changedFiles() {
        return this.state().changes().keySet();
    }

    /**
     * Returns the state of the workspace that the results belong to.
     *
     * @return the state, with the changes of the closed files that the load reads
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private CheckedChanges.State state() {
        if (this.state == null) {
            final XiniEditorLoad current = this.load();
            if (current.isLoaded()) {
                final XiniSourceGraph _ = current.graph();
            }
            this.state = CheckedChanges.State.of(this.context, this.context.changes());
        }
        return this.state;
    }

    /**
     * Finds the messages with a code in the text of the editor.
     *
     * @param code the code
     * @return where the messages begin in the file
     * @throws NullPointerException if {@code code} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    List<Integer> places(@NotNull final String code) {
        Objects.requireNonNull(code, "code");
        return this.before().messages().stream().filter(message -> message.isOwn() && message.code().equals(code))
                .map(Message::start).toList();
    }

    /**
     * Loads a changed text, the shorter one if the file has one that is enough for the change.
     *
     * @param edits the edits on the text of the editor, which do not overlap
     * @return what the load says about it, or {@code null} when it cannot be loaded
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    private Change change(@NotNull final List<TextEdit> edits) {
        final Meaning whole = this.before();
        this.shorten(whole);
        final long since = this.time.now();
        final Excerpt part = this.excerpt;
        final List<TextEdit> moved = part == null ? null : part.edits(edits);
        final XiniEditorLoad current;
        final Places places;
        if (moved == null) {
            current = Objects.requireNonNull(this.load);
            places = Places.of(this.context.text().asString(), edits);
            if (!current.isLoaded()) {
                return null;
            }
            this.isChanged = true;
        } else {
            places = Places.of(part.text(), moved);
            current = this.shortened(places.text());
        }
        final Meaning after = moved != null || current.replaceText(places.text()) ? this.meaning(current) : null;
        this.time.loaded(since);
        return after == null ? null : new Change(places, moved == null ? whole : Objects.requireNonNull(
                this.shortBefore), after, moved == null ? null : part, current);
    }

    /**
     * Leaves out the keys that no change has to do with, once for a request.
     *
     * @param whole what the load says about the text of the editor
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private void shorten(@NotNull final Meaning whole) {
        final XiniEditorLoad current = this.load;
        if (this.isShortened || current == null || !current.isLoaded() || this.isChanged) {
            return;
        }
        this.isShortened = true;
        final Shorter known = LoadCache.of(this.context).takeShorter(this.state());
        if (known != null) {
            this.excerpt = known.part();
            this.shortState = known.state();
            this.shortBefore = known.said();
            return;
        }
        final XiniDocument document = current.graph().root();
        if (document == null) {
            return;
        }
        final Set<Integer> places = new HashSet<>();
        whole.messages().stream().filter(Message::isOwn).forEach(message -> places.add(message.start()));
        final Excerpt part = Excerpt.of(document.syntax().root(), current.graph().documents().stream()
                .filter(other -> other != document).map(XiniDocument::text).toList(), places);
        if (part == null) {
            return;
        }
        final XiniEditorLoad opened = XiniEditorLoad.openEdited(this.context, this.context.path(),
                Map.of(current.rootFile().resource(), part.text()));
        final Meaning said = this.meaning(opened);
        if (said.isPartOf(whole, part)) {
            this.excerpt = part;
            this.shortLoad = opened;
            this.shortBefore = said;
        }
    }

    /**
     * Loads a change of the shorter text, going on with what an earlier request computed.
     *
     * @param text the changed text
     * @return the load
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private XiniEditorLoad shortened(@NotNull final String text) {
        final LoadState kept = this.shortState;
        this.shortState = null;
        final XiniEditorLoad open = this.shortLoad;
        XiniEditorLoad current = open != null && open.replaceText(text) ? open
                : kept == null ? null : XiniEditorLoad.resume(this.context, kept, text);
        if (current == null) {
            current = XiniEditorLoad.openEdited(this.context, this.context.path(),
                    Map.of(Objects.requireNonNull(this.load).rootFile().resource(), text));
        }
        this.shortLoad = current;
        return current;
    }

    /**
     * Returns what the load says about the text of the editor.
     *
     * @return the messages, types and keys
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private Meaning before() {
        if (this.before == null) {
            this.before = this.meaning(this.load());
        }
        return this.before;
    }

    /**
     * Gives the load back.
     */
    @Override
    public void close() {
        if (this.load != null) {
            this.load.close();
        }
        if (this.shortLoad != null) {
            final boolean isLoaded = this.shortLoad.isLoaded();
            final LoadState released = this.shortLoad.release();
            this.shortLoad = null;
            this.shortState = isLoaded ? released : null;
        }
        if (this.isShortened && !this.context.cancellation().isCancelled()
                && (this.excerpt == null) == (this.shortState == null)) {
            LoadCache.of(this.context).giveShorter(this.state(),
                    new Shorter(this.excerpt, this.shortState, this.shortBefore));
        }
    }

    /**
     * Returns what a mismatch of types is about. Of an expression over several lines a report marks one token only, the
     * operator or the name, so the range of the expression that the token stands for is taken then.
     *
     * @param root the syntax of the file with its scripts
     * @param mark the mark of the report
     * @return the range of the expression when the mark is one token of it, else the mark
     */
    @NotNull
    private static TextRange marked(@NotNull final SyntaxNode root, @NotNull final Span mark) {
        final SyntaxToken token = root.fullRange().contains(mark.start())
                ? root.tokenAtOffset(mark.start()).preferRight() : null;
        SyntaxNode node = token == null || token.range().start() != mark.start() || token.range().end() != mark.end()
                ? null : token.parent();
        if (node == null) {
            return TextRange.of(mark.start(), mark.end());
        }
        SyntaxNode parent = node.parent();
        while (parent != null && (node.kind().equals(XiniKind.ARG_LIST.kind())
                || (parent.kind().equals(XiniKind.CALL_EXPR.kind())
                || parent.kind().equals(XiniKind.STRUCT_EXPR.kind())) && node.equals(parent.firstChild()))) {
            node = parent;
            parent = node.parent();
        }
        return node.range();
    }

    /**
     * Collects the messages of a load, the types of its expressions and its keys.
     *
     * @param current the load
     * @return what the load says; nothing for an empty load
     */
    @NotNull
    private Meaning meaning(@NotNull final XiniEditorLoad current) {
        final Meaning meaning = new Meaning(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(),
                new ArrayList<>());
        final XiniDocument document = current.isLoaded() ? current.graph().root() : null;
        if (document == null) {
            return meaning;
        }
        final Set<Diagnostic> messages = new LinkedHashSet<>(current.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, current.key(), Accumulator.DIAGNOSTICS));
        messages.addAll(current.evaluator().accumulated(
                XiniScriptQueries.SCRIPT_CHECK, current.key(), Accumulator.DIAGNOSTICS));
        final SyntaxTree tree = current.evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX, current.rootFile()).tree();
        final SyntaxNode scripts = (tree == null ? document.syntax() : tree).root();
        for (final Diagnostic message : messages.stream().map(MissingPieces::atLineEnd).toList()) {
            this.context.cancellation().checkCancelled();
            final Span span = message.anchorSpan();
            meaning.messages().add(new Message(String.valueOf(message.code()), message.message().toPlainString(),
                    span == null ? -1 : span.start(), span != null && span.unit().equals(document.unit().id())));
            if (MISMATCHES.contains(String.valueOf(message.code())) && span != null
                    && span.unit().equals(document.unit().id())) {
                meaning.mismatches().add(marked(scripts, span));
            }
        }
        for (final HirExpr body : UnusedNames.bodies(current)) {
            final BodyUses _ = BodyUses.of(body, new HashSet<>(), new HashMap<>(),
                    this.context.cancellation()::checkCancelled, expression -> meaning.types().add(new Typed(
                            expression.span().start(), expression.span().end(), expression.type().toString())));
        }
        final String text = document.syntax().text();
        for (final Declaration key : current.evaluator().get(XiniModelQueries.FILE_ENTRIES, current.rootFile())
                .declarations()) {
            this.context.cancellation().checkCancelled();
            final Span type = key.typeSpan();
            final int start = type == null ? key.keySpan().end() : type.start();
            final int end = type == null ? start : type.end();
            meaning.keys().add(new Key(key.path().toString(), modifiers(key.effectiveModifiers()), start, end,
                    header(text, start, end)));
        }
        String section = "";
        for (final SyntaxNode node : Excerpt.outside(document.syntax().root())) {
            this.context.cancellation().checkCancelled();
            if (node.kind().equals(XiniKind.SECTION_PATH.kind())) {
                section = node.text().strip();
            }
            final String name = node.kind().equals(XiniKind.FN_ITEM.kind()) ? new FunctionItemView(node).name() : null;
            if (name != null) {
                final int start = node.range().start();
                int end = start;
                while (end < node.range().end() && text.charAt(end) != '=' && text.charAt(end) != '{') {
                    end++;
                }
                meaning.keys().add(new Key("fn " + section + "." + name, "", start, end, header(text, start, end)));
            }
        }
        return meaning;
    }

    /**
     * Writes modifiers with what stands in their parentheses, but without {@code required}, which only asks for a value
     * and is gone when the key has one.
     *
     * @param modifiers the modifiers
     * @return a text that is the same for the same modifiers
     */
    @NotNull
    private static String modifiers(@NotNull final ModifierSet modifiers) {
        return modifiers.asSet().stream().filter(modifier -> modifier != XiniModifier.REQUIRED).toList()
                + " " + modifiers.deprecation() + " " + modifiers.openTargets();
    }

    /**
     * Reads a declared type without its blanks.
     *
     * @param text the text of the file
     * @param start the start of the type
     * @param end the end of the type
     * @return the type as it is written
     */
    @NotNull
    private static String header(@NotNull final String text, final int start, final int end) {
        return start == end ? "" : BLANKS.matcher(text.substring(start, end)).replaceAll("");
    }

    /**
     * What a change does to a text.
     *
     * @param places the changed text
     * @param before what the load says about the text before
     * @param after what it says about the changed text
     * @param part the shorter text that was changed, or {@code null} when it was the whole one
     * @param load the load with the changed text
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Change(@NotNull Places places, @NotNull Meaning before, @NotNull Meaning after,
                          @Nullable Excerpt part, @NotNull XiniEditorLoad load) {

        /**
         * Reports whether the changed text says nothing that the text before does not, but for unused names.
         *
         * @return whether there is no new message
         */
        private boolean addsNoMessage() {
            return this.places.addsNoMessage(this.before, this.after);
        }

        /**
         * Reports whether every expression of the changed text has the type it had.
         *
         * @param parts the parts of a value that the change moves, or {@code null} for a change that moves none
         * @return whether there is no new type
         */
        private boolean addsNoType(@Nullable final Set<Part> parts) {
            return this.places.addsNoType(this.before, this.after, parts);
        }

        /**
         * Reports whether every key of the changed text is declared as it was.
         *
         * @param isComplete whether every declaration of a key has to be left, at least once
         * @return whether no key has other modifiers or another type, but for a type that the change writes
         */
        private boolean keepsKeys(final boolean isComplete) {
            return this.places.keepsKeys(this.before, this.after, isComplete);
        }

        /**
         * Finds where a place of the editor is in the changed text.
         *
         * @param offset the offset in the text of the editor
         * @param isEnd whether it is the end of a range
         * @return the offset in the changed text
         */
        private int place(final int offset, final boolean isEnd) {
            return this.places.after(this.part == null ? offset : this.part.place(offset), isEnd);
        }

        /**
         * Finds the place in the editor that a place outside the edits has.
         *
         * @param offset the offset in the changed text
         * @return the offset in the text of the editor
         */
        private int original(final int offset) {
            final int place = this.places.original(offset);
            return this.part == null ? place : this.part.original(place);
        }
    }

    /**
     * The shorter text of a file, as one request leaves it to the next.
     *
     * @param part the text, or {@code null} for a file that has too few lines to leave out
     * @param state what the load of the text computed, or {@code null} without a text
     * @param said what the load says about the text, or {@code null} without one
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Shorter(@Nullable Excerpt part, @Nullable LoadState state, @Nullable Meaning said) {
    }

    /**
     * What a load says about a file.
     *
     * @param messages the messages
     * @param types the expressions with their types
     * @param keys the keys and functions with their modifiers and declared types
     * @param mismatches where values of another type than their place asks for stand in the file
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Meaning(@NotNull List<Message> messages, @NotNull List<Typed> types,
                           @NotNull List<Key> keys, @NotNull List<TextRange> mismatches) {

        /**
         * Reports whether a value with a name in it has another type than its place asks for.
         *
         * @param start where the name begins
         * @param end where it ends
         * @return whether an error about a type covers the name
         */
        private boolean isMismatch(final int start, final int end) {
            return this.mismatches.stream().anyMatch(range -> range.start() <= start && range.end() >= end);
        }

        /**
         * Counts the messages with a code.
         *
         * @param code the code
         * @return how many there are
         */
        private long count(@NotNull final String code) {
            return this.messages.stream().filter(message -> message.code().equals(code)).count();
        }

        /**
         * Reports whether a load of a shorter text says the same about what is left.
         *
         * @param whole what the load of the whole text says
         * @param part the shorter text
         * @return whether it has the same messages and types
         */
        private boolean isPartOf(@NotNull final Meaning whole, @NotNull final Excerpt part) {
            final Map<Message, Integer> open = new HashMap<>();
            this.messages.forEach(message -> open.merge(message, 1, Integer::sum));
            whole.messages().forEach(message -> open.merge(!message.isOwn() ? message
                    : new Message(message.code(), message.text(), part.place(message.start()), true), -1,
                    Integer::sum));
            final Set<Typed> known = new HashSet<>();
            whole.types().forEach(typed -> known.add(new Typed(part.place(typed.start()), part.place(typed.end()),
                    typed.type())));
            return open.values().stream().allMatch(count -> count == 0) && known.equals(new HashSet<>(this.types));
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
     * A part of a value that moves, with its type.
     *
     * @param text the text of the part
     * @param type the type
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Part(@NotNull String text, @NotNull String type) {
    }

    /**
     * A key or a function as it is declared.
     *
     * @param path its path
     * @param modifiers its modifiers, with those of its sections
     * @param start where the declared type begins
     * @param end where it ends
     * @param header the declared type as it is written, empty without one
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Key(@NotNull String path, @NotNull String modifiers, int start, int end, @NotNull String header) {

        /**
         * Returns the declaration without its place, to compare it with one of another text.
         *
         * @param isWritten whether the change writes its type, which then does not count
         * @return the declaration
         */
        @NotNull
        private Key unplaced(final boolean isWritten) {
            return new Key(this.path, this.modifiers, 0, 0, isWritten ? "" : this.header);
        }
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
            // a value that the user has yet to write has no type for the key
            final boolean isOpen = this.edits.stream().anyMatch(edit -> edit.replacement().contains(TODO));
            final Map<Message, Integer> known = new HashMap<>();
            for (final Message message : before.messages()) {
                known.merge(message.isOwn() && !message.code().equals(NO_VERSION) ? new Message(message.code(),
                        message.text(), this.first(this.after(message.start(), false)), true) : message, 1,
                        Integer::sum);
            }
            for (final Message message : after.messages()) {
                final Message placed = message.isOwn() && !message.code().equals(NO_VERSION)
                        ? new Message(message.code(), message.text(), this.first(message.start()), true) : message;
                if (!UNUSED.contains(message.code()) && !(isOpen && message.code().equals(NO_TYPE)
                        && message.text().contains("`never`")) && known.merge(placed, -1, Integer::sum) < 0) {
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
         * @param parts the parts of a value that the change moves, or {@code null} for a change that moves none
         * @return whether there is no new type
         */
        private boolean addsNoType(@NotNull final Meaning before, @NotNull final Meaning after,
                                   @Nullable final Set<Part> parts) {
            final Set<Typed> types = new HashSet<>();
            for (final Typed typed : before.types()) {
                types.add(new Typed(this.first(this.after(typed.start(), false)),
                        this.last(this.after(typed.end(), true)), typed.type()));
            }
            return after.types().stream().allMatch(typed -> types.contains(
                    new Typed(this.first(typed.start()), this.last(typed.end()), typed.type()))
                    || parts != null && (typed.type().equals(NEVER) || this.isWritten(typed.start(), typed.end())
                    && parts.contains(new Part(this.text.substring(typed.start(), typed.end()), typed.type()))));
        }

        /**
         * Reports whether a part of the changed text comes from one edit.
         *
         * @param start the start of the part
         * @param end its end
         * @return whether one edit wrote all of it
         */
        private boolean isWritten(final int start, final int end) {
            int shift = 0;
            for (final TextEdit edit : this.edits) {
                final int from = edit.span().start() + shift;
                if (start >= from && end <= from + edit.replacement().length()) {
                    return true;
                }
                shift += edit.replacement().length() - edit.span().length();
            }
            return false;
        }

        /**
         * Reports whether every key of the changed text is declared as it was.
         *
         * @param before what the load says about the text before
         * @param after what it says about the changed text
         * @param isComplete whether every declaration of a key has to be left, at least once
         * @return whether no key has other modifiers or another type, but for a type that the change writes
         */
        private boolean keepsKeys(@NotNull final Meaning before, @NotNull final Meaning after,
                                  final boolean isComplete) {
            final Set<Integer> written = new HashSet<>();
            final Set<Key> old = new HashSet<>();
            for (final Key key : before.keys()) {
                final boolean isWritten = key.end() > key.start() && this.edits.stream().anyMatch(edit -> edit.span()
                        .start() >= key.start() && edit.span().end() <= key.end());
                if (isWritten) {
                    written.add(this.after(key.start(), false));
                }
                old.add(key.unplaced(isWritten));
            }
            final Set<String> known = new HashSet<>();
            before.keys().forEach(key -> known.add(key.path()));
            final Set<Key> now = new HashSet<>();
            for (final Key key : after.keys()) {
                // a value that could not be read has no key before the repair
                if (known.contains(key.path())) {
                    now.add(key.unplaced(written.contains(key.start())));
                }
            }
            return isComplete ? now.equals(old) : old.containsAll(now);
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
         * Finds the place in the text before that a place outside the edits has.
         *
         * @param offset an offset in the changed text
         * @return the offset in the text before
         */
        private int original(final int offset) {
            int shift = 0;
            for (final TextEdit edit : this.edits) {
                if (offset <= edit.span().start() + shift) {
                    break;
                }
                shift += edit.replacement().length() - edit.span().length();
            }
            return offset - shift;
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
