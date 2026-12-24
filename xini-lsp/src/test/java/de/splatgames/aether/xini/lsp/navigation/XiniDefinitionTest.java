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
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies go to definition from keys, sections and include paths of the model.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class XiniDefinitionTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * Included document of the fixtures.
     */
    private static final String INCLUDED = "file:///w/b.xini";

    /**
     * Root that includes {@link #INCLUDED} and overrides its key; the path literal is {@code [17,25)}, the key
     * {@code x} at 26.
     */
    private static final String OVERRIDING = "#xini 1\n#include 'b.xini'\nx = 2\n";

    /**
     * Named file {@code base} with the public function {@code f} at {@code [52,53)}.
     */
    private static final String NAMED =
            "#xini 1\n#module base\n#scripts allow\nscript { pub fn f() -> int = 1; }\n";

    @Test
    @DisplayName("an override in the root goes to the occurrence it overrides in the included file")
    void overrideGoesToIncludedFile() {
        final MapFileLoader disk = new MapFileLoader().put(INCLUDED, "#xini 1\nx = 1\n");
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, OVERRIDING, XiniLanguageFeatures.create(), disk)) {
            final List<NavigationTarget> targets = definition(fixture, 26);
            assertThat(targets).hasSize(1);
            assertThat(targets.getFirst().file()).isEqualTo(fixture.file(INCLUDED));
            assertThat(targets.getFirst().focusRange()).isEqualTo(TextRange.of(8, 9));
        }
    }

    @Test
    @DisplayName("the lowest occurrence has no definition")
    void lowestOccurrenceHasNone() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, "#xini 1\nx = 1\nx = 2\n")) {
            assertThat(definition(fixture, 8)).isEmpty();
            final List<NavigationTarget> second = definition(fixture, 14);
            assertThat(second).hasSize(1);
            assertThat(second.getFirst().file()).isEqualTo(fixture.file());
            assertThat(second.getFirst().focusRange()).isEqualTo(TextRange.of(8, 9));
        }
    }

    @Test
    @DisplayName("a definition that the override rules refuse overrides nothing and is passed over")
    void refusedDefinitionHasNoRelation() {
        final MapFileLoader fixed = new MapFileLoader().put(INCLUDED, "#xini 1\nfinal x = 1\n");
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, OVERRIDING, XiniLanguageFeatures.create(), fixed)) {
            assertThat(definition(fixture, 26)).isEmpty();
        }
        // b.xini is refused, so the document overrides what stands below it
        final MapFileLoader disk = new MapFileLoader()
                .put("file:///w/low.xini", "#xini 1\nx = 1\n")
                .put(INCLUDED, "#xini 1\n#include 'low.xini'\nrequired x\n");
        final String text = "#xini 1\n#include 'b.xini'\nx = 3\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), disk)) {
            final List<NavigationTarget> targets = definition(fixture, text.indexOf("x = 3"));
            assertThat(targets).hasSize(1);
            assertThat(targets.getFirst().file()).isEqualTo(fixture.file("file:///w/low.xini"));
        }
    }

    @Test
    @DisplayName("an include path goes to the start of the included file, a missing one nowhere")
    void includePathGoesToFile() {
        final MapFileLoader disk = new MapFileLoader().put(INCLUDED, "#xini 1\nx = 1\n");
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, "#xini 1\n#include 'b.xini'\n#include 'm.xini'\n",
                XiniLanguageFeatures.create(), disk)) {
            final List<NavigationTarget> targets = definition(fixture, 20);
            assertThat(targets).hasSize(1);
            assertThat(targets.getFirst().file()).isEqualTo(fixture.file(INCLUDED));
            assertThat(targets.getFirst().focusRange()).isEqualTo(TextRange.of(0, 0));
            assertThat(definition(fixture, 38)).isEmpty();
        }
    }

    @Test
    @DisplayName("a section goes to its other declarations in the load")
    void sectionGoesToOtherDeclarations() {
        final MapFileLoader disk = new MapFileLoader().put(INCLUDED, "#xini 1\n[s]\ny = 1\n");
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, "#xini 1\n#include 'b.xini'\n[s]\nx = 2\n",
                XiniLanguageFeatures.create(), disk)) {
            final List<NavigationTarget> targets = definition(fixture, 27);
            assertThat(targets).hasSize(1);
            assertThat(targets.getFirst().file()).isEqualTo(fixture.file(INCLUDED));
            assertThat(targets.getFirst().focusRange()).isEqualTo(TextRange.of(9, 10));
        }
    }

    @Test
    @DisplayName("a key read in a script goes to the winner first, then to the other occurrences top-down")
    void scriptReadGoesToWinner() {
        final String text = "#xini 1\n#scripts allow\na = 1\nb = ${ root.a }\na = 2\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<NavigationTarget> targets = definition(fixture, 41);
            assertThat(targets).extracting(NavigationTarget::focusRange)
                    .containsExactly(TextRange.of(45, 46), TextRange.of(23, 24));
        }
    }

    @Test
    @DisplayName("a call goes to the name of its function; the declaration's own name goes nowhere")
    void callGoesToFunction() {
        final String text = "#xini 1\n#scripts allow\nscript { fn f() -> int = 1; }\nb = ${ f() }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<NavigationTarget> targets = definition(fixture, 60);
            assertThat(targets).hasSize(1);
            assertThat(targets.getFirst().file()).isEqualTo(fixture.file());
            assertThat(targets.getFirst().focusRange()).isEqualTo(TextRange.of(35, 36));
            assertThat(definition(fixture, 35)).isEmpty();
        }
    }

    @Test
    @DisplayName("a qualified call goes to the function of the named file")
    void qualifiedCallGoesToNamedFile() {
        final MapFileLoader disk = new MapFileLoader().put(INCLUDED, NAMED);
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT,
                "#xini 1\n#include 'b.xini'\n#scripts allow\nx = ${ base::f() }\n", XiniLanguageFeatures.create(),
                disk)) {
            final List<NavigationTarget> targets = definition(fixture, 54);
            assertThat(targets).hasSize(1);
            assertThat(targets.getFirst().file()).isEqualTo(fixture.file(INCLUDED));
            assertThat(targets.getFirst().focusRange()).isEqualTo(TextRange.of(52, 53));
        }
    }

    @Test
    @DisplayName("a use item and a call through it go to the function of the named file")
    void useGoesToNamedFile() {
        final MapFileLoader disk = new MapFileLoader().put(INCLUDED, NAMED);
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT,
                "#xini 1\n#include 'b.xini'\n#scripts allow\nscript { use base::f; }\nx = ${ f() }\n",
                XiniLanguageFeatures.create(), disk)) {
            for (final int offset : new int[] {60, 72}) {
                final List<NavigationTarget> targets = definition(fixture, offset);
                assertThat(targets).as("offset %d", offset).hasSize(1);
                assertThat(targets.getFirst().file()).isEqualTo(fixture.file(INCLUDED));
                assertThat(targets.getFirst().focusRange()).isEqualTo(TextRange.of(52, 53));
            }
        }
    }

    @Test
    @DisplayName("type names in script annotations and struct literals go to the struct, a call to its function")
    void typeNamesGoToStruct() {
        final String text = "#xini 1\n#scripts allow\nscript { struct P { x: int } fn g(p: P) -> P = p; }\n"
                + "y = ${ g(P { x: 1 }).x }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            for (final int offset : new int[] {60, 66, 84}) {
                assertThat(definition(fixture, offset)).as("offset %d", offset)
                        .extracting(NavigationTarget::focusRange).containsExactly(TextRange.of(39, 40));
            }
            assertThat(definition(fixture, 82)).extracting(NavigationTarget::focusRange)
                    .containsExactly(TextRange.of(55, 56));
        }
    }

    @Test
    @DisplayName("empty and header-only documents have no definition, at 0 and at the end")
    void noDefinitionWithoutSite() {
        for (final String text : new String[] {"", "#xini 1\n", "[s]\nk=v\n"}) {
            try (XiniAnalysis fixture = XiniAnalysis.open("file:///w/e.xini", text)) {
                assertThat(definition(fixture, 0)).as(text).isEmpty();
                assertThat(definition(fixture, text.length())).as(text).isEmpty();
            }
        }
    }

    @Test
    @DisplayName("a second identical request gives an equal result")
    void requestsAreDeterministic() {
        final MapFileLoader disk = new MapFileLoader().put(INCLUDED, "#xini 1\nx = 1\n");
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, OVERRIDING, XiniLanguageFeatures.create(), disk)) {
            final List<NavigationTarget> first = definition(fixture, 26);
            assertThat(first).isNotEmpty();
            assertThat(definition(fixture, 26)).isEqualTo(first);
        }
    }

    /**
     * Requests the definition targets in the fixture's open document.
     *
     * @param fixture open analysis fixture
     * @param offset UTF-16 caret offset
     * @return the host's targets
     */
    @NotNull
    private static List<NavigationTarget> definition(@NotNull final XiniAnalysis fixture, final int offset) {
        return fixture.analysis().definition(new FilePosition(fixture.file(), offset), Cancellation.none());
    }
}
