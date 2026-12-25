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

package de.splatgames.aether.xini.script.type;

import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies query-driven type lowering, nominal identity, and finite-value checks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeTableQueryTest {
    @Test
    @DisplayName("type table lowers declarations aliases signatures and recursion")
    void lowersDeclarationTypes() {
        final String text = """
                #xini 1
                #module app.main
                #scripts allow
                unit Ticks { t = 1 }
                script {
                  struct A { b: B }
                  struct B { a: A }
                  struct W { a: A }
                  struct Safe { next: Safe? }
                  struct T { kids: List<T> }
                  struct Timed { delay: Ticks }
                  enum E { X(E) }
                  enum L { Nil, Cons(int, L) }
                  type Alias = Safe;
                  type Collection = List<int>;
                  type Bad = List<int, int>;
                  const C: Alias = 1;
                  fn make(x: Alias) -> Safe = x;
                  extern fn host(x: int) -> string;
                  impl Safe { fn method(self, x: int) -> string = ""; }
                }
                """;
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", text);
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ScriptItems items = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file);
        final TypeTable table = load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key());
        final XiniSymbol.Item safe = Objects.requireNonNull(items.find("Safe", XiniNamespace.TYPE), "Safe").symbol();
        final XiniSymbol.Item list = Objects.requireNonNull(items.find("L", XiniNamespace.TYPE), "L").symbol();
        final XiniSymbol.Item alias = Objects.requireNonNull(items.find("Alias", XiniNamespace.TYPE), "Alias").symbol();
        final XiniSymbol.Item function = Objects.requireNonNull(items.find("make", XiniNamespace.VALUE), "make")
                .symbol();
        final XiniSymbol.Item external = Objects.requireNonNull(items.find("host", XiniNamespace.EXTERN), "host")
                .symbol();
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.TYPE_TABLE, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(table.struct(safe)).isNotNull(),
                () -> assertThat(table.alias(alias)).isEqualTo(CheckType.declared(safe)),
                () -> assertThat(table.typeOf(alias)).isEqualTo(CheckType.declared(safe)),
                () -> assertThat(table.members(CheckType.declared(safe))).hasSize(1),
                () -> assertThat(table.isPlainEnum(CheckType.declared(list))).isFalse(),
                () -> assertThat(table.signature(function).parameterTypes())
                        .containsExactly(CheckType.declared(safe)),
                () -> assertThat(table.signature(external).parameterTypes()).containsExactly(CheckType.INT),
                () -> assertThat(table.signature(external).result()).isEqualTo(CheckType.STRING),
                () -> assertThat(table.methods(safe)).singleElement()
                        .satisfies(method -> assertThat(method.signature().parameterTypes())
                                .containsExactly(CheckType.declared(safe), CheckType.INT)),
                () -> assertThat(table.resolver(load.key().root()).resolve("Safe").name()).isEqualTo("Safe"),
                () -> assertThat(table.resolver(load.key().root()).resolve("Alias").name()).isEqualTo("Safe"),
                () -> assertThat(table.resolver(load.key().root()).resolve("Collection")).isNull(),
                () -> assertThat(table.resolver(load.key().root()).resolve("Ticks")).isNull(),
                () -> assertThat(table.resolver(load.key().root()).enumVariants("L"))
                        .containsExactly("Nil"),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI2305").containsOnlyOnce("XINI2305").doesNotContain("XINI2202"),
                () -> assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI2319"))
                        .extracting(diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly("type `A` contains itself and has no finite value",
                                "type `B` contains itself and has no finite value",
                                "type `E` contains itself and has no finite value"));
    }

    @Test
    @DisplayName("qualified aliases preserve same-spelling declaration identity across modules")
    void preservesNominalIdentityAcrossModules() {
        final ScriptLoads.Load load = ScriptLoads.files(Map.of(
                "app.xini", """
                        #xini 1
                        #module app.main
                        #scripts allow
                        #include 'a.xini'
                        #include 'b.xini'
                        script {
                          type FromA = app.a::Thing;
                          type FromB = app.b::Thing;
                        }
                        """,
                "a.xini", "#xini 1\n#module app.a\n#scripts allow\nscript { pub struct Thing {} }\n",
                "b.xini", "#xini 1\n#module app.b\n#scripts allow\nscript { pub struct Thing {} }\n"), "app.xini");
        final TypeTable table = load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key());
        final FileKey appFile = new FileKey(load.key(), load.key().root());
        final ScriptItems appItems = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, appFile);
        final XiniSymbol.Item fromA = Objects.requireNonNull(appItems.find("FromA", XiniNamespace.TYPE), "FromA")
                .symbol();
        final XiniSymbol.Item fromB = Objects.requireNonNull(appItems.find("FromB", XiniNamespace.TYPE), "FromB")
                .symbol();
        final CheckType aType = table.alias(fromA);
        final CheckType bType = table.alias(fromB);

        assertAll(
                () -> assertThat(aType.name()).isEqualTo("Thing"),
                () -> assertThat(bType.name()).isEqualTo("Thing"),
                () -> assertThat(aType).isNotEqualTo(bType),
                () -> assertThat(aType.declaration().file()).isEqualTo(ResourceId.parse("mem:/a.xini")),
                () -> assertThat(bType.declaration().file()).isEqualTo(ResourceId.parse("mem:/b.xini")),
                () -> assertThat(table.resolver(load.key().root()).resolve("FromA")).isNull(),
                () -> assertThat(table.resolver(load.key().root()).resolve("Thing")).isNull(),
                () -> assertThat(table.resolver(load.key().root()).resolve("List")).isNull(),
                () -> assertThat(table.resolver(ResourceId.parse("mem:/a.xini")).resolve("Thing").name())
                        .isEqualTo("Thing"));
    }

    @Test
    @DisplayName("model resolver does not expose aliases to imported enumerations")
    void doesNotExposeImportedEnumAliasesToTheModelResolver() {
        final ScriptLoads.Load load = ScriptLoads.files(Map.of(
                "app.xini", """
                        #xini 1
                        #module app.main
                        #scripts allow
                        #include 'base.xini'
                        script {
                          use app.base::Mode as BaseMode;
                          enum Mode { A, B }
                          type Alias = BaseMode;
                        }
                        """,
                "base.xini", """
                        #xini 1
                        #module app.base
                        #scripts allow
                        script { pub enum Mode { C, D } }
                        """), "app.xini");
        final TypeTable table = load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key());

        assertAll(
                () -> assertThat(table.resolver(load.key().root()).resolve("Alias")).isNull(),
                () -> assertThat(table.resolver(load.key().root()).enumVariants("Mode")).containsExactly("A", "B"));
    }

    @Test
    @DisplayName("wrong implementation targets and private public-signature types are diagnosed")
    void diagnosesImplementationTargetsAndPublicSignatures() {
        final String text = """
                #xini 1
                #module app.main
                #scripts allow
                unit Ticks { t = 1 }
                script {
                  const Count: int = 1;
                  struct Hidden {}
                  type HiddenAlias = int;
                  pub struct Public { direct: Hidden, alias: HiddenAlias, nested: List<Hidden> }
                  impl Count {}
                  impl int {}
                  impl List {}
                  impl Ticks {}
                  impl HiddenAlias {}
                  impl Nope {}
                }
                """;
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", text);
        load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.TYPE_TABLE, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI2204"))
                        .extracting(diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly("`Hidden` is private to `app.main`",
                                "`HiddenAlias` is private to `app.main`",
                                "`Hidden` is private to `app.main`"),
                () -> assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI2204"))
                        .extracting(diagnostic -> diagnostic.anchorSpan().start())
                        .containsExactly(text.indexOf("Hidden, alias"), text.indexOf("HiddenAlias, nested"),
                                text.indexOf("Hidden>")),
                () -> assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI2208"))
                        .hasSize(5),
                () -> assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI2202"))
                        .singleElement().satisfies(diagnostic -> assertThat(diagnostic.message().toPlainString())
                                .isEqualTo("unknown type `Nope`")));
    }

    @Test
    @DisplayName("an unknown type names only a type that a change of the name is offered for")
    void unknownTypeSuggestsWhatItOffers() {
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", """
                #xini 1
                #scripts allow
                script {
                  struct Q { p: P }
                  struct Point { x: int }
                  struct Line { from: Piont }
                }
                """);
        load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key());
        final var unknown = load.evaluator().accumulated(XiniScriptQueries.TYPE_TABLE, load.key(),
                        Accumulator.DIAGNOSTICS).stream()
                .filter(diagnostic -> diagnostic.code().id().equals("XINI2202")).toList();

        assertThat(unknown).extracting(diagnostic -> diagnostic.message().toPlainString() + " | "
                        + diagnostic.notes().stream().map(note -> note.message().toPlainString()).toList() + " | "
                        + diagnostic.suggestions().size())
                .containsExactly("unknown type `P` | [] | 0", "unknown type `Piont` | [did you mean `Point`?] | 1");
    }

    @Test
    @DisplayName("inherent methods may use private helper types on public owners")
    void permitsPrivateTypesInInherentMethodSignatures() {
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", """
                #xini 1
                #module app.main
                #scripts allow
                script {
                  pub struct Public {}
                  struct Hidden {}
                  impl Public { fn helper(self, hidden: Hidden) -> int = 1; }
                }
                """);
        load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.TYPE_TABLE, load.key(), Accumulator.DIAGNOSTICS);

        assertThat(diagnostics).noneMatch(diagnostic -> diagnostic.code().id().equals("XINI2204"));
    }

    @Test
    @DisplayName("public aliases are valid written types in later public signatures")
    void acceptsPublicAliasesOfPrivateTypesInPublicSignatures() {
        final String text = """
                #xini 1
                #module app.main
                #scripts allow
                script {
                  struct Hidden {}
                  pub type Alias = Hidden;
                  pub struct Public { value: Alias }
                  pub fn value(value: Alias) -> int = 1
                }
                """;
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", text);
        load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.TYPE_TABLE, load.key(), Accumulator.DIAGNOSTICS);

        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI2204"))
                .extracting(diagnostic -> diagnostic.anchorSpan().start())
                .containsExactly(text.indexOf("Hidden;"));
    }

    @Test
    @DisplayName("reserved qualifiers cannot name a type from a named file")
    void rejectsReservedTypeQualifiers() {
        final ScriptLoads.Load load = ScriptLoads.files(Map.of(
                "app.xini", """
                        #xini 1
                        #scripts allow
                        #include 'host.xini'
                        script { struct Local { value: host::Thing } }
                        """,
                "host.xini", """
                        #xini 1
                        #module host
                        #scripts allow
                        script { pub struct Thing {} }
                        """), "app.xini");
        load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.TYPE_TABLE, load.key(), Accumulator.DIAGNOSTICS);

        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI2513"))
                .hasSize(1);
    }

    @Test
    @DisplayName("duplicate fields and variants retain only their first declaration")
    void rejectsDuplicateTypeMembers() {
        final String text = """
                #xini 1
                #module app.main
                #scripts allow
                script {
                  struct S { a: int, a: string }
                  enum E { A, A(int), B { x: int, x: string } }
                }
                """;
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", text);
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ScriptItems items = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file);
        final TypeTable table = load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key());
        final XiniSymbol.Item struct = Objects.requireNonNull(items.find("S", XiniNamespace.TYPE), "S").symbol();
        final XiniSymbol.Item enumeration = Objects.requireNonNull(items.find("E", XiniNamespace.TYPE), "E").symbol();
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.TYPE_TABLE, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(table.struct(struct).fields()).extracting(TypeTable.Field::name)
                        .containsExactly("a"),
                () -> assertThat(table.enumType(enumeration).variants()).extracting(TypeTable.Variant::name)
                        .containsExactly("A", "B"),
                () -> assertThat(table.enumType(enumeration).variants().get(1).fields())
                        .extracting(TypeTable.Field::name).containsExactly("x"),
                () -> assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI2203"))
                        .hasSize(3));
    }

    @Test
    @DisplayName("implementation method names are unique across fields and blocks")
    void rejectsDuplicateImplementationMethods() {
        final String text = """
                #xini 1
                #module app.main
                #scripts allow
                script {
                  struct Endpoint { host: string }
                  impl Endpoint {
                    fn host(self) -> string = "";
                    fn local(self) -> int = 1;
                  }
                  impl Endpoint {
                    fn local(self) -> int = 2;
                    fn ok() -> int = 3;
                  }
                }
                """;
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", text);
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ScriptItems items = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file);
        final TypeTable table = load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key());
        final XiniSymbol.Item endpoint = Objects.requireNonNull(items.find("Endpoint", XiniNamespace.TYPE),
                "Endpoint").symbol();
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.TYPE_TABLE, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(table.methods(endpoint)).extracting(TypeTable.MethodType::name)
                        .containsExactly("local", "ok"),
                () -> assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI2203"))
                        .hasSize(2));
    }

    @Test
    @DisplayName("an imported type cannot receive an implementation in the importing file")
    void rejectsImportedImplementationTarget() {
        final ScriptLoads.Load load = ScriptLoads.files(Map.of(
                "app.xini", """
                        #xini 1
                        #module app.main
                        #scripts allow
                        #include 'base.xini'
                        script { use app.base::E; impl E {} }
                        """,
                "base.xini", """
                        #xini 1
                        #module app.base
                        #scripts allow
                        script { pub enum E { A } }
                        """), "app.xini");
        load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.TYPE_TABLE, load.key(), Accumulator.DIAGNOSTICS);

        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI2208"))
                .singleElement().satisfies(diagnostic -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("expected a struct or enum of this module, found imported type `E`"));
    }

    @Test
    @DisplayName("a rejected equal symbol cannot replace accepted declaration facts")
    void keepsAcceptedFactsWhenAnEqualDuplicateIsRejected() {
        final String text = """
                #xini 1
                #module app.main
                #scripts allow
                script {
                  struct Hidden {}
                  pub struct Recursive { next: Recursive, hidden: Hidden }
                  struct Recursive {}
                }
                """;
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", text);
        load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.TYPE_TABLE, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI2203"))
                        .singleElement(),
                () -> assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI2204"))
                        .singleElement().satisfies(diagnostic -> assertThat(diagnostic.message().toPlainString())
                                .isEqualTo("`Hidden` is private to `app.main`")),
                () -> assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI2319"))
                        .singleElement().satisfies(diagnostic -> assertThat(diagnostic.anchorSpan().start())
                                .isEqualTo(text.indexOf("Recursive { next"))));
    }

    @Test
    @DisplayName("an unnamed public item is not checked as an exported signature")
    void skipsPublicSignatureCheckWithoutAModule() {
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", """
                #xini 1
                #scripts allow
                script { struct Hidden {} pub struct Public { hidden: Hidden } }
                """);
        load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.TYPE_TABLE, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI2812"))
                        .singleElement(),
                () -> assertThat(diagnostics).noneMatch(diagnostic -> diagnostic.code().id().equals("XINI2204")));
    }

    @Test
    @DisplayName("type arity and direct nested optional checks poison only malformed declarations")
    void diagnosesTypeArityAndNestedOptionals() {
        final String text = """
                #xini 1
                #module app.main
                #scripts allow
                script {
                  struct Endpoint {}
                  const Generic: Endpoint<int> = 1;
                  const Nested: int?? = 1;
                  const Parenthesized: (int?)? = 1;
                  const WrongKind: Parenthesized = 1;
                }
                """;
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", text);
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ScriptItems items = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file);
        final TypeTable table = load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key());
        final XiniSymbol.Item generic = Objects.requireNonNull(items.find("Generic", XiniNamespace.VALUE), "Generic")
                .symbol();
        final XiniSymbol.Item nested = Objects.requireNonNull(items.find("Nested", XiniNamespace.VALUE), "Nested")
                .symbol();
        final XiniSymbol.Item parenthesized = Objects.requireNonNull(
                items.find("Parenthesized", XiniNamespace.VALUE), "Parenthesized").symbol();
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.TYPE_TABLE, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(table.constantType(generic)).isEqualTo(CheckType.ERROR),
                () -> assertThat(table.constantType(nested)).isEqualTo(CheckType.ERROR),
                () -> assertThat(table.constantType(parenthesized))
                        .isEqualTo(CheckType.optionalOf(CheckType.optionalOf(CheckType.INT))),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI2305", "XINI2320", "XINI2208"));
    }

    @Test
    @DisplayName("an unknown optional base does not produce a nested-optional cascade")
    void avoidsNestedOptionalCascadeAfterUnknownType() {
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", """
                #xini 1
                #module app.main
                #scripts allow
                script { const Broken: Nope?? = 1; }
                """);
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ScriptItems items = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file);
        final TypeTable table = load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key());
        final XiniSymbol.Item broken = Objects.requireNonNull(items.find("Broken", XiniNamespace.VALUE), "Broken")
                .symbol();
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.TYPE_TABLE, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(table.constantType(broken)).isEqualTo(CheckType.ERROR),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI2202"));
    }

    @Test
    @Timeout(60)
    @DisplayName("checker terms beyond the size limit become poison declarations")
    void poisonsOversizedLoweredTypes() {
        final StringBuilder type = new StringBuilder("(");
        for (int index = 0; index <= CheckType.MAX_SIZE; index++) {
            if (index > 0) {
                type.append(", ");
            }
            type.append("int");
        }
        type.append(')');
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", "#xini 1\n#module app.main\n#scripts allow\n"
                + "script { const Oversized: " + type + " = 1; }\n");
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ScriptItems items = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file);
        final TypeTable table = load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key());
        final XiniSymbol.Item oversized = Objects.requireNonNull(items.find("Oversized", XiniNamespace.VALUE),
                "Oversized").symbol();
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.TYPE_TABLE, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(table.constantType(oversized)).isEqualTo(CheckType.ERROR),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI2300"));
    }

    @Test
    @DisplayName("oversized alias expansion emits one structural-limit diagnostic")
    void diagnosesOversizedAliasExpansion() {
        final StringBuilder declarations = new StringBuilder("type T0 = (int, int);\n");
        for (int index = 1; index <= 16; index++) {
            declarations.append("type T").append(index).append(" = (T").append(index - 1).append(", T")
                    .append(index - 1).append(");\n");
        }
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", "#xini 1\n#module app.main\n#scripts allow\n"
                + "script {\n" + declarations + "const X: T16 = 1; struct W { w: T16 } }\n");
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ScriptItems items = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file);
        final TypeTable table = load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key());
        final XiniSymbol.Item oversized = Objects.requireNonNull(items.find("T15", XiniNamespace.TYPE), "T15")
                .symbol();
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.TYPE_TABLE, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(table.alias(oversized)).isEqualTo(CheckType.ERROR),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI2300"));
    }

    @Test
    @Timeout(60)
    @DisplayName("large local type batches resolve through an indexed model resolver")
    void resolvesLargeLocalTypeBatches() {
        final int count = 10_000;
        final StringBuilder declarations = new StringBuilder();
        for (int index = 0; index < count; index++) {
            declarations.append("struct Type").append(index).append(" {}\n");
        }
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", "#xini 1\n#module app.main\n#scripts allow\n"
                + "script {\n" + declarations + "}\n");
        final TypeTable table = load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key());
        final var resolver = table.resolver(load.key().root());

        for (int index = 0; index < count; index++) {
            assertThat(resolver.resolve("Type" + index)).isNotNull();
        }
    }

    @Test
    @DisplayName("recovered alias and constant annotations remain represented as poison")
    void poisonsRecoveredDeclarationTypes() {
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", """
                #xini 1
                #module app.main
                #scripts allow
                script { type Missing = ; const MissingType: = ; }
                """);
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ScriptItems items = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file);
        final TypeTable table = load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key());
        final XiniSymbol.Item alias = Objects.requireNonNull(items.find("Missing", XiniNamespace.TYPE), "Missing")
                .symbol();
        final XiniSymbol.Item constant = Objects.requireNonNull(
                items.find("MissingType", XiniNamespace.VALUE), "MissingType").symbol();

        assertAll(
                () -> assertThat(table.alias(alias)).isEqualTo(CheckType.ERROR),
                () -> assertThat(table.constantType(constant)).isEqualTo(CheckType.ERROR));
    }

    @Test
    @DisplayName("direct and mutual alias cycles lower to poison without throwing")
    void poisonsAliasCycles() {
        final String text = """
                #xini 1
                #module app.main
                #scripts allow
                script {
                  type A = B;
                  type B = A;
                  type L = List<L>;
                }
                """;
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", text);
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ScriptItems items = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file);
        final TypeTable table = load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.TYPE_TABLE, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(items.declarations()).hasSize(3),
                () -> assertThat(items.declarations()).allSatisfy(declaration ->
                        assertThat(table.alias(declaration.symbol())).isEqualTo(CheckType.ERROR)),
                () -> assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI2319"))
                        .hasSize(3));
    }
}
