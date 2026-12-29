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
import de.splatgames.aether.nodes.source.SourceLimitException;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.XiniDiagnostic;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * Places facade diagnostics in synthetic source units that hold only the source lines the facade itself prints.
 *
 * <p>The driver renders a positioned diagnostic from the source unit its span points into; a span in the driver's own
 * unit of a file would let the human, short, JSON Lines and SARIF renderers print the raw line, secret values included.
 * Every presented file of a load therefore gets one synthetic root unit named by the caller, in practice the real
 * path of the file. Its
 * line {@code i} is the {@link XiniDiagnostic#sourceLine() source line} of a diagnostic on that line: the real line of
 * an ordinary load, the masked line of a load whose secrets the facade masks. Where the facade prints no source, the
 * line is a run of spaces as long as the largest column a diagnostic reports on it, and every other line is empty. The
 * renderers thus compute the facade's line and column and print no more of the file than the facade would.
 *
 * <p>Columns are Unicode code points, as in the facade; the span runs from the UTF-16 offset of the start column to
 * that of the exclusive end column, both clamped to their line end. An empty span covers one code point, or nothing at
 * the line end. A synthetic text declares a removed byte-order mark, so that SARIF omits the character offsets that
 * would not be offsets into the file.
 *
 * <p>SARIF counts columns in UTF-16 units, and the facade in code points. The real text of a file is therefore read
 * to learn how wide each code point is, and a line without a facade source line is made of spaces as many UTF-16
 * units wide as the real line up to the largest column reported on it. A facade line whose code points up to that
 * column are not as wide as those of the real line is replaced the same way. A masked line differs from the real one
 * from its first placeholder on only, where the facade reports no column but that of the placeholder itself, and its
 * number is that of the real line, also behind a secret that spans lines. The real text is never printed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ShownSources {

    /**
     * Removed-byte-order-mark length the synthetic texts declare.
     *
     * <p>A text that declares a removed mark is one whose offsets are not offsets into the file on disk, and the
     * SARIF writer then leaves out its character offsets. The synthetic texts are exactly such texts: they hold the
     * lines the facade prints, not the file.
     */
    private static final int SYNTHETIC_BOM = 3;

    /**
     * Synthetic lines of each presented file, keyed by the presented name.
     */
    @NotNull
    private final Map<String, Shown> files;

    /**
     * Maps a diagnostic to the name of its presented file.
     */
    @NotNull
    private final Function<XiniDiagnostic, String> names;

    /**
     * Stores the synthetic files of one load.
     *
     * @param files synthetic lines keyed by presented name
     * @param names maps a diagnostic to the name of its file
     */
    private ShownSources(@NotNull final Map<String, Shown> files,
                         @NotNull final Function<XiniDiagnostic, String> names) {
        this.files = files;
        this.names = names;
    }

    /**
     * Builds one synthetic root unit per presented file of the diagnostics.
     *
     * <p>A file whose synthetic text the source map refuses, because it would exceed a source limit, gets no unit; its
     * diagnostics are reported without a position.
     *
     * @param diagnostics facade diagnostics of one load, in facade order
     * @param sources the build's shared source map
     * @param cancellation token checked once per diagnostic
     * @return synthetic units of the load
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static ShownSources build(@NotNull final List<XiniDiagnostic> diagnostics,
                              @NotNull final SourceMap sources,
                              @NotNull final Cancellation cancellation) {
        return build(diagnostics, sources, cancellation, XiniDiagnostic::resource);
    }

    /**
     * Builds one synthetic root unit per file of the diagnostics, naming each file with a function.
     *
     * <p>The names are the keys: two diagnostics share a unit exactly when the function names their files alike. The
     * function must name by the full {@link XiniDiagnostic#resource() resource}, which is never cut.
     *
     * @param diagnostics facade diagnostics of one load, in facade order
     * @param sources the build's shared source map
     * @param cancellation token checked once per diagnostic
     * @param names the shown name of a diagnostic's file, or {@code null} for none
     * @return synthetic units of the load
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static ShownSources build(@NotNull final List<XiniDiagnostic> diagnostics,
                              @NotNull final SourceMap sources,
                              @NotNull final Cancellation cancellation,
                              @NotNull final Function<XiniDiagnostic, String> names) {
        return build(diagnostics, sources, cancellation, names, _ -> null);
    }

    /**
     * Builds one synthetic root unit per file of the diagnostics, widths taken from the real files.
     *
     * @param diagnostics facade diagnostics of one load, in facade order
     * @param sources the build's shared source map
     * @param cancellation token checked once per diagnostic
     * @param names the shown name of a diagnostic's file, or {@code null} for none
     * @param reals the real text of a diagnostic's file, or {@code null} when it cannot be read
     * @return synthetic units of the load
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static ShownSources build(@NotNull final List<XiniDiagnostic> diagnostics,
                              @NotNull final SourceMap sources,
                              @NotNull final Cancellation cancellation,
                              @NotNull final Function<XiniDiagnostic, String> names,
                              @NotNull final Function<XiniDiagnostic, String> reals) {
        Objects.requireNonNull(reals, "reals");
        Objects.requireNonNull(names, "names");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(cancellation, "cancellation");
        final Map<String, TreeMap<Integer, Integer>> widths = new LinkedHashMap<>();
        final Map<String, Map<Integer, String>> texts = new HashMap<>();
        final Map<String, String[]> realLines = new HashMap<>();
        final Set<String> asked = new HashSet<>();
        for (final XiniDiagnostic diagnostic : diagnostics) {
            cancellation.checkCancelled();
            final String file = names.apply(diagnostic);
            if (file == null || diagnostic.line() <= 0) {
                continue;
            }
            if (asked.add(file)) {
                final String real = reals.apply(diagnostic);
                if (real != null) {
                    realLines.put(file, linesOf(file, real));
                }
            }
            final TreeMap<Integer, Integer> fileWidths = widths.computeIfAbsent(file, _ -> new TreeMap<>());
            fileWidths.merge(diagnostic.line(), Math.max(diagnostic.column(), 1), Math::max);
            if (diagnostic.endLine() >= diagnostic.line()) {
                fileWidths.merge(diagnostic.endLine(), Math.max(diagnostic.endColumn() - 1, 1), Math::max);
            }
            final String line = diagnostic.sourceLine();
            if (line != null && line.indexOf('\n') < 0 && line.indexOf('\r') < 0) {
                texts.computeIfAbsent(file, _ -> new HashMap<>()).putIfAbsent(diagnostic.line(), line);
            }
        }
        final Map<String, Shown> files = new HashMap<>();
        for (final Map.Entry<String, TreeMap<Integer, Integer>> entry : widths.entrySet()) {
            cancellation.checkCancelled();
            final Shown shown = Shown.create(entry.getKey(), entry.getValue(),
                    texts.getOrDefault(entry.getKey(), Map.of()), realLines.get(entry.getKey()), sources);
            if (shown != null) {
                files.put(entry.getKey(), shown);
            }
        }
        return new ShownSources(files, names);
    }

    /**
     * Splits the real text of a file into its lines, as the facade counts them.
     *
     * @param name presented file name
     * @param text real text of the file
     * @return content of each line without its terminator
     */
    @NotNull
    private static String @NotNull [] linesOf(@NotNull final String name, @NotNull final String text) {
        final SourceText source = SourceText.of(name, text);
        final LineMap map = source.lines();
        final String[] lines = new String[map.lineCount()];
        for (int index = 0; index < lines.length; index++) {
            lines[index] = source.slice(map.lineStart(index), map.lineContentEnd(index));
        }
        return lines;
    }

    /**
     * Returns the span of one diagnostic in its synthetic unit.
     *
     * @param diagnostic a diagnostic of the load this value was built from
     * @return span of one code point at the diagnostic's column, or {@code null} for a locationless diagnostic or a
     *         file without a synthetic unit
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     */
    @Nullable
    Span span(@NotNull final XiniDiagnostic diagnostic) {
        Objects.requireNonNull(diagnostic, "diagnostic");
        final String file = this.names.apply(diagnostic);
        if (file == null || diagnostic.line() <= 0) {
            return null;
        }
        final Shown shown = this.files.get(file);
        return shown == null ? null : shown.span(diagnostic.line(), diagnostic.column(), diagnostic.endLine(),
                diagnostic.endColumn());
    }

    /**
     * Holds the synthetic unit of one presented file and the content of its lines.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Shown {

        /**
         * Synthetic root unit.
         */
        @NotNull
        private final SourceUnit unit;

        /**
         * UTF-16 offset of each line, index {@code 0} for line one.
         */
        private final int @NotNull [] starts;

        /**
         * Content of each line without its terminator, index {@code 0} for line one.
         */
        @NotNull
        private final String @NotNull [] lines;

        /**
         * Text whose code points the columns of each line count, index {@code 0} for line one: the real line when it
         * is known, else the content.
         */
        @NotNull
        private final String @NotNull [] bases;

        /**
         * Stores one synthetic file.
         *
         * @param unit synthetic root unit
         * @param starts UTF-16 offset of each line
         * @param lines content of each line
         * @param bases text whose code points the columns of each line count
         */
        private Shown(@NotNull final SourceUnit unit,
                      @NotNull final int @NotNull [] starts,
                      @NotNull final String @NotNull [] lines,
                      @NotNull final String @NotNull [] bases) {
            this.unit = unit;
            this.starts = starts;
            this.lines = lines;
            this.bases = bases;
        }

        /**
         * Creates the synthetic unit of one file.
         *
         * @param name presented file name
         * @param widths largest reported column per one-based line
         * @param texts facade source line per one-based line, where the facade prints one
         * @param real real lines of the file, or {@code null} when they are not known
         * @param sources the build's shared source map
         * @return synthetic file, or {@code null} when the source map refuses the text
         */
        @Nullable
        static Shown create(@NotNull final String name,
                            @NotNull final TreeMap<Integer, Integer> widths,
                            @NotNull final Map<Integer, String> texts,
                            @Nullable final String @Nullable [] real,
                            @NotNull final SourceMap sources) {
            final int count = widths.lastKey();
            final int[] starts = new int[count];
            final String[] lines = new String[count];
            final String[] bases = new String[count];
            final StringBuilder text = new StringBuilder();
            for (int index = 0; index < count; index++) {
                if (index > 0) {
                    text.append('\n');
                }
                starts[index] = text.length();
                final Integer width = widths.get(index + 1);
                final String facadeLine = texts.get(index + 1);
                final String realLine = real != null && index < real.length ? real[index] : null;
                final String line;
                final String base;
                final int points = width == null ? 0 : width;
                if (facadeLine != null && (realLine == null || sameWidths(facadeLine, realLine, points))) {
                    line = facadeLine;
                    base = facadeLine;
                } else if (realLine != null) {
                    line = " ".repeat(offsetOf(realLine, points));
                    base = realLine;
                } else {
                    line = width == null ? "" : " ".repeat(width);
                    base = line;
                }
                lines[index] = line;
                bases[index] = base;
                text.append(line);
            }
            try {
                return new Shown(sources.addRoot(SourceText.of(name, text.toString(), SYNTHETIC_BOM)), starts, lines,
                        bases);
            } catch (final SourceLimitException _) {
                return null;
            }
        }

        /**
         * Tells whether two texts have the same UTF-16 width at every code point a column of a line can reach.
         *
         * <p>Only the code points up to the largest reported column count: a masked line replaces each secret with a
         * placeholder of its own length, and the facade reports no column behind a placeholder.
         *
         * @param first first text
         * @param second second text
         * @param points number of leading code points that are compared
         * @return {@code true} when each of these code points of one is as many UTF-16 units wide as the one of the
         *         other, and both texts hold that many or end together
         */
        private static boolean sameWidths(@NotNull final String first, @NotNull final String second,
                                          final int points) {
            int one = 0;
            int two = 0;
            int count = 0;
            while (count < points && one < first.length() && two < second.length()) {
                final int width = Character.charCount(first.codePointAt(one));
                if (width != Character.charCount(second.codePointAt(two))) {
                    return false;
                }
                one += width;
                two += width;
                count++;
            }
            return count == points || one == first.length() && two == second.length();
        }

        /**
         * Returns the UTF-16 offset of a code-point count, clamped to the end of the text.
         *
         * @param text text whose code points are counted
         * @param points number of code points before the offset
         * @return UTF-16 offset of the code point, or the length of the text
         */
        private static int offsetOf(@NotNull final String text, final int points) {
            return text.offsetByCodePoints(0, Math.min(Math.max(points, 0), text.codePointCount(0, text.length())));
        }

        /**
         * Returns the span from one position to the exclusive end position.
         *
         * <p>An end before the start, or equal to it, gives the span of one code point at the start, or an empty span
         * at the line end, as the facade's rendering marks an empty span.
         *
         * @param line one-based start line, at most the number of synthetic lines
         * @param column one-based code-point start column; values past the line end are clamped to it
         * @param endLine one-based end line; values past the last line are clamped to it
         * @param endColumn one-based exclusive end column; values past the line end are clamped to it
         * @return the span
         */
        @NotNull
        Span span(final int line, final int column, final int endLine, final int endColumn) {
            final int start = this.offset(line, column);
            final int lastLine = Math.min(Math.max(endLine, line), this.lines.length);
            final int end = this.offset(lastLine, endColumn);
            if (end > start) {
                return this.unit.span(start, end);
            }
            final String base = this.bases[line - 1];
            final int inLine = start - this.starts[line - 1];
            final int length = inLine < base.length() && inLine < this.lines[line - 1].length()
                    ? Character.charCount(base.codePointAt(inLine)) : 0;
            return this.unit.span(start, start + Math.min(length, this.lines[line - 1].length() - inLine));
        }

        /**
         * Returns the offset of a code-point column, clamped to the line end.
         *
         * @param line one-based line
         * @param column one-based code-point column
         * @return UTF-16 offset in the synthetic text
         */
        private int offset(final int line, final int column) {
            final String content = this.lines[line - 1];
            return this.starts[line - 1] + Math.min(offsetOf(this.bases[line - 1], Math.max(column, 1) - 1),
                    content.length());
        }
    }
}
