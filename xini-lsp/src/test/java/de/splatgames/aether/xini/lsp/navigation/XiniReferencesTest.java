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
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies find references of keys and sections across the loads of open documents.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class XiniReferencesTest {

    /**
     * Requesting document, included by {@link #INCLUDER}.
     */
    private static final String INCLUDED = "file:///w/b.xini";

    /**
     * Open document that includes {@link #INCLUDED}; its key {@code x} is at 26.
     */
    private static final String INCLUDER = "file:///w/a.xini";

    /**
     * Open document that declares the same key without including {@link #INCLUDED}.
     */
    private static final String UNRELATED = "file:///w/c.xini";

    @Test
    @DisplayName("a reason with the name of a file that holds a line break is one line")
    void oneLine() {
        assertThat(XiniReferences.oneLine("`a\nb\u2028c\u2029d\u0085e\tf.xini` cannot be read."))
                .isEqualTo("`a b c d e f.xini` cannot be read.");
    }

    @Test
    @DisplayName("declarations in an open document that includes the file are found, not in one that does not")
    void openIncludersAreSearched() {
        try (XiniAnalysis fixture = XiniAnalysis.open(
                INCLUDED, "#xini 1\nx = 1\n", XiniLanguageFeatures.create(), new MapFileLoader())) {
            fixture.overlay(INCLUDER, "#xini 1\n#include 'b.xini'\nx = 2\n");
            fixture.overlay(UNRELATED, "#xini 1\nx = 3\n");

            final List<FileRange> found = references(fixture, 8, true);
            assertThat(found).containsExactlyInAnyOrder(
                    new FileRange(fixture.file(INCLUDER), TextRange.of(26, 27)),
                    new FileRange(fixture.file(), TextRange.of(8, 9)));
            assertThat(references(fixture, 8, false)).isEmpty();
        }
    }

    @Test
    @DisplayName("script reads in an open document that includes the file are found, not in one that does not")
    void readsInOpenIncludersAreFound() {
        try (XiniAnalysis fixture = XiniAnalysis.open(
                INCLUDED, "#xini 1\nx = 1\n", XiniLanguageFeatures.create(), new MapFileLoader())) {
            fixture.overlay(INCLUDER, "#xini 1\n#include 'b.xini'\n#scripts allow\ny = ${ root.x }\n");
            fixture.overlay(UNRELATED, "#xini 1\n#scripts allow\nx = 3\nz = ${ root.x }\n");

            assertThat(references(fixture, 8, false)).containsExactly(
                    new FileRange(fixture.file(INCLUDER), TextRange.of(48, 54)));
            assertThat(references(fixture, 8, true)).containsExactlyInAnyOrder(
                    new FileRange(fixture.file(INCLUDER), TextRange.of(48, 54)),
                    new FileRange(fixture.file(), TextRange.of(8, 9)));
        }
    }

    @Test
    @DisplayName("two open documents that include a library see each other's references, whoever asks")
    void siblingRootsAreSearched() {
        final String lib = "#xini 1\n#module base\n#scripts allow\npub unit Ticks { t = 1, sec = 20t }\nx = 1\n"
                + "[s]\ny = 2\nscript { pub fn f() -> int = 1; }\n";
        final String first = "#xini 1\n#include 'lib.xini'\n#scripts allow\nscript { use base::f; }\n"
                + "k: base::Ticks = 40sec\nr = ${ root.x + root.s.y + f() }\n";
        final String second = "#xini 1\n#include 'lib.xini'\n#scripts allow\nscript { use base::f; }\n"
                + "m: base::Ticks = 5sec\nz = ${ root.x + root.s.y + f() }\n";
        final MapFileLoader disk = new MapFileLoader().put("file:///w/lib.xini", lib);
        try (XiniAnalysis fixture = XiniAnalysis.open(INCLUDER, first, XiniLanguageFeatures.create(), disk)) {
            fixture.overlay(UNRELATED, second);
            final FileId one = fixture.file();
            final FileId two = fixture.file(UNRELATED);
            final int[][] sites = {
                    {first.indexOf("Ticks ="), second.indexOf("Ticks =")},
                    {first.indexOf("sec"), second.indexOf("sec")},
                    {first.indexOf("root.x") + 5, second.indexOf("root.x") + 5},
                    {first.indexOf("root.s") + 5, second.indexOf("root.s") + 5},
                    {first.indexOf("f() }"), second.indexOf("f() }")}};
            final StringBuilder failures = new StringBuilder();
            for (final int[] site : sites) {
                final Set<FileRange> fromFirst = Set.copyOf(fixture.analysis().references(
                        new FilePosition(one, site[0]), true, Cancellation.none()));
                final Set<FileRange> fromSecond = Set.copyOf(fixture.analysis().references(
                        new FilePosition(two, site[1]), true, Cancellation.none()));
                final Set<FileId> files = fromFirst.stream().map(FileRange::file).collect(Collectors.toSet());
                if (!fromFirst.equals(fromSecond) || !files.containsAll(Set.of(one, two))) {
                    failures.append("site ").append(site[0]).append(": ").append(fromFirst).append(" vs ")
                            .append(fromSecond).append('\n');
                }
            }
            assertThat(failures.toString()).isEmpty();
        }
    }

    @Test
    @DisplayName("sections are found across the files of the load")
    void sectionsAreFound() {
        final MapFileLoader disk = new MapFileLoader().put(INCLUDED, "#xini 1\n[s]\ny = 1\n");
        try (XiniAnalysis fixture = XiniAnalysis.open(INCLUDER, "#xini 1\n#include 'b.xini'\n[s]\nx = 2\n",
                XiniLanguageFeatures.create(), disk)) {
            assertThat(references(fixture, 27, true)).containsExactlyInAnyOrder(
                    new FileRange(fixture.file(), TextRange.of(27, 28)),
                    new FileRange(fixture.file(INCLUDED), TextRange.of(9, 10)));
        }
    }

    @Test
    @DisplayName("every one of ten open documents that include the file is searched")
    void everyOpenIncluder() {
        try (XiniAnalysis fixture = XiniAnalysis.open(
                INCLUDED, "#xini 1\nx = 1\n", XiniLanguageFeatures.create(), new MapFileLoader())) {
            for (int index = 0; index < 10; index++) {
                fixture.overlay("file:///w/r" + index + ".xini", "#xini 1\n#include 'b.xini'\nx = 2\n");
            }
            final Set<FileId> files = references(fixture, 8, true).stream()
                    .map(FileRange::file)
                    .collect(Collectors.toSet());
            assertThat(files).hasSize(11).contains(fixture.file());
        }
    }

    @Test
    @DisplayName("empty and header-only documents have no references, at 0 and at the end")
    void noReferencesWithoutSite() {
        for (final String text : new String[] {"", "#xini 1\n", "[s]\nk=v\n"}) {
            try (XiniAnalysis fixture = XiniAnalysis.open("file:///w/e.xini", text)) {
                assertThat(references(fixture, 0, true)).as(text).isEmpty();
                assertThat(references(fixture, text.length(), true)).as(text).isEmpty();
            }
        }
    }

    @Test
    @DisplayName("a second identical request gives an equal result")
    void requestsAreDeterministic() {
        try (XiniAnalysis fixture = XiniAnalysis.open(
                INCLUDED, "#xini 1\nx = 1\n", XiniLanguageFeatures.create(), new MapFileLoader())) {
            fixture.overlay(INCLUDER, "#xini 1\n#include 'b.xini'\nx = 2\n");
            final List<FileRange> first = references(fixture, 8, true);
            assertThat(first).hasSize(2);
            assertThat(references(fixture, 8, true)).isEqualTo(first);
        }
    }

    @Test
    @DisplayName("a cancelled request throws a cancellation")
    void cancelledRequestThrows() {
        try (XiniAnalysis fixture = XiniAnalysis.open(INCLUDED, "#xini 1\nx = 1\n")) {
            final CancellationSource source = CancellationSource.create();
            source.cancel();
            assertThatThrownBy(() -> fixture.analysis().references(
                    new FilePosition(fixture.file(), 8), true, source.token()))
                    .isInstanceOf(CancelledException.class);
        }
    }

    @Test
    @DisplayName("a request cancelled while the other open roots are searched throws a cancellation")
    void cancelledInRootLoopThrows() {
        try (XiniAnalysis fixture = XiniAnalysis.open(
                INCLUDED, "#xini 1\nx = 1\n", XiniLanguageFeatures.create(), new MapFileLoader())) {
            for (int index = 0; index < 4; index++) {
                fixture.overlay("file:///w/r" + index + ".xini", "#xini 1\n#include 'b.xini'\nx = 2\n");
            }
            final AtomicInteger polls = new AtomicInteger();
            final FilePosition position = new FilePosition(fixture.file(), 8);
            fixture.analysis().references(position, true, Cancellation.none());
            fixture.analysis().references(position, true, () -> {
                polls.incrementAndGet();
                return false;
            });
            final int total = polls.get();
            assertThat(total).isGreaterThan(4);
            for (final int trip : new int[] {total / 2, total - 1}) {
                final AtomicInteger seen = new AtomicInteger();
                assertThatThrownBy(() -> fixture.analysis().references(position, true,
                        () -> seen.incrementAndGet() > trip)).as("trip after %d", trip)
                        .isInstanceOf(CancelledException.class);
            }
        }
    }

    @Test
    @DisplayName("a local key of an included file is another key than a key of the same name")
    void localKeysAreOtherKeys() {
        try (XiniAnalysis fixture = XiniAnalysis.open(
                INCLUDER, "#xini 1\n#include 'b.xini'\nx = 2\n", XiniLanguageFeatures.create(),
                new MapFileLoader().put(INCLUDED, "#xini 1\nlocal x = 1\n"))) {
            assertThat(references(fixture, 26, true)).containsExactly(
                    new FileRange(fixture.file(), TextRange.of(26, 27)));
        }
        try (XiniAnalysis fixture = XiniAnalysis.open(
                INCLUDED, "#xini 1\nlocal x = 1\n", XiniLanguageFeatures.create(), new MapFileLoader())) {
            fixture.overlay(INCLUDER, "#xini 1\n#include 'b.xini'\nx = 2\n");
            assertThat(references(fixture, 14, true)).containsExactly(
                    new FileRange(fixture.file(), TextRange.of(14, 15)));
        }
    }

    @Test
    @DisplayName("a symbol is read in conditions, values and scripts of its own file, in every branch")
    void readsOfASymbolAreFound() {
        try (XiniAnalysis fixture = XiniAnalysis.open(INCLUDED, "#xini 1\n#scripts allow\n#define S 3\n#undef S\n"
                + "#define S 4\n#ifdef S\na = ${S}\n#endif\n#ifdef P\nb = ${S}\n#endif\nc = ${ S + 1 }\nd = S\n",
                XiniLanguageFeatures.create(), new MapFileLoader())) {
            fixture.overlay(INCLUDER, "#xini 1\n#include 'b.xini'\n#define S 5\ne = ${S}\n");

            for (final int offset : new int[] {31, 42, 52, 63, 71, 96, 113}) {
                assertThat(references(fixture, offset, false)).as("asked at %d", offset).containsExactly(
                    new FileRange(fixture.file(), TextRange.of(42, 43)),
                    new FileRange(fixture.file(), TextRange.of(63, 64)),
                    new FileRange(fixture.file(), TextRange.of(71, 72)),
                    new FileRange(fixture.file(), TextRange.of(96, 97)),
                    new FileRange(fixture.file(), TextRange.of(113, 114)));
            }
            assertThat(references(fixture, 31, true)).containsExactly(
                    new FileRange(fixture.file(), TextRange.of(31, 32)),
                    new FileRange(fixture.file(), TextRange.of(42, 43)),
                    new FileRange(fixture.file(), TextRange.of(52, 53)),
                    new FileRange(fixture.file(), TextRange.of(63, 64)),
                    new FileRange(fixture.file(), TextRange.of(71, 72)),
                    new FileRange(fixture.file(), TextRange.of(96, 97)),
                    new FileRange(fixture.file(), TextRange.of(113, 114)));
        }
    }

    @Test
    @DisplayName("a value that may read the symbol is listed, and a name that no symbol can have is none")
    void readsThatAreNotSureAreFound() {
        try (XiniAnalysis fixture = XiniAnalysis.open(INCLUDED, "#xini 1\n#scripts allow\n#define S 1\n#undef S\n"
                + "script { const S: int = 5; }\n#ifdef P\nb = ${S}\n#endif\n#define T(x) x\n#ifdef T(x)\n#endif\n",
                XiniLanguageFeatures.create(), new MapFileLoader())) {
            assertThat(references(fixture, 31, false)).containsExactly(
                    new FileRange(fixture.file(), TextRange.of(42, 43)),
                    new FileRange(fixture.file(), TextRange.of(88, 89)));
            assertThat(references(fixture, 106, true)).isEmpty();
        }
    }

    @Test
    @DisplayName("a symbol that the application or XINI sets has its reads in the file")
    void readsOfASymbolOfTheApplicationAreFound() {
        try (XiniAnalysis fixture = XiniAnalysis.open(
                INCLUDED, "#xini 1\n#ifdef P\n#endif\n#if os.name == \"x\" || defined(P)\n#endif\n",
                XiniLanguageFeatures.create(), new MapFileLoader())) {
            assertThat(references(fixture, 15, true)).containsExactly(
                    new FileRange(fixture.file(), TextRange.of(15, 16)),
                    new FileRange(fixture.file(), TextRange.of(54, 55)));
            assertThat(references(fixture, 31, true)).containsExactly(
                    new FileRange(fixture.file(), TextRange.of(28, 35)));
        }
    }

    /**
     * Requests references in the fixture's open document.
     *
     * @param fixture open analysis fixture
     * @param offset UTF-16 caret offset
     * @param includeDeclaration whether declarations count
     * @return the host's sorted references
     */
    @NotNull
    private static List<FileRange> references(@NotNull final XiniAnalysis fixture,
                                              final int offset,
                                              final boolean includeDeclaration) {
        return fixture.analysis().references(
                new FilePosition(fixture.file(), offset), includeDeclaration, Cancellation.none());
    }
}
