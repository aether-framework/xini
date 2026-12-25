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


package de.splatgames.aether.xini.script.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import de.splatgames.aether.xini.script.type.ExternBindings;
import de.splatgames.aether.xini.script.type.ExternDeclarations;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostGrants;
import de.splatgames.aether.xini.script.type.HostSignature;
import de.splatgames.aether.xini.script.type.HostSignatures;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Verifies which host functions and capabilities a file gets, and what is reported where it does not get them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExternBindingsTest {

    /**
     * Resource name of the root file.
     */
    private static final String ROOT = "app.xini";
    /**
     * Header of a file whose script runs.
     */
    private static final String ALLOW = "#xini 1\n#scripts allow\n";

    @ParameterizedTest(name = "{0}")
    @MethodSource("matchingSignatures")
    @DisplayName("a registration binds when it names the declared types")
    void bindsEqualSignatures(@NotNull final String parameter, @Nullable final String result,
                              @NotNull final XiniType registeredParameter,
                              @NotNull final FunctionResultType registeredResult) {
        final String root = """
                #xini 1
                #module app.main
                #scripts allow
                #include 'base.xini'
                unit Ticks { tk = 1 }
                script {
                  use app.base::Shared;
                  enum Color { Red, Green }
                  struct Endpoint { port: int }
                  type Port = int;
                  type Maybe = string?;
                  type Place = Endpoint;
                  extern fn call(value: %s)%s;
                }
                """.formatted(parameter, result == null ? "" : " -> " + result);
        final String base = """
                #xini 1
                #module app.base
                #scripts allow
                script { pub struct Shared { port: int } }
                """;
        final Outcome outcome = run(Map.of(ROOT, root, "base.xini", base),
                functions(HostSignature.of("call", registeredResult, registeredParameter)));

        assertThat(outcome.messages()).isEmpty();
        assertThat(outcome.bindings().functions(outcome.root())).hasSize(1);
        final ExternBindings.Function bound = outcome.bindings().functions(outcome.root()).getFirst();
        assertThat(bound.item().name().text()).isEqualTo("call");
        assertThat(bound.isVolatile()).isFalse();
        assertThat(outcome.bindings().function(bound.item())).isSameAs(bound);
    }

    /**
     * Supplies one row for each class of type that crosses the host boundary.
     *
     * @return declared parameter, declared result, registered parameter and registered result
     */
    @NotNull
    static Stream<Arguments> matchingSignatures() {
        final FunctionResultType unit = FunctionResultType.unit();
        return Stream.of(
                row("int", "long", XiniType.INT, FunctionResultType.of(XiniType.LONG)),
                row("offsetdatetime", "i32", XiniType.OFFSET_DATETIME, FunctionResultType.of(XiniType.INT)),
                row("List<int>", "List<List<string>>", XiniType.listOf(XiniType.INT),
                        FunctionResultType.of(XiniType.listOf(XiniType.listOf(XiniType.STRING)))),
                row("Map<string, int>", "Map<string, Endpoint>", XiniType.mapOf(XiniType.INT),
                        FunctionResultType.of(XiniType.mapOf(XiniType.named("Endpoint")))),
                row("int?", "List<int>?", XiniType.INT.optional(),
                        FunctionResultType.of(XiniType.listOf(XiniType.INT).optional())),
                row("int", null, XiniType.INT, unit),
                row("int", "()", XiniType.INT, unit),
                row("int", "Result<int, string>", XiniType.INT,
                        FunctionResultType.resultOf(XiniType.INT, XiniType.STRING)),
                row("int", "Result<(), Color>", XiniType.INT,
                        FunctionResultType.unitResultOf(XiniType.named("Color"))),
                row("Color", "Color?", XiniType.named("Color"),
                        FunctionResultType.of(XiniType.named("Color").optional())),
                row("Endpoint", "Endpoint", XiniType.named("Endpoint"),
                        FunctionResultType.of(XiniType.named("Endpoint"))),
                row("Port", "int", XiniType.INT, FunctionResultType.of(XiniType.named("Port"))),
                row("Maybe", "Maybe", XiniType.STRING.optional(), FunctionResultType.of(XiniType.named("Maybe"))),
                row("Place", "Endpoint", XiniType.named("Endpoint"), FunctionResultType.of(XiniType.named("Place"))),
                row("Shared", "List<Shared>", XiniType.named("Shared"),
                        FunctionResultType.of(XiniType.listOf(XiniType.named("Shared")))),
                row("Ticks", "Ticks?", XiniType.named("Ticks"),
                        FunctionResultType.of(XiniType.named("Ticks").optional())));
    }

    /**
     * Creates one row of {@link #matchingSignatures()}.
     *
     * @param parameter declared parameter type
     * @param result declared result type, or {@code null} when none is written
     * @param registeredParameter registered parameter type
     * @param registeredResult registered result type
     * @return arguments of one test run
     */
    @NotNull
    private static Arguments row(@NotNull final String parameter,
                                                                   @Nullable final String result,
                                                                   @NotNull final XiniType registeredParameter,
                                                                   @NotNull final FunctionResultType registeredResult) {
        return Arguments.of(parameter, result, registeredParameter,
                registeredResult);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("quantityRegistrations")
    @DisplayName("extern-own, extern-imported, extern-deny: a quantity type matches its name and its structure")
    void bindsQuantityTypes(@NotNull final String label, @NotNull final String mode, @NotNull final String script,
                            @NotNull final XiniType registered) {
        final Outcome outcome = run(quantityFiles(mode, script),
                functions(HostSignature.of("f", FunctionResultType.of(registered), registered)));

        assertThat(outcome.messages()).as(label).isEmpty();
        assertThat(outcome.bindings().functions(outcome.root())).singleElement()
                .satisfies(bound -> assertThat(bound.item().name().text()).isEqualTo("f"));
    }

    /**
     * Supplies a declaration of {@code f} over a quantity type and a registration that matches it.
     *
     * @return label with the case id, mode of the base file, script items of the root and registered type
     */
    @NotNull
    static Stream<Arguments> quantityRegistrations() {
        final XiniType own = XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("tk", 1), XiniUnit.of("sec", 20)));
        final XiniType base = XiniType.quantity("Ticks", XiniType.LONG, List.of(XiniUnit.of("t", 1)));
        return Stream.of(
                Arguments.of("extern-own: by name", "allow", "extern fn f(t: Ticks) -> Ticks;",
                        XiniType.named("Ticks")),
                Arguments.of("extern-own: by structure", "allow", "extern fn f(t: Ticks) -> Ticks;", own),
                Arguments.of("extern-imported: by name", "allow",
                        "use app.base::Ticks as BT; extern fn f(t: BT) -> BT;", XiniType.named("BT")),
                Arguments.of("extern-imported: renamed by name", "text",
                        "use app.base::Ticks as GT; extern fn f(t: GT) -> GT;", XiniType.named("GT")),
                Arguments.of("extern-imported: renamed by structure", "allow",
                        "use app.base::Ticks as GT; extern fn f(t: GT) -> GT;", base),
                Arguments.of("extern-imported: qualified by structure", "allow",
                        "extern fn f(t: app.base::Ticks) -> app.base::Ticks;", base),
                Arguments.of("extern-deny: by name", "deny",
                        "use app.base::Ticks as GT; extern fn f(t: GT) -> GT;", XiniType.named("GT")),
                Arguments.of("extern-deny: by structure", "deny",
                        "use app.base::Ticks as GT; extern fn f(t: GT) -> GT;", base));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("quantityDifferences")
    @DisplayName("extern-mismatch: another quantity type is a difference, and the note says which type is meant")
    void reportsQuantityDifferences(@NotNull final String label, @NotNull final String script,
                                    @NotNull final XiniType registered, @NotNull final String message,
                                    @NotNull final List<String> notes) {
        final Outcome outcome = run(quantityFiles("allow", script),
                functions(HostSignature.of("f", FunctionResultType.of(XiniType.named("Ticks")), registered)));

        assertThat(outcome.messages()).as(label).containsExactly("XINI2612 host function `f`: " + message);
        assertThat(outcome.notes()).as(label).isEqualTo(notes);
        assertNothingBound(outcome);
    }

    /**
     * Supplies a declaration of {@code f} over a quantity type and a registration that differs from it.
     *
     * @return label with the case id, script items of the root, registered parameter, message and notes
     */
    @NotNull
    static Stream<Arguments> quantityDifferences() {
        final String end = "; a type name of the host means the type of that name in this file";
        return Stream.of(
                Arguments.of("extern-mismatch: another own quantity type", "extern fn f(t: Ticks) -> Ticks;",
                        XiniType.named("Health"), "declared `fn(Ticks) -> Ticks`, registered `fn(Health) -> Ticks`",
                        List.of()),
                Arguments.of("extern-mismatch: an unknown name", "extern fn f(t: Ticks) -> Ticks;",
                        XiniType.named("Mana"), "declared `fn(Ticks) -> Ticks`, registered `fn(Mana) -> Ticks`",
                        List.of()),
                Arguments.of("extern-mismatch: a structure with other units", "extern fn f(t: Ticks) -> Ticks;",
                        XiniType.quantity("Ticks", XiniType.LONG, List.of(XiniUnit.of("tk", 1))),
                        "declared `fn(Ticks) -> Ticks`, registered `fn(Ticks) -> Ticks`",
                        List.of("the declaration uses the quantity type `Ticks` with other units" + end)),
                Arguments.of("extern-mismatch: a structure for a struct of that name",
                        "struct Mana { v: int } extern fn f(t: Mana) -> Ticks;",
                        XiniType.quantity("Mana", XiniType.LONG, List.of(XiniUnit.of("mp", 1))),
                        "declared `fn(Mana) -> Ticks`, registered `fn(Mana) -> Ticks`",
                        List.of("the declaration uses `Mana` of this file" + end)),
                Arguments.of("extern-mismatch: the own name for an imported type",
                        "extern fn f(t: app.base::Ticks) -> Ticks;", XiniType.named("Ticks"),
                        "declared `fn(Ticks) -> Ticks`, registered `fn(Ticks) -> Ticks`",
                        List.of("the declaration uses `Ticks` of module `app.base`" + end)));
    }

    /**
     * Writes a root file that declares {@code Ticks} and {@code Health} and includes a base file of module
     * {@code app.base} with another public {@code Ticks}.
     *
     * @param mode script mode of the base file
     * @param script script items of the root file
     * @return sources by name
     */
    @NotNull
    private static Map<String, String> quantityFiles(@NotNull final String mode, @NotNull final String script) {
        return Map.of(ROOT, """
                #xini 1
                #module app.main
                #scripts allow
                #include 'base.xini'
                unit Ticks: long { tk = 1, sec = 20tk }
                unit Health: int { hp = 1 }
                script { %s }
                """.formatted(script), "base.xini", """
                #xini 1
                #module app.base
                #scripts %s
                pub unit Ticks: long { t = 1 }
                """.formatted(mode));
    }

    @Test
    @DisplayName("without a grant every declaration is one error and nothing is bound")
    void silenceIsDeny() {
        final String text = ALLOW + """
                script {
                  extern fn load() -> int;
                  extern clock;
                  extern random;
                  extern env("HOME");
                }
                """;
        final Outcome silent = run(Map.of(ROOT, text), null);
        final Outcome none = run(Map.of(ROOT, text), HostGrants.NONE);

        assertThat(silent.messages()).containsExactlyInAnyOrder(
                "XINI2611 no host function `load` is registered",
                "XINI2613 capability `clock` is not granted to this file",
                "XINI2613 capability `random` is not granted to this file",
                "XINI2613 capability `env(\"HOME\")` is not granted to this file");
        assertNothingBound(silent);
        assertThat(none.messages()).isEqualTo(silent.messages());
        assertThat(none.bindings()).isEqualTo(silent.bindings());
    }

    @Test
    @DisplayName("a grant that differs in case grants nothing")
    void comparesNamesExactly() {
        final String text = ALLOW + """
                script {
                  extern fn load() -> int;
                  extern env("Home");
                }
                """;
        final HostGrants grants = functions(HostSignature.of("Load", FunctionResultType.of(XiniType.INT)))
                .withVariables(List.of("HOME", "home"));

        final Outcome outcome = run(Map.of(ROOT, text), grants);

        assertThat(outcome.ids()).containsExactlyInAnyOrder("XINI2611", "XINI2613");
        assertNothingBound(outcome);
    }

    @ParameterizedTest(name = "extern {0}")
    @ValueSource(strings = {"Clock", "RANDOM"})
    @DisplayName("a capability that differs in case is no request")
    void capabilityNamesAreExact(@NotNull final String name) {
        final Outcome outcome = run(Map.of(ROOT, ALLOW + "script {\n  extern " + name + ";\n}\n"), everything());

        assertNothingBound(outcome);
        assertThat(outcome.declarations(ROOT).clock()).isNull();
        assertThat(outcome.declarations(ROOT).random()).isNull();
    }

    @Test
    @DisplayName("each grant binds its own declaration and no other")
    void grantsAreIndependent() {
        final String text = ALLOW + """
                script {
                  extern fn load() -> int;
                  extern clock;
                  extern random;
                  extern env("A", "B");
                }
                """;
        final Outcome clock = run(Map.of(ROOT, text), HostGrants.NONE.withClock());
        final Outcome random = run(Map.of(ROOT, text), HostGrants.NONE.withRandom());
        final Outcome variable = run(Map.of(ROOT, text), HostGrants.NONE.withVariables(Set.of("B")));

        assertThat(clock.bindings().hasClock(clock.root())).isTrue();
        assertThat(clock.bindings().hasRandom(clock.root())).isFalse();
        assertThat(clock.ids()).containsExactlyInAnyOrder("XINI2611", "XINI2613", "XINI2613", "XINI2613");
        assertThat(random.bindings().hasRandom(random.root())).isTrue();
        assertThat(random.bindings().hasClock(random.root())).isFalse();
        assertThat(variable.bindings().variables(variable.root())).containsExactly("B");
        assertThat(variable.messages()).contains("XINI2613 capability `env(\"A\")` is not granted to this file")
                .doesNotContain("XINI2613 capability `env(\"B\")` is not granted to this file");
    }

    @Test
    @DisplayName("a file that declares nothing gets nothing and reports nothing although everything is granted")
    void unusedGrantsAreSilent() {
        final Outcome outcome = run(Map.of(ROOT, ALLOW + "script { fn one() -> int { 1 } }\n"), everything());

        assertThat(outcome.messages()).isEmpty();
        assertNothingBound(outcome);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("differences")
    @DisplayName("a registration with another signature is reported with both signatures and binds nothing")
    void reportsDifferences(@NotNull final String declared, @NotNull final HostSignature registered,
                            @NotNull final String message) {
        final Outcome outcome = run(Map.of(ROOT, ALLOW + """
                script {
                  struct Endpoint { port: int }
                  type Maybe = int?;
                  const LIMIT: int = 1;
                  extern fn call%s;
                }
                """.formatted(declared)), functions(registered));

        assertThat(outcome.messages()).containsExactly("XINI2612 host function `call`: " + message);
        assertNothingBound(outcome);
    }

    /**
     * Supplies declarations whose registration differs in one point.
     *
     * @return declaration text after the name, registration and expected message part
     */
    @NotNull
    static Stream<Arguments> differences() {
        final FunctionResultType intResult = FunctionResultType.of(XiniType.INT);
        final FunctionResultType unit = FunctionResultType.unit();
        return Stream.of(
                difference("() -> int", HostSignature.of("call", FunctionResultType.of(XiniType.LONG)),
                        "declared `fn() -> int`, registered `fn() -> long`"),
                difference("(a: int)", HostSignature.of("call", unit, XiniType.INT, XiniType.INT),
                        "declared `fn(int)`, registered `fn(int, int)`"),
                difference("(a: int, b: int)", HostSignature.of("call", unit, XiniType.INT),
                        "declared `fn(int, int)`, registered `fn(int)`"),
                difference("(a: int, b: string)", HostSignature.of("call", unit, XiniType.STRING, XiniType.INT),
                        "declared `fn(int, string)`, registered `fn(string, int)`"),
                difference("() -> int", HostSignature.of("call", FunctionResultType.of(XiniType.INT.optional())),
                        "declared `fn() -> int`, registered `fn() -> int?`"),
                difference("()", HostSignature.of("call", intResult),
                        "declared `fn()`, registered `fn() -> int`"),
                difference("() -> int", HostSignature.of("call", unit),
                        "declared `fn() -> int`, registered `fn()`"),
                difference("() -> Result<int, string>", HostSignature.of("call", intResult),
                        "declared `fn() -> Result<int, string>`, registered `fn() -> int`"),
                difference("() -> int", HostSignature.of("call", FunctionResultType.of(XiniType.named("Nowhere"))),
                        "declared `fn() -> int`, registered `fn() -> Nowhere`"),
                difference("(a: Endpoint)", HostSignature.of("call", unit, XiniType.named("Endpont")),
                        "declared `fn(Endpoint)`, registered `fn(Endpont)`"),
                difference("() -> int", HostSignature.of("call", FunctionResultType.of(XiniType.named("LIMIT"))),
                        "declared `fn() -> int`, registered `fn() -> LIMIT`"),
                difference("() -> int?",
                        HostSignature.of("call", FunctionResultType.of(XiniType.named("Maybe").optional())),
                        "declared `fn() -> int?`, registered `fn() -> Maybe?`"),
                difference("(a: Map<string, int>)", HostSignature.of("call", unit, XiniType.listOf(XiniType.INT)),
                        "declared `fn(Map<string, int>)`, registered `fn(List<int>)`"));
    }

    /**
     * Creates one row of {@link #differences()}.
     *
     * @param declared declaration text after the function name
     * @param registered registered signature
     * @param message expected end of the message
     * @return arguments of one test run
     */
    @NotNull
    private static Arguments difference(@NotNull final String declared,
                                                                          @NotNull final HostSignature registered,
                                                                          @NotNull final String message) {
        return Arguments.of(declared, registered, message);
    }

    @Test
    @DisplayName("a registered name means the type of the file that declares the function")
    void resolvesNamesInTheDeclaringFile() {
        final String script = """
                script {
                  struct Endpoint { port: int }
                  extern fn open(at: Endpoint);
                }
                """;
        final Outcome outcome = run(Map.of(ROOT, ALLOW + "#include 'lib.xini'\n" + script,
                        "lib.xini", ALLOW + script),
                functions(HostSignature.of("open", FunctionResultType.unit(), XiniType.named("Endpoint"))));

        assertThat(outcome.messages()).isEmpty();
        for (final ResourceId file : List.of(outcome.root(), file("lib.xini"))) {
            final ExternBindings.Function bound = outcome.bindings().functions(file).getFirst();
            assertThat(bound.declared().parameterTypes().getFirst().declaration()).isNotNull()
                    .satisfies(item -> assertThat(item.file()).isEqualTo(file));
        }
    }

    @Test
    @DisplayName("equal texts of different types are explained")
    void explainsEqualNames() {
        final Outcome outcome = run(Map.of(ROOT, """
                #xini 1
                #module app.main
                #scripts allow
                #include 'base.xini'
                script {
                  struct Endpoint { port: int }
                  extern fn open(at: app.base::Endpoint);
                }
                """, "base.xini", """
                #xini 1
                #module app.base
                #scripts allow
                script { pub struct Endpoint { port: int } }
                """), functions(HostSignature.of("open", FunctionResultType.unit(), XiniType.named("Endpoint"))));

        assertThat(outcome.messages()).containsExactly(
                "XINI2612 host function `open`: declared `fn(Endpoint)`, registered `fn(Endpoint)`");
        assertThat(outcome.notes()).containsExactly("the declaration uses `Endpoint` of module `app.base`;"
                + " a type name of the host means the type of that name in this file");
        assertNothingBound(outcome);
    }

    /**
     * Gives declarations whose text equals the text of another type, and the note that tells them apart.
     *
     * @return declarations of the root file, registered parameter types, the expected note and the expected help or an
     *     empty text
     */
    @NotNull
    private static Stream<Arguments> hiddenDifferences() {
        final String end = "; a type name of the host means the type of that name in this file";
        final XiniType name = XiniType.named("S");
        return Stream.of(
                Arguments.of("struct S { z: int } extern fn f(x: b::S) -> int;", List.of(name),
                        "the declaration uses `S` of module `b`" + end, ""),
                Arguments.of("extern fn f(x: b::S) -> int;", List.of(name),
                        "the declaration uses `S` of module `b`" + end, "import the type with `use b::S;`"),
                Arguments.of("use b::S as T; extern fn f(x: T) -> int;", List.of(name),
                        "the declaration uses `S` of module `b`" + end, "import the type with `use b::S;`"),
                Arguments.of("struct T { z: int } type S = T; extern fn f(x: b::S) -> int;", List.of(name),
                        "the declaration uses `S` of module `b`" + end, ""),
                Arguments.of("struct S { z: int } extern fn f(x: b::S, y: List<b::S>, z: S) -> int;",
                        List.of(name, XiniType.listOf(name), name),
                        "the declaration uses `S` of module `b`" + end, ""),
                Arguments.of("struct S { z: int } struct U { z: int } extern fn f(x: b::S, y: b::U) -> int;",
                        List.of(name, XiniType.named("U")),
                        "the declaration uses `S` of module `b`, `U` of module `b`" + end, ""));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("hiddenDifferences")
    @DisplayName("two signatures with one text name the module of each type that differs")
    void namesTheModuleOfEqualTexts(@NotNull final String declarations, @NotNull final List<XiniType> registered,
                                    @NotNull final String note, @NotNull final String help) {
        final Outcome outcome = run(Map.of(ROOT, ALLOW + "#include 'b.xini'\nscript { " + declarations + " }\n",
                        "b.xini", ALLOW + "#module b\nscript { pub struct S { a: int } pub struct U { a: int } }\n"),
                functions(HostSignature.of("f", FunctionResultType.of(XiniType.INT),
                        registered.toArray(XiniType[]::new))));

        assertThat(outcome.ids()).containsExactly("XINI2612");
        assertThat(outcome.notes()).isEqualTo(help.isEmpty() ? List.of(note) : List.of(note, help));
        assertNothingBound(outcome);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"extern fn f(x: b::S) -> int;", "use b::S as T; extern fn f(x: T) -> int;"})
    @DisplayName("the import that the help names lets the host's name mean the type")
    void bindsWithTheNamedImport(@NotNull final String declarations) {
        final Outcome outcome = run(Map.of(ROOT, ALLOW + "#include 'b.xini'\nscript { use b::S; " + declarations
                        + " }\n", "b.xini", ALLOW + "#module b\nscript { pub struct S { a: int } }\n"),
                functions(HostSignature.of("f", FunctionResultType.of(XiniType.INT), XiniType.named("S"))));

        assertThat(outcome.messages()).isEmpty();
        assertThat(outcome.bindings().functions(outcome.root())).hasSize(1);
    }

    @Test
    @DisplayName("a note lists five types and counts the others")
    void boundsTheNoteOfEqualTexts() {
        final StringBuilder here = new StringBuilder();
        final StringBuilder there = new StringBuilder();
        final List<String> parameters = new ArrayList<>();
        final List<XiniType> registered = new ArrayList<>();
        for (int index = 0; index < 7; index++) {
            here.append("struct S").append(index).append(" { z: int } ");
            there.append("pub struct S").append(index).append(" { a: int } ");
            parameters.add("p" + index + ": b::S" + index);
            registered.add(XiniType.named("S" + index));
        }
        final Outcome outcome = run(Map.of(ROOT, ALLOW + "#include 'b.xini'\nscript { " + here + "extern fn f("
                        + String.join(", ", parameters) + "); }\n",
                        "b.xini", ALLOW + "#module b\nscript { " + there + "}\n"),
                functions(HostSignature.of("f", FunctionResultType.unit(), registered.toArray(XiniType[]::new))));

        assertThat(outcome.notes()).singleElement().asString()
                .contains("`S0` of module `b`", "`S4` of module `b` and 2 more;").doesNotContain("`S5`");
    }

    @Test
    @DisplayName("a difference behind the end of a cut text is named by its position")
    void namesTheHiddenPosition() {
        final StringBuilder parameters = new StringBuilder();
        final List<XiniType> registered = new ArrayList<>();
        for (int index = 0; index < 1_100; index++) {
            parameters.append("p").append(index).append(": int, ");
            registered.add(XiniType.INT);
        }
        registered.add(XiniType.STRING);
        final Map<String, String> files = Map.of(ROOT, ALLOW + "script { extern fn f(" + parameters
                + "last: long); }\n");

        assertThat(run(files, functions(HostSignature.of("f", FunctionResultType.unit(),
                registered.toArray(XiniType[]::new)))).notes()).containsExactly(
                "the first difference is parameter 1101: declared `long`, registered `string`");
        registered.removeLast();
        registered.add(XiniType.LONG);
        assertThat(run(files, functions(HostSignature.of("f", FunctionResultType.of(XiniType.INT),
                registered.toArray(XiniType[]::new)))).notes()).containsExactly(
                "the first difference is the result: declared `()`, registered `int`");
        registered.removeLast();
        assertThat(run(files, functions(HostSignature.of("f", FunctionResultType.unit(),
                registered.toArray(XiniType[]::new)))).notes()).containsExactly(
                "the declaration has 1101 parameters, the registration has 1100");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "extern fn call(a: Missing);",
        "extern fn call() -> Missing;",
        "extern fn call(a: List<Missing>) -> int;",
        "extern fn call(a: int, a: int);",
        "extern fn call(a);",
        "extern fn call(a: );",
        "extern fn call() -> ;"})
    @DisplayName("a declaration with a broken signature gets no second report and no binding")
    void brokenSignaturesAreReportedOnce(@NotNull final String declaration) {
        for (final HostGrants grants : List.of(HostGrants.NONE,
                functions(HostSignature.of("call", FunctionResultType.unit())))) {
            final Outcome outcome = run(Map.of(ROOT, ALLOW + "script {\n  " + declaration + "\n}\n"), grants);

            assertThat(outcome.messages()).isEmpty();
            assertNothingBound(outcome);
        }
    }

    @Test
    @DisplayName("a repeated name is matched once")
    void duplicatesAreReportedOnce() {
        final Outcome outcome = run(Map.of(ROOT, ALLOW + """
                script {
                  extern fn call() -> int;
                  extern fn call() -> string;
                }
                """), functions(HostSignature.of("call", FunctionResultType.of(XiniType.INT))));

        assertThat(outcome.messages()).isEmpty();
        assertThat(outcome.bindings().functions(outcome.root())).singleElement()
                .satisfies(bound -> assertThat(bound.declared().result().name()).isEqualTo("int"));
        assertThat(outcome.declarations(ROOT).isRejected("call")).isFalse();
    }

    @Test
    @DisplayName("names that clash with a symbol are neither matched nor bound")
    void symbolClashesAreReportedOnce() {
        final Outcome outcome = run(Map.of(ROOT, """
                #xini 1
                #scripts allow
                #define call 1
                #define clock 1
                #define random 1
                script {
                  extern fn call() -> int;
                  extern clock;
                  extern random;
                }
                """), everything());

        assertThat(outcome.messages()).isEmpty();
        assertNothingBound(outcome);
        final ExternDeclarations declarations = outcome.declarations(ROOT);
        assertThat(declarations.isRejected("call")).isTrue();
        assertThat(declarations.clock()).isNotNull();
        assertThat(declarations.random()).isNotNull();
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
        "(a: (int, int)) | (int, int)",
        "(a: List<int?>) | List<int?>",
        "(a: ()) | ()",
        "() -> (int, int) | (int, int)",
        "(a: Result<int, string>) | Result<int, string>"})
    @DisplayName("a type that cannot cross is reported at the type and not matched")
    void refusesTypesThatCannotCross(@NotNull final String signature, @NotNull final String type) {
        final String text = ALLOW + "script {\n  extern fn call" + signature + ";\n}\n";
        final Outcome outcome = run(Map.of(ROOT, text), HostGrants.NONE);

        assertThat(outcome.ids()).containsExactly("XINI2615");
        final int start = outcome.diagnostics().getFirst().anchorSpan().start();
        final int end = outcome.diagnostics().getFirst().anchorSpan().end();
        assertThat(text.substring(start, end)).isEqualTo(type);
        assertNothingBound(outcome);
    }

    @Test
    @DisplayName("every type that cannot cross is reported")
    void refusesEachType() {
        final Outcome outcome = run(Map.of(ROOT, ALLOW
                + "script {\n  extern fn call(a: (int, int), b: int, c: ()) -> (int, int);\n}\n"), HostGrants.NONE);

        assertThat(outcome.ids()).containsExactly("XINI2615", "XINI2615", "XINI2615");
    }

    @Test
    @DisplayName("a capability belongs to the file that declares it")
    void capabilitiesDoNotSpread() {
        final String declaring = "script { extern clock; }\n";
        final String quiet = "script { fn one() -> int { 1 } }\n";
        final Outcome inRoot = run(Map.of(ROOT, ALLOW + "#include 'lib.xini'\n" + declaring,
                "lib.xini", ALLOW + quiet), everything());
        final Outcome inLibrary = run(Map.of(ROOT, ALLOW + "#include 'lib.xini'\n" + quiet,
                "lib.xini", ALLOW + declaring), everything());

        assertThat(inRoot.bindings().hasClock(inRoot.root())).isTrue();
        assertThat(inRoot.bindings().hasClock(file("lib.xini"))).isFalse();
        assertThat(inLibrary.bindings().hasClock(inLibrary.root())).isFalse();
        assertThat(inLibrary.bindings().hasClock(file("lib.xini"))).isTrue();
        assertThat(inLibrary.messages()).isEmpty();
    }

    @Test
    @DisplayName("a missing grant of an included file is reported in that file")
    void reportsInTheIncludedFile() {
        final String library = ALLOW + "script { extern random; }\n";
        final Outcome outcome = run(Map.of(ROOT, ALLOW + "#include 'lib.xini'\n", "lib.xini", library),
                HostGrants.NONE);

        assertThat(outcome.ids()).containsExactly("XINI2613");
        assertThat(outcome.diagnostics().getFirst().anchorSpan())
                .isEqualTo(outcome.declarations("lib.xini").random());
        assertThat(outcome.diagnostics().getFirst().anchorSpan().start()).isEqualTo(library.indexOf("random"));
    }

    @ParameterizedTest(name = "#scripts {0}")
    @ValueSource(strings = {"deny", "text"})
    @DisplayName("a file whose script does not run declares nothing")
    void closedFilesAreSilent(@NotNull final String mode) {
        final Outcome outcome = run(Map.of(ROOT, "#xini 1\n#scripts " + mode
                + "\nscript {\n  extern clock;\n  extern fn call();\n  extern env(\"A\");\n}\n"), everything());

        assertThat(outcome.messages()).isEmpty();
        assertNothingBound(outcome);
        assertThat(outcome.declarations(ROOT)).isEqualTo(ExternDeclarations.EMPTY);
    }

    @Test
    @DisplayName("a host that denies scripts leaves the grants without effect")
    void hostCeilingWins() {
        final ScriptLoads.Load load = ScriptLoads.files(Map.of(ROOT, ALLOW + "script { extern clock; }\n"), ROOT,
                XiniSymbols.platform(), Cancellation.NONE,
                ScriptCeiling.of(ScriptMode.DENY), everything());
        final ExternBindings bindings = load.evaluator().get(XiniScriptQueries.EXTERN_BINDINGS, load.key());

        assertThat(bindings.hasClock(load.key().root())).isFalse();
    }

    @Test
    @DisplayName("volatile is refused at the attribute on everything but a host function")
    void volatileNeedsHostFunction() {
        final String text = ALLOW + """
                script {
                  @volatile @volatile extern fn load() -> int;
                  extern fn steady() -> int;
                  @volatile extern clock;
                  @volatile fn one() -> int { 1 }
                  @volatile struct S { a: int }
                  impl S { @volatile fn read(self) -> int { 1 } }
                }
                """;
        final Outcome outcome = run(Map.of(ROOT, text), everything());
        final List<Diagnostic> found = outcome.ofCode(outcome.declarationDiagnostics(ROOT), "XINI2617");

        assertThat(found).hasSize(4);
        assertThat(found).extracting(diagnostic -> diagnostic.message().toPlainString())
                .containsOnly("`@volatile` applies to `extern fn` only");
        assertThat(found).extracting(diagnostic -> diagnostic.anchorSpan().start())
                .containsExactlyInAnyOrder(text.indexOf("@volatile extern clock"), text.indexOf("@volatile fn one"),
                        text.indexOf("@volatile struct"), text.indexOf("@volatile fn read"));
        assertThat(outcome.declarations(ROOT).isVolatile("load")).isTrue();
        assertThat(outcome.declarations(ROOT).isVolatile("steady")).isFalse();
        assertThat(outcome.declarations(ROOT).isVolatile("one")).isFalse();
    }

    @Test
    @DisplayName("a volatile declaration is bound as volatile")
    void bindsVolatile() {
        final Outcome outcome = run(Map.of(ROOT, ALLOW + "script { @volatile extern fn call(); }\n"), everything());

        assertThat(outcome.bindings().functions(outcome.root())).singleElement()
                .satisfies(bound -> assertThat(bound.isVolatile()).isTrue());
    }

    @Test
    @DisplayName("variable names are decoded, and one name is one request")
    void decodesVariableNames() {
        final Outcome outcome = run(Map.of(ROOT, ALLOW + """
                script {
                  extern env("\\u0041B", "a", "A");
                  extern env("AB", "a");
                }
                """), HostGrants.NONE.withVariables(Set.of("AB", "a", "A")));

        assertThat(outcome.messages()).isEmpty();
        assertThat(outcome.declarations(ROOT).variables()).extracting(ExternDeclarations.Variable::name)
                .containsExactly("AB", "a", "A");
        assertThat(outcome.declarations(ROOT).variables().getFirst().written()).isEqualTo("\"\\u0041B\"");
        assertThat(outcome.bindings().variables(outcome.root())).containsExactlyInAnyOrder("AB", "a", "A");
    }

    @Test
    @DisplayName("a bad escape is reported and drops the name")
    void reportsBadEscapes() {
        final Outcome outcome = run(Map.of(ROOT, ALLOW + "script { extern env(\"A\\qB\", \"C\"); }\n"),
                HostGrants.NONE.withVariables(Set.of("C")));

        assertThat(outcome.messages()).isEmpty();
        assertThat(outcome.declarationDiagnostics(ROOT)).extracting(diagnostic -> diagnostic.code().id())
                .containsExactly("XINI1001");
        assertThat(outcome.declarations(ROOT).variables()).extracting(ExternDeclarations.Variable::name)
                .containsExactly("C");
    }

    @Test
    @DisplayName("names that no host can grant are not granted, and a long name is cut")
    void boundsVariableNames() {
        final Outcome outcome = run(Map.of(ROOT, ALLOW + "script { extern env(\"\", \"A=B\", \"\\0\", \""
                + "x".repeat(61) + "\"); }\n"), everything());

        assertThat(outcome.messages()).containsExactlyInAnyOrder(
                "XINI2613 capability `env(\"\")` is not granted to this file",
                "XINI2613 capability `env(\"A=B\")` is not granted to this file",
                "XINI2613 capability `env(\"\\0\")` is not granted to this file",
                "XINI2613 capability `env(\"" + "x".repeat(59) + "...)` is not granted to this file");
        assertNothingBound(outcome);
    }

    @Test
    @DisplayName("a capability with a syntax error is not reported again")
    void malformedCapabilitiesAreReportedOnce() {
        final Outcome outcome = run(Map.of(ROOT, ALLOW
                + "script {\n  extern clock(1);\n  extern env(1);\n  extern env();\n}\n"), HostGrants.NONE);

        assertThat(outcome.messages()).isEmpty();
        assertNothingBound(outcome);
    }

    @Test
    @DisplayName("a repeated capability is one request")
    void repeatedCapabilitiesAreReportedOnce() {
        final String text = ALLOW + "script {\n  extern clock;\n  extern clock;\n}\n";
        final Outcome outcome = run(Map.of(ROOT, text), HostGrants.NONE);

        assertThat(outcome.ids()).containsExactly("XINI2613");
        assertThat(outcome.diagnostics().getFirst().anchorSpan().start()).isEqualTo(text.indexOf("clock"));
    }

    @Test
    @DisplayName("ten thousand declarations are matched within seconds")
    void matchesManyDeclarations() {
        final StringBuilder text = new StringBuilder(ALLOW).append("script {\n  struct Endpoint { port: int }\n");
        final List<HostSignature> signatures = new ArrayList<>();
        for (int index = 0; index < 10_000; index++) {
            text.append("  extern fn f").append(index).append("(a: Endpoint) -> int;\n");
            signatures.add(HostSignature.of("f" + index, FunctionResultType.of(XiniType.INT),
                    XiniType.named("Endpoint")));
        }
        text.append("}\n");
        final ScriptLoads.Load load = load(Map.of(ROOT, text.toString()),
                HostGrants.NONE.withFunctions(HostSignatures.of(signatures)));
        assertThat(load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key())).isNotNull();

        final ExternBindings bindings = assertTimeoutPreemptively(Duration.ofSeconds(60),
                () -> load.evaluator().get(XiniScriptQueries.EXTERN_BINDINGS, load.key()));

        assertThat(bindings.functions(load.key().root())).hasSize(10_000);
    }

    @Test
    @DisplayName("one file gets at most 4096 reports")
    void capsReports() {
        final StringBuilder text = new StringBuilder(ALLOW).append("script {\n");
        for (int index = 0; index < 4_100; index++) {
            text.append("  extern fn f").append(index).append("();\n  @volatile extern env(\"V").append(index)
                    .append("\");\n");
        }
        final Outcome outcome = run(Map.of(ROOT, text.append("}\n").toString()), HostGrants.NONE);

        assertThat(outcome.diagnostics()).hasSize(4_096);
        assertThat(outcome.ofCode(outcome.declarationDiagnostics(ROOT), "XINI2617")).hasSize(4_096);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("cancellation ends both queries while they work")
    void stopsWhenCancelled(final boolean bindings) {
        final StringBuilder text = new StringBuilder(ALLOW).append("script {\n");
        for (int index = 0; index < 6_000; index++) {
            text.append("  extern fn f").append(index).append("();\n");
        }
        final AtomicInteger left = new AtomicInteger(Integer.MAX_VALUE);
        final ScriptLoads.Load load = ScriptLoads.files(Map.of(ROOT, text.append("}\n").toString()), ROOT,
                XiniSymbols.platform(), () -> left.getAndDecrement() <= 0, ScriptCeiling.of(ScriptMode.ALLOW),
                HostGrants.NONE);
        final FileKey file = new FileKey(load.key(), load.key().root());
        assertThat(load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key())).isNotNull();
        if (bindings) {
            assertThat(load.evaluator().get(XiniScriptQueries.EXTERN_DECLARATIONS, file)).isNotNull();
        }
        left.set(18);

        assertThatThrownBy(() -> {
            if (bindings) {
                load.evaluator().get(XiniScriptQueries.EXTERN_BINDINGS, load.key());
            } else {
                load.evaluator().get(XiniScriptQueries.EXTERN_DECLARATIONS, file);
            }
        }).isInstanceOf(CancelledException.class);
    }

    @Test
    @DisplayName("a type at the depth limit is compared on a small stack")
    void comparesDeepTypes() throws InterruptedException {
        XiniType deep = XiniType.named("Endpoint");
        for (int index = 1; index < XiniType.MAX_DEPTH; index++) {
            deep = XiniType.listOf(deep);
        }
        final ScriptLoads.Load load = load(Map.of(ROOT, ALLOW
                        + "script {\n  struct Endpoint { port: int }\n  extern fn call(a: List<List<int>>);\n}\n"),
                functions(HostSignature.of("call", FunctionResultType.unit(), deep)));
        assertThat(load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key())).isNotNull();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                assertThat(load.evaluator().accumulated(XiniScriptQueries.EXTERN_BINDINGS, load.key(),
                        Accumulator.DIAGNOSTICS)).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI2612");
            } catch (final Throwable error) {
                failure.set(error);
            }
        }, "deep-host-type", 256L * 1_024L);
        thread.setDaemon(true);
        thread.start();

        assertThat(thread.join(Duration.ofSeconds(60))).as("finished in time").isTrue();
        assertThat(failure.get()).isNull();
    }

    @Test
    @DisplayName("two evaluations of equal input are equal")
    void isDeterministic() {
        final Map<String, String> files = Map.of(ROOT, ALLOW + """
                script {
                  @volatile extern fn call();
                  extern clock;
                  extern env("A");
                }
                """);
        final HostGrants grants = everything().withVariables(Set.of("A"));
        final Outcome first = run(files, grants);
        final Outcome second = run(files, grants);

        assertThat(first.bindings()).isEqualTo(second.bindings()).hasSameHashCodeAs(second.bindings());
        assertThat(first.declarations(ROOT)).isEqualTo(second.declarations(ROOT))
                .hasSameHashCodeAs(second.declarations(ROOT));
        assertThat(first.bindings()).isNotEqualTo(run(files, HostGrants.NONE).bindings());
        assertThat(first.bindings().toString()).isEqualTo("ExternBindings[1 functions, 1 variables]");
    }

    /**
     * Grants the clock, random numbers and the function {@code call()}.
     *
     * @return host grants
     */
    @NotNull
    private static HostGrants everything() {
        return functions(HostSignature.of("call", FunctionResultType.unit())).withClock().withRandom()
                .withVariables(Set.of("A"));
    }

    /**
     * Grants functions only.
     *
     * @param signatures registered signatures
     * @return host grants
     */
    @NotNull
    private static HostGrants functions(@NotNull final HostSignature... signatures) {
        return HostGrants.NONE.withFunctions(HostSignatures.of(List.of(signatures)));
    }

    /**
     * Returns the identity of an in-memory file.
     *
     * @param name resource name
     * @return file identity
     */
    @NotNull
    private static ResourceId file(@NotNull final String name) {
        return ResourceId.parse("mem:/" + name);
    }

    /**
     * Requires that the root file gets no function and no capability.
     *
     * @param outcome evaluated load
     */
    private static void assertNothingBound(@NotNull final Outcome outcome) {
        final ExternBindings bindings = outcome.bindings();
        assertThat(bindings.functions(outcome.root())).isEmpty();
        assertThat(bindings.hasClock(outcome.root())).isFalse();
        assertThat(bindings.hasRandom(outcome.root())).isFalse();
        assertThat(bindings.variables(outcome.root())).isEmpty();
        for (final ScriptItems.Declaration declaration : outcome.load().evaluator().get(XiniScriptQueries.SCRIPT_ITEMS,
                new FileKey(outcome.load().key(), outcome.root())).declarations()) {
            assertThat(bindings.function(declaration.symbol())).isNull();
        }
    }

    /**
     * Prepares a load.
     *
     * @param files sources by name
     * @param grants host grants, or {@code null} to leave the input out
     * @return evaluator fixture
     */
    @NotNull
    private static ScriptLoads.Load load(@NotNull final Map<String, String> files, @Nullable final HostGrants grants) {
        return grants == null ? ScriptLoads.files(files, ROOT)
                : ScriptLoads.files(files, ROOT, XiniSymbols.platform(),
                Cancellation.NONE, ScriptCeiling.of(ScriptMode.ALLOW), grants);
    }

    /**
     * Evaluates the bindings of a load.
     *
     * @param files sources by name
     * @param grants host grants, or {@code null} to leave the input out
     * @return bindings and their own diagnostics
     */
    @NotNull
    private static Outcome run(@NotNull final Map<String, String> files, @Nullable final HostGrants grants) {
        final ScriptLoads.Load load = load(files, grants);
        final ExternBindings bindings = load.evaluator().get(XiniScriptQueries.EXTERN_BINDINGS, load.key());
        final List<Diagnostic> boundary = load.evaluator().accumulated(XiniScriptQueries.EXTERN_BINDINGS, load.key(),
                Accumulator.DIAGNOSTICS).stream()
                .filter(diagnostic -> diagnostic.code().id().startsWith("XINI261")
                        && !diagnostic.code().id().equals("XINI2617"))
                .toList();
        return new Outcome(load, bindings, boundary);
    }

    /**
     * Holds an evaluated load.
     *
     * @param load evaluator fixture
     * @param bindings evaluated bindings
     * @param diagnostics reports about the host boundary
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Outcome(@NotNull ScriptLoads.Load load, @NotNull ExternBindings bindings,
                           @NotNull List<Diagnostic> diagnostics) {

        /**
         * Returns the root file.
         *
         * @return file identity
         */
        @NotNull
        ResourceId root() {
            return this.load.key().root();
        }

        /**
         * Returns the codes of the reports.
         *
         * @return code identifiers in report order
         */
        @NotNull
        List<String> ids() {
            return this.diagnostics.stream().map(diagnostic -> diagnostic.code().id()).toList();
        }

        /**
         * Returns code and text of the reports.
         *
         * @return messages in report order
         */
        @NotNull
        List<String> messages() {
            return this.diagnostics.stream()
                    .map(diagnostic -> diagnostic.code().id() + " " + diagnostic.message().toPlainString()).toList();
        }

        /**
         * Returns the notes of the reports.
         *
         * @return texts of all notes in report order
         */
        @NotNull
        List<String> notes() {
            return this.diagnostics.stream().flatMap(diagnostic -> diagnostic.notes().stream())
                    .map(note -> note.message().toPlainString()).toList();
        }

        /**
         * Evaluates the declarations of one file.
         *
         * @param name resource name
         * @return extern declarations
         */
        @NotNull
        ExternDeclarations declarations(@NotNull final String name) {
            return this.load.evaluator().get(XiniScriptQueries.EXTERN_DECLARATIONS,
                    new FileKey(this.load.key(), file(name)));
        }

        /**
         * Returns the diagnostics of the declarations of one file.
         *
         * @param name resource name
         * @return diagnostics including those of the queries beneath
         */
        @NotNull
        List<Diagnostic> declarationDiagnostics(@NotNull final String name) {
            return this.load.evaluator().accumulated(XiniScriptQueries.EXTERN_DECLARATIONS,
                    new FileKey(this.load.key(), file(name)), Accumulator.DIAGNOSTICS);
        }

        /**
         * Selects the diagnostics of one code.
         *
         * @param source diagnostics to filter
         * @param code code identifier
         * @return matching diagnostics
         */
        @NotNull
        List<Diagnostic> ofCode(@NotNull final List<Diagnostic> source, @NotNull final String code) {
            return source.stream().filter(diagnostic -> diagnostic.code().id().equals(code)).toList();
        }
    }
}
