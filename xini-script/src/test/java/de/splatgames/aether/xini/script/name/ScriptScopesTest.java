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
import de.splatgames.aether.nodes.analysis.scope.Scope;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies file, import, and qualified module resolution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptScopesTest {
    @Test
    @DisplayName("scopes preserve file import and module lookup tiers")
    void resolvesEveryLookupTier() {
        final ScriptLoads.Load load = ScriptLoads.files(Map.of(
                "app.xini", """
                        #xini 1
                        #module app.main
                        #scripts allow
                        #include 'base.xini'
                        script {
                          struct Own {}
                          use app.base::Env as ImportedEnv;
                        }
                        """,
                "base.xini", """
                        #xini 1
                        #module app.base
                        #scripts allow
                        script {
                          pub struct Env {}
                          struct Hidden {}
                        }
                        """), "app.xini");
        final ScriptScopes scopes = load.evaluator().get(XiniScriptQueries.SCOPES, load.key());
        final ResourceId app = load.key().root();
        final ResourceId base = ResourceId.parse("mem:/base.xini");
        final Scope<XiniSymbol> appScope = Objects.requireNonNull(scopes.fileScope(app), "app scope");
        final Scope<XiniSymbol> baseScope = Objects.requireNonNull(scopes.fileScope(base), "base scope");
        final Scope<XiniSymbol> appPrelude = Objects.requireNonNull(
                Objects.requireNonNull(appScope.parent(), "app import scope").parent(), "app prelude");
        final Scope<XiniSymbol> basePrelude = Objects.requireNonNull(
                Objects.requireNonNull(baseScope.parent(), "base import scope").parent(), "base prelude");
        final ScriptScopes.Lookup own = scopes.resolve(app, "Own", XiniNamespace.TYPE);
        final ScriptScopes.Lookup imported = scopes.resolve(app, "ImportedEnv", XiniNamespace.TYPE);
        final ScriptScopes.Lookup qualified = scopes.resolveQualified(app, ModuleName.of("app.base"), "Env",
                XiniNamespace.TYPE);
        final ScriptScopes.Lookup hidden = scopes.resolveQualified(app, ModuleName.of("app.base"), "Hidden",
                XiniNamespace.TYPE);
        final ScriptScopes.Lookup missing = scopes.resolveQualified(app, ModuleName.of("app.base"), "En",
                XiniNamespace.TYPE);

        assertAll(
                () -> assertThat(scopes.analysedFiles()).containsExactly(base, app),
                () -> assertThat(appPrelude).isSameAs(basePrelude),
                () -> assertThat(appPrelude.isFrozen()).isTrue(),
                () -> assertThat(own.edge()).isEqualTo(XiniEdge.FILE),
                () -> assertThat(own.resolution()).isInstanceOf(Resolution.Found.class),
                () -> assertThat(imported.edge()).isEqualTo(XiniEdge.IMPORT),
                () -> assertThat(((Resolution.Found<XiniSymbol>) imported.resolution()).symbol())
                        .isInstanceOf(XiniSymbol.Import.class),
                () -> assertThat(qualified.edge()).isEqualTo(XiniEdge.MODULE),
                () -> assertThat(scopes.spanOf(((Resolution.Found<XiniSymbol>) qualified.resolution()).symbol()))
                        .isNotNull(),
                () -> assertThat(hidden.resolution()).isInstanceOf(Resolution.Inaccessible.class),
                () -> assertThat(missing.edge()).isEqualTo(XiniEdge.MODULE),
                () -> assertThat(((Resolution.NotFound<XiniSymbol>) missing.resolution()).suggestions())
                        .extracting(symbol -> symbol.name().text()).containsExactly("Env"),
                () -> assertThat(scopes.module(app, ModuleName.of("app.base"))).isEqualTo(base),
                () -> assertThat(scopes.moduleAnalysed(app, ModuleName.of("app.base"))).isTrue(),
                () -> assertThat(scopes.module(base, ModuleName.of("app.main"))).isNull(),
                () -> assertThat(scopes.exports(base)).extracting(symbol -> symbol.name().text())
                        .containsExactly("Env"));
    }

    @Test
    @DisplayName("file items and symbols shadow same-namespace imports")
    void appliesFileBeforeImportResolutionOrder() {
        final ScriptLoads.Load load = ScriptLoads.files(Map.of(
                "app.xini", """
                        #xini 1
                        #module app.main
                        #scripts allow
                        #define VALUE_NAME 7
                        #include 'base.xini'
                        script {
                          struct Env {}
                          use app.base::Env;
                          use app.base::VALUE_NAME;
                        }
                        """,
                "base.xini", """
                        #xini 1
                        #module app.base
                        #scripts allow
                        script {
                          pub struct Env {}
                          pub const VALUE_NAME: int = 1;
                        }
                        """), "app.xini");
        final ScriptScopes scopes = load.evaluator().get(XiniScriptQueries.SCOPES, load.key());
        final ScriptScopes.Lookup item = scopes.resolve(load.key().root(), "Env", XiniNamespace.TYPE);
        final ScriptScopes.Lookup symbol = scopes.resolve(load.key().root(), "VALUE_NAME", XiniNamespace.VALUE);

        assertAll(
                () -> assertThat(item.edge()).isEqualTo(XiniEdge.FILE),
                () -> assertThat(((Resolution.Found<XiniSymbol>) item.resolution()).symbol())
                        .isInstanceOf(XiniSymbol.Item.class),
                () -> assertThat(symbol.edge()).isEqualTo(XiniEdge.FILE),
                () -> assertThat(((Resolution.Found<XiniSymbol>) symbol.resolution()).symbol())
                        .isInstanceOf(XiniSymbol.Constant.class));
    }

    @Test
    @DisplayName("one use binds public declarations in each namespace")
    void importsPublicDeclarationsAcrossNamespaces() {
        final ScriptLoads.Load load = ScriptLoads.files(Map.of(
                "app.xini", """
                        #xini 1
                        #module app.main
                        #scripts allow
                        #include 'base.xini'
                        script { use app.base::Config; }
                        """,
                "base.xini", """
                        #xini 1
                        #module app.base
                        #scripts allow
                        script {
                          struct Config {}
                          pub const Config: int = 1;
                        }
                        """), "app.xini");
        final ScriptScopes scopes = load.evaluator().get(XiniScriptQueries.SCOPES, load.key());
        final ResourceId app = load.key().root();
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.SCOPES, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(scopes.resolve(app, "Config", XiniNamespace.TYPE).resolution())
                        .isInstanceOf(Resolution.NotFound.class),
                () -> assertThat(scopes.resolve(app, "Config", XiniNamespace.VALUE).resolution())
                        .isInstanceOf(Resolution.Found.class),
                () -> assertThat(diagnostics).noneMatch(diagnostic -> diagnostic.code().id().equals("XINI2204")));
    }

    @Test
    @DisplayName("a function or constant cannot take the name of a built-in function or constructor")
    void rejectsNamesOfBuiltins() {
        final ScriptLoads.Load load = ScriptLoads.files(Map.of("app.xini", """
                #xini 1
                #scripts allow
                script {
                  fn min(a: int) -> int = a;
                  const None: int = 1;
                  struct max {}
                  fn abs(a: int) -> int = a;
                }
                """), "app.xini");
        final FileKey file = new FileKey(load.key(), load.key().root());
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.SCRIPT_ITEMS, file, Accumulator.DIAGNOSTICS);

        assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                .containsExactly("XINI2203", "XINI2203");
    }

    @Test
    @DisplayName("reserved host qualifiers cannot address a named file")
    void rejectsReservedModuleQualifiers() {
        final ScriptLoads.Load load = ScriptLoads.files(Map.of(
                "app.xini", """
                        #xini 1
                        #scripts allow
                        #include 'host.xini'
                        script { use host::Thing; }
                        """,
                "host.xini", """
                        #xini 1
                        #module host
                        #scripts allow
                        script { pub struct Thing {} }
                        """), "app.xini");
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ScriptScopes scopes = load.evaluator().get(XiniScriptQueries.SCOPES, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.SCRIPT_ITEMS, file, Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(scopes.module(load.key().root(), ModuleName.of("host"))).isNull(),
                () -> assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI2513"))
                        .singleElement());
    }

    @Test
    @DisplayName("duplicated and disabled modules remain distinguishable from analysed modules")
    void handlesDuplicateAndDisabledModules() {
        final ScriptLoads.Load duplicate = ScriptLoads.files(Map.of(
                "app.xini", """
                        #xini 1
                        #scripts allow
                        #include 'a.xini'
                        #include 'b.xini'
                        script { use app.base::A; }
                        """,
                "a.xini", "#xini 1\n#module app.base\n#scripts allow\nscript { pub struct A {} }\n",
                "b.xini", "#xini 1\n#module app.base\n#scripts allow\nscript { pub struct B {} }\n"), "app.xini");
        final ScriptScopes duplicateScopes = duplicate.evaluator().get(XiniScriptQueries.SCOPES, duplicate.key());
        final var duplicateDiagnostics = duplicate.evaluator().accumulated(
                XiniScriptQueries.SCOPES, duplicate.key(), Accumulator.DIAGNOSTICS);
        final ModuleName base = ModuleName.of("app.base");
        final ScriptLoads.Load disabled = ScriptLoads.files(Map.of(
                "app.xini", "#xini 1\n#scripts allow\n#include 'base.xini'\n",
                "base.xini", "#xini 1\n#module app.base\n#scripts deny\nscript { pub struct Env {} }\n"),
                "app.xini");
        final ScriptScopes disabledScopes = disabled.evaluator().get(XiniScriptQueries.SCOPES, disabled.key());

        assertAll(
                () -> assertThat(duplicateScopes.module(duplicate.key().root(), base)).isNull(),
                () -> assertThat(duplicateDiagnostics).filteredOn(diagnostic ->
                        diagnostic.code().id().equals("XINI2513")).singleElement(),
                () -> assertThat(disabledScopes.module(disabled.key().root(), base)).isNotNull(),
                () -> assertThat(disabledScopes.moduleAnalysed(disabled.key().root(), base)).isFalse(),
                () -> assertThat(disabledScopes.resolveQualified(disabled.key().root(), base, "Env",
                        XiniNamespace.TYPE).edge()).isNull());
    }

    @Test
    @DisplayName("an included file cannot import from the file that includes it")
    void respectsIncludeVisibilityDirection() {
        final ScriptLoads.Load load = ScriptLoads.files(Map.of(
                "base.xini", """
                        #xini 1
                        #module app.base
                        #scripts allow
                        #include 'child.xini'
                        script { pub struct Env {} }
                        """,
                "child.xini", """
                        #xini 1
                        #module app.child
                        #scripts allow
                        script { use app.base::Env; }
                        """), "base.xini");
        final ScriptScopes scopes = load.evaluator().get(XiniScriptQueries.SCOPES, load.key());
        final ResourceId child = ResourceId.parse("mem:/child.xini");
        final ModuleName base = ModuleName.of("app.base");
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.SCOPES, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(scopes.module(child, base)).isNull(),
                () -> assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI2513"))
                        .singleElement());
    }

    @Test
    @DisplayName("imports report invisible disabled missing and private targets under their assigned codes")
    void reportsImportFailures() {
        final ScriptLoads.Load load = ScriptLoads.files(Map.of(
                "app.xini", """
                        #xini 1
                        #scripts allow
                        #include 'base.xini'
                        #include 'deny.xini'
                        script {
                          use absent.module::X as Absent;
                          use app.deny::X as Denied;
                          use app.base::Missing;
                          use app.base::Hidden;
                        }
                        """,
                "base.xini", """
                        #xini 1
                        #module app.base
                        #scripts allow
                        script { struct Hidden {} }
                        """,
                "deny.xini", """
                        #xini 1
                        #module app.deny
                        #scripts deny
                        script { pub struct X {} }
                        """), "app.xini");
        load.evaluator().get(XiniScriptQueries.SCOPES, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.SCOPES, load.key(), Accumulator.DIAGNOSTICS);

        assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                .containsExactly("XINI2513", "XINI2204", "XINI2201", "XINI2204");
        assertThat(diagnostics.get(1).notes()).singleElement()
                .satisfies(note -> assertThat(note.message().toPlainString())
                        .isEqualTo("scripts are not enabled in `app.deny`"));
    }

    @Test
    @DisplayName("missing imports bound suggestion candidates in a large module")
    void boundsMissingImportSuggestions() {
        final StringBuilder declarations = new StringBuilder();
        for (int index = 0; index < 256; index++) {
            declarations.append("pub const Unrelated").append(index).append(": int = 1;\n");
        }
        declarations.append("pub const SignalCandidate: int = 1;\n");
        final ScriptLoads.Load load = ScriptLoads.files(Map.of(
                "app.xini", """
                        #xini 1
                        #scripts allow
                        #include 'base.xini'
                        script { use app.base::SignalCandidat; }
                        """,
                "base.xini", "#xini 1\n#module app.base\n#scripts allow\nscript {\n"
                        + declarations + "}\n"), "app.xini");
        final ScriptScopes scopes = load.evaluator().get(XiniScriptQueries.SCOPES, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.SCOPES, load.key(), Accumulator.DIAGNOSTICS);
        final ScriptScopes.Lookup lookup = scopes.resolveQualified(load.key().root(), ModuleName.of("app.base"),
                "SignalCandidat", XiniNamespace.VALUE);

        assertAll(
                () -> assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI2201"))
                        .singleElement().satisfies(diagnostic -> assertThat(diagnostic.notes()).isEmpty()),
                () -> assertThat(((Resolution.NotFound<XiniSymbol>) lookup.resolution()).suggestions()).isEmpty());
    }

    @Test
    @Timeout(60)
    @DisplayName("large visible module sets retain every named module")
    void retainsLargeVisibleModuleSets() {
        final int count = 256;
        final Map<String, String> files = new LinkedHashMap<>();
        final StringBuilder includes = new StringBuilder();
        for (int index = 1; index < count; index++) {
            includes.append("#include 'file").append(index).append(".xini'\n");
            files.put("file" + index + ".xini", "#xini 1\n#module app.m" + index
                    + "\n#scripts allow\nscript {}\n");
        }
        files.put("file0.xini", "#xini 1\n#module app.m0\n#scripts allow\n" + includes + "script {}\n");
        final ScriptLoads.Load load = ScriptLoads.files(files, "file0.xini");
        final ScriptScopes scopes = load.evaluator().get(XiniScriptQueries.SCOPES, load.key());

        assertAll(
                () -> assertThat(scopes.analysedFiles()).hasSize(count),
                () -> assertThat(scopes.module(load.key().root(), ModuleName.of("app.m255")))
                        .isEqualTo(ResourceId.parse("mem:/file255.xini")));
    }

    @Test
    @Timeout(60)
    @DisplayName("large import batches bind values from their target module")
    void bindsLargeImportBatches() {
        final int count = 10_000;
        final StringBuilder declarations = new StringBuilder();
        final StringBuilder imports = new StringBuilder();
        for (int index = 0; index < count; index++) {
            declarations.append("pub const Value").append(index).append(": int = 1;\n");
            imports.append("use app.base::Value").append(index).append(";\n");
        }
        final ScriptLoads.Load load = ScriptLoads.files(Map.of(
                "app.xini", "#xini 1\n#scripts allow\n#include 'base.xini'\nscript {\n" + imports + "}\n",
                "base.xini", "#xini 1\n#module app.base\n#scripts allow\nscript {\n" + declarations + "}\n"),
                "app.xini");
        final ScriptScopes scopes = load.evaluator().get(XiniScriptQueries.SCOPES, load.key());

        assertAll(
                () -> assertThat(scopes.resolve(load.key().root(), "Value0", XiniNamespace.VALUE).resolution())
                        .isInstanceOf(Resolution.Found.class),
                () -> assertThat(scopes.resolve(load.key().root(), "Value9999", XiniNamespace.VALUE).resolution())
                        .isInstanceOf(Resolution.Found.class));
    }

    @Test
    @DisplayName("scope hashes contain stable declaration data but no scope identity")
    @SuppressWarnings("removal")
    void hashesStableData() {
        final ResourceId file = ResourceId.parse("mem:/hash.xini");
        final XiniSymbol.Item symbol = new XiniSymbol.Item(Name.of("Endpoint"), ItemKind.STRUCT, file);
        final List<ResourceId> files = List.of(file);
        final Map<ResourceId, List<XiniSymbol>> declarations = Map.of(file, List.of(symbol));
        final Map<ResourceId, List<XiniSymbol.Import>> imports = Map.of();
        final Map<XiniSymbol, Span> spans = Map.of(symbol, Span.of(0, 1, 9));
        final Map<ResourceId, List<XiniSymbol>> exports = Map.of(file, List.of(symbol));
        final Map<ResourceId, Map<ModuleName, ResourceId>> modules = Map.of(file,
                Map.of(ModuleName.of("app.hash"), file));
        final ScriptScopes scopes = ScriptScopes.create(files, declarations, imports, spans, exports, modules);
        final int expectedHash = 31 * (31 * (31 * (31 * (31 * files.hashCode() + declarations.hashCode())
                + imports.hashCode()) + spans.hashCode()) + exports.hashCode()) + modules.hashCode();

        assertThat(scopes.hashCode()).isEqualTo(expectedHash);
    }

    @Test
    @DisplayName("NFC lookup and structural equality do not depend on scope identity")
    void normalizesAndComparesStableData() {
        final String text = "#xini 1\n#module app.main\n#scripts allow\nscript { struct Café {} }\n";
        final ScriptLoads.Load first = ScriptLoads.load("app.xini", text);
        final ScriptLoads.Load second = ScriptLoads.load("app.xini", text);
        final ScriptScopes firstScopes = first.evaluator().get(XiniScriptQueries.SCOPES, first.key());
        final ScriptScopes secondScopes = second.evaluator().get(XiniScriptQueries.SCOPES, second.key());
        final ScriptScopes.Lookup lookup = firstScopes.resolve(first.key().root(), "Café", XiniNamespace.TYPE);
        final ScriptScopes.Lookup equalLookup = new ScriptScopes.Lookup(lookup.resolution(), XiniEdge.FILE);
        final int lookupHash = 31 * lookup.resolution().hashCode() + 1;

        assertAll(
                () -> assertThat(lookup.resolution()).isInstanceOf(Resolution.Found.class),
                () -> assertThat(lookup).isEqualTo(equalLookup),
                () -> assertThat(lookup.hashCode()).isEqualTo(lookupHash),
                () -> assertThat(firstScopes).isEqualTo(secondScopes),
                () -> assertThat(firstScopes.hashCode()).isEqualTo(secondScopes.hashCode()),
                () -> assertThat(firstScopes.fileScope(first.key().root()))
                        .isNotSameAs(secondScopes.fileScope(second.key().root())));
    }
}
