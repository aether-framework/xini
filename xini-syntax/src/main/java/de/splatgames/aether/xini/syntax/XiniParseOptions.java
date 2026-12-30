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

package de.splatgames.aether.xini.syntax;

import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Configures parsing of one INI-level or XINI-level source file.
 *
 * <p>The profile determines how INI source is tokenized and how a key without a delimiter is interpreted. The script
 * structure setting applies at XINI level and defaults to {@link ScriptStructure#OPAQUE}. Resource limits apply to
 * every file and have no unlimited sentinel. Documentation comments are off by default; {@link #forVersion} turns them
 * on for a file whose marker names a version that has them. The minor language version is {@code 0} by default and
 * selects what a newer version adds, such as {@code #elifdef}; {@link #forVersion} takes it from the marker. Copies are
 * immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
@SuppressWarnings("EnumOrdinal")
public final class XiniParseOptions {

    /**
     * Shared default options.
     */
    @NotNull
    private static final XiniParseOptions DEFAULTS = new XiniParseOptions(
            XiniProfile.INI_1, SyntaxLimits.defaults(), ScriptStructure.OPAQUE, false, 0);

    /**
     * INI loader profile selected by the host.
     */
    @NotNull
    private final XiniProfile profile;

    /**
     * Bounded frontend resource limits.
     */
    @NotNull
    private final SyntaxLimits limits;

    /**
     * Representation selected for XINI script regions.
     */
    @NotNull
    private final ScriptStructure scriptStructure;

    /**
     * Whether XINI-level files may carry documentation comments.
     *
     * @since 0.2.0
     */
    private final boolean docComments;

    /**
     * Minor language version whose additions XINI-level files may use.
     *
     * @since 0.2.0
     */
    private final int versionMinor;

    /**
     * Stores one immutable option set.
     *
     * @param profile INI loader profile
     * @param limits frontend limits
     * @param scriptStructure script-body representation
     * @param docComments whether XINI-level files may carry documentation comments
     * @param versionMinor minor language version, from {@code 0} through {@link XiniLanguage#versionMinor()}
     */
    private XiniParseOptions(@NotNull final XiniProfile profile,
                             @NotNull final SyntaxLimits limits,
                             @NotNull final ScriptStructure scriptStructure,
                             final boolean docComments,
                             final int versionMinor) {
        this.profile = profile;
        this.limits = limits;
        this.scriptStructure = scriptStructure;
        this.docComments = docComments;
        this.versionMinor = versionMinor;
    }

    /**
     * Returns the shared reference-profile options with default limits.
     *
     * @return the shared immutable defaults
     */
    @NotNull
    @Contract(pure = true)
    public static XiniParseOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Returns the loader profile applied to INI-level files.
     *
     * @return the selected profile
     */
    @NotNull
    @Contract(pure = true)
    public XiniProfile profile() {
        return this.profile;
    }

    /**
     * Returns a copy selecting another INI loader profile.
     *
     * @param profile profile to select
     * @return a new immutable option set
     * @throws NullPointerException if {@code profile} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniParseOptions withProfile(@NotNull final XiniProfile profile) {
        return new XiniParseOptions(Objects.requireNonNull(profile, "profile"), this.limits, this.scriptStructure,
                this.docComments, this.versionMinor);
    }

    /**
     * Returns the frontend resource limits applied to every file.
     *
     * @return the configured limits
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxLimits limits() {
        return this.limits;
    }

    /**
     * Returns a copy with another bounded frontend limit set.
     *
     * @param limits limits to apply
     * @return a new immutable option set
     * @throws NullPointerException if {@code limits} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniParseOptions withLimits(@NotNull final SyntaxLimits limits) {
        return new XiniParseOptions(this.profile, Objects.requireNonNull(limits, "limits"), this.scriptStructure,
                this.docComments, this.versionMinor);
    }

    /**
     * Returns the representation selected for XINI script bodies.
     *
     * <p>The setting applies only at XINI level. {@link XiniLanguage#ini(XiniParseOptions)} ignores it because an INI
     * file has no script region. Every setting preserves tree text and the source-token sequence; a structured parser
     * may join adjacent operator tokens into one synthetic token.
     *
     * @return selected script-body representation
     */
    @NotNull
    @Contract(pure = true)
    public ScriptStructure scriptStructure() {
        return this.scriptStructure;
    }

    /**
     * Returns a copy selecting another script-body representation.
     *
     * @param structure representation to select
     * @return a new immutable option set
     * @throws NullPointerException if {@code structure} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniParseOptions withScriptStructure(@NotNull final ScriptStructure structure) {
        return new XiniParseOptions(this.profile, this.limits, Objects.requireNonNull(structure, "structure"),
                this.docComments, this.versionMinor);
    }

    /**
     * Returns whether the data level of a XINI file may carry documentation comments.
     *
     * <p>When on, a line that starts with {@code ///} documents the declaration below it, a line that starts with
     * {@code //!} documents the file, and a line that starts with four slashes stays an error. When off, none of the
     * three forms exists. The setting applies only at XINI level; scripts have their own documentation comments at
     * every version.
     *
     * @return {@code true} when documentation comments are recognized
     * @since 0.2.0
     */
    @Contract(pure = true)
    public boolean docComments() {
        return this.docComments;
    }

    /**
     * Returns options with documentation comments turned on or off.
     *
     * <p>A caller that parses a file by its own marker uses {@link #forVersion} instead.
     *
     * @param docComments whether documentation comments are recognized at XINI level
     * @return these options when nothing changes, otherwise a new immutable option set
     * @since 0.2.0
     */
    @NotNull
    @Contract(pure = true)
    public XiniParseOptions withDocComments(final boolean docComments) {
        return this.docComments == docComments ? this
                : new XiniParseOptions(this.profile, this.limits, this.scriptStructure, docComments, this.versionMinor);
    }

    /**
     * Returns the minor language version whose additions XINI-level files may use.
     *
     * <p>Version {@code 1.1} adds the directives {@code #elifdef} and {@code #elifndef} and makes {@code priv},
     * {@code crate} and {@code static} words with guidance in scripts. A newer minor version only adds: text that is
     * valid at an older one keeps its meaning. INI-level files ignore the setting.
     *
     * @return the minor version, from {@code 0} through {@link XiniLanguage#versionMinor()}
     * @since 0.2.0
     */
    @Contract(pure = true)
    public int versionMinor() {
        return this.versionMinor;
    }

    /**
     * Returns options for another minor language version.
     *
     * <p>A caller that parses a file by its own marker uses {@link #forVersion} instead.
     *
     * @param minor minor language version, from {@code 0} through {@link XiniLanguage#versionMinor()}
     * @return these options when nothing changes, otherwise a new immutable option set
     * @throws IllegalArgumentException if {@code minor} lies outside the supported versions
     * @since 0.2.0
     */
    @NotNull
    @Contract(pure = true)
    public XiniParseOptions withVersionMinor(final int minor) {
        if (minor < 0 || minor > XiniLanguage.versionMinor()) {
            throw new IllegalArgumentException("minor version must be in [0, " + XiniLanguage.versionMinor() + "]: "
                    + minor);
        }
        return this.versionMinor == minor ? this
                : new XiniParseOptions(this.profile, this.limits, this.scriptStructure, this.docComments, minor);
    }

    /**
     * Returns options for the language version that the marker of a file names.
     *
     * <p>Documentation comments and the other additions of version 1.1 belong to version 1.1 and later. A file without
     * a valid marker, a file at {@code #xini 1} or {@code #xini 1.0} and a file at INI level do not have them, whatever
     * these options say; such a file is read at minor version {@code 0}.
     *
     * @param detection level and marker found in the file
     * @return these options when they already fit the version, otherwise a new immutable option set
     * @throws NullPointerException if {@code detection} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @Contract(pure = true)
    public XiniParseOptions forVersion(@NotNull final LevelDetection detection) {
        Objects.requireNonNull(detection, "detection");
        final boolean newer = detection.level() == XiniLevel.XINI
                && detection.marker() == LevelDetection.MarkerState.VALID
                && (detection.markerMajor() > 1 || detection.markerMajor() == 1 && detection.markerMinor() >= 1);
        final int minor = newer ? Math.min(Math.max(detection.markerMinor(), 1), XiniLanguage.versionMinor()) : 0;
        return this.withDocComments(newer).withVersionMinor(minor);
    }

    /**
     * Compares the profile, frontend limits, script representation, documentation setting and minor version by value.
     *
     * @param other value to compare
     * @return {@code true} when all five properties are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final XiniParseOptions that
                && this.profile == that.profile && this.limits.equals(that.limits)
                && this.scriptStructure == that.scriptStructure && this.docComments == that.docComments
                && this.versionMinor == that.versionMinor);
    }

    /**
     * Returns a deterministic hash over the profile, limits, script representation, documentation setting and minor
     * version.
     *
     * @return a hash consistent with {@link #equals(Object)}
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return 31 * (31 * (31 * (31 * this.profile.ordinal() + this.limits.hashCode())
                + this.scriptStructure.ordinal()) + (this.docComments ? 1 : 0)) + this.versionMinor;
    }

    /**
     * Returns the profile id, bounded limit summary, script representation, documentation setting and minor version.
     *
     * @return a source-text-free option summary
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "XiniParseOptions[profile=" + this.profile.id() + ", limits=" + this.limits
                + ", scripts=" + this.scriptStructure + ", docs=" + this.docComments + ", minor=" + this.versionMinor
                + ']';
    }
}
