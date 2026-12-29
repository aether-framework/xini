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

package de.splatgames.aether.xini.examples.scenario;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.bind.BindOptions;
import de.splatgames.aether.xini.read.XiniResult;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.examples.scenario.GameplayScenario.Rules;
import de.splatgames.aether.xini.examples.scenario.GameplayScenario.Ticks;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the quantity scenario and checks what it reads, what it refuses and the bytes it saves.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GameplayScenarioTest {

    /**
     * Directory the sample file is copied into.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("the scenario reads counts, units, literals, a record, a binding and an untyped value")
    void readsQuantities() {
        final Path root = ScenarioFiles.copy(this.tempDir, "gameplay", "game.xini");
        final List<Object> result = GameplayScenario.gameplay(root.resolve("game.xini"));
        assertEquals(List.of(60L, 3L, "60t", "1minute30sec", "1minute30sec", 12_000L, 1_800L, 60L, 40L), result);
        ScenarioFiles.assertNoMachinePath(result, root);
    }

    @Test
    @DisplayName("the save rewrites the two set values in the base unit and keeps every other byte")
    void saveRewritesTwoLiterals() throws IOException {
        final Path root = ScenarioFiles.copy(this.tempDir, "gameplay", "game.xini");
        final Path file = root.resolve("game.xini");
        final String before = Files.readString(file, StandardCharsets.UTF_8);
        final String expected = replaceOnce(replaceOnce(before, "respawn: Ticks = 60t", "respawn: Ticks = 80t"),
                "payday:  Ticks = 10minute", "payday:  Ticks = 1210t");
        GameplayScenario.gameplay(file);
        assertEquals(expected, Files.readString(file, StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("strict getters read neither a quantity as a number nor untyped text as a quantity")
    void strictGettersRefuse() {
        final Path root = ScenarioFiles.copy(this.tempDir, "gameplay", "game.xini");
        final XiniConfig config = Xini.loader()
                .quantity("Ticks", Ticks.class)
                .load(root.resolve("game.xini"));
        final XiniTypeException number = assertThrows(XiniTypeException.class,
                () -> config.getLong("gameplay.respawn"));
        assertEquals("XINI5001", number.code());
        final XiniTypeException untyped = assertThrows(XiniTypeException.class,
                () -> config.getQuantity("gameplay.delay"));
        assertEquals("XINI5001", untyped.code());
    }

    @Test
    @DisplayName("binding the section fails on the untyped key it has no component for, unless asked to warn")
    void bindingRefusesDelayByDefault() {
        final Path root = ScenarioFiles.copy(this.tempDir, "gameplay", "game.xini");
        final XiniConfig config = Xini.loader()
                .quantity("Ticks", Ticks.class)
                .load(root.resolve("game.xini"));
        final XiniResult<Rules> refused = config.section("gameplay").tryBind(Rules.class);
        assertEquals(List.of("XINI5053"), refused.codes());
        assertTrue(refused.hasErrors());
        final XiniResult<Rules> result = config.section("gameplay")
                .tryBind(Rules.class, BindOptions.defaults().warnUnknownKeys());
        assertEquals(List.of("XINI5053"), result.codes());
        assertFalse(result.hasErrors());
        assertEquals(new Rules(new Ticks(60), new Ticks(12_000), config.getQuantity("gameplay.grace")),
                result.valueOrThrow());
    }

    /**
     * Replaces the only occurrence of a text and fails when it occurs not exactly once.
     *
     * @param text text to change
     * @param target text that occurs exactly once
     * @param replacement text that takes its place
     * @return the changed text
     */
    @NotNull
    private static String replaceOnce(@NotNull final String text, @NotNull final String target,
                                      @NotNull final String replacement) {
        final int at = text.indexOf(target);
        assertEquals(at, text.lastIndexOf(target), "occurs once: " + target);
        assertFalse(at < 0, "occurs: " + target);
        return text.substring(0, at) + replacement + text.substring(at + target.length());
    }
}
