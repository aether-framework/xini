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

import de.splatgames.aether.xini.edit.XiniEditResult;
import de.splatgames.aether.xini.exception.XiniWriteException;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.store.XiniWritability;
import de.splatgames.aether.xini.store.XiniWritePolicy;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests modifier, include, policy, and conditional rows of the live set matrix.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SetMatrixTest {

    /**
     * Writable temporary directory for source permission checks.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("deprecated write succeeds with warning and required removal fails")
    void deprecatedWriteSucceedsWithWarningAndRequiredRemovalFails() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of(
                "requirements.xini", "#xini 1\nrequired needed: int\n"));
        final XiniConfig config = Xini.loader().files(files).load(XiniSource.text("root.xini", """
                #xini 1
                #include 'requirements.xini'
                deprecated("use replacement") old = 1
                needed = 2
                """));

        final XiniEditResult deprecated = config.trySet("old", 3);
        final XiniWriteException required = org.junit.jupiter.api.Assertions.assertThrows(
                XiniWriteException.class, () -> config.remove("needed"));

        assertAll(
                () -> assertThat(deprecated.hasErrors()).isFalse(),
                () -> assertThat(deprecated.codes()).contains("XINI4009"),
                () -> assertThat(config.getInt("old")).isEqualTo(3),
                () -> assertThat(required.code()).isEqualTo("XINI4007"),
                () -> assertThat(required.reason()).isNull(),
                () -> assertThat(config.getInt("needed")).isEqualTo(2));
    }

    @Test
    @DisplayName("active conditional definition is writable")
    void activeConditionalDefinitionIsWritable() {
        final XiniConfig config = Xini.parse("""
                #xini 1
                #if true
                selected = 1
                #else
                selected = 2
                #endif
                """);

        config.set("selected", 3);

        assertThat(config.getInt("selected")).isEqualTo(3);
    }

    @Test
    @DisplayName("root only policy refuses an included definition at set time")
    void rootOnlyPolicyRefusesAnIncludedDefinitionAtSetTime() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of(
                "base.xini", "#xini 1\n[included]\nkey = 1\n"));
        final XiniConfig config = Xini.loader().files(files).writePolicy(XiniWritePolicy.rootOnly())
                .load(XiniSource.text("root.xini", "#xini 1\n#include 'base.xini'\n"));

        final XiniWriteException failure = org.junit.jupiter.api.Assertions.assertThrows(
                XiniWriteException.class, () -> config.set("included.key", 2));

        assertAll(
                () -> assertThat(failure.code()).isEqualTo("XINI4004"),
                () -> assertThat(failure.reason()).isEqualTo(
                        de.splatgames.aether.xini.store.XiniWritability.REFUSED_BY_POLICY),
                () -> assertThat(config.getInt("included.key")).isEqualTo(1),
                () -> assertThat(config.snapshot().revision()).isEqualTo(1L));
    }

    @Test
    @DisplayName("classpath and charset targets refuse unrepresentable persistent writes")
    void classpathAndCharsetTargetsRefuseUnrepresentablePersistentWrites() {
        final XiniConfig resource = Xini.load(XiniSource.resource(SetMatrixTest.class, "resource-root.xini"));
        final XiniConfig latin1 = Xini.loader().charset(StandardCharsets.ISO_8859_1).load(XiniSource.bytes(
                "latin1.xini", "#xini 1\nvalue = ok\n".getBytes(StandardCharsets.ISO_8859_1)));

        final XiniEditResult resourceFailure = resource.trySet("origin", "memory");
        final XiniEditResult charsetFailure = latin1.trySet("value", "€");
        final XiniWriteException resourceException = org.junit.jupiter.api.Assertions.assertThrows(
                XiniWriteException.class, resourceFailure::orThrow);
        final XiniWriteException charsetException = org.junit.jupiter.api.Assertions.assertThrows(
                XiniWriteException.class, charsetFailure::orThrow);

        assertAll(
                () -> assertThat(resourceFailure.codes()).containsExactly("XINI4003"),
                () -> assertThat(resourceFailure.changed()).isFalse(),
                () -> assertThat(resourceException.reason()).isEqualTo(XiniWritability.SOURCE_IS_RESOURCE),
                () -> assertThat(charsetFailure.codes()).containsExactly("XINI4006"),
                () -> assertThat(charsetFailure.changed()).isFalse(),
                () -> assertThat(charsetException.reason()).isNull(),
                () -> assertThat(resource.getString("origin")).isEqualTo("classpath"),
                () -> assertThat(latin1.getString("value")).isEqualTo("ok"));
    }

    @Test
    @DisplayName("classpath volatile key accepts an in memory update")
    void classpathVolatileKeyAcceptsAnInMemoryUpdate() throws IOException {
        final Path resource = this.tempDir.resolve("volatile-resource.xini");
        Files.writeString(resource, "#xini 1\nplain = 1\nvolatile runtime = 2\n", StandardCharsets.UTF_8);
        final XiniConfig config;
        try (URLClassLoader loader = new URLClassLoader(
                new java.net.URL[]{this.tempDir.toUri().toURL()}, null)) {
            config = Xini.load(XiniSource.resource(loader, "volatile-resource.xini"));
        }

        config.set("runtime", 3);

        assertAll(
                () -> assertThat(config.getInt("runtime")).isEqualTo(3),
                () -> assertThat(config.isModified("runtime")).isTrue(),
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(config.snapshot().revision()).isEqualTo(2L));
    }

    @Test
    @DisplayName("read only disk source refuses a persistent update")
    void readOnlyDiskSourceRefusesAPersistentUpdate() throws IOException {
        Assumptions.assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
        final Path file = this.tempDir.resolve("read-only.xini");
        Files.writeString(file, "#xini 1\nvalue = 1\n", StandardCharsets.UTF_8);
        final XiniConfig config = Xini.load(file);
        final Set<PosixFilePermission> original = Files.getPosixFilePermissions(file);
        try {
            Files.setPosixFilePermissions(file, Set.of(PosixFilePermission.OWNER_READ));
            Assumptions.assumeFalse(Files.isWritable(file));

            final XiniWriteException failure = org.junit.jupiter.api.Assertions.assertThrows(
                    XiniWriteException.class, () -> config.set("value", 2));

            assertAll(
                    () -> assertThat(failure.code()).isEqualTo("XINI4003"),
                    () -> assertThat(failure.reason()).isEqualTo(XiniWritability.SOURCE_NOT_WRITABLE),
                    () -> assertThat(config.getInt("value")).isEqualTo(1),
                    () -> assertThat(config.snapshot().revision()).isEqualTo(1L));
        } finally {
            Files.setPosixFilePermissions(file, original);
        }
    }

    @Test
    @DisplayName("final data key remains writable through the live api")
    void finalDataKeyRemainsWritableThroughTheLiveApi() {
        final XiniConfig config = Xini.parse("#xini 1\nfinal key = 1\n");

        config.set("key", 2);

        assertThat(config.getInt("key")).isEqualTo(2);
    }
}
