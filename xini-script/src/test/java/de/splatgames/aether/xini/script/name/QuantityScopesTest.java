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
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that unit declarations enter the type namespace of their file, whatever the permission mode of the file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QuantityScopesTest {
    /**
     * Declaring file whose scripts run.
     */
    private static final String GAME = "#xini 1\n#module app.game\n#scripts allow\n"
            + "pub unit Ticks: long { t = 1 }\nunit Hidden { hid = 1 }\nscript { }\n";
    /**
     * Declaring file whose scripts are denied.
     */
    private static final String LOW = "#xini 1\n#module app.low\n#scripts deny\n"
            + "pub unit Lives: int { life = 1 }\nunit Secret { sct = 1 }\n";
    /**
     * Declaring file whose scripts are text.
     */
    private static final String TEXT = "#xini 1\n#module app.txt\n#scripts text\npub unit Px: u16 { px = 1 }\n";
    /**
     * Mode-independent resource of the allow file.
     */
    private static final ResourceId GAME_FILE = ResourceId.parse("mem:/game.xini");
    /**
     * Mode-independent resource of the deny file.
     */
    private static final ResourceId LOW_FILE = ResourceId.parse("mem:/low.xini");
    /**
     * Mode-independent resource of the text file.
     */
    private static final ResourceId TEXT_FILE = ResourceId.parse("mem:/txt.xini");

    /**
     * Loads a root file that includes the three declaring files.
     *
     * @param root text of the root file
     * @return the load
     */
    @NotNull
    private static ScriptLoads.Load load(@NotNull final String root) {
        return ScriptLoads.files(Map.of("root.xini", root, "game.xini", GAME, "low.xini", LOW, "txt.xini", TEXT),
                "root.xini");
    }

    /**
     * Builds the expected item of a unit declaration.
     *
     * @param name declared name
     * @param file declaring file
     * @return the item
     */
    @NotNull
    private static XiniSymbol.Item quantity(@NotNull final String name, @NotNull final ResourceId file) {
        return new XiniSymbol.Item(Name.of(name), ItemKind.QUANTITY, file);
    }

    @Test
    @DisplayName("the quantity kind is a public type-namespace kind")
    void quantityKind() {
        assertAll(
                () -> assertThat(ItemKind.QUANTITY.namespace()).isEqualTo(XiniNamespace.TYPE),
                () -> assertThat(ItemKind.QUANTITY.phrase()).isEqualTo("quantity type"),
                () -> assertThat(ItemKind.QUANTITY.mayBePublic()).isTrue());
    }

    @Test
    @DisplayName("own-type-positions: an own unit declaration is a type of the file scope")
    void ownDeclaration() {
        final ScriptLoads.Load load = load("#xini 1\n#scripts allow\nunit Own { o = 1 }\nscript { }\n");
        final ScriptScopes scopes = load.evaluator().get(XiniScriptQueries.SCOPES, load.key());

        assertThat(scopes.resolve(load.key().root(), "Own", XiniNamespace.TYPE).resolution())
                .isEqualTo(new Resolution.Found<XiniSymbol>(quantity("Own", load.key().root())));
    }

    @Test
    @DisplayName("use-allow, use-deny, use-text, use-renamed: a public unit declaration is imported from every mode")
    void importsFromEveryMode() {
        final ScriptLoads.Load load = load("""
                #xini 1
                #scripts allow
                #include 'game.xini'
                #include 'low.xini'
                #include 'txt.xini'
                script {
                  use app.game::Ticks;
                  use app.low::Lives as L;
                  use app.txt::Px;
                }
                """);
        final ScriptScopes scopes = load.evaluator().get(XiniScriptQueries.SCOPES, load.key());
        final ResourceId root = load.key().root();

        assertAll(
                () -> assertThat(scopes.resolve(root, "Ticks", XiniNamespace.TYPE).resolution())
                        .isEqualTo(new Resolution.Found<XiniSymbol>(new XiniSymbol.Import(Name.of("Ticks"),
                                quantity("Ticks", GAME_FILE), root))),
                () -> assertThat(scopes.resolve(root, "L", XiniNamespace.TYPE).resolution())
                        .isEqualTo(new Resolution.Found<XiniSymbol>(new XiniSymbol.Import(Name.of("L"),
                                quantity("Lives", LOW_FILE), root))),
                () -> assertThat(scopes.resolve(root, "Px", XiniNamespace.TYPE).resolution())
                        .isEqualTo(new Resolution.Found<XiniSymbol>(new XiniSymbol.Import(Name.of("Px"),
                                quantity("Px", TEXT_FILE), root))),
                () -> assertThat(codes(load)).isEmpty());
    }

    @Test
    @DisplayName("private-use, module-not-visible: a private unit declaration, a missing name, an invisible module")
    void reportsImports() {
        final ScriptLoads.Load load = load("""
                #xini 1
                #scripts allow
                #include 'game.xini'
                #include 'low.xini'
                script {
                  use app.low::Secret;
                  use app.game::Hidden;
                  use app.low::Nothing;
                  use app.gone::Ticks;
                }
                """);
        final List<Diagnostic> diagnostics = load.evaluator().accumulated(XiniScriptQueries.SCOPES, load.key(),
                Accumulator.DIAGNOSTICS);

        assertThat(diagnostics).extracting(QuantityScopesTest::line).containsExactly(
                "XINI2204 `Secret` is private to `app.low`",
                "XINI2204 `Hidden` is private to `app.game`",
                "XINI2204 `Nothing` is private to `app.low` | scripts are not enabled in `app.low`",
                "XINI2513 cannot find a module named `app.gone` | did you mean `app.game`?");
    }

    @Test
    @DisplayName("qualified-no-use, private-qualified: a file without scripts answers qualified type lookups")
    void qualifiedLookups() {
        final ScriptLoads.Load load = load("""
                #xini 1
                #scripts allow
                #include 'low.xini'
                #include 'txt.xini'
                script { }
                """);
        final ScriptScopes scopes = load.evaluator().get(XiniScriptQueries.SCOPES, load.key());
        final ResourceId root = load.key().root();
        final ModuleName low = ModuleName.of("app.low");

        assertAll(
                () -> assertThat(scopes.resolveQualified(root, low, "Lives", XiniNamespace.TYPE).resolution())
                        .isEqualTo(new Resolution.Found<XiniSymbol>(quantity("Lives", LOW_FILE))),
                () -> assertThat(scopes.resolveQualified(root, ModuleName.of("app.txt"), "Px", XiniNamespace.TYPE)
                        .resolution()).isEqualTo(new Resolution.Found<XiniSymbol>(quantity("Px", TEXT_FILE))),
                () -> assertThat(scopes.resolveQualified(root, low, "Secret", XiniNamespace.TYPE).resolution())
                        .isInstanceOf(Resolution.Inaccessible.class),
                () -> assertThat(scopes.resolveQualified(root, low, "Nothing", XiniNamespace.TYPE).resolution())
                        .isInstanceOf(Resolution.NotFound.class),
                () -> assertThat(scopes.moduleAnalysed(root, low)).isFalse(),
                () -> assertThat(scopes.fileScope(LOW_FILE)).isNull(),
                () -> assertThat(scopes.exports(LOW_FILE)).containsExactly(quantity("Lives", LOW_FILE)));
    }

    /**
     * Lists the codes reported while the scopes were built.
     *
     * @param load the load
     * @return the codes in report order
     */
    @NotNull
    private static List<String> codes(@NotNull final ScriptLoads.Load load) {
        return load.evaluator().accumulated(XiniScriptQueries.SCOPES, load.key(), Accumulator.DIAGNOSTICS).stream()
                .map(QuantityScopesTest::line).toList();
    }

    /**
     * Describes one diagnostic in one line.
     *
     * @param diagnostic the diagnostic
     * @return its code, message and notes
     */
    @NotNull
    private static String line(@NotNull final Diagnostic diagnostic) {
        final StringBuilder line = new StringBuilder(Objects.requireNonNull(diagnostic.code(), "code").id())
                .append(' ').append(diagnostic.message().toPlainString());
        diagnostic.notes().forEach(note -> line.append(" | ").append(note.message().toPlainString()));
        return line.toString();
    }
}
