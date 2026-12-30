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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionKind;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static de.splatgames.aether.xini.lsp.completion.XiniCompletionTest.ROOT;
import static de.splatgames.aether.xini.lsp.completion.XiniCompletionTest.complete;
import static de.splatgames.aether.xini.lsp.completion.XiniCompletionTest.documentation;
import static de.splatgames.aether.xini.lsp.completion.XiniCompletionTest.item;
import static de.splatgames.aether.xini.lsp.completion.XiniCompletionTest.labels;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies which keys completion offers at the start of a line, in which order and with which text.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class KeyItemsTest {

    /**
     * Address of the included file.
     */
    private static final String BASE = "file:///w/base.xini";

    /**
     * An included file with keys in every kind of place.
     */
    private static final String KEYS = """
            #xini 1
            top = 1
            deep.one = 1
            [server]
            port: u16 = 80
            Host = 'a'
            tls.cert = 'c'
            tls.key.file = 'k'
            [server.log]
            level = 'info'
            """;

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "<>|deep,top",
            "to<>|deep,top",
            "server.<>|Host,port,tls",
            "server.log.<>|level",
            "deep.<>|one",
            "[server];<>|Host,port,tls",
            "[server];po<>|Host,port,tls",
            "[server];po<>rt = 1|Host,port,tls",
            "[server];port = 1;<>|Host,tls",
            "[server];<>;port = 1|Host,tls",
            "[server];port = 1;<>;[world];Host = 1|Host,tls",
            "[server];tls.<>|cert,key",
            "[server];tls.key.<>|file",
            "[server];tls.cert = 1;tls.<>|key",
            "[server.tls];<>|cert,key",
            "[server.log];<>|level",
            "[world];<>|''"})
    @DisplayName("a key line offers the keys of the same section that the included files have and this file has not")
    void included(@NotNull final String lines, @NotNull final String expected) {
        assertThat(String.join(",", keys(lines))).isEqualTo(expected);
    }

    @Test
    @DisplayName("the keys come before the modifiers, behind override those of the included files only")
    void order() {
        final MapFileLoader disk = new MapFileLoader().put(BASE, KEYS);
        final String head = "#xini 1\n#include 'base.xini'\n#if false\nzero = 1\n#else\n";
        assertThat(labels(ROOT, head + "<|>\n#endif\n", disk)).containsExactly("zero", "deep", "top", "read-only",
                "volatile", "secret", "final", "open", "override", "deprecated", "required", "local");
        assertThat(labels(ROOT, head + "read-only <|>\n#endif\n", disk)).startsWith("zero", "deep", "top", "volatile");
        assertThat(labels(ROOT, head + "override <|>\n#endif\n", disk)).startsWith("deep", "top", "read-only");
        assertThat(labels(ROOT, head + "override t<|>\n#endif\n", disk)).startsWith("deep", "top", "read-only");
    }

    @Test
    @DisplayName("an item says the type of the key and the file that declares it")
    void details() {
        final MapFileLoader disk = new MapFileLoader()
                .put(BASE, "#xini 1\n#include 'deep.xini'\n#scripts allow\nport = 81\nsecret pass = 'x'\n"
                        + "secret code: string = 'x'\nrequired name: string\nopen calc = ${ 1 }\n"
                        + "deprecated old = true\nmany: Map<string, int> = { a = 1 }\n")
                .put("file:///w/deep.xini", "#xini 1\nport: u16 = 80\nlow = 1.5\npath.a = 1\n");
        final CompletionList list = complete(ROOT, "#xini 1\n#include 'base.xini'\n<|>\n", disk);
        assertThat(item(list, "port").detail()).isEqualTo("u16 in base.xini");
        assertThat(item(list, "pass").detail()).isEqualTo("secret string in base.xini");
        assertThat(item(list, "code").detail()).isEqualTo("secret string in base.xini");
        assertThat(item(list, "name").detail()).isEqualTo("required string in base.xini");
        assertThat(item(list, "calc").detail()).isEqualTo("script in base.xini");
        assertThat(item(list, "many").detail()).isEqualTo("Map<string, int> in base.xini");
        assertThat(item(list, "low").detail()).endsWith(" in deep.xini");
        assertThat(item(list, "path").detail()).isNull();
        assertThat(item(list, "path").kind()).isEqualTo(CompletionKind.MODULE);
        assertThat(item(list, "port").kind()).isEqualTo(CompletionKind.PROPERTY);
        assertThat(item(list, "old").deprecated()).isTrue();
        assertThat(item(list, "port").deprecated()).isFalse();
    }

    @Test
    @DisplayName("the override modifier is written where the language asks for it")
    void override() {
        final MapFileLoader disk = new MapFileLoader()
                .put(BASE, "#xini 1\n#scripts allow\nopen calc = ${ 1 }\nopen plain = 1\n");
        final String head = "#xini 1\n#include 'base.xini'\n";
        final CompletionList list = complete(ROOT, head + "<|>\n", disk);
        assertThat(item(list, "calc").insertText()).isEqualTo("override calc");
        assertThat(item(list, "calc").filterText()).isEqualTo("calc");
        assertThat(item(list, "plain").insertText()).isEqualTo("plain");
        assertThat(item(complete(ROOT, head + "override <|>\n", disk), "calc").insertText()).isEqualTo("calc");
        assertThat(item(complete(ROOT, head + "read-only c<|>\n", disk), "calc").insertText())
                .isEqualTo("override calc");
    }

    @Test
    @DisplayName("keys that this file may not set are not offered, and every offered key loads without an error")
    void settable() {
        final String base = """
                #xini 1
                #module base
                #scripts allow
                plain = 1
                final fixed = 1
                local own = 1
                closed = ${ 1 }
                open calc = ${ 1 }
                open(app) mine = ${ 1 }
                open(other) theirs = ${ 1 }
                open(other) data = 1
                required name: int
                secret pass = 1
                final [seal]
                k = 1
                [seal.sub]
                k = 1
                """;
        final MapFileLoader disk = new MapFileLoader().put(BASE, base);
        final String head = "#xini 1\n#module app\n#include 'base.xini'\n#scripts allow\nname = 1\n";
        final CompletionList list = complete(ROOT, head.replace("name = 1\n", "<|>\n"), disk);
        final List<CompletionItem> keys = list.items().subList(0, list.items().size() - 9);
        assertThat(keys).extracting(CompletionItem::label)
                .containsExactly("calc", "mine", "name", "pass", "plain");
        for (final CompletionItem key : keys) {
            final String own = key.label().equals("name") ? "" : key.insertText() + " = 1\n";
            assertThat(errors(head + own, disk)).as(key.label()).isEmpty();
        }
        for (final String refused : List.of("fixed", "closed", "theirs", "data")) {
            assertThat(errors(head + refused + " = 1\n", disk)).as(refused).isNotEmpty();
        }
        assertThat(keys("[seal];<>", base)).isEmpty();
        assertThat(keys("[seal.sub];<>", base)).isEmpty();
    }

    @Test
    @DisplayName("a nearer file decides about a key that a deeper file has too")
    void nearest() {
        final MapFileLoader disk = new MapFileLoader()
                .put(BASE, "#xini 1\n#include 'deep.xini'\nfinal a = 1\nlocal b = 1\n")
                .put("file:///w/deep.xini", "#xini 1\na = 1\nb = 1\n");
        final CompletionList list = complete(ROOT, "#xini 1\n#include 'base.xini'\n<|>\n", disk);
        assertThat(list.items().subList(0, list.items().size() - 9)).extracting(CompletionItem::label)
                .containsExactly("b");
        assertThat(item(list, "b").detail()).endsWith(" in deep.xini");
    }

    @Test
    @DisplayName("a key of a branch that is not taken is offered again")
    void otherBranch() {
        final CompletionList list = complete(
                "#xini 1\n[s]\n#if false\na: int = 1\nb = 1\n#else\nb = 2\n<|>\n#endif\n");
        assertThat(list.items().subList(0, list.items().size() - 9)).extracting(CompletionItem::label)
                .containsExactly("a");
        assertThat(item(list, "a").detail()).isEqualTo("int");
    }

    @ParameterizedTest
    @ValueSource(strings = {"#if false\nq = 1\n\n<|>\n#endif\n", "#if false\nq = 1\n\n; note\n<|>\n\n#endif\n",
            "#if false\nq = 1\n<|>\n\n#else\n#endif\n", "#if false\n#if true\n#endif\n<|>\n#endif\n"})
    @DisplayName("a blank line at the end of a branch that is not taken belongs to it")
    void blankEnd(@NotNull final String body) {
        final MapFileLoader disk = new MapFileLoader().put(BASE, KEYS);
        assertThat(labels(ROOT, "#xini 1\n#include 'base.xini'\n" + body, disk)).startsWith("read-only").hasSize(9);
    }

    @Test
    @DisplayName("a key that is no plain word is quoted")
    void quoted() {
        assertThat(keys("<>", "#xini 1\n'a b' = 1\n\"c.d\".e = 1\n")).containsExactly("\"a b\"", "\"c.d\"");
    }

    @Test
    @DisplayName("a file whose own dotted keys share a start offers the start")
    void ownStart() {
        final CompletionList list = complete("#xini 1\n[s]\ndb.host = 1\n<|>\n");
        assertThat(item(list, "db").kind()).isEqualTo(CompletionKind.MODULE);
        assertThat(labels("#xini 1\n[s]\ndb.host = 1\ndb.<|>\n")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"#include 'missing.xini'\n<|>\n", "#include 'a.xini'\n<|>\n", "[s\n<|>\n",
            "<|>", "[]\n<|>\n"})
    @DisplayName("a broken file still offers the modifiers")
    void broken(@NotNull final String text) {
        assertThat(labels("#xini 1\n" + text)).hasSize(9);
    }

    @Test
    @DisplayName("resolving a key gives its documentation, and nothing once it is gone")
    void resolved() {
        final MapFileLoader disk = new MapFileLoader()
                .put(BASE, "#xini 1.1\n[server]\n/// Port of the server.\nport: u16 = 80\nlist = [1, 2]\n");
        final String text = "#xini 1\n#include 'base.xini'\n[server]\n\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), disk)) {
            final CompletionList list = complete(fixture, text.length() - 1);
            final String port = item(list, "port").data();
            final String many = item(list, "list").data();
            assertThat(port).isNotNull();
            assertThat(many).isNotNull();
            assertThat(documentation(fixture, port)).contains("Port of the server.")
                    .startsWith("\\[server\\]\n\n```xini\nport: u16\n```");
            assertThat(documentation(fixture, many)).startsWith("\\[server\\]\n\n```xini\nlist\n```");
            fixture.update("#xini 1\n[server]\n\n", List.of());
            assertThat(documentation(fixture, port)).isEmpty();
        }
    }

    /**
     * Completes in a file that includes the file with keys.
     *
     * @param lines the lines below the include with a semicolon for each line break and {@code <>} for the caret
     * @return the labels of the items that are no modifier
     */
    @NotNull
    private static @Unmodifiable List<String> keys(@NotNull final String lines) {
        return keys(lines, KEYS);
    }

    /**
     * Completes in a file that includes another file.
     *
     * @param lines the lines below the include with a semicolon for each line break and {@code <>} for the caret
     * @param base the text of the included file
     * @return the labels of the items that are no modifier
     */
    @NotNull
    private static @Unmodifiable List<String> keys(@NotNull final String lines, @NotNull final String base) {
        final String marked = "#xini 1\n#include 'base.xini'\n"
                + lines.replace(";", "\n").replace("<>", "<|>") + "\n";
        return complete(ROOT, marked, new MapFileLoader().put(BASE, base)).items().stream()
                .filter(item -> item.kind() != CompletionKind.KEYWORD).map(CompletionItem::label).toList();
    }

    /**
     * Checks a file.
     *
     * @param text the text of the file
     * @param disk the other files
     * @return the messages of its errors
     */
    @NotNull
    private static @Unmodifiable List<String> errors(@NotNull final String text, @NotNull final MapFileLoader disk) {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), disk)) {
            return fixture.analysis().diagnostics(fixture.file(), Cancellation.none()).stream()
                    .filter(item -> item.diagnostic().severity() == Severity.ERROR)
                    .map(item -> item.diagnostic().message().toPlainString()).toList();
        }
    }
}
