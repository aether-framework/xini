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
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests that the types a script declares reach the model, so that keys typed with them are checked.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptDeclaredTypesTest {

    /**
     * Header and declaration shared by the sources.
     */
    private static final String HEAD = "#xini 1\n#scripts allow\nscript {\n    enum Mode { Fast, Slow }\n}\n";

    @Test
    void textThatNamesNoVariantOfADeclaredEnumRaisesXini1112() {
        final XiniLoadResult result = load(HEAD + "mode: Mode = Medium\n");
        assertAll(
                () -> assertThat(result.codes()).contains("XINI1112"),
                () -> assertThat(result.codes()).doesNotContain("XINI1100"));
    }

    @Test
    void aVariantNameOfADeclaredEnumLoads() {
        final XiniLoadResult result = load(HEAD + "mode: Mode = Slow\n");
        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.codes()).isEmpty());
    }

    @NotNull
    private static XiniLoadResult load(@NotNull final String text) {
        return Xini.loader().scripts(ScriptMode.ALLOW).tryLoad(XiniSource.text("input.xini", text));
    }
}
