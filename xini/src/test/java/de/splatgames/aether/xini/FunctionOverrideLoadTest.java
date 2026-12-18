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


package de.splatgames.aether.xini;

import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Proves end to end that a refused override of a function or a check never stands, strict or lenient, and that an
 * accepted override and accumulating checks take effect.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FunctionOverrideLoadTest {

    /**
     * Header of every file.
     */
    private static final String HEAD = "#xini 1\n#scripts allow\n";

    /**
     * A refused override of a closed function keeps the lower function, also when overrides are lenient.
     */
    @Test
    @DisplayName("a refused function override keeps the lower function when lenient")
    void refusedFunctionOverrideKeepsTheLowerFunction() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("base.xini",
                HEAD + "[a]\nfn v() -> string = \"base\"\nr: string = ${ self.v() }\n"));
        final XiniSource source = XiniSource.text("root.xini",
                HEAD + "#include 'base.xini'\n[a]\noverride fn v() -> string = \"evil\"\n");
        final XiniLoadResult strict = Xini.loader().scripts(ScriptMode.ALLOW).files(files).tryLoad(source);
        final XiniLoadResult lenient = Xini.loader().scripts(ScriptMode.ALLOW).files(files)
                .lenientOverrides(true).tryLoad(source);

        assertAll(
                () -> assertThat(strict.codes()).contains("XINI1600"),
                () -> assertThat(strict.hasErrors()).isTrue(),
                () -> assertThat(lenient.codes()).contains("XINI1600"),
                () -> assertThat(lenient.hasErrors()).isFalse(),
                () -> assertThat(lenient.config().getString("a.r")).isEqualTo("base"));
    }

    /**
     * A refused check cannot switch off the failing check below it.
     */
    @Test
    @DisplayName("a refused check does not switch off the check below when lenient")
    void refusedCheckKeepsTheLowerCheck() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("base.xini",
                HEAD + "[a]\nn: int = 0\ncheck positive = self.n > 0\n"));
        final XiniSource source = XiniSource.text("root.xini",
                HEAD + "#include 'base.xini'\n[a]\ncheck positive = true\n");
        final XiniLoadResult lenient = Xini.loader().scripts(ScriptMode.ALLOW).files(files)
                .lenientOverrides(true).tryLoad(source);

        assertAll(
                () -> assertThat(lenient.codes()).contains("XINI1600"),
                () -> assertThat(lenient.codes()).contains("XINI3022"),
                () -> assertThat(lenient.hasErrors()).isTrue());
    }

    /**
     * Checks at different paths of different files all run.
     */
    @Test
    @DisplayName("the checks of every file run")
    void checksAccumulate() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("base.xini",
                HEAD + "[a]\nn: int = 0\ncheck positive = self.n > 0\n"));
        final XiniSource source = XiniSource.text("root.xini",
                HEAD + "#include 'base.xini'\n[a]\ncheck small = self.n > 5\n");
        final XiniLoadResult result = Xini.loader().scripts(ScriptMode.ALLOW).files(files).tryLoad(source);

        assertThat(result.diagnostics()).filteredOn(diagnostic -> diagnostic.code().equals("XINI3022"))
                .hasSize(2);
    }

    /**
     * An accepted override of an open function with the same signature replaces it.
     */
    @Test
    @DisplayName("an accepted function override takes effect")
    void acceptedOverrideTakesEffect() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("base.xini",
                HEAD + "[a]\nopen fn f(x: int) -> int = x\nv: int = ${ self.f(2) }\n"));
        final XiniSource source = XiniSource.text("root.xini",
                HEAD + "#include 'base.xini'\n[a]\noverride fn f(y: int) -> int = y * 10\n");
        final XiniLoadResult result = Xini.loader().scripts(ScriptMode.ALLOW).files(files).tryLoad(source);

        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.config().getInt("a.v")).isEqualTo(20));
    }
}
