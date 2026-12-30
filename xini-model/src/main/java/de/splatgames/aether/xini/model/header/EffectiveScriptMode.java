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

package de.splatgames.aether.xini.model.header;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes the effective script mode derived from one file request and one host grant.
 *
 * <p>A silent header requests {@link ScriptMode#DENY}. The effective mode is always the stricter of the request and
 * grant. The reason distinguishes a file's own choice from a host reduction without retaining script source.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=effectiveMode :
 * final EffectiveScriptMode scripts = EffectiveScriptMode.of(
 *         ScriptMode.ALLOW, true, ScriptMode.TEXT);
 * return scripts.effective().keyword() + " " + scripts.reason();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class EffectiveScriptMode {

    /**
     * Explains why an effective script mode has its value.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Reason {
        /**
         * The file requested and the host granted execution.
         */
        ALLOWED,
        /**
         * The header contains no valid script-mode request.
         */
        HEADER_SILENT,
        /**
         * The header explicitly requests {@code deny}.
         */
        HEADER_REQUESTS_DENY,
        /**
         * The header explicitly requests {@code text}.
         */
        HEADER_REQUESTS_TEXT,
        /**
         * The host reduces a {@code text} or {@code allow} request to {@code deny}.
         */
        HOST_GRANTS_DENY,
        /**
         * The host reduces an {@code allow} request to {@code text}.
         */
        HOST_GRANTS_TEXT
    }

    /**
     * Mode requested by the file, or {@code deny} for a silent header.
     */
    @NotNull
    private final ScriptMode request;
    /**
     * Whether the request is explicit.
     */
    private final boolean requested;
    /**
     * Host ceiling for the file.
     */
    @NotNull
    private final ScriptMode grant;
    /**
     * Stricter result of request and grant.
     */
    @NotNull
    private final ScriptMode effective;
    /**
     * Explanation of the result.
     */
    @NotNull
    private final Reason reason;

    /**
     * Stores one validated derivation.
     *
     * @param request requested mode
     * @param requested whether the request is explicit
     * @param grant host grant
     * @param effective derived effective mode
     * @param reason derived reason
     */
    private EffectiveScriptMode(@NotNull final ScriptMode request, final boolean requested,
                                @NotNull final ScriptMode grant, @NotNull final ScriptMode effective,
                                @NotNull final Reason reason) {
        this.request = request;
        this.requested = requested;
        this.grant = grant;
        this.effective = effective;
        this.reason = reason;
    }

    /**
     * Derives the effective mode and its reason.
     *
     * <p>A header represented as silent must use {@code deny}; any other combination is contradictory and rejected.
     *
     * @param request requested mode, or {@code deny} for a silent header
     * @param requested whether the header contains a valid request
     * @param grant host grant for the file
     * @return a new immutable derivation
     * @throws NullPointerException if {@code request} or {@code grant} is {@code null}
     * @throws IllegalArgumentException if a silent header has a request other than {@code deny}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static EffectiveScriptMode of(@NotNull final ScriptMode request, final boolean requested,
                                         @NotNull final ScriptMode grant) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(grant, "grant");
        if (!requested && request != ScriptMode.DENY) {
            throw new IllegalArgumentException("a silent header requests deny");
        }
        final ScriptMode effective = ScriptMode.stricter(request, grant);
        final Reason reason;
        if (!requested) {
            reason = Reason.HEADER_SILENT;
        } else if (effective != request) {
            reason = grant == ScriptMode.DENY ? Reason.HOST_GRANTS_DENY : Reason.HOST_GRANTS_TEXT;
        } else if (request == ScriptMode.DENY) {
            reason = Reason.HEADER_REQUESTS_DENY;
        } else if (request == ScriptMode.TEXT) {
            reason = Reason.HEADER_REQUESTS_TEXT;
        } else {
            reason = Reason.ALLOWED;
        }
        return new EffectiveScriptMode(request, requested, grant, effective, reason);
    }

    /**
     * Returns the file's requested mode.
     *
     * @return {@code deny} when the header is silent, otherwise the explicit request
     */
    @NotNull
    @Contract(pure = true)
    public ScriptMode request() {
        return this.request;
    }

    /**
     * Reports whether the file contains a valid explicit request.
     *
     * @return whether {@link #request()} came from a directive
     */
    @Contract(pure = true)
    public boolean isRequested() {
        return this.requested;
    }

    /**
     * Returns the host's ceiling for the file.
     *
     * @return the host grant
     */
    @NotNull
    @Contract(pure = true)
    public ScriptMode grant() {
        return this.grant;
    }

    /**
     * Returns the stricter of the file request and host grant.
     *
     * @return the effective mode
     */
    @NotNull
    @Contract(pure = true)
    public ScriptMode effective() {
        return this.effective;
    }

    /**
     * Returns the explanation for the effective mode.
     *
     * @return a reason that distinguishes header and host policy
     */
    @NotNull
    @Contract(pure = true)
    public Reason reason() {
        return this.reason;
    }

    /**
     * Reports whether the host reduced the explicit request.
     *
     * @return whether the effective mode is stricter than the request
     */
    @Contract(pure = true)
    public boolean isBelowRequest() {
        return this.effective != this.request;
    }

    /**
     * Reports whether script execution is permitted by both parties.
     *
     * @return whether the effective mode is {@code allow}
     */
    @Contract(pure = true)
    public boolean runsScripts() {
        return this.effective == ScriptMode.ALLOW;
    }

    /**
     * Reports whether model values may retain script source.
     *
     * @return whether the effective mode is {@code text} or {@code allow}
     */
    @Contract(pure = true)
    public boolean retainsScriptText() {
        return this.effective != ScriptMode.DENY;
    }

    /**
     * Compares the request, explicit-request flag and grant from which all other facts derive.
     *
     * @param other value to compare
     * @return structural equality
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final EffectiveScriptMode that
                && this.request == that.request && this.requested == that.requested && this.grant == that.grant);
    }

    /**
     * Hashes the two keyword spellings and explicit-request flag without enum ordinals.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        int result = this.request.keyword().hashCode();
        result = 31 * result + Boolean.hashCode(this.requested);
        return 31 * result + this.grant.keyword().hashCode();
    }

    /**
     * Returns request, grant, effective mode and reason without script source.
     *
     * @return bounded policy description
     */
    @NotNull
    @Override
    public String toString() {
        return "EffectiveScriptMode[request=" + (this.requested ? this.request.keyword() : "none")
                + ", grant=" + this.grant.keyword() + ", effective=" + this.effective.keyword() + ", "
                + this.reason + ']';
    }
}
