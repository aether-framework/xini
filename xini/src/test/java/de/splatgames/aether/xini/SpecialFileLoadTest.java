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
import de.splatgames.aether.xini.load.XiniLoadResult;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Proves that a load never waits on a special file and names a file by the path the host used.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class SpecialFileLoadTest {

    /**
     * Bound of every load run here.
     */
    private static final Duration BOUND = Duration.ofSeconds(30);

    /**
     * Creates a named pipe without a writer, or skips the test.
     *
     * @param pipe path of the pipe
     * @throws IOException if the tool cannot be started
     * @throws InterruptedException if the test is interrupted
     */
    private static void pipe(@NotNull final Path pipe) throws IOException, InterruptedException {
        assumeTrue(pipe.getFileSystem().supportedFileAttributeViews().contains("posix"), "named pipes need POSIX");
        final Process process = new ProcessBuilder("mkfifo", pipe.toString()).start();
        assertThat(process.waitFor(10, TimeUnit.SECONDS)).isTrue();
        assertThat(process.exitValue()).isZero();
    }

    /**
     * Loads a file below a root, within the bound.
     *
     * @param root include root
     * @param file file to load
     * @return the result
     */
    @NotNull
    private static XiniLoadResult load(@NotNull final Path root, @NotNull final Path file) {
        return assertTimeoutPreemptively(BOUND, () -> Xini.loader().root(root).tryLoad(file));
    }

    @Test
    @DisplayName("an include of a named pipe fails at once, an optional one too")
    void includeOfAPipe(@TempDir @NotNull final Path directory) throws IOException, InterruptedException {
        final Path root = directory.toRealPath();
        pipe(root.resolve("pipe.xini"));
        for (final String line : new String[]{"#include", "#include?"}) {
            final Path main = Files.writeString(root.resolve("main.xini"), "#xini 1\n" + line + " 'pipe.xini'\n");

            final XiniLoadResult result = load(root, main);

            assertThat(result.codes()).containsExactly("XINI1405");
            assertThat(result.diagnostics().getFirst().message()).contains("pipe.xini", "not a regular file");
        }
    }

    @Test
    @DisplayName("a named pipe as the loaded file fails at once")
    void rootPipe(@TempDir @NotNull final Path directory) throws IOException, InterruptedException {
        final Path root = directory.toRealPath();
        final Path pipe = root.resolve("main.xini");
        pipe(pipe);

        final XiniLoadResult result = load(root, pipe);

        assertThat(result.codes()).containsExactly("XINI1405");
        assertThat(result.diagnostics().getFirst().message()).contains("not a regular file");
    }

    @Test
    @DisplayName("a link that leaves the root is named by its own path, never by its target")
    void linkOutOfTheRoot(@TempDir @NotNull final Path directory) throws IOException {
        final Path base = directory.toRealPath();
        final Path root = Files.createDirectories(base.resolve("root/sub")).getParent();
        final Path target = Files.writeString(Files.createDirectory(base.resolve("outside")).resolve("o.xini"), "");
        final Path link = root.resolve("sub/link.xini");
        assumeTrue(link.getFileSystem().supportedFileAttributeViews().contains("posix"), "links need POSIX");
        Files.createSymbolicLink(link, target);

        final XiniLoadResult result = load(root, link);

        assertThat(result.codes()).containsExactly("XINI1405");
        assertThat(result.diagnostics().getFirst().message())
                .contains("sub/link.xini", "outside the allowed roots")
                .doesNotContain("o.xini", "outside/");
    }

    @Test
    @DisplayName("include depth zero still allows the standard library, not host files")
    void depthZeroAllowsTheLibrary(@TempDir @NotNull final Path directory) throws IOException {
        final Path root = directory.toRealPath();
        Files.writeString(root.resolve("b.xini"), "b = 2\n");
        final Path library = Files.writeString(root.resolve("a.xini"), "#xini 1.1\n#include 'xini:units'\n");
        final Path both = Files.writeString(root.resolve("c.xini"),
                "#xini 1.1\n#include 'xini:units'\n#include 'b.xini'\n");
        final XiniLimits none = XiniLimits.defaults().withMaxIncludeDepth(0);

        assertThat(Xini.loader().root(root).limits(none).tryLoad(library).codes()).isEmpty();
        assertThat(Xini.loader().root(root).limits(none).tryLoad(both).codes()).containsExactly("XINI1407");
    }

    @Test
    @DisplayName("the standard library counts toward no include depth limit")
    void libraryBelowTheDepthLimit(@TempDir @NotNull final Path directory) throws IOException {
        final Path root = directory.toRealPath();
        Files.writeString(root.resolve("h.xini"), "#xini 1.1\n#include 'xini:units'\n");
        final Path main = Files.writeString(root.resolve("main.xini"), "#xini 1.1\n#include 'h.xini'\n");

        assertThat(Xini.loader().root(root).limits(XiniLimits.defaults().withMaxIncludeDepth(1)).tryLoad(main).codes())
                .isEmpty();
    }

    @Test
    @DisplayName("a file refused below the depth limit still loads from a shallower include")
    void refusedDeepLoadsShallow(@TempDir @NotNull final Path directory) throws IOException {
        final Path root = directory.toRealPath();
        Files.writeString(root.resolve("c.xini"), "#xini 1\nc = 3\n");
        Files.writeString(root.resolve("a.xini"), "#xini 1\n#include 'c.xini'\n");
        final Path main = Files.writeString(root.resolve("main.xini"),
                "#xini 1\n#include 'a.xini'\n#include 'c.xini'\n");

        final XiniLoadResult result = Xini.loader().root(root)
                .limits(XiniLimits.defaults().withMaxIncludeDepth(1)).tryLoad(main);

        assertThat(result.codes()).containsExactly("XINI1407");
        assertThat(result.render()).contains("a.xini:2:10").doesNotContain("main.xini:3:10");
    }

    @Test
    @DisplayName("at depth zero the includes keep their source order")
    void depthZeroKeepsTheSourceOrder(@TempDir @NotNull final Path directory) throws IOException {
        final Path root = directory.toRealPath();
        Files.writeString(root.resolve("b.xini"), "b = 2\n");
        final Path main = Files.writeString(root.resolve("main.xini"),
                "#xini 1.1\n#include 'b.xini'\n#include 'xini:units'\n#include 'b.xini'\n");

        final XiniLoadResult result = Xini.loader().root(root)
                .limits(XiniLimits.defaults().withMaxIncludeDepth(0)).tryLoad(main);

        assertThat(result.codes()).containsExactly("XINI1407", "XINI1407");
    }
}
