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

package de.splatgames.aether.xini.model.load;

import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Locale;
import java.util.Objects;

/**
 * Configures one immutable model load over one resource snapshot.
 *
 * <p>A forced language level applies to the root file alone; each included file resolves its own level from its marker
     * and extension. The default language level is automatic, the profile is {@link XiniProfile#INI_1}, and both syntax
     * and load limits
 * use their finite default presets. The host is silent about scripts, which grants {@code deny}, and a marker is not
 * required. Equality uses the identity of the resource snapshot because it is the memo of one load. The deterministic
 * hash deliberately omits that identity. Instances are immutable and thread-safe.
 *
 * <h2>INI section paths</h2>
 * INI section names remain one opaque segment by default. A host can select a visible Unicode scalar separator to split
 * section names literally; keys remain opaque and XINI-level files ignore the option.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=iniSectionSeparator :
 * final SourceLoader decoder = XiniResolvers.decoder(
 *         StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
 * final ResourceResolver files = XiniResolvers.memory(Map.of("legacy.ini",
 *         "[server.http]\nport = 9090\n".getBytes(StandardCharsets.UTF_8)), decoder);
 * final ResourceSnapshot resources = XiniResolvers.snapshot(files);
 * final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("legacy.ini", null);
 * final LoadKey key = LoadKey.of(found.resource());
 * final XiniLoadOptions options = XiniLoadOptions.of(resources).withIniSectionSeparator('.');
 * final QueryEvaluator evaluator = QueryEvaluator.builder()
 *         .input(XiniModelQueries.LOAD_OPTIONS, key, options)
 *         .build();
 * final XiniResolvedSnapshot snapshot = evaluator.get(XiniModelQueries.SNAPSHOT, key);
 * return snapshot.contains(XiniPath.of("server", "http", "port"));
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class XiniLoadOptions {

    /**
     * Sentinel indicating that INI section names remain one opaque segment.
     */
    public static final int NO_INI_SECTION_SEPARATOR = -1;

    /**
     * Resource memo owned by one load.
     */
    @NotNull
    private final ResourceSnapshot resources;
    /**
     * Forced language level, or null for automatic detection.
     */
    @Nullable
    private final XiniLevel forcedLevel;
    /**
     * INI loader profile.
     */
    @NotNull
    private final XiniProfile profile;
    /**
     * Model-layer resource limits.
     */
    @NotNull
    private final LoadLimits limits;
    /**
     * Syntax-layer resource limits.
     */
    @NotNull
    private final SyntaxLimits syntaxLimits;
    /**
     * Code point that splits INI section names, or {@link #NO_INI_SECTION_SEPARATOR}.
     */
    private final int iniSectionSeparator;
    /**
     * Host symbols and pinned built-ins visible to conditional evaluation.
     */
    @NotNull
    private final XiniSymbols symbols;
    /**
     * Host ceiling for script modes by resource identity.
     */
    @NotNull
    private final ScriptCeiling scriptCeiling;
    /**
     * Whether extension-selected XINI files require a marker.
     */
    private final boolean markerRequired;

    /**
     * Stores one immutable option value.
     *
     * @param resources resource memo
     * @param forcedLevel forced language level, or {@code null}
     * @param profile INI loader profile
     * @param limits model limits
     * @param syntaxLimits syntax limits
     * @param iniSectionSeparator INI section-name separator, or the sentinel
     * @param symbols host symbols and pinned built-ins
     * @param scriptCeiling host script ceiling
     * @param markerRequired whether extension-selected XINI files require a marker
     */
    private XiniLoadOptions(@NotNull final ResourceSnapshot resources, @Nullable final XiniLevel forcedLevel,
                            @NotNull final XiniProfile profile, @NotNull final LoadLimits limits,
                            @NotNull final SyntaxLimits syntaxLimits, final int iniSectionSeparator,
                            @NotNull final XiniSymbols symbols, @NotNull final ScriptCeiling scriptCeiling,
                            final boolean markerRequired) {
        this.resources = resources;
        this.forcedLevel = forcedLevel;
        this.profile = profile;
        this.limits = limits;
        this.syntaxLimits = syntaxLimits;
        this.iniSectionSeparator = iniSectionSeparator;
        this.symbols = symbols;
        this.scriptCeiling = scriptCeiling;
        this.markerRequired = markerRequired;
    }

    /**
     * Creates default options for one resource snapshot.
     *
     * @param resources the one memoizing snapshot of the load
     * @return a new immutable option value
     * @throws NullPointerException if {@code resources} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new")
    public static XiniLoadOptions of(@NotNull final ResourceSnapshot resources) {
        return new XiniLoadOptions(Objects.requireNonNull(resources, "resources"), null, XiniProfile.INI_1,
                LoadLimits.defaults(), SyntaxLimits.defaults(), NO_INI_SECTION_SEPARATOR, XiniSymbols.platform(),
                ScriptCeiling.silent(), false);
    }

    /**
     * Returns the one resource snapshot used throughout the load.
     *
     * @return the memoizing resource snapshot
     */
    @NotNull
    @Contract(pure = true)
    public ResourceSnapshot resources() {
        return this.resources;
    }

    /**
     * Returns the host-forced root level.
     *
     * <p>Included files always use automatic marker and extension detection, even when this value is non-null.
     *
     * @return the forced root level, or {@code null} for automatic detection
     */
    @Nullable
    @Contract(pure = true)
    public XiniLevel forcedLevel() {
        return this.forcedLevel;
    }

    /**
     * Returns the profile used by INI-level files.
     *
     * @return the non-null loader profile
     */
    @NotNull
    @Contract(pure = true)
    public XiniProfile profile() {
        return this.profile;
    }

    /**
     * Returns the model-layer finite limits.
     *
     * @return the immutable load limits
     */
    @NotNull
    @Contract(pure = true)
    public LoadLimits limits() {
        return this.limits;
    }

    /**
     * Returns the lexer and parser limits.
     *
     * @return the immutable syntax limits
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxLimits syntaxLimits() {
        return this.syntaxLimits;
    }

    /**
     * Returns the code point that splits INI section names into path segments.
     *
     * <p>The default sentinel {@link #NO_INI_SECTION_SEPARATOR} keeps every INI section name opaque. The setting never
     * splits keys and has no effect on files at XINI level.
     *
     * @return the separator code point, or {@link #NO_INI_SECTION_SEPARATOR}
     */
    @Contract(pure = true)
    public @Range(from = -1, to = Character.MAX_CODE_POINT) int iniSectionSeparator() {
        return this.iniSectionSeparator;
    }

    /**
     * Returns host symbols and pinned built-ins used by conditional evaluation.
     *
     * <p>The default captures the running platform when {@link #of(ResourceSnapshot)} is called. Hosts normally pass a
     * table from {@link XiniSymbols#builder()}; an existing file layer is accepted and acts as host input for the load.
     *
     * @return immutable symbol table
     */
    @NotNull
    @Contract(pure = true)
    public XiniSymbols symbols() {
        return this.symbols;
    }

    /**
     * Returns the host ceiling used to derive each file's effective script mode.
     *
     * <p>The default is {@link ScriptCeiling#silent()}, so no script runs without an explicit host grant.
     *
     * @return the immutable script ceiling
     */
    @NotNull
    @Contract(pure = true)
    public ScriptCeiling scriptCeiling() {
        return this.scriptCeiling;
    }

    /**
     * Reports whether an extension-selected XINI file must carry a marker.
     *
     * @return whether a missing marker is an error instead of a lint
     */
    @Contract(pure = true)
    public boolean isMarkerRequired() {
        return this.markerRequired;
    }

    /**
     * Returns a copy with another host symbol table.
     *
     * @param symbols immutable host symbols and pinned built-ins
     * @return a new immutable option value
     * @throws NullPointerException if {@code symbols} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniLoadOptions withSymbols(@NotNull final XiniSymbols symbols) {
        return new XiniLoadOptions(this.resources, this.forcedLevel, this.profile, this.limits, this.syntaxLimits,
                this.iniSectionSeparator, Objects.requireNonNull(symbols, "symbols"), this.scriptCeiling,
                this.markerRequired);
    }

    /**
     * Returns a copy with another host script ceiling.
     *
     * @param ceiling immutable ceiling by resource identity
     * @return a new immutable option value
     * @throws NullPointerException if {@code ceiling} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniLoadOptions withScriptCeiling(@NotNull final ScriptCeiling ceiling) {
        return new XiniLoadOptions(this.resources, this.forcedLevel, this.profile, this.limits, this.syntaxLimits,
                this.iniSectionSeparator, this.symbols, Objects.requireNonNull(ceiling, "ceiling"),
                this.markerRequired);
    }

    /**
     * Returns a copy that selects whether extension-selected XINI files require a marker.
     *
     * <p>When required, a {@code .xini} file without a marker reports {@code XINI0006} instead of the configurable
     * {@code XINI0005} lint. A host-forced language level is unaffected.
     *
     * @param required whether a marker is required
     * @return a new immutable option value
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniLoadOptions withMarkerRequired(final boolean required) {
        return new XiniLoadOptions(this.resources, this.forcedLevel, this.profile, this.limits, this.syntaxLimits,
                this.iniSectionSeparator, this.symbols, this.scriptCeiling, required);
    }

    /**
     * Returns a copy that splits INI section names at one visible Unicode scalar value.
     *
     * <p>The split is literal and preserves blanks in each non-empty part. Empty parts are rejected during loading with
     * {@code XINI1200}. The option applies under every INI profile, never to keys, and never at XINI level.
     *
     * @param codePoint visible Unicode scalar separator
     * @return a new immutable option value
     * @throws IllegalArgumentException if {@code codePoint} is not a Unicode scalar value, is a space or tab, or is an
     *         ISO control character
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniLoadOptions withIniSectionSeparator(
            @Range(from = 0, to = Character.MAX_CODE_POINT) final int codePoint) {
        if (!Character.isValidCodePoint(codePoint) || (codePoint >= Character.MIN_SURROGATE
                && codePoint <= Character.MAX_SURROGATE) || codePoint == ' ' || codePoint == '\t'
                || Character.isISOControl(codePoint)) {
            throw new IllegalArgumentException("iniSectionSeparator must be a visible character: "
                    + codePoint(codePoint));
        }
        return new XiniLoadOptions(this.resources, this.forcedLevel, this.profile, this.limits, this.syntaxLimits,
                codePoint, this.symbols, this.scriptCeiling, this.markerRequired);
    }

    /**
     * Returns a copy that keeps each INI section name as one opaque segment.
     *
     * @return a new immutable option value with {@link #NO_INI_SECTION_SEPARATOR}
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public XiniLoadOptions withoutIniSectionSeparator() {
        return new XiniLoadOptions(this.resources, this.forcedLevel, this.profile, this.limits, this.syntaxLimits,
                NO_INI_SECTION_SEPARATOR, this.symbols, this.scriptCeiling, this.markerRequired);
    }

    /**
     * Returns a copy with a forced or automatic root language level.
     *
     * <p>The setting never propagates through an include: every included file is classified from its own marker and
     * extension.
     *
     * @param level forced root level, or {@code null} for automatic detection
     * @return a new immutable option value
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniLoadOptions withForcedLevel(@Nullable final XiniLevel level) {
        return new XiniLoadOptions(this.resources, level, this.profile, this.limits, this.syntaxLimits,
                this.iniSectionSeparator, this.symbols, this.scriptCeiling, this.markerRequired);
    }

    /**
     * Returns a copy with another INI loader profile.
     *
     * @param profile profile for INI-level files
     * @return a new immutable option value
     * @throws NullPointerException if {@code profile} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniLoadOptions withProfile(@NotNull final XiniProfile profile) {
        return new XiniLoadOptions(this.resources, this.forcedLevel, Objects.requireNonNull(profile, "profile"),
                this.limits, this.syntaxLimits, this.iniSectionSeparator, this.symbols, this.scriptCeiling,
                this.markerRequired);
    }

    /**
     * Returns a copy with another model limit set.
     *
     * @param limits finite model limits
     * @return a new immutable option value
     * @throws NullPointerException if {@code limits} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniLoadOptions withLimits(@NotNull final LoadLimits limits) {
        return new XiniLoadOptions(this.resources, this.forcedLevel, this.profile,
                Objects.requireNonNull(limits, "limits"), this.syntaxLimits, this.iniSectionSeparator,
                this.symbols, this.scriptCeiling, this.markerRequired);
    }

    /**
     * Returns a copy with another syntax limit set.
     *
     * @param limits finite lexer and parser limits
     * @return a new immutable option value
     * @throws NullPointerException if {@code limits} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniLoadOptions withSyntaxLimits(@NotNull final SyntaxLimits limits) {
        return new XiniLoadOptions(this.resources, this.forcedLevel, this.profile, this.limits,
                Objects.requireNonNull(limits, "limits"), this.iniSectionSeparator,
                this.symbols, this.scriptCeiling, this.markerRequired);
    }

    /**
     * Compares the snapshot by identity and settings structurally.
     *
     * @param other value to compare
     * @return whether both values configure the same load memo and settings
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final XiniLoadOptions that
                && this.resources == that.resources
                && this.forcedLevel == that.forcedLevel
                && this.profile == that.profile
                && this.iniSectionSeparator == that.iniSectionSeparator
                && this.markerRequired == that.markerRequired
                && this.limits.equals(that.limits)
                && this.syntaxLimits.equals(that.syntaxLimits)
                && this.symbols.equals(that.symbols)
                && this.scriptCeiling.equals(that.scriptCeiling));
    }

    /**
     * Hashes settings without exposing resource-snapshot identity.
     *
     * @return a deterministic hash consistent with equality
     */
    @Override
    @SuppressWarnings("EnumOrdinal")
    public int hashCode() {
        int result = this.limits.hashCode();
        result = 31 * result + this.syntaxLimits.hashCode();
        result = 31 * result + this.profile.ordinal();
        result = 31 * result + (this.forcedLevel == null ? 0 : this.forcedLevel.ordinal() + 1);
        result = 31 * result + this.iniSectionSeparator;
        result = 31 * result + this.symbols.hashCode();
        result = 31 * result + this.scriptCeiling.hashCode();
        return 31 * result + Boolean.hashCode(this.markerRequired);
    }

    /**
     * Returns settings without resource identity or file content.
     *
     * @return a bounded option summary
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniLoadOptions[profile=" + this.profile.id() + ", level="
                + (this.forcedLevel == null ? "auto" : this.forcedLevel.name().toLowerCase(Locale.ROOT))
                + (this.iniSectionSeparator < 0 ? "" : ", iniSectionSeparator=" + codePoint(this.iniSectionSeparator))
                + ", symbols=" + this.symbols.size()
                + (this.scriptCeiling.equals(ScriptCeiling.silent()) ? "" : ", scripts=" + this.scriptCeiling)
                + (this.markerRequired ? ", markerRequired" : "") + ", " + this.limits + ']';
    }

    /**
     * Formats any integer as the stable code-point notation used by validation messages.
     *
     * @param value integer to format
     * @return {@code U+} followed by at least four upper-case hexadecimal digits
     */
    @NotNull
    private static String codePoint(final int value) {
        return "U+" + String.format(Locale.ROOT, "%04X", value);
    }
}
