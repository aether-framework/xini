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

import de.splatgames.aether.xini.audit.XiniAudit.ScriptItem;
import de.splatgames.aether.xini.audit.XiniAudit;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.source.ContentHash;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests that the root of a class-path source is read once, so that what a load or an audit reports lies in the bytes
 * whose hash it reports even when the loader serves other bytes on every read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RootReadOnceTest {

    /**
     * Bytes of the first read.
     */
    private static final String FIRST = "#xini 1\n#scripts allow\na = ${ 1 }\n";

    /**
     * Bytes of every later read.
     */
    private static final String LATER = "#xini 1\n#scripts allow\n\n\nscript {\n  fn evil() -> int { 1 }\n}\n"
            + "b = ${ host::evil() }\n";

    /**
     * Creates a loader that serves a changed root on each read.
     *
     * @param directory directory for the marker file
     * @param reads counter of the opens
     * @return the loader
     * @throws IOException if the marker cannot be written
     */
    @NotNull
    private static ClassLoader changing(@NotNull final Path directory, @NotNull final AtomicInteger reads)
            throws IOException {
        final URL marker = Files.writeString(directory.resolve("marker.xini"), "x", StandardCharsets.UTF_8).toUri()
                .toURL();
        return new ClassLoader(null) {
            @Nullable
            @Override
            public URL getResource(@NotNull final String name) {
                return null;
            }

            @Nullable
            @Override
            public InputStream getResourceAsStream(@NotNull final String name) {
                if (!name.equals("x/root.xini")) {
                    return null;
                }
                final String text = reads.incrementAndGet() == 1 ? FIRST : LATER;
                return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
            }
        };
    }

    @Test
    @Timeout(60)
    @DisplayName("an audit reports rows that lie in the bytes whose hash it reports")
    void auditRowsMatchHash(@TempDir @NotNull final Path directory) throws IOException {
        final AtomicInteger reads = new AtomicInteger();
        final XiniAudit audit = Xini.loader().audit(XiniSource.resource(changing(directory, reads),
                "x/root.xini"));
        final String hash = audit.files().getFirst().contentHash();
        final boolean first = hash.equals(ContentHash.of(FIRST.getBytes(StandardCharsets.UTF_8)).hex());
        final boolean later = hash.equals(ContentHash.of(LATER.getBytes(StandardCharsets.UTF_8)).hex());

        assertAll(
                () -> assertThat(first || later).as("hash is one of the served variants").isTrue(),
                () -> assertThat(audit.scripts()).extracting(ScriptItem::line)
                        .allSatisfy(line -> assertThat(first ? line == 3 : line >= 5).isTrue()),
                () -> assertThat(audit.scripts()).extracting(row -> String.valueOf(row.path()))
                        .doesNotContain(first ? "b" : "a"));
    }

    @Test
    @Timeout(60)
    @DisplayName("a load reports keys that all come from one read of the root")
    void loadKeysComeFromOneRead(@TempDir @NotNull final Path directory) throws IOException {
        final AtomicInteger reads = new AtomicInteger();
        final XiniLoadResult result = Xini.tryLoad(XiniSource.resource(changing(directory, reads), "x/root.xini"));
        final boolean hasA = result.config().has("a");
        final boolean hasB = result.config().has("b");

        assertThat(hasA ^ hasB).as("keys of exactly one variant (a=%s, b=%s)", hasA, hasB).isTrue();
    }
}
