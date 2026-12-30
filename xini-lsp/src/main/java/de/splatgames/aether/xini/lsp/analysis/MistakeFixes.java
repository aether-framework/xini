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
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.value.StringLiterals;
import de.splatgames.aether.xini.script.CaretKey;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.UseSite;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.entry.KeyPathView;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import de.splatgames.aether.xini.syntax.view.value.StringValueView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Proposes changes for mistakes whose diagnostics carry none.
 *
 * <p>A proposal follows from the diagnostic and from the syntax around it. Whether it repairs the mistake and breaks
 * nothing is for {@link ChangeProof} to find out; until then nobody may offer it. {@link NameFixes} declares what does
 * not exist.
 *
 * <h2>Thread safety</h2>
 * An instance serves one request on one thread.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class MistakeFixes {

    /**
     * Codes of the mistakes that have proposals.
     */
    @NotNull
    static final Set<String> CODES = Set.of("XINI0003", "XINI0029", "XINI1013", "XINI1100", "XINI1102", "XINI1104",
            "XINI1106", "XINI1201", "XINI1310", "XINI1312", "XINI2106", "XINI2115", "XINI2117", "XINI2201", "XINI2202",
            "XINI2209", "XINI2210", "XINI2211", "XINI2301", "XINI2302", "XINI2303", "XINI2305", "XINI2307", "XINI2402",
            "XINI2513", "XINI2811");

    /**
     * The types that hold every value of a type, the narrowest first.
     */
    @NotNull
    private static final Map<String, List<String>> WIDER = Map.of("int", List.of("long", "double"),
            "float", List.of("double"));

    /**
     * Expressions that a call can follow without parentheses.
     */
    @NotNull
    private static final Set<XiniKind> SIMPLE = Set.of(XiniKind.NAME_EXPR, XiniKind.FIELD_EXPR, XiniKind.CALL_EXPR,
            XiniKind.METHOD_CALL_EXPR, XiniKind.PAREN_EXPR);

    /**
     * Largest number of missing arguments that are added.
     */
    private static final int MAX_ADDED = 4;

    /**
     * What stands for a value that the user has yet to write.
     */
    private static final String TODO = ChangeProof.TODO;

    /**
     * A name in backquotes, as messages write it.
     */
    @NotNull
    private static final Pattern QUOTED = Pattern.compile("`([^`]+)`");

    /**
     * A name that may stand alone or behind sections.
     */
    @NotNull
    private static final Pattern PATH = Pattern.compile("[\\p{L}_][\\p{L}\\p{N}_-]*(\\.[\\p{L}_][\\p{L}\\p{N}_-]*)*");

    /**
     * The read of a key.
     */
    @NotNull
    private static final Pattern READ = Pattern.compile(
            "(?:self|root|super)(?:\\s*\\.\\s*[\\p{L}_][\\p{L}\\p{N}_]*)*?\\s*\\.\\s*([\\p{L}_][\\p{L}\\p{N}_]*)");

    /**
     * A line that begins as a comment of a script does.
     */
    @NotNull
    private static final Pattern SLASHES = Pattern.compile("[ \\t]*(//+)([^\r\n]?)");

    /**
     * A comment on a line of its own in a script.
     */
    @NotNull
    private static final Pattern SCRIPT_COMMENT = Pattern.compile("[ \\t]*//");

    /**
     * A comment on a line of its own outside scripts, which no directive looks like.
     */
    @NotNull
    private static final Pattern FILE_COMMENT = Pattern.compile("[ \\t]*(?:;|#[ #])");

    /**
     * What a file may have above its first comment: a byte order mark and a line for the system.
     */
    @NotNull
    private static final Pattern FILE_START = Pattern.compile("\uFEFF?(?:#![^\r\n]*(?:\r\n|\n|\r))?");

    /**
     * A comment of a script or of the file, or a quoted text, which can hold the signs of one.
     */
    @NotNull
    private static final Pattern COMMENT_OR_TEXT = Pattern.compile("\"(?:[^\"\\\\\r\n]++|\\\\.)*+\"|'[^'\r\n]*+'"
            + "|(?<comment>//[^\r\n]*|/\\*(?s:.*?)\\*/|(?<![^\\s])[;#][^\r\n]*)");

    /**
     * The built-in types that a message recommends for the name of another language.
     */
    @NotNull
    private static final Set<String> BUILT_IN = Set.of("int", "long", "float", "double", "decimal", "string", "boolean",
            "duration");

    /**
     * A text that says what to use instead and nothing about when.
     */
    @NotNull
    private static final Pattern RECOMMENDATION = Pattern.compile("(?:[^`]*[.;:,-]\\s*)?"
            + "(?:please |it (?:was|is|has been) |was |is )?(?:use|replaced (?:by|with)|renamed to|moved to) `([^`]+)`"
            + "(?: instead)?[.!]?", Pattern.CASE_INSENSITIVE);

    /**
     * Words that turn a recommendation around.
     */
    @NotNull
    private static final Pattern REFUSAL = Pattern.compile("\\b(?:not|never|cannot)\\b|n't\\b",
            Pattern.CASE_INSENSITIVE);

    /**
     * A text in quotes that is written with nothing but what it means.
     */
    @NotNull
    private static final Pattern PLAIN_TEXT = Pattern.compile("([\"'])([^\"'\\\\\r\n]+)\\1");

    /**
     * A whole number without zeros in front, which could be a part of a name such as {@code 007}.
     */
    @NotNull
    private static final Pattern WHOLE = Pattern.compile("-?(?:0|[1-9]\\d*)");

    /**
     * The context of the request.
     */
    @NotNull
    private final FeatureContext context;

    /**
     * The load that is asked for types.
     */
    @NotNull
    private final ChangeProof proof;

    /**
     * The text of the editor.
     */
    @NotNull
    private final String text;

    /**
     * The file.
     */
    @NotNull
    private final FileKey file;

    /**
     * The syntax of the file, with its scripts if they run, or {@code null} for a file that could not be loaded.
     */
    @Nullable
    private final SyntaxNode root;

    /**
     * Where a {@code use} would go, or {@code null} without a place.
     */
    @Nullable
    private final UseSite useSite;

    /**
     * Whether the messages have a mark behind a backquote inside a name or a value.
     */
    private final boolean marks;

    /**
     * Reads the file.
     *
     * @param context the context of the request
     * @param proof the load of the request, which holds the text of the editor still
     * @param marks whether the messages have a mark behind a backquote inside a name or a value
     * @throws NullPointerException if {@code context} or {@code proof} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    MistakeFixes(@NotNull final FeatureContext context, @NotNull final ChangeProof proof, final boolean marks) {
        this.context = Objects.requireNonNull(context, "context");
        this.proof = Objects.requireNonNull(proof, "proof");
        this.marks = marks;
        this.text = context.text().asString();
        final XiniEditorLoad load = proof.load();
        this.file = load.rootFile();
        final XiniDocument document = load.isLoaded() ? load.own() : null;
        final SyntaxTree scripts = document == null ? null
                : load.evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX, this.file).tree();
        // a file that runs no scripts has no second tree
        this.root = document == null ? null : (scripts == null ? document.syntax() : scripts).root();
        final List<UseSite> sites = this.root == null ? List.of()
                : load.evaluator().get(XiniScriptQueries.USE_SITE, this.file);
        this.useSite = sites.isEmpty() ? null : sites.getFirst();
    }

    /**
     * Proposes changes for one mistake.
     *
     * @param diagnostic the diagnostic, which stands in the file of the request
     * @return the proposals, the best one first
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    List<Proposal> of(@NotNull final Diagnostic diagnostic) {
        final Span span = diagnostic.anchorSpan();
        if (this.root == null || span == null || !span.unit().equals(this.context.unit().id())
                || span.end() > this.text.length() || !this.root.fullRange().contains(span.start())) {
            return List.of();
        }
        final SyntaxToken token = this.root.tokenAtOffset(span.start()).preferRight();
        if (token == null || token.parent() == null) {
            return List.of();
        }
        final List<@Nullable Proposal> proposals = new ArrayList<>();
        final FixGuard guard = this.proof.guard();
        final Proposal first = guard.one(() -> switch (String.valueOf(diagnostic.code())) {
            case "XINI0003" -> this.marker(span.start());
            case "XINI0029" -> {
                proposals.addAll(this.comments(span.start(), String.valueOf(diagnostic.code())));
                yield null;
            }
            case "XINI1013", "XINI1201" -> this.secondKey(token);
            case "XINI1100", "XINI2202" -> {
                proposals.addAll(this.type(token, diagnostic));
                yield null;
            }
            case "XINI1102" -> {
                proposals.add(guard.one(() -> this.withUnit(span, diagnostic)));
                yield this.declaredType(token, span, diagnostic);
            }
            case "XINI1104", "XINI2301", "XINI2303" -> this.declaredType(token, span, diagnostic);
            case "XINI1106" -> this.optional(token, diagnostic);
            case "XINI1310" -> this.value(token);
            case "XINI1312" -> this.successor(span, diagnostic);
            case "XINI2106", "XINI2115" -> {
                proposals.addAll(this.ownWord(token));
                yield null;
            }
            case "XINI2117" -> this.unitDeclaration(token);
            case "XINI2201", "XINI2209", "XINI2513" -> {
                proposals.addAll(new NameFixes(this, this.proof).of(token, diagnostic));
                yield null;
            }
            case "XINI2210", "XINI2811" -> this.variant(span, diagnostic);
            case "XINI2211" -> this.unit(span, diagnostic);
            case "XINI2302" -> this.widened(token, span, diagnostic);
            case "XINI2305" -> this.arguments(token, span, diagnostic);
            case "XINI2307" -> {
                proposals.addAll(this.joined(token, span, diagnostic));
                yield null;
            }
            case "XINI2402" -> this.arm(token, span);
            default -> null;
        });
        proposals.add(first);
        proposals.add(guard.one(() -> this.sourceType(span, diagnostic)));
        proposals.add(guard.one(() -> this.converted(span, diagnostic)));
        proposals.removeIf(proposal -> proposal == null || !guard.holds(() -> !proposal.edits().isEmpty()
                && (proposal.title().startsWith("Remove") || !this.losesComment(proposal.edits()))));
        return proposals;
    }

    /**
     * Declares the function that a call of another module names, for that module.
     *
     * @param diagnostic the diagnostic about the name, which stands in the file of the request
     * @return the public declaration, or {@code null} when the diagnostic is not at a called name of this file
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    String exported(@NotNull final Diagnostic diagnostic) {
        final Span span = diagnostic.anchorSpan();
        if (this.root == null || span == null || !span.unit().equals(this.context.unit().id())
                || span.end() > this.text.length() || !this.root.fullRange().contains(span.start())) {
            return null;
        }
        final SyntaxToken token = this.root.tokenAtOffset(span.start()).preferRight();
        return token == null || token.range().start() != span.start() ? null
                : new NameFixes(this, this.proof).exported(token);
    }

    /**
     * Reports whether a comment is lost with the text that the edits replace.
     *
     * @param edits the edits
     * @return whether a comment there stands in no comment of the new text, or other words between two tokens nowhere
     */
    private boolean losesComment(@NotNull final List<TextEdit> edits) {
        final String written = edits.stream().map(TextEdit::replacement).collect(Collectors.joining("\n"));
        final String comments = comments(written);
        for (final TextEdit edit : edits) {
            final int end = edit.span().end();
            int next = edit.span().start();
            SyntaxToken token = next == end || this.root == null ? null
                    : this.root.tokenAtOffset(next).preferRight();
            while (next < end) {
                final int start = token == null ? end : Math.clamp(token.range().start(), next, end);
                final String between = this.text.substring(next, start);
                if (!holdsWords(comments, comments(between)) || !holdsWords(written, between)) {
                    return true;
                }
                next = token == null ? end : Math.max(start, token.range().end());
                token = token == null ? null : token.nextToken();
            }
        }
        return false;
    }

    /**
     * Collects the comments of a text.
     *
     * @param text the text
     * @return the comments, each on lines of its own
     */
    @NotNull
    private static String comments(@NotNull final String text) {
        return COMMENT_OR_TEXT.matcher(text).results().map(found -> found.group("comment")).filter(Objects::nonNull)
                .collect(Collectors.joining("\n"));
    }

    /**
     * Reports whether a text holds the words of every line of another one.
     *
     * @param text the text
     * @param lines the other text, whose signs of comments do not count
     * @return whether it does
     */
    private static boolean holdsWords(@NotNull final String text, @NotNull final String lines) {
        return lines.lines().map(line -> line.replaceAll("^[\\s#;/*]+|[\\s*/]+$", "")).allMatch(text::contains);
    }

    /**
     * Moves the line {@code #xini} to the first line, or below a line for the system.
     *
     * @param offset where the word {@code #xini} stands
     * @return the proposal, or {@code null} when the file has such a line there
     */
    @Nullable
    private Proposal marker(final int offset) {
        final Matcher front = FILE_START.matcher(this.text);
        final int place = front.lookingAt() ? front.end() : 0;
        final int start = Math.max(place, this.lineStart(offset));
        if (this.text.startsWith("#xini", place) || offset < place || !this.text.startsWith("#xini", offset)
                || !this.text.substring(start, offset).isBlank()) {
            return null;
        }
        final int end = TextFixes.lineEnd(this.text, offset);
        if (start == place) {
            return new Proposal("Remove indentation of '#xini'",
                    List.of(this.replace(TextRange.of(start, offset), "")));
        }
        final String line = TextFixes.terminatorAt(this.text, end);
        final int next = this.text.startsWith(line, end) ? end + line.length() : end;
        return new Proposal("Move '#xini' to the top", List.of(
                this.insert(place, this.text.substring(offset, end) + line),
                this.replace(TextRange.of(start, next), "")));
    }

    /**
     * Writes a comment of a script or of another language as one of the file, alone and with those in the lines around
     * it.
     *
     * @param offset where the message stands
     * @param code the code of the message, which every line has that is no part of anything else
     * @return the proposals; none for a line that does not begin with two slashes
     */
    @NotNull
    private List<Proposal> comments(final int offset, @NotNull final String code) {
        final int own = this.lineStart(offset);
        final TextEdit edit = this.comment(own);
        if (edit == null) {
            return List.of();
        }
        final Set<Integer> lines = new HashSet<>();
        this.proof.places(code).forEach(place -> lines.add(this.lineStart(place)));
        final List<TextEdit> edits = new ArrayList<>(List.of(edit));
        for (int line = own; line > 0; ) {
            line = this.lineStart(line - (this.text.startsWith("\r\n", line - 2) ? 2 : 1));
            final TextEdit above = lines.contains(line) ? this.comment(line) : null;
            if (above == null) {
                break;
            }
            edits.addFirst(above);
        }
        for (int line = this.nextLine(own); line < this.text.length(); line = this.nextLine(line)) {
            final TextEdit below = lines.contains(line) ? this.comment(line) : null;
            if (below == null) {
                break;
            }
            edits.add(below);
        }
        final Proposal alone = new Proposal("Write comment with '#'", List.of(edit));
        return edits.size() == 1 ? List.of(alone)
                : List.of(alone, new Proposal("Write " + edits.size() + " comment lines with '#'", edits));
    }

    /**
     * Writes the comment of one line as one of the file.
     *
     * @param line the start of the line
     * @return the edit, or {@code null} for a line that does not begin with two slashes
     */
    @Nullable
    private TextEdit comment(final int line) {
        final Matcher slashes = SLASHES.matcher(this.text).region(line, this.text.length());
        // the space keeps a word from being read as a directive
        return !slashes.lookingAt() ? null : this.replace(TextRange.of(slashes.start(1), slashes.end(1)),
                slashes.group(2).isBlank() ? "#" : "# ");
    }

    /**
     * Finds the line below another one.
     *
     * @param line the start of the line
     * @return the start of the next line, or the end of the text
     */
    private int nextLine(final int line) {
        final int end = TextFixes.lineEnd(this.text, line);
        return Math.min(this.text.length(), end + (this.text.startsWith("\r\n", end) ? 2 : 1));
    }

    /**
     * Writes what XINI has for a word of another language.
     *
     * @param word the word
     * @return the proposals, of which only those hold that repair the place; nothing for a word that takes more than
     *         another one in its place
     */
    @NotNull
    private List<@Nullable Proposal> ownWord(@NotNull final SyntaxToken word) {
        if (word.text().equals("::")) {
            return List.of(new Proposal("Remove '::'", List.of(this.replace(word.range(), ""))));
        }
        final SyntaxToken before = word.previousToken();
        if (before != null && before.text().equals(".")) {
            // the quoted form means the same only on a path of keys;
            // no other word takes the place of one that follows a dot
            SyntaxToken start = before;
            SyntaxToken segment = word;
            while (start != null && start.text().equals(".") && start.previousToken() != null) {
                segment = start.previousToken();
                start = segment.previousToken();
            }
            if (!(segment.text().equals("self") || segment.text().equals("root"))) {
                return List.of();
            }
            final String quoted = "\"" + word.text() + "\"";
            return List.of(new Proposal("Change to '" + quoted + "'", List.of(this.replace(word.range(), quoted))));
        }
        if (word.text().equals("new")) {
            return new NameFixes(this, this.proof).construction(word);
        }
        final String meant = switch (word.text()) {
            case "null", "nil" -> "None";
            case "function", "def", "func" -> "fn";
            case "elif", "elseif" -> "else if";
            case "switch" -> "match";
            case "byte" -> "i8";
            case "short" -> "i16";
            default -> null;
        };
        return meant == null ? this.variable(word)
                : List.of(new Proposal("Change to '" + meant + "'", List.of(this.replace(word.range(), meant))));
    }

    /**
     * Declares a variable as XINI does where the word of another language stands.
     *
     * <p>{@code var} and {@code val} also stand before {@code mut}, {@code _} or a tuple of names; there only
     * {@code let} takes their place, because {@code mut} is already written or stands before a single name only.
     *
     * @param word the word
     * @return the change without and with {@code mut} before a name, of which the second is only right for a
     *         variable that is set later; the change to {@code let} before {@code mut}, {@code _} or a tuple;
     *         nothing for another word
     */
    @NotNull
    private List<Proposal> variable(@NotNull final SyntaxToken word) {
        final SyntaxToken next = word.nextToken();
        if (!Set.of("var", "val", "const").contains(word.text()) || next == null) {
            return List.of();
        }
        final List<String> written;
        if (next.kind().equals(XiniKind.IDENT.kind())) {
            written = List.of("let", "let mut");
        } else if (!word.text().equals("const") && (next.kind().equals(XiniKind.MUT.kind())
                || next.kind().equals(XiniKind.UNDERSCORE.kind()) || next.kind().equals(XiniKind.L_PAREN.kind()))) {
            written = List.of("let");
        } else {
            return List.of();
        }
        return written.stream().map(declared -> new Proposal("Declare variable with '" + declared + "'",
                List.of(this.replace(word.range(), declared)))).toList();
    }

    /**
     * Writes a variant with its enum.
     *
     * @param name the span of the variant
     * @param diagnostic the diagnostic, which names the path
     * @return the proposal, or {@code null} without a path
     */
    @Nullable
    private Proposal variant(@NotNull final Span name, @NotNull final Diagnostic diagnostic) {
        final String path = this.argument(diagnostic, "path");
        return path == null || !path.endsWith("::" + this.text.substring(name.start(), name.end())) ? null
                : new Proposal("Change to '" + shown(path) + "'", List.of(TextEdit.replace(name, path)));
    }

    /**
     * Converts the operand whose type is the narrower one, which loses nothing.
     *
     * @param inner the first token of the operation
     * @param span the span of the operation
     * @param diagnostic the diagnostic, which names both types
     * @return the proposal, or {@code null} when no type holds every value of the other one
     */
    @Nullable
    private Proposal widened(@NotNull final SyntaxToken inner, @NotNull final Span span,
                             @NotNull final Diagnostic diagnostic) {
        final List<SyntaxNode> operands = operands(inner, span);
        final String left = this.argument(diagnostic, "left");
        final String right = this.argument(diagnostic, "right");
        if (operands.isEmpty() || left == null || right == null) {
            return null;
        }
        final boolean isLeft = WIDER.getOrDefault(left, List.of()).contains(right);
        if (!isLeft && !WIDER.getOrDefault(right, List.of()).contains(left)) {
            return null;
        }
        final SyntaxNode operand = isLeft ? operands.getFirst() : operands.getLast();
        final String type = isLeft ? right : left;
        final TextRange range = operand.range();
        final boolean isSimple = SIMPLE.contains(XiniKind.of(operand.kind()));
        final List<TextEdit> edits = new ArrayList<>();
        if (!isSimple) {
            edits.add(this.insert(range.start(), "("));
        }
        edits.add(this.insert(range.end(), (isSimple ? "" : ")") + ".to<" + type + ">()"));
        return new Proposal("Convert '" + shown(operand.text().strip()) + "' to '" + type + "'", edits);
    }

    /**
     * Writes the values that a text is joined with into the text.
     *
     * @param inner the first token of the operation
     * @param span the span of the operation
     * @param diagnostic the diagnostic, which names the operator
     * @return the change of all operations in a row, then the one of this operation alone; none without a text in
     *         double quotes
     */
    @NotNull
    private List<Proposal> joined(@NotNull final SyntaxToken inner, @NotNull final Span span,
                                  @NotNull final Diagnostic diagnostic) {
        final List<SyntaxNode> operands = operands(inner, span);
        if (operands.isEmpty() || !"+".equals(this.argument(diagnostic, "op"))) {
            return List.of();
        }
        SyntaxNode whole = Objects.requireNonNull(operands.getFirst().parent());
        while (whole.parent() != null && isJoin(whole.parent()) && whole.parent().range().start()
                == whole.range().start()) {
            whole = whole.parent();
        }
        // the operations run from left to right, and so do the values in the text
        final List<SyntaxNode> parts = new ArrayList<>();
        SyntaxNode left = whole;
        while (isJoin(left)) {
            parts.addFirst(left.children().getLast());
            left = left.children().getFirst();
        }
        parts.addFirst(left);
        // what stands in front of the first text is no text yet, so it stays one value
        SyntaxNode front = whole;
        final int first = parts.indexOf(parts.stream().filter(MistakeFixes::isText).findFirst().orElse(null));
        for (int part = parts.size() - 1; part >= first && part > 0; part--) {
            front = front.children().getFirst();
        }
        final List<SyntaxNode> all = new ArrayList<>();
        if (first > 0) {
            all.add(front);
        }
        if (first >= 0) {
            all.addAll(parts.subList(first, parts.size()));
        }
        final List<Proposal> proposals = new ArrayList<>();
        for (final List<SyntaxNode> values : List.of(all, operands)) {
            final Proposal proposal = this.inText(values);
            if (proposal != null && !proposals.contains(proposal)) {
                proposals.add(proposal);
            }
        }
        return proposals;
    }

    /**
     * Reports whether an expression adds two others.
     *
     * @param node the expression
     * @return whether it does
     */
    private static boolean isJoin(@NotNull final SyntaxNode node) {
        final List<SyntaxNode> sides = node.children();
        return node.kind().equals(XiniKind.BINARY_EXPR.kind()) && sides.size() == 2
                && node.token(XiniKind.PLUS.kind()) != null;
    }

    /**
     * Reports whether an expression is written as a value of its own, such as a number or a text in any quotes.
     *
     * @param node the expression
     * @return whether it is
     */
    private static boolean isLiteral(@NotNull final SyntaxNode node) {
        return node.kind().equals(XiniKind.LITERAL_EXPR.kind()) || node.kind().equals(XiniKind.TEMPLATE_EXPR.kind());
    }

    /**
     * Writes one text for some that are joined with values. The texts keep what they say.
     *
     * @param parts the texts and values from left to right
     * @return the proposal, or {@code null} without a text or without a value, for a text in other quotes, and when two
     *         texts would mean something else without the quotes between them
     */
    @Nullable
    private Proposal inText(@NotNull final List<SyntaxNode> parts) {
        final List<TextEdit> edits = new ArrayList<>();
        int texts = 0;
        for (int index = 0; index < parts.size(); index++) {
            final SyntaxNode part = parts.get(index);
            final TextRange range = part.range();
            final boolean isText = isText(part);
            texts += isText ? 1 : 0;
            if (!isText && isLiteral(part) && !Character.isLetterOrDigit(this.text.charAt(range.start()))) {
                return null;
            }
            if (index == 0 && !isText) {
                edits.add(this.insert(range.start(), "\"\\{"));
            }
            if (index == parts.size() - 1) {
                if (!isText) {
                    edits.add(this.insert(range.end(), "}\""));
                }
                continue;
            }
            final SyntaxNode next = parts.get(index + 1);
            final boolean isNextText = isText(next);
            final int from = isText ? range.end() - 1 : range.end();
            final int to = isNextText ? next.range().start() + 1 : next.range().start();
            if (isText && isNextText && this.text.charAt(from - 1) == '$' && this.text.charAt(to) == '{') {
                return null;
            }
            edits.add(this.replace(TextRange.of(from, to), (isText ? "" : "}") + (isNextText ? "" : "\\{")));
        }
        return texts == 0 || texts == parts.size() ? null : new Proposal("Write value into the text", edits);
    }

    /**
     * Finds both sides of an operation.
     *
     * @param inner the first token of the operation
     * @param span the span of the operation
     * @return the two operands, or an empty list when no such operation stands there
     */
    @NotNull
    private static List<SyntaxNode> operands(@NotNull final SyntaxToken inner, @NotNull final Span span) {
        for (final SyntaxNode node : inner.ancestors()) {
            if (node.range().start() == span.start() && node.range().end() == span.end()
                    && node.kind().equals(XiniKind.BINARY_EXPR.kind()) && node.children().size() == 2) {
                return node.children();
            }
        }
        return List.of();
    }

    /**
     * Reports whether an expression is a text in double quotes.
     *
     * @param operand the expression
     * @return whether it is one, with values in it or without
     */
    private static boolean isText(@NotNull final SyntaxNode operand) {
        final String written = operand.text().strip();
        return isLiteral(operand) && written.length() > 1 && written.startsWith("\"")
                && written.endsWith("\"") && !written.startsWith("\"\"\"");
    }

    /**
     * Removes a key that the file has already.
     *
     * @param key the first token of the second key
     * @return the proposal, or {@code null}
     */
    @Nullable
    private Proposal secondKey(@NotNull final SyntaxToken key) {
        final SyntaxNode entry = around(key, Set.of(XiniKind.ENTRY, XiniKind.FN_ITEM, XiniKind.MAP_ENTRY,
                XiniKind.MAP_ENTRY_EXPR));
        if (entry == null) {
            return null;
        }
        final XiniKind kind = XiniKind.of(entry.kind());
        final boolean isLine = kind == XiniKind.ENTRY || kind == XiniKind.FN_ITEM;
        final String written = kind == XiniKind.FN_ITEM ? new FunctionItemView(entry).name()
                : kind == XiniKind.ENTRY ? key(entry) : null;
        final String name = written == null ? key.text() : written;
        return new Proposal("Remove second '" + shown(name) + "'",
                isLine ? this.removal(entry.range()) : this.element(entry),
                kind == XiniKind.ENTRY ? lastSegment(entry) : kind == XiniKind.FN_ITEM ? name : decoded(key));
    }

    /**
     * Writes the built-in type that the message names for a type of another language. Otherwise declares a type that
     * does not exist: for a key an enum with the word that is its value, in a script what the name can stand for.
     *
     * @param name the first token of the type
     * @param diagnostic the diagnostic with its notes
     * @return the proposals, the best one first
     */
    @NotNull
    private List<@Nullable Proposal> type(@NotNull final SyntaxToken name, @NotNull final Diagnostic diagnostic) {
        final String type = name.text();
        final SyntaxNode annotation = around(name, Set.of(XiniKind.TYPE_ANNOTATION));
        final String builtIn = builtIn(type, annotation == null, diagnostic);
        if (builtIn != null) {
            // the name of another language, where a type of the user would only confuse
            return diagnostic.suggestions().isEmpty() ? List.of(new Proposal("Change to '" + builtIn + "'",
                    List.of(this.replace(name.range(), builtIn)))) : List.of();
        }
        if (annotation == null) {
            return new NameFixes(this, this.proof).ofType(name);
        }
        final SyntaxNode entry = annotation.parent();
        if (entry == null || !entry.kind().equals(XiniKind.ENTRY.kind())) {
            return List.of();
        }
        // the message is about the whole type, also when only an argument of it is unknown
        final Matcher unknown = QUOTED.matcher(diagnostic.message().toPlainString());
        SyntaxToken part = unknown.find() ? annotation.firstToken() : name;
        while (part != name && part != null && !part.text().equals(unknown.group(1))) {
            part = part.range().end() < annotation.range().end() ? part.nextToken() : name;
        }
        return new KeyTypeFixes(this, this.proof).of(part == null ? name : part, annotation,
                diagnostic.suggestions().isEmpty(), lastSegment(entry));
    }

    /**
     * Finds the built-in type that stands for a type of another language.
     *
     * @param type the name of the type
     * @param isInScript whether a script names it, where the notes recommend a type
     * @param diagnostic the diagnostic with its notes
     * @return the built-in type, or {@code null} for a name of the user
     */
    @Nullable
    private static String builtIn(@NotNull final String type, final boolean isInScript,
                                  @NotNull final Diagnostic diagnostic) {
        final String lower = type.toLowerCase(Locale.ROOT);
        if (BUILT_IN.contains(lower)) {
            return lower;
        }
        for (final Note note : isInScript ? diagnostic.notes() : List.<Note>of()) {
            final Matcher quoted = QUOTED.matcher(note.message().toPlainString());
            while (quoted.find()) {
                if (BUILT_IN.contains(quoted.group(1))) {
                    return quoted.group(1);
                }
            }
        }
        return null;
    }

    /**
     * Writes a number with the unit that the help of the diagnostic shows.
     *
     * @param span the span of the number
     * @param diagnostic the diagnostic with the help
     * @return the proposal, or {@code null} when the help shows none
     */
    @Nullable
    private Proposal withUnit(@NotNull final Span span, @NotNull final Diagnostic diagnostic) {
        final String number = this.text.substring(span.start(), span.end());
        for (final Note note : diagnostic.notes()) {
            final Matcher quoted = QUOTED.matcher(note.message().toPlainString());
            while (quoted.find()) {
                final String written = quoted.group(1);
                if (written.length() > number.length() && written.startsWith(number)
                        && Character.isLetter(written.charAt(number.length()))) {
                    return new Proposal("Change to '" + shown(written) + "'", List.of(TextEdit.replace(span, written)));
                }
            }
        }
        return null;
    }

    /**
     * Gives a declaration the type of its value.
     *
     * @param value the first token of the value
     * @param span the span of the value
     * @param diagnostic the diagnostic, which names both types
     * @return the proposal, or {@code null} when the value has no declaration of its own
     */
    @Nullable
    private Proposal declaredType(@NotNull final SyntaxToken value, @NotNull final Span span,
                                  @NotNull final Diagnostic diagnostic) {
        final SyntaxNode declaration = around(value, Set.of(XiniKind.LET_STMT, XiniKind.CONST_DECL, XiniKind.FN_DECL,
                XiniKind.CLOSURE_EXPR, XiniKind.ENTRY));
        final String kind = this.argument(diagnostic, "kind");
        final String type = this.argument(diagnostic, "type");
        final String expected = type == null ? this.argument(diagnostic, "expected") : type;
        // a message about a number that is too large names no other type
        final String found = kind != null ? typeOf(kind) : type == null ? this.argument(diagnostic, "found")
                : WrittenTypes.canonical(type).equals("int") ? "long" : null;
        if (declaration == null || expected == null || found == null) {
            return null;
        }
        final SyntaxNode annotation = declaration.child(XiniKind.TYPE_ANNOTATION.kind());
        for (final SyntaxNode child : (annotation == null ? declaration : annotation).children()) {
            if (child.range().end() <= span.start()
                    && WrittenTypes.canonical(child.text().strip()).equals(WrittenTypes.canonical(expected))) {
                return new Proposal("Change type to '" + shown(found) + "'",
                        List.of(this.replace(child.range(), found)), nameOf(declaration));
            }
        }
        return null;
    }

    /**
     * Gives the key that a value reads the type that the place asks for.
     *
     * @param span the span of the value
     * @param diagnostic the diagnostic, which names both types
     * @return the proposal, or {@code null} unless the value is the read of exactly one key with a type in this file,
     *         and the message knows no conversion
     */
    @Nullable
    private Proposal sourceType(@NotNull final Span span, @NotNull final Diagnostic diagnostic) {
        final String expected = this.argument(diagnostic, "expected");
        final String found = this.argument(diagnostic, "found");
        final Matcher read = READ.matcher(this.readAt(span));
        if (!"XINI2301".equals(String.valueOf(diagnostic.code())) || expected == null || found == null
                || this.root == null || !diagnostic.suggestions().isEmpty() || !read.matches()) {
            return null;
        }
        final String name = read.group(1);
        SyntaxNode source = null;
        for (final SyntaxNode node : this.root.descendants()) {
            if (node.kind().equals(XiniKind.ENTRY.kind()) && name.equals(lastSegment(node))) {
                if (source != null) {
                    return null;
                }
                source = node;
            }
        }
        final SyntaxNode annotation = source == null ? null : source.child(XiniKind.TYPE_ANNOTATION.kind());
        final SyntaxNode type = annotation == null ? null : annotation.firstChild();
        return type == null || !WrittenTypes.canonical(type.text().strip()).equals(WrittenTypes.canonical(found)) ? null
                : new Proposal("Change type of '" + shown(name) + "' to '" + shown(expected) + "'",
                List.of(this.replace(type.range(), expected)), name);
    }

    /**
     * Returns the text of the read that a mark stands for. Of a read over several lines only the last name is marked.
     *
     * @param span the mark
     * @return the text of the whole read that ends with the marked name, else the text of the mark
     */
    @NotNull
    private String readAt(@NotNull final Span span) {
        String read = this.text.substring(span.start(), span.end());
        final SyntaxToken name = this.root == null ? null : this.root.tokenAtOffset(span.start()).preferRight();
        if (name != null && name.range().start() == span.start() && name.range().end() == span.end()) {
            for (final SyntaxNode node : name.ancestors()) {
                final SyntaxToken last = node.lastToken();
                if (last == null || last.range().end() != span.end()) {
                    break;
                }
                read = node.text().strip();
            }
        }
        return read;
    }

    /**
     * Writes a literal as the type that the place asks for, such as a number that stands in quotes.
     *
     * @param span the span of the value
     * @param diagnostic the diagnostic, which names both types
     * @return the proposal, or {@code null} unless the value is a literal that says the same without its quotes or its
     *         decimal places, and the message knows no conversion
     */
    @Nullable
    private Proposal converted(@NotNull final Span span, @NotNull final Diagnostic diagnostic) {
        final String code = String.valueOf(diagnostic.code());
        final String expected = this.argument(diagnostic,
                this.argument(diagnostic, "kind") == null ? "expected" : "type");
        if (!code.equals("XINI1102") && !code.equals("XINI2301") || expected == null
                || !diagnostic.suggestions().isEmpty()) {
            return null;
        }
        final String written = this.text.substring(span.start(), span.end());
        final Matcher quoted = PLAIN_TEXT.matcher(written);
        final String literal = quoted.matches() ? quoted.group(2) : written.replaceFirst("\\.0+$", "");
        final boolean isType = switch (WrittenTypes.canonical(expected)) {
            case "int", "long" -> WHOLE.matcher(literal).matches();
            case "float", "double", "decimal" -> WHOLE.matcher(literal.replaceFirst("\\.\\d+$", "")).matches();
            case "boolean" -> literal.equals("true") || literal.equals("false");
            case "string" -> false;
            default -> WHOLE.matcher(literal.replaceFirst("(?:\\.\\d+)?\\p{L}+$", "")).matches()
                    && Character.isLetter(literal.charAt(literal.length() - 1));
        };
        return !isType || literal.equals(written) ? null : new Proposal("Change to '" + shown(literal) + "'",
                List.of(TextEdit.replace(span, literal)));
    }

    /**
     * Gives a required key a value of its own, which the user has yet to write.
     *
     * @param key the first token of the key
     * @return the proposal, or {@code null} for a section; it holds only while no file includes this one, because
     *         such a file is asked for the value
     */
    @Nullable
    private Proposal value(@NotNull final SyntaxToken key) {
        final SyntaxNode entry = around(key, Set.of(XiniKind.ENTRY));
        final SyntaxNode modifiers = entry == null ? null : entry.child(XiniKind.MODIFIER_LIST.kind());
        for (final SyntaxNode modifier : modifiers == null ? List.<SyntaxNode>of() : modifiers.children()) {
            final SyntaxToken next = modifier.lastToken() == null ? null : modifier.lastToken().nextToken();
            if (modifier.text().strip().equals("required") && next != null) {
                return new Proposal("Add value and remove 'required'", List.of(
                        this.replace(TextRange.of(modifier.range().start(), next.range().start()), ""),
                        this.insert(entry.range().end(), " = ${ " + ChangeProof.TODO + " }")), Proposal.ANY);
            }
        }
        return null;
    }

    /**
     * Passes on the suggestion that allows a key to have no value.
     *
     * @param key the first token of the key
     * @param diagnostic the diagnostic with the suggestion
     * @return the proposal, or {@code null} without one
     */
    @Nullable
    private Proposal optional(@NotNull final SyntaxToken key, @NotNull final Diagnostic diagnostic) {
        final SyntaxNode entry = around(key, Set.of(XiniKind.ENTRY));
        return entry == null || diagnostic.suggestions().isEmpty() ? null
                : new Proposal(XiniQuickFixes.titled(diagnostic.suggestions().getFirst()).title(),
                List.copyOf(diagnostic.suggestions().getFirst().edits()), lastSegment(entry));
    }

    /**
     * Reads the name of a declaration that another file can use.
     *
     * @param declaration the declaration
     * @return the last part of a key or the name of a function or constant, or {@code null} for what a body declares
     */
    @Nullable
    private static String nameOf(@NotNull final SyntaxNode declaration) {
        final XiniKind kind = XiniKind.of(declaration.kind());
        if (kind == XiniKind.ENTRY) {
            return lastSegment(declaration);
        }
        if (kind != XiniKind.FN_DECL && kind != XiniKind.CONST_DECL) {
            return null;
        }
        return declaredName(declaration);
    }

    /**
     * Reads the name of a function or constant, also behind comments.
     *
     * @param declaration the declaration in a script
     * @return the name, or {@code null} without one
     */
    @Nullable
    private static String declaredName(@NotNull final SyntaxNode declaration) {
        boolean isNext = false;
        SyntaxToken token = declaration.firstToken();
        while (token != null && token.range().start() < declaration.range().end()) {
            if (isNext) {
                return token.text();
            }
            isNext = token.text().equals("fn") || token.text().equals("const");
            token = token.nextToken();
        }
        return null;
    }

    /**
     * Finds the type for what the message about a key calls its value.
     *
     * @param kind the word of the message
     * @return the type, or {@code null} for a value that needs more than one word
     */
    @Nullable
    private static String typeOf(@NotNull final String kind) {
        return switch (kind) {
            case "text", "a string" -> "string";
            case "an integer" -> "int";
            case "of type `long`" -> "long";
            case "a decimal number" -> "double";
            case "a boolean" -> "boolean";
            default -> null;
        };
    }

    /**
     * Reads the name of a key.
     *
     * @param entry the key with its value
     * @return its path, or {@code null} without one
     */
    @Nullable
    private static String key(@NotNull final SyntaxNode entry) {
        final SyntaxNode path = entry.child(XiniKind.KEY_PATH.kind());
        return path == null ? null : path.text().strip();
    }

    /**
     * Reads the last part of the name of a key as other files write it.
     *
     * @param entry the key with its value
     * @return the part without quotes and escapes, or {@code null} without a name
     */
    @Nullable
    private static String lastSegment(@NotNull final SyntaxNode entry) {
        final SyntaxNode path = entry.child(XiniKind.KEY_PATH.kind());
        final List<SyntaxToken> segments = path == null ? List.of() : new KeyPathView(path).segments();
        return segments.isEmpty() ? null : decoded(segments.getLast());
    }

    /**
     * Reads a name that may stand in quotes.
     *
     * @param name the name
     * @return what it means, or its source when that cannot be read
     */
    @NotNull
    private static String decoded(@NotNull final SyntaxToken name) {
        final XiniKind kind = XiniKind.of(name.kind());
        final String value = kind == XiniKind.STRING || kind == XiniKind.RAW_STRING ? StringLiterals.decode(
                kind == XiniKind.STRING ? StringValueView.Form.STRING : StringValueView.Form.RAW_STRING,
                name.text()).value() : null;
        return value == null ? name.text() : value;
    }

    /**
     * Uses the key that the text of a deprecation names.
     *
     * @param span the span of the old key
     * @param diagnostic the diagnostic with the text
     * @return the proposal, or {@code null} when the text does not recommend exactly one key
     */
    @Nullable
    private Proposal successor(@NotNull final Span span, @NotNull final Diagnostic diagnostic) {
        final String message = this.argument(diagnostic, "message");
        final Matcher recommended = RECOMMENDATION.matcher(message == null ? "" : message.strip());
        final String name = recommended.matches() ? recommended.group(1) : "";
        if (!PATH.matcher(name).matches() || REFUSAL.matcher(message).find()) {
            return null;
        }
        final String old = this.text.substring(span.start(), span.end());
        final int last = old.lastIndexOf('.') + 1;
        final String changed = name.indexOf('.') < 0 ? old.substring(0, last) + name : name;
        return !PATH.matcher(old).matches() || changed.equals(old) ? null
                : new Proposal("Change to '" + shown(changed) + "'",
                List.of(TextEdit.replace(span, changed)));
    }

    /**
     * Moves a unit declaration with its comments out of its script block.
     *
     * @param unit the word {@code unit}
     * @return the proposal, or {@code null}
     */
    @Nullable
    private Proposal unitDeclaration(@NotNull final SyntaxToken unit) {
        final SyntaxNode declaration = around(unit, Set.of(XiniKind.ERROR));
        final SyntaxNode block = around(unit, Set.of(XiniKind.SCRIPT_BLOCK));
        if (declaration == null || block == null) {
            return null;
        }
        final int start = declaration.range().start();
        final int end = declaration.range().end();
        final int place = this.commented(this.lineStart(block.range().start()), FILE_COMMENT);
        if (!this.text.substring(this.lineStart(block.range().start()), block.range().start()).isBlank()) {
            return null;
        }
        final String own = this.text.substring(start, end).stripTrailing();
        final String unended = own.endsWith(";") ? own.substring(0, own.length() - 1) : own;
        final String behind = this.text.substring(end, TextFixes.lineEnd(this.text, end));
        final int line = this.lineStart(start);
        final boolean isAlone = this.text.substring(line, start).isBlank()
                && (behind.isBlank() || behind.strip().startsWith("//"));
        final int from = isAlone ? this.commented(line, SCRIPT_COMMENT) : start;
        final String above = this.text.substring(0, from).stripTrailing();
        if (isAlone && above.endsWith("*/") && this.text.substring(above.length(), from).lines().count() <= 1) {
            // a comment that the file has no form for
            return null;
        }
        final TextRange part = isAlone ? TextRange.of(from, end + behind.stripTrailing().length())
                : declaration.range();
        final List<String> moved = new ArrayList<>();
        if (isAlone) {
            // a script comments with slashes, the file with a number sign
            Stream.concat(this.text.substring(from, line).lines(), behind.lines()).map(String::strip)
                    .filter(comment -> !comment.isEmpty())
                    .forEach(comment -> moved.add(("# " + comment.replaceFirst("^/+", "").strip()).strip()));
        }
        (isAlone ? this.text.substring(line, start) + unended : unended).stripIndent().strip().lines()
                .forEach(moved::add);
        final List<TextEdit> edits = new ArrayList<>(this.removal(part));
        final StringBuilder removed = new StringBuilder();
        for (final TextEdit edit : edits) {
            removed.append(this.text, edit.span().start(), edit.span().end());
        }
        if (!removed.toString().replaceAll("\\s+", "").equals(
                this.text.substring(part.start(), part.end()).replaceAll("\\s+", ""))) {
            // another comment would be lost, or a directive stands in it
            return null;
        }
        final String lineEnd = TextFixes.terminatorAt(this.text, TextFixes.lineEnd(this.text, place));
        edits.addFirst(TextEdit.insert(this.context.unit().id(), place,
                String.join(lineEnd, moved) + lineEnd + lineEnd));
        return new Proposal("Move unit out of the script", edits);
    }

    /**
     * Writes a unit as the help of the diagnostic spells it.
     *
     * @param span the span of the literal
     * @param diagnostic the diagnostic with the help
     * @return the proposal, or {@code null} without a similar unit
     */
    @Nullable
    private Proposal unit(@NotNull final Span span, @NotNull final Diagnostic diagnostic) {
        final Matcher wrong = QUOTED.matcher(String.valueOf(this.argument(diagnostic, "what")));
        String similar = null;
        for (final Note child : diagnostic.notes()) {
            final Matcher quoted = QUOTED.matcher(child.message().toPlainString());
            while (quoted.find()) {
                similar = quoted.group(1);
            }
        }
        if (similar == null || !wrong.find()) {
            return null;
        }
        final Matcher place = Pattern.compile("(?<!\\p{L})" + Pattern.quote(wrong.group(1)) + "(?!\\p{L})")
                .matcher(this.text.substring(span.start(), span.end()));
        return place.find() ? new Proposal("Change to '" + shown(similar) + "'", List.of(TextEdit.replace(
                Span.of(span.unit(), span.start() + place.start(), span.start() + place.end()), similar))) : null;
    }

    /**
     * Adds the arguments that a call lacks, or removes those that are too many, at the end.
     *
     * @param first the first token of the call
     * @param span the span of the call
     * @param diagnostic the diagnostic with both numbers
     * @return the proposal, or {@code null}
     */
    @Nullable
    private Proposal arguments(@NotNull final SyntaxToken first, @NotNull final Span span,
                               @NotNull final Diagnostic diagnostic) {
        SyntaxNode list = null;
        for (final SyntaxNode node : first.ancestors()) {
            if (node.range().start() <= span.start() && node.range().end() >= span.end()
                    && node.child(XiniKind.ARG_LIST.kind()) != null) {
                list = node.child(XiniKind.ARG_LIST.kind());
                break;
            }
        }
        final Matcher number = Pattern.compile("\\d+").matcher(String.valueOf(this.argument(diagnostic, "expected")));
        final SyntaxToken open = list == null ? null : list.token(XiniKind.L_PAREN.kind());
        if (list == null || open == null || !number.find() || number.group().length() > 4) {
            return null;
        }
        final List<SyntaxNode> arguments = list.children();
        final int missing = Integer.parseInt(number.group()) - arguments.size();
        final int end = arguments.isEmpty() ? open.range().end() : arguments.getLast().range().end();
        if (missing > 0 && missing <= MAX_ADDED) {
            final String added = String.join(", ", Collections.nCopies(missing, TODO));
            final List<TextEdit> commented = this.behindComment(
                    arguments.isEmpty() ? null : arguments.getLast().range(), end, added);
            return new Proposal(missing == 1 ? "Add missing argument as 'todo()'"
                    : "Add missing arguments, each as 'todo()'", !commented.isEmpty() ? commented
                    : List.of(this.insert(end, (arguments.isEmpty() ? "" : ", ") + added)));
        }
        if (missing >= 0) {
            return null;
        }
        final int kept = arguments.size() + missing;
        final int start = kept == 0 ? open.range().end() : arguments.get(kept - 1).range().end();
        return hasComment(list) ? null : new Proposal(missing == -1 ? "Remove last argument"
                : "Remove last " + -missing + " arguments", List.of(this.replace(TextRange.of(start, end), "")));
    }

    /**
     * Removes an arm that never runs.
     *
     * @param first the first token of the mark
     * @param span the mark, which is the pattern of the arm or a part of one that goes over lines
     * @return the proposal, or {@code null} without the arm, or when a mistake in front of the arm can be the reason
     */
    @Nullable
    private Proposal arm(@NotNull final SyntaxToken first, @NotNull final Span span) {
        final SyntaxNode arm = around(first, Set.of(XiniKind.MATCH_ARM));
        final SyntaxNode pattern = arm == null ? null : arm.firstChild();
        if (arm == null || pattern == null || arm.parent() == null || pattern.range().start() > span.start()
                || pattern.range().end() < span.end()
                || this.proof.hasOther("XINI2402", TextRange.of(arm.parent().range().start(), arm.range().start()))) {
            return null;
        }
        final SyntaxToken last = arm.lastToken();
        final boolean isWhole = last != null && last.kind().equals(XiniKind.COMMA.kind())
                || this.text.substring(this.lineStart(arm.range().start()), arm.range().start()).isBlank();
        return new Proposal("Remove arm that never runs", isWhole ? this.removal(arm.range()) : this.element(arm));
    }

    /**
     * Adds an item to a script block: behind the item that needs it, else at the end of the block that a {@code use}
     * would go to, which may be a new one.
     *
     * @param use where the item is used
     * @param title the title
     * @param item the source of the item
     * @return the proposal, or {@code null} without a place
     */
    @Nullable
    Proposal item(@NotNull final SyntaxToken use, @NotNull final String title, @NotNull final String item) {
        SyntaxNode before = null;
        for (final SyntaxNode node : use.ancestors()) {
            if (isItem(node)) {
                before = node;
            }
        }
        final UseSite site = this.useSite;
        if (before == null && site == null) {
            return null;
        }
        if (before == null && this.root != null) {
            for (final SyntaxNode node : this.root.descendants()) {
                final SyntaxNode block = isItem(node) ? around(node, XiniKind.SCRIPT_BLOCK) : null;
                if (block != null && block.range().start() < site.offset() && site.offset() < block.range().end()) {
                    before = node;
                }
            }
        }
        if (before == null) {
            return new Proposal(title, List.of(this.insert(site.offset(), site.before() + item + site.after())));
        }
        return this.behind(before, title, item);
    }

    /**
     * Adds an item behind another one, on a line of its own when that one has its own.
     *
     * @param before the other item
     * @param title the title
     * @param item the source of the item
     * @return the proposal
     */
    @NotNull
    Proposal behind(@NotNull final SyntaxNode before, @NotNull final String title, @NotNull final String item) {
        final int start = before.range().start();
        final int end = before.range().end();
        final int lineEnd = TextFixes.lineEnd(this.text, end);
        final String indentation = this.text.substring(this.lineStart(start), start);
        final String line = TextFixes.terminatorAt(this.text, lineEnd);
        final Comments comments = this.comments(end, false);
        if (!indentation.isBlank() || !this.text.substring(comments.end(), lineEnd).isBlank()) {
            return new Proposal(title, List.of(this.insert(comments.end(),
                    (comments.isLine() ? line + this.deeper(start) : " ") + item)));
        }
        return new Proposal(title, List.of(this.insert(lineEnd, line + line + indentation + item)));
    }

    /**
     * Reports whether a node is an item of a script block.
     *
     * @param node the node
     * @return whether it stands directly in the body of a block
     */
    private static boolean isItem(@NotNull final SyntaxNode node) {
        final SyntaxNode body = node.parent();
        final SyntaxNode block = body == null ? null : body.parent();
        return block != null && body.kind().equals(XiniKind.SCRIPT_BODY.kind())
                && block.kind().equals(XiniKind.SCRIPT_BLOCK.kind());
    }

    /**
     * Returns the text of the editor.
     *
     * @return the text
     */
    @NotNull
    String text() {
        return this.text;
    }

    /**
     * Returns the syntax of the file.
     *
     * @return the syntax with its scripts if they run, or {@code null} for a file that could not be loaded
     */
    @Nullable
    SyntaxNode root() {
        return this.root;
    }

    /**
     * Returns where a {@code use} would go.
     *
     * @return the place, or {@code null} without one
     */
    @Nullable
    UseSite useSite() {
        return this.useSite;
    }

    /**
     * Finds the type that a place asks for.
     *
     * @param offset the start of the expression
     * @return the type, or {@code null} when any fits
     */
    @Nullable
    String expected(final int offset) {
        final CheckType type = this.proof.load().evaluator().get(XiniScriptQueries.CARET_TYPES,
                new CaretKey(this.file, offset)).expected();
        return type == null ? null : type.toString();
    }

    /**
     * Removes an element of a list together with the comma behind it, else with the one in front of it.
     *
     * @param element the element
     * @return the edits; none when a comment would go with the comma
     */
    @NotNull
    private List<TextEdit> element(@NotNull final SyntaxNode element) {
        final SyntaxToken last = element.lastToken();
        final SyntaxToken first = element.firstToken();
        final SyntaxToken next = last == null ? null : last.nextToken();
        final SyntaxToken previous = first == null ? null : first.previousToken();
        if (next != null && next.kind().equals(XiniKind.COMMA.kind())) {
            return this.removal(TextRange.of(element.range().start(), next.range().end()));
        }
        if (previous == null || !previous.kind().equals(XiniKind.COMMA.kind())) {
            return this.removal(element.range());
        }
        return this.text.substring(previous.range().end(), element.range().start()).isBlank()
                ? List.of(this.replace(TextRange.of(previous.range().start(), element.range().end()), "")) : List.of();
    }

    /**
     * Reports whether a node has a comment in it.
     *
     * @param node the node
     * @return whether it has one
     */
    private static boolean hasComment(@NotNull final SyntaxNode node) {
        final String text = node.text();
        return text.contains("//") || text.contains("/*");
    }

    /**
     * Finds the innermost node of some kinds.
     *
     * @param token a token in it
     * @param kinds the kinds
     * @return the node, or {@code null}
     */
    @Nullable
    static SyntaxNode around(@NotNull final SyntaxToken token, @NotNull final Set<XiniKind> kinds) {
        for (final SyntaxNode node : token.ancestors()) {
            if (kinds.contains(XiniKind.of(node.kind()))) {
                return node;
            }
        }
        return null;
    }

    /**
     * Finds the innermost node of a kind around another one.
     *
     * @param inner the other node
     * @param kind the kind
     * @return the node, or {@code null}
     */
    @Nullable
    static SyntaxNode around(@NotNull final SyntaxNode inner, @NotNull final XiniKind kind) {
        for (final SyntaxNode node : inner.ancestors()) {
            if (node.kind().equals(kind.kind())) {
                return node;
            }
        }
        return null;
    }

    /**
     * Reads a part of a message; the type of what has no value is put in words there and comes back as {@code ()}.
     *
     * @param diagnostic the diagnostic
     * @param name the name of the part
     * @return its text, or {@code null} when the message has no such part
     */
    @Nullable
    private String argument(@NotNull final Diagnostic diagnostic, @NotNull final String name) {
        if (diagnostic.message() instanceof final Message.Formatted formatted) {
            for (final Arg argument : formatted.args()) {
                if (argument.name().equals(name)) {
                    return "no value".equals(argument.value()) ? "()" : HostDiagnostics.written(argument, this.marks);
                }
            }
        }
        return null;
    }

    /**
     * Shortens a name for a title.
     *
     * @param name the name
     * @return the name, or its beginning
     */
    @NotNull
    static String shown(@NotNull final String name) {
        return name.length() <= TextFixes.MAX_TITLE / 2 ? name : name.substring(0, TextFixes.MAX_TITLE / 2) + "...";
    }

    /**
     * Adds an element to a list whose last element has a comment behind it, which stays with that element.
     *
     * @param last the range of the last element, or {@code null} for an empty list
     * @param open the offset behind the bracket that opens the list, for an empty list
     * @param element the source of the new element
     * @return the edits, or none when there is no comment
     */
    @NotNull
    List<TextEdit> behindComment(@Nullable final TextRange last, final int open, @NotNull final String element) {
        final int end = last == null ? open : last.end();
        final Comments comments = this.comments(end, last == null);
        if (comments.start() < 0) {
            return List.of();
        }
        final int start = last == null ? comments.start() : last.start();
        final String before = this.text.substring(this.lineStart(start), start);
        final String line = TextFixes.terminatorAt(this.text, TextFixes.lineEnd(this.text, start));
        final TextEdit added = this.insert(comments.end(), (before.isBlank() ? line + before
                : comments.isLine() ? line + this.deeper(start) : " ") + element + (comments.isEnded() ? "," : ""));
        return last == null || comments.isEnded() ? List.of(added) : List.of(this.insert(end, ","), added);
    }

    /**
     * Writes the indentation of what stands one level below a line.
     *
     * @param offset an offset in the line
     * @return the blanks at the start of the line and four more
     */
    @NotNull
    private String deeper(final int offset) {
        final int line = this.lineStart(offset);
        int end = line;
        while (end < offset && (this.text.charAt(end) == ' ' || this.text.charAt(end) == '\t')) {
            end++;
        }
        return this.text.substring(line, end) + "    ";
    }

    /**
     * Finds the comments of a script that follow a place, before anything else but a comma.
     *
     * @param offset the place
     * @param isAcross whether comments on the following lines count
     * @return the comments
     */
    @NotNull
    private Comments comments(final int offset, final boolean isAcross) {
        int start = -1;
        int end = offset;
        int next = offset;
        boolean isEnded = false;
        boolean isLine = false;
        while (next < this.text.length()) {
            final char sign = this.text.charAt(next);
            if (sign == ' ' || sign == '\t' || isAcross && (sign == '\n' || sign == '\r')) {
                next++;
            } else if (sign == ',' && !isAcross && !isEnded) {
                isEnded = true;
                end = ++next;
            } else if (this.text.startsWith("//", next) || this.text.startsWith("/*", next)) {
                isLine = this.text.startsWith("//", next);
                start = next;
                next = isLine ? TextFixes.lineEnd(this.text, next) : this.commentEnd(next);
                end = next;
            } else {
                break;
            }
        }
        return new Comments(start, end, isEnded, isLine);
    }

    /**
     * Finds the end of a comment between slashes and stars, which can hold others.
     *
     * @param start the start of the comment
     * @return the offset behind it, or the end of the text when it has none
     */
    private int commentEnd(final int start) {
        int depth = 1;
        int next = start + 2;
        while (next < this.text.length() && depth > 0) {
            final boolean isOpen = this.text.startsWith("/*", next);
            final boolean isEnd = this.text.startsWith("*/", next);
            depth += isOpen ? 1 : isEnd ? -1 : 0;
            next += isOpen || isEnd ? 2 : 1;
        }
        return next;
    }

    /**
     * Goes up over the comments that stand directly above a line. A blank line ends them, so a licence at the top of
     * the file is none of them when such a line stands below it.
     *
     * @param line the start of the line
     * @param comment what a line with a comment begins with
     * @return the start of the first line of these comments, or of the line itself
     */
    int commented(final int line, @NotNull final Pattern comment) {
        int start = line;
        while (start > 0) {
            final int above = this.lineStart(start - (this.text.startsWith("\r\n", start - 2) ? 2 : 1));
            if (!comment.matcher(this.text.substring(above, start)).lookingAt()) {
                break;
            }
            start = above;
        }
        return start;
    }

    /**
     * Finds the comments of a script that stand directly above a statement, on lines of their own. Lines that go on
     * with a comment behind code are none of them: all that follow a comment behind an opening brace, and behind other
     * code those that begin in the same column.
     *
     * @param from the end of the last token before the statement
     * @param start the start of the statement, which begins its line
     * @return the start of the first line of these comments, or {@code -1} when there are none
     */
    int described(final int from, final int start) {
        int first = -1;
        int next = from;
        // the column of a comment behind code that the next line can go on with
        int behind = -1;
        boolean isCommented = false;
        while (next < start) {
            final char sign = this.text.charAt(next);
            if (sign == '\n' || sign == '\r') {
                // a blank line, or one that only the preprocessor reads, ends what belongs together
                first = isCommented ? first : -1;
                behind = isCommented ? behind : -1;
                isCommented = false;
                next += this.text.startsWith("\r\n", next) ? 2 : 1;
            } else if (sign == ' ' || sign == '\t') {
                next++;
            } else if (this.text.startsWith("//", next) || this.text.startsWith("/*", next)) {
                final int line = this.lineStart(next);
                // a line that begins in another comment, or behind one, is no place for a statement
                if (line < from) {
                    behind = behind < 0 ? next - line : behind;
                } else if (first < 0 && this.text.substring(line, next).isBlank()
                        && (behind < 0 || this.text.charAt(from - 1) != '{' && behind != next - line)) {
                    first = line;
                }
                isCommented = true;
                next = this.text.startsWith("//", next) ? TextFixes.lineEnd(this.text, next) : this.commentEnd(next);
            } else {
                first = -1;
                behind = -1;
                isCommented = false;
                next = TextFixes.lineEnd(this.text, next);
            }
        }
        return first;
    }

    /**
     * Finds the start of a line.
     *
     * @param offset an offset in the line
     * @return the start of the line, in the first one behind a byte order mark
     */
    int lineStart(final int offset) {
        return lineStart(this.text, offset);
    }

    /**
     * Finds the start of a line of a text.
     *
     * @param text the text
     * @param offset an offset in the line
     * @return the offset of its first character, behind a byte order mark
     */
    static int lineStart(@NotNull final String text, final int offset) {
        int start = offset;
        while (start > 0 && text.charAt(start - 1) != '\n' && text.charAt(start - 1) != '\r') {
            start--;
        }
        return start == 0 && offset > 0 && text.charAt(0) == '\uFEFF' ? 1 : start;
    }

    /**
     * Removes a part with its documentation and its own lines.
     *
     * @param part the part
     * @return the edits; none when a directive stands in it
     */
    @NotNull
    private List<TextEdit> removal(@NotNull final TextRange part) {
        return SourceRemoval.of(this.text, List.of(Span.of(this.context.unit().id(), part.start(), part.end())));
    }

    /**
     * Replaces a part.
     *
     * @param part the part
     * @param replacement the new text
     * @return the edit
     */
    @NotNull
    TextEdit replace(@NotNull final TextRange part, @NotNull final String replacement) {
        return TextEdit.replace(Span.of(this.context.unit().id(), part.start(), part.end()), replacement);
    }

    /**
     * Inserts a text.
     *
     * @param offset where
     * @param inserted the text
     * @return the edit
     */
    @NotNull
    TextEdit insert(final int offset, @NotNull final String inserted) {
        return TextEdit.insert(this.context.unit().id(), offset, inserted);
    }

    /**
     * Comments behind a place.
     *
     * @param start where the last one starts, or -1 without a comment
     * @param end where the last one ends, or the place itself
     * @param isEnded whether a comma follows the place
     * @param isLine whether the last one goes to the end of its line
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Comments(int start, int end, boolean isEnded, boolean isLine) {
    }

    /**
     * A change that may repair a mistake.
     *
     * @param title what the editor shows
     * @param edits the edits on the text of the editor
     * @param key the key that changes for the files that include this one, {@link #ANY} for a change that is wrong
     *            beside every such file, or {@code null}
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Proposal(@NotNull String title, @NotNull List<TextEdit> edits, @Nullable String key) {

        /**
         * A name that every text has in it.
         */
        static final String ANY = "";

        /**
         * Describes a change that no other file can see.
         *
         * @param title what the editor shows
         * @param edits the edits on the text of the editor
         */
        Proposal(@NotNull final String title, @NotNull final List<TextEdit> edits) {
            this(title, edits, null);
        }
    }
}
