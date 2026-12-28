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
package de.splatgames.aether.xini;

import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the help of a script path that names a key like a reserved word.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class KeywordKeyHelpTest {

    /**
     * Creates the test.
     */
    KeywordKeyHelpTest() {
    }

    /**
     * A reference to a key named like a keyword is answered with the quoted form.
     */
    @Test
    void keywordKeyReferenceCarriesTheQuotedForm() {
        final XiniLoadResult result = Xini.loader().scripts(ScriptMode.ALLOW).tryLoad(XiniSource.text("k.xini",
                "#xini 1\n#scripts allow\n\"on\" = 1\nk = ${ self.on }\n"));
        final StringBuilder seen = new StringBuilder();
        for (final XiniDiagnostic diagnostic : result.diagnostics()) {
            seen.append(diagnostic.code()).append(' ').append(diagnostic.message()).append(" | ")
                    .append(diagnostic.help()).append('\n');
        }
        assertThat(seen.toString()).as(seen.toString()).contains("write self.\"on\"");
    }

    /**
     * Every script word used as a path segment is answered with the quoted form, whichever diagnostic reports it.
     */
    @Test
    void everyScriptWordAfterADotIsAnsweredWithTheQuotedForm() {
        for (final String path
                : new String[]{"self.on", "self.type", "self.in", "root.db.use", "root.a.on", "self.match"}) {
            final int dot = path.lastIndexOf('.');
            final XiniLoadResult result = Xini.loader().scripts(ScriptMode.ALLOW)
                    .tryLoad(XiniSource.text("k.xini", "#xini 1\n#scripts allow\nk = ${ " + path + " }\n"));
            assertThat(result.diagnostics()).as(path).extracting(XiniDiagnostic::help)
                    .contains("write " + path.substring(0, dot) + ".\"" + path.substring(dot + 1) + "\"");
            assertThat(result.render()).as(path)
                    .contains("write " + path.substring(0, dot) + ".\"" + path.substring(dot + 1) + "\"");
        }
    }

    /**
     * A nested receiver path is named in full, and a path that is not plain gets the generic help.
     */
    @Test
    void nestedReceiverPathIsNamedInFull() {
        assertThat(helpFor("self.s.on")).isEqualTo("write self.s.\"on\"");
        assertThat(helpFor("root.s.on")).isEqualTo("write root.s.\"on\"");
        assertThat(helpFor("self.\"s\".on"))
                .isEqualTo("write a different name, or a quoted segment for a key");
    }

    /**
     * Loads a file whose key references the given path and returns the help of the reserved-word diagnostic.
     *
     * @param path script path ending in a reserved word
     * @return help text of the first XINI2105 diagnostic
     */
    @org.jetbrains.annotations.NotNull
    private static String helpFor(@org.jetbrains.annotations.NotNull final String path) {
        final XiniLoadResult result = Xini.loader().scripts(ScriptMode.ALLOW).tryLoad(XiniSource.text("k.xini",
                "#xini 1\n#scripts allow\n[s]\n\"on\" = 1\n[]\nk = ${ " + path + " }\n"));
        return result.diagnostics().stream().filter(d -> d.code().equals("XINI2105")).findFirst()
                .orElseThrow(() -> new AssertionError(result.render())).help();
    }
}
