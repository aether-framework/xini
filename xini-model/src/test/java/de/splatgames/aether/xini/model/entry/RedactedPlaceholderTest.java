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

package de.splatgames.aether.xini.model.entry;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the placeholder an export writes for a redacted value never loads as a value.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class RedactedPlaceholderTest {

    /**
     * The placeholder has one fixed spelling.
     */
    @Test
    @DisplayName("the placeholder is spelled <redacted>")
    void spelling() {
        assertThat(LiteralClassifier.REDACTED).isEqualTo("<redacted>");
    }

    /**
     * The placeholder is refused under every declared type and without one, and nothing else is reported.
     *
     * @param line the key line
     */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "secret token = <redacted>",
            "token = <redacted>",
            "secret port: int = <redacted>",
            "secret token: string = <redacted>",
            "secret names: List<string> = <redacted>",
            "secret pairs: Map<string, int> = <redacted>",
            "secret flag: bool? = <redacted>"})
    @DisplayName("a XINI file refuses the bare placeholder with its own error and no other")
    void refused(@NotNull final String line) {
        final List<Diagnostic> diagnostics = diagnostics("app.xini", "#xini 1\n" + line + "\n");

        assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id()).containsExactly("XINI1033");
        final int start = "#xini 1\n".length() + line.indexOf("<redacted>");
        assertThat(diagnostics.getFirst().anchorSpan().start()).isEqualTo(start);
        assertThat(diagnostics.getFirst().anchorSpan().end()).isEqualTo(start + 10);
    }

    /**
     * Quoted, the same characters are ordinary text.
     */
    @Test
    @DisplayName("a quoted placeholder spelling is text")
    void quotedIsText() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "#xini 1\nsecret token = \"<redacted>\"\n");

        assertThat(codes(load)).isEmpty();
        assertThat(entryText(load, "token")).isEqualTo("***");
    }

    /**
     * Text that only contains the spelling is ordinary bare text.
     */
    @Test
    @DisplayName("bare text that only contains the spelling is text")
    void longerTextIsText() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "#xini 1\nnote = <redacted> later\n");

        assertThat(codes(load)).isEmpty();
        assertThat(entryText(load, "note")).isEqualTo("<redacted> later");
    }

    /**
     * A file read at INI level reads the spelling as a string, as every INI value.
     */
    @Test
    @DisplayName("a file read at INI level reads the spelling as text")
    void iniLevelIsText() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "[db]\npassword = <redacted>\n");

        assertThat(codes(load)).isEmpty();
        assertThat(entryText(load, "db.password")).isEqualTo("<redacted>");
    }

    /**
     * Collects the model diagnostics of one file.
     *
     * @param name the file name
     * @param text the file text
     * @return the diagnostics
     */
    @NotNull
    private static List<Diagnostic> diagnostics(@NotNull final String name, @NotNull final String text) {
        final ModelLoads.Load load = ModelLoads.load(name, text);
        return List.copyOf(load.evaluator().accumulated(XiniModelQueries.MODEL_CHECK, load.key(),
                Accumulator.DIAGNOSTICS));
    }

    /**
     * Collects the codes of the model diagnostics of one load.
     *
     * @param load the load
     * @return the codes
     */
    @NotNull
    private static List<String> codes(@NotNull final ModelLoads.Load load) {
        return load.evaluator().accumulated(XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS)
                .stream().map(diagnostic -> diagnostic.code().id()).toList();
    }

    /**
     * Returns the text view of one resolved key.
     *
     * @param load the load
     * @param path the dotted key path
     * @return the text view
     */
    @NotNull
    private static String entryText(@NotNull final ModelLoads.Load load, @NotNull final String path) {
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final ResolvedEntry entry = snapshot.find(XiniPath.parse(path));
        assertThat(entry).isNotNull();
        final XiniValue value = entry.value();
        assertThat(value).isNotNull();
        return value.text();
    }
}
