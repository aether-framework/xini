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

package de.splatgames.aether.xini.script.internal.key;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.script.name.ReadSet;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the help for a plain name that is the name of a key.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(60)
class PlainKeyHelpTest {

    /**
     * A section with keys and scripts, and the place of the tested value.
     */
    private static final String SERVER = """
            top: int = 1
            [server]
            slots: int = 4
            secret token = "abc"
            fn twice(x: int) -> int = x * 2
            mut fn raise(x: int) { self.slots = x; }
            check positive = self.slots > 0
            v = ${ %s }
            """;

    @ParameterizedTest(name = "{0}")
    @DisplayName("a key is offered with its section when the script can use it there, and never otherwise")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            slots * 4           | XINI2201 cannot find `slots` in this scope ~ \
            a key is read with its section: `self.slots`
            top + 1             | XINI2201 cannot find `top` in this scope ~ \
            a key is read with its section: `root.top`
            twice(2)            | XINI2201 cannot find `twice` in this scope ~ \
            a key is read with its section: `self.twice`
            slots(2)            | XINI2201 cannot find `slots` in this scope
            positive            | XINI2201 cannot find `positive` in this scope
            token               | XINI2201 cannot find `token` in this scope
            raise(2)            | XINI2201 cannot find `raise` in this scope
            v                   | XINI2201 cannot find `v` in this scope
            server              | XINI2201 cannot find `server` in this scope
            self.slot           | XINI2501 no key or section `server.slot` ~ did you mean `slots`?
            self.vv             | XINI2501 no key or section `server.vv`
            """)
    void values(@NotNull final String expression, @NotNull final String expected) {
        assertThat(KeyLoads.script(SERVER.formatted(expression)).verdict("server.v"))
                .isEqualTo(expected.replace(" ~ ", " | "));
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("a key is not offered where the script would not load with it")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            read-only slots: int = 4   | mut fn set(x: int) { slots = x; }
            slots: int = 4             | mut fn set(x: int) { slots[0] = x; }
            slots: List<int> = [1]     | mut fn set(x: int) { slots[0] = x; }
            fn slots(x: int) -> int = x | v = ${ slots * 2 }
            b = ${ self.v }            | v = ${ b }
            mut fn store(x: int) { }   | v = ${ self.stroe(1) }
            total: int = ${ 1 + 2 }    | mut fn set() { self.totla = 2; }
            slots: List<int> = [1]     | mut fn set() { self.slot[0] = 2; }
            read-only slots: int = 4   | mut fn set() { self.slot = 2; }
            """)
    void offersNoKeyThatWouldNotLoad(@NotNull final String key, @NotNull final String script) {
        final String name = script.startsWith("v =") ? "s.v" : "s.set";

        assertThat(KeyLoads.script("[s]\n" + key + "\n" + script + "\n").verdict(name))
                .doesNotContain("did you mean").doesNotContain("with its section");
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("a key that fits is offered, also behind one that does not")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            check porta = true^^portb: int = 1 | self.portx | did you mean `portb`?
            fn fact(n: int) -> int = n         | 1          | 1
            total: int = ${ 1 + 2 }            | self.totla | did you mean `total`?
            """)
    void offersTheOneThatFits(@NotNull final String key, @NotNull final String expression,
                              @NotNull final String expected) {
        final String verdict = KeyLoads.script("[s]\n" + key.replace("^^", "\n") + "\nv = ${ " + expression + " }\n")
                .verdict("s.v");

        assertThat(verdict).contains(expected.equals("1") ? "int" : expected);
    }

    @Test
    @DisplayName("a function that calls itself is offered its own key")
    void recursion() {
        assertThat(KeyLoads.script("[s]\nfn fact(n: int) -> int = if n < 2 { 1 } else { n * fact(n - 1) }\n")
                .verdict("s.fact")).contains("a key is read with its section: `self.fact`");
    }

    @Test
    @DisplayName("an assignment offers a key only where the function may write it")
    void assignments() {
        final String writer = "[s]\nslots: int = 4\n%sfn set(x: int) { slots = x; }\n";

        assertThat(KeyLoads.script(writer.formatted("mut ")).verdict("s.set"))
                .isEqualTo("XINI2201 cannot find `slots` in this scope"
                        + " | a key is written with its section: `self.slots`");
        assertThat(KeyLoads.script(writer.formatted("")).verdict("s.set"))
                .startsWith("XINI2201 cannot find `slots` in this scope").doesNotContain("section");
    }

    @Test
    @DisplayName("a secret script gets no help")
    void secretScripts() {
        assertThat(KeyLoads.script("[s]\nslots: int = 4\nsecret v = ${ slots * 4 }\n").verdict("s.v"))
                .contains("XINI2201").doesNotContain("self.slots");
    }

    @Test
    @DisplayName("a local with the name of a key keeps its meaning")
    void localsWin() {
        assertThat(KeyLoads.script("[s]\nslots: int = 4\nv = ${ let slots = 1; slots }\n").verdict("s.v"))
                .isEqualTo("int");
    }

    @Test
    @DisplayName("a file is offered the keys of the files it includes and not those of its includer")
    void includedFiles() {
        final KeyLoads loads = KeyLoads.files("root.xini", """
                #xini 1
                #scripts allow
                #include 'more.xini'
                [server]
                slots: int = 4
                v = ${ ports * 4 }
                """, "more.xini", """
                #xini 1
                #scripts allow
                [server]
                ports: int = 2
                w = ${ slots * 4 }
                """);

        assertThat(loads.verdict("root.xini", "server.v")).isEqualTo("XINI2201 cannot find `ports` in this scope"
                + " | a key is read with its section: `self.ports`");
        assertThat(loads.verdict("more.xini", "server.w")).isEqualTo("XINI2201 cannot find `slots` in this scope");
    }

    /**
     * Collects the reads of the key {@code s.v}.
     *
     * @param text the file
     * @return the reads
     */
    @NotNull
    private static ReadSet reads(@NotNull final String text) {
        final KeyLoads loads = KeyLoads.script(text);
        return new ReadCollector(loads.load().key().root(), XiniPath.of("s"), false, false, loads.table(),
                loads.scopes(), Diagnostics.create(), Budget.builder().build(), 0, true)
                .collect(Objects.requireNonNull(loads.keyScript("root.xini", "s.v").node(), "node"));
    }

    @Test
    @DisplayName("only a key that a script names changes what the script depends on")
    void otherKeysChangeNothing() {
        final String text = "[s]\nv = ${ slots * 4 }\n";
        final ReadSet before = reads(text);

        assertThat(reads(text + "other: int = 1\n[z]\nslots: int = 1\n")).isEqualTo(before);
        assertThat(reads(text + "slots: int = 1\n")).isNotEqualTo(before);
    }
}
