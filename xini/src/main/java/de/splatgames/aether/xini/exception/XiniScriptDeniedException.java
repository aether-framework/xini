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
import de.splatgames.aether.xini.model.header.EffectiveScriptMode;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Reports a computed key read while scripts are not allowed for its file.
 *
 * <p>No script is evaluated and no script source appears in the message. Fallback and nullable getters also throw this
 * exception because their alternatives apply only to absent keys.
 *
 * <p>{@link #effectiveMode()} and {@link #reason()} tell the host why the script did not run: the mode the defining
 * file runs under and which side - the header of the file or the grant of the host - set it. A file whose header
 * stays silent yields {@link Reason#HEADER_SILENT}; a file that requests {@code allow} under a host that grants
 * {@code text} yields {@link Reason#HOST_GRANTS_TEXT}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniScriptDeniedException extends XiniScriptException {

    /**
     * Serialization version for the initial exception representation.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Mode the defining file runs under.
     */
    @NotNull
    private final ScriptMode effectiveMode;
    /**
     * Side that set the mode.
     */
    @NotNull
    private final Reason reason;

    /**
     * Creates one denied-script exception from the script mode of the defining file.
     *
     * <p>A mode that would run the script stands for the text-only reading the facade offers until it evaluates scripts
     * itself: it is reported as {@code text} granted by the host.
     *
     * @param failure rendered access failure
     * @param path requested path
     * @param mode script mode of the file that defines the script
     * @return a new denied-script exception
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static XiniScriptDeniedException of(@NotNull final Failure failure, @NotNull final XiniPath path,
                                        @NotNull final EffectiveScriptMode mode) {
        Objects.requireNonNull(failure, "failure");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(mode, "mode");
        return switch (mode.reason()) {
            case ALLOWED, HOST_GRANTS_TEXT -> new XiniScriptDeniedException(
                    failure, path, ScriptMode.TEXT, Reason.HOST_GRANTS_TEXT);
            case HEADER_SILENT -> new XiniScriptDeniedException(failure, path, mode.effective(), Reason.HEADER_SILENT);
            case HEADER_REQUESTS_DENY -> new XiniScriptDeniedException(
                    failure, path, mode.effective(), Reason.HEADER_REQUESTS_DENY);
            case HEADER_REQUESTS_TEXT -> new XiniScriptDeniedException(
                    failure, path, mode.effective(), Reason.HEADER_REQUESTS_TEXT);
            case HOST_GRANTS_DENY -> new XiniScriptDeniedException(
                    failure, path, mode.effective(), Reason.HOST_GRANTS_DENY);
        };
    }

    /**
     * Creates the exception of a writing function that may not write.
     *
     * @param failure rendered failure with {@code XINI5009}
     * @param path path of the function
     * @param reason {@link Reason#IMMUTABLE_SNAPSHOT} or {@link Reason#WRITE_NOT_GRANTED}
     * @return a new denied-script exception; the file itself runs its scripts
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static XiniScriptDeniedException writeNotAllowed(@NotNull final Failure failure,
            @NotNull final XiniPath path, @NotNull final Reason reason) {
        return new XiniScriptDeniedException(Objects.requireNonNull(failure, "failure"),
                Objects.requireNonNull(path, "path"), ScriptMode.ALLOW, Objects.requireNonNull(reason, "reason"));
    }

    /**
     * Stores one denied-script failure.
     *
     * @param failure complete safe failure
     * @param path requested path
     * @param effectiveMode mode the defining file runs under
     * @param reason side that set the mode
     */
    private XiniScriptDeniedException(@NotNull final Failure failure, @NotNull final XiniPath path,
                                      @NotNull final ScriptMode effectiveMode, @NotNull final Reason reason) {
        super(failure, path);
        this.effectiveMode = effectiveMode;
        this.reason = reason;
    }

    /**
     * Returns the script mode the file that defines the script runs under.
     *
     * @return {@code deny} or {@code text}
     */
    @NotNull
    public ScriptMode effectiveMode() {
        return this.effectiveMode;
    }

    /**
     * Returns which side set the mode that kept the script from running.
     *
     * @return the reason, never a granted execution
     */
    @NotNull
    public Reason reason() {
        return this.reason;
    }

    /**
     * Names the side that kept a script from running.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Reason {
        /**
         * The header of the file requests no script mode, which means {@code deny}.
         */
        HEADER_SILENT,
        /**
         * The header of the file requests {@code deny}.
         */
        HEADER_REQUESTS_DENY,
        /**
         * The header of the file requests {@code text}.
         */
        HEADER_REQUESTS_TEXT,
        /**
         * The host grants {@code deny} below the request of the file.
         */
        HOST_GRANTS_DENY,
        /**
         * The host grants {@code text} below the request of the file.
         */
        HOST_GRANTS_TEXT,
        /**
         * A mutating function was called while the host grants no writes to scripts.
         */
        WRITE_NOT_GRANTED,
        /**
         * A mutating function was called on an immutable snapshot.
         */
        IMMUTABLE_SNAPSHOT
    }
}
