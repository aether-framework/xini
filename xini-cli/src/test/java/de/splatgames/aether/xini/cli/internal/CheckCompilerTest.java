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


package de.splatgames.aether.xini.cli.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.driver.CompilerDriver;
import de.splatgames.aether.nodes.driver.CompilerIdentity;
import de.splatgames.aether.nodes.driver.DriverInvocation;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.cache.BuildCache;
import de.splatgames.aether.nodes.driver.input.InputScanner;
import de.splatgames.aether.nodes.driver.output.OutputTarget;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.xini.XiniDiagnostic;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the check callback: severity and code mapping, literal messages, synthetic positions and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CheckCompilerTest {

    @Test
    @DisplayName("severities map one to one and a note becomes info; the message stays literal")
    void severitiesAndMessages() {
        final Diagnostic error = convert(new Fake("XINI1102", XiniDiagnostic.Severity.ERROR, "a {b} c", 0, 0));
        final Diagnostic warning = convert(new Fake("XINI1032", XiniDiagnostic.Severity.WARNING, "w", 0, 0));
        final Diagnostic note = convert(new Fake("XINI1102", XiniDiagnostic.Severity.NOTE, "n", 0, 0));
        final Diagnostic bug = convert(new Fake("XINI1102", XiniDiagnostic.Severity.BUG, "b", 0, 0));
        assertAll(
                () -> assertThat(error.severity()).isEqualTo(Severity.ERROR),
                () -> assertThat(error.code().id()).isEqualTo("XINI1102"),
                () -> assertThat(error.message().toPlainString()).isEqualTo("a {b} c"),
                () -> assertThat(error.labels()).isEmpty(),
                () -> assertThat(warning.severity()).isEqualTo(Severity.WARNING),
                () -> assertThat(warning.code().id()).isEqualTo("XINI1032"),
                () -> assertThat(note.severity()).isEqualTo(Severity.INFO),
                () -> assertThat(bug.severity()).isEqualTo(Severity.BUG));
    }

    @Test
    @DisplayName("every line of the facade's help becomes one help note")
    void helpIsKept() {
        final Diagnostic converted = convert(new Fake("XINI1102", XiniDiagnostic.Severity.ERROR, "m", 0, 0, null,
                "first\nsecond"));
        assertThat(converted.notes().stream().map(note -> note.kind() + ":" + note.message().toPlainString()))
                .containsExactly("HELP:first", "HELP:second");
    }

    @Test
    @DisplayName("an unknown code is carried by XINI7103 for errors and XINI7104 for warnings and notes")
    void unknownCodesFallBack() {
        final Diagnostic error = convert(new Fake("XINI3999", XiniDiagnostic.Severity.ERROR, "x {y}", 0, 0));
        final Diagnostic bug = convert(new Fake("XINI3998", XiniDiagnostic.Severity.BUG, "b", 0, 0));
        final Diagnostic warning = convert(new Fake("XINI3997", XiniDiagnostic.Severity.WARNING, "w", 0, 0));
        final Diagnostic note = convert(new Fake("XINI3996", XiniDiagnostic.Severity.NOTE, "n", 0, 0));
        assertAll(
                () -> assertThat(error.code().id()).isEqualTo("XINI7103"),
                () -> assertThat(error.severity()).isEqualTo(Severity.ERROR),
                () -> assertThat(error.message().toPlainString())
                        .isEqualTo("the loader reported `XINI3999`, which this command line does not know: x {y}"),
                () -> assertThat(bug.code().id()).isEqualTo("XINI7103"),
                () -> assertThat(bug.severity()).isEqualTo(Severity.BUG),
                () -> assertThat(warning.code().id()).isEqualTo("XINI7104"),
                () -> assertThat(warning.severity()).isEqualTo(Severity.WARNING),
                () -> assertThat(warning.message().toPlainString())
                        .isEqualTo("the loader reported `XINI3997`, which this command line does not know: w"),
                () -> assertThat(note.code().id()).isEqualTo("XINI7104"),
                () -> assertThat(note.severity()).isEqualTo(Severity.INFO));
    }

    @Test
    @DisplayName("an internal error with an unknown code ends the run with 4; a note stays a note under --werror")
    void unknownCodesKeepTheirExitStatus(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\n");
        final StringBuilder err = new StringBuilder();
        final int bug = run(directory, new Fake("XINI3998", XiniDiagnostic.Severity.BUG, "b", 0, 0), err, "a.xini");
        final int note = run(directory, new Fake("XINI3996", XiniDiagnostic.Severity.NOTE, "n", 0, 0),
                new StringBuilder(), "--werror", "a.xini");
        assertAll(
                () -> assertThat(bug).as(err.toString()).isEqualTo(4),
                () -> assertThat(note).isZero());
    }

    /**
     * Runs a driver shaped like the command's whose compiler reports one facade diagnostic through the conversion.
     *
     * @param directory working directory
     * @param diagnostic the diagnostic every unit reports
     * @param err destination of standard error
     * @param args driver arguments
     * @return the exit status
     */
    private static int run(@NotNull final Path directory,
                           @NotNull final XiniDiagnostic diagnostic,
                           @NotNull final StringBuilder err,
                           @NotNull final String... args) {
        return CompilerDriver.builder(CompilerIdentity.of("xini", "test", CheckCompilerTest.class))
                .options(XiniDriver.options())
                .sources(InputScanner.extensions(".xini"))
                .<Void>compiler(context -> {
                    context.diagnostics().emit(CheckCompiler.convert(diagnostic, null, CliCodes.registry()));
                    return UnitResult.none();
                }, null)
                .output((parsed, working) -> OutputTarget.memory())
                .cache((parsed, working) -> BuildCache.disabled())
                .codes(CliCodes.registry())
                .envOptionsVariable(null)
                .build()
                .run(DriverInvocation.builder(List.of(args))
                        .workingDirectory(directory)
                        .stdout(new StringBuilder())
                        .stderr(err)
                        .build())
                .exitCode()
                .code();
    }

    @Test
    @DisplayName("synthetic lines are blank and spans count code points, one code point long")
    void syntheticPositions() {
        final Fake astral = new Fake("XINI1102", XiniDiagnostic.Severity.ERROR, "m", 2, 10, "/r/a.xini");
        final Fake end = new Fake("XINI1102", XiniDiagnostic.Severity.ERROR, "m", 4, 3, "/r/a.xini");
        final Fake other = new Fake("XINI0020", XiniDiagnostic.Severity.ERROR, "m", 1, 1, "/r/b.xini");
        final Fake nowhere = new Fake("XINI0020", XiniDiagnostic.Severity.ERROR, "m", 0, 0, "/r/b.xini");
        final SourceMap sources = SourceMap.create();
        final ShownSources shown = ShownSources.build(List.of(astral, end, other, nowhere), sources,
                Cancellation.NONE);
        final Span first = shown.span(astral);
        final Span last = shown.span(end);
        assertAll(
                () -> assertThat(first).isNotNull(),
                () -> assertThat(sources.unit(first.unit()).text().asString())
                        .isEqualTo("\n" + " ".repeat(10) + "\n\n" + " ".repeat(3)),
                () -> assertThat(first.start()).isEqualTo(10),
                () -> assertThat(first.end()).isEqualTo(11),
                () -> assertThat(last.unit()).isEqualTo(first.unit()),
                () -> assertThat(last.start()).isEqualTo(15),
                () -> assertThat(last.end()).isEqualTo(16),
                () -> assertThat(shown.span(other).unit()).isNotEqualTo(first.unit()),
                () -> assertThat(shown.span(nowhere)).isNull());
    }

    @Test
    @DisplayName("the source root lies as many levels above the file as the unit path has segments")
    void sourceRoot() {
        final Path file = Path.of("r", "sub", "deep", "b.xini").toAbsolutePath();
        assertAll(
                () -> assertThat(CheckCompiler.sourceRoot(file, "sub/deep/b.xini"))
                        .isEqualTo(Path.of("r").toAbsolutePath()),
                () -> assertThat(CheckCompiler.sourceRoot(file, "b.xini"))
                        .isEqualTo(Path.of("r", "sub", "deep").toAbsolutePath()));
    }

    @Test
    @DisplayName("a cancelled invocation exits 130 without reporting the file")
    void cancelledInvocation(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\n[broken\n");
        final CancellationSource source = CancellationSource.create();
        source.cancel();
        final StringBuilder out = new StringBuilder();
        final StringBuilder err = new StringBuilder();
        final int status = XiniDriver.create().run(DriverInvocation.builder(List.of("a.xini"))
                        .workingDirectory(directory)
                        .stdout(out)
                        .stderr(err)
                        .cancellation(source.token())
                        .build())
                .exitCode()
                .code();
        assertAll(
                () -> assertThat(status).isEqualTo(130),
                () -> assertThat(err.toString()).doesNotContain("XINI0020"));
    }

    /**
     * Converts a facade diagnostic without a span.
     *
     * @param diagnostic facade diagnostic
     * @return converted diagnostic
     */
    @NotNull
    private static Diagnostic convert(@NotNull final XiniDiagnostic diagnostic) {
        return CheckCompiler.convert(diagnostic, null, CliCodes.registry());
    }

    /**
     * Facade diagnostic with fixed values.
     *
     * @param code diagnostic code
     * @param severity public severity
     * @param message safe message
     * @param line one-based line, or 0
     * @param column one-based code-point column, or 0
     * @param file presented file name, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Fake(@NotNull String code,
                        @NotNull XiniDiagnostic.Severity severity,
                        @NotNull String message,
                        int line,
                        int column,
                        @Nullable String file,
                        @Nullable String help) implements XiniDiagnostic {

        /**
         * Creates a diagnostic with a file and no help.
         *
         * @param code diagnostic code
         * @param severity public severity
         * @param message safe message
         * @param line one-based line, or 0
         * @param column one-based code-point column, or 0
         * @param file full file name, or {@code null}
         */
        Fake(@NotNull final String code,
             @NotNull final XiniDiagnostic.Severity severity,
             @NotNull final String message,
             final int line,
             final int column,
             @Nullable final String file) {
            this(code, severity, message, line, column, file, null);
        }

        /**
         * Returns the line of the span's end, which these fixtures keep on the start line.
         *
         * @return the line, or 0 without a location
         */
        @Override
        public int endLine() {
            return this.line;
        }

        /**
         * Returns the end column of a one-character span.
         *
         * @return the column after the start column, or 0 without a location
         */
        @Override
        public int endColumn() {
            return this.line == 0 ? 0 : this.column + 1;
        }

        /**
         * Creates a diagnostic without a file.
         *
         * @param code diagnostic code
         * @param severity public severity
         * @param message safe message
         * @param line one-based line, or 0
         * @param column one-based code-point column, or 0
         */
        Fake(@NotNull final String code,
             @NotNull final XiniDiagnostic.Severity severity,
             @NotNull final String message,
             final int line,
             final int column) {
            this(code, severity, message, line, column, null, null);
        }

        /**
         * Returns a one-line rendering.
         *
         * @return the code and the message
         */
        @Override
        @NotNull
        public String render() {
            return this.code + ": " + this.message;
        }

        /**
         * Returns the file, which these fixtures always give in full.
         *
         * @return the full file name, or {@code null}
         */
        @Override
        @Nullable
        public String resource() {
            return this.file;
        }

        /**
         * Returns no source line, as a load whose plan prints no excerpt.
         *
         * @return {@code null}
         */
        @Override
        @Nullable
        public String sourceLine() {
            return null;
        }
    }
}
