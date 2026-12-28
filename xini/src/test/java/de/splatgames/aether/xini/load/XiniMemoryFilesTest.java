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

package de.splatgames.aether.xini.load;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.exception.XiniLoadException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests live in-memory file storage and defensive copying.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniMemoryFilesTest {

    @Test
    void createPutReadAndDelete() {
        final XiniMemoryFiles files = XiniMemoryFiles.create();
        assertThat(files.text("a.xini")).isNull();
        assertThat(files.put("/a.xini", "﻿a = 😀\n")).isSameAs(files);
        assertThat(files.text("a.xini")).isEqualTo("﻿a = 😀\n");
        files.delete("a.xini");
        assertThat(files.bytes("a.xini")).isNull();
    }

    @Test
    void ofRejectsNamesThatNormaliseAlike() {
        assertThatThrownBy(() -> XiniMemoryFiles.of(Map.of("a.ini", "x", "/a.ini", "y")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("duplicate in-memory file name: a.ini");
    }

    @Test
    void appliesMemoryNameRulesAndNullChecksToEveryOperation() {
        final XiniMemoryFiles files = XiniMemoryFiles.create();
        final String[] invalid = {"", "a//b", "a\\b", "a\u0000b"};
        for (final String name : invalid) {
            assertThatThrownBy(() -> files.put(name, "text")).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> files.putBytes(name, new byte[0])).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> files.delete(name)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> files.text(name)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> files.bytes(name)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> XiniMemoryFiles.of(null)).isInstanceOf(NullPointerException.class).hasMessage("files");
        final Map<String, String> nullKey = new HashMap<>();
        nullKey.put(null, "text");
        assertThatThrownBy(() -> XiniMemoryFiles.of(nullKey)).isInstanceOf(NullPointerException.class)
                .hasMessage("key");
        final Map<String, String> nullValue = new HashMap<>();
        nullValue.put("a.ini", null);
        assertThatThrownBy(() -> XiniMemoryFiles.of(nullValue)).isInstanceOf(NullPointerException.class)
                .hasMessage("value");
    }

    @Test
    void rejectsNullTextAndBytesBeforeMalformedNames() {
        final XiniMemoryFiles files = XiniMemoryFiles.create();
        assertThatThrownBy(() -> files.put("a//b", null)).isInstanceOf(NullPointerException.class).hasMessage("text");
        assertThatThrownBy(() -> files.putBytes("a//b", null))
                .isInstanceOf(NullPointerException.class).hasMessage("bytes");
    }

    @Test
    void bytesAreCopiedInAndOutAndForeignBytesReplace() {
        final byte[] input = "k = v\n".getBytes(StandardCharsets.UTF_8);
        final XiniMemoryFiles files = XiniMemoryFiles.create().putBytes("a.xini", input);
        input[0] = 'x';
        final byte[] output = files.bytes("a.xini");
        assertThat(output).containsExactly("k = v\n".getBytes(StandardCharsets.UTF_8));
        output[0] = 'x';
        assertThat(files.bytes("a.xini")).containsExactly("k = v\n".getBytes(StandardCharsets.UTF_8));
        files.putBytes("bad", new byte[]{(byte) 0x80});
        assertThat(files.text("bad")).isEqualTo("�");
    }

    @Test
    void missingMemoryRootUsesItsMemoryIdentityInTheFailure() {
        final XiniMemoryFiles files = XiniMemoryFiles.create();
        assertThatThrownBy(() -> Xini.load(XiniSource.memory(files, "missing.ini")))
                .isInstanceOf(XiniLoadException.class)
                .hasMessageContaining("file mem:/missing.ini cannot be read");
    }

    @Test
    void loadedConfigurationKeepsItsValues() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini", "k = before\n"));
        final XiniConfig before = Xini.load(XiniSource.memory(files, "app.xini"));
        files.put("app.xini", "k = after\n");
        assertThat(before.getString("k")).isEqualTo("before");
        assertThat(Xini.load(XiniSource.memory(files, "app.xini")).getString("k")).isEqualTo("after");
    }

    @Test
    void concurrentPutsAndLoadsSeeCompleteValues() throws Exception {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini", "k = value0\n"));
        final XiniSource source = XiniSource.memory(files, "app.xini");
        final CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(8)) {
            final List<Future<?>> futures = new ArrayList<>();
            for (int task = 0; task < 4; task++) {
                final int writer = task;
                futures.add(executor.submit(() -> {
                    if (!start.await(60, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("writer start timed out");
                    }
                    for (int iteration = 0; iteration < 200; iteration++) {
                        files.put("app.xini", "k = value" + writer + '\n');
                    }
                    return null;
                }));
                futures.add(executor.submit(() -> {
                    if (!start.await(60, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("loader start timed out");
                    }
                    for (int iteration = 0; iteration < 200; iteration++) {
                        assertThat(Xini.load(source).getString("k")).startsWith("value");
                    }
                    return null;
                }));
            }
            start.countDown();
            for (final Future<?> future : futures) {
                future.get(60, TimeUnit.SECONDS);
            }
            executor.shutdown();
            assertThat(executor.awaitTermination(60, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void toStringShowsOnlyACount() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("secret.xini", "marker = hidden\n"));
        assertThat(files.toString()).isEqualTo("XiniMemoryFiles[1 files]").doesNotContain("hidden");
    }

    /**
     * Verifies that a change to a read-only file is refused before it is recorded.
     */
    @Test
    void readOnlyFilesRefuseChanges() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", "a = 1\n")
                .writable("app.xini", false);
        final XiniConfig config = Xini.load(XiniSource.memory(files, "app.xini"));

        assertThat(config.trySet("a", 2).codes()).containsExactly("XINI4003");
        assertThat(config.hasUnsavedChanges()).isFalse();
        files.writable("app.xini", true);
        config.set("a", 2);
        config.save();
        assertThat(files.text("app.xini")).isEqualTo("a = 2\n");
    }

    /**
     * Verifies that a file that became read-only after a change fails the save and keeps the change.
     */
    @Test
    void filesMarkedAfterAChangeFailTheSave() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", "a = 1\n");
        final XiniConfig config = Xini.load(XiniSource.memory(files, "app.xini"));
        config.set("a", 2);
        files.writable("app.xini", false);

        final XiniSaveResult result = config.trySave();

        assertThat(result.codes()).contains("XINI4035");
        assertThat(result.changed()).isFalse();
        assertThat(files.text("app.xini")).isEqualTo("a = 1\n");
        assertThat(files.writeCount("app.xini")).isZero();
        assertThat(config.hasUnsavedChanges()).isTrue();
    }

    /**
     * Verifies that only saves are counted as writes.
     */
    @Test
    void writeCountsCountSaves() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", "a = 1\n")
                .put("app.xini", "a = 3\n");
        final XiniConfig config = Xini.load(XiniSource.memory(files, "app.xini"));

        config.set("a", 2);
        config.save();

        assertThat(files.writeCount("app.xini")).isEqualTo(1);
        assertThat(files.writeCount("missing.xini")).isZero();
    }

    @Test
    @Timeout(120)
    @DisplayName("two configurations over one set of files never both write from the same content")
    void savesOfTwoConfigurationsDoNotLoseChanges() throws Exception {
        final ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 500; round++) {
                final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini", "a = 0\nb = 0\n"));
                final XiniConfig first = Xini.loader().files(files).load(XiniSource.memory(files, "app.xini"));
                final XiniConfig second = Xini.loader().files(files).load(XiniSource.memory(files, "app.xini"));
                first.set("a", 1);
                second.set("b", 1);
                final CyclicBarrier start = new CyclicBarrier(2);
                final Future<Boolean> one = threads.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return first.trySave().codes().isEmpty();
                });
                final Future<Boolean> two = threads.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return second.trySave().codes().isEmpty();
                });
                final boolean oneWritten = one.get(30, TimeUnit.SECONDS);
                final boolean twoWritten = two.get(30, TimeUnit.SECONDS);
                if (oneWritten && twoWritten) {
                    assertThat(files.text("app.xini")).contains("a = 1", "b = 1");
                }
            }
        } finally {
            threads.shutdownNow();
            assertThat(threads.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        }
    }
}
