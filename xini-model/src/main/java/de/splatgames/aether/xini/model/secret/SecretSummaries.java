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
import de.splatgames.aether.nodes.diagnostic.EditDistance;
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

import java.text.Normalizer;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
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
 * <p>A load fails when its diagnostics hold an error, or when one of them is the warning copy of a problem in a
 * branch not taken: that copy quotes the original message, and a malformed secret entry can leave its would-be value
 * in the position of its key.
 *
 * <p>A failed load counts as writing a secret when the raw text of any of its files contains the word {@code secret},
 * wherever it stands, when a line of that text has a word at most two edits away from it in the place of a modifier,
 * or when the load reports an unknown modifier, whatever the word is. The tokens of a broken file do not decide: a
 * literal, a comment or a script left open takes the modifiers after it into its own text, and the closing quote of a
 * later secret can end that literal, so that the secret value stands in the open and no {@code secret} token is left.
 * Letters are compared without case and in their compatibility form, so full-width letters count as well. A file that
 * mentions the word only in a comment therefore also gets summaries; that is accepted, because a summary too many
 * costs a message and a message too many costs a secret. A misspelled word decides nothing else: it neither adds a
 * diagnostic nor changes one.
 *
 * <p>The place of a modifier is the start of a line, or behind other modifiers there, with a name, a quote or a
 * {@code [} behind the word on the same line. An ordinary key such as {@code secure = true}, and the same word inside
 * a value or a comment, therefore count for nothing.
 *
 * <p>A load that does not fail keeps its messages, and {@link #writtenSecret} answers for it by its tokens.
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
     * Number of characters between cancellation polls while a text is searched.
     */
    private static final int TEXT_POLL_INTERVAL = 65_536;

    /**
     * The modifier whose presence is decided, in the folded form of the search.
     */
    private static final String SECRET = "secret";

    /**
     * Most edits by which a word in the place of a modifier may differ from {@link #SECRET}.
     */
    private static final int MAX_EDITS = 2;

    /**
     * Words that may stand before a misspelled {@link #SECRET} on its line, misspelled themselves or not.
     */
    private static final List<String> LEADING_WORDS = List.of("read-only", "volatile", "secret", "final", "open",
            "override", "deprecated", "required", "local", "pub");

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
     * Returns whether any modifier of the load is unknown, in an active or an inactive part of any of its files.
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
     * @return whether one of them has the code of an unknown modifier
     * @since 0.1.1
     */
    private static boolean hasUnknownModifier(@NotNull final DiagnosticList diagnostics) {
        for (final Diagnostic diagnostic : diagnostics) {
            if (XiniModifierSyntaxCodes.UNKNOWN_MODIFIER.equals(diagnostic.code())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether the raw text of any file of the load mentions the {@code secret} modifier.
     *
     * @param graph source graph of the load, complete or failed
     * @param cancellation cooperative cancellation token
     * @return whether one text mentions the modifier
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
     * Returns whether a text contains {@code secret}, or a word close to it in the place of a modifier.
     *
     * <p>The text is read once. A word is a run of the characters a name may hold; characters that show nothing are
     * left out of it. Each word is compared with a fixed number of short words, so the work grows with the length of
     * the text and with nothing else.
     *
     * @param text raw text of one file
     * @param cancellation cooperative cancellation token
     * @return whether the text mentions the modifier
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.1.1
     */
    private static boolean mentionsSecret(@NotNull final String text, @NotNull final Cancellation cancellation) {
        final StringBuilder word = new StringBuilder();
        final LinePosition position = new LinePosition();
        int nextPoll = 0;
        int offset = 0;
        while (offset < text.length()) {
            if (offset >= nextPoll) {
                cancellation.checkCancelled();
                nextPoll = offset + TEXT_POLL_INTERVAL;
            }
            final int codePoint = text.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (Character.isIdentifierIgnorable(codePoint)) {
                continue;
            }
            if (codePoint == '-' || Character.isUnicodeIdentifierPart(codePoint)) {
                if (word.isEmpty() && position.wordCompletesModifier()) {
                    return true;
                }
                appendFolded(word, codePoint);
                continue;
            }
            if (!word.isEmpty()) {
                final String folded = word.toString();
                if (isSecret(folded)) {
                    return true;
                }
                position.word(folded);
                word.setLength(0);
            }
            if (position.separatorCompletesModifier(codePoint)) {
                return true;
            }
        }
        return isSecret(word.toString());
    }

    /**
     * Returns whether a folded word is {@code secret}.
     *
     * <p>Digits, hyphens and underscores around the letters are left out, because the lexer may split them from the
     * word. A name such as {@code client_secret} is a word of its own and is no modifier.
     *
     * @param word folded word, possibly empty
     * @return whether the word is the modifier
     * @since 0.1.1
     */
    private static boolean isSecret(@NotNull final String word) {
        int start = 0;
        int end = word.length();
        while (start < end && !Character.isLetter(word.charAt(start))) {
            start++;
        }
        while (end > start && !Character.isLetter(word.charAt(end - 1))) {
            end--;
        }
        return end - start == SECRET.length() && word.startsWith(SECRET, start);
    }

    /**
     * Appends one character in lower case and in its compatibility form.
     *
     * <p>Each character is folded for itself: normalizing the whole text could reorder long runs of combining marks,
     * which takes more than linear time.
     *
     * @param word word being collected
     * @param codePoint character to append
     * @since 0.1.1
     */
    private static void appendFolded(@NotNull final StringBuilder word, final int codePoint) {
        if (codePoint < 0x80) {
            word.append((char) Character.toLowerCase(codePoint));
        } else {
            word.append(Normalizer.normalize(Character.toString(codePoint), Normalizer.Form.NFKC)
                    .toLowerCase(Locale.ROOT));
        }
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

    /**
     * Follows one line of raw text and tells when a word close to {@code secret} stands in the place of a modifier.
     *
     * <h2>Thread safety</h2>
     * Mutable and confined to one search.
     *
     * @author Erik Pförtner
     * @since 0.1.1
     */
    private static final class LinePosition {

        /**
         * Whether only modifiers stand on the line so far.
         */
        private boolean leading = true;

        /**
         * Whether the last word of the line is close to {@code secret} and waits for what follows it.
         */
        private boolean close;

        /**
         * Whether the text is inside the arguments of a modifier.
         */
        private boolean arguments;

        /**
         * Whether the text is inside a quoted argument.
         */
        private boolean quoted;

        /**
         * Creates the position at the start of a line.
         */
        private LinePosition() {
        }

        /**
         * Returns whether a word that begins here is what a misspelled modifier stands before.
         *
         * @return whether the line has a word close to {@code secret} in the place of a modifier
         */
        private boolean wordCompletesModifier() {
            return this.close && !this.arguments;
        }

        /**
         * Takes one complete word of the line.
         *
         * @param word folded word
         */
        private void word(@NotNull final String word) {
            if (!this.leading || this.arguments) {
                return;
            }
            this.close = Math.abs(word.length() - SECRET.length()) <= MAX_EDITS
                    && EditDistance.distance(word, SECRET, MAX_EDITS) <= MAX_EDITS;
            this.leading = this.close || EditDistance.bestMatch(word, LEADING_WORDS) != null;
        }

        /**
         * Takes one character that belongs to no word.
         *
         * @param codePoint the character
         * @return whether it opens a section header or a quoted name behind a word close to {@code secret}
         */
        private boolean separatorCompletesModifier(final int codePoint) {
            if (codePoint == '\n' || codePoint == '\r') {
                this.leading = true;
                this.close = false;
                this.arguments = false;
                this.quoted = false;
            } else if (this.arguments) {
                if (codePoint == '"' || codePoint == '\'') {
                    this.quoted = !this.quoted;
                } else if (codePoint == ')' && !this.quoted) {
                    this.arguments = false;
                }
            } else if (this.leading && !Character.isWhitespace(codePoint) && !Character.isSpaceChar(codePoint)) {
                if (this.close && (codePoint == '[' || codePoint == '"' || codePoint == '\'')) {
                    return true;
                }
                this.arguments = codePoint == '(';
                this.leading = this.arguments;
                this.close &= this.arguments;
            }
            return false;
        }
    }
}
