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

package de.splatgames.aether.xini.lsp.completion;

import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionKind;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.concurrent.TimeUnit;

import static de.splatgames.aether.xini.lsp.completion.XiniCompletionTest.ROOT;
import static de.splatgames.aether.xini.lsp.completion.XiniCompletionTest.complete;
import static de.splatgames.aether.xini.lsp.completion.XiniCompletionTest.labels;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies which units completion offers behind a number.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class UnitItemsTest {

    /**
     * The head of a file with a quantity type.
     */
    private static final String TICKS = "#xini 1\nunit Ticks: long { t = 1, sec = 20t, minute = 60sec }\n";

    @ParameterizedTest
    @ValueSource(strings = {"a: Ticks = 5<|>", "a: Ticks = 5 <|>", "a: Ticks = 5m<|>", "a: Ticks = 5 m<|>in",
            "a: Ticks? = 5<|>", "a: Ticks = -5<|>", "secret a: Ticks = 5<|>",
            "[s]\na: Ticks = 5<|>\nb = 1", "local a: Ticks = 5<|>"})
    @DisplayName("a quantity type offers its units in the order of their declaration")
    void quantity(@NotNull final String lines) {
        final CompletionList list = complete(TICKS + lines + "\n");
        assertThat(list.items()).extracting(CompletionItem::label).containsExactly("t", "sec", "minute");
        assertThat(list.items()).extracting(CompletionItem::detail).containsExactly("1 t", "20 t", "1200 t");
        assertThat(list.items()).extracting(CompletionItem::kind).containsOnly(CompletionKind.UNIT);
    }

    @Test
    @DisplayName("a duration and a size offer the units of the language with their worth")
    void builtIn() {
        final CompletionList duration = complete("#xini 1\na: duration = 5m<|>\n");
        assertThat(duration.items()).extracting(CompletionItem::label)
                .containsExactly("h", "min", "s", "ms", "us", "ns");
        assertThat(duration.items()).extracting(CompletionItem::detail).containsExactly("60 min", "60 s", "1000 ms",
                "1000 us", "1000 ns", "1 ns");
        assertThat(duration.range().length()).isEqualTo(1);
        assertThat(labels("#xini 1\na: size = 5<|>\n")).contains("B", "KiB", "MB");
    }

    @Test
    @DisplayName("a size offers kB as the kilobyte and marks KB, which warns, as discouraged")
    void decimalKilobyte() {
        final CompletionList size = complete("#xini 1\na: size = 5<|>\n");
        assertThat(size.items()).extracting(CompletionItem::label)
                .containsExactly("PiB", "PB", "TiB", "TB", "GiB", "GB", "MiB", "MB", "KiB", "kB", "KB", "B");
        assertThat(size.items()).filteredOn(item -> item.label().equals("KB"))
                .singleElement().satisfies(item -> {
                    assertThat(item.detail()).isEqualTo("1000 bytes; write kB or KiB");
                    assertThat(item.deprecated()).isTrue();
                });
        assertThat(size.items()).filteredOn(item -> item.label().equals("kB"))
                .singleElement().satisfies(item -> {
                    assertThat(item.detail()).isEqualTo("1000 B");
                    assertThat(item.deprecated()).isFalse();
                });
        assertThat(size.items()).filteredOn(CompletionItem::deprecated).hasSize(1);
    }

    @Test
    @DisplayName("the type can come from an included file")
    void included() {
        final MapFileLoader disk = new MapFileLoader().put("file:///w/base.xini", TICKS + "[s]\nwait: Ticks = 1t\n");
        assertThat(labels(ROOT, "#xini 1\n#include 'base.xini'\n[s]\nwait = 5<|>\n", disk))
                .containsExactly("t", "sec", "minute");
        assertThat(labels(ROOT, "#xini 1\n#include 'base.xini'\n[s]\nother = 5<|>\n", disk)).isEmpty();
    }

    @Test
    @DisplayName("a blank behind the number is replaced with the unit, because a literal holds none")
    void blank() {
        final CompletionList list = complete(TICKS + "a: Ticks = 5 <|>\n");
        assertThat(list.range().length()).isEqualTo(1);
        assertThat(list.items()).extracting(CompletionItem::insertText).containsExactly("t", "sec", "minute");
        assertThat(list.items()).extracting(CompletionItem::filterText).containsExactly(" t", " sec", " minute");
    }

    @ParameterizedTest
    @ValueSource(strings = {"a: size = -5<|>", "a: duration = 1h 5<|>",
            "a: Ticks = 1minute 5<|>"})
    @DisplayName("a number that no unit completes to a value offers nothing")
    void unfit(@NotNull final String line) {
        assertThat(labels(TICKS + line + "\n")).isEmpty();
    }

    @Test
    @DisplayName("behind a part of a compound only the units that may follow are offered")
    void descending() {
        assertThat(labels("#xini 1\na: duration = 1min5<|>\n")).containsExactly("s", "ms", "us", "ns");
    }

    @ParameterizedTest
    @ValueSource(strings = {"a = 5<|>", "a: int = 5<|>", "a: Missing = 5<|>", "a: List<Ticks> = 5<|>", "a = <|>"})
    @DisplayName("a value of a type without units offers nothing")
    void none(@NotNull final String line) {
        assertThat(labels(TICKS + line + "\n")).isEmpty();
    }
}
