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

import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspDiagnostic;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.xini.lsp.XiniServer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that the editor knows the types that scripts declare when it checks the annotation of a key.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class DeclaredTypesInEditorTest {

    /**
     * The address of the module.
     */
    private static final String LIBRARY = "file:///w/lib.xini";

    /**
     * The address of the file that uses it.
     */
    private static final String URI = "file:///w/a.xini";

    /**
     * Checks one annotation. The last line of the file has a hint, because the server sends nothing for a clean file.
     *
     * @param version the version of the language
     * @param body the file behind its header, with a {@code |} for every line end
     * @param code the code of the error, or nothing
     */
    @ParameterizedTest(name = "{0}: {1}")
    @DisplayName("a declared type is known as the type of a key")
    @CsvSource({"1, 'script { enum Own { Fast, Slow } }|a: Own = Fast', ",
            "1.1, 'script { enum Own { Fast, Slow } }|a: Own = Fast', ",
            "1.1, 'a: app.lib::Mode = Fast', ",
            "1.1, 'script { use app.lib::Mode; }|a: Mode = Fast', ",
            "1.1, 'script { use app.lib::Mode; }|a: List<Mode> = []', ",
            "1.1, 'script { use app.lib::Mode; }|a: Mod = Fast', XINI1100",
            "1, 'a: app.lib::Mode = Fast', XINI1100"})
    void known(@NotNull final String version, @NotNull final String body,
               @Nullable final String code) {
        try (LspTestClient client = start("Fast, Slow")) {
            client.open(URI, "xini", "#xini " + version + "\n#scripts allow\n#include 'lib.xini'\n"
                    + body.replace('|', '\n') + "\nlast = ${ let unused = 1; 2 }\n");

            assertThat(client.awaitDiagnostics(URI).diagnostics()).filteredOn(shown -> Integer.valueOf(1)
                            .equals(shown.severity())).extracting(LspDiagnostic::code)
                    .isEqualTo(code == null ? List.of() : List.of(code));
        }
    }

    /**
     * Changes the module while the file that uses it stays open.
     */
    @Test
    @DisplayName("a type that changes in the module changes for the file that uses it")
    void follows() {
        final String text = "#xini 1.1\n#scripts allow\n#include 'lib.xini'\na: app.lib::Mode = Fast\n";
        try (LspTestClient client = start("Quick, Slow")) {
            client.open(URI, "xini", text);
            assertThat(client.awaitDiagnostics(URI).diagnostics()).isNotEmpty();
            client.change(LIBRARY, List.of(new LspContentChange(null, library("Fast, Slow"))));
            client.change(URI, List.of(new LspContentChange(null, text + "b = 1\n")));

            boolean clean = false;
            for (int round = 0; round < 3 && !clean; round++) {
                clean = client.awaitDiagnostics(URI).diagnostics().isEmpty();
            }
            assertThat(clean).isTrue();
        }
    }

    /**
     * Starts a server that has the module open.
     *
     * @param names the names of the type
     * @return the client
     */
    @NotNull
    private static LspTestClient start(@NotNull final String names) {
        final LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(20));
        client.initialize(ClientCapabilityPresets.vscodeLike());
        client.open(LIBRARY, "xini", library(names));
        return client;
    }

    /**
     * Writes the module.
     *
     * @param names the names of the type
     * @return its text
     */
    @NotNull
    private static String library(@NotNull final String names) {
        return "#xini 1\n#module app.lib\n#scripts allow\nscript {\n    pub enum Mode { " + names + " }\n}\n";
    }
}
