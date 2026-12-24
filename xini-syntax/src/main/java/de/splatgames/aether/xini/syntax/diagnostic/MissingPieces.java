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
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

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
 * <h2>Thread safety</h2>
 * The helper is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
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
     * Returns an error that stays one in every branch.
     *
     * @param error error about a missing piece
     * @return the same error with its mark
     * @throws NullPointerException if {@code error} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static Diagnostic kept(@NotNull final Diagnostic error) {
        return Objects.requireNonNull(error, "error").toBuilder().payload(KEPT).build();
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
        return active.test(payload != null && payload.startsWith(NOTICED)
                ? anchor.start() + Integer.parseInt(payload, NOTICED.length(), payload.length(), 10)
                : anchor.start());
    }
}
