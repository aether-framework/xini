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

package de.splatgames.aether.xini.script.internal.type;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that quantity types are lowered by their declaration, in script annotations and in key types.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeLoweringTest {
    /**
     * A public quantity type that is structurally equal to the root file's own one.
     */
    private static final String BASE = "#xini 1\n#module app.base\npub unit Ticks: long { t = 1 }\n";
    /**
     * Resource of the base file.
     */
    private static final ResourceId BASE_FILE = ResourceId.parse("mem:/base.xini");
    /**
     * Resource of the root file.
     */
    private static final ResourceId ROOT_FILE = ResourceId.parse("mem:/root.xini");

    @Test
    @DisplayName("nominal-import: an own, an imported and a qualified quantity type of one spelling")
    void lowersByDeclaration() {
        final ScriptLoads.Load load = ScriptLoads.files(Map.of("root.xini", """
                #xini 1
                #module app.main
                #scripts allow
                #include 'base.xini'
                unit Ticks: long { t = 1 }
                script {
                  use app.base::Ticks as BT;
                  type Own = Ticks;
                  type Imported = BT;
                  type Qualified = app.base::Ticks;
                  type Nested = List<BT?>;
                }
                """, "base.xini", BASE), "root.xini");
        final TypeTable table = load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key());
        final ScriptItems items = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS,
                new FileKey(load.key(), ROOT_FILE));
        final CheckType own = Objects.requireNonNull(table.alias(alias(items, "Own")), "Own");
        final CheckType imported = Objects.requireNonNull(table.alias(alias(items, "Imported")), "Imported");
        final CheckType qualified = Objects.requireNonNull(table.alias(alias(items, "Qualified")), "Qualified");
        final CheckType nested = Objects.requireNonNull(table.alias(alias(items, "Nested")), "Nested");

        assertAll(
                () -> assertThat(own.origin()).isEqualTo(ROOT_FILE),
                () -> assertThat(imported.origin()).isEqualTo(BASE_FILE),
                () -> assertThat(own.name()).isEqualTo("Ticks"),
                () -> assertThat(imported.name()).isEqualTo("Ticks"),
                () -> assertThat(own).isNotEqualTo(imported),
                () -> assertThat(imported).isEqualTo(qualified),
                () -> assertThat(imported).isEqualTo(CheckType.quantity(declaration(load, BASE_FILE))),
                () -> assertThat(own).isEqualTo(CheckType.quantity(declaration(load, ROOT_FILE))),
                () -> assertThat(nested).isEqualTo(CheckType.listOf(CheckType.optionalOf(imported))),
                () -> assertThat(own.declaration()).isNull(),
                () -> assertThat(own.toKeyType()).isEqualTo(imported.toKeyType()));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("nominal-key: the type of a key that names a quantity type is built from its declaration")
    @CsvSource(delimiter = '|', textBlock = """
            app.base::Ticks                  | 1t          | Ticks
            app.base::Ticks?                 | 1t          | Ticks?
            List<app.base::Ticks>            | [1t]        | List<Ticks>
            Map<string, app.base::Ticks>     | { a = 1t }  | Map<string, Ticks>
            Ticks                            | 1t          | Ticks
            """)
    void keyTypes(@NotNull final String annotation, @NotNull final String value, @NotNull final String shown) {
        final ScriptLoads.Load load = ScriptLoads.files(Map.of("root.xini", "#xini 1\n#module app.main\n"
                + "#scripts allow\n#include 'base.xini'\nunit Ticks: long { t = 1 }\nk: " + annotation + " = " + value
                + "\n",
                "base.xini", BASE), "root.xini");
        final CheckType type = load.evaluator().get(XiniScriptQueries.KEY_TYPE,
                new KeyRef(load.key(), XiniPath.parse("k"))).type();
        final ResourceId origin = annotation.contains("::") ? BASE_FILE : ROOT_FILE;
        final CheckType atom = CheckType.quantity(declaration(load, origin));
        final CheckType expected = switch (shown) {
            case "Ticks?" -> CheckType.optionalOf(atom);
            case "List<Ticks>" -> CheckType.listOf(atom);
            case "Map<string, Ticks>" -> CheckType.mapOf(CheckType.STRING, atom);
            default -> atom;
        };

        assertAll(
                () -> assertThat(type.name()).isEqualTo(shown),
                () -> assertThat(type).isEqualTo(expected));
    }

    /**
     * Finds an accepted alias item of a file.
     *
     * @param items the file's items
     * @param name alias name
     * @return the item
     */
    @NotNull
    private static XiniSymbol.Item alias(@NotNull final ScriptItems items, @NotNull final String name) {
        return Objects.requireNonNull(items.find(name, XiniNamespace.TYPE), name).symbol();
    }

    /**
     * Returns the declaration of {@code Ticks} in a file.
     *
     * @param load the load
     * @param file the declaring file
     * @return the declaration
     */
    @NotNull
    private static QuantityDeclaration declaration(@NotNull final ScriptLoads.Load load,
                                                   @NotNull final ResourceId file) {
        return Objects.requireNonNull(load.evaluator().get(XiniModelQueries.QUANTITY_TYPES,
                new FileKey(load.key(), file)).find("Ticks"), "Ticks");
    }
}
