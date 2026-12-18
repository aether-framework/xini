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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import de.splatgames.aether.nodes.pipeline.query.QueryListener;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.EffectSet;
import de.splatgames.aether.xini.script.ItemRef;
import de.splatgames.aether.xini.script.ScriptEffects;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.internal.effect.EffectNodes;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import de.splatgames.aether.xini.script.type.HostGrants;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies what the analysis of a load tells about each script, the warning about write grants, the redundant
 * {@code final}, the calls that a constant cannot make, and that the analysis works in slices.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(120)
class EffectsTest {

    /**
     * Loads a root file with grants.
     *
     * @param grants the grants of the host
     * @param text text after the header
     * @param listener records the executed queries
     * @return the load
     */
    @NotNull
    private static KeyLoads granted(@NotNull final HostGrants grants, @NotNull final String text,
                                    @NotNull final QueryListener listener) {
        final KeyLoads source = KeyLoads.script(text);
        final LoadKey key = source.load().key();
        return new KeyLoads(new ScriptLoads.Load(key, QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, Objects.requireNonNull(
                        source.load().evaluator().inputOrNull(XiniModelQueries.LOAD_OPTIONS, key), "options"))
                .input(XiniScriptQueries.HOST_GRANTS, key, grants).listener(listener).build()));
    }

    /**
     * Records nothing.
     */
    private static final QueryListener QUIET = new QueryListener() {
    };

    @ParameterizedTest(name = "{0}")
    @DisplayName("each flag reaches the scripts that call its source through items and section functions")
    @CsvSource(delimiter = '~', textBlock = """
            v  ~ script { extern fn f() -> int; }#v = ${ host::f() }                                    ~ 00100
            v  ~ script { @volatile extern fn f() -> int; fn g() -> int = host::f(); }#v = ${ g() }     ~ 00110
            v  ~ script { extern clock; }#fn t() -> long = clock::unix_millis()#v = ${ self.t() }     ~ 00110
            v  ~ script { extern env("A"); }#v = ${ env::get("A") }                                    ~ 00100
            v  ~ script { fn g(s: Section) -> bool = s.get("x") != None; }#v = ${ g(self) }           ~ 01000
            v  ~ secret pw = "x"#secret fn p() -> string = self.pw#fn q() -> int = 1#v = ${ self.q() } ~ 00000
            v  ~ secret pw = "x"#secret fn p() -> string = self.pw#secret v = ${ self.p() }           ~ 10000
            m  ~ k = 0#mut fn w() { self.k = 1; }#mut fn m() { self.w(); }                          ~ 00001
            m  ~ secret k = 0#mut fn w() { self.k = 1; }#mut fn m() { self.w(); }                   ~ 00000
            """)
    void flags(@NotNull final String path, @NotNull final String text, @NotNull final String expected) {
        final KeyLoads loads = KeyLoads.script(text.replace('#', '\n') + "\n");
        final EffectSet found = loads.effects().of(loads.definition("root.xini", path));

        assertThat("" + bit(found.readsSecret()) + bit(found.readsDynamically()) + bit(found.usesHost())
                + bit(found.isVolatile()) + bit(found.writesOpen())).isEqualTo(expected);
    }

    /**
     * Writes a flag as a digit.
     *
     * @param flag the flag
     * @return {@code 1} or {@code 0}
     */
    private static char bit(final boolean flag) {
        return flag ? '1' : '0';
    }

    @Test
    @DisplayName("items have effects of their own, and a script or item that is not known has none")
    void items() {
        final KeyLoads loads = KeyLoads.script("script { @volatile extern fn f() -> int; fn g() -> int = host::f();"
                + " fn h() -> int = g(); const C: int = 1; }\nv = ${ h() + C }\n");
        final ScriptEffects effects = loads.effects();

        assertThat(effects.of(new ItemRef(loads.file("root.xini"), "h")))
                .isEqualTo(new EffectSet(false, false, true, true, false));
        assertThat(effects.of(new ItemRef(loads.file("root.xini"), "C"))).isEqualTo(EffectSet.NONE);
        assertThat(effects.of(new ItemRef(loads.file("root.xini"), "nope"))).isEqualTo(EffectSet.NONE);
        assertThat(effects.of(loads.definition("root.xini", "nope"))).isEqualTo(EffectSet.NONE);
        assertThat(effects.declaresSecret(loads.definition("root.xini", "nope"))).isFalse();
        assertThat(effects.toString()).isEqualTo("ScriptEffects[1 scripts and 2 items with effects, 0 say secret]");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a mut fn warns without a write grant, at its first write that no prefix covers, and not otherwise")
    @CsvSource(delimiter = '~', textBlock = """
            none ~ XINI2610 `a.w` needs the write capability, which is not granted; calls will be denied | grant \
            writes with `ScriptPolicy.allowWrites`, or below a prefix of `a.w` with `allowWritesBelow`
            all     ~
            a       ~
            a.b ~ XINI2610 `a.w` needs the write capability, which is not granted; calls will be denied | grant \
            writes with `ScriptPolicy.allowWrites`, or below a prefix of `a.w` with `allowWritesBelow` | \
            no granted prefix covers this key \
            (self.ab = 2;)
            ab ~ XINI2610 `a.w` needs the write capability, which is not granted; calls will be denied | grant \
            writes with `ScriptPolicy.allowWrites`, or below a prefix of `a.w` with `allowWritesBelow` | \
            no granted prefix covers this key \
            (self.b = 1;)
            """)
    void grants(@NotNull final String grant, @Nullable final String expected) {
        final HostGrants grants = switch (grant) {
            case "none" -> HostGrants.NONE;
            case "all" -> HostGrants.NONE.withWrites();
            default -> HostGrants.NONE.withWritesBelow(List.of(XiniPath.parse(grant)));
        };
        final KeyLoads loads = granted(grants, "[a]\nb = 0\nab = 0\nmut fn w() { self.b = 1; self.ab = 2; }\n",
                QUIET);

        assertThat(loads.checked()).filteredOn(line -> line.startsWith("XINI2610"))
                .containsExactlyElementsOf(expected == null ? List.of() : List.of(expected));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a call of a mut fn that writes beyond the grant warns at the call, through chains and recursion")
    @CsvSource(delimiter = '~', textBlock = """
            mut fn o() { self.i(); }#mut fn i() { self.j(); }#mut fn j() { self.k = 1; self.o(); } ~ \
            XINI2610 `a.i` XINI2610 `a.j` XINI2610 `a.o`
            mut fn o() { self.i(); }#mut fn i() { self.b = 1; } ~ ''
            mut fn o() { self.o(); self.b = 1; } ~ ''
            mut fn o() { self.i(); self.i(); }#mut fn i() { self.k = 1; } ~ XINI2610 `a.i` XINI2610 `a.o`
            mut fn o() { self.f(); }#fn f() -> int = 1 ~ ''
            """)
    void transitiveWrites(@NotNull final String body, @NotNull final String expected) {
        final KeyLoads loads = granted(HostGrants.NONE.withWritesBelow(List.of(XiniPath.parse("a.b"))),
                "[a]\nb = 0\nk = 0\n" + body.replace('#', '\n') + "\n", QUIET);

        final List<String> found = loads.checked().stream().filter(line -> line.startsWith("XINI2610"))
                .map(line -> line.substring(0, line.indexOf(" needs"))).sorted().toList();
        assertThat(String.join(" ", found)).isEqualTo(expected.replace("''", "").trim());
    }

    @Test
    @DisplayName("the call of a mut fn that is not covered is the label of the warning, with the help that users see")
    void callLabel() {
        final KeyLoads loads = granted(HostGrants.NONE.withWritesBelow(List.of(XiniPath.parse("a.b"))),
                "[a]\nk = 0\nmut fn i() { self.k = 1; }\nmut fn o() { self.i(); }\n", QUIET);

        assertThat(loads.checked()).filteredOn(line -> line.startsWith("XINI2610 `a.o`")).singleElement()
                .asString().contains("allowWrites").contains("allowWritesBelow")
                .contains("| calls `a.i`, which writes a key no granted prefix covers (self.i)");
    }

    @Test
    @DisplayName("a ring of three mut fn with one uncovered write warns each once, the writer at its write")
    void ringWarnsOnce() {
        final KeyLoads loads = granted(HostGrants.NONE.withWritesBelow(List.of(XiniPath.parse("a.b"))),
                "[a]\nb = 0\nk = 0\nmut fn x() { self.b = 1; self.y(); }\nmut fn y() { self.z(); }\n"
                        + "mut fn z() { self.k = 1; self.x(); }\n", QUIET);

        assertThat(loads.checked()).filteredOn(line -> line.startsWith("XINI2610")).map(line -> line.substring(
                        line.lastIndexOf(" | ") + 3))
                .containsExactlyInAnyOrder("no granted prefix covers this key (self.k = 1;)",
                        "calls `a.z`, which writes a key no granted prefix covers (self.z)",
                        "calls `a.y`, which writes a key no granted prefix covers (self.y)");
    }

    @Test
    @DisplayName("the direct writes and mut fn calls of a script are listed in source order, once per site")
    void directWritesAndCalls() {
        final KeyLoads loads = KeyLoads.script("[a]\nk = 0\nj = 0\n"
                + "mut fn b() { self.k = 1; self.j = 2; self.k = 3; }\n"
                + "mut fn c() { self.b(); self.d(); self.b(); }\n"
                + "mut fn d() { self.c(); }\n"
                + "fn p() -> int = 1\n"
                + "mut fn e() { self.k = self.p(); }\n");
        final ScriptEffects effects = loads.effects();

        assertThat(effects.writes(loads.definition("root.xini", "a.b")))
                .containsExactly(XiniPath.parse("a.k"), XiniPath.parse("a.j"), XiniPath.parse("a.k"));
        assertThat(effects.writingCalls(loads.definition("root.xini", "a.b"))).isEmpty();
        assertThat(effects.writes(loads.definition("root.xini", "a.c"))).isEmpty();
        assertThat(effects.writingCalls(loads.definition("root.xini", "a.c"))).containsExactly(
                loads.definition("root.xini", "a.b"), loads.definition("root.xini", "a.d"),
                loads.definition("root.xini", "a.b"));
        assertThat(effects.writingCalls(loads.definition("root.xini", "a.d")))
                .containsExactly(loads.definition("root.xini", "a.c"));
        assertThat(effects.writes(loads.definition("root.xini", "a.e"))).containsExactly(XiniPath.parse("a.k"));
        assertThat(effects.writingCalls(loads.definition("root.xini", "a.e"))).isEmpty();
        assertThat(effects.writes(loads.definition("root.xini", "nope"))).isEmpty();
        assertThat(effects.writingCalls(loads.definition("root.xini", "nope"))).isEmpty();
        assertThat(effects).isEqualTo(loads.effects());
    }

    @Test
    @DisplayName("the grants of a load survive the rebuild of its evaluator")
    void grantsSurviveRebuild() {
        final String text = KeyLoads.ALLOW + "k = 0\nmut fn w() { self.k = 1; }\n";
        final KeyLoads plain = KeyLoads.of(ScriptLoads.files(Map.of("root.xini", text), "root.xini"));
        final KeyLoads granted = KeyLoads.of(ScriptLoads.files(Map.of("root.xini", text), "root.xini",
                XiniSymbols.platform(), Cancellation.NONE, ScriptCeiling.of(ScriptMode.ALLOW),
                HostGrants.NONE.withWrites()));

        assertThat(plain.checked()).anyMatch(line -> line.startsWith("XINI2610"));
        assertThat(granted.checked()).noneMatch(line -> line.startsWith("XINI2610"));
        assertThat(granted.withDeclaredTypes().checked()).noneMatch(line -> line.startsWith("XINI2610"));
    }

    @Test
    @DisplayName("the write grants check no body: after the effects, they run alone")
    void grantsCheckNoBody() {
        final List<String> ran = new ArrayList<>();
        final KeyLoads loads = granted(HostGrants.NONE.withWrites(), "k = 0\nmut fn w() { self.k = 1; }\n",
                new QueryListener() {
                    /**
                     * Records the query of one frame.
                     *
                     * @param frame executed frame
                     * @param nanos execution time
                     */
                    @Override
                    public void executed(@NotNull final QueryFrame frame, final long nanos) {
                        ran.add(frame.query().name());
                    }
                });

        loads.effects();
        assertThat(ran).contains(XiniScriptQueries.CHECKED_KEY.name(), KeyQueries.KEY_EFFECTS.name())
                .doesNotContain(KeyQueries.WRITE_GRANTS.name());
        ran.clear();
        assertThat(loads.load().evaluator().get(KeyQueries.WRITE_GRANTS, loads.load().key())).isTrue();
        assertThat(ran).containsExactly(KeyQueries.WRITE_GRANTS.name());
    }

    @Test
    @DisplayName("a value that changes in another file changes neither the direct facts nor the effects")
    void valuesElsewhereDoNotMatter() {
        final String root = "#xini 1\n#include 'data.xini'\n#scripts allow\nsecret pw = \"x\"\n"
                + "script { fn f() -> string = root.pw; }\nv = ${ f() + data::n }\nmut fn w() { self.pw = \"y\"; }\n";
        final KeyLoads first = KeyLoads.files("root.xini", root, "data.xini", "#xini 1\n#module data\nn = \"1\"\n");
        final KeyLoads second = KeyLoads.files("root.xini", root, "data.xini",
                "#xini 1\n#module data\nn = \"a much longer value than before\"\n");

        assertThat(second.effects()).isEqualTo(first.effects());
        assertThat(second.load().evaluator().get(KeyQueries.KEY_EFFECTS, second.definition("root.xini", "v")))
                .isEqualTo(first.load().evaluator().get(KeyQueries.KEY_EFFECTS, first.definition("root.xini", "v")));
        assertThat(second.check("v")).isEqualTo(first.check("v"));
        assertThat(second.checked()).isEqualTo(first.checked());
    }

    @Test
    @DisplayName("the analysis demands one slice per few thousand scripts, so a large load stays below the bound")
    void slices() {
        final int count = 2 * EffectNodes.SLICE + 3;
        final StringBuilder text = new StringBuilder("secret pw = \"x\"\n");
        for (int index = 0; index < count; index++) {
            text.append("v").append(index).append(" = ${ ").append(index == count - 1 ? "self.pw" : "1")
                    .append(" }\n");
        }
        final List<String> ran = new ArrayList<>();
        final KeyLoads loads = granted(HostGrants.NONE, text.toString(), new QueryListener() {
            /**
             * Records the query of one frame.
             *
             * @param frame executed frame
             * @param nanos execution time
             */
            @Override
            public void executed(@NotNull final QueryFrame frame, final long nanos) {
                ran.add(frame.query().name());
            }
        });

        assertThat(loads.checked()).containsExactly("XINI2506 this value is derived from the secret `pw`; mark it"
                + " `secret` | write `secret` before `v" + (count - 1) + "` | the secret is read here (self.pw)");
        assertThat(ran).filteredOn(KeyQueries.EFFECT_SLICE.name()::equals).hasSize(3);
        assertThat(ran).filteredOn(XiniScriptQueries.SCRIPT_EFFECTS.name()::equals).hasSize(1);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a constant cannot call a host function or use a capability")
    @CsvSource(delimiter = '~', textBlock = """
            script { extern fn f() -> int; const C: int = host::f(); }#v = ${ C } ~ XINI2317 a constant cannot call \
            a host function
            script { extern clock; const C: long = clock::unix_millis(); }#v = ${ C } ~ XINI2317 a constant cannot \
            use `clock`
            script { extern env("A"); const C: string? = env::get("A"); }#v = ${ C } ~ XINI2317 a constant cannot \
            use `env`
            """)
    void constants(@NotNull final String text, @NotNull final String expected) {
        assertThat(KeyLoads.script(text.replace('#', '\n') + "\n").checked())
                .as("the host grants nothing, which the bindings report").hasSize(2).endsWith(expected);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("final written on a script key of an allow file is redundant; inherited or elsewhere it is not")
    @CsvSource(delimiter = '~', textBlock = """
            allow|final v = ${ 1 }              ~ 1
            allow|final fn f() -> int = 1       ~ 1
            allow|final mut fn f() { }          ~ 1
            allow|final k = 1                   ~ 0
            allow|final [s]|v = ${ 1 }          ~ 0
            deny|final v = ${ 1 }               ~ 0
            """)
    void redundantFinal(@NotNull final String text, final int expected) {
        final KeyLoads loads = KeyLoads.files("root.xini", "#xini 1\n#scripts " + text.replace('|', '\n') + "\n");

        assertThat(loads.checked()).filteredOn(line -> line.startsWith("XINI2808")).hasSize(expected)
                .allMatch(line -> line.equals("XINI2808 `final` is redundant: script keys are closed by default"
                        + " | remove `final`"));
    }
}
