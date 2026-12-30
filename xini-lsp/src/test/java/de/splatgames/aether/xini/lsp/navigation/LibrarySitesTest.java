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
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.HighlightModifier;
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.model.library.LibraryPart;
import de.splatgames.aether.xini.model.library.LibraryTexts;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies colours, definition and hover in the texts of the standard library.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class LibrarySitesTest {

    /**
     * Address of the text about lists.
     */
    private static final String LIST = "xini:prelude/collections/list";

    /**
     * A line that declares a function, a type or a constant, with its keyword and its name.
     */
    private static final Pattern DECLARATION =
            Pattern.compile("(?m)^ +(?:pub )?(fn|type|enum|const) ([A-Za-z_][A-Za-z0-9_]*)");

    /**
     * Code in a line, which has no group, or a name in brackets that is no link to a page.
     */
    private static final Pattern LINK =
            Pattern.compile("`[^`]*`|\\[([A-Za-z_][A-Za-z0-9_]*(?:::[A-Za-z_][A-Za-z0-9_]*)*)(?:\\(\\))?](?!\\()");

    @Test
    @DisplayName("every text has no syntax error and every declared name has its color")
    void everyDeclaredNameHasItsColor() {
        final List<String> wrong = new ArrayList<>();
        int declarations = 0;
        for (final LibraryPart part : LibraryTexts.parts()) {
            final String address = part.resource().canonical();
            try (XiniAnalysis fixture = open(address, part.text())) {
                assertThat(fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE).toString())
                        .as(address).doesNotContain("ERROR");
                final List<HighlightToken> tokens = tokens(fixture);
                assertThat(tokens).as(address).noneMatch(token -> token.kind().equals(HighlightKind.PROPERTY));
                final Matcher matcher = DECLARATION.matcher(part.text());
                while (matcher.find()) {
                    declarations++;
                    final HighlightToken token = tokenAt(tokens, matcher.start(2));
                    final List<String> expected = switch (matcher.group(1)) {
                        case "fn" -> List.of("function", "method");
                        case "const" -> List.of("variable");
                        default -> List.of("type");
                    };
                    if (token == null || token.end() != matcher.end(2) || !expected.contains(token.kind().name())
                            || !token.has(HighlightModifier.DECLARATION)
                            || !token.has(HighlightModifier.DEFAULT_LIBRARY)) {
                        wrong.add(address + ' ' + matcher.group(2) + ' ' + token);
                    }
                }
            }
        }
        assertThat(wrong).isEmpty();
        assertThat(declarations).isGreaterThan(150);
    }

    @Test
    @DisplayName("every name in brackets in a documentation comment leads to a declaration")
    void everyLinkHasATarget() {
        final List<String> dead = new ArrayList<>();
        int links = 0;
        for (final LibraryPart part : LibraryTexts.parts()) {
            final String address = part.resource().canonical();
            try (XiniAnalysis fixture = open(address, part.text())) {
                for (final TextRange link : links(part.text())) {
                    links++;
                    if (definition(fixture, link.end()).size() != 1) {
                        dead.add(address + ' ' + part.text().substring(link.start(), link.end()));
                    }
                }
            }
        }
        assertThat(dead).isEmpty();
        assertThat(links).isGreaterThan(150);
    }

    @Test
    @DisplayName("a function without a path is found in every part of the same module")
    void functionsOfTheSameModule() {
        assertThat(target("xini:clock/module", "[now]", 1)).isEqualTo("xini:clock/time now fn now(");
        assertThat(target("xini:clock/module", "[unix_millis]", 1))
                .isEqualTo("xini:clock/time unix_millis fn unix_millis(");
        final String other = text("xini:clock/module").replace("[now]", "[next_int]");
        try (XiniAnalysis fixture = open("xini:clock/module", other)) {
            assertThat(definition(fixture, other.indexOf("[next_int]") + 2)).isEmpty();
        }
    }

    @Test
    @DisplayName("each part of a signature has a color of its own")
    void signatureColors() {
        assertThat(colors("xini:prelude/outcome/option", "#[intrinsic]\n        fn ok_or<U>(self, e: U) "
                + "-> Result<T, U>;")).containsExactly("# decorator", "[ decorator", "intrinsic decorator",
                "] decorator", "fn keyword", "ok_or method declaration defaultLibrary",
                "< operator", "U typeParameter declaration", "> operator", "self keyword",
                "e parameter declaration", ": operator", "U typeParameter", "-> operator",
                "Result type defaultLibrary", "< operator", "T typeParameter", "U typeParameter", "> operator");
        assertThat(colors("xini:prelude/outcome/option", "pub enum Option<T> { Some(T), None }"))
                .containsExactly("pub keyword", "enum keyword", "Option type declaration defaultLibrary",
                        "< operator", "T typeParameter declaration", "> operator",
                        "Some enumMember declaration defaultLibrary", "T typeParameter",
                        "None enumMember declaration defaultLibrary");
    }

    @Test
    @DisplayName("names in signatures and documentation comments lead to their declarations")
    void namesLeadToDeclarations() {
        assertThat(target(LIST, "[List::push]", 7)).isEqualTo(LIST + " push fn push(");
        assertThat(target(LIST, "[List::push]", 2)).isEqualTo(LIST + " List type List<");
        assertThat(target(LIST, "@see List::index_of", 12)).isEqualTo(LIST + " index_of fn index_of(");
        assertThat(target("xini:clock/time", "@see unix_millis", 6))
                .isEqualTo("xini:clock/time unix_millis fn unix_millis(");
        assertThat(target("xini:clock/time", "-> offsetdatetime", 4))
                .isEqualTo("xini:prelude/temporal/offsetdatetime offsetdatetime type offsetdatetime;");
        assertThat(target("xini:prelude/outcome/option", "-> Result<T", 4))
                .isEqualTo("xini:prelude/outcome/result Result enum Result<");
        assertThat(target("xini:prelude/outcome/option", "[Option::map]", 10))
                .isEqualTo("xini:prelude/outcome/option map fn map<");
    }

    @Test
    @DisplayName("a declaration, a type parameter and a comment lead nowhere")
    void otherPlacesLeadNowhere() {
        assertThat(target(LIST, "pub type List", 10)).isNull();
        assertThat(target(LIST, "impl<T> List", 5)).isNull();
        assertThat(target("xini:clock/module", "The current time", 6)).isNull();
    }

    /**
     * Compares the description of a name in the library with that of its use in a configuration file.
     */
    @Test
    @DisplayName("a name is described as at its use in an ordinary file")
    void hoverEqualsThatOfAUse() {
        final String use = "#xini 1\n#scripts allow\na = ${ [1, 2].find(|x| x > 1) }\n";
        final String expected;
        try (XiniAnalysis fixture = open("file:///w/a.xini", use)) {
            expected = hover(fixture, use.indexOf("find"));
        }
        assertThat(expected).startsWith(
                "xini:prelude › collections › list\n\n```xini\nfn find(self, p: fn(T) -> bool) -> T?\n```\n");
        final String list = text(LIST);
        try (XiniAnalysis fixture = open(LIST, list)) {
            assertThat(hover(fixture, list.indexOf("fn find(") + 3)).isEqualTo(expected);
            assertThat(hover(fixture, list.indexOf("fn find(") + 7)).isEqualTo(expected);
        }
        final String any = text("xini:prelude/core/any");
        try (XiniAnalysis fixture = open("xini:prelude/core/any", any)) {
            assertThat(hover(fixture, any.indexOf("fn to_string(") + 3))
                    .startsWith("xini:prelude › core › any\n").endsWith("\n\n*Since XINI 1.1*");
        }
    }

    @Test
    @DisplayName("an unknown name in a comment and an unknown address have no target")
    void unknownNamesHaveNoTarget() {
        final String text = "#xini 1.1\n#module xini.nope\n//! See [Nope::push], [nope], [List::nope] and [List].\n";
        try (XiniAnalysis fixture = open("xini:nope", text)) {
            assertThat(definition(fixture, text.indexOf("Nope::push") + 7)).isEmpty();
            assertThat(definition(fixture, text.indexOf("[nope]") + 2)).isEmpty();
            assertThat(definition(fixture, text.indexOf("List::nope") + 8)).isEmpty();
            assertThat(definition(fixture, text.indexOf("[List]") + 2)).hasSize(1);
            assertThat(hover(fixture, text.indexOf("[nope]") + 2)).isNull();
        }
    }

    /**
     * Cuts a library text at many places and asks everything.
     */
    @Test
    @DisplayName("an opened library address with a broken text answers without a failure")
    void brokenTextAnswers() {
        final String whole = text("xini:prelude/outcome/option");
        final int body = whole.indexOf("pub enum");
        final String signature = "script { impl<T: > T? { fn [Option::] f<U>(self, : fn(T -> Self where T: ; const ; }";
        final List<String> texts = new ArrayList<>(List.of("", "}", "#![", "///", "//! [List", signature));
        for (int end = body; end < whole.length() && end < body + 400; end += 7) {
            texts.add(whole.substring(0, end));
        }
        for (final String text : texts) {
            try (XiniAnalysis fixture = open("xini:prelude/outcome/option", text)) {
                tokens(fixture);
                fixture.analysis().symbols(fixture.file(), Cancellation.NONE);
                for (int offset = Math.max(0, text.length() - 40); offset <= text.length(); offset++) {
                    hover(fixture, offset);
                    definition(fixture, offset);
                    references(fixture, offset);
                }
            }
        }
    }

    @Test
    @DisplayName("a changed text does not point its own declarations at the library")
    void changedTextHasNoOwnTargets() {
        final String text = text("xini:clock/time").replace("//! The current time,", "//! Changed,");
        try (XiniAnalysis fixture = open("xini:clock/time", text)) {
            assertThat(definition(fixture, text.indexOf("@see unix_millis") + 6)).isEmpty();
            assertThat(hover(fixture, text.indexOf("fn now") + 4)).isNull();
            assertThat(definition(fixture, text.indexOf("-> long") + 4)).hasSize(1);
        }
    }

    @Test
    @DisplayName("references, occurrences, links and formatting are empty in a library text")
    void otherFeaturesAreEmpty() {
        final String list = text(LIST);
        try (XiniAnalysis fixture = open(LIST, list)) {
            assertThat(references(fixture, list.indexOf("fn push(") + 4)).isZero();
            assertThat(fixture.analysis().links(fixture.file(), Cancellation.NONE)).isEmpty();
            assertThat(fixture.analysis().documentHighlights(
                    new FilePosition(fixture.file(), list.indexOf("fn push(") + 4), Cancellation.NONE)).isEmpty();
        }
    }

    /**
     * Finds the names in brackets that the documentation comments of a text have outside code.
     *
     * @param text the text
     * @return the ranges of the names without the brackets and without a call after the name
     */
    @NotNull
    static List<TextRange> links(@NotNull final String text) {
        final List<TextRange> result = new ArrayList<>();
        boolean code = false;
        int start = 0;
        for (final String line : text.split("\n", -1)) {
            final String comment = line.stripLeading();
            if (!comment.startsWith("///") && !comment.startsWith("//!")) {
                code = false;
            } else if (comment.substring(3).stripLeading().startsWith("```")) {
                code = !code;
            } else if (!code) {
                final Matcher matcher = LINK.matcher(line);
                while (matcher.find()) {
                    if (matcher.group(1) != null) {
                        result.add(TextRange.of(start + matcher.start(1), start + matcher.end(1)));
                    }
                }
            }
            start += line.length() + 1;
        }
        return result;
    }

    /**
     * Counts references and formats nothing.
     *
     * @param fixture the open text
     * @param offset the caret
     * @return the number of references
     */
    private static int references(@NotNull final XiniAnalysis fixture, final int offset) {
        return fixture.analysis().references(new FilePosition(fixture.file(), offset), true, Cancellation.NONE)
                .size();
    }

    /**
     * Lists the tokens of a piece of a text.
     *
     * @param address address of the text
     * @param piece the piece
     * @return text, kind and modifiers of every token in it
     */
    @NotNull
    private static List<String> colors(@NotNull final String address, @NotNull final String piece) {
        final String text = text(address);
        final int start = text.indexOf(piece);
        assertThat(start).as(piece).isNotNegative();
        try (XiniAnalysis fixture = open(address, text)) {
            return tokens(fixture).stream()
                    .filter(token -> token.start() >= start && token.end() <= start + piece.length())
                    .map(token -> text.substring(token.start(), token.end()) + ' ' + token.kind().name()
                            + HighlightModifier.standard().stream().filter(token::has)
                                    .map(modifier -> ' ' + modifier.name()).reduce("", String::concat))
                    .toList();
        }
    }

    /**
     * Follows a name of a library text.
     *
     * @param address address of the text
     * @param anchor text in front of and around the name
     * @param shift distance of the caret from the start of the anchor
     * @return address, name and the text around the declared name, or {@code null} without a target
     */
    @Nullable
    private static String target(@NotNull final String address, @NotNull final String anchor, final int shift) {
        final String text = text(address);
        assertThat(text).contains(anchor);
        try (XiniAnalysis fixture = open(address, text)) {
            final List<NavigationTarget> targets = definition(fixture, text.indexOf(anchor) + shift);
            if (targets.isEmpty()) {
                return null;
            }
            assertThat(targets).hasSize(1);
            final String uri = fixture.analysis().path(targets.getFirst().file()).value();
            final TextRange focus = targets.getFirst().focusRange();
            final String other = text(uri);
            final int word = other.lastIndexOf(' ', focus.start() - 2) + 1;
            return uri + ' ' + other.substring(focus.start(), focus.end()) + ' '
                    + other.substring(word, focus.end() + 1);
        }
    }

    /**
     * Returns the text of a library address.
     *
     * @param address the address
     * @return the text
     */
    @NotNull
    private static String text(@NotNull final String address) {
        return LibraryTexts.parts().stream().filter(part -> part.resource().canonical().equals(address))
                .findFirst().orElseThrow().text();
    }

    /**
     * Opens a text as the server does.
     *
     * @param address its address
     * @param text the text
     * @return the fixture
     */
    @NotNull
    private static XiniAnalysis open(@NotNull final String address, @NotNull final String text) {
        return XiniAnalysis.open(address, text, XiniLanguageFeatures.create(),
                LibraryDocuments.over(new MapFileLoader()));
    }

    /**
     * Reads every token.
     *
     * @param fixture the open text
     * @return the tokens in order
     */
    @NotNull
    private static List<HighlightToken> tokens(@NotNull final XiniAnalysis fixture) {
        return fixture.analysis().highlights(fixture.file(), null, Cancellation.NONE);
    }

    /**
     * Finds the token that starts at an offset.
     *
     * @param tokens the tokens
     * @param start the offset
     * @return the token, or {@code null}
     */
    @Nullable
    private static HighlightToken tokenAt(@NotNull final List<HighlightToken> tokens, final int start) {
        return tokens.stream().filter(token -> token.start() == start).findFirst().orElse(null);
    }

    /**
     * Asks for the definition at a caret.
     *
     * @param fixture the open text
     * @param offset the caret
     * @return the targets
     */
    @NotNull
    private static List<NavigationTarget> definition(@NotNull final XiniAnalysis fixture, final int offset) {
        return fixture.analysis().definition(new FilePosition(fixture.file(), offset), Cancellation.NONE);
    }

    /**
     * Asks for the description at a caret.
     *
     * @param fixture the open text
     * @param offset the caret
     * @return the Markdown text, or {@code null}
     */
    @Nullable
    private static String hover(@NotNull final XiniAnalysis fixture, final int offset) {
        final Hover hover = fixture.analysis().hover(new FilePosition(fixture.file(), offset), Cancellation.NONE);
        return hover == null ? null : hover.contents().value();
    }
}
