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

package de.splatgames.aether.xini.syntax.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.IntPredicate;

/**
 * Tells which errors about a missing piece stay errors, whatever the conditional branch around them decides.
 *
 * <p>An error in a branch that is left out becomes a warning. Something missing is shown where it was forgotten, but
 * it is noticed at the next token, which can stand outside the branch, for example at {@code #endif}. The place that
 * counts is the one where it was noticed. An error about a bracket that the reader had to supply to go on always
 * counts, because without it the text behind the place would not be what it is read as.
 *
 * <p>The answer travels in the payload of the diagnostic, which no rendered output shows.
 *
 * <p>The payload of an error about something forgotten holds both of its places: the end of the line, where it belongs,
 * and the place where it was noticed. The parser marks the former, except in a file that writes {@code secret}, where
 * the column of a line end could say how long a literal is. There it marks the latter, and an editor, which hides
 * nothing, moves the mark back with {@link #atLineEnd}.
 *
 * <h2>Thread safety</h2>
 * The helper is stateless and thread-safe.
 *
 * <p>Experimental: the modules of XINI share this type, which is why it is public. It is not meant for applications
 * and may change in a minor release.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public final class MissingPieces {

    /**
     * Payload of an error that always stays one.
     */
    @NotNull
    private static final String KEPT = "xini:kept";

    /**
     * Start of the payload that says how far behind the mark something missing was noticed.
     */
    @NotNull
    private static final String NOTICED = "xini:noticed:";

    /**
     * Start of the payload of something forgotten: the offset where it was noticed, a colon and either the distance
     * that counts for the branches or {@link #ALWAYS}.
     */
    @NotNull
    private static final String FORGOTTEN = "xini:forgotten:";

    /**
     * Last part of the payload of something forgotten that stays an error in every branch.
     */
    @NotNull
    private static final String ALWAYS = "kept";

    /**
     * Prevents construction of the static helper.
     */
    private MissingPieces() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the payload of an error that was noticed behind the place it marks.
     *
     * @param distance number of characters from the start of the mark to the place where it was noticed
     * @return payload for the diagnostic
     */
    @NotNull
    @Contract(pure = true)
    public static String noticedBehind(final int distance) {
        return NOTICED + distance;
    }

    /**
     * Returns the payload for an error about something that was forgotten.
     *
     * <p>It is marked at the end of the line where it belongs, on the last character there. The parser notices the gap
     * at what follows. All offsets are offsets in the unit of the mark.
     *
     * @param mark start of the mark at the end of the line
     * @param width number of characters that mark covers
     * @param noticed offset where the parser noticed that it is missing
     * @param place offset that counts for the branches
     * @return payload for the diagnostic
     */
    @NotNull
    @Contract(pure = true)
    public static String forgotten(final int mark, final int width, final int noticed, final int place) {
        return FORGOTTEN + mark + ':' + width + ':' + noticed + ':' + place;
    }

    /**
     * Returns an error about something that was forgotten, marked where the parser noticed it instead of at the end of
     * the line. Where the line ends behind a literal depends on how long the literal is.
     *
     * @param error any diagnostic
     * @return a copy with the moved primary label, or the given one if it is not about something forgotten
     * @throws NullPointerException if {@code error} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static Diagnostic whereNoticed(@NotNull final Diagnostic error) {
        final Span anchor = Objects.requireNonNull(error, "error").anchorSpan();
        final String[] places = places(error.payload());
        if (anchor == null || places == null) {
            return error;
        }
        final int noticed = Integer.parseInt(places[2]);
        return moved(error, anchor, Span.of(anchor.unit(), noticed, noticed));
    }

    /**
     * Returns an error about something that was forgotten, marked at the end of the line where it belongs, as an editor
     * shows it.
     *
     * @param error any diagnostic
     * @return a copy with the moved primary label, or the given one if it is not about something forgotten
     * @throws NullPointerException if {@code error} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static Diagnostic atLineEnd(@NotNull final Diagnostic error) {
        final Span anchor = Objects.requireNonNull(error, "error").anchorSpan();
        final String[] places = places(error.payload());
        if (anchor == null || places == null) {
            return error;
        }
        final int mark = Integer.parseInt(places[0]);
        return moved(error, anchor, Span.of(anchor.unit(), mark, mark + Integer.parseInt(places[1])));
    }

    /**
     * Returns the diagnostics of one file as the parser reports them: in a file that writes {@code secret}, what was
     * forgotten is marked where the parser noticed it.
     *
     * @param diagnostics diagnostics of the file, in the order of their places
     * @param text raw text of the file
     * @param cancellation token checked during the scan of the text
     * @return the given list where nothing moves, otherwise a new one in the order of the new places
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static DiagnosticList placed(@NotNull final DiagnosticList diagnostics, @NotNull final String text,
                                        @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(cancellation, "cancellation");
        if (diagnostics.all().stream().noneMatch(diagnostic -> places(diagnostic.payload()) != null)
                || !SecretWord.mentioned(text, cancellation)) {
            return diagnostics;
        }
        return DiagnosticList.of(diagnostics.all().stream().map(MissingPieces::whereNoticed).toList())
                .sortedByLocation();
    }

    /**
     * Reads the payload of an error about something forgotten.
     *
     * @param payload any payload
     * @return start and width of the mark at the line end, the noticed place and the place that counts for the
     *         branches, or {@code null} for another payload
     */
    @Contract(pure = true)
    private static @NotNull String @Nullable [] places(@Nullable final String payload) {
        return payload == null || !payload.startsWith(FORGOTTEN) ? null
                : payload.substring(FORGOTTEN.length()).split(":");
    }

    /**
     * Returns a copy of a diagnostic whose primary labels at one place point at another one.
     *
     * @param diagnostic the diagnostic
     * @param from the place of the labels to move
     * @param to where they go
     * @return the copy
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static Diagnostic moved(@NotNull final Diagnostic diagnostic, @NotNull final Span from,
                                   @NotNull final Span to) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Diagnostic.Builder builder = Diagnostic.builder(diagnostic.severity(), diagnostic.message())
                .code(diagnostic.code());
        for (final Label label : diagnostic.labels()) {
            builder = builder.label(label.isPrimary() && label.span().equals(from)
                    ? new Label(to, label.message(), label.style()) : label);
        }
        for (final Note note : diagnostic.notes()) {
            builder = builder.child(note);
        }
        for (final Suggestion suggestion : diagnostic.suggestions()) {
            builder = builder.suggest(suggestion);
        }
        for (final TraceFrame frame : diagnostic.trace()) {
            builder = builder.trace(frame);
        }
        for (final DiagnosticTag tag : diagnostic.tags()) {
            builder = builder.tag(tag);
        }
        final String payload = diagnostic.payload();
        if (payload != null) {
            builder = builder.payload(payload);
        }
        return builder.build();
    }

    /**
     * Returns an error that stays one in every branch.
     *
     * @param error error about a missing piece
     * @return the same error with its mark
     * @throws NullPointerException if {@code error} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static Diagnostic kept(@NotNull final Diagnostic error) {
        final String payload = Objects.requireNonNull(error, "error").payload();
        return error.toBuilder().payload(payload != null && payload.startsWith(FORGOTTEN)
                ? payload.substring(0, payload.lastIndexOf(':') + 1) + ALWAYS : KEPT).build();
    }

    /**
     * Reports whether a syntax error counts, given the parts of the file that are active.
     *
     * @param error syntax error
     * @param active tells whether an offset is in no branch that is left out
     * @return whether the error stays as it is; an error without a place always does
     * @throws NullPointerException if an argument is {@code null}
     */
    @Contract(pure = true)
    public static boolean counts(@NotNull final Diagnostic error, @NotNull final IntPredicate active) {
        Objects.requireNonNull(active, "active");
        final Span anchor = Objects.requireNonNull(error, "error").anchorSpan();
        final String payload = error.payload();
        if (anchor == null || KEPT.equals(payload)) {
            return true;
        }
        if (payload != null && payload.startsWith(FORGOTTEN)) {
            final String place = payload.substring(payload.lastIndexOf(':') + 1);
            return ALWAYS.equals(place) || active.test(Integer.parseInt(place));
        }
        return active.test(payload != null && payload.startsWith(NOTICED)
                ? anchor.start() + Integer.parseInt(payload, NOTICED.length(), payload.length(), 10)
                : anchor.start());
    }
}
