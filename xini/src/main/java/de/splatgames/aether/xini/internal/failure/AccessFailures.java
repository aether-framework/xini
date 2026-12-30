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

package de.splatgames.aether.xini.internal.failure;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.EditDistance;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.diagnostic.XiniAccessCodes;
import de.splatgames.aether.xini.internal.read.EntryRead;
import de.splatgames.aether.xini.internal.read.ReadOutcome;
import de.splatgames.aether.xini.internal.read.SnapshotReads;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.header.EffectiveScriptMode;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Builds bounded, value-free diagnostics for failed configuration reads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AccessFailures {

    /**
     * Help for a computed key whose file keeps its script text.
     */
    @NotNull
    private static final String SCRIPT_TEXT_HELP = "the source is available through `getScriptText`";

    /**
     * Length after which the note on a key chain names no further key; a chain holds up to 1024 paths.
     */
    private static final int CHAIN_NOTE_LIMIT = 480;

    /**
     * Maximum paths considered for a missing-key suggestion.
     */
    public static final int MAX_CANDIDATES = 4_096;

    /**
     * Prevents construction of the static diagnostic factory.
     *
     * @throws AssertionError always
     */
    private AccessFailures() {
        throw new AssertionError("no instances");
    }

    /**
     * Finds the nearest valued key among a bounded snapshot prefix.
     *
     * @param snapshot snapshot whose paths are considered in order
     * @param path missing path
     * @return a similar canonical path, or {@code null}
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static String suggestion(@NotNull final XiniResolvedSnapshot snapshot, @NotNull final XiniPath path) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(path, "path");
        if (path.isRoot()) {
            return null;
        }
        final List<String> candidates = new ArrayList<>();
        final List<XiniPath> paths = snapshot.paths();
        final int limit = Math.min(MAX_CANDIDATES, paths.size());
        for (int index = 0; index < limit; index++) {
            final XiniPath candidate = paths.get(index);
            final ResolvedEntry entry = snapshot.find(candidate);
            if (entry != null && entry.value() != null) {
                candidates.add(candidate.toString());
            }
        }
        return EditDistance.bestMatch(path.toString(), candidates);
    }

    /**
     * Builds the failure for an absent valued key on the root view.
     *
     * @param state published state
     * @param path requested absolute path
     * @param operation accessor name
     * @param section whether the path names a section
     * @param suggestion similar absolute key or null
     * @return a new failure with one error
     * @throws NullPointerException if a non-null argument is {@code null}
     */
    @NotNull
    public static Failure missingKey(@NotNull final PublishedState state, @NotNull final XiniPath path,
                                     @NotNull final String operation, final boolean section,
                                     @Nullable final String suggestion) {
        return missingKey(state, XiniPath.root(), path, operation, section, suggestion);
    }

    /**
     * Builds the failure for an absent valued key on a section view.
     *
     * @param state published state
     * @param base absolute path of the view
     * @param path requested absolute path
     * @param operation accessor name
     * @param section whether the path names a section
     * @param suggestion similar absolute key or null
     * @return a new failure with one error
     * @throws NullPointerException if a non-null argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is outside {@code base}
     */
    @NotNull
    public static Failure missingKey(@NotNull final PublishedState state, @NotNull final XiniPath base,
                                     @NotNull final XiniPath path, @NotNull final String operation,
                                     final boolean section, @Nullable final String suggestion) {
        Objects.requireNonNull(state, "state");
        return Failure.of(DiagnosticList.of(List.of(missingKeyDiagnostic(
                state, base, path, operation, section, suggestion))), state.plan());
    }

    /**
     * Builds the reusable diagnostic for an absent valued key.
     *
     * @param state published state
     * @param base absolute path of the view
     * @param path requested absolute path
     * @param operation accessor name or complete binding operation
     * @param section whether the path names a section
     * @param suggestion similar absolute key or null
     * @return one error diagnostic
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is outside {@code base}
     */
    @NotNull
    public static Diagnostic missingKeyDiagnostic(@NotNull final PublishedState state, @NotNull final XiniPath base,
                                     @NotNull final XiniPath path, @NotNull final String operation,
                                     final boolean section, @Nullable final String suggestion) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(operation, "operation");
        validatePath(base, path, true);
        final String display = Bounded.head(path.toString());
        final Diagnostic.Builder builder = Diagnostic.builder(XiniAccessCodes.KEY_MISSING,
                        XiniAccessCodes.KEY_MISSING.message(Arg.code("key", display)))
                .note(readBy(base, path, operation));
        final Diagnostic.Builder withSection = section ? builder.note('`' + display + "` is a section") : builder;
        final Diagnostic.Builder withOwnPath;
        if (!path.equals(base)) {
            withOwnPath = withSection;
        } else if (base.isRoot()) {
            withOwnPath = withSection.note("the empty path names the configuration itself");
        } else {
            withOwnPath = withSection.note("the empty path names the section itself; read the value at `"
                    + Bounded.head(base.toString()) + "` through its parent");
        }
        final Diagnostic.Builder complete;
        if (suggestion == null) {
            complete = withOwnPath;
        } else {
            final ResolvedEntry entry = Objects.requireNonNull(
                    state.snapshot().find(XiniPath.parse(suggestion)), "suggested entry");
            complete = withOwnPath.help("a key with a similar name exists: `" + Bounded.head(suggestion) + "` ("
                    + Bounded.tail(entry.origin().toString()) + ')');
        }
        return complete.build();
    }

    /**
     * Builds the failure for a value that cannot satisfy a typed read on the root view.
     *
     * @param state published state
     * @param entry resolved entry that supplied the value, or {@code null} for an in-memory insertion
     * @param path requested absolute path
     * @param operation accessor name
     * @param fault value-free conversion fault
     * @return a new failure with one positioned error
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code fault} is not a type-conversion failure
     */
    @NotNull
    public static Failure typeFault(@NotNull final PublishedState state, @Nullable final ResolvedEntry entry,
                                    @NotNull final XiniPath path, @NotNull final String operation,
                                    @NotNull final ReadOutcome.Fault<?> fault) {
        return typeFault(state, entry, XiniPath.root(), path, operation, fault);
    }

    /**
     * Builds the failure for a value that cannot satisfy a typed read on a section view.
     *
     * @param state published state
     * @param entry resolved entry that supplied the value, or {@code null} for an in-memory insertion
     * @param base absolute path of the view
     * @param path requested absolute path
     * @param operation accessor name
     * @param fault value-free conversion fault
     * @return a new failure with one positioned error
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is outside {@code base}, or {@code fault} is not a
     *                                  type-conversion failure
     */
    @NotNull
    public static Failure typeFault(@NotNull final PublishedState state, @Nullable final ResolvedEntry entry,
                                    @NotNull final XiniPath base, @NotNull final XiniPath path,
                                    @NotNull final String operation, @NotNull final ReadOutcome.Fault<?> fault) {
        Objects.requireNonNull(state, "state");
        return Failure.of(DiagnosticList.of(List.of(typeFaultDiagnostic(
                state, entry, base, path, operation, fault))), state.plan());
    }

    /**
     * Builds the reusable positioned diagnostic for a typed conversion fault.
     *
     * @param state published state
     * @param entry resolved entry that supplied the value, or {@code null} for an in-memory insertion
     * @param base absolute path of the view
     * @param path requested absolute path
     * @param operation accessor name or complete binding operation
     * @param fault value-free conversion fault
     * @return one positioned error diagnostic
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the path or fault kind is invalid
     */
    @NotNull
    public static Diagnostic typeFaultDiagnostic(@NotNull final PublishedState state,
                                                 @Nullable final ResolvedEntry entry,
                                    @NotNull final XiniPath base, @NotNull final XiniPath path,
                                    @NotNull final String operation, @NotNull final ReadOutcome.Fault<?> fault) {
        return typeFaultDiagnostic(state, entry, null, base, path, operation, fault, false);
    }

    /**
     * Builds the positioned diagnostic for a typed conversion fault met while binding a record.
     *
     * <p>It equals {@link #typeFaultDiagnostic(PublishedState, ResolvedEntry, XiniPath, XiniPath, String,
     * ReadOutcome.Fault)} except for an enum spelling that the lenient rule would match: binding has no lenient
     * accessor, so the help names the binding option that applies the rule.
     *
     * @param state published state
     * @param entry resolved entry that supplied the value, or {@code null} for an in-memory insertion
     * @param base absolute path of the view
     * @param path requested absolute path
     * @param operation complete binding operation
     * @param fault value-free conversion fault
     * @return one positioned error diagnostic
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the path or fault kind is invalid
     * @since 0.2.0
     */
    @NotNull
    public static Diagnostic bindingFaultDiagnostic(@NotNull final PublishedState state,
                                                    @Nullable final ResolvedEntry entry,
                                                    @NotNull final XiniPath base, @NotNull final XiniPath path,
                                                    @NotNull final String operation,
                                                    @NotNull final ReadOutcome.Fault<?> fault) {
        return typeFaultDiagnostic(state, entry, null, base, path, operation, fault, true);
    }

    /**
     * Builds the failure for the result of a function call that cannot satisfy a typed read.
     *
     * @param state published state
     * @param path absolute path of the function
     * @param resource the file that defines the function
     * @param operation accessor name
     * @param fault value-free conversion fault
     * @return a new failure with one error that names the defining file
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code fault} is not a type-conversion failure
     */
    @NotNull
    public static Failure resultFault(@NotNull final PublishedState state, @NotNull final XiniPath path,
                                      @NotNull final ResourceId resource, @NotNull final String operation,
                                      @NotNull final ReadOutcome.Fault<?> fault) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(resource, "resource");
        final String origin = "the value is the result of a function defined in " + definingFile(state, resource);
        return Failure.of(DiagnosticList.of(List.of(typeFaultDiagnostic(
                state, null, origin, XiniPath.root(), path, operation, fault, false))), state.plan());
    }

    /**
     * Builds the diagnostic of a typed conversion fault.
     *
     * @param state published state
     * @param entry resolved entry that supplied the value, or {@code null} for a value without a file position
     * @param origin note that says where a value without an entry came from, or {@code null} for an in-memory
     *               insertion
     * @param base absolute path of the view
     * @param path requested absolute path
     * @param operation accessor name or complete binding operation
     * @param fault value-free conversion fault
     * @param binding whether a record binding met the fault, which words the help of an enum spelling differently
     * @return one error diagnostic
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the path or fault kind is invalid
     */
    @NotNull
    private static Diagnostic typeFaultDiagnostic(@NotNull final PublishedState state,
                                                  @Nullable final ResolvedEntry entry,
                                                  @Nullable final String origin,
                                                  @NotNull final XiniPath base, @NotNull final XiniPath path,
                                                  @NotNull final String operation,
                                                  @NotNull final ReadOutcome.Fault<?> fault,
                                                  final boolean binding) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(fault, "fault");
        validatePath(base, path, true);
        final String display = Bounded.head(path.toString());
        final String expected = Bounded.head(fault.expected());
        final String found = Bounded.head(fault.found());
        final Diagnostic.Builder builder = switch (fault.code()) {
            case TYPE_MISMATCH -> Diagnostic.builder(fault.code(), fault.code().message(
                    Arg.code("key", display), Arg.type("found", found), Arg.type("expected", expected)));
            case NOT_REPRESENTABLE, NOT_LENIENT, ENUM_CONSTANT_UNKNOWN -> Diagnostic.builder(fault.code(),
                    fault.code().message(Arg.code("key", display), Arg.type("expected", expected)));
            case KEY_MISSING, SCRIPT_DENIED, NOT_A_FUNCTION, CALL_ARGUMENTS, NOT_COMPUTED, WRITE_NOT_ALLOWED,
                 REPORT_LIMIT_REACHED, INTERNAL_ERROR, SIGNATURE_CHANGED, CANCELLED ->
                    throw new IllegalArgumentException("not a type fault: " + fault.code());
        };
        final Diagnostic.Builder positioned;
        if (entry == null) {
            positioned = builder.note(readBy(base, path, operation))
                    .note(origin == null ? "the value was set in memory and is not saved yet" : origin);
        } else {
            final Span span = entry.winner().declaration().valueSpan() == null
                    ? entry.winner().declaration().keySpan() : entry.winner().declaration().valueSpan();
            positioned = builder.primary(span, null).note(readBy(base, path, operation));
        }
        final Diagnostic.Builder atBuilder = fault.at().isEmpty()
                ? positioned : positioned.note("at `" + Bounded.head(fault.at()) + "`");
        final String encodedDetail = fault.detail();
        final int separator = encodedDetail == null ? -1 : encodedDetail.indexOf('\u001f');
        final String detail = separator < 0 ? encodedDetail : encodedDetail.substring(0, separator);
        final String listing = separator < 0 ? null : encodedDetail.substring(separator + 1);
        final Diagnostic.Builder detailBuilder = detail == null || detail.isEmpty()
                ? atBuilder : atBuilder.note(detail);
        final Diagnostic.Builder listingBuilder = listing == null
                ? detailBuilder : detailBuilder.help("constants: " + listing);
        final Diagnostic.Builder complete;
        if (!fault.lenientReads()) {
            complete = listingBuilder;
        } else if (binding && fault.code() == XiniAccessCodes.ENUM_CONSTANT_UNKNOWN) {
            complete = listingBuilder.help("`BindOptions.relaxedEnums()` accepts this spelling");
        } else {
            complete = listingBuilder.help("the lenient accessor reads this value: `lenient()`");
        }
        final String advice = quantityHelp(state, path, fault);
        return (advice == null ? complete : complete.help(advice)).build();
    }

    /**
     * Words the help of a fault that involves a quantity.
     *
     * <p>The help for text quotes the text, so it is given only if the value at the path is plain text now. The type it
     * names is the first declared one that can read that text.
     *
     * @param state published state
     * @param path absolute path of the value
     * @param fault fault that carries the advice
     * @return help text, or {@code null} when there is nothing to advise
     */
    @Nullable
    private static String quantityHelp(@NotNull final PublishedState state, @NotNull final XiniPath path,
                                       @NotNull final ReadOutcome.Fault<?> fault) {
        if (fault.advice() == ReadOutcome.QuantityAdvice.COUNT) {
            return "read it with `getQuantity(path).count()`";
        }
        if (fault.advice() == ReadOutcome.QuantityAdvice.ELEMENT_COUNT) {
            return "read the elements as `XiniQuantity` and take `count()` of each";
        }
        if (fault.advice() != ReadOutcome.QuantityAdvice.DECLARE || !fault.at().isEmpty() || path.isRoot()) {
            return null;
        }
        final EntryRead read = state.read(path);
        if (read.kind() != EntryRead.Kind.VALUE || !(read.value() instanceof final XiniValue.Text text)) {
            return null;
        }
        for (final XiniType type : state.declaredQuantities().types()) {
            if (XiniQuantity.tryParse(type, text.value()) != null) {
                final String lenient = "read it with `lenient().getQuantity(path, type)`";
                return read.isIniLevel() ? lenient
                        : "declare the key as `" + Bounded.head(XiniPath.of(path.last()).toString()) + ": "
                                + Bounded.head(type.name()) + " = " + Bounded.head(text.value()) + "`, or " + lenient;
            }
        }
        return null;
    }

    /**
     * Builds the failure for a key that is used as a function but is none, or a function read as a value.
     *
     * @param state published state
     * @param path requested absolute path
     * @return a new failure with {@code XINI5005}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Failure notAFunction(@NotNull final PublishedState state, @NotNull final XiniPath path) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(path, "path");
        final Diagnostic diagnostic = Diagnostic.builder(XiniAccessCodes.NOT_A_FUNCTION,
                XiniAccessCodes.NOT_A_FUNCTION.message(Arg.code("path", Bounded.head(path.toString())))).build();
        return Failure.of(DiagnosticList.of(List.of(diagnostic)), state.plan());
    }

    /**
     * Builds the failure for a call through a handle whose function now has another signature.
     *
     * @param state published state
     * @param path absolute path of the function
     * @param before the signature the handle was made for, as declaration-like text without names or values
     * @param now the signature the function has now, in the same form
     * @return a new failure with {@code XINI5013}
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @NotNull
    public static Failure signatureChanged(@NotNull final PublishedState state, @NotNull final XiniPath path,
                                           @NotNull final String before, @NotNull final String now) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(now, "now");
        final Diagnostic diagnostic = Diagnostic.builder(XiniAccessCodes.SIGNATURE_CHANGED,
                XiniAccessCodes.SIGNATURE_CHANGED.message(Arg.code("path", Bounded.head(path.toString())),
                        Arg.code("old", Bounded.head(before)), Arg.code("new", Bounded.head(now))))
                .help("get a current handle with `renew()` or `function(path)`").build();
        return Failure.of(DiagnosticList.of(List.of(diagnostic)), state.plan());
    }

    /**
     * Builds the failure for a call whose arguments do not fit the function.
     *
     * @param state published state
     * @param detail the complete sentence, naming the function, counts, indexes and types only, never a value
     * @return a new failure with {@code XINI5006}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Failure callArguments(@NotNull final PublishedState state, @NotNull final String detail) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(detail, "detail");
        final Diagnostic diagnostic = Diagnostic.builder(XiniAccessCodes.CALL_ARGUMENTS,
                XiniAccessCodes.CALL_ARGUMENTS.message(Arg.text("detail", detail))).build();
        return Failure.of(DiagnosticList.of(List.of(diagnostic)), state.plan());
    }

    /**
     * Builds the failure of a load, reload or save that was cancelled.
     *
     * <p>A cancellation has no source position, so the plan renders over an empty source map.
     *
     * @return a new failure with {@code XINI5014}
     * @since 0.2.0
     */
    @NotNull
    public static Failure cancelled() {
        final Diagnostic diagnostic = Diagnostic.builder(XiniAccessCodes.CANCELLED, XiniAccessCodes.CANCELLED.message())
                .build();
        return Failure.of(DiagnosticList.of(List.of(diagnostic)), RenderPlan.human(SourceMap.create()));
    }

    /**
     * Builds the failure for a call that ended in a fault of the host's executor.
     *
     * <p>The fault's own message is never shown: it may carry anything the executor knew.
     *
     * @param state published state
     * @param path absolute path of the function
     * @return a new failure with {@code XINI5011}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Failure executorFault(@NotNull final PublishedState state, @NotNull final XiniPath path) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(path, "path");
        final Diagnostic diagnostic = Diagnostic.builder(XiniAccessCodes.INTERNAL_ERROR,
                        XiniAccessCodes.INTERNAL_ERROR.message())
                .note("the executor of the host failed while calling `" + Bounded.head(path.toString()) + '`')
                .build();
        return Failure.of(DiagnosticList.of(List.of(diagnostic)), state.plan());
    }

    /**
     * Builds the script failure of a function that returned {@code Err(e)}.
     *
     * @param path absolute path of the function
     * @param error the revealed error value
     * @param secret whether the function is secret; its error value and message are then masked
     * @return a failure of kind {@link ScriptFailure.Kind#RETURNED_ERROR} with code {@code XINI3025}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ScriptFailure returnedError(@NotNull final XiniPath path, @NotNull final XiniValue error,
                                              final boolean secret) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(error, "error");
        final String shown = secret ? "***" : Bounded.head(error.text());
        final Diagnostic diagnostic = Diagnostic.builder(XiniRuntimeCodes.RETURNED_ERROR,
                XiniRuntimeCodes.RETURNED_ERROR.message(Arg.path("path", Bounded.head(path.toString())),
                        Arg.text("error", shown))).build();
        final XiniValue value = secret && !(error instanceof XiniValue.Secret) ? XiniValue.secret(error) : error;
        return ScriptFailure.of(XiniRuntimeCodes.RETURNED_ERROR, diagnostic).withErrorValue(value);
    }

    /**
     * Builds the failure for a writing function that may not write.
     *
     * @param state published state
     * @param path absolute path of the function
     * @param reason why it may not write, without any value
     * @return a new failure with {@code XINI5009}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Failure writeNotAllowed(@NotNull final PublishedState state, @NotNull final XiniPath path,
                                          @NotNull final String reason) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(reason, "reason");
        final Diagnostic diagnostic = Diagnostic.builder(XiniAccessCodes.WRITE_NOT_ALLOWED,
                XiniAccessCodes.WRITE_NOT_ALLOWED.message(Arg.code("path", Bounded.head(path.toString())),
                        Arg.text("reason", reason))).build();
        return Failure.of(DiagnosticList.of(List.of(diagnostic)), state.plan());
    }

    /**
     * Builds the failure for an attempt to replace a plain value as a computed expression.
     *
     * @param state published state
     * @param path requested absolute path
     * @return a new failure with {@code XINI5008}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Failure notComputed(@NotNull final PublishedState state, @NotNull final XiniPath path) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(path, "path");
        final Diagnostic.Builder builder = Diagnostic.builder(XiniAccessCodes.NOT_COMPUTED,
                XiniAccessCodes.NOT_COMPUTED.message(Arg.path("path", Bounded.head(path.toString()))));
        final ResolvedEntry entry = state.snapshot().find(path);
        final Diagnostic diagnostic;
        if (entry == null) {
            diagnostic = builder.build();
        } else {
            final Span span = entry.winner().declaration().valueSpan() == null
                    ? entry.winner().declaration().keySpan() : entry.winner().declaration().valueSpan();
            diagnostic = builder.primary(span, null).build();
        }
        return Failure.of(DiagnosticList.of(List.of(diagnostic)), state.plan());
    }

    /**
     * Builds the failure for a computed key whose script evaluated to {@code None}.
     *
     * <p>The key exists, so the failure is that of a key without a value, with a note that says why.
     *
     * @param state published state
     * @param base absolute path of the view
     * @param path requested absolute path
     * @param operation accessor name
     * @return a new failure with {@code XINI5000}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is outside {@code base}
     */
    @NotNull
    public static Failure computedNone(@NotNull final PublishedState state, @NotNull final XiniPath base,
                                       @NotNull final XiniPath path, @NotNull final String operation) {
        return Failure.of(DiagnosticList.of(List.of(computedNoneDiagnostic(state, base, path, operation))),
                state.plan());
    }

    /**
     * Builds the diagnostic for a computed key whose script evaluated to {@code None}.
     *
     * <p>Binding collects it among the problems of a record; {@link #computedNone} wraps it into a failure.
     *
     * @param state published state
     * @param base absolute path of the view
     * @param path requested absolute path
     * @param operation accessor name
     * @return a new {@code XINI5000} diagnostic with a note that the computed value is {@code None}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is outside {@code base}
     */
    @NotNull
    public static Diagnostic computedNoneDiagnostic(@NotNull final PublishedState state,
                                                    @NotNull final XiniPath base, @NotNull final XiniPath path,
                                                    @NotNull final String operation) {
        return missingKeyDiagnostic(state, base, path, operation, false, null).toBuilder()
                .note("the computed value is None")
                .build();
    }

    /**
     * Builds the failure for a computed key whose script failed.
     *
     * <p>The diagnostic is the one of the script failure, which is already redacted for a secret key, with a note on
     * the chain of computed keys, outermost first, and a note on the read. Both notes name paths only.
     *
     * @param state published state
     * @param base absolute path of the view
     * @param path requested absolute path
     * @param operation accessor name
     * @param failure the failure of the script
     * @return a new failure whose first error is the trap
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is outside {@code base}
     */
    @NotNull
    public static Failure scriptFailed(@NotNull final PublishedState state, @NotNull final XiniPath base,
                                       @NotNull final XiniPath path, @NotNull final String operation,
                                       @NotNull final ScriptFailure failure) {
        return Failure.of(DiagnosticList.of(List.of(scriptFailedDiagnostic(state, base, path, operation, failure))),
                state.plan());
    }

    /**
     * Builds the diagnostic for a computed key whose script failed.
     *
     * <p>Binding collects it among the problems of a record; {@link #scriptFailed} wraps it into a failure. The
     * diagnostic is the one of the script failure, already redacted for a secret key, with a note on the chain of
     * computed keys and a note on the read.
     *
     * @param state published state
     * @param base absolute path of the view
     * @param path requested absolute path
     * @param operation accessor name
     * @param failure the failure of the script
     * @return a new diagnostic whose code is the trap's
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is outside {@code base}
     */
    @NotNull
    public static Diagnostic scriptFailedDiagnostic(@NotNull final PublishedState state, @NotNull final XiniPath base,
                                                    @NotNull final XiniPath path, @NotNull final String operation,
                                                    @NotNull final ScriptFailure failure) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(failure, "failure");
        validatePath(base, path, true);
        final List<XiniPath> chain = failure.keyChain().isEmpty() ? List.of(path) : failure.keyChain();
        final StringBuilder keys = new StringBuilder("while evaluating ");
        for (int index = 0; index < chain.size(); index++) {
            if (index > 0) {
                keys.append(" -> ");
            }
            if (keys.length() > CHAIN_NOTE_LIMIT) {
                keys.append("...");
                break;
            }
            keys.append(Bounded.head(chain.get(index).toString()));
        }
        return state.scripts().marked(failure.diagnostic()).toBuilder()
                .note(keys.toString())
                .note(readBy(base, path, operation))
                .build();
    }

    /**
     * Builds the failure for a computed key whose scripts report an error.
     *
     * @param state published state
     * @param base absolute path of the view
     * @param path requested absolute path
     * @param operation accessor name
     * @param error the first error of the scripts
     * @return a new failure whose first error is the error of the scripts
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is outside {@code base}
     */
    @NotNull
    public static Failure scriptBroken(@NotNull final PublishedState state, @NotNull final XiniPath base,
                                       @NotNull final XiniPath path, @NotNull final String operation,
                                       @NotNull final Diagnostic error) {
        return Failure.of(DiagnosticList.of(List.of(scriptBrokenDiagnostic(state, base, path, operation, error))),
                state.plan());
    }

    /**
     * Builds the diagnostic for a computed key whose scripts report an error.
     *
     * <p>It is the error that a load of the files reports, with a note on the read.
     *
     * @param state published state
     * @param base absolute path of the view
     * @param path requested absolute path
     * @param operation accessor name
     * @param error the first error of the scripts
     * @return a new diagnostic with the code of the error
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is outside {@code base}
     */
    @NotNull
    public static Diagnostic scriptBrokenDiagnostic(@NotNull final PublishedState state, @NotNull final XiniPath base,
                                                    @NotNull final XiniPath path, @NotNull final String operation,
                                                    @NotNull final Diagnostic error) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(error, "error");
        validatePath(base, path, true);
        return error.toBuilder().note(readBy(base, path, operation)).build();
    }

    /**
     * Builds the failure for a computed key on the root view while scripts are denied.
     *
     * @param state published state
     * @param path requested absolute path
     * @param operation accessor name
     * @return a new failure with one error
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the requested entry is absent
     */
    @NotNull
    public static Failure scriptDenied(@NotNull final PublishedState state, @NotNull final XiniPath path,
                                       @NotNull final String operation) {
        return scriptDenied(state, XiniPath.root(), path, operation);
    }

    /**
     * Builds the failure for a computed key on a section view while scripts are denied.
     *
     * @param state published state
     * @param base absolute path of the view
     * @param path requested absolute path
     * @param operation accessor name
     * @return a new failure with one error
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is outside {@code base}
     * @throws IllegalStateException if the requested entry is absent
     */
    @NotNull
    public static Failure scriptDenied(@NotNull final PublishedState state, @NotNull final XiniPath base,
                                       @NotNull final XiniPath path, @NotNull final String operation) {
        Objects.requireNonNull(state, "state");
        return Failure.of(DiagnosticList.of(List.of(scriptDeniedDiagnostic(
                state, base, path, operation))), state.plan());
    }

    /**
     * Builds the reusable diagnostic for a computed key that cannot run.
     *
     * @param state published state
     * @param base absolute path of the view
     * @param path requested absolute path
     * @param operation accessor name or complete binding operation
     * @return one error diagnostic
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is outside {@code base}
     * @throws IllegalStateException if the requested entry is absent
     */
    @NotNull
    public static Diagnostic scriptDeniedDiagnostic(@NotNull final PublishedState state, @NotNull final XiniPath base,
                                       @NotNull final XiniPath path, @NotNull final String operation) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(operation, "operation");
        validatePath(base, path, true);
        final String display = Bounded.head(path.toString());
        final ResolvedEntry entry = state.snapshot().find(path);
        if (entry == null) {
            throw new IllegalStateException("a computed read requires a resolved entry");
        }
        final Diagnostic.Builder builder = Diagnostic.builder(XiniAccessCodes.SCRIPT_DENIED,
                        XiniAccessCodes.SCRIPT_DENIED.message(Arg.code("key", display)))
                .note(readBy(base, path, operation))
                .note("defined at " + Bounded.tail(entry.origin().toString()));
        return (scriptMode(state, path).retainsScriptText() ? builder.help(SCRIPT_TEXT_HELP) : builder).build();
    }

    /**
     * Builds the failure for the text of a function or check whose file keeps no script text.
     *
     * @param state published state
     * @param base absolute path of the view
     * @param path requested absolute path
     * @param resource the file that defines the item
     * @return a new failure with one error
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is outside {@code base}
     */
    @NotNull
    public static Failure scriptTextDenied(@NotNull final PublishedState state, @NotNull final XiniPath base,
                                           @NotNull final XiniPath path, @NotNull final ResourceId resource) {
        return scriptItemDenied(state, base, path, resource, "getScriptText");
    }

    /**
     * Builds the failure for a function or check whose file does not grant what an operation needs.
     *
     * @param state published state
     * @param base absolute path of the view
     * @param path requested absolute path
     * @param resource the file that defines the item
     * @param operation accessor name
     * @return a new failure with one error
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is outside {@code base}
     */
    @NotNull
    public static Failure scriptItemDenied(@NotNull final PublishedState state, @NotNull final XiniPath base,
                                           @NotNull final XiniPath path, @NotNull final ResourceId resource,
                                           @NotNull final String operation) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(resource, "resource");
        validatePath(base, path, true);
        final Diagnostic diagnostic = Diagnostic.builder(XiniAccessCodes.SCRIPT_DENIED,
                        XiniAccessCodes.SCRIPT_DENIED.message(Arg.code("key", Bounded.head(path.toString()))))
                .note(readBy(base, path, operation))
                .note("defined in " + definingFile(state, resource))
                .build();
        return Failure.of(DiagnosticList.of(List.of(diagnostic)), state.plan());
    }

    /**
     * Returns the script mode of the file that defines the loaded entry at a path.
     *
     * @param state published state
     * @param path absolute path
     * @return the effective mode with its reason; scripts are denied for a path that no loaded file defines
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static EffectiveScriptMode scriptMode(@NotNull final PublishedState state, @NotNull final XiniPath path) {
        Objects.requireNonNull(state, "state");
        final ResolvedEntry entry = state.snapshot().find(Objects.requireNonNull(path, "path"));
        if (entry == null) {
            return EffectiveScriptMode.of(ScriptMode.DENY, false, ScriptMode.DENY);
        }
        return scriptMode(state, state.snapshot().resource(entry.origin().file()));
    }

    /**
     * Returns the script mode of one file of the load.
     *
     * @param state published state
     * @param resource the file
     * @return the effective mode with its reason
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static EffectiveScriptMode scriptMode(@NotNull final PublishedState state,
                                                 @NotNull final ResourceId resource) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(resource, "resource");
        return state.evaluator().get(XiniModelQueries.SCRIPT_MODE, new FileKey(state.snapshot().load(), resource));
    }

    /**
     * Builds the failure for a required section that does not exist.
     *
     * <p>Only an entry that the facade can read as a value is described as a key. A value-less XINI declaration is
     * absent to callers and receives the missing-section note instead.
     *
     * @param state published state
     * @param base absolute path of the view
     * @param path requested absolute section path
     * @param operation accessor name
     * @return a new failure with one error
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is outside {@code base}
     */
    @NotNull
    public static Failure missingSection(@NotNull final PublishedState state, @NotNull final XiniPath base,
                                         @NotNull final XiniPath path, @NotNull final String operation) {
        Objects.requireNonNull(state, "state");
        return Failure.of(DiagnosticList.of(List.of(missingSectionDiagnostic(
                state, base, path, operation))), state.plan());
    }

    /**
     * Builds the reusable diagnostic for an absent required section.
     *
     * @param state published state
     * @param base absolute path of the view
     * @param path requested absolute section path
     * @param operation accessor name or complete binding operation
     * @return one error diagnostic
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is outside {@code base}
     */
    @NotNull
    public static Diagnostic missingSectionDiagnostic(@NotNull final PublishedState state, @NotNull final XiniPath base,
                                         @NotNull final XiniPath path, @NotNull final String operation) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(operation, "operation");
        validatePath(base, path, true);
        final String display = Bounded.head(path.toString());
        final Diagnostic.Builder builder = Diagnostic.builder(XiniAccessCodes.KEY_MISSING,
                        XiniAccessCodes.KEY_MISSING.message(Arg.code("key", display)))
                .note(readBy(base, path, operation));
        final ResolvedEntry entry = state.snapshot().find(path);
        final boolean key = entry != null && SnapshotReads.classify(entry).kind() != EntryRead.Kind.ABSENT;
        final Diagnostic.Builder complete = key
                ? builder.note('`' + display + "` is a key, not a section; read it with a getter")
                : builder.note("no header names `" + display + "` and no key lies below it");
        return complete.build();
    }

    /**
     * Builds one failure containing a denied-script diagnostic for every listed path.
     *
     * @param state published state
     * @param base absolute path of the view
     * @param paths non-empty absolute computed paths in listing order
     * @param operation no-argument listing operation name
     * @return a new failure with one error per path
     * @throws NullPointerException if an argument or path element is {@code null}
     * @throws IllegalArgumentException if {@code paths} is empty, contains {@code base}, or contains a path outside it
     * @throws IllegalStateException if a requested entry is absent
     */
    @NotNull
    public static Failure scriptDeniedAll(@NotNull final PublishedState state, @NotNull final XiniPath base,
                                          @NotNull final List<XiniPath> paths, @NotNull final String operation) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(paths, "paths");
        Objects.requireNonNull(operation, "operation");
        if (paths.isEmpty()) {
            throw new IllegalArgumentException("paths must not be empty");
        }
        final List<Diagnostic> diagnostics = new ArrayList<>(paths.size());
        for (final XiniPath path : paths) {
            Objects.requireNonNull(path, "paths element");
            validatePath(base, path, false);
            final String display = Bounded.head(path.toString());
            final ResolvedEntry entry = state.snapshot().find(path);
            if (entry == null) {
                throw new IllegalStateException("a computed read requires a resolved entry");
            }
            diagnostics.add(Diagnostic.builder(XiniAccessCodes.SCRIPT_DENIED,
                            XiniAccessCodes.SCRIPT_DENIED.message(Arg.code("key", display)))
                    .note(readByListing(base, operation))
                    .note("defined at " + Bounded.tail(entry.origin().toString()))
                    .build());
        }
        return Failure.of(DiagnosticList.of(diagnostics), state.plan());
    }

    /**
     * Formats a path-taking operation from the argument relative to its view.
     *
     * @param base absolute path of the view
     * @param path absolute requested path
     * @param operation operation name
     * @return bounded value-free note text
     */
    @NotNull
    private static String readBy(@NotNull final XiniPath base, @NotNull final XiniPath path,
                                 @NotNull final String operation) {
        if (operation.startsWith("bind for component ")) {
            return "read by " + Bounded.head(operation);
        }
        final XiniPath relative = Objects.requireNonNull(path.relativeTo(base), "relative path");
        return "read by " + operation + "(\"" + Bounded.head(relative.toString()) + "\")"
                + sectionSuffix(base);
    }

    /**
     * Formats a no-argument listing operation for its view.
     *
     * @param base absolute path of the view
     * @param operation operation name, followed by its argument in parentheses when the listing has one
     * @return bounded value-free note text
     */
    @NotNull
    private static String readByListing(@NotNull final XiniPath base, @NotNull final String operation) {
        return "read by " + operation + (operation.endsWith(")") ? "" : "()") + sectionSuffix(base);
    }

    /**
     * Formats the suffix that identifies a non-root view.
     *
     * @param base absolute path of the view
     * @return empty text for the root or a bounded section suffix
     */
    @NotNull
    private static String sectionSuffix(@NotNull final XiniPath base) {
        return base.isRoot() ? "" : " on section `" + Bounded.head(base.toString()) + '`';
    }

    /**
     * Validates that an absolute requested path belongs to a view.
     *
     * @param base absolute path of the view
     * @param path requested absolute path
     * @param allowBase whether the path may equal the view path
     * @throws IllegalArgumentException if the path is outside the view or equals it when forbidden
     */
    private static void validatePath(@NotNull final XiniPath base, @NotNull final XiniPath path,
                                     final boolean allowBase) {
        if (!path.startsWith(base) || (!allowBase && path.equals(base))) {
            throw new IllegalArgumentException("path is outside section `" + Bounded.head(base.toString()) + "`");
        }
    }

    /**
     * Names the file that defines an entry the way the load names it: by its path below the load root, or by its last
     * segment when the snapshot does not hold the file.
     *
     * @param state the published state
     * @param resource the defining file
     * @return a bounded display name without directories above the load
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    private static String definingFile(@NotNull final PublishedState state, @NotNull final ResourceId resource) {
        final XiniFile file = state.snapshot().file(resource);
        if (file != null) {
            return Bounded.tail(Bounded.oneLine(file.name()));
        }
        final String canonical = resource.canonical();
        return Bounded.tail(Bounded.oneLine(canonical.substring(Math.max(canonical.lastIndexOf('/'),
                canonical.lastIndexOf('\\')) + 1)));
    }
}
