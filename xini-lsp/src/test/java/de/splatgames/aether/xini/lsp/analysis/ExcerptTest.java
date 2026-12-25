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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.load.XiniDocument;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests which lines {@link Excerpt} leaves out and how it moves places.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class ExcerptTest {

    /**
     * The first lines of the files.
     */
    @NotNull
    private static final String HEAD = "#xini 1.1\n[data]\n";

    @Test
    @DisplayName("keys that nothing names are left out, and places move with them")
    void places() {
        final String text = HEAD + plain("a") + "x: Wight = 5\n" + plain("b") + "y = 1 ; note\n";
        final Excerpt part = excerpt(text, List.of(), Set.of());

        assertThat(part.text()).isEqualTo(HEAD + "x: Wight = 5\ny = 1 ; note\n");
        assertThat(part.place(3)).isEqualTo(3);
        assertThat(part.place(text.indexOf("Wight"))).isEqualTo(part.text().indexOf("Wight"));
        assertThat(part.place(text.indexOf("note"))).isEqualTo(part.text().indexOf("note"));
        assertThat(part.original(part.text().indexOf("Wight"))).isEqualTo(text.indexOf("Wight"));
        assertThat(part.original(part.text().indexOf("note"))).isEqualTo(text.indexOf("note"));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the shorter text keeps what stands above the first token")
    @ValueSource(strings = {"; a comment\n", "#!/usr/bin/env xini\n", "\n"})
    void front(@NotNull final String front) {
        final String text = front + HEAD + plain("a") + "x: Wight = 5\n";

        assertThat(excerpt(text, List.of(), Set.of()).text()).isEqualTo(front + HEAD + "x: Wight = 5\n");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a line that may matter to another place stays")
    @ValueSource(strings = {
            "secret z = 1", "z: Wight = 1", "z = ${ 1 }", "z = \"${ 1 }\"", "z = 5kg", "z = 1 ; note", "z = word",
            "used = 1", "other = 1", "z = [", "a.b = 1"})
    void stays(@NotNull final String line) {
        final String text = HEAD + plain("a") + line + "\n[end]\nw = ${ data.used }\n";

        assertThat(excerpt(text, List.of("other"), Set.of()).text()).contains("\n" + line + "\n");
    }

    @Test
    @DisplayName("documentation goes with its key and never to the next one")
    void documentation() {
        final String text = HEAD + plain("a") + "/// One.\n  /// Two.\nz = 1\nx: Wight = 5\n";
        final Excerpt part = excerpt(text, List.of(), Set.of());

        assertThat(part.text()).isEqualTo(HEAD + "x: Wight = 5\n");
        assertThat(part.place(text.indexOf("Wight"))).isEqualTo(part.text().indexOf("Wight"));
        assertThat(part.original(part.text().indexOf("Wight"))).isEqualTo(text.indexOf("Wight"));
        assertThat(excerpt(text, List.of(), Set.of(text.indexOf("Two"))).text())
                .isEqualTo(HEAD + "/// One.\n  /// Two.\nz = 1\nx: Wight = 5\n");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a key stays when its documentation stands above other comments")
    @ValueSource(strings = {"/// One.\n; note\n", "/// One.\n\n", "/// One.\n; note\n/// Two.\n"})
    void separateDocumentation(@NotNull final String above) {
        final String text = HEAD + plain("a") + above + "z = 1\nx: Wight = 5\n";

        assertThat(excerpt(text, List.of(), Set.of()).text()).isEqualTo(HEAD + above + "z = 1\nx: Wight = 5\n");
    }

    @Test
    @DisplayName("the line of a message stays")
    void message() {
        final String text = HEAD + plain("a") + "z = 1\n";

        assertThat(excerpt(text, List.of(), Set.of(text.indexOf("z = 1"))).text()).isEqualTo(HEAD + "z = 1\n");
    }

    @Test
    @DisplayName("a short file and one with an escaped character stay whole")
    void whole() {
        final String text = HEAD + plain("a");

        assertThat(Excerpt.of(XiniDocument.parse("a.xini", HEAD + "z = 1\n").syntax().root(), List.of(), Set.of()))
                .isNull();
        assertThat(Excerpt.of(XiniDocument.parse("a.xini", text).syntax().root(), List.of("\"\\u{61}1\""), Set.of()))
                .isNull();
    }

    @Test
    @DisplayName("a change that a missing line may have to do with is not moved")
    void edits() {
        final String text = HEAD + plain("a") + "x: Wight = 5\n";
        final XiniDocument document = XiniDocument.parse("a.xini", text);
        final Excerpt part = excerpt(text, List.of(), Set.of());
        final int place = text.indexOf("Wight");
        final int line = text.indexOf("a7 ");

        assertThat(part.edits(List.of(edit(document, place, place + 5, "int")))).singleElement()
                .satisfies(edit -> {
                    assertThat(edit.span().start()).isEqualTo(part.text().indexOf("Wight"));
                    assertThat(edit.span().end()).isEqualTo(part.text().indexOf("Wight") + 5);
                });
        assertThat(part.edits(List.of(edit(document, place, place + 5, "a7")))).isNull();
        assertThat(part.edits(List.of(edit(document, place, place, "\n[new]\n")))).isNull();
        assertThat(part.edits(List.of(edit(document, line, line + 1, "b")))).isNull();
    }

    /**
     * Writes many keys that nothing names.
     *
     * @param prefix the start of their names
     * @return their lines
     */
    @NotNull
    private static String plain(@NotNull final String prefix) {
        final StringBuilder lines = new StringBuilder();
        for (int key = 0; key < 250; key++) {
            final StringBuilder _ = lines.append(prefix).append(key).append(" : int = ").append(key).append('\n');
        }
        return lines.toString();
    }

    /**
     * Shortens a file.
     *
     * @param text its text
     * @param others the texts of the other files
     * @param messages the offsets of its messages
     * @return the shorter text
     */
    @NotNull
    private static Excerpt excerpt(@NotNull final String text, @NotNull final List<String> others,
                                   @NotNull final Set<Integer> messages) {
        return Objects.requireNonNull(Excerpt.of(XiniDocument.parse("a.xini", text).syntax().root(), others,
                messages));
    }

    /**
     * Creates an edit.
     *
     * @param document the document
     * @param start the start of what it replaces
     * @param end the end of what it replaces
     * @param text the new text
     * @return the edit
     */
    @NotNull
    private static TextEdit edit(@NotNull final XiniDocument document, final int start, final int end,
                                 @NotNull final String text) {
        return TextEdit.replace(Span.of(document.unit().id(), start, end), text);
    }
}
