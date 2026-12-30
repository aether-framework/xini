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

package de.splatgames.aether.xini.syntax.parse;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.view.script.declaration.ConstDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.EnumDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.FnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ImplDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.LibraryAttributeView;
import de.splatgames.aether.xini.syntax.view.script.declaration.TypeAliasDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.TypeParamListView.TypeParam;
import de.splatgames.aether.xini.syntax.view.script.type.NamedTypeView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.FieldSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Objects;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the declaration forms that only the files of the standard library use.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class LibraryParseTest {

    /**
     * Declarations that a library parse accepts, one form or combination each.
     */
    @NotNull
    static final List<String> FORMS = List.of(
            "pub type int;",
            "pub type i32 = int;",
            "pub type List<T>;",
            "pub type Map<K, V>;",
            "pub enum Option<T> { Some(T), None }",
            "pub enum Value { List(List<Value>), Map(Map<string, Value>), Other(string), }",
            "impl string { fn len(self) -> int; }",
            "impl<T> T? { fn is_some(self) -> bool; }",
            "impl<T> List<T> { fn push(mut self, x: T); }",
            "impl<T: numeric> T { const MIN: Self; const BITS: u32; }",
            "impl<T, E> Result<T, E> { fn and_then<U>(self, f: fn(T) -> Result<U, E>) -> Result<U, E>; }",
            "impl<Q: quantity> Q { fn to<R: u32>(self) -> R; }",
            "impl Any { fn kind(self) -> string; }",
            "impl<T> List<T> { fn contains(self, x: T) -> bool where T: equal; }",
            "impl<T> List<T> { fn zip<U>(self, other: List<U>) -> List<(T, U)>; }",
            "impl int { fn checked_add(self, other: Self) -> Self?; }",
            "pub fn max<T: ord>(a: T, b: T) -> T;",
            "pub fn debug<T: data>(x: T);",
            "pub fn flatten<T>(x: List<Option<List<T>>>) -> List<T>;",
            "#[intrinsic] pub type int;",
            "#[stable(version = \"1.1\")] #[intrinsic] pub fn now() -> long;",
            "#[a(x = \"1\", y = \"2\")] impl int { #[intrinsic] const MAX: Self; #[intrinsic] fn abs(self) -> Self; }",
            "/// A type. See `https://x` and #[this].\n#[intrinsic]\npub type int;",
            "pub fn twice<T: numeric>(x: T) -> T where T: numeric { x + x }",
            "pub fn same<T>(x: T) -> T = x;",
            "pub const LIMIT: int;");

    /**
     * A complete library file with its header documentation.
     */
    @NotNull
    private static final String FILE = "#xini 1.1\n#module xini.sample\n#![stable(version = \"1.0\")]\n"
            + "//! Sample module.\n//!\n//! It has #![two] paragraphs.\n\nscript {\n  pub type int;\n}\n";

    /**
     * Accepts every library form inside a script block.
     *
     * @param form declaration source
     */
    @ParameterizedTest
    @FieldSource("FORMS")
    @DisplayName("a library parse accepts every declaration form")
    void acceptsForms(@NotNull final String form) {
        final String source = "script {\n" + form + "\n}\nk = 1\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.library(source);

        assertThat(parsed.diagnostics()).isEmpty();
        assertThat(parsed.tree().text()).isEqualTo(source);
        assertThat(parsed.dump()).doesNotContain("ERROR");
    }

    /**
     * Rejects every library form that is not ordinary syntax as before.
     *
     * @param form declaration source
     */
    @ParameterizedTest
    @FieldSource("FORMS")
    @DisplayName("an ordinary parse reports every form that only library files use")
    void ordinaryParseRejectsForms(@NotNull final String form) {
        final boolean ordinary = form.equals("pub type i32 = int;")
                || form.startsWith("pub enum Value");

        assertThat(ScriptParseSupport.parse("script {\n" + form + "\n}\n").diagnostics().isEmpty())
                .isEqualTo(ordinary);
    }

    /**
     * Pins the diagnostics of an ordinary parse for one sample of each library form.
     *
     * @param item declaration source
     * @param expected blank-separated codes and ranges
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            'pub type int;' | XINI2100@21..22
            'pub type List<T>;' | XINI2108@22..23 XINI2100@25..26
            'pub type Map<K, V>;' | XINI2108@21..22 XINI2100@27..28
            'pub enum Option<T> { Some(T), None }' | XINI2108@24..25
            'impl string { fn len(self) -> int; }' | XINI2100@42..43
            'impl<T> T? { fn is_some(self) -> bool; }' | XINI2108@13..14 XINI2100@18..19
            'impl L { fn p(mut self); }' | XINI2105@23..26 XINI2100@32..33
            'fn f<U>(self, f: fn(T) -> U);' | XINI2108@13..14 XINI2100@17..21 XINI2100@37..38
            'fn c(self) where T: a;' | XINI2100@14..18 XINI2105@20..25 XINI2100@31..31
            'fn z() -> List<(T, U)>;' | XINI2100@31..32
            '#[a(x = "1")] impl int { const C: Self; }' | XINI0052@9..22 XINI2100@34..39
            'fn count(self) -> Q::Base;' | XINI2100@18..22 XINI2100@34..35
            'impl<T: numeric> T { const MIN: Self; const BITS: u32; }' | XINI2108@13..14 XINI2100@30..35 XINI2100@47..52
            'impl<Q: quantity> Q { fn to<R: u32>(self) -> R; }' | XINI2108@13..14 XINI2108@36..37 XINI2100@55..56
            'impl Any { fn kind(self) -> string; }' | XINI2100@43..44
            'impl int { fn checked_add(self, other: Self) -> Self?; }' | XINI2105@48..52 XINI2105@57..61 XINI2100@62..63
            'pub fn max<T: ord>(a: T, b: T) -> T;' | XINI2108@19..20 XINI2100@44..45
            'pub fn debug<T: data>(x: T);' | XINI2108@21..22 XINI2100@36..37
            'pub fn flatten<T>(x: List<Option<List<T>>>) -> List<T>;' | XINI2108@23..24 XINI2100@63..64
            '#[intrinsic] pub type int;' | XINI0052@9..21 XINI2100@34..35
            '#[stable(since = "1")] #[intrinsic] pub fn n() -> long;' | XINI0052@9..31 XINI0052@32..44 XINI2100@63..64
            'pub fn twice<T: numeric>(x: T) -> T where T: numeric { x + x }' | XINI2108@21..22 XINI2105@45..50
            'pub fn same<T>(x: T) -> T = x;' | XINI2108@20..21
            'pub const LIMIT: int;' | XINI2100@29..30
            """)
    @DisplayName("an ordinary parse keeps its diagnostics for library forms")
    void ordinaryDiagnostics(@NotNull final String item, @NotNull final String expected) {
        assertThat(String.join(" ", ScriptParseSupport.parse("script { " + item + " }").diagnostics()))
                .isEqualTo(expected);
    }

    /**
     * Keeps the header documentation and the file attributes out of the syntax tree's nodes.
     */
    @Test
    @DisplayName("file documentation and file attributes stand in the header of a library file only")
    void headerLines() {
        assertThat(ScriptParseSupport.library(FILE).diagnostics()).isEmpty();
        assertThat(ScriptParseSupport.library(FILE).tree().text()).isEqualTo(FILE);
        // the empty documentation line has nothing but the text that cannot stand there, which is one mistake
        assertThat(ScriptParseSupport.parse(FILE).diagnostics()).containsExactly(
                "XINI0052@30..33", "XINI0029@58..61", "XINI0031@69..75", "XINI0029@77..80",
                "XINI0029@81..84", "XINI0031@88..91", "XINI2100@136..137");
        assertThat(ScriptParseSupport.library("k = 1\n#![stable]\n").diagnostics())
                .containsExactly("XINI0052@6..9");
        assertThat(ScriptParseSupport.library("k = 1\n//! late\n").diagnostics())
                .isEqualTo(ScriptParseSupport.parse("k = 1\n//! late\n").diagnostics()).isNotEmpty();
        assertThat(ScriptParseSupport.library("#[stable]\nk = 1\n").diagnostics())
                .containsExactly("XINI0052@0..2");
    }

    /**
     * Reads documentation lines before a quantity type, its units and a key of a library file.
     */
    @Test
    @DisplayName("documentation lines describe the units and keys of a library file")
    void documentationLines() {
        final String source = "#xini 1.1\n#module xini.sample\n//! Sample.\n\n/// A length.\npub unit Length {\n"
                + "    /// The base.\n    nm = 1,\n    /// A micrometre.\n    um = 1000nm\n}\n\n/// A key.\nk = 1\n";

        assertThat(ScriptParseSupport.library(source).diagnostics()).isEmpty();
        assertThat(ScriptParseSupport.library(source).tree().text()).isEqualTo(source);
    }

    /**
     * Keeps a file documentation line below the header of a library file the error of an ordinary file.
     */
    @Test
    @DisplayName("a //! line below the header of a library file stays an error")
    void innerDocLineBelowHeader() {
        final String source = "#xini 1.1\n#module xini.sample\n//! Sample.\n\nk = 1\n//! Late.\nj = 2\n";

        assertThat(ScriptParseSupport.library(source).diagnostics()).isNotEmpty();
    }

    /**
     * Reports a file attribute that is not one complete line as an ordinary file does.
     *
     * @param line header line
     */
    @ParameterizedTest
    @ValueSource(strings = {"#![x", "#![stable(version=\"1.0\")] junk", "#![]", "#![a(b]", "#![a b]", "#![a] ; c"})
    @DisplayName("a malformed file attribute keeps the diagnostic of an ordinary file")
    void malformedFileAttribute(@NotNull final String line) {
        final String source = line + "\nk = 1\n";

        assertThat(ScriptParseSupport.library(source).diagnostics())
                .isEqualTo(ScriptParseSupport.parse(source).diagnostics()).isNotEmpty();
        assertThat(ScriptParseSupport.library("#![a]  \t\n#![b(c = \"d\")]\nk = 1\n").diagnostics()).isEmpty();
    }

    /**
     * Rejects a null escape before a digit like the model does.
     */
    @Test
    @DisplayName("an attribute argument with a null escape before a digit is malformed")
    void nulBeforeDigit() {
        final LibraryAttributeView attribute = view("#[a(b = \"x\\01\", c = \"\\0\", d = \"\\\\01\")] type T;",
                LibraryAttributeView.TYPE);

        assertThat(attribute.argument("b")).isNull();
        assertThat(attribute.argument("c")).isEqualTo("\0");
        assertThat(attribute.argument("d")).isEqualTo("\\01");
    }

    /**
     * Keeps the parameters on both sides of a damaged one.
     */
    @Test
    @DisplayName("a damaged type parameter does not lose the ones behind it")
    void typeParameterRecovery() {
        final TypeAliasDeclView type = view("type T<A B, C: x y, D: List<E>, F>;", TypeAliasDeclView.TYPE);

        assertThat(Objects.requireNonNull(type.typeParameters()).parameters())
                .extracting(TypeParam::name).containsExactly("A", "C", "D", "F");
    }

    /**
     * Pins the tree of a method that uses most forms at once.
     */
    @Test
    @DisplayName("library forms have their own nodes")
    void treeShape() {
        assertThat(ScriptParseSupport.library(
                "script { #[a(b = \"c\")] impl<T: ord> T? { const C: Self; "
                        + "fn f<U>(mut self) where T: data; } }").dump())
                .isEqualTo("""
                        FILE@0..92
                          ROOT_SECTION@0..92
                            SCRIPT_BLOCK@0..92
                              KW_SCRIPT@0..6 "script"
                              WHITESPACE@6..7 " "
                              L_BRACE@7..8 "{"
                              WHITESPACE@8..9 " "
                              SCRIPT_BODY@9..91
                                IMPL_DECL@9..91
                                  LIBRARY_ATTRIBUTE@9..23
                                    HASH@9..10 "#"
                                    L_BRACKET@10..11 "["
                                    IDENT@11..12 "a"
                                    L_PAREN@12..13 "("
                                    IDENT@13..14 "b"
                                    WHITESPACE@14..15 " "
                                    EQUALS@15..16 "="
                                    WHITESPACE@16..17 " "
                                    STRING@17..20 "\\"c\\""
                                    R_PAREN@20..21 ")"
                                    R_BRACKET@21..22 "]"
                                    WHITESPACE@22..23 " "
                                  IMPL@23..27 "impl"
                                  TYPE_PARAM_LIST@27..36
                                    LT@27..28 "<"
                                    TYPE_PARAM@28..34
                                      IDENT@28..29 "T"
                                      COLON@29..30 ":"
                                      WHITESPACE@30..31 " "
                                      IDENT@31..34 "ord"
                                    GT@34..35 ">"
                                    WHITESPACE@35..36 " "
                                  TYPE_REFERENCE@36..39
                                    IDENT@36..37 "T"
                                    QUESTION@37..38 "?"
                                    WHITESPACE@38..39 " "
                                  L_BRACE@39..40 "{"
                                  WHITESPACE@40..41 " "
                                  CONST_DECL@41..56
                                    CONST@41..46 "const"
                                    WHITESPACE@46..47 " "
                                    IDENT@47..48 "C"
                                    COLON@48..49 ":"
                                    WHITESPACE@49..50 " "
                                    TYPE_REFERENCE@50..54
                                      IDENT@50..54 "Self"
                                    SEMI@54..55 ";"
                                    WHITESPACE@55..56 " "
                                  FN_DECL@56..89
                                    FN@56..58 "fn"
                                    WHITESPACE@58..59 " "
                                    IDENT@59..60 "f"
                                    TYPE_PARAM_LIST@60..63
                                      LT@60..61 "<"
                                      TYPE_PARAM@61..62
                                        IDENT@61..62 "U"
                                      GT@62..63 ">"
                                    PARAM_LIST@63..74
                                      L_PAREN@63..64 "("
                                      MUT@64..67 "mut"
                                      WHITESPACE@67..68 " "
                                      SELF@68..72 "self"
                                      R_PAREN@72..73 ")"
                                      WHITESPACE@73..74 " "
                                    WHERE_CLAUSE@74..87
                                      IDENT@74..79 "where"
                                      WHITESPACE@79..80 " "
                                      IDENT@80..81 "T"
                                      COLON@81..82 ":"
                                      WHITESPACE@82..83 " "
                                      IDENT@83..87 "data"
                                    SEMI@87..88 ";"
                                    WHITESPACE@88..89 " "
                                  R_BRACE@89..90 "}"
                                  WHITESPACE@90..91 " "
                              R_BRACE@91..92 "}"
                          EOF@92..92 ""
                        """);
    }

    /**
     * Reads a generic method with attributes, a bound and no body.
     */
    @Test
    @DisplayName("FnDeclView exposes the attributes, type parameters and where clause of a library function")
    void functionView() {
        final FnDeclView function = view("impl<T> List<T> { #[intrinsic] "
                + "#[stable(version = \"1.1\", note = \"a\\tb\")] "
                + "fn get<U: data, V>(mut self, x: U) -> T where T: equal; }", FnDeclView.TYPE);

        assertThat(Objects.requireNonNull(function.nameToken()).text()).isEqualTo("get");
        assertThat(function.attributes()).isEmpty();
        assertThat(function.libraryAttributes()).extracting(LibraryAttributeView::nameToken)
                .extracting(SyntaxToken::text).containsExactly("intrinsic", "stable");
        assertThat(function.libraryAttributes().get(1).argument("version")).isEqualTo("1.1");
        assertThat(function.libraryAttributes().get(1).argument("note")).isEqualTo("a\tb");
        assertThat(function.libraryAttributes().get(1).argument("stable")).isNull();
        assertThat(function.libraryAttributes().get(0).argument("version")).isNull();
        assertThat(Objects.requireNonNull(function.typeParameters()).parameters())
                .containsExactly(new TypeParam("U", "data"), new TypeParam("V", null));
        assertThat(Objects.requireNonNull(function.whereClause()).name()).isEqualTo("T");
        assertThat(function.whereClause().bound()).isEqualTo("equal");
        assertThat(Objects.requireNonNull(function.parameters()).isMutSelf()).isTrue();
        assertThat(function.parameters().selfToken()).isNotNull();
        assertThat(function.parameters().parameters()).hasSize(1);
        assertThat(Objects.requireNonNull(function.returnType()).syntax().text().strip()).isEqualTo("T");
        assertThat(function.block()).isNull();
        assertThat(function.expression()).isNull();
    }

    /**
     * Reads the receiver, constants and methods of implementations.
     */
    @Test
    @DisplayName("ImplDeclView exposes the receiver type and the constants of a library implementation")
    void implementationView() {
        final ImplDeclView optional = view("#[a] impl<T: ord> T? { const MIN: Self; fn f(self); const MAX: Self; }",
                ImplDeclView.TYPE);

        assertThat(Objects.requireNonNull(optional.receiver()).syntax().text().strip()).isEqualTo("T?");
        assertThat(((NamedTypeView) optional.receiver()).optionalMarks()).isEqualTo(1);
        assertThat(optional.typeNameToken()).isNull();
        assertThat(optional.libraryAttributes()).hasSize(1);
        assertThat(Objects.requireNonNull(optional.typeParameters()).parameters())
                .containsExactly(new TypeParam("T", "ord"));
        assertThat(optional.constants()).extracting(constant -> Objects.requireNonNull(constant.nameToken()).text())
                .containsExactly("MIN", "MAX");
        assertThat(optional.constants()).extracting(ConstDeclView::value).containsOnlyNulls();
        assertThat(optional.methods()).hasSize(1);
        assertThat(Objects.requireNonNull(optional.methods().getFirst().parameters()).isMutSelf()).isFalse();
        assertThat(optional.isClosed()).isTrue();
    }

    /**
     * Reads types, enumerations and constants without their right side.
     */
    @Test
    @DisplayName("type, enumeration and constant views expose library attributes and type parameters")
    void dataViews() {
        final TypeAliasDeclView type = view("#[intrinsic] pub type Map<K, V>;", TypeAliasDeclView.TYPE);
        final EnumDeclView option = view("#[a] pub enum Option<T> { Some(T), None }", EnumDeclView.TYPE);
        final ConstDeclView constant = view("#[b] pub const C: int;", ConstDeclView.TYPE);

        assertThat(type.target()).isNull();
        assertThat(type.isPub()).isTrue();
        assertThat(type.libraryAttributes()).hasSize(1);
        assertThat(Objects.requireNonNull(type.typeParameters()).parameters())
                .containsExactly(new TypeParam("K", null), new TypeParam("V", null));
        assertThat(option.libraryAttributes()).hasSize(1);
        assertThat(Objects.requireNonNull(option.typeParameters()).parameters())
                .containsExactly(new TypeParam("T", null));
        assertThat(option.variants()).hasSize(2);
        assertThat(constant.libraryAttributes()).hasSize(1);
        assertThat(constant.value()).isNull();
    }

    /**
     * Reads an associated type of the receiver as a qualified name.
     */
    @Test
    @DisplayName("an associated type keeps its qualifier")
    void qualifiedReturnType() {
        final FnDeclView function = view("impl<Q: quantity> Q { fn count(self) -> Q::Base; }", FnDeclView.TYPE);

        assertThat(function.returnType()).isInstanceOfSatisfying(NamedTypeView.class, type -> {
            assertThat(type.qualifier()).extracting(SyntaxToken::text).containsExactly("Q");
            assertThat(Objects.requireNonNull(type.nameToken()).text()).isEqualTo("Base");
        });
    }

    /**
     * Leaves the new accessors empty for ordinary declarations.
     */
    @Test
    @DisplayName("an ordinary parse leaves every library accessor empty")
    void ordinaryViews() {
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(
                "script { impl S { fn f<T>(mut self) where T: ord { } const C: int = 1; } }");
        final ImplDeclView implementation = find(parsed, ImplDeclView.TYPE);
        final FnDeclView function = implementation.methods().getFirst();

        assertThat(Objects.requireNonNull(implementation.typeNameToken()).text()).isEqualTo("S");
        assertThat(implementation.receiver()).isNull();
        assertThat(implementation.constants()).isEmpty();
        assertThat(implementation.typeParameters()).isNull();
        assertThat(function.typeParameters()).isNull();
        assertThat(function.whereClause()).isNull();
        assertThat(function.libraryAttributes()).isEmpty();
        assertThat(Objects.requireNonNull(function.parameters()).isMutSelf()).isFalse();
    }

    /**
     * Reports malformed library forms and keeps parsing behind them.
     *
     * @param item malformed declaration source
     * @param expected blank-separated codes and ranges
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            '#[] type T;' | XINI2100@11..11
            '#[(a = "b")] type T;' | XINI2100@11..12
            '#[fn] type T;' | XINI2100@11..13
            '#[a b] type T;' | XINI2100@13..14
            '#[a(b)] type T;' | XINI2100@14..14
            '#[a(b = 1)] type T;' | XINI2100@17..18
            '#[a(b = "x" c)] type T;' | XINI2100@21..22
            '#[a(1 = "x")] type T;' | XINI2100@13..14
            '#[a(] type T;' | XINI2100@13..14
            'type T<>;' | XINI2100@16..17
            'type T<U,>;' | XINI2100@18..19
            'type T<U: >;' | XINI2100@19..20
            'type T<U: data V>;' | XINI2100@24..25
            'type T<U: List<V>>;' | XINI2100@23..24
            'type T<U;' | XINI2100@17..18
            'type T<1, U>;' | XINI2100@16..17
            'fn f<T(x: T);' | XINI2100@15..16
            'fn f() where;' | XINI2100@21..22
            'fn f() where T;' | XINI2100@23..24
            'fn f() where T: ;' | XINI2100@25..26
            'fn f() where T: 1 { }' | XINI2100@25..26
            'fn f() where T = ord' | XINI2100@24..25 XINI2100@30..33
            'fn f() where T' | XINI2100@24..27
            'fn f()' | XINI2100@16..19
            'const C' | XINI2100@17..20
            'const C: int' | XINI2100@22..25
            'impl { fn f(); }' | XINI2100@14..15
            'impl<T> T { let x = 1; }' | XINI2100@21..24
            'impl<T> T { pub fn f(); }' | XINI2100@21..24
            'impl<T> T { fn f(x: T, mut self); }' | XINI2100@32..35
            'struct S<T> { x: T }' | XINI2108@17..18
            'enum E { #[a] V }' | XINI2100@18..19
            'struct S { #[a] x: int }' | XINI2100@20..21
            'fn f(#[a] x: int);' | XINI2100@14..15
            """)
    @DisplayName("malformed library forms are reported and recovered")
    void malformedForms(@NotNull final String item, @NotNull final String expected) {
        final String source = "script { " + item + " pub type Last; }";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.library(source);

        assertThat(String.join(" ", parsed.diagnostics())).isEqualTo(expected);
        assertThat(parsed.tree().text()).isEqualTo(source);
        assertThat(StreamSupport.stream(parsed.tree().root().descendants().spliterator(), false)
                .filter(node -> TypeAliasDeclView.TYPE.accepts(node.kind()))
                .map(TypeAliasDeclView::new).map(type -> Objects.requireNonNull(type.nameToken()).text()))
                .endsWith("Last");
    }

    /**
     * Reads recovered nodes without an exception.
     */
    @Test
    @DisplayName("library views are total over recovered syntax")
    void recoveredViews() {
        final LibraryAttributeView nameless = view("#[(a = \"b\")] type T;", LibraryAttributeView.TYPE);
        final LibraryAttributeView escaped = view("#[a(b = \"\\q\", c = d, e = \"f\")] type T;",
                LibraryAttributeView.TYPE);
        final FnDeclView function = view("fn f<, T: >() where ;", FnDeclView.TYPE);

        assertThat(nameless.nameToken()).isNull();
        assertThat(escaped.argument("b")).isNull();
        assertThat(escaped.argument("c")).isNull();
        assertThat(escaped.argument("e")).isEqualTo("f");
        assertThat(Objects.requireNonNull(function.typeParameters()).parameters())
                .containsExactly(new TypeParam("T", null));
        assertThat(Objects.requireNonNull(function.whereClause()).name()).isEmpty();
        assertThat(function.whereClause().bound()).isEmpty();
    }

    /**
     * Describes the shared library language.
     */
    @Test
    @DisplayName("the library language is one shared structured XINI language of version 1.1")
    void languageInstance() {
        final XiniLanguage library = XiniLanguage.library();

        assertThat(library).isSameAs(XiniLanguage.library()).isNotSameAs(XiniLanguage.xini(library.options()));
        assertThat(library.options().scriptStructure()).isEqualTo(ScriptStructure.STRUCTURED);
        assertThat(library).hasToString("XiniLanguage[xini, library]");
        assertThat(XiniLanguage.xini(library.options())).hasToString("XiniLanguage[xini]");
        assertThat(XiniLanguage.versionMinor()).isEqualTo(1);
        assertThat(library.parse(SourceUnit.standalone(SourceText.of("a.xini", FILE))).hasErrors()).isFalse();
    }

    /**
     * Parses one library item and wraps its first matching node.
     *
     * @param <V> requested view type
     * @param item declaration source
     * @param type view descriptor
     * @return first matching view
     */
    @NotNull
    private static <V extends AstView> V view(@NotNull final String item, @NotNull final ViewType<V> type) {
        return find(ScriptParseSupport.library("script { " + item + " }"), type);
    }

    /**
     * Wraps the first matching node of a completed parse.
     *
     * @param <V> requested view type
     * @param parsed completed parse
     * @param type view descriptor
     * @return first matching view
     */
    @NotNull
    private static <V extends AstView> V find(@NotNull final ScriptParseSupport.Parsed parsed,
                                              @NotNull final ViewType<V> type) {
        for (final SyntaxNode node : parsed.tree().root().descendants()) {
            if (type.accepts(node.kind())) {
                return type.cast(node);
            }
        }
        throw new AssertionError("the tree has no node of the requested view type");
    }
}
