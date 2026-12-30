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
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.support.ProcessorTime;
import de.splatgames.aether.xini.syntax.view.FileView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded counting of direct script forms.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptFormsTest {

    @Test
    @DisplayName("a form in a masked position is shown by its key, any other by its opening mark")
    void maskedFormIsShownByItsKey() {
        final ScriptForms.Count forms = count(view("#xini 1\nkey = ${ 1 }\n"), Cancellation.NONE);
        final Span open = forms.first();
        assertThat(open).isNotNull();

        assertAll(
                () -> assertThat(forms.shown(List.of()).start()).isEqualTo(14),
                () -> assertThat(forms.shown(List.of(Span.of(open.unit(), 8, 14))).start()).isEqualTo(14),
                () -> assertThat(forms.shown(List.of(Span.of(open.unit(), 13, 20))).start()).isEqualTo(8),
                () -> assertThat(forms.shown(List.of(Span.of(open.unit(), 13, 20))).end()).isEqualTo(11));
    }

    @Test
    @DisplayName("computed values, functions, checks and blocks count independently of paths")
    void countsEveryDirectForm() {
        final FileView view = view("""
                #xini 1
                [s]
                a = ${ 1 }
                a = ${ 2 }
                fn f() = 1
                check c = true
                script { }
                plain = [1, ${ 2 }]
                """);
        final ScriptForms.Count forms = count(view, Cancellation.NONE);

        assertAll(
                () -> assertThat(forms.count()).isEqualTo(5),
                () -> assertThat(forms.first()).isNotNull(),
                () -> assertThat(forms.first().range().start()).isEqualTo(16));
    }

    @Test
    @DisplayName("an earlier item form determines the first form before a later computed value")
    void earliestDirectFormWins() {
        final ScriptForms.Count function = count(view("""
                #xini 1
                fn f() = 1
                x = ${ 1 }
                """), Cancellation.NONE);
        final ScriptForms.Count check = count(view("""
                #xini 1
                check c = true
                x = ${ 1 }
                """), Cancellation.NONE);
        final ScriptForms.Count block = count(view("""
                #xini 1
                script { }
                x = ${ 1 }
                """), Cancellation.NONE);

        assertAll(
                () -> assertThat(function.count()).isEqualTo(2),
                () -> assertThat(function.first()).isNotNull(),
                () -> assertThat(function.first().range().start()).isEqualTo(8),
                () -> assertThat(check.count()).isEqualTo(2),
                () -> assertThat(check.first()).isNotNull(),
                () -> assertThat(check.first().range().start()).isEqualTo(8),
                () -> assertThat(block.count()).isEqualTo(2),
                () -> assertThat(block.first()).isNotNull(),
                () -> assertThat(block.first().range().start()).isEqualTo(8));
    }

    @Test
    @DisplayName("an empty file has no first script form")
    void emptyFile() {
        final ScriptForms.Count forms = count(view(""), Cancellation.NONE);
        assertAll(
                () -> assertThat(forms.count()).isZero(),
                () -> assertThat(forms.first()).isNull());
    }

    @Test
    @DisplayName("one hundred thousand computed entries are counted iteratively")
    void countsOneHundredThousandComputedEntries() {
        ProcessorTime.within(Duration.ofSeconds(30), () -> {
            final FileView view = view("#xini 1\n" + "x=${1}\n".repeat(100_000));
            assertThat(count(view, Cancellation.NONE).count()).isEqualTo(100_000);
        });
    }

    @Test
    @DisplayName("cancellation aborts in the middle of the iterative count")
    void cancellationMidway() {
        final FileView view = view("#xini 1\n" + "x=${1}\n".repeat(5_000));
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 5;

        assertThatThrownBy(() -> count(view, cancellation))
                .isInstanceOf(CancelledException.class);
    }

    @Test
    @DisplayName("cancellation requested after item walking stops the secondary entry scan")
    void cancellationAfterItemWalkingStopsTheCount() {
        final FileView view = view("#xini 1\n" + "x=1\n".repeat(5_000));
        final ActiveItems active = ActiveItems.unconditional(XiniSymbols.of("test", "test", 25));
        final List<ItemWalk.Step> steps = ItemWalk.steps(view, active, Cancellation.NONE);
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() > 0;

        assertThatThrownBy(() -> ScriptForms.count(steps, view.syntax().text(), active, cancellation))
                .isInstanceOf(CancelledException.class);
        assertThat(polls.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("defined one-name computed values are not script forms")
    void symbolReferencesAreNoScriptForms() {
        final String source = """
                #xini 1
                #define MAX 64
                reference = ${MAX}
                expression = ${ MAX + 1 }
                fn f() = 1
                """;
        final ModelLoads.Load load = ModelLoads.load("app.xini", source);
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ActiveItems active = load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, file);
        final FileView view = Objects.requireNonNull(
                load.evaluator().get(XiniModelQueries.DOCUMENT, file).view(), "file view");
        final ScriptForms.Count forms = ScriptForms.count(ItemWalk.steps(view, active, Cancellation.NONE), source,
                active, Cancellation.NONE);

        assertAll(
                () -> assertThat(forms.count()).isEqualTo(2),
                () -> assertThat(forms.first()).isNotNull(),
                () -> assertThat(forms.first().start()).isEqualTo(source.indexOf("${ MAX + 1")));
    }

    @Test
    @DisplayName("script forms in taken branches count and forms in inactive branches do not")
    void countsOnlyActiveConditionalForms() {
        final String source = """
                #xini 1
                #if true
                active = ${ 1 }
                #else
                inactive = ${ 2 }
                fn hidden() = 3
                #endif
                """;
        final ModelLoads.Load load = ModelLoads.load("app.xini", source);
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ActiveItems active = load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, file);
        final FileView view = Objects.requireNonNull(
                load.evaluator().get(XiniModelQueries.DOCUMENT, file).view(), "file view");
        final ScriptForms.Count forms = ScriptForms.count(ItemWalk.steps(view, active, Cancellation.NONE), source,
                active, Cancellation.NONE);

        assertAll(
                () -> assertThat(forms.count()).isEqualTo(1),
                () -> assertThat(forms.first()).isNotNull(),
                () -> assertThat(forms.first().range().start()).isEqualTo(source.indexOf("${ 1 }")));
    }

    /**
     * Counts an unconditional syntax tree with pinned, authority-free symbols.
     *
     * @param view typed file view
     * @param cancellation cooperative token
     * @return count and first form
     */
    @NotNull
    private static ScriptForms.Count count(@NotNull final FileView view,
                                           @NotNull final Cancellation cancellation) {
        final ActiveItems active = ActiveItems.unconditional(XiniSymbols.of("test", "test", 25));
        return ScriptForms.count(ItemWalk.steps(view, active, cancellation), view.syntax().text(), active,
                cancellation);
    }

    /**
     * Parses XINI text and requires its total file view.
     *
     * @param text complete XINI source
     * @return typed file view
     */
    @NotNull
    private static FileView view(@NotNull final String text) {
        return Objects.requireNonNull(XiniDocument.parse("app.xini", text).view(), "file view");
    }
}
