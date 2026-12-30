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

import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that messages write the path of a built-in type where its name means a type of the file.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(60)
class OwnTypeMessagesTest {

    /**
     * Loads a text and returns the rendered messages.
     *
     * @param text text of the file
     * @return the messages as one text
     */
    @NotNull
    private static String messages(@NotNull final String text) {
        return Xini.loader().scripts(ScriptMode.ALLOW).tryLoad(XiniSource.text("root.xini", text)).diagnostics()
                .stream().map(diagnostic -> diagnostic.code() + " " + diagnostic.message())
                .collect(Collectors.joining("\n"));
    }

    @Test
    @DisplayName("a wrong value of a key names the built-in list by its path beside an own List, and only there")
    void keyMismatch() {
        assertThat(messages("""
                #xini 1.1
                unit List: long { n = 1 }
                [t]
                a: xini.prelude::List<int> = yes
                b: Map<string, xini.prelude::List<int>?> = yes
                """))
                .contains("xini.prelude::List<int>")
                .contains("Map<string, xini.prelude::List<int>?>")
                .doesNotContain("xini.prelude::Map");
        assertThat(messages("#xini 1.1\n[t]\na: List<int> = yes\n"))
                .contains("List<int>").doesNotContain("xini.prelude");
        assertThat(messages("#xini 1\n[t]\na: List<int> = yes\n"))
                .contains("List<int>").doesNotContain("xini.prelude");
    }

    @Test
    @DisplayName("a script message names the built-in list by its path beside an own List, and only there")
    void scriptMismatch() {
        assertThat(messages("""
                #xini 1.1
                #scripts allow
                script {
                    struct List { n: int }
                    fn f() -> List = [1];
                }
                """)).contains("xini.prelude::List<int>");
        assertThat(messages("""
                #xini 1.1
                #scripts allow
                script {
                    struct Other { n: int }
                    fn f() -> Other = [1];
                }
                """)).contains("List<int>").doesNotContain("xini.prelude");
    }

    @Test
    @DisplayName("type_name() keeps the plain name")
    void typeNameStays() {
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).load(XiniSource.text("root.xini", """
                #xini 1.1
                #scripts allow
                script { struct List { n: int } }
                [t]
                a = ${[1].type_name()}
                """));

        assertThat(config.getString("t.a")).isEqualTo("List<int>");
    }
}
