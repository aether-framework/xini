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

import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the configured decoder bound for root and included files.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MaxFileBytesLimitTest {

    /**
     * Configured bound that crosses the built-in one-mebibyte decoder default.
     */
    private static final int LARGE_FILE_BOUND = 2_000_000;

    /**
     * Isolated disk root fixtures.
     */
    @TempDir
    private Path tempDir;

    @Test
    void tenRootBytesPassAndTheEleventhFails() {
        final XiniLoader loader = Xini.loader().limits(XiniLimits.defaults().withMaxFileBytes(10)).build();
        final byte[] boundary = ";123456789".getBytes(StandardCharsets.UTF_8);
        final byte[] over = ";1234567890".getBytes(StandardCharsets.UTF_8);
        assertThat(loader.tryLoad(XiniSource.bytes("root.ini", boundary)).hasErrors()).isFalse();
        assertThat(loader.tryLoad(XiniSource.bytes("root.ini", over)).codes()).contains("XINI1409");
    }

    @Test
    void diskRootUsesTheConfiguredBoundary() throws IOException {
        final XiniLoader loader = Xini.loader().limits(XiniLimits.defaults().withMaxFileBytes(10)).build();
        final Path boundary = Files.writeString(this.tempDir.resolve("boundary.ini"),
                ";123456789", StandardCharsets.UTF_8);
        final Path over = Files.writeString(this.tempDir.resolve("over.ini"),
                ";1234567890", StandardCharsets.UTF_8);
        assertThat(loader.tryLoad(boundary).hasErrors()).isFalse();
        assertThat(loader.tryLoad(over).codes()).contains("XINI1409");
    }

    @Test
    void textRootUsesTheConfiguredBoundary() {
        final XiniLoader loader = Xini.loader().limits(XiniLimits.defaults().withMaxFileBytes(10)).build();
        assertThat(loader.tryLoad(XiniSource.text("boundary.ini", ";123456789")).hasErrors()).isFalse();
        assertThat(loader.tryLoad(XiniSource.text("over.ini", ";1234567890")).codes()).contains("XINI1409");
    }

    @Test
    void includeUsesTheSameConfiguredBound() {
        final XiniMemoryFiles files = XiniMemoryFiles.create()
                .put("a.ini", ";1234567890123456789")
                .put("b.ini", ";12345678901234567890");
        final XiniLoader loader = Xini.loader().files(files)
                .limits(XiniLimits.defaults().withMaxFileBytes(20)).build();
        assertThat(loader.tryLoad(XiniSource.text("root.xini", "#include 'a.ini'\n")).hasErrors()).isFalse();
        assertThat(loader.tryLoad(XiniSource.text("root.xini", "#include 'b.ini'\n")).codes()).contains("XINI1409");
    }

    @Test
    @DisplayName("applies a configured bound above one mebibyte to a large root")
    void configuredBoundAboveOneMebibyteAppliesToLargeRoot() {
        final XiniLoader loader = Xini.loader()
                .limits(XiniLimits.defaults().withMaxFileBytes(LARGE_FILE_BOUND)).build();
        final String atLimit = ";" + "x".repeat(1_999_999);
        final String oneOver = ";" + "x".repeat(2_000_000);
        assertThat(loader.tryLoad(XiniSource.text("at-limit.ini", atLimit)).hasErrors()).isFalse();
        assertThat(loader.tryLoad(XiniSource.text("one-over.ini", oneOver)).codes()).contains("XINI1409");
    }

    @Test
    @DisplayName("applies a configured bound above one mebibyte to a large include")
    void configuredBoundAboveOneMebibyteAppliesToLargeInclude() {
        final XiniMemoryFiles files = XiniMemoryFiles.create()
                .put("at-limit.ini", ";" + "x".repeat(1_999_999))
                .put("one-over.ini", ";" + "x".repeat(2_000_000));
        final XiniLoader loader = Xini.loader().files(files)
                .limits(XiniLimits.defaults().withMaxFileBytes(LARGE_FILE_BOUND)).build();
        assertThat(loader.tryLoad(XiniSource.text("root.xini", "#include 'at-limit.ini'\n")).hasErrors()).isFalse();
        assertThat(loader.tryLoad(XiniSource.text("root.xini", "#include 'one-over.ini'\n")).codes())
                .contains("XINI1409");
    }
}
