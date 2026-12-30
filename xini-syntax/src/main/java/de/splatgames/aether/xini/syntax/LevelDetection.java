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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.internal.MarkerScan;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Describes the deterministic language-level resolution of one source text.
 *
 * <p>The result retains the marker state even when an explicit level overrides it. Marker offsets are UTF-16 ranges of
 * the marker line without its line terminator. Instances contain no source text, are immutable and are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
@SuppressWarnings("EnumOrdinal")
public final class LevelDetection {

    /**
     * Identifies the rule that selected the effective language level.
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
         * An explicit host argument selected the level.
         */
        FORCED,
        /**
         * A marker selected XINI level: a well-formed one, or a malformed one that gives a version or stands in a file
         * named {@code .xini}.
         */
        MARKER,
        /**
         * The file-name extension selected the level.
         */
        EXTENSION,
        /**
         * The absence of a stronger signal selected INI level.
         */
        DEFAULT
    }

    /**
     * Classifies the marker candidate in its permitted source position.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum MarkerState {
        /**
         * No marker-like line occupies the marker position.
         */
        NONE,
        /**
         * The marker has a supported canonical version.
         */
        VALID,
        /**
         * The marker has a canonical version newer than the library supports.
         */
        UNSUPPORTED,
        /**
         * A marker-like line has a malformed version suffix.
         */
        MALFORMED
    }

    /**
     * Effective language level.
     */
    @NotNull
    private final XiniLevel level;
    /**
     * Rule that selected the effective level.
     */
    @NotNull
    private final Reason reason;
    /**
     * Marker classification.
     */
    @NotNull
    private final MarkerState marker;
    /**
     * Marker major version, or {@code -1}.
     */
    private final int markerMajor;
    /**
     * Marker minor version, or {@code -1}.
     */
    private final int markerMinor;
    /**
     * Inclusive marker offset, or {@code -1}.
     */
    private final int markerStart;
    /**
     * Exclusive marker offset, or {@code -1}.
     */
    private final int markerEnd;
    /**
     * What is wrong with a malformed marker, or {@code null} for every other state.
     *
     * @since 0.2.0
     */
    @Nullable
    private final MarkerScan.Fault markerFault;

    /**
     * Stores one already-resolved detection.
     *
     * @param level effective level
     * @param reason resolution reason
     * @param marker marker state
     * @param markerMajor marker major or {@code -1}
     * @param markerMinor marker minor or {@code -1}
     * @param markerStart marker start or {@code -1}
     * @param markerEnd marker end or {@code -1}
     * @param markerFault what is wrong with a malformed marker, or {@code null} for every other state
     * @throws NullPointerException if {@code level}, {@code reason} or {@code marker} is {@code null}
     */
    LevelDetection(@NotNull final XiniLevel level,
                   @NotNull final Reason reason,
                   @NotNull final MarkerState marker,
                   final int markerMajor,
                   final int markerMinor,
                   final int markerStart,
                   final int markerEnd,
                   @Nullable final MarkerScan.Fault markerFault) {
        this.level = Objects.requireNonNull(level, "level");
        this.reason = Objects.requireNonNull(reason, "reason");
        this.marker = Objects.requireNonNull(marker, "marker");
        this.markerMajor = markerMajor;
        this.markerMinor = markerMinor;
        this.markerStart = markerStart;
        this.markerEnd = markerEnd;
        this.markerFault = markerFault;
    }

    /**
     * Returns the effective language level.
     *
     * @return the selected level
     */
    @NotNull
    @Contract(pure = true)
    public XiniLevel level() {
        return this.level;
    }

    /**
     * Returns the rule that selected the effective level.
     *
     * @return the resolution reason
     */
    @NotNull
    @Contract(pure = true)
    public Reason reason() {
        return this.reason;
    }

    /**
     * Returns the classification of the marker-position line.
     *
     * @return the marker state
     */
    @NotNull
    @Contract(pure = true)
    public MarkerState marker() {
        return this.marker;
    }

    /**
     * Returns the parsed marker major version.
     *
     * @return the major version for a valid or unsupported marker, otherwise {@code -1}
     */
    @Contract(pure = true)
    public int markerMajor() {
        return this.markerMajor;
    }

    /**
     * Returns the parsed marker minor version.
     *
     * @return the minor version for a valid or unsupported marker, otherwise {@code -1}
     */
    @Contract(pure = true)
    public int markerMinor() {
        return this.markerMinor;
    }

    /**
     * Returns the inclusive UTF-16 marker-line start.
     *
     * @return the start offset, or {@code -1} when no marker candidate exists
     */
    @Contract(pure = true)
    public int markerStart() {
        return this.markerStart;
    }

    /**
     * Returns the exclusive UTF-16 marker-line end before its terminator.
     *
     * @return the end offset, or {@code -1} when no marker candidate exists
     */
    @Contract(pure = true)
    public int markerEnd() {
        return this.markerEnd;
    }

    /**
     * Builds the level-resolution diagnostic associated with the marker state.
     *
     * <p>The source id must identify the text that was scanned. A supported marker normally produces no diagnostic.
     * Unsupported and malformed markers are errors at XINI level. A malformed marker that did not select XINI level
     * is an ordinary comment and gets the warning {@code XINI0004}. Any marker candidate is an informational ignored
     * marker under a forced INI level.
     *
     * @param unit source unit that owns the scanned text
     * @return an unmodifiable list containing zero or one diagnostic
     * @throws NullPointerException if {@code unit} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Diagnostic> diagnostics(@NotNull final SourceId unit) {
        Objects.requireNonNull(unit, "unit");
        if (this.marker == MarkerState.NONE) {
            return List.of();
        }
        final Span span = Span.of(unit, this.markerStart, this.markerEnd);
        if (this.level == XiniLevel.XINI && this.marker == MarkerState.UNSUPPORTED) {
            final String version = this.markerMinor == 0
                    ? Integer.toString(this.markerMajor) : this.markerMajor + "." + this.markerMinor;
            return List.of(Diagnostic.builder(XiniSyntaxCodes.UNSUPPORTED_VERSION,
                            XiniSyntaxCodes.UNSUPPORTED_VERSION.message(
                                    Arg.code("version", version),
                                    Arg.code("max", XiniLanguage.versionMajor() + "." + XiniLanguage.versionMinor())))
                    .label(Label.primary(span)).build());
        }
        if (this.level == XiniLevel.XINI && this.marker == MarkerState.MALFORMED) {
            return List.of(Diagnostic.builder(XiniSyntaxCodes.MALFORMED_MARKER,
                            XiniSyntaxCodes.MALFORMED_MARKER.message(Arg.text("problem", problem(
                                    Objects.requireNonNull(this.markerFault, "markerFault")))))
                    .label(Label.primary(span)).build());
        }
        if (this.marker == MarkerState.MALFORMED && this.reason != Reason.FORCED) {
            return List.of(Diagnostic.builder(XiniSyntaxCodes.MARKER_IS_COMMENT,
                            Message.text("this `#xini` line is read as a comment: " + problem(
                                    Objects.requireNonNull(this.markerFault, "markerFault"))))
                    .label(Label.primary(span)).build());
        }
        if (this.level == XiniLevel.INI && this.reason == Reason.FORCED) {
            return List.of(Diagnostic.builder(XiniSyntaxCodes.FORCED_INI_LEVEL,
                            XiniSyntaxCodes.FORCED_INI_LEVEL.message())
                    .label(Label.primary(span)).build());
        }
        return List.of();
    }

    /**
     * Says what is wrong with a malformed marker.
     *
     * @param fault what is wrong
     * @return the text of the message
     * @since 0.2.0
     */
    @NotNull
    private static String problem(@NotNull final MarkerScan.Fault fault) {
        return switch (fault) {
            case NO_VERSION -> "`#xini` needs a version, such as `#xini 1` or `#xini 1.1`";
            case NOT_A_VERSION -> "this is not a version of XINI; write `#xini 1` or `#xini 1.1`";
            case TEXT_BEHIND_VERSION -> "nothing may follow the version here, not even a comment";
        };
    }

    /**
     * Compares all resolved values and offsets.
     *
     * @param other value to compare
     * @return {@code true} when all properties are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final LevelDetection that
                && this.level == that.level && this.reason == that.reason && this.marker == that.marker
                && this.markerMajor == that.markerMajor && this.markerMinor == that.markerMinor
                && this.markerStart == that.markerStart && this.markerEnd == that.markerEnd
                && this.markerFault == that.markerFault);
    }

    /**
     * Returns a deterministic hash over enum ordinals, versions and offsets.
     *
     * @return a hash consistent with {@link #equals(Object)}
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        int result = this.level.ordinal();
        result = 31 * result + this.reason.ordinal();
        result = 31 * result + this.marker.ordinal();
        result = 31 * result + this.markerMajor;
        result = 31 * result + this.markerMinor;
        result = 31 * result + this.markerStart;
        result = 31 * result + this.markerEnd;
        return result;
    }

    /**
     * Returns the level, reason, marker state and marker range without source text.
     *
     * @return a bounded detection summary
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        if (this.marker == MarkerState.NONE) {
            return "LevelDetection[" + this.level + ", " + this.reason + ", " + this.marker + ']';
        }
        final String version = this.markerMajor < 0 ? "" : " " + this.markerMajor + '.' + this.markerMinor;
        return "LevelDetection[" + this.level + ", " + this.reason + ", " + this.marker + version
                + " @" + this.markerStart + ".." + this.markerEnd + ']';
    }
}
