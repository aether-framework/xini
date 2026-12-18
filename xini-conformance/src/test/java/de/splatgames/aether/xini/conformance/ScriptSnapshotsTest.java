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

package de.splatgames.aether.xini.conformance;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the four script snapshot kinds on small literal inputs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptSnapshotsTest {

    /**
     * A file with one data key, one computed key and one function.
     */
    private static final String SCRIPTED = """
            #xini 1
            #scripts allow
            [app]
            port: int = 8080
            sum = ${ 1 + 2 }
            script {
                fn twice(x: int) -> int = x * 2;
            }
            """;

    @Test
    @DisplayName("tokens list kind, position and escaped text of every token")
    void tokensListEveryToken() {
        assertThat(ScriptSnapshots.tokens("a = 1\n")).isEqualTo("""
                KEY_TEXT 1:1 "a"
                WHITESPACE 1:2 "\\u{0020}"
                EQUALS 1:3 "="
                WHITESPACE 1:4 "\\u{0020}"
                BARE_VALUE 1:5 "1"
                NEWLINE 1:6 "\\u{000A}"
                EOF 2:1 ""
                """);
    }

    @Test
    @DisplayName("empty input has only the end token and the missing-marker row")
    void emptyInput() {
        assertThat(ScriptSnapshots.tokens("")).isEqualTo("EOF 1:1 \"\"\n");
        assertThat(ScriptSnapshots.diagnostics(ScriptLoad.single(""))).isEqualTo("warning XINI0005 1:1\n");
        assertThat(ScriptSnapshots.types(ScriptLoad.single(""))).isEmpty();
    }

    @Test
    @DisplayName("the tree of a script region is structured")
    void treeIsStructured() {
        assertThat(ScriptSnapshots.tree("")).isEqualTo("FILE@0..0\n  EOF@0..0 \"\"\n");
        assertThat(ScriptSnapshots.tree(SCRIPTED)).startsWith("FILE@0..111\n")
                .contains("\n      COMPUTED_VALUE@52..63\n        SCRIPT_OPEN@52..54 \"${\"\n")
                .contains("\n    SCRIPT_BLOCK@63..111\n      KW_SCRIPT@63..69 \"script\"\n")
                .contains("\n        FN_DECL@72..109\n");
    }

    @Test
    @DisplayName("types name type and form of every key")
    void typesNameTypeAndForm() {
        assertThat(ScriptSnapshots.types(ScriptLoad.single(SCRIPTED))).isEqualTo("""
                app.port = int data declared
                app.sum = int computed runs
                """);
    }

    @Test
    @DisplayName("a secret key shows its type and mark, never its value")
    void typesNeverShowSecrets() {
        final String types = ScriptSnapshots.types(ScriptLoad.single("""
                #xini 1
                [db]
                secret password = HUSH-value
                """));

        assertThat(types).isEqualTo("""
                db.password = string data secret
                """).doesNotContain("HUSH");
    }

    @Test
    @DisplayName("diagnostics are sorted rows of severity, code and position")
    void diagnosticsAreRows() {
        assertThat(ScriptSnapshots.diagnostics(ScriptLoad.single("""
                #xini 1
                #scripts allow
                a: int = ${ "text" }
                """))).isEqualTo("""
                error XINI2301 3:13
                """);
    }

    @Test
    @DisplayName("the rendered snapshot of a secret key never prints its source line")
    void renderedMasksSecrets() {
        final String plain = "#xini 1\n#scripts allow\npw: int = ${ \"HUSH-x\" }\n";
        final String secret = plain.replace("pw:", "secret pw:");

        assertThat(ScriptSnapshots.hasErrors(ScriptLoad.single(plain))).isTrue();
        assertThat(ScriptSnapshots.hasErrors(ScriptLoad.single(secret))).isTrue();
        assertThat(ScriptSnapshots.rendered(ScriptLoad.single(plain))).contains("HUSH-x");
        assertThat(ScriptSnapshots.rendered(ScriptLoad.single(secret))).contains("XINI2301").doesNotContain("HUSH");
    }
}
