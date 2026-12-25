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

package de.splatgames.aether.xini.script.name;

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that the files of one module share one namespace for their scripts.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class ModulePartsScopesTest {
    /**
     * The door of the module {@code shop} in its folder.
     */
    private static final ResourceId DOOR = ResourceId.parse("mem:/shop/module.xini");

    /**
     * The first part of the module {@code shop}.
     */
    private static final ResourceId PRICES = ResourceId.parse("mem:/shop/prices.xini");

    /**
     * The second part of the module {@code shop}.
     */
    private static final ResourceId STOCK = ResourceId.parse("mem:/shop/stock.xini");

    /**
     * The file that uses the module.
     */
    private static final ResourceId APP = ResourceId.parse("mem:/app.xini");

    @Test
    @DisplayName("the items of every part are visible in every part without a qualifier, private ones too")
    void partsSeeEachOther() {
        final ScriptLoads.Load load = shop("""
                #xini 1.1
                #module shop
                #scripts allow
                #include 'prices.xini'
                #include 'stock.xini'
                script { const LIMIT: int = 9; }
                """, """
                #xini 1.1
                #module shop
                #scripts allow
                script { struct Price { cents: int } }
                """, """
                #xini 1.1
                #module shop
                #scripts allow
                script { pub fn count() -> int { 3 } }
                """, "#xini 1.1\n#scripts allow\n#include 'shop/module.xini'\n");
        final ScriptScopes scopes = load.evaluator().get(XiniScriptQueries.SCOPES, load.key());

        assertAll(
                () -> assertThat(item(scopes.resolve(PRICES, "LIMIT", XiniNamespace.VALUE))).isEqualTo(DOOR),
                () -> assertThat(item(scopes.resolve(PRICES, "count", XiniNamespace.VALUE))).isEqualTo(STOCK),
                () -> assertThat(item(scopes.resolve(STOCK, "Price", XiniNamespace.TYPE))).isEqualTo(PRICES),
                () -> assertThat(item(scopes.resolve(DOOR, "Price", XiniNamespace.TYPE))).isEqualTo(PRICES),
                () -> assertThat(item(scopes.resolve(DOOR, "LIMIT", XiniNamespace.VALUE))).isEqualTo(DOOR),
                () -> assertThat(scopes.resolve(APP, "count", XiniNamespace.VALUE).resolution())
                        .isInstanceOf(Resolution.NotFound.class),
                () -> assertThat(codes(load)).isEmpty());
    }

    @Test
    @DisplayName("another module names the public items of every part through the module, and no private one")
    void otherModulesSeePublicItemsOfEveryPart() {
        final ScriptLoads.Load load = shop("""
                #xini 1.1
                #module shop
                #scripts allow
                #include 'prices.xini'
                #include 'stock.xini'
                script { pub const LIMIT: int = 9; }
                """, """
                #xini 1.1
                #module shop
                #scripts allow
                script { struct Price { cents: int } }
                """, """
                #xini 1.1
                #module shop
                #scripts allow
                script { pub fn count() -> int { 3 } }
                """, """
                #xini 1.1
                #scripts allow
                #include 'shop/module.xini'
                script {
                  use shop::count;
                  use shop::Price;
                }
                """);
        final ScriptScopes scopes = load.evaluator().get(XiniScriptQueries.SCOPES, load.key());
        final ModuleName shop = ModuleName.of("shop");

        assertAll(
                () -> assertThat(scopes.module(APP, shop)).isEqualTo(DOOR),
                () -> assertThat(scopes.module(STOCK, shop)).isEqualTo(DOOR),
                () -> assertThat(item(scopes.resolve(APP, "count", XiniNamespace.VALUE))).isEqualTo(STOCK),
                () -> assertThat(item(scopes.resolveQualified(APP, shop, "count", XiniNamespace.VALUE)))
                        .isEqualTo(STOCK),
                () -> assertThat(item(scopes.resolveQualified(APP, shop, "LIMIT", XiniNamespace.VALUE)))
                        .isEqualTo(DOOR),
                () -> assertThat(scopes.resolveQualified(APP, shop, "Price", XiniNamespace.TYPE).resolution())
                        .isInstanceOf(Resolution.Inaccessible.class),
                () -> assertThat(item(scopes.resolveQualified(STOCK, shop, "Price", XiniNamespace.TYPE)))
                        .isEqualTo(PRICES),
                () -> assertThat(scopes.exports(DOOR)).extracting(symbol -> symbol.name().text())
                        .containsExactly("LIMIT", "count"),
                () -> assertThat(codes(load)).containsExactly("XINI2204"));
    }

    @Test
    @DisplayName("a name that two parts declare is a duplicate that names both places")
    void duplicateAcrossParts() {
        final ScriptLoads.Load load = shop("""
                #xini 1.1
                #module shop
                #scripts allow
                #include 'prices.xini'
                #include 'stock.xini'
                """, """
                #xini 1.1
                #module shop
                #scripts allow
                script { fn total() -> int { 1 } }
                """, """
                #xini 1.1
                #module shop
                #scripts allow
                script { pub fn total() -> int { 2 } }
                """, "#xini 1.1\n#include 'shop/module.xini'\n");
        final ScriptScopes scopes = load.evaluator().get(XiniScriptQueries.SCOPES, load.key());
        final List<Diagnostic> diagnostics = load.evaluator().accumulated(XiniScriptQueries.SCOPES, load.key(),
                Accumulator.DIAGNOSTICS).stream().filter(diagnostic -> diagnostic.code().id().startsWith("XINI2"))
                .toList();
        final Span first = scopes.spanOf(new XiniSymbol.Item(Name.of("total"), ItemKind.FN, PRICES));
        final Span second = scopes.spanOf(new XiniSymbol.Item(Name.of("total"), ItemKind.FN, STOCK));

        assertThat(diagnostics).singleElement().satisfies(diagnostic -> assertAll(
                () -> assertThat(diagnostic.code().id()).isEqualTo("XINI2203"),
                () -> assertThat(diagnostic.anchorSpan()).isEqualTo(second),
                () -> assertThat(diagnostic.labels()).extracting(Label::span).containsExactly(second, first)));
    }

    @Test
    @DisplayName("an import of a part wins over an item of a sibling with the same name")
    void importWinsOverSibling() {
        final ScriptLoads.Load load = ScriptLoads.files(files("""
                #xini 1.1
                #module shop
                #scripts allow
                #include 'prices.xini'
                #include 'stock.xini'
                #include '../tools.xini'
                """, """
                #xini 1.1
                #module shop
                #scripts allow
                script { fn tax() -> int { 1 } }
                """, """
                #xini 1.1
                #module shop
                #scripts allow
                script {
                  use tools::tax;
                  use tools::rate;
                }
                """, "#xini 1.1\n#include 'shop/module.xini'\n", """
                #xini 1.1
                #module tools
                #scripts allow
                script {
                  pub fn tax() -> int { 2 }
                  pub fn rate() -> int { 3 }
                }
                """), "app.xini");
        final ScriptScopes scopes = load.evaluator().get(XiniScriptQueries.SCOPES, load.key());
        final ResourceId tools = ResourceId.parse("mem:/tools.xini");

        assertAll(
                () -> assertThat(item(scopes.resolve(STOCK, "tax", XiniNamespace.VALUE))).isEqualTo(tools),
                () -> assertThat(item(scopes.resolve(STOCK, "rate", XiniNamespace.VALUE))).isEqualTo(tools),
                () -> assertThat(item(scopes.resolve(DOOR, "tax", XiniNamespace.VALUE))).isEqualTo(PRICES),
                () -> assertThat(scopes.module(PRICES, ModuleName.of("tools"))).isEqualTo(tools),
                () -> assertThat(codes(load)).isEmpty());
    }

    @Test
    @DisplayName("a file that only has the name of the module and is not listed by the door shares nothing")
    void strangerSharesNothing() {
        final ScriptLoads.Load load = ScriptLoads.files(files("""
                #xini 1.1
                #module shop
                #scripts allow
                #include 'prices.xini'
                """, """
                #xini 1.1
                #module shop
                #scripts allow
                script { fn secret() -> int { 1 } }
                """, """
                #xini 1.1
                #module shop
                #scripts allow
                script { fn peek() -> int { 2 } }
                """, "#xini 1.1\n#include 'shop/module.xini'\n#include 'shop/stock.xini'\n", null), "app.xini");
        final ScriptScopes scopes = load.evaluator().get(XiniScriptQueries.SCOPES, load.key());

        assertAll(
                () -> assertThat(scopes.resolve(STOCK, "secret", XiniNamespace.VALUE).resolution())
                        .isInstanceOf(Resolution.NotFound.class),
                () -> assertThat(scopes.resolve(PRICES, "peek", XiniNamespace.VALUE).resolution())
                        .isInstanceOf(Resolution.NotFound.class),
                () -> assertThat(scopes.module(APP, ModuleName.of("shop"))).isNull());
    }

    @Test
    @DisplayName("a key read through the module finds the key in the door and in every part")
    void keyReadThroughTheModuleLooksInEveryFile() {
        final ScriptLoads.Load load = shop("""
                #xini 1.1
                #module shop
                #scripts allow
                #include 'prices.xini'
                #include 'stock.xini'
                first = 1
                """, """
                #xini 1.1
                #module shop
                price = 2
                """, """
                #xini 1.1
                #module shop
                #scripts allow
                stock = 3
                own: int = ${ shop::root.price + shop::root.first }
                """, """
                #xini 1.1
                #scripts allow
                #include 'shop/module.xini'
                total: int = ${ shop::root.price + shop::root.stock + shop::root.first }
                """);

        assertThat(codes(load)).isEmpty();
    }

    @Test
    @DisplayName("a public signature cannot write a private type of a sibling part")
    void publicSignatureCannotWriteASiblingsPrivateType() {
        final ScriptLoads.Load load = shop("""
                #xini 1.1
                #module shop
                #include 'prices.xini'
                #include 'stock.xini'
                """, """
                #xini 1.1
                #module shop
                #scripts allow
                script {
                  struct P { x: int }
                }
                """, """
                #xini 1.1
                #module shop
                #scripts allow
                script {
                  pub struct Q { p: P }
                  pub fn mk() -> P { P { x: 5 } }
                }
                """, """
                #xini 1.1
                #include 'shop/module.xini'
                """);

        assertThat(codes(load)).containsExactly("XINI2204", "XINI2204");
    }

    /**
     * Loads the module {@code shop} of three files and a file that includes it.
     *
     * @param door text of the door
     * @param prices text of the first part
     * @param stock text of the second part
     * @param app text of the root
     * @return the load
     */
    @NotNull
    private static ScriptLoads.Load shop(@NotNull final String door, @NotNull final String prices,
                                         @NotNull final String stock, @NotNull final String app) {
        return ScriptLoads.files(files(door, prices, stock, app, null), "app.xini");
    }

    /**
     * Collects the texts of a load.
     *
     * @param door text of the door
     * @param prices text of the first part
     * @param stock text of the second part
     * @param app text of the root
     * @param tools text of a module beside the folder, or {@code null}
     * @return the files by path
     */
    @NotNull
    private static Map<String, String> files(@NotNull final String door, @NotNull final String prices,
                                             @NotNull final String stock, @NotNull final String app,
                                             @Nullable final String tools) {
        final Map<String, String> files = new LinkedHashMap<>();
        files.put("app.xini", app);
        files.put("shop/module.xini", door);
        files.put("shop/prices.xini", prices);
        files.put("shop/stock.xini", stock);
        if (tools != null) {
            files.put("tools.xini", tools);
        }
        return files;
    }

    /**
     * Returns the file that declares the item a lookup found, following an import to its target.
     *
     * @param lookup the lookup
     * @return the declaring file, or {@code null} when nothing was found
     */
    @Nullable
    private static ResourceId item(@NotNull final ScriptScopes.Lookup lookup) {
        if (!(lookup.resolution() instanceof final Resolution.Found<XiniSymbol> found)) {
            return null;
        }
        final XiniSymbol symbol = found.symbol() instanceof final XiniSymbol.Import binding ? binding.target()
                : found.symbol();
        return symbol instanceof final XiniSymbol.Item item ? item.file() : null;
    }

    /**
     * Lists the codes of the diagnostics of the checks of the scripts.
     *
     * @param load the load
     * @return the code of every script diagnostic
     */
    @NotNull
    private static List<String> codes(@NotNull final ScriptLoads.Load load) {
        load.evaluator().get(XiniScriptQueries.SCRIPT_CHECK, load.key());
        return load.evaluator().accumulated(XiniScriptQueries.SCRIPT_CHECK, load.key(), Accumulator.DIAGNOSTICS)
                .stream()
                .filter(diagnostic -> diagnostic.code().id().startsWith("XINI2"))
                .map(diagnostic -> diagnostic.code().id())
                .toList();
    }
}
