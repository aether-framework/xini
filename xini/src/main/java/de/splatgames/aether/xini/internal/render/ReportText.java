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

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Joins the rendered diagnostics of one report.
 *
 * <p>The blocks come first, then the count of those left out, then the note about shortened messages, which stands once
 * however many blocks ask for it. A block with a source excerpt has a blank line around it.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class ReportText {

    /**
     * Prevents construction of the utility class.
     */
    private ReportText() {
        throw new AssertionError("no instances");
    }

    /**
     * One rendered diagnostic.
     *
     * @param block rendered text without a trailing line feed
     * @param excerpt whether the text shows a source line
     * @param note note its report ends with, or {@code null}
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Part(@NotNull String block, boolean excerpt, @Nullable String note) {

        /**
         * Rejects a missing block.
         *
         * @throws NullPointerException if {@code block} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Part {
            Objects.requireNonNull(block, "block");
        }
    }

    /**
     * Joins the parts of a report.
     *
     * @param parts rendered diagnostics in report order
     * @param spaced whether a blank line stands between any two blocks
     * @param noun singular of what the diagnostics are called when some are left out
     * @param omitted number of diagnostics that were left out
     * @return report without a trailing line feed, empty when it has neither a part nor a count
     * @throws NullPointerException if an argument or an element is {@code null}
     */
    @NotNull
    public static String of(@NotNull final List<Part> parts, final boolean spaced, @NotNull final String noun,
                            final int omitted) {
        Objects.requireNonNull(parts, "parts");
        Objects.requireNonNull(noun, "noun");
        final StringBuilder report = new StringBuilder();
        String note = null;
        for (int index = 0; index < parts.size(); index++) {
            final Part part = Objects.requireNonNull(parts.get(index), "part");
            if (index > 0) {
                report.append(spaced || part.excerpt() || parts.get(index - 1).excerpt() ? "\n\n" : "\n");
            }
            report.append(part.block());
            note = note == null ? part.note() : note;
        }
        if (omitted > 0) {
            line(report, "... and " + omitted + " more " + noun + (omitted == 1 ? "" : "s"));
        }
        if (note != null) {
            line(report, "note: " + note);
        }
        return report.toString();
    }

    /**
     * Appends a line of its own.
     *
     * @param report report so far
     * @param line line to append
     */
    private static void line(@NotNull final StringBuilder report, @NotNull final String line) {
        if (!report.isEmpty()) {
            report.append('\n');
        }
        report.append(line);
    }
}
