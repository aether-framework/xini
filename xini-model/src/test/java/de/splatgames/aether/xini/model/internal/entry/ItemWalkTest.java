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

package de.splatgames.aether.xini.model.internal.entry;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.syntax.view.FileView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies source-ordered item linearization through conditional branches and section changes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ItemWalkTest {

    @Test
    @DisplayName("a file without groups yields the direct root and section item order")
    void directItemsKeepTheirSectionContext() {
        final Walk walk = walk("""
                #xini 1
                root = 1
                [a]
                x = 2
                fn f() = 3
                check c = true
                script { }
                """);

        assertAll(
                () -> assertThat(walk.steps()).hasSize(6),
                () -> assertThat(walk.steps().get(0)).isInstanceOfSatisfying(ItemWalk.Entries.class,
                        entries -> assertAll(
                                () -> assertThat(entries.section()).isEqualTo(-1),
                                () -> assertThat(entries.active()).isTrue(),
                                () -> assertThat(entries.entries()).hasSize(1))),
                () -> assertThat(walk.steps().get(1)).isInstanceOfSatisfying(ItemWalk.Header.class,
                        header -> assertThat(header.section()).isZero()),
                () -> assertThat(walk.steps().get(2)).isInstanceOfSatisfying(ItemWalk.Entries.class,
                        entries -> assertThat(entries.section()).isZero()),
                () -> assertThat(walk.steps().subList(3, 6)).allMatch(ItemWalk.ScriptItem.class::isInstance),
                () -> assertThat(walk.steps().subList(3, 6)).allSatisfy(step ->
                        assertThat(((ItemWalk.ScriptItem) step).section()).isZero()));
    }

    @Test
    @DisplayName("a batch keeps the places of its entries and creates each view when it is read")
    void entriesAreViewsOnDemand() {
        final Walk walk = walk("""
                #xini 1
                a = 1
                ; comment
                b = 2

                c = 3
                d = 4
                e = 5
                f = 6
                """);

        assertThat(walk.steps()).singleElement().isInstanceOfSatisfying(ItemWalk.Entries.class, entries -> assertAll(
                () -> assertThat(entries.entries()).extracting(entry -> entry.syntax().text().strip())
                        .containsExactly("a = 1", "b = 2", "c = 3", "d = 4", "e = 5", "f = 6"),
                () -> assertThat(entries.entries().getFirst()).isNotSameAs(entries.entries().getFirst())));
    }

    @Test
    @DisplayName("unit declarations retain section and branch activity while splitting entry batches")
    void unitDeclarationsAreWalkSteps() {
        final Walk walk = walk("""
                #xini 1
                before = 1
                unit Root { r = 1 }
                after = 2
                [s]
                unit Section { s = 1 }
                #if true
                unit Active { a = 1 }
                #else
                unit Inactive { i = 1 }
                #endif
                """);
        final List<ItemWalk.UnitItem> units = walk.steps().stream()
                .filter(ItemWalk.UnitItem.class::isInstance).map(ItemWalk.UnitItem.class::cast).toList();
        final List<ItemWalk.Entries> entries = walk.steps().stream()
                .filter(ItemWalk.Entries.class::isInstance).map(ItemWalk.Entries.class::cast).toList();

        assertAll(
                () -> assertThat(units).extracting(item -> item.view().name())
                        .containsExactly("Root", "Section", "Active", "Inactive"),
                () -> assertThat(units).extracting(ItemWalk.UnitItem::section)
                        .containsExactly(-1, 0, 0, 0),
                () -> assertThat(units).extracting(ItemWalk.UnitItem::active)
                        .containsExactly(true, true, true, false),
                () -> assertThat(entries).extracting(ItemWalk.Entries::section)
                        .containsExactly(-1, -1));
    }

    @Test
    @DisplayName("section changes inside a branch restore the opener section after the group")
    void branchSectionsRestoreTheEnclosingSection() {
        final Walk taken = walk("""
                #xini 1
                #define T
                [a]
                #if T
                x = 1
                [b]
                y = 1
                #else
                z = 1
                #endif
                after = 2
                """);
        final Walk notTaken = walk("""
                #xini 1
                [a]
                #ifdef T
                x = 1
                [b]
                y = 1
                #else
                z = 1
                #endif
                after = 2
                """);

        assertAll(
                () -> assertThat(activeEntryFacts(taken.steps())).containsExactly(
                        "0:x", "1:y", "0:after"),
                () -> assertThat(activeEntryFacts(notTaken.steps())).containsExactly(
                        "0:z", "0:after"),
                () -> assertThat(inactiveEntryFacts(taken.steps())).containsExactly("0:z"),
                () -> assertThat(inactiveEntryFacts(notTaken.steps())).containsExactly("0:x", "1:y"));
    }

    @Test
    @DisplayName("only an opener repaired after a branch section change suppresses reopening")
    void repeatedOpenerClassificationIsStructural() {
        final Walk repaired = walk("""
                #xini 1
                [a]
                #if true
                [b]
                x = 1
                #endif
                [a]
                y = 2
                """);
        final Walk ordinary = walk("""
                #xini 1
                [a]
                x = 1
                [a]
                y = 2
                """);
        final List<ItemWalk.Header> repairedHeaders = repaired.steps().stream()
                .filter(ItemWalk.Header.class::isInstance).map(ItemWalk.Header.class::cast).toList();
        final List<ItemWalk.Header> ordinaryHeaders = ordinary.steps().stream()
                .filter(ItemWalk.Header.class::isInstance).map(ItemWalk.Header.class::cast).toList();

        assertAll(
                () -> assertThat(repairedHeaders).extracting(ItemWalk.Header::repeatsOpener)
                        .containsExactly(false, false, true),
                () -> assertThat(ordinaryHeaders).extracting(ItemWalk.Header::repeatsOpener)
                        .containsExactly(false, false));
    }

    /**
     * Evaluates and linearizes one root source.
     *
     * @param source complete source text
     * @return retained view and steps
     */
    @NotNull
    private static Walk walk(@NotNull final String source) {
        final ModelLoads.Load load = ModelLoads.load("app.xini", source);
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ActiveItems active = load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, file);
        final FileView view = Objects.requireNonNull(
                load.evaluator().get(XiniModelQueries.DOCUMENT, file).view(), "file view");
        return new Walk(view, ItemWalk.steps(view, active, Cancellation.NONE));
    }

    /**
     * Dumps active entry section and key spellings.
     *
     * @param steps item steps
     * @return literal facts in source order
     */
    @NotNull
    private static List<String> activeEntryFacts(@NotNull final List<ItemWalk.Step> steps) {
        return entryFacts(steps, true);
    }

    /**
     * Dumps inactive entry section and key spellings.
     *
     * @param steps item steps
     * @return literal facts in source order
     */
    @NotNull
    private static List<String> inactiveEntryFacts(@NotNull final List<ItemWalk.Step> steps) {
        return entryFacts(steps, false);
    }

    /**
     * Dumps entry facts selected by one activity state.
     *
     * @param steps item steps
     * @param active activity state to retain
     * @return literal facts in source order
     */
    @NotNull
    private static List<String> entryFacts(@NotNull final List<ItemWalk.Step> steps, final boolean active) {
        return steps.stream().filter(ItemWalk.Entries.class::isInstance).map(ItemWalk.Entries.class::cast)
                .filter(entries -> entries.active() == active)
                .flatMap(entries -> entries.entries().stream().map(entry ->
                        entries.section() + ":" + (entry.keyPath() == null
                                ? Objects.requireNonNull(entry.key(), "entry key")
                                : entry.keyPath().syntax().text())))
                .toList();
    }

    /**
     * Retains a parsed view and its immutable walk.
     *
     * @param view parsed view
     * @param steps item steps
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Walk(@NotNull FileView view, @NotNull List<ItemWalk.Step> steps) {
    }
}
