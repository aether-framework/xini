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
package de.splatgames.aether.xini.exception;

import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serial;
import java.util.Objects;

/**
 * Reports a computed key whose script failed while a getter evaluated it.
 *
 * <p>A key of a file whose scripts run is evaluated on its first read. When the script traps - a division by zero,
 * an index out of range, an exhausted step or time limit, a dynamic read the script may not make - the getter throws
 * this exception instead of returning a value. Its {@link #code()} is the trap code, {@code XINI3001} to
 * {@code XINI3023}, or {@code XINI3026} with severity {@code BUG} for a defect of the evaluator; {@link #path()} is
 * the key the host read, which may differ from the key whose script trapped. The diagnostics are the trap and a note
 * naming the chain of computed keys from the one read to the one that trapped, outermost first.
 *
 * <p>Fallback and nullable getters throw it too: the key exists, so their alternatives do not apply. {@code tryGet}
 * returns it as the failure of its result. A value trap and a limit trap are remembered for the state of the
 * configuration, so a second read throws again without running the script; a deadline overrun or a cancellation is
 * not remembered, and the next read evaluates again.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=facadeScriptFailed :
 * try {
 *     return List.of(String.valueOf(config.getInt("limit")));
 * } catch (final XiniScriptFailedException exception) {
 *     return List.of(exception.code(), exception.path().toString());
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Secrets</h2>
 * The failure of a {@code secret} key is redacted: the message, the rendering and {@link #failure()} name the code and
 * the location, never a value or the source of the script.
 *
 * <h2>Serialisation</h2>
 * Code, path, message and diagnostics survive serialisation; {@link #failure()} does not and is {@code null} on a
 * deserialised copy.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniScriptDeniedException
 */
public final class XiniScriptFailedException extends XiniScriptException {

    /**
     * Serialization version for the initial exception representation.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Structured failure of the script, absent on a deserialised copy.
     */
    @Nullable
    private final transient ScriptFailure failure;

    /**
     * Stores one script failure.
     *
     * @param failure rendered access failure
     * @param path requested path
     * @param scriptFailure structured failure of the script, or {@code null} if none ran
     */
    private XiniScriptFailedException(@NotNull final Failure failure, @NotNull final XiniPath path,
                                      @Nullable final ScriptFailure scriptFailure) {
        super(failure, path);
        this.failure = scriptFailure;
    }

    /**
     * Creates the exception of a computed key whose scripts report an error, so no script failure exists.
     *
     * @param failure the safe failure data
     * @param path absolute path of the key
     * @return the exception, whose {@link #failure()} is {@code null}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static XiniScriptFailedException broken(@NotNull final Failure failure, @NotNull final XiniPath path) {
        return new XiniScriptFailedException(Objects.requireNonNull(failure, "failure"),
                Objects.requireNonNull(path, "path"), null);
    }

    /**
     * Creates one script failure exception.
     *
     * @param failure rendered access failure whose first error is the trap
     * @param path requested path
     * @param scriptFailure structured failure of the script, redacted when the key is secret
     * @return a new exception
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static XiniScriptFailedException of(@NotNull final Failure failure, @NotNull final XiniPath path,
                                        @NotNull final ScriptFailure scriptFailure) {
        return new XiniScriptFailedException(Objects.requireNonNull(failure, "failure"),
                Objects.requireNonNull(path, "path"), Objects.requireNonNull(scriptFailure, "scriptFailure"));
    }

    /**
     * Returns the structured failure of the script.
     *
     * <p>It carries the trap code, the key chain, the guest stack and, for a function that returned an error, the
     * error value. For a {@code secret} key it is redacted.
     *
     * @return the failure, or {@code null} on a deserialised copy and when the scripts of saved files report an
     *         error: the exception then carries that error, such as a type error of a script, and no run failed
     */
    @Nullable
    @ApiStatus.Experimental
    public ScriptFailure failure() {
        return this.failure;
    }
}
