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

package de.splatgames.aether.xini.model.internal.secret;

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies source-range facts used to mask secret values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SecretRangesTest {

    @Test
    @DisplayName("a secret range starts behind the delimiter and includes a trailing comment")
    void coversTheValueLineFromAfterTheDelimiter() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "#xini 1\nsecret password = \"marker\" ; note\n");
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root()));
        final Span range = entries.maskedRanges().getFirst();

        assertAll(
                () -> assertThat(entries.maskedRanges()).hasSize(1),
                () -> assertThat(range.start()).isEqualTo(25),
                () -> assertThat(range.end()).isEqualTo(41),
                () -> assertThat(entries.maskedRangesComplete()).isTrue());
    }

    @Test
    @DisplayName("a secret value in an inactive branch is masked in its rendered source line")
    void masksInactiveBranchSourceLine() {
        final String source = "#xini 1\n#if false\nsecret password = \"MARKER\"\n#endif\n";
        final ModelLoads.Load load = ModelLoads.load("app.xini", source);
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root()));
        final StringBuilder masked = new StringBuilder(source);
        for (final Span range : entries.maskedRanges()) {
            for (int offset = range.start(); offset < range.end(); offset++) {
                masked.setCharAt(offset, '*');
            }
        }
        final String renderedLine = masked.substring(masked.indexOf("secret"), masked.indexOf("\n#endif"));

        assertAll(
                () -> assertThat(entries.declarations()).isEmpty(),
                () -> assertThat(entries.inactive()).hasSize(1),
                () -> assertThat(entries.maskedRanges()).hasSize(1),
                () -> assertThat(renderedLine).isEqualTo("secret password =*********"),
                () -> assertThat(renderedLine).doesNotContain("MARK"));
    }

    @Test
    @DisplayName("a local unreadable key stays masked by its own secret section")
    void localUnreadableKeyKeepsOwnSectionMask() {
        final String source = "#xini 1\nsecret [s]\nlocal a..b = \"hunter2\"\n";
        final ModelLoads.Load load = ModelLoads.load("app.xini", source);
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root()));
        final int valueStart = source.indexOf("hunter2");

        assertThat(entries.maskedRanges()).anySatisfy(range -> {
            assertThat(range.start()).isLessThanOrEqualTo(valueStart);
            assertThat(range.end()).isGreaterThanOrEqualTo(valueStart + "hunter2".length());
        });
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the body of a secret function and of a check in a secret section is masked to its end")
    @ValueSource(strings = {
        "secret fn f() -> string = \"MARKER\"",
        "secret fn f() -> string {\n  let a = \"MARKER\";\n  a\n}",
        "secret fn f() -> string = \"MARKER\" +",
        "secret fn f() -> string = g(\"MARKER\"",
        "#if false\nsecret fn f() -> string = \"MARKER\"\n#endif",
        "secret [s]\nfn f() -> string = \"MARKER\"",
        "secret [s]\ncheck c = \"MARKER\" == \"\"",
        "secret [s]\n[s.t]\nfn f() -> string = \"MARKER\"",
        "secret [s]\nk = 1\n[s]\nfn f() -> string = \"MARKER\"",
        "secret f = 1\nfn f() -> string = \"MARKER\""})
    void masksSecretScripts(@NotNull final String text) {
        final String source = "#xini 1\n#scripts allow\n" + text + "\nopen = 1\n";
        final FileEntries entries = entries(source);
        final StringBuilder shown = new StringBuilder(source);
        for (final Span range : entries.maskedRanges().reversed()) {
            shown.delete(range.start(), range.end());
        }

        assertThat(entries.maskedRangesComplete()).isTrue();
        assertThat(shown.toString()).doesNotContain("MARK").contains("#scripts allow");
    }

    @Test
    @DisplayName("a function without a secret keeps its source, and the name of a secret one stays visible")
    void masksNoOtherScript() {
        final String source = "#xini 1\n#scripts allow\nsecret fn f() -> int = 1\nfn g() -> int = 2\n"
                + "check c = 3 == 3\nscript { const X: int = 4; }\n";

        assertThat(entries(source).maskedRanges()).singleElement().satisfies(range -> {
            assertThat(source.substring(range.start(), range.end())).contains("1").doesNotContain("\n");
            assertThat(source.substring(0, range.start())).endsWith("secret fn f");
        });
    }

    /**
     * Reads the entries of one file.
     *
     * @param source text of the file
     * @return its entries
     */
    @NotNull
    private static FileEntries entries(@NotNull final String source) {
        final ModelLoads.Load load = ModelLoads.load("app.xini", source);
        return load.evaluator().get(XiniModelQueries.FILE_ENTRIES, new FileKey(load.key(), load.key().root()));
    }

    @Test
    @DisplayName("a file without secret modifiers has no masking ranges")
    void omitsRangeScanningOutputWhenNoSecretCanOccur() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "#xini 1\na = 1\nb = [2, 3]\n");
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root()));

        assertAll(
                () -> assertThat(entries.maskedRanges()).isEmpty(),
                () -> assertThat(entries.maskedRangesComplete()).isTrue());
    }
}
