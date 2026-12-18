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

package de.splatgames.aether.xini.internal.call;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.exception.XiniReadOnlyException;
import de.splatgames.aether.xini.internal.failure.Bounded;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Words the refusals of a {@code mut fn} that ran as one change of a live configuration.
 *
 * <p>A write the files refuse and a check the writes break end the call as a failure of the script, so a host tells
 * them apart by the kind of the failure: {@link ScriptFailure.Kind#WRITE_REFUSED} with {@code XINI3021} and
 * {@link ScriptFailure.Kind#CHECK_FAILED} with {@code XINI3022}. Neither shows a written value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScriptCalls {

    /**
     * No instances.
     */
    private ScriptCalls() {
    }

    /**
     * Describes a write of a call that the configuration refused.
     *
     * @param key the refused key
     * @param secret whether the key or the written value is secret, which hides the planner's message
     * @param refused the refusal of the configuration
     * @return failure of kind {@link ScriptFailure.Kind#WRITE_REFUSED}
     */
    @NotNull
    public static ScriptFailure writeRefused(@NotNull final XiniPath key, final boolean secret,
                                      @NotNull final XiniException refused) {
        final String reason = refused instanceof XiniReadOnlyException
                ? "the file that holds it cannot be written" : "the configuration refused the change";
        Diagnostic.Builder builder = Diagnostic.builder(XiniRuntimeCodes.WRITE_REFUSED,
                XiniRuntimeCodes.WRITE_REFUSED.message(Arg.code("path", Bounded.head(key.toString())),
                        Arg.text("reason", reason)));
        final List<XiniDiagnostic> diagnostics = refused.diagnostics();
        if (secret || diagnostics.isEmpty()) {
            builder = builder.note("refused with " + refused.code());
        } else {
            builder = builder.note("refused with " + refused.code() + ": "
                    + Bounded.head(Bounded.oneLine(diagnostics.getFirst().message())));
        }
        return ScriptFailure.of(XiniRuntimeCodes.WRITE_REFUSED, builder.build());
    }

    /**
     * Describes a write of a call that the configuration refused by one of its bounds.
     *
     * <p>The bounds are the number of keys and the number of unsaved changes; their message names no key and no
     * value, and so does this failure.
     *
     * @param key the refused key
     * @return failure of kind {@link ScriptFailure.Kind#WRITE_REFUSED}
     */
    @NotNull
    public static ScriptFailure writeBounded(@NotNull final XiniPath key) {
        final Diagnostic.Builder builder = Diagnostic.builder(XiniRuntimeCodes.WRITE_REFUSED,
                XiniRuntimeCodes.WRITE_REFUSED.message(Arg.code("path", Bounded.head(key.toString())),
                        Arg.text("reason", "the configuration cannot hold the change"))).note(
                "refused by a bound of the configuration");
        return ScriptFailure.of(XiniRuntimeCodes.WRITE_REFUSED, builder.build());
    }

    /**
     * Describes the writes of a call that broke a check.
     *
     * <p>The commit's own summary is left out: the failure of the first failed check in the order of the files is the
     * failure of the call, whether that check is false or ended in a failure of its own script, which is then worded
     * as a failed check.
     *
     * @param refusal the refusal of the checks, the summary first
     * @param failed paths of the failed checks
     * @return failure of kind {@link ScriptFailure.Kind#CHECK_FAILED}
     */
    @NotNull
    public static ScriptFailure checkFailed(@NotNull final Failure refusal, @NotNull final List<XiniPath> failed) {
        final List<Diagnostic> diagnostics = refusal.diagnostics().all();
        if (diagnostics.size() > 1 && diagnostics.get(1).code() == XiniRuntimeCodes.CHECK_FAILED) {
            return ScriptFailure.of(XiniRuntimeCodes.CHECK_FAILED, diagnostics.get(1)).withKeyChain(failed);
        }
        final String check = failed.isEmpty() ? "a check" : failed.getFirst().toString();
        final String message = diagnostics.size() > 1 ? diagnostics.get(1).message().toPlainString()
                : refusal.message();
        final Diagnostic diagnostic = Diagnostic.builder(XiniRuntimeCodes.CHECK_FAILED,
                XiniRuntimeCodes.CHECK_FAILED.message(Arg.code("path", Bounded.head(check)),
                        Arg.text("message", Bounded.head(Bounded.oneLine(message))))).build();
        return ScriptFailure.of(XiniRuntimeCodes.CHECK_FAILED, diagnostic).withKeyChain(failed);
    }

    /**
     * What a writing call delivered.
     *
     * @param outcome the outcome of the run, or {@code null} if the call was refused before or after it ran
     * @param refusal why nothing was published although the run may have returned, or {@code null}
     * @param written the paths the call changed, empty unless it published
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Written(@Nullable ScriptOutcome outcome, @Nullable ScriptFailure refusal,
                   @NotNull @Unmodifiable List<XiniPath> written) {

        /**
         * Copies the paths.
         *
         * @throws NullPointerException if {@code written} is {@code null} or holds {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Written {
            written = List.copyOf(Objects.requireNonNull(written, "written"));
        }

        /**
         * Creates the result of a refused call.
         *
         * @param refusal why nothing was published
         * @return the result
         * @throws NullPointerException if {@code refusal} is {@code null}
         */
        @NotNull
        public static Written refused(@NotNull final ScriptFailure refusal) {
            return new Written(null, Objects.requireNonNull(refusal, "refusal"), List.of());
        }
    }
}
