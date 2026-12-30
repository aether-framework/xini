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

import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.CheckedScript;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.internal.key.KeyLoads;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.name.ReadSet;
import de.splatgames.aether.xini.script.name.ReadSite;
import de.splatgames.aether.xini.script.name.WriteSite;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.KeyFacts;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a checked script depends on the types of other keys and never on their values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class ConfigurationInvariantTest {
    private static final String ROOT = """
            #xini 1
            #include 'base.xini'
            #scripts allow
            near = "%s"
            secret code: int = %s
            v: int = ${ self.port + base::port + self.code + self.near + root.db.f(1) + root.gone }
            %s
            """;

    private static final String BASE = """
            #xini 1
            #module base
            #scripts allow
            port = %s
            [db]
            user = "%s"
            fn f(x: int) -> int = x
            """;

    /**
     * Collects everything that the check of {@code v} is made of.
     *
     * @param loads the load
     * @return results in a fixed order
     */
    @NotNull
    private static List<Object> inputs(@NotNull final KeyLoads loads) {
        final QueryEvaluator evaluator = loads.load().evaluator();
        final KeyDefinition definition = loads.definition("root.xini", "v");
        final CheckedScript script = loads.check("v");
        final List<Object> result = new ArrayList<>(List.of(loads.table(), loads.keyScript("root.xini", "v"),
                evaluator.get(XiniScriptQueries.KEY_READS, definition),
                evaluator.get(XiniScriptQueries.KEY_FACTS, definition), loads.scopes(),
                evaluator.get(XiniScriptQueries.TYPE_TABLE, loads.load().key()),
                evaluator.get(XiniModelQueries.ACTIVE_ITEMS, definition.file()), script.reads(), script.facts(),
                script.type(), script.secretReads()));
        for (final KeyDefinition read : List.of(loads.definition("root.xini", "near"),
                loads.definition("root.xini", "code"), loads.definition("base.xini", "port"),
                loads.definition("base.xini", "db.f"))) {
            result.add(evaluator.get(XiniScriptQueries.KEY_FACTS, read));
        }
        return result;
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("another value of the same type changes nothing that the check of a script is made of")
    @CsvSource(delimiter = '|', textBlock = """
            another file | abc | 111 | 2 = 2  | 7   | someone else
            above        | xyz | 222 | 2 = 2  | 1   | u
            below        | abc | 111 | a = [1] | 1   | u
            everything   | xyz | 222 | a = [1] | 777 | another
            """)
    void valuesAreNotSeen(@NotNull final String edit, @NotNull final String near, @NotNull final String code,
                          @NotNull final String below, @NotNull final String port, @NotNull final String user) {
        final KeyLoads before = KeyLoads.files("root.xini", ROOT.formatted("abc", "111", "z = 1"),
                "base.xini", BASE.formatted("1", "u"));
        final KeyLoads after = KeyLoads.files("root.xini", ROOT.formatted(near, code, "z = 22222"),
                "base.xini", BASE.formatted(port, user));
        final KeyLoads longer = KeyLoads.files("root.xini",
                ROOT.formatted(near, code, "z = 1\n# " + below), "base.xini", BASE.formatted(port, user));

        assertThat(inputs(after)).as(edit).isEqualTo(inputs(before));
        assertThat(inputs(longer)).as(edit).isEqualTo(inputs(before));
        assertThat(after.verdict("v")).isEqualTo(before.verdict("v"))
                .contains("XINI2501 there is no key or section `gone`");
    }

    @Test
    @DisplayName("another type, a mark or another path changes what the check is made of")
    void typesAreSeen() {
        final KeyLoads before = KeyLoads.files("root.xini", ROOT.formatted("abc", "1", ""),
                "base.xini", BASE.formatted("1", "u"));
        final KeyLoads type = KeyLoads.files("root.xini", ROOT.formatted("abc", "1", ""),
                "base.xini", BASE.formatted("true", "u"));
        final KeyLoads mark = KeyLoads.files("root.xini", ROOT.formatted("abc", "1", ""),
                "base.xini", BASE.formatted("1", "u").replace("port", "secret port"));

        assertThat(type.check("v").facts()).isNotEqualTo(before.check("v").facts());
        assertThat(mark.check("v").facts()).isNotEqualTo(before.check("v").facts());
        assertThat(mark.table()).isNotEqualTo(before.table());
    }

    @Test
    @DisplayName("asking again gives the same objects and the same diagnostics")
    void repeated() {
        final String base = BASE.formatted("1", "u");
        final KeyLoads first = KeyLoads.files("root.xini", ROOT.formatted("a", "1", ""), "base.xini", base);
        final KeyLoads second = KeyLoads.files("root.xini", ROOT.formatted("a", "1", ""), "base.xini", base);
        final CheckedScript script = first.check("v");

        assertThat(first.check("v")).isSameAs(script);
        assertThat(second.load().evaluator().get(XiniScriptQueries.KEY_FACTS,
                second.definition("base.xini", "port")).type()).hasToString("int");
        assertThat(inputs(second)).isEqualTo(inputs(first));
        assertThat(second.verdict("v")).isEqualTo(first.verdict("v"));
    }

    @Test
    @DisplayName("results compare by what they hold")
    void values() {
        final KeyLoads loads = KeyLoads.files("root.xini", ROOT.formatted("a", "1", ""),
                "base.xini", BASE.formatted("1", "u"));
        final KeyFacts facts = loads.check("v").facts().get(
                new ConfigurationTarget.Key(XiniPath.parse("near"), null));
        final KeyFacts same = new KeyFacts(facts.file(), facts.form(), facts.type(), facts.declared(),
                facts.secret(), facts.runs(), facts.deprecated());
        final ReadSite site = loads.check("v").reads().sites().getFirst();
        final Span span = site.span();
        final ReadSite section = new ReadSite(span, new ConfigurationTarget.Section(XiniPath.parse("near")));

        assertThat(same).isEqualTo(facts).hasSameHashCodeAs(facts);
        assertThat(new KeyFacts(facts.file(), facts.form(), facts.type(), facts.declared(), !facts.secret(),
                facts.runs(), facts.deprecated())).isNotEqualTo(facts).doesNotHaveSameHashCodeAs(facts);
        assertThat(new KeyFacts(facts.file(), KeyFacts.Form.COMPUTED, facts.type(), facts.declared(),
                facts.secret(), facts.runs(), facts.deprecated())).isNotEqualTo(facts);
        assertThat(new KeyFacts(facts.file(), facts.form(), CheckType.ERROR, facts.declared(), facts.secret(),
                facts.runs(), facts.deprecated())).isNotEqualTo(facts);
        final WriteSite write = new WriteSite(span, site.target());
        assertThat(ReadSet.of(List.of(site), List.of(), List.of()))
                .isEqualTo(ReadSet.of(List.of(site), List.of(), List.of()))
                .isNotEqualTo(ReadSet.of(List.of(site), List.of(write), List.of()))
                .hasSameHashCodeAs(ReadSet.of(List.of(site), List.of(), List.of()))
                .isNotEqualTo(ReadSet.of(List.of(section), List.of(), List.of()))
                .isNotEqualTo(ReadSet.of(List.of(site), List.of(), List.of(span)));
        assertThat(new ConfigurationTarget.Key(XiniPath.parse("near"), null)).isNotEqualTo(
                new ConfigurationTarget.Key(XiniPath.parse("near"), facts.file()));
        assertThat(loads.definition("root.xini", "v")).isEqualTo(loads.definition("root.xini", "v"))
                .isNotEqualTo(loads.definition("base.xini", "v"));
    }

    @Test
    @DisplayName("a new value of a script that keeps its type is not seen by a reader, whichever key is asked first")
    void inferredTypes() {
        final KeyLoads before = KeyLoads.script("r = ${ self.a + 1 }\na = ${ self.b }\nb = ${ 1 }\n");
        final KeyLoads after = KeyLoads.script("r = ${ self.a + 1 }\na = ${ self.b }\nb = ${ 7 * 222 }\n");
        final KeyLoads type = KeyLoads.script("r = ${ self.a + 1 }\na = ${ self.b }\nb = ${ 2L }\n");
        after.check("b");
        after.check("a");

        assertThat(after.check("r").facts()).isEqualTo(before.check("r").facts());
        assertThat(after.check("r").reads()).isEqualTo(before.check("r").reads());
        assertThat(before.verdict("r")).isEqualTo("int");
        assertThat(type.check("r").facts()).isNotEqualTo(before.check("r").facts());
        assertThat(type.verdict("r")).isEqualTo("long");
        for (final String path : List.of("a", "b")) {
            assertThat(after.load().evaluator().get(XiniScriptQueries.KEY_FACTS,
                    after.definition("root.xini", path))).isEqualTo(before.load().evaluator().get(
                    XiniScriptQueries.KEY_FACTS, before.definition("root.xini", path)));
        }
    }
}
