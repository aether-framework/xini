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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the skeletons that are offered beside a word that begins a construct. The mark {@code <|>} in a text is the
 * caret, and {@code $} marks the line break of a case.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class SkeletonItemsTest {

    @ParameterizedTest
    @CsvSource(delimiter = ';', quoteCharacter = '~', value = {
            "fn f() {$    <|>$}; for; for … in … { }; for | in  {$    $}",
            "fn f() {$    wh<|>$}; while; while … { }; while | {$    $}",
            "fn f() {$    <|>$}; if; if … { }; if | {$    $}",
            "fn f() {$    <|>$}; match; match … { }; match | {$    $}",
            "<|>; fn; fn name() -> type { }; fn |() ->  {$    $}",
            "<|>; struct; struct name { }; struct | {$    $}",
            "<|>; enum; enum name { }; enum | {$    $}",
            "<|>; impl; impl type { }; impl | {$    $}",
            "struct S { a: int }$impl S {$    <|>$}; fn; fn name(self) -> type { }; fn |(self) ->  {$    $}"})
    void skeleton(@NotNull final String body, @NotNull final String word, @NotNull final String label,
                  @NotNull final String written) {
        final List<CompletionItem> items = XiniCompletionTest.complete(script(body)).items();
        final List<String> labels = items.stream().map(CompletionItem::label).toList();

        assertThat(labels).contains(word, label);
        assertThat(labels.indexOf(label)).isEqualTo(labels.indexOf(word) + 1);
        final CompletionItem item = items.get(labels.indexOf(label));
        @NotNull final String expected = written.replace("$", "\n");
        assertThat(item.insertText()).isEqualTo(expected.replace("|", ""));
        assertThat(item.caret()).isEqualTo(expected.indexOf('|'));
        assertThat(item.filterText()).isEqualTo(word);
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', quoteCharacter = '~', value = {
            "enum D { A, B(int), C { x: int } }$fn f(d: D) {$    <|>$}; match d {$    D::A => |,$"
                    + "    D::B(..) => todo(),$    D::C { .. } => todo(),$}",
            "fn f(d: int?) {$    <|>$}; match d {$    Some(value) => |,$    None => todo(),$}",
            "fn f(d: Result<int, string>) {$    <|>$}; match d {$    Ok(value) => |,$    Err(error) => todo(),$}"})
    void arms(@NotNull final String body, @NotNull final String written) {
        final CompletionItem item = XiniCompletionTest.item(XiniCompletionTest.complete(script(body)), "match d { … }");
        @NotNull final String expected = written.replace("$", "\n");

        assertThat(item.insertText()).isEqualTo(expected.replace("|", ""));
        assertThat(item.caret()).isEqualTo(expected.indexOf('|'));
        assertThat(item.filterText()).isEqualTo("match");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "fn f() {$    <|> x$}",
            "fn f() {$    let a = <|>$}"})
    void noSkeleton(@NotNull final String body) {
        assertThat(XiniCompletionTest.labels(script(body))).noneMatch(label -> label.endsWith("{ }"));
    }

    /**
     * Puts the lines of a case into a script block.
     *
     * @param body the lines, divided by {@code $}
     * @return the text of the file
     */
    @NotNull
    private static String script(@NotNull final String body) {
        return "#xini 1\n#scripts allow\n\nscript {\n" + body.replace("$", "\n") + "\n}\n";
    }
}
