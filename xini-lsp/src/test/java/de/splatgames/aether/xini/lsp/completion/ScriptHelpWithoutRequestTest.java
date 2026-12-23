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
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.signature.SignatureHelpTrigger;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks that help inside scripts does not depend on what a file asks for, because the editor never runs scripts.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ScriptHelpWithoutRequestTest {

    /**
     * The mark of the caret.
     */
    @NotNull
    private static final String CARET = "<|>";

    /**
     * A file without the line that asks, which is put in front.
     */
    @NotNull
    private static final String BODY = """
            port: int = 1
            script {
              /// Adds one.
              fn next(value: int) = value + 1;
            }
            """;

    @ParameterizedTest(name = "[{0}]")
    @ValueSource(strings = {"\n", "#scripts deny\n", "#scripts text\n"})
    @DisplayName("completion, signature help, hover and definition answer as in a file that asks to run its scripts")
    void sameAnswers(@NotNull final String request) {
        for (final String place : List.of("sum = ${ <|> }\n", "sum = ${ next(<|>) }\n", "sum = ${ ne<|>xt(port) }\n",
                "script { fn twice() = ne<|>xt(2); }\n")) {
            final Answers expected = Answers.of("#xini 1.1\n#scripts allow\n" + BODY + place);
            final Answers actual = Answers.of("#xini 1.1\n" + request + BODY + place);

            assertThat(expected.items()).as(place).isNotEmpty();
            assertThat(actual.items()).as(place).isEqualTo(expected.items());
            assertThat(actual.signatures()).as(place).isEqualTo(expected.signatures());
            assertThat(actual.hover()).as(place).isEqualTo(expected.hover());
            assertThat(actual.targets()).as(place).isEqualTo(expected.targets());
        }
    }

    @Test
    @DisplayName("a script item is documented in a file that does not ask to run its scripts")
    void documentation() {
        final String marked = "#xini 1.1\n" + BODY + "sum = ${ ne<|> }\n";
        final int offset = marked.indexOf(CARET);
        try (XiniAnalysis fixture = XiniAnalysis.open("file:///w/a.xini", marked.replace(CARET, ""),
                XiniLanguageFeatures.create(), new MapFileLoader())) {
            final CompletionItem item = XiniCompletionTest.item(
                    XiniCompletionTest.complete(fixture, offset), "next");

            assertThat(XiniCompletionTest.documentation(fixture, item.data())).contains("Adds one.");
        }
    }

    @Test
    @DisplayName("hover on the line that asks keeps saying what it asks for")
    void requestLine() {
        assertThat(Answers.of("#xini 1.1\n#scr<|>ipts deny\n" + BODY + "sum = ${ 1 }\n").hover()).contains("deny");
    }

    @Test
    @DisplayName("asking for help leaves what is reported as it was")
    void reportsUnchanged() {
        final String text = "#xini 1.1\n" + BODY + "sum = ${ next(true) }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open("file:///w/a.xini", text, XiniLanguageFeatures.create(),
                new MapFileLoader())) {
            final var before = fixture.analysis().diagnostics(fixture.file(), Cancellation.none());

            XiniCompletionTest.complete(fixture, text.indexOf("true"));

            assertThat(fixture.analysis().diagnostics(fixture.file(), Cancellation.none())).isEqualTo(before);
            assertThat(before).hasSize(1);
        }
    }

    /**
     * What the features answer at a caret.
     *
     * @param items the labels of the completion
     * @param signatures the signature help as text
     * @param hover the hover as text
     * @param targets how many places the definition has
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Answers(@NotNull List<String> items, @NotNull String signatures, @NotNull String hover,
                           @NotNull String targets) {

        /**
         * Asks at the mark of a text.
         *
         * @param marked the text with the mark
         * @return the answers
         */
        @NotNull
        private static Answers of(@NotNull final String marked) {
            final int offset = marked.indexOf(CARET);
            final String text = marked.replace(CARET, "");
            try (XiniAnalysis fixture = XiniAnalysis.open("file:///w/a.xini", text, XiniLanguageFeatures.create(),
                    new MapFileLoader())) {
                final FilePosition at = new FilePosition(fixture.file(), offset);
                final var help = fixture.analysis().signatureHelp(at, SignatureHelpTrigger.invoked(),
                        Cancellation.none());
                final var hover = fixture.analysis().hover(at, Cancellation.none());
                return new Answers(XiniCompletionTest.complete(fixture, offset).items().stream()
                        .map(CompletionItem::label).toList(),
                        help == null ? "" : help.signatures().getFirst().label(),
                        hover == null ? "" : hover.contents().value(),
                        String.valueOf(fixture.analysis().definition(at, Cancellation.none()).size()));
            }
        }
    }
}
