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

package de.splatgames.aether.xini.model.load;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourcePolicy;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies drive and rooted include routing on Windows file systems.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("windows")
class XiniResolversWindowsPathTest {

    /**
     * Per-test Windows directory.
     */
    @NotNull
    @TempDir
    private Path tempDirectory;

    @Test
    @DisplayName("on Windows drive and rooted paths retain the including drive")
    void driveAndRootedPathsResolveInsideRoot() throws IOException {
        Assumptions.assumeTrue(File.separatorChar == '\\', "Windows drive semantics are required");
        final Path root = this.tempDirectory.toRealPath();
        final Path conf = Files.createDirectories(root.resolve("conf"));
        final Path app = Files.writeString(root.resolve("app.xini"), "root", StandardCharsets.UTF_8);
        final Path baseFile = Files.writeString(conf.resolve("base.xini"), "base", StandardCharsets.UTF_8);
        final ResourceSnapshot snapshot = XiniResolvers.snapshot(XiniResolvers.fileSystem(
                ResourcePolicy.builder().allowRoot(root).build()));
        final ResourceId base = ((ResourceLookup.Found) snapshot.resolve(app.toString(), null)).resource();
        final ResourceLookup.Found expected = (ResourceLookup.Found) snapshot.resolve(baseFile.toString(), null);
        final String driveRequest = ((IncludePathCheck.Accepted) XiniResolvers.checkIncludePath(baseFile.toString()))
                .request();
        final String rootedRequest = baseFile.toString().substring(2).replace('\\', '/');
        assertAll(
                () -> assertThat(snapshot.resolve(driveRequest, base)).isEqualTo(expected),
                () -> assertThat(snapshot.resolve(rootedRequest, base)).isEqualTo(expected),
                () -> assertThat(snapshot.resolve("d:/other-drive.xini", base))
                        .isInstanceOf(ResourceLookup.Denied.class),
                () -> assertThat(snapshot.resolve("nul", base))
                        .isEqualTo(new ResourceLookup.Invalid("\"nul\" is a reserved device name on Windows")),
                () -> assertThat(snapshot.resolve("x.xini.", base))
                        .isEqualTo(new ResourceLookup.Invalid("segment ends in \".\" or a blank")),
                () -> assertThat(snapshot.resolve("a.xini:s", base)).isEqualTo(new ResourceLookup.Invalid(
                        "\":\" is allowed only in a drive prefix such as 'C:\\'; "
                                + "include paths are file paths, not URLs")));
    }
}
