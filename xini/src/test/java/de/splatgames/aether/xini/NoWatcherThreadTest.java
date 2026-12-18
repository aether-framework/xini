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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that a configuration starts no thread of its own.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class NoWatcherThreadTest {

    /**
     * Directory of the file.
     */
    @TempDir
    Path directory;

    @Test
    @DisplayName("loading, saving, comparing and reloading start no thread")
    void startsNoThread() throws IOException {
        final Path file = Files.writeString(this.directory.resolve("app.xini"), "#xini 1\na = 1\n");
        final Set<Thread> before = Thread.getAllStackTraces().keySet();

        final XiniConfig config = Xini.load(file);
        config.set("a", 2);
        config.save();
        assertThat(config.isStale()).isFalse();
        Files.writeString(file, "#xini 1\na = 3\n");
        assertThat(config.isStale()).isTrue();
        config.reload();

        final Set<Thread> started = new HashSet<>(Thread.getAllStackTraces().keySet());
        started.removeAll(before);
        started.removeIf(thread -> thread.getThreadGroup() == null
                || "system".equals(thread.getThreadGroup().getName())
                || "InnocuousThreadGroup".equals(thread.getThreadGroup().getName()));
        assertThat(started).isEmpty();
    }
}
