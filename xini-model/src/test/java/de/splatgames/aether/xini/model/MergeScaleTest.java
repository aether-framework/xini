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

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.support.AllocatedBytes;
import de.splatgames.aether.xini.model.support.ProcessorTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Guards the bounded layer merge at the maximum default file count.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MergeScaleTest {

    /**
     * Total files in the fixture, including the root.
     */
    private static final int FILES = 256;
    /**
     * Keys contributed by each file.
     */
    private static final int KEYS_PER_FILE = 300;

    @Test
    @DisplayName("256 files by 300 keys merge with two occurrences per path")
    void mergesDefaultMaximumFileCount() {
        ProcessorTime.within(Duration.ofSeconds(20), () -> AllocatedBytes.within(3L << 30, () -> {
            final Map<String, String> files = new LinkedHashMap<>();
            final StringBuilder root = new StringBuilder("#xini 1\n");
            for (int file = 1; file < FILES; file++) {
                root.append("#include 'f").append(file).append(".xini'\n");
            }
            appendKeys(root, (FILES / 2) - 1, 0);
            files.put("input.xini", root.toString());
            for (int file = 1; file < FILES; file++) {
                final StringBuilder source = new StringBuilder("#xini 1\n");
                final int group = file == FILES - 1 ? (FILES / 2) - 1 : (file - 1) / 2;
                appendKeys(source, group, file);
                files.put("f" + file + ".xini", source.toString());
            }

            final ModelLoads.Load load = ModelLoads.files(files, "input.xini", options -> options);
            final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());

            assertAll(
                    () -> assertThat(snapshot.paths()).hasSize((FILES / 2) * KEYS_PER_FILE),
                    () -> assertThat(snapshot.find(XiniPath.of("g0", "k0")).provenance()).hasSize(2),
                    () -> assertThat(snapshot.find(XiniPath.of("g0", "k0")).value().text()).isEqualTo("2"),
                    () -> assertThat(snapshot.find(XiniPath.of("g126", "k299")).value().text())
                            .isEqualTo("254"),
                    () -> assertThat(snapshot.find(XiniPath.of("g127", "k299")).value().text()).isEqualTo("0"),
                    () -> assertThat(snapshot.find(XiniPath.of("g127", "k299")).provenance()).hasSize(2),
                    () -> assertThat(snapshot.isTruncated()).isFalse());
        }));
    }

    /**
     * Appends one group's deterministic key set.
     *
     * @param target source builder
     * @param group path group
     * @param value file-specific value
     */
    private static void appendKeys(@org.jetbrains.annotations.NotNull final StringBuilder target,
                                   final int group, final int value) {
        for (int key = 0; key < KEYS_PER_FILE; key++) {
            target.append("g").append(group).append(".k").append(key).append(" = ").append(value).append('\n');
        }
    }
}
