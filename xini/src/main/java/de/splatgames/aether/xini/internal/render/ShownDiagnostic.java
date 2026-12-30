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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Retains one original diagnostic, its safe rendered form and its public scalar projection.
 *
 * <p>The rendered block uses the plain style selected when the owning load completed and has no trailing line feed;
 * the source line comes from the source view of the same plan. Instances are immutable and thread-safe.
 *
 * @param source original policy diagnostic
 * @param shown diagnostic rewritten for safe rendering
 * @param code stable XINI code identifier
 * @param severity effective framework severity
 * @param message one-line public message
 * @param file bounded one-line presented source name, or {@code null}
 * @param resource full one-line source name as the load named it, never cut, or {@code null} exactly when
 *                 {@code file} is {@code null}
 * @param line one-based presented line, or zero
 * @param column one-based code-point column, or zero
 * @param endLine one-based line where the primary span ends, or zero
 * @param endColumn one-based code-point column where the primary span ends, exclusive, or zero
 * @param help help of the shown diagnostic, several joined by a line feed, or {@code null}
 * @param block plain rendered block without a trailing line feed
 * @param sourceLine terminator-free source line the annotated rendering prints, or {@code null} when the plan prints
 *                   no source excerpt
 * @param hostShown {@code shown} with its spans in the coordinates of {@code hostSources}: a masked render map moves
 *                  what stands behind a placeholder; the same diagnostic when nothing is masked
 * @param hostSources source lineage a renderer of the host may see: the masked render map of a plan that renders
 *                    source lines, or {@code null} when the plan renders without them and the real map must not
 *                    leave the facade
 * @param note note that closes a report with this diagnostic, because its message was shortened, or {@code null}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ShownDiagnostic(@NotNull Diagnostic source,
                              @NotNull Diagnostic shown,
                              @NotNull String code,
                              @NotNull Severity severity,
                              @NotNull String message,
                              @Nullable String file,
                              @Nullable String resource,
                              @Range(from = 0, to = Integer.MAX_VALUE) int line,
                              @Range(from = 0, to = Integer.MAX_VALUE) int column,
                              @Range(from = 0, to = Integer.MAX_VALUE) int endLine,
                              @Range(from = 0, to = Integer.MAX_VALUE) int endColumn,
                              @Nullable String help,
                              @NotNull String block,
                              @Nullable String sourceLine,
                              @NotNull Diagnostic hostShown,
                              @Nullable SourceMap hostSources,
                              @Nullable String note) {

    /**
     * Validates the scalar projection and retained diagnostic references.
     *
     * @throws NullPointerException if a required component is {@code null}
     * @throws IllegalArgumentException if coordinates do not describe either one location, whose end is not before
     *         its start, or no location
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ShownDiagnostic {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(shown, "shown");
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(block, "block");
        Objects.requireNonNull(hostShown, "hostShown");
        if ((file == null) != (resource == null)) {
            throw new IllegalArgumentException("file and resource must both be present or both be absent");
        }
        if (line < 0 || column < 0 || endLine < 0 || endColumn < 0
                || (file == null && (line != 0 || column != 0 || endLine != 0 || endColumn != 0))
                || (file != null && (line == 0 || column == 0 || endLine == 0 || endColumn == 0))
                || endLine < line || (endLine == line && endColumn < column)) {
            throw new IllegalArgumentException(
                    "file, start and end must describe one location that ends at or after its start, or none");
        }
    }
}
