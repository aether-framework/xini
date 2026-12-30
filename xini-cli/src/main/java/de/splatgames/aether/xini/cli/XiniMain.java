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


package de.splatgames.aether.xini.cli;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.render.ColorMode;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.diagnostic.render.ShortRenderer;
import de.splatgames.aether.nodes.driver.CompilerDriver;
import de.splatgames.aether.nodes.driver.DriverCodes;
import de.splatgames.aether.nodes.driver.DriverResult;
import de.splatgames.aether.nodes.driver.DriverInvocation;
import de.splatgames.aether.nodes.driver.DriverMain;
import de.splatgames.aether.nodes.driver.cli.ArgumentFileExpander;
import de.splatgames.aether.nodes.driver.cli.ExpandedArguments;
import de.splatgames.aether.nodes.driver.cli.ParseOutcome;
import de.splatgames.aether.nodes.driver.cli.ParsedOptions;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.cli.diagnostic.XiniCliCodes;
import de.splatgames.aether.xini.cli.internal.CliText;
import de.splatgames.aether.xini.cli.internal.FormatCommand;
import de.splatgames.aether.xini.cli.internal.MigrateCommand;
import de.splatgames.aether.xini.cli.internal.InputGuard;
import de.splatgames.aether.xini.cli.internal.ExportComputed;
import de.splatgames.aether.xini.cli.internal.ExitStatus;
import de.splatgames.aether.xini.cli.internal.OutputCollisions;
import de.splatgames.aether.xini.cli.internal.ScanStatuses;
import de.splatgames.aether.xini.cli.internal.Usage;
import de.splatgames.aether.xini.cli.internal.XiniDriver;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Runs the {@code xini} command line.
 *
 * <h2>Commands</h2>
 * The first argument selects the command; options and operands follow it.
 * <ul>
 *   <li>{@code xini check <files or directories>} checks every {@code .xini} and {@code .ini} file it is given or finds
 *       below a given directory, each loaded on its own with scripts denied and the {@code --root} directory as the
 *       only include root. It accepts the diagnostic options of the Aether Nodes compiler driver, among them
 *       {@code --diagnostic-format human|short|raw|json|sarif}, {@code --allow}, {@code --warn}, {@code --deny},
 *       {@code --werror}, {@code --exclude}, {@code --color} and {@code @argfile}. {@code xini check --help} lists
 *       them. Includes resolve below the directory given by {@code --root}, the working directory by default; a file
 *       outside that directory is loaded with the directory operand it was found in as root, or with the working
 *       directory when it was named as a file. The options that publish output or name,
 *       inspect or clean a cache are not accepted, because they can print digests or state derived from the
 *       secrets of a file.</li>
 *   <li>{@code xini export --format json|xini [-o <dir>] <files or directories>} loads the same files as
 *       {@code check}, with scripts denied, and writes the values of each file that loads without errors below the
 *       output directory ({@code out} by default) under the unit's name with the extension {@code .json} or
 *       {@code .xini}. Secret values are written as {@code ***} or, with {@code --secrets omit}, left out; no option
 *       writes them. A computed key fails the unit with {@code XINI4100} unless {@code --omit-computed} or
 *       {@code --computed omit} leaves it out; {@code --computed source} reports {@code XINI4102} for each computed key
 *       instead, because the command line grants no script, and is refused with {@code XINI7111} before the run when
 *       combined with {@code --format json}.
 *       Two units that would export to one name, compared without regard to case, end the run with
 *       {@code XINI7110}, and an input that lies in the output directory ends it with {@code XINI7112}, both before
 *       anything is written. A run removes the outputs that earlier runs recorded in the same output directory and
 *       that it no longer writes, so each export wants an output directory of its own. A key of an INI file without
 *       an equals sign is exported with the empty string, as the facade reads it.</li>
 *   <li>{@code xini format [--check] <files or directories>} formats {@code .xini} files in place; {@code xini format
 *       --help} describes it.</li>
 *   <li>{@code xini migrate [--profile ini-1|windows|configparser] [-o <file>] [--force] <file>} rewrites one INI
 *       file as a XINI-level file with the same model, beside it with {@code .ini} replaced by {@code .xini}, in any
 *       case; options take their value after a space or after {@code =}; standard input ({@code -}) is not read;
 *       {@code xini migrate --help} describes it.</li>
 *   <li>{@code xini explain <code>} prints the explanation of one XINI ({@code XINI0001}) or Aether Nodes
 *       ({@code AN0891}) diagnostic code; the identifier is matched without regard to ASCII case.
 *       {@code xini --explain <code>} and {@code xini --explain=<code>} do the same, so the hint that the
 *       diagnostics of {@code check} print can be run as it is.</li>
 *   <li>{@code xini --help}, {@code xini -h} and {@code xini help} print the usage text to standard output;
 *       {@code xini --version} prints {@code xini} and the library version.</li>
 * </ul>
 *
 * <h2>Exit status</h2>
 * Every command shares one table of statuses.
 * {@code 0} when nothing failed; {@code 1} for the command's findings: an error, or a warning under
 * {@code --werror}, for {@code check} and {@code export}, a file that would change for {@code format --check}, a
 * refusal for {@code migrate};
 * {@code 2} for a usage error: an unknown first argument ({@code XINI7100}), no argument ({@code XINI7101}),
 * {@code explain} or {@code --explain} without exactly one code ({@code XINI7102}; {@code explain --help} prints
 * its usage and ends with {@code 0}), {@code check} or {@code export} without input, an export collision
 * ({@code XINI7110}, {@code XINI7112}), an
 * unknown driver option, an unknown code given to {@code explain}, or an operand a command does not take: standard
 * input ({@code -}), a file outside the working directory in {@code check}, {@code export} and {@code format}, or
 * one that is not a regular file, such as a named pipe; {@code 3} for an input that is missing or cannot be read
 * and for a file that cannot be written, which wins over {@code 2} when a run finds both among its operands;
 * {@code 4} for an internal error, reported in one line without the message of the failure;
 * {@code 5} for a file that has errors and does not load in {@code format} or {@code migrate};
 * {@code 130} for cancellation. {@code explain} ends with {@code 1} when a known code has no
 * explanation text and its summary is printed instead.
 *
 * <p>A run is cancelled by interrupting the thread that calls {@link #run(List, Appendable, Appendable, Path)},
 * which {@code format} and {@code migrate} honour, and {@code check} and {@code export} of the process are cancelled
 * when the process is asked to shut down. No command installs a signal handler: a process interrupted from a
 * terminal is ended by the Java runtime, which makes its status {@code 130} as well.
 *
 * <h2>Secrets</h2>
 * A unit that is not valid UTF-8 is reported through the facade alone, before the driver runs, because the driver would
 * quote the first bad byte, which can be a byte of a secret; the other units of that command line are not checked.
 *
 * <p>Diagnostics are taken from the facade's safe projection and positioned in synthetic source text that holds
 * only the source lines the facade itself would print: the real line of an ordinary file, the masked line of a file
 * whose secrets the facade masks, and blank text where the facade prints no source. No output format, including the
 * source excerpts of the human format and the snippets of SARIF, therefore prints a secret value.
 *
 * <h2>Thread safety</h2>
 * The class is stateless; concurrent calls of {@link #run(List, Appendable, Appendable, Path)} are independent.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniMain {

    /**
     * Driver option that explains a code; also accepted in place of the {@code explain} command, because the driver's
     * diagnostic footer tells the user to run {@code xini --explain CODE}.
     */
    @NotNull
    private static final String EXPLAIN_OPTION = "--explain";

    /**
     * Prefix of the attached form {@code --explain=CODE} of the explain option.
     */
    @NotNull
    private static final String EXPLAIN_PREFIX = "--explain=";

    /**
     * Prevents construction of the entry-point holder.
     *
     * @throws AssertionError always
     */
    private XiniMain() {
        throw new AssertionError("no instances");
    }

    /**
     * Runs the command line and ends the process with its exit status.
     *
     * <p>{@code check}, {@code export} and {@code explain} run through the driver's process entry point, which
     * cancels the build cooperatively when the process is asked to shut down. Every other form prints to the process
     * streams and exits directly.
     *
     * @param args command-line arguments
     * @throws NullPointerException if {@code args} or an element is {@code null}
     */
    @Blocking
    public static void main(@NotNull final String @NotNull [] args) {
        final List<String> arguments = List.of(args);
        final Path working = Path.of("").toAbsolutePath();
        Integer status;
        try {
            status = beforeDriver(arguments, System.out, System.err, working);
        } catch (final RuntimeException | Error failure) {
            status = internalError(arguments, failure, System.err);
        }
        if (status == null) {
            DriverMain.exit(isExport(arguments) ? XiniDriver.createExport() : XiniDriver.create(),
                    Objects.requireNonNull(driverArguments(arguments), "driver arguments").toArray(String[]::new));
            return;
        }
        System.out.flush();
        System.err.flush();
        System.exit(status);
    }

    /**
     * Answers a command line of the process, unless the driver's process entry point has to run it.
     *
     * @param arguments command-line arguments
     * @param out the standard output
     * @param err the standard error
     * @param working absolute working directory
     * @return the exit status, or {@code null} when the driver's process entry point runs the command line
     * @throws UncheckedIOException if a destination rejects the text
     * @since 0.2.0
     */
    @Nullable
    @Blocking
    private static Integer beforeDriver(@NotNull final List<String> arguments,
                                        @NotNull final Appendable out,
                                        @NotNull final Appendable err,
                                        @NotNull final Path working) {
        final List<String> driverArguments = driverArguments(arguments);
        if (driverArguments == null) {
            return dispatch(arguments, out, err, working);
        }
        final boolean export = isExport(arguments);
        if (export && refused(driverArguments, working, err)) {
            return ExitStatus.USAGE.code();
        }
        final InputGuard.Guarded guarded = guard(export, driverArguments, working, err);
        if (standardInput(export, guarded, working, err) || export && collides(guarded, working, err)) {
            return ExitStatus.USAGE.code();
        }
        if (guarded.reported() || missingInput(export, guarded, working) || wantsHelp(guarded)) {
            return drive(export, guarded, out, err, working);
        }
        return null;
    }

    /**
     * Runs the command line without ending the process.
     *
     * <p>The method dispatches exactly as {@link #main(String[])} does and returns the status the process would end
     * with. Standard output receives explanations, the plan of {@code --print-plan}, the usage text of {@code --help}
     * and the version; standard error receives the diagnostics of {@code check} in the selected format, its timings,
     * dispatcher diagnostics, the usage text after a missing command, and the driver's own messages. Relative operands,
     * argument files and {@code --diagnostics-output} are resolved against {@code workingDirectory}. Neither appendable
     * is closed. No environment variable adds options.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=xiniCliRun :
     * final StringBuilder out = new StringBuilder();
     * final StringBuilder err = new StringBuilder();
     * final int status = XiniMain.run(List.of("explain", "XINI0001"), out, err, Path.of("."));
     * return status + " " + out.toString().lines().findFirst().orElse("");
     * }
     * <!-- @formatter:on -->
     *
     * @param args command-line arguments, first the command
     * @param out destination of standard output
     * @param err destination of standard error
     * @param workingDirectory base of every relative path
     * @return exit status between {@code 0} and {@code 130}
     * @throws NullPointerException if an argument or an element of {@code args} is {@code null}
     * @throws UncheckedIOException if a dispatcher message cannot be written to {@code out} or {@code err}
     * @throws VirtualMachineError if the virtual machine fails other than by a stack overflow; every other failure
     *                             that no command expects is reported in one line and returned as status {@code 4}
     */
    @Blocking
    public static int run(@NotNull final List<String> args,
                          @NotNull final Appendable out,
                          @NotNull final Appendable err,
                          @NotNull final Path workingDirectory) {
        final List<String> arguments = List.copyOf(Objects.requireNonNull(args, "args"));
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(err, "err");
        Objects.requireNonNull(workingDirectory, "workingDirectory");
        try {
            final List<String> driverArguments = driverArguments(arguments);
            if (driverArguments == null) {
                return dispatch(arguments, out, err, workingDirectory.toAbsolutePath());
            }
            final boolean export = isExport(arguments);
            final Path working = workingDirectory.toAbsolutePath();
            if (export && refused(driverArguments, working, err)) {
                return ExitStatus.USAGE.code();
            }
            final InputGuard.Guarded guarded = guard(export, driverArguments, working, err);
            if (standardInput(export, guarded, working, err) || export && collides(guarded, working, err)) {
                return ExitStatus.USAGE.code();
            }
            return drive(export, guarded, out, err, workingDirectory);
        } catch (final UncheckedIOException failure) {
            throw failure;
        } catch (final RuntimeException | Error failure) {
            return internalError(arguments, failure, err);
        }
    }

    /**
     * Reports a failure that no command expects and returns the status of an internal error.
     *
     * <p>The report is one line: the code of the driver's internal error, the command, the type of the failure and
     * the place it was thrown at. The message of the failure is left out, because it can quote the text of a file,
     * and with it a secret; so is the stack trace. A virtual-machine error other than a stack overflow is thrown
     * again, as nothing can be said about a run after it.
     *
     * @param arguments command-line arguments
     * @param failure the failure
     * @param err destination of the report
     * @return {@code 4}
     * @throws VirtualMachineError if {@code failure} is one and no stack overflow
     * @since 0.2.0
     */
    private static int internalError(@NotNull final List<String> arguments,
                                     @NotNull final Throwable failure,
                                     @NotNull final Appendable err) {
        if (failure instanceof final VirtualMachineError fatal && !(failure instanceof StackOverflowError)) {
            throw fatal;
        }
        final String command = arguments.isEmpty() ? "xini" : shown(arguments.getFirst());
        final StackTraceElement[] trace = failure.getStackTrace();
        final String place = trace.length == 0 ? "at an unknown place"
                : "at " + trace[0].getClassName() + "." + trace[0].getMethodName()
                        + (trace[0].getLineNumber() > 0 ? ":" + trace[0].getLineNumber() : "");
        try {
            err.append("internal error[").append(DriverCodes.INTERNAL_DRIVER_ERROR.id()).append("]: `")
                    .append(command).append("` failed with ").append(failure.getClass().getName()).append(' ')
                    .append(place).append("; this is a defect of XINI, please report it\n");
        } catch (final IOException | RuntimeException _) {
            // The status still tells what happened when the report cannot be written.
        }
        return ExitStatus.INTERNAL_ERROR.code();
    }

    /**
     * Reports the operand {@code -}, which stands for standard input and which no command reads.
     *
     * <p>The driver would report it as an input that does not exist. A file that really has this name is left to the
     * driver.
     *
     * @param export whether the command is {@code export}
     * @param guarded the guarded arguments
     * @param working the absolute working directory
     * @param err destination of the report
     * @return {@code true} when the operand was reported and the run must not start
     * @throws UncheckedIOException if the destination rejects the text
     * @since 0.2.0
     */
    @Blocking
    private static boolean standardInput(final boolean export,
                                         @NotNull final InputGuard.Guarded guarded,
                                         @NotNull final Path working,
                                         @NotNull final Appendable err) {
        if (wantsHelp(guarded)) {
            return false;
        }
        final ParsedOptions options = options(export, guarded, working);
        if (options == null || !options.operands().contains("-") || !Files.notExists(working.resolve("-"))) {
            return false;
        }
        try {
            report(Diagnostic.builder(XiniCliCodes.MISSING_OPERAND, XiniCliCodes.MISSING_OPERAND.message(
                    Arg.code("command", export ? "export" : "check"),
                    Arg.text("what", "a file or directory; standard input (`-`) is not read"))).build(), err);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return true;
    }

    /**
     * Tells whether a command line that runs the driver runs the export driver.
     *
     * @param arguments command-line arguments
     * @return {@code true} when the command is {@code export}
     */
    private static boolean isExport(@NotNull final List<String> arguments) {
        return !arguments.isEmpty() && "export".equals(arguments.getFirst());
    }

    /**
     * Reports an option combination that the export refuses before it reads a file.
     *
     * <p>Arguments that do not parse are left to the driver, which reports them.
     *
     * @param driverArguments the arguments of the export
     * @param working absolute working directory
     * @param err destination of the report
     * @return {@code true} when the combination was reported and the run must not start
     * @throws UncheckedIOException if the destination rejects the text
     * @since 0.2.0
     */
    @Blocking
    private static boolean refused(@NotNull final List<String> driverArguments,
                                   @NotNull final Path working,
                                   @NotNull final Appendable err) {
        final ParsedOptions options = exportOptions(driverArguments, working);
        final Diagnostic refusal = options == null ? null : ExportComputed.refusal(options);
        if (refusal == null) {
            return false;
        }
        report(List.of(refusal), err);
        return true;
    }

    /**
     * Parses the arguments of an export, argument files included.
     *
     * @param arguments the arguments after {@code export}
     * @param working absolute working directory
     * @return the options, or {@code null} when the arguments do not parse
     * @since 0.2.0
     */
    @Nullable
    @Blocking
    private static ParsedOptions exportOptions(@NotNull final List<String> arguments, @NotNull final Path working) {
        final ExpandedArguments expanded = ArgumentFileExpander.expand(arguments, working, Map.of(), null,
                Cancellation.NONE);
        return XiniDriver.exportOptions().parse(expanded) instanceof final ParseOutcome.Parsed parsed
                ? parsed.options() : null;
    }

    /**
     * Writes diagnostics of the command line itself, one line each.
     *
     * @param diagnostics the diagnostics
     * @param err destination of the report
     * @throws UncheckedIOException if the destination rejects the text
     * @since 0.2.0
     */
    private static void report(@NotNull final List<Diagnostic> diagnostics, @NotNull final Appendable err) {
        try {
            for (final Diagnostic diagnostic : diagnostics) {
                ShortRenderer.standard().render(diagnostic, SourceMap.create(), err);
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Reports the units of an export run whose outputs would have the same name.
     *
     * <p>Arguments that do not parse are left to the driver, which reports them.
     *
     * @param guarded the guard's outcome, whose arguments the driver would run with
     * @param working absolute working directory
     * @param err destination of the report
     * @return {@code true} when at least one collision was reported and the run must not start
     * @throws UncheckedIOException if the destination rejects the text
     */
    @Blocking
    private static boolean collides(@NotNull final InputGuard.Guarded guarded,
                                    @NotNull final Path working,
                                    @NotNull final Appendable err) {
        final List<String> arguments = guarded.arguments();
        if (arguments == null) {
            return false;
        }
        final ParsedOptions options = exportOptions(arguments, working);
        if (options == null) {
            return false;
        }
        final List<Diagnostic> collisions = OutputCollisions.find(options, working);
        report(collisions, err);
        return !collisions.isEmpty();
    }

    /**
     * Runs the driver on what the guard left and folds the guard's finding into the exit status.
     *
     * <p>A malformed unit that the guard reported counts as a failed unit: the status is the worse of that and the
     * driver's own. When the guard left no unit, the driver does not run.
     *
     * @param export {@code true} to run the export driver, {@code false} for the check driver
     * @param guarded the guard's outcome
     * @param out destination of standard output
     * @param err destination of standard error
     * @param workingDirectory base of every relative path
     * @return exit status
     */
    private static int drive(final boolean export,
                             @NotNull final InputGuard.Guarded guarded,
                             @NotNull final Appendable out,
                             @NotNull final Appendable err,
                             @NotNull final Path workingDirectory) {
        if (guarded.arguments() == null) {
            return ExitStatus.FINDINGS.code();
        }
        final CompilerDriver driver = export ? XiniDriver.createExport() : XiniDriver.create();
        final Path working = workingDirectory.toAbsolutePath();
        final boolean help = wantsHelp(guarded);
        final StringBuilder captured = new StringBuilder();
        final DriverResult result = driver.run(DriverInvocation.builder(guarded.arguments())
                .workingDirectory(workingDirectory)
                .stdout(help ? captured : out)
                .stderr(err)
                .build());
        ExitStatus driven = ExitStatus.of(result.exitCode());
        if (help) {
            named(export, captured, out);
        }
        if (driven == ExitStatus.USAGE && missingAmongScanErrors(result)
                && missingInput(export, guarded, working)) {
            driven = ExitStatus.UNREADABLE;
        }
        return guarded.reported() ? ExitStatus.FINDINGS.worst(driven).code() : driven.code();
    }

    /**
     * Reports whether a driver run found an input that does not exist and no error other than those of the scan of
     * its operands, so no error of the command line itself is among them.
     *
     * <p>An operand the command does not take, such as a file outside the working directory, may stand beside the
     * missing one: the missing input decides, as in {@code format}.
     *
     * @param result the driver's result
     * @return whether an input is missing and every error is one of the scan
     * @since 0.2.0
     */
    private static boolean missingAmongScanErrors(@NotNull final DriverResult result) {
        final List<Diagnostic> errors = result.diagnostics().stream()
                .filter(diagnostic -> diagnostic.severity() == Severity.ERROR)
                .toList();
        return errors.stream().anyMatch(ScanStatuses::isMissing) && errors.stream().allMatch(ScanStatuses::isOfScan);
    }

    /**
     * Writes the driver's help with the command in its usage line, which the driver cannot know, followed by the
     * exit statuses of the command.
     *
     * @param export whether the command is {@code export}
     * @param help the driver's help
     * @param out the standard output
     * @throws java.io.UncheckedIOException if {@code out} fails
     * @since 0.2.0
     */
    private static void named(final boolean export,
                              @NotNull final CharSequence help,
                              @NotNull final Appendable out) {
        try {
            out.append(help.toString().replaceFirst("\\AUsage: xini ",
                    "Usage: xini " + (export ? "export" : "check") + " "));
            out.append(help.isEmpty() || help.charAt(help.length() - 1) == '\n' ? "" : "\n")
                    .append(Usage.driverStatusText());
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Reports whether the arguments ask for the driver's help, which it prints even when a required option is
     * missing.
     *
     * @param guarded the guarded arguments
     * @return whether a help option is among them
     * @since 0.2.0
     */
    private static boolean wantsHelp(@NotNull final InputGuard.Guarded guarded) {
        final List<String> arguments = guarded.arguments();
        return arguments != null && arguments.stream().anyMatch(
                argument -> isHelp(argument) || "--help-advanced".equals(argument));
    }

    /**
     * Reports whether an operand names nothing, which the driver counts as a usage error and this command line as
     * unreadable input, as {@code format} and {@code migrate} do.
     *
     * @param export whether the command is {@code export}
     * @param guarded the guarded arguments
     * @param working the absolute working directory
     * @return whether one operand does not exist
     * @since 0.2.0
     */
    @Blocking
    private static boolean missingInput(final boolean export,
                                        @NotNull final InputGuard.Guarded guarded,
                                        @NotNull final Path working) {
        final ParsedOptions options = options(export, guarded, working);
        if (options == null) {
            return false;
        }
        for (final String operand : options.operands()) {
            try {
                if (Files.notExists(working.resolve(operand))) {
                    return true;
                }
            } catch (final InvalidPathException _) {
                // The driver reports a name that is no path.
            }
        }
        return false;
    }

    /**
     * Parses the guarded arguments of a driver command.
     *
     * @param export whether the command is {@code export}
     * @param guarded the guarded arguments
     * @param working the absolute working directory
     * @return the options, or {@code null} when nothing remains to run or the arguments do not parse
     * @since 0.2.0
     */
    @Nullable
    @Blocking
    private static ParsedOptions options(final boolean export,
                                         @NotNull final InputGuard.Guarded guarded,
                                         @NotNull final Path working) {
        final List<String> arguments = guarded.arguments();
        if (arguments == null) {
            return null;
        }
        final ExpandedArguments expanded = ArgumentFileExpander.expand(arguments, working, Map.of(), null,
                Cancellation.NONE);
        return (export ? XiniDriver.exportOptions() : XiniDriver.options())
                .parse(expanded) instanceof final ParseOutcome.Parsed parsed ? parsed.options() : null;
    }

    /**
     * Reports the units of a command line that are not valid UTF-8, which the driver would quote byte by byte.
     *
     * @param export {@code true} when the arguments are those of {@code export}
     * @param driverArguments the arguments the driver would receive
     * @param working absolute working directory
     * @param err destination of the report
     * @return what remains for the driver, and whether a unit was reported
     * @throws UncheckedIOException if the destination rejects the text
     */
    @NotNull
    private static InputGuard.Guarded guard(final boolean export,
                             @NotNull final List<String> driverArguments,
                             @NotNull final Path working,
                             @NotNull final Appendable err) {
        try {
            return InputGuard.check(export ? XiniDriver.exportOptions() : XiniDriver.options(), driverArguments,
                    working, err);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Returns the driver arguments of a command line that runs the driver.
     *
     * @param arguments command-line arguments
     * @return the arguments after {@code check} or {@code export}, or {@code --explain} and the one code of
     *         {@code explain}, {@code --explain} or {@code --explain=CODE}; {@code null} when the dispatcher answers
     *         the command line itself
     */
    @Nullable
    private static List<String> driverArguments(@NotNull final List<String> arguments) {
        if (arguments.isEmpty()) {
            return null;
        }
        final List<String> rest = arguments.subList(1, arguments.size());
        final String command = arguments.getFirst();
        return switch (command) {
            case "check", "export" -> List.copyOf(rest);
            case "explain", EXPLAIN_OPTION -> rest.size() == 1 && !isHelp(rest.getFirst())
                    ? List.of(EXPLAIN_OPTION, rest.getFirst()) : null;
            default -> command.startsWith(EXPLAIN_PREFIX) && rest.isEmpty()
                    ? List.of(EXPLAIN_OPTION, command.substring(EXPLAIN_PREFIX.length())) : null;
        };
    }

    /**
     * Tells whether an argument asks for help.
     *
     * @param argument one argument after {@code explain}
     * @return {@code true} for {@code --help} and {@code -h}
     */
    private static boolean isHelp(@NotNull final String argument) {
        return "--help".equals(argument) || "-h".equals(argument);
    }

    /**
     * Answers a command line that does not run the driver.
     *
     * @param arguments command-line arguments
     * @param out destination of standard output
     * @param err destination of standard error
     * @param working absolute working directory, against which {@code format} resolves its operands
     * @return exit status
     * @throws UncheckedIOException if a destination rejects the text
     */
    private static int dispatch(@NotNull final List<String> arguments,
                                @NotNull final Appendable out,
                                @NotNull final Appendable err,
                                @NotNull final Path working) {
        try {
            if (arguments.isEmpty()) {
                report(Diagnostic.builder(XiniCliCodes.NO_COMMAND, XiniCliCodes.NO_COMMAND.message()).build(), err);
                err.append(Usage.text());
                return ExitStatus.USAGE.code();
            }
            final String command = arguments.getFirst();
            switch (command) {
                case "--help", "-h", "help" -> {
                    out.append(Usage.text());
                    return ExitStatus.SUCCESS.code();
                }
                case "format" -> {
                    return FormatCommand.run(arguments.subList(1, arguments.size()), out, err, working);
                }
                case "migrate" -> {
                    return MigrateCommand.run(arguments.subList(1, arguments.size()), out, err, working);
                }
                case "--version" -> {
                    out.append("xini ").append(Xini.version()).append('\n');
                    return ExitStatus.SUCCESS.code();
                }
                case "explain", EXPLAIN_OPTION -> {
                    if (arguments.size() == 2 && isHelp(arguments.get(1))) {
                        out.append(Usage.explainText());
                        return ExitStatus.SUCCESS.code();
                    }
                    report(Diagnostic.builder(XiniCliCodes.EXPLAIN_ARITY, XiniCliCodes.EXPLAIN_ARITY.message(
                            Arg.number("count", arguments.size() - 1))).build(), err);
                    return ExitStatus.USAGE.code();
                }
                default -> {
                    if (command.startsWith(EXPLAIN_PREFIX)) {
                        report(Diagnostic.builder(XiniCliCodes.EXPLAIN_ARITY, XiniCliCodes.EXPLAIN_ARITY.message(
                                Arg.number("count", arguments.size()))).build(), err);
                        return ExitStatus.USAGE.code();
                    }
                    report(Diagnostic.builder(XiniCliCodes.UNKNOWN_COMMAND, XiniCliCodes.UNKNOWN_COMMAND.message(
                            Arg.code("command", shown(command)))).build(), err);
                    return ExitStatus.USAGE.code();
                }
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Renders one dispatcher diagnostic as plain human text without colour or source.
     *
     * @param diagnostic locationless diagnostic
     * @param err destination of standard error
     * @throws IOException if the destination rejects the text
     */
    private static void report(@NotNull final Diagnostic diagnostic, @NotNull final Appendable err)
            throws IOException {
        HumanRenderer.builder().color(ColorMode.NEVER).build().render(diagnostic, SourceMap.create(), err);
    }

    /**
     * Returns the printable prefix of a user's command argument.
     *
     * @param command argument as typed
     * @return at most 64 code points, each control character or lone surrogate replaced by U+FFFD
     */
    @NotNull
    static String shown(@NotNull final String command) {
        return CliText.shown(command);
    }
}
