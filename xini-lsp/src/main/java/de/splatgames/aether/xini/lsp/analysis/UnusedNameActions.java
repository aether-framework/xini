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
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionProvider;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Offers the changes at a name that nothing uses.
 *
 * <p>The diagnostics carry these changes as suggestions. Whether a removal keeps the rest of the file as it is takes
 * another load to know, which would be too much for every name on every key press. So {@link XiniQuickFixes} leaves
 * the suggestions out, and this provider loads the changed text in memory when the caret is at one of them.
 * A removal stands before the other changes of its name.
 *
 * <h2>Limits</h2>
 * An editor asks at every move of the caret, and a check takes longer in a longer file. So a request checks at most
 * eight removals, fewer in a file of more than 500 lines, one in a file of more than 2,000 lines, and
 * none in a file of more than 4,000 lines. What is not checked is not offered.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class UnusedNameActions implements CodeActionProvider {

    /**
     * The shared instance.
     */
    @NotNull
    public static final UnusedNameActions INSTANCE = new UnusedNameActions();

    /**
     * Removals that one request checks.
     */
    static final int MAX_PROOFS = 8;

    /**
     * Lines of the largest file in which removals are checked.
     */
    static final int MAX_LINES = 4_000;

    /**
     * Code of the warning about an unused variable or parameter.
     */
    private static final String UNUSED_VARIABLE = "XINI2801";

    /**
     * Code of the hint about an unused item, import or type.
     */
    private static final String UNUSED_NAME = "XINI7202";

    /**
     * How the title of every removal begins.
     */
    private static final String REMOVE = "Remove ";

    /**
     * Creates the shared instance.
     */
    private UnusedNameActions() {
    }

    /**
     * Reports whether this provider decides about a suggestion.
     *
     * @param diagnostic the diagnostic that carries it
     * @param suggestion the suggestion
     * @return whether it is a change at an unused name that is not certain
     * @throws NullPointerException if an argument is {@code null}
     */
    static boolean handles(@NotNull final Diagnostic diagnostic, @NotNull final Suggestion suggestion) {
        final String code = String.valueOf(Objects.requireNonNull(diagnostic, "diagnostic").code());
        return Objects.requireNonNull(suggestion, "suggestion").applicability() != Applicability.MACHINE_APPLICABLE
                && (code.equals(UNUSED_VARIABLE) || code.equals(UNUSED_NAME));
    }

    /**
     * Offers the changes at the unused names of a place.
     *
     * @param context the context of the request
     * @param request the place and the wanted kinds
     * @param diagnostics the diagnostics at the place
     * @return the changes, for every name its removal first
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public List<CodeAction> actions(@NotNull final FeatureContext context, @NotNull final CodeActionRequest request,
                                    @NotNull final List<FileDiagnostic> diagnostics) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(diagnostics, "diagnostics");
        if (!Objects.requireNonNull(request, "request").wants(CodeActionKind.QUICK_FIX)) {
            return List.of();
        }
        final Map<Change, List<FileDiagnostic>> changes = new LinkedHashMap<>();
        for (final boolean removal : new boolean[] {true, false}) {
            for (final FileDiagnostic diagnostic : diagnostics) {
                context.cancellation().checkCancelled();
                for (final Suggestion suggestion : diagnostic.diagnostic().suggestions()) {
                    final Change change = handles(diagnostic.diagnostic(), suggestion)
                            ? Change.of(context, suggestion) : null;
                    if (change != null && change.title().startsWith(REMOVE) == removal) {
                        changes.computeIfAbsent(change, _ -> new ArrayList<>()).add(diagnostic);
                    }
                }
            }
        }
        final List<CodeAction> actions = new ArrayList<>();
        final long lines = Math.max(1, context.text().asString().lines().limit(MAX_LINES + 1L).count());
        int proofs = (int) Math.min(MAX_PROOFS, MAX_LINES / lines);
        try (RemovalProof proof = new RemovalProof(context)) {
            for (final Map.Entry<Change, List<FileDiagnostic>> entry : changes.entrySet()) {
                final Change change = entry.getKey();
                if (change.title().startsWith(REMOVE) && (proofs-- <= 0 || !proof.holds(change.edits()))) {
                    continue;
                }
                final WorkspaceEdit.Builder edit = WorkspaceEdit.builder();
                for (final TextEdit one : change.edits()) {
                    final WorkspaceEdit.Builder _ = edit.replace(context.file(),
                            TextRange.of(one.span().start(), one.span().end()), one.replacement());
                }
                actions.add(CodeAction.of(change.title(), CodeActionKind.QUICK_FIX, edit.build())
                        .withSolved(List.copyOf(entry.getValue())));
            }
        }
        return actions;
    }

    /**
     * A change of the open document.
     *
     * @param title what the editor shows
     * @param edits the edits
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Change(@NotNull String title, @NotNull List<TextEdit> edits) {

        /**
         * Reads a suggestion.
         *
         * @param context the context of the request
         * @param suggestion the suggestion
         * @return the change, or {@code null} when it is one of another file
         */
        @Nullable
        private static Change of(@NotNull final FeatureContext context, @NotNull final Suggestion suggestion) {
            for (final TextEdit edit : suggestion.edits()) {
                if (!edit.span().unit().equals(context.unit().id())) {
                    return null;
                }
            }
            return new Change(XiniQuickFixes.titled(suggestion).title(), List.copyOf(suggestion.edits()));
        }
    }
}
