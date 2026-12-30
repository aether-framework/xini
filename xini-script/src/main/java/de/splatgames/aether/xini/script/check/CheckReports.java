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

package de.splatgames.aether.xini.script.check;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.diagnostic.XiniModifierCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniValueCodes;
import de.splatgames.aether.xini.model.header.EffectiveScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.ValueFinding;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.diagnostic.PreludeReports;
import de.splatgames.aether.xini.script.diagnostic.ArgumentReports;
import de.splatgames.aether.xini.script.diagnostic.XiniScriptCodes;
import de.splatgames.aether.xini.script.name.ModuleHints;
import de.splatgames.aether.xini.script.name.Repair;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.PreludeNames;
import de.splatgames.aether.xini.syntax.diagnostic.MessageTexts;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniValueSyntaxCodes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Raises the diagnostics of one type checker and enforces its report cap.
 *
 * <p>Every report goes through {@link #reserve()}: after {@link TypeChecker#MAX_DIAGNOSTICS} reports further ones are
 * dropped silently while typing goes on, so a body that is wrong in thousands of places costs a bounded number of
 * diagnostics. Messages carry type names, operator spellings, local names and literal texts of the body's own source
 * and nothing else; no key is read by the checker, so no value of a key can reach a message. A literal text is bounded.
 *
 * <p>The literals of a {@code secret} script are parts of the secret. {@link #quoted(String)} is the one place through
 * which a literal, or a text that is derived from one, gets into a report; there it is masked.
 *
 * <p>The instance is confined to the checker that owns it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("CheckReturnValue")
final class CheckReports {

    /**
     * Longest literal text shown in a message, in UTF-16 units.
     */
    static final int MAX_TEXT = 48;
    /**
     * Longest configuration path shown in a message, in UTF-16 units.
     */
    static final int MAX_PATH = 256;
    /**
     * Reason of {@code XINI2324} in a secret script, which names no rule.
     */
    static final String MALFORMED_UNIT_REASON = "its amounts and units do not form a value of the type";
    /**
     * The expressions that did not parse.
     *
     * @since 0.2.0
     */
    @NotNull
    private final List<Damage> damaged = new ArrayList<>();
    /**
     * Display name of the type of an expression that yields nothing.
     *
     * @since 0.2.0
     */
    private static final String NO_VALUE_TYPE = "()";
    /**
     * Where to write the type of a name whose declaration has a place for it.
     *
     * @since 0.2.0
     */
    static final String TYPE_AFTER_NAME = "write it after the name";
    /**
     * Where to write the type of a name whose declaration has no place for it, or is somewhere else.
     *
     * @since 0.2.0
     */
    static final String TYPE_AT_DECLARATION = "declare it with a type first";
    /**
     * Where to write the type of an expression.
     *
     * @since 0.2.0
     */
    static final String TYPE_IN_VARIABLE = "put it in a variable with a type first";
    /**
     * Sink that receives the diagnostics.
     */
    @NotNull private final Diagnostics diagnostics;
    /**
     * Whether literals are masked.
     */
    private final boolean masked;
    /**
     * Whether a mark starts where its expression does.
     *
     * @since 0.2.0
     */
    private final boolean wholeStarts;
    /**
     * Number of reports made so far, dropped ones excluded.
     */
    private int count;
    /**
     * Number of those reports that are warnings.
     */
    private int warnings;
    /**
     * Notes for a type mismatch by the span of the expression.
     */
    @NotNull private final Map<Span, String> notes = new HashMap<>();
    /**
     * What a report marks instead of an expression that goes over several lines, by the span of the expression.
     *
     * @since 0.2.0
     */
    @NotNull private final Map<Span, Span> marks = new HashMap<>();
    /**
     * Reports that wait for an earlier one, or {@code null} while none has to wait.
     *
     * @since 0.2.0
     */
    @Nullable private List<Diagnostic> held;

    /**
     * Stores the sink for a script whose literals may be shown.
     *
     * @param diagnostics sink that receives the diagnostics
     * @throws NullPointerException if {@code diagnostics} is {@code null}
     */
    CheckReports(@NotNull final Diagnostics diagnostics) {
        this(diagnostics, false);
    }

    /**
     * Stores the sink for a script that keeps the marks of a secret script.
     *
     * @param diagnostics sink that receives the diagnostics
     * @param masked whether the script is secret; its marks start where its expressions do
     * @throws NullPointerException if {@code diagnostics} is {@code null}
     */
    CheckReports(@NotNull final Diagnostics diagnostics, final boolean masked) {
        this(diagnostics, masked, masked);
    }

    /**
     * Stores the sink.
     *
     * @param diagnostics sink that receives the diagnostics
     * @param masked whether the script is secret, so that no report quotes a literal
     * @param wholeStarts whether {@link #narrow} has no effect, so that a mark starts where its expression does
     * @throws NullPointerException if {@code diagnostics} is {@code null}
     * @since 0.2.0
     */
    CheckReports(@NotNull final Diagnostics diagnostics, final boolean masked, final boolean wholeStarts) {
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.masked = masked;
        this.wholeStarts = wholeStarts;
    }

    /**
     * Makes every later report about an expression mark one part of it. It is meant for an expression that goes
     * over several lines, so that no report marks all of them.
     *
     * @param whole span of the expression
     * @param part span of the operator, the keyword or the name that stands for it
     * @throws NullPointerException if a parameter is {@code null}
     * @since 0.2.0
     */
    void narrow(@NotNull final Span whole, @NotNull final Span part) {
        if (!this.wholeStarts) {
            this.marks.put(Objects.requireNonNull(whole, "whole"), Objects.requireNonNull(part, "part"));
        }
    }

    /**
     * Returns what a report about a span marks.
     *
     * @param span what the report is about
     * @return the part given for the span, or the span itself
     * @since 0.2.0
     */
    @NotNull
    private Span mark(@NotNull final Span span) {
        return this.marks.getOrDefault(span, span);
    }

    /**
     * Makes the following reports wait, because the one that belongs in front of them needs their outcome.
     *
     * @return the reports that waited before, for {@link #release(List, Runnable)}
     * @since 0.2.0
     */
    @Nullable
    List<Diagnostic> hold() {
        final List<Diagnostic> outer = this.held;
        this.held = new ArrayList<>();
        return outer;
    }

    /**
     * Makes a report and then those that waited for it.
     *
     * @param outer the result of {@link #hold()}
     * @param first makes the report that belongs in front
     * @since 0.2.0
     */
    void release(@Nullable final List<Diagnostic> outer, @NotNull final Runnable first) {
        final List<Diagnostic> waiting = Objects.requireNonNullElse(this.held, List.of());
        this.held = outer;
        first.run();
        waiting.forEach(this::emit);
    }

    /**
     * Passes on a report, or keeps it while reports have to wait.
     *
     * @param report the report
     * @since 0.2.0
     */
    private void emit(@NotNull final Diagnostic report) {
        if (this.held == null) {
            this.diagnostics.emit(report);
        } else {
            this.held.add(report);
        }
    }

    /**
     * Prepares a literal, or a text that is derived from one, for a report.
     *
     * @param text the text
     * @return the shortened text, or the mask in a secret script
     */
    @NotNull
    String quoted(@NotNull final String text) {
        return this.masked ? XiniValue.MASK : bounded(text);
    }

    /**
     * Returns the number of reports made.
     *
     * @return the count, at most {@link TypeChecker#MAX_DIAGNOSTICS}
     */
    int count() {
        return this.count;
    }

    /**
     * Returns the number of reports made that are errors.
     *
     * @return the count without the warnings
     */
    int errors() {
        return this.count - this.warnings;
    }

    /**
     * Reports whether the next report would be shown together with a help, so that it is worth to search for one.
     *
     * @return {@code false} in a secret script and once the limit of reports is reached
     * @since 0.2.0
     */
    boolean showsHelp() {
        return !this.masked && this.count < TypeChecker.MAX_DIAGNOSTICS;
    }

    /**
     * Reserves one report slot for a warning.
     *
     * @return whether the caller may emit
     */
    private boolean reserveWarning() {
        if (!this.reserve()) {
            return false;
        }
        this.warnings++;
        return true;
    }

    /**
     * Reserves one report slot.
     *
     * @return whether the caller may emit
     */
    private boolean reserve() {
        if (this.count >= TypeChecker.MAX_DIAGNOSTICS) {
            return false;
        }
        this.count++;
        return true;
    }

    /**
     * Adds a repair to a report, unless the script is secret: the repair tells something about the name.
     *
     * @param builder the report
     * @param repair the repair, or {@code null}
     * @since 0.2.0
     */
    private void offer(@NotNull final Diagnostic.Builder builder, @Nullable final Repair repair) {
        if (repair != null && !this.masked) {
            repair.addTo(builder);
        }
    }

    /**
     * Adds a repair whose help tells nothing about the script. Its changes hold source text, so a secret script gets
     * the help only.
     *
     * @param builder the report
     * @param repair the repair, or {@code null}
     * @since 0.2.0
     */
    private void explain(@NotNull final Diagnostic.Builder builder, @Nullable final Repair repair) {
        if (repair != null) {
            (this.masked && repair.help() != null ? new Repair(repair.help()) : repair).addTo(builder);
        }
    }

    /**
     * Brings a source text into one short line for a message.
     *
     * @param text source text
     * @return the text on one line, cut to {@link #MAX_TEXT} units with an ellipsis when longer
     */
    @NotNull
    static String bounded(@NotNull final String text) {
        return MessageTexts.shortened(text, MAX_TEXT);
    }

    /**
     * Reports {@code XINI2325}.
     *
     * @param span span of the closing brace of the body
     * @param expected display name of the result type
     * @param fixes changes that give the body a result, the value to give back first
     * @since 0.2.0
     */
    void missingReturn(@NotNull final Span span, @NotNull final String expected,
                       @NotNull final List<Suggestion> fixes) {
        if (this.reserve()) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.MISSING_RETURN,
                            XiniScriptCodes.MISSING_RETURN.message())
                    .primary(this.mark(span), null);
            this.explain(builder, new Repair("add `return` with a value of type `" + expected + "`", fixes));
            this.emit(builder.build());
        }
    }

    /**
     * Reports {@code XINI2301}.
     *
     * @param span span of the offending expression
     * @param expected display name of the expected type
     * @param found display name of the found type
     */
    void mismatch(@NotNull final Span span, @NotNull final String expected, @NotNull final String found) {
        this.mismatch(span, expected, found, null);
    }

    /**
     * Reports {@code XINI2301} with an optional hint.
     *
     * @param span span of the offending expression
     * @param expected display name of the expected type
     * @param found display name of the found type
     * @param help how to repair the expression, or {@code null}
     */
    void mismatch(@NotNull final Span span, @NotNull final String expected, @NotNull final String found,
                  @Nullable final String help) {
        this.mismatch(span, expected, found, Repair.of(help, null), null);
    }

    /**
     * Reports {@code XINI2301} with an optional hint and an optional note.
     *
     * @param span span of the offending expression
     * @param expected display name of the expected type
     * @param found display name of the found type
     * @param repair how to repair the expression, or {@code null}; a secret script gets the help only
     * @param note why the two types differ, or {@code null}
     */
    void mismatch(@NotNull final Span span, @NotNull final String expected, @NotNull final String found,
                  @Nullable final Repair repair, @Nullable final String note) {
        if (this.reserve()) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.MISMATCHED_TYPES,
                            XiniScriptCodes.MISMATCHED_TYPES.message(typeOrNone("expected", expected),
                                    verb(found),
                                    typeOrNone("found", found)))
                    .primary(this.mark(span), null);
            this.explain(builder, repair);
            if (note != null) {
                builder.note(note);
            }
            final String explained = this.notes.get(span);
            if (explained != null) {
                builder.note(explained);
            }
            this.emit(builder.build());
        }
    }

    /**
     * Reports {@code XINI2301} for a type that a bound does not accept.
     *
     * <p>A bound over several types is named in words, so only the name of a single type is written as code.
     *
     * @param span span of the offending expression
     * @param bound bound that the type does not satisfy
     * @param found display name of the found type
     * @since 0.2.0
     */
    void outsideBound(@NotNull final Span span, @NotNull final BuiltinSignature.Bound bound,
                      @NotNull final String found) {
        if (!bound.phrase().contains(" ")) {
            this.mismatch(span, bound.phrase(), found);
        } else if (this.reserve()) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.MISMATCHED_TYPES,
                            XiniScriptCodes.MISMATCHED_TYPES.message(Arg.text("expected", bound.phrase()),
                                    verb(found), typeOrNone("found", found)))
                    .primary(this.mark(span), null);
            final String explained = this.notes.get(span);
            if (explained != null) {
                builder.note(explained);
            }
            this.emit(builder.build());
        }
    }

    /**
     * Names a type in a message, where the type of what has no value is put in words.
     *
     * @param name name of the part of the message
     * @param type display name of the type
     * @return the part of the message
     * @since 0.2.0
     */
    @NotNull
    private static Arg typeOrNone(@NotNull final String name, @NotNull final String type) {
        return NO_VALUE_TYPE.equals(type) ? Arg.text(name, "no value") : Arg.type(name, type);
    }

    /**
     * Chooses the verb in front of the type that something has instead of the expected one.
     *
     * @param type display name of the type
     * @return the part {@code verb} of the message
     * @since 0.2.0
     */
    @NotNull
    private static Arg verb(@NotNull final String type) {
        return Arg.text("verb", NO_VALUE_TYPE.equals(type) ? "has" : "is");
    }

    /**
     * Reports {@code XINI2313}.
     *
     * @param span span of the condition
     * @param found display name of the found type
     * @param help how to write a condition, or {@code null}; a secret script shows none
     */
    void expectedBoolean(@NotNull final Span span, @NotNull final String found, @Nullable final String help) {
        if (this.reserve()) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.EXPECTED_BOOLEAN,
                    XiniScriptCodes.EXPECTED_BOOLEAN.message(verb(found), typeOrNone("type", found)))
                    .primary(this.mark(span), null);
            if (help != null && !this.masked) {
                builder.help(help);
            }
            this.emit(builder.build());
        }
    }

    /**
     * Reports {@code XINI2302}.
     *
     * @param span span of the operation
     * @param left display name of the left type
     * @param right display name of the right type
     * @param operator operator spelling
     */
    void doNotMix(@NotNull final Span span, @NotNull final String left, @NotNull final String right,
                  @NotNull final String operator) {
        this.doNotMix(span, left, right, operator, null);
    }

    /**
     * Reports {@code XINI2302} with a suggestion.
     *
     * @param span span of the operation
     * @param left display name of the left type
     * @param right display name of the right type
     * @param operator operator spelling
     * @param help suggestion, or {@code null}
     */
    void doNotMix(@NotNull final Span span, @NotNull final String left, @NotNull final String right,
                  @NotNull final String operator, @Nullable final String help) {
        this.doNotMix(span, left, right, operator, help, null);
    }

    /**
     * Reports {@code XINI2302} with a suggestion and a note.
     *
     * @param span span of the operation
     * @param left display name of the left type
     * @param right display name of the right type
     * @param operator operator spelling
     * @param help suggestion, or {@code null}
     * @param note the files that declare two types of one name, or {@code null}
     */
    void doNotMix(@NotNull final Span span, @NotNull final String left, @NotNull final String right,
                  @NotNull final String operator, @Nullable final String help, @Nullable final String note) {
        if (this.reserve()) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.TYPES_DO_NOT_MIX,
                            XiniScriptCodes.TYPES_DO_NOT_MIX.message(Arg.type("left", left), Arg.type("right", right),
                                    Arg.code("op", operator)))
                    .primary(this.mark(span), null);
            if (help != null) {
                builder.help(help);
            }
            if (note != null) {
                builder.note(note);
            }
            this.emit(builder.build());
        }
    }

    /**
     * Reports {@code XINI2303}.
     *
     * @param span span of the literal
     * @param text literal text or symbol name
     * @param type display name of the type that cannot hold it
     */
    void literalDoesNotFit(@NotNull final Span span, @NotNull final String text, @NotNull final String type) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.LITERAL_DOES_NOT_FIT,
                            XiniScriptCodes.LITERAL_DOES_NOT_FIT.message(Arg.code("text", this.quoted(text)),
                                    Arg.type("type", type)))
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Notes an expression that did not parse. An unclear type of it, or of an expression around it, is then no further
     * mistake, while the rest of the body is still reported.
     *
     * @param span span of the expression
     * @param block whether it is a block, which says nothing about the statements beside the one that did not parse
     * @since 0.2.0
     */
    void damaged(@NotNull final Span span, final boolean block) {
        this.damaged.add(new Damage(span, block));
    }

    /**
     * Reports whether an unclear type at a span follows from an expression that did not parse.
     *
     * @param span span of the unclear type
     * @return {@code true} if the span holds such an expression, or lies inside one that is no block
     * @since 0.2.0
     */
    private boolean followsDamage(@NotNull final Span span) {
        for (final Damage damage : this.damaged) {
            if (span.contains(damage.span()) || !damage.block() && damage.span().contains(span)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports {@code XINI2304}.
     *
     * @param span span of the declared name or of the expression
     * @param name local name, or {@code null} for an expression without one
     * @param advice where to write the type
     */
    void cannotInfer(@NotNull final Span span, @Nullable final String name, @NotNull final String advice) {
        if (!this.followsDamage(span) && this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.CANNOT_INFER,
                            XiniScriptCodes.CANNOT_INFER.message(name == null ? Arg.text("name", "this expression")
                                    : Arg.code("name", name), Arg.text("advice", advice)))
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports {@code XINI2305} for a call.
     *
     * @param span span of the call
     * @param name function name
     * @param expected parameter count
     * @param found argument count
     */
    void wrongArgumentCount(@NotNull final Span span, @NotNull final String name, final int expected,
                            final int found) {
        if (this.reserve()) {
            this.emit(ArgumentReports.wrongCount(this.mark(span), name, expected, found));
        }
    }

    /**
     * Reports {@code XINI2306}.
     *
     * @param span span of the callee
     * @param type display name of the callee's type
     */
    void notCallable(@NotNull final Span span, @NotNull final String type) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.NOT_CALLABLE,
                            XiniScriptCodes.NOT_CALLABLE.message(NO_VALUE_TYPE.equals(type)
                                    ? Arg.text("type", "this has no value and") : Arg.type("type", type)))
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports {@code XINI2307}.
     *
     * @param span span of the operation
     * @param operator operator spelling
     * @param type display name of the operand type
     * @param help suggestion, or {@code null}
     */
    void operatorNotDefined(@NotNull final Span span, @NotNull final String operator, @NotNull final String type,
                            @Nullable final String help) {
        if (this.reserve()) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.OPERATOR_NOT_DEFINED,
                            XiniScriptCodes.OPERATOR_NOT_DEFINED.message(Arg.code("op", operator),
                                    Arg.type("type", type)))
                    .primary(this.mark(span), null);
            if (help != null) {
                builder.help(help);
            }
            this.emit(builder.build());
        }
    }

    /**
     * Reports {@code XINI2311} for a place that no {@code mut} could make changeable.
     *
     * @param span span of the assigned place
     * @param name name of the place, or {@code null} for a place that starts at no name
     * @param help what to do instead
     */
    void notMutable(@NotNull final Span span, @Nullable final String name, @NotNull final String help) {
        this.notMutable(span, name, "cannot be changed", new Repair(help));
    }

    /**
     * Reports {@code XINI2311} for a local, with the change that repairs it.
     *
     * @param span span of the assigned place
     * @param name name of the local that the place starts at
     * @param repair what to do instead; a secret script gets the help only
     * @since 0.2.0
     */
    void notMutable(@NotNull final Span span, @NotNull final String name, @NotNull final Repair repair) {
        this.notMutable(span, name, name.equals(PathTyping.RECEIVER) ? "cannot be changed"
                : "cannot be changed: it is declared without `mut`", repair);
    }

    /**
     * Reports {@code XINI2311} for a local whose declaration has no place for {@code mut}.
     *
     * @param span span of the assigned place
     * @param name name of the local that the place starts at
     * @param parameter whether it is a parameter of the function or of a closure
     * @since 0.2.0
     */
    void neverMutable(@NotNull final Span span, @NotNull final String name, final boolean parameter) {
        this.notMutable(span, name, (parameter ? "is a parameter and " : "") + "cannot be changed; use a new variable",
                null);
    }

    /**
     * Reports {@code XINI2311}.
     *
     * @param span span of the assigned place
     * @param name name of the place, or {@code null} for a place that starts at no name
     * @param problem what is wrong with the place, to follow its name
     * @param repair what to do instead, or {@code null}; a secret script gets the help only
     * @since 0.2.0
     */
    private void notMutable(@NotNull final Span span, @Nullable final String name, @NotNull final String problem,
                            @Nullable final Repair repair) {
        if (this.reserve()) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.NOT_MUTABLE,
                            XiniScriptCodes.NOT_MUTABLE.message(name == null ? Arg.text("name", "this expression")
                                    : Arg.code("name", name), Arg.text("problem", problem)))
                    .primary(this.mark(span), null);
            this.explain(builder, repair);
            this.emit(builder.build());
        }
    }

    /**
     * Reports {@code XINI2321}.
     *
     * @param span span of the conversion method
     * @param from display name of the type of the receiver
     * @param to display name of the wanted type
     * @param help another way to write it, or {@code null}
     */
    void noConversion(@NotNull final Span span, @NotNull final String from, @NotNull final String to,
                      @Nullable final String help) {
        if (this.reserve()) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.NO_CONVERSION,
                            XiniScriptCodes.NO_CONVERSION.message(Arg.type("from", from), Arg.type("to", to)))
                    .primary(this.mark(span), null);
            if (help != null) {
                builder.help(help);
            }
            this.emit(builder.build());
        }
    }

    /**
     * Reports {@code XINI2203}.
     *
     * @param span span of the repeated name
     * @param name the name
     * @param first span of the first declaration
     */
    void duplicate(@NotNull final Span span, @NotNull final String name, @NotNull final Span first) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.DUPLICATE_DEFINITION,
                            XiniScriptCodes.DUPLICATE_DEFINITION.message(Arg.code("name", name)))
                    .primary(this.mark(span), null).secondary(first, "first defined here").build());
        }
    }

    /**
     * Reports {@code XINI2312}.
     *
     * @param span span of the assigned place
     * @param name name of the captured local
     */
    void capturedAssignment(@NotNull final Span span, @NotNull final String name) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.CAPTURED_ASSIGNMENT,
                            XiniScriptCodes.CAPTURED_ASSIGNMENT.message(Arg.code("name", name)))
                    .primary(this.mark(span), null).help("return the new value from the closure and assign it outside")
                    .build());
        }
    }

    /**
     * Reports {@code XINI2309}.
     *
     * @param span span of the {@code ?} expression
     * @param type result the body would need, such as {@code Result<_, string>}, or {@code null} for a body that
     *             never ends and so returns nothing at all
     * @param help suggestion, or {@code null}
     */
    void tryNotAllowed(@NotNull final Span span, @Nullable final String type, @Nullable final String help) {
        if (this.reserve()) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.TRY_NOT_ALLOWED,
                    XiniScriptCodes.TRY_NOT_ALLOWED.message(Arg.text("problem", type == null
                            ? "is not possible here: this body never ends"
                            : "needs a body that returns `" + type + "`"))).primary(this.mark(span), null);
            if (help != null) {
                builder.help(help);
            }
            this.emit(builder.build());
        }
    }

    /**
     * Reports {@code XINI2314}.
     *
     * @param span span of the negation
     * @param type display name of the unsigned type
     */
    void negatedUnsigned(@NotNull final Span span, @NotNull final String type) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.NEGATED_UNSIGNED,
                            XiniScriptCodes.NEGATED_UNSIGNED.message(Arg.type("type", type)))
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports {@code XINI2322}.
     *
     * @param span span of the string literal
     * @param characters number of Unicode scalar values found
     */
    void charLength(@NotNull final Span span, final int characters) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.CHAR_LENGTH,
                            XiniScriptCodes.CHAR_LENGTH.message(this.masked
                                    ? Arg.text("n", XiniValue.MASK) : Arg.number("n", characters)))
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports {@code XINI2801}.
     *
     * @param span span of the value or declaration
     * @param what what is never used, as the subject of the sentence
     */
    void unused(@NotNull final Span span, @NotNull final String what) {
        if (this.reserveWarning()) {
            this.emit(unusedReport(this.mark(span), what).build());
        }
    }

    /**
     * Starts the report {@code XINI2801}.
     *
     * @param span span of the value or declaration
     * @param what what is never used, as the subject of the sentence
     * @return the open report
     * @since 0.2.0
     */
    @NotNull
    private static Diagnostic.Builder unusedReport(@NotNull final Span span, @NotNull final String what) {
        return Diagnostic.builder(XiniScriptCodes.UNUSED, XiniScriptCodes.UNUSED.message(Arg.text("what", what)))
                .primary(span, null);
    }

    /**
     * Reports {@code XINI2801} for a local that is never read.
     *
     * <p>The report carries {@link DiagnosticTag#UNNECESSARY}, so an editor greys the name. The name of a local of a
     * {@code secret} script is a part of the secret and is masked.
     *
     * @param span span of the name in the declaration
     * @param name local name
     * @param fix the change that marks the local as unused on purpose, or {@code null}
     */
    void unusedVariable(@NotNull final Span span, @NotNull final String name, @Nullable final Suggestion fix) {
        if (this.reserveWarning()) {
            final Diagnostic.Builder builder = unusedReport(this.mark(span), "variable `" + this.name(name) + "`")
                    .tag(DiagnosticTag.UNNECESSARY);
            this.offer(builder, Repair.of(null, fix));
            this.emit(builder.build());
        }
    }

    /**
     * Prepares a name of the script for a report.
     *
     * @param name the name
     * @return the name, or the mask in a secret script
     */
    @NotNull
    private String name(@NotNull final String name) {
        return this.masked ? XiniValue.MASK : name;
    }

    /**
     * Reports {@code XINI2802}.
     *
     * <p>The name of a local of a {@code secret} script is a part of the secret and is masked.
     *
     * @param span span of the second declaration
     * @param name local name
     */
    void shadowChangesType(@NotNull final Span span, @NotNull final String name) {
        if (this.reserveWarning()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.SHADOW_CHANGES_TYPE,
                            XiniScriptCodes.SHADOW_CHANGES_TYPE.message(Arg.code("name", this.name(name))))
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports {@code XINI2806}.
     *
     * @param span span of the comparison
     * @param operator operator spelling
     * @param type display name of the type of both operands
     */
    void floatEquality(@NotNull final Span span, @NotNull final String operator, @NotNull final String type) {
        if (this.reserveWarning()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.FLOAT_EQUALITY,
                            XiniScriptCodes.FLOAT_EQUALITY.message(Arg.code("op", operator), Arg.type("type", type)))
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports {@code XINI2118}.
     *
     * @param span span of the node that was not entered
     * @param limit the depth limit
     */
    void tooDeep(@NotNull final Span span, final int limit) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptSyntaxCodes.SCRIPT_TOO_DEEP,
                            XiniScriptSyntaxCodes.SCRIPT_TOO_DEEP.message(Arg.number("limit", limit)))
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports {@code XINI2300}.
     *
     * @param span span of the offending expression
     */
    void typeTooLarge(@NotNull final Span span) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.TYPE_TOO_LARGE,
                            XiniScriptCodes.TYPE_TOO_LARGE.message())
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports a name that a scope does not have.
     *
     * <p>In a secret script the help is left out, because it tells something about the name.
     *
     * @param span span of the name
     * @param name the name
     * @param scope phrase for the module that was asked, or {@code null} for the place of the name itself
     * @param repair what to write instead, or {@code null}
     */
    void nameNotFound(@NotNull final Span span, @NotNull final String name, @Nullable final String scope,
                      @Nullable final Repair repair) {
        if (this.reserve()) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.NAME_NOT_FOUND,
                            XiniScriptCodes.NAME_NOT_FOUND.message(Arg.text("lead", ""), Arg.code("name", name),
                                    Arg.text("place", " is not defined" + (scope == null ? "" : " in " + scope))))
                    .primary(this.mark(span), null);
            this.offer(builder, repair);
            this.emit(builder.build());
        }
    }

    /**
     * Reports a name that a module does not declare, in the words of an editor for Java.
     *
     * <p>Without a similar name, a call gets the note that no candidate was found for it. In a secret script the help
     * and the note are left out, because they tell something about the script.
     *
     * @param span span of the name
     * @param name the name
     * @param what what the place needs, such as {@code function}, {@code type} or {@code name}
     * @param module the name of the module that was asked
     * @param repair what to write instead, or {@code null}
     * @param call the call of the name as written, or {@code null} for a name that is not called
     * @since 0.2.0
     */
    void notInModule(@NotNull final Span span, @NotNull final String name, @NotNull final String what,
                     @NotNull final String module, @Nullable final Repair repair, @Nullable final String call) {
        if (this.reserve()) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.NAME_NOT_FOUND,
                            XiniScriptCodes.NAME_NOT_FOUND.message(Arg.text("lead", "cannot resolve " + what + " "),
                                    Arg.text("name", "`" + name + "`"),
                                    Arg.text("place", " in module `" + module + "`")))
                    .primary(this.mark(span), null);
            if (repair != null) {
                this.offer(builder, repair);
            } else if (call != null && !this.masked) {
                builder.note("no candidates found for the call `" + bounded(call) + "`");
            }
            this.emit(builder.build());
        }
    }

    /**
     * Reports {@code XINI0008}.
     *
     * @param span span of the name as written
     * @param member the name as written
     * @param needed minor version that has the name
     * @param declared minor version that the file declares
     * @since 0.2.0
     */
    void needsVersion(@NotNull final Span span, @NotNull final String member, final int needed, final int declared) {
        if (this.reserve()) {
            this.emit(PreludeReports.needsVersion(this.mark(span), member, needed, declared).build());
        }
    }

    /**
     * Reports {@code XINI2814} for a local.
     *
     * <p>The name of a local of a {@code secret} script is a part of the secret and is masked.
     *
     * @param span span of the name in the declaration
     * @param name local name
     * @since 0.2.0
     */
    void checkFunctionHidden(@NotNull final Span span, @NotNull final String name) {
        if (this.diagnostics.isEnabled(XiniScriptCodes.CHECK_FUNCTION_HIDDEN, span) && this.reserveWarning()) {
            final String path = PreludeNames.path(this.name(name));
            final Diagnostic.Builder builder =
                    PreludeReports.checkFunctionHidden(this.mark(span), this.name(name), path);
            if (!this.masked) {
                builder.help(PreludeReports.checkFunctionHelp(path));
            }
            this.emit(builder.build());
        }
    }

    /**
     * Reports {@code XINI2204}.
     *
     * @param span span of the name
     * @param name the private name
     * @param module the module the name is private to, or {@code this file}
     * @param scriptsDisabled whether the name is out of reach because the module runs no scripts
     */
    void privateItem(@NotNull final Span span, @NotNull final String name, @NotNull final String module,
                     final boolean scriptsDisabled) {
        if (this.reserve()) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.PRIVATE_ITEM,
                            XiniScriptCodes.PRIVATE_ITEM.message(Arg.code("name", name),
                                    Arg.code("module", module)))
                    .primary(this.mark(span), null);
            if (scriptsDisabled) {
                builder.note("scripts are not enabled in `" + module + "`");
            }
            this.emit(builder.build());
        }
    }

    /**
     * Reports {@code XINI2513}.
     *
     * @param span span of the module name
     * @param what what the name could have been, {@link ModuleHints#MODULE} or {@link ModuleHints#TYPE_OR_MODULE}
     * @param module the module name as written
     * @param repair what to write instead, or {@code null}; left out in a secret script
     */
    void moduleNotVisible(@NotNull final Span span, @NotNull final String what, @NotNull final String module,
                          @Nullable final Repair repair) {
        if (this.reserve()) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.MODULE_NOT_VISIBLE,
                            XiniScriptCodes.MODULE_NOT_VISIBLE.message(Arg.text("what", what),
                                    Arg.code("module", module)))
                    .primary(this.mark(span), null);
            this.offer(builder, repair);
            this.emit(builder.build());
        }
    }

    /**
     * Reports {@code XINI2209}.
     *
     * @param span span of the member name
     * @param name the member name as written
     * @param type display name of the type that lacks it
     */
    void noMember(@NotNull final Span span, @NotNull final String name, @NotNull final String type) {
        this.noMember(span, name, type, null);
    }

    /**
     * Reports {@code XINI2209} with a help.
     *
     * <p>In a secret script the help is left out, because it tells something about the name.
     *
     * @param span span of the member name
     * @param name the member name as written
     * @param type display name of the type that lacks it
     * @param repair how to get the member, or {@code null}
     * @since 0.2.0
     */
    void noMember(@NotNull final Span span, @NotNull final String name, @NotNull final String type,
                  @Nullable final Repair repair) {
        if (this.reserve()) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.NO_MEMBER,
                            XiniScriptCodes.NO_MEMBER.message(Arg.text("what", "field or method"),
                                    Arg.code("name", bounded(name)), Arg.type("type", type)))
                    .primary(this.mark(span), null);
            this.offer(builder, repair);
            this.emit(builder.build());
        }
    }

    /**
     * Reports {@code XINI2209} for a name after an integer, which could also have been a unit.
     *
     * <p>In a secret script the name is masked and the help is left out, because the nearest unit name tells
     * something about the name.
     *
     * @param span span of the name
     * @param name the name as written
     * @param type display name of the integer type
     * @param help the nearest unit or the import that brings it, or {@code null}
     */
    void noMemberOrUnit(@NotNull final Span span, @NotNull final String name, @NotNull final String type,
                        @Nullable final String help) {
        if (this.reserve()) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.NO_MEMBER,
                            XiniScriptCodes.NO_MEMBER.message(Arg.text("what", "field, method or unit"),
                                    Arg.code("name", this.quoted(name)), Arg.type("type", type)))
                    .primary(this.mark(span), null);
            if (help != null && !this.masked) {
                builder.help(help);
            }
            this.emit(builder.build());
        }
    }

    /**
     * Reports {@code XINI2323}.
     *
     * <p>In a secret script the help is left out, because it writes the receiver and the unit back.
     *
     * @param span span of the receiver
     * @param base display name of the base type of the unit
     * @param found display name of the receiver type
     * @param help how to count the receiver instead, or {@code null}
     */
    void notAnInteger(@NotNull final Span span, @NotNull final String base, @NotNull final String found,
                      @Nullable final String help) {
        if (this.reserve()) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.NOT_AN_INTEGER,
                            XiniScriptCodes.NOT_AN_INTEGER.message(Arg.type("base", base), Arg.type("type", found)))
                    .primary(this.mark(span), null);
            if (help != null && !this.masked) {
                builder.help(help);
            }
            this.emit(builder.build());
        }
    }

    /**
     * Reports {@code XINI2210}.
     *
     * @param span span of the bare variant name
     * @param path the qualified path to write instead
     */
    void unqualifiedVariant(@NotNull final Span span, @NotNull final String path) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.UNQUALIFIED_VARIANT,
                            XiniScriptCodes.UNQUALIFIED_VARIANT.message(Arg.code("path", path)))
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports {@code XINI2310}.
     *
     * @param span span of the field, or of the struct name when fields are missing
     * @param name name of the struct, or the path of the variant
     * @param problem what the struct has to do with the field: {@code has no}, {@code needs} or {@code repeats}
     * @param field the first offending field
     * @param repair the field to write instead or all missing fields, or {@code null}; left out in a secret script
     */
    void structField(@NotNull final Span span, @NotNull final String name, @NotNull final String problem,
                     @NotNull final String field, @Nullable final Repair repair) {
        if (this.reserve()) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.STRUCT_FIELD,
                            XiniScriptCodes.STRUCT_FIELD.message(Arg.code("name", name),
                                    Arg.text("problem", problem), Arg.code("field", bounded(field))))
                    .primary(this.mark(span), null);
            this.offer(builder, repair);
            this.emit(builder.build());
        }
    }

    /**
     * Reports {@code XINI2315}.
     *
     * @param span span of the key
     * @param type display name of the key type
     */
    void notMapKey(@NotNull final Span span, @NotNull final String type) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.TYPE_NOT_A_MAP_KEY,
                            XiniScriptCodes.TYPE_NOT_A_MAP_KEY.message(Arg.type("type", type)))
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports {@code XINI2316}.
     *
     * <p>In a secret script the help is left out, because it writes the expression back.
     *
     * @param span span of the interpolated expression
     * @param type display name of its type
     * @param help how to get a text from the value, or {@code null}
     */
    void notDisplayable(@NotNull final Span span, @NotNull final String type, @Nullable final String help) {
        if (this.reserve()) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.NOT_DISPLAYABLE,
                            XiniScriptCodes.NOT_DISPLAYABLE.message(Arg.type("type", type)))
                    .primary(this.mark(span), null);
            if (help != null && !this.masked) {
                builder.help(help);
            }
            this.emit(builder.build());
        }
    }

    /**
     * Reports {@code XINI2208}.
     *
     * @param span span of the name
     * @param expected phrase for the expected kind
     * @param kind phrase for the found kind
     * @param name the name
     */
    void wrongKind(@NotNull final Span span, @NotNull final String expected, @NotNull final String kind,
                   @NotNull final String name) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.WRONG_KIND,
                            XiniScriptCodes.WRONG_KIND.message(Arg.text("expected", expected),
                                    Arg.text("kind", kind), Arg.code("name", name)))
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports {@code XINI2208} with a help line, which a secret script drops.
     *
     * @param span span of the name
     * @param expected phrase for the expected kind
     * @param kind phrase for the found kind
     * @param name the name, already masked where a secret script needs it
     * @param help how to repair the use
     */
    void wrongKind(@NotNull final Span span, @NotNull final String expected, @NotNull final String kind,
                   @NotNull final String name, @NotNull final String help) {
        if (this.reserve()) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.WRONG_KIND,
                            XiniScriptCodes.WRONG_KIND.message(Arg.text("expected", expected),
                                    Arg.text("kind", kind), Arg.code("name", name)))
                    .primary(this.mark(span), null);
            if (!this.masked) {
                builder.help(help);
            }
            this.emit(builder.build());
        }
    }

    /**
     * Reports whether this sink masks the texts of a secret script.
     *
     * @return whether names and spellings are masked
     */
    boolean isMasked() {
        return this.masked;
    }

    /**
     * Reports the lower-case long-suffix lint of the value chapter.
     *
     * @param span span of the literal
     */
    void lowercaseLongSuffix(@NotNull final Span span) {
        if (this.reserveWarning()) {
            this.emit(Diagnostic.builder(XiniValueCodes.LOWERCASE_LONG_SUFFIX,
                            XiniValueCodes.LOWERCASE_LONG_SUFFIX.message())
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports that a size is written in {@code KB}, which means 1000 bytes and is easily taken for 1024.
     *
     * @param span span of the literal or of the unit name
     * @since 0.2.0
     */
    void decimalKilobyte(@NotNull final Span span) {
        if (this.reserveWarning()) {
            this.emit(Diagnostic.builder(XiniValueCodes.DECIMAL_KILOBYTE, XiniValueCodes.DECIMAL_KILOBYTE.message())
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports the double-suffix lint of the value chapter.
     *
     * @param span span of the literal
     * @param text literal text
     * @param value the double value that was read
     */
    void doubleSuffixLooksLikeUnit(@NotNull final Span span, @NotNull final String text,
                                   @NotNull final String value) {
        if (this.reserveWarning()) {
            this.emit(Diagnostic.builder(XiniValueCodes.DOUBLE_SUFFIX_LOOKS_LIKE_UNIT,
                            XiniValueCodes.DOUBLE_SUFFIX_LOOKS_LIKE_UNIT.message(Arg.code("text", this.quoted(text)),
                                    Arg.text("value", this.quoted(value))))
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports a malformed escape of a string literal with the value chapter's code.
     *
     * <p>{@code ExternCollector.escape} reports the escapes in the names of {@code extern env}. The codes and the texts
     * there are the same and change together with these.
     *
     * @param span span of the escape inside the token
     * @param kind the finding kind; one of the error kinds that map to {@code XINI1001}
     * @param fix the change that writes the string correctly, or {@code null}; left out in a secret script
     */
    void unknownEscape(@NotNull final Span span, @NotNull final ValueFinding.Kind kind,
                       @Nullable final Suggestion fix) {
        if (!this.reserve()) {
            return;
        }
        final Diagnostic.Builder builder = Diagnostic.builder(XiniValueSyntaxCodes.UNKNOWN_ESCAPE,
                XiniValueSyntaxCodes.UNKNOWN_ESCAPE.message()).primary(this.mark(span), null);
        switch (kind) {
            case UNKNOWN_ESCAPE -> builder.help("write `\\\\` for a backslash, or use a raw string `'...'`");
            case MALFORMED_ESCAPE -> builder.note(
                    "a `\\u` escape is `\\uXXXX` with four hexadecimal digits or `\\u{...}` with one to six");
            case CODE_POINT_OUT_OF_RANGE -> builder.note("the largest code point is `10FFFF`");
            case SURROGATE_ESCAPE ->
                    builder.note("a surrogate is written as a pair `\\uD83D\\uDE00` or as one `\\u{1F600}`");
            case NUL_BEFORE_DIGIT -> builder.note("a digit must not follow `\\0`; write `\\u{0}`");
            default -> {
            }
        }
        this.offer(builder, Repair.of(null, fix));
        this.emit(builder.build());
    }

    /**
     * Reports a suspicious escape of a string literal with the value chapter's code.
     *
     * <p>{@code ExternCollector.escape} has the same report for the names of {@code extern env}.
     *
     * @param span span of the escape inside the token
     * @param escape the escape text
     */
    void suspiciousEscape(@NotNull final Span span, @NotNull final String escape) {
        if (this.reserveWarning()) {
            this.emit(Diagnostic.builder(XiniValueCodes.SUSPICIOUS_ESCAPE,
                            XiniValueCodes.SUSPICIOUS_ESCAPE.message(Arg.code("escape", this.quoted(escape))))
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports {@code XINI2401}.
     *
     * @param span span of the scrutinee
     * @param witnesses examples of uncovered values, each in backticks
     * @param fix the change that adds an arm for each, or {@code null}; left out in a secret script
     */
    void nonExhaustiveMatch(@NotNull final Span span, @NotNull final String witnesses,
                            @Nullable final Suggestion fix) {
        if (this.reserve()) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.NON_EXHAUSTIVE_MATCH,
                            XiniScriptCodes.NON_EXHAUSTIVE_MATCH.message(Arg.text("witnesses",
                                    this.masked ? "`" + XiniValue.MASK + "`" : witnesses)))
                    .primary(this.mark(span), null);
            this.offer(builder, Repair.of(null, fix));
            this.emit(builder.build());
        }
    }

    /**
     * Reports {@code XINI2409}, unless a level or an attribute silences it.
     *
     * @param span span of the scrutinee, or of the pattern
     * @param pattern whether a pattern of a {@code let}, a {@code for} or a closure parameter is reported, not a match
     * @param type name of the enum of the library that later versions extend
     * @param witnesses the values that only later variants make, each in backticks
     * @param fix the change that adds a catch-all arm, or {@code null}
     * @since 0.2.0
     */
    void missingCatchAll(@NotNull final Span span, final boolean pattern, @NotNull final String type,
                         @NotNull final String witnesses, @Nullable final Suggestion fix) {
        if (this.diagnostics.isEnabled(XiniScriptCodes.MISSING_CATCH_ALL, span) && this.reserveWarning()) {
            final String shown = this.masked ? "`" + XiniValue.MASK + "`" : witnesses;
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.MISSING_CATCH_ALL,
                            XiniScriptCodes.MISSING_CATCH_ALL.message(
                                    Arg.text("lack", pattern ? "this pattern has no case" : "this `match` has no arm"),
                                    Arg.text("type", "`" + type + "`"),
                                    Arg.text("remedy", (pattern ? "take the value apart with a `match` that has "
                                            + "an arm for " : "add an arm for ") + shown)))
                    .primary(this.mark(span), null);
            this.offer(builder, Repair.of(null, fix));
            this.emit(builder.build());
        }
    }

    /**
     * Reports {@code XINI2402}.
     *
     * @param span span of the pattern
     */
    void unreachableArm(@NotNull final Span span) {
        if (this.reserveWarning()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.UNREACHABLE_ARM,
                            XiniScriptCodes.UNREACHABLE_ARM.message())
                    .primary(this.mark(span), null).tag(DiagnosticTag.UNNECESSARY).build());
        }
    }

    /**
     * Reports {@code XINI2403}.
     *
     * @param span span of the pattern
     */
    void refutablePattern(@NotNull final Span span) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.REFUTABLE_PATTERN,
                            XiniScriptCodes.REFUTABLE_PATTERN.message())
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports {@code XINI2404}.
     *
     * @param span span of the alternative that differs from the first
     * @param help which name differs, and how
     */
    void alternativesDiffer(@NotNull final Span span, @NotNull final String help) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.ALTERNATIVES_DIFFER,
                            XiniScriptCodes.ALTERNATIVES_DIFFER.message())
                    .primary(this.mark(span), null).help(help).build());
        }
    }

    /**
     * Reports {@code XINI2405}.
     *
     * @param span span of the pattern
     * @param expected display name of the type of the tested value
     * @param found display name of the type of the pattern
     */
    void patternType(@NotNull final Span span, @NotNull final String expected, @NotNull final String found) {
        this.patternType(span, expected, verb(found), typeOrNone("found", found));
    }

    /**
     * Reports {@code XINI2405} for a range that tests a value of a type without ranges.
     *
     * @param span span of the pattern
     * @param expected display name of the type of the tested value
     * @since 0.2.0
     */
    void rangePattern(@NotNull final Span span, @NotNull final String expected) {
        this.patternType(span, expected, Arg.text("verb", "is"), Arg.text("found", "a range"));
    }

    /**
     * Reports {@code XINI2405}.
     *
     * @param span span of the pattern
     * @param expected display name of the type of the tested value
     * @param verb part {@code verb} of the message
     * @param found part {@code found} of the message
     * @since 0.2.0
     */
    private void patternType(@NotNull final Span span, @NotNull final String expected, @NotNull final Arg verb,
                             @NotNull final Arg found) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.PATTERN_TYPE,
                            XiniScriptCodes.PATTERN_TYPE.message(typeOrNone("expected", expected), verb, found))
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports {@code XINI2406}.
     *
     * @param span span of the pattern
     * @param text source text of the pattern
     */
    void emptyRangePattern(@NotNull final Span span, @NotNull final String text) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.EMPTY_RANGE_PATTERN,
                            XiniScriptCodes.EMPTY_RANGE_PATTERN.message(Arg.code("text", this.quoted(text))))
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports {@code XINI2407}.
     *
     * @param span span of the repeated name
     * @param name the name
     * @param first span of the first binding
     */
    void repeatedBinding(@NotNull final Span span, @NotNull final String name, @NotNull final Span first) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.REPEATED_BINDING,
                            XiniScriptCodes.REPEATED_BINDING.message(Arg.code("name", name)))
                    .primary(this.mark(span), null).secondary(first, "first bound here").build());
        }
    }

    /**
     * Reports {@code XINI2408}.
     *
     * @param span span of the scrutinee
     */
    void matchTooComplex(@NotNull final Span span) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.MATCH_TOO_COMPLEX,
                            XiniScriptCodes.MATCH_TOO_COMPLEX.message())
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports {@code XINI2811}.
     *
     * <p>The name and the path of a {@code secret} script are masked.
     *
     * @param span span of the name
     * @param name the name
     * @param path how a variant of that name is written
     */
    void bindingLooksLikeVariant(@NotNull final Span span, @NotNull final String name, @NotNull final String path) {
        if (this.reserveWarning()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.BINDING_LOOKS_LIKE_VARIANT,
                            XiniScriptCodes.BINDING_LOOKS_LIKE_VARIANT.message(
                                    Arg.code("name", this.name(name)), Arg.code("path", this.name(path))))
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports an internal contract violation as a bug diagnostic.
     *
     * @param span span of the source involved
     * @param message description that names no source value
     */
    void bug(@NotNull final Span span, @NotNull final String message) {
        if (this.reserve()) {
            this.diagnostics.bug(span, message);
        }
    }

    // ------------------------------------------------------------------------------------- configuration paths

    /**
     * Shortens a path for a message.
     *
     * @param path path of a key or section
     * @return the dotted path, cut to {@link #MAX_PATH} units with an ellipsis when longer
     */
    @NotNull
    static String shown(@NotNull final XiniPath path) {
        return path.isRoot() ? "root" : cut(path.toString());
    }

    /**
     * Cuts text to {@link #MAX_PATH} units without splitting a character.
     *
     * @param text the text
     * @return the text, or its start with an ellipsis when it is longer
     */
    @NotNull
    private static String cut(@NotNull final String text) {
        if (text.length() <= MAX_PATH) {
            return text;
        }
        final int end = Character.isHighSurrogate(text.charAt(MAX_PATH - 1)) ? MAX_PATH - 1 : MAX_PATH;
        return text.substring(0, end) + "...";
    }

    /**
     * Names a file without a module.
     *
     * @param file the file
     * @return the last part of its identity, which is the file name
     */
    @NotNull
    private static String named(@NotNull final ResourceId file) {
        final String text = file.toString();
        return bounded(text.substring(text.lastIndexOf('/') + 1));
    }

    /**
     * Names a file for a message by its last segment, never by the directories above it.
     *
     * @param file the file
     * @return the file name
     */
    @NotNull
    private static String shown(@NotNull final ResourceId file) {
        return named(file);
    }

    /**
     * Explains a mismatch between two types that are displayed alike because they contain two unit types, structures or
     * enumerations of one name from two files.
     *
     * <p>The two types are walked side by side, without recursion and up to the structural limit of a type, and the
     * first pair of such quantity atoms is named.
     *
     * @param expected the expected type
     * @param found the found type
     * @return the note, or {@code null} when no such pair exists
     */
    @Nullable
    static String declarations(@NotNull final CheckType expected, @NotNull final CheckType found) {
        final ArrayDeque<CheckType> pending = new ArrayDeque<>();
        pending.push(found);
        pending.push(expected);
        int visited = 0;
        while (!pending.isEmpty() && visited++ < CheckType.MAX_SIZE) {
            final CheckType left = pending.pop();
            final CheckType right = pending.pop();
            final XiniType atom = left.atom();
            final XiniType other = right.atom();
            final ResourceId wanted = declaringFile(left);
            final ResourceId got = declaringFile(right);
            if (atom != null && other != null && wanted != null && got != null && atom.name().equals(other.name())
                    && !wanted.equals(got)) {
                return "the expected `" + bounded(atom.name()) + "` is declared in `" + shown(wanted)
                        + "`, the found `" + bounded(atom.name()) + "` in `" + shown(got) + "`";
            }
            if (left.form() != right.form() || left.arguments().size() != right.arguments().size()) {
                continue;
            }
            for (int index = left.arguments().size() - 1; index >= 0; index--) {
                pending.push(right.arguments().get(index));
                pending.push(left.arguments().get(index));
            }
        }
        return null;
    }

    /**
     * Finds the file that declares the type of an atom.
     *
     * @param type the type
     * @return the file of a unit type, a structure or an enumeration, or {@code null} for any other type
     * @since 0.2.0
     */
    @Nullable
    private static ResourceId declaringFile(@NotNull final CheckType type) {
        if (type.origin() != null) {
            return type.origin();
        }
        return type.declaration() == null ? null : type.declaration().file();
    }

    /**
     * Adds a note to every type mismatch that will be reported for an expression.
     *
     * <p>The type of a key without a declared type comes from its value, which may stand in another file than the
     * reader expects.
     *
     * @param span span of the read
     * @param path path of the key
     * @param file file that defines the value
     * @param type display name of the type
     */
    void explainType(@NotNull final Span span, @NotNull final XiniPath path, @NotNull final ResourceId file,
                     @NotNull final String type) {
        this.notes.put(span, "`" + shown(file) + "` defines `" + shown(path) + "` as `" + type + "`");
    }

    /**
     * Reports {@code XINI2504}.
     *
     * @param span span of the read
     * @param path path of the key
     * @param file file that defines it
     * @param reason why the scripts of the file do not run, or {@code null} if it is unknown
     */
    void scriptDoesNotRun(@NotNull final Span span, @NotNull final XiniPath path, @NotNull final ResourceId file,
                          @Nullable final EffectiveScriptMode.Reason reason) {
        if (this.reserve()) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.SCRIPT_DOES_NOT_RUN,
                            XiniScriptCodes.SCRIPT_DOES_NOT_RUN.message(Arg.code("path", shown(path)),
                                    Arg.path("file", shown(file))))
                    .primary(this.mark(span), "this read needs the script to run");
            final String text = reason == null ? null : reasonText(reason);
            if (text != null) {
                builder.note(text);
            }
            this.emit(builder.build());
        }
    }

    /**
     * Names the reason why scripts do not run, in the words that the report at the header uses.
     *
     * @param reason the reason
     * @return literal text, or {@code null} if scripts run
     */
    @Nullable
    private static String reasonText(@NotNull final EffectiveScriptMode.Reason reason) {
        return switch (reason) {
            case HEADER_SILENT -> "the header has no valid `#scripts` directive";
            case HEADER_REQUESTS_DENY -> "the header requests `deny`";
            case HEADER_REQUESTS_TEXT -> "the header requests `text`";
            case HOST_GRANTS_DENY -> "the host grants `deny`";
            case HOST_GRANTS_TEXT -> "the host grants `text`";
            case ALLOWED -> null;
        };
    }

    /**
     * Reports {@code XINI2618} for a function that is mentioned but not called.
     *
     * @param span span of the path
     */
    void mutFunctionValue(@NotNull final Span span) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.MUT_FN_VALUE,
                            XiniScriptCodes.MUT_FN_VALUE.message())
                    .primary(this.mark(span), null).help("call it where the change belongs").build());
        }
    }

    /**
     * Reports {@code XINI2601}.
     *
     * @param span span of the assigned place
     */
    void writeOutsideMutFunction(@NotNull final Span span) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.WRITE_OUTSIDE_MUT_FN,
                            XiniScriptCodes.WRITE_OUTSIDE_MUT_FN.message())
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports {@code XINI2602}.
     *
     * @param span span of the path
     * @param path path of the function
     * @param context what the calling body is, with its article
     */
    void mutFunctionCall(@NotNull final Span span, @NotNull final XiniPath path, @NotNull final String context) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.MUT_FN_CALL,
                            XiniScriptCodes.MUT_FN_CALL.message(Arg.code("path", shown(path)),
                                    Arg.text("context", context)))
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports {@code XINI2609}.
     *
     * @param span span of the assigned place or of the called path
     */
    void effectInClosure(@NotNull final Span span) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.CLOSURE_WRITE,
                            XiniScriptCodes.CLOSURE_WRITE.message())
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports {@code XINI2603}.
     *
     * @param span span of the assigned place
     * @param path path of the key
     */
    void readOnlyWrite(@NotNull final Span span, @NotNull final XiniPath path) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.WRITE_READ_ONLY,
                            XiniScriptCodes.WRITE_READ_ONLY.message(Arg.code("path", shown(path))))
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports {@code XINI2604}.
     *
     * @param span span of the assigned place
     * @param path path of the key
     * @param file file that made the key {@code final}
     * @param module the {@code #module} name of that file, or {@code null} for a file without one, which is then named
     *         by the last part of its identity
     */
    void finalWrite(@NotNull final Span span, @NotNull final XiniPath path,
                    @NotNull final ResourceId file, @Nullable final String module) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.WRITE_FINAL,
                            XiniScriptCodes.WRITE_FINAL.message(Arg.code("path", shown(path)),
                                    Arg.code("module", module != null ? bounded(module) : named(file))))
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports {@code XINI2605}.
     *
     * @param span span of the assigned place
     * @param path what the place names
     * @param kind what it is, without an article
     */
    void notWritable(@NotNull final Span span, @NotNull final String path, @NotNull final String kind) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.NOT_WRITABLE,
                            XiniScriptCodes.NOT_WRITABLE.message(Arg.code("path", path), Arg.text("kind", kind)))
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports {@code XINI2606}.
     *
     * @param span span of the assigned value
     * @param path path of the key
     * @param expected display name of the type of the key
     * @param found display name of the type of the value
     * @param repair how to repair the value, or {@code null}; a secret script gets the help only
     */
    void writtenType(@NotNull final Span span, @NotNull final XiniPath path, @NotNull final String expected,
                     @NotNull final String found, @Nullable final Repair repair) {
        if (this.reserve()) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.WRITE_TYPE,
                            XiniScriptCodes.WRITE_TYPE.message(Arg.type("found", found),
                                    Arg.code("path", shown(path)), Arg.type("expected", expected)))
                    .primary(this.mark(span), null);
            this.explain(builder, repair);
            this.emit(builder.build());
        }
    }

    /**
     * Reports {@code XINI2318}.
     *
     * @param span span of the value of the check
     * @param type display name of its type
     */
    void checkResult(@NotNull final Span span, @NotNull final String type) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.CHECK_RESULT,
                            XiniScriptCodes.CHECK_RESULT.message(Arg.type("type", type)))
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports {@code XINI2317}.
     *
     * @param span span of the expression
     * @param action what the constant does
     */
    void notConstant(@NotNull final Span span, @NotNull final String action) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.NOT_CONSTANT,
                            XiniScriptCodes.NOT_CONSTANT.message(Arg.text("action", action)))
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports {@code XINI1312} for a read of a deprecated key.
     *
     * @param span span of the read
     * @param path path of the key
     * @param message the author's message, empty if there is none that can be read
     */
    void deprecatedRead(@NotNull final Span span, @NotNull final XiniPath path, @NotNull final String message) {
        if (this.diagnostics.isEnabled(XiniModifierCodes.DEPRECATED_OVERRIDE, span) && this.reserveWarning()) {
            this.emit(Diagnostic.builder(XiniModifierCodes.DEPRECATED_OVERRIDE,
                            XiniModifierCodes.DEPRECATED_OVERRIDE.message(Arg.code("path", shown(path)),
                                    Arg.text("message", message.isEmpty() ? "no message given" : cut(message))))
                    .primary(this.mark(span), "read here").tag(DiagnosticTag.DEPRECATED).build());
        }
    }

    /**
     * Reports {@code XINI2511}.
     *
     * @param span span of the read
     * @param path path of the key
     */
    void undeclaredRead(@NotNull final Span span, @NotNull final XiniPath path) {
        if (this.diagnostics.isEnabled(XiniScriptCodes.UNDECLARED_KEY_READ, span) && this.reserveWarning()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.UNDECLARED_KEY_READ,
                            XiniScriptCodes.UNDECLARED_KEY_READ.message(Arg.code("path", shown(path))))
                    .primary(this.mark(span), null).build());
        }
    }

    // ------------------------------------------------------------------------------- host functions, capabilities

    /**
     * Reports {@code XINI2616}.
     *
     * @param span span of the path
     * @param name name of the host function
     * @param help a declared function to call instead, or {@code null}; left out in a secret script
     */
    void hostFunctionNotDeclared(@NotNull final Span span, @NotNull final String name, @Nullable final String help) {
        if (this.reserve()) {
            final String shown = bounded(name);
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.HOST_FUNCTION_NOT_DECLARED,
                            XiniScriptCodes.HOST_FUNCTION_NOT_DECLARED.message(Arg.code("name", shown),
                                    Arg.code("item", "extern fn " + shown + "(...)")))
                    .primary(this.mark(span), null);
            if (help != null && !this.masked) {
                builder.help(help);
            }
            this.emit(builder.build());
        }
    }

    /**
     * Reports {@code XINI2619}.
     *
     * @param span span of the capability's name in the path
     * @param capability name of the capability
     */
    void capabilityNotDeclared(@NotNull final Span span, @NotNull final String capability) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.CAPABILITY_NOT_DECLARED,
                            XiniScriptCodes.CAPABILITY_NOT_DECLARED.message(Arg.code("name", capability),
                                    Arg.code("item", "extern " + capability + ";")))
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * Reports {@code XINI2614}.
     *
     * <p>The message does not quote the argument, because a literal of a secret script is a part of the secret.
     *
     * @param span span of the argument
     */
    void variableNotDeclared(@NotNull final Span span) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.VARIABLE_NOT_DECLARED,
                    XiniScriptCodes.VARIABLE_NOT_DECLARED.message()).primary(this.mark(span), null).build());
        }
    }

    // ------------------------------------------------------------------------------------------- unit literals

    /**
     * Reports {@code XINI2211}.
     *
     * <p>In a secret script the unit names are masked and no help is given, because a suggestion would tell what the
     * literal spells.
     *
     * @param span span of the literal
     * @param unit the unit name that no quantity type in scope declares with the names before it
     * @param before the first unit name of the literal when some quantity type declares {@code unit}, but none of
     *         them declares it with the names before it, or an empty text when more than one name stands before it;
     *         {@code null} when no type declares {@code unit} at all
     * @param help how to repair the literal, or {@code null}
     */
    void unknownUnit(@NotNull final Span span, @NotNull final String unit, @Nullable final String before,
                     @Nullable final String help) {
        if (this.reserve()) {
            final String shown = "`" + this.quoted(unit) + "`";
            final String what = (before == null ? "unit " + shown
                    : "quantity type that declares " + (before.isEmpty() ? shown + " together with the units before it"
                    : "both `" + this.quoted(before) + "` and " + shown)) + " in scope";
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.UNKNOWN_UNIT,
                            XiniScriptCodes.UNKNOWN_UNIT.message(Arg.text("what", what)))
                    .primary(this.mark(span), null);
            if (help != null && !this.masked) {
                builder.help(help);
            }
            this.emit(builder.build());
        }
    }

    /**
     * Reports {@code XINI2211} for the constructor form {@code M::u(e)} whose quantity type declares no unit
     * {@code u}.
     *
     * @param span span of the unit name
     * @param unit the unit name, masked in a secret script
     * @param type display name of the quantity type
     */
    void unitNotInType(@NotNull final Span span, @NotNull final String unit, @NotNull final String type) {
        if (this.reserve()) {
            this.emit(Diagnostic.builder(XiniScriptCodes.UNKNOWN_UNIT,
                            XiniScriptCodes.UNKNOWN_UNIT.message(Arg.text("what",
                                    "unit `" + this.quoted(unit) + "` in `" + bounded(type) + "`")))
                    .primary(this.mark(span), null).build());
        }
    }

    /**
     * One quantity type that a unit literal could have, for {@code XINI2212}.
     *
     * @param name display name of the type
     * @param spelling how the file writes the type
     * @param file the declaring file, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Candidate(@NotNull String name, @NotNull String spelling, @Nullable ResourceId file) {
    }

    /**
     * Reports {@code XINI2212}.
     *
     * <p>Each of the two types gets a note that names its declaring file, so that two types of one name are told
     * apart, and the help writes each one as the file spells it.
     *
     * @param span span of the literal
     * @param unit the first unit name of the literal
     * @param first the first quantity type in scope that declares every unit name
     * @param second the second one
     */
    void ambiguousUnit(@NotNull final Span span, @NotNull final String unit, @NotNull final Candidate first,
                       @NotNull final Candidate second) {
        this.ambiguousUnit(span, unit, first, second, "...");
    }

    /**
     * Reports {@code XINI2212} with the counted value that the help writes into each unit constructor.
     *
     * <p>In a secret script the unit name and the argument are masked.
     *
     * @param span span of the expression
     * @param unit the unit name
     * @param first the first quantity type in scope that declares the name
     * @param second the second one
     * @param argument the source text of the counted value, or {@code ...}
     */
    void ambiguousUnit(@NotNull final Span span, @NotNull final String unit, @NotNull final Candidate first,
                       @NotNull final Candidate second, @NotNull final String argument) {
        if (this.reserve()) {
            final String shown = this.quoted(unit);
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.AMBIGUOUS_UNIT,
                            XiniScriptCodes.AMBIGUOUS_UNIT.message(Arg.code("unit", shown),
                                    Arg.type("a", first.name()), Arg.type("b", second.name())))
                    .primary(this.mark(span), null);
            for (final Candidate candidate : List.of(first, second)) {
                if (candidate.file() != null) {
                    builder.note("`" + bounded(candidate.name()) + "` is declared in `" + shown(candidate.file())
                            + "`");
                }
            }
            final String counted = argument.equals("...") ? argument : this.quoted(argument);
            this.emit(builder.help("write `" + first.spelling() + "::" + shown + "(" + counted + ")`, `"
                    + second.spelling() + "::" + shown + "(" + counted + ")` or annotate the type").build());
        }
    }

    /**
     * Reports {@code XINI2324}.
     *
     * <p>In a secret script the text is masked and the reason is a generic one, because which rule failed tells
     * something about the spelling of the literal.
     *
     * @param span span of the literal
     * @param text the literal text, a leading minus included
     * @param type display name of the quantity type, {@code duration} or {@code size}
     * @param reason the rule that the literal breaks
     * @param help what to write instead, or {@code null} for no help
     */
    void malformedUnitLiteral(@NotNull final Span span, @NotNull final String text, @NotNull final String type,
                              @NotNull final String reason, @Nullable final String help) {
        if (this.reserve()) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.MALFORMED_UNIT_LITERAL,
                            XiniScriptCodes.MALFORMED_UNIT_LITERAL.message(Arg.code("text", this.quoted(text)),
                                    Arg.type("type", type),
                                    Arg.text("reason", this.masked ? MALFORMED_UNIT_REASON : reason)))
                    .primary(this.mark(span), null);
            this.emit((help == null || this.masked ? builder : builder.help(help)).build());
        }
    }

    /**
     * An expression that did not parse.
     *
     * @param span span of the expression
     * @param block whether it is a block
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Damage(@NotNull Span span, boolean block) {
    }
}
