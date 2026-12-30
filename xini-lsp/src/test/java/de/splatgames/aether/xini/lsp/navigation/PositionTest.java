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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspHover;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentPositionParams;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniServer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that ranges are UTF-16 offsets when non-ASCII and astral characters precede the site.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class PositionTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * A key with a BMP and an astral character, declared twice; the keys span [8,12) and [17,21).
     */
    private static final String TEXT = "#xini 1\nké𝓁 = 1\nké𝓁 = 2\n";

    @Test
    @DisplayName("hover and definition ranges count UTF-16 code units")
    void rangesAreUtf16() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, TEXT)) {
            final Hover hover = fixture.analysis().hover(new FilePosition(fixture.file(), 24), Cancellation.none());
            assertThat(hover).isNotNull();
            assertThat(hover.range()).isEqualTo(TextRange.of(24, 25));
            assertThat(hover.contents().value()).startsWith("```xini\nké𝓁\n```\n\n---\n\n**Value:** `2`\n\n"
                    + "**Type:** `int`\n");
            final Hover key = fixture.analysis().hover(new FilePosition(fixture.file(), 20), Cancellation.none());
            assertThat(key).isNotNull();
            assertThat(key.range()).isEqualTo(TextRange.of(17, 21));
            final List<NavigationTarget> targets = fixture.analysis().definition(
                    new FilePosition(fixture.file(), 19), Cancellation.none());
            assertThat(targets).hasSize(1);
            assertThat(targets.getFirst().focusRange()).isEqualTo(TextRange.of(8, 12));
        }
    }

    @Test
    @DisplayName("the server reports the UTF-16 column")
    void serverReportsUtf16Column() {
        try (LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(30))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(ROOT, "xini", TEXT);
            final LspHover hover = LspHover.CODEC.decode(client.request("textDocument/hover",
                    LspTextDocumentPositionParams.CODEC.encode(new LspTextDocumentPositionParams(
                            new LspTextDocumentIdentifier(ROOT), new LspPosition(2, 7)))));
            assertThat(hover.range()).isEqualTo(new LspRange(new LspPosition(2, 7), new LspPosition(2, 8)));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }
}
