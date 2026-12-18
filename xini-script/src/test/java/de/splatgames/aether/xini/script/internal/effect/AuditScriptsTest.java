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

package de.splatgames.aether.xini.script.internal.effect;

import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import de.splatgames.aether.nodes.pipeline.query.QueryListener;
import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.script.EffectSet;
import de.splatgames.aether.xini.script.ScriptEffects;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.audit.AuditedFile;
import de.splatgames.aether.xini.script.audit.AuditedScript.Effects;
import de.splatgames.aether.xini.script.audit.AuditedScript.Kind;
import de.splatgames.aether.xini.script.audit.AuditedScript;
import de.splatgames.aether.xini.script.internal.AuditLoads;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostGrants;
import de.splatgames.aether.xini.script.type.HostSignature;
import de.splatgames.aether.xini.script.type.HostSignatures;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies what the audit lists for each analysed script: its own host calls, capabilities, writes and symbols, the
 * effects through its calls, the externs of a file and its declared capabilities.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AuditScriptsTest {

    /**
     * Section scripts that call host functions in many places, use capabilities and write keys.
     */
    private static final String USES = AuditLoads.ALLOW + """
            script {
              extern fn f(x: int) -> int;
              extern fn g() -> int;
              extern clock;
              extern random;
              extern env("A");
            }
            arg = ${ host::f(host::g()) }
            closure = ${ [1].map(|x| x + host::f(x)).len() }
            arm = ${ match 1 { 1 => host::g(), _ => 0 } }
            time = ${ clock::unix_millis() + random::next_long() }
            var = ${ env::get("A") }
            ten = ${ host::g() + host::g() + host::g() + host::g() + host::g() + host::g() + host::g() + host::g() \
            + host::g() + host::g() }
            k = 0
            j = 0
            mut fn w() { self.k = 1; self.j += 2; }
            mut fn m() { self.w(); }
            """;

    @Test
    @DisplayName("each script lists the host functions, capabilities and writes of its own body, each name once")
    void ownUses() {
        final AuditLoads loads = AuditLoads.files("root.xini", USES);
        final List<AuditedScript> scripts = loads.audit().scripts();

        assertThat(scripts).extracting(AuditedScript::path, AuditedScript::hostFunctions,
                AuditedScript::capabilities, AuditedScript::writes).containsExactly(
                tuple(XiniPath.of("arg"), List.of("f", "g"), List.of(), List.of()),
                tuple(XiniPath.of("closure"), List.of("f"), List.of(), List.of()),
                tuple(XiniPath.of("arm"), List.of("g"), List.of(), List.of()),
                tuple(XiniPath.of("time"), List.of(), List.of("clock", "random"), List.of()),
                tuple(XiniPath.of("var"), List.of(), List.of("env:A"), List.of()),
                tuple(XiniPath.of("ten"), List.of("g"), List.of(), List.of()),
                tuple(XiniPath.of("w"), List.of(), List.of("write"), List.of(XiniPath.of("j"), XiniPath.of("k"))),
                tuple(XiniPath.of("m"), List.of(), List.of(), List.of()));
        assertThat(scripts).allSatisfy(script -> assertThat(script.analysed()).isTrue());
    }

    @Test
    @DisplayName("a mut fn that writes a key it names is not writes-open: the effect means keys unknown before the run")
    void staticWriteIsNotWritesOpen() {
        final AuditLoads loads = AuditLoads.files("root.xini", USES);

        assertAll(
                () -> assertThat(row(loads, "w").writes()).containsExactly(XiniPath.of("j"), XiniPath.of("k")),
                () -> assertThat(row(loads, "w").effects().writesOpen()).isFalse(),
                () -> assertThat(row(loads, "m").effects().writesOpen()).isFalse());
    }

    @Test
    @DisplayName("a definition that the file shadows is not analysed and lists nothing")
    void shadowedDefinitionIsNotAnalysed() {
        final AuditLoads loads = AuditLoads.files("root.xini", AuditLoads.ALLOW
                + "a = 1\nk = ${ host::f() }\nk = ${ clock::unix_millis() }\n"
                + "script {\n  extern fn f() -> int;\n  extern clock;\n}\n");
        final List<AuditedScript> scripts = loads.audit().scripts().stream()
                .filter(script -> XiniPath.of("k").equals(script.path())).toList();

        assertThat(scripts).extracting(AuditedScript::analysed, AuditedScript::hostFunctions,
                AuditedScript::capabilities, AuditedScript::effects).containsExactly(
                tuple(false, List.of(), List.of(), Effects.NONE),
                tuple(true, List.of(), List.of("clock"), new Effects(false, false, true, true, false)));
    }

    @Test
    @DisplayName("the effects of a script are those of the analysis, through the functions it calls")
    void effectsFollowTheAnalysis() {
        final AuditLoads loads = AuditLoads.files("root.xini", USES);
        final ScriptEffects effects = loads.evaluator().get(XiniScriptQueries.SCRIPT_EFFECTS, loads.key());
        final FileKey root = new FileKey(loads.key(), AuditLoads.id("root.xini"));

        assertAll(
                () -> assertThat(row(loads, "arg").effects()).isEqualTo(new Effects(false, false, true, false,
                        false)),
                () -> assertThat(row(loads, "time").effects()).isEqualTo(new Effects(false, false, true, true,
                        false)),
                () -> assertThat(row(loads, "var").effects()).isEqualTo(new Effects(false, false, true, false,
                        false)),
                () -> assertThat(row(loads, "w").effects()).isEqualTo(new Effects(false, false, false, false,
                        false)),
                () -> assertThat(row(loads, "m").effects()).isEqualTo(new Effects(false, false, false, false,
                        false)),
                () -> assertThat(effects.of(new KeyDefinition(root, XiniPath.of("m"))))
                        .isEqualTo(new EffectSet(false, false, false, false, true)));
    }

    @Test
    @DisplayName("items list their own uses, every item of a ring through a secret is secret, effects pass helpers")
    void items() {
        final AuditLoads loads = AuditLoads.files("root.xini", AuditLoads.ALLOW + """
                script {
                  extern fn h() -> int;
                  fn helper() -> int = host::h();
                  struct P { x: int }
                  impl P { fn m(self) -> int = host::h(); }
                  fn a() -> string = b();
                  fn b() -> string = c();
                  fn c() -> string = a() + root.pw;
                }
                secret pw = "x"
                secret [vault]
                token = ${ helper() }
                """);
        final List<AuditedScript> scripts = loads.audit().scripts();
        final AuditedScript token = row(loads, "vault.token");

        assertAll(
                () -> assertThat(scripts).filteredOn(script -> script.path() == null)
                        .extracting(AuditedScript::kind, AuditedScript::owner, AuditedScript::name,
                                AuditedScript::hostFunctions, AuditedScript::secret)
                        .containsExactly(
                                tuple(Kind.ITEM_FUNCTION, null, "helper", List.of("h"), false),
                                tuple(Kind.METHOD, "P", "m", List.of("h"), false),
                                tuple(Kind.ITEM_FUNCTION, null, "a", List.of(), true),
                                tuple(Kind.ITEM_FUNCTION, null, "b", List.of(), true),
                                tuple(Kind.ITEM_FUNCTION, null, "c", List.of(), true)),
                () -> assertThat(scripts).filteredOn(script -> "helper".equals(script.name()))
                        .extracting(AuditedScript::effects)
                        .containsExactly(new Effects(false, false, true, false, false)),
                () -> assertThat(token.secret()).isTrue(),
                () -> assertThat(token.hostFunctions()).isEmpty(),
                () -> assertThat(token.effects().usesHost()).isTrue());
    }

    @Test
    @DisplayName("an extern is bound when granted, used when a script of its file calls it, and keeps @volatile")
    void externs() {
        final AuditLoads loads = AuditLoads.files("root.xini", AuditLoads.ALLOW + """
                script {
                  extern fn bound(x: int) -> int;
                  extern fn unbound() -> int;
                  @volatile extern fn spare() -> int;
                  extern clock;
                  extern env("B");
                  extern env("A");
                }
                v = ${ host::bound(1) + host::unbound() }
                mut fn w() { }
                """).granted(HostGrants.NONE.withClock().withVariables(List.of("A", "B"))
                .withFunctions(HostSignatures.of(List.of(HostSignature.of("bound",
                        FunctionResultType.of(XiniType.INT), XiniType.INT)))), new QueryListener() {
                });
        final AuditedFile file = loads.file("root.xini");

        assertAll(
                () -> assertThat(file.externs()).extracting(AuditedFile.Extern::name, AuditedFile.Extern::line,
                        AuditedFile.Extern::column, AuditedFile.Extern::isVolatile, AuditedFile.Extern::bound,
                        AuditedFile.Extern::used).containsExactly(
                        tuple("bound", 4, 3, false, true, true),
                        tuple("unbound", 5, 3, false, false, true),
                        tuple("spare", 6, 3, true, false, false)),
                () -> assertThat(file.externs().getFirst().declared().parameterTypes())
                        .containsExactly(CheckType.INT),
                () -> assertThat(file.externs().getFirst().declared().result()).isEqualTo(CheckType.INT),
                () -> assertThat(file.capabilities()).containsExactly("clock", "env:A", "env:B", "write"));
    }

    @Test
    @DisplayName("a file that is not analysed lists no uses and no externs, whatever its script block declares")
    void notAnalysed() {
        final AuditLoads loads = AuditLoads.bytes(AuditLoads.utf8("root.xini", USES), StandardCharsets.UTF_8,
                XiniSymbols.builder().build(), ScriptCeiling.of(ScriptMode.DENY), LoadLimits.defaults());
        final AuditedFile file = loads.file("root.xini");

        assertAll(
                () -> assertThat(file.externs()).isEmpty(),
                () -> assertThat(file.capabilities()).containsExactly("write"),
                () -> assertThat(file.scripts()).allSatisfy(script -> {
                    assertThat(script.analysed()).isFalse();
                    assertThat(script.hostFunctions()).isEmpty();
                    assertThat(script.capabilities()).isEmpty();
                    assertThat(script.writes()).isEmpty();
                    assertThat(script.symbols()).isEmpty();
                    assertThat(script.effects()).isEqualTo(Effects.NONE);
                }));
    }

    @Test
    @DisplayName("a script lists the symbols it reads, and the file marks them as read by a script")
    void scriptSymbols() {
        final AuditLoads loads = AuditLoads.files("root.xini", AuditLoads.ALLOW + """
                #define REGION "eu"
                #define ZONE "a"
                v = ${ REGION + "-x" }
                w = ${ZONE}
                """);
        final AuditedFile file = loads.file("root.xini");

        assertAll(
                () -> assertThat(file.scripts()).extracting(AuditedScript::path, AuditedScript::symbols)
                        .containsExactly(tuple(XiniPath.of("v"), List.of("REGION"))),
                () -> assertThat(file.symbols()).extracting(AuditedFile.Symbol::name, AuditedFile.Symbol::value,
                        AuditedFile.Symbol::reference, AuditedFile.Symbol::script).containsExactly(
                        tuple("REGION", SymbolValue.ofString("eu"), false, true),
                        tuple("ZONE", SymbolValue.ofString("a"), true, false)));
    }

    @Test
    @DisplayName("of two definitions of one path in one file only the one that counts lists its uses")
    void duplicateDefinitions() {
        final AuditLoads loads = AuditLoads.files("root.xini", AuditLoads.ALLOW + """
                script { extern fn f(x: int) -> int; extern fn g() -> int; }
                a = ${ host::g() }
                a = ${ host::f(1) }
                local b = ${ host::g() }
                b = ${ 2 }
                """);
        final AuditedFile file = loads.file("root.xini");

        assertAll(
                () -> assertThat(file.scripts()).extracting(AuditedScript::path, AuditedScript::line,
                        AuditedScript::hostFunctions).containsExactly(
                        tuple(XiniPath.of("a"), 4, List.of()),
                        tuple(XiniPath.of("a"), 5, List.of("f")),
                        tuple(XiniPath.of("b"), 6, List.of()),
                        tuple(XiniPath.of("b"), 7, List.of())),
                () -> assertThat(file.scripts()).filteredOn(script -> script.line() != 5)
                        .extracting(AuditedScript::effects).containsOnly(Effects.NONE),
                () -> assertThat(file.externs()).extracting(AuditedFile.Extern::name, AuditedFile.Extern::used)
                        .containsExactly(tuple("f", true), tuple("g", false)));
    }

    @Test
    @DisplayName("the per-script facts of a large file come in slices, so one execution stays below the bound")
    void slices() {
        final int count = 2 * EffectNodes.SLICE + 3;
        final StringBuilder text = new StringBuilder(AuditLoads.ALLOW);
        for (int index = 0; index < count; index++) {
            text.append("v").append(index).append(" = ${ ").append(index).append(" }\n");
        }
        final List<String> ran = new ArrayList<>();
        final AuditLoads loads = AuditLoads.files("root.xini", text.toString()).granted(HostGrants.NONE,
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

        assertThat(loads.audit().scripts()).hasSize(count);
        assertThat(ran).filteredOn("xini.script.auditFacts"::equals).hasSize(3);
        assertThat(ran).filteredOn("xini.script.auditFile"::equals).hasSize(1);
    }

    /**
     * Finds the row of a section script by its path.
     *
     * @param loads the load
     * @param path the dotted path
     * @return the row
     */
    @NotNull
    private static AuditedScript row(@NotNull final AuditLoads loads, @NotNull final String path) {
        final XiniPath wanted = XiniPath.parse(path);
        return loads.audit().scripts().stream().filter(script -> wanted.equals(script.path())).findFirst()
                .orElseThrow(() -> new AssertionError("no script at " + path));
    }
}
