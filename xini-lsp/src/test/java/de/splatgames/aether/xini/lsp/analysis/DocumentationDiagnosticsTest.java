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
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the editor shows the findings of the documentation check and offers the change of a broken link.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class DocumentationDiagnosticsTest {

    /**
     * Document URI of every fixture.
     */
    private static final String URI = "file:///w/own.xini";

    /**
     * A file whose doc comment links to a key with a typo.
     */
    private static final String TYPO = "#xini 1.1\n[server]\n/// See [server.prot].\nport = 8080\n";

    /**
     * Proves that a broken link is shown at its place with its message.
     */
    @Test
    @DisplayName("a broken link of a doc comment is shown")
    void showsABrokenLink() {
        assertThat(findings(TYPO)).containsExactly("XINI0120 [server.prot]: unresolved link `server.prot`");
    }

    /**
     * Proves that the close name of a broken link is offered as a quick fix that replaces the target.
     */
    @Test
    @DisplayName("a broken link with a close name has the quick fix to it")
    void offersTheCloseName() {
        try (XiniAnalysis fixture = XiniAnalysis.open(URI, TYPO, XiniLanguageFeatures.create(),
                new MapFileLoader())) {
            final List<CodeAction> actions = fixture.analysis().codeActions(
                    CodeActionRequest.of(fixture.file(), TextRange.of(0, TYPO.length()))
                            .withOnly(Set.of(CodeActionKind.QUICK_FIX)), Cancellation.NONE);
            assertThat(actions).extracting(CodeAction::title).contains("Change to 'server.port'");
        }
    }

    /**
     * Proves that a doc comment of script code without a target is shown, and nothing when the file has an error.
     */
    @Test
    @DisplayName("a script doc comment without a target is shown, and no doc finding beside an error")
    void showsScriptDocsAndSkipsBrokenFiles() {
        assertThat(findings("#xini 1.1\n#scripts allow\nscript {\n    pub fn f(a: int) -> int {\n"
                + "        /// Nothing.\n        a * 2\n    }\n}\n"))
                .containsExactly("XINI0103 /// Nothing.: this doc comment in script code documents nothing");
        assertThat(findings(TYPO + "[broken\n")).noneMatch(finding -> finding.startsWith("XINI0120"));
    }

    @Test
    @DisplayName("the doc comments of a standard library module are not the file's to answer for")
    void leavesTheStandardLibraryUnchecked() {
        // the doc comments of the module show a port 8080
        assertThat(findings("#xini 1.1\n#include 'xini:checks'\nsecret port = 8080\n")).isEmpty();
    }

    /**
     * Returns the findings of the documentation check for one open file.
     *
     * @param text the file
     * @return code, marked text and message of each finding of the check
     */
    @NotNull
    private static List<String> findings(@NotNull final String text) {
        try (XiniAnalysis fixture = XiniAnalysis.open(URI, text, XiniLanguageFeatures.create(),
                new MapFileLoader())) {
            return fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE).stream()
                    .filter(item -> String.valueOf(item.diagnostic().code()).matches("XINI01[0-2]\\d"))
                    .map(item -> item.diagnostic().code() + " " + text.substring(item.range().start(),
                            item.range().end()) + ": " + item.diagnostic().message().toPlainString())
                    .toList();
        }
    }
}
