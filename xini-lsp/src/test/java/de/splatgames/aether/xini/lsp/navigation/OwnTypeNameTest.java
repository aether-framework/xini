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
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.highlight.HighlightModifier;
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the editor takes a name such as {@code List} for what it means in the file: the type that the file
 * declares or imports, or else the built-in type.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class OwnTypeNameTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * Document that the root includes.
     */
    private static final String MODULE = "file:///w/m.xini";

    /**
     * Start of the address of every part of the library.
     */
    private static final String LIBRARY = "xini:prelude/";

    @ParameterizedTest(name = "{0}")
    @DisplayName("an own type is found by its name, the built-in type by its path")
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
            "script { struct #List { a: int } fn f(l: ^List) -> int = l.a; } ~",
            "script { struct #List { a: int } fn f() -> int { let l = ^List { a: 1 }; l.a } } ~",
            "script { enum #Result { A, B } fn f() -> int { match ^Result::A { Result::A => 1, _ => 2 } } } ~",
            "script { struct List { a: int } fn f(l: xini.prelude::^List<int>) -> int = l.len(); } ~ List",
            "script { struct List { a: int } fn f(l: ^Map<string, int>) -> int = l.len(); } ~ Map",
            "script { type #Map = int; fn f(l: ^Map) -> int = l; } ~",
            "unit #List: long { li = 1 }\\na: ^List = 3li ~",
            "unit #List: long { li = 1 }\\na: xini.prelude::List<^List> = [3li] ~",
            "unit List: long { li = 1 }\\na: xini.prelude::^List<List> = [3li] ~ List",
            "unit #List: long { li = 1 }\\nscript { fn f(l: ^List) -> bool = l > 1li; } ~",
            "script { use xini.prelude::List as ^Seq; fn f(l: Seq<int>) -> int = l.len(); } ~ List",
            "script { use xini.prelude::List as Seq; fn f(l: ^Seq<int>) -> int = l.len(); } ~ List",
            "script { use xini.prelude::List as Seq; }\\na: ^Seq<int> = [1] ~ List",
            "script { enum #Mode { Fast, Slow } }\\na: ^Mode = \"Fast\" ~",
            "script { enum #Map { Fast, Slow } }\\na: ^Map = \"Fast\" ~"})
    void definitionFollowsTheRank(@NotNull final String body, @Nullable final String library) {
        assertDefinition("#xini 1.1\n#scripts allow\n", body, library);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a name at a key means the same when scripts do not run")
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
            "unit #List: long { li = 1 }\\na: ^List = 3li ~",
            "script { struct List { a: int } }\\na: xini.prelude::^List<int> = [3] ~ List",
            "script { struct List { a: int } }\\na: ^Map<string, int> = {} ~ Map",
            "script { use xini.prelude::Map as Dict; }\\na: ^Dict<string, int> = {} ~ Map"})
    void definitionWithoutScripts(@NotNull final String body, @Nullable final String library) {
        assertDefinition("#xini 1.1\n#scripts deny\n", body, library);
    }

    @Test
    @DisplayName("a type of a script that does not run is not taken for the built-in type of its name")
    void scriptTypeWithoutScripts() {
        final String text = "#xini 1.1\n#scripts deny\nscript { struct List { a: int } }\na: List = 3\n";
        try (XiniAnalysis fixture = open(text, new MapFileLoader())) {
            assertThat(definition(fixture, text.indexOf("List = 3"))).singleElement().satisfies(target ->
                    assertThat(target.focus().range().start()).isEqualTo(text.indexOf("List {")));
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("an imported type is found in its file, also at a key")
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
            "script { use m::List; }\\na: ^List = 2n",
            "script { use m::^List; }\\na: List = 2n",
            "script { use m::List; fn f(l: ^List) -> bool = l > 1n; }",
            "script { use m::List as Map; }\\na: ^Map = 2n",
            "a: m::^List = 2n"})
    void importedType(@NotNull final String body) {
        final String text = "#xini 1.1\n#include 'm.xini'\n#scripts allow\n" + body.replace("\\n", "\n") + "\n";
        final String module = "#xini 1.1\n#module m\npub unit List: long { n = 1 }\n";
        try (XiniAnalysis fixture = open(text.replace("^", ""), new MapFileLoader().put(MODULE, module))) {
            assertThat(definition(fixture, text.indexOf('^'))).singleElement().satisfies(target -> {
                assertThat(target.file()).isEqualTo(fixture.file(MODULE));
                assertThat(target.focusRange().start()).isEqualTo(module.indexOf("List"));
            });
        }
    }

    @Test
    @DisplayName("in a 1.0 file the name stays the built-in type")
    void olderFile() {
        assertDefinition("#xini 1\n#scripts allow\n", "a: ^List<int> = [1]", "List");
        assertDefinition("#xini 1\n#scripts allow\n", "script { fn f(l: ^List<int>) -> int = l.len(); }", "List");
    }

    @Test
    @DisplayName("the references of an own type hold its uses and none of the built-in type")
    void references() {
        final String text = "#xini 1.1\n#scripts allow\nunit List: long { li = 1 }\na: List = 1li\n"
                + "b: xini.prelude::List<List> = [2li]\nscript { fn f(l: List) -> xini.prelude::List<int> = [1]; }\n";
        try (XiniAnalysis fixture = open(text, new MapFileLoader())) {
            final List<FileRange> found = fixture.analysis().references(
                    new FilePosition(fixture.file(), text.indexOf("List")), true, Cancellation.none());
            assertThat(found).extracting(range -> range.range().start()).containsExactlyInAnyOrder(
                    text.indexOf("List: long"), text.indexOf("List = 1li"), text.indexOf("List> = [2li]"),
                    text.indexOf("List) ->"));
        }
    }

    @Test
    @DisplayName("the hover of an own type shows the declaration of the file")
    void hover() {
        final String text = "#xini 1.1\n#scripts allow\nscript { struct List { width: int } fn f(l: List) -> int = "
                + "l.width; }\n";
        try (XiniAnalysis fixture = open(text, new MapFileLoader())) {
            final Hover hover = fixture.analysis().hover(new FilePosition(fixture.file(), text.indexOf("List) ->")),
                    Cancellation.none());
            assertThat(hover).isNotNull();
            assertThat(hover.contents().value()).contains("struct List").doesNotContain("List<T>");
        }
    }

    @Test
    @DisplayName("an own type has no color of the library, the built-in type behind its path has it")
    void colors() {
        final String text = "#xini 1.1\n#scripts deny\nunit List: long { li = 1 }\na: List = 1li\n"
                + "b: xini.prelude::List<List> = [2li]\nc: Map<string, int> = {}\n";
        try (XiniAnalysis fixture = open(text, new MapFileLoader())) {
            final List<HighlightToken> tokens = fixture.analysis().highlights(fixture.file(), null,
                    Cancellation.none());
            assertThat(inLibrary(tokens, text.indexOf("List = 1li"))).isEqualTo("false");
            assertThat(inLibrary(tokens, text.indexOf("List<List>"))).isEqualTo("true");
            assertThat(inLibrary(tokens, text.indexOf("List> = [2li]"))).isEqualTo("false");
            assertThat(inLibrary(tokens, text.indexOf("Map<"))).isEqualTo("true");
        }
    }

    /**
     * Checks where a name leads.
     *
     * @param head the header of the file
     * @param body the file after the header, with {@code ^} before the asked name and {@code #} before the name of the
     *             expected declaration
     * @param library the built-in type that the name means, or {@code null} for a type of the file
     */
    private static void assertDefinition(@NotNull final String head, @NotNull final String body,
                                         @Nullable final String library) {
        final String marked = body.replace("\\n", "\n") + "\n";
        final String text = head + marked.replace("^", "").replace("#", "");
        final int caret = head.length() + marked.replace("#", "").indexOf('^');
        try (XiniAnalysis fixture = open(text, new MapFileLoader())) {
            assertThat(definition(fixture, caret)).as(body).singleElement().satisfies(target -> {
                if (library == null) {
                    assertThat(target.file()).isEqualTo(fixture.file());
                    assertThat(target.focusRange().start())
                            .isEqualTo(head.length() + marked.replace("^", "").indexOf('#'));
                } else {
                    assertThat(fixture.analysis().path(target.file()).value()).startsWith(LIBRARY)
                            .endsWith("/" + library.toLowerCase(Locale.ROOT));
                }
            });
        }
    }

    /**
     * Tells whether the only token at a place carries the modifier of the library.
     *
     * @param tokens the tokens
     * @param start the start of the place
     * @return {@code true} or {@code false} as text, and more than one word when there is not one token
     */
    @NotNull
    private static String inLibrary(@NotNull final List<HighlightToken> tokens, final int start) {
        return String.join(" ", tokens.stream().filter(token -> token.start() == start)
                .map(token -> String.valueOf(token.has(HighlightModifier.DEFAULT_LIBRARY))).toList());
    }

    /**
     * Opens a document beside the library.
     *
     * @param text the document text
     * @param files the other files
     * @return the fixture
     */
    @NotNull
    private static XiniAnalysis open(@NotNull final String text, @NotNull final MapFileLoader files) {
        return XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), LibraryDocuments.over(files));
    }

    /**
     * Requests the definition in the open document.
     *
     * @param fixture the open fixture
     * @param offset caret offset
     * @return the targets
     */
    @NotNull
    private static List<NavigationTarget> definition(@NotNull final XiniAnalysis fixture, final int offset) {
        return fixture.analysis().definition(new FilePosition(fixture.file(), offset), Cancellation.none());
    }
}
