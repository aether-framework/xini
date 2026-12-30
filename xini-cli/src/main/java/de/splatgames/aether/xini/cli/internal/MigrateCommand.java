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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.cli.diagnostic.XiniCliCodes;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.source.OriginKind;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.store.io.AtomicFileWriter;
import de.splatgames.aether.xini.store.io.WriteOutcome;
import de.splatgames.aether.xini.store.io.XiniFileStore;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Runs {@code xini migrate}: rewrites one INI file into a XINI-level file with the same model.
 *
 * <p>The command reads the file, at most the facade's file size limit, decodes it as UTF-8 with an optional
 * byte-order mark, and hands the text to the migration. The result is written as UTF-8 through an atomic replace,
 * with a UTF-8 byte-order mark exactly when the input had one, beside the input with {@code .ini} replaced by
 * {@code .xini} unless {@code -o} names another target, where {@code -o -} writes the result to standard output
 * without a byte-order mark, because a mark in front of piped text breaks the tools that read it. The
 * extension is matched without regard to case, an option takes its value after a space or after {@code =}, and the
 * operand {@code -} is a usage error because standard input is not read.
 * An existing target is replaced only with {@code --force}.
 * Every file name it prints is relative to the working directory, with control and format characters replaced.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MigrateCommand {

    /**
     * Command name used in messages.
     */
    @NotNull
    private static final String COMMAND = "migrate";

    /**
     * Option that selects the profile.
     */
    @NotNull
    private static final String PROFILE = "--profile";

    /**
     * The UTF-8 byte-order mark.
     */
    private static final byte @NotNull [] UTF_8_MARK = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    /**
     * Prevents construction of the static command.
     *
     * @throws AssertionError always
     */
    private MigrateCommand() {
        throw new AssertionError("no instances");
    }

    /**
     * Runs the command.
     *
     * @param args    the arguments behind {@code migrate}
     * @param out     standard output, which receives the usage text and the result of {@code -o -}
     * @param err     standard error, which receives every diagnostic
     * @param working the working directory against which operands resolve
     * @return {@code 0} migrated, {@code 1} refused, {@code 2} usage, also an operand that is a directory or not a
     *         regular file, {@code 3} missing, unreadable or unwritable file,
     *         {@code 4} internal error, {@code 5} a file that does not load at INI level, {@code 130} cancelled
     * @throws NullPointerException if an argument is {@code null}
     * @throws UncheckedIOException if a stream fails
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
            XiniProfile profile = XiniProfile.INI_1;
            String output = null;
            boolean force = false;
            boolean options = true;
            final List<String> operands = new ArrayList<>();
            int index = 0;
            while (index < args.size()) {
                String argument = args.get(index);
                index++;
                String attached = null;
                if (options && argument.startsWith("--")) {
                    final int equals = argument.indexOf('=');
                    if (equals > 2) {
                        attached = argument.substring(equals + 1);
                        argument = argument.substring(0, equals);
                    }
                }
                if ("-".equals(argument)) {
                    return usage(err, XiniCliCodes.MISSING_OPERAND.message(Arg.code("command", COMMAND),
                            Arg.text("what", "a file; standard input (`-`) is not read")),
                            XiniCliCodes.MISSING_OPERAND);
                } else if (!options || !argument.startsWith("-")) {
                    operands.add(argument);
                } else if (attached == null && ("--help".equals(argument) || "-h".equals(argument))) {
                    out.append(Usage.migrateText());
                    return ExitStatus.SUCCESS.code();
                } else if ("--".equals(argument)) {
                    options = false;
                } else if (attached == null && "--force".equals(argument)) {
                    force = true;
                } else if (PROFILE.equals(argument) || "-o".equals(argument) || "--output".equals(argument)) {
                    if (attached == null && index >= args.size()) {
                        return usage(err, XiniCliCodes.MISSING_OPERAND.message(Arg.code("command", COMMAND),
                                Arg.text("what", "a value after `" + argument + "`")), XiniCliCodes.MISSING_OPERAND);
                    }
                    final String value = attached != null ? attached : args.get(index);
                    if (attached == null) {
                        index++;
                    }
                    if ("-o".equals(argument) || "--output".equals(argument)) {
                        output = value;
                    } else {
                        profile = profile(value);
                        if (profile == null) {
                            return usage(err, XiniCliCodes.BAD_OPTION_VALUE.message(Arg.code("option", PROFILE),
                                    Arg.code("value", CliText.shown(value)),
                                    Arg.text("expected", "`ini-1`, `windows` or `configparser`")),
                                    XiniCliCodes.BAD_OPTION_VALUE);
                        }
                    }
                } else {
                    return usage(err, XiniCliCodes.UNKNOWN_OPTION.message(
                            Arg.code("option", CliText.shown(argument)), Arg.code("command", COMMAND)),
                            XiniCliCodes.UNKNOWN_OPTION);
                }
            }
            if (operands.size() != 1) {
                return usage(err, XiniCliCodes.MISSING_OPERAND.message(Arg.code("command", COMMAND),
                        Arg.text("what", "exactly one file")), XiniCliCodes.MISSING_OPERAND);
            }
            final Path file;
            final Path target;
            try {
                file = base.resolve(operands.getFirst());
                target = output == null ? defaultTarget(file) : base.resolve("-".equals(output) ? "stdout" : output);
            } catch (final InvalidPathException _) {
                err.append(FileFormatter.rendered(Diagnostic.builder(XiniCliCodes.READ_FAILED,
                        XiniCliCodes.READ_FAILED.message(Arg.code("file", CliText.shown(operands.getFirst())),
                                Arg.text("reason", "the name is not a valid path"))).build()));
                return ExitStatus.UNREADABLE.code();
            }
            return migrate(file, target, base, profile, force, "-".equals(output), out, err);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Reads, migrates and writes one file.
     *
     * @param file    the input
     * @param target  the file to write
     * @param base    the normalized working directory
     * @param profile the profile the input was written for
     * @param force   whether an existing target is replaced
     * @param console whether the result goes to standard output instead of the target
     * @param out     standard output
     * @param err     standard error
     * @return the exit status
     * @throws IOException if {@code err} or {@code out} fails
     */
    @Blocking
    private static int migrate(@NotNull final Path file,
                               @NotNull final Path target,
                               @NotNull final Path base,
                               @NotNull final XiniProfile profile,
                               final boolean force,
                               final boolean console,
                               @NotNull final Appendable out,
                               @NotNull final Appendable err) throws IOException {
        final String name = CliText.clean(FileFormatter.shownName(file, base));
        final String targetName = CliText.clean(FileFormatter.shownName(target, base));
        if (Thread.interrupted()) {
            return ExitStatus.CANCELLED.code();
        }
        if (Files.isDirectory(file)) {
            return usage(err, XiniCliCodes.MISSING_OPERAND.message(Arg.code("command", COMMAND),
                    Arg.text("what", "exactly one file")), XiniCliCodes.MISSING_OPERAND);
        }
        final long limit = XiniLimits.defaults().maxFileBytes();
        final byte[] bytes;
        if (Files.exists(file) && !Files.isRegularFile(file)) {
            // opening a named pipe without a writer would block for ever
            return usage(err, XiniCliCodes.MISSING_OPERAND.message(Arg.code("command", COMMAND),
                    Arg.text("what", "a regular file, not a pipe, a device or another special file")),
                    XiniCliCodes.MISSING_OPERAND);
        }
        try (InputStream input = Files.newInputStream(file)) {
            bytes = input.readNBytes((int) Math.min(Integer.MAX_VALUE - 8L, limit + 1L));
        } catch (final IOException exception) {
            return fail(err, XiniCliCodes.READ_FAILED, name, FileFormatter.readReason(exception));
        }
        final LoadResult decoded = bytes.length > limit
                ? null : XiniResolvers.decoder(StandardCharsets.UTF_8, limit).decode(name, bytes);
        if (!(decoded instanceof final LoadResult.Loaded loaded) || loaded.replacedMalformedInput()) {
            final Path parent = file.getParent();
            err.append(FileFormatter.shortForm(Xini.loader().level(XiniLevel.INI).profile(profile)
                    .root(parent == null ? file : parent).scripts(ScriptMode.DENY).tryLoad(file).diagnostics(),
                    _ -> name));
            return refused(err, XiniCliCodes.NOT_INI, name, profile);
        }
        final XiniFileImage image = XiniFileImage.ofBytes(ResourceId.file(file), OriginKind.FILE, bytes, loaded);
        final Migration.Migrated migrated;
        try {
            migrated = Migration.migrate(image.text().asString(), profile,
                    () -> Thread.currentThread().isInterrupted());
        } catch (final CancelledException _) {
            Thread.interrupted();
            return ExitStatus.CANCELLED.code();
        }
        return switch (migrated) {
            case Migration.Refused refusal -> switch (refusal.code()) {
                case ALREADY_XINI -> refused(err, XiniCliCodes.ALREADY_XINI, name, profile);
                case NOT_INI -> {
                    err.append(FileFormatter.shortForm(refusal.causes(), _ -> name));
                    yield refused(err, XiniCliCodes.NOT_INI, name, profile);
                }
                default -> {
                    err.append(FileFormatter.rendered(Diagnostic.builder(XiniCliCodes.MIGRATION_MISMATCH,
                            XiniCliCodes.MIGRATION_MISMATCH.message(Arg.code("file", name),
                                    Arg.code("path", CliText.shown(refusal.path())))).build()));
                    yield ExitStatus.INTERNAL_ERROR.code();
                }
            };
            case Migration.Text text when console -> {
                out.append(text.xini());
                yield ExitStatus.SUCCESS.code();
            }
            case Migration.Text text -> {
                final boolean input;
                try {
                    input = isInput(file, target);
                } catch (final IOException exception) {
                    yield fail(err, XiniCliCodes.WRITE_FAILED, targetName, FileFormatter.readReason(exception));
                }
                if (input) {
                    err.append(FileFormatter.rendered(Diagnostic.builder(XiniCliCodes.TARGET_IS_INPUT,
                            XiniCliCodes.TARGET_IS_INPUT.message(Arg.code("file", targetName))).build()));
                    yield ExitStatus.FINDINGS.code();
                }
                yield write(target, targetName, text.xini(), image.mark().length > 0, force, err);
            }
        };
    }

    /**
     * Writes the migrated text unless the target exists and may not be replaced.
     *
     * @param target the file to write
     * @param name   its shown name
     * @param text   the migrated text
     * @param mark   whether a UTF-8 byte-order mark goes in front
     * @param force  whether an existing target is replaced
     * @param err    standard error
     * @return the exit status
     * @throws IOException if {@code err} fails
     */
    @Blocking
    private static int write(@NotNull final Path target,
                             @NotNull final String name,
                             @NotNull final String text,
                             final boolean mark,
                             final boolean force,
                             @NotNull final Appendable err) throws IOException {
        if (!force && Files.exists(target)) {
            err.append(FileFormatter.rendered(Diagnostic.builder(XiniCliCodes.TARGET_EXISTS,
                    XiniCliCodes.TARGET_EXISTS.message(Arg.code("file", name))).build()));
            return ExitStatus.FINDINGS.code();
        }
        final byte[] body = text.getBytes(StandardCharsets.UTF_8);
        final byte[] prefix = mark ? UTF_8_MARK : new byte[0];
        final byte[] bytes = new byte[prefix.length + body.length];
        System.arraycopy(prefix, 0, bytes, 0, prefix.length);
        System.arraycopy(body, 0, bytes, prefix.length, body.length);
        final WriteOutcome outcome = AtomicFileWriter.of(XiniFileStore.disk()).write(target, bytes);
        if (outcome.isWritten()) {
            return ExitStatus.SUCCESS.code();
        }
        if (outcome.failure() == WriteOutcome.Failure.CANCELLED) {
            Thread.interrupted();
            return ExitStatus.CANCELLED.code();
        }
        final String reason = outcome.reason();
        return fail(err, XiniCliCodes.WRITE_FAILED, name, reason == null ? "the write failed" : reason);
    }

    /**
     * Reports whether writing the target would replace the input, directly or through a link.
     *
     * <p>A target whose name leads through a directory that does not exist, as {@code sub/../app.ini} without
     * {@code sub}, names no file for the file system. It is compared without its {@code .} and {@code ..} segments
     * then, so the user is told that the target is the input and not that a file cannot be written. A target that
     * exists is compared as the file system resolves it, because {@code ..} behind a link leads elsewhere.
     *
     * @param file the input, which exists
     * @param target the target
     * @return whether both name one file
     * @throws IOException if the files cannot be compared
     * @since 0.2.0
     */
    @Blocking
    private static boolean isInput(@NotNull final Path file, @NotNull final Path target) throws IOException {
        if (Files.exists(target)) {
            return Files.isSameFile(file, target);
        }
        final Path plain = target.normalize();
        return !plain.equals(target) && Files.exists(plain) && Files.isSameFile(file, plain);
    }

    /**
     * Derives the default target: the input with {@code .ini} replaced by {@code .xini}, or with {@code .xini}
     * appended when its name does not end in {@code .ini}.
     *
     * @param file the input
     * @return the target beside it
     */
    @NotNull
    private static Path defaultTarget(@NotNull final Path file) {
        final Path fileName = file.getFileName();
        final String name = fileName == null ? "" : fileName.toString();
        final String stem = name.toLowerCase(Locale.ROOT).endsWith(".ini") && name.length() > ".ini".length()
                ? name.substring(0, name.length() - ".ini".length()) : name;
        return file.resolveSibling(name.toLowerCase(Locale.ROOT).endsWith(".xini")
                ? name.substring(0, name.length() - ".xini".length()) + ".migrated.xini"
                : stem + ".xini");
    }

    /**
     * Finds the profile with an identifier.
     *
     * @param id the identifier as typed
     * @return the profile, or {@code null} when no profile has that identifier
     */
    @Nullable
    private static XiniProfile profile(@NotNull final String id) {
        for (final XiniProfile profile : XiniProfile.values()) {
            if (profile.id().equals(id)) {
                return profile;
            }
        }
        return null;
    }

    /**
     * Prints a usage error.
     *
     * @param err     standard error
     * @param message the formatted message
     * @param code    the code
     * @return {@code 2}
     * @throws IOException if {@code err} fails
     */
    private static int usage(@NotNull final Appendable err,
                             @NotNull final Message message,
                             @NotNull final XiniCliCodes code) throws IOException {
        err.append(FileFormatter.rendered(Diagnostic.builder(code, message).build()));
        return ExitStatus.USAGE.code();
    }

    /**
     * Prints a refusal that names the input.
     *
     * @param err     standard error
     * @param code    {@link XiniCliCodes#ALREADY_XINI} or {@link XiniCliCodes#NOT_INI}
     * @param name    the shown name of the input
     * @param profile the profile
     * @return {@code 5} for {@link XiniCliCodes#NOT_INI}, whose file has errors, otherwise {@code 1}
     * @throws IOException if {@code err} fails
     */
    private static int refused(@NotNull final Appendable err,
                               @NotNull final XiniCliCodes code,
                               @NotNull final String name,
                               @NotNull final XiniProfile profile) throws IOException {
        final Message message = code == XiniCliCodes.NOT_INI
                ? code.message(Arg.code("file", name), Arg.code("profile", profile.id()))
                : code.message(Arg.code("file", name));
        err.append(FileFormatter.rendered(Diagnostic.builder(code, message).build()));
        return (code == XiniCliCodes.NOT_INI ? ExitStatus.INPUT_ERRORS : ExitStatus.FINDINGS).code();
    }

    /**
     * Prints a failed read or write.
     *
     * @param err    standard error
     * @param code   {@link XiniCliCodes#READ_FAILED} or {@link XiniCliCodes#WRITE_FAILED}
     * @param name   the shown file name
     * @param reason the reason, free of paths
     * @return {@code 3}
     * @throws IOException if {@code err} fails
     */
    private static int fail(@NotNull final Appendable err,
                            @NotNull final XiniCliCodes code,
                            @NotNull final String name,
                            @NotNull final String reason) throws IOException {
        err.append(FileFormatter.rendered(Diagnostic.builder(code, code.message(Arg.code("file", name),
                Arg.text("reason", reason))).build()));
        return ExitStatus.UNREADABLE.code();
    }
}
