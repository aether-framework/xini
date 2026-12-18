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

package de.splatgames.aether.xini.internal.audit;

import de.splatgames.aether.xini.internal.render.ShownDiagnostic;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.script.audit.XiniAuditReport;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Carries the result of one audit run to the facade view that maps it.
 *
 * <p>The report is never {@code null}: a root that cannot be opened gives the empty, incomplete report, and then the
 * snapshot is {@code null} because no query ran. The diagnostics are already projected through the render plan of the
 * run, so the view never sees a raw framework diagnostic or an unmasked source line.
 *
 * @param report the audit report whose rows the view maps
 * @param snapshot the resolved snapshot of the policy load, whose file descriptors the rows carry, or {@code null}
 *                 when the root could not be opened
 * @param shown the diagnostics of the policy load, projected for display
 * @param analysisShown the findings of the analysis load, which grants {@code allow} to every file and runs nothing,
 *                      projected for display; without the findings about a missing host grant
 * @param forced whether files that request {@code allow} were analysed under a raised ceiling
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record AuditOutcome(@NotNull XiniAuditReport report,
                           @Nullable XiniResolvedSnapshot snapshot,
                           @NotNull @Unmodifiable List<ShownDiagnostic> shown,
                           @NotNull @Unmodifiable List<ShownDiagnostic> analysisShown,
                           boolean forced) {

    /**
     * Validates the outcome and copies the diagnostics.
     *
     * @throws NullPointerException if {@code report} or {@code shown} is {@code null}, or {@code shown} holds
     *         {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AuditOutcome {
        Objects.requireNonNull(report, "report");
        shown = List.copyOf(Objects.requireNonNull(shown, "shown"));
        analysisShown = List.copyOf(Objects.requireNonNull(analysisShown, "analysisShown"));
    }
}
