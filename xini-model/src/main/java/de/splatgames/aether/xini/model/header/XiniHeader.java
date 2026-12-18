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

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Holds the interpreted header facts of one file without retaining its syntax tree or source text.
 *
 * <p>An INI-level file has version {@code 0.0}, no marker and no script request. A XINI-level file without a canonical
 * marker is read as version {@code 1.0}. Unsupported canonical versions retain their version and marker facts, but they
 * define no script request. A silent header requests {@link ScriptMode#DENY}.
 *
 * <p>The optional module name retains its exact token span. The value is a class with copy methods so module and script
 * facts can be interpreted independently without retaining the syntax tree. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class XiniHeader {

    /**
     * Shared header of every INI-level file.
     */
    @NotNull
    private static final XiniHeader INI = new XiniHeader(
            XiniLevel.INI, 0, 0, false, true, ScriptMode.DENY, false, null, null, null);

    /**
     * Effective language level.
     */
    @NotNull
    private final XiniLevel level;
    /**
     * Major language version.
     */
    private final int versionMajor;
    /**
     * Minor language version.
     */
    private final int versionMinor;
    /**
     * Whether a canonical marker stands in marker position.
     */
    private final boolean marker;
    /**
     * Whether the implementation supports the selected version.
     */
    private final boolean versionSupported;
    /**
     * Explicit request or the silent {@code deny} default.
     */
    @NotNull
    private final ScriptMode scriptRequest;
    /**
     * Whether the script request was explicit and valid.
     */
    private final boolean hasScriptRequest;
    /**
     * Mode-token span of the explicit request.
     */
    @Nullable
    private final Span scriptRequestSpan;
    /**
     * Valid module name declared by the first naming line.
     */
    @Nullable
    private final ModuleName moduleName;
    /**
     * Exact token span of the valid module name.
     */
    @Nullable
    private final Span moduleNameSpan;

    /**
     * Stores one validated header value.
     *
     * @param level language level
     * @param versionMajor major language version
     * @param versionMinor minor language version
     * @param marker marker-presence flag
     * @param versionSupported support flag
     * @param scriptRequest request or silent default
     * @param hasScriptRequest explicit-request flag
     * @param scriptRequestSpan explicit mode span, or {@code null}
     * @param moduleName valid module name, or {@code null}
     * @param moduleNameSpan exact module-name token span, or {@code null}
     */
    private XiniHeader(@NotNull final XiniLevel level, final int versionMajor, final int versionMinor,
                       final boolean marker, final boolean versionSupported,
                       @NotNull final ScriptMode scriptRequest, final boolean hasScriptRequest,
                       @Nullable final Span scriptRequestSpan, @Nullable final ModuleName moduleName,
                       @Nullable final Span moduleNameSpan) {
        this.level = level;
        this.versionMajor = versionMajor;
        this.versionMinor = versionMinor;
        this.marker = marker;
        this.versionSupported = versionSupported;
        this.scriptRequest = scriptRequest;
        this.hasScriptRequest = hasScriptRequest;
        this.scriptRequestSpan = scriptRequestSpan;
        this.moduleName = moduleName;
        this.moduleNameSpan = moduleNameSpan;
    }

    /**
     * Returns the shared header facts of an INI-level file.
     *
     * @return level {@code INI}, version {@code 0.0}, no marker and no script request
     */
    @NotNull
    @Contract(pure = true)
    public static XiniHeader ini() {
        return INI;
    }

    /**
     * Creates silent header facts for a XINI-level file.
     *
     * <p>A file without a marker is version {@code 1.0} and therefore supported. A canonical unsupported marker may
     * retain a later positive version.
     *
     * @param versionMajor positive major language version
     * @param versionMinor non-negative minor language version
     * @param marker whether a canonical marker occupies marker position
     * @param versionSupported whether the implementation supports the version
     * @return a new silent XINI header
     * @throws IllegalArgumentException if the major version is below one, the minor version is negative, or a file
     *         without a marker is marked unsupported
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new", pure = true)
    public static XiniHeader xini(@Range(from = 1, to = Integer.MAX_VALUE) final int versionMajor,
                                  @Range(from = 0, to = Integer.MAX_VALUE) final int versionMinor,
                                  final boolean marker, final boolean versionSupported) {
        if (versionMajor < 1) {
            throw new IllegalArgumentException("versionMajor must be at least 1: " + versionMajor);
        }
        if (versionMinor < 0) {
            throw new IllegalArgumentException("versionMinor must be at least 0: " + versionMinor);
        }
        if (!marker && !versionSupported) {
            throw new IllegalArgumentException("a file without a marker is version 1 and supported");
        }
        return new XiniHeader(XiniLevel.XINI, versionMajor, versionMinor, marker, versionSupported,
                ScriptMode.DENY, false, null, null, null);
    }

    /**
     * Returns a copy with the first valid explicit script request.
     *
     * @param request requested script mode
     * @param span exact mode-token span
     * @return a new header carrying the request and span
     * @throws NullPointerException if {@code request} or {@code span} is {@code null}
     * @throws IllegalStateException if the file is at INI level or its XINI version is unsupported
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public XiniHeader withScriptRequest(@NotNull final ScriptMode request, @NotNull final Span span) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(span, "span");
        if (this.level == XiniLevel.INI) {
            throw new IllegalStateException("an INI-level file has no header");
        }
        if (!this.versionSupported) {
            throw new IllegalStateException("an unsupported XINI version contributes no header facts");
        }
        return new XiniHeader(this.level, this.versionMajor, this.versionMinor, this.marker, true,
                request, true, span, this.moduleName, this.moduleNameSpan);
    }

    /**
     * Returns a copy with the valid name declared by the first module directive.
     *
     * @param name validated module name
     * @param span exact module-name token span
     * @return a new header carrying the name and span
     * @throws NullPointerException if {@code name} or {@code span} is {@code null}
     * @throws IllegalStateException if the file is at INI level, its XINI version is unsupported, or it already has a
     *         valid module name
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public XiniHeader withModuleName(@NotNull final ModuleName name, @NotNull final Span span) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(span, "span");
        if (this.level == XiniLevel.INI) {
            throw new IllegalStateException("an INI-level file has no header");
        }
        if (!this.versionSupported) {
            throw new IllegalStateException("an unsupported XINI version contributes no header facts");
        }
        if (this.moduleName != null) {
            throw new IllegalStateException("the header already has a module name");
        }
        return new XiniHeader(this.level, this.versionMajor, this.versionMinor, this.marker, true,
                this.scriptRequest, this.hasScriptRequest, this.scriptRequestSpan, name, span);
    }

    /**
     * Returns the selected language level.
     *
     * @return {@code INI} or {@code XINI}
     */
    @NotNull
    @Contract(pure = true)
    public XiniLevel level() {
        return this.level;
    }

    /**
     * Returns the language major version.
     *
     * @return zero at INI level, otherwise at least one
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int versionMajor() {
        return this.versionMajor;
    }

    /**
     * Returns the language minor version.
     *
     * @return zero at INI level or a non-negative XINI minor version
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int versionMinor() {
        return this.versionMinor;
    }

    /**
     * Reports whether a valid or unsupported canonical marker occupies marker position.
     *
     * @return whether the marker has a canonical version spelling
     */
    @Contract(pure = true)
    public boolean hasMarker() {
        return this.marker;
    }

    /**
     * Reports whether this implementation supports the selected version.
     *
     * @return {@code true} for INI, XINI version 1 and marker-less XINI files
     */
    @Contract(pure = true)
    public boolean isVersionSupported() {
        return this.versionSupported;
    }

    /**
     * Returns the file's requested mode.
     *
     * @return {@code deny} for a silent header, otherwise the explicit mode
     */
    @NotNull
    @Contract(pure = true)
    public ScriptMode scriptRequest() {
        return this.scriptRequest;
    }

    /**
     * Reports whether the first script directive is valid and effective.
     *
     * @return whether {@link #scriptRequest()} is explicit
     */
    @Contract(pure = true)
    public boolean hasScriptRequest() {
        return this.hasScriptRequest;
    }

    /**
     * Returns the mode-token span of the explicit request.
     *
     * @return the exact mode span, or {@code null} for a silent header
     */
    @Nullable
    @Contract(pure = true)
    public Span scriptRequestSpan() {
        return this.scriptRequestSpan;
    }

    /**
     * Returns the valid module name declared by the first naming line.
     *
     * @return the exact validated name, or {@code null} when the file is unnamed
     */
    @Nullable
    @Contract(pure = true)
    public ModuleName moduleName() {
        return this.moduleName;
    }

    /**
     * Returns the exact token span of the valid module name.
     *
     * @return the name span, or {@code null} exactly when {@link #moduleName()} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public Span moduleNameSpan() {
        return this.moduleNameSpan;
    }

    /**
     * Compares all header facts, including their source spans.
     *
     * @param other value to compare
     * @return structural equality
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final XiniHeader that
                && this.level == that.level
                && this.versionMajor == that.versionMajor
                && this.versionMinor == that.versionMinor
                && this.marker == that.marker
                && this.versionSupported == that.versionSupported
                && this.scriptRequest == that.scriptRequest
                && this.hasScriptRequest == that.hasScriptRequest
                && Objects.equals(this.scriptRequestSpan, that.scriptRequestSpan)
                && Objects.equals(this.moduleName, that.moduleName)
                && Objects.equals(this.moduleNameSpan, that.moduleNameSpan));
    }

    /**
     * Hashes level, version, flags, request and module positions without enum identity hashes.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        int result = this.level.name().hashCode();
        result = 31 * result + this.versionMajor;
        result = 31 * result + this.versionMinor;
        result = 31 * result + Boolean.hashCode(this.marker);
        result = 31 * result + Boolean.hashCode(this.versionSupported);
        result = 31 * result + this.scriptRequest.keyword().hashCode();
        result = 31 * result + Boolean.hashCode(this.hasScriptRequest);
        result = 31 * result + (this.scriptRequestSpan == null ? 0 : this.scriptRequestSpan.range().start());
        result = 31 * result + Objects.hashCode(this.moduleName);
        return 31 * result + (this.moduleNameSpan == null ? 0 : this.moduleNameSpan.range().start());
    }

    /**
     * Returns language, version, marker, request and optional module facts without source text other than the bounded
     * module name.
     *
     * @return bounded header summary
     */
    @NotNull
    @Override
    public String toString() {
        if (this.level == XiniLevel.INI) {
            return "XiniHeader[INI]";
        }
        return "XiniHeader[XINI " + this.versionMajor + '.' + this.versionMinor + ", "
                + (this.marker ? "marker" : "no marker") + ", scripts="
                + (this.hasScriptRequest ? this.scriptRequest.keyword() : "none")
                + (this.moduleName == null ? "" : ", module=" + this.moduleName.text()) + ']';
    }
}
