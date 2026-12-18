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

package de.splatgames.aether.xini.model.internal.modifier;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.BudgetLimits;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the shared silent modifier scan and its legacy step charges.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModifierScanTest {

    @Test
    @DisplayName("headers and protective definitions share one positioned scan")
    void recordsScopeContributionsAndSteps() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                secret [db]
                read-only password = "x"
                plain = 1
                """);
        final XiniDocument document = load.evaluator().get(
                XiniModelQueries.DOCUMENT, new FileKey(load.key(), load.key().root()));
        final Budget budget = Budget.create(BudgetLimits.defaults().withMaxSteps(10), Cancellation.NONE);
        final List<Span> refused = new ArrayList<>();

        final ModifierScan.Result scan = ModifierScan.run(
                Objects.requireNonNull(document.view(), "view"), document, load.options(), active(load), budget,
                Cancellation.NONE, refused::add);

        assertAll(
                () -> assertThat(scan).isNotNull(),
                () -> assertThat(budget.steps()).isEqualTo(2),
                () -> assertThat(refused).isEmpty(),
                () -> assertThat(scan.headers()).singleElement()
                        .satisfies(header -> assertThat(header.path()).isEqualTo(XiniPath.of("db"))),
                () -> assertThat(scan.definitions()).singleElement()
                        .satisfies(definition -> assertThat(definition.path())
                                .isEqualTo(XiniPath.of("db", "password"))),
                () -> assertThat(scan.scope().effective(XiniPath.of("db", "password"),
                        de.splatgames.aether.xini.model.modifier.ModifierSet.empty())
                        .asSet()).contains(XiniModifier.SECRET, XiniModifier.READ_ONLY));
    }

    @Test
    @DisplayName("the scan reports exactly the first site refused by its optional budget")
    void reportsStepLimitSite() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                secret [a]
                read-only x = 1
                """);
        final XiniDocument document = load.evaluator().get(
                XiniModelQueries.DOCUMENT, new FileKey(load.key(), load.key().root()));
        final Budget budget = Budget.create(BudgetLimits.defaults().withMaxSteps(1), Cancellation.NONE);
        final List<Span> refused = new ArrayList<>();

        final ModifierScan.Result scan = ModifierScan.run(
                Objects.requireNonNull(document.view(), "view"), document, load.options(), active(load), budget,
                Cancellation.NONE, refused::add);

        assertAll(
                () -> assertThat(scan).isNull(),
                () -> assertThat(budget.steps()).isEqualTo(1),
                () -> assertThat(refused).singleElement().satisfies(span -> assertThat(span.start()).isPositive()));
    }
    @Test
    @DisplayName("protective modifiers in inactive branches contribute no load protection")
    void ignoresInactiveProtectiveContributions() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                #if false
                secret [hidden]
                read-only password = "x"
                #endif
                """);
        final XiniDocument document = load.evaluator().get(
                XiniModelQueries.DOCUMENT, new FileKey(load.key(), load.key().root()));

        final ModifierScan.Result scan = ModifierScan.run(
                Objects.requireNonNull(document.view(), "view"), document, load.options(), active(load), null,
                Cancellation.NONE, ignored -> { });

        assertAll(
                () -> assertThat(scan).isNotNull(),
                () -> assertThat(scan.headers()).isEmpty(),
                () -> assertThat(scan.definitions()).isEmpty(),
                () -> assertThat(scan.scope().mentionsSecret()).isFalse());
    }

    @NotNull
    private static ActiveItems active(@NotNull final ModelLoads.Load load) {
        return load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, new FileKey(load.key(), load.key().root()));
    }

}
