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
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlight;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies hover, definition, references and highlights of the names a script declares itself: fields, methods,
 * variants, locals and the functions of a section.
 *
 * <p>A place is written as a piece of the text with a {@code ^} in front of the name.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class ScriptMemberNavigationTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * Every kind of member, with a second struct that repeats the field name {@code x}.
     */
    private static final String MEMBERS = """
            #xini 1
            #scripts allow
            script {
                struct Point {
                    /// The way to the right.
                    /// In blocks.
                    x: int,
                    y: int,
                }
                struct Box { x: string, at: Point, next: Point?, marks: List<Point>, pair: (int, int) }
                enum Danger { Safe, Contested { hearts: int }, Deadly(string) }
                impl Point {
                    fn of(x: int, y: int) -> Point { Point { x, y } }
                    fn plus(self, n: int) -> int { self.x + n }
                }
                fn chain(b: Box) -> int { b.at.x + (b.next ?? b.marks[0]).x + b.marks[0].plus(1) + b.pair.0 }
                fn change(b: Box) -> Box { let mut c = b; c.at.x = 3; c.at.x += 4; c }
                fn split(p: Point) -> int { let Point { x: wide, y } = p; wide + y }
                fn rate(d: Danger) -> int { match d { Danger::Contested { hearts } => hearts, _ => 0 } }
                fn text(b: Box) -> string { "\\{b.x} \\{b.at.x}" }
            }
            make = ${ rate(Danger::Contested { hearts: Point::of(1, 2).x }) }
            """;

    @Test
    @DisplayName("a field answers with its type, its struct, its documentation and its place")
    void fieldHover() {
        final String point = "Point\n\n```xini\nx: int\n```\n\n---\n\nThe way to the right.\nIn blocks.\n\n"
                + "*a.xini, line 7*";
        for (final String place : List.of("^x: int,\n        y", "self.^x + n", "b.at.^x + (", "[0]).^x +",
                "c.at.^x = 3", "c.at.^x += 4", "{ ^x: wide", "{b.at.^x}", "2).^x }")) {
            assertThat(hover(MEMBERS, place)).as(place).isEqualTo(point);
        }
        assertThat(hover(MEMBERS, "{b.^x}")).isEqualTo(
                "Box\n\n```xini\nx: string\n```\n\n*a.xini, line 10*");
        assertThat(hover(MEMBERS, "Contested { ^hearts: Point"))
                .isEqualTo("Danger::Contested\n\n```xini\nhearts: int\n```\n\n*a.xini, line 11*");
    }

    @Test
    @DisplayName("a field, a variant, a parameter and a local show their type as the script writes it")
    void typesAsWritten() {
        final String text = """
                #xini 1.1
                #scripts allow
                script {
                    struct Shop { open: bool, sizes: List<i64>, name: string }
                    enum Door { Shut, Ajar(bool, f32), Wide { by: i32 } }
                    fn enter(shop: Shop, loud: bool) -> boolean {
                        let calm: bool = !loud;
                        let same = calm;
                        same && shop.open && shop.sizes.is_empty()
                    }
                }
                a: boolean = ${ let d = Door::Ajar(true, 1.0); let w = Door::Wide { by: 1 }; true }
                """;
        assertThat(hover(text, "shop.^open")).contains("\nopen: bool\n");
        assertThat(hover(text, "shop.^sizes")).contains("\nsizes: List<i64>\n");
        assertThat(hover(text, "Door::^Ajar")).contains("\nAjar(bool, f32)\n");
        assertThat(hover(text, "Door::^Wide")).contains("\nWide { by: i32 }\n");
        assertThat(hover(text, "!^loud")).contains("\nloud: bool\n");
        assertThat(hover(text, "let ^calm")).contains("\ncalm: bool\n");
        assertThat(hover(text, "same = ^calm")).contains("\ncalm: bool\n");
        assertThat(hover(text, "let ^same")).contains("\nsame: boolean\n");
    }

    @Test
    @DisplayName("a field leads to its declaration in the struct of its receiver")
    void fieldDefinition() {
        for (final String place : List.of("self.^x + n", "b.at.^x + (", "[0]).^x +", "c.at.^x = 3", "{ ^x: wide",
                "{b.at.^x}", "2).^x }")) {
            assertThat(definition(MEMBERS, place)).as(place).isEqualTo("7: x: int,");
        }
        assertThat(definition(MEMBERS, "{b.^x}")).startsWith("10: struct Box");
        assertThat(definition(MEMBERS, "Contested { ^hearts: Point")).startsWith("11: enum Danger");
        assertThat(definition(MEMBERS, "^x: int,\n        y")).isEmpty();
    }

    @Test
    @DisplayName("references and highlights of a field are one set from every place and never mix two structs")
    void fieldReferences() {
        final int[] point = {at(MEMBERS, "^x: int,\n        y"), at(MEMBERS, "Point { ^x, y }"),
                at(MEMBERS, "self.^x + n"), at(MEMBERS, "b.at.^x + ("), at(MEMBERS, "[0]).^x +"),
                at(MEMBERS, "c.at.^x = 3"), at(MEMBERS, "c.at.^x += 4"), at(MEMBERS, "{ ^x: wide"),
                at(MEMBERS, "{b.at.^x}"), at(MEMBERS, "2).^x }")};
        for (final String place : List.of("^x: int,\n        y", "self.^x + n", "c.at.^x += 4", "{ ^x: wide")) {
            assertThat(references(MEMBERS, place)).as(place).containsExactly(point);
            assertThat(highlights(MEMBERS, place)).as(place).containsExactly(point);
        }
        final int[] box = {at(MEMBERS, "Box { ^x: string"), at(MEMBERS, "{b.^x}")};
        assertThat(references(MEMBERS, "{b.^x}")).containsExactly(box);
        assertThat(highlights(MEMBERS, "Box { ^x: string")).containsExactly(box);
    }

    @Test
    @DisplayName("methods, associated functions and variants answer at the declaration and at the call")
    void methodsAndVariants() {
        final String plus = "Point\n\n```xini\nfn plus(self: Point, n: int) -> int\n```\n\n"
                + "*a.xini, line 14*";
        assertThat(hover(MEMBERS, "fn ^plus")).isEqualTo(plus);
        assertThat(hover(MEMBERS, ".^plus(1)")).isEqualTo(plus);
        assertThat(definition(MEMBERS, ".^plus(1)")).startsWith("14: fn plus");
        assertThat(references(MEMBERS, "fn ^plus"))
                .containsExactly(at(MEMBERS, "fn ^plus"), at(MEMBERS, ".^plus(1)"));
        assertThat(hover(MEMBERS, "Point::^of"))
                .isEqualTo("Point\n\n```xini\nfn of(x: int, y: int) -> Point\n```\n\n*a.xini, line 13*");
        assertThat(highlights(MEMBERS, "Point::^of")).containsExactly(at(MEMBERS, "fn ^of"), at(MEMBERS, "Point::^of"));
        assertThat(definition(MEMBERS, "${ rate(Danger::^Contested")).startsWith("11: enum Danger");
        assertThat(references(MEMBERS, "Safe, ^Contested")).containsExactly(at(MEMBERS, "Safe, ^Contested"),
                at(MEMBERS, "{ Danger::^Contested"), at(MEMBERS, "${ rate(Danger::^Contested"));
    }

    @Test
    @DisplayName("a shorthand name answers as the local it stands for")
    void shorthand() {
        assertThat(hover(MEMBERS, "Point { ^x, y }")).isEqualTo("```xini\nx: int\n```");
        assertThat(definition(MEMBERS, "Point { ^x, y }")).startsWith("13: fn of");
        assertThat(references(MEMBERS, "=> ^hearts"))
                .containsExactly(at(MEMBERS, "Contested { ^hearts }"), at(MEMBERS, "=> ^hearts"));
        assertThat(hover(MEMBERS, "let Point { x: ^wide")).isEqualTo("```xini\nwide: int\n```");
    }

    @Test
    @DisplayName("a field, a method and a module answer across files")
    void acrossFiles() {
        final String app = """
                #xini 1
                #include 'lib.xini'
                #scripts allow
                script { use lib.geo::Spot; fn far(s: Spot) -> int { s.deep + s.twice() } }
                a = ${ far(lib.geo::spot()) }
                """;
        final String lib = """
                #xini 1
                #module lib.geo
                #scripts allow
                script {
                    pub struct Spot { deep: int }
                    impl Spot { fn twice(self) -> int { self.deep * 2 } }
                    pub fn spot() -> Spot { Spot { deep: 4 } }
                }
                """;
        final MapFileLoader loader = new MapFileLoader();
        loader.put("file:///w/lib.xini", lib);
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, app, XiniLanguageFeatures.create(),
                LibraryDocuments.over(loader))) {
            assertThat(hover(fixture, at(app, "s.^deep")))
                    .isEqualTo("lib.geo › Spot\n\n```xini\ndeep: int\n```\n\n*lib.xini, line 5*");
            assertThat(hover(fixture, at(app, "s.^twice")))
                    .isEqualTo("lib.geo › Spot\n\n```xini\nfn twice(self: Spot) -> int\n```\n\n"
                            + "*lib.xini, line 6*");
            assertThat(hover(fixture, at(app, "far(lib.^geo")))
                    .isEqualTo("```xini\n#module lib.geo\n```\n\n*lib.xini*");
            for (final String place : List.of("s.^deep", "s.^twice", "far(lib.^geo")) {
                final List<NavigationTarget> targets = fixture.analysis()
                        .definition(new FilePosition(fixture.file(), at(app, place)), Cancellation.none());
                assertThat(targets).as(place).hasSize(1);
                assertThat(targets.getFirst().file()).as(place).isNotEqualTo(fixture.file());
            }
            assertThat(fixture.analysis().references(new FilePosition(fixture.file(), at(app, "s.^deep")), true,
                    Cancellation.none())).hasSize(4);
        }
    }

    @Test
    @DisplayName("section functions, checks and local keys answer where they are used and declared")
    void sectionItems() {
        final String text = """
                #xini 1
                #scripts allow
                [a]
                local k: int = 4
                fn twice(n: int) -> int = n * 2
                check small = self.k < 9
                v: int = ${ self.twice(1) + self.k }
                """;
        assertThat(definition(text, "self.^twice")).startsWith("5: fn twice");
        assertThat(hover(text, "self.^twice"))
                .isEqualTo("\\[a\\]\n\n```xini\nfn twice(n: int) -> int\n```\n\n*a.xini, line 5*");
        assertThat(hover(text, "fn ^twice")).isEqualTo(hover(text, "self.^twice"));
        assertThat(hover(text, "check ^small")).isEqualTo(
                "```xini\ncheck small\n```\n\n*a.xini, line 6*");
        assertThat(definition(text, "+ self.^k")).startsWith("4: local k");
    }

    @Test
    @DisplayName("the key around a script answers for its delimiters only")
    void surroundingKeyStaysSilent() {
        final String text = "#xini 1\n#scripts allow\nabc: int = ${ 1 + /* c */ 2 }\n";
        assertThat(hover(text, "1 ^+")).isEmpty();
        assertThat(hover(text, "^1 +")).isEmpty();
        assertThat(hover(text, "^/*")).isEmpty();
        assertThat(hover(text, "^${")).startsWith("```xini\nabc: int\n```\n");
    }

    @Test
    @DisplayName("a secret script answers like any other")
    void secretScript() {
        final String text = """
                #xini 1
                #scripts allow
                script {
                    struct P { x: string }
                }
                [s]
                secret fn hush(p: P) -> string { p.x }
                secret pw: string = ${ P { x: "HUSH" }.x }
                """;
        for (final String place : List.of("p.^x", "{ ^x: \"HUSH", "}.^x }")) {
            assertThat(hover(text, place)).as(place).isEqualTo(
                    "P\n\n```xini\nx: string\n```\n\n*a.xini, line 4*");
            assertThat(definition(text, place)).as(place).isEqualTo("4: struct P { x: string }");
        }
        assertThat(references(text, "P { ^x: string")).containsExactly(at(text, "P { ^x: string"), at(text, "p.^x"),
                at(text, "{ ^x: \"HUSH"), at(text, "}.^x }"));
    }

    /**
     * Finds a marked place.
     *
     * @param text the document
     * @param place a piece of the document with a {@code ^} in front of the name
     * @return the offset of the name
     */
    private static int at(@NotNull final String text, @NotNull final String place) {
        final int start = text.indexOf(place.replace("^", ""));
        assertThat(start).as(place).isNotNegative();
        return start + place.indexOf('^');
    }

    /**
     * Returns the hover text at a place of a document of its own.
     *
     * @param text the document
     * @param place the marked place
     * @return the text, empty without a hover
     */
    @NotNull
    private static String hover(@NotNull final String text, @NotNull final String place) {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            return hover(fixture, at(text, place));
        }
    }

    /**
     * Returns the hover text at an offset.
     *
     * @param fixture the opened document
     * @param offset the offset
     * @return the text, empty without a hover
     */
    @NotNull
    private static String hover(@NotNull final XiniAnalysis fixture, final int offset) {
        final Hover hover = fixture.analysis().hover(new FilePosition(fixture.file(), offset), Cancellation.none());
        return hover == null ? "" : hover.contents().value();
    }

    /**
     * Returns the line the definition of a place leads to.
     *
     * @param text the document
     * @param place the marked place
     * @return the one-based line number and the line, empty without a definition
     */
    @NotNull
    private static String definition(@NotNull final String text, @NotNull final String place) {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<NavigationTarget> targets = fixture.analysis()
                    .definition(new FilePosition(fixture.file(), at(text, place)), Cancellation.none());
            if (targets.isEmpty()) {
                return "";
            }
            assertThat(targets).as(place).hasSize(1);
            final int line = (int) text.substring(0, targets.getFirst().focusRange().start()).lines().count();
            final boolean fresh = text.charAt(targets.getFirst().focusRange().start() - 1) == '\n';
            final int number = fresh ? line + 1 : line;
            return number + ": " + text.lines().toList().get(number - 1).strip();
        }
    }

    /**
     * Returns where the references of a place start, with the declaration.
     *
     * @param text the document
     * @param place the marked place
     * @return the offsets in ascending order
     */
    private static int @NotNull [] references(@NotNull final String text, @NotNull final String place) {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            return fixture.analysis().references(new FilePosition(fixture.file(), at(text, place)), true,
                    Cancellation.none()).stream().map(FileRange::range).mapToInt(TextRange::start).sorted()
                    .toArray();
        }
    }

    /**
     * Returns where the highlights of a place start.
     *
     * @param text the document
     * @param place the marked place
     * @return the offsets in ascending order
     */
    private static int @NotNull [] highlights(@NotNull final String text, @NotNull final String place) {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            return fixture.analysis().documentHighlights(new FilePosition(fixture.file(), at(text, place)),
                    Cancellation.none()).stream().map(DocumentHighlight::range).mapToInt(TextRange::start).sorted()
                    .toArray();
        }
    }
}
