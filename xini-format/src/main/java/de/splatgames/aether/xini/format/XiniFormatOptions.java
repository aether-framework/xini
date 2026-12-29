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

package de.splatgames.aether.xini.format;

import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Configures syntax-preserving formatting of XINI and opt-in INI-level source text.
 *
 * <p>Defaults preserve the first source line ending, retain at most one blank line, indent by four spaces, leave
 * conditional branch items at their current level, keep INI-level files unchanged, do not add a marker, put known
 * modifiers in canonical order, and use raw single quotes for eligible include paths. Type names stay as written.
 * Script forms receive canonical layout only when a file header requests {@code #scripts allow}.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=formatOptions :
 * final XiniFormatOptions options = XiniFormatOptions.builder()
 *         .indentBranches(true)
 *         .build();
 * final XiniFormatResult result = XiniFormatter.create(options).format(SourceUnit.standalone(
 *         SourceText.of("app.xini", "#xini 1\n#if DEBUG\nlevel=\"debug\"\n#endif\n")));
 * return result.text();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Value semantics and thread safety</h2>
 * Instances are immutable, compare every setting by value and are thread-safe. Builders are mutable, remain usable
 * after {@link Builder#build()}, and are confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniFormatter
 * @see Builder
 */
@SuppressWarnings("EnumOrdinal")
public final class XiniFormatOptions {

    /**
     * Shared default option value.
     */
    @NotNull
    private static final XiniFormatOptions DEFAULTS = new Builder().build();

    /**
     * Maximum blank lines retained between items.
     */
    private final int maxBlankLines;

    /**
     * Output line-ending policy.
     */
    @NotNull
    private final LineEnding lineEnding;

    /**
     * Spaces represented by one indentation level when tabs are disabled.
     */
    private final int indentWidth;

    /**
     * Whether indentation levels are tabs.
     */
    private final boolean useTabs;

    /**
     * Whether conditional branch items receive one indentation level.
     */
    private final boolean indentBranches;

    /**
     * Policy for INI-level files.
     */
    @NotNull
    private final IniLevel iniLevel;

    /**
     * Whether a missing XINI marker is inserted.
     */
    private final boolean addMarker;

    /**
     * Whether known modifiers are put into canonical order.
     */
    private final boolean sortModifiers;

    /**
     * Whether eligible include paths are changed to raw single quotes.
     */
    private final boolean quoteIncludePaths;

    /**
     * Syntax profile and bounded parser limits.
     */
    @NotNull
    private final XiniParseOptions parseOptions;

    /**
     * Optional level overriding marker and file-name detection.
     */
    @Nullable
    private final XiniLevel forcedLevel;

    /**
     * Snapshots every setting of one builder.
     *
     * @param builder mutable settings to copy
     */
    private XiniFormatOptions(@NotNull final Builder builder) {
        this.maxBlankLines = builder.maxBlankLines;
        this.lineEnding = builder.lineEnding;
        this.indentWidth = builder.indentWidth;
        this.useTabs = builder.useTabs;
        this.indentBranches = builder.indentBranches;
        this.iniLevel = builder.iniLevel;
        this.addMarker = builder.addMarker;
        this.sortModifiers = builder.sortModifiers;
        this.quoteIncludePaths = builder.quoteIncludePaths;
        this.parseOptions = builder.parseOptions;
        this.forcedLevel = builder.forcedLevel;
    }

    /**
     * Returns the shared immutable default option value.
     *
     * @return one blank line, preserved endings, four spaces, kept INI files and canonical safe rewrites
     */
    @NotNull
    @Contract(pure = true)
    public static XiniFormatOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Starts a mutable builder with the documented defaults.
     *
     * @return a new builder
     */
    @NotNull
    @Contract("-> new")
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Starts a mutable builder initialized from every setting of this value.
     *
     * @return a new independent builder
     */
    @NotNull
    @Contract("-> new")
    public Builder toBuilder() {
        return new Builder(this);
    }

    /**
     * Returns the maximum whitespace-only lines preserved between adjacent items.
     *
     * @return an inclusive value in {@code [0, 100]}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = 100) int maxBlankLines() {
        return this.maxBlankLines;
    }

    /**
     * Returns how output line terminators are selected.
     *
     * @return the configured line-ending policy
     */
    @NotNull
    @Contract(pure = true)
    public LineEnding lineEnding() {
        return this.lineEnding;
    }

    /**
     * Returns spaces represented by one indentation level when tabs are disabled.
     *
     * @return an inclusive value in {@code [1, 16]}
     */
    @Contract(pure = true)
    public @Range(from = 1, to = 16) int indentWidth() {
        return this.indentWidth;
    }

    /**
     * Reports whether one tab is emitted for each indentation level.
     *
     * @return {@code true} for tab indentation
     */
    @Contract(pure = true)
    public boolean useTabs() {
        return this.useTabs;
    }

    /**
     * Reports whether items inside conditional branches receive one additional indentation level.
     *
     * @return {@code true} when branch items are indented
     */
    @Contract(pure = true)
    public boolean indentBranches() {
        return this.indentBranches;
    }

    /**
     * Returns whether eligible INI-level files are kept or formatted.
     *
     * <p>The {@code configparser} profile is always kept because indentation can change its meaning.
     *
     * @return the configured INI-level policy
     */
    @NotNull
    @Contract(pure = true)
    public IniLevel iniLevel() {
        return this.iniLevel;
    }

    /**
     * Reports whether the canonical {@code #xini 1} marker is inserted when no marker occupies its permitted position.
     *
     * @return {@code true} when marker insertion is requested
     */
    @Contract(pure = true)
    public boolean addMarker() {
        return this.addMarker;
    }

    /**
     * Reports whether recognized modifiers are stably ordered by their language-defined groups.
     *
     * @return {@code true} when modifiers are sorted
     */
    @Contract(pure = true)
    public boolean sortModifiers() {
        return this.sortModifiers;
    }

    /**
     * Reports whether eligible double-quoted include paths use raw single quotes in output.
     *
     * <p>A path containing a backslash or single quote is never requoted.
     *
     * @return {@code true} when safe include-path requoting is enabled
     */
    @Contract(pure = true)
    public boolean quoteIncludePaths() {
        return this.quoteIncludePaths;
    }

    /**
     * Returns syntax profile, script structure and bounded limits used for formatting and verification parses.
     *
     * <p>The default {@link ScriptStructure#WHEN_HEADER_ALLOWS} formats script forms only when the file header requests
     * {@code #scripts allow}. {@link ScriptStructure#OPAQUE} keeps all script forms verbatim.
     * {@link ScriptStructure#STRUCTURED} formats them in every XINI script mode, including {@code deny} and
     * {@code text}; formatting a {@code text} file can therefore change the script text returned to a loader.
     *
     * @return immutable parse options
     */
    @NotNull
    @Contract(pure = true)
    public XiniParseOptions parseOptions() {
        return this.parseOptions;
    }

    /**
     * Returns the level that overrides marker and file-name detection.
     *
     * @return forced level, or {@code null} when normal detection is used
     */
    @Nullable
    @Contract(pure = true)
    public XiniLevel forcedLevel() {
        return this.forcedLevel;
    }

    /**
     * Compares every formatter setting by value.
     *
     * @param other value to compare
     * @return {@code true} when all settings are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final XiniFormatOptions that
                && this.maxBlankLines == that.maxBlankLines
                && this.lineEnding == that.lineEnding
                && this.indentWidth == that.indentWidth
                && this.useTabs == that.useTabs
                && this.indentBranches == that.indentBranches
                && this.iniLevel == that.iniLevel
                && this.addMarker == that.addMarker
                && this.sortModifiers == that.sortModifiers
                && this.quoteIncludePaths == that.quoteIncludePaths
                && this.parseOptions.equals(that.parseOptions)
                && this.forcedLevel == that.forcedLevel);
    }

    /**
     * Returns a deterministic hash over every formatter setting.
     *
     * @return a hash consistent with {@link #equals(Object)}
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        final int forcedLevelOrdinal = this.forcedLevel == null ? -1 : this.forcedLevel.ordinal();
        return Objects.hash(this.maxBlankLines, this.lineEnding.ordinal(), this.indentWidth, this.useTabs,
                this.indentBranches, this.iniLevel.ordinal(), this.addMarker, this.sortModifiers,
                this.quoteIncludePaths, this.parseOptions, forcedLevelOrdinal);
    }

    /**
     * Returns every setting without source text.
     *
     * @return a deterministic option summary
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "XiniFormatOptions[maxBlankLines=" + this.maxBlankLines
                + ", lineEnding=" + this.lineEnding
                + ", indentWidth=" + this.indentWidth
                + ", useTabs=" + this.useTabs
                + ", indentBranches=" + this.indentBranches
                + ", iniLevel=" + this.iniLevel
                + ", addMarker=" + this.addMarker
                + ", sortModifiers=" + this.sortModifiers
                + ", quoteIncludePaths=" + this.quoteIncludePaths
                + ", parseOptions=" + this.parseOptions
                + ", forcedLevel=" + this.forcedLevel + ']';
    }

    /**
     * Selects the output line terminator.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum LineEnding {
        /**
         * Uses the first CRLF, LF or lone CR terminator in the input, or LF when none exists.
         */
        PRESERVE,
        /**
         * Uses LF.
         */
        LF,
        /**
         * Uses CRLF.
         */
        CRLF,
        /**
         * Uses lone CR.
         */
        CR
    }

    /**
     * Selects whether INI-level layout is eligible for formatting.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum IniLevel {
        /**
         * Returns every INI-level file byte-identically with an informational diagnostic.
         */
        KEEP,
        /**
         * Formats INI-level files except under the indentation-sensitive {@code configparser} profile.
         */
        FORMAT
    }

    /**
     * Mutably assembles one immutable formatter option value.
     *
     * <p>Each setter changes only this builder and returns it. Each {@link #build()} call snapshots the current fields;
     * later setter calls do not affect an existing value. Instances are confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see XiniFormatOptions
     */
    @ApiStatus.Experimental
    public static final class Builder {

        /**
         * Maximum preserved blank lines copied into the next value.
         */
        private int maxBlankLines = 1;

        /**
         * Line-ending policy copied into the next value.
         */
        @NotNull
        private LineEnding lineEnding = LineEnding.PRESERVE;

        /**
         * Spaces per indentation level copied into the next value.
         */
        private int indentWidth = 4;

        /**
         * Tab-indentation flag copied into the next value.
         */
        private boolean useTabs;

        /**
         * Branch-indentation flag copied into the next value.
         */
        private boolean indentBranches;

        /**
         * INI-level policy copied into the next value.
         */
        @NotNull
        private IniLevel iniLevel = IniLevel.KEEP;

        /**
         * Marker-insertion flag copied into the next value.
         */
        private boolean addMarker;

        /**
         * Modifier-ordering flag copied into the next value.
         */
        private boolean sortModifiers = true;

        /**
         * Include-path quoting flag copied into the next value.
         */
        private boolean quoteIncludePaths = true;

        /**
         * Parse options copied into the next value.
         */
        @NotNull
        private XiniParseOptions parseOptions = XiniParseOptions.defaults()
                .withScriptStructure(ScriptStructure.WHEN_HEADER_ALLOWS);

        /**
         * Optional forced level copied into the next value.
         */
        @Nullable
        private XiniLevel forcedLevel;

        /**
         * Starts with the documented defaults.
         */
        private Builder() {
        }

        /**
         * Copies every setting from an immutable option value.
         *
         * @param options source settings
         */
        private Builder(@NotNull final XiniFormatOptions options) {
            this.maxBlankLines = options.maxBlankLines;
            this.lineEnding = options.lineEnding;
            this.indentWidth = options.indentWidth;
            this.useTabs = options.useTabs;
            this.indentBranches = options.indentBranches;
            this.iniLevel = options.iniLevel;
            this.addMarker = options.addMarker;
            this.sortModifiers = options.sortModifiers;
            this.quoteIncludePaths = options.quoteIncludePaths;
            this.parseOptions = options.parseOptions;
            this.forcedLevel = options.forcedLevel;
        }

        /**
         * Selects the maximum preserved blank-line count.
         *
         * @param value inclusive value in {@code [0, 100]}
         * @return this builder
         * @throws IllegalArgumentException if {@code value} is outside {@code [0, 100]}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder maxBlankLines(@Range(from = 0, to = 100) final int value) {
            if (value < 0 || value > 100) {
                throw new IllegalArgumentException("maxBlankLines must be in [0, 100]: " + value);
            }
            this.maxBlankLines = value;
            return this;
        }

        /**
         * Selects the output line-ending policy.
         *
         * @param value policy to retain
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder lineEnding(@NotNull final LineEnding value) {
            this.lineEnding = Objects.requireNonNull(value, "lineEnding");
            return this;
        }

        /**
         * Selects spaces represented by an indentation level when tabs are disabled.
         *
         * @param value inclusive value in {@code [1, 16]}
         * @return this builder
         * @throws IllegalArgumentException if {@code value} is outside {@code [1, 16]}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder indentWidth(@Range(from = 1, to = 16) final int value) {
            if (value < 1 || value > 16) {
                throw new IllegalArgumentException("indentWidth must be in [1, 16]: " + value);
            }
            this.indentWidth = value;
            return this;
        }

        /**
         * Selects whether indentation levels use tabs.
         *
         * @param value whether to use tabs
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder useTabs(final boolean value) {
            this.useTabs = value;
            return this;
        }

        /**
         * Selects whether conditional branch items receive one indentation level.
         *
         * @param value whether to indent branch items
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder indentBranches(final boolean value) {
            this.indentBranches = value;
            return this;
        }

        /**
         * Selects whether eligible INI-level files are kept or formatted.
         *
         * @param value policy to retain
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder iniLevel(@NotNull final IniLevel value) {
            this.iniLevel = Objects.requireNonNull(value, "iniLevel");
            return this;
        }

        /**
         * Selects whether to insert the canonical marker when one is absent.
         *
         * @param value whether to add the marker
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder addMarker(final boolean value) {
            this.addMarker = value;
            return this;
        }

        /**
         * Selects whether recognized modifiers are stably put into canonical order.
         *
         * @param value whether to sort modifiers
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder sortModifiers(final boolean value) {
            this.sortModifiers = value;
            return this;
        }

        /**
         * Selects whether eligible include paths use raw single quotes.
         *
         * @param value whether to requote eligible paths
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder quoteIncludePaths(final boolean value) {
            this.quoteIncludePaths = value;
            return this;
        }

        /**
         * Selects profile, script structure and bounded limits used by formatting parses.
         *
         * <p>{@link ScriptStructure#WHEN_HEADER_ALLOWS} formats script forms only after {@code #scripts allow};
         * {@link ScriptStructure#OPAQUE} keeps all script forms verbatim, while {@link ScriptStructure#STRUCTURED}
         * formats them in {@code deny} and {@code text} files too. The latter can change a text-mode script value.
         *
         * @param value immutable parse options
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder parseOptions(@NotNull final XiniParseOptions value) {
            this.parseOptions = Objects.requireNonNull(value, "parseOptions");
            return this;
        }

        /**
         * Selects an optional language level that overrides normal detection.
         *
         * @param value forced level, or {@code null} to use marker and file-name detection
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder forcedLevel(@Nullable final XiniLevel value) {
            this.forcedLevel = value;
            return this;
        }

        /**
         * Snapshots every current setting without consuming this builder.
         *
         * @return a new immutable option value
         */
        @NotNull
        @Contract("-> new")
        public XiniFormatOptions build() {
            return new XiniFormatOptions(this);
        }
    }
}
