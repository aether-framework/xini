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
package de.splatgames.aether.xini.syntax.parse;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.syntax.diagnostic.XiniDirectiveCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.internal.FeatureNames;
import de.splatgames.aether.xini.syntax.lifecycle.FeatureTable;
import de.splatgames.aether.xini.syntax.lifecycle.XiniFeature;
import de.splatgames.aether.xini.syntax.lifecycle.XiniFeatureStage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Checks a well-formed {@code #feature} line against a feature table.
 *
 * <p>The checks run in a fixed order and only the first failure is reported: the release line ({@code XINI0224}),
 * a withdrawn or removed feature ({@code XINI0226}), a stable or deprecated one ({@code XINI0227}), an unknown name
 * ({@code XINI0223}), the stage word ({@code XINI0225}) and the language version ({@code XINI0008}). An older release
 * line with an unknown name is a misspelling and goes to the unknown-name check, because names are never forgotten.
 * A stable or deprecated feature requested for the running or an older release line is only the warning
 * {@code XINI0227}: the file sits on disk while the host upgrades the library, and the upgrade must not break it. The
 * stage word does not matter then either. The errors stay for an unfinished feature of an older line, whose meaning
 * may have changed, and for every newer line.
 * Whether the host grants the feature is decided after the parse, where the grant is known. No message quotes anything
 * but the name, the stage words and release lines, so no value of the file reaches a diagnostic.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class FeatureLines {

    /**
     * Prevents instances of the stateless checker.
     */
    private FeatureLines() {
        throw new AssertionError("no instances");
    }

    /**
     * Checks one request and returns its first failure.
     *
     * @param table feature table of the running release
     * @param written stage word of the line, preview or experimental
     * @param name feature name of the line
     * @param line release line of the line
     * @param fileMajor major language version the file declares
     * @param fileMinor minor language version the file declares
     * @param span span of the whole line from the keyword to the release line
     * @return the diagnostic of the first failure, or {@code null} when the line passes every check
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code line} is not a release line
     */
    @Nullable
    static Diagnostic check(@NotNull final FeatureTable table, @NotNull final XiniFeatureStage written,
                            @NotNull final String name, @NotNull final String line, final int fileMajor,
                            final int fileMinor, @NotNull final Span span) {
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(written, "written");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(span, "span");
        final String running = table.releaseLine();
        final XiniFeature feature = table.find(name);
        final int direction = FeatureNames.compareLines(Objects.requireNonNull(line, "line"), running);
        if (direction < 0 && feature != null && finished(effective(feature, fileMajor))) {
            return stable(feature, effective(feature, fileMajor), name, fileMajor, fileMinor, span);
        }
        if (direction > 0 || direction < 0 && feature != null) {
            return otherLine(feature, written, name, line, running, fileMajor, span);
        }
        if (feature == null) {
            return unknown(table, name, span);
        }
        final XiniFeatureStage stage = effective(feature, fileMajor);
        if (stage == XiniFeatureStage.WITHDRAWN || stage == XiniFeatureStage.REMOVED) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniDirectiveCodes.RETIRED_FEATURE,
                            XiniDirectiveCodes.RETIRED_FEATURE.message(Arg.code("name", name),
                                    Arg.text("end", stage.word()), Arg.text("line", feature.since()),
                                    Arg.text("reason", reason(feature))))
                    .primary(span, null);
            if (feature.successor() != null) {
                final Diagnostic.Builder _ = builder.help("the successor is `" + feature.successor() + "`");
            }
            return builder.build();
        }
        if (finished(stage)) {
            return stable(feature, stage, name, fileMajor, fileMinor, span);
        }
        if (stage != written) {
            return Diagnostic.builder(XiniDirectiveCodes.WRONG_FEATURE_STAGE,
                            XiniDirectiveCodes.WRONG_FEATURE_STAGE.message(Arg.code("name", name),
                                    Arg.text("actual", stage.word()), Arg.text("line", running),
                                    Arg.text("written", written.word())))
                    .primary(span, null)
                    .help("write `#feature " + stage.word() + " " + name + " for " + running + "`")
                    .build();
        }
        final String needed = feature.languageVersion();
        if (needed != null && below(fileMajor, fileMinor, needed)) {
            return Diagnostic.builder(XiniSyntaxCodes.NEEDS_VERSION, XiniSyntaxCodes.NEEDS_VERSION.message(
                            Arg.code("member", name), Arg.text("n", needed),
                            Arg.text("m", fileMajor + "." + fileMinor)))
                    .primary(span, null)
                    .help("raise the header to `#xini " + needed + "`")
                    .build();
        }
        return null;
    }

    /**
     * Builds the report of a line written for another release line.
     *
     * @param feature the entry of the name, or {@code null} when the running release does not know it
     * @param written stage word of the line
     * @param name feature name
     * @param line release line of the line
     * @param running running release line
     * @param fileMajor major language version the file declares
     * @param span span of the whole line
     * @return the {@code XINI0224} report with the help that fits the direction and the running entry
     */
    @NotNull
    private static Diagnostic otherLine(@Nullable final XiniFeature feature, @NotNull final XiniFeatureStage written,
                                        @NotNull final String name, @NotNull final String line,
                                        @NotNull final String running, final int fileMajor,
                                        @NotNull final Span span) {
        final String help;
        if (feature == null || FeatureNames.compareLines(line, running) > 0) {
            help = "this file was written for XINI " + line + "; load it with a release of line " + line;
        } else {
            final XiniFeatureStage stage = effective(feature, fileMajor);
            final String quoted = "`" + name + "`";
            // A finished stage never gets here: check reports it as XINI0227 before it asks for this report.
            if (stage == XiniFeatureStage.EXPERIMENTAL || stage == XiniFeatureStage.PREVIEW) {
                help = stage == written
                        ? quoted + " is still " + stage.word() + " in XINI " + running
                        + "; read its changes in the release notes of " + running + ", then write `for " + running
                        + "`"
                        : quoted + " is " + stage.word() + " in XINI " + running + "; write `#feature " + stage.word()
                        + " " + name + " for " + running + "` after reading its changes";
            } else {
                help = quoted + " was " + stage.word() + " in XINI " + feature.since() + ": " + reason(feature);
            }
        }
        return Diagnostic.builder(XiniDirectiveCodes.OTHER_RELEASE_LINE,
                        XiniDirectiveCodes.OTHER_RELEASE_LINE.message(Arg.text("line", line),
                                Arg.text("release", running)))
                .primary(span, null)
                .help(help)
                .build();
    }

    /**
     * Builds the warning of a line that names a stable or deprecated feature.
     *
     * <p>The release line of the request does not matter as long as it is not newer than the running one: a file
     * that requested the feature while it was unfinished keeps loading once the feature is part of the language. The
     * message names the stage the file sees and the line that reached it; a deprecated feature also names its
     * successor. The help asks for a {@code #xini} version only when the file declares a lower one.
     *
     * @param feature table entry
     * @param stage stage the file sees the entry at, stable or deprecated
     * @param name feature name
     * @param fileMajor major language version the file declares
     * @param fileMinor minor language version the file declares
     * @param span span of the whole line
     * @return the {@code XINI0227} warning with the help that removes the line
     */
    @NotNull
    private static Diagnostic stable(@NotNull final XiniFeature feature, @NotNull final XiniFeatureStage stage,
                                     @NotNull final String name, final int fileMajor, final int fileMinor,
                                     @NotNull final Span span) {
        final String version = feature.languageVersion();
        final Diagnostic.Builder builder = Diagnostic.builder(XiniDirectiveCodes.STABLE_FEATURE,
                        XiniDirectiveCodes.STABLE_FEATURE.message(Arg.code("name", name),
                                Arg.text("stage", stage.word()), Arg.text("line", since(feature, stage))))
                .primary(span, null)
                .help(version == null || !below(fileMajor, fileMinor, version) ? "remove this line"
                        : "remove this line and declare `#xini " + version + "`");
        if (stage == XiniFeatureStage.DEPRECATED && feature.successor() != null) {
            final Diagnostic.Builder _ = builder.help("the successor is `" + feature.successor() + "`");
        }
        return builder.build();
    }

    /**
     * Tells whether a declared language version is lower than a needed one.
     *
     * @param fileMajor major language version the file declares
     * @param fileMinor minor language version the file declares
     * @param needed needed language version, such as {@code 1.1}
     * @return whether the declared version is lower than {@code needed}
     */
    private static boolean below(final int fileMajor, final int fileMinor, @NotNull final String needed) {
        final int major = FeatureNames.major(needed);
        return fileMajor < major || fileMajor == major && fileMinor < FeatureNames.minor(needed);
    }

    /**
     * Builds the report of a name the table does not know.
     *
     * @param table feature table
     * @param name unknown name
     * @param span span of the whole line
     * @return the {@code XINI0223} report, with a close name as help when there is one
     */
    @NotNull
    private static Diagnostic unknown(@NotNull final FeatureTable table, @NotNull final String name,
                                      @NotNull final Span span) {
        final String close = table.closest(name);
        return Diagnostic.builder(XiniDirectiveCodes.UNKNOWN_FEATURE,
                        XiniDirectiveCodes.UNKNOWN_FEATURE.message(Arg.code("name", name)))
                .primary(span, null)
                .help(close != null ? "did you mean `" + close + "`?"
                        : "this release has no feature of that name")
                .build();
    }

    /**
     * Tells whether a stage belongs to a finished feature that a file may use without a request.
     *
     * @param stage stage a file sees an entry at
     * @return whether the stage is stable or deprecated
     */
    private static boolean finished(@NotNull final XiniFeatureStage stage) {
        return stage == XiniFeatureStage.STABLE || stage == XiniFeatureStage.DEPRECATED;
    }

    /**
     * Returns the stage a file sees: a removed feature stays deprecated for a file of an older major version.
     *
     * @param feature table entry
     * @param fileMajor major language version the file declares
     * @return the stage of the entry as the file sees it
     */
    @NotNull
    private static XiniFeatureStage effective(@NotNull final XiniFeature feature, final int fileMajor) {
        return feature.stage() == XiniFeatureStage.REMOVED && fileMajor < feature.removedFrom()
                ? XiniFeatureStage.DEPRECATED : feature.stage();
    }

    /**
     * Returns the release line in which an entry reached a stage.
     *
     * <p>A stable, deprecated or removed entry reached the earlier stages in the line its history names; {@code since}
     * belongs to the stage it has now. A history without the stage falls back to {@code since}.
     *
     * @param feature table entry
     * @param stage stage a file sees the entry at
     * @return release line of the last step to that stage
     */
    @NotNull
    private static String since(@NotNull final XiniFeature feature, @NotNull final XiniFeatureStage stage) {
        if (feature.stage() == stage) {
            return feature.since();
        }
        for (final XiniFeature.Step step : feature.history().reversed()) {
            if (step.stage() == stage) {
                return step.since();
            }
        }
        return feature.since();
    }

    /**
     * Returns the reason of an entry for a message.
     *
     * @param feature table entry
     * @return the reason, or a fixed text when the entry has none
     */
    @NotNull
    private static String reason(@NotNull final XiniFeature feature) {
        final String reason = feature.reason();
        return reason == null ? "no reason was given" : reason;
    }
}
