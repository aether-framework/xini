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

package de.splatgames.aether.xini.architecture.support;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.architecture.support.LibraryDeclarations.Declared;
import de.splatgames.aether.xini.architecture.support.LibraryDeclarations.Kind;
import de.splatgames.aether.xini.model.library.LibraryPart;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Verifies the reader of library declarations on small parts.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class LibraryDeclarationsSelfTest {

    @Test
    @DisplayName("every form of a declaration has its id, kind and row")
    void readsEveryForm() {
        final List<Declared> read = read("prelude", """
                pub fn min<T: ord>(a: T, b: T) -> T;
                pub fn fail(msg: string) -> never;
                pub fn assert(cond: bool, msg: string);
                pub type int;
                pub type i32 = int;
                pub type Map<K, V>;
                pub enum Option<T> { Some(T), None }
                impl<K, V> Map<K, V> {
                    fn insert(mut self, k: K, v: V);
                    fn entries(self) -> List<(K, V)>;
                    fn filter(self, p: fn(K, V) -> bool) -> Map<K, V>;
                }
                impl<T> List<T> {
                    fn sum(self) -> T where T: numeric;
                    fn each(self, f: fn(T), g: fn() -> T?);
                }
                impl<T> T? { fn and_then<U>(self, f: fn(T) -> U?) -> U?; }
                impl<T: integer> T { const MIN: Self; fn to<R: cast>(self) -> R?; }
                impl Any { fn type_name(self) -> string; }
                impl<Q: quantity> Q { const ZERO: Self; fn count(self) -> Q::Base; }
                """);

        assertThat(read).extracting(Declared::id, Declared::kind, Declared::row).containsExactly(
                tuple("prelude.min", Kind.FUNCTION, "prelude.min<T: ord>(a: T, b: T) -> T"),
                tuple("prelude.fail", Kind.FUNCTION, "prelude.fail(msg: string) -> never"),
                tuple("prelude.assert", Kind.FUNCTION, "prelude.assert(cond: bool, msg: string) -> ()"),
                tuple("int", Kind.TYPE, "int"),
                tuple("i32", Kind.ALIAS, "i32 = int"),
                tuple("Map", Kind.TYPE, "Map"),
                tuple("Option", Kind.ENUM, "Option"),
                tuple("Option.Some", Kind.VARIANT, "Option.Some"),
                tuple("Option.None", Kind.VARIANT, "Option.None"),
                tuple("Map.insert", Kind.METHOD, "mut Map.insert(k: K, v: V) -> ()"),
                tuple("Map.entries", Kind.METHOD, "Map.entries() -> List<(K, V)>"),
                tuple("Map.filter", Kind.METHOD, "Map.filter(p: (K, V) -> bool) -> Map<K, V>"),
                tuple("List.sum", Kind.METHOD, "List.sum() -> T where T: numeric"),
                tuple("List.each", Kind.METHOD, "List.each(f: (T) -> (), g: () -> T?) -> ()"),
                tuple("Option.and_then", Kind.METHOD, "Option.and_then<U>(f: (T) -> U?) -> U?"),
                tuple("integer.MIN", Kind.CONSTANT, "integer: const MIN: Self"),
                tuple("integer.to", Kind.METHOD, "integer.to<R: cast>() -> R?"),
                tuple("Any.type_name", Kind.METHOD, "Any.type_name() -> string"),
                tuple("quantity.ZERO", Kind.CONSTANT, "quantity.ZERO"),
                tuple("quantity.count", Kind.METHOD, "quantity.count"));
        assertThat(read).allMatch(declared -> declared.minor() == 0 && !declared.intrinsic());
    }

    @Test
    @DisplayName("a function of another module is named by its path")
    void readsCapabilities() {
        assertThat(read("clock", "pub fn now() -> offsetdatetime;"))
                .extracting(Declared::id, Declared::kind, Declared::row)
                .containsExactly(tuple("clock::now", Kind.FUNCTION, "clock::now() -> offsetdatetime"));
    }

    @Test
    @DisplayName("the nearest version counts, and without one it is the first")
    void readsVersions() {
        assertThat(read("prelude", """
                #[stable(version = "1.3")]
                impl char {
                    fn a(self) -> int;
                    #[intrinsic]
                    #[stable(version = "1.12")]
                    fn b(self) -> int;
                }
                #[stable(version = "1.2")]
                pub enum Two { One, Other }
                pub fn c();
                """)).extracting(Declared::id, Declared::minor, Declared::intrinsic).containsExactly(
                tuple("char.a", 3, false), tuple("char.b", 12, true), tuple("Two", 2, false),
                tuple("Two.One", 2, false), tuple("Two.Other", 2, false), tuple("prelude.c", 0, false));
    }

    @Test
    @DisplayName("a range does not take in the line of the declaration before it, nor a comment bar")
    void keepsRangesApart() {
        final LibraryPart part = part("prelude", """
                    #[intrinsic] pub fn a();
                    pub fn b();
                    //// ---
                    /// Doc.
                    pub fn c();
                """);
        final List<Declared> read = LibraryDeclarations.read(List.of(part));

        assertThat(read).extracting(declared -> cut(part, declared.range()))
                .containsExactly("#[intrinsic] pub fn a();", "pub fn b();", "/// Doc.\n    pub fn c();");
    }

    @Test
    @DisplayName("a range runs from the first doc or attribute line to the last mark, and holds the name")
    void readsRanges() {
        final LibraryPart part = part("prelude", """
                    /// Apart.

                    /// Doc \uD83D\uDC4D.
                    ///
                    /// More.
                    #[intrinsic]
                    pub type int;

                    #[intrinsic]
                    /// Between.
                    pub enum Two {
                        One, Other,
                    } // end
                    impl char { fn f(self) -> int; const A: Self; }
                """);
        final List<Declared> read = LibraryDeclarations.read(List.of(part));

        assertThat(read).extracting(declared -> cut(part, declared.name()))
                .containsExactly("int", "Two", "One", "Other", "f", "A");
        assertThat(cut(part, read.getFirst().range()))
                .isEqualTo("/// Doc \uD83D\uDC4D.\n    ///\n    /// More.\n    #[intrinsic]\n    pub type int;");
        assertThat(cut(part, read.get(1).range())).isEqualTo(
                "#[intrinsic]\n    /// Between.\n    pub enum Two {\n        One, Other,\n    }");
        assertThat(read.get(2).range()).isEqualTo(read.get(1).range());
        assertThat(read.get(3).range()).isEqualTo(read.get(1).range());
        assertThat(cut(part, read.get(4).range())).isEqualTo("fn f(self) -> int;");
        assertThat(cut(part, read.get(5).range())).isEqualTo("const A: Self;");
        assertThat(read).allSatisfy(declared -> assertThat(declared.part()).isSameAs(part));
    }

    @ParameterizedTest
    @DisplayName("a form without a row stops the reader at its place")
    @CsvSource(delimiter = '|', value = {
            "pub type 1;                                       | reports",
            "pub fn f(x: (int));                               | `(int)` has no row form",
            "pub fn f(x: (int,));                              | reports",
            "pub fn f(x: fn(int)?);                            | has no row form",
            "pub fn f(x: a::int);                              | has no row form",
            "pub fn f(self);                                   | reports",
            "pub type Pair = (int, int);                       | an alias names one type",
            "pub type A<T> = int;                              | an alias names one type",
            "pub struct S { x: int }                           | this declaration has no row form",
            "const A: int = 1;                                 | this declaration has no row form",
            "impl char { fn f() -> int; }                      | only a method has `self`",
            "impl char { const A: int = 1; }                   | a built-in has no body or value",
            "pub fn f() -> int { 1 }                           | a built-in has no body or value",
            "impl<T> T { fn f(self); }                         | this receiver has no row form",
            "impl<T> T?? { fn f(self); }                       | this receiver has no row form",
            "impl<T: ord> T { fn f(self); }                    | this receiver has no row form",
            "impl<T: integer> T? { fn f(self); }               | this receiver has no row form",
            "impl<K, V> Map<V, K> { fn f(self); }              | this receiver has no row form",
            "impl<T: ord> List<T> { fn f(self); }              | this receiver has no row form",
            "impl List<int> { fn f(self); }                    | this receiver has no row form",
            "impl<T> int { fn f(self); }                       | this receiver has no row form",
            "impl a::b { fn f(self); }                         | this receiver has no row form",
            "impl (int, int) { fn f(self); }                   | this receiver has no row form",
            "#[stable(version = \"0.1\")] pub type int;        | `stable` needs a version `major.minor`",
            "#[stable(version = \"2\")] pub type int;          | `stable` needs a version `major.minor`",
            "#[stable(version = \"1.01\")] pub type int;       | `stable` needs a version `major.minor`",
            "#[stable(since = \"1.1\")] pub type int;          | `stable` needs a version `major.minor`",
            "#[stable] pub type int;                           | `stable` needs a version `major.minor`"})
    void refusesOtherForms(@NotNull final String declaration, @NotNull final String message) {
        assertThatExceptionOfType(AssertionError.class)
                .isThrownBy(() -> read("prelude", declaration))
                .withMessageMatching("(?s)xini:prelude/module at \\d+: .*").withMessageContaining(message);
    }

    @Test
    @DisplayName("a library file holds nothing beside its script")
    void refusesData() {
        for (final String data : List.of("a = 1\n", "[a]\nb = 1\n", "unit Ticks { t = 1 }\n", "a() = 1\n")) {
            final LibraryPart part = new LibraryPart(ResourceId.parse("xini:prelude/module"), "prelude",
                    "#xini 1.1\n#module xini.prelude\n" + data);
            assertThatExceptionOfType(AssertionError.class).as(data)
                    .isThrownBy(() -> LibraryDeclarations.read(List.of(part)));
        }
    }

    @Test
    @DisplayName("the parts keep their order")
    void keepsOrder() {
        assertThat(LibraryDeclarations.read(List.of(part("random", "pub fn b();"), part("env", "pub fn a();"))))
                .extracting(Declared::id).containsExactly("random::b", "env::a");
        assertThatNullPointerException().isThrownBy(() -> LibraryDeclarations.read(null)).withMessage("parts");
    }

    /**
     * Reads declarations of one module.
     *
     * @param module module id
     * @param declarations text between the braces of the script block
     * @return the declarations
     */
    @NotNull
    private static List<Declared> read(@NotNull final String module, @NotNull final String declarations) {
        return LibraryDeclarations.read(List.of(part(module, declarations)));
    }

    /**
     * Makes a part with one script block.
     *
     * @param module module id
     * @param declarations text between the braces of the script block
     * @return the part
     */
    @NotNull
    private static LibraryPart part(@NotNull final String module, @NotNull final String declarations) {
        return new LibraryPart(ResourceId.parse("xini:" + module + "/module"), module,
                "#xini 1.1\n#module xini." + module + "\n\nscript {\n" + declarations + "\n}\n");
    }

    /**
     * Cuts a range out of a part.
     *
     * @param part the part
     * @param range the range
     * @return the text in the range
     */
    @NotNull
    private static String cut(@NotNull final LibraryPart part, @NotNull final TextRange range) {
        return part.text().substring(range.start(), range.end());
    }
}
