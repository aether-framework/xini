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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the change that writes {@code pub} in front of a declaration that another module may not name.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class PrivateActionsTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * The file of the module {@code shop}.
     */
    private static final String SHOP = "file:///w/shop.xini";

    /**
     * The module {@code shop}, whose items have no {@code pub}: {@code fn} at 74, {@code struct} at 102, {@code const}
     * at 131 and {@code unit} at 184.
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
     * A module with a host function, which is never {@code pub}, and a function and a struct of one name: host
     * function at 51, {@code fn} at 79, {@code struct} at 106 and {@code unit} at 132.
     */
    private static final String TWINS_TEXT = "#xini 1.1\n#module shop\n#scripts allow\nscript {\n"
            + "    extern fn now() -> int;\n"
            + "    fn Thing() -> int = 1;\n"
            + "    struct Thing { a: int }\n"
            + "}\n"
            + "unit Money: long { ct = 1 }\n";

    /**
     * Verifies the change for a call of a private function.
     */
    @Test
    @DisplayName("a call of a private function offers pub in front of its fn, in the other file")
    void function() {
        assertThat(fix("#xini 1\n#include 'shop.xini'\n#scripts allow\nx = ${ shop::hidden() }\n",
                "Make 'hidden' pub")).isEqualTo(TextRange.of(74, 74));
    }

    /**
     * Verifies the change for a {@code use} item of a private function.
     */
    @Test
    @DisplayName("a use item of a private function offers the same change")
    void useItem() {
        assertThat(fix("#xini 1\n#include 'shop.xini'\n#scripts allow\nscript { use shop::hidden; }\n",
                "Make 'hidden' pub")).isEqualTo(TextRange.of(74, 74));
    }

    /**
     * Verifies the change for a private struct and a private constant.
     */
    @Test
    @DisplayName("a private struct and a private constant offer pub in front of their words")
    void structAndConstant() {
        assertThat(fix("#xini 1\n#include 'shop.xini'\n#scripts allow\ns = ${ shop::Hidden { a: 1 }.a }\n",
                "Make 'Hidden' pub")).isEqualTo(TextRange.of(102, 102));
        assertThat(fix("#xini 1\n#include 'shop.xini'\n#scripts allow\nl = ${ shop::LIMIT }\n",
                "Make 'LIMIT' pub")).isEqualTo(TextRange.of(131, 131));
    }

    /**
     * Verifies the change for a private quantity type in the annotation of a key.
     */
    @Test
    @DisplayName("a private quantity type at a key offers pub in front of unit")
    void quantityType() {
        assertThat(fix("#xini 1\n#include 'shop.xini'\ny: shop::Money = 2\n", "Make 'Money' pub"))
                .isEqualTo(TextRange.of(184, 184));
    }

    /**
     * Verifies that a host function, which can never be {@code pub}, offers no change.
     */
    @Test
    @DisplayName("a host function of another module offers no pub")
    void hostFunction() {
        assertThat(titles("#xini 1\n#include 'shop.xini'\n#scripts allow\nscript { use shop::now; }\n"))
                .doesNotContain("Make 'now' pub");
        assertThat(titles("#xini 1\n#include 'shop.xini'\n#scripts allow\nn = ${ shop::now() }\n"))
                .doesNotContain("Make 'now' pub");
    }

    /**
     * Verifies that a name of a function and a struct opens the one that its place needs.
     */
    @Test
    @DisplayName("a type place opens the struct, a call the function of the same name")
    void twinNames() {
        assertThat(fix("#xini 1\n#include 'shop.xini'\n#scripts allow\nscript { fn f(t: shop::Thing) -> int = t.a; }\n",
                "Make 'Thing' pub", TWINS_TEXT)).isEqualTo(TextRange.of(106, 106));
        assertThat(fix("#xini 1\n#include 'shop.xini'\n#scripts allow\ns = ${ shop::Thing { a: 1 }.a }\n",
                "Make 'Thing' pub", TWINS_TEXT)).isEqualTo(TextRange.of(106, 106));
        assertThat(fix("#xini 1\n#include 'shop.xini'\n#scripts allow\nc = ${ shop::Thing() }\n",
                "Make 'Thing' pub", TWINS_TEXT)).isEqualTo(TextRange.of(79, 79));
    }

    /**
     * Verifies the change for a private quantity type in a script.
     */
    @Test
    @DisplayName("a private quantity type in a script offers pub in front of unit")
    void quantityTypeInScript() {
        assertThat(fix("#xini 1\n#include 'shop.xini'\n#scripts allow\nscript { fn f(m: shop::Money) -> int = 1; }\n",
                "Make 'Money' pub", TWINS_TEXT)).isEqualTo(TextRange.of(132, 132));
    }

    /**
     * Verifies that only files on the disk outside the library are changed.
     */
    @Test
    @DisplayName("a file of the library is never changed")
    void libraryIsNotChanged() {
        assertThat(PrivateActions.isEditable(VfsPath.of("xini:clock/time"))).isFalse();
        assertThat(PrivateActions.isEditable(VfsPath.of("jar:file:///w/lib.jar!/shop.xini"))).isFalse();
        assertThat(PrivateActions.isEditable(VfsPath.of(SHOP))).isTrue();
    }

    /**
     * Asks for the quick fixes of a file and returns the place of the one with a title.
     *
     * @param text the text of the open file
     * @param title the title of the change
     * @return the range that the change replaces in the file of {@code shop} with {@code pub }
     */
    @NotNull
    private static TextRange fix(@NotNull final String text, @NotNull final String title) {
        return fix(text, title, SHOP_TEXT);
    }

    /**
     * Asks for the quick fixes of a file beside a module and returns the place of the one with a title.
     *
     * @param text the text of the open file
     * @param title the title of the change
     * @param shop the text of the module {@code shop}
     * @return the range that the change replaces in the file of {@code shop} with {@code pub }
     */
    @NotNull
    private static TextRange fix(@NotNull final String text, @NotNull final String title, @NotNull final String shop) {
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(),
                new MapFileLoader().put(SHOP, shop))) {
            final List<CodeAction> actions = open.analysis().codeActions(CodeActionRequest.of(open.file(),
                    TextRange.of(0, text.length())).withOnly(Set.of(CodeActionKind.QUICK_FIX)), Cancellation.NONE);
            final List<CodeAction> named = actions.stream().filter(action -> action.title().equals(title)).toList();
            assertThat(named).as("%s among %s", title, actions.stream().map(CodeAction::title).toList()).hasSize(1);
            assertThat(named.getFirst().edit().files()).containsExactly(open.file(SHOP));
            final List<TextReplacement> edits = named.getFirst().edit().edits(open.file(SHOP));
            assertThat(edits).hasSize(1);
            assertThat(edits.getFirst().newText()).isEqualTo("pub ");
            return edits.getFirst().range();
        }
    }

    /**
     * Asks for the quick fixes of a file beside the module with a host function and returns their titles.
     *
     * @param text the text of the open file
     * @return the titles
     */
    @NotNull
    private static List<String> titles(@NotNull final String text) {
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(),
                new MapFileLoader().put(SHOP, TWINS_TEXT))) {
            return open.analysis().codeActions(CodeActionRequest.of(open.file(), TextRange.of(0, text.length()))
                    .withOnly(Set.of(CodeActionKind.QUICK_FIX)), Cancellation.NONE).stream()
                    .map(CodeAction::title).toList();
        }
    }
}
