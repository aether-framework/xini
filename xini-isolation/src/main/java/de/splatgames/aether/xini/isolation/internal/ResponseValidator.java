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
package de.splatgames.aether.xini.isolation.internal;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.xini.isolation.wire.QuantityCatalog;
import de.splatgames.aether.xini.isolation.wire.WireExtra;
import de.splatgames.aether.xini.isolation.wire.WireOutcome;
import de.splatgames.aether.xini.isolation.wire.WorkerRequest;
import de.splatgames.aether.xini.isolation.wire.WorkerResponse;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.KeyWrite;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.eval.ScriptProgram;
import de.splatgames.aether.xini.runtime.eval.StateImage;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SequencedMap;
import java.util.Set;

/**
 * Checks a worker's answer against the host's own knowledge of the same state.
 *
 * <p>The worker is another process, and its task class is the host application's code, so its answer is input. Every
 * outcome is rebuilt with the host's quantity catalog; a value must conform to the type the host declares for its
 * key or to the result type of the called function; a secret the host knows of must arrive secret; a write may only
 * come from a call of a writing function and only to a key that function can write; an extra answer may only name a
 * computed key and must be a value. One violation rejects the whole answer, because a worker that broke one rule
 * cannot be trusted with the others.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ResponseValidator {

    /**
     * Not instantiable.
     */
    private ResponseValidator() {
    }

    /**
     * An answer that passed every check.
     *
     * @param outcomes one outcome per target, in request order, with the host's secrecy applied
     * @param extras values of computed keys the worker evaluated beside the request, in its order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Answer(@NotNull @Unmodifiable List<ScriptOutcome> outcomes,
                  @NotNull @Unmodifiable Map<XiniPath, ScriptOutcome> extras) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        Answer {
            outcomes = List.copyOf(outcomes);
            extras = Collections.unmodifiableSequencedMap(new LinkedHashMap<>(extras));
        }
    }

    /**
     * Checks one answer.
     *
     * @param request the request as the caller made it
     * @param sent the request as it went to the worker
     * @param response the worker's answer
     * @param diagnostics the diagnostics of the worker's run
     * @param catalog the host's quantity catalog of the state
     * @param program the host's program of the state
     * @param image the image of the state
     * @return the checked answer, or {@code null} if the answer breaks a rule
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    static Answer validate(@NotNull final ExecutionRequest request, @NotNull final WorkerRequest sent,
                           @NotNull final WorkerResponse response, @NotNull final List<Diagnostic> diagnostics,
                           @NotNull final QuantityCatalog catalog, @NotNull final ScriptProgram program,
                           @NotNull final StateImage image) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(sent, "sent");
        Objects.requireNonNull(response, "response");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(catalog, "catalog");
        Objects.requireNonNull(program, "program");
        Objects.requireNonNull(image, "image");
        if (!response.answers(sent) || sent.targets().size() != request.targets().size()) {
            return null;
        }
        final Checker checker = new Checker(request, diagnostics, catalog, program, image);
        final List<ScriptOutcome> outcomes = new ArrayList<>(request.targets().size());
        for (int index = 0; index < request.targets().size(); index++) {
            final ScriptOutcome outcome = checker.target(request.targets().get(index),
                    response.outcomes().get(index));
            if (outcome == null) {
                return null;
            }
            outcomes.add(outcome);
        }
        final SequencedMap<XiniPath, ScriptOutcome> extras = new LinkedHashMap<>();
        for (final WireExtra extra : response.extras()) {
            final ScriptOutcome outcome = checker.extra(extra);
            if (outcome == null || extras.put(extra.key(), outcome) != null) {
                return null;
            }
        }
        return new Answer(outcomes, extras);
    }

    /**
     * Checks the outcomes of one answer against one state.
     *
     * @param request the caller's request
     * @param diagnostics the run's diagnostics
     * @param catalog the quantity catalog
     * @param program the program
     * @param image the image
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Checker(@NotNull ExecutionRequest request, @NotNull List<Diagnostic> diagnostics,
                           @NotNull QuantityCatalog catalog, @NotNull ScriptProgram program,
                           @NotNull StateImage image) {

        /**
         * Checks the outcome of one target.
         *
         * @param target the target
         * @param wire its outcome as the worker sent it
         * @return the checked outcome, or {@code null} if it breaks a rule
         */
        @Nullable
        ScriptOutcome target(@NotNull final XiniPath target, @NotNull final WireOutcome wire) {
            final ScriptOutcome outcome = this.decode(target, wire);
            if (outcome == null) {
                return null;
            }
            return switch (this.request.kind()) {
                case EVALUATE -> outcome.writes().isEmpty() ? this.computed(target, outcome) : null;
                case CHECK -> outcome.writes().isEmpty() && isVerdict(outcome) ? outcome : null;
                case CALL -> this.call(target, outcome);
            };
        }

        /**
         * Checks one extra answer.
         *
         * @param extra the extra answer
         * @return the checked outcome, or {@code null} if it breaks a rule
         */
        @Nullable
        ScriptOutcome extra(@NotNull final WireExtra extra) {
            final WireOutcome.Kind kind = extra.outcome().kind();
            if (!this.image.computedKeys().contains(extra.key())
                    || kind != WireOutcome.Kind.VALUE && kind != WireOutcome.Kind.NOTHING) {
                return null;
            }
            final ScriptOutcome outcome = this.decode(extra.key(), extra.outcome());
            return outcome == null || !outcome.writes().isEmpty() ? null : this.computed(extra.key(), outcome);
        }

        /**
         * Rebuilds an outcome with the host's catalog.
         *
         * @param target the target the outcome answers
         * @param wire the outcome as sent
         * @return the outcome, or {@code null} if it does not rebuild
         */
        @Nullable
        private ScriptOutcome decode(@NotNull final XiniPath target, @NotNull final WireOutcome wire) {
            try {
                return hosted(target, wire.toScriptOutcome(this.catalog, this.diagnostics));
            } catch (final JsonDecodeException | IllegalArgumentException | IllegalStateException rejected) {
                return null;
            }
        }

        /**
         * Tells whether the outcome of a check is one a check can have.
         *
         * <p>A check passes on {@code true} or on nothing and fails on {@code false} or on a failure; a value of
         * another type is not a verdict.
         *
         * @param outcome the outcome
         * @return whether the outcome is a verdict
         */
        private static boolean isVerdict(@NotNull final ScriptOutcome outcome) {
            return !(outcome instanceof final ScriptOutcome.Value value) || value.value() instanceof XiniValue.Bool;
        }

        /**
         * Gives a trapped outcome the text of the host.
         *
         * <p>Only the code, the places and the structured parts of a failure come from the worker, and only a code of
         * the script range. The headline is the code's own summary, and for a failed check names the check the host
         * asked for; the worker's messages, labels' texts and notes are dropped, because they are guest text. A
         * script's own failure message therefore does not cross.
         *
         * @param target the target the host asked for
         * @param outcome the decoded outcome
         * @return the outcome, with a rebuilt diagnostic if it is trapped
         * @throws IllegalArgumentException if a trapped outcome carries a code outside the script range
         */
        @NotNull
        private static ScriptOutcome hosted(@NotNull final XiniPath target, @NotNull final ScriptOutcome outcome) {
            if (!(outcome instanceof final ScriptOutcome.Trapped trapped)) {
                return outcome;
            }
            final ScriptFailure guest = trapped.failure();
            XiniRuntimeCodes known = null;
            for (final XiniRuntimeCodes code : XiniRuntimeCodes.values()) {
                if (code.spec().id().equals(guest.code().id())) {
                    known = code;
                }
            }
            if (known == null) {
                throw new IllegalArgumentException("not a script code");
            }
            final Message headline = known == XiniRuntimeCodes.CHECK_FAILED
                    ? known.message(Arg.code("path", target.toString()),
                            Arg.text("message", "its message stays in the worker process"))
                    : Message.text(known.spec().summary());
            Diagnostic.Builder builder = Diagnostic.builder(known, headline);
            for (final Label label : guest.diagnostic().labels()) {
                builder = builder.label(new Label(label.span(), null, label.style()));
            }
            final Diagnostic diagnostic = builder.build();
            ScriptFailure failure = guest.kind() == ScriptFailure.Kind.WRITE_NOT_GRANTED
                    ? ScriptFailure.writeNotGranted(diagnostic) : ScriptFailure.of(known, diagnostic);
            failure = failure.withKeyChain(guest.keyChain());
            if (guest.errorValue() != null) {
                failure = failure.withErrorValue(guest.errorValue());
            }
            if (guest.isRedacted()) {
                failure = failure.redacted();
            }
            return ScriptOutcome.trapped(failure, trapped.stats()).withReads(trapped.reads())
                    .withSecret(trapped.isSecret()).withVolatile(trapped.isVolatile())
                    .withWrites(trapped.writes());
        }

        /**
         * Checks the outcome of a computed key.
         *
         * @param key the key
         * @param outcome its outcome
         * @return the outcome with the host's secrecy, or {@code null} if it breaks a rule
         */
        @Nullable
        private ScriptOutcome computed(@NotNull final XiniPath key, @NotNull final ScriptOutcome outcome) {
            final CompiledScript script = this.program.computed(key);
            final boolean secret = script != null && script.isSecret();
            if (secret && !outcome.isSecret()) {
                return null;
            }
            if (outcome instanceof final ScriptOutcome.Value value
                    && !conforms(value.value(), this.image.declaredType(key))) {
                return null;
            }
            return outcome.withSecret(secret || outcome.isSecret());
        }

        /**
         * Checks the outcome of a function call.
         *
         * @param function the called function
         * @param outcome its outcome
         * @return the outcome with the host's secrecy, or {@code null} if it breaks a rule
         */
        @Nullable
        private ScriptOutcome call(@NotNull final XiniPath function, @NotNull final ScriptOutcome outcome) {
            final CompiledFunction compiled = this.program.function(function);
            if (compiled == null) {
                return outcome instanceof ScriptOutcome.Trapped && outcome.writes().isEmpty() ? outcome : null;
            }
            final boolean secret = this.program.isSecretFunction(function);
            if (secret && !outcome.isSecret()) {
                return null;
            }
            if (outcome instanceof final ScriptOutcome.Value value) {
                final FunctionResultType result = FunctionResultType.from(compiled.signature().result());
                final XiniType type = result == null ? null : result.valueType();
                if (type == null || !conforms(value.value(), type)) {
                    return null;
                }
            }
            final List<KeyWrite> writes = this.writes(function, outcome.writes(), secret);
            return writes == null ? null : outcome.withWrites(writes).withSecret(secret || outcome.isSecret());
        }

        /**
         * Checks the writes of a call.
         *
         * @param function the called function
         * @param writes the writes the worker reported
         * @param secret whether the function's results are secret
         * @return the writes with the host's secrecy, or {@code null} if one breaks a rule
         */
        @Nullable
        private List<KeyWrite> writes(@NotNull final XiniPath function, @NotNull final List<KeyWrite> writes,
                                      final boolean secret) {
            if (writes.isEmpty()) {
                return writes;
            }
            final Set<XiniPath> allowed = this.program.writeTargets(function);
            final List<KeyWrite> checked = new ArrayList<>(writes.size());
            for (final KeyWrite write : writes) {
                if (!allowed.contains(write.path())) {
                    return null;
                }
                final XiniValue value = write.value();
                if (value != null && !conforms(value, this.image.declaredType(write.path()))) {
                    return null;
                }
                checked.add(new KeyWrite(write.path(), value, secret || write.secret()));
            }
            return checked;
        }

        /**
         * Tells whether a value conforms to a declared type.
         *
         * @param value the value
         * @param type the declared type, or {@code null} when nothing is declared
         * @return whether the value fits
         */
        private static boolean conforms(@NotNull final XiniValue value, @Nullable final XiniType type) {
            return type == null || LiteralClassifier.conform(value, type).conforms();
        }
    }
}
