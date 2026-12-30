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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies which warnings an editor shows as grey or struck through text, and what text that is.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class DiagnosticTagsTest {

    /**
     * Document URI of every fixture.
     */
    private static final String URI = "file:///w/tags.xini";

    @Test
    @DisplayName("a final that says nothing is grey")
    void redundantFinal() {
        assertThat(marked("#xini 1.1\n#scripts allow\nfinal a = ${ 1 }\n", DiagnosticTag.UNNECESSARY))
                .containsExactly("XINI2808 final");
    }

    @Test
    @DisplayName("a match arm that never runs is grey")
    void unreachableArm() {
        assertThat(marked("#xini 1.1\n#scripts allow\na = ${ match 1 { _ => 1, 2 => 3 } }\n",
                DiagnosticTag.UNNECESSARY)).containsExactly("XINI2402 2");
    }

    @Test
    @DisplayName("the read of a deprecated key is struck through")
    void deprecatedRead() {
        assertThat(marked("#xini 1\n#scripts allow\nlocal deprecated(\"old\") k: int = 4\nv: int = ${ self.k }\n",
                DiagnosticTag.DEPRECATED)).containsExactly("XINI1312 self.k");
    }

    @Test
    @DisplayName("the override of a deprecated key and a second include of the same file are marked")
    void includes() {
        final String text = "#xini 1\n#include 'base.xini'\n#include 'base.xini'\nk = 2\n";
        final MapFileLoader disk = new MapFileLoader().put("file:///w/base.xini",
                "#xini 1\ndeprecated(\"old\") k = 1\n");
        try (XiniAnalysis fixture = XiniAnalysis.open(URI, text,
                XiniLanguageFeatures.create(), disk)) {
            assertThat(marked(fixture, text, DiagnosticTag.DEPRECATED)).containsExactly("XINI1312 k");
            assertThat(marked(fixture, text, DiagnosticTag.UNNECESSARY)).containsExactly("XINI1411 'base.xini'");
        }
    }

    /**
     * Returns the diagnostics of a file that carry a tag.
     *
     * @param text text of the file
     * @param tag the tag
     * @return the code of each and the text it marks
     */
    @NotNull
    private static List<String> marked(@NotNull final String text, @NotNull final DiagnosticTag tag) {
        try (XiniAnalysis fixture = XiniAnalysis.open(URI, text)) {
            return marked(fixture, text, tag);
        }
    }

    /**
     * Returns the diagnostics of an open file that carry a tag.
     *
     * @param fixture the open file
     * @param text its text
     * @param tag the tag
     * @return the code of each and the text it marks
     */
    @NotNull
    private static List<String> marked(@NotNull final XiniAnalysis fixture, @NotNull final String text,
                                       @NotNull final DiagnosticTag tag) {
        final List<String> marked = new ArrayList<>();
        for (final FileDiagnostic item : fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE)) {
            if (item.diagnostic().tags().contains(tag)) {
                marked.add(Objects.requireNonNull(item.diagnostic().code()).id() + " "
                        + text.substring(item.range().start(), item.range().end()));
            }
        }
        return marked;
    }
}
