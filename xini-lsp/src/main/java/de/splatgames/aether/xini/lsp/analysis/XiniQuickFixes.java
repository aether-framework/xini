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

import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.QuickFix;
import de.splatgames.aether.nodes.ide.assist.QuickFixPolicy;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Decides which quick fix the suggestion of a diagnostic becomes.
 *
 * <p>The title is the message of the suggestion, because every suggestion of XINI says what it changes.
 *
 * <p>Every suggestion is offered. It is preferred, and part of the action that applies all safe fixes of a file, only
 * when its result is certain. Two kinds are never certain, whatever the diagnostic claims:
 * <ul>
 *   <li>the request to run the scripts of a file changes what the file is allowed to do, so it has the kind
 *       {@code quickfix.scripts.allow} of its own and is applied by hand only;</li>
 *   <li>text in a branch that is not active was never checked with the values it is written for.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniQuickFixes implements QuickFixPolicy {

    /**
     * A name in a message.
     */
    @NotNull
    private static final Pattern NAME = Pattern.compile("`([^`]*)`");

    /**
     * The shared instance.
     */
    @NotNull
    public static final XiniQuickFixes INSTANCE = new XiniQuickFixes();

    /**
     * Kind of the fix that requests the execution of the scripts of a file.
     */
    @NotNull
    static final CodeActionKind ALLOW_SCRIPTS = CodeActionKind.of("quickfix.scripts.allow");

    /**
     * Code of the diagnostic for a script of a file that does not request execution.
     */
    private static final String SCRIPTS_NOT_REQUESTED = "XINI2015";

    /**
     * Code of the diagnostic for a cast written with {@code as}.
     */
    private static final String AS_CAST = "XINI2107";

    /**
     * Code of the diagnostic for a problem in a branch that is not active.
     */
    private static final String INACTIVE_BRANCH = "XINI1716";

    /**
     * Creates the shared instance.
     */
    private XiniQuickFixes() {
    }

    /**
     * Turns one suggestion into a quick fix.
     *
     * @param context feature context of the request
     * @param diagnostic diagnostic that carries the suggestion
     * @param suggestion suggestion on units of the host
     * @return the quick fix, or {@code null} when {@link XiniCodeActions} decides about it
     * @throws NullPointerException if an argument is {@code null}
     */
    @Override
    @Nullable
    public QuickFix quickFix(@NotNull final FeatureContext context, @NotNull final FileDiagnostic diagnostic,
                             @NotNull final Suggestion suggestion) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(diagnostic, "diagnostic");
        Objects.requireNonNull(suggestion, "suggestion");
        final DiagnosticCode code = diagnostic.diagnostic().code();
        final String id = code == null ? "" : code.id();
        if (UnusedNameActions.handles(diagnostic.diagnostic(), suggestion)
                || MistakeActions.handles(diagnostic.diagnostic())) {
            return null;
        }
        // the parser proposes a conversion without knowing the type of what is cast
        if (id.equals(AS_CAST) && !converts(context, suggestion)) {
            return null;
        }
        final QuickFix fix = titled(suggestion);
        if (id.equals(SCRIPTS_NOT_REQUESTED)) {
            return fix.withKind(ALLOW_SCRIPTS).withPreferred(false).withFixAll(false);
        }
        final boolean certain = suggestion.applicability() == Applicability.MACHINE_APPLICABLE
                && !id.equals(INACTIVE_BRANCH);
        return fix.withPreferred(certain).withFixAll(certain);
    }

    /**
     * Reports whether the conversion that replaces a cast exists for what is cast and fits where it stands.
     *
     * @param context the context of the request
     * @param suggestion the change that writes the conversion, whose last edit ends with the call
     * @return whether the changed file loads and the call has the type that the cast named
     */
    private static boolean converts(@NotNull final FeatureContext context, @NotNull final Suggestion suggestion) {
        for (final TextEdit edit : suggestion.edits()) {
            if (!edit.span().unit().equals(context.unit().id())) {
                return false;
            }
        }
        final String call = suggestion.edits().stream().map(TextEdit::replacement)
                .filter(written -> written.contains(".to")).findFirst().orElse("");
        final String type = call.endsWith(".to_string()") ? "string"
                : call.substring(call.indexOf('<') + 1, Math.max(call.indexOf('<') + 1, call.indexOf('>')));
        // a single check needs no clock
        try (ChangeProof proof = new ChangeProof(context, new ProofTime(context.text().asString(), () -> 0L),
                new CheckedChanges())) {
            return proof.time().begin() && proof.yields(suggestion.edits(), type);
        }
    }

    /**
     * Gives a suggestion its own message as the title.
     *
     * <p>Without this, a fix that replaces one text with another is called "Change to" the new text, which drops what
     * the message says about it, such as that a value is converted, or the new text follows a message that is a title
     * already. The names stand in single quotes, because a list of fixes shows no formatting.
     *
     * @param suggestion suggestion on units of the host
     * @return the fix; a message that is blank or not one line leaves the title that the framework chooses
     */
    @NotNull
    static QuickFix titled(@NotNull final Suggestion suggestion) {
        final QuickFix fix = QuickFix.of(suggestion);
        final String title = suggestion.message().toPlainString().strip();
        final boolean oneLine = title.codePoints().noneMatch(character -> Character.isISOControl(character)
                || Character.getType(character) == Character.LINE_SEPARATOR
                || Character.getType(character) == Character.PARAGRAPH_SEPARATOR);
        return title.isEmpty() || !oneLine ? fix : fix.withTitle(NAME.matcher(title).replaceAll("'$1'"));
    }
}
