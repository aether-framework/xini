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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * Tests which files of a workspace are found to include a document.
 *
 * <p>Answers are compared as lines: {@code complete} or {@code cut}, then the found files relative to the workspace.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class IncludingFilesTest {

    /**
     * The first line of a file.
     */
    private static final String HEAD = "#xini 1\n";

    /**
     * A file that includes {@code base.xini}.
     */
    private static final String TOP = HEAD + "#include \"base.xini\"\n";

    /**
     * The workspace folder.
     */
    @TempDir
    private Path folder;

    /**
     * The search under test.
     */
    @NotNull
    private final IncludingFiles files = new IncludingFiles();

    @Test
    @DisplayName("closed files of every name that include the document are found, directly and through a middle file")
    void closedFiles() throws IOException {
        this.write("base.xini", HEAD);
        this.write("conf/mid.xini", HEAD + "#include? '../base.xini'\n");
        this.write("top.xini", HEAD + "#include 'conf/mid.xini'\nx = 1\n[s]\ny = 2\n");
        this.write("other.xini", HEAD + "#include 'another.xini'\n");
        this.write("notes.txt", TOP);

        assertThat(this.find("base.xini")).containsExactly("complete", "conf/mid.xini", "notes.txt", "top.xini");
        assertThat(this.find("conf/mid.xini")).containsExactly("complete", "top.xini");
        assertThat(this.find("top.xini")).containsExactly("complete");
    }

    @Test
    @DisplayName("the include lines of a file on disk are compared as they are now, and a missing file has none")
    void writtenLines() throws IOException {
        this.write("top.xini", TOP);
        final VfsPath top = VfsPath.of(ResourceId.file(this.folder.resolve("top.xini")));
        final VfsPath gone = VfsPath.of(ResourceId.file(this.folder.resolve("gone.xini")));
        final Set<String> base = Set.of("base.xini");
        assertThat(this.files.isWritten(top, base, Cancellation.NONE)).isTrue();
        assertThat(this.files.isWritten(top, Set.of(), Cancellation.NONE)).isFalse();
        assertThat(this.files.isWritten(gone, Set.of(), Cancellation.NONE)).isTrue();
        assertThat(this.files.isWritten(gone, base, Cancellation.NONE)).isFalse();

        assertThat(this.find("base.xini")).containsExactly("complete", "top.xini");
        assertThat(this.files.isWritten(top, base, Cancellation.NONE)).as("as the search read it").isTrue();
        this.write("top.xini", HEAD + "#include 'another.xini'\n");
        assertThat(this.files.isWritten(top, base, Cancellation.NONE)).isFalse();
        assertThat(this.files.isWritten(top, Set.of("another.xini"), Cancellation.NONE)).isTrue();
    }

    @Test
    @DisplayName("comparing the include lines of a file ends with its request")
    void writtenLinesCancelled() throws IOException {
        this.write("top.xini", TOP);
        final VfsPath top = VfsPath.of(ResourceId.file(this.folder.resolve("top.xini")));
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            assertThatThrownBy(() -> this.files.isWritten(top, Set.of("base.xini"), source.token()))
                    .isInstanceOf(CancelledException.class);
        }
    }

    @Test
    @DisplayName("the include lines of an open file are read once")
    void openLinesOnce() {
        final IncludingFiles.Open open = new IncludingFiles.Open(this.path("top.xini"), SourceText.of("top.xini", TOP));
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            assertThatThrownBy(() -> open.requests(source.token())).isInstanceOf(CancelledException.class);
            assertThat(open.requests(Cancellation.none())).containsExactly("base.xini");
            assertThat(open.requests(source.token())).containsExactly("base.xini");
        }
    }

    @Test
    @DisplayName("the files that include lines link are found again without reading unchanged headers anew")
    void heldHeadersAreReadOnce() {
        final VfsPath top = this.path("top.xini");
        final VfsPath base = this.path("base.xini");
        final Map<VfsPath, SourceText> held = new HashMap<>(Map.of(top, SourceText.of("top.xini", TOP)));

        assertThat(this.files.connected(List.of(base), List.of(top), held::get, Cancellation.none()))
                .contains(top);
        held.put(top, SourceText.of("top.xini", TOP + "x = 1\n"));
        assertThat(this.files.connected(List.of(base), List.of(top), held::get, Cancellation.none()))
                .contains(top);
        assertThat(this.files.parsed()).as("the header did not change").isEqualTo(1);

        held.put(top, SourceText.of("top.xini", HEAD + "#include 'another.xini'\n"));
        assertThat(this.files.connected(List.of(base), List.of(top), held::get, Cancellation.none()))
                .doesNotContain(top);
        assertThat(this.files.parsed()).isEqualTo(2);
    }

    @Test
    @DisplayName("an include names the file at its path, not every file of the same name")
    void sameNames() throws IOException {
        for (int index = 100; index < 180; index++) {
            this.write("m" + index + "/base.xini", HEAD);
            this.write("m" + index + "/app.xini", TOP);
        }

        assertThat(this.find("m165/base.xini")).containsExactly("complete", "m165/app.xini");
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    @DisplayName("an include through a link names the file behind it, and a document opened through a link too")
    void linkedTargets(@NotNull @TempDir final Path outside) throws IOException {
        this.write("prod.xini", HEAD);
        this.write("app.xini", HEAD + "#include 'cur.xini'\n");
        Files.createSymbolicLink(this.folder.resolve("cur.xini"), this.folder.resolve("prod.xini"));
        Files.createSymbolicLink(outside.resolve("ws"), this.folder);

        assertThat(this.find("prod.xini")).containsExactly("complete", "app.xini");
        assertThat(this.lines(this.files.find(VfsPath.of(ResourceId.file(outside.resolve("ws/prod.xini"))), List.of(),
                List.of(this.folder), Cancellation.none(), () -> false))).containsExactly("complete", "app.xini");
    }

    @Test
    @DisplayName("every written form of an include names its file")
    void writtenForms() throws IOException {
        this.write("escape.xini", HEAD + "#include \"a/../\\u{62}ase.xini\"\n");
        this.write("branch.xini", HEAD + "#define A 1\n#if A\n#include \"BASE.xini\"\n#end\nx = 1\n");
        this.write("backslash.xini", HEAD + "#include 'a\\..\\base.xini'\n");
        this.write("carriage.xini", "#xini 1\r\n  #include 'base.xini'\r\n[s]\r\n");
        this.write("marked.ini", TOP);
        this.write("last.xini", HEAD + "#include 'base.xini'");
        this.write("UPPER.XINI", TOP);

        assertThat(this.find("base.xini")).containsExactly("complete", "UPPER.XINI", "backslash.xini", "branch.xini",
                "carriage.xini", "escape.xini", "last.xini", "marked.ini");
    }

    @Test
    @DisplayName("text that is no include of the file adds nothing")
    void noIncludes() throws IOException {
        this.write("plain.ini", "#include \"base.xini\"\n[s]\nk = v\n");
        this.write("comment.xini", HEAD + "; #include \"base.xini\"\n");
        this.write("value.xini", HEAD + "text = '#include \"base.xini\"'\n");
        this.write("broken.xini", HEAD + "#include\n#include base.xini\n#include \"base.xini\n");
        this.write("folder.xini", HEAD + "#include 'base.xini/'\n");

        assertThat(this.find("base.xini")).containsExactly("complete");
    }

    @Test
    @DisplayName("a cycle ends, and neither it nor a self include lists the document")
    void cycles() throws IOException {
        this.write("a.xini", HEAD + "#include 'b.xini'\n#include 'a.xini'\n");
        this.write("b.xini", HEAD + "#include 'a.xini'\n");

        assertThat(this.find("a.xini")).containsExactly("complete", "b.xini");
    }

    @Test
    @DisplayName("open documents come first and win over their text on disk")
    void openDocuments() throws IOException {
        this.write("a.xini", TOP);
        this.write("stale.xini", TOP);
        final List<IncludingFiles.Open> open = List.of(
                new IncludingFiles.Open(this.path("stale.xini"), SourceText.of("stale.xini", HEAD)),
                new IncludingFiles.Open(this.path("z.xini"), SourceText.of("z.xini", TOP)));

        assertThat(this.lines(this.files.find(this.path("base.xini"), open, List.of(this.folder), Cancellation.none(),
                () -> false))).containsExactly("complete", "z.xini", "a.xini");
        assertThat(this.lines(this.files.find(this.path("base.xini"), open, List.of(), Cancellation.none(),
                () -> false))).containsExactly("complete", "z.xini");
    }

    @Test
    @DisplayName("folders of tools are not searched, other hidden folders and a workspace folder of that name are")
    void skippedFolders() throws IOException {
        for (final String skipped : List.of(".git", "target", "build", "out", "node_modules", "src/target")) {
            this.write(skipped + "/top.xini", topAt(skipped));
        }
        this.write("src/top.xini", topAt("src"));
        this.write(".config/top.conf", topAt(".config"));

        assertThat(this.find("base.xini")).containsExactly("complete", ".config/top.conf", "src/top.xini");
        assertThat(this.lines(this.files.find(this.path("base.xini"), List.of(), List.of(this.folder.resolve("build")),
                Cancellation.none(), () -> false))).containsExactly("complete", "build/top.xini");
    }

    @Test
    @DisplayName("another checkout inside a workspace folder is not searched, the workspace folder itself is")
    void otherCheckouts() throws IOException {
        this.write(".git/HEAD", "ref: refs/heads/main\n");
        this.write("src/top.xini", topAt("src"));
        this.write("copies/one/.git", "gitdir: /elsewhere/one\n");
        this.write("copies/one/top.xini", topAt("copies/one"));
        this.write("copies/two/.git/HEAD", "ref: refs/heads/main\n");
        this.write("copies/two/deep/top.xini", topAt("copies/two/deep"));

        assertThat(this.find("base.xini")).containsExactly("complete", "src/top.xini");
        assertThat(this.lines(this.files.find(this.path("base.xini"), List.of(),
                List.of(this.folder, this.folder.resolve("copies/one")), Cancellation.none(), () -> false)))
                .containsExactly("complete", "copies/one/top.xini", "src/top.xini");
    }

    @Test
    @DisplayName("the checkout that holds the document is searched in a workspace of many")
    void ownCheckout() throws IOException {
        this.write("one/.git/HEAD", "ref: refs/heads/main\n");
        this.write("one/src/top.xini", topAt("src"));
        this.write("two/.git/HEAD", "ref: refs/heads/main\n");
        this.write("two/top.xini", HEAD + "#include '../one/base.xini'\n");

        assertThat(this.find("one/base.xini")).containsExactly("complete", "one/src/top.xini");
    }

    @Test
    @DisplayName("folders inside each other and repeated folders list a file once")
    void overlappingFolders() throws IOException {
        this.write("src/top.xini", topAt("src"));

        assertThat(this.lines(this.files.find(this.path("base.xini"), List.of(),
                List.of(this.folder.resolve("src"), this.folder, this.folder), Cancellation.none(), () -> false)))
                .containsExactly("complete", "src/top.xini");
    }

    @Test
    @DisplayName("a missing folder, a file as folder, a huge file and a file that is no text are skipped")
    void unusableFiles() throws IOException {
        this.write("top.xini", TOP);
        this.write("huge.xini", TOP + "; " + "x".repeat(1_048_576));
        Files.write(this.folder.resolve("binary.xini"), new byte[] {'#', 'x', (byte) 0xff, 0, (byte) 0xfe});
        Files.createDirectory(this.folder.resolve("folder.xini"));

        assertThat(this.lines(this.files.find(this.path("base.xini"), List.of(),
                List.of(this.folder.resolve("missing"), this.folder.resolve("top.xini"), this.folder),
                Cancellation.none(), () -> false))).containsExactly("complete", "top.xini");
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    @DisplayName("a file and a folder that may not be read are skipped")
    void unreadable() throws IOException {
        this.write("top.xini", TOP);
        this.write("closed/top.xini", TOP);
        this.write("denied.xini", TOP);
        final Set<PosixFilePermission> before = Files.getPosixFilePermissions(this.folder.resolve("closed"));
        Files.setPosixFilePermissions(this.folder.resolve("denied.xini"), Set.of());
        Files.setPosixFilePermissions(this.folder.resolve("closed"), Set.of());
        try {
            assumeFalse(Files.isReadable(this.folder.resolve("denied.xini")), "this user may read every file");
            assertThat(this.find("base.xini")).containsExactly("complete", "top.xini");
        } finally {
            Files.setPosixFilePermissions(this.folder.resolve("closed"), before);
        }
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    @DisplayName("links out of the folders are not followed, a workspace folder that is a link is searched")
    void links(@NotNull @TempDir final Path outside) throws IOException {
        this.write("top.xini", TOP);
        Files.writeString(outside.resolve("far.xini"), TOP);
        Files.createSymbolicLink(this.folder.resolve("file.xini"), outside.resolve("far.xini"));
        Files.createSymbolicLink(this.folder.resolve("linked"), outside);

        assertThat(this.find("base.xini")).containsExactly("complete", "top.xini");
        assertThat(this.lines(this.files.find(this.path("linked/base.xini"), List.of(),
                List.of(this.folder.resolve("linked")), Cancellation.none(), () -> false)))
                .containsExactly("complete", "linked/far.xini");
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    @DisplayName("what may lead to the document and cannot be searched is named")
    void unsearched(@NotNull @TempDir final Path outside) throws IOException {
        this.write("base.xini", HEAD);
        this.write("notes.txt", "x".repeat(1_048_577));
        this.write("sub/plain.xini", HEAD);
        Files.createSymbolicLink(this.folder.resolve("inside"), this.folder.resolve("sub"));
        Files.createSymbolicLink(this.folder.resolve("gone.xini"), this.folder.resolve("missing.xini"));
        assertThat(this.unread()).isNull();

        // the link reads its include lines from its own folder, the file behind it from another one
        Files.writeString(outside.resolve("far.xini"), TOP);
        Files.createSymbolicLink(this.folder.resolve("near.xini"), outside.resolve("far.xini"));
        assertThat(this.unread()).isEqualTo(this.folder.resolve("near.xini"));
        Files.delete(this.folder.resolve("near.xini"));
        assertThat(this.unread()).isNull();

        // a folder outside counts only when a file includes something in it
        Files.createSymbolicLink(this.folder.resolve("elsewhere"), outside);
        assertThat(this.unread()).isNull();
        this.write("user.xini", HEAD + "#include 'elsewhere/far.xini'\n");
        assertThat(this.unread()).isEqualTo(this.folder.resolve("elsewhere"));
    }

    @Test
    @DisplayName("a changed, deleted and re-created file is seen by the next search")
    void changedFiles() throws IOException {
        this.write("top.xini", TOP);
        assertThat(this.find("base.xini")).containsExactly("complete", "top.xini");

        this.write("top.xini", HEAD);
        assertThat(this.find("base.xini")).containsExactly("complete");

        Files.delete(this.folder.resolve("top.xini"));
        assertThat(this.find("base.xini")).containsExactly("complete");
        assertThat(this.files.remembered()).isZero();

        this.write("top.xini", TOP);
        assertThat(this.find("base.xini")).containsExactly("complete", "top.xini");
        assertThat(this.files.remembered()).isEqualTo(1);
    }

    @Test
    @DisplayName("two thousand files with an include line are complete, one more is cut, others do not count")
    void fileBound() throws IOException {
        for (int index = 0; index < 2_000; index++) {
            this.write("f" + index + ".ini", HEAD + "#include 'x.xini'\n");
            this.write("f" + index + ".txt", "");
        }
        assertThat(this.find("base.xini")).containsExactly("complete");
        assertThat(this.files.remembered()).isEqualTo(4_000);

        this.write("one-more.conf", HEAD + "#include 'x.xini'\n");
        assertThat(this.find("base.xini")).containsExactly("cut");
    }

    @Test
    @DisplayName("every include of a file counts up to the load's limit, beyond it only an unfound file is cut")
    void includeBound() throws IOException {
        final StringBuilder text = new StringBuilder(HEAD);
        for (int index = 0; index < 10_000; index++) {
            text.append("#include 'n").append(index).append(".xini'\n");
        }
        this.write("top.xini", text.toString());
        assertThat(this.find("n9999.xini")).containsExactly("complete", "top.xini");
        assertThat(this.find("base.xini")).containsExactly("complete");

        this.write("top.xini", text + "#include 'base.xini'\n");
        assertThat(this.find("base.xini")).containsExactly("cut");
        assertThat(this.find("n0.xini")).containsExactly("complete", "top.xini");
    }

    @Test
    @DisplayName("a search whose time is spent gives what it has and keeps what it read")
    void spentTime() throws IOException {
        for (int index = 0; index < 20; index++) {
            this.write("top" + index + ".xini", TOP);
        }
        final AtomicInteger asked = new AtomicInteger();
        final List<String> first = this.lines(this.files.find(this.path("base.xini"), List.of(), List.of(this.folder),
                Cancellation.none(), () -> asked.incrementAndGet() > 10));

        assertThat(first).first().isEqualTo("cut");
        assertThat(first).hasSizeBetween(2, 11);
        assertThat(this.files.remembered()).isEqualTo(first.size() - 1);
        assertThat(this.find("base.xini")).hasSize(21).first().isEqualTo("complete");
    }

    @Test
    @DisplayName("a cancelled search ends at once")
    void cancelled() throws IOException {
        this.write("top.xini", TOP);

        assertThatThrownBy(() -> this.files.find(this.path("base.xini"), List.of(), List.of(this.folder), () -> true,
                () -> false)).isInstanceOf(CancelledException.class);
    }

    /**
     * Searches for the files that include {@code base.xini}.
     *
     * @return what the search could not look at, or {@code null}
     */
    @Nullable
    private Path unread() {
        return this.files.find(this.path("base.xini"), List.of(), List.of(this.folder), Cancellation.none(),
                () -> false).unread();
    }

    /**
     * Writes a file that includes {@code base.xini} of the workspace folder.
     *
     * @param folder the folder of the file, relative to the workspace
     * @return the text
     */
    @NotNull
    private static String topAt(@NotNull final String folder) {
        return HEAD + "#include '" + "../".repeat(folder.split("/").length) + "base.xini'\n";
    }

    /**
     * Searches the workspace folder without open documents.
     *
     * @param document the document, relative to the workspace
     * @return the lines of the answer
     */
    @NotNull
    private List<String> find(@NotNull final String document) {
        return this.lines(this.files.find(this.path(document), List.of(), List.of(this.folder), Cancellation.none(),
                () -> false));
    }

    /**
     * Renders an answer.
     *
     * @param found the answer
     * @return its lines
     */
    @NotNull
    private List<String> lines(@NotNull final IncludingFiles.Found found) {
        final List<String> lines = new ArrayList<>();
        lines.add(found.complete() ? "complete" : "cut");
        final String prefix = VfsPath.of(ResourceId.file(this.folder)).value() + "/";
        found.roots().forEach(root -> lines.add(root.value().replace(prefix, "")));
        return lines;
    }

    /**
     * Returns the address of a file.
     *
     * @param name the file, relative to the workspace
     * @return its address
     */
    @NotNull
    private VfsPath path(@NotNull final String name) {
        return VfsPath.of(ResourceId.file(this.folder.resolve(name)));
    }

    /**
     * Writes a file and its folders.
     *
     * @param name the file, relative to the workspace
     * @param text its text
     * @throws IOException if it cannot be written
     */
    private void write(@NotNull final String name, @NotNull final String text) throws IOException {
        final Path file = this.folder.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }
}
