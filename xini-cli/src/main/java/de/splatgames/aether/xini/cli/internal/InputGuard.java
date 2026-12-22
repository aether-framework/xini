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
import de.splatgames.aether.nodes.driver.cli.ArgumentFileExpander;
import de.splatgames.aether.nodes.driver.cli.ExpandedArguments;
import de.splatgames.aether.nodes.driver.cli.OptionSet;
import de.splatgames.aether.nodes.driver.cli.ParseOutcome;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.host.XiniHost;
import de.splatgames.aether.xini.model.header.ScriptMode;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Keeps units that are not valid UTF-8 away from the driver, which would quote the offending byte.
 *
 * <p>The driver reads every unit strictly and reports a malformed one with the offset and value of the first bad byte,
 * in every output format and in the fingerprints of its SARIF log. In a file that holds a secret that byte can be a
 * byte of the secret. The units of a command line are therefore checked before the driver runs. What the facade
 * reports for a malformed unit names the problem and no byte; that is printed, and the unit is withheld from the
 * driver, which still checks every other unit of the run: a file operand is removed from the arguments, a file found
 * below a directory operand is excluded by a glob anchored at that directory. A valid file of another directory
 * operand that the glob would also exclude is handed to the driver as a file operand of its own.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class InputGuard {

    /**
     * Most files a directory operand is searched for malformed units.
     */
    private static final int SEARCH_LIMIT = 100_000;

    /**
     * Prevents construction of the static guard holder.
     *
     * @throws AssertionError always
     */
    private InputGuard() {
        throw new AssertionError("no instances");
    }

    /**
     * The outcome of the guard: whether a malformed unit was reported, and what is left for the driver.
     *
     * @param reported whether at least one malformed unit was reported
     * @param arguments the arguments the driver runs with, or {@code null} when no unit is left to check
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Guarded(boolean reported, @Nullable List<String> arguments) {

        /**
         * Copies the arguments.
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Guarded {
            arguments = arguments == null ? null : List.copyOf(arguments);
        }
    }

    /**
     * Finds the units of a command line that are not valid UTF-8, reports them through the facade and withholds them.
     *
     * <p>An operand that is a file is checked whatever its name; one that is a directory contributes the {@code .xini}
     * and {@code .ini} files below it. Operands that cannot be read are left to the driver.
     *
     * @param options the options of the command, which tell operands from option values
     * @param driverArguments the arguments the driver would receive
     * @param working absolute working directory
     * @param err destination of the report
     * @return the arguments unchanged when no unit is malformed, else the report flag and the arguments without the
     *         malformed units
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if the report cannot be written
     */
    @Blocking
    @NotNull
    public static Guarded check(@NotNull final OptionSet options,
                                @NotNull final List<String> driverArguments,
                                @NotNull final Path working,
                                @NotNull final Appendable err) throws IOException {
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(driverArguments, "driverArguments");
        Objects.requireNonNull(working, "working");
        Objects.requireNonNull(err, "err");
        final ExpandedArguments expanded = ArgumentFileExpander.expand(driverArguments, working, Map.of(), null,
                Cancellation.NONE);
        if (!(options.parse(expanded) instanceof final ParseOutcome.Parsed parsed)) {
            return new Guarded(false, driverArguments);
        }
        final List<String> texts = parsed.options().operands();
        final List<Operand> operands = new ArrayList<>(texts.size());
        final Set<Path> withheld = new LinkedHashSet<>();
        for (final String text : texts) {
            final Operand operand = operand(text, working);
            operands.add(operand);
            for (final Path file : operand.files()) {
                if (!valid(file)) {
                    withheld.add(file);
                }
            }
        }
        if (withheld.isEmpty()) {
            return new Guarded(false, driverArguments);
        }
        for (final Path file : withheld) {
            final Path parent = file.getParent();
            final List<XiniDiagnostic> diagnostics = Xini.loader().root(parent == null ? working : parent)
                    .scripts(ScriptMode.DENY).tryLoad(file).diagnostics();
            for (final XiniDiagnostic diagnostic : diagnostics) {
                err.append(diagnostic.render()).append('\n');
            }
            final String note = XiniHost.closingNote(diagnostics);
            if (note != null) {
                err.append("note: ").append(note).append('\n');
            }
        }
        return new Guarded(true, rewritten(options, expanded.arguments(), texts, operands, withheld));
    }

    /**
     * Describes one operand of the command line.
     *
     * @param text the operand as typed
     * @param directory {@code true} for a directory operand
     * @param base absolute normalized path of the operand, or {@code null} when it names no readable file or directory
     * @param files absolute normalized unit files of the operand: the file itself, or the files found below it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Operand(@NotNull String text,
                           boolean directory,
                           @Nullable Path base,
                           @NotNull List<Path> files) {
    }

    /**
     * Resolves one operand.
     *
     * @param text operand as typed
     * @param working absolute working directory
     * @return its description
     */
    @NotNull
    private static Operand operand(@NotNull final String text, @NotNull final Path working) {
        final Path path;
        try {
            path = working.resolve(text).toAbsolutePath().normalize();
        } catch (final InvalidPathException _) {
            return new Operand(text, false, null, List.of());
        }
        if (Files.isRegularFile(path)) {
            return new Operand(text, false, path, List.of(path));
        }
        if (Files.isDirectory(path)) {
            return new Operand(text, true, path, listed(path));
        }
        return new Operand(text, false, null, List.of());
    }

    /**
     * Builds the driver arguments without the withheld units.
     *
     * @param options the options of the command
     * @param tokens the expanded arguments
     * @param texts operands as typed, in order
     * @param operands the described operands, in order
     * @param withheld absolute, normalized malformed files
     * @return the arguments for the driver, or {@code null} when no unit is left or a malformed file operand cannot be
     *         taken out of the arguments, so that the driver never reads it
     */
    @Nullable
    private static List<String> rewritten(@NotNull final OptionSet options,
                                          @NotNull final List<String> tokens,
                                          @NotNull final List<String> texts,
                                          @NotNull final List<Operand> operands,
                                          @NotNull final Set<Path> withheld) {
        List<String> current = tokens;
        final List<String> left = new ArrayList<>(texts);
        final List<String> usable = new ArrayList<>(texts);
        final List<String> extra = new ArrayList<>();
        final List<String> rescued = new ArrayList<>();
        for (final Operand operand : operands) {
            if (!operand.directory() && operand.base() != null && withheld.contains(operand.base())) {
                final List<String> without = withoutOperand(options, current, left, operand.text());
                if (without == null) {
                    return null;
                }
                current = without;
                left.remove(operand.text());
                usable.remove(operand.text());
                continue;
            }
            if (!operand.directory() || operand.base() == null) {
                continue;
            }
            if (withheld.containsAll(operand.files())) {
                usable.remove(operand.text());
            }
            for (final Path file : operand.files()) {
                if (!withheld.contains(file)) {
                    continue;
                }
                final Path relative = operand.base().relativize(file);
                extra.add("--exclude");
                extra.add(glob(relative));
                for (final Operand other : operands) {
                    if (other == operand || !other.directory() || other.base() == null) {
                        continue;
                    }
                    final Path twin = other.base().resolve(relative);
                    if (!withheld.contains(twin) && Files.isRegularFile(twin)) {
                        rescued.add(twin.toString());
                    }
                }
            }
        }
        if (usable.isEmpty() && rescued.isEmpty()) {
            return null;
        }
        final List<String> result = new ArrayList<>(current);
        result.addAll(extra);
        result.addAll(rescued);
        return result;
    }

    /**
     * Removes one operand from the argument tokens.
     *
     * <p>A token equal to the operand is removed only when the arguments then still parse and have exactly the operands
     * that remain, which keeps the value of an option from being taken for the operand.
     *
     * @param options the options of the command
     * @param tokens expanded arguments
     * @param operands the operands the tokens carry
     * @param text the operand to remove
     * @return the tokens without the operand, or {@code null} when no token can be removed that way
     */
    @Nullable
    private static List<String> withoutOperand(@NotNull final OptionSet options,
                                               @NotNull final List<String> tokens,
                                               @NotNull final List<String> operands,
                                               @NotNull final String text) {
        final List<String> expected = new ArrayList<>(operands);
        expected.remove(text);
        for (int index = 0; index < tokens.size(); index++) {
            if (!tokens.get(index).equals(text)) {
                continue;
            }
            final List<String> candidate = new ArrayList<>(tokens);
            candidate.remove(index);
            if (options.parse(ExpandedArguments.of(candidate)) instanceof final ParseOutcome.Parsed parsed
                    && parsed.options().operands().equals(expected)) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * Builds a glob that matches exactly one relative path.
     *
     * @param relative path below the root of the directory operand
     * @return the glob, with every character the glob grammar knows escaped
     */
    @NotNull
    private static String glob(@NotNull final Path relative) {
        final StringBuilder glob = new StringBuilder();
        for (final Path segment : relative) {
            if (!glob.isEmpty()) {
                glob.append('/');
            }
            final String name = segment.toString();
            for (int index = 0; index < name.length(); index++) {
                final char character = name.charAt(index);
                if ("\\*?[]{},!^".indexOf(character) >= 0) {
                    glob.append('\\');
                }
                glob.append(character);
            }
        }
        return glob.toString();
    }

    /**
     * Lists the unit files below a directory.
     *
     * @param directory directory operand
     * @return its {@code .xini} and {@code .ini} files, at most {@value #SEARCH_LIMIT}
     */
    @NotNull
    private static List<Path> listed(@NotNull final Path directory) {
        final List<Path> files = new ArrayList<>();
        try {
            Files.walkFileTree(directory, new SimpleFileVisitor<>() {
                @Override
                @NotNull
                public FileVisitResult visitFile(@NotNull final Path file,
                                                 @NotNull final BasicFileAttributes attributes) {
                    final String name = file.getFileName().toString();
                    if (name.endsWith(".xini") || name.endsWith(".ini")) {
                        files.add(file.toAbsolutePath().normalize());
                    }
                    return files.size() >= SEARCH_LIMIT ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
                }

                @Override
                @NotNull
                public FileVisitResult visitFileFailed(@NotNull final Path file,
                                                       @NotNull final IOException exception) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (final IOException _) {
            // The driver reports what it cannot read; the guard checks the files it can list.
        }
        return files;
    }

    /**
     * Tells whether a file is valid UTF-8.
     *
     * @param file file to read
     * @return {@code false} only when the file is readable and holds a malformed or unmappable sequence
     */
    private static boolean valid(@NotNull final Path file) {
        final CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        final char[] buffer = new char[8192];
        try (InputStream stream = Files.newInputStream(file);
             Reader reader = new InputStreamReader(stream, decoder)) {
            while (reader.read(buffer) >= 0) {
                // The decoder reports the first bad sequence; the text itself is not kept.
            }
            return true;
        } catch (final java.nio.charset.CharacterCodingException _) {
            return false;
        } catch (final IOException _) {
            return true;
        }
    }
}
