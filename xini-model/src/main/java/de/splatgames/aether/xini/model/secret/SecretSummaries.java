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
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.diagnostic.XiniPreprocessCodes;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.syntax.diagnostic.XiniModifierSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Decides when the diagnostics of a load may only be shown as fixed code summaries, and builds those summaries.
 *
 * <p>Masking the source text of a {@code secret} value does not mask the messages about it: a recovered key, a value
 * fragment quoted by a lexer error, the literal of a script or the path a script derives a value from can all carry
 * secret text into a message. So a load that writes a secret and fails shows no message and no source line of its
 * own: every diagnostic that has a position is reduced to the summary of its code, its labels lose their messages and
 * it has no notes. This is the one rule for every view of the diagnostics of a load: the library facade renders a
 * failed load with it, and the language server publishes the diagnostics of an editor check with it.
 *
 * <p>A load writes a secret when any of its documents contains a token of the {@code secret} modifier, when an
 * unknown modifier, also in an inactive branch, is matched to {@code secret} by the parser's suggestion, or when a
 * source unit that is no parsed document contains the text {@code secret}. It fails when its diagnostics hold an
 * error, or when one of them is the warning copy of a problem in a branch not taken: that copy quotes the original
 * message, and a malformed secret entry can leave its would-be value in the position of its key.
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
     * @return whether the load writes a secret and fails
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    public static boolean summarise(@NotNull final XiniSourceGraph graph,
                                    @NotNull final DiagnosticList diagnostics,
                                    @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        return writtenSecret(graph, diagnostics, cancellation) && fails(diagnostics);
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
     * <p>A diagnostic with a position gets the summary of {@code code} as its message; one without a position keeps
     * its message, which then speaks of the load as a whole. Labels keep their spans and styles without messages,
     * tags and severity are kept, and notes, suggestions, trace and payload are dropped.
     *
     * @param source diagnostic to reduce
     * @param code code the summary is shown under
     * @return the summary diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    public static Diagnostic summary(@NotNull final Diagnostic source, @NotNull final DiagnosticCode code) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(code, "code");
        final Message message = source.anchorSpan() == null
                ? Message.text(source.message().toPlainString()) : Message.text(code.summary());
        final Diagnostic.Builder builder = Diagnostic.builder(code, message);
        for (final Label label : source.labels()) {
            builder.label(new Label(label.span(), null, label.style()));
        }
        for (final DiagnosticTag tag : source.tags()) {
            builder.tag(tag);
        }
        return builder.build().withSeverity(source.severity());
    }
}
