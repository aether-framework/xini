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

package de.splatgames.aether.xini.model.internal.quantity;

import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.QuantityFixtures;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.internal.merge.ModelQueries;
import de.splatgames.aether.xini.model.query.FileKey;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies which quantity types a file can name.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NameableQuantitiesTest {

    @Test
    @DisplayName("a file without includes can name its own complete types only")
    void listsOwnTypes() {
        final ModelLoads.Load load = QuantityFixtures.load("input.xini", """
                #xini 1
                unit Ticks { t = 1 }
                unit Bad { }
                """);
        final NameableQuantities nameable = nameable(load, "input.xini");

        assertAll(
                () -> assertThat(written(nameable)).containsExactly("Ticks"),
                () -> assertThat(nameable.module(ModuleName.of("app.base"))).isNull(),
                () -> assertThat(nameable.toString()).isEqualTo("NameableQuantities[own=2, modules=0]"));
    }

    @Test
    @DisplayName("a named included file contributes only its public complete types")
    void listsPublicTypesOfNamedFile() {
        final ModelLoads.Load load = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'base.xini'\nunit Mine { m = 1 }\n",
                "base.xini", "#xini 1\n#module app.base\npub unit Ticks { t = 1 }\nunit Lives { hp = 1 }\n"
                        + "pub unit Bad { }\n");
        final NameableQuantities nameable = nameable(load, "input.xini");
        final ModuleName module = ModuleName.of("app.base");

        assertAll(
                () -> assertThat(written(nameable)).containsExactly("Mine", "app.base::Ticks"),
                () -> assertThat(nameable.qualified(module, "Ticks"))
                        .isInstanceOf(NameableQuantities.Lookup.Found.class),
                () -> assertThat(nameable.qualified(module, "Lives"))
                        .isInstanceOf(NameableQuantities.Lookup.Private.class),
                () -> assertThat(nameable.qualified(module, "Bad"))
                        .isInstanceOf(NameableQuantities.Lookup.Found.class),
                () -> assertThat(((NameableQuantities.Lookup.Found) nameable.qualified(module, "Bad"))
                        .declaration().type()).isNull(),
                () -> assertThat(nameable.qualified(module, "Nope"))
                        .isInstanceOf(NameableQuantities.Lookup.NoType.class),
                () -> assertThat(nameable.qualified(ModuleName.of("app.other"), "Ticks"))
                        .isInstanceOf(NameableQuantities.Lookup.NoModule.class));
    }

    @Test
    @DisplayName("a module name carried by two files resolves to no file")
    void excludesDuplicatedModuleName() {
        final ModelLoads.Load load = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'a.xini'\n#include 'b.xini'\n",
                "a.xini", "#xini 1\n#module app.base\npub unit Ticks { t = 1 }\n",
                "b.xini", "#xini 1\n#module app.base\npub unit Ticks { t = 1 }\n");
        final NameableQuantities nameable = nameable(load, "input.xini");

        assertAll(
                () -> assertThat(nameable.candidates()).isEmpty(),
                () -> assertThat(nameable.qualified(ModuleName.of("app.base"), "Ticks"))
                        .isInstanceOf(NameableQuantities.Lookup.NoModule.class));
    }

    @Test
    @DisplayName("a named file outside the visible set is not listed")
    void excludesFilesOutsideTheVisibleSet() {
        final ModelLoads.Load load = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'b.xini'\n#include 'a.xini'\n",
                "a.xini", "#xini 1\n#module app.a\npub unit T { t = 1 }\n",
                "b.xini", "#xini 1\nk = 1\n");

        assertAll(
                () -> assertThat(written(nameable(load, "b.xini"))).isEmpty(),
                () -> assertThat(written(nameable(load, "input.xini"))).containsExactly("app.a::T"),
                () -> assertThat(written(nameable(load, "a.xini"))).containsExactly("T"));
    }

    @Test
    @DisplayName("a transitively included named file is visible")
    void includesTransitiveFiles() {
        final ModelLoads.Load load = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'mid.xini'\n",
                "mid.xini", "#xini 1\n#include 'leaf.xini'\n",
                "leaf.xini", "#xini 1\n#module app.leaf\npub unit L { u = 1 }\n");

        assertThat(written(nameable(load, "input.xini"))).containsExactly("app.leaf::L");
    }

    @Test
    @DisplayName("a file reached by two paths is one module in the nameable set")
    void diamondIsOneModule() {
        final ModelLoads.Load load = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'b.xini'\n#include 'c.xini'\n",
                "b.xini", "#xini 1\n#include 'd.xini'\n",
                "c.xini", "#xini 1\n#include 'd.xini'\n",
                "d.xini", "#xini 1\n#module app.d\npub unit D { u = 1 }\n");
        final NameableQuantities nameable = nameable(load, "input.xini");

        assertAll(
                () -> assertThat(QuantityFixtures.diagnostics(load)).isEmpty(),
                () -> assertThat(written(nameable)).containsExactly("app.d::D"),
                () -> assertThat(nameable.qualified(ModuleName.of("app.d"), "D"))
                        .isInstanceOf(NameableQuantities.Lookup.Found.class));
    }

    @Test
    @DisplayName("a named file lists its own types once and answers its own qualified name")
    void listsSelfOnce() {
        final ModelLoads.Load load = QuantityFixtures.load("input.xini",
                "#xini 1\n#module app.me\npub unit T { t = 1 }\nunit P { p = 1 }\n");
        final NameableQuantities nameable = nameable(load, "input.xini");
        final ModuleName module = ModuleName.of("app.me");

        assertAll(
                () -> assertThat(written(nameable)).containsExactly("T", "P"),
                () -> assertThat(nameable.qualified(module, "T"))
                        .isInstanceOf(NameableQuantities.Lookup.Found.class),
                () -> assertThat(nameable.qualified(module, "P"))
                        .isInstanceOf(NameableQuantities.Lookup.Private.class));
    }

    @Test
    @DisplayName("an INI-level file can name nothing")
    void iniLevelFileIsEmpty() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "unit Ticks { t = 1 }\n");
        final NameableQuantities nameable = load.evaluator().get(ModelQueries.NAMEABLE_QUANTITIES,
                new FileKey(load.key(), load.key().root()));

        assertAll(
                () -> assertThat(nameable.candidates()).isEmpty(),
                () -> assertThat(nameable.own().isEmpty()).isTrue());
    }

    @Test
    @DisplayName("two evaluations of one load give equal answers")
    void equalAcrossEvaluations() {
        final String[] sources = {"input.xini", "#xini 1\n#include 'base.xini'\nunit Mine { m = 1 }\n",
            "base.xini", "#xini 1\n#module app.base\npub unit Ticks { t = 1 }\n"};
        final NameableQuantities first = nameable(QuantityFixtures.load(sources), "input.xini");
        final NameableQuantities second = nameable(QuantityFixtures.load(sources), "input.xini");

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()));
    }

    @Test
    @DisplayName("the script mode of the load does not change the answer")
    void independentOfScriptMode() {
        final String[] sources = {"input.xini", "#xini 1\n#scripts allow\n#include 'base.xini'\n",
            "base.xini", "#xini 1\n#module app.base\npub unit Ticks { t = 1 }\n"};
        final NameableQuantities denied = nameable(QuantityFixtures.load(
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.DENY)), sources), "input.xini");
        final NameableQuantities allowed = nameable(QuantityFixtures.load(
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW)), sources), "input.xini");

        assertAll(
                () -> assertThat(denied).isEqualTo(allowed),
                () -> assertThat(written(denied)).containsExactly("app.base::Ticks"));
    }

    @NotNull
    private static NameableQuantities nameable(@NotNull final ModelLoads.Load load, @NotNull final String file) {
        return load.evaluator().get(ModelQueries.NAMEABLE_QUANTITIES, QuantityFixtures.file(load, file));
    }

    @NotNull
    private static List<String> written(@NotNull final NameableQuantities nameable) {
        return nameable.candidates().stream().map(NameableQuantities.Candidate::written).toList();
    }
}
