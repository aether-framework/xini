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
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.driver.DriverCodes;
import de.splatgames.aether.nodes.driver.input.InputScanner;
import de.splatgames.aether.nodes.driver.input.ScanResult;
import de.splatgames.aether.nodes.driver.input.ScannedUnit;
import de.splatgames.aether.xini.cli.diagnostic.XiniCliCodes;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Runs {@code xini format [--check] <files or directories>}.
 *
 * <p>Directories expand to the same {@code .xini} and {@code .ini} files that {@code check} sees, in its order. Each
 * file is formatted on its own: a file that cannot be read, decoded or written is reported and the others are still
 * formatted. A missing or unreadable input ends the run with status 3; an operand the command does not take, such as
 * a file outside the working directory or a named pipe, and a run that finds no file at all end it with status 2, as
 * {@code check} does, and 3 wins when both occur. The run is silent on success. With {@code --check} nothing is
 * written and every file that would change is reported. An interrupt of the running thread, which a program that
 * embeds the command line can send, is honoured between files and ends the run with status 130, unless an earlier
 * file already set a status that ranks above cancellation, such as 3 or 4. The command installs no signal handler:
 * a process that is interrupted from a terminal is ended by the Java runtime.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FormatCommand {

    /**
     * The command name shown in diagnostics.
     */
    @NotNull
    private static final String COMMAND = "format";

    /**
     * Prevents construction of the static command.
     *
     * @throws AssertionError always
     */
    private FormatCommand() {
        throw new AssertionError("no instances");
    }

    /**
     * Runs the command.
     *
     * @param args the arguments after {@code format}
     * @param out the standard output
     * @param err the standard error
     * @param working the working directory
     * @return the exit status
     * @throws NullPointerException if an argument is {@code null}
     * @throws UncheckedIOException if an output stream fails
     */
    @Blocking
    public static int run(@NotNull final List<String> args,
                          @NotNull final Appendable out,
                          @NotNull final Appendable err,
                          @NotNull final Path working) {
        Objects.requireNonNull(args, "args");
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(err, "err");
        final Path base = Objects.requireNonNull(working, "working").toAbsolutePath().normalize();
        try {
            boolean check = false;
            final List<Path> operands = new ArrayList<>();
            boolean options = true;
            for (final String argument : args) {
                if (options && ("--help".equals(argument) || "-h".equals(argument))) {
                    out.append(Usage.formatText());
                    return ExitStatus.SUCCESS.code();
                }
                if (options && "--check".equals(argument)) {
                    check = true;
                } else if (options && "--".equals(argument)) {
                    options = false;
                } else if (options && argument.startsWith("-")) {
                    err.append(FileFormatter.rendered(Diagnostic.builder(XiniCliCodes.UNKNOWN_OPTION,
                            XiniCliCodes.UNKNOWN_OPTION.message(Arg.code("option", CliText.shown(argument)),
                                    Arg.code("command", COMMAND))).build()));
                    return ExitStatus.USAGE.code();
                } else {
                    try {
                        operands.add(undotted(Path.of(argument), base));
                    } catch (final InvalidPathException _) {
                        err.append(FileFormatter.rendered(Diagnostic.builder(XiniCliCodes.READ_FAILED,
                                XiniCliCodes.READ_FAILED.message(Arg.code("file", CliText.shown(argument)),
                                        Arg.text("reason", "the name is not a valid path"))).build()));
                        return ExitStatus.UNREADABLE.code();
                    }
                }
            }
            if (operands.isEmpty()) {
                err.append(FileFormatter.rendered(Diagnostic.builder(XiniCliCodes.MISSING_OPERAND,
                        XiniCliCodes.MISSING_OPERAND.message(Arg.code("command", COMMAND),
                                Arg.text("what", "a file or directory"))).build()));
                return ExitStatus.USAGE.code();
            }
            return formatAll(operands, base, check, err, () -> { });
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Removes the {@code .} segments of a directory operand, so no message about a file below it shows one. A
     * {@code ..} segment stays, as it means something else behind a link.
     *
     * @param operand the operand as typed
     * @param base    the directory a relative operand resolves against
     * @return the operand, shortened only when it names a directory
     * @since 0.2.0
     */
    @Blocking
    @NotNull
    private static Path undotted(@NotNull final Path operand, @NotNull final Path base) {
        if (!Files.isDirectory(base.resolve(operand))) {
            return operand;
        }
        final Path root = operand.getRoot();
        Path clean = root == null ? Path.of("") : root;
        boolean first = true;
        for (final Path segment : operand) {
            if (first || !".".equals(segment.toString())) {
                clean = clean.resolve(segment);
            }
            first = false;
        }
        return clean;
    }

    /**
     * Expands the operands and formats every file.
     *
     * @param operands absolute files and directories
     * @param base the working directory
     * @param check whether to only check
     * @param err the standard error
     * @param afterFile run after each formatted file, before the next interrupt check
     * @return the exit status
     * @throws IOException if {@code err} fails
     */
    @Blocking
    static int formatAll(@NotNull final List<Path> operands,
                                 @NotNull final Path base,
                                 final boolean check,
                                 @NotNull final Appendable err,
                                 @NotNull final Runnable afterFile) throws IOException {
        final Cancellation cancellation = () -> Thread.currentThread().isInterrupted();
        if (Thread.interrupted()) {
            return ExitStatus.CANCELLED.code();
        }
        final ScanResult scan = InputScanner.extensions(".xini", ".ini").scan(operands, base);
        ExitStatus status = ExitStatus.SUCCESS;
        for (final Diagnostic diagnostic : scan.diagnostics()) {
            err.append(FileFormatter.rendered(diagnostic));
            if (diagnostic.severity() == Severity.ERROR) {
                status = status.worst(ScanStatuses.of(diagnostic));
            }
        }
        if (scan.units().isEmpty() && status == ExitStatus.SUCCESS) {
            err.append(FileFormatter.rendered(Diagnostic.builder(DriverCodes.NO_INPUT_FILES,
                    DriverCodes.NO_INPUT_FILES.template().bind()).build()));
            return ExitStatus.USAGE.code();
        }
        for (final ScannedUnit unit : scan.units()) {
            if (Thread.interrupted()) {
                return status.worst(ExitStatus.CANCELLED).code();
            }
            final FileFormatter.Outcome outcome;
            try {
                outcome = FileFormatter.format(unit.path(), base, check, cancellation);
            } catch (final CancelledException _) {
                Thread.interrupted();
                return status.worst(ExitStatus.CANCELLED).code();
            }
            err.append(outcome.report());
            if (outcome.status() == ExitStatus.CANCELLED) {
                Thread.interrupted();
                return status.worst(ExitStatus.CANCELLED).code();
            }
            status = status.worst(outcome.status());
            afterFile.run();
        }
        return status.code();
    }
}
