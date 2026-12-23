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
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionProvider;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Offers changes for mistakes that take a look at the whole file to repair.
 *
 * <p>A function that does not exist is declared with the types of its call, a declaration gets the type of its value, a
 * call gets the arguments it lacks, and so on. Every change is applied in memory first and offered only when the
 * mistake is gone and no other message has come. None is ever preferred or part of the action for all fixes, because
 * only the user knows what was meant.
 *
 * <p>A change of a key can break a file that includes this one. When an open file that does has the name of the key in
 * it, no such change is offered.
 *
 * <h2>Limits</h2>
 * An editor asks at every move of the caret, and a check takes longer in a longer file. So a request checks at most
 * eight changes, fewer in a file of more than 500 lines, one in a file of more than 2,000 lines, and none in a file of
 * more than 4,000 lines.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class MistakeActions implements CodeActionProvider {

    /**
     * The shared instance.
     */
    @NotNull
    static final MistakeActions INSTANCE = new MistakeActions();

    /**
     * Code of the error about a key without a value, whose change of the type is passed on.
     */
    private static final String WITHOUT_VALUE = "XINI1106";

    /**
     * Largest number of open files that are loaded to see what they include.
     */
    private static final int MAX_FILES = 8;

    /**
     * Creates the shared instance.
     */
    private MistakeActions() {
    }

    /**
     * Reports whether this provider decides about a suggestion.
     *
     * @param diagnostic the diagnostic that carries it
     * @return whether the suggestion changes the type of a key, which other files may set
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     */
    static boolean handles(@NotNull final Diagnostic diagnostic) {
        return String.valueOf(Objects.requireNonNull(diagnostic, "diagnostic").code()).equals(WITHOUT_VALUE);
    }

    /**
     * Offers the changes at the mistakes of a place.
     *
     * @param context the context of the request
     * @param request the place and the wanted kinds
     * @param diagnostics the diagnostics at the place
     * @return the changes in the order of the diagnostics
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
        final Map<MistakeFixes.Proposal, List<FileDiagnostic>> offered = new LinkedHashMap<>();
        final List<FileDiagnostic> mistakes = new ArrayList<>();
        for (final FileDiagnostic diagnostic : diagnostics) {
            context.cancellation().checkCancelled();
            if (handles(diagnostic.diagnostic())) {
                optional(context, diagnostic, offered);
            } else if (MistakeFixes.CODES.contains(String.valueOf(diagnostic.diagnostic().code()))) {
                mistakes.add(diagnostic);
            }
        }
        final long lines = Math.max(1, context.text().asString().lines()
                .limit(UnusedNameActions.MAX_LINES + 1L).count());
        final int proofs = (int) Math.min(UnusedNameActions.MAX_PROOFS, UnusedNameActions.MAX_LINES / lines);
        if (!mistakes.isEmpty() && proofs > 0) {
            try (ChangeProof proof = new ChangeProof(context)) {
                proven(context, proof, mistakes.subList(0, Math.min(proofs, mistakes.size())), offered);
            }
        }
        final List<CodeAction> actions = new ArrayList<>();
        offered.forEach((change, solved) -> {
            final WorkspaceEdit.Builder edit = WorkspaceEdit.builder();
            for (final TextEdit one : change.edits()) {
                final WorkspaceEdit.Builder _ = edit.replace(context.file(),
                        TextRange.of(one.span().start(), one.span().end()), one.replacement());
            }
            actions.add(CodeAction.of(change.title(), CodeActionKind.QUICK_FIX, edit.build())
                    .withSolved(List.copyOf(solved)));
        });
        return actions;
    }

    /**
     * Collects the changes that repair a mistake without another message.
     *
     * @param context the context of the request
     * @param proof the load of the request
     * @param mistakes the mistakes
     * @param offered receives the changes
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private static void proven(@NotNull final FeatureContext context, @NotNull final ChangeProof proof,
                               @NotNull final List<FileDiagnostic> mistakes,
                               @NotNull final Map<MistakeFixes.Proposal, List<FileDiagnostic>> offered) {
        final MistakeFixes fixes = new MistakeFixes(context, proof);
        final Map<MistakeFixes.Proposal, List<FileDiagnostic>> proposals = new LinkedHashMap<>();
        for (final FileDiagnostic mistake : mistakes) {
            for (final MistakeFixes.Proposal proposal : fixes.of(mistake.diagnostic())) {
                proposals.computeIfAbsent(proposal, _ -> new ArrayList<>()).add(mistake);
            }
        }
        proposals.forEach((proposal, solved) -> {
            if ((proposal.key() == null || !isMentioned(context, proposal.key()))
                    && proof.repairs(proposal.edits(), String.valueOf(solved.getFirst().diagnostic().code()))) {
                offered.computeIfAbsent(proposal, _ -> new ArrayList<>()).addAll(solved);
            }
        });
    }

    /**
     * Passes on the suggestion that allows a key to have no value, unless another open file names the key.
     *
     * @param context the context of the request
     * @param diagnostic the error about the key without a value
     * @param offered receives the change
     */
    private static void optional(@NotNull final FeatureContext context, @NotNull final FileDiagnostic diagnostic,
                                 @NotNull final Map<MistakeFixes.Proposal, List<FileDiagnostic>> offered) {
        final String key = context.text().asString()
                .substring(diagnostic.range().start(), diagnostic.range().end());
        for (final Suggestion suggestion : diagnostic.diagnostic().suggestions()) {
            if (suggestion.edits().stream().allMatch(edit -> edit.span().unit().equals(context.unit().id()))
                    && !isMentioned(context, key)) {
                offered.computeIfAbsent(new MistakeFixes.Proposal(XiniQuickFixes.titled(suggestion).title(),
                        List.copyOf(suggestion.edits()), key), _ -> new ArrayList<>()).add(diagnostic);
            }
        }
    }

    /**
     * Reports whether another open file that includes this one has a name in it.
     *
     * @param context the context of the request
     * @param key the key, with its sections or without
     * @return whether the last part of the key stands in such a file as a word
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private static boolean isMentioned(@NotNull final FeatureContext context, @NotNull final String key) {
        final Pattern word = Pattern.compile("(?<![\\p{L}\\p{N}_])"
                + Pattern.quote(key.substring(key.lastIndexOf('.') + 1)) + "(?![\\p{L}\\p{N}_])");
        int read = 0;
        for (final FileId file : context.analysis().openFiles()) {
            context.cancellation().checkCancelled();
            final ParsedFile parsed = file.equals(context.file()) ? null : context.syntax(file);
            if (parsed != null && word.matcher(parsed.text().asString()).find()
                    && (++read > MAX_FILES || isIncluding(context, file))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether another file includes the file of the request, over other files or itself.
     *
     * @param context the context of the request
     * @param file the other file
     * @return whether it does, or whether that is unknown because a file is missing
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private static boolean isIncluding(@NotNull final FeatureContext context, @NotNull final FileId file) {
        try (XiniEditorLoad load = XiniEditorLoad.openShared(context, context.analysis().path(file))) {
            return !load.isLoaded() || !load.graph().isComplete() || load.graph().documents().stream()
                    .anyMatch(document -> document.unit().resource().canonical().equals(context.path().value()));
        }
    }
}
