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
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.model.library.LibraryPart;
import de.splatgames.aether.xini.model.library.LibraryTexts;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a module of the standard library that a file includes with {@code #include 'xini:<module>'} works in
 * the editor like an included file: no error, its text behind the path, and its names in hover, completion and go to
 * declaration. The mark {@code ^} in a text is the caret.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class LibraryIncludeTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * The head of a file that includes the units.
     */
    private static final String UNITS = "#xini 1.1\n#include 'xini:units'\n";

    /**
     * The head of a file that includes the checks.
     */
    private static final String CHECKS = "#xini 1.1\n#scripts allow\n#include 'xini:checks'\n[server]\nport = 8080\n";

    @ParameterizedTest
    @ValueSource(strings = {UNITS + "width: xini.units::Length = 3m\n",
            CHECKS + "check high = xini.checks::unprivileged(self.port)\n"})
    @DisplayName("a module of the standard library loads without a diagnostic at version 1.1")
    void noDiagnostic(@NotNull final String text) {
        try (XiniAnalysis fixture = open(text)) {
            assertThat(fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE)).isEmpty();
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
            "#xini 1.1\\n#include 'xini:un^its'\\n ~ xini:units/module",
            "#xini 1.1\\n#scripts allow\\n#include? \"^xini:checks\"\\n ~ xini:checks/module"})
    @DisplayName("the path of the include leads to the start of the module's text")
    void pathLeadsToTheModule(@NotNull final String lines, @NotNull final String part) {
        final String marked = lines.replace("\\n", "\n");
        try (XiniAnalysis fixture = open(marked.replace("^", ""))) {
            final List<NavigationTarget> targets = definition(fixture, marked.indexOf('^'));
            assertThat(targets).singleElement().satisfies(target -> {
                assertThat(fixture.analysis().path(target.file()).value()).isEqualTo(part);
                assertThat(target.focusRange()).isEqualTo(TextRange.of(0, 0));
            });
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', value = {
            "width: xini.units::^Length = 3m ~ xini:units/length ~ Length",
            "width: xini.units::Length = 3^m ~ xini:units/length ~ m",
            "uplink: xini.units::DataRate = 250^Mbps ~ xini:units/rate ~ Mbps"})
    @DisplayName("a type and a unit of the units lead to their declaration in the part that holds them")
    void unitsLeadToTheirDeclaration(@NotNull final String line, @NotNull final String part,
                                     @NotNull final String name) {
        final String marked = UNITS + line + "\n";
        try (XiniAnalysis fixture = open(marked.replace("^", ""))) {
            assertTarget(fixture, definition(fixture, marked.indexOf('^')), part, name);
        }
    }

    @Test
    @DisplayName("a function of the checks leads to its declaration")
    void checkLeadsToItsDeclaration() {
        final String marked = CHECKS + "check high = xini.checks::unprivi^leged(self.port)\n";
        try (XiniAnalysis fixture = open(marked.replace("^", ""))) {
            assertTarget(fixture, definition(fixture, marked.indexOf('^')), "xini:checks/rules", "unprivileged");
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', value = {
            "width: xini.units::Len^gth = 3m ~ A length, such as the width of a page",
            "width: xini.units::Length = 3^m ~ One metre, 1,000 millimetres.",
            "check high = xini.checks::unprivi^leged(self.port) ~ Tells whether a port can be opened"})
    @DisplayName("a hover over a name of an included module shows its documentation")
    void hoverShowsTheDocumentation(@NotNull final String line, @NotNull final String expected) {
        final String marked = (line.startsWith("check") ? CHECKS : UNITS) + line + "\n";
        try (XiniAnalysis fixture = open(marked.replace("^", ""))) {
            final Hover hover = fixture.analysis().hover(new FilePosition(fixture.file(), marked.indexOf('^')),
                    Cancellation.none());
            assertThat(hover).isNotNull();
            assertThat(Objects.requireNonNull(hover).contents().value()).contains(expected);
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', value = {
            "uplink: xini.units::Data^Rate = 250Mbps ~ xini:units/rate ~ unit DataRate",
            "uplink: xini.units::DataRate = 250^Mbps ~ xini:units/rate ~ Mbps = "})
    @DisplayName("the footer of a hover names the part of the module and the line in it")
    void hoverNamesTheLineOfThePart(@NotNull final String line, @NotNull final String part,
                                    @NotNull final String declaration) {
        final String text = Objects.requireNonNull(LibraryTexts.find(ResourceId.parse(part))).text();
        final long number = text.substring(0, text.indexOf(declaration)).chars().filter(c -> c == '\n').count() + 1;
        final String marked = UNITS + line + "\n";
        try (XiniAnalysis fixture = open(marked.replace("^", ""))) {
            final Hover hover = fixture.analysis().hover(new FilePosition(fixture.file(), marked.indexOf('^')),
                    Cancellation.none());
            assertThat(Objects.requireNonNull(hover).contents().value())
                    .contains(part.substring(part.indexOf('/') + 1) + ", line " + number);
        }
    }

    @Test
    @DisplayName("the path of an include does not offer a module that another line includes already")
    void pathSkipsIncludedModules() {
        assertThat(labels(UNITS + "#include 'xini:^'\n")).containsExactly("xini:checks");
        assertThat(labels("#xini 1.1\n#include 'xini:^'\n#include? 'xini:checks'\n"))
                .containsExactly("xini:units");
    }

    @Test
    @DisplayName("completion offers the types and units of the units and the functions of the checks")
    void completionOffersMembers() {
        assertThat(labels(UNITS + "width: xini.units::^ = 3m\n"))
                .containsExactly("ByteRate", "DataRate", "Length", "Mass", "Ratio");
        assertThat(labels(UNITS + "width: xini.units::Length = 3^\n"))
                .containsExactly("nm", "um", "mm", "cm", "m", "km", "inch", "ft", "yd", "mi");
        assertThat(labels(CHECKS + "check high = xini.checks::^\n"))
                .containsExactly("distinct_ports", "non_empty", "ordered", "unprivileged");
    }

    @Test
    @DisplayName("the path of an include offers the modules of the standard library from version 1.1 on")
    void pathOffersTheModules() {
        assertThat(labels("#xini 1.1\n#include 'xini:^'\n")).containsExactly("xini:checks", "xini:units");
        assertThat(labels("#xini 1.1\n#include 'xini:un^'\n")).containsExactly("xini:checks", "xini:units");
        assertThat(labels("#xini 1.1\n#include 'xi^'\n")).endsWith("xini:checks", "xini:units");
        assertThat(labels("#xini 1.1\n#include 'conf/xini:^'\n")).doesNotContain("xini:checks", "xini:units");
        assertThat(labels("#xini 1.1\n#include 'b^'\n")).doesNotContain("xini:checks", "xini:units");
        assertThat(labels("#xini 1.0\n#include 'xini:^'\n")).isEmpty();
        assertThat(labels("#xini 1\n#include 'xi^'\n")).doesNotContain("xini:checks", "xini:units");
    }

    @Test
    @DisplayName("at version 1.0 the include of a module tells which version the standard library needs")
    void versionHelp() {
        try (XiniAnalysis fixture = open("#xini 1.0\n#include 'xini:units'\n")) {
            final List<FileDiagnostic> shown = fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE);
            assertThat(shown).singleElement().satisfies(item -> {
                assertThat(Objects.requireNonNull(item.diagnostic().code()).id()).isEqualTo("XINI1417");
                assertThat(item.range()).isEqualTo(TextRange.of(19, 31));
                assertThat(item.diagnostic().notes()).extracting(Note::message)
                        .extracting(message -> message.toPlainString())
                        .contains("the standard library needs `#xini 1.1`");
            });
        }
    }

    /**
     * Opens a document of the workspace {@code w} beside the library.
     *
     * @param text the document's text
     * @return the fixture
     */
    @NotNull
    private static XiniAnalysis open(@NotNull final String text) {
        return XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), LibraryDocuments.over(new MapFileLoader()));
    }

    /**
     * Requests the definition in the fixture's open document.
     *
     * @param fixture the open fixture
     * @param offset caret offset
     * @return the targets
     */
    @NotNull
    private static List<NavigationTarget> definition(@NotNull final XiniAnalysis fixture, final int offset) {
        return fixture.analysis().definition(new FilePosition(fixture.file(), offset), Cancellation.none());
    }

    /**
     * Completes at the caret of a marked text.
     *
     * @param marked the text with the caret
     * @return the labels in their order
     */
    @NotNull
    private static List<String> labels(@NotNull final String marked) {
        try (XiniAnalysis fixture = open(marked.replace("^", ""))) {
            return fixture.analysis().completion(new FilePosition(fixture.file(), marked.indexOf('^')),
                    CompletionTrigger.invoked(), Cancellation.none()).items().stream().map(CompletionItem::label)
                    .toList();
        }
    }

    /**
     * Asserts that the only target is a name in a part of the library.
     *
     * @param fixture the open fixture
     * @param targets the targets
     * @param part address of the part
     * @param name the name the focus covers
     */
    private static void assertTarget(@NotNull final XiniAnalysis fixture, @NotNull final List<NavigationTarget> targets,
                                     @NotNull final String part, @NotNull final String name) {
        final LibraryPart library = Objects.requireNonNull(LibraryTexts.find(ResourceId.parse(part)));
        assertThat(targets).singleElement().satisfies(target -> {
            assertThat(fixture.analysis().path(target.file()).value()).isEqualTo(part);
            final TextRange focus = target.focusRange();
            assertThat(library.text().substring(focus.start(), focus.end())).isEqualTo(name);
        });
    }
}
