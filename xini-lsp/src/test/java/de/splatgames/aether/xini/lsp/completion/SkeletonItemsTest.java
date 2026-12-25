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
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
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
            "fn f() {$    <|>$}; for; for … in … { }; for | in  {$        $    }",
            "fn f() {$    wh<|>$}; while; while … { }; while | {$        $    }",
            "fn f() {$    <|>$}; if; if … { }; if | {$        $    }",
            "fn f() {$    <|>$}; match; match … { }; match | {$        $    }",
            "<|>; fn; fn name() -> type { }; fn |() ->  {$    $}",
            "~    <|>~; struct; struct name { }; struct | {$        $    }",
            "<|>; enum; enum name { }; enum | {$    $}",
            "<|>; impl; impl type { }; impl | {$    $}",
            "struct S { a: int }$impl S {$    <|>$}; fn; fn name(self) -> type { }; fn |(self) ->  {$        $    }"})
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
            "enum D { A, B(int, int), C { x: int } }$fn f(d: D) {$    <|>$}; match d {$        D::A => |,$"
                    + "        D::B(_, _) => todo(),$        D::C { .. } => todo(),$    }",
            "fn f(d: int?) {$    <|>$}; match d {$        Some(value) => |,$        None => todo(),$    }",
            "fn f(d: Result<int, string>) {$    <|>$}; match d {$        Ok(value) => |,$"
                    + "        Err(error) => todo(),$    }"})
    void arms(@NotNull final String body, @NotNull final String written) {
        final CompletionItem item = XiniCompletionTest.item(XiniCompletionTest.complete(script(body)), "match d { … }");
        @NotNull final String expected = written.replace("$", "\n");

        assertThat(item.insertText()).isEqualTo(expected.replace("|", ""));
        assertThat(item.caret()).isEqualTo(expected.indexOf('|'));
        assertThat(item.filterText()).isEqualTo("match");
    }

    @ParameterizedTest(name = "[{index}] {1}")
    @CsvSource(delimiter = ';', quoteCharacter = '~', value = {
            "fn f() {$    <|>$}; for … in … { }; for  in  {; for i in 0..3 {",
            "fn f() {$    if true {$        <|>$    }$}; for … in … { }; for  in  {; for i in 0..3 {",
            "fn f() {$    <|>$}; while … { }; while  {; while false {",
            "fn f() {$    if true {$        <|>$    }$}; while … { }; while  {; while false {",
            "fn f() {$    <|>$}; if … { }; if  {; if false {",
            "fn f() {$    if true {$        <|>$    }$}; if … { }; if  {; if false {",
            "fn f(n: int) {$    <|>$}; match … { }; match  {; match n { _ => (),",
            "fn f(n: int) {$    if true {$        <|>$    }$}; match … { }; match  {; match n { _ => (),",
            "<|>; fn name() -> type { }; fn () ->  {; fn g() -> int {",
            "~    <|>~; fn name() -> type { }; fn () ->  {; fn g() -> int {",
            "<|>; struct name { }; struct  {; struct S {",
            "~    <|>~; struct name { }; struct  {; struct S {",
            "<|>; enum name { }; enum  {; enum E {",
            "~    <|>~; enum name { }; enum  {; enum E {",
            "struct S { a: int }$<|>; impl type { }; impl  {; impl S {",
            "struct S { a: int }$    <|>; impl type { }; impl  {; impl S {",
            "struct S { a: int }$impl S {$    <|>$}; fn name(self) -> type { }; fn (self) ->  {; fn g(self) -> int {",
            "enum D { A, B(int, int), C { x: int } }$fn f(d: D) {$    <|>$}; match d { … }; => ,; => (),",
            "enum D { A, B(int, int), C { x: int } }$fn f(d: D) {$    if true {$        <|>$    }$}; match d { … };"
                    + " => ,; => (),",
            "fn f(d: int?) {$    <|>$}; match d { … }; => ,; => (),",
            "fn f(d: Result<int, string>) {$    <|>$}; match d { … }; => ,; => (),"})
    void parses(@NotNull final String body, @NotNull final String label, @NotNull final String gap,
                @NotNull final String filled) {
        final String marked = script(body);
        final int caret = marked.indexOf("<|>");
        final CompletionItem item = XiniCompletionTest.item(XiniCompletionTest.complete(marked), label);
        final String written = item.insertText();
        assertThat(written).contains(gap);
        final String text = marked.substring(0, caret) + written.replace(gap, filled) + marked.substring(caret + 3);

        try (XiniAnalysis open = XiniAnalysis.open(XiniCompletionTest.ROOT, text)) {
            assertThat(open.analysis().diagnostics(open.file(), Cancellation.NONE))
                    .extracting(found -> String.valueOf(found.diagnostic().code()))
                    .noneMatch(code -> code.contains("XINI21"));
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', quoteCharacter = '~', value = {
            "fn f() {$\t<|>$}$fn g() {$\tif true {$\t\tdebug(1)$\t}$}; if … { }; if  {$\t\t$\t}",
            "fn g() {$  if true {$    debug(1)$  }$}$fn f() {$  <|>$}; if … { }; if  {$    $  }"})
    void indentOfTheDocument(@NotNull final String body, @NotNull final String label, @NotNull final String written) {
        final CompletionItem item = XiniCompletionTest.item(XiniCompletionTest.complete(
                script(body.replace("\\t", "\t"))), label);

        assertThat(item.insertText()).isEqualTo(written.replace("$", "\n").replace("\\t", "\t"));
    }

    @Test
    void lineEndOfTheDocument() {
        final CompletionItem item = XiniCompletionTest.item(XiniCompletionTest.complete(
                script("fn f() {$    <|>$}").replace("\n", "\r\n")), "while … { }");

        assertThat(item.insertText()).isEqualTo("while  {\r\n        \r\n    }");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "fn f() {$    <|> x$}",
            "fn f() {$    let a = <|>$}",
            "fn<|>${$}",
            "struct<|>$$    {$}",
            "enum<|>${$}",
            "impl<|>${$}",
            "fn f() {$    for<|>$    {$    }$}",
            "fn f() {$    while<|>$    {$    }$}",
            "fn f() {$    if<|>$    {$    }$}",
            "fn f(d: int?) {$    match<|>$    {$    }$}",
            "fn f() {$    let a = 1; <|>a$}"})
    void noSkeleton(@NotNull final String body) {
        assertThat(XiniCompletionTest.labels(script(body))).noneMatch(label -> label.endsWith("{ }")
                || label.endsWith("{ … }"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "fn f() {$    if true { } else <|>$}",
            "fn f() {$    if true { } else i<|>$}",
            "fn f() {$    let a = if true { 1 } else <|>$}",
            "fn f() {$    if true { } else$    <|>$}"})
    void onlyIfBehindElse(@NotNull final String body) {
        assertThat(XiniCompletionTest.labels(script(body))).containsExactly("if", "if … { }");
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
