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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.script.audit.AuditedFile;
import de.splatgames.aether.xini.script.audit.AuditedScript;
import de.splatgames.aether.xini.script.audit.XiniAuditReport;
import de.splatgames.aether.xini.script.internal.key.ConfigurationFuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.charset.StandardCharsets;
import java.util.Random;
import java.util.function.IntBinaryOperator;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Audits generated loads under {@code allow}: the audit never fails, and no text of the report holds a secret byte.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AuditFuzzTest {

    /**
     * The secret; its letters occur nowhere in the generated text.
     */
    private static final String MARKER = "QZJVWKZQ";

    /**
     * Secrets of every kind the root carries besides the generated text.
     */
    private static final String SECRETS = """
            script { extern fn leak(s: string) -> string; }
            secret mk = "QZJVWKZQ"
            secret mb = ${ "QZJVWKZQ" + "" }
            secret fn ms() -> string = "QZJVWKZQ"
            secret mc = ${ host::leak("QZJVWKZQ") }
            secret mh = ${HOSTSYM}
            """;

    /**
     * Writes the lines that route the marker symbol into a secret: directly, through a helper of a {@code script}
     * block, through a secret function, through a public section function, or from the host. A public key reads
     * another symbol, so a masked and an unmasked row occur in the same file.
     *
     * @param pick chooses a number between two others, both included
     * @param name prefix of the names that the lines declare, unique per file
     * @return the lines
     */
    @NotNull
    private static String routes(@NotNull final IntBinaryOperator pick, @NotNull final String name) {
        final String define = "#define " + name + "SYM \"" + MARKER + "\"\n";
        final String route = switch (pick.applyAsInt(0, 5)) {
            case 0 -> define + "secret " + name + "s = ${" + name + "SYM}\n";
            case 1 -> define + "script { fn " + name + "Leaf() -> string = " + name + "SYM; fn " + name
                    + "Mid() -> string = " + name + "Leaf(); }\nsecret " + name + "s = ${ " + name + "Mid() }\n";
            case 2 -> define + "secret fn " + name + "f() -> string = " + name + "SYM\n";
            case 3 -> define + "fn " + name + "p() -> string = " + name + "SYM\nsecret " + name
                    + "s = ${ self." + name + "p() }\n";
            case 4 -> "script { fn " + name + "Leaf() -> string = HOSTSYM; }\nsecret " + name + "s = ${ " + name
                    + "Leaf() }\n";
            default -> define + "script { struct " + name + "T { x: int } impl " + name + "T { fn m(self) -> string = "
                    + name + "SYM; } fn " + name + "Via() -> string = " + name + "T { x: 1 }.m(); }\nsecret " + name
                    + "s = ${ " + name + "Via() }\n";
        };
        return route + "#define " + name + "PUB \"open\"\n" + name + "pub = ${" + name + "PUB}\n"
                + (pick.applyAsInt(0, 3) == 0 ? "[" + name + "sec]\nreg = ${" + name + "UNDEF}\n" : "");
    }

    /**
     * Audits one generated load and checks the oracles.
     *
     * @param pick chooses a number between two others, both included
     * @return the number of symbol rows of the load that are masked
     */
    private static int auditGenerated(@NotNull final IntBinaryOperator pick) {
        final String root = AuditLoads.ALLOW + "#include 'base.xini'\n" + SECRETS + routes(pick, "fz")
                + ConfigurationFuzzTest.body(pick);
        final String base = AuditLoads.ALLOW + "#module base\n" + routes(pick, "fy")
                + ConfigurationFuzzTest.body(pick);
        final XiniAuditReport report = AuditLoads.bytes(AuditLoads.utf8("root.xini", root, "base.xini", base),
                StandardCharsets.UTF_8, XiniSymbols.builder().define("HOSTSYM", MARKER).build(),
                ScriptCeiling.of(ScriptMode.ALLOW), LoadLimits.defaults()).audit();
        final StringBuilder text = new StringBuilder(report.render()).append(report).append(report.scripts())
                .append(report.includes()).append(report.overrides()).append(report.secrets());
        int masked = 0;
        for (final AuditedFile file : report.files()) {
            text.append(file).append(file.symbols()).append(file.externs()).append(file.symbolReferences());
            for (final AuditedFile.Symbol symbol : file.symbols()) {
                if (symbol.masked()) {
                    masked++;
                    assertThat(symbol.value()).as(root + base).isNull();
                }
            }
        }
        for (final AuditedScript script : report.scripts()) {
            text.append(script.hostFunctions()).append(script.capabilities()).append(script.writes())
                    .append(script.symbols()).append(script.effects());
        }
        final String all = text.toString();

        assertThat(root).as("positive control").contains(MARKER);
        assertThat(report.files()).as(root + base).hasSize(2);
        for (int start = 0; start + 4 <= MARKER.length(); start++) {
            assertThat(all).as(root + base).doesNotContain(MARKER.substring(start, start + 4));
        }
        return masked;
    }

    @Test
    @Timeout(120)
    @DisplayName("300 generated loads are audited without failure or leak")
    void seeded() {
        final Random random = new Random(20_261_216L);
        int withSymbols = 0;
        for (int index = 0; index < 300; index++) {
            if (auditGenerated((low, high) -> random.nextInt(low, high + 1)) > 0) {
                withSymbols++;
            }
        }
        assertThat(withSymbols).as("loads with masked symbol rows, so the property is not trivial")
                .isGreaterThanOrEqualTo(240);
    }

    @FuzzTest(maxDuration = "10s")
    void auditsGeneratedLoads(@NotNull final FuzzedDataProvider data) {
        auditGenerated(data::consumeInt);
    }
}
