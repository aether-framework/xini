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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.lsp.analysis.XiniEditorLoad;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.library.LibraryDoc;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.VisibleForTesting;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tells whether a documentation repeats a secret value of the load.
 *
 * <p>A documentation comment is written by hand and may repeat the value that it explains. It is hidden as a whole
 * then, whatever its spelling: the visible text of the documentation, with character references decoded and Markdown
 * marks gone, is compared with each value, both reduced to their letters and digits in one case. Emphasis, separators
 * such as {@code 1_234_567}, blanks, escapes and the case of hexadecimal digits change nothing that way. A number is
 * also compared in its plain decimal form.
 *
 * <p>The values are those in a masked range of any file of the load and every definition of a key that is secret in
 * any of them. A value with less than {@value #SHORTEST} letters and digits, and the words {@code true}, {@code false}
 * and {@code none}, would hide every ordinary sentence, so it counts only as a whole word, and only in the
 * documentation of the secret itself and of what encloses it. A value without any letter or digit is compared as
 * written.
 *
 * <p>If the values are not known completely, no documentation is shown at all: when the model reports its masked
 * ranges incomplete and a file holds a {@code secret} word, or when a {@code secret} word stands in a region that the
 * parser could not read.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class SecretTexts {

    /**
     * What stands in place of a documentation that repeats a secret value.
     */
    @NotNull
    static final String NOTE = "This documentation is hidden because it repeats a secret value.";

    /**
     * Number of letters and digits from which a value is compared wherever it stands.
     */
    private static final int SHORTEST = 4;

    /**
     * Tokens walked between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Largest exponent of a number that is written out in plain decimal form.
     */
    private static final int MAX_SCALE = 64;

    /**
     * Words that are values and ordinary words alike.
     */
    @NotNull
    private static final Set<String> WORDS = Set.of("true", "false", "none");

    /**
     * An escape in a quoted text that stands for another character.
     */
    @NotNull
    private static final Pattern ESCAPE = Pattern.compile("\\\\(?:u\\{([0-9A-Fa-f]{1,6})}|u([0-9A-Fa-f]{4})|(.))",
            Pattern.DOTALL);

    /**
     * A character reference in Markdown: numeric, or named.
     */
    @NotNull
    private static final Pattern REFERENCE = Pattern.compile(
            "&(?:#([0-9]{1,7})|#[xX]([0-9A-Fa-f]{1,6})|([A-Za-z][A-Za-z0-9]{1,31}));");

    /**
     * The named character references that are decoded.
     */
    @NotNull
    private static final Map<String, String> NAMED = Map.of("amp", "&", "lt", "<", "gt", ">", "quot", "\"", "apos", "'",
            "nbsp", " ");

    /**
     * A run of a text in which a number or a word may be spelled with separators.
     */
    @NotNull
    private static final Pattern RUN = Pattern.compile("[\\p{L}\\p{N}_.,']++");

    /**
     * One part of the name of a symbol.
     */
    @NotNull
    private static final Pattern NAME = Pattern.compile("[\\p{L}_][\\p{L}\\p{N}_]*+");

    /**
     * Values of at least {@link #SHORTEST} letters and digits, reduced.
     */
    @NotNull
    private final Set<String> values;

    /**
     * Shorter values, reduced, and the words that are values and ordinary words alike.
     */
    @NotNull
    private final Set<String> words;

    /**
     * Values without a letter or a digit, as written.
     */
    @NotNull
    private final Set<String> marks;

    /**
     * Every word that stands in a secret value and could name a symbol.
     */
    @NotNull
    private final Set<String> names;

    /**
     * Whether every secret value is known.
     */
    private final boolean complete;

    /**
     * Creates the texts from values as written.
     *
     * @param written source texts of secret values
     * @param complete whether every secret value is among them
     * @param cancellation request cancellation, polled for each value
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @VisibleForTesting
    SecretTexts(@NotNull final Iterable<String> written, final boolean complete,
                @NotNull final Cancellation cancellation) {
        final Set<String> pieces = new HashSet<>();
        this.names = new HashSet<>();
        for (final String value : written) {
            cancellation.checkCancelled();
            collect(value, pieces, cancellation);
            final Matcher name = NAME.matcher(value);
            while (name.find()) {
                this.names.add(name.group());
            }
        }
        this.values = new HashSet<>();
        this.words = new HashSet<>();
        this.marks = new HashSet<>();
        for (final String piece : pieces) {
            final String reduced = reduce(piece);
            if (reduced.isEmpty()) {
                if (!piece.isBlank()) {
                    this.marks.add(piece.strip());
                }
            } else if (reduced.length() >= SHORTEST && !WORDS.contains(reduced)) {
                this.values.add(reduced);
            } else {
                this.words.add(reduced);
            }
        }
        this.complete = complete;
    }

    /**
     * Collects the secret values of a load.
     *
     * @param load the load
     * @return the texts to hide
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static SecretTexts of(@NotNull final XiniEditorLoad load) {
        final Cancellation cancellation = load.cancellation();
        final Set<String> written = new HashSet<>();
        final Set<XiniPath> secret = new HashSet<>();
        final List<Declaration> declarations = new ArrayList<>();
        final Map<Declaration, XiniDocument> files = new HashMap<>();
        boolean complete = true;
        for (final XiniDocument document : load.graph().documents()) {
            cancellation.checkCancelled();
            final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                    new FileKey(load.key(), document.unit().resource()));
            final SecretView view = SecretView.of(entries, document, cancellation);
            complete &= view.isComplete() && !hasSecretInUnreadText(document, cancellation);
            final int[] masked = view.ranges();
            for (int index = 0; index < masked.length; index += 2) {
                written.add(document.text().substring(masked[index], masked[index + 1]));
            }
            for (final Declaration declaration : SiteIndex.lines(entries)) {
                declarations.add(declaration);
                files.put(declaration, document);
                if (declaration.isSecret()) {
                    secret.add(declaration.path());
                }
            }
        }
        for (final Declaration declaration : declarations) {
            final Span value = declaration.valueSpan();
            final XiniDocument document = files.get(declaration);
            if (value != null && secret.contains(declaration.path()) && value.unit().equals(document.unit().id())
                    && value.end() <= document.text().length()) {
                written.add(document.text().substring(value.start(), value.end()));
            }
        }
        return new SecretTexts(written, complete, cancellation);
    }

    /**
     * Reports whether every secret value is known.
     *
     * @return {@code false} if no documentation may be shown
     */
    boolean isComplete() {
        return this.complete;
    }

    /**
     * Decides whether a documentation repeats a secret value.
     *
     * @param doc the documentation as written
     * @param near whether it documents a secret key or something that encloses one, where short values count
     * @param cancellation request cancellation, polled for each value
     * @return whether the documentation must be hidden
     * @throws NullPointerException if {@code doc} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    boolean repeats(@NotNull final LibraryDoc doc, final boolean near, @NotNull final Cancellation cancellation) {
        final List<String> texts = new ArrayList<>();
        texts.add(Objects.requireNonNull(doc, "doc").markdown());
        doc.parameters().forEach((name, text) -> texts.addAll(List.of(name, text)));
        doc.traps().forEach((name, text) -> texts.addAll(List.of(name, text)));
        texts.addAll(doc.see());
        for (final LibraryDoc.Author author : doc.authors()) {
            texts.add(author.name());
            texts.add(author.url() == null ? "" : author.url());
        }
        texts.add(doc.returns() == null ? "" : doc.returns());
        texts.add(doc.since() == null ? "" : doc.since());
        for (final String text : texts) {
            if (this.repeats(text, near, cancellation)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Decides whether a text repeats a secret value.
     *
     * @param text the text as written
     * @param near whether short values count
     * @param cancellation request cancellation, polled for each value
     * @return whether the text must be hidden
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    boolean repeats(@NotNull final String text, final boolean near, @NotNull final Cancellation cancellation) {
        final String visible = decoded(Objects.requireNonNull(text, "text"));
        if (this.values.isEmpty() && this.marks.isEmpty() && (!near || this.words.isEmpty())) {
            return false;
        }
        if (visible == null) {
            return true;
        }
        final String reduced = reduce(visible);
        for (final String value : this.values) {
            cancellation.checkCancelled();
            if (reduced.contains(value)) {
                return true;
            }
        }
        for (final String mark : this.marks) {
            cancellation.checkCancelled();
            if (visible.contains(mark)) {
                return true;
            }
        }
        return near && this.hasWord(visible);
    }

    /**
     * Decides whether the value of a symbol must be hidden, because a secret value reads the symbol or repeats what
     * it holds.
     *
     * @param name the name of the symbol, its parts joined by dots
     * @param value the value of the symbol as a literal
     * @param cancellation request cancellation, polled for each value
     * @return whether the value must be hidden, always {@code true} when not every secret value is known
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    boolean hidesSymbol(@NotNull final String name, @NotNull final String value,
                        @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, "value");
        if (!this.complete || this.names.contains(name.substring(name.lastIndexOf('.') + 1))) {
            return true;
        }
        final Set<String> pieces = new HashSet<>();
        collect(value, pieces, cancellation);
        for (final String piece : pieces) {
            if (this.repeats(piece, false, cancellation)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a short value stands in a text as a whole word.
     *
     * @param visible the visible text
     * @return whether a run of the text, or a part of it between separators, is a short value
     */
    private boolean hasWord(@NotNull final String visible) {
        final Matcher run = RUN.matcher(visible);
        while (run.find()) {
            if (this.words.contains(reduce(run.group()))) {
                return true;
            }
            for (final String part : run.group().split("[_.,']")) {
                if (this.words.contains(reduce(part))) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Decodes the character references of a text.
     *
     * @param text the text as written
     * @return the text as a viewer shows it, or {@code null} if it holds a named reference that is not known, which
     *         could stand for any letter
     */
    @Nullable
    private static String decoded(@NotNull final String text) {
        if (text.indexOf('&') < 0) {
            return text;
        }
        final Matcher match = REFERENCE.matcher(text);
        final StringBuilder result = new StringBuilder(text.length());
        while (match.find()) {
            final String named = match.group(3);
            final String code = match.group(1) != null ? match.group(1) : match.group(2);
            final String shown;
            if (named != null) {
                shown = NAMED.get(named);
                if (shown == null) {
                    return null;
                }
            } else {
                final int point = Integer.parseInt(code, match.group(1) != null ? 10 : 16);
                shown = Character.isValidCodePoint(point) ? Character.toString(point) : "";
            }
            match.appendReplacement(result, Matcher.quoteReplacement(shown));
        }
        return match.appendTail(result).toString();
    }

    /**
     * Reduces a text to its letters and digits in one case.
     *
     * @param text the text
     * @return the compatibility form of the text without anything but letters and digits, folded to lower case
     */
    @NotNull
    private static String reduce(@NotNull final String text) {
        final String normal = Normalizer.normalize(text, Normalizer.Form.NFKC);
        final StringBuilder result = new StringBuilder(normal.length());
        normal.codePoints().filter(Character::isLetterOrDigit).forEach(result::appendCodePoint);
        return result.toString().toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT);
    }

    /**
     * Reports whether the part of a file that the parser could not read holds the word {@code secret}, in an error
     * or swallowed as a value, which could make any value there secret.
     *
     * @param document the file
     * @param cancellation request cancellation, polled while the tokens are walked
     * @return whether such a word stands there
     */
    private static boolean hasSecretInUnreadText(@NotNull final XiniDocument document,
                                                 @NotNull final Cancellation cancellation) {
        int count = 0;
        for (final SyntaxToken token : document.syntax().root().descendantTokens()) {
            if (++count % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final boolean unread = XiniKind.of(token.kind()) == XiniKind.ERROR_TOKEN
                    || (token.parent() != null && XiniKind.of(token.parent().kind()) == XiniKind.ERROR);
            final boolean swallowed = XiniKind.of(token.kind()) == XiniKind.BARE_VALUE
                    && token.text().equals("secret");
            if ((unread && token.text().contains("secret")) || swallowed) {
                return true;
            }
        }
        return false;
    }

    /**
     * Adds a value, its parts and its other spellings.
     *
     * @param written the value as written
     * @param pieces texts to add to
     * @param cancellation request cancellation, polled while the value is walked
     */
    private static void collect(@NotNull final String written, @NotNull final Set<String> pieces,
                                @NotNull final Cancellation cancellation) {
        final String value = written.strip();
        number(value, pieces);
        pieces.add(value);
        final boolean nested = value.startsWith("[") || value.startsWith("{") || value.indexOf('\n') >= 0;
        int start = 0;
        int index = 0;
        while (index < value.length()) {
            if (index % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final char unit = value.charAt(index);
            if (unit == '"' || unit == '\'') {
                final String mark = value.startsWith(String.valueOf(unit).repeat(3), index)
                        ? String.valueOf(unit).repeat(3) : String.valueOf(unit);
                final int from = index + mark.length();
                final int end = closing(value, from, mark);
                text(value.substring(from, end), pieces);
                index = Math.min(value.length(), end + mark.length());
            } else {
                if (nested && ",[]{}\n".indexOf(unit) >= 0) {
                    pieces.add(value.substring(start, index).strip());
                    start = index + 1;
                } else if (nested && "=:".indexOf(unit) >= 0) {
                    // the text in front of it is the name of a key
                    start = index + 1;
                }
                index++;
            }
        }
        final String last = value.substring(start).strip();
        pieces.add(last);
        number(last, pieces);
    }

    /**
     * Adds the plain decimal form of a number.
     *
     * @param text the text, which may be no number
     * @param pieces texts to add to
     */
    private static void number(@NotNull final String text, @NotNull final Set<String> pieces) {
        final String plain = text.replace("_", "");
        try {
            if (plain.startsWith("0x") || plain.startsWith("0X")) {
                pieces.add(new BigInteger(plain.substring(2), 16).toString());
            } else {
                final BigDecimal number = new BigDecimal(plain);
                if (Math.abs(number.scale()) <= MAX_SCALE) {
                    pieces.add(number.stripTrailingZeros().toPlainString());
                }
            }
        } catch (final NumberFormatException _) {
            // not a number
        }
    }

    /**
     * Finds the end of a quoted text.
     *
     * @param value the value
     * @param from offset behind the opening quote
     * @param mark the closing quote
     * @return offset of the closing quote, or the length of the value without one
     */
    private static int closing(@NotNull final String value, final int from, @NotNull final String mark) {
        int index = from;
        while (index < value.length()) {
            if (value.charAt(index) == '\\') {
                index += 2;
            } else if (value.startsWith(mark, index)) {
                return index;
            } else {
                index++;
            }
        }
        return value.length();
    }

    /**
     * Adds the content of a quoted text: as written and without escapes, as a whole, between its inserted expressions
     * and line by line.
     *
     * @param content the text between the quotes
     * @param pieces texts to add to
     */
    private static void text(@NotNull final String content, @NotNull final Set<String> pieces) {
        for (final String part : between(content)) {
            for (final String form : List.of(part, unescaped(part))) {
                pieces.add(form);
                pieces.addAll(List.of(form.split("\n")));
            }
        }
        pieces.add(content);
    }

    /**
     * Cuts a quoted text at its inserted expressions, which open with a dollar sign or a backslash and a curly
     * bracket and end at the next closing bracket. An opening without a closing is text; and so is every opening after
     * it, which keeps the cost linear.
     *
     * @param content the text between the quotes
     * @return the parts between the expressions
     */
    @NotNull
    private static List<String> between(@NotNull final String content) {
        final List<String> parts = new ArrayList<>();
        int from = 0;
        int index = 0;
        while (index < content.length() - 1) {
            final char first = content.charAt(index);
            if ((first == '$' || first == '\\') && content.charAt(index + 1) == '{') {
                final int end = content.indexOf('}', index + 2);
                if (end < 0) {
                    break;
                }
                parts.add(content.substring(from, index));
                from = end + 1;
                index = from;
            } else {
                index++;
            }
        }
        parts.add(content.substring(from));
        return parts;
    }

    /**
     * Replaces the escapes of a quoted text.
     *
     * @param content the text between the quotes
     * @return the text that it stands for
     */
    @NotNull
    private static String unescaped(@NotNull final String content) {
        if (content.indexOf('\\') < 0) {
            return content;
        }
        return ESCAPE.matcher(content).replaceAll(match -> {
            final String code = match.group(1) != null ? match.group(1) : match.group(2);
            final String character;
            if (code != null) {
                final int point = Integer.parseInt(code, 16);
                character = Character.isValidCodePoint(point) ? Character.toString(point) : "";
            } else {
                character = switch (match.group(3)) {
                    case "n" -> "\n";
                    case "t" -> "\t";
                    case "r" -> "\r";
                    default -> match.group(3);
                };
            }
            return Matcher.quoteReplacement(character);
        });
    }
}
