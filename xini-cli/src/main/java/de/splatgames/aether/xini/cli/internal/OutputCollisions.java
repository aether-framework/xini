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
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.driver.cli.ParsedOptions;
import de.splatgames.aether.nodes.driver.cli.StandardOptions;
import de.splatgames.aether.nodes.driver.input.InputScanner;
import de.splatgames.aether.nodes.driver.input.ScanResult;
import de.splatgames.aether.nodes.driver.input.ScannedUnit;
import de.splatgames.aether.nodes.driver.input.SourceRoot;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import de.splatgames.aether.xini.cli.diagnostic.XiniCliCodes;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Finds the units of an export run whose outputs would have the same name, and the inputs the run would write over.
 *
 * <p>An export names each output after its unit with the extension of the format replaced, so {@code a.ini} and
 * {@code a.xini} both become {@code a.json}. The driver would report a second output of one path as an internal error,
 * after the first unit was already exported; the command line therefore scans the operands as the driver will and
 * refuses the run before it starts. The scan selects what the driver selects: the {@code .xini} and {@code .ini} files
 * of the operands, the {@code --include} patterns in place of that selection, the {@code --exclude} patterns on top,
 * and it leaves out what the driver leaves out of a directory operand: a file below a directory named
 * {@code .aether-nodes}, a file below the output directory when that lies strictly below the operand directory, and
 * the diagnostics file under the same rule. Output names are compared without regard to case, on every system, because
 * a case-insensitive file system maps names that differ only in case to one file.
 *
 * <p>A run also never writes where it reads: an input that lies in the output directory, or that an output file would
 * reach through a link, is reported, with every path resolved to its real location first.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class OutputCollisions {

    /**
     * Name of the framework's metadata directory, which the driver never selects from.
     */
    @NotNull
    private static final String METADATA = ".aether-nodes";

    /**
     * Prevents construction of the static scan holder.
     *
     * @throws AssertionError always
     */
    private OutputCollisions() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports every output path that two units of an export run map to, and an input the run would write over.
     *
     * <p>Each unit after the first that claims a path gets one {@code XINI7110}, naming the first unit, itself and the
     * output path below the output directory. The first selected input that lies in the output directory, or that an
     * existing output would reach through a link, gets one {@code XINI7112}. A scan the driver would refuse yields no
     * diagnostic here; the driver reports it.
     *
     * @param options parsed options of the export command
     * @param working absolute working directory
     * @return the findings in scan order, empty when every unit has an output of its own and none is overwritten
     * @throws NullPointerException if an argument is {@code null}
     */
    @Blocking
    @NotNull
    public static List<Diagnostic> find(@NotNull final ParsedOptions options, @NotNull final Path working) {
        Objects.requireNonNull(options, "options");
        final Path base = Objects.requireNonNull(working, "working").toAbsolutePath().normalize();
        final List<Path> operands = new ArrayList<>();
        final Path output;
        final Path diagnostics;
        try {
            for (final String operand : options.operands()) {
                operands.add(Path.of(operand));
            }
            output = base.resolve(options.get(StandardOptions.OUTPUT)).normalize();
            final Path configured = options.find(StandardOptions.DIAGNOSTICS_OUTPUT);
            diagnostics = configured == null ? null : base.resolve(configured).normalize();
        } catch (final InvalidPathException _) {
            return List.of();
        }
        final ScanResult scan = scanner(options).scan(operands, base);
        if (scan.hasErrors()) {
            return List.of();
        }
        final Map<String, Path> roots = new HashMap<>();
        for (final SourceRoot root : scan.roots()) {
            roots.put(root.id(), (root.directory().isAbsolute() ? root.directory() : base.resolve(root.directory()))
                    .normalize());
        }
        final ExportFormat format = options.get(XiniDriver.FORMAT);
        final Map<String, ScannedUnit> claimed = new HashMap<>();
        final Map<Path, ScannedUnit> inputs = new LinkedHashMap<>();
        final List<Diagnostic> findings = new ArrayList<>();
        for (final ScannedUnit unit : scan.units()) {
            final Path file = unit.path().toAbsolutePath().normalize();
            final Path root = roots.get(unit.id().root());
            if (!".".equals(unit.id().root()) && (root == null || reserved(root, file, output, diagnostics))) {
                continue;
            }
            inputs.putIfAbsent(real(file), unit);
            final String target = OutputPath.of(unit.id()).withExtension(format.extension()).value();
            final ScannedUnit first = claimed.putIfAbsent(target.toLowerCase(Locale.ROOT), unit);
            if (first != null) {
                findings.add(Diagnostic.builder(XiniCliCodes.OUTPUT_COLLISION,
                        XiniCliCodes.OUTPUT_COLLISION.message(Arg.code("first", shown(first.path(), base)),
                                Arg.code("second", shown(unit.path(), base)),
                                Arg.code("output", CliText.clean(target)))).build());
            }
        }
        final Path realOutput = real(output);
        for (final Map.Entry<Path, ScannedUnit> input : inputs.entrySet()) {
            if (input.getKey().startsWith(realOutput)
                    || written(realOutput, input.getValue(), format, input.getKey())) {
                findings.add(Diagnostic.builder(XiniCliCodes.INPUT_IN_OUTPUT,
                        XiniCliCodes.INPUT_IN_OUTPUT.message(Arg.code("input", shown(input.getValue().path(), base)),
                                Arg.code("directory", shown(output, base)))).build());
                break;
            }
        }
        return findings;
    }

    /**
     * Tells whether the output of a unit exists and is a link to the unit's own file.
     *
     * @param realOutput real path of the output directory
     * @param unit the unit
     * @param format the export format
     * @param realInput real path of the unit's file
     * @return {@code true} when the real path of the unit's output is the real path of an input
     */
    private static boolean written(@NotNull final Path realOutput,
                                   @NotNull final ScannedUnit unit,
                                   @NotNull final ExportFormat format,
                                   @NotNull final Path realInput) {
        try {
            final String target = OutputPath.of(unit.id()).withExtension(format.extension()).value();
            return real(realOutput.resolve(target)).equals(realInput);
        } catch (final InvalidPathException _) {
            return false;
        }
    }

    /**
     * Applies the driver's rule for what a directory operand does not select.
     *
     * @param root absolute normalized operand directory
     * @param file absolute normalized candidate
     * @param output absolute normalized output directory
     * @param diagnostics absolute normalized diagnostics file, or {@code null}
     * @return {@code true} when a segment of the path below the operand directory is {@code .aether-nodes}, or the
     *         path lies at or below the output directory or the diagnostics file and that lies strictly below the
     *         operand directory
     */
    private static boolean reserved(@NotNull final Path root,
                                    @NotNull final Path file,
                                    @NotNull final Path output,
                                    @Nullable final Path diagnostics) {
        if (file.startsWith(root)) {
            for (final Path segment : root.relativize(file)) {
                if (METADATA.equals(segment.toString())) {
                    return true;
                }
            }
        }
        return atOrBelow(file, output, root) || (diagnostics != null && atOrBelow(file, diagnostics, root));
    }

    /**
     * Tells whether a candidate lies at or below a run-owned path that is itself strictly below the operand directory.
     *
     * @param candidate absolute normalized candidate
     * @param owned absolute normalized run-owned path
     * @param root absolute normalized operand directory
     * @return the driver's reserved-target rule
     */
    private static boolean atOrBelow(@NotNull final Path candidate,
                                     @NotNull final Path owned,
                                     @NotNull final Path root) {
        return owned.startsWith(root) && !owned.equals(root) && candidate.startsWith(owned);
    }

    /**
     * Resolves a path to its real location as far as it exists.
     *
     * @param path absolute normalized path
     * @return the real path of its longest existing ancestor with the rest appended, or the path itself when no
     *         ancestor can be resolved
     */
    @NotNull
    private static Path real(@NotNull final Path path) {
        Path existing = path;
        while (existing != null && !Files.exists(existing)) {
            existing = existing.getParent();
        }
        if (existing == null) {
            return path;
        }
        try {
            return existing.toRealPath().resolve(existing.relativize(path)).normalize();
        } catch (final IOException _) {
            return path;
        }
    }

    /**
     * Builds the scanner the driver uses for the parsed options.
     *
     * @param options parsed options of the export command
     * @return the extension scanner, or a glob scanner when {@code --include} replaces the selection, with the
     *         {@code --exclude} patterns appended
     */
    @NotNull
    private static InputScanner scanner(@NotNull final ParsedOptions options) {
        final InputScanner extensions = InputScanner.extensions(".xini", ".ini");
        final List<String> includes = options.getAll(StandardOptions.INCLUDE);
        final InputScanner included = includes.isEmpty() ? extensions
                : InputScanner.globs(includes, extensions.excludes())
                        .withGlobOptions(extensions.globOptions())
                        .withMaxUnits(extensions.maxUnits());
        final List<String> excludes = options.getAll(StandardOptions.EXCLUDE);
        return excludes.isEmpty() ? included : included.withExcludes(excludes);
    }

    /**
     * Returns the name of a unit's file as a report shows it.
     *
     * @param file the unit's file
     * @param base absolute normalized working directory
     * @return the path relative to the working directory, or the absolute path outside it, with control and format
     *         characters replaced
     */
    @NotNull
    private static String shown(@NotNull final Path file, @NotNull final Path base) {
        return CliText.clean(FileFormatter.shownName(file, base));
    }
}
