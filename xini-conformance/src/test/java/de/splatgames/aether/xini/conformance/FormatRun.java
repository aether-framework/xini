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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.xini.format.XiniFormatOptions;
import de.splatgames.aether.xini.format.XiniFormatResult;
import de.splatgames.aether.xini.format.XiniFormatter;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Formats one input through the public formatter and checks what every formatting must keep.
 *
 * <p>The invariants are read from the outside: formatting the output
 * again gives the same bytes; the significant tokens of input and output are the same sequence, so no item crosses a
 * directive line and no directive is added, removed or reordered; and a refused formatting returns the input. Token
 * comparison allows exactly the rewrites the formatter documents: the canonical order of a modifier list, the quote
 * style of an include path when requested, the {@code .0} spelling of the marker version, a trailing comma of a unit
 * list, a requested marker, and the spelling of line terminators. The byte order mark and an end-of-file character are
 * compared as well, since they are trivia to the parser.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FormatRun {

    /**
     * Upper bound of syntax elements visited by one token walk.
     */
    private static final int MAX_ELEMENTS = 2_000_000;

    /**
     * A marker version written with a redundant {@code .0}.
     */
    private static final Pattern REDUNDANT_VERSION = Pattern.compile("[1-9][0-9]{0,3}\\.0");

    /**
     * Exact input bytes.
     */
    private @NotNull final byte[] input;

    /**
     * File name the input is parsed under.
     */
    @NotNull
    private final String name;

    /**
     * Formatter options used, profile and level applied.
     */
    @NotNull
    private final XiniFormatOptions options;

    /**
     * Result of the formatter.
     */
    @NotNull
    private final XiniFormatResult result;

    /**
     * Keeps one finished run.
     *
     * @param input exact input bytes
     * @param name file name the input is parsed under
     * @param options formatter options used
     * @param result result of the formatter
     */
    private FormatRun(@NotNull final byte[] input,
                      @NotNull final String name,
                      @NotNull final XiniFormatOptions options,
                      @NotNull final XiniFormatResult result) {
        this.input = input;
        this.name = name;
        this.options = options;
        this.result = result;
    }

    /**
     * Formats input bytes decoded as UTF-8, a byte order mark kept as its character.
     *
     * @param input exact input bytes
     * @param name file name whose extension decides the level unless one is forced
     * @param profile profile of the parse
     * @param level level forced on the input, or {@code null} when its name and marker decide
     * @param options formatter options before profile and level are applied
     * @return the run
     * @throws NullPointerException if a reference argument other than {@code level} is {@code null}
     */
    @NotNull
    static FormatRun of(@NotNull final byte[] input,
                        @NotNull final String name,
                        @NotNull final XiniProfile profile,
                        @Nullable final XiniLevel level,
                        @NotNull final XiniFormatOptions options) {
        final XiniFormatOptions applied = options.toBuilder()
                .parseOptions(options.parseOptions().withProfile(Objects.requireNonNull(profile, "profile")))
                .forcedLevel(level)
                .build();
        final XiniFormatResult result = XiniFormatter.create(applied).format(unit(name, decode(input)));
        return new FormatRun(input, name, applied, result);
    }

    /**
     * Builds formatter options from the canonical spelling of a case manifest.
     *
     * @param format options by name, absent ones at their defaults
     * @return options
     * @throws IllegalArgumentException if a value is outside its option's set
     */
    @NotNull
    static XiniFormatOptions options(@NotNull final Map<String, String> format) {
        final XiniFormatOptions.Builder builder = XiniFormatOptions.builder();
        for (final Map.Entry<String, String> option : format.entrySet()) {
            final String value = option.getValue();
            switch (option.getKey()) {
                case "indentBranches" -> builder.indentBranches(Boolean.parseBoolean(value));
                case "addMarker" -> builder.addMarker(Boolean.parseBoolean(value));
                case "quoteIncludePaths" -> builder.quoteIncludePaths(Boolean.parseBoolean(value));
                case "lineEnding" -> builder.lineEnding(XiniFormatOptions.LineEnding.valueOf(
                        value.toUpperCase(java.util.Locale.ROOT)));
                case "iniLevel" -> builder.iniLevel(XiniFormatOptions.IniLevel.valueOf(
                        value.toUpperCase(java.util.Locale.ROOT)));
                default -> throw new IllegalArgumentException("unknown format option " + option.getKey());
            }
        }
        return builder.build();
    }

    /**
     * Returns the result of the formatter.
     *
     * @return result
     */
    @NotNull
    XiniFormatResult result() {
        return this.result;
    }

    /**
     * Returns the bytes the formatter produced, UTF-8 encoded.
     *
     * @return output bytes; the byte order mark is part of the text when the input had one
     */
    byte @NotNull [] output() {
        return this.result.text().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Renders the status and the diagnostics of the result.
     *
     * @return the status on the first line, then {@code code severity} per diagnostic in result order
     */
    @NotNull
    String report() {
        final StringBuilder text = new StringBuilder().append(this.result.status().name()).append('\n');
        for (final Diagnostic diagnostic : this.result.diagnostics()) {
            text.append(diagnostic.code() == null ? "<uncoded>" : diagnostic.code().id()).append(' ')
                    .append(diagnostic.severity().name().toLowerCase(java.util.Locale.ROOT)).append('\n');
        }
        return text.toString();
    }

    /**
     * Lists the codes of the result's diagnostics whose severity is a bug.
     *
     * @return codes in result order
     */
    @NotNull
    @Unmodifiable
    List<String> bugCodes() {
        return this.result.diagnostics().stream()
                .filter(diagnostic -> diagnostic.severity() == Severity.BUG && diagnostic.code() != null)
                .map(diagnostic -> Objects.requireNonNull(diagnostic.code()).id())
                .toList();
    }

    /**
     * Checks the formatting invariants.
     *
     * @return one line per broken invariant, empty when all hold
     */
    @NotNull
    @Unmodifiable
    List<String> violations() {
        final List<String> failures = new ArrayList<>();
        final byte[] output = this.output();
        if (this.result.status() == XiniFormatResult.Status.REFUSED
                || this.result.status() == XiniFormatResult.Status.UNCHANGED
                || this.result.status() == XiniFormatResult.Status.INI_LEVEL_KEPT) {
            if (!Arrays.equals(this.input, output)) {
                failures.add(this.result.status() + " returned other bytes than the input");
            }
            return List.copyOf(failures);
        }
        final FormatRun again = of(output, this.name, this.options.parseOptions().profile(),
                this.options.forcedLevel(), this.options);
        if (!Arrays.equals(output, again.output())) {
            failures.add("formatting the output again changes it (" + again.result.status() + ")");
        }
        final XiniLevel level = this.result.level();
        final XiniParse before = parse(level, decode(this.input));
        final XiniParse after = parse(level, this.result.text());
        final boolean markerAdded = this.options.addMarker() && !hasMarker(before.tree().root());
        final List<String> left = tokens(before, false);
        final List<String> right = tokens(after, markerAdded);
        if (!left.equals(right)) {
            failures.add("significant tokens differ at " + firstDifference(left, right));
        }
        return List.copyOf(failures);
    }

    /**
     * Parses text at a level with the run's parse options.
     *
     * @param level level of the formatter result
     * @param text text to parse
     * @return lossless parse
     */
    @NotNull
    private XiniParse parse(@NotNull final XiniLevel level, @NotNull final String text) {
        return XiniLanguage.of(level, XiniSyntax.versioned(this.options.parseOptions(), text))
                .parse(unit(this.name, text));
    }

    /**
     * Lists the normalized significant tokens of a parse, then its retained file-mark trivia.
     *
     * @param parse lossless parse
     * @param skipMarker whether the first marker directive is left out
     * @return token lines {@code KIND text}
     * @throws IllegalStateException if the tree has more than 2,000,000 elements
     */
    @NotNull
    private List<String> tokens(@NotNull final XiniParse parse, final boolean skipMarker) {
        final List<String> result = new ArrayList<>();
        final Deque<SyntaxElement> stack = new ArrayDeque<>();
        stack.push(parse.tree().root());
        boolean markerSkipped = !skipMarker;
        int visited = 0;
        while (!stack.isEmpty()) {
            if (++visited > MAX_ELEMENTS) {
                throw new IllegalStateException("more than " + MAX_ELEMENTS + " syntax elements");
            }
            final SyntaxElement element = stack.pop();
            if (element instanceof final SyntaxToken token) {
                trivia(token.leadingTrivia(), result);
                result.add(this.token(token));
                trivia(token.trailingTrivia(), result);
                continue;
            }
            final SyntaxNode node = (SyntaxNode) element;
            final XiniKind kind = XiniKind.of(node.kind());
            if (!markerSkipped && kind == XiniKind.XINI_DIRECTIVE) {
                markerSkipped = true;
                continue;
            }
            if (kind == XiniKind.MODIFIER_LIST) {
                result.add("MODIFIERS " + sortedModifiers(node));
                continue;
            }
            final int dropped = kind == XiniKind.UNIT_LIST ? trailingUnitComma(node) : -1;
            for (int index = node.elementCount() - 1; index >= 0; index--) {
                if (index != dropped) {
                    stack.push(node.element(index));
                }
            }
        }
        return result;
    }

    /**
     * Normalizes one token to the spelling every allowed rewrite shares.
     *
     * @param token token
     * @return {@code KIND text} with line terminators as line feeds; an end-of-file character is spelled like its
     * trivia form, since a line feed the formatter adds before it turns the token into trivia
     */
    @NotNull
    private String token(@NotNull final SyntaxToken token) {
        final XiniKind kind = XiniKind.of(token.kind());
        if (kind == XiniKind.EOF_CHARACTER) {
            return kind.name();
        }
        final String text = token.text().replace("\r\n", "\n").replace('\r', '\n');
        final SyntaxNode parent = token.parent();
        final XiniKind parentKind = parent == null ? null : XiniKind.of(parent.kind());
        if (parentKind == XiniKind.XINI_DIRECTIVE && kind == XiniKind.DIRECTIVE_ARGUMENT
                && REDUNDANT_VERSION.matcher(text).matches()) {
            return kind.name() + ' ' + text.substring(0, text.length() - 2);
        }
        if (parentKind == XiniKind.INCLUDE_DIRECTIVE && this.options.quoteIncludePaths()
                && (kind == XiniKind.STRING || kind == XiniKind.RAW_STRING) && text.length() >= 2) {
            final String content = text.substring(1, text.length() - 1);
            return "PATH " + (kind == XiniKind.STRING ? content.replace("\\\\", "\\").replace("\\\"", "\"") : content);
        }
        return name(token.kind()) + ' ' + text;
    }

    /**
     * Adds the byte order mark and end-of-file character trivia of a token.
     *
     * @param trivia leading or trailing trivia
     * @param result token lines
     */
    private static void trivia(@NotNull final List<SyntaxTrivia> trivia, @NotNull final List<String> result) {
        for (final SyntaxTrivia piece : trivia) {
            final XiniKind kind = XiniKind.of(piece.kind());
            if (kind == XiniKind.BYTE_ORDER_MARK || kind == XiniKind.EOF_CHARACTER) {
                result.add(kind.name());
            }
        }
    }

    /**
     * Spells the modifiers of a list in sorted order, so the canonical reordering compares equal.
     *
     * @param list modifier list node
     * @return modifier texts, sorted and joined by blanks
     */
    @NotNull
    private static String sortedModifiers(@NotNull final SyntaxNode list) {
        final List<String> modifiers = new ArrayList<>();
        for (final SyntaxNode modifier : list.children()) {
            final List<String> parts = new ArrayList<>();
            for (final SyntaxToken token : modifier.tokens()) {
                parts.add(token.text());
            }
            modifiers.add(String.join(" ", parts));
        }
        for (final SyntaxToken token : list.tokens()) {
            if (token.parent() == list) {
                modifiers.add(name(token.kind()) + ':' + token.text());
            }
        }
        modifiers.sort(String::compareTo);
        return String.join(" ", modifiers);
    }

    /**
     * Finds the comma directly behind the last entry of a unit list.
     *
     * @param list unit list node
     * @return element index of that comma, or {@code -1}
     */
    private static int trailingUnitComma(@NotNull final SyntaxNode list) {
        int lastEntry = -1;
        for (int index = 0; index < list.elementCount(); index++) {
            if (list.element(index) instanceof final SyntaxNode child
                    && XiniKind.of(child.kind()) == XiniKind.UNIT_ENTRY) {
                lastEntry = index;
            }
        }
        final int comma = lastEntry + 1;
        return lastEntry >= 0 && comma < list.elementCount() && list.element(comma) instanceof final SyntaxToken token
                && XiniKind.of(token.kind()) == XiniKind.COMMA ? comma : -1;
    }

    /**
     * Tells whether a tree holds a marker directive.
     *
     * @param root root node
     * @return whether a child of the root, or of its header, is a marker directive
     */
    private static boolean hasMarker(@NotNull final SyntaxNode root) {
        final Deque<SyntaxNode> stack = new ArrayDeque<>();
        stack.push(root);
        int visited = 0;
        while (!stack.isEmpty() && ++visited <= MAX_ELEMENTS) {
            final SyntaxNode node = stack.pop();
            if (XiniKind.of(node.kind()) == XiniKind.XINI_DIRECTIVE) {
                return true;
            }
            for (final SyntaxNode child : node.children()) {
                stack.push(child);
            }
        }
        return false;
    }

    /**
     * Describes where two token lists first differ, without any token text.
     *
     * @param left tokens of the input
     * @param right tokens of the output
     * @return index and the two kinds at it
     */
    @NotNull
    private static String firstDifference(@NotNull final List<String> left, @NotNull final List<String> right) {
        int index = 0;
        while (index < left.size() && index < right.size() && left.get(index).equals(right.get(index))) {
            index++;
        }
        return "token " + index + " (" + kindAt(left, index) + " -> " + kindAt(right, index) + ")";
    }

    /**
     * Returns the kind part of a token line.
     *
     * @param tokens token lines
     * @param index position
     * @return kind, or {@code end} past the last token
     */
    @NotNull
    private static String kindAt(@NotNull final List<String> tokens, final int index) {
        if (index >= tokens.size()) {
            return "end";
        }
        final String line = tokens.get(index);
        final int blank = line.indexOf(' ');
        return blank < 0 ? line : line.substring(0, blank);
    }

    /**
     * Returns the name of a syntax kind.
     *
     * @param kind syntax kind
     * @return XINI kind name, or the kind's own spelling for a kind of another registry
     */
    @NotNull
    private static String name(@NotNull final SyntaxKind kind) {
        final XiniKind known = XiniKind.of(kind);
        return known == null ? kind.toString() : known.name();
    }

    /**
     * Decodes bytes as UTF-8.
     *
     * @param bytes input bytes
     * @return text, a byte order mark kept as U+FEFF
     */
    @NotNull
    static String decode(@NotNull final byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8);
    }

    /**
     * Wraps text as a standalone source unit.
     *
     * @param name unit name
     * @param text text
     * @return source unit
     */
    @NotNull
    private static SourceUnit unit(@NotNull final String name, @NotNull final String text) {
        return SourceUnit.standalone(SourceText.of(name, text));
    }
}
