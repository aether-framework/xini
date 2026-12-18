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

import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.script.audit.AuditedFile;
import de.splatgames.aether.xini.script.audit.AuditedScript;
import de.splatgames.aether.xini.script.audit.XiniAuditReport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that the script rows of the audit hold no byte of a secret, and that the audit evaluates no script.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AuditSecretTest {

    /**
     * The secret; its letters occur nowhere else in the fixture.
     */
    private static final String MARKER = "QZJVWKZQ";

    /**
     * Secrets as a literal, in computed bodies, in a function, as a host argument and as symbol values.
     */
    private static final String SECRETS = AuditLoads.ALLOW + """
            #define DEF "QZJVWKZQ"
            #define MIX "QZJVWKZQ"
            script { extern fn f(s: string) -> string; fn plain() -> int = 1; }
            secret lit = "QZJVWKZQ"
            secret body = ${ "QZJVWKZQ" + "" }
            secret fn sf() -> string = "QZJVWKZQ"
            secret call = ${ host::f("QZJVWKZQ") }
            secret hs = ${HOSTSYM}
            secret ds = ${DEF}
            secret mixed = ${ MIX + "-" }
            """;

    @Test
    @DisplayName("no row of a script holds a secret, a symbol value that a secret reads, or a source line")
    void holdsNoSecret() {
        final AuditLoads loads = AuditLoads.bytes(AuditLoads.utf8("root.xini", SECRETS), StandardCharsets.UTF_8,
                XiniSymbols.builder().define("HOSTSYM", MARKER).build(), ScriptCeiling.of(ScriptMode.ALLOW),
                LoadLimits.defaults());
        final XiniAuditReport report = loads.audit();
        final StringBuilder rows = new StringBuilder(report.toString()).append(report.scripts())
                .append(report.secrets()).append(report.overrides()).append(report.includes());
        for (final AuditedFile file : report.files()) {
            rows.append(file).append(file.symbols()).append(file.symbolReferences()).append(file.secrets())
                    .append(file.externs()).append(file.capabilities());
        }
        for (final AuditedScript script : report.scripts()) {
            rows.append(script).append(script.hostFunctions()).append(script.capabilities())
                    .append(script.writes()).append(script.symbols()).append(script.effects());
        }
        final String text = rows.toString();
        final AuditedFile root = loads.file("root.xini");

        assertAll(
                () -> assertThat(SECRETS).contains(MARKER),
                () -> assertThat(XiniSymbols.builder().define("HOSTSYM", MARKER).build().find("HOSTSYM"))
                        .isEqualTo(SymbolValue.ofString(MARKER)),
                () -> assertThat(root.symbols()).extracting(AuditedFile.Symbol::name, AuditedFile.Symbol::masked,
                        AuditedFile.Symbol::value).containsExactly(tuple("DEF", true, null),
                        tuple("HOSTSYM", true, null), tuple("MIX", true, null)),
                () -> assertThat(report.scripts()).extracting(AuditedScript::path, AuditedScript::name,
                        AuditedScript::secret, AuditedScript::hostFunctions, AuditedScript::symbols)
                        .containsExactly(
                                tuple(null, "plain", false, List.of(), List.of()),
                                tuple(XiniPath.of("body"), null, true, List.of(), List.of()),
                                tuple(XiniPath.of("sf"), null, true, List.of(), List.of()),
                                tuple(XiniPath.of("call"), null, true, List.of("f"), List.of()),
                                tuple(XiniPath.of("mixed"), null, true, List.of(), List.of("MIX"))),
                () -> assertThat(text).contains("lit", "sf", "call", "HOSTSYM"),
                () -> {
                    for (int start = 0; start + 4 <= MARKER.length(); start++) {
                        assertThat(text).doesNotContain(MARKER.substring(start, start + 4));
                    }
                },
                () -> {
                    for (final String line : SECRETS.split("\n")) {
                        if (line.length() > 10) {
                            assertThat(text).doesNotContain(line);
                        }
                    }
                },
                () -> assertThat(text).doesNotContain("***"));
    }

    @Test
    @DisplayName("symbols read by functions that a secret script reaches are masked at any depth, a public key is not")
    void masksSymbolsReachedThroughCalls() {
        final XiniSymbols symbols = XiniSymbols.builder().define("DEEPSYM", MARKER).define("SECFN", MARKER)
                .define("METH", MARKER).define("PUBSYM", "openvalue").build();
        final AuditLoads loads = AuditLoads.bytes(AuditLoads.utf8("root.xini", AuditLoads.ALLOW + """
                script {
                  fn leaf() -> string = DEEPSYM;
                  fn mid() -> string = leaf();
                  struct S { x: int }
                  impl S { fn m(self) -> string = METH; }
                  fn viaMethod() -> string = S { x: 1 }.m();
                }
                fn sectionFn() -> string = SECFN
                secret a = ${ mid() }
                secret b = ${ self.sectionFn() }
                secret c = ${ viaMethod() }
                pub = ${ PUBSYM }
                secret d = ${ self.pub }
                """), StandardCharsets.UTF_8, symbols, ScriptCeiling.of(ScriptMode.ALLOW), LoadLimits.defaults());
        final XiniAuditReport report = loads.audit();
        final AuditedFile root = loads.file("root.xini");
        final StringBuilder text = new StringBuilder(report.toString());
        for (final AuditedFile file : report.files()) {
            text.append(file).append(file.symbols()).append(file.scripts());
        }

        assertAll(
                () -> assertThat(root.symbols()).extracting(AuditedFile.Symbol::name, AuditedFile.Symbol::masked,
                        AuditedFile.Symbol::value).containsExactly(
                        tuple("DEEPSYM", true, null), tuple("METH", true, null), tuple("PUBSYM", false,
                                SymbolValue.ofString("openvalue")), tuple("SECFN", true, null)),
                () -> {
                    for (int start = 0; start + 4 <= MARKER.length(); start++) {
                        assertThat(text.toString()).doesNotContain(MARKER.substring(start, start + 4));
                    }
                });
    }

    @Test
    @Timeout(60)
    @DisplayName("scripts that would loop or trap are audited without running")
    void runsNothing() {
        final AuditLoads loads = AuditLoads.files("root.xini", AuditLoads.ALLOW + """
                script {
                  fn spin() -> int { loop { } }
                  fn boom() -> int = 1 / 0;
                }
                a = ${ spin() }
                b = ${ boom() }
                c = ${ { let mut i = 0; while true { i = i + 1; } i } }
                """);

        assertThat(loads.audit().scripts()).extracting(AuditedScript::path, AuditedScript::name).containsExactly(
                tuple(null, "spin"), tuple(null, "boom"), tuple(XiniPath.of("a"), null),
                tuple(XiniPath.of("b"), null), tuple(XiniPath.of("c"), null));
    }
}
