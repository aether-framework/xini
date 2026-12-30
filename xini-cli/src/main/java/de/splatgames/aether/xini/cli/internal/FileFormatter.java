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
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.render.ShortRenderer;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.cli.diagnostic.XiniCliCodes;
import de.splatgames.aether.xini.format.XiniFormatOptions;
import de.splatgames.aether.xini.format.XiniFormatResult;
import de.splatgames.aether.xini.format.XiniFormatter;
import de.splatgames.aether.xini.format.diagnostic.XiniFormatCodes;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.source.OriginKind;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.store.io.AtomicFileWriter;
import de.splatgames.aether.xini.store.io.WriteOutcome;
import de.splatgames.aether.xini.store.io.XiniFileStore;
import de.splatgames.aether.xini.syntax.LevelDetection;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * Formats one file on disk for {@code xini format}.
 *
 * <p>The file is decoded with XINI's strict, mark-detecting decoder within the facade's file byte limit, formatted with
 * the default options (INI-level files are kept) and, when the text changed, written back through the atomic writer
 * with its original byte-order mark and charset. A file that does not decode is reported through the facade, so its
 * bytes never reach the output. A file with a syntax error is reported and left as it is, so that no part of it is
 * rewritten and a check of it fails. Every diagnostic is rendered in the short form without source lines, which keeps
 * secret values out of the report. Reasons of failed writes come from {@link WriteOutcome#reason()}, never from an
 * exception message, because those hold absolute paths.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FileFormatter {

    /**
     * Prevents construction of the static helper.
     *
     * @throws AssertionError always
     */
    private FileFormatter() {
        throw new AssertionError("no instances");
    }

    /**
     * The result of formatting one file.
     *
     * <p>The report holds rendered diagnostics in the short form and never any text of the file.
     *
     * @param status the exit status this file contributes
     * @param report the rendered diagnostics, each line ending in a line feed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Outcome(@NotNull ExitStatus status, @NotNull String report) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Outcome {
            Objects.requireNonNull(status, "status");
            Objects.requireNonNull(report, "report");
        }
    }

    /**
     * Formats one file, or only checks whether formatting would change it.
     *
     * @param file the absolute path of the file
     * @param working the absolute working directory, against which names are shown
     * @param check whether to report a file that would change instead of writing it
     * @param cancellation the cancellation polled by the formatter
     * @return the outcome, never carrying file text
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested while formatting
     */
    @Blocking
    @NotNull
    static Outcome format(@NotNull final Path file,
                          @NotNull final Path working,
                          final boolean check,
                          @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(working, "working");
        Objects.requireNonNull(cancellation, "cancellation");
        final String name = CliText.clean(shownName(file, working));
        final long limit = XiniLimits.defaults().maxFileBytes();
        final byte[] bytes;
        try (InputStream input = Files.newInputStream(file)) {
            bytes = input.readNBytes((int) Math.min(Integer.MAX_VALUE - 8L, limit + 1L));
            if (bytes.length > limit) {
                return facade(file, working, name);
            }
        } catch (final IOException exception) {
            return failure(XiniCliCodes.READ_FAILED, name, readReason(exception), ExitStatus.UNREADABLE);
        }
        final LoadResult decoded = XiniResolvers.decoder(StandardCharsets.UTF_8, limit).decode(name, bytes);
        if (!(decoded instanceof final LoadResult.Loaded loaded) || loaded.replacedMalformedInput()) {
            return facade(file, working, name);
        }
        final XiniFileImage image = XiniFileImage.ofBytes(ResourceId.file(file), OriginKind.FILE, bytes, loaded);
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of(name, image.text().asString()));
        final XiniParse parse = parse(unit, cancellation);
        final List<Diagnostic> broken = parse.diagnostics().stream()
                .filter(diagnostic -> diagnostic.severity() == Severity.ERROR
                        || diagnostic.severity() == Severity.BUG)
                .toList();
        List<XiniDiagnostic> reported = List.of();
        if (!broken.isEmpty()) {
            reported = ownErrors(file, broken);
            if (!reported.isEmpty() && !refusedForMarker(parse, reported, cancellation)) {
                final FileNames names = new FileNames(working);
                return new Outcome(ExitStatus.INPUT_ERRORS,
                        shortForm(reported, diagnostic -> shownFile(names, diagnostic, name)));
            }
        }
        final XiniFormatResult result = XiniFormatter.create().format(parse, cancellation);
        final StringBuilder report = new StringBuilder();
        boolean bug = false;
        for (final Diagnostic diagnostic : result.diagnostics()) {
            if (diagnostic.code() != null && XiniFormatCodes.INI_LEVEL_KEPT.id().equals(diagnostic.code().id())
                    || broken.contains(diagnostic)) {
                continue;
            }
            bug |= diagnostic.severity() == Severity.BUG;
            try {
                ShortRenderer.standard().render(diagnostic, sources, report);
            } catch (final IOException exception) {
                throw new AssertionError("a string builder does not fail", exception);
            }
        }
        return switch (result.status()) {
            case UNCHANGED, INI_LEVEL_KEPT -> new Outcome(ExitStatus.SUCCESS, report.toString());
            case REFUSED -> bug
                    ? new Outcome(ExitStatus.INTERNAL_ERROR, report.toString())
                    : new Outcome(ExitStatus.INPUT_ERRORS, firstError(file, working, name, reported) + report);
            case FORMATTED -> check
                    ? new Outcome(ExitStatus.FINDINGS, report + rendered(Diagnostic.builder(
                            XiniCliCodes.NOT_FORMATTED, XiniCliCodes.NOT_FORMATTED.message(
                                    Arg.code("file", name))).build()))
                    : write(file, name, image, result.text(), report.toString());
        };
    }

    /**
     * Parses a unit the way the formatter with default options does. The level detection and the parse options here
     * are a copy of those in {@code XiniFormatter.format(SourceUnit, Cancellation)} and change together with them.
     *
     * @param unit the unit
     * @param cancellation the cancellation polled by the parser
     * @return the parse
     * @since 0.2.0
     */
    @NotNull
    private static XiniParse parse(@NotNull final SourceUnit unit, @NotNull final Cancellation cancellation) {
        final XiniFormatOptions options = XiniFormatOptions.defaults();
        final LevelDetection detection = XiniLanguage.detectLevel(unit.text(), options.forcedLevel(), unit.name());
        return XiniLanguage.of(detection.level(), options.parseOptions().forVersion(detection))
                .parse(unit, cancellation);
    }

    /**
     * Reports whether the only errors are about a misplaced marker and the formatter refuses the file because its
     * layout would make that line the marker. The formatter's refusal then names the reason.
     *
     * @param parse the parse of the file
     * @param reported the errors of the file, not empty
     * @param cancellation the cancellation polled by the formatter
     * @return whether the formatter's refusal replaces the errors
     * @since 0.2.0
     */
    private static boolean refusedForMarker(@NotNull final XiniParse parse,
                                            @NotNull final List<XiniDiagnostic> reported,
                                            @NotNull final Cancellation cancellation) {
        if (!reported.stream()
                .allMatch(diagnostic -> XiniSyntaxCodes.MISPLACED_MARKER.id().equals(diagnostic.code()))) {
            return false;
        }
        return XiniFormatter.create().format(parse, cancellation).diagnostics().stream()
                .anyMatch(diagnostic -> diagnostic.code() != null
                        && XiniFormatCodes.MARKER_POSITION.id().equals(diagnostic.code().id()));
    }

    /**
     * Finds the syntax errors that the facade reports for the file itself. An error the facade reports only as a
     * warning, as in an inactive branch, or one of an included file, does not count. The messages hide secret values.
     *
     * @param file the file
     * @param broken the error diagnostics of the file's own parse
     * @return the facade's errors about this file that carry one of the parse's codes
     * @since 0.2.0
     */
    @Blocking
    @NotNull
    private static List<XiniDiagnostic> ownErrors(@NotNull final Path file, @NotNull final List<Diagnostic> broken) {
        final Set<String> codes = new HashSet<>();
        for (final Diagnostic diagnostic : broken) {
            final DiagnosticCode code = diagnostic.code();
            if (code != null) {
                codes.add(code.id());
            }
        }
        return load(file).stream()
                .filter(diagnostic -> (diagnostic.severity() == XiniDiagnostic.Severity.ERROR
                        || diagnostic.severity() == XiniDiagnostic.Severity.BUG)
                        && codes.contains(diagnostic.code())
                        && isAbout(diagnostic.resource(), file))
                .toList();
    }

    /**
     * Reports whether a resource of a facade diagnostic is the given file.
     *
     * @param resource the resource, or {@code null} for a diagnostic without a file
     * @param file the loaded file
     * @return whether the diagnostic is about that file
     * @since 0.2.0
     */
    @Blocking
    private static boolean isAbout(@Nullable final String resource, @NotNull final Path file) {
        if (resource == null) {
            return true;
        }
        try {
            return Files.isSameFile(Path.of(resource), file);
        } catch (final IOException | InvalidPathException _) {
            return false;
        }
    }

    /**
     * Writes formatted text with the file's mark and charset.
     *
     * @param file the target
     * @param name the name shown for the file
     * @param image the image of the original bytes
     * @param text the formatted text
     * @param report the diagnostics rendered so far
     * @return the outcome of the write
     */
    @Blocking
    @NotNull
    private static Outcome write(@NotNull final Path file,
                                 @NotNull final String name,
                                 @NotNull final XiniFileImage image,
                                 @NotNull final String text,
                                 @NotNull final String report) {
        final byte[] mark = image.mark();
        final byte[] body = text.getBytes(encodingCharset(image.charset()));
        final byte[] bytes = new byte[mark.length + body.length];
        System.arraycopy(mark, 0, bytes, 0, mark.length);
        System.arraycopy(body, 0, bytes, mark.length, body.length);
        final WriteOutcome outcome = AtomicFileWriter.of(XiniFileStore.disk()).write(file, bytes);
        if (outcome.isWritten()) {
            return new Outcome(ExitStatus.SUCCESS, report);
        }
        if (outcome.failure() == WriteOutcome.Failure.CANCELLED) {
            return new Outcome(ExitStatus.CANCELLED, report);
        }
        final String reason = outcome.reason();
        final Outcome failed = failure(XiniCliCodes.WRITE_FAILED, name,
                reason == null ? "the write failed" : reason, ExitStatus.UNREADABLE);
        return new Outcome(failed.status(), report + failed.report());
    }

    /**
     * Returns a charset whose encoder writes no byte-order mark of its own.
     *
     * @param charset the charset of the decoded file
     * @return the charset to encode the body with
     */
    @NotNull
    private static Charset encodingCharset(@NotNull final Charset charset) {
        if (StandardCharsets.UTF_16.equals(charset)) {
            return StandardCharsets.UTF_16BE;
        }
        return charset;
    }

    /**
     * Reports a file that does not decode through the facade, whose messages never quote the bytes.
     *
     * @param file the file
     * @param working the working directory
     * @param name the name shown for the file, used for a diagnostic that names no file itself
     * @return a failed outcome with the facade's diagnostics in the short form
     */
    @Blocking
    @NotNull
    private static Outcome facade(@NotNull final Path file,
                                  @NotNull final Path working,
                                  @NotNull final String name) {
        final FileNames names = new FileNames(working);
        return new Outcome(ExitStatus.INPUT_ERRORS,
                shortForm(load(file), diagnostic -> shownFile(names, diagnostic, name)));
    }

    /**
     * Renders the first error of a file the formatter refuses, so that the refusal names its cause. The errors of the
     * file's own parse are used when there are any; otherwise the file is loaded through the facade and its first
     * error, if it has one, is taken. The facade's messages hide secret values.
     *
     * @param file the file
     * @param working the working directory, against which file names are shown
     * @param name the shown name of the file
     * @param reported the facade's errors that match the file's own parse, possibly empty
     * @return the rendered line, or an empty string when the file loads without an error
     * @since 0.2.0
     */
    @Blocking
    @NotNull
    private static String firstError(@NotNull final Path file,
                                     @NotNull final Path working,
                                     @NotNull final String name,
                                     @NotNull final List<XiniDiagnostic> reported) {
        final List<XiniDiagnostic> errors = reported.isEmpty()
                ? load(file).stream().filter(diagnostic -> diagnostic.severity() == XiniDiagnostic.Severity.ERROR)
                        .limit(1).toList()
                : reported.subList(0, 1);
        final FileNames names = new FileNames(working);
        return shortForm(errors, diagnostic -> shownFile(names, diagnostic, name));
    }

    /**
     * Loads a file through the facade without scripts, for its diagnostics.
     *
     * @param file the file
     * @return the diagnostics, whose messages are safe to print
     * @since 0.2.0
     */
    @Blocking
    @NotNull
    private static List<XiniDiagnostic> load(@NotNull final Path file) {
        final Path parent = file.getParent();
        return Xini.loader().root(parent == null ? file : parent)
                .scripts(ScriptMode.DENY).tryLoad(file).diagnostics();
    }

    /**
     * Names the file of a facade diagnostic, or the loaded file when the diagnostic names none.
     *
     * @param names the shown names
     * @param diagnostic the diagnostic
     * @param name the name of the loaded file
     * @return the shown name
     * @since 0.2.0
     */
    @NotNull
    private static String shownFile(@NotNull final FileNames names,
                                    @NotNull final XiniDiagnostic diagnostic,
                                    @NotNull final String name) {
        final String shown = names.name(diagnostic);
        return shown == null ? name : shown;
    }

    /**
     * Renders facade diagnostics in the short form, one line each, with every file name cleaned.
     *
     * @param diagnostics the facade's diagnostics, whose messages are already safe
     * @param names       the shown name of each diagnostic's file, or {@code null} for none
     * @return the lines, each ending in a line feed
     */
    @NotNull
    static String shortForm(@NotNull final List<XiniDiagnostic> diagnostics,
                            @NotNull final Function<XiniDiagnostic, @Nullable String> names) {
        final StringBuilder report = new StringBuilder();
        for (final XiniDiagnostic diagnostic : diagnostics) {
            final String raw = names.apply(diagnostic);
            final String shown = raw == null ? null : CliText.clean(raw);
            if (shown != null) {
                report.append(shown).append(':');
                if (diagnostic.line() > 0) {
                    report.append(diagnostic.line()).append(':').append(diagnostic.column()).append(':');
                }
                report.append(' ');
            }
            report.append(diagnostic.severity().name().toLowerCase(Locale.ROOT))
                    .append('[').append(diagnostic.code()).append("]: ")
                    .append(oneLine(diagnostic.message())).append('\n');
        }
        return report.toString();
    }

    /**
     * Names a file relative to the working directory, with {@code /} on every platform, when it lies below it.
     *
     * @param file the absolute file
     * @param working the absolute working directory
     * @return the shown name
     */
    @NotNull
    static String shownName(@NotNull final Path file, @NotNull final Path working) {
        final Path normal = file.toAbsolutePath().normalize();
        final Path base = working.toAbsolutePath().normalize();
        return normal.startsWith(base) && !normal.equals(base)
                ? FileNames.slashed(base.relativize(normal)) : normal.toString();
    }

    /**
     * Replaces line terminators so that a message stays on one line.
     *
     * @param message the message
     * @return the message on one line
     */
    @NotNull
    private static String oneLine(@NotNull final String message) {
        return message.replace('\r', ' ').replace('\n', ' ');
    }

    /**
     * Builds a failure outcome for a file that cannot be read or written.
     *
     * @param code the command-line code
     * @param name the name shown for the file
     * @param reason the reason, free of paths
     * @param status the exit status
     * @return the outcome
     */
    @NotNull
    private static Outcome failure(@NotNull final XiniCliCodes code,
                                   @NotNull final String name,
                                   @NotNull final String reason,
                                   @NotNull final ExitStatus status) {
        return new Outcome(status, rendered(Diagnostic.builder(code, code.message(
                Arg.code("file", name), Arg.text("reason", reason))).build()));
    }

    /**
     * Renders one located-less command-line diagnostic in the short form.
     *
     * @param diagnostic the diagnostic
     * @return the rendered line
     */
    @NotNull
    static String rendered(@NotNull final Diagnostic diagnostic) {
        final StringBuilder line = new StringBuilder();
        try {
            ShortRenderer.standard().render(diagnostic, SourceMap.create(), line);
        } catch (final IOException exception) {
            throw new AssertionError("a string builder does not fail", exception);
        }
        return line.toString();
    }

    /**
     * Names the reason of a failed read without the path the exception message holds.
     *
     * @param exception the failure
     * @return a reason free of paths
     */
    @NotNull
    static String readReason(@NotNull final IOException exception) {
        if (exception instanceof NoSuchFileException) {
            return "the file does not exist";
        }
        if (exception instanceof AccessDeniedException) {
            return "access is denied";
        }
        return "an input or output error occurred";
    }
}
