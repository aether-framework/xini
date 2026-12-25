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
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.script.CheckedScript;
import de.splatgames.aether.xini.script.internal.key.KeyLoads;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the type that a script sees when it reads a key.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class ConfigurationReadTest {
    private static final String DENY = "#xini 1\n#module low\n#scripts deny\n";

    @ParameterizedTest(name = "{0}")
    @DisplayName("a read has the declared type of the key, else the type of its value")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            port: u16 = 8080                  | u16
            port = 8080                       | int
            port = 3000000000                 | long
            port = 0.75                       | double
            port = true                       | bool
            port = 30s                        | duration
            port = 16MiB                      | size
            port = "x"                        | string
            port = hello world                | string
            port = 01234                      | string
            port =                            | string
            port = 40t                        | string
            port = ["a", "b"]                 | List<string>
            port = { "a" = 1 }                | Map<string, int>
            port: int? = 1                    | int?
            port: List<long>? = [1]           | List<long>?
            port: Map<string, List<int>> = {} | Map<string, List<int>>
            port: int = ${ 1 }                | int
            required port: int                | int
            """)
    void types(@NotNull final String line, @NotNull final String type) {
        assertThat(KeyLoads.script(line + "\nv = ${ self.port }\n").verdict("v")).isEqualTo(type);
    }

    @Test
    @DisplayName("a key without a value, a computed value or an annotation that is known gives no second error")
    void unknownTypes() {
        assertThat(KeyLoads.script("required port\nv: int = ${ self.port + 1 }\n").verdict("v")).isEqualTo("int");
        assertThat(KeyLoads.script("port = ${ 1 }\nv: int = ${ self.port + 1 }\n").verdict("v")).isEqualTo("int");
        assertThat(KeyLoads.script("port: Nope = 1\nv: int = ${ self.port + 1 }\n").verdict("v")).isEqualTo("int");
    }

    @Test
    @DisplayName("an undeclared key that another file overrides has the type of the winner, which the error explains")
    void overriddenKey() {
        final String base = """
                #xini 1
                #module base
                #scripts allow
                port = 8080
                fixed: int = 1
                v: int = ${ self.port }
                w: int = ${ base::port + self.fixed }
                """;
        final KeyLoads loads = KeyLoads.files("root.xini", """
                #xini 1
                #include 'base.xini'
                #scripts allow
                port = 3000000000
                fixed = 2
                """, "base.xini", base);

        assertThat(loads.verdict("base.xini", "v")).isEqualTo("XINI2301 expected `int`, but this is"
                + " `long` | convert it with `.to<int>()` | `root.xini` defines `port` as `long`");
        assertThat(loads.verdict("base.xini", "w")).isEqualTo("int");
    }

    @Test
    @DisplayName("a module path reads that file's definition, also when it is computed")
    void ownDefinition() {
        final KeyLoads loads = KeyLoads.files("root.xini", """
                #xini 1
                #include 'base.xini'
                #scripts allow
                [http]
                host = "example.org"
                override url: string = ${ app.base::http.url + "v2/" }
                """, "base.xini", """
                #xini 1
                #module app.base
                #scripts allow
                [http]
                host = "localhost"
                open url: string = ${ "http://\\{self.host}/" }
                """.replace("\\\\", "\\"));

        assertThat(loads.verdict("http.url")).isEqualTo("string");
        assertThat(loads.verdict("base.xini", "http.url")).isEqualTo("string");
        assertThat(loads.check("http.url").facts().values()).singleElement().satisfies(facts -> {
            assertThat(facts.file().toString()).endsWith("/base.xini");
            assertThat(facts.form().name()).isEqualTo("COMPUTED");
        });
    }

    @Test
    @DisplayName("a key in a branch that is not active does not exist, and the help says why")
    void inactive() {
        final KeyLoads loads = KeyLoads.script("""
                [server]
                #if false
                port: int = 1
                #endif
                [t]
                v: int = ${ root.server.port }
                """);

        assertThat(loads.verdict("t.v")).isEqualTo("XINI2501 there is no key or section `server.port`"
                + " | `server.port` stands in a branch that is not active");
    }

    @Test
    @DisplayName("a local key of another file does not exist and is never named")
    void localKeys() {
        final KeyLoads loads = KeyLoads.files("root.xini", """
                #xini 1
                #include 'base.xini'
                #scripts allow
                v: int = ${ root.hidde }
                w: int = ${ root.hidden }
                x: int = ${ root.inactiv }
                y: int = ${ base::root.hidden }
                z: int = ${ base::hidden }
                """, "base.xini", """
                #xini 1
                #module base
                #scripts allow
                local hidden: int = 1
                #if false
                local inactive: int = 2
                #endif
                own: int = ${ self.hidden }
                """);

        assertThat(loads.verdict("v")).isEqualTo("XINI2501 there is no key or section `hidde`");
        assertThat(loads.verdict("w")).isEqualTo("XINI2501 there is no key or section `hidden`");
        assertThat(loads.verdict("x")).isEqualTo("XINI2501 there is no key or section `inactiv`");
        assertThat(loads.verdict("y")).isEqualTo("XINI2501 there is no key or section `hidden`");
        assertThat(loads.verdict("z")).isEqualTo("XINI2201 cannot resolve name `hidden` in module `base`");
        assertThat(loads.verdict("base.xini", "own")).isEqualTo("int");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("data of a file without scripts is read, a script of it is an error")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            data      | int
            computed  | XINI2504 `computed` is a script in low.xini, where scripts do not run; this read can \
            never succeed ~ the header requests `deny`
            untyped   | XINI2504 `untyped` is a script in low.xini, where scripts do not run; this read can \
            never succeed ~ the header requests `deny`
            f(1)      | XINI2504 `f` is a script in low.xini, where scripts do not run; this read can \
            never succeed ~ the header requests `deny`
            """)
    void otherModes(@NotNull final String path, @NotNull final String expected) {
        final KeyLoads loads = KeyLoads.files("root.xini", """
                #xini 1
                #include 'low.xini'
                #scripts allow
                v: int = ${ root.%s }
                """.formatted(path), "low.xini", DENY + """
                data: int = 1
                computed: int = ${ 1 }
                untyped = ${ 1 }
                fn f(x: int) -> int = x
                """);

        assertThat(loads.verdict("v")).isEqualTo(expected.replace(" ~ ", " | "));
    }

    @Test
    @DisplayName("a script that the host denies has no checked body and no diagnostic")
    void hostDenies() {
        final KeyLoads loads = KeyLoads.of(ScriptLoads.files(
                Map.of("root.xini", KeyLoads.ALLOW + "v: int = ${ root.nothing }\n"), "root.xini",
                XiniSymbols.platform(), Cancellation.NONE, ScriptCeiling.of(ScriptMode.DENY)));
        final CheckedScript script = loads.check("v");

        assertThat(loads.verdict("v")).isEqualTo("int");
        assertThat(script.reads().sites()).isEmpty();
        assertThat(script.body().type().hasError()).isTrue();
    }

    @Test
    @DisplayName("keys of an INI file have the type of their text and the spelling of the file")
    void iniFile() {
        final KeyLoads loads = KeyLoads.files("root.xini", """
                #xini 1
                #include 'old.ini'
                #scripts allow
                a = ${ root.Main.Port }
                b = ${ root.Main.name }
                c = ${ root.main.Port }
                """, "old.ini", "[Main]\nPort=80\nname=some text\n");

        assertThat(loads.verdict("a")).isEqualTo("int");
        assertThat(loads.verdict("b")).isEqualTo("string");
        assertThat(loads.verdict("c")).isEqualTo("XINI2501 there is no key or section `main` | did you mean `Main`?");
    }

    @Test
    @DisplayName("a literal adapts to the expected type, a key does not")
    void noAdaptation() {
        final KeyLoads loads = KeyLoads.script("""
                i: int = 1
                a: long = ${ 1 }
                b: long = ${ let i: int = 1; i }
                c: long = ${ self.i }
                """);

        assertThat(loads.verdict("a")).isEqualTo("long");
        assertThat(loads.verdict("b")).isEqualTo("XINI2301 expected `long`, but this is `int`"
                + " | convert it with `.to<long>()`");
        assertThat(loads.verdict("c")).isEqualTo("XINI2301 expected `long`, but this is `int`"
                + " | convert it with `.to<long>()`");
    }

    @Test
    @DisplayName("a match on a key chooses a value")
    void match() {
        final KeyLoads loads = KeyLoads.script("""
                mode = "dev"
                level: string = ${ match self.mode { "dev" => "debug", _ => "info" } }
                """);

        assertThat(loads.verdict("level")).isEqualTo("string");
        assertThat(loads.diagnostics("root.xini", "level")).extracting(found -> found.code().id())
                .containsExactly("XINI2511");
    }

    @Test
    @DisplayName("a deprecated key and an undeclared key are reported once for each place")
    void oncePerSite() {
        final KeyLoads loads = KeyLoads.script("""
                deprecated("use new") old = 1
                deprecated("no more") fn f() -> int = 1
                v: int = ${ self.old + self.old + self.f() }
                """);

        assertThat(loads.diagnostics("root.xini", "v"))
                .extracting(found -> found.code().id() + " " + found.message().toPlainString())
                .containsExactlyInAnyOrder("XINI1312 `old` is deprecated: use new",
                        "XINI1312 `old` is deprecated: use new",
                        "XINI2511 `old` is read here, but has no declared type",
                        "XINI2511 `old` is read here, but has no declared type",
                        "XINI1312 `f` is deprecated: no more");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a function of a section is called by its path or used as a value")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            self.f(1)                         | int
            let g = self.f; g(1)              | int
            self.f("x")                       | XINI2301 expected `int`, but this is `string`
            let s = "1"; self.f(s)            | XINI2301 expected `int`, but this is `string` ~ read \
            the text with `.parse<int>()`, which gives a `Result`
            self.m                            | XINI2618 a `mut fn` cannot be used as a value ~ call it where the \
            change belongs
            """)
    void functions(@NotNull final String expression, @NotNull final String expected) {
        assertThat(KeyLoads.script("""
                fn f(x: int) -> int = x
                mut fn m() { }
                v: int = ${ %s }
                """.formatted(expression)).verdict("v")).isEqualTo(expected.replace(" ~ ", " | "));
    }

    @Test
    @DisplayName("asking twice or in another order gives the same answer")
    void order() {
        final String text = "a: int = 1\nv: int = ${ self.a }\nw: int = ${ self.v + root.nope }\n";
        final KeyLoads first = KeyLoads.script(text);
        final KeyLoads second = KeyLoads.script(text);

        final String v = first.verdict("v");
        final String w = first.verdict("w");

        assertThat(second.verdict("w")).isEqualTo(w).isEqualTo("XINI2501 there is no key or section `nope`");
        assertThat(second.verdict("v")).isEqualTo(v).isEqualTo("int");
        assertThat(first.verdict("w")).isEqualTo(w);
        assertThat(first.check("w").reads()).isEqualTo(second.check("w").reads());
        assertThat(first.check("w").facts()).isEqualTo(second.check("w").facts());
    }

    @ParameterizedTest(name = "local: {0}, public: {2}")
    @DisplayName("a local key has its own type and its own marks, whatever a public key of the path says")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            local k = 4                         | self.k   | k: string = "x"
            local k: int = 4                    | self.k   | k: string = "x"
            local k: int = 4                    | self.k   | k = "x"
            local k: int = 4                    | self.k   | deprecated("zz") secret k = "txt"
            local k: int = ${ 4 }               | self.k   | deprecated("zz") secret k: string = ${ "txt" }
            local fn k() -> int = 4             | self.k() | deprecated("zz") secret fn k() -> string = "x"
            local fn k() -> int = 4             | self.k() | deprecated("zz") secret k = "x"
            local k: int = 4                    | self.k   | deprecated("zz") secret fn k() -> string = "x"
            """)
    void localIsUnrelated(@NotNull final String local, @NotNull final String read, @NotNull final String above) {
        final KeyLoads loads = KeyLoads.files("root.xini", """
                #xini 1
                #include 'lib.xini'
                #scripts allow
                %s
                """.formatted(above), "lib.xini", KeyLoads.ALLOW + local + "\nv: int = ${ " + read + " }\n");

        assertThat(loads.verdict("lib.xini", "v")).isEqualTo("int");
        assertThat(loads.check("lib.xini", "v").secretReads()).isEmpty();
        assertThat(loads.modelCodes()).isEmpty();
    }

    @Test
    @DisplayName("the marks and the type of a local key count for its own file only")
    void localMarksStay() {
        final KeyLoads loads = KeyLoads.files("root.xini", """
                #xini 1
                #include 'lib.xini'
                #scripts allow
                k = "txt"
                v: string = ${ self.k }
                """, "lib.xini", KeyLoads.ALLOW + """
                local deprecated("own") secret k: int = 4
                v2: int = ${ self.k }
                """);

        assertThat(loads.verdict("lib.xini", "v2")).isEqualTo("XINI1312 `k` is deprecated: own");
        assertThat(loads.check("lib.xini", "v2").secretReads()).hasSize(1);
        assertThat(loads.verdict("v")).isEqualTo("string");
        assertThat(loads.check("v").secretReads()).isEmpty();
        assertThat(loads.modelCodes()).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a section of an inactive branch is named in the help, for its functions as for its keys")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            [z]         | root.z.g()      | z    | z.g
            [z]         | root.z.k        | z    | z.k
            ["a b".c]   | root."a b".c.g() | "a b" | "a b".c.g
            """)
    void inactiveSection(@NotNull final String header, @NotNull final String read, @NotNull final String unknown,
                         @NotNull final String inactive) {
        final KeyLoads loads = KeyLoads.script("v: int = ${ " + read + " }\n#if false\n" + header
                + "\nk: int = 1\nfn g() -> int = 1\n#endif\n");

        assertThat(loads.verdict("v")).isEqualTo("XINI2501 there is no key or section `" + unknown + "` | `" + inactive
                + "` stands in a branch that is not active");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a function in a local section of an inactive branch is never named")
    @CsvSource({"local [zone], zone", "local [zone], zone.y"})
    void inactiveLocalSection(@NotNull final String outer, @NotNull final String path) {
        final KeyLoads loads = KeyLoads.files("root.xini", """
                #xini 1
                #include 'lib.xini'
                #scripts allow
                v: int = ${ root.%s.g() }
                """.formatted(path), "lib.xini", KeyLoads.ALLOW + "#if false\n" + outer
                + (path.equals("zone") ? "" : "\n[" + path + "]") + "\nfn g() -> int = 1\n#endif\n");

        assertThat(loads.verdict("v")).isEqualTo("XINI2501 there is no key or section `zone`");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a key annotated with a type of a script has this type, in every form")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            Color                     | Red | Color
            Color?                    | Red | Color?
            List<Color>               | []  | List<Color>
            List<Color>?              | []  | List<Color>?
            Map<string, Color>        | {}  | Map<string, Color>
            Map<string, List<Color>>  | {}  | Map<string, List<Color>>
            Tint                      | Red | Color
            List<Tint>                | []  | List<Color>
            """)
    void scriptTypes(@NotNull final String annotation, @NotNull final String value, @NotNull final String type) {
        final String text = """
                script {
                    enum Color { Red, Green }
                    type Tint = Color;
                }
                k: %s = %s
                w: %s = ${ self.k }
                """.formatted(annotation, value, annotation);
        final KeyLoads loads = KeyLoads.script(text).withDeclaredTypes();

        assertThat(loads.modelCodes()).isEmpty();
        assertThat(loads.check("w").facts().values()).singleElement()
                .satisfies(facts -> assertThat(facts.type()).hasToString(type));
        assertThat(loads.verdict("w")).isEqualTo(type);
        assertThat(KeyLoads.script(text).modelCodes()).as("without the types of the scripts").contains("XINI1100");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a script cannot give a key an optional inside another type, whether the key says so or not")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            List<Color?>              | List<Color?>
            List<Tint?>               | List<Color?>
            List<int?>                | List<int?>
            Map<string, List<Color?>> | Map<string, List<Color?>>
            """)
    void nestedOptional(@NotNull final String annotation, @NotNull final String type) {
        final KeyLoads loads = KeyLoads.script("""
                script {
                    enum Color { Red, Green }
                    type Tint = Color;
                }
                k: %s = %s
                w: %s = ${ self.k }
                u = ${ self.k }
                """.formatted(annotation, annotation.startsWith("Map") ? "{}" : "[]", annotation))
                .withDeclaredTypes();

        assertThat(loads.modelCodes()).as("data may have the type").isEmpty();
        assertThat(loads.check("u").facts().values()).singleElement()
                .satisfies(facts -> assertThat(facts.type()).hasToString(type));
        assertThat(List.of(loads.verdict("w"), loads.verdict("u"))).allSatisfy(verdict ->
                assertThat(verdict).startsWith("XINI2308 `" + type + "` cannot be the type of a key"));
    }

    @Test
    @DisplayName("a parameter without a type keeps its place, so a call adds no second error")
    void untypedParameter() {
        final KeyLoads loads = KeyLoads.script("""
                fn f(a, b: int) -> int = 1
                v: int = ${ self.f(1, 2) }
                w: int = ${ self.f(1, "x") }
                """);

        assertThat(loads.check("v").type()).hasToString("int");
        assertThat(loads.diagnostics("root.xini", "v")).extracting(found -> found.code().id())
                .doesNotContain("XINI2305", "XINI2301");
        assertThat(loads.diagnostics("root.xini", "w")).extracting(found -> found.code().id())
                .contains("XINI2301").doesNotContain("XINI2305");
    }

    @Test
    @DisplayName("an annotation that the model rejects is the only error of the key")
    void unknownAnnotation() {
        final KeyLoads loads = KeyLoads.script("x: Nope = ${ self }\ny = ${ self }\n");

        assertThat(loads.diagnostics("root.xini", "x")).isEmpty();
        assertThat(loads.modelCodes()).containsExactly("XINI1100");
        assertThat(loads.check("x").type().hasError()).isTrue();
        assertThat(loads.verdict("y")).startsWith("XINI2308 ");
    }

    @Test
    @DisplayName("quantities, lists and the value of a refused layer are read with their types")
    void otherValues() {
        final KeyLoads loads = KeyLoads.files("root.xini", """
                #xini 1
                #include 'base.xini'
                #scripts allow
                port = "text"
                t: duration = ${ self.wait }
                l: List<int> = ${ self.ports }
                p: int = ${ self.port }
                """, "base.xini", """
                #xini 1
                wait = 30s
                ports = [1, 2]
                final port = 8080
                """);
        final KeyLoads changed = KeyLoads.files("root.xini", """
                #xini 1
                #include 'base.xini'
                #scripts allow
                port = true
                p: int = ${ self.port }
                """, "base.xini", "#xini 1\nfinal port = 8080\n");

        assertThat(loads.verdict("t")).isEqualTo("duration");
        assertThat(loads.verdict("l")).isEqualTo("List<int>");
        assertThat(loads.verdict("p")).isEqualTo("int");
        assertThat(List.copyOf(changed.check("p").facts().values()))
                .isEqualTo(List.copyOf(loads.check("p").facts().values()));
    }
}
