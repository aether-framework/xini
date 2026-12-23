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
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.diagnostic.XiniPreprocessCodes;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.syntax.diagnostic.ModifierHelp;
import de.splatgames.aether.xini.syntax.diagnostic.XiniModifierSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.text.Normalizer;
import java.util.BitSet;
import java.util.HashSet;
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
 * it has no notes; only an unknown modifier has a help, whose text is fixed. The library facade renders a failed load
 * with it, and so does the command line, which uses the facade. The language server does not: the file is open in the
 * editor, so it publishes every message in full.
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
 * reason the place of a word on its line does not decide. Letters are compared without case and in their compatibility
 * form, so full-width letters count as well. Letters, digits, punctuation, symbols and every space that has a width
 * are seen, so a no-break space parts two words as a plain space does; every other character, such as a control or
 * format character or the replacement character of a broken byte, neither joins nor parts words for certain: the word
 * around it, the pieces between two of them and each run of pieces as long as the modifier count. Separators and
 * private or unassigned characters are read as ending a word as well, and a word found by either reading counts. A
 * UTF-16 file read as UTF-8 is covered by this. The words {@code secure}, {@code secured} and {@code socket} count for
 * nothing: they are ordinary words of configuration files and no plausible misspelling. Other ordinary words that are
 * as close, such as {@code regret} or {@code secrecy}, and a file that mentions {@code secret} only in a comment get
 * summaries too; that is accepted, because a summary too many costs a message and a message too many costs a secret. A
 * close word decides nothing else: it neither adds a diagnostic nor changes one.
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
     * Most edits by which a word may differ from {@link #SECRET} and still count.
     */
    private static final int MAX_EDITS = 2;

    /**
     * The words within {@link #MAX_EDITS} of {@link #SECRET} that do not count, because they are ordinary words of
     * configuration files and no plausible misspelling.
     */
    private static final Set<String> ORDINARY = Set.of("secure", "secured", "socket");

    /**
     * The kinds of a value after a key.
     */
    private static final KindSet VALUES = XiniKind.KINDS.setOf(XiniKind.PLAIN_VALUE, XiniKind.STRING_VALUE,
            XiniKind.LIST_VALUE, XiniKind.MAP_VALUE, XiniKind.COMPUTED_VALUE, XiniKind.VALUE_CONTINUATION);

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
     * Returns whether a shortened report of a load may name the modifier that a misspelled word means.
     *
     * <p>It may only when the structure of every file is certain: each file was parsed, and the parser reports nothing
     * but unknown modifiers that all have the question for a near one. No file may write {@code secret} or a word close
     * to it outside a value, and no text in a value may run over several lines. The answer depends on the structure of
     * the files and on the words before the keys, never on what a value says.
     *
     * @param graph source graph of the load, complete or failed
     * @param diagnostics diagnostics of the load
     * @param cancellation cooperative cancellation token
     * @return whether every unknown modifier of the load may be named
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    public static boolean namesModifiers(@NotNull final XiniSourceGraph graph,
                                         @NotNull final DiagnosticList diagnostics,
                                         @NotNull final Cancellation cancellation) {
        if (writtenSecret(graph, diagnostics, cancellation)) {
            return false;
        }
        for (final Diagnostic diagnostic : diagnostics) {
            if (XiniSyntaxCodes.RESERVED_ANNOTATION.equals(diagnostic.code())
                    || diagnostic.code() instanceof XiniScriptSyntaxCodes && diagnostic.severity() == Severity.ERROR
                    || XiniModifierSyntaxCodes.UNKNOWN_MODIFIER.equals(diagnostic.code()) && !hasQuestion(diagnostic)) {
                return false;
            }
        }
        final Set<SourceId> parsed = new HashSet<>();
        for (final XiniDocument document : graph.documents()) {
            cancellation.checkCancelled();
            parsed.add(document.unit().id());
            for (final Diagnostic diagnostic : document.diagnostics()) {
                if (!XiniModifierSyntaxCodes.UNKNOWN_MODIFIER.equals(diagnostic.code()) || !hasQuestion(diagnostic)) {
                    return false;
                }
            }
            final String text = textBesideValues(document, cancellation);
            if (text == null || mentionsSecret(text, cancellation)) {
                return false;
            }
        }
        for (final SourceUnit unit : graph.sources().units()) {
            if (!parsed.contains(unit.id())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns whether a diagnostic asks for one modifier.
     *
     * @param diagnostic diagnostic of an unknown modifier
     * @return whether one of its helps is the question for a near modifier
     * @since 0.2.0
     */
    private static boolean hasQuestion(@NotNull final Diagnostic diagnostic) {
        for (final Note note : diagnostic.notes()) {
            if (note.kind() == NoteKind.HELP && ModifierHelp.isQuestion(note.message().toPlainString())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the text of a file with a space in place of each value.
     *
     * @param document parsed file
     * @param cancellation cooperative cancellation token
     * @return the text, or {@code null} when a string or a comment inside a value runs over several lines
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @Nullable
    private static String textBesideValues(@NotNull final XiniDocument document,
                                           @NotNull final Cancellation cancellation) {
        final String text = document.unit().text().asString();
        final StringBuilder beside = new StringBuilder(text.length());
        int end = 0;
        int count = 0;
        for (final SyntaxNode node : document.syntax().root().descendants()) {
            if (++count % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final Span span = node.span();
            if (span.start() < end || !VALUES.contains(node.kind())) {
                continue;
            }
            for (final SyntaxToken token : node.descendantTokens()) {
                if (++count % POLL_INTERVAL == 0) {
                    cancellation.checkCancelled();
                }
                if ((!token.kind().isTrivia() || token.kind() == XiniKind.BLOCK_COMMENT.kind())
                        && token.text().indexOf('\n') >= 0) {
                    return null;
                }
            }
            beside.append(text, end, span.start()).append(' ');
            end = span.end();
        }
        return beside.append(text, end, text.length()).toString();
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
     * <p>The text is read once, in two ways side by side: one takes only the characters of {@link #isIgnorable} as
     * unseen, the other all of {@link #isUnseen}. A separator or a private character ends a word in the first way and
     * may stand inside one in the second, and neither is right for every text, so a word found by either way counts.
     * Each word and each piece is compared with one short word, so the work grows with the length of the text and with
     * nothing else.
     *
     * @param text raw text of one file
     * @param cancellation cooperative cancellation token
     * @return whether the text holds such a word
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.1.1
     */
    private static boolean mentionsSecret(@NotNull final String text, @NotNull final Cancellation cancellation) {
        final Reading narrow = new Reading();
        final Reading wide = new Reading();
        int nextPoll = 0;
        int offset = 0;
        while (offset < text.length()) {
            if (offset >= nextPoll) {
                cancellation.checkCancelled();
                nextPoll = offset + TEXT_POLL_INTERVAL;
            }
            final int codePoint = text.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (narrow.read(codePoint, isIgnorable(codePoint)) || wide.read(codePoint, isUnseen(codePoint))) {
                return true;
            }
        }
        return narrow.holdsSecret() || wide.holdsSecret();
    }

    /**
     * Returns whether a character shows nothing and belongs to the word around it: an ignorable control or format
     * character, a combining mark, a Hangul filler or the replacement character of a broken byte.
     *
     * @param codePoint the character
     * @return whether the character is ignorable
     * @since 0.2.0
     */
    private static boolean isIgnorable(final int codePoint) {
        final int type = Character.getType(codePoint);
        return Character.isIdentifierIgnorable(codePoint)
                || type == Character.NON_SPACING_MARK
                || type == Character.ENCLOSING_MARK
                || type == Character.COMBINING_SPACING_MARK
                || codePoint == 0x115F || codePoint == 0x1160 || codePoint == 0x3164 || codePoint == 0xFFA0
                || codePoint == 0xFFFD;
    }

    /**
     * Returns whether a reader does not see a character, so that it may stand inside a word or between two.
     *
     * <p>Seen are the letters, digits and other numbers, punctuation and symbols, every space that has a width, and
     * tab, line feed and carriage return. Every other character is unseen: the ignorable ones, any other control
     * character, a line or paragraph separator, or one that no font has to show as it is unassigned or private. A few
     * symbols are blank by design, which their category does not tell: the empty Braille pattern, the empty musical
     * note head and the object replacement character.
     *
     * @param codePoint the character
     * @return whether the character is unseen
     * @since 0.1.1
     */
    private static boolean isUnseen(final int codePoint) {
        if (codePoint == '\t' || codePoint == '\n' || codePoint == '\r') {
            return false;
        }
        if (isIgnorable(codePoint)) {
            return true;
        }
        return switch (Character.getType(codePoint)) {
            case Character.CONTROL, Character.UNASSIGNED, Character.PRIVATE_USE, Character.SURROGATE,
                 Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> true;
            default -> codePoint == 0x2800 || codePoint == 0xFFFC || codePoint == 0x1D159;
        };
    }

    /**
     * Returns whether a folded word is {@code secret} or close to it.
     *
     * <p>Digits, hyphens and underscores around the letters are left out, because the lexer may split them from the
     * word. A longer name such as {@code client_secret} is a word of its own.
     *
     * @param word folded word, possibly empty
     * @return whether the word counts
     * @since 0.1.1
     */
    private static boolean isClose(@NotNull final String word) {
        if (ORDINARY.contains(word)) {
            return false;
        }
        int start = 0;
        int end = word.length();
        while (start < end && !Character.isLetter(word.charAt(start))) {
            start++;
        }
        while (end > start && !Character.isLetter(word.charAt(end - 1))) {
            end--;
        }
        return Math.abs(end - start - SECRET.length()) <= MAX_EDITS
                && EditDistance.distance(word.substring(start, end), SECRET, MAX_EDITS) <= MAX_EDITS;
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
     * tags and severity are kept, and notes, suggestions, trace and payload are dropped. An unknown modifier gets the
     * fixed help about the shape of a line, which is the same for every word.
     *
     * @param source diagnostic to reduce
     * @param code code the summary is shown under
     * @return the summary diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Diagnostic summary(@NotNull final Diagnostic source, @NotNull final DiagnosticCode code) {
        return summary(source, code, false);
    }

    /**
     * Rebuilds one diagnostic in summary form, as {@link #summary(Diagnostic, DiagnosticCode)} does.
     *
     * @param source diagnostic to reduce
     * @param code code the summary is shown under
     * @param named whether the question for a near modifier is kept, as {@link #namesModifiers} decides
     * @return the summary diagnostic
     * @throws NullPointerException if a reference argument is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    public static Diagnostic summary(@NotNull final Diagnostic source, @NotNull final DiagnosticCode code,
                                     final boolean named) {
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
        if (XiniModifierSyntaxCodes.UNKNOWN_MODIFIER.equals(code)) {
            String help = ModifierHelp.LINE_SHAPE;
            for (final Note note : source.notes()) {
                final String text = note.message().toPlainString();
                if (named && note.kind() == NoteKind.HELP && ModifierHelp.isQuestion(text)) {
                    help = text;
                }
            }
            builder.help(help);
        }
        return builder.build().withSeverity(source.severity());
    }

    /**
     * One way of cutting a text into words, fed one character at a time.
     *
     * <p>A word is a run of letters and of the characters a name may hold. At an unseen character the word is tested
     * cut there and also carried on without it. A way of reading decides for each character whether it is unseen.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Reading {

        /**
         * Folded letters of the word so far.
         */
        @NotNull
        private final StringBuilder word = new StringBuilder();

        /**
         * Places in the word where a piece starts.
         */
        @NotNull
        private final BitSet pieces = new BitSet();

        /**
         * Start of the piece that follows the last unseen character.
         */
        private int piece;

        /**
         * Takes the next character of the text.
         *
         * @param codePoint the character
         * @param unseen whether this way of reading does not see it
         * @return whether a word or a piece that ends here counts
         */
        private boolean read(final int codePoint, final boolean unseen) {
            if (unseen) {
                if (isClose(this.word.substring(this.piece)) || this.endsWithSecret()) {
                    return true;
                }
                this.piece = this.word.length();
            } else if (codePoint == '-' || Character.isUnicodeIdentifierPart(codePoint)
                    || Character.isAlphabetic(codePoint)) {
                if (this.piece == this.word.length()) {
                    this.pieces.set(this.piece);
                }
                appendFolded(this.word, codePoint);
            } else if (!this.word.isEmpty()) {
                if (this.holdsSecret()) {
                    return true;
                }
                this.word.setLength(0);
                this.pieces.clear();
                this.piece = 0;
            }
            return false;
        }

        /**
         * Returns whether the word so far, its last piece or a run of its pieces counts.
         *
         * @return whether one of them is {@code secret} or close to it
         */
        private boolean holdsSecret() {
            return isClose(this.word.toString()) || isClose(this.word.substring(this.piece))
                    || this.endsWithSecret();
        }

        /**
         * Returns whether the end of the word, from the start of one of its pieces, is {@code secret} or close to it.
         *
         * <p>This finds the word where unseen characters stand inside it and behind it. Only the pieces that leave a
         * run of about the length of the modifier are looked at, so the work for one call does not grow with the word.
         *
         * @return whether such a run counts
         */
        private boolean endsWithSecret() {
            final int end = this.word.length();
            for (int start = Math.max(0, end - SECRET.length() - MAX_EDITS);
                 start <= end - SECRET.length() + MAX_EDITS; start++) {
                if (this.pieces.get(start) && isClose(this.word.substring(start))) {
                    return true;
                }
            }
            return false;
        }
    }
}
