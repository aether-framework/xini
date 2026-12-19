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

package de.splatgames.aether.xini.lsp.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.structure.DocumentSymbol;
import de.splatgames.aether.nodes.ide.structure.SymbolKind;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Verifies the source-order, names-only XINI document outline.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniOutlineTest {

    /**
     * Verifies root elements remain top-level and section elements become ordered children.
     */
    @Test
    @DisplayName("root and section declarations form the expected hierarchy")
    void rootAndSectionDeclarationsFormTheExpectedHierarchy() {
        final String text = """
                #xini 1
                root = 0
                fn rootFn() = 1
                [app.main]
                key = value
                fn start() = 1
                check valid = true
                """;
        final List<DocumentSymbol> symbols = symbols("file:///hierarchy.xini", text);

        assertThat(symbols).extracting(DocumentSymbol::name)
                .containsExactly("root", "rootFn", "app.main");
        assertThat(symbols).extracting(DocumentSymbol::kind)
                .containsExactly(SymbolKind.PROPERTY, SymbolKind.FUNCTION, SymbolKind.NAMESPACE);
        assertThat(symbols.get(2).children()).extracting(DocumentSymbol::name)
                .containsExactly("key", "start", "valid");
        assertThat(symbols.get(2).children()).extracting(DocumentSymbol::kind)
                .containsExactly(SymbolKind.PROPERTY, SymbolKind.FUNCTION, SymbolKind.FUNCTION);
        assertThat(symbols.get(2).selectionRange())
                .isEqualTo(TextRange.of(text.indexOf("app.main"), text.indexOf("app.main") + "app.main".length()));
        assertDetailsNull(symbols);
    }

    /**
     * Verifies a unit declaration contains only its named unit members.
     */
    @Test
    @DisplayName("unit declarations outline enum members under their section")
    void unitDeclarationsOutlineEnumMembersUnderTheirSection() {
        final String text = "#xini 1\n[game]\npub unit Ticks: long { tick = 1, second = 20tick }\n";
        final List<DocumentSymbol> symbols = symbols("file:///units.xini", text);
        final DocumentSymbol section = symbols.getFirst();
        final DocumentSymbol unit = section.children().getFirst();

        assertThat(unit.name()).isEqualTo("Ticks");
        assertThat(unit.kind()).isEqualTo(SymbolKind.ENUM);
        assertThat(unit.children()).extracting(DocumentSymbol::name)
                .containsExactly("tick", "second");
        assertThat(unit.children()).extracting(DocumentSymbol::kind)
                .containsOnly(SymbolKind.ENUM_MEMBER);
        assertDetailsNull(symbols);
    }

    /**
     * Verifies labeled, unlabeled and cross-section region ranges are safe and names-only.
     */
    @Test
    @DisplayName("regions use labels and clamp paired ranges to the opening section")
    void regionsUseLabelsAndClampPairedRangesToTheOpeningSection() {
        final String text = """
                #xini 1
                [a]
                #region Network
                x = 1
                [b]
                y = 2
                #endregion
                #region
                """;
        final List<DocumentSymbol> symbols = symbols("file:///regions.xini", text);
        final DocumentSymbol sectionA = symbols.getFirst();
        final DocumentSymbol sectionB = symbols.get(1);
        final DocumentSymbol paired = sectionA.children().stream()
                .filter(symbol -> symbol.kind() == SymbolKind.PACKAGE)
                .findFirst()
                .orElseThrow();
        final DocumentSymbol open = sectionB.children().stream()
                .filter(symbol -> symbol.kind() == SymbolKind.PACKAGE)
                .findFirst()
                .orElseThrow();

        assertThat(paired.name()).isEqualTo("Network");
        assertThat(paired.range().end()).isEqualTo(sectionA.range().end());
        assertThat(open.name()).isEqualTo("#region");
        assertThat(open.range()).isEqualTo(open.selectionRange());
        assertDetailsNull(symbols);
    }

    /**
     * Verifies transparent conditionals keep branch sections flat and branch entries in their section.
     */
    @Test
    @DisplayName("sections inside conditional branches remain flat outline entries")
    void sectionsInsideConditionalBranchesRemainFlatOutlineEntries() {
        final String text = "#xini 1\n#if A\n[first]\na = 1\n#else\n[second]\nb = 2\n#endif\n";
        final List<DocumentSymbol> symbols = symbols("file:///branches.xini", text);

        assertThat(symbols).extracting(DocumentSymbol::name).containsExactly("first", "second");
        assertThat(symbols.getFirst().children()).extracting(DocumentSymbol::name).containsExactly("a");
        assertThat(symbols.get(1).children()).extracting(DocumentSymbol::name).containsExactly("b");
        assertDetailsNull(symbols);
    }

    /**
     * Verifies a recovered empty section has the fixed name and header selection range.
     */
    @Test
    @DisplayName("empty section paths use the fixed recovery name")
    void emptySectionPathsUseTheFixedRecoveryName() {
        final String text = "#xini 1\n[]\n";
        final DocumentSymbol section = symbols("file:///empty.xini", text).getFirst();
        final int start = text.indexOf("[]");

        assertThat(section.name()).isEqualTo("[]");
        assertThat(section.kind()).isEqualTo(SymbolKind.NAMESPACE);
        assertThat(section.selectionRange()).isEqualTo(TextRange.of(start, start + 2));
        assertThat(section.detail()).isNull();
    }

    /**
     * Verifies INI section and key tokens produce names even for a delimiter-free key and empty section header.
     */
    @Test
    @DisplayName("INI sections and keys retain their outline branches")
    void iniSectionsAndKeysRetainTheirOutlineBranches() {
        final String text = "[server]\nmy key = some value\nflag\n[]\n";
        try (XiniAnalysis fixture = XiniAnalysis.open("file:///outline.ini", text)) {
            final List<DocumentSymbol> symbols = fixture.analysis().symbols(fixture.file(), Cancellation.NONE);

            assertThat(symbols).extracting(DocumentSymbol::name).containsExactly("server", "[]");
            assertThat(symbols.getFirst().children()).extracting(DocumentSymbol::name)
                    .containsExactly("my key", "flag");
            assertThat(symbols.get(1).selectionRange())
                    .isEqualTo(TextRange.of(text.indexOf("[]"), text.indexOf("[]") + 2));
            assertThat(fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE))
                    .extracting(diagnostic -> diagnostic.diagnostic().code().id())
                    .contains("XINI0022", "XINI1218");
            assertDetailsNull(symbols);
        }
    }

    /**
     * Verifies input-shaped depth and breadth do not recurse on the Java stack.
     */
    @Test
    @DisplayName("deep values and fifty thousand entries stay iterative and bounded")
    void deepValuesAndFiftyThousandEntriesStayIterativeAndBounded() {
        assertTimeoutPreemptively(Duration.ofSeconds(60), () -> {
            final String nested = "#xini 1\nx = " + "[".repeat(10_000) + '1' + "]".repeat(10_000);
            try (XiniAnalysis fixture = XiniAnalysis.open("file:///deep.xini", nested)) {
                fixture.analysis().folding(fixture.file(), Cancellation.NONE);
                fixture.analysis().symbols(fixture.file(), Cancellation.NONE);
            }

            final StringBuilder wide = new StringBuilder(700_000).append("#xini 1\n[wide]\n");
            for (int index = 0; index < 50_000; index++) {
                wide.append('k').append(index).append(" = 1\n");
            }
            try (XiniAnalysis fixture = XiniAnalysis.open("file:///wide.xini", wide.toString())) {
                fixture.analysis().folding(fixture.file(), Cancellation.NONE);
                assertThat(fixture.analysis().symbols(fixture.file(), Cancellation.NONE).getFirst().children())
                        .hasSize(50_000);
            }
        });
    }

    /**
     * Verifies symbols inside a branch that is not taken are marked, and symbols of the taken branch are not.
     */
    @Test
    @DisplayName("symbols inside inactive branches are marked deprecated")
    void symbolsInsideInactiveBranchesAreMarked() {
        final String text = """
                #xini 1
                [shared]
                #if defined(FEATURE)
                off = 1
                #else
                on = 1
                #endif
                #if defined(FEATURE)
                [gone]
                a = 1
                #else
                [kept]
                b = 2
                #endif
                """;
        final List<DocumentSymbol> symbols = symbols("file:///inactive.xini", text);

        assertThat(symbols).extracting(DocumentSymbol::name).containsExactly("shared", "gone", "kept");
        assertThat(symbols).extracting(DocumentSymbol::deprecated).containsExactly(false, true, false);
        final DocumentSymbol shared = symbols.getFirst();
        assertThat(shared.children()).extracting(DocumentSymbol::name).containsExactly("off", "on");
        assertThat(shared.children()).extracting(DocumentSymbol::deprecated).containsExactly(true, false);
        assertThat(symbols.get(1).children()).extracting(DocumentSymbol::deprecated).containsExactly(true);
        assertThat(symbols.get(2).children()).extracting(DocumentSymbol::deprecated).containsExactly(false);
    }

    @Test
    @DisplayName("a library text lists types with their members, groups of types and free functions")
    void libraryTextListsItsDeclarations() {
        final String text = """
                #xini 1.1
                #module xini.prelude
                script {
                    pub enum Option<T> { Some(T), None }
                    impl<T> T? {
                        fn is_some(self) -> bool;
                    }
                    impl<T: integer> T {
                        const MAX: T;
                        fn abs(self) -> T;
                    }
                    pub fn max(a: int, b: int) -> int;
                }
                """;
        final List<DocumentSymbol> symbols = symbols("xini:prelude/x", text);

        assertThat(symbols).extracting(DocumentSymbol::name).containsExactly("Option", "integer", "max");
        assertThat(symbols).extracting(DocumentSymbol::kind)
                .containsExactly(SymbolKind.ENUM, SymbolKind.INTERFACE, SymbolKind.FUNCTION);
        assertThat(symbols.getFirst().children()).extracting(DocumentSymbol::name)
                .containsExactly("Some", "None", "is_some");
        assertThat(symbols.get(1).children()).extracting(DocumentSymbol::kind)
                .containsExactly(SymbolKind.CONSTANT, SymbolKind.METHOD);
        assertThat(symbols.getFirst().range().end()).isEqualTo(text.indexOf("impl<T: integer>") - 5);
    }

    /**
     * Computes normalized symbols for one default-options document.
     *
     * @param uri document URI
     * @param text complete source text
     * @return top-level outline
     */
    @NotNull
    private static List<DocumentSymbol> symbols(@NotNull final String uri, @NotNull final String text) {
        try (XiniAnalysis fixture = XiniAnalysis.open(uri, text)) {
            return fixture.analysis().symbols(fixture.file(), Cancellation.NONE);
        }
    }

    /**
     * Asserts every symbol in a hierarchy has no display detail.
     *
     * @param roots top-level symbols
     */
    private static void assertDetailsNull(@NotNull final List<DocumentSymbol> roots) {
        final ArrayDeque<DocumentSymbol> pending = new ArrayDeque<>(roots);
        final List<DocumentSymbol> flattened = new ArrayList<>();
        while (!pending.isEmpty()) {
            final DocumentSymbol symbol = pending.removeFirst();
            flattened.add(symbol);
            pending.addAll(symbol.children());
        }
        assertThat(flattened).allMatch(symbol -> symbol.detail() == null);
    }
}
