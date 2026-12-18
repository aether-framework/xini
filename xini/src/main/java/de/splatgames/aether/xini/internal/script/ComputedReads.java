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
package de.splatgames.aether.xini.internal.script;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.xini.internal.read.EntryRead;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Turns the read of a computed key into the read of its evaluated value, for the files whose scripts run.
 *
 * <p>A getter locates its path first and passes the read here before it converts anything. A read that is not
 * computed, or whose defining file does not run its scripts, comes back unchanged, so the denial and the text-only
 * views keep their behaviour. Otherwise the key is evaluated through the scripts of the published state, which
 * answer from the memo cell when the key was evaluated before. The value comes back as an ordinary value read: wrapped
 * as a secret when the key or its result is secret, so that every view masks it exactly as it masks a {@code secret}
 * data key, and as an absent read for {@code None} of an optional key.
 *
 * <p>Internal code never throws facade exceptions; a failure comes back as an outcome, and the facade turns it into
 * {@code XiniScriptFailedException} or into the failure of a {@code try} result.
 *
 * <h2>Thread safety</h2>
 * Stateless and safe for concurrent use; concurrent evaluations of one configuration are ordered by its cells.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ComputedReads {

    /**
     * Prevents instances.
     *
     * @throws AssertionError always
     */
    private ComputedReads() {
        throw new AssertionError("no instances");
    }

    /**
     * Resolves one located read against the scripts of a published state.
     *
     * @param state the state the read was located in
     * @param read the located read
     * @return the read unchanged, the read of the evaluated value, or the failure of the evaluation
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the calling thread evaluates this configuration already
     */
    @NotNull
    public static Outcome resolve(@NotNull final PublishedState state, @NotNull final EntryRead read) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(read, "read");
        if (!evaluates(state, read)) {
            return new Outcome.Read(read);
        }
        final ResolvedEntry entry = Objects.requireNonNull(read.entry(), "computed entry");
        return switch (state.scripts().evaluate(read.path())) {
            case final ScriptState.Evaluation.Value value -> new Outcome.Read(valueRead(entry, read, value));
            case final ScriptState.Evaluation.Failed failed -> new Outcome.Failed(failed.failure());
            case final ScriptState.Evaluation.Broken broken -> new Outcome.Broken(broken.diagnostic());
        };
    }

    /**
     * Reports whether a read is computed and its defining file runs its scripts in this state.
     *
     * @param state the state the read was located in
     * @param read the located read
     * @return {@code true} if {@link #resolve} evaluates the read
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean evaluates(@NotNull final PublishedState state, @NotNull final EntryRead read) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(read, "read");
        if (read.kind() != EntryRead.Kind.COMPUTED || !state.scripts().runsScripts()) {
            return false;
        }
        final ResolvedEntry entry = Objects.requireNonNull(read.entry(), "computed entry");
        return entry.origin().file().scriptMode() == ScriptMode.ALLOW;
    }

    /**
     * Builds the read of an evaluated value.
     *
     * @param entry the computed entry
     * @param read the located computed read
     * @param value the evaluated value
     * @return a value read, or an absent read for {@code None}
     */
    @NotNull
    private static EntryRead valueRead(@NotNull final ResolvedEntry entry, @NotNull final EntryRead read,
                                       @NotNull final ScriptState.Evaluation.Value value) {
        final XiniValue result = value.value();
        if (result == null) {
            return EntryRead.none(entry, read.isSection(), read.isIniLevel());
        }
        final XiniValue shown = value.secret() && !(result instanceof XiniValue.Secret)
                ? XiniValue.secret(result) : result;
        return EntryRead.value(entry, shown, read.isSection(), read.isIniLevel());
    }

    /**
     * Result of resolving one read.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public sealed interface Outcome permits Outcome.Read, Outcome.Failed, Outcome.Broken {

        /**
         * A read to convert: the original one, or the read of the evaluated value.
         *
         * @param read the read
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Read(@NotNull EntryRead read) implements Outcome {

            /**
             * Validates the read.
             *
             * @throws NullPointerException if {@code read} is {@code null}
             */
            @SuppressWarnings("RequireJavadocComplete")
            public Read {
                Objects.requireNonNull(read, "read");
            }
        }

        /**
         * The scripts of the files report an error, so the key cannot evaluate.
         *
         * @param diagnostic the first error of the scripts, as a load of the files reports it
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Broken(@NotNull Diagnostic diagnostic) implements Outcome {

            /**
             * Validates the diagnostic.
             *
             * @throws NullPointerException if {@code diagnostic} is {@code null}
             */
            @SuppressWarnings("RequireJavadocComplete")
            public Broken {
                Objects.requireNonNull(diagnostic, "diagnostic");
            }
        }

        /**
         * The evaluation failed.
         *
         * @param failure the failure, redacted when the key is secret
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Failed(@NotNull ScriptFailure failure) implements Outcome {

            /**
             * Validates the failure.
             *
             * @throws NullPointerException if {@code failure} is {@code null}
             */
            @SuppressWarnings("RequireJavadocComplete")
            public Failed {
                Objects.requireNonNull(failure, "failure");
            }
        }
    }
}
