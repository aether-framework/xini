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

package de.splatgames.aether.xini.syntax;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.syntax.diagnostic.MissingPieces;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.internal.DirectiveNames;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.XiniLexer;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Settles the reports of a file in which a bracket is missing.
 *
 * <p>This is the one place that vouches for the recovery: wherever a form ended without its closing bracket, the file
 * has an error, and no conditional branch turns that error into a warning. It also removes the reports that only
 * follow from a script region that ran over the end of a conditional branch.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class RecoveryReports {

    /**
     * Distance between two cancellation checks.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Prevents construction of the static helper.
     */
    private RecoveryReports() {
        throw new AssertionError("no instances");
    }

    /**
     * Drops the consequences of an unclosed script region and keeps an error for every bracket that was supplied.
     *
     * @param sorted diagnostics of the parse, sorted by location
     * @param unit parsed source unit
     * @param tokens complete tokens of the unit
     * @param cancellation cooperative token
     * @return the diagnostics to publish, the same list when no form ended without its bracket
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static DiagnosticList settle(@NotNull final DiagnosticList sorted, @NotNull final SourceUnit unit,
                                 @NotNull final TokenBuffer tokens, @NotNull final Cancellation cancellation) {
        final List<Span> supplied = new ArrayList<>();
        for (int index = 0; index < tokens.size(); index++) {
            poll(cancellation, index);
            if ((tokens.flags(index) & XiniLexer.REGION_CUT) != 0) {
                supplied.add(unit.span(tokens.start(index), tokens.end(index)));
            }
        }
        final int swallowed = swallowed(sorted, tokens, cancellation);
        if (supplied.isEmpty() && swallowed < 0) {
            return sorted;
        }
        final List<Diagnostic> reports = new ArrayList<>(sorted.size());
        for (int index = 0; index < sorted.size(); index++) {
            poll(cancellation, index);
            final Span anchor = sorted.get(index).anchorSpan();
            if (swallowed < 0 || anchor == null || anchor.start() < swallowed) {
                reports.add(sorted.get(index));
            }
        }
        keep(reports, supplied, cancellation);
        return DiagnosticList.of(reports).sortedByLocation();
    }

    /**
     * Marks the error next to each supplied bracket, or adds one when the file has none.
     *
     * @param reports diagnostics sorted by location, changed in place
     * @param supplied places at which a form ended without its bracket, in source order
     * @param cancellation cooperative token
     */
    private static void keep(@NotNull final List<Diagnostic> reports, @NotNull final List<Span> supplied,
                             @NotNull final Cancellation cancellation) {
        final List<Integer> errors = new ArrayList<>();
        for (int index = 0; index < reports.size(); index++) {
            poll(cancellation, index);
            if (reports.get(index).severity() == Severity.ERROR && reports.get(index).anchorSpan() != null) {
                errors.add(index);
            }
        }
        if (errors.isEmpty()) {
            if (!supplied.isEmpty()) {
                reports.add(MissingPieces.kept(Diagnostic.builder(XiniScriptSyntaxCodes.UNTERMINATED_REGION,
                        XiniScriptSyntaxCodes.UNTERMINATED_REGION.message()).primary(supplied.getFirst(), null)
                        .build()));
            }
            return;
        }
        int next = 0;
        for (final Span place : supplied) {
            poll(cancellation, next);
            while (next + 1 < errors.size() && distance(reports.get(errors.get(next + 1)), place)
                    <= distance(reports.get(errors.get(next)), place)) {
                next++;
            }
            reports.set(errors.get(next), MissingPieces.kept(reports.get(errors.get(next))));
        }
    }

    /**
     * Measures how far an error is from a place.
     *
     * @param error error with an anchor
     * @param place place in the same source
     * @return distance of the two starts
     */
    private static int distance(@NotNull final Diagnostic error, @NotNull final Span place) {
        final Span anchor = error.anchorSpan();
        return anchor == null ? Integer.MAX_VALUE : Math.abs(anchor.start() - place.start());
    }

    /**
     * Finds the conditional directive that an unclosed script region took for a line of its own.
     *
     * @param sorted diagnostics sorted by location
     * @param tokens complete tokens
     * @param cancellation cooperative token
     * @return start of the first such directive, or {@code -1}
     */
    private static int swallowed(@NotNull final DiagnosticList sorted, @NotNull final TokenBuffer tokens,
                                 @NotNull final Cancellation cancellation) {
        Span opener = null;
        for (int index = 0; index < sorted.size(); index++) {
            poll(cancellation, index);
            if (sorted.get(index).code() == XiniScriptSyntaxCodes.UNTERMINATED_REGION) {
                opener = sorted.get(index).anchorSpan();
            }
        }
        if (opener == null) {
            return -1;
        }
        int found = -1;
        for (int index = tokens.indexAt(opener.start()); index < tokens.size(); index++) {
            poll(cancellation, index);
            final int flags = tokens.flags(index);
            final XiniKind kind = XiniKind.of(tokens.kind(index));
            // an open expression in a text is cut too, but only a line terminator ends the script around it
            if ((flags & XiniLexer.REGION_END) != 0
                    || ((flags & XiniLexer.REGION_CUT) != 0 && kind == XiniKind.NEWLINE)) {
                return -1;
            }
            if (found < 0 && kind == XiniKind.ERROR_TOKEN) {
                final String text = tokens.text(index);
                if (text.startsWith("#")
                        && DirectiveNames.isConditional(DirectiveNames.recognize(text, 0, text.length()))) {
                    found = tokens.start(index);
                }
            }
        }
        return found;
    }

    /**
     * Polls cancellation at the fixed interval.
     *
     * @param cancellation cooperative token
     * @param index number of the step
     */
    private static void poll(@NotNull final Cancellation cancellation, final int index) {
        if (index % POLL_INTERVAL == 0) {
            cancellation.checkCancelled();
        }
    }
}
