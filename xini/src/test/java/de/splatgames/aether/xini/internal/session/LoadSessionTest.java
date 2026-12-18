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

package de.splatgames.aether.xini.internal.session;

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.xini.internal.failure.SchemaFailures;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests bounded load-session roots, disappearance and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LoadSessionTest {

    /**
     * Isolated root for file-system root tests.
     */
    @TempDir
    private Path tempDir;

    @Test
    void queryDepthIsExplicitAndMemoryRootLoads() {
        assertThat(LoadSession.QUERY_DEPTH).isEqualTo(128);
        final LoadRoot root = LoadRoot.memory("a.xini",
                name -> "k = v\n".getBytes(StandardCharsets.UTF_8), null);
        assertThat(LoadSession.load(LoadSettings.defaults(), root).isLoaded()).isTrue();
    }

    @Test
    void missingAndVanishedRootsReportFileUnreadable() {
        final LoadOutcome missing = LoadSession.load(LoadSettings.defaults(),
                LoadRoot.memory("missing.xini", name -> null, null));
        final AtomicInteger calls = new AtomicInteger();
        final LoadOutcome vanished = LoadSession.load(LoadSettings.defaults(), LoadRoot.memory("a.xini",
                name -> calls.getAndIncrement() == 0 ? "k = v\n".getBytes(StandardCharsets.UTF_8) : null, null));
        assertThat(missing.failure().code()).isEqualTo("XINI1405");
        assertThat(vanished.failure().code()).isEqualTo("XINI1405");
    }

    @Test
    void directoryAndInvalidMemoryRootsAreUnreadableFailures() {
        final LoadOutcome directory = LoadSession.load(LoadSettings.defaults(), LoadRoot.file(this.tempDir));
        final LoadOutcome invalid = LoadSession.load(LoadSettings.defaults(), LoadRoot.memory("a\\b.ini",
                name -> "k = v\n".getBytes(StandardCharsets.UTF_8), null));
        assertThat(directory.failure().code()).isEqualTo("XINI1405");
        assertThat(directory.failure().message()).contains("cannot be read");
        assertThat(invalid.failure().summary()).isEqualTo("error[XINI1405]: file mem:/a\\b.ini cannot be read: "
                + "request contains a backslash; use '/' as the separator");
    }

    @Test
    void accessDeniedRootsReportTheStableReasonWhenPosixPermissionsEnforceIt() throws IOException {
        final Path denied = Files.createDirectory(this.tempDir.resolve("denied"));
        final Set<PosixFilePermission> original;
        try {
            original = Files.getPosixFilePermissions(denied);
        } catch (final UnsupportedOperationException exception) {
            Assumptions.assumeTrue(false, "POSIX permissions are unavailable");
            return;
        }
        try {
            Files.setPosixFilePermissions(denied, Set.of());
            Assumptions.assumeFalse(Files.isReadable(denied), "the current process bypasses POSIX permissions");
            final LoadOutcome outcome = LoadSession.load(LoadSettings.defaults(),
                    LoadRoot.file(denied.resolve("a.ini")));
            assertThat(outcome.failure().summary()).contains("XINI1405").contains("access is denied");
        } finally {
            Files.setPosixFilePermissions(denied, original);
        }
    }

    @Test
    void fileSystemRootAndChildrenOfFilesAreUnreadableFailures() throws Exception {
        final Path root = Objects.requireNonNull(this.tempDir.getRoot(), "temporary directory root");
        final Path file = java.nio.file.Files.writeString(this.tempDir.resolve("file.ini"), "k = v\n");
        final LoadOutcome fileSystemRoot = LoadSession.load(LoadSettings.defaults(), LoadRoot.file(root));
        final LoadOutcome childOfFile = LoadSession.load(LoadSettings.defaults(),
                LoadRoot.file(file.resolve("child.ini")));
        assertThat(fileSystemRoot.failure().summary()).contains("XINI1405").contains("the path is a directory");
        // Windows reports a path below a file as missing
        assertThat(childOfFile.failure().summary()).contains("XINI1405").containsAnyOf(
                FileSystems.getDefault().supportedFileAttributeViews().contains("posix")
                        ? new String[]{"the path cannot be resolved"}
                        : new String[]{"the path cannot be resolved", "the file does not exist"});
    }

    @Test
    @DisplayName("A provisional validator is skipped whenever language processing already reported an error.")
    void validatorIsNotCalledAfterLanguageErrors() {
        final AtomicInteger calls = new AtomicInteger();
        final LoadValidator validator = (state, cancellation) -> {
            calls.incrementAndGet();
            return List.of();
        };
        final LoadRoot root = LoadRoot.memory("broken.xini",
                name -> "#xini 1\nx = [\n".getBytes(StandardCharsets.UTF_8), null);

        final LoadOutcome outcome = LoadSession.load(LoadSettings.defaults(), root, validator);
        assertThat(outcome.isLoaded()).isFalse();
        assertThat(calls).hasValue(0);
    }

    @Test
    @DisplayName("Language and validator diagnostics receive one shared report-policy pass.")
    void validatorDiagnosticsReceiveOneReportLimitNote() {
        final LoadSettings defaults = LoadSettings.defaults();
        final LoadSettings limited = defaults.withLimits(defaults.syntaxLimits(), defaults.loadLimits(),
                defaults.scriptLimits(), 1, defaults.followsLinks());
        final LoadValidator validator = (state, cancellation) -> List.of(
                SchemaFailures.missing(state.snapshot(), XiniPath.of("one"), null, null),
                SchemaFailures.missing(state.snapshot(), XiniPath.of("two"), null, null));
        final LoadRoot root = LoadRoot.memory("valid.xini",
                name -> "#xini 1\nvalue = 1\n".getBytes(StandardCharsets.UTF_8), null);

        final LoadOutcome outcome = LoadSession.load(limited, root, validator);
        assertThat(outcome.isLoaded()).isFalse();
        assertThat(outcome.failure().diagnostics()).hasSize(2);
        assertThat(outcome.failure().diagnostics().get(0).code().id()).isEqualTo("XINI5060");
        assertThat(outcome.failure().diagnostics().get(1).code().id()).isEqualTo("XINI5010");
    }

    @Test
    void cancelledBeforeTheLoadPropagatesCancellation() {
        try (CancellationSource source = CancellationSource.create()) {
            assertThat(source.cancel()).isTrue();
            final LoadRoot root = LoadRoot.memory("a.xini",
                    name -> "k = v\n".getBytes(StandardCharsets.UTF_8), null);
            assertThatThrownBy(() -> LoadSession.load(LoadSettings.defaults(), root, source.token()))
                    .isInstanceOf(CancelledException.class);
        }
    }
}
