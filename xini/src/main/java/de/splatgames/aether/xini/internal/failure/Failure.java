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

package de.splatgames.aether.xini.internal.failure;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import de.splatgames.aether.xini.internal.render.ReportPolicy;
import de.splatgames.aether.xini.internal.render.ShownDiagnostic;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Holds the safe diagnostic projection and bounded message for one failed facade operation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Failure {

    /**
     * Maximum number of errors rendered in one exception message.
     */
    public static final int MAX_RENDERED = 5;

    /**
     * Maximum exception-message length in UTF-16 units.
     */
    public static final int MAX_MESSAGE_LENGTH = 8_192;

    /**
     * Code of the first error.
     */
    @NotNull
    private final String code;

    /**
     * Compact first-error line.
     */
    @NotNull
    private final String summary;

    /**
     * Complete bounded exception message.
     */
    @NotNull
    private final String message;

    /**
     * Safe projections of every policy diagnostic.
     */
    @NotNull
    private final List<ShownDiagnostic> shown;

    /**
     * Rendering strategy retained for facade views.
     */
    @NotNull
    private final RenderPlan plan;

    /**
     * Complete framework diagnostics behind the failure.
     */
    @NotNull
    private final DiagnosticList diagnostics;

    /**
     * Stores fully rendered failure data.
     *
     * @param code first code
     * @param summary first line
     * @param message bounded message
     * @param shown safe diagnostic projections
     * @param plan rendering strategy
     * @param diagnostics complete diagnostics
     */
    private Failure(@NotNull final String code, @NotNull final String summary, @NotNull final String message,
                    @NotNull final List<ShownDiagnostic> shown, @NotNull final RenderPlan plan,
                    @NotNull final DiagnosticList diagnostics) {
        this.code = code;
        this.summary = summary;
        this.message = message;
        this.shown = List.copyOf(shown);
        this.plan = plan;
        this.diagnostics = diagnostics;
    }

    /**
     * Builds a failure from a policy list containing at least one error or bug.
     *
     * @param diagnostics complete policy diagnostics
     * @param plan safe rendering strategy
     * @return a new immutable failure
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the list has no error or bug
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Failure of(@NotNull final DiagnosticList diagnostics, @NotNull final RenderPlan plan) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(plan, "plan");
        if (!diagnostics.hasErrors()) {
            throw new IllegalArgumentException("a failure needs an error");
        }
        final List<ShownDiagnostic> shown = plan.show(diagnostics);
        final List<ShownDiagnostic> errors = new ArrayList<>();
        for (final ShownDiagnostic diagnostic : shown) {
            if (diagnostic.severity().isError()) {
                errors.add(diagnostic);
            }
        }
        final ShownDiagnostic first = errors.getFirst();
        final String summary = escapeControls(summary(first), false);
        final int shownCount = Math.min(MAX_RENDERED, errors.size());
        final int totalErrors = errors.size() + ReportPolicy.omittedErrors(diagnostics);
        final StringBuilder rendering = new StringBuilder(
                plan.render(errors.subList(0, shownCount), false, MAX_RENDERED));
        if (shownCount < totalErrors) {
            final int remaining = totalErrors - shownCount;
            if (!rendering.isEmpty()) {
                rendering.append('\n');
            }
            rendering.append("... and ").append(remaining)
                    .append(remaining == 1 ? " more error" : " more errors");
        }
        return new Failure(first.code(), summary, bound(summary + '\n' + escapeControls(rendering.toString(), true)),
                shown, plan, diagnostics);
    }

    /**
     * Returns the first error code.
     *
     * @return the stable code identifier
     */
    @NotNull
    public String code() {
        return this.code;
    }

    /**
     * Returns the compact first-error line.
     *
     * @return one line without a line terminator
     */
    @NotNull
    public String summary() {
        return this.summary;
    }

    /**
     * Returns the bounded rendered exception message.
     *
     * @return eager message without a trailing line feed
     */
    @NotNull
    public String message() {
        return this.message;
    }

    /**
     * Returns safe projections of all policy diagnostics.
     *
     * @return immutable projections in report order
     */
    @NotNull
    @Unmodifiable
    public List<ShownDiagnostic> shown() {
        return this.shown;
    }

    /**
     * Returns the safe rendering strategy.
     *
     * @return immutable rendering plan
     */
    @NotNull
    public RenderPlan plan() {
        return this.plan;
    }

    /**
     * Returns every framework diagnostic behind the failure.
     *
     * @return the complete immutable diagnostic list
     */
    @NotNull
    public DiagnosticList diagnostics() {
        return this.diagnostics;
    }

    /**
     * Formats one public summary line.
     *
     * @param diagnostic first error projection
     * @return one-line severity, code, message and optional location
     */
    @NotNull
    private static String summary(@NotNull final ShownDiagnostic diagnostic) {
        final String location = diagnostic.file() == null ? ""
                : " (" + diagnostic.file() + ':' + diagnostic.line() + ':' + diagnostic.column() + ')';
        final String identifier = diagnostic.code().isEmpty() ? "" : '[' + diagnostic.code() + "]";
        return diagnostic.severity().label() + identifier + ": " + diagnostic.message() + location;
    }

    /**
     * Writes every character below U+0020 and U+007F like the rendered form does, as a backslash, the letter u and the
     * hexadecimal code in braces, with the usual short forms for tab, carriage return and line feed, so that no
     * control character of a path or a value reaches an exception message.
     *
     * @param text text to escape
     * @param keepLineFeeds whether line feeds stay, for text of several lines
     * @return the escaped text
     */
    @NotNull
    private static String escapeControls(@NotNull final String text, final boolean keepLineFeeds) {
        final StringBuilder escaped = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            final char c = text.charAt(index);
            if ((c < 0x20 && !(keepLineFeeds && c == '\n')) || c == 0x7f) {
                escaped.append(switch (c) {
                    case '\t' -> "\\t";
                    case '\r' -> "\\r";
                    case '\n' -> "\\n";
                    default -> "\\u{" + Integer.toHexString(c).toUpperCase(Locale.ROOT) + '}';
                });
            } else {
                escaped.append(c);
            }
        }
        return escaped.toString();
    }

    /**
     * Bounds one message without cutting a surrogate pair.
     *
     * @param text complete message
     * @return text no longer than {@link #MAX_MESSAGE_LENGTH}
     */
    @NotNull
    private static String bound(@NotNull final String text) {
        if (text.length() <= MAX_MESSAGE_LENGTH) {
            return text;
        }
        final int candidate = MAX_MESSAGE_LENGTH - 4;
        final int end = Character.isHighSurrogate(text.charAt(candidate - 1)) ? candidate - 1 : candidate;
        return text.substring(0, end) + "\n...";
    }
}
