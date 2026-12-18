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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.testkit.diagnostic.DiagnosticSnapshots;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Produces the frozen mapping and diagnostic listing and the ordinary rendered diagnostic snapshot.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModelSnapshots {

    /**
     * Snapshot kind for the reference-profile string mapping.
     */
    static final String MODEL = "model";

    /**
     * Snapshot kind for warning and error identities and lines.
     */
    static final String DIAGNOSTICS = "diagnostics";

    /**
     * Snapshot kind for human-readable diagnostics outside the frozen root.
     */
    static final String HUMAN = "human";

    /**
     * Prevents instantiation of the snapshot utility.
     */
    private ModelSnapshots() {
    }

    /**
     * Serializes declarations in file order as section, key, occurrence and string value.
     *
     * @param load completed model load
     * @return printable ASCII mapping with one newline-terminated declaration per line
     * @throws NullPointerException if {@code load} is {@code null}
     * @throws AssertionError if a declaration path has other than one or two segments
     */
    @NotNull
    static String mapping(@NotNull final IniLoad load) {
        Objects.requireNonNull(load, "load");
        final StringBuilder result = new StringBuilder();
        final Map<XiniPath, Integer> occurrences = new HashMap<>();
        for (final Declaration declaration : load.declarations()) {
            final List<String> segments = declaration.path().segments();
            if (segments.isEmpty() || segments.size() > 2) {
                throw new AssertionError(segments.size() + " path segments in an INI-1 mapping");
            }
            final int occurrence = occurrences.merge(declaration.path(), 1, Integer::sum) - 1;
            if (segments.size() == 2) {
                result.append(escape(segments.getFirst()));
            }
            result.append('\t').append(escape(segments.getLast())).append('\t').append(occurrence).append('\t');
            if (declaration.hasValue()) {
                result.append('=').append(escape(Objects.requireNonNull(declaration.value()).text()));
            } else {
                result.append('-');
            }
            result.append('\n');
        }
        return result.toString();
    }

    /**
     * Lists warnings and errors by severity, XINI code and one-based source line.
     *
     * @param load completed model load
     * @return deterministic newline-terminated listing, or empty text
     * @throws NullPointerException if {@code load} is {@code null}
     * @throws AssertionError if a retained diagnostic lacks a XINI code or points outside the root unit
     */
    @NotNull
    static String diagnostics(@NotNull final IniLoad load) {
        Objects.requireNonNull(load, "load");
        final List<Diagnostic> retained = new ArrayList<>();
        int index = 0;
        for (final Diagnostic diagnostic : load.diagnostics()) {
            if (!diagnostic.severity().isAtLeast(Severity.WARNING)) {
                index++;
                continue;
            }
            if (diagnostic.code() == null || !SyntaxChecks.XINI_CODE.matcher(diagnostic.code().id()).matches()) {
                throw new AssertionError(index + ": a diagnostic of the corpus carries a XINI code");
            }
            line(load, diagnostic);
            retained.add(diagnostic);
            index++;
        }
        retained.sort(Comparator.comparingInt((Diagnostic diagnostic) -> line(load, diagnostic))
                .thenComparing(diagnostic -> Objects.requireNonNull(diagnostic.code()).id())
                .thenComparing(diagnostic -> diagnostic.severity().name()));
        final StringBuilder result = new StringBuilder();
        for (final Diagnostic diagnostic : retained) {
            final int line = line(load, diagnostic);
            result.append(diagnostic.severity().name().toLowerCase(Locale.ROOT)).append(' ')
                    .append(Objects.requireNonNull(diagnostic.code()).id()).append(' ')
                    .append(line < 0 ? "-" : Integer.toString(line)).append('\n');
        }
        return result.toString();
    }

    /**
     * Renders the complete location-sorted diagnostic list through the shared human renderer.
     *
     * @param load completed model load
     * @return rendered diagnostics, or empty text when none exist
     * @throws NullPointerException if {@code load} is {@code null}
     */
    @NotNull
    static String human(@NotNull final IniLoad load) {
        Objects.requireNonNull(load, "load");
        return DiagnosticSnapshots.human(load.diagnostics(), load.graph().sources());
    }

    /**
     * Escapes one mapping field as printable ASCII while protecting blanks at either edge.
     *
     * @param text field text
     * @return escaped field, with one numeric escape per non-printable code point
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    static String escape(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final StringBuilder result = new StringBuilder(text.length() + 8);
        int index = 0;
        while (index < text.length()) {
            final int codePoint = text.codePointAt(index);
            final int next = index + Character.charCount(codePoint);
            final boolean edge = index == 0 || next == text.length();
            if (codePoint == '\\') {
                result.append("\\\\");
            } else if ((codePoint >= 0x21 && codePoint <= 0x7E) || (codePoint == 0x20 && !edge)) {
                result.append((char) codePoint);
            } else {
                result.append(String.format(Locale.ROOT, "\\u{%04X}", codePoint));
            }
            index = next;
        }
        return result.toString();
    }

    /**
     * Resolves a diagnostic anchor to its one-based root line.
     *
     * @param load load whose graph owns the diagnostic
     * @param diagnostic diagnostic to locate
     * @return one-based line, or {@code -1} when the diagnostic has no anchor
     * @throws AssertionError if an anchor belongs to another unit or the load has no root
     */
    private static int line(@NotNull final IniLoad load, @NotNull final Diagnostic diagnostic) {
        final Span span = diagnostic.anchorSpan();
        if (span == null) {
            return -1;
        }
        if (load.graph().root() == null || !span.unit().equals(load.graph().root().unit().id())) {
            throw new AssertionError("a diagnostic of an INI-1 load points outside the root unit");
        }
        final SourceUnit unit = load.graph().sources().unit(span.unit());
        return unit.text().lines().lineOf(span.start()) + 1;
    }
}
