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

package de.splatgames.aether.xini.script.check;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks which receivers a built-in method may change, and the steps that the tree keeps.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TypeCheckerBuiltinPlaceTest {

    private static final String ITEMS = """
            struct Server { hosts: List<string>, ports: Map<string, List<int>> }
            const FIXED: List<int> = [1];
            fn list() -> List<int> { [1] }
            """;

    @NotNull
    private static CheckSupport.Outcome check(@NotNull final String body) {
        return CheckSupport.bodyWith(ITEMS, "given: Server, i: int", "int", body + " 0");
    }

    @ParameterizedTest
    @DisplayName("a mutable local and its parts can be changed")
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
            "let mut xs = [1]; xs.push(2); ~ xs.push(int:2)",
            "let mut xs = [1]; (xs).push(2); ~ xs.push(int:2)",
            "let mut s = given; s.hosts.push(\"a\"); ~ s.0.push(string:a)",
            "let mut s = given; (s.hosts).insert(i, \"a\"); ~ s.0.insert(i, string:a)",
            "let mut s = given; s.ports[\"a\"].push(1); ~ s.1[string:a].push(int:1)",
            "let mut s = given; s.ports[\"a\"].remove(0); ~ s.1[string:a].remove(int:0)",
            "let mut s = given; s.ports.insert(\"a\", [1]); ~ s.1.insert(string:a, [int:1])",
            "let mut t = ([1], 2); t.0.push(3); ~ t.0.push(int:3)",
            "let mut xs = [[1]]; xs[i].push(3); ~ xs[i].push(int:3)"
    })
    void changesPlaces(@NotNull final String body, @NotNull final String call) {
        final CheckSupport.Outcome outcome = check(body);

        assertThat(outcome.errors()).as(body).isEmpty();
        assertThat(CheckSupport.nodes(outcome.function().body())).extracting(CheckSupport::data).contains(call);
    }

    @Test
    @DisplayName("what is added decides the type of an empty list, also after it is read")
    void infersFromArguments() {
        assertThat(type("let mut xs = []; xs.push(1);")).isEqualTo("List<int>");
        assertThat(type("let mut xs = []; xs.push(1); xs.push(2L);")).isEqualTo("List<long>");
        assertThat(type("let mut xs = []; xs.push(2L); xs.push(1);")).isEqualTo("List<long>");
        assertThat(type("let mut m: Map<string, int> = [:]; m.insert(\"a\", 1);")).isEqualTo("Map<string, int>");
        assertThat(type("let mut fs = []; fs.push(|x| x); fs.push(|x: int| x);")).isEqualTo("List<fn(int) -> int>");
        assertThat(type("let mut fs = []; fs.push(|x: int| x); fs.push(|x| x);")).isEqualTo("List<fn(int) -> int>");
    }

    @ParameterizedTest
    @DisplayName("everything else stays as it is, with one report")
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
            "let xs = [1]; xs.push(2); ~ XINI2311",
            "let xs = []; xs.push(2); ~ XINI2311",
            "let s = given; s.hosts.push(\"a\"); ~ XINI2311",
            "given.hosts.push(\"a\"); ~ XINI2311",
            "FIXED.push(1); ~ XINI2311",
            "[1].push(1); ~ XINI2311",
            "[].push(1); ~ XINI2311",
            "list().push(1); ~ XINI2311",
            "let mut s = given; (if true { s } else { s }).hosts.push(\"a\"); ~ XINI2311",
            "let mut xs = [1]; let f = || xs.push(2); f(); ~ XINI2312",
            "let mut xs = [1]; xs.push(\"a\"); ~ XINI2301",
            "let mut xs = [1]; xs.push(); ~ XINI2305",
            "let mut n = 1; n.push(1); ~ XINI2209",
            "let xs = [1]; xs.push(\"a\"); ~ XINI2311",
            "let xs = [1]; xs.push(); ~ XINI2311",
            "let xs = [1]; xs.push(2, 3); ~ XINI2311",
            "let xs = [1]; xs.insert(\"a\", 2); ~ XINI2311"
    })
    void rejectsOthers(@NotNull final String body, @NotNull final String code) {
        final CheckSupport.Outcome outcome = check(body);

        assertThat(outcome.errors()).as(body + " " + outcome.codes()).hasSize(1);
        assertThat(outcome.codes()).contains(code);
    }

    @Test
    @DisplayName("the receiver of a declared method cannot be changed")
    void keepsSelf() {
        assertThat(CheckSupport.method(ITEMS + "impl Server { fn add(self) -> () { self.hosts.push(\"a\"); } }",
                "Server", 1).codes()).containsExactly("XINI2311");
    }

    @Test
    @DisplayName("an argument that never yields leaves the change out")
    void diverges() {
        final CheckSupport.Outcome outcome = CheckSupport.body("", "int", "let mut xs = [1]; xs.push(return 1)");

        assertThat(outcome.errors()).isEmpty();
        assertThat(CheckSupport.tail(outcome).type().name()).isEqualTo("never");
    }

    @NotNull
    private static String type(@NotNull final String body) {
        final CheckSupport.Outcome outcome = check(body);
        assertThat(outcome.errors()).as(body).isEmpty();
        return CheckSupport.letValue(outcome, 0).type().name();
    }
}
