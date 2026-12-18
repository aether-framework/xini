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
package de.splatgames.aether.xini.model;

import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies secret propagation, value wrapping, source ranges, and required checks through model queries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SecretEntriesTest {

    @Test
    @DisplayName("a later section header makes an earlier key secret")
    void laterHeaderProtectsEarlierKey() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "#xini 1\n[s]\nk = \"marker\"\nsecret [s]\n");
        final FileEntries file = entries(load);
        final Declaration declaration = file.find(XiniPath.of("s", "k")).getFirst();
        final ResolvedEntry resolved = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key())
                .find(XiniPath.of("s", "k"));

        assertAll(
                () -> assertThat(declaration.isSecret()).isTrue(),
                () -> assertThat(declaration.modifiers()).isEqualTo(
                        de.splatgames.aether.xini.model.modifier.ModifierSet.empty()),
                () -> assertThat(declaration.effectiveModifiers().contains(XiniModifier.SECRET)).isTrue(),
                () -> assertThat(declaration.value()).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(declaration.value().text()).isEqualTo(XiniValue.MASK),
                () -> assertThat(resolved).isNotNull(),
                () -> assertThat(resolved.isSecret()).isTrue(),
                () -> assertThat(file.maskedRanges()).hasSize(1),
                () -> assertThat(file.maskedRangesComplete()).isTrue());
    }

    @Test
    @DisplayName("a secret computed site remains a script while its source position is masked")
    void computedSiteStaysScript() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "#xini 1\nsecret k = ${ a }\n");
        final Declaration declaration = entries(load).find(XiniPath.of("k")).getFirst();

        assertAll(
                () -> assertThat(declaration.isSecret()).isTrue(),
                () -> assertThat(declaration.value()).isInstanceOf(XiniValue.Script.class),
                () -> assertThat(entries(load).maskedRanges()).hasSize(1));
    }

    @Test
    @DisplayName("a dropped entry with its own secret modifier still has a masked value position")
    void droppedSecretEntryIsMasked() {
        final ModelLoads.Load load = ModelLoads.load(
                "app.xini", "#xini 1\nsecret raed-only x = \"marker\"\n");
        final FileEntries file = entries(load);

        assertAll(
                () -> assertThat(file.declarations()).isEmpty(),
                () -> assertThat(file.maskedRanges()).hasSize(1),
                () -> assertThat(file.maskedRanges().getFirst().start()).isEqualTo(28));
    }

    @Test
    @DisplayName("required declarations report value type and computed-form violations")
    void checksRequiredDeclarations() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                required a
                required b: string = "x"
                required c: string?
                required d: int = ${ 1 }
                """);
        final List<String> codes = load.evaluator().accumulated(
                        XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS).stream()
                .map(diagnostic -> diagnostic.code().id())
                .filter(code -> code.startsWith("XINI13"))
                .toList();

        assertThat(codes).containsExactly(
                "XINI1319", "XINI1311", "XINI1316", "XINI1304", "XINI1310", "XINI1310");
    }

    /**
     * Returns per-file entries of one root load.
     *
     * @param load prepared load
     * @return root file entries
     */
    @NotNull
    private static FileEntries entries(@NotNull final ModelLoads.Load load) {
        return load.evaluator().get(XiniModelQueries.FILE_ENTRIES, new FileKey(load.key(), load.key().root()));
    }
}
