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

package de.splatgames.aether.xini.lsp.completion;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionKind;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies which files and folders an include offers. The workspace is the folder {@code w}, beside the folder
 * {@code out} that must never show. The mark {@code <|>} in a text is the caret.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class IncludePathItemsTest {

    /**
     * The mark of the caret.
     */
    private static final String CARET = "<|>";

    /**
     * Holds the workspace and what lies beside it.
     */
    @TempDir
    private Path temp;

    /**
     * Accesses to the file system that a request made.
     */
    @NotNull
    private final List<String> accesses = new ArrayList<>();

    /**
     * Creates the workspace.
     */
    @BeforeEach
    void create() throws IOException {
        this.write("w/a.xini", "w/b.xini", "w/B2.INI", "w/notes.txt", "w/.hidden.xini", "w/.git/x.xini",
                "w/conf/db.xini", "w/conf/more/deep.xini", "w/Assets/i.xini", "w/z.ini/inner.xini", "out/secret.xini");
    }

    @ParameterizedTest
    @ValueSource(strings = {"#include '<|>'", "#include '<|>", "#include \"<|>\"", "#include? 'b<|>'",
            "#include 'b<|>.xini'", "#include './<|>'", "#include 'conf/../<|>'", "#include 'conf/more/../../<|>'",
            "#if A\n#include '<|>'\n#endif"})
    @DisplayName("folders come first with a slash, then files, without the file itself, hidden and other files")
    void folderOfTheFile(@NotNull final String line) {
        assertThat(this.labels(line)).containsExactly("Assets/", "conf/", "z.ini/", "b.xini", "B2.INI");
    }

    @Test
    @DisplayName("the path before the last slash chooses the folder")
    void chosenFolder() {
        assertThat(this.labels("#include 'conf/<|>'")).containsExactly("more/", "db.xini");
        assertThat(this.labels("#include 'conf/more/d<|>'")).containsExactly("deep.xini");
        assertThat(this.labels("#include 'z.ini/<|>'")).containsExactly("inner.xini");
        assertThat(this.labels("#include 'b.xini/<|>'")).isEmpty();
        assertThat(this.labels("#include 'nope/<|>'")).isEmpty();
        assertThat(this.labels("w/conf/db.xini", "#include '../<|>'"))
                .containsExactly("Assets/", "conf/", "z.ini/", "a.xini", "b.xini", "B2.INI");
        assertThat(this.labels("w/conf/db.xini", "#include '../conf/<|>'")).containsExactly("more/");
    }

    @Test
    @DisplayName("an item replaces one part of the path, a folder also the slash that follows")
    void edits() {
        final CompletionList list = this.complete("#include 'conf/d<|>x' ; text");
        assertThat(list.range()).isEqualTo(TextRange.of(23, 25));
        assertThat(list.items()).extracting(CompletionItem::kind)
                .containsExactly(CompletionKind.FOLDER, CompletionKind.FILE);
        assertThat(list.items()).extracting(CompletionItem::insertText).containsExactly("more/", "db.xini");
        assertThat(list.items()).extracting(CompletionItem::filterText).containsExactly("more/", "db.xini");
        assertThat(list.isIncomplete()).isFalse();

        final CompletionList middle = this.complete("#include 'co<|>/db.xini'");
        assertThat(middle.range()).isEqualTo(TextRange.of(18, 21));
        assertThat(middle.items()).extracting(CompletionItem::label).containsExactly("Assets/", "conf/", "z.ini/");
    }

    @Test
    @DisplayName("files that another line includes already are not offered")
    void includedFiles() {
        assertThat(this.labels("#include 'b.xini'\n#include '<|>'\n#include? \"./conf/db.xini\""))
                .containsExactly("Assets/", "conf/", "z.ini/", "B2.INI");
        assertThat(this.labels("#include 'conf/../b.xini'\n#include 'b<|>.xini'\n")).endsWith("B2.INI")
                .doesNotContain("b.xini");
        assertThat(this.labels("#include 'b<|>.xini'\n#include 'B2.INI'")).endsWith("b.xini")
                .doesNotContain("B2.INI");
    }

    @ParameterizedTest
    @ValueSource(strings = {"../", "../out/", "../nope/", "../../", "../../../../../../../../../../../", "/", "/etc/",
            "//host/share/", "C:/", "c:/Windows/", "conf/../../out/", "~/", "conf//", "a\\../",
            "file:///", "xini:x/", "*/", "${HOME}/", "con/", "conf./", "nul\u0000/"})
    @DisplayName("a path that is not in the workspace has the same empty answer and touches no disk")
    void outside(@NotNull final String directory) {
        final CompletionList list = this.complete("#include '" + directory + "<|>'");
        assertThat(list.items()).isEmpty();
        assertThat(list.isIncomplete()).isFalse();
        assertThat(this.accesses).isEmpty();
    }

    @Test
    @DisplayName("a path may leave the workspace only to come back to it")
    void outAndBack() {
        assertThat(this.labels("#include '../w/conf/<|>'")).containsExactly("more/", "db.xini");
    }

    @Test
    @DisplayName("without a workspace the folder of the file and what is below it count")
    void withoutWorkspace() {
        assertThat(this.complete("w/conf/db.xini", "#include '<|>'", List.of(), List.of()).items())
                .extracting(CompletionItem::label).containsExactly("more/");
        assertThat(this.complete("w/conf/db.xini", "#include 'more/<|>'", List.of(), List.of()).items())
                .extracting(CompletionItem::label).containsExactly("deep.xini");
        this.accesses.clear();
        assertThat(this.complete("w/conf/db.xini", "#include '../<|>'", List.of(), List.of()).items()).isEmpty();
        assertThat(this.accesses).isEmpty();
    }

    @Test
    @DisplayName("each workspace folder counts, a missing one does no harm, and a file outside all has nothing")
    void severalWorkspaces() {
        final List<String> folders = List.of("gone", "w/conf", "out");
        assertThat(this.complete("w/conf/db.xini", "#include '../../out/<|>'", folders, List.of()).items())
                .extracting(CompletionItem::label).containsExactly("secret.xini");
        assertThat(this.complete("w/conf/db.xini", "#include '../<|>'", folders, List.of()).items()).isEmpty();
        assertThat(this.complete("w/a.xini", "#include '<|>'", folders, List.of()).items()).isEmpty();
    }

    @Test
    @DisplayName("links are followed inside the workspace and never out of it")
    void links() throws IOException {
        this.link("w/in", "w/conf");
        this.link("w/in.xini", "w/conf/db.xini");
        this.link("w/self", "w");
        this.link("w/leak", "out");
        this.link("w/leak.xini", "out/secret.xini");
        this.link("w/loop", "w/loop");
        this.link("w/dangling.xini", "w/nothing.xini");

        assertThat(this.labels("#include '<|>'")).containsExactly("Assets/", "conf/", "in/", "self/", "z.ini/",
                "b.xini", "B2.INI", "in.xini");
        assertThat(this.labels("#include 'in/<|>'")).containsExactly("more/", "db.xini");
        assertThat(this.labels("#include 'self/<|>'")).doesNotContain("a.xini").contains("b.xini");
        for (final String directory : List.of("leak/", "leak/../leak/", "loop/", "in/../leak/", "leak/nope/")) {
            this.accesses.clear();
            assertThat(this.labels("#include '" + directory + "<|>'")).as(directory).isEmpty();
            assertThat(this.accesses).as(directory).noneMatch(access -> access.startsWith("children"));
        }
        assertThat(this.complete("w/a.xini", "#include '<|>'", List.of("w"), List.of("w/leak.xini")).items())
                .extracting(CompletionItem::label).doesNotContain("leak.xini");
        assertThat(this.complete("w/a.xini", "#include 'leak/<|>'", List.of("w"), List.of("w/leak/s.xini")).items())
                .isEmpty();
    }

    @Test
    @DisplayName("a workspace that is opened through a link is a workspace like any other")
    void linkedWorkspace() throws IOException {
        this.link("v", "w");
        assertThat(this.complete("v/a.xini", "#include 'conf/<|>'", List.of("v"), List.of()).items())
                .extracting(CompletionItem::label).containsExactly("more/", "db.xini");
        assertThat(this.complete("v/a.xini", "#include '<|>'", List.of("v"), List.of()).items())
                .extracting(CompletionItem::label).doesNotContain("a.xini").contains("b.xini");
    }

    @Test
    @DisplayName("a workspace folder and a document that spell one folder differently, one through a link")
    void linkedOneSide() throws IOException {
        this.link("v", "w");
        assertThat(this.complete("w/a.xini", "#include 'conf/<|>'", List.of("v"), List.of()).items())
                .extracting(CompletionItem::label).containsExactly("more/", "db.xini");
        assertThat(this.complete("v/a.xini", "#include 'conf/<|>'", List.of("w"), List.of()).items())
                .extracting(CompletionItem::label).containsExactly("more/", "db.xini");
    }

    @Test
    @DisplayName("what is typed narrows a folder before any name is left out")
    void manyOthers() {
        final Counting disk = new Counting().fill(25_000);
        disk.extra = 20;
        assertThat(this.ask("#include 'z<|>'", disk).items()).hasSize(20);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "conf/", "conf/more/", "z.ini/", "#include 'b.xini'\n"})
    @Timeout(15)
    @DisplayName("every offered file loads without an error")
    void offeredLoad(@NotNull final String start) {
        final String above = start.startsWith("#") ? start : "";
        final String line = above + "#include '" + (start.startsWith("#") ? "" : start) + "<|>'";
        final CompletionList list = this.complete(line);
        final String text = "#xini 1\n" + line;
        final int quote = list.range().start();
        for (final CompletionItem item : list.items()) {
            if (item.kind() != CompletionKind.FILE) {
                continue;
            }
            final String accepted = text.replace(CARET, "").substring(0, quote) + item.insertText() + "'";
            final MapFileLoader disk = new MapFileLoader();
            for (final String name : List.of("w/b.xini", "w/B2.INI", "w/conf/db.xini", "w/conf/more/deep.xini",
                    "w/z.ini/inner.xini", "w/Assets/i.xini")) {
                disk.put(this.uri(name), "#xini 1\n");
            }
            try (XiniAnalysis analysis = XiniAnalysis.open(this.uri("w/a.xini"), accepted,
                    XiniLanguageFeatures.create(), disk)) {
                assertThat(analysis.analysis().diagnostics(analysis.file(), Cancellation.NONE)).isEmpty();
            }
        }
        assertThat(list.items()).isNotEmpty();
    }

    @Test
    @DisplayName("comments and blank lines keep the header going, a key ends it")
    void headerEnds() {
        assertThat(this.labels("; a comment\n\n#include '<|>'")).contains("b.xini");
        try (XiniAnalysis analysis = this.open("w/a.xini", "#xini 1\nk = 1\n#include ''", List.of("w"), List.of())) {
            final CaretContext context = analysis.analysis().inFile(analysis.file(), Cancellation.NONE,
                    request -> CaretContext.at(request, "#xini 1\nk = 1\n#include '".length()));
            assertThat(context).isInstanceOf(CaretContext.None.class);
        }
    }

    @Test
    @DisplayName("a file that another line includes is not offered again")
    void includedOnce() {
        assertThat(this.labels("#include 'b.xini'\n#include '<|>'")).contains("B2.INI").doesNotContain("b.xini");
    }

    @Test
    @DisplayName("a drive that hangs ends the request in time and holds up no other request")
    void hangingDrive() throws InterruptedException {
        final CountDownLatch hang = new CountDownLatch(1);
        final Counting disk = new Counting().fill(3);
        disk.eachName = () -> {
            try {
                assertThat(hang.await(8, TimeUnit.SECONDS)).isTrue();
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        };
        try {
            final long start = System.nanoTime();
            final CompletionList list = this.ask("#include '<|>'", disk);
            assertThat(System.nanoTime() - start).isLessThan(TimeUnit.SECONDS.toNanos(5));
            assertThat(list.items()).isEmpty();
            assertThat(list.isIncomplete()).isTrue();
            assertThat(this.ask("#include '<|>'", new Counting().fill(3)).items()).hasSize(3);
        } finally {
            hang.countDown();
        }
    }

    @Test
    @DisplayName("open documents that are not saved yet are offered, with their new folders")
    void unsaved() {
        final List<String> open = List.of("w/new.xini", "w/b.xini", "w/fresh/x/y.xini", "w/draft.txt", "out/o.xini",
                "w/.h.xini");
        assertThat(this.complete("w/a.xini", "#include '<|>'", List.of("w"), open).items())
                .extracting(CompletionItem::label)
                .containsExactly("Assets/", "conf/", "fresh/", "z.ini/", "b.xini", "B2.INI", "new.xini");
        assertThat(this.complete("w/a.xini", "#include 'fresh/<|>'", List.of("w"), open).items())
                .extracting(CompletionItem::label).containsExactly("x/");
        assertThat(this.complete("w/a.xini", "#include 'fresh/x/<|>'", List.of("w"), open).items())
                .extracting(CompletionItem::label).containsExactly("y.xini");
        assertThat(this.complete("w/unsaved.xini", "#include 'conf/<|>'", List.of("w"), open).items())
                .extracting(CompletionItem::label).containsExactly("more/", "db.xini");
    }

    @Test
    @DisplayName("a document that is no file has no paths")
    void noFile() {
        try (XiniAnalysis analysis = XiniAnalysis.open("untitled:Untitled-1", "#xini 1\n#include ''\n")) {
            assertThat(this.ask(analysis, 18, new Counting(), Cancellation.NONE, () -> 0L).items()).isEmpty();
        }
        assertThat(this.accesses).isEmpty();
    }

    @Test
    @DisplayName("names that an include cannot write are left out")
    void unwritableNames() throws IOException {
        this.write("w/n/with space.xini", "w/n/it's.xini", "w/n/{x}.xini", "w/n/[y].xini",
                "w/n/\u00e4\ud83d\ude00.xini", "w/n/~t.xini");
        assertThat(this.labels("#include 'n/<|>'"))
                .containsExactly("with space.xini", "~t.xini", "\u00e4\ud83d\ude00.xini");
        assertThat(this.labels("#include \"n/<|>\""))
                .containsExactly("it's.xini", "with space.xini", "~t.xini", "\u00e4\ud83d\ude00.xini");
        assertThat(this.labels("w/n/~t.xini", "#include '<|>'")).doesNotContain("~t.xini");
        assertThat(this.labels("w/n/a.xini", "#include '<|>'")).as("a tilde at the start").doesNotContain("~t.xini");
        assertThat(this.labels("w/n/a.xini", "#include './<|>'")).contains("~t.xini");
    }

    @Test
    @DisplayName("one folder is listed once, and nothing below it is looked at")
    void accesses() {
        this.labels("#include 'conf/<|>'");
        assertThat(this.accesses).filteredOn(access -> access.startsWith("children")).containsExactly("children conf");
        assertThat(this.accesses).filteredOn(access -> access.startsWith("attributes"))
                .containsExactlyInAnyOrder("attributes db.xini", "attributes more");
    }

    @Test
    @DisplayName("a folder at the bound is complete, one name more is cut and narrowed by what is typed")
    void bound() {
        final Counting disk = new Counting().fill(1_000);
        final CompletionList full = this.ask("#include '<|>'", disk);
        assertThat(full.items()).hasSize(1_000);
        assertThat(full.isIncomplete()).isFalse();

        disk.fill(1_001);
        this.accesses.clear();
        final CompletionList cut = this.ask("#include '<|>'", disk);
        assertThat(cut.items()).hasSize(1_000);
        assertThat(cut.items().getFirst().label()).isEqualTo("f00000.xini");
        assertThat(cut.isIncomplete()).isTrue();
        assertThat(this.accesses).filteredOn(access -> access.startsWith("attributes f")).hasSize(1_000);

        disk.fill(10_000);
        final CompletionList typed = this.ask("#include 'F0999<|>'", disk);
        assertThat(typed.items()).hasSize(10);
        assertThat(typed.items().getLast().label()).isEqualTo("f09999.xini");
        assertThat(typed.isIncomplete()).isTrue();

        disk.fill(30_000);
        assertThat(this.ask("#include '<|>'", disk).isIncomplete()).isTrue();
        assertThat(disk.read).isEqualTo(20_001);
    }

    @Test
    @DisplayName("a slow drive ends the search in time with what was found")
    void slowDrive() {
        final Counting disk = new Counting().fill(1_000);
        final long[] now = {0L};
        disk.eachLook = () -> now[0] += TimeUnit.MILLISECONDS.toNanos(5);
        final CompletionList list = this.ask("#include '<|>'", disk, () -> now[0]);
        assertThat(list.items()).hasSize(101);
        assertThat(list.isIncomplete()).isTrue();

        now[0] = 0L;
        disk.eachName = () -> now[0] += TimeUnit.MILLISECONDS.toNanos(5);
        disk.eachLook = () -> { };
        final CompletionList names = this.ask("#include '<|>'", disk, () -> now[0]);
        assertThat(names.items()).hasSize(100);
        assertThat(names.isIncomplete()).isTrue();
    }

    @Test
    @DisplayName("a cancelled request ends while names are read and while entries are looked up")
    void cancelled() {
        final Counting disk = new Counting().fill(1_000);
        for (final boolean reading : new boolean[] {true, false}) {
            final CancellationSource source = CancellationSource.create();
            final int[] calls = {0};
            final Runnable third = () -> {
                if (++calls[0] == 3) {
                    source.cancel();
                }
            };
            disk.eachName = reading ? third : () -> { };
            disk.eachLook = reading ? () -> { } : third;
            try (XiniAnalysis analysis = this.open("w/a.xini", "#xini 1\n#include ''\n", List.of("w"), List.of())) {
                assertThatThrownBy(() -> this.ask(analysis, 18, disk, source.token(), () -> 0L))
                        .satisfiesAnyOf(
                                failure -> assertThat(failure).isInstanceOf(CancelledException.class),
                                failure -> assertThat(failure).hasCauseInstanceOf(CancelledException.class));
            }
            assertThat(calls[0]).as("reading " + reading).isEqualTo(3);
        }
    }

    @Test
    @DisplayName("a folder that fails or vanishes while it is read gives an empty list")
    void failures() {
        final Counting disk = new Counting().fill(10);
        disk.eachName = () -> {
            throw new DirectoryIteratorException(new IOException("gone"));
        };
        assertThat(this.ask("#include '<|>'", disk).items()).isEmpty();
        disk.eachName = () -> {
            throw new SecurityException("denied");
        };
        assertThat(this.ask("#include '<|>'", disk).items()).isEmpty();
        disk.eachName = () -> { };
        disk.vanished = "f00003.xini";
        assertThat(this.ask("#include '<|>'", disk).items()).hasSize(9);
    }

    /**
     * Creates empty files with their folders.
     *
     * @param names paths below the temporary folder
     */
    private void write(@NotNull final String... names) throws IOException {
        for (final String name : names) {
            final Path file = this.temp.resolve(name);
            Files.createDirectories(file.getParent());
            Files.writeString(file, "#xini 1\n");
        }
    }

    /**
     * Creates a link, or skips the test where the system does not allow it.
     *
     * @param name path of the link below the temporary folder
     * @param target path of its target below the temporary folder
     */
    private void link(@NotNull final String name, @NotNull final String target) throws IOException {
        boolean created;
        try {
            Files.createSymbolicLink(this.temp.resolve(name), this.temp.resolve(target));
            created = true;
        } catch (final UnsupportedOperationException | IOException denied) {
            created = false;
        }
        assumeTrue(created, "the system allows no links");
    }

    /**
     * Returns the address of a path below the temporary folder.
     *
     * @param name the path
     * @return its canonical address
     */
    @NotNull
    private String uri(@NotNull final String name) {
        return ResourceId.file(this.temp.resolve(name)).canonical();
    }

    /**
     * Completes in {@code w/a.xini} with the workspace {@code w}.
     *
     * @param line the text below the version marker, with the caret
     * @return the labels
     */
    @NotNull
    private List<String> labels(@NotNull final String line) {
        return this.labels("w/a.xini", line);
    }

    /**
     * Completes in a file of the workspace {@code w}.
     *
     * @param file the document
     * @param line the text below the version marker, with the caret
     * @return the labels
     */
    @NotNull
    private List<String> labels(@NotNull final String file, @NotNull final String line) {
        return this.complete(file, line, List.of("w"), List.of()).items().stream().map(CompletionItem::label).toList();
    }

    /**
     * Completes in {@code w/a.xini} with the workspace {@code w}.
     *
     * @param line the text below the version marker, with the caret
     * @return the answer
     */
    @NotNull
    private CompletionList complete(@NotNull final String line) {
        return this.complete("w/a.xini", line, List.of("w"), List.of());
    }

    /**
     * Completes on the real disk.
     *
     * @param file the document
     * @param line the text below the version marker, with the caret
     * @param folders the workspace folders
     * @param open further open documents
     * @return the answer
     */
    @NotNull
    private CompletionList complete(@NotNull final String file, @NotNull final String line,
                                    @NotNull final List<String> folders, @NotNull final List<String> open) {
        final String text = "#xini 1\n" + line;
        try (XiniAnalysis analysis = this.open(file, text.replace(CARET, ""), folders, open)) {
            return this.ask(analysis, text.indexOf(CARET), new Counting(), Cancellation.NONE, () -> 0L);
        }
    }

    /**
     * Completes in {@code w/a.xini} on another disk with a clock that stands still.
     *
     * @param line the text below the version marker, with the caret
     * @param disk the disk
     * @return the answer
     */
    @NotNull
    private CompletionList ask(@NotNull final String line, @NotNull final Counting disk) {
        return this.ask(line, disk, () -> 0L);
    }

    /**
     * Completes in {@code w/a.xini} on another disk.
     *
     * @param line the text below the version marker, with the caret
     * @param disk the disk
     * @param clock the time in nanoseconds
     * @return the answer
     */
    @NotNull
    private CompletionList ask(@NotNull final String line, @NotNull final Counting disk,
                               @NotNull final LongSupplier clock) {
        final String text = "#xini 1\n" + line;
        try (XiniAnalysis analysis = this.open("w/a.xini", text.replace(CARET, ""), List.of("w"), List.of())) {
            return this.ask(analysis, text.indexOf(CARET), disk, Cancellation.NONE, clock);
        }
    }

    /**
     * Opens documents in a workspace.
     *
     * @param file the document to complete in
     * @param text its text
     * @param folders the workspace folders
     * @param open further open documents
     * @return the host
     */
    @NotNull
    private XiniAnalysis open(@NotNull final String file, @NotNull final String text,
                              @NotNull final List<String> folders, @NotNull final List<String> open) {
        final XiniAnalysis analysis = XiniAnalysis.open(this.uri(file), text);
        analysis.folders(folders.stream().map(this::uri).toList());
        open.forEach(name -> analysis.overlay(this.uri(name), "#xini 1\n"));
        return analysis;
    }

    /**
     * Asks the source as the provider does.
     *
     * @param analysis the host
     * @param offset the caret, in the path of an include
     * @param disk the disk
     * @param cancellation token of the request
     * @param clock the time in nanoseconds
     * @return the answer
     */
    @NotNull
    private CompletionList ask(@NotNull final XiniAnalysis analysis, final int offset, @NotNull final Counting disk,
                               @NotNull final Cancellation cancellation, @NotNull final LongSupplier clock) {
        return analysis.analysis().inFile(analysis.file(), cancellation, context -> IncludePathItems.complete(context,
                offset, (CaretContext.IncludePath) CaretContext.at(context, offset), disk, clock));
    }

    /**
     * Records each access and passes it to the real disk, or lists made-up files instead of a folder.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private final class Counting implements IncludePathItems.Disk {

        /**
         * Runs for each name that is read.
         */
        @NotNull
        private Runnable eachName = () -> { };

        /**
         * Runs for each entry that is looked up.
         */
        @NotNull
        private Runnable eachLook = () -> { };

        /**
         * Number of made-up files, or a negative number for the real disk.
         */
        private int files = -1;

        /**
         * Names read from the last made-up folder.
         */
        private int read;

        /**
         * Number of made-up files, named from {@code z00.xini} on, that are read after the others.
         */
        private int extra;

        /**
         * Name of a made-up file that is gone when it is looked up.
         */
        @NotNull
        private String vanished = "";

        /**
         * Replaces every folder with made-up files.
         *
         * @param count their number
         * @return this disk
         */
        @NotNull
        private Counting fill(final int count) {
            this.files = count;
            return this;
        }

        @NotNull
        @Override
        public Path real(@NotNull final Path path) throws IOException {
            IncludePathItemsTest.this.accesses.add("real " + path.getFileName());
            return IncludePathItems.Disk.super.real(path);
        }

        @NotNull
        @Override
        public DirectoryStream<Path> children(@NotNull final Path folder) throws IOException {
            IncludePathItemsTest.this.accesses.add("children " + folder.getFileName());
            if (this.files < 0) {
                return IncludePathItems.Disk.super.children(folder);
            }
            this.read = 0;
            return new DirectoryStream<>() {

                @NotNull
                @Override
                public Iterator<Path> iterator() {
                    return new Iterator<>() {

                        @Override
                        public boolean hasNext() {
                            return Counting.this.read < Counting.this.files + Counting.this.extra;
                        }

                        @NotNull
                        @Override
                        public Path next() {
                            Counting.this.eachName.run();
                            final int number = Counting.this.files - ++Counting.this.read;
                            return folder.resolve(number < 0 ? String.format(Locale.ROOT, "z%02d.xini", -number - 1)
                                    : String.format(Locale.ROOT, "f%05d.xini", number));
                        }
                    };
                }

                @Override
                public void close() {
                }
            };
        }

        @NotNull
        @Override
        public BasicFileAttributes attributes(@NotNull final Path entry) throws IOException {
            IncludePathItemsTest.this.accesses.add("attributes " + entry.getFileName());
            if (this.files < 0) {
                return IncludePathItems.Disk.super.attributes(entry);
            }
            this.eachLook.run();
            if (entry.endsWith(this.vanished)) {
                throw new NoSuchFileException(this.vanished);
            }
            return IncludePathItems.Disk.super.attributes(
                    IncludePathItemsTest.this.temp.resolve("w").resolve("b.xini"));
        }
    }
}
