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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the help for names that an included file exports and for module names that mean nothing.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(60)
final class ModuleHintsTest {

    /**
     * Help for a module name that resembles no visible one.
     */
    private static final String ORIGIN = "= help: a module name comes from the `#module` line of an included file";
    /**
     * Content of the included module.
     */
    private static final String LIBRARY = """
            #xini 1
            #module app.lib
            #scripts allow
            pub unit Ticks: long { tick = 1 }
            script {
                pub fn helper(x: int) -> int = x * 2;
                fn hidden(x: int) -> int = x;
                pub const LIMIT: int = 5;
                pub enum Mode { Fast, Slow }
                pub struct Point { x: int }
                impl Point { fn at(x: int) -> Point = Point { x: x }; }
            }
            """;

    /**
     * Loads a root file that includes other files.
     *
     * @param root the lines of the root file behind its header
     * @param included the texts of the included files, included in this order
     * @return the result
     */
    @NotNull
    private static XiniLoadResult load(@NotNull final String root, @NotNull final String... included) {
        final XiniMemoryFiles files = XiniMemoryFiles.create();
        final StringBuilder header = new StringBuilder("#xini 1\n#scripts allow\n");
        for (int index = 0; index < included.length; index++) {
            files.put("part" + index + ".xini", included[index]);
            header.append("#include 'part").append(index).append(".xini'\n");
        }
        files.put("input.xini", header + root);
        return Xini.loader().scripts(ScriptMode.ALLOW).build().tryLoad(XiniSource.memory(files, "input.xini"));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a name that an included file exports is offered with its `use`, and the file loads with it")
    @CsvSource(delimiter = '|', textBlock = """
            v = ${ helper(1) }                                | app.lib::helper
            v = ${ LIMIT }                                    | app.lib::LIMIT
            v = ${ Mode::Fast == Mode::Fast }                 | app.lib::Mode
            v = ${ Point::at(1).x }                           | app.lib::Point
            v = ${ let p = Point { x: 1 }; p.x }              | app.lib::Point
            v = ${ let t: Ticks = 1tick; t == t }             | app.lib::Ticks
            fn f(m: Mode) -> int = 1                          | app.lib::Mode
            script { fn f(m: Mode?) -> int = 1; }             | app.lib::Mode
            """)
    void missingImport(@NotNull final String line, @NotNull final String path) {
        final XiniLoadResult broken = load(line + "\n", LIBRARY);

        assertThat(broken.hasErrors()).isTrue();
        assertThat(broken.render()).contains("= help: add `use " + path + ";` to a `script { }` block");
        assertThat(load("script { use " + path + "; }\n" + line + "\n", LIBRARY).codes()).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a wrong module name is answered with the right one, and the file loads with it")
    @CsvSource(delimiter = '|', textBlock = """
            script { use app.lbi::helper; }                   | app.lbi | app.lib | a module
            script { fn f(m: app.lbi::Mode) -> int = 1; }     | app.lbi | app.lib | a module
            fn f(m: lib::Mode) -> int = 1                     | lib     | app.lib | a module
            v = ${ lib::helper(1) }                           | lib     | app.lib | a type or module
            v = ${ app.lbi::LIMIT }                           | app.lbi | app.lib | a module
            v = ${ app.lbi::Mode::Fast == app.lib::Mode::Fast } | app.lbi | app.lib | a module
            v = ${ srting::from(1) == "" }                    | srting  |         | a type or module
            v = ${ doubel::MAX }                              | doubel  |         | a type or module
            v = ${ itn::MAX }                                 | itn     | int     | a type or module
            """)
    void wrongModule(@NotNull final String line, @NotNull final String wrong, @Nullable final String right,
                     @NotNull final String what) {
        final XiniLoadResult broken = load(line + "\n", LIBRARY);

        assertThat(broken.codes()).containsExactly("XINI2513");
        assertThat(broken.render()).contains("cannot find " + what + " named `" + wrong + "`");
        if (right == null) {
            assertThat(broken.render()).contains(ORIGIN);
        } else {
            assertThat(broken.render()).contains("= help: did you mean `" + right + "`?");
            assertThat(load(line.replace(wrong, right) + "\n", LIBRARY).codes()).isEmpty();
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a module name that resembles nothing is explained in the same words in every place")
    @ValueSource(strings = {
        "script { use other.place::helper; }",
        "script { fn f(m: other.place::Mode) -> int = 1; }",
        "fn f(m: other.place::Mode) -> int = 1",
        "v = ${ other.place::helper(1) }"
    })
    void unknownModule(@NotNull final String line) {
        final XiniLoadResult result = load(line + "\n", LIBRARY);

        assertThat(result.codes()).containsExactly("XINI2513");
        assertThat(result.render()).contains("cannot find a module named `other.place`").contains(ORIGIN);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("nothing is offered that the file could not use")
    @ValueSource(strings = {
        "v = ${ hidden(1) }",
        "v = ${ helper }",
        "v = ${ Mode(1) }",
        "v = ${ Mode::Medium }",
        "script { struct helper { a: int } }\nv = ${ helper(1) }"
    })
    void nothingWrongIsOffered(@NotNull final String line) {
        final XiniLoadResult result = load(line + "\n", LIBRARY);

        assertThat(result.hasErrors()).isTrue();
        assertThat(result.render()).doesNotContain("add `use").doesNotContain("did you mean");
    }

    @Test
    @DisplayName("a file whose scripts do not run offers its units and none of its items")
    void deniedFile() {
        final String denied = LIBRARY.replace("#scripts allow", "#scripts deny");

        assertThat(load("v = ${ helper(1) }\n", denied).render()).doesNotContain("add `use");
        assertThat(load("v = ${ let t: Ticks = 1tick; t == t }\n", denied).render())
                .contains("add `use app.lib::Ticks;`");
    }

    @Test
    @DisplayName("two modules with the same name in them are both offered, by name, and no third")
    void twoExporters() {
        final String other = module("app.alt");
        final String expected = "add `use app.alt::helper;` or `use app.lib::helper;` to a `script { }` block";

        assertThat(load("v = ${ helper(1) }\n", LIBRARY, other).render()).contains(expected);
        assertThat(load("v = ${ helper(1) }\n", other, LIBRARY).render()).contains(expected);
        assertThat(load("script { use app.lib::helper; }\nv = ${ helper(1) }\n", LIBRARY, other).codes()).isEmpty();
        assertThat(load("v = ${ helper(1) }\n", LIBRARY, other, module("app.new")).render())
                .doesNotContain("add `use");
    }

    @Test
    @DisplayName("two modules as close to what is written are both named, by name, and no third")
    void twoCloseModules() {
        final String other = module("app.lid");
        final String expected = "= help: did you mean `app.lib` or `app.lid`?";

        assertThat(load("v = ${ app.lic::helper(1) }\n", LIBRARY, other).render()).contains(expected);
        assertThat(load("v = ${ app.lic::helper(1) }\n", other, LIBRARY).render()).contains(expected);
        assertThat(load("v = ${ app.lic::helper(1) }\n", LIBRARY, other, module("app.lie")).render())
                .doesNotContain("did you mean");
    }

    @Test
    @DisplayName("a missing variant of an exported type that is not imported is not explained as a module")
    void variantOfAnUnimportedType() {
        final XiniLoadResult result = load("v = ${ Mode::Fsat }\n", LIBRARY);

        assertThat(result.hasErrors()).isTrue();
        assertThat(result.render()).doesNotContain("`#module` line").doesNotContain("add `use");
    }

    @Test
    @DisplayName("a member of a private type is not explained as a module")
    void memberOfAPrivateType() {
        final String library = LIBRARY.replace("pub enum Mode", "enum Mode");

        final XiniLoadResult result = load("v = ${ Mode::Fast }\n", library);

        assertThat(result.hasErrors()).isTrue();
        assertThat(result.render()).doesNotContain("`#module` line").doesNotContain("add `use");
    }

    @Test
    @DisplayName("a type inside another is written with its module for its own name")
    void argumentType() {
        final XiniLoadResult broken = load("z: List<Ticks> = []\n", LIBRARY);

        assertThat(broken.render()).contains("= help: write `app.lib::Ticks` for `Ticks`");
        assertThat(load("z: List<app.lib::Ticks> = [5tick]\n", LIBRARY).codes()).isEmpty();
    }

    @Test
    @DisplayName("two modules that have the type of a key are both offered")
    void keyTypeOfTwoModules() {
        final String other = LIBRARY.replace("app.lib", "app.alt");

        assertThat(load("z: Ticks = 5\n", LIBRARY, other).render())
                .contains("= help: write `app.alt::Ticks` or `app.lib::Ticks`");
    }

    /**
     * Returns a module that has the same names as the included one, but no unit.
     *
     * @param name name of the module
     * @return its text
     */
    @NotNull
    private static String module(@NotNull final String name) {
        return "#xini 1\n#module " + name + "\n#scripts allow\nscript {\n    pub fn helper(x: int) -> int = x;\n}\n";
    }

    @Test
    @DisplayName("a module name that two files have is not offered")
    void duplicatedModule() {
        final String other = "#xini 1\n#module app.lib\n#scripts allow\nscript { }\n";

        assertThat(load("v = ${ helper(1) }\n", LIBRARY, other).render()).doesNotContain("add `use");
        assertThat(load("v = ${ helper(1) }\n", other, LIBRARY).render()).doesNotContain("add `use");
        assertThat(load("v = ${ app.lbi::helper(1) }\n", LIBRARY, other).render()).doesNotContain("did you mean");
    }

    @Test
    @DisplayName("a name behind a rejected import has only the help of the import")
    void rejectedImport() {
        final String text = load("script { use app.lbi::helper; }\nv = ${ helper(1) }\n", LIBRARY).render();

        assertThat(text).containsOnlyOnce("= help: ").contains("did you mean `app.lib`?");
    }

    @Test
    @DisplayName("a type of a key is written with the module that has it, and the file loads with it")
    void keyType() {
        final XiniLoadResult broken = load("z: Ticks = 5\n", LIBRARY);

        assertThat(broken.hasErrors()).isTrue();
        assertThat(broken.render()).contains("= help: write `app.lib::Ticks`");
        assertThat(load("z: app.lib::Ticks = 5tick\n", LIBRARY).codes()).isEmpty();
    }

    @Test
    @DisplayName("a script beside `secret` says only what is wrong")
    void secretScript() {
        final String text = load("secret v = ${ let a: Mode? = None; app.lbi::helper(1) }\n", LIBRARY).render();

        assertThat(text).doesNotContain("add `use").doesNotContain("did you mean");
    }
}
