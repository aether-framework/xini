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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionProvider;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Offers the changes that a diagnostic does not carry itself: the removal of unused names first, then the repairs of
 * mistakes that take a look at the whole file. Both share one load of the file, one limit of time and the results of
 * the requests before.
 *
 * <h2>Thread safety</h2>
 * Safe for use by several threads.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class XiniCodeActions implements CodeActionProvider {

    /**
     * Looks into the closed files that can include the document.
     */
    @NotNull
    private final IncludingTexts including;

    /**
     * The clock that limits the checks of a request, in nanoseconds.
     */
    @NotNull
    private final LongSupplier clock;

    /**
     * The results of the checks for the document asked last.
     */
    @NotNull
    private final CheckedChanges checked = new CheckedChanges();

    /**
     * Creates the provider.
     *
     * @param including looks into the closed files that can include the document
     * @param clock the clock that limits the checks of a request, in nanoseconds
     * @throws NullPointerException if an argument is {@code null}
     */
    public XiniCodeActions(@NotNull final IncludingTexts including, @NotNull final LongSupplier clock) {
        this.including = Objects.requireNonNull(including, "including");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Collects the changes for a place.
     *
     * @param context the context of the request
     * @param request the place and the wanted kinds
     * @param diagnostics the diagnostics at the place
     * @return the changes, those for unused names first
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public List<CodeAction> actions(@NotNull final FeatureContext context, @NotNull final CodeActionRequest request,
                                    @NotNull final List<FileDiagnostic> diagnostics) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(diagnostics, "diagnostics");
        if (!Objects.requireNonNull(request, "request").wants(CodeActionKind.QUICK_FIX) || diagnostics.isEmpty()) {
            return List.of();
        }
        try (ChangeProof proof = new ChangeProof(context, new ProofTime(context.text().asString(), this.clock),
                this.checked)) {
            final List<CodeAction> actions = new ArrayList<>(UnusedNameActions.actions(context, proof, diagnostics));
            actions.addAll(MistakeActions.actions(context, proof, this.including, diagnostics));
            return List.copyOf(actions);
        }
    }
}
