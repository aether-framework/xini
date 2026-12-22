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

package de.splatgames.aether.xini.internal.render;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.render.DiagnosticRenderer;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.secret.MaskedLine;
import de.splatgames.aether.xini.model.secret.SecretJudge;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Renders the messages that keep their text in a shortened load, each above its masked line.
 *
 * <p>The renderer reads from files that hold the masked lines and nothing else: every other line is empty, so no text
 * of the real file can get into an excerpt. A masked line can be shorter or longer than the real one, so the column in
 * the header is put in afterwards.
 *
 * <h2>Thread safety</h2>
 * Immutable.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class MaskedExcerpts {

    /**
     * Stands in front of the position in the header of an excerpt.
     */
    @NotNull
    private static final String ARROW = "--> ";

    /**
     * Files with the masked lines.
     */
    @NotNull
    private final SourceMap sources;

    /**
     * Marked names in {@link #sources}, by the position of their diagnostic in the real files.
     */
    @NotNull
    private final Map<Span, Span> names;

    /**
     * Stores the files.
     *
     * @param sources files with the masked lines
     * @param names marked names by the position of their diagnostic
     */
    private MaskedExcerpts(@NotNull final SourceMap sources, @NotNull final Map<Span, Span> names) {
        this.sources = sources;
        this.names = names;
    }

    /**
     * Collects the masked lines of a load.
     *
     * @param real files of the load
     * @param judge judge of the load
     * @param cancellation cooperative cancellation token
     * @return the lines
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static MaskedExcerpts of(@NotNull final SourceMap real, @NotNull final SecretJudge judge,
                             @NotNull final Cancellation cancellation) {
        final Map<SourceId, TreeMap<Integer, SecretJudge.Shown>> files = new HashMap<>();
        for (final SecretJudge.Shown shown : judge.kept()) {
            cancellation.checkCancelled();
            final Span position = position(shown.diagnostic());
            files.computeIfAbsent(position.unit(), _ -> new TreeMap<>())
                    .put(real.unit(position.unit()).text().lines().lineOf(position.start()), shown);
        }
        final SourceMap sources = SourceMap.create(real.limits().withMaxUnitLength(Integer.MAX_VALUE)
                .withMaxTotalLength(Long.MAX_VALUE));
        final Map<Span, Span> names = new HashMap<>();
        for (final Map.Entry<SourceId, TreeMap<Integer, SecretJudge.Shown>> file : files.entrySet()) {
            final StringBuilder text = new StringBuilder();
            final Map<SecretJudge.Shown, Integer> starts = new HashMap<>();
            int line = 0;
            for (final Map.Entry<Integer, SecretJudge.Shown> entry : file.getValue().entrySet()) {
                cancellation.checkCancelled();
                text.repeat('\n', entry.getKey() - line);
                line = entry.getKey();
                starts.put(entry.getValue(), text.length());
                text.append(line(entry.getValue()).text());
            }
            final SourceUnit unit = real.unit(file.getKey());
            final SourceUnit masked = sources.addRoot(SourceText.of(unit.name(), text.toString()), unit.resource());
            sources.setLineRemaps(masked.id(), real.lineRemaps(unit.id()));
            starts.forEach((shown, start) -> names.put(position(shown.diagnostic()),
                    masked.span(start + line(shown).start(), start + line(shown).end())));
        }
        return new MaskedExcerpts(sources, names);
    }

    /**
     * Renders one message above its masked line.
     *
     * @param shown message that keeps its text
     * @param column column to show in the header
     * @param renderer renderer with excerpts and without colours
     * @return the rendered text
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    String render(@NotNull final Diagnostic shown, final int column, @NotNull final DiagnosticRenderer renderer) {
        final Diagnostic.Builder builder = Diagnostic.builder(Objects.requireNonNull(shown.code(), "code"),
                shown.message()).primary(this.names.get(position(shown)), null);
        for (final Note note : shown.notes()) {
            builder.child(note);
        }
        final String text = renderer.renderToString(
                DiagnosticList.of(List.of(builder.build().withSeverity(shown.severity()))), this.sources);
        final int end = text.indexOf('\n', text.indexOf(ARROW, text.indexOf('\n')));
        return text.substring(0, text.lastIndexOf(':', end) + 1) + column + text.substring(end);
    }

    /**
     * Returns the position of a message that keeps its text.
     *
     * @param diagnostic message
     * @return its position, which it always has
     */
    @NotNull
    private static Span position(@NotNull final Diagnostic diagnostic) {
        return Objects.requireNonNull(diagnostic.anchorSpan(), "position");
    }

    /**
     * Returns the line of a message that keeps its text.
     *
     * @param shown message
     * @return its line, which it always has
     */
    @NotNull
    private static MaskedLine line(@NotNull final SecretJudge.Shown shown) {
        return Objects.requireNonNull(shown.line(), "line");
    }
}
