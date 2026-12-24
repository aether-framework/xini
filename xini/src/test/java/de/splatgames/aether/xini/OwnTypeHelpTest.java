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

import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the help and the notes of messages about types of a file that have the name of a built-in type or the name
 * of a type of another file.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(60)
class OwnTypeHelpTest {

    /**
     * Loads a text and returns the rendered messages with their help and notes.
     *
     * @param mode how scripts run
     * @param text text of the file
     * @param files the included files by name
     * @return the messages as one text
     */
    @NotNull
    private static String messages(@NotNull final ScriptMode mode, @NotNull final String text,
                                   @NotNull final Map<String, String> files) {
        return Xini.loader().scripts(mode).files(XiniMemoryFiles.of(files))
                .tryLoad(XiniSource.text("root.xini", text)).diagnostics().stream()
                .map(diagnostic -> diagnostic.code() + " " + diagnostic.message() + "\n" + diagnostic.render())
                .collect(Collectors.joining("\n"));
    }

    @Test
    @DisplayName("an own type List that cannot stand at a key brings the path of the built-in type as help")
    void helpsToTheBuiltInTypeAtAKey() {
        final String text = "#xini 1.1\n#scripts %s\nscript { struct List { n: int } struct Map { n: int } }\n"
                + "[t]\na: List = [1]\nb: Map = {x = 1}\n";
        for (final ScriptMode mode : new ScriptMode[] {ScriptMode.DENY, ScriptMode.TEXT}) {
            final String shown = messages(mode, text.formatted(mode.name().toLowerCase()), Map.of());
            assertThat(shown).as(mode.name()).contains("XINI1100")
                    .contains("write `xini.prelude::List` for the built-in type")
                    .contains("write `xini.prelude::Map` for the built-in type");
        }
    }

    @Test
    @DisplayName("two types of one name from two files are told apart in a mismatch of XINI2301")
    void toldApartInAMismatch() {
        final Map<String, String> files = Map.of("m.xini", "#xini 1.1\n#scripts allow\n#module m\n"
                + "script { pub struct Box { n: int } pub fn make() -> Box = Box { n: 1 }; }\n");
        final String shown = messages(ScriptMode.ALLOW, "#xini 1.1\n#scripts allow\n#include 'm.xini'\n"
                + "script { struct Box { n: int } fn f(b: Box) -> int = 1; }\n[t]\nk: int = ${ f(m::make()) }\n",
                files);

        assertThat(shown).contains("XINI2301").contains("expected `Box`, but this is `Box`")
                .contains("the expected `Box` is declared in").contains("m.xini");
    }
}
