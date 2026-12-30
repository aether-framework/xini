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
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that a private item of another module is shown as what it is: an error, but with its colour, its page and its
 * place, as Java shows a private method of another class.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class PrivateItemNavigationTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * The file of the module {@code shop}.
     */
    private static final String SHOP = "file:///w/shop.xini";

    /**
     * The module {@code shop}, whose items have no {@code pub}; {@code hidden} is named at {@code [77,83)},
     * {@code Hidden} at {@code [109,115)}, {@code LIMIT} at {@code [137,142)}, {@code Mode} at {@code [162,166)} and
     * {@code Money} at {@code [189,194)}.
     */
    private static final String SHOP_TEXT = "#xini 1.1\n#module shop\n#scripts allow\nscript {\n"
            + "    /// Hidden helper.\n"
            + "    fn hidden() -> int = 1;\n"
            + "    struct Hidden { a: int }\n"
            + "    const LIMIT: int = 3;\n"
            + "    enum Mode { Fast, Slow }\n"
            + "}\n"
            + "unit Money: long { ct = 1, eur = 100ct }\n";

    /**
     * The file that uses the private items of {@code shop}.
     */
    private static final String MAIN = "#xini 1\n#include 'shop.xini'\n#scripts allow\n"
            + "script { use shop::hidden; }\n"
            + "x = ${ shop::hidden() }\n"
            + "s = ${ shop::Hidden { a: 1 }.a }\n"
            + "l = ${ shop::LIMIT }\n"
            + "m = ${ shop::Mode::Fast }\n"
            + "y: shop::Money = 2\n";

    /**
     * Verifies that the private names keep the token of what they name and stay errors.
     */
    @Test
    @DisplayName("a private item of another module keeps its token and its error")
    void tokenAndError() {
        try (XiniAnalysis fixture = open()) {
            final List<HighlightToken> tokens = fixture.analysis().highlights(fixture.file(), null,
                    Cancellation.none());
            assertThat(on(tokens, "hidden;")).isEqualTo("function");
            assertThat(on(tokens, "hidden()")).isEqualTo("function");
            assertThat(on(tokens, "Hidden {")).isEqualTo("struct");
            assertThat(on(tokens, "LIMIT")).isEqualTo("variable");
            assertThat(on(tokens, "Mode::")).isEqualTo("enum");
            assertThat(on(tokens, "Money")).isEqualTo("type");
            final List<String> errors = new ArrayList<>();
            for (final FileDiagnostic diagnostic : fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE)) {
                errors.add(diagnostic.diagnostic().code() + " " + MAIN.substring(diagnostic.range().start(),
                        diagnostic.range().end()) + " " + diagnostic.diagnostic().message().toPlainString());
            }
            assertThat(errors).contains("XINI2204 hidden `hidden` is private to `shop`",
                    "XINI1132 shop::Money quantity type `Money` is private to `shop`");
        }
    }

    /**
     * Verifies that every private name goes to its declaration in the other file.
     */
    @Test
    @DisplayName("a private item of another module goes to its declaration")
    void definitionGoesToDeclaration() {
        try (XiniAnalysis fixture = open()) {
            assertThat(definition(fixture, "hidden;")).isEqualTo(TextRange.of(77, 83));
            assertThat(definition(fixture, "hidden()")).isEqualTo(TextRange.of(77, 83));
            assertThat(definition(fixture, "Hidden {")).isEqualTo(TextRange.of(109, 115));
            assertThat(definition(fixture, "LIMIT")).isEqualTo(TextRange.of(137, 142));
            assertThat(definition(fixture, "Mode::")).isEqualTo(TextRange.of(162, 166));
            assertThat(definition(fixture, "Money")).isEqualTo(TextRange.of(189, 194));
        }
    }

    /**
     * Verifies that a private name shows the page of its item, signature and documentation.
     */
    @Test
    @DisplayName("a private item of another module shows its page")
    void hoverShowsPage() {
        try (XiniAnalysis fixture = open()) {
            final Hover call = hover(fixture, "hidden()");
            assertThat(call).isNotNull();
            assertThat(call.contents().value()).contains("fn hidden() -> int", "Hidden helper.");
            final Hover imported = hover(fixture, "hidden;");
            assertThat(imported).isNotNull();
            assertThat(imported.contents().value()).isEqualTo(call.contents().value());
            final Hover struct = hover(fixture, "Hidden {");
            assertThat(struct).isNotNull();
            assertThat(struct.contents().value()).contains("struct Hidden");
            final Hover quantity = hover(fixture, "Money");
            assertThat(quantity).isNotNull();
            assertThat(quantity.contents().value()).contains("Money");
        }
    }

    /**
     * Verifies that a name of two private items takes the one its place needs, and that a host function, which can
     * never be {@code pub}, is not reached.
     */
    @Test
    @DisplayName("a struct literal goes to the struct of a twin name, and a host function leads nowhere")
    void twinNamesAndHostFunctions() {
        final String twins = "#xini 1.1\n#module shop\n#scripts allow\nscript {\n"
                + "    extern fn now() -> int;\n"
                + "    fn Thing() -> int = 1;\n"
                + "    struct Thing { a: int }\n"
                + "}\n";
        final String text = "#xini 1\n#include 'shop.xini'\n#scripts allow\n"
                + "s = ${ shop::Thing { a: 1 }.a }\nc = ${ shop::Thing() }\nn = ${ shop::now() }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(),
                new MapFileLoader().put(SHOP, twins))) {
            assertThat(fixture.analysis().definition(new FilePosition(fixture.file(), text.indexOf("Thing {")),
                    Cancellation.none())).extracting(NavigationTarget::focusRange)
                    .containsExactly(TextRange.of(113, 118));
            assertThat(fixture.analysis().definition(new FilePosition(fixture.file(), text.indexOf("Thing()")),
                    Cancellation.none())).extracting(NavigationTarget::focusRange)
                    .containsExactly(TextRange.of(82, 87));
            assertThat(fixture.analysis().definition(new FilePosition(fixture.file(), text.indexOf("now()")),
                    Cancellation.none())).isEmpty();
            // the colour of a call stays, as for any name that is called; nothing leads anywhere
            assertThat(fixture.analysis().hover(new FilePosition(fixture.file(), text.indexOf("now()")),
                    Cancellation.none())).isNull();
        }
    }

    /**
     * Verifies that completion after the module still offers only what the file may name.
     */
    @Test
    @DisplayName("completion after the module offers no private item")
    void completionOffersNoPrivateItem() {
        final String text = "#xini 1\n#include 'shop.xini'\n#scripts allow\nx = ${ shop:: }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(),
                new MapFileLoader().put(SHOP, SHOP_TEXT))) {
            assertThat(fixture.analysis().completion(new FilePosition(fixture.file(), text.indexOf("shop::") + 6),
                    CompletionTrigger.invoked(), Cancellation.none()).items())
                    .extracting(CompletionItem::label)
                    .noneMatch(label -> label.startsWith("hidden") || label.startsWith("Hidden")
                            || label.startsWith("LIMIT") || label.startsWith("Mode") || label.startsWith("Money"));
        }
    }

    /**
     * Opens the main file with the module beside it.
     *
     * @return the open fixture
     */
    @NotNull
    private static XiniAnalysis open() {
        return XiniAnalysis.open(ROOT, MAIN, XiniLanguageFeatures.create(), new MapFileLoader().put(SHOP, SHOP_TEXT));
    }

    /**
     * Returns the focus of the only definition of the first occurrence of a text.
     *
     * @param fixture the open fixture
     * @param word the text whose start is asked
     * @return the focus range in the file of {@code shop}
     */
    @NotNull
    private static TextRange definition(@NotNull final XiniAnalysis fixture, @NotNull final String word) {
        final List<NavigationTarget> targets = fixture.analysis().definition(
                new FilePosition(fixture.file(), MAIN.indexOf(word)), Cancellation.none());
        assertThat(targets).as(word).hasSize(1);
        assertThat(targets.getFirst().file()).as(word).isEqualTo(fixture.file(SHOP));
        return targets.getFirst().focusRange();
    }

    /**
     * Requests the hover of the first occurrence of a text.
     *
     * @param fixture the open fixture
     * @param word the text whose start is asked
     * @return the hover, or {@code null}
     */
    @Nullable
    private static Hover hover(@NotNull final XiniAnalysis fixture, @NotNull final String word) {
        return fixture.analysis().hover(new FilePosition(fixture.file(), MAIN.indexOf(word)), Cancellation.none());
    }

    /**
     * Names the kinds of the tokens that start at the first occurrence of a text.
     *
     * @param tokens the tokens
     * @param word the text
     * @return the kinds, joined by commas, empty when no token starts there
     */
    @NotNull
    private static String on(@NotNull final List<HighlightToken> tokens, @NotNull final String word) {
        final int start = MAIN.indexOf(word);
        final List<String> found = new ArrayList<>();
        for (final HighlightToken token : tokens) {
            if (token.start() == start) {
                found.add(token.kind().name());
            }
        }
        return String.join(",", found);
    }
}
