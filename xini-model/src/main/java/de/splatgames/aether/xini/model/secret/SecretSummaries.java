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

package de.splatgames.aether.xini.model.secret;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.diagnostic.XiniPreprocessCodes;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.syntax.diagnostic.XiniModifierSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * Decides when the diagnostics of a load may only be shown as fixed code summaries, and builds those summaries.
 *
 * <p>Masking the source text of a {@code secret} value does not mask the messages about it: a recovered key, a value
 * fragment quoted by a lexer error, the literal of a script or the path a script derives a value from can all carry
 * secret text into a message. So a load that writes a secret and fails shows no message and no source line of its
 * own: every diagnostic is reduced to the summary of its code, its labels lose their messages and it has no notes.
 * {@link SecretJudge} applies this to every view of the diagnostics of a load: the library facade renders a failed
 * load with it, and the language server publishes the diagnostics of an editor check with it.
 *
 * <p>A load fails when its diagnostics hold an error, or when one of them is the warning copy of a problem in a
 * branch not taken: that copy quotes the original message, and a malformed secret entry can leave its would-be value
 * in the position of its key.
 *
 * <p>A failed load counts as writing a secret when the raw text of any of its files contains, wherever it stands, a
 * word that is {@code secret} or at most two edits away from it, or when the load reports an unknown modifier or a
 * reserved {@code @} annotation, whatever the word is. The tokens of a broken file do not decide: a literal, a comment
 * or a script left open takes the modifiers after it into its own text, and the closing quote of a later secret can
 * end that literal, so that the secret value stands in the open and no {@code secret} token is left. For the same
 * reason the place of a word on its line does not decide. Letters are compared without case and in their
 * compatibility form, so full-width letters count as well. Characters that show nothing or stand for a broken byte,
 * such as control, format and combining characters or the replacement character, neither join nor part words for
 * certain: the word around them and every run between two of them count. A UTF-16 file read as UTF-8 is covered by
 * this. The words {@code secure}, {@code secured} and {@code socket} count for nothing: they are ordinary words of
 * configuration files and no plausible misspelling. Other ordinary words that are as close, such as {@code regret} or
 * {@code secrecy}, and a file that mentions {@code secret} only in a comment get summaries too; that is accepted,
 * because a summary too many costs a message and a message too many costs a secret. A close word decides nothing else:
 * it neither adds a diagnostic nor changes one.
 *
 * <p>A load that does not fail is judged by {@link SecretHits#shortensWarnings()}, and {@link #writtenSecret} answers
 * by its tokens whether its source lines need a mask.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class SecretSummaries {

    /**
     * Number of tokens between cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Message of a diagnostic without a code.
     */
    private static final String UNCODED_SUMMARY = "internal error";

    /**
     * Prevents construction of the utility class.
     */
    private SecretSummaries() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns whether the diagnostics of a load may only be shown as summaries.
     *
     * @param graph source graph of the load, complete or failed
     * @param diagnostics every diagnostic the view shows of the load
     * @param cancellation cooperative cancellation token
     * @return whether the load fails and counts as writing a secret
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    public static boolean summarise(@NotNull final XiniSourceGraph graph,
                                    @NotNull final DiagnosticList diagnostics,
                                    @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        return fails(diagnostics) && (reportsUnknownModifier(graph, diagnostics, cancellation)
                || writtenSecret(graph, diagnostics, cancellation) || mentionsSecret(graph, cancellation));
    }

    /**
     * Returns whether a load writes a secret anywhere, in an active or an inactive part of any of its files.
     *
     * @param graph source graph of the load, complete or failed
     * @param diagnostics diagnostics of the load
     * @param cancellation cooperative cancellation token
     * @return whether a {@code secret} modifier is written or proposed by the parser
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    public static boolean writtenSecret(@NotNull final XiniSourceGraph graph,
                                        @NotNull final DiagnosticList diagnostics,
                                        @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        if (matchesSecretModifier(diagnostics)) {
            return true;
        }
        final Set<SourceId> parsed = new HashSet<>();
        int tokenCount = 0;
        for (final XiniDocument document : graph.documents()) {
            cancellation.checkCancelled();
            parsed.add(document.unit().id());
            for (final SyntaxToken token : document.syntax().root().descendantTokens()) {
                if (++tokenCount % POLL_INTERVAL == 0) {
                    cancellation.checkCancelled();
                }
                if (token.kind() == XiniKind.SECRET.kind()) {
                    return true;
                }
            }
        }
        for (final SourceUnit unit : graph.sources().units()) {
            cancellation.checkCancelled();
            if (!parsed.contains(unit.id()) && unit.text().asString().contains("secret")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether any modifier of the load is unknown or a reserved annotation, in an active or an inactive part
     * of any of its files.
     *
     * <p>A word that is no modifier may stand for any of them, however little it looks like {@code secret}.
     *
     * @param graph source graph of the load, complete or failed
     * @param diagnostics diagnostics of the load
     * @param cancellation cooperative cancellation token
     * @return whether an unknown modifier is among the diagnostics of the load or of one of its documents
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.1.1
     */
    private static boolean reportsUnknownModifier(@NotNull final XiniSourceGraph graph,
                                                  @NotNull final DiagnosticList diagnostics,
                                                  @NotNull final Cancellation cancellation) {
        if (hasUnknownModifier(diagnostics)) {
            return true;
        }
        for (final XiniDocument document : graph.documents()) {
            cancellation.checkCancelled();
            if (hasUnknownModifier(document.diagnostics())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether a list holds the report of an unknown modifier.
     *
     * @param diagnostics diagnostics to search
     * @return whether one of them has the code of an unknown modifier or of a reserved annotation
     * @since 0.1.1
     */
    private static boolean hasUnknownModifier(@NotNull final DiagnosticList diagnostics) {
        for (final Diagnostic diagnostic : diagnostics) {
            if (XiniModifierSyntaxCodes.UNKNOWN_MODIFIER.equals(diagnostic.code())
                    || XiniSyntaxCodes.RESERVED_ANNOTATION.equals(diagnostic.code())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether the raw text of any file of the load holds {@code secret} or a word close to it.
     *
     * @param graph source graph of the load, complete or failed
     * @param cancellation cooperative cancellation token
     * @return whether one text holds such a word
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.1.1
     */
    private static boolean mentionsSecret(@NotNull final XiniSourceGraph graph,
                                          @NotNull final Cancellation cancellation) {
        final Set<SourceId> searched = new HashSet<>();
        for (final SourceUnit unit : graph.sources().units()) {
            searched.add(unit.id());
            if (mentionsSecret(unit.text().asString(), cancellation)) {
                return true;
            }
        }
        for (final XiniDocument document : graph.documents()) {
            final SourceUnit unit = document.unit();
            if (searched.add(unit.id()) && mentionsSecret(unit.text().asString(), cancellation)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether a text contains {@code secret} or a word close to it.
     *
     * @param text raw text of one file
     * @param cancellation cooperative cancellation token
     * @return whether the text holds such a word
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.1.1
     */
    private static boolean mentionsSecret(@NotNull final String text, @NotNull final Cancellation cancellation) {
        final boolean[] found = new boolean[1];
        SecretWords.search(text, cancellation, (start, end) -> {
            found[0] = true;
            return false;
        });
        return found[0];
    }

    /**
     * Returns whether an unknown-modifier diagnostic, or its inactive-branch copy, proposes {@code secret}.
     *
     * <p>The parser owns typo matching and inactive branches keep its suggestions. Reusing that suggestion rather
     * than matching the source text again keeps the safeguard identical to the diagnostic the user sees.
     *
     * @param diagnostics diagnostics of the load
     * @return whether an unknown modifier is matched to {@code secret}
     * @throws NullPointerException if {@code diagnostics} is {@code null}
     */
    public static boolean matchesSecretModifier(@NotNull final DiagnosticList diagnostics) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        for (final Diagnostic diagnostic : diagnostics) {
            if (!XiniModifierSyntaxCodes.UNKNOWN_MODIFIER.equals(diagnostic.code())
                    && !XiniPreprocessCodes.INACTIVE_BRANCH.equals(diagnostic.code())) {
                continue;
            }
            for (final Suggestion suggestion : diagnostic.suggestions()) {
                for (final TextEdit edit : suggestion.edits()) {
                    if (edit.replacement().equals("secret")) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Returns whether the diagnostics of a load count as failed for the summary rule.
     *
     * @param diagnostics diagnostics of the load
     * @return whether an error, or the warning copy of a problem in a branch not taken, is among them
     * @throws NullPointerException if {@code diagnostics} is {@code null}
     */
    public static boolean fails(@NotNull final DiagnosticList diagnostics) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        if (diagnostics.hasErrors()) {
            return true;
        }
        for (final Diagnostic diagnostic : diagnostics) {
            if (XiniPreprocessCodes.INACTIVE_BRANCH.equals(diagnostic.code())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Rebuilds one diagnostic in summary form.
     *
     * <p>The message is the summary of {@code code}, whether the diagnostic has a position or not. Labels keep their
     * spans and styles without messages, tags and severity are kept, and notes, suggestions, trace and payload are
     * dropped.
     *
     * @param source diagnostic to reduce
     * @param code code the summary is shown under
     * @return the summary diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Diagnostic summary(@NotNull final Diagnostic source, @NotNull final DiagnosticCode code) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(code, "code");
        return summary(source, code, UnaryOperator.identity());
    }

    /**
     * Rebuilds one diagnostic in summary form at another place.
     *
     * @param source diagnostic to reduce
     * @param code code the summary is shown under, or {@code null} for a defect report of the framework, which is
     *             shown with a fixed message
     * @param place gives the span a label is shown at for the span it has
     * @return the summary diagnostic
     * @since 0.2.0
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    static Diagnostic summary(@NotNull final Diagnostic source, @Nullable final DiagnosticCode code,
                              @NotNull final UnaryOperator<Span> place) {
        final Diagnostic.Builder builder = code == null
                ? Diagnostic.builder(source.severity(), Message.text(UNCODED_SUMMARY))
                : Diagnostic.builder(code, Message.text(code.summary()));
        for (final Label label : source.labels()) {
            builder.label(new Label(place.apply(label.span()), null, label.style()));
        }
        for (final DiagnosticTag tag : source.tags()) {
            builder.tag(tag);
        }
        return builder.build().withSeverity(source.severity());
    }
}
