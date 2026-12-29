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

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionKind;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static de.splatgames.aether.xini.lsp.completion.XiniCompletionTest.ROOT;
import static de.splatgames.aether.xini.lsp.completion.XiniCompletionTest.complete;
import static de.splatgames.aether.xini.lsp.completion.XiniCompletionTest.documentation;
import static de.splatgames.aether.xini.lsp.completion.XiniCompletionTest.item;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Checks what completion offers inside scripts and what the items write.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class ScriptCompletionTest {

    /**
     * Declarations that most samples use.
     */
    private static final String ITEMS = """
            struct Point { y: int, x: int }
            enum Color { Red, Green, Rgb(int, int, int), Named { name: string } }
            impl Point { fn zero() -> Point { Point { x: 0, y: 0 } } fn len(self) -> int { self.x } }
            fn half(n: int) -> int { n / 2 }
            fn title() -> string { "a" }
            const LIMIT: int = 5;
            """;

    /**
     * File with a unit type and a function around the mark.
     */
    private static final String UNIT = """
            #xini 1.1
            #scripts allow
            unit Ticks: long { t = 1, sec = 20t }
            script { fn f() { <|> } }
            """;

    /**
     * Included module of the samples.
     */
    private static final MapFileLoader WORLD = new MapFileLoader().put("file:///w/world.xini", """
            #xini 1.1
            #module world
            #scripts allow
            seed = 7
            script {
                pub fn grow(n: int) -> int { n }
                pub const TOP: int = 9;
                pub enum Mood { Calm, Wild }
                fn hidden() -> int { 1 }
            }
            """);

    /**
     * Included modules with a dotted name and with a public name that a prelude import can be renamed to.
     */
    private static final MapFileLoader OTHERS = new MapFileLoader()
            .put("file:///w/base.xini", """
                    #xini 1.1
                    #module app.base
                    #scripts allow
                    script {
                        pub struct Beats { n: int }
                        pub fn beat() -> int { 1 }
                    }
                    """)
            .put("file:///w/cap.xini", """
                    #xini 1.1
                    #module cap
                    #scripts allow
                    script {
                        pub fn biggest(a: int, b: int) -> int { a }
                    }
                    """);

    @Test
    @DisplayName("locals come first, the newest at the top, then items, built-in functions and keywords")
    void freePlace() {
        final List<String> labels = body(
                "fn f(first: string) { let second = \"b\"; { let third = \"c\"; let r = <|>; } }");
        assertThat(labels).startsWith("third", "second", "first");
        assertThat(labels).containsSubsequence("first", "half", "clamp", "match");
        assertThat(labels).doesNotContain("r", "return", "let");
    }

    @Test
    @DisplayName("a statement can start with a keyword that a value cannot")
    void statement() {
        assertThat(body("fn f() { let a = 1; <|> }")).startsWith("a").contains("let", "for", "while", "return")
                .doesNotContain("break", "continue");
        assertThat(body("fn f() { while true { <|> } }")).contains("break", "continue");
    }

    @Test
    @DisplayName("directly in a block only the start of an item stands")
    void itemStart() {
        assertThat(body("<|>")).containsExactly("fn", "fn name() -> type { }", "const", "struct",
                "struct name { }", "enum", "enum name { }", "impl", "impl type { }", "type", "use", "extern");
        assertThat(XiniCompletionTest.labels("#xini 1.1\n#module a\n#scripts allow\nscript {\n<|>\n}\n"))
                .contains("pub");
    }

    @Test
    @DisplayName("behind a dot stand the fields in their order, then the methods")
    void members() {
        assertThat(body("fn f(p: Point) -> int { p.<|> }")).startsWith("y", "x", "len")
                .doesNotContain("zero", "half", "let");
        assertThat(body("fn f(p: Point) { let a = p.<|>\nlet after = 3; }")).startsWith("y", "x", "len");
        assertThat(body("fn f(p: Point) { let a = p.le<|>; }")).contains("len");
        assertThat(body("fn f() { let a = Point::zero().<|>; }")).startsWith("y", "x", "len");
        assertThat(body("fn f() { let a = [1, 2].<|>; }")).contains("len", "first").doesNotContain("join", "half");
        assertThat(body("fn f(s: string) { let a = s.<|>; }")).contains("trim", "len").doesNotContain("first");
    }

    @Test
    @DisplayName("a receiver without a known type offers nothing")
    void unknownReceiver() {
        assertThat(body("fn f() { let a = missing.<|>; }")).isEmpty();
    }

    @Test
    @DisplayName("a section offers its keys, then its sections")
    void sectionKeys() {
        final String text = "#xini 1.1\n#scripts allow\nport: int = 1\n\"max conn\" = 2\nsum = ${ <|> }\n[db]\n"
                + "url = 'x'\n[db.pool]\nsize = 1\n";
        assertThat(XiniCompletionTest.labels(text.replace("<|>", "self.<|>"))).startsWith("max conn", "port", "db")
                .doesNotContain("sum");
        assertThat(XiniCompletionTest.labels(text.replace("<|>", "root.db.<|>"))).startsWith("url", "pool");
        assertThat(applied(text.replace("<|>", "self.<|>"), "max conn")).contains("${ self.\"max conn\" }");
    }

    @Test
    @DisplayName("a name in front of :: offers only what has a path, without a second ::")
    void qualifiers() {
        assertThat(body("fn f() { let v = <|>::A; }")).containsExactly("Color", "Point");
        assertThat(applied(block("fn f() { let v = Co<|>::Red; }"), "Color")).contains("let v = Color::Red;");
        assertThat(applied("#xini 1.1\n#include 'world.xini'\n#scripts allow\n"
                + "script { fn f() { let v = wo<|>::TOP; } }\n", "world")).contains("let v = world::TOP;");
    }

    @Test
    @DisplayName("what follows a name decides which names are offered")
    void followed() {
        assertThat(body("fn f() { let v = <|> { x: 1, y: 2 }; }")).containsExactly("Point");
        assertThat(body("fn f() { let v = Color::<|>(1, 2, 3); }")).containsExactly("Rgb");
        assertThat(body("fn f() { let v = Color::<|> { name: \"a\" }; }")).containsExactly("Named");
        assertThat(body("fn f(c: Color) { match c { <|>::Red => 1 } }")).containsExactly("Color");
        assertThat(body("fn f() { let v = <|>.base::A; }")).isEmpty();
        assertThat(body("fn f() { let v = app.<|>::A; }")).isEmpty();
    }

    @Test
    @DisplayName("a name in front of parentheses offers no type, which cannot be called")
    void calledTypes() {
        assertThat(body("enum Mode { On } fn f() { let v = <|>(1); }")).contains("half")
                .doesNotContain("Mode", "Color", "Point");
        assertThat(XiniCompletionTest.labels(UNIT.replace("<|>", "let v = <|>(1);")))
                .doesNotContain("Ticks");
    }

    @Test
    @DisplayName("a function shows the signature that signature help shows")
    void signatures() {
        assertThat(detail("fn f() { let v = <|>; }", "half")).isEqualTo("fn half(n: int) -> int");
        assertThat(detail("fn f() { let v = <|>; }", "clamp"))
                .isEqualTo("fn clamp<T: ord>(x: T, lo: T, hi: T) -> T");
        assertThat(detail("fn f(p: Point) { let v = p.<|>; }", "len")).isEqualTo("fn len(self) -> int");
        assertThat(detail("fn f(l: List<int>) { let v = l.<|>; }", "contains"))
                .isEqualTo("fn contains(self, x: int) -> bool");
        assertThat(detail("fn f() { let v = Point::<|>; }", "zero")).isEqualTo("fn zero() -> Point");
    }

    @Test
    @DisplayName("a pattern in braces offers the fields that it does not name yet")
    void patternFields() {
        assertThat(body("fn f(p: Point) { let Point { x, <|> } = p; }")).containsExactly("y");
        assertThat(body("fn f(c: Color) { match c { Color::Named { <|> } => 1 } }")).containsExactly("name");
        assertThat(body("fn f() { let c = Color::Named { <|> }; }")).containsExactly("name");
        assertThat(applied(block("fn f(p: Point) { let Point { <|> } = p; }"), "x")).contains("Point { x }");
    }

    @Test
    @DisplayName("a method with type arguments behind it offers only those that take some")
    void typeArguments() {
        assertThat(body("fn f(s: string) { let v = s.<|><int>(); }")).containsExactly("parse");
    }

    @Test
    @DisplayName("an integer offers the units of the file behind its methods")
    void postfixUnits() {
        assertThat(XiniCompletionTest.labels(UNIT.replace("<|>", "let n = 1; let v = n.<|>;"))).startsWith("abs")
                .endsWith("t", "sec");
        assertThat(XiniCompletionTest.labels(UNIT.replace("<|>", "let d = 1.5; let v = d.<|>;"))).isNotEmpty()
                .doesNotContain("t", "sec");
        assertThat(XiniCompletionTest.labels(UNIT.replace("<|>", "let v = 5.s<|>;"))).containsExactly("t", "sec");
        assertThat(XiniCompletionTest.labels(UNIT.replace("<|>", "let v = 5.<|>;"))).isEmpty();
    }

    @Test
    @DisplayName("a member in front of arguments offers only what can be called")
    void calledMembers() {
        assertThat(body("fn f(p: Point) { let v = p.<|>(); }")).contains("len").doesNotContain("x", "y");
        assertThat(XiniCompletionTest.labels("#xini 1.1\n#scripts allow\nport: int = 1\nfn add(n: int) = n;\n"
                + "a = ${ root.<|>(1) }\n")).contains("add").doesNotContain("port");
    }

    @Test
    @DisplayName("a function that writes offers the keys of its section, and only those where it assigns")
    void writtenKeys() {
        final String head = "#xini 1.1\n#scripts allow\nport: int = 1\nsum = ${ 1 }\n"
                + "fn add(n: int) = n;\n[s]\nx: int = 2\n";
        assertThat(XiniCompletionTest.labels(head + "mut fn w() { self.<|> = 3; }\n")).containsExactly("x");
        assertThat(XiniCompletionTest.labels(head + "mut fn w() { root.<|> = 3; }\n")).containsExactly("port");
        assertThat(XiniCompletionTest.labels(head + "fn w() { self.<|> = 3; }\n")).isEmpty();
    }

    @Test
    @DisplayName("a script block reads keys through root only, a computed value names its section too")
    void anchors() {
        assertThat(body("fn f() { let a = <|>; }")).contains("root").doesNotContain("self", "super");
        assertThat(XiniCompletionTest.labels("#xini 1.1\n#scripts allow\na = ${ <|> }\n")).contains("root", "self")
                .doesNotContain("super");
        assertThat(XiniCompletionTest.labels("#xini 1.1\n#scripts allow\n[s]\na = ${ <|> }\n"))
                .contains("root", "self", "super");
    }

    @Test
    @DisplayName("a number offers the units of the type that the place expects")
    void units() {
        assertThat(XiniCompletionTest.labels(UNIT.replace("<|>", "let a: Ticks = 40<|>;"))).containsExactly("t", "sec");
        assertThat(XiniCompletionTest.labels(UNIT.replace("<|>", "let a: Ticks = 40s<|>;"))).contains("sec");
        assertThat(applied(UNIT.replace("<|>", "let a: Ticks = 40s<|>;"), "sec")).contains("= 40sec;");
        assertThat(XiniCompletionTest.labels(UNIT.replace("<|>", "let a = 40<|>;"))).isEmpty();
        assertThat(XiniCompletionTest.labels(UNIT.replace("<|>", "let a = Ticks::<|>;")))
                .containsExactly("t", "sec", "ZERO", "MIN", "MAX");
    }

    @Test
    @DisplayName("behind two colons stand the names of the type")
    void paths() {
        assertThat(body("fn f() { let a = Color::<|>; }")).containsExactly("Red", "Green", "Rgb", "Named");
        assertThat(body("fn f() { let a = Point::<|>; }")).containsExactly("zero");
        assertThat(body("fn f() { let a = int::<|>; }")).contains("MAX", "MIN").doesNotContain("half");
        assertThat(applied(block("fn f() { let a = Color::<|>; }"), "Rgb")).contains("= Color::Rgb();");
    }

    @Test
    @DisplayName("a type place offers types only")
    void types() {
        assertThat(body("fn f() { let a: <|> = 1; }")).contains("int", "Point", "Color")
                .doesNotContain("half", "LIMIT", "let");
        assertThat(body("fn f(a: <|>) { }")).contains("int", "Point");
        assertThat(body("fn f() -> <|> { 1 }")).contains("int", "Point");
    }

    @Test
    @DisplayName("a match arm offers the variants that are not written yet first")
    void patterns() {
        assertThat(body("fn f(c: Color) -> int { match c { Color::Red => 1, <|> } }"))
                .startsWith("Color::Green", "Color::Rgb", "Color::Named", "Color::Red").contains("_");
    }

    @Test
    @DisplayName("new names, comments and text offer nothing")
    void nothing() {
        assertThat(body("fn f() { let na<|> = 1; }")).isEmpty();
        assertThat(body("fn na<|>() { }")).isEmpty();
        assertThat(body("fn f(na<|>: int) { }")).isEmpty();
        assertThat(body("fn f() { // no<|>\n }")).isEmpty();
        assertThat(body("fn f() { let a = \"no<|>\"; }")).isEmpty();
        assertThat(body("fn f(n: int) { let a = \"v \\{n<|>}\"; }")).startsWith("n");
    }

    @Test
    @DisplayName("an assignment offers only what can be assigned")
    void assignment() {
        assertThat(body("fn f() { let fixed = 1; let mut open = 1; op<|> = 2; }")).containsExactly("open");
        assertThat(body("fn f() { let mut p = Point { x: 1, y: 2 }; p.<|> = 2; }")).containsExactly("y", "x");
    }

    @Test
    @DisplayName("what fits the expected type stands before its neighbours")
    void expected() {
        assertThat(body("fn f(a: string, b: int, c: string) { let r: int = <|>; }")).startsWith("b", "c", "a")
                .containsSubsequence("half", "title");
        assertThat(body("fn f(p: Point) { let r: string = p.<|>; }")).startsWith("y", "x");
        assertThat(body("fn f() { let r: Color = <|>; }")).startsWith("Color::Red", "Color::Green");
    }

    @Test
    @DisplayName("a function writes its parentheses, with the caret inside when it takes arguments")
    void calls() {
        final CompletionList list = complete(block("fn f() { let r = <|>; }"));
        assertThat(item(list, "half").insertText()).isEqualTo("half()");
        assertThat(item(list, "half").caret()).isEqualTo(5);
        assertThat(item(list, "half").detail()).contains("int");
        assertThat(item(list, "title").insertText()).isEqualTo("title()");
        assertThat(applied(block("fn f() { let r = ha<|>(4); }"), "half")).contains("let r = half(4);");
    }

    @Test
    @DisplayName("a module offers its public names, and a name that is not imported brings its import")
    void modules() {
        final String head = "#xini 1.1\n#include 'world.xini'\n#scripts allow\n";
        final CompletionList list = complete(ROOT, head + "script {\n    fn f() { let a = world::<|>; }\n}\n", WORLD);
        assertThat(list.items()).extracting(CompletionItem::label).startsWith("grow", "Mood", "TOP", "seed")
                .doesNotContain("hidden");
        assertThat(applied(head + "script {\n    fn f() { let a = gr<|>; }\n}\n", "grow"))
                .isEqualTo(head + "script {\n    use world::grow;\n    fn f() { let a = grow(); }\n}\n");
        assertThat(applied(head + "script {\n    use world::TOP;\n    fn f() { let a = gr<|>; }\n}\n", "grow"))
                .isEqualTo(head + "script {\n    use world::TOP;\n    use world::grow;\n"
                        + "    fn f() { let a = grow(); }\n}\n");
        assertThat(applied(head + "a = ${ gr<|> }\n", "grow"))
                .isEqualTo(head + "\nscript {\n    use world::grow;\n}\na = ${ grow() }\n");
        final List<String> free = complete(ROOT, head + "script { fn f() { let a = <|>; } }\n", WORLD).items().stream()
                .map(CompletionItem::label).toList();
        assertThat(free.subList(free.size() - 3, free.size())).containsExactly("grow", "Mood", "TOP");
    }

    @Test
    @DisplayName("an import is written on its own line whatever ends the lines of the document")
    void importsKeepTheLineEnds() {
        final String head = "#xini 1.1\n#include 'world.xini'\n#scripts allow\n";
        final Map<String, String> expected = new LinkedHashMap<>();
        expected.put(head + "script {\n    fn f() { let a = gr<|>; }\n}\n",
                head + "script {\n    use world::grow;\n    fn f() { let a = grow(); }\n}\n");
        expected.put(head + "script {\n    use world::TOP;\n    fn f() { let a = gr<|>; }\n}\n",
                head + "script {\n    use world::TOP;\n    use world::grow;\n"
                        + "    fn f() { let a = grow(); }\n}\n");
        expected.put(head + "a = ${ gr<|> }\n",
                head + "\nscript {\n    use world::grow;\n}\na = ${ grow() }\n");

        for (final String end : List.of("\r\n", "\r")) {
            expected.forEach((marked, written) -> assertThat(applied(marked.replace("\n", end), "grow"))
                    .isEqualTo(written.replace("\n", end)));
        }
    }

    @Test
    @DisplayName("a use offers the modules and their public names")
    void uses() {
        final String head = "#xini 1.1\n#include 'world.xini'\n#scripts allow\n";
        assertThat(XiniCompletionTest.labels(ROOT, head + "script {\n use <|>;\n}\n", WORLD)).contains("world");
        assertThat(XiniCompletionTest.labels(ROOT, head + "script {\n use world::<|>;\n}\n", WORLD))
                .containsExactly("grow", "Mood", "TOP");
    }

    @Test
    @DisplayName("a struct literal offers the fields that it does not set yet")
    void fields() {
        assertThat(body("fn f() { let p = Point { x: 1, <|> }; }")).containsExactly("y");
    }

    @Test
    @DisplayName("a file for version 1.0 is not offered what version 1.1 added")
    void versions() {
        final String text = "#scripts allow\nscript { fn f(n: int) { let a = n.<|>; } }\n";
        assertThat(XiniCompletionTest.labels("#xini 1.1\n" + text)).contains("to_string", "type_name", "abs");
        assertThat(XiniCompletionTest.labels("#xini 1.0\n" + text)).contains("abs")
                .doesNotContain("type_name");
    }

    @Test
    @DisplayName("a second question gets the same list")
    void repeated() {
        final String text = block("fn f(p: Point) { let a = <|>; }");
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text.replace("<|>", ""), XiniLanguageFeatures.create(),
                new MapFileLoader())) {
            final CompletionList first = complete(fixture, text.indexOf("<|>"));
            assertThat(first.items()).isNotEmpty();
            assertThat(complete(fixture, text.indexOf("<|>"))).isEqualTo(first);
        }
    }

    @Test
    @DisplayName("a cancelled request ends without a list")
    void cancelled() {
        final String text = block("fn f(p: Point) { let a = <|>; }");
        final CancellationSource source = CancellationSource.create();
        source.cancel();
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text.replace("<|>", ""), XiniLanguageFeatures.create(),
                new MapFileLoader())) {
            final FilePosition caret = new FilePosition(fixture.file(), text.indexOf("<|>"));
            assertThatExceptionOfType(CancelledException.class).isThrownBy(() -> fixture.analysis()
                    .completion(caret, CompletionTrigger.invoked(), source.token()));
        }
    }

    @Test
    @DisplayName("a key, a field and a variant show their type as the file writes it")
    void typesAsWritten() {
        final String text = "#xini 1.1\n#scripts allow\nopen: bool = true\nscript {\nstruct Shop { size: i32 }\n"
                + "enum Door { Ajar(bool), Shut }\n%s\n}\nb = ${ %s }\n";
        assertThat(item(complete(text.formatted("", "self.<|>")), "open").detail()).isEqualTo("bool");
        assertThat(item(complete(text.formatted("fn f(s: Shop) { let v = s.<|>; }", "1")), "size").detail())
                .isEqualTo("i32");
        assertThat(item(complete(text.formatted("fn f() { let v = Door::<|>; }", "1")), "Ajar").detail())
                .isEqualTo("Ajar(bool)");
    }

    @Test
    @DisplayName("a local hides an item, and an item hides a function of the language")
    void hidden() {
        final CompletionList list = complete(block("fn clamp() -> int { 1 } fn f(half: string) { let a = <|>; }"));
        assertThat(item(list, "half").detail()).isEqualTo("string");
        assertThat(list.items()).extracting(CompletionItem::label).containsOnlyOnce("half", "clamp")
                .contains("xini.prelude::clamp");
    }

    @Test
    @DisplayName("the documentation of an item is the text of its hover")
    void resolved() {
        final String text = block("/// Halves it.\nfn quarter(n: int) -> int { n / 4 }\n"
                + "fn f(p: Point) { let a = <|>; }");
        final int offset = text.indexOf("<|>");
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text.replace("<|>", ""), XiniLanguageFeatures.create(),
                new MapFileLoader())) {
            final CompletionList list = complete(fixture, offset);
            assertThat(documentation(fixture, item(list, "quarter").data())).contains("Halves it.");
            assertThat(documentation(fixture, item(list, "clamp").data())).contains("clamp");
            assertThat(documentation(fixture, item(list, "Some").data())).contains("Some");
        }
    }

    @Test
    @DisplayName("every offered item leaves a file without an error about its name")
    void appliedItemsCheck() {
        final List<String> samples = List.of(
                "fn f(p: Point) -> int { let v = <|>; 1 }", "fn f(p: Point) -> int { <|>\n 1 }",
                "fn f(p: Point) { let v = p.<|>; }", "fn f(s: string) { let v = s.<|>; }",
                "fn f(l: List<int>) { let v = l.<|>; }", "fn f(m: Map<string, int>) { let v = m.<|>; }",
                "fn f(o: int?) { let v = o.<|>; }", "fn f(t: (int, bool)) { let v = t.<|>; }",
                "fn f() { let v = Color::<|>; }", "fn f() { let v = Point::<|>; }", "fn f() { let v = int::<|>; }",
                "fn f(c: Color) -> int { match c { <|> => 1, _ => 2 } }",
                "fn f() { let mut p = Point { x: 1, y: 2 }; p.<|> = 2; }", "const C: int = <|>;",
                "fn f() { let v = root.<|>; }", "fn f() { let v: <|> = 1; }");
        for (final String sample : samples) {
            final String marked = block(sample).replace("script {", "port: int = 1\nfn add(n: int) = n;\nscript {");
            final CompletionList list = complete(marked);
            for (final CompletionItem item : list.items()) {
                if (item.kind() == CompletionKind.KEYWORD || item.kind() == CompletionKind.MODULE) {
                    continue;
                }
                assertThat(ScriptItemsSweepTest.errorsAfter(ROOT, marked.replace("<|>", ""), list, item, WORLD,
                        false))
                        .as(sample + " with " + item.label()).isEmpty();
            }
        }
    }

    @Test
    @DisplayName("a function in a section reads keys through self and super too")
    void anchorsInFunctions() {
        final String head = "#xini 1.1\n#scripts allow\n[s]\nx: int = 1\n";
        for (final String body : List.of("fn k() -> int = <|>\n", "fn k() -> int { <|> }\n",
                "mut fn k() { <|>.x = 2; }\n", "check positive = <|>\n")) {
            assertThat(XiniCompletionTest.labels(head + body)).as(body).contains("root", "self", "super");
        }
        assertThat(XiniCompletionTest.labels(head + "fn k() -> int = self.<|>\n")).contains("x");
        assertThat(XiniCompletionTest.labels("#xini 1.1\n#scripts allow\nfn k() -> int = <|>\n"))
                .contains("root", "self").doesNotContain("super");
    }

    @Test
    @DisplayName("an assignment into a value that cannot change offers no field")
    void assignmentIntoFixed() {
        assertThat(body("fn f() { let p = Point { x: 1, y: 2 }; p.<|> = 2; }")).isEmpty();
        assertThat(body("fn f(p: Point) { p.<|> = 2; }")).isEmpty();
        assertThat(body("fn f() { let l = [Point { x: 1, y: 2 }]; l[0].<|> = 2; }")).isEmpty();
        assertThat(body("fn f() { let t = (1, 2); t.<|> = 3; }")).isEmpty();
        assertThat(body("fn f() { let mut l = [Point { x: 1, y: 2 }]; l[0].<|> = 2; }")).containsExactly("y", "x");
    }

    @Test
    @DisplayName("a renamed function of the language is offered, and no import takes its name")
    void renamedBuiltin() {
        final String head = "#xini 1.1\n#include 'cap.xini'\n#scripts allow\nscript {\n"
                + "    use xini.prelude::max as biggest;\n";
        final String marked = head + "    fn f() { let a = bigg<|>; }\n}\n";
        final CompletionList list = complete(ROOT, marked, OTHERS);
        assertThat(list.items()).extracting(CompletionItem::label).containsOnlyOnce("biggest");
        assertThat(apply(marked, list, item(list, "biggest")))
                .isEqualTo(head + "    fn f() { let a = biggest(); }\n}\n");
    }

    @Test
    @DisplayName("a function goes by its name where a generic function takes one")
    void functionArguments() {
        assertThat(applied(block("fn f(l: List<int>) { let v = l.map(ha<|>); }"), "half")).contains("l.map(half)");
        final String folded = block("fn add(a: int, b: int) -> int { a } fn f(l: List<int>) { l.fold(0, ad<|>); }");
        assertThat(applied(folded, "add")).contains("l.fold(0, add)");
    }

    @Test
    @DisplayName("a pattern is offered wherever one stands")
    void patternPlaces() {
        assertThat(body("fn f(o: int?) { if let <|> = o { } }")).contains("Some", "None");
        assertThat(body("fn f(o: int?) { if let S<|> = o { } }")).contains("Some");
        assertThat(body("fn f(o: int?) { while let <|> = o { } }")).contains("Some", "None");
        assertThat(body("fn f(o: int?) -> int { match o { S<|>(v) => 1, _ => 2 } }")).contains("Some");
        assertThat(body("fn f(c: Color) -> int { match c { <|>(a, b, d) => 1, _ => 2 } }")).contains("Color::Rgb");
        assertThat(body("fn f(c: Color?) -> int { match c { Some(Color::<|>) => 1, _ => 2 } }"))
                .contains("Red", "Green");
        assertThat(body("fn f(c: Color?) -> int { match c { Some(Color::<|>(v)) => 1, _ => 2 } }")).contains("Rgb");
    }

    @Test
    @DisplayName("host is offered in front of a declared function of the host")
    void hostQualifier() {
        assertThat(body("extern fn twice(n: int) -> int; fn f() { let a = <|>::twice(1); }")).contains("host");
        assertThat(applied(block("extern fn twice(n: int) -> int; fn f() { let a = ho<|>::twice(1); }"), "host"))
                .contains("= host::twice(1);");
    }

    @Test
    @DisplayName("a qualifier in front of a name offers only what has that name, when something has it")
    void qualifierOfName() {
        final String head = "#xini 1.1\n#include 'world.xini'\n#scripts allow\n";
        assertThat(complete(ROOT, head + "script { fn f() { let v = Mo<|>::Calm; } }\n", WORLD).items())
                .extracting(CompletionItem::label).containsExactly("Mood");
        assertThat(body("fn f() { let v = <|>::Red; }")).containsExactly("Color");
    }

    @Test
    @DisplayName("an import stands outside a conditional block that the caret is not in")
    void importOutsideCondition() {
        final String head = "#xini 1.1\n#include 'world.xini'\n#scripts allow\n";
        final String conditional = head + "#if !NOPE\nscript {\n    use world::TOP;\n}\n#endif\nscript {\n";
        assertThat(applied(conditional + "    fn f() { let a = gr<|>; }\n}\n", "grow"))
                .isEqualTo(conditional + "    use world::grow;\n    fn f() { let a = grow(); }\n}\n");
    }

    @Test
    @DisplayName("the segments of a dotted module are offered in a path")
    void modulePaths() {
        final String head = "#xini 1.1\n#include 'base.xini'\n#scripts allow\n";
        for (final String body : List.of("fn f(b: <P>Beats) { }", "fn f() { let v = <P>beat(); }")) {
            final String first = head + "script { " + body.replace("<P>", "a<|>.base::") + " }\n";
            assertThat(XiniCompletionTest.labels(ROOT, first, OTHERS)).as(first).contains("app");
            final String second = head + "script { " + body.replace("<P>", "app.<|>::") + " }\n";
            assertThat(XiniCompletionTest.labels(ROOT, second, OTHERS)).as(second).containsExactly("base");
        }
    }

    @Test
    @DisplayName("what fits a comparison, a condition or a result stands first")
    void fittingFirst() {
        assertThat(body("fn f(s: string, c: Color, n: int) { let a = c == <|>; }"))
                .startsWith("c", "Color::Red", "Color::Green", "Color::Rgb", "Color::Named");
        assertThat(body("fn f(ok: bool, s: string, n: int) { if <|> { } }"))
                .startsWith("ok", "true", "false", "n", "s");
        assertThat(body("fn f(s: string, c: Color, n: int) -> Color { return <|>; }"))
                .startsWith("c", "Color::Red", "Color::Green", "Color::Rgb", "Color::Named");
    }

    @Test
    @DisplayName("else stands first behind an if block")
    void elseFirst() {
        assertThat(body("fn f(n: int) { if n > 0 { } <|> }")).startsWith("else", "n");
    }

    @Test
    @DisplayName("the checked and bit methods of a number stand behind the others")
    void rareMethodsLast() {
        final List<String> methods = body("fn f(n: int) { let v = n.<|>; }");
        final List<Boolean> rare = methods.stream().map(ScriptCompletionTest::rare).toList();
        assertThat(rare).contains(true, false).isSorted();
    }

    /**
     * Tells whether a method of a number is one that is seldom written.
     *
     * @param method the name of the method
     * @return {@code true} for a checked or a bit method
     */
    private static boolean rare(@NotNull final String method) {
        return method.startsWith("checked_") || method.startsWith("count_") || method.endsWith("_zeros")
                || method.startsWith("rotate_") || method.equals("swap_bytes");
    }

    /**
     * Reads the text beside an item.
     *
     * @param marked the script with the caret
     * @param label the label of the item
     * @return the detail of the item
     */
    @NotNull
    private static String detail(@NotNull final String marked, @NotNull final String label) {
        return complete(block(marked)).items().stream().filter(item -> item.label().equals(label))
                .map(item -> String.valueOf(item.detail())).findFirst().orElseThrow();
    }

    /**
     * Applies the item with a label to the sample and the included module.
     *
     * @param marked the text with a mark at the caret
     * @param label the label
     * @return the text afterwards
     */
    @NotNull
    private static String applied(@NotNull final String marked, @NotNull final String label) {
        final CompletionList list = complete(ROOT, marked, WORLD);
        return apply(marked, list, item(list, label));
    }

    /**
     * Applies an item as an editor does.
     *
     * @param marked the text with a mark at the caret
     * @param list the list of the item
     * @param item the item
     * @return the text afterwards
     */
    @NotNull
    static String apply(@NotNull final String marked, @NotNull final CompletionList list,
                                @NotNull final CompletionItem item) {
        final List<TextReplacement> edits = new ArrayList<>(item.additionalEdits());
        final int main = list.range().start();
        assertThat(edits).allMatch(edit -> edit.range().end() <= main);
        edits.add(new TextReplacement(list.range(),
                Objects.requireNonNullElse(item.insertText(), item.label())));
        edits.sort(Comparator.comparingInt((TextReplacement edit) -> edit.range().start()).reversed());
        final StringBuilder text = new StringBuilder(marked.replace("<|>", ""));
        for (final TextReplacement edit : edits) {
            text.replace(edit.range().start(), edit.range().end(), edit.newText());
        }
        return text.toString();
    }

    /**
     * Lists the labels for a caret in a script block behind the shared declarations.
     *
     * @param script the script with a mark at the caret
     * @return the labels
     */
    @NotNull
    private static @Unmodifiable List<String> body(@NotNull final String script) {
        return XiniCompletionTest.labels(block(script));
    }

    /**
     * Wraps a script into a file with the shared declarations.
     *
     * @param script the script
     * @return the text of the file
     */
    @NotNull
    private static String block(@NotNull final String script) {
        return "#xini 1.1\n#scripts allow\nscript {\n" + ITEMS + script + "\n}\n";
    }
}
