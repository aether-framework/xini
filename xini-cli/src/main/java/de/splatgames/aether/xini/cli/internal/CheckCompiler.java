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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.driver.build.UnitContext;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.cli.OptionKey;
import de.splatgames.aether.nodes.driver.cli.OptionValue;
import de.splatgames.aether.nodes.driver.cli.StandardOptions;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.load.XiniLintLevel;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.audit.XiniAudit;
import de.splatgames.aether.xini.cli.diagnostic.XiniCliCodes;
import de.splatgames.aether.xini.host.XiniHost;
import de.splatgames.aether.xini.diagnostic.XiniCodeCatalog;
import de.splatgames.aether.xini.model.diagnostic.XiniDocCodes;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.syntax.diagnostic.XiniDocSyntaxCodes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;

/**
 * Checks one driver unit by loading it through the XINI facade and re-reporting the facade's diagnostics.
 *
 * <p>The unit's file is loaded with the directory of its source root as the only include root and with scripts denied,
 * so {@code check} runs no script and reads no file outside that root. The text the driver read for the unit is never
 * used: the facade reads the file again and returns diagnostics whose messages are already masked, and
 * {@link ShownSources} positions them in synthetic units without file content.
 *
 * <p>A diagnostic keeps its effective severity, mapping the facade's note to {@link Severity#INFO}, and its message is
 * taken literally. A code the registry does not know is re-reported as {@code XINI7103} for errors and internal errors
 * or {@code XINI7104} for warnings and notes, carrying the original identifier and message and keeping the original
 * severity, so an internal error still ends the run with status 4 and a note stays a note.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CheckCompiler {

    /**
     * Largest file whose text is read for the width of its code points.
     */
    private static final long MAX_REAL_BYTES = 16L * 1024 * 1024;

    /**
     * Prevents construction of the stateless compiler callback holder.
     *
     * @throws AssertionError always
     */
    private CheckCompiler() {
        throw new AssertionError("no instances");
    }

    /**
     * Loads the active unit and reports its diagnostics to the job collector.
     *
     * <p>The facade's own limits bound the load; it cannot be interrupted midway, so cancellation is observed before
     * the load and while the diagnostics are converted.
     *
     * @param context active job context
     * @param working absolute working directory of the run
     * @return a successful result without an interface; reported errors fail the unit
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the driver presents a unit without a file on the default file system
     */
    @NotNull
    static UnitResult<Void> compile(@NotNull final UnitContext<Void> context, @NotNull final Path working) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(working, "working");
        context.cancellation().checkCancelled();
        emit(context, working, audit(context, working).analysisDiagnostics());
        return UnitResult.none();
    }

    /**
     * Audits the file of the active unit through the facade with scripts denied.
     *
     * <p>The check reports the findings of the audit's analysis load and only those. That load treats every file as
     * granted the scripts it requests and runs nothing, so it knows the types a script declares, reports no finding
     * about a missing host grant, and a type error of a script that is never run is still an error of the file.
     * The include root is that of {@link #load(UnitContext, Path)}.
     *
     * @param context active job context
     * @param working absolute working directory of the run
     * @return the audit of the file
     * @throws IllegalStateException if the driver presents a unit without a file on the default file system
     */
    @NotNull
    static XiniAudit audit(@NotNull final UnitContext<?> context, @NotNull final Path working) {
        final ResourceId resource = context.source().resource();
        final Path file = resource == null ? null : resource.toPath();
        if (file == null) {
            throw new IllegalStateException("the driver presented a unit without a file");
        }
        final Path root = includeRoot(file, context.unitId().path(), working,
                context.options().find(XiniDriver.ROOT));
        final XiniLoader.Builder loader = Xini.loader().root(root).scripts(ScriptMode.DENY).checkDocumentation(true);
        for (final OptionValue<?> occurrence : context.options().occurrences()) {
            final XiniLintLevel level = level(occurrence.key());
            final DiagnosticCode lint = level != null && occurrence.value() instanceof final String selector
                    ? documentationLint(selector) : null;
            if (lint != null) {
                final XiniLoader.Builder _ = loader.lint(lint.id(), Objects.requireNonNull(level, "level"));
            }
        }
        return loader.audit(file);
    }

    /**
     * Maps a lint option of the command line to the level it gives a lint.
     *
     * <p>A later option that would lower a forbidden lint does not get here: the driver reports it and ends the run.
     *
     * @param key the option
     * @return the level, or {@code null} for an option that sets none
     */
    @Nullable
    private static XiniLintLevel level(@NotNull final OptionKey<?> key) {
        if (key == StandardOptions.WARN) {
            return XiniLintLevel.WARN;
        }
        if (key == StandardOptions.ALLOW) {
            return XiniLintLevel.ALLOW;
        }
        if (key == StandardOptions.DENY) {
            return XiniLintLevel.DENY;
        }
        return key == StandardOptions.FORBID ? XiniLintLevel.FORBID : null;
    }

    /**
     * Finds the lint of the documentation check that a selector of the command line names.
     *
     * <p>A selector that names another lint, a group or nothing is left to the driver, which reports an unknown one.
     *
     * @param selector name or code, as given to {@code -W}, {@code -A}, {@code -D} or {@code -F}
     * @return the lint, or {@code null} when the selector names no lint of the documentation check
     */
    @Nullable
    private static DiagnosticCode documentationLint(@NotNull final String selector) {
        final DiagnosticCode found = XiniCodeCatalog.registry().find(selector);
        final DiagnosticCode code = found != null ? found : XiniCodeCatalog.registry().findLint(selector);
        return code != null && code.lint() != null
                && (code instanceof XiniDocCodes || code == XiniDocSyntaxCodes.DANGLING_SCRIPT_DOC) ? code : null;
    }

    /**
     * Loads the file of the active unit through the facade with scripts denied.
     *
     * <p>The include root is the {@code --root} directory, or the working directory, when the unit lies below it, and
     * else the unit's own source root, so the load reads no file outside the directories the user named.
     *
     * @param context active job context
     * @param working absolute working directory of the run
     * @return the facade's result, whose diagnostics are already masked
     * @throws IllegalStateException if the driver presents a unit without a file on the default file system
     */
    @NotNull
    static XiniLoadResult load(@NotNull final UnitContext<?> context, @NotNull final Path working) {
        final ResourceId resource = context.source().resource();
        final Path file = resource == null ? null : resource.toPath();
        if (file == null) {
            throw new IllegalStateException("the driver presented a unit without a file");
        }
        final Path root = includeRoot(file, context.unitId().path(), working,
                context.options().find(XiniDriver.ROOT));
        return Xini.loader().root(root).scripts(ScriptMode.DENY).tryLoad(file);
    }

    /**
     * Reports facade diagnostics to the job collector, positioned in synthetic units without file content.
     *
     * <p>Every file a diagnostic names is shown relative to the working directory, with control and format characters
     * replaced, so a file name cannot break a report line or reorder it; the conversion keeps each
     * diagnostic's severity and its already masked message. The note about shortened messages is a note of the first
     * error, or of the first diagnostic if there is none, so it stands once and no error limit drops it. Cancellation
     * is observed between diagnostics.
     *
     * @param context active job context
     * @param working absolute working directory of the run
     * @param diagnostics facade diagnostics in report order
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if the run is cancelled
     */
    // the closing note has no stable form yet; the call moves with it before 1.0
    @SuppressWarnings("removal")
    static void emit(@NotNull final UnitContext<?> context,
                     @NotNull final Path working,
                     @NotNull final List<XiniDiagnostic> diagnostics) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(diagnostics, "diagnostics");
        final FileNames names = new FileNames(Objects.requireNonNull(working, "working"));
        final ShownSources shown = ShownSources.build(diagnostics, context.sources(), context.cancellation(),
                diagnostic -> {
                    final String name = names.name(diagnostic);
                    return name == null ? null : CliText.clean(name);
                }, CheckCompiler::realText);
        final CodeRegistry registry = CliCodes.registry();
        final String note = XiniHost.closingNote(diagnostics);
        final int noted = IntStream.range(0, diagnostics.size())
                .filter(index -> diagnostics.get(index).severity() == XiniDiagnostic.Severity.ERROR)
                .findFirst().orElse(0);
        for (int index = 0; index < diagnostics.size(); index++) {
            context.cancellation().checkCancelled();
            final XiniDiagnostic diagnostic = diagnostics.get(index);
            final Diagnostic converted = convert(diagnostic, shown.span(diagnostic), registry,
                    diagnostic.message(), diagnostic.help());
            context.diagnostics().emit(note == null || index != noted ? converted
                    : converted.withNote(Note.note(note)));
        }
    }

    /**
     * Reads the text of the file a diagnostic lies in, to learn the width of its code points.
     *
     * <p>The text is decoded as UTF-8 without its byte-order mark and is never printed. A file that cannot be read, or
     * is larger than a bound, gives {@code null} and its columns are counted in code points.
     *
     * @param diagnostic facade diagnostic
     * @return the text, or {@code null}
     */
    @Nullable
    private static String realText(@NotNull final XiniDiagnostic diagnostic) {
        final String resource = diagnostic.resource();
        if (resource == null) {
            return null;
        }
        try {
            final Path path = Path.of(resource);
            if (!Files.isRegularFile(path) || Files.size(path) > MAX_REAL_BYTES) {
                return null;
            }
            final String text = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
            return text.startsWith("\uFEFF") ? text.substring(1) : text;
        } catch (final IOException | InvalidPathException | SecurityException _) {
            return null;
        }
    }

    /**
     * Returns the directory below which a unit's includes resolve.
     *
     * @param file absolute path of the unit
     * @param unitPath slash-separated path of the unit below its source root
     * @param working absolute working directory
     * @param configured the {@code --root} directory, or {@code null} for the working directory
     * @return the configured root, or the working directory, when the unit lies below it; else the unit's own source
     *         root
     */
    @NotNull
    static Path includeRoot(@NotNull final Path file,
                            @NotNull final String unitPath,
                            @NotNull final Path working,
                            @Nullable final Path configured) {
        final Path root = configured == null ? working : working.resolve(configured);
        final Path normal = root.toAbsolutePath().normalize();
        if (file.toAbsolutePath().normalize().startsWith(normal)) {
            return normal;
        }
        return sourceRoot(file, unitPath);
    }

    /**
     * Returns the directory of the source root the driver found a unit in.
     *
     * @param file absolute path of the unit
     * @param unitPath slash-separated path of the unit below its root
     * @return the directory of the source root
     * @throws IllegalStateException if the file has fewer parents than the unit path has segments
     */
    @NotNull
    static Path sourceRoot(@NotNull final Path file, @NotNull final String unitPath) {
        Path root = file;
        int segments = 1;
        for (int index = unitPath.indexOf('/'); index >= 0; index = unitPath.indexOf('/', index + 1)) {
            segments++;
        }
        for (int step = 0; step < segments && root != null; step++) {
            root = root.getParent();
        }
        if (root == null) {
            throw new IllegalStateException("the unit path has more segments than its file");
        }
        return root;
    }

    /**
     * Converts one facade diagnostic into a driver diagnostic.
     *
     * @param diagnostic facade diagnostic with an already safe message
     * @param span synthetic position, or {@code null} for no label
     * @param registry codes the command line knows
     * @return converted diagnostic
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    static Diagnostic convert(@NotNull final XiniDiagnostic diagnostic,
                              @Nullable final Span span,
                              @NotNull final CodeRegistry registry) {
        return convert(diagnostic, span, registry, diagnostic.message(), diagnostic.help());
    }

    /**
     * Converts one facade diagnostic with the texts to present.
     *
     * @param diagnostic facade diagnostic
     * @param span synthetic position, or {@code null} for no label
     * @param registry codes the command line knows
     * @param text message to present
     * @param helpText help to present, or {@code null}
     * @return converted diagnostic
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    private static Diagnostic convert(@NotNull final XiniDiagnostic diagnostic,
                                      @Nullable final Span span,
                                      @NotNull final CodeRegistry registry,
                                      @NotNull final String text,
                                      @Nullable final String helpText) {
        final Severity severity = switch (diagnostic.severity()) {
            case ERROR -> Severity.ERROR;
            case WARNING -> Severity.WARNING;
            case NOTE -> Severity.INFO;
            case BUG -> Severity.BUG;
        };
        final DiagnosticCode code = registry.find(diagnostic.code());
        final Diagnostic.Builder builder;
        if (code == null) {
            final XiniCliCodes fallback = severity == Severity.ERROR || severity == Severity.BUG
                    ? XiniCliCodes.UNKNOWN_ERROR_CODE : XiniCliCodes.UNKNOWN_WARNING_CODE;
            builder = Diagnostic.builder(severity, fallback.message(
                    Arg.code("code", diagnostic.code()), Arg.text("message", text))).code(fallback);
        } else {
            builder = Diagnostic.builder(severity, Message.text(text)).code(code);
        }
        if (helpText != null) {
            for (final String line : helpText.lines().toList()) {
                builder.help(line);
            }
        }
        final Diagnostic converted = builder.build();
        return span == null ? converted : converted.withLabel(Label.primary(span));
    }
}
