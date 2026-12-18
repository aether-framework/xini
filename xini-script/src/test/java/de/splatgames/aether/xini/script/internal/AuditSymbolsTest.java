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
import de.splatgames.aether.xini.script.audit.AuditedFile;
import de.splatgames.aether.xini.script.audit.AuditedFile.Symbol;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the symbols that the audit lists for a file, and that symbols referenced by secret keys are masked.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AuditSymbolsTest {

    /**
     * Loads UTF-8 files with host symbols.
     *
     * @param symbols the host symbols
     * @param namesAndTexts names and texts in turn, the root first
     * @return the load
     */
    @NotNull
    private static AuditLoads load(@NotNull final XiniSymbols symbols, @NotNull final String... namesAndTexts) {
        return AuditLoads.bytes(AuditLoads.utf8(namesAndTexts), StandardCharsets.UTF_8, symbols,
                ScriptCeiling.of(ScriptMode.ALLOW), LoadLimits.defaults());
    }

    @Test
    @DisplayName("a host, a file and a built-in symbol read in conditions are listed with their values")
    void listsConditionSymbols() {
        final XiniSymbols symbols = XiniSymbols.builder().define("PROFILE", "prod")
                .platform("linux", "amd64", 25).build();
        final AuditedFile file = load(symbols, "root.xini", """
                #xini 1
                #define LEVEL 3
                #if PROFILE == "prod" && LEVEL > 2 && os.name == "linux"
                a = 1
                #endif
                """).file("root.xini");

        assertThat(file.symbols()).containsExactly(
                new Symbol("LEVEL", XiniSymbols.Origin.FILE, true, SymbolValue.ofLong(3), false, true, false, false),
                new Symbol("PROFILE", XiniSymbols.Origin.HOST, true, SymbolValue.ofString("prod"), false, true,
                        false, false),
                new Symbol("os.name", XiniSymbols.Origin.BUILT_IN, true, SymbolValue.ofString("linux"), false, true,
                        false, false));
    }

    @Test
    @DisplayName("a symbol read only in a branch that is not taken is listed, an undefined one is not defined")
    void listsInactiveAndUndefinedSymbols() {
        final AuditedFile file = load(XiniSymbols.builder().build(), "root.xini", """
                #xini 1
                #if false
                #if HIDDEN
                a = 1
                #endif
                #else
                #ifndef DEBUG
                b = 1
                #endif
                #endif
                """).file("root.xini");

        assertThat(file.symbols()).containsExactly(
                new Symbol("DEBUG", null, false, null, false, true, false, false),
                new Symbol("HIDDEN", null, false, null, false, true, false, false));
    }

    @Test
    @DisplayName("a symbol that a secret key references is masked in every file, host or file defined")
    void masksSymbolsOfSecretKeys() {
        final AuditLoads loads = load(XiniSymbols.builder().define("TOKEN", "t0").define("OPEN", "o").build(),
                "root.xini", """
                        #xini 1
                        #include 'base.xini'
                        #define PASS "p"
                        #if TOKEN == "t0" && OPEN == "o"
                        pw: string = ${PASS}
                        #endif
                        """,
                "base.xini", """
                        #xini 1
                        #define PASS "p"
                        secret token = ${TOKEN}
                        secret [db]
                        pass = ${PASS}
                        """);
        final AuditedFile root = loads.file("root.xini");
        final AuditedFile base = loads.file("base.xini");

        assertAll(
                () -> assertThat(root.symbols()).containsExactly(
                        new Symbol("OPEN", XiniSymbols.Origin.HOST, true, SymbolValue.ofString("o"), false, true,
                                false, false),
                        new Symbol("PASS", XiniSymbols.Origin.FILE, true, null, true, false, true, false),
                        new Symbol("TOKEN", XiniSymbols.Origin.HOST, true, null, true, true, false, false)),
                () -> assertThat(base.symbols()).containsExactly(
                        new Symbol("PASS", XiniSymbols.Origin.FILE, true, null, true, false, true, false),
                        new Symbol("TOKEN", XiniSymbols.Origin.HOST, true, null, true, false, true, false)));
    }

    @Test
    @DisplayName("an undefined symbol that a one-name body references is listed as undefined, in every script mode")
    void listsUndefinedReferencedSymbol() {
        for (final ScriptMode mode : ScriptMode.values()) {
            final AuditedFile file = AuditLoads.bytes(AuditLoads.utf8("root.xini", "#xini 1\n#scripts " + mode.keyword()
                            + "\n[server]\nregion = ${REGION}\n"),
                    StandardCharsets.UTF_8, XiniSymbols.builder().build(), ScriptCeiling.of(ScriptMode.ALLOW),
                    LoadLimits.defaults()).file("root.xini");

            assertThat(file.symbols()).as(mode.toString()).containsExactly(
                    new Symbol("REGION", null, false, null, false, false, true, false));
        }
    }

    @Test
    @DisplayName("a one-name body that names a constant of a script block is no symbol reference")
    void ignoresScriptConstant() {
        final AuditedFile file = AuditLoads.files("root.xini", AuditLoads.ALLOW + "script { const K: int = 1; }\n"
                + "k = ${ K }\n").file("root.xini");

        assertThat(file.symbols()).isEmpty();
    }
}
