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

package de.splatgames.aether.xini.script.internal.item;

import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.xini.script.CheckedScript;
import de.splatgames.aether.xini.script.ItemRef;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.check.CheckedBody;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirMethod;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.internal.key.KeyLoads;
import de.splatgames.aether.xini.script.internal.key.ReadCollector;
import de.splatgames.aether.xini.script.name.ReadSet;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Verifies the checked bodies of functions, checks, methods and constants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class ItemChecksTest {
    private static final String ITEMS = """
            script {
                struct Point { x: int }
                impl Point {
                    fn plus(self, by: int) -> int = self.x + by + root.n;
                    fn make(by: int) -> Point = Point { x: by };
                }
                const LIMIT: int = 3;
                const WRONG: int = "a";
                fn item(a: int) -> int = a + root.n;
            }
            n = 1
            """;

    /**
     * Asks a query for an item of the root file.
     *
     * @param loads the load
     * @param query the query
     * @param owner type of a method, or {@code null}
     * @param name name of the item
     * @param <V> type of the result
     * @return the result
     */
    @NotNull
    private static <V> V ask(@NotNull final KeyLoads loads, @NotNull final QueryDef<ItemRef, V> query,
                             @Nullable final String owner, @NotNull final String name) {
        return loads.load().evaluator().get(query, new ItemRef(loads.file("root.xini"), owner, name));
    }

    @Test
    @DisplayName("the receiver is the first parameter of a method, and an associated function has none")
    void methods() {
        final KeyLoads loads = KeyLoads.script(ITEMS);
        final HirMethod method = ask(loads, XiniScriptQueries.METHOD_BODY, "Point", "plus");

        assertThat(method.parameters()).extracting(LocalId::name).containsExactly("self", "by");
        assertThat(method.body().type()).hasToString("int");
        assertThat(ask(loads, XiniScriptQueries.METHOD_BODY, "Point", "make").parameters())
                .extracting(LocalId::name).containsExactly("by");
    }

    @Test
    @DisplayName("the keys of an item are the paths that start at the root, not the fields of its receiver")
    void reads() {
        final KeyLoads loads = KeyLoads.script(ITEMS);

        for (final ReadSet reads : List.of(ask(loads, XiniScriptQueries.ITEM_READS, "Point", "plus"),
                ask(loads, XiniScriptQueries.ITEM_READS, null, "item"))) {
            assertThat(reads.sites()).singleElement()
                    .satisfies(site -> assertThat(loads.text("root.xini", site.span())).isEqualTo("root.n"));
        }
        assertThat(ask(loads, XiniScriptQueries.ITEM_READS, null, "LIMIT").sites()).isEmpty();
        assertThat(ask(loads, XiniScriptQueries.FUNCTION_BODY, null, "item").body().type()).hasToString("int");
    }

    @Test
    @DisplayName("a constant is checked against its type")
    void constants() {
        final KeyLoads loads = KeyLoads.script(ITEMS);
        final CheckedBody limit = ask(loads, XiniScriptQueries.CONSTANT_BODY, null, "LIMIT");

        assertThat(limit.locals()).isEmpty();
        assertThat(limit.body().tail()).isInstanceOf(HirExpr.Literal.class);
        assertThat(loads.problems()).singleElement().asString().startsWith("XINI2301 ");
    }

    @Test
    @DisplayName("a name without such an item is a defect of the caller")
    void unknown() {
        final KeyLoads loads = KeyLoads.script(ITEMS);

        assertThatExceptionOfType(QueryFailedException.class).isThrownBy(
                () -> ask(loads, XiniScriptQueries.METHOD_BODY, "Point", "gone")).havingCause()
                .withMessage("the file declares no accepted method of that name: gone");
        assertThatExceptionOfType(QueryFailedException.class).isThrownBy(
                () -> ask(loads, XiniScriptQueries.METHOD_BODY, null, "item")).havingCause()
                .withMessage("the file declares no accepted method of that name: item");
        assertThatExceptionOfType(QueryFailedException.class).isThrownBy(
                () -> ask(loads, XiniScriptQueries.CONSTANT_BODY, null, "item")).havingCause()
                .withMessage("the file declares no accepted constant of that name: item");
        assertThatExceptionOfType(QueryFailedException.class).isThrownBy(
                () -> ask(loads, XiniScriptQueries.ITEM_READS, "Point", "gone")).havingCause()
                .withMessage("the file declares no accepted item of that name: gone");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the body of a function in a section is checked against its signature")
    @CsvSource(delimiter = '~', quoteCharacter = '^', textBlock = """
            fn f(a: int, b: string) -> int = a + self.n       ~ a,b ~
            fn f(a: int) -> int { let c = a; return c; }      ~ a,c ~
            fn f(a: int) -> int = b                           ~ a   ~ XINI2201
            fn f(a: int) -> int = "a"                         ~ a   ~ XINI2301
            fn f(a: int) -> int = self.gone                   ~ a   ~ XINI2501
            fn f(a: int) -> int { return "a"; }               ~ a   ~ XINI2301
            fn f(a: int, a: int) -> int = 1                   ~ a,_ ~ XINI2203
            """)
    void functions(@NotNull final String text, @NotNull final String locals,
                   @Nullable final String code) {
        final KeyLoads loads = KeyLoads.script("[s]\nn = 1\n" + text + "\n");
        final CheckedScript function = loads.check("s.f");

        assertThat(String.join(",", function.body().locals().stream().map(LocalId::name).toList()))
                .isEqualTo(locals);
        assertThat(function.type().toString()).startsWith("fn(int");
        assertThat(loads.problems()).extracting(line -> line.substring(0, 8))
                .containsExactlyElementsOf(code == null ? List.of() : List.of(code));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the body of a check gives a truth value or a result")
    @CsvSource(delimiter = '~', quoteCharacter = '^', textBlock = """
            self.n > 0                                    ~ boolean
            self.n > 0 && root.s.n < 9                    ~ boolean
            self.gone > 0                                 ~ XINI2501
            """)
    void checks(@NotNull final String text, @NotNull final String expected) {
        assertThat(KeyLoads.script("[s]\nn = 1\ncheck c = " + text + "\n").verdict("s.c")).startsWith(expected);
    }

    @Test
    @DisplayName("the methods that a path can end on are the built-in methods of a section")
    void sectionMethods() {
        assertThat(ReadCollector.sectionMethods(0)).containsExactlyInAnyOrder("keys", "sections", "has", "get");
        assertThat(ReadCollector.sectionMethods(1)).containsExactlyInAnyOrder("keys", "sections", "has", "get",
                "to_string", "type_name");
    }
}
