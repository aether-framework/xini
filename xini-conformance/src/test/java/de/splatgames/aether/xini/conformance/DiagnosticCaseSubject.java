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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.call.XiniFunction;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.exception.XiniExportException;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.read.XiniRender;
import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.cli.XiniMain;
import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.HostGrants;
import de.splatgames.aether.xini.script.type.HostSignature;
import de.splatgames.aether.xini.store.export.XiniExport;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Triggers the diagnostic code a case of {@code diagnostics/<enum>/<code>/} is named for, through a public entry
 * point, and renders what a developer sees.
 *
 * <p>The trigger follows from the manifest, in this order: {@code cli} runs the command line in a temporary copy of
 * the case files; {@code edits} loads, edits and saves the case as a save case does; a non-empty {@code export}
 * exports the loaded case with those options, as flat XINI when computed keys keep their source and as JSON
 * otherwise; {@code access} runs typed getters, lenient getters and function, script text or snapshot reads on the
 * loaded configuration;
 * anything else loads the root through the facade with the case's profile and host. Kind {@code rendered} is the
 * plain rendering of the triggering result: {@code exit <status>} and the error stream for a command, the refused
 * edit or the save result, the refused export, the first getter that throws ({@code no throw} when none does), or the
 * load result. Kind {@code facade} lists the diagnostics of that result in their order, one line
 * {@code <severity> <code> <file>:<line>:<column>-<endLine>:<endColumn>} each, followed by {@code   help: <help>}
 * with escaped line feeds when the diagnostic has help. A command has no {@code facade} kind.
 *
 * <p>{@link #check(ConformanceCase)} requires that the case's own code, its directory name in upper case, is among
 * the codes of the triggering result, that no other error accompanies it unless the case is listed as one whose code
 * cannot occur alone, and that the secret marker {@code HUSH} shows in neither kind. A case listed as a known defect
 * pins the deviation it records and skips the code requirement while the deviation lasts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DiagnosticCaseSubject implements CaseSubject {

    /**
     * Secret marker that the values of {@code secret} keys in diagnostics cases carry.
     */
    static final String SECRET = "HUSH";

    /**
     * Bound of one command-line run, below the bound of the whole case.
     */
    private static final Duration CLI_LIMIT = Duration.ofSeconds(60);

    /**
     * File of a case that replaces the root before a {@code changed-call} reload.
     */
    private static final String CHANGED = "changed.xini";

    /**
     * Shape of a diagnostic header in command output: the severity word and the code in brackets. A code that only
     * appears in a file name or a value is no header.
     */
    private static final Pattern CODE = Pattern.compile("\\b(?:error|warning|info|note|help|bug)\\[(XINI\\d{4})]");

    /**
     * The secret marker as a token: not part of a longer word.
     */
    private static final Pattern SECRET_TOKEN = Pattern.compile("(?<![A-Za-z0-9_])" + SECRET + "(?![A-Za-z0-9_])");

    /**
     * Recorded deviations by {@code <enum>/<code>/<kind>}.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, ToolingCaseSubject.Deviation> knownDefects;

    /**
     * Case names whose code cannot occur without another error.
     */
    @NotNull
    @Unmodifiable
    private final Set<String> accompanied;

    /**
     * Creates a subject with its lists.
     *
     * @param knownDefects recorded deviations by case and kind
     * @param accompanied case names whose code cannot occur without another error
     */
    private DiagnosticCaseSubject(@NotNull final Map<String, ToolingCaseSubject.Deviation> knownDefects,
                                  @NotNull final Set<String> accompanied) {
        this.knownDefects = Map.copyOf(knownDefects);
        this.accompanied = Set.copyOf(accompanied);
    }

    /**
     * Creates a subject.
     *
     * @param knownDefects recorded deviations keyed {@code <enum>/<code>/<kind>}
     * @param accompanied case names {@code <enum>/<code>} whose code cannot occur without another error
     * @return new subject
     * @throws NullPointerException if an argument or an element is {@code null}
     */
    @NotNull
    static DiagnosticCaseSubject create(@NotNull final Map<String, ToolingCaseSubject.Deviation> knownDefects,
                                        @NotNull final Set<String> accompanied) {
        return new DiagnosticCaseSubject(Objects.requireNonNull(knownDefects, "knownDefects"),
                Objects.requireNonNull(accompanied, "accompanied"));
    }

    /**
     * Reports that diagnostics cases may set a host.
     *
     * @return {@code true}
     */
    @Override
    public boolean acceptsHost() {
        return true;
    }

    /**
     * Produces kind {@code rendered} or {@code facade}.
     *
     * @param subject case and parsed manifest
     * @param kind {@code rendered} or {@code facade}
     * @return newline-terminated text
     * @throws AssertionError if the kind is not produced, the case cannot be triggered, or a known defect no longer
     *                        deviates as recorded
     */
    @NotNull
    @Override
    public String snapshot(@NotNull final ConformanceCase subject, @NotNull final String kind) {
        final String actual = output(subject, trigger(subject), kind);
        return ToolingCaseSubject.knownDefect(subject, kind, actual,
                this.knownDefects.get(subject.name() + '/' + kind));
    }

    /**
     * Reports whether the triggering result holds an error, or the command ended with a non-zero status.
     *
     * @param subject case and parsed manifest
     * @return {@code true} when the trigger produced an error
     */
    @Override
    public boolean hasErrors(@NotNull final ConformanceCase subject) {
        return trigger(subject).errors();
    }

    /**
     * Requires the case's own code, no unlisted companion error and no secret marker.
     *
     * @param subject case and parsed manifest
     * @throws AssertionError if one of the requirements fails
     */
    @Override
    public void check(@NotNull final ConformanceCase subject) {
        final Outcome outcome = trigger(subject);
        final String name = subject.name();
        final String code = name.substring(name.lastIndexOf('/') + 1).toUpperCase(Locale.ROOT);
        for (final String kind : subject.manifest().snapshots()) {
            if (showsSecret(output(subject, outcome, kind))) {
                throw new AssertionError(name + ": kind '" + kind + "' shows the secret marker " + SECRET);
            }
        }
        if (this.knownDefects.keySet().stream().anyMatch(key -> key.startsWith(name + '/'))) {
            return;
        }
        if (!outcome.codes().contains(code)) {
            throw new AssertionError(name + ": the case does not raise " + code + ", it raises " + outcome.codes());
        }
        if (this.accompanied.contains(name)) {
            return;
        }
        for (final XiniDiagnostic diagnostic : outcome.diagnostics()) {
            if (diagnostic.severity() == XiniDiagnostic.Severity.ERROR && !diagnostic.code().equals(code)) {
                throw new AssertionError(name + ": " + code + " is accompanied by the error " + diagnostic.code()
                        + "; narrow the input, or list the case as one whose code cannot occur alone");
            }
        }
    }

    /**
     * Reports whether a text shows the secret marker as a token: {@code HUSH-x} does, {@code HUSHED} does not.
     *
     * @param text rendered output
     * @return {@code true} when the marker occurs as a token
     */
    static boolean showsSecret(@NotNull final String text) {
        return SECRET_TOKEN.matcher(text).find();
    }

    /**
     * Renders one kind of a triggered outcome.
     *
     * @param subject case
     * @param outcome triggered outcome
     * @param kind snapshot kind
     * @return newline-terminated text
     * @throws AssertionError if the kind is not produced for the case
     */
    @NotNull
    private static String output(@NotNull final ConformanceCase subject,
                                 @NotNull final Outcome outcome,
                                 @NotNull final String kind) {
        return switch (kind) {
            case "rendered" -> outcome.rendered();
            case "facade" -> {
                if (!subject.manifest().cli().isEmpty()) {
                    throw new AssertionError(subject.name() + ": a command case has no kind 'facade'");
                }
                yield facade(outcome.diagnostics());
            }
            default -> throw new AssertionError(subject.name() + ": diagnostics cases do not produce kind '" + kind
                    + "'");
        };
    }

    /**
     * Lists diagnostics in their order with severity, code, range and help.
     *
     * @param diagnostics diagnostics of the triggering result
     * @return one or two lines per diagnostic
     */
    @NotNull
    static String facade(@NotNull final List<XiniDiagnostic> diagnostics) {
        final StringBuilder text = new StringBuilder();
        for (final XiniDiagnostic diagnostic : diagnostics) {
            final String file = diagnostic.file() != null ? diagnostic.file()
                    : diagnostic.resource() != null ? diagnostic.resource() : "-";
            text.append(severityName(diagnostic.severity())).append(' ').append(diagnostic.code())
                    .append(' ').append(file);
            if (diagnostic.line() > 0) {
                text.append(':').append(diagnostic.line()).append(':').append(diagnostic.column()).append('-')
                        .append(diagnostic.endLine()).append(':').append(diagnostic.endColumn());
            }
            text.append('\n');
            final String help = diagnostic.help();
            if (help != null) {
                text.append("  help: ").append(help.replace("\\", "\\\\").replace("\r", "\\r").replace("\n", "\\n"))
                        .append('\n');
            }
        }
        return text.toString();
    }

    /**
     * Names a severity as the rendering does, so a listing and a rendering of one diagnostic agree.
     *
     * @param severity severity of a diagnostic
     * @return {@code info} for a note, otherwise the lower-case name
     */
    @NotNull
    private static String severityName(@NotNull final XiniDiagnostic.Severity severity) {
        return severity == XiniDiagnostic.Severity.NOTE ? "info" : severity.name().toLowerCase(Locale.ROOT);
    }

    /**
     * Runs the trigger the manifest selects.
     *
     * @param subject case and parsed manifest
     * @return triggered outcome
     * @throws AssertionError if a case that edits, exports or reads does not load, or sets an unsupported host
     */
    @NotNull
    private static Outcome trigger(@NotNull final ConformanceCase subject) {
        final CaseManifest manifest = subject.manifest();
        requireOneTrigger(subject);
        if (!manifest.cli().isEmpty()) {
            return command(subject);
        }
        if (!manifest.edits().isEmpty()) {
            if (!manifest.host().equals(CaseHost.NONE)) {
                throw new AssertionError(subject.name() + ": an editing case sets no host");
            }
            final SaveCaseSubject.Run run = SaveCaseSubject.run(subject);
            if (!run.refusals().isEmpty()) {
                return thrown(run.refusals().getFirst());
            }
            final XiniSaveResult saved = run.saved();
            return new Outcome(saved.render(XiniRender.plain()), saved.diagnostics(), saved.hasErrors(),
                    saved.codes());
        }
        final XiniMemoryFiles files = files(subject);
        final XiniLoadResult loaded = load(subject, files);
        if (!manifest.export().isEmpty() || !manifest.access().isEmpty()) {
            if (loaded.hasErrors()) {
                throw new AssertionError(subject.name() + ": a case that exports or reads loads without an error, got "
                        + loaded.codes());
            }
            final XiniConfig config = loaded.configOrThrow();
            return manifest.export().isEmpty() ? access(subject, files, config)
                    : export(config, manifest.export());
        }
        return new Outcome(loaded.render(XiniRender.plain()), loaded.diagnostics(), loaded.hasErrors(),
                loaded.codes());
    }

    /**
     * Requires that the manifest selects one trigger and sets nothing the trigger would silently ignore.
     *
     * <p>The members {@code cli}, {@code edits}, {@code export} and {@code access} each select a trigger and only the
     * first would run. A command runs no host and no profile, and a case of this group makes no host call and sets no
     * clock.
     *
     * @param subject case and parsed manifest
     * @throws AssertionError if the manifest names two triggers or sets a member that its trigger ignores
     */
    static void requireOneTrigger(@NotNull final ConformanceCase subject) {
        final CaseManifest manifest = subject.manifest();
        final List<String> triggers = manifest.triggers();
        if (triggers.size() > 1) {
            throw new AssertionError(subject.name() + ": the manifest members " + triggers
                    + " each select a trigger; a diagnostics case sets one");
        }
        if (!manifest.cli().isEmpty() && (!manifest.host().equals(CaseHost.NONE)
                || manifest.profile() != XiniProfile.INI_1)) {
            throw new AssertionError(subject.name()
                    + ": a command case runs without a host and a profile; remove 'host' and 'profile'");
        }
        if (!manifest.host().calls().isEmpty() || manifest.host().grants().grantsClock()) {
            throw new AssertionError(subject.name() + ": a diagnostics case makes no host call and sets no clock");
        }
    }

    /**
     * Describes a thrown exception as an outcome.
     *
     * @param exception thrown exception
     * @return its rendering and diagnostics
     */
    @NotNull
    private static Outcome thrown(@NotNull final XiniException exception) {
        final List<String> codes = new ArrayList<>();
        boolean errors = false;
        for (final XiniDiagnostic diagnostic : exception.diagnostics()) {
            codes.add(diagnostic.code());
            errors |= diagnostic.severity() == XiniDiagnostic.Severity.ERROR;
        }
        return new Outcome(exception.render(XiniRender.plain()), exception.diagnostics(), errors, codes);
    }

    /**
     * Runs the typed reads in order and stops at the first that throws.
     *
     * @param subject case and parsed manifest
     * @param files in-memory files the configuration was loaded from
     * @param config loaded configuration
     * @return the outcome of the first throw, or {@code no throw}
     */
    @NotNull
    private static Outcome access(
            @NotNull final ConformanceCase subject,
            @NotNull final XiniMemoryFiles files,
            @NotNull final XiniConfig config
    ) {
        for (final CaseManifest.Access read : subject.manifest().access()) {
            try {
                switch (read.getter()) {
                    case "string" -> config.getString(read.path());
                    case "int" -> config.getInt(read.path());
                    case "long" -> config.getLong(read.path());
                    case "bool" -> config.getBoolean(read.path());
                    case "double" -> config.getDouble(read.path());
                    case "duration" -> config.getDuration(read.path());
                    case "size" -> config.getSize(read.path());
                    case "list" -> config.getList(read.path(), String.class);
                    case "call" -> config.function(read.path()).call();
                    case "enum" -> config.getEnum(read.path(), TimeUnit.class);
                    case "function" -> config.function(read.path());
                    case "lenient-int" -> config.lenient().getInt(read.path());
                    case "script-text" -> config.getScriptText(read.path());
                    case "snapshot-call" -> config.snapshot().function(read.path()).call();
                    case "changed-call" -> {
                        final XiniFunction handle = config.function(read.path());
                        files.putBytes(subject.manifest().root(), subject.bytes(CHANGED));
                        config.reload();
                        handle.call();
                    }
                    default -> throw new AssertionError("unknown getter " + read.getter());
                }
            } catch (final XiniException exception) {
                return thrown(exception);
            }
        }
        return new Outcome("no throw\n", List.of(), false, List.of());
    }

    /**
     * Exports the configuration with the case's options.
     *
     * <p>Computed keys that keep their script source exist in flat XINI only, so such an export writes flat XINI; every
     * other export writes JSON.
     *
     * @param config loaded configuration
     * @param options export options of the manifest
     * @return the outcome of the refusal, or {@code no throw}
     */
    @NotNull
    private static Outcome export(@NotNull final XiniConfig config, @NotNull final Map<String, String> options) {
        try {
            final XiniExport format = "source".equals(options.get("computed")) ? XiniExport.flatXini()
                    : XiniExport.json();
            config.snapshot().export(ExportCaseSubject.options(format, options));
            return new Outcome("no throw\n", List.of(), false, List.of());
        } catch (final XiniExportException exception) {
            return thrown(exception);
        }
    }

    /**
     * Builds the script policy of a host that grants capabilities to scripts.
     *
     * <p>Every granted host function fails when it is called, so a case observes the declaration checks and the
     * failure of a host call; granted writes open every key, and granted variables are declared and unset.
     *
     * @param name case name for failure messages
     * @param host case host with grants
     * @return the policy with the host's grants
     * @throws AssertionError if the host grants without the ceiling {@code allow}, or grants the clock or random
     */
    @NotNull
    private static ScriptPolicy policy(@NotNull final String name, @NotNull final CaseHost host) {
        final HostGrants grants = host.grants();
        if (host.ceiling().fallback() != ScriptMode.ALLOW || grants.grantsClock() || grants.grantsRandom()) {
            throw new AssertionError(name
                    + ": a facade case grants only functions, variables or writes, and only under 'allow'");
        }
        ScriptPolicy.Builder policy = ScriptPolicy.allow().environment(grants.variables());
        for (final HostSignature signature : grants.functions().all()) {
            policy = policy.function(signature, call -> {
                throw new IllegalStateException("host function '" + signature.name() + "' fails");
            });
        }
        if (grants.grantsAnyWrite()) {
            policy = policy.allowWrites();
        }
        return policy.build();
    }

    /**
     * Loads the case root through the facade with the case's profile and host.
     *
     * @param subject case and parsed manifest
     * @return load result
     * @throws AssertionError if the host pins a platform, which the facade takes elsewhere
     * @see SaveCaseSubject#load(ConformanceCase, XiniMemoryFiles)
     */
    @NotNull
    static XiniLoadResult load(@NotNull final ConformanceCase subject) {
        return load(subject, files(subject));
    }

    /**
     * Loads the case root from the given in-memory files with the case's profile and host.
     *
     * @param subject case and parsed manifest
     * @param files in-memory copy of the case's files
     * @return load result
     * @throws AssertionError if the host pins a platform, which the facade takes elsewhere
     */
    @NotNull
    private static XiniLoadResult load(@NotNull final ConformanceCase subject, @NotNull final XiniMemoryFiles files) {
        return loader(subject).build().tryLoad(XiniSource.memory(files, subject.manifest().root()));
    }

    /**
     * Copies the case's content files into a fresh in-memory file set.
     *
     * @param subject case and parsed manifest
     * @return the in-memory files
     */
    @NotNull
    private static XiniMemoryFiles files(@NotNull final ConformanceCase subject) {
        final XiniMemoryFiles files = XiniMemoryFiles.create();
        for (final String file : subject.files()) {
            files.putBytes(file, subject.bytes(file));
        }
        return files;
    }

    /**
     * Builds the facade loader that a case's manifest describes, without a source.
     *
     * <p>The same facade loader is built from the manifest in {@code SaveCaseSubject.load}; a change here is made
     * there too.
     *
     * @param subject case and parsed manifest
     * @return the configured loader builder
     * @throws AssertionError if the host pins a platform, which the facade takes elsewhere
     */
    @NotNull
    static XiniLoader.Builder loader(@NotNull final ConformanceCase subject) {
        final CaseHost host = subject.manifest().host();
        if (!host.platform().equals(CaseHost.NONE.platform())) {
            throw new AssertionError(subject.name() + ": a facade case sets no 'platform'");
        }
        XiniLoader.Builder loader = Xini.loader().profile(subject.manifest().profile())
                .requireVersionMarker(host.markerRequired()).limits(host.xiniLimits());
        loader = host.grants().equals(HostGrants.NONE)
                ? loader.scripts(host.ceiling().fallback())
                : loader.scripts(policy(subject.name(), host));
        if (host.forcedLevel() != null) {
            loader = loader.level(host.forcedLevel());
        }
        if (host.iniSectionSeparator() != CaseHost.NONE.iniSectionSeparator()) {
            loader = loader.iniSectionSeparator(Character.toChars(host.iniSectionSeparator())[0]);
        }
        for (final Map.Entry<String, SymbolValue> symbol : host.symbols().entrySet()) {
            final SymbolValue.Constant value = (SymbolValue.Constant) symbol.getValue();
            loader = switch (value.type()) {
                case BOOL -> loader.define(symbol.getKey(), value.booleanValue());
                case LONG -> loader.define(symbol.getKey(), value.longValue());
                case STRING -> loader.define(symbol.getKey(), value.stringValue());
            };
        }
        if (!host.overridable().isEmpty()) {
            loader = loader.overridableSymbols(host.overridable().toArray(String[]::new));
        }
        return loader;
    }

    /**
     * Runs the command line in a temporary copy of the case files and removes the copy.
     *
     * @param subject case and parsed manifest
     * @return {@code exit <status>} and the error stream, with the temporary directory written as {@code <case>}
     * @throws UncheckedIOException if the copy cannot be made or removed
     */
    @NotNull
    private static Outcome command(@NotNull final ConformanceCase subject) {
        final Path directory;
        try {
            directory = Files.createTempDirectory("xini-diagnostics");
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot create a directory for " + subject.name(), exception);
        }
        try {
            for (final String file : subject.files()) {
                final Path target = directory.resolve(file);
                Files.createDirectories(Objects.requireNonNull(target.getParent()));
                Files.write(target, subject.bytes(file));
            }
            final StringBuilder out = new StringBuilder();
            final StringBuilder err = new StringBuilder();
            final int status = assertTimeoutPreemptively(CLI_LIMIT,
                    () -> XiniMain.run(subject.manifest().cli(), out, err, directory),
                    () -> subject.name() + ": the command did not end within " + CLI_LIMIT);
            final String text = err.toString().replace("\r\n", "\n").replace(directory.toString(), "<case>");
            final List<String> codes = new ArrayList<>();
            final Matcher matcher = CODE.matcher(text);
            while (matcher.find()) {
                codes.add(matcher.group(1));
            }
            final Outcome outcome = new Outcome("exit " + status + '\n' + text, List.of(), status != 0, codes);
            delete(directory);
            return outcome;
        } catch (final IOException exception) {
            final UncheckedIOException failure = new UncheckedIOException(
                    "cannot copy the files of " + subject.name(), exception);
            removeBeside(directory, failure);
            throw failure;
        } catch (final Error | RuntimeException failure) {
            removeBeside(directory, failure);
            throw failure;
        }
    }

    /**
     * Removes a temporary directory after a failure and keeps that failure: a removal that fails is added to it as a
     * suppressed exception and never replaces it.
     *
     * @param directory directory that {@link #command(ConformanceCase)} created
     * @param primary the failure that ends the run
     */
    static void removeBeside(@NotNull final Path directory, @NotNull final Throwable primary) {
        try {
            delete(directory);
        } catch (final UncheckedIOException | Error removal) {
            primary.addSuppressed(removal);
        }
    }

    /**
     * Removes a temporary directory and everything below it.
     *
     * @param directory directory that {@link #command(ConformanceCase)} created
     * @throws UncheckedIOException if an entry cannot be removed
     */
    private static void delete(@NotNull final Path directory) {
        try (Stream<Path> entries = Files.walk(directory)) {
            for (final Path entry : entries.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(entry);
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot remove " + directory, exception);
        }
    }

    /**
     * What one trigger produced.
     *
     * @param rendered plain rendering
     * @param diagnostics diagnostics of the triggering result in their order, empty for a command
     * @param errors whether the result holds an error, or the command ended with a non-zero status
     * @param codes codes of the result in their order, for a command those its error stream names
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Outcome(@NotNull String rendered,
                           @NotNull @Unmodifiable List<XiniDiagnostic> diagnostics,
                           boolean errors,
                           @NotNull @Unmodifiable List<String> codes) {

        /**
         * Freezes the lists.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Outcome {
            Objects.requireNonNull(rendered, "rendered");
            diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
            codes = List.copyOf(Objects.requireNonNull(codes, "codes"));
        }
    }
}
