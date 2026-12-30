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
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Offers the changes that are offered only after the changed file has been loaded, and the other changes at a name
 * that nothing uses.
 *
 * <p>The diagnostics carry these changes as suggestions. Whether a removal keeps the rest of the file as it is, or
 * whether the conversion that replaces a cast exists for what is cast, takes another load to know, which would be too
 * much for every place on every key press. So {@link XiniQuickFixes} leaves the suggestions out, and this provider
 * loads the changed text in memory when the caret is at one of them. Conversions stand before removals, and removals
 * before the other changes.
 *
 * <h2>Limits</h2>
 * {@link ProofTime} says how many changes a request checks, casts before removals. What is not checked is not offered.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ProvenActions {

    /**
     * Code of the warning about an unused variable or parameter.
     */
    private static final String UNUSED_VARIABLE = "XINI2801";

    /**
     * Code of the hint about an unused item, import or type.
     */
    private static final String UNUSED_NAME = "XINI7202";

    /**
     * Code of the hint about a variable whose value only goes back in the next statement.
     */
    private static final String REDUNDANT_VARIABLE = "XINI7206";

    /**
     * Code of the error about a cast, for which the parser proposes a conversion without knowing the type of what is
     * cast.
     */
    private static final String AS_CAST = "XINI2107";

    /**
     * Code of the error about a body without its result. Its changes need no load, but they are laid out as the file
     * is.
     */
    private static final String MISSING_RETURN = "XINI2325";

    /**
     * Codes of the errors about a name that does not exist, for which the message may know a similar one.
     */
    @NotNull
    private static final Set<String> UNKNOWN_NAMES = Set.of("XINI2201", "XINI2209", "XINI2501");

    /**
     * How the title of a change to another name begins.
     */
    private static final String CHANGE = "Change to `";

    /**
     * How the title of every removal begins.
     */
    private static final String REMOVE = "Remove ";

    /**
     * Not instantiable.
     */
    private ProvenActions() {
    }

    /**
     * Reports whether this provider decides about a suggestion.
     *
     * @param diagnostic the diagnostic that carries it
     * @param suggestion the suggestion
     * @return whether it is a change at an unused name that is not certain, a conversion for a cast, a change at a
     *         missing return or at a redundant variable, or a similar name for one that does not exist
     * @throws NullPointerException if an argument is {@code null}
     */
    static boolean handles(@NotNull final Diagnostic diagnostic, @NotNull final Suggestion suggestion) {
        final String code = String.valueOf(Objects.requireNonNull(diagnostic, "diagnostic").code());
        final boolean certain = Objects.requireNonNull(suggestion, "suggestion").applicability()
                == Applicability.MACHINE_APPLICABLE;
        return code.equals(AS_CAST) || code.equals(MISSING_RETURN) || code.equals(REDUNDANT_VARIABLE)
                || !certain && (code.equals(UNUSED_VARIABLE) || code.equals(UNUSED_NAME))
                || isSimilar(diagnostic, suggestion);
    }

    /**
     * Finds the messages that still hold when closed files changed without a notice.
     *
     * @param proof the checks of the request
     * @return where the messages begin whose code is one that other files decide about, by code and with a list for
     *         each such code; empty when the host has the current text of every file
     * @throws NullPointerException if {@code proof} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static Map<String, List<Integer>> remaining(@NotNull final ChangeProof proof) {
        final Map<String, List<Integer>> remaining = new HashMap<>();
        if (!Objects.requireNonNull(proof, "proof").changedFiles().isEmpty()) {
            UNKNOWN_NAMES.forEach(code -> remaining.put(code, proof.places(code)));
            MistakeFixes.CODES.forEach(code -> remaining.put(code, proof.places(code)));
            remaining.put(MISSING_RETURN, proof.places(MISSING_RETURN));
        }
        return remaining;
    }

    /**
     * Reports whether a diagnostic of the host does not hold for what closed files have on disk.
     *
     * @param remaining the messages that hold, from {@link #remaining(ChangeProof)}
     * @param diagnostic the diagnostic, which the host computed with its own texts
     * @return whether it is one that other files decide about and the load does not report it
     * @throws NullPointerException if an argument is {@code null}
     */
    static boolean isObsolete(@NotNull final Map<String, List<Integer>> remaining,
                              @NotNull final FileDiagnostic diagnostic) {
        final List<Integer> places = Objects.requireNonNull(remaining, "remaining")
                .get(String.valueOf(Objects.requireNonNull(diagnostic, "diagnostic").diagnostic().code()));
        return places != null && !places.contains(diagnostic.range().start());
    }

    /**
     * Finds the value that a change leaves where it is.
     *
     * @param edits the edits, one in front of the value and one behind it
     * @return the part of the text between them
     */
    @NotNull
    private static TextRange between(@NotNull final List<TextEdit> edits) {
        return TextRange.of(edits.getFirst().span().end(), edits.getLast().span().start());
    }

    /**
     * Reports whether a suggestion writes a similar name for one that does not exist.
     *
     * @param diagnostic the diagnostic that carries it
     * @param suggestion the suggestion
     * @return whether it is one that is not certain and changes nothing but a name in the file of the diagnostic
     */
    private static boolean isSimilar(@NotNull final Diagnostic diagnostic, @NotNull final Suggestion suggestion) {
        final Span span = diagnostic.anchorSpan();
        return UNKNOWN_NAMES.contains(String.valueOf(diagnostic.code())) && span != null
                && suggestion.applicability() != Applicability.MACHINE_APPLICABLE && suggestion.edits().size() == 1
                && suggestion.edits().getFirst().span().unit().equals(span.unit())
                && suggestion.message().toPlainString().startsWith(CHANGE);
    }

    /**
     * Offers similar names for those of a place that do not exist.
     *
     * <p>A name whose type does not fit is left out if there is another change for the mistake. The check takes what is
     * left of the time of the request, and a name that was not checked is offered.
     *
     * @param context the context of the request
     * @param proof the checks of the request
     * @param diagnostics the diagnostics at the place
     * @param others the other changes of the request
     * @return the changes
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static List<CodeAction> similar(@NotNull final FeatureContext context, @NotNull final ChangeProof proof,
                                    @NotNull final List<FileDiagnostic> diagnostics,
                                    @NotNull final List<CodeAction> others) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(proof, "proof");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(others, "others");
        final List<CodeAction> actions = new ArrayList<>();
        for (final FileDiagnostic diagnostic : diagnostics) {
            context.cancellation().checkCancelled();
            final boolean isOnly = others.stream().noneMatch(other -> other.solved().contains(diagnostic));
            for (final Suggestion suggestion : diagnostic.diagnostic().suggestions()) {
                if (!isSimilar(diagnostic.diagnostic(), suggestion)
                        || !suggestion.edits().getFirst().span().unit().equals(context.unit().id())
                        || !isOnly && proof.guard().holds(() -> proof.misfits(suggestion.edits()))) {
                    continue;
                }
                final TextEdit name = suggestion.edits().getFirst();
                actions.add(CodeAction.of(XiniQuickFixes.titled(suggestion).title(), CodeActionKind.QUICK_FIX,
                        WorkspaceEdit.builder().replace(context.file(), TextRange.of(name.span().start(),
                                name.span().end()), name.replacement()).build()).withSolved(List.of(diagnostic)));
            }
        }
        return actions;
    }

    /**
     * Offers the changes of a place that this provider decides about, but for similar names.
     *
     * @param context the context of the request
     * @param proof the checks of the request
     * @param diagnostics the diagnostics at the place
     * @return the changes, for every name its removal first
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static List<CodeAction> actions(@NotNull final FeatureContext context, @NotNull final ChangeProof proof,
                                    @NotNull final List<FileDiagnostic> diagnostics) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(proof, "proof");
        Objects.requireNonNull(diagnostics, "diagnostics");
        final Map<Change, List<FileDiagnostic>> changes = new LinkedHashMap<>();
        for (final FileDiagnostic diagnostic : diagnostics) {
            context.cancellation().checkCancelled();
            for (final Suggestion suggestion : diagnostic.diagnostic().suggestions()) {
                final Change change = handles(diagnostic.diagnostic(), suggestion)
                        && !isSimilar(diagnostic.diagnostic(), suggestion) ? proof.guard().one(
                        () -> Change.of(context, diagnostic.diagnostic(), suggestion)) : null;
                if (change != null) {
                    changes.computeIfAbsent(change, _ -> new ArrayList<>()).add(diagnostic);
                }
            }
        }
        final List<CodeAction> actions = new ArrayList<>();
        for (final Map.Entry<Change, List<FileDiagnostic>> entry : changes.entrySet().stream()
                .sorted(Comparator.comparingInt(one -> one.getKey().rank())).toList()) {
            final Change change = entry.getKey();
            final String type = change.type();
            if (type != null) {
                if (!proof.guard().holds(() -> proof.yields(change.edits(), type))) {
                    continue;
                }
            } else if (change.title().startsWith(REMOVE)
                    && !proof.guard().holds(() -> proof.holds(change.edits()))
                    || change.title().equals(RedundantVariables.TITLE)
                    && !proof.guard().holds(() -> proof.moves(change.edits(), between(change.edits())))) {
                continue;
            }
            final WorkspaceEdit.Builder edit = WorkspaceEdit.builder();
            for (final TextEdit one : change.edits()) {
                final WorkspaceEdit.Builder _ = edit.replace(context.file(),
                        TextRange.of(one.span().start(), one.span().end()), one.replacement());
            }
            actions.add(CodeAction.of(change.title(), change.kind(), edit.build())
                    .withSolved(List.copyOf(entry.getValue())));
        }
        return actions;
    }

    /**
     * A change of the open document.
     *
     * @param title what the editor shows
     * @param edits the edits
     * @param type the type that the call of a conversion must have, or {@code null} for every other change
     * @param kind the kind of the action
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Change(@NotNull String title, @NotNull List<TextEdit> edits, @Nullable String type,
                          @NotNull CodeActionKind kind) {

        /**
         * Reads a suggestion.
         *
         * @param context the context of the request
         * @param diagnostic the diagnostic that carries it
         * @param suggestion the suggestion, for a cast one whose last edit ends with the call of the conversion
         * @return the change, or {@code null} when it is one of another file
         */
        @Nullable
        private static Change of(@NotNull final FeatureContext context, @NotNull final Diagnostic diagnostic,
                                 @NotNull final Suggestion suggestion) {
            for (final TextEdit edit : suggestion.edits()) {
                if (!edit.span().unit().equals(context.unit().id())) {
                    return null;
                }
            }
            final String title = XiniQuickFixes.titled(suggestion).title();
            final String code = String.valueOf(diagnostic.code());
            if (code.equals(MISSING_RETURN)
                    && suggestion.edits().getFirst().replacement().stripTrailing().endsWith(";")) {
                final MissingReturn.Laid laid = MissingReturn.layOut(context.text().asString(),
                        suggestion.edits().getFirst());
                return new Change(title, List.of(laid.edit()), null, laid.kind());
            }
            return new Change(title, List.copyOf(suggestion.edits()),
                    code.equals(AS_CAST) ? converted(suggestion) : null, CodeActionKind.QUICK_FIX);
        }

        /**
         * Orders the changes: a request checks what an error needs before what a hint proposes, and a removal before
         * the other changes of its name.
         *
         * @return the lower, the earlier
         */
        private int rank() {
            if (this.type != null) {
                return 0;
            }
            return this.title.startsWith(REMOVE) ? 1 : 2;
        }

        /**
         * Names the type that the call of a conversion has.
         *
         * @param suggestion the change that writes the conversion
         * @return the name of the type
         */
        @NotNull
        private static String converted(@NotNull final Suggestion suggestion) {
            final String call = suggestion.edits().stream().map(TextEdit::replacement)
                    .filter(written -> written.contains(".to")).findFirst().orElse("");
            return call.endsWith(".to_string()") ? "string"
                    : call.substring(call.indexOf('<') + 1, Math.max(call.indexOf('<') + 1, call.indexOf('>')));
        }
    }
}
