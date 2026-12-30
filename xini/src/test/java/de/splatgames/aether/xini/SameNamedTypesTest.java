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
package de.splatgames.aether.xini;

import de.splatgames.aether.xini.call.XiniFunction;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Tests that types of one simple name in several files of a load stay apart when their values cross between scripts,
 * keys and the host.
 *
 * <p>The two modules are included in both orders, so neither of them can win by its place.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class SameNamedTypesTest {

    /**
     * Module with the types that have fewer fields.
     */
    @NotNull
    private static final String FIRST = """
            #xini 1.1
            #module first
            #scripts allow
            script {
              pub struct P { x: int }
              pub struct Q { p: P }
              pub enum E { A, B(int), ON }
              pub struct S { x: int }
              pub fn p() -> P = P { x: 1 };
              pub fn q() -> Q = Q { p: P { x: 1 } };
              pub fn b() -> E = E::B(3);
              pub fn s() -> S = S { x: 7 };
              pub fn s_text(s: S) -> string = "first " + s.x.to_string();
            }
            """;

    /**
     * Module with types of the same names and other fields.
     */
    @NotNull
    private static final String SECOND = """
            #xini 1.1
            #module second
            #scripts allow
            script {
              pub struct P { x: int, y: int }
              pub struct Q { p: P, n: string }
              pub enum E { C(int, string), B(string), A(int), OFF }
              pub struct S { x: string }
              pub struct Named { e: E, n: int }
              pub fn p() -> P = P { x: 1, y: 2 };
              pub fn q() -> Q = Q { p: P { x: 1, y: 2 }, n: "n" };
              pub fn a() -> E = E::A(3);
              pub fn b() -> E = E::B("b");
              pub fn s() -> S = S { x: "t" };
              pub fn s_text(s: S) -> string = "second " + s.x;
            }
            """;

    /**
     * Record of the shape of {@code second::P}.
     *
     * @param x first field
     * @param y second field
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Point(int x, int y) {
    }

    /**
     * Record of the shape of {@code second::Named}.
     *
     * @param e name of a constant
     * @param n a number
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Named(@NotNull String e, int n) {
    }

    /**
     * Loads a file that includes both modules.
     *
     * @param folder folder of the files
     * @param order names of the modules in the order of their includes
     * @param body what follows the includes
     * @return the configuration
     * @throws IOException if a file cannot be written
     */
    @NotNull
    private static XiniConfig load(@NotNull final Path folder, @NotNull final String order,
                                   @NotNull final String body) throws IOException {
        Files.writeString(folder.resolve("first.xini"), FIRST);
        Files.writeString(folder.resolve("second.xini"), SECOND);
        final StringBuilder text = new StringBuilder("#xini 1.1\n#scripts allow\n");
        for (final String module : order.split(" ")) {
            text.append("#include '").append(module).append(".xini'\n");
        }
        final Path root = folder.resolve("app.xini");
        Files.writeString(root, text.append(body));
        final XiniType type = XiniType.named("P");
        final XiniValue point = new XiniValue.Struct(type, "P", List.of(
                new XiniValue.Struct(type, "P", List.of(XiniValue.of(4), XiniValue.of(5))), XiniValue.of(6)));
        return Xini.loader().scripts(ScriptPolicy.allow()
                        .function(HostSignature.of("point", FunctionResultType.of(type)), _ -> HostResult.of(point))
                        .function(HostSignature.of("sum", FunctionResultType.of(XiniType.INT), type),
                                call -> HostResult.of(XiniValue.of(
                                        ((XiniValue.Struct) call.argument(0)).fields().size())))
                        .function(HostSignature.of("fail", FunctionResultType.resultOf(XiniType.INT, type)),
                                _ -> HostResult.error(point)).build())
                .build().load(root);
    }

    /**
     * Returns the fields of a struct or enum value as text.
     *
     * @param value the value
     * @return variant and fields
     */
    @NotNull
    private static String show(@NotNull final XiniValue value) {
        final XiniValue.Struct struct = (XiniValue.Struct) value;
        return struct.variant() + struct.fields().stream().map(field -> field instanceof XiniValue.Struct
                ? show(field) : field.text()).toList();
    }

    @ParameterizedTest
    @ValueSource(strings = {"first second", "second first"})
    @DisplayName("a value of each type is read with the fields of its own declaration")
    void results(@NotNull final String order, @TempDir @NotNull final Path folder) throws IOException {
        final XiniConfig config = load(folder, order, """
                script { struct S { x: bool, z: int }
                  struct Own { p: second::P, s: S }
                  fn own() -> S = S { x: true, z: 4 }; }
                p1 = ${ first::p() }
                p2 = ${ second::p() }
                q1 = ${ first::q() }
                q2 = ${ second::q() }
                b1 = ${ first::b() }
                b2 = ${ second::b() }
                a2 = ${ second::a() }
                s1 = ${ first::s() }
                s2 = ${ second::s() }
                s3 = ${ own() }
                mixed = ${ Own { p: second::p(), s: own() } }
                """);

        assertThat(List.of("p1", "p2", "q1", "q2", "b1", "b2", "a2", "s1", "s2", "s3", "mixed"))
                .extracting(key -> show(config.getValue(key)))
                .containsExactly("P[1]", "P[1, 2]", "Q[P[1]]", "Q[P[1, 2], n]", "B[3]", "B[b]", "A[3]", "S[7]",
                        "S[t]", "S[true, 4]", "Own[P[1, 2], S[true, 4]]");
    }

    @ParameterizedTest
    @ValueSource(strings = {"first second", "second first"})
    @DisplayName("a script reads keys of each type, alone and in a list, a map and an optional value")
    void reads(@NotNull final String order, @TempDir @NotNull final Path folder) throws IOException {
        final XiniConfig config = load(folder, order, """
                p2 = ${ second::p() }
                q2 = ${ second::q() }
                s1 = ${ first::s() }
                s2 = ${ second::s() }
                list = ${ [second::p()] }
                map = ${ ["k": first::p()] }
                y = ${ self.p2.y }
                nested = ${ self.q2.p.y }
                texts = ${ first::s_text(self.s1) + ", " + second::s_text(self.s2) }
                last = ${ self.list[0].y }
                entry = ${ self.map.len() }
                """);

        assertThat(List.of("y", "nested", "texts", "last", "entry")).extracting(config::getString)
                .containsExactly("2", "2", "first 7, second t", "2", "1");
        assertThat(((XiniValue.ListValue) config.getValue("list")).elements()).extracting(SameNamedTypesTest::show)
                .containsExactly("P[1, 2]");
        assertThat(((XiniValue.MapValue) config.getValue("map")).entries().values())
                .extracting(SameNamedTypesTest::show).containsExactly("P[1]");
    }

    @ParameterizedTest
    @ValueSource(strings = {"first second", "second first"})
    @DisplayName("a host function takes and returns the type its declaration names, as value and as error")
    void hostFunctions(@NotNull final String order, @TempDir @NotNull final Path folder) throws IOException {
        final XiniConfig config = load(folder, order, """
                script {
                  struct P { p: second::P, z: int }
                  extern fn point() -> P;
                  extern fn sum(p: P) -> int;
                  extern fn fail() -> Result<int, P>;
                }
                point = ${ host::point() }
                sum = ${ host::sum(P { p: second::p(), z: 9 }) }
                fail = ${ match host::fail() { Ok(x) => x, Err(p) => p.p.y } }
                """);

        assertThat(show(config.getValue("point"))).isEqualTo("P[P[4, 5], 6]");
        assertThat(config.getInt("sum")).isEqualTo(2);
        assertThat(config.getInt("fail")).isEqualTo(5);
    }

    @ParameterizedTest
    @ValueSource(strings = {"first second", "second first"})
    @DisplayName("the host calls a function with values of the type its parameter names")
    void calls(@NotNull final String order, @TempDir @NotNull final Path folder) throws IOException {
        final XiniConfig config = load(folder, order, """
                script { enum E { ON } }
                fn y(p: second::P) -> int = p.y
                fn same(p: second::P) -> second::P = p
                fn either(ok: bool) -> Result<first::P, second::P> = if ok { Ok(first::p()) } else { Err(second::p()) }
                fn named(v: second::Named) -> bool = match v.e { second::E::OFF => true, _ => false }
                fn constant(e: second::E) -> bool = match e { second::E::OFF => true, _ => false }
                """);
        final XiniFunction either = config.function("either");

        assertThat(config.function("y").call(new Point(3, 4))).isEqualTo(XiniValue.of(4));
        assertThat(show(config.function("same").call(new Point(3, 4)))).isEqualTo("P[3, 4]");
        assertThat(show(either.call(true))).isEqualTo("P[1]");
        assertThat(show(either.tryCall(false).errorOrNull())).isEqualTo("P[1, 2]");
        assertThat(config.function("named").call(new Named("OFF", 1))).isEqualTo(XiniValue.of(true));
        assertThat(config.function("constant").call("OFF")).isEqualTo(XiniValue.of(true));
        assertThatExceptionOfType(XiniTypeException.class)
                .isThrownBy(() -> config.function("named").call(new Named("ON", 1)));
        assertThatExceptionOfType(XiniTypeException.class)
                .isThrownBy(() -> config.function("constant").call("ON"));
    }
}
