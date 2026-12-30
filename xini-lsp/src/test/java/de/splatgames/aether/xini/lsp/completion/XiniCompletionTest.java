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
package de.splatgames.aether.xini.lsp.completion;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.FileLoader;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.completion.CompletionDetails;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.ide.completion.CompletionProvider;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies what completion offers at a caret, in which order, and which text an item replaces. The mark {@code <|>} in
 * a text is the caret.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class XiniCompletionTest {

    /**
     * Open document of the fixtures.
     */
    static final String ROOT = "file:///w/a.xini";

    /**
     * The mark of the caret.
     */
    private static final String CARET = "<|>";

    /**
     * Directives a header accepts after its first line.
     */
    private static final List<String> HEADER = List.of("#module", "#include", "#include?", "#scripts", "#define",
            "#undef", "#if", "#ifdef", "#ifndef", "#elif", "#else", "#endif", "#error", "#warning", "#region",
            "#endregion");

    /**
     * Directives the parser accepts below the header.
     */
    private static final List<String> BODY = List.of("#if", "#ifdef", "#ifndef", "#elif", "#else", "#endif",
            "#error", "#warning", "#region", "#endregion");

    /**
     * The modifiers in the order of the language.
     */
    private static final List<String> MODIFIERS = List.of("read-only", "volatile", "secret", "final", "open",
            "override", "deprecated", "required", "local");

    /**
     * The built-in types in the order in which they are suggested.
     */
    private static final List<String> BUILT_IN = List.of("string", "char", "bool", "boolean", "i8", "i16", "i32",
            "int", "i64", "long", "u8", "u16", "u32", "u64", "f32", "float", "f64", "double", "bigint", "decimal",
            "duration", "period", "size", "date", "time", "datetime", "offsetdatetime", "path", "uri", "List<",
            "Map<");

    @ParameterizedTest
    @ValueSource(strings = {"#<|>", "#x<|>", "#xi<|>ni 1", "\n#<|>", "#<|>\nk = 1\n", "#!/usr/bin/xini\n#<|>"})
    @DisplayName("the first line offers the version marker before the other directives")
    void firstLine(@NotNull final String text) {
        final List<String> expected = new ArrayList<>(HEADER);
        if (!text.startsWith("\n")) {
            expected.addFirst("#xini");
        }
        assertThat(labels(text)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"#xini 1\n#<|>", "#xini 1\n#inc<|>", "#xini 1\n#inc<|>\nk = 1\n[s]\nb = 2\n",
            "#xini 1\r\n\t#<|>\r\nk = 1\r\n", "#xini 1\n#define A 1\n# text\n#<|>\n#define B 2\n",
            "#xini 1\n#if A\n#de<|>\n#endif\n", "#xini 1\n#include?<|>\n"})
    @DisplayName("a header line offers what a header accepts, without the version marker")
    void header(@NotNull final String text) {
        assertThat(labels(text)).isEqualTo(HEADER);
    }

    @Test
    @DisplayName("a directive that a file may have once is not offered again")
    void once() {
        assertThat(labels("#xini 1\n#module a\n#scripts deny\n#<|>\n")).doesNotContain("#module", "#scripts")
                .contains("#include", "#define");
        assertThat(labels("#xini 1\n#mod<|>ule a\n")).contains("#module");
    }

    @ParameterizedTest
    @ValueSource(strings = {"#xini 1\nk = 1\n#<|>", "#xini 1\n[s]\n#i<|>\nk = 1\n",
            "#xini 1\n#if A\nk = 1\n#e<|>\n#endif\n", "#xini 1\n#if A\n#endif\n[s]\n\n  #<|>\n"})
    @DisplayName("below the header only the directives of the body are offered")
    void body(@NotNull final String text) {
        assertThat(labels(text)).isEqualTo(BODY);
    }

    @Test
    @DisplayName("language version 1.1 offers the elifdef branches, version 1 does not")
    void elifdefFromVersionOneOne() {
        assertThat(labels("#xini 1.1\nk = 1\n#<|>")).containsExactly("#if", "#ifdef", "#ifndef", "#elif", "#elifdef",
                "#elifndef", "#else", "#endif", "#error", "#warning", "#region", "#endregion");
        assertThat(labels("#xini 1.0\nk = 1\n#<|>")).isEqualTo(BODY);
    }

    @Test
    @DisplayName("a directive replaces its whole word with the hash and says what it does")
    void directiveEdit() {
        final CompletionList list = complete("#xini 1\n#inc<|>lude?\n");
        assertThat(list.range().start()).isEqualTo(8);
        assertThat(list.range().end()).isEqualTo(17);
        assertThat(item(list, "#include").detail()).isEqualTo("reads another file at this place");
        assertThat(item(list, "#include").insertText()).isEqualTo("#include");
        assertThat(list.items()).allSatisfy(item -> {
            assertThat(item.detail()).isNotBlank().doesNotContain("\n");
            assertThat(item.filterText()).isEqualTo(item.label());
            assertThat(item.preselected()).isFalse();
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"#scripts <|>", "#scripts\t<|>\n", "#scripts al<|>\nk = 1\n", "#scripts d<|>eny ; text"})
    @DisplayName("the script modes are offered after #scripts")
    void scriptModes(@NotNull final String line) {
        assertThat(labels("#xini 1\n" + line)).containsExactly("deny", "text", "allow");
    }

    @ParameterizedTest
    @ValueSource(strings = {"#xini <|>", "#xini 1.<|>\nk = 1\n", "#xini nonsense<|>\n", "#!shebang\n#xini <|>"})
    @DisplayName("the versions are offered in an .ini file while its marker does not select XINI level yet")
    void versionsWhileTheMarkerIsTyped(@NotNull final String text) {
        assertThat(complete("file:///w/a.ini", text, new MapFileLoader()).items()).extracting(CompletionItem::label)
                .containsExactly("1", "1.1");
    }

    @ParameterizedTest
    @ValueSource(strings = {"#xini <|>", "#xini 1<|>", "#xini 1.<|>\nk = 1\n"})
    @DisplayName("the versions of the language are offered after #xini")
    void versions(@NotNull final String text) {
        final CompletionList list = complete(text);
        assertThat(list.items()).extracting(CompletionItem::label).containsExactly("1", "1.1");
        assertThat(list.range().start()).isEqualTo(6);
        assertThat(list.items()).allSatisfy(item -> assertThat(item.detail()).isNotBlank());
    }

    @ParameterizedTest
    @ValueSource(strings = {"# <|>", "# text<|>", "#<|> text", "##<|>", "; no<|>te", "k = 1 ; no<|>te", "[s] # no<|>te",
            "#scripts deny ; al<|>", "#scripts deny <|>", "#module a<|>", "#define A<|>", "#error 'a<|>'",
            "#open <|>", "#nope <|>", "k = <|>", "k = va<|>lue", "k = 'a<|>b'", "k = \"a<|>", "k = 'a = <|>",
            "k: string = tr<|>", "k: string = 'x: <|>'", "k: bool = true <|>", "k: bool = 'tr<|>'", "k <|>= 1",
            "k <|>", "k 1<|>", "k = \"\"\"\nse<|>\n\"\"\"", "k = [1,\n  se<|>\n]", "[s] <|>", "[s]<|>", "['a<|>",
            "'a<|>", "deprecated('se<|>') k = 1", "k: int <|>= 1", "k: int <|>", "#ifdef A <|>", "#if A <|>",
            "#if 'a<|>'", "secret k = se<|>", "unit T { t = 1, se<|> }", "k = 1.<|>", "k = a/<|>", "/<|>", "=<|>",
            "k = [\n  1,\n  <|>",
            "k = [\n  1,\n  #<|>", "k = [\n  1,\n  se<|>", "k = {\n<|>", "unit T {\n  t = 1,\n  <|>",
            "k = \"\"\"\nabc\n<|>", "k = \'\'\'\nabc\n<|>", ".<|>", "  .<|>", "secret .<|>", "[.<|>", "a..<|>",
            "k: int, <|>", "k: int<<|>", "k: xini.prelude::int<<|>", "k: List<int>, <|>", "unit T {<|>"})
    @DisplayName("nothing is offered in comments, strings, plain values and finished words")
    void nothing(@NotNull final String line) {
        assertThat(labels("#xini 1\n" + line)).as("end of file").isEmpty();
        assertThat(labels("#xini 1\n" + line + "\nk2 = 1\n[t]\nk3 = 1\n")).as("before other lines").isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"<|>", "#<|>", "[<|>", "se<|>", "k: <|>", "#if <|>"})
    @DisplayName("a file of the INI level offers nothing")
    void iniLevel(@NotNull final String text) {
        assertThat(labels("file:///w/a.ini", text, new MapFileLoader())).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"<|>", "se<|>", "se<|>cret", "<|>secret k = 1", "  <|>", "\t\tre<|>\n", "[s]\n<|>\nk = 1\n",
            "[s]\nk = 1\nse<|>", "k = 1\n<|>\n[t]\n", "k: int = 1\nre<|>\nb = 2\n", "k = 'a'\r\nre<|>\r\nb = 2\r\n",
            "k = \"a\nre<|>\nb = 2\n"})
    @DisplayName("the start of a key line offers the modifiers")
    void modifiers(@NotNull final String text) {
        assertThat(labels("#xini 1\n" + text)).startsWith(MODIFIERS.toArray(String[]::new));
    }

    @Test
    @DisplayName("a modifier that is written already is not offered again")
    void writtenModifiers() {
        assertThat(labels("#xini 1\nread-only <|>")).endsWith("volatile", "secret", "final", "open", "override",
                "deprecated", "required", "local").doesNotContain("read-only");
        assertThat(labels("#xini 1\ndeprecated('use b') secret lo<|>\nb = 1\n")).endsWith("read-only", "volatile",
                "final", "open", "override", "required", "local").doesNotContain("secret", "deprecated");
        assertThat(labels("#xini 1\nserver.se<|>")).doesNotContain("secret");
    }

    @Test
    @DisplayName("a caret inside a word replaces the whole word, before a word nothing")
    void replacedWord() {
        assertThat(complete("#xini 1\nread<|>-only k = 1").range()).isEqualTo(TextRange.of(8, 17));
        assertThat(complete("#xini 1\n<|>secret k = 1").range()).isEqualTo(TextRange.of(8, 8));
        assertThat(complete("#xini 1\nk: Li<|>st<int> = 1").range()).isEqualTo(TextRange.of(11, 15));
        assertThat(complete("#xini 1\n😀 = 1\nx: in<|>").range()).isEqualTo(TextRange.of(18, 20));
    }

    @ParameterizedTest
    @ValueSource(strings = {"k: <|>", "k:<|>", "k: in<|>", "k: in<|>t = 5", "k: <|>= 5", "k: List<<|>",
            "k: List<in<|>>", "k: Map<string, <|>", "read-only k: <|>", "secret a.b: st<|>", "'a: b': <|>",
            "[s]\nk:\t<|>"})
    @DisplayName("the built-in types are offered after the colon and in type arguments")
    void types(@NotNull final String line) {
        assertThat(labels("#xini 1\n" + line)).as("end of file").isEqualTo(BUILT_IN);
        assertThat(labels("#xini 1\n" + line + "\nb = 1\n[t]\nc = 1\n")).as("before other lines").isEqualTo(BUILT_IN);
    }

    @Test
    @DisplayName("the types of the file come before the built-in types, those of modules after them")
    void ownTypes() {
        final MapFileLoader disk = new MapFileLoader().put("file:///w/world.xini",
                "#xini 1.1\n#module world\npub unit Ticks { t = 1 }\nunit Hidden { h = 1 }\n");
        final String head = "#xini 1.1\n#include 'world.xini'\nunit wait { w = 1 }\nunit List { l = 1, ls = 2l }\n";
        final List<String> expected = new ArrayList<>(List.of("List", "wait"));
        expected.addAll(BUILT_IN);
        expected.set(expected.indexOf("List<"), "xini.prelude::List<");
        expected.add("world::Ticks");
        assertThat(labels(ROOT, head + "k: <|>\n", disk)).isEqualTo(expected);
        assertThat(labels(ROOT, head + "k: world::<|>\n", disk)).containsExactly("Ticks");
        assertThat(labels(ROOT, head + "k: world::Ti<|> = 5\n", disk)).containsExactly("Ticks");
        assertThat(labels(ROOT, head + "k: nope::<|>\n", disk)).isEmpty();
        assertThat(labels(ROOT, head + "k: xini.prelude::<|>\n", disk)).isEqualTo(BUILT_IN);
        final CompletionList list = complete(ROOT, head + "k: wor<|>ld::Ticks = 5\n", disk);
        assertThat(list.range().length()).isEqualTo("world::Ticks".length());
        assertThat(item(list, "world::Ticks").detail()).isEqualTo("unit Ticks: long in world.xini");
        assertThat(item(list, "wait").detail()).isEqualTo("unit wait: long");
    }

    @Test
    @DisplayName("types that scripts declare and import are offered with what they are")
    void scriptTypes() {
        final MapFileLoader disk = new MapFileLoader().put("file:///w/b.xini",
                "#xini 1.1\n#module b\n#scripts allow\nscript { pub enum Mode { A, B } struct Secret { x: int } }\n");
        final CompletionList list = complete(ROOT, "#xini 1.1\n#scripts allow\n#include 'b.xini'\n"
                + "script { use b::Mode as M; type Port = u16; struct Point { x: int } }\nk: <|>\n", disk);
        assertThat(list.items().subList(0, 3)).extracting(item -> item.label() + "|" + item.detail())
                .containsExactly("M|enum Mode in b.xini", "Point|struct Point", "Port|type alias Port");
        assertThat(list.items().getLast().label()).isEqualTo("b::Mode");
    }

    @ParameterizedTest
    @ValueSource(strings = {"flag: bool = <|>", "flag: bool =<|>", "flag: bool = tr<|>", "flag: bool = tr<|>ue",
            "flag:bool? = f<|>", "flag: xini.prelude::bool = <|>", "flag: xini.prelude::boolean? = <|>",
            "secret flag: bool = <|>", "[s]\nopen a.b: bool = <|>"})
    @DisplayName("a key of the type bool offers its two values")
    void constants(@NotNull final String line) {
        assertThat(labels("#xini 1\n" + line)).as("end of file").containsExactly("true", "false");
        assertThat(labels("#xini 1\n" + line + "\nb = 1\n")).as("before a line").containsExactly("true", "false");
    }

    @ParameterizedTest
    @ValueSource(strings = {"mode: Mode = <|>", "mode: Mode =<|>", "mode: Mode? = F<|>", "mode: M = <|>",
            "mode: Alias = <|>", "mode: b::Mode = <|>"})
    @DisplayName("a key of an enum offers the variants that are written bare")
    void enumValues(@NotNull final String line) {
        final MapFileLoader disk = new MapFileLoader().put("file:///w/b.xini",
                "#xini 1\n#module b\n#scripts allow\nscript { pub enum Mode { Fast, Slow, Custom(int) } }\n");
        final String head = "#xini 1\n#include 'b.xini'\nscript { use b::Mode as M; "
                + (line.contains("Mode") && !line.contains("b::") ? "enum Mode { Fast, Slow, Custom(int) } " : "")
                + "enum Other { X, Y } type Alias = Other; }\n";
        assertThat(labels(ROOT, head + line + "\n", disk))
                .isEqualTo(line.contains("Alias") ? List.of("X", "Y") : List.of("Fast", "Slow"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"flag: bool = <|>", "flag: bool =<|>", "mode: Mode = <|>"})
    @DisplayName("the list of values opens behind the equals sign and behind a blank")
    void valueTriggers(@NotNull final String line) {
        final String text = "#xini 1\nscript { enum Mode { Fast, Slow } }\n" + line;
        assertThat(XiniCompletion.TRIGGERS).contains('=', ' ');
        assertThat(typed(text, line.endsWith(" <|>") ? ' ' : '=')).hasSize(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"flag: bool =<|>", "flag: bool =tr<|>", "mode: Mode =<|>", "mode: Mode =Fa<|>", "k:<|>",
            "k:in<|>", "unit U: long { u = 1 }\nk:<|>"})
    @DisplayName("what is accepted directly behind an equals sign or a colon writes the blank behind the sign")
    void blankBeforeValue(@NotNull final String line) {
        final String head = "#xini 1\n#scripts allow\nscript { enum Mode { Fast, Slow } }\n";
        final String text = head + line.replace("<|>", "") + "\n";
        final int sign = Math.max(text.lastIndexOf('='), line.startsWith("k:") || line.contains("\nk:")
                ? text.lastIndexOf(':') : -1);

        assertThat(complete(head + line + "\n").items()).isNotEmpty().allSatisfy(item -> {
            assertThat(item.insertText()).doesNotStartWith(" ");
            assertThat(item.additionalEdits()).containsExactly(
                    new TextReplacement(TextRange.of(sign, sign + 1), text.charAt(sign) + " "));
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"flag: bool = <|>", "flag: bool = tr<|>", "mode: Mode = <|>", "k: <|>", "k: in<|>"})
    @DisplayName("behind a blank nothing is added")
    void noSecondBlank(@NotNull final String line) {
        final String head = "#xini 1\n#scripts allow\nscript { enum Mode { Fast, Slow } }\n";

        assertThat(complete(head + line + "\n").items()).isNotEmpty()
                .allSatisfy(item -> assertThat(item.additionalEdits()).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"a = <|>", "a: int = <|>", "a =<|>", "<|>", "a = 1 <|>", "[s] <|>", "#if <|>",
            "script { let a = <|> }", "a = ${ 1 == <|> }", "# x = <|>", "flag: bool = true <|>"})
    @DisplayName("a blank and an equals sign open no other list")
    void noOtherList(@NotNull final String line) {
        final char typed = line.endsWith("=<|>") ? '=' : ' ';
        assertThat(typed("#xini 1\n" + line, typed)).isEmpty();
    }

    /**
     * Completes as an editor does after a typed character.
     *
     * @param marked the text with the mark of the caret
     * @param character the typed character
     * @return the labels in the order of the answer
     */
    @NotNull
    private static List<String> typed(@NotNull final String marked, final char character) {
        final int offset = marked.indexOf(CARET);
        final String text = marked.substring(0, offset) + marked.substring(offset + CARET.length());
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), new MapFileLoader())) {
            return fixture.analysis().completion(new FilePosition(fixture.file(), offset),
                            CompletionTrigger.character(character), Cancellation.none())
                    .items().stream().map(CompletionItem::label).toList();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"x = [1, 2", "x = {a: 1", "x = [", "x = [1,\ny = 2", "x = [[1], [2]", "  x = [1, 2"})
    @DisplayName("a bracket that was never closed does not take the lists away from the lines below it")
    void belowUnclosed(@NotNull final String open) {
        final MapFileLoader disk = new MapFileLoader().put("file:///w/base.xini",
                "#xini 1\nport: int = 1\n[server]\nhost = a\n");
        for (final String line : List.of("<|>", "po<|>", "[<|>", "flag: bool = <|>", "k: <|>")) {
            final String head = "#xini 1\n#include 'base.xini'\n";
            assertThat(labels(ROOT, head + open + "\n\n" + line + "\n", disk)).as(line).isNotEmpty()
                    .isEqualTo(labels(ROOT, head + "x = 1\n\n" + line + "\n", disk));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"\n", "\r\n", "\r"})
    @DisplayName("an unclosed bracket is measured against its own line whatever ends the lines")
    void belowIndentedUnclosed(@NotNull final String end) {
        final String head = "#xini 1\n[server]\n";
        final String open = (head + "  x = [1, 2\n\n  <|>\n").replace("\n", end);
        final String closed = (head + "  x = 1\n\n  <|>\n").replace("\n", end);
        assertThat(labels(open)).isNotEmpty().isEqualTo(labels(closed));
    }

    @ParameterizedTest
    @ValueSource(strings = {"x = [\n<|>", "x = [1,\n<|>", "x = {\n<|>", "x = [1,\n    <|>", "x = [1\n    po<|>",
            "x = {a: 1,\n<|>\n}", "x = [\n<|>\n]", "  x = [1\n    <|>", "x = [1, # [\n<|>",
            "x = [\n  1,\n  # more\npo<|>", "[server]\nx = [\n  # first\n[<|>", "x = [1,\n# a\n# b\n<|>"})
    @DisplayName("a line that goes on with a list or a map starts no key")
    void insideUnclosed(@NotNull final String text) {
        assertThat(labels("#xini 1\n" + text + "\n")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"a = ${ <|>gr }", "a = ${ <|>gr() }", "a = ${ 1 + <|>gr }", "a = ${<|>gr}",
            "a = ${ <|>gr", "a = ${ g<|>r }", "script { fn f() = <|>gr; }", "script { fn f() { <|>gr(); } }",
            "script { fn f() {\n <|>gr\n } }", "a = ${ greet(<|>gr) }", "a = ${ [1, <|>gr] }"})
    @DisplayName("a name is completed also from in front of it")
    void beforeName(@NotNull final String line) {
        assertThat(labels("#xini 1.1\nscript { fn greet() = 1; }\n" + line + "\n")).contains("greet");
    }

    @ParameterizedTest
    @ValueSource(strings = {"#if <|>", "#if FA<|>", "#if !<|>", "#if FAST && <|>", "#if (<|>", "#if defined(<|>",
            "#ifdef <|>", "#ifndef FA<|>ST", "#if FAST\n#elif <|>\n#endif"})
    @DisplayName("a condition offers the symbols in force, those of the file first")
    void symbols(@NotNull final String line) {
        final String text = "#xini 1\n#define FAST true\n#define alpha 1\n#define gone 1\n#undef gone\n"
                + "#if false\n#define never 1\n#endif\n" + line + "\n#define later 1\n";
        final List<String> labels = labels(text);
        assertThat(labels).startsWith("FAST", "alpha").contains("os.name")
                .doesNotContain("gone", "never", "later").doesNotHaveDuplicates();
        assertThat(labels.subList(2, labels.size())).isSorted();
    }

    @ParameterizedTest
    @ValueSource(strings = {"#ifdef X\n#elifdef <|>\n#endif", "#ifdef X\n#elifndef FA<|>\n#endif",
            "#if false\n#elifdef <|>\n#endif"})
    @DisplayName("the elifdef directives offer symbols from version 1.1 on and nothing before")
    void symbolsAfterElifdef(@NotNull final String line) {
        assertThat(labels("#xini 1.1\n#define FAST 1\n" + line + "\n")).startsWith("FAST");
        assertThat(labels("#xini 1\n#define FAST 1\n" + line + "\n")).isEmpty();
    }

    @Test
    @DisplayName("a symbol says where it comes from and never what it is")
    void symbolOrigins() {
        final String text = "#xini 1\n#define FAST 4711\n#if <|>\n#endif\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text.replace(CARET, ""))) {
            fixture.settings(Map.of("xini.symbols.TOKEN", "0815"));
            final CompletionList list = complete(fixture, text.indexOf(CARET));
            assertThat(list.items().getFirst().label()).isEqualTo("FAST");
            assertThat(item(list, "FAST").detail()).isEqualTo("defined in a.xini, line 2");
            assertThat(list.items().get(1).label()).isEqualTo("TOKEN");
            assertThat(item(list, "TOKEN").detail()).isEqualTo("set by the host");
            assertThat(item(list, "os.name").detail()).isEqualTo("built in");
            assertThat(list.items().toString()).doesNotContain("4711", "0815");
        }
        assertThat(labels("#xini 1\n#define FAST 1\n#undef <|>\n")).containsExactly("FAST");
    }

    @Test
    @DisplayName("an inactive branch offers what needs no names")
    void inactive() {
        final String head = "#xini 1\nunit Own { o = 1 }\n#define A 1\n";
        assertThat(labels(head + "#if false\nk: <|>\n#endif\n")).isEqualTo(BUILT_IN);
        assertThat(labels(head + "#if false\n<|>\n#endif\n")).isEqualTo(MODIFIERS);
        assertThat(labels(head + "#if true\nk: <|>\n#endif\n")).startsWith("Own");
    }

    @Test
    @DisplayName("what needs no names reads no other file")
    void fixedReadsNothing() {
        final List<String> reads = new ArrayList<>();
        final MapFileLoader files = new MapFileLoader().put("file:///w/b.xini", "#xini 1\n");
        final FileLoader disk = (path, cancellation) -> {
            reads.add(path.value());
            return files.load(path, cancellation);
        };
        for (final String line : List.of("#<|>", "#scripts <|>", "k: bool = <|>", "k = <|>")) {
            complete(ROOT, "#xini 1\n#include 'b.xini'\n" + line, disk);
        }
        assertThat(reads).doesNotContain("file:///w/b.xini");
        complete(ROOT, "#xini 1\n#include 'b.xini'\nk: <|>", disk);
        assertThat(reads).contains("file:///w/b.xini");
    }

    /**
     * Requires that a generic type brings its angle bracket along only when none follows.
     */
    @Test
    @DisplayName("a generic type inserts its angle bracket once")
    void angleBracketOnce() {
        assertThat(item(complete("#xini 1\nk: <|>\n"), "List<").insertText()).isEqualTo("List<");
        assertThat(item(complete("#xini 1\nk: Li<|><int>\n"), "List<").insertText()).isEqualTo("List");
    }

    /**
     * Requires names in a group that has no end yet, and none from a branch beside the caret.
     */
    @Test
    @DisplayName("a group that is still being written hides no names")
    void unfinishedGroups() {
        final String head = "#xini 1\n#define A 1\nunit Own { t = 1 }\n";
        assertThat(labels(head + "#if true\n#if <|>\n")).startsWith("A");
        assertThat(labels(head + "#ifdef A\nk: <|>\n")).startsWith("Own");
        assertThat(labels(head + "#if A &&\nk: <|>\n#endif\n")).startsWith("Own");
        assertThat(labels("#xini 1\n#if true\n#define B 1\n#else\n#define C 1\n#if <|>\n"))
                .contains("C").doesNotContain("B");
        assertThat(labels(head + "#if false\n#if true\nk: <|>\n#endif\n#endif\n")).isEqualTo(BUILT_IN);
    }

    @Test
    @DisplayName("extreme inputs answer: empty files, long lines, deep groups and deep paths")
    void extremes() {
        assertThat(labels("<|>")).startsWith("read-only");
        assertThat(labels("#xini 1\nk = " + "a".repeat(10_000) + "<|>")).isEmpty();
        assertThat(labels("#xini 1\nk: Map<" + "List<".repeat(2_000) + "in<|>")).isEqualTo(BUILT_IN);
        assertThat(labels("#xini 1\n" + "#if true\n".repeat(500) + "#<|>\n" + "#endif\n".repeat(500)))
                .isEqualTo(HEADER);
        assertThat(labels("#xini 1\n#define A 1\n" + "#if true\n".repeat(500) + "#if <|>\n")).startsWith("A");
        assertThat(labels("#xini 1\n" + "a.".repeat(32) + "b<|>")).doesNotContain("secret");
        assertThat(labels("#xini 1\r<|>")).startsWith("read-only");
        assertThat(labels("#xini 1\r\nk = 1\r<|>\n")).isEmpty();
    }

    @Test
    @DisplayName("a second request answers the same")
    void repeated() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, "#xini 1\nunit Own { o = 1 }\nk: \n")) {
            assertThat(complete(fixture, 30)).isEqualTo(complete(fixture, 30));
            assertThat(complete(fixture, 30).items().getFirst().label()).isEqualTo("Own");
        }
    }

    @Test
    @DisplayName("a cancelled request ends with the cancellation")
    void cancelled() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, "#xini 1\nk: \n")) {
            assertThatThrownBy(() -> fixture.analysis().completion(new FilePosition(fixture.file(), 11),
                    CompletionTrigger.invoked(), () -> true)).isInstanceOf(CancelledException.class);
        }
    }

    @Test
    @DisplayName("resolving a type gives its documentation, and nothing once it is gone")
    void resolved() {
        final String text = "#xini 1.1\n/// Time of the game.\nunit Ticks { t = 1 }\nk: \n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final CompletionList list = complete(fixture, text.length() - 1);
            final String own = item(list, "Ticks").data();
            final String builtIn = item(list, "u16").data();
            assertThat(own).isNotNull();
            assertThat(builtIn).isNotNull();
            assertThat(documentation(fixture, own)).contains("Time of the game.");
            assertThat(documentation(fixture, builtIn)).contains("u16");
            fixture.update("#xini 1.1\nk: \n", List.of());
            assertThat(documentation(fixture, own)).isEmpty();
            for (final String broken : List.of("", "x", "TYPE", "TYPE\n\n", "TYPE\nnot a file\nx", "KEY\nx\ny")) {
                assertThat(documentation(fixture, broken)).as(broken).isEmpty();
            }
        }
    }

    /**
     * Resolves an item.
     *
     * @param fixture the open document
     * @param data the data of the item
     * @return the text of its documentation, empty without one
     */
    @NotNull
    static String documentation(@NotNull final XiniAnalysis fixture, @NotNull final String data) {
        final CompletionDetails details = fixture.analysis().resolveCompletion(fixture.file(), data,
                Cancellation.none());
        return details == null || details.documentation() == null ? "" : details.documentation().value();
    }

    @ParameterizedTest
    @ValueSource(strings = {"unit T: <|>", "unit T:<|>", "pub unit T: lo<|>ng { t = 1 }", "unit T: u<|> {"})
    @DisplayName("the base of a unit offers the sized integer types")
    void unitBase(@NotNull final String line) {
        assertThat(labels("#xini 1\n" + line)).containsExactly("i8", "i16", "i32", "int", "i64", "long", "u8", "u16",
                "u32", "u64");
    }

    @Test
    @DisplayName("a word before a comment is replaced without the comment")
    void beforeComment() {
        assertThat(complete("#xini 1\n[wor<|>  ; note").range()).isEqualTo(TextRange.of(9, 12));
        assertThat(complete("#xini 1\n[a.wor<|> # note").range()).isEqualTo(TextRange.of(11, 14));
        assertThat(complete("#xini 1\n#include 'a<|> ; note").range()).isEqualTo(TextRange.of(18, 19));
        assertThat(complete("#xini 1\n#include 'd/a<|>  # note").range()).isEqualTo(TextRange.of(20, 21));
    }

    @Test
    @DisplayName("the hash opens no list on its own")
    void noTriggerForHash() {
        assertThat(XiniCompletion.TRIGGERS).doesNotContain('#');
    }

    @ParameterizedTest
    @ValueSource(strings = {"over<|>ride fn f() = 1;", "se<|>cret script { }",
            "se<|>cret override fn f() = 1;", "secret <|>fn f() = 1;", "override <|>script { }"})
    @DisplayName("the modifiers of a script item are offered as modifiers")
    void scriptItemModifiers(@NotNull final String line) {
        final List<String> labels = labels("#xini 1.1\n#scripts allow\n" + line + "\n");
        if (line.startsWith("over<|>")) {
            assertThat(labels).isEqualTo(MODIFIERS);
        } else if (line.startsWith("secret <|>")) {
            assertThat(labels).doesNotContain("secret").contains("override");
        } else if (line.startsWith("override <|>")) {
            assertThat(labels).doesNotContain("override").contains("secret");
        } else {
            assertThat(labels).contains("secret");
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            script { let a = <!>; }                  | ScriptName
            script { <!> }                           | ScriptName
            script { f(<!>) }                        | ScriptName
            script {<!>}                             | ScriptName
            fn f() = <!>;                            | ScriptName
            fn f(a: <!>) = 1;                        | ScriptName
            fn f() = a.<!>;                          | ScriptName
            k = ${ <!> }                             | ScriptName
            k = ${<!>                                | ScriptName
            script { let a = "x \\{<!>}"; }          | ScriptName
            script { let a = "x \\{ f(<!>              | ScriptName
            script { // no<!>te\\n }                  | None
            script { /* no<!> */ }                   | None
            script { /* no<!>                        | None
            script { /// no<!>\\n fn f() = 1; }       | None
            script { let a = "no<!>te"; }            | None
            script { let a = "no<!>                  | None
            script { let a = 'no<!>te'; }            | None
            script { let a = "x<!> \\{a}"; }         | None
            script { let a = "x \\{a} no<!>"; }      | None
            script { let a = "x"<!>; }               | None
            script { let a = 12<!>; }                | ScriptName
            script { let a = 1<!>2; }                | None
            script { let a = 0x1<!>; }               | None
            script { let na<!>me = 1; }              | None
            script { let mut <!> }                   | None
            script { struct S<!> }                   | None
            script<!> { }                            | None
            script <!>{ }                            | None
            scr<!>ipt { }                            | None
            fn na<!>me() = 1;                        | None
            fn <!>                                   | None
            fn name<!>() = 1;                        | None
            """)
    @DisplayName("script code offers names only where a name can stand")
    void scriptPlaces(@NotNull final String line, @NotNull final String expected) {
        final String text = "#xini 1.1\n#scripts allow\n" + line.replace("\\n", "\n").replace("<!>", CARET) + "\n";
        assertThat(contextAt(text)).isEqualTo(expected);
    }

    @Test
    @DisplayName("types of a script in a section and in a group are offered")
    void nestedScripts() {
        assertThat(labels("#xini 1.1\n#scripts allow\nk: <|>\n#if true\n[s]\nscript { struct Deep { x: int } }\n"
                + "#endif\n")).startsWith("Deep");
    }

    /**
     * Names the kind of the context at a caret.
     *
     * @param marked the text with the mark of the caret
     * @return the simple name of the context
     */
    @NotNull
    private static String contextAt(@NotNull final String marked) {
        final int offset = marked.indexOf(CARET);
        final String[] kind = new String[1];
        final CompletionProvider probe = (context, at, trigger) -> {
            kind[0] = CaretContext.at(context, at).getClass().getSimpleName();
            return CompletionList.empty(at);
        };
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, marked.substring(0, offset)
                + marked.substring(offset + CARET.length()), XiniLanguageFeatures.builder(XiniParseOptions.defaults())
                .completion(probe, Set.of()).build(), new MapFileLoader())) {
            complete(fixture, offset);
        }
        return kind[0];
    }

    /**
     * Finds an item by its label.
     *
     * @param list the answer
     * @param label the label
     * @return the item
     */
    @NotNull
    static CompletionItem item(@NotNull final CompletionList list, @NotNull final String label) {
        return list.items().stream().filter(item -> item.label().equals(label)).findFirst()
                .orElseThrow(() -> new AssertionError("no item " + label));
    }

    /**
     * Completes in a document without other files.
     *
     * @param marked the text with the mark of the caret
     * @return the labels in the order of the answer
     */
    @NotNull
    static List<String> labels(@NotNull final String marked) {
        return labels(ROOT, marked, new MapFileLoader());
    }

    /**
     * Completes in a document.
     *
     * @param uri the address of the document
     * @param marked the text with the mark of the caret
     * @param disk the other files
     * @return the labels in the order of the answer
     */
    @NotNull
    static List<String> labels(@NotNull final String uri, @NotNull final String marked,
                               @NotNull final FileLoader disk) {
        return complete(uri, marked, disk).items().stream().map(CompletionItem::label).toList();
    }

    /**
     * Completes in a document without other files.
     *
     * @param marked the text with the mark of the caret
     * @return the answer
     */
    @NotNull
    static CompletionList complete(@NotNull final String marked) {
        return complete(ROOT, marked, new MapFileLoader());
    }

    /**
     * Completes in a document.
     *
     * @param uri the address of the document
     * @param marked the text with the mark of the caret
     * @param disk the other files
     * @return the answer
     */
    @NotNull
    static CompletionList complete(@NotNull final String uri, @NotNull final String marked,
                                   @NotNull final FileLoader disk) {
        final int offset = marked.indexOf(CARET);
        final String text = marked.substring(0, offset) + marked.substring(offset + CARET.length());
        try (XiniAnalysis fixture = XiniAnalysis.open(uri, text, XiniLanguageFeatures.create(), disk)) {
            return complete(fixture, offset);
        }
    }

    /**
     * Completes at an offset of the open document.
     *
     * @param fixture the open document
     * @param offset the caret
     * @return the answer
     */
    @NotNull
    static CompletionList complete(@NotNull final XiniAnalysis fixture, final int offset) {
        return fixture.analysis().completion(new FilePosition(fixture.file(), offset), CompletionTrigger.invoked(),
                Cancellation.none());
    }
}
