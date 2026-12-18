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
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests explicit file-system roots, link policy and resolver precedence.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LoaderRootsTest {

    /**
     * Isolated disk tree.
     */
    @TempDir
    private Path tempDir;

    @Test
    void explicitRootMustContainTheRootFileUnlessAnotherRootDoes() throws IOException {
        final Path jail = Files.createDirectory(this.tempDir.resolve("jail"));
        final Path outside = Files.writeString(this.tempDir.resolve("outside.xini"), "value = outside\n",
                StandardCharsets.UTF_8);
        final XiniLoadResult refused = Xini.loader().root(jail).tryLoad(outside);
        final XiniConfig admitted = Xini.loader().root(jail).allowRoot(this.tempDir).load(outside);
        assertThat(refused.codes()).contains("XINI1405");
        assertThat(admitted.getString("value")).isEqualTo("outside");
    }

    @Test
    void additionalRootAdmitsAbsoluteAndParentRelativeIncludes() throws IOException {
        final Path app = Files.createDirectory(this.tempDir.resolve("app"));
        final Path shared = Files.createDirectory(this.tempDir.resolve("shared"));
        final Path included = Files.writeString(shared.resolve("value.xini"), "shared = yes\n",
                StandardCharsets.UTF_8);
        final Path absoluteRoot = Files.writeString(app.resolve("absolute.xini"),
                "#include '" + included + "'\n", StandardCharsets.UTF_8);
        final Path relativeRoot = Files.writeString(app.resolve("relative.xini"),
                "#include '../shared/value.xini'\n", StandardCharsets.UTF_8);
        final XiniLoader loader = Xini.loader().allowRoot(shared).build();
        assertThat(loader.load(absoluteRoot).getString("shared")).isEqualTo("yes");
        assertThat(loader.load(relativeRoot).getString("shared")).isEqualTo("yes");
    }

    @Test
    @Tag("symlink")
    void grantedLinkAdmitsAbsoluteIncludesOfItsSpellingOnly() throws IOException {
        final Path app = Files.createDirectory(this.tempDir.resolve("app"));
        final Path real = Files.createDirectory(this.tempDir.resolve("real"));
        Files.writeString(real.resolve("value.xini"), "shared = yes\n", StandardCharsets.UTF_8);
        Files.writeString(this.tempDir.resolve("secret.xini"), "secret = yes\n", StandardCharsets.UTF_8);
        final Path granted = this.tempDir.resolve("granted");
        final Path other = this.tempDir.resolve("other");
        try {
            Files.createSymbolicLink(granted, real);
            Files.createSymbolicLink(other, real);
            Files.createSymbolicLink(real.resolve("escape.xini"), this.tempDir.resolve("secret.xini"));
        } catch (final IOException | UnsupportedOperationException | SecurityException exception) {
            Assumptions.assumeTrue(false, "symbolic links are unavailable: " + exception.getClass().getSimpleName());
        }
        final Path inside = including(app, "inside.xini", granted.resolve("value.xini"));
        final Path ungranted = including(app, "ungranted.xini", other.resolve("value.xini"));
        final Path escaping = including(app, "escaping.xini", granted.resolve("escape.xini"));
        final XiniLoader allowed = Xini.loader().allowRoot(granted).build();
        final XiniLoader jailed = Xini.loader().root(granted).allowRoot(app).build();

        assertThat(allowed.load(inside).getString("shared")).isEqualTo("yes");
        assertThat(jailed.load(inside).getString("shared")).isEqualTo("yes");
        assertThat(allowed.tryLoad(ungranted).codes()).contains("XINI1404");
        assertThat(allowed.tryLoad(escaping).codes()).contains("XINI1404");
    }

    /**
     * Writes a file that includes another file by its absolute path.
     *
     * @param directory directory of the new file
     * @param name name of the new file
     * @param included absolute path to include
     * @return path of the new file
     * @throws IOException if the file cannot be written
     */
    @NotNull
    private static Path including(@NotNull final Path directory, @NotNull final String name,
                                  @NotNull final Path included) throws IOException {
        return Files.writeString(directory.resolve(name), "#include '" + included + "'\n", StandardCharsets.UTF_8);
    }

    @Test
    void ungrantedAbsoluteIncludeHasNoExistenceHint() throws IOException {
        final Path root = Files.writeString(this.tempDir.resolve("root.xini"),
                "#include '/etc/hostname'\n", StandardCharsets.UTF_8);
        final XiniLoadResult result = Xini.tryLoad(root);
        assertThat(result.codes()).contains("XINI1404");
        assertThat(result.render()).doesNotContain("does not exist", "exists");
    }

    @Test
    @Tag("symlink")
    void strictPresetRefusesAnInsideLinkThatDefaultsFollow() throws IOException {
        final Path target = Files.writeString(this.tempDir.resolve("target.xini"), "linked = yes\n",
                StandardCharsets.UTF_8);
        final Path link = this.tempDir.resolve("link.xini");
        try {
            Files.createSymbolicLink(link, target.getFileName());
        } catch (final IOException | UnsupportedOperationException | SecurityException exception) {
            Assumptions.assumeTrue(false, "symbolic links are unavailable: " + exception.getClass().getSimpleName());
        }
        final Path root = Files.writeString(this.tempDir.resolve("root.xini"), "#include 'link.xini'\n",
                StandardCharsets.UTF_8);
        assertThat(Xini.load(root).getString("linked")).isEqualTo("yes");
        assertThat(Xini.loader().limits(XiniLimits.strict()).tryLoad(root).codes()).contains("XINI1404");
    }

    @Test
    void diskMemberPrecedesTheConfiguredClassPathMember() throws IOException {
        final Path root = Files.writeString(this.tempDir.resolve("root.xini"),
                "#include 'resource-root.xini'\n", StandardCharsets.UTF_8);
        final XiniLoader loader = Xini.loader().resources(LoaderRootsTest.class).build();
        assertThat(loader.load(root).getString("origin")).isEqualTo("classpath");
        Files.writeString(this.tempDir.resolve("resource-root.xini"), "origin = disk\n", StandardCharsets.UTF_8);
        assertThat(loader.load(root).getString("origin")).isEqualTo("disk");
    }

    @Test
    void missingMemoryRootIsNotReplacedByAConfiguredMemorySet() {
        final XiniMemoryFiles absent = XiniMemoryFiles.create();
        final XiniMemoryFiles configured = XiniMemoryFiles.of(java.util.Map.of("app.xini", "origin = configured\n"));
        final XiniLoadResult result = Xini.loader().files(configured)
                .tryLoad(XiniSource.memory(absent, "app.xini"));
        assertThat(result.codes()).contains("XINI1405");
    }

    @Test
    void relativeRootSpellingIsCapturedAsAnAbsolutePath() {
        final XiniLoader relative = Xini.loader().root(Path.of("")).build();
        final XiniLoader absolute = Xini.loader().root(Path.of("").toAbsolutePath().normalize()).build();
        assertThat(relative.toString()).isEqualTo(absolute.toString());
    }
}
