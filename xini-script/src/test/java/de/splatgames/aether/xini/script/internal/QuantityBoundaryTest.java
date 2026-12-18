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

import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.internal.key.KeyLoads;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that quantity types cross the boundary between scripts and keys: computed keys, functions of sections and
 * script functions carry them nominally.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class QuantityBoundaryTest {
    /**
     * Header and unit declarations of a root file whose scripts run.
     */
    private static final String ROOT = """
            #xini 1
            #module app.main
            #scripts allow
            unit Ticks: long { t = 1, sec = 20t }
            unit Health: int { hp = 1, heart = 2hp }
            """;
    /**
     * The quantity type {@code Ticks} of {@link #ROOT}, written out.
     */
    private static final XiniType TICKS = XiniType.quantity("Ticks", XiniType.LONG,
            List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20)));

    @Test
    @DisplayName("computed-inferred: a computed key without annotation has the type of its unit literal")
    void computedInferred() {
        final KeyLoads loads = KeyLoads.files("root.xini", ROOT + "d = ${ 40t }\n");
        final CheckType type = loads.check("d").type();

        assertAll(
                () -> assertThat(loads.verdict("d")).isEqualTo("Ticks"),
                () -> assertThat(type.toKeyType()).isEqualTo(TICKS),
                () -> assertThat(type.origin()).isEqualTo(loads.file("root.xini").resource()));
    }

    @Test
    @DisplayName("computed-list: a list of a quantity type takes unit literals of every unit")
    void computedList() {
        final KeyLoads loads = KeyLoads.files("root.xini", ROOT + "w: List<Ticks> = ${ [20t, 2sec] }\n"
                + "v: List<Ticks> = ${ [20t, 2hp] }\n");

        assertAll(
                () -> assertThat(loads.verdict("w")).isEqualTo("List<Ticks>"),
                () -> assertThat(loads.verdict("v")).startsWith("XINI2301 "));
    }

    @Test
    @DisplayName("override-without-use: an override takes the quantity type of the key in another module unnamed")
    void overrideWithoutUse() {
        final String base = """
                #xini 1
                #module app.game
                pub unit Ticks: long { t = 1 }
                wait: Ticks = 40t
                """;
        final KeyLoads loads = KeyLoads.files("root.xini", """
                #xini 1
                #include 'base.xini'
                #scripts allow
                wait = ${ 80t }
                """, "base.xini", base);
        final KeyLoads number = KeyLoads.files("root.xini", """
                #xini 1
                #include 'base.xini'
                #scripts allow
                wait = ${ 80 }
                """, "base.xini", base);

        assertAll(
                () -> assertThat(loads.verdict("wait")).isEqualTo("Ticks"),
                () -> assertThat(loads.check("wait").type().origin()).isEqualTo(loads.file("base.xini").resource()),
                () -> assertThat(number.verdict("wait")).as("a number never conforms to a quantity type")
                        .startsWith("XINI2301 "));
    }

    @Test
    @DisplayName("fn-result: a function of a section and a script function return a quantity value")
    void functionResult() {
        final KeyLoads loads = KeyLoads.files("root.xini", ROOT + """
                script {
                  fn respawn_after(deaths: long) -> Ticks { 20t * deaths }
                }
                fn respawn_after(deaths: long) -> Ticks = 20t * deaths
                """);
        final ResourceId root = loads.file("root.xini").resource();
        final CheckType section = loads.load().evaluator().get(XiniScriptQueries.KEY_FACTS,
                loads.definition("root.xini", "respawn_after")).type();
        final FunctionResultType sectionResult = FunctionResultType.from(section.arguments().getLast());
        final XiniSymbol.Item item = (XiniSymbol.Item) ((Resolution.Found<XiniSymbol>) loads.scopes()
                .resolve(root, "respawn_after", XiniNamespace.VALUE).resolution()).symbol();
        final FunctionSignature signature = Objects.requireNonNull(loads.load().evaluator()
                .get(XiniScriptQueries.TYPE_TABLE, loads.load().key()).signature(item), "signature");
        final HostSignature host = Objects.requireNonNull(signature.toHostSignature(), "host signature");

        assertAll(
                () -> assertThat(loads.problems()).isEmpty(),
                () -> assertThat(section.arguments().getLast().origin()).isEqualTo(root),
                () -> assertThat(sectionResult).isNotNull().satisfies(result -> {
                    assertThat(result.kind()).isEqualTo(FunctionResultType.Kind.VALUE);
                    assertThat(result.valueType()).isEqualTo(TICKS);
                }),
                () -> assertThat(signature.result().origin()).isEqualTo(root),
                () -> assertThat(host.result().kind()).isEqualTo(FunctionResultType.Kind.VALUE),
                () -> assertThat(host.result().valueType()).isEqualTo(TICKS),
                () -> assertThat(host.parameters()).containsExactly(XiniType.LONG));
    }

    @Test
    @DisplayName("map-key-not-storable: a map with quantity keys is no type of a key")
    void mapKeyNotStorable() {
        final KeyLoads loads = KeyLoads.files("root.xini", ROOT + "m = ${ [1t: \"a\"] }\n"
                + "n = ${ { let r: Map<Ticks, string> = [1t: \"a\"]; r.len() } }\n");

        assertAll(
                () -> assertThat(loads.verdict("m")).startsWith("XINI2308 `Map<Ticks, string>` cannot be the type"
                        + " of a key"),
                () -> assertThat(loads.verdict("n")).isEqualTo("int"));
    }

    @Test
    @DisplayName("literal-secret-masked: a computed secret key never quotes its unit literal, a plain key does")
    void secretKeyMasksUnitLiterals() {
        final String secret = describe(KeyLoads.files("root.xini", ROOT + "secret v: Health = ${ 1hp1heart }\n"));
        final String plain = describe(KeyLoads.files("root.xini", ROOT + "v: Health = ${ 1hp1heart }\n"));

        assertAll(
                () -> assertThat(secret).contains("XINI2324").doesNotContain("1hp1heart", "heart"),
                () -> assertThat(plain).contains("XINI2324").contains("1hp1heart"));
    }

    /**
     * Writes every diagnostic of the checked key {@code v} of the root file, with its labels and notes.
     *
     * @param loads the load
     * @return one text with everything that a diagnostic of the key shows
     */
    @NotNull
    private static String describe(@NotNull final KeyLoads loads) {
        final StringBuilder all = new StringBuilder();
        for (final Diagnostic diagnostic : loads.load().evaluator().accumulated(XiniScriptQueries.CHECKED_KEY,
                loads.definition("root.xini", "v"), Accumulator.DIAGNOSTICS)) {
            all.append(diagnostic).append(diagnostic.message().toPlainString()).append(diagnostic.notes())
                    .append(diagnostic.labels()).append('\n');
        }
        return all.toString();
    }
}
