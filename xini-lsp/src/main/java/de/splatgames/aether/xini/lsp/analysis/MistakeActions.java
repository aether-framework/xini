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
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Offers changes for mistakes that take a look at the whole file to repair.
 *
 * <p>A function that does not exist is declared with the types of its call, a declaration gets the type of its value, a
 * call gets the arguments it lacks, and so on. Every change is applied in memory first and offered only when the
 * mistake is gone and no other message has come. None is ever preferred or part of the action for all fixes, because
 * only the user knows what was meant.
 *
 * <p>A change of a key, a function or a constant can break a file that includes this one. When such a file has the name
 * in it, open or closed, no change of its type is offered.
 *
 * <h2>Limits</h2>
 * {@link ProofTime} says how many changes a request checks. What is not checked is not offered.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class MistakeActions {

    /**
     * Code of the error about a key without a value, whose change of the type is passed on.
     */
    private static final String WITHOUT_VALUE = "XINI1106";

    /**
     * Code of the error about a word of another language, whose change of the parser is not checked against the types.
     */
    private static final String FOREIGN_WORD = "XINI2106";

    /**
     * Code of the message about a pattern that names a variant without its enum.
     */
    private static final String LONE_VARIANT = "XINI2811";

    /**
     * Largest number of open files that are loaded to see what they include.
     */
    private static final int MAX_FILES = 8;

    /**
     * Not instantiable.
     */
    private MistakeActions() {
    }

    /**
     * Reports whether this provider decides about a suggestion.
     *
     * @param diagnostic the diagnostic that carries it
     * @return whether the suggestion changes the type of a key, which other files may set, or writes the XINI word for
     *         one of another language, which this provider offers only where it fits
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     */
    static boolean handles(@NotNull final Diagnostic diagnostic) {
        final String code = String.valueOf(Objects.requireNonNull(diagnostic, "diagnostic").code());
        return code.equals(WITHOUT_VALUE) || code.equals(FOREIGN_WORD);
    }

    /**
     * Reports whether a change writes the enum in front of a variant in a pattern.
     *
     * @param action the change
     * @return whether it does
     * @throws NullPointerException if {@code action} is {@code null}
     */
    static boolean isVariant(@NotNull final CodeAction action) {
        return Objects.requireNonNull(action, "action").solved().stream().anyMatch(
                solved -> String.valueOf(solved.diagnostic().code()).equals(LONE_VARIANT));
    }

    /**
     * Offers the changes at the mistakes of a place.
     *
     * @param context the context of the request
     * @param proof the checks of the request
     * @param including looks into the closed files that can include the document
     * @param diagnostics the diagnostics at the place
     * @param marks whether their messages have a mark behind a backquote inside a name or a value
     * @return the changes, those of an inner mistake before those of one around it
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static List<CodeAction> actions(@NotNull final FeatureContext context, @NotNull final ChangeProof proof,
                                    @NotNull final IncludingTexts including,
                                    @NotNull final List<FileDiagnostic> diagnostics, final boolean marks) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(proof, "proof");
        Objects.requireNonNull(including, "including");
        Objects.requireNonNull(diagnostics, "diagnostics");
        final Predicate<String> isMentioned = key -> isMentioned(context, key, including, proof);
        final Map<MistakeFixes.Proposal, List<FileDiagnostic>> offered = new LinkedHashMap<>();
        final List<FileDiagnostic> mistakes = new ArrayList<>();
        for (final FileDiagnostic diagnostic : diagnostics) {
            context.cancellation().checkCancelled();
            if (MistakeFixes.CODES.contains(String.valueOf(diagnostic.diagnostic().code()))) {
                mistakes.add(diagnostic);
            }
        }
        if (!mistakes.isEmpty() && proof.time().isChecked()) {
            mistakes.sort(Comparator.comparingInt(mistake -> mistake.range().length()));
            proven(context, proof, mistakes.subList(0, Math.min(ProofTime.MAX_PROOFS, mistakes.size())), marks,
                    isMentioned, offered);
        }
        final List<CodeAction> actions = new ArrayList<>();
        offered.forEach((change, solved) -> actions.addAll(proof.guard().all(() -> {
            final WorkspaceEdit.Builder edit = WorkspaceEdit.builder();
            for (final TextEdit one : change.edits()) {
                final WorkspaceEdit.Builder _ = edit.replace(context.file(),
                        TextRange.of(one.span().start(), one.span().end()), one.replacement());
            }
            return List.of(CodeAction.of(change.title(), ValueSelection.of(change.edits(), ChangeProof.TODO),
                    edit.build()).withSolved(List.copyOf(solved)));
        })));
        return actions;
    }

    /**
     * Collects the changes that repair a mistake without another message.
     *
     * @param context the context of the request
     * @param proof the load of the request
     * @param mistakes the mistakes, the shortest first
     * @param marks whether their messages have a mark behind a backquote inside a name or a value
     * @param isMentioned tells whether a file that includes this one has the name of a key in it
     * @param offered receives the changes
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private static void proven(@NotNull final FeatureContext context, @NotNull final ChangeProof proof,
                               @NotNull final List<FileDiagnostic> mistakes, final boolean marks,
                               @NotNull final Predicate<String> isMentioned,
                               @NotNull final Map<MistakeFixes.Proposal, List<FileDiagnostic>> offered) {
        final MistakeFixes fixes = new MistakeFixes(context, proof, marks);
        final Map<MistakeFixes.Proposal, List<FileDiagnostic>> proposals = new LinkedHashMap<>();
        for (final FileDiagnostic mistake : mistakes) {
            for (final MistakeFixes.Proposal proposal : proof.guard().all(() -> fixes.of(mistake.diagnostic()))) {
                // of two calls in each other, the one around the caret is meant
                if (proposals.entrySet().stream().noneMatch(inner -> inner.getValue().getFirst() != mistake
                        && !inner.getKey().equals(proposal)
                        && inner.getKey().title().equals(proposal.title())
                        && isAround(mistake, inner.getValue().getFirst()))) {
                    proposals.computeIfAbsent(proposal, _ -> new ArrayList<>()).add(mistake);
                }
            }
        }
        proposals.forEach((proposal, solved) -> {
            // the same change with another type, for the case that the first one does not fit
            final boolean isAnother = offered.entrySet().stream().anyMatch(one -> one.getValue().getFirst()
                    == solved.getFirst() && one.getKey().title().equals(proposal.title()));
            if (!isAnother && proof.guard().holds(() -> (proposal.key() == null || !isMentioned.test(proposal.key()))
                    && proof.repairs(proposal.edits(), String.valueOf(solved.getFirst().diagnostic().code())))) {
                offered.computeIfAbsent(proposal, _ -> new ArrayList<>()).addAll(solved);
            }
        });
    }

    /**
     * Reports whether a mistake encloses another one.
     *
     * @param outer the mistake
     * @param inner the other one
     * @return whether the range of the other one is a part of its range
     */
    private static boolean isAround(@NotNull final FileDiagnostic outer, @NotNull final FileDiagnostic inner) {
        return outer.range().start() <= inner.range().start() && outer.range().end() >= inner.range().end();
    }

    /**
     * Reports whether another file that includes this one has a name in it, or an inactive branch of this load.
     *
     * @param context the context of the request
     * @param key the last part of the key
     * @param including looks into the closed files
     * @param proof the load of the request
     * @return whether it stands in such a file as a word, or whether that is unknown
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private static boolean isMentioned(@NotNull final FeatureContext context, @NotNull final String key,
                                       @NotNull final IncludingTexts including, @NotNull final ChangeProof proof) {
        final Pattern word = word(key);
        if (proof.isInactive(word)) {
            return true;
        }
        int read = 0;
        for (final FileId file : context.analysis().openFiles()) {
            context.cancellation().checkCancelled();
            final ParsedFile parsed = file.equals(context.file()) ? null : context.syntax(file);
            if (parsed != null && word.matcher(parsed.text().asString()).find()
                    && (++read > MAX_FILES || isIncluding(context, file))) {
                return true;
            }
        }
        return including.mention(context, word, proof.time()::isOver);
    }

    /**
     * Finds a name as another place can write it, also with escapes inside quotes.
     *
     * @param name the name
     * @return a pattern that finds the name as a whole word
     */
    @NotNull
    private static Pattern word(@NotNull final String name) {
        final StringBuilder word = new StringBuilder("(?<![\\p{L}\\p{N}_])");
        name.codePoints().forEach(symbol -> {
            final String written = Character.toString(symbol);
            word.append("(?:").append(Pattern.quote(written))
                    .append(Character.isLetterOrDigit(symbol) || symbol == '_' ? "" : "|\\\\[^u]").append('|');
            written.chars().forEach(unit -> word.append("\\\\u(?i:")
                    .append(String.format(Locale.ROOT, "%04x", unit)).append(')'));
            word.append(')');
        });
        return Pattern.compile(word.append("(?![\\p{L}\\p{N}_])").toString());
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
