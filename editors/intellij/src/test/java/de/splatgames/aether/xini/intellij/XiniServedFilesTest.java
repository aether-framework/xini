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

package de.splatgames.aether.xini.intellij;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.EdtTestUtil;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.testFramework.fixtures.CodeInsightTestFixture;
import com.intellij.testFramework.fixtures.IdeaTestFixtureFactory;
import com.intellij.testFramework.fixtures.impl.LightTempDirTestFixtureImpl;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks which files the language server is told about, and under which address.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The language server")
@Timeout(value = 2, unit = TimeUnit.MINUTES)
class XiniServedFilesTest {

    /**
     * Folder outside the project.
     */
    @TempDir
    private Path outside;

    /**
     * The IDE with its project.
     */
    private CodeInsightTestFixture ide;

    /**
     * The client under test.
     */
    private XiniClientDescriptor client;

    @BeforeEach
    void start() throws Exception {
        final IdeaTestFixtureFactory factory = IdeaTestFixtureFactory.getFixtureFactory();
        this.ide = factory.createCodeInsightFixture(
                factory.createLightFixtureBuilder(null, "xini").getFixture(), new LightTempDirTestFixtureImpl(true));
        this.ide.setUp();
        this.client = new XiniClientDescriptor(this.ide.getProject(), null);
    }

    @AfterEach
    void stop() throws Exception {
        EdtTestUtil.runInEdtAndWait(() -> this.ide.tearDown());
    }

    @Test
    @DisplayName("knows the files of the project and files on the disk outside of it")
    void realFiles() throws Exception {
        assertTrue(this.isServed(this.ide.addFileToProject("a.xini", "a = 1\n").getVirtualFile()));
        assertTrue(this.isServed(this.file("a.xini")));
        assertFalse(this.isServed(this.file("a.txt")));
    }

    @Test
    @DisplayName("asks the server to mark the backquotes inside of names")
    void options() {
        assertEquals(Map.of("markInnerBackquotes", true), this.client.createInitializationOptions());
    }

    @Test
    @DisplayName("does not know a text without a file")
    void textWithoutAFile() {
        assertFalse(this.isServed(new LightVirtualFile("a.xini", "a = 1\n")));
    }

    @Test
    @DisplayName("knows an old revision of a file under another address than the file")
    void revision() throws Exception {
        final VirtualFile file = this.file("a b.xini");
        final VirtualFile revision = new Revision(file);

        assertTrue(this.isServed(revision), "the platform refuses the path of the file otherwise");
        final String address = this.client.getFileUri(revision);
        assertTrue(address.matches("untitled:view/\\d+/a%20b\\.xini"), address);
        assertEquals(address, this.client.getFileUri(revision));
        assertNull(this.client.findFileByUri(address));
        assertTrue(this.client.getFileUri(file).startsWith("file:///"), this.client.getFileUri(file));
    }

    @Test
    @DisplayName("knows an old revision without a look at the disk")
    void revisionWithoutTheDisk() throws Exception {
        // The temporary folder of the machine is the base of the test project.
        final Path folder = Files.createTempDirectory(Path.of("build").toAbsolutePath(), "unseen");
        final Path file = Files.writeString(folder.resolve("unseen.xini"), "a = 1\n");
        try {
            final String path = file.toString().replace('\\', '/');
            assertTrue(this.isServed(new Revision("unseen.xini", path)),
                    "the platform refuses the path of a file that is opened later otherwise");
            assertTrue(this.client.getFileUri(new Revision("unseen.xini", path)).startsWith("untitled:view/"));
            assertNull(LocalFileSystem.getInstance().findFileByPathIfCached(path), "the disk was asked");
        } finally {
            Files.delete(file);
            Files.delete(folder);
        }
        final String inside = this.ide.getProject().getBasePath() + "/unseen.xini";
        assertTrue(this.isServed(new Revision("unseen.xini", inside)));
        assertFalse(this.isServed(new Revision("unseen.xini",
                this.ide.getProject().getBasePath() + "/a.zip!/unseen.xini")));
    }

    @Test
    @DisplayName("knows files outside the project from IntelliJ IDEA 2026.3 on")
    void versions() {
        assertFalse(XiniServerFiles.isServedOutside(262));
        assertTrue(XiniServerFiles.isServedOutside(263));
        assertTrue(XiniServerFiles.isServedOutside(271));
    }

    /**
     * Writes a file outside the project.
     *
     * @param name name of the file
     * @return the file
     * @throws Exception if it cannot be written
     */
    @NotNull
    private VirtualFile file(@NotNull final String name) throws Exception {
        final VirtualFile file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(
                Files.writeString(this.outside.resolve(name), "a = 1\n"));
        assertNotNull(file);
        return file;
    }

    /**
     * Asks the client about a file, as the platform does.
     *
     * @param file the file
     * @return whether the server is told about it
     */
    private boolean isServed(@NotNull final VirtualFile file) {
        return ReadAction.compute(() -> this.client.isSupportedFile(file));
    }

    /**
     * A text that has the path of a file on the disk.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Revision extends LightVirtualFile {

        /**
         * Path of the file.
         */
        @NotNull
        private final String path;

        /**
         * Creates a revision.
         *
         * @param file the file
         */
        Revision(@NotNull final VirtualFile file) {
            this(file.getName(), file.getPath());
        }

        /**
         * Creates a revision of a file that may be unknown.
         *
         * @param name name of the file
         * @param path path of the file
         */
        Revision(@NotNull final String name, @NotNull final String path) {
            super(name, "a = 0\n");
            this.path = path;
        }

        @Override
        @NotNull
        public String getPath() {
            return this.path;
        }
    }
}
