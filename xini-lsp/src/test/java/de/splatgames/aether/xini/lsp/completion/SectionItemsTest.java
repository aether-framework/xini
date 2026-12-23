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
import org.junit.jupiter.params.provider.CsvSource;

import java.util.concurrent.TimeUnit;

import static de.splatgames.aether.xini.lsp.completion.XiniCompletionTest.ROOT;
import static de.splatgames.aether.xini.lsp.completion.XiniCompletionTest.complete;
import static de.splatgames.aether.xini.lsp.completion.XiniCompletionTest.item;
import static de.splatgames.aether.xini.lsp.completion.XiniCompletionTest.labels;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies which sections completion offers in a header.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class SectionItemsTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "[<>|server,server.tls,world,Client,server.tls.keys",
            "[<>]|server,server.tls,world,Client,server.tls.keys",
            "[se<>|server,server.tls,world,Client,server.tls.keys",
            "[server.<>|tls,tls.keys",
            "[server.t<>]|tls,tls.keys",
            "[server.tls.<>|keys",
            "[<>.tls]|server,world,Client",
            "[se<>rver.tls]|server,world,Client",
            "secret [server.<>|tls,tls.keys",
            "[world.<>]|''",
            "[nothing.<>]|''"})
    @DisplayName("a header offers the sections by their path below what is written, those that the file writes last")
    void sections(@NotNull final String line, @NotNull final String expected) {
        final MapFileLoader disk = new MapFileLoader().put("file:///w/base.xini",
                "#xini 1\n[server.tls]\nc = 1\n[world]\nw = 1\n");
        final String marked = "#xini 1\n#include 'base.xini'\n[server.tls.keys]\na = 1\n[Client]\nb = 1\n"
                + line.replace("<>", "<|>") + "\nafter = 1\n";
        assertThat(String.join(",", labels(ROOT, marked, disk))).isEqualTo(expected);
    }

    @Test
    @DisplayName("the header at the caret does not offer itself")
    void itself() {
        assertThat(labels("#xini 1\n[server.new<|>]\nk = 1\n[server.old]\nk = 1\n")).containsExactly("old");
        assertThat(labels("#xini 1\n[server<|>]\nk = 1\n")).isEmpty();
    }

    @Test
    @DisplayName("an item replaces the word and names the other file that declares the section")
    void edit() {
        final MapFileLoader disk = new MapFileLoader()
                .put("file:///w/base.xini", "#xini 1\n#include 'deep.xini'\n[a]\nk = 1\n")
                .put("file:///w/deep.xini", "#xini 1\n[a]\nk = 1\n[b.c]\nk = 1\n");
        final CompletionList list = complete(ROOT, "#xini 1\n#include 'base.xini'\n[own]\nk = 1\n[xy<|>z]\n", disk);
        assertThat(list.items()).extracting(CompletionItem::label).containsExactly("a", "b", "b.c", "own");
        assertThat(list.items()).extracting(CompletionItem::detail)
                .containsExactly("in base.xini", null, "in deep.xini", null);
        assertThat(list.items()).extracting(CompletionItem::kind).containsOnly(CompletionKind.MODULE);
        assertThat(list.range().length()).isEqualTo(3);
    }

    @Test
    @DisplayName("a name that is no plain word is quoted")
    void quoted() {
        assertThat(labels("#xini 1\n['a b'.\"c.d\"]\nk = 1\n[<|>]\n"))
                .containsExactly("\"a b\"", "\"a b\".\"c.d\"");
    }

    @Test
    @DisplayName("a final section of another file is not offered, nor what lies below it")
    void sealed() {
        final MapFileLoader disk = new MapFileLoader().put("file:///w/base.xini",
                "#xini 1\nfinal [fixed]\nk = 1\n[fixed.sub]\nk = 1\n[free]\nk = 1\n");
        assertThat(labels(ROOT, "#xini 1\n#include 'base.xini'\n[<|>]\n", disk)).containsExactly("free");
        assertThat(labels("#xini 1\nfinal [fixed]\nk = 1\n[<|>]\n")).containsExactly("fixed");
    }

    @Test
    @DisplayName("a section of a branch that is not taken is not offered")
    void inactive() {
        final CompletionList list = complete("#xini 1\n#if false\n[off]\nk = 1\n#endif\n[on]\nk = 1\n[<|>]\n");
        assertThat(item(list, "on").detail()).isNull();
        assertThat(list.items()).hasSize(1);
    }
}
