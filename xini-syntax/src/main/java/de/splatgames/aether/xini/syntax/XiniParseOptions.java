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
 * every file and have no unlimited sentinel. Copies are immutable and thread-safe.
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
            XiniProfile.INI_1, SyntaxLimits.defaults(), ScriptStructure.OPAQUE);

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
     * Stores one immutable option set.
     *
     * @param profile INI loader profile
     * @param limits frontend limits
     * @param scriptStructure script-body representation
     */
    private XiniParseOptions(@NotNull final XiniProfile profile,
                             @NotNull final SyntaxLimits limits,
                             @NotNull final ScriptStructure scriptStructure) {
        this.profile = profile;
        this.limits = limits;
        this.scriptStructure = scriptStructure;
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
        return new XiniParseOptions(Objects.requireNonNull(profile, "profile"), this.limits, this.scriptStructure);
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
        return new XiniParseOptions(this.profile, Objects.requireNonNull(limits, "limits"), this.scriptStructure);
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
        return new XiniParseOptions(this.profile, this.limits, Objects.requireNonNull(structure, "structure"));
    }

    /**
     * Compares the profile, frontend limits and script representation by value.
     *
     * @param other value to compare
     * @return {@code true} when all three properties are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final XiniParseOptions that
                && this.profile == that.profile && this.limits.equals(that.limits)
                && this.scriptStructure == that.scriptStructure);
    }

    /**
     * Returns a deterministic hash over the profile, limits and script representation.
     *
     * @return a hash consistent with {@link #equals(Object)}
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return 31 * (31 * this.profile.ordinal() + this.limits.hashCode()) + this.scriptStructure.ordinal();
    }

    /**
     * Returns the profile id, bounded limit summary and script representation.
     *
     * @return a source-text-free option summary
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "XiniParseOptions[profile=" + this.profile.id() + ", limits=" + this.limits
                + ", scripts=" + this.scriptStructure + ']';
    }
}
