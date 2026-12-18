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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the save cases: edits applied through the facade, the bytes every file holds afterwards, and what was written.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SaveConformanceTest {

    /**
     * Committed lower bound of save cases, so an empty or misplaced directory cannot pass.
     */
    private static final long MINIMUM_CASES = 13L;

    /**
     * Root of the save cases.
     */
    @NotNull
    private static final Path SAVE = ConformanceLayout.resolved().resolve("save");

    @TestFactory
    @DisplayName("every save case writes its expected bytes")
    @NotNull
    Stream<DynamicNode> saveCases() {
        return AetherDynamicTests.toDynamicNodes(CaseDirectories.of(SAVE, SaveCaseSubject.create()));
    }

    @Test
    @DisplayName("the save group keeps its committed number of cases")
    void caseCount() throws IOException {
        try (Stream<Path> files = Files.walk(SAVE)) {
            assertThat(files.filter(file -> file.getFileName().toString().equals(ConformanceLayout.MANIFEST))
                    .count()).isGreaterThanOrEqualTo(MINIMUM_CASES);
        }
    }

    @Test
    @DisplayName("a rewritten list of quantities keeps its values and the lines around it")
    void rewrittenQuantityListKeepsItsValues() {
        final XiniMemoryFiles files = XiniMemoryFiles.create()
                .put("app.xini", "#xini 1\nunit Ticks: long { t = 1, sec = 20t }\nl: List<Ticks> = [ 20t ,  1sec ]\n"
                        + "z = 1\n");
        final XiniConfig config = Xini.load(XiniSource.memory(files, "app.xini"));
        final XiniType ticks = Objects.requireNonNull(config.snapshot().findQuantityType("Ticks"));

        config.set("l", List.of(XiniQuantity.of(ticks, 40), XiniQuantity.of(ticks, 60)));
        config.save();

        final String saved = files.text("app.xini");
        final XiniConfig reloaded = Xini.load(XiniSource.memory(files, "app.xini"));
        assertThat(saved).startsWith("#xini 1\nunit Ticks: long { t = 1, sec = 20t }\nl: List<Ticks> = ")
                .endsWith("\nz = 1\n");
        assertThat(reloaded.getList("l", XiniQuantity.class)).extracting(XiniQuantity::count).containsExactly(40L, 60L);
        assertThat(reloaded.getInt("z")).isEqualTo(1);
    }
}
