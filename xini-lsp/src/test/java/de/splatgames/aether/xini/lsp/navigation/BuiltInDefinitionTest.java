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
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.source.ResourceId;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the name of a built-in leads to its declaration in the library, and that a name a file declares itself
 * never does.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class BuiltInDefinitionTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * What every script fixture starts with.
     */
    private static final String HEAD = "#xini 1\n#scripts allow\n";

    /**
     * Address of the declarations of the integer types.
     */
    private static final String INTEGER = "xini:prelude/numeric/integer";

    @ParameterizedTest(name = "{0}")
    @DisplayName("a built-in name leads to its declaration")
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
            "a = ${ ^max(1, 2) } ~ xini:prelude/core/comparison ~ pub fn max<T: ord>(a: T, b: T) -> T; ~ max",
            "a = ${ [1, 2].^find(|x| x > 1) } ~ xini:prelude/collections/list"
                    + " ~ fn find(self, p: fn(T) -> bool) -> T?; ~ find",
            "a = ${ [1, 2].^len() } ~ xini:prelude/collections/list ~ fn len(self) -> int; ~ len",
            "a = ${ \"ab\".^len() } ~ xini:prelude/text/string ~ fn len(self) -> int; ~ len",
            "script { fn f() -> List<int> { let mut l: List<int> = []; l.^push(1); l } }"
                    + " ~ xini:prelude/collections/list ~ fn push(mut self, x: T); ~ push",
            "a = ${ int::^MAX } ~ xini:prelude/numeric/integer ~ const MAX: Self; ~ MAX",
            "a = ${ i32::^MAX } ~ xini:prelude/numeric/integer ~ const MAX: Self; ~ MAX",
            "a = ${ int::^BITS } ~ xini:prelude/numeric/integer ~ const BITS: u32; ~ BITS",
            "a = ${ duration::^ZERO } ~ xini:prelude/quantity/duration ~ const ZERO: Self; ~ ZERO",
            "a: int? = ${ ^Some(1) } ~ xini:prelude/outcome/option ~ pub enum Option<T> { Some(T), None } ~ Some",
            "a: int? = ${ ^None } ~ xini:prelude/outcome/option ~ pub enum Option<T> { Some(T), None } ~ None",
            "a = ${ match [1].first() { ^Some(x) => x, None => 0 } } ~ xini:prelude/outcome/option"
                    + " ~ pub enum Option<T> { Some(T), None } ~ Some",
            "a = ${ match [1].first() { Some(x) => x, ^None => 0 } } ~ xini:prelude/outcome/option"
                    + " ~ pub enum Option<T> { Some(T), None } ~ None",
            "script { fn f() -> Result<int, string> { ^Ok(1) } } ~ xini:prelude/outcome/result"
                    + " ~ pub enum Result<T, E> { Ok(T), Err(E) } ~ Ok",
            "script { fn f() -> Result<int, string> { ^Err(\"e\") } } ~ xini:prelude/outcome/result"
                    + " ~ pub enum Result<T, E> { Ok(T), Err(E) } ~ Err",
            "script { fn f(r: Result<int, int>) -> int { match r { Ok(v) => v, ^Err(e) => e } } }"
                    + " ~ xini:prelude/outcome/result ~ pub enum Result<T, E> { Ok(T), Err(E) } ~ Err",
            "script { fn f(v: ^int) -> int = v; } ~ xini:prelude/numeric/integer ~ pub type int; ~ int",
            "a = ${ ^int::MAX } ~ xini:prelude/numeric/integer ~ pub type int; ~ int",
            "script { fn f(v: ^List<int>) -> int = v.len(); } ~ xini:prelude/collections/list"
                    + " ~ pub type List<T>; ~ List",
            "a: ^i32 = 1 ~ xini:prelude/numeric/integer ~ pub type i32 = int; ~ i32",
            "a: List<^u16> = [1] ~ xini:prelude/numeric/integer ~ pub type u16; ~ u16"})
    void leadsToTheDeclaration(@NotNull final String line, @NotNull final String source, @NotNull final String head,
                              @NotNull final String name) {
        final String text = HEAD + line.replace("^", "") + "\n";
        final int caret = (HEAD + line).indexOf('^');
        try (XiniAnalysis fixture = withLibrary(text)) {
            assertTarget(fixture, definition(fixture, caret), source, head, name);
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the full path and an import lead into the library beside own names")
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
            "a = ${ xini.prelude::^max(1, 2) } ~ xini:prelude/core/comparison"
                    + " ~ pub fn max<T: ord>(a: T, b: T) -> T; ~ max",
            "a = ${ xini.prelude::u16::^MAX } ~ xini:prelude/numeric/integer ~ const MAX: Self; ~ MAX",
            "a = ${ xini.prelude::^u16::MAX } ~ xini:prelude/numeric/integer ~ pub type u16; ~ u16",
            "a: int? = ${ xini.prelude::^Some(1) } ~ xini:prelude/outcome/option"
                    + " ~ pub enum Option<T> { Some(T), None } ~ Some",
            "a = ${ match [1].first() { Some(x) => x, xini.prelude::^None => 0 } } ~ xini:prelude/outcome/option"
                    + " ~ pub enum Option<T> { Some(T), None } ~ None",
            "script { use xini.prelude::^max as larger; } ~ xini:prelude/core/comparison"
                    + " ~ pub fn max<T: ord>(a: T, b: T) -> T; ~ max",
            "script { use xini.prelude::max as ^larger; } ~ xini:prelude/core/comparison"
                    + " ~ pub fn max<T: ord>(a: T, b: T) -> T; ~ max",
            "script { use xini.prelude::max as larger; fn f() -> int = ^larger(1, 2); } ~ xini:prelude/core/comparison"
                    + " ~ pub fn max<T: ord>(a: T, b: T) -> T; ~ max",
            "script { use xini.prelude::Some as Just; fn f() -> int? = ^Just(1); } ~ xini:prelude/outcome/option"
                    + " ~ pub enum Option<T> { Some(T), None } ~ Some"})
    void pathsAndImports(@NotNull final String line, @NotNull final String source, @NotNull final String head,
                         @NotNull final String name) {
        final String start = "#xini 1.1\n#scripts allow\nscript { fn max(a: int) -> int = a; }\n";
        final String text = start + line.replace("^", "") + "\n";
        try (XiniAnalysis fixture = withLibrary(text)) {
            assertTarget(fixture, definition(fixture, (start + line).indexOf('^')), source, head, name);
        }
    }

    @Test
    @DisplayName("a call of an own function with a library name leads to the own function")
    void ownFunctionInNewerFile() {
        final String text = "#xini 1.1\n#scripts allow\nscript { fn max(a: int) -> int = a; }\n"
                + "a = ${ max(1) + xini.prelude::max(1, 2) }\n";
        try (XiniAnalysis fixture = withLibrary(text)) {
            assertThat(definition(fixture, text.indexOf("max(1)"))).singleElement().satisfies(target -> {
                assertThat(target.file()).isEqualTo(fixture.file());
                assertThat(target.focusRange().start()).isEqualTo(text.indexOf("max(a"));
            });
        }
    }

    @Test
    @DisplayName("the members of a quantity type lead to what every quantity type has")
    void quantityMembers() {
        final String text = HEAD + "unit Ticks { t = 1, sec = 20t }\nd: Ticks = 2sec\na = ${ self.d.count() }\n"
                + "b = ${ Ticks::ZERO.count() }\nc = ${ Ticks::MAX }\n";
        final String source = "xini:prelude/quantity/quantity";
        try (XiniAnalysis fixture = withLibrary(text)) {
            final int count = text.indexOf("count");
            assertTarget(fixture, definition(fixture, count), source, "fn count(self) -> Q::Base;", "count");
            assertTarget(fixture, definition(fixture, text.lastIndexOf("count")), source,
                    "fn count(self) -> Q::Base;", "count");
            assertTarget(fixture, definition(fixture, text.indexOf("ZERO")), source, "const ZERO: Self;", "ZERO");
            assertTarget(fixture, definition(fixture, text.indexOf("MAX")), source, "const MAX: Self;", "MAX");
            assertThat(definition(fixture, text.indexOf("Ticks::MAX"))).singleElement()
                    .satisfies(target -> assertThat(target.file()).isEqualTo(fixture.file()));
        }
    }

    @Test
    @DisplayName("the members of every value lead to their declarations in a 1.1 file and nowhere in a 1.0 file")
    void membersOfEveryValue() {
        final String body = "#scripts allow\na = ${ [1].to_string() }\nb = ${ [1].type_name() }\n";
        final String newer = "#xini 1.1\n" + body;
        try (XiniAnalysis fixture = withLibrary(newer)) {
            assertTarget(fixture, definition(fixture, newer.indexOf("to_string")), "xini:prelude/core/any",
                    "fn to_string(self) -> string;", "to_string");
            assertTarget(fixture, definition(fixture, newer.indexOf("type_name")), "xini:prelude/core/any",
                    "fn type_name(self) -> string;", "type_name");
        }
        final String older = "#xini 1\n" + body;
        try (XiniAnalysis fixture = withLibrary(older)) {
            assertThat(definition(fixture, older.indexOf("to_string"))).isEmpty();
            assertThat(definition(fixture, older.indexOf("type_name"))).isEmpty();
        }
    }

    @Test
    @DisplayName("a capability function and a variant of a dynamic value lead to their declarations")
    void capabilityAndDynamicValue() {
        final String text = "#xini 1\n#scripts allow\nscript { extern clock; fn f() -> offsetdatetime = clock::now();\n"
                + "fn g(v: Value) -> long { match v { Value::Int(n) => n, _ => 0L } } }\n";
        try (XiniAnalysis fixture = withLibrary(text)) {
            assertTarget(fixture, definition(fixture, text.indexOf("now()")), "xini:clock/time",
                    "pub fn now() -> offsetdatetime;", "now");
            assertThat(definition(fixture, text.indexOf("Int(n)"))).singleElement().satisfies(target -> {
                final String library = library("xini:prelude/config/value");
                assertThat(slice(library, target.focusRange())).isEqualTo("Int");
                assertThat(slice(library, target.fullRange())).contains("pub enum Value {").endsWith("}");
            });
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a name that the file declares never leads to the library")
    @ValueSource(strings = {
            "script { fn max(a: int, b: int) -> int = a; }\na = ${ ^max(1, 2) }",
            "script { fn f() -> int { let max = |a: int, b: int| a; ^max(1, 2) } }",
            "script { enum Mine { Some(int), None } fn f() -> Mine { Mine::^Some(1) } }",
            "script { enum Mine { Some(int), None } fn f() -> Mine? { Mine::^Some(1) } }",
            "script { enum Mine { Some(int), None } fn f() -> Mine? { Mine::^None } }",
            "script { struct P { len: int } fn f(p: P) -> int { p.^len } }",
            "script { struct P { v: int } impl P { fn len(self) -> int { 1 } } fn f(p: P) -> int { p.^len() } }"})
    void ownNamesStay(@NotNull final String line) {
        final String text = HEAD + line.replace("^", "") + "\n";
        try (XiniAnalysis fixture = withLibrary(text)) {
            assertThat(definition(fixture, (HEAD + line).indexOf('^'))).allSatisfy(
                    target -> assertThat(target.file()).isEqualTo(fixture.file()));
            final Hover hover = hover(fixture, (HEAD + line).indexOf('^'));
            assertThat(hover == null ? "" : hover.contents().value()).doesNotContain("xini:");
        }
    }

    @ParameterizedTest
    @DisplayName("a type annotation answers in a file that runs no script")
    @ValueSource(strings = {"#xini 1\n#scripts deny\nport: u16 = 80\n", "#xini 1\nport: u16 = 80\n",
            "#xini 1\n[s]\nrequired port: u16? = 80\n", "#xini 1\nport: u16 = nonsense\n"})
    void annotationWithoutScripts(@NotNull final String text) {
        try (XiniAnalysis fixture = withLibrary(text)) {
            final int caret = text.indexOf("u16");
            assertTarget(fixture, definition(fixture, caret), INTEGER, "pub type u16;", "u16");
            final Hover hover = hover(fixture, caret);
            assertThat(hover).isNotNull();
            assertThat(slice(text, hover.range())).isEqualTo("u16");
            assertThat(hover.contents().value()).startsWith("xini:prelude › numeric › integer\n\n```xini\n"
                    + "pub type u16\n```\n\n").endsWith("*Since XINI 1.0*");
        }
    }

    @Test
    @DisplayName("without the library documents there is no target, and the hover stays")
    void loaderWithoutLibrary() {
        final String text = HEAD + "a = ${ max(1, 2) }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(),
                new MapFileLoader())) {
            assertThat(definition(fixture, text.indexOf("max"))).isEmpty();
            assertThat(hover(fixture, text.indexOf("max"))).isNotNull();
            assertThat(fixture.analysis().diagnostics(fixture.file(), Cancellation.none())).isEmpty();
        }
    }

    @Test
    @DisplayName("a buffer that differs from the library text gives no target")
    void changedLibraryBuffer() {
        final String text = HEAD + "a = ${ max(1, 2) }\n";
        try (XiniAnalysis fixture = withLibrary(text)) {
            fixture.overlay("xini:prelude/core/comparison", "#xini 1\n");
            assertThat(definition(fixture, text.indexOf("max"))).isEmpty();
            assertThat(hover(fixture, text.indexOf("max"))).isNotNull();
            fixture.overlay("xini:prelude/core/comparison", library("xini:prelude/core/comparison"));
            assertThat(definition(fixture, text.indexOf("max"))).hasSize(1);
        }
    }

    @Test
    @DisplayName("a built-in name has no references, and a second request gives an equal result")
    void repeatsAndHasNoReferences() {
        final String text = HEAD + "a = ${ max(1, 2) }\nb = ${ max(1, 2) }\n";
        try (XiniAnalysis fixture = withLibrary(text)) {
            final int caret = text.indexOf("max");
            final List<NavigationTarget> first = definition(fixture, caret);
            assertThat(first).hasSize(1);
            assertThat(definition(fixture, caret)).isEqualTo(first);
            assertThat(hover(fixture, caret)).isEqualTo(hover(fixture, caret));
            assertThat(fixture.analysis().references(new FilePosition(fixture.file(), caret), true,
                    Cancellation.none())).isEmpty();
        }
    }

    /**
     * Opens a document in a host that serves the library texts.
     *
     * @param text the document text
     * @return the fixture
     */
    @NotNull
    private static XiniAnalysis withLibrary(@NotNull final String text) {
        return XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), LibraryDocuments.over(new MapFileLoader()));
    }

    /**
     * Requests the definition in the fixture's open document.
     *
     * @param fixture the open fixture
     * @param offset caret offset
     * @return the targets
     */
    @NotNull
    private static List<NavigationTarget> definition(@NotNull final XiniAnalysis fixture, final int offset) {
        return fixture.analysis().definition(new FilePosition(fixture.file(), offset), Cancellation.none());
    }

    /**
     * Requests the hover in the fixture's open document.
     *
     * @param fixture the open fixture
     * @param offset caret offset
     * @return the hover, or {@code null}
     */
    @Nullable
    private static Hover hover(@NotNull final XiniAnalysis fixture, final int offset) {
        return fixture.analysis().hover(new FilePosition(fixture.file(), offset), Cancellation.none());
    }

    /**
     * Returns the text of a part of the library.
     *
     * @param source address of the part
     * @return the text
     */
    @NotNull
    private static String library(@NotNull final String source) {
        final LibraryPart part = LibraryTexts.find(ResourceId.parse(source));
        assertThat(part).as(source).isNotNull();
        return part.text();
    }

    /**
     * Checks that there is one target, in the given part, with the declaration as its range and the name as its focus.
     *
     * @param fixture the open fixture
     * @param targets the answered targets
     * @param source address of the part
     * @param head how the declaration reads from its start
     * @param name the declared name
     */
    private static void assertTarget(@NotNull final XiniAnalysis fixture, @NotNull final List<NavigationTarget> targets,
                                     @NotNull final String source, @NotNull final String head,
                                     @NotNull final String name) {
        assertThat(targets).singleElement().satisfies(target -> {
            final String library = library(source);
            assertThat(fixture.analysis().path(target.file()).value()).isEqualTo(source);
            assertThat(slice(library, target.fullRange())).endsWith(head);
            assertThat(slice(library, target.focusRange())).isEqualTo(name);
        });
    }

    /**
     * Cuts a range out of a text.
     *
     * @param text the text
     * @param range a range of it
     * @return the text of the range
     */
    @NotNull
    private static String slice(@NotNull final String text, @NotNull final TextRange range) {
        return text.substring(range.start(), range.end());
    }
}
