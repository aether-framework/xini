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

import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies item collection from loaded opaque documents.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptItemsQueryTest {
    @Test
    @DisplayName("collection applies symbol NFC duplicate and unnamed pub rules")
    void appliesItemNameRules() {
        final String text = """
                #xini 1
                #scripts allow
                #define PORT 8080
                script {
                  const PORT: int = 1;
                  struct PORT {}
                  struct os {}
                  struct Café {}
                  struct Café {}
                  pub const Open: int = 1;
                }
                """;
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", text);
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ScriptItems items = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file);
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.SCRIPT_ITEMS, file, Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(items.isAnalysed()).isTrue(),
                () -> assertThat(items.declarations()).hasSize(6),
                () -> assertThat(items.declarations()).extracting(ScriptItems.Declaration::isAccepted)
                        .containsExactly(false, true, true, true, false, true),
                () -> assertThat(items.find("os", XiniNamespace.TYPE)).isNotNull(),
                () -> assertThat(items.find("Café", XiniNamespace.TYPE)).isNotNull(),
                () -> assertThat(items.find("PORT", XiniNamespace.VALUE)).isNull(),
                () -> assertThat(items.find("PORT", XiniNamespace.TYPE)).isNotNull(),
                () -> assertThat(items.declarations().getLast().isPublic()).isFalse(),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI1726", "XINI1726", "XINI2203", "XINI2812"),
                () -> assertThat(diagnostics.getFirst().anchorSpan().start())
                        .isEqualTo(text.indexOf("PORT: int")),
                () -> assertThat(diagnostics.getFirst().labels().get(1).span().start())
                        .isEqualTo(text.indexOf("PORT 8080")),
                () -> assertThat(diagnostics.get(2).anchorSpan().start()).isEqualTo(text.indexOf("Café")),
                () -> assertThat(diagnostics.get(3).anchorSpan().start()).isEqualTo(text.indexOf("pub const")),
                () -> assertThat(diagnostics).allMatch(diagnostic ->
                        !diagnostic.message().toPlainString().contains("8080")));
    }

    @Test
    @DisplayName("INI unsupported-version and failed documents produce empty item results")
    void leavesIneligibleDocumentsEmpty() {
        final ScriptLoads.Load ini = ScriptLoads.load("app.ini", "key = value\n");
        final FileKey iniFile = new FileKey(ini.key(), ini.key().root());
        final ScriptLoads.Load future = ScriptLoads.load("future.xini",
                "#xini 2\n#scripts allow\nscript { struct Endpoint {} }\n");
        final FileKey futureFile = new FileKey(future.key(), future.key().root());
        final ScriptLoads.Load failed = ScriptLoads.load("app.xini", "#xini 1\n#include 'missing.xini'\n");
        final FileKey failedFile = new FileKey(failed.key(),
                de.splatgames.aether.nodes.source.ResourceId.parse("mem:/missing.xini"));

        assertAll(
                () -> assertThat(ini.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, iniFile).isAnalysed()).isFalse(),
                () -> assertThat(future.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, futureFile).isAnalysed())
                        .isFalse(),
                () -> assertThat(failed.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, failedFile).isAnalysed())
                        .isFalse());
    }

    @Test
    @DisplayName("text mode leaves items unanalysed and reports no item diagnostics")
    void leavesTextModeUnanalysed() {
        final ScriptLoads.Load load = ScriptLoads.load("app.xini",
                "#xini 1\n#scripts text\nscript { pub struct Endpoint {} }\n");
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ScriptItems items = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file);
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.SCRIPT_ITEMS, file, Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(items.isAnalysed()).isFalse(),
                () -> assertThat(items.size()).isZero(),
                () -> assertThat(diagnostics).isEmpty());
    }

    @Test
    @DisplayName("capability requests remain descriptors outside declarations and scopes")
    void collectsCapabilitiesWithoutDeclaringSymbols() {
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", """
                #xini 1
                #scripts allow
                script {
                  extern clock;
                  extern clock;
                  extern fn clock() -> int;
                }
                """);
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ScriptItems items = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file);
        final ScriptScopes scopes = load.evaluator().get(XiniScriptQueries.SCOPES, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.SCOPES, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(items.find("clock", XiniNamespace.EXTERN)).isNotNull()
                        .satisfies(declaration -> assertThat(declaration.isAccepted()).isTrue()),
                () -> assertThat(items.capabilities()).hasSize(2).allSatisfy(capability -> {
                    assertThat(capability.symbol().kind()).isEqualTo(ItemKind.EXTERN_CAPABILITY);
                    assertThat(capability.isAccepted()).isTrue();
                }),
                () -> assertThat(scopes.resolve(load.key().root(), "clock", XiniNamespace.EXTERN).resolution())
                        .isInstanceOf(Resolution.Found.class),
                () -> assertThat(diagnostics).isEmpty());
    }

    @Test
    @DisplayName("built-in type names cannot be shadowed by script items")
    void rejectsBuiltInTypeNames() {
        final ScriptLoads.Load load = ScriptLoads.load("app.xini",
                "#xini 1\n#scripts allow\nscript { struct int {} enum Result { A } }\n");
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ScriptItems items = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file);
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.SCRIPT_ITEMS, file, Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(items.declarations()).hasSize(2)
                        .allMatch(declaration -> !declaration.isAccepted()),
                () -> assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI2203"))
                        .extracting(diagnostic -> diagnostic.notes().stream()
                                .map(note -> note.message().toPlainString()).toList())
                        .containsExactly(List.of("`int` is a built-in type"), List.of("`Result` is a built-in type",
                                "raise the header to `#xini 1.1`, where a file may use this name")));
    }

    @Test
    @DisplayName("duplicate import aliases retain only the first use binding")
    void diagnosesDuplicateImportAliases() {
        final String text = """
                #xini 1
                #scripts allow
                script {
                  use app.base::Env as Local;
                  use app.other::Value as Local;
                }
                """;
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", text);
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ScriptItems items = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file);
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.SCRIPT_ITEMS, file, Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(items.uses()).singleElement()
                        .satisfies(use -> assertThat(use.localName().text()).isEqualTo("Local")),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI2203"));
    }

    @Test
    @DisplayName("each public declaration in an unnamed file receives one warning")
    void warnsForEveryPublicDeclarationWithoutModule() {
        final String text = """
                #xini 1
                #scripts allow
                script {
                  pub fn f() -> int = 1;
                  pub struct S {}
                  pub enum E { A }
                  pub const C: int = 1;
                  pub type T = int;
                }
                """;
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", text);
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ScriptItems items = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file);
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.SCRIPT_ITEMS, file, Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(items.declarations()).hasSize(5).allMatch(declaration -> !declaration.isPublic()),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI2812", "XINI2812", "XINI2812", "XINI2812", "XINI2812"));
    }

    @Test
    @DisplayName("pub unit and pub script item in an unnamed allow file report XINI2812 once each")
    void reportsPubWithoutModuleOncePerRaiser() {
        final String text = """
                #xini 1
                #scripts allow
                pub unit T { t = 1 }
                script {
                  pub fn f() -> int = 1;
                }
                """;
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", text);
        final FileKey file = new FileKey(load.key(), load.key().root());
        load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file);
        // the script items demand the quantity types, so their accumulation holds both raisers
        final var diagnostics = load.evaluator().accumulated(XiniScriptQueries.SCRIPT_ITEMS, file,
                Accumulator.DIAGNOSTICS);

        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI2812"))
                .extracting(diagnostic -> diagnostic.labels().getFirst().span().range().start())
                .containsExactlyInAnyOrder(text.indexOf("pub unit"), text.indexOf("pub fn"));
    }

    @Test
    @DisplayName("host-symbol collisions never retain or report the host value")
    void reportsHostSymbolCollisionWithoutItsValue() {
        final String marker = "host-value-must-stay-private";
        final XiniSymbols symbols = XiniSymbols.builder().define("REGION", marker).build();
        final ScriptLoads.Load load = ScriptLoads.files(Map.of("app.xini",
                "#xini 1\n#scripts allow\nscript { fn REGION() -> int = 1; }\n"), "app.xini", symbols);
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ScriptItems items = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file);
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.SCRIPT_ITEMS, file, Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(items.find("REGION", XiniNamespace.VALUE)).isNull(),
                () -> assertThat(diagnostics).singleElement().satisfies(diagnostic -> {
                    assertThat(diagnostic.code().id()).isEqualTo("XINI1726");
                    assertThat(diagnostic.message().toPlainString()).doesNotContain(marker);
                    assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                            .containsExactly("defined by the host");
                }));
    }

    @Test
    @DisplayName("recovered declarations without names are skipped without another diagnostic")
    void skipsRecoveredMissingNames() {
        final ScriptLoads.Load load = ScriptLoads.load("app.xini",
                "#xini 1\n#scripts allow\nscript { struct {} const : int = 1; }\n");
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ScriptItems items = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file);
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.SCRIPT_ITEMS, file, Accumulator.DIAGNOSTICS);

        assertThat(items.declarations()).isEmpty();
        assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                .containsExactly("XINI2100", "XINI2100");
    }

    @Test
    @DisplayName("duplicate diagnostics stop at the per-provider cap on a large block")
    void capsDiagnosticsForLargeDuplicateBlock() {
        final StringBuilder source = new StringBuilder("#xini 1\n#scripts allow\nscript {\n");
        for (int index = 0; index < 20_000; index++) {
            source.append("const X: int = 1;\n");
        }
        source.append("}\n");
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", source.toString());
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ScriptItems items = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file);
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.SCRIPT_ITEMS, file, Accumulator.DIAGNOSTICS);

        assertThat(items.declarations()).hasSize(20_000);
        assertThat(diagnostics).hasSize(4_096)
                .allMatch(diagnostic -> diagnostic.code().id().equals("XINI2203"));
    }

    @Test
    @DisplayName("a cancelled query aborts before collecting a large item block")
    void observesCancellationBeforeCollection() {
        final StringBuilder source = new StringBuilder("#xini 1\n#scripts allow\nscript {\n");
        for (int index = 0; index < 10_000; index++) {
            source.append("const N").append(index).append(": int = 1;\n");
        }
        source.append("}\n");
        final CancellationSource cancellation = CancellationSource.create();
        final ScriptLoads.Load load = ScriptLoads.files(Map.of("app.xini", source.toString()), "app.xini",
                XiniSymbols.platform(), cancellation.token());
        final FileKey file = new FileKey(load.key(), load.key().root());
        cancellation.cancel();

        assertThatThrownBy(() -> load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file))
                .isInstanceOf(CancelledException.class);
    }

    @Test
    @DisplayName("inactive branch declarations are not collected or diagnosed as duplicates")
    void skipsInactiveBranchItems() {
        final String text = """
                #xini 1
                #scripts allow
                #if true
                script { const X: int = 1; }
                #else
                script { const X: int = 2; }
                #endif
                """;
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", text);
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ScriptItems items = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file);
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.SCRIPT_ITEMS, file, Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(items.declarations()).hasSize(1),
                () -> assertThat(items.find("X", XiniNamespace.VALUE)).isNotNull(),
                () -> assertThat(diagnostics).noneMatch(diagnostic -> diagnostic.code().id().equals("XINI2203")));
    }
}
