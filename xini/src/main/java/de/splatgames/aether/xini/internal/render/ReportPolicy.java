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
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.xini.diagnostic.XiniAccessCodes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Applies the bounded facade reporting policy once to accumulated load diagnostics.
 *
 * <p>Exact duplicates are removed before diagnostics are stably ordered by source position. Errors, warnings and notes
 * have separate finite limits. A bug is never hidden, even when retaining it takes the error class beyond its ordinary
 * limit. The class has no mutable state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ReportPolicy {

    /**
     * Maximum ordinary error and bug diagnostics retained per load.
     */
    public static final int MAX_ERRORS = 100;

    /**
     * Maximum warning diagnostics retained per load.
     */
    public static final int MAX_WARNINGS = 100;

    /**
     * Maximum informational and hint diagnostics retained per load.
     */
    public static final int MAX_NOTES = 100;

    /**
     * Prevents construction of the static policy.
     *
     * @throws AssertionError always
     */
    private ReportPolicy() {
        throw new AssertionError("no instances");
    }

    /**
     * Deduplicates, orders and caps one accumulated diagnostic sequence.
     *
     * @param accumulated diagnostics in provider accumulation order
     * @return a new immutable diagnostic list in source order
     * @throws NullPointerException if {@code accumulated} or an element is {@code null}
     */
    @NotNull
    public static DiagnosticList apply(@NotNull final List<Diagnostic> accumulated) {
        return apply(accumulated, MAX_ERRORS, Cancellation.NONE);
    }

    /**
     * Deduplicates, orders and caps diagnostics with cooperative cancellation polling.
     *
     * @param accumulated diagnostics in provider accumulation order
     * @param cancellation cooperative cancellation token
     * @return a new immutable diagnostic list in source order
     * @throws NullPointerException if an argument or diagnostic element is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static DiagnosticList apply(@NotNull final List<Diagnostic> accumulated,
                                @NotNull final Cancellation cancellation) {
        return apply(accumulated, MAX_ERRORS, cancellation);
    }

    /**
     * Deduplicates, orders and caps diagnostics with a configured error-report limit.
     *
     * <p>Warnings and notes retain their fixed limits. Bugs are always retained even after the error class reaches its
     * cap.
     *
     * @param accumulated diagnostics in provider accumulation order
     * @param maxErrors maximum ordinary errors retained
     * @param cancellation cooperative cancellation token
     * @return a new immutable diagnostic list in source order
     * @throws NullPointerException if a reference argument or diagnostic element is {@code null}
     * @throws IllegalArgumentException if {@code maxErrors} is outside {@code [1, 100000]}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static DiagnosticList apply(@NotNull final List<Diagnostic> accumulated,
                                @Range(from = 1, to = 100_000) final int maxErrors,
                                @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(accumulated, "accumulated");
        Objects.requireNonNull(cancellation, "cancellation");
        if (maxErrors < 1 || maxErrors > 100_000) {
            throw new IllegalArgumentException("maxErrors must be in [1, 100000]: " + maxErrors);
        }
        final Set<Diagnostic> unique = new LinkedHashSet<>();
        for (int index = 0; index < accumulated.size(); index++) {
            if ((index & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            unique.add(Objects.requireNonNull(accumulated.get(index), "accumulated[" + index + ']'));
        }
        final List<Diagnostic> ordered = DiagnosticList.of(List.copyOf(unique)).sortedByLocation().all();
        final List<Diagnostic> retained = new ArrayList<>(Math.min(ordered.size(),
                maxErrors + MAX_WARNINGS + MAX_NOTES) + 3);
        int errors = 0;
        int warnings = 0;
        int notes = 0;
        int omittedErrors = 0;
        int omittedWarnings = 0;
        int omittedNotes = 0;
        for (int index = 0; index < ordered.size(); index++) {
            if ((index & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final Diagnostic diagnostic = ordered.get(index);
            final Severity severity = diagnostic.severity();
            switch (severity) {
                case ERROR -> {
                    if (errors < maxErrors) {
                        retained.add(diagnostic);
                    } else {
                        omittedErrors++;
                    }
                    errors++;
                }
                case BUG -> {
                    retained.add(diagnostic);
                    errors++;
                }
                case WARNING -> {
                    if (warnings < MAX_WARNINGS) {
                        retained.add(diagnostic);
                    } else {
                        omittedWarnings++;
                    }
                    warnings++;
                }
                case INFO, HINT -> {
                    if (notes < MAX_NOTES) {
                        retained.add(diagnostic);
                    } else {
                        omittedNotes++;
                    }
                    notes++;
                }
            }
        }
        appendLimit(retained, omittedErrors, "errors", maxErrors);
        appendLimit(retained, omittedWarnings, "warnings", MAX_WARNINGS);
        appendLimit(retained, omittedNotes, "notes", MAX_NOTES);
        return DiagnosticList.of(retained);
    }

    /**
     * Counts errors omitted by this policy from its own locationless limit diagnostics.
     *
     * <p>The policy retains no discarded diagnostics. Its fixed omission message is therefore the only retained fact
     * from which an exception message can report the complete number of errors rather than only the retained prefix.
     *
     * @param diagnostics policy output to inspect
     * @return non-negative count of omitted errors
     * @throws NullPointerException if {@code diagnostics} is {@code null}
     * @throws IllegalStateException if a limit diagnostic does not contain its declared numeric count
     * @throws ArithmeticException if several malformed policy outputs overflow the count
     */
    public static int omittedErrors(@NotNull final DiagnosticList diagnostics) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        int result = 0;
        for (final Diagnostic diagnostic : diagnostics) {
            if (diagnostic.code() == XiniAccessCodes.REPORT_LIMIT_REACHED) {
                final String message = diagnostic.message().toPlainString();
                final String tail = " not reported; a load reports at most ";
                final String marker = message.contains(" further errors" + tail) ? " further errors" + tail
                        : " further error" + tail;
                final int markerOffset = message.indexOf(marker);
                if (markerOffset > 0) {
                    final String count = message.substring(0, markerOffset);
                    final String maximum = message.substring(markerOffset + marker.length());
                    try {
                        final int parsedMaximum = Integer.parseInt(maximum);
                        if (parsedMaximum < 1 || parsedMaximum > 100_000) {
                            throw new IllegalStateException("invalid omitted-error maximum: " + message);
                        }
                        result = Math.addExact(result, Integer.parseInt(count));
                    } catch (final NumberFormatException exception) {
                        throw new IllegalStateException("invalid omitted-error count: " + message, exception);
                    }
                }
            }
        }
        return result;
    }

    /**
     * Appends one locationless omission diagnostic when a class crossed its limit.
     *
     * @param target retained output sequence
     * @param count number omitted
     * @param kind plural diagnostic class name, written in the singular when exactly one was omitted
     * @param maximum configured class limit
     */
    private static void appendLimit(@NotNull final List<Diagnostic> target, final int count,
                                    @NotNull final String kind, final int maximum) {
        if (count == 0) {
            return;
        }
        final String noun = count == 1 ? kind.substring(0, kind.length() - 1) : kind;
        target.add(Diagnostic.builder(XiniAccessCodes.REPORT_LIMIT_REACHED,
                XiniAccessCodes.REPORT_LIMIT_REACHED.message(
                        Arg.number("count", count), Arg.text("kind", noun), Arg.number("max", maximum))).build());
    }
}
