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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that a file with types of its own named like built-in types is saved by the store and loads again.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(60)
class OwnTypeStoreTest {

    @Test
    @DisplayName("edits of keys typed with an own List and with the path of the built-in one are saved and reload")
    void savesAndReloadsEdits() {
        final String text = "#xini 1.1\n#scripts allow\nunit List: long { li = 1 }\n[t]\na: List = 3li\n"
                + "b: xini.prelude::List<int> = [1]\nc: xini.prelude::Map<string, int> = {x = 1}\nn: int = 1\n";
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", text);
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).load(XiniSource.memory(files, "app.xini"));

        config.set("t.n", 2);
        config.set("t.b", List.of(1, 2, 3));
        config.save();
        final String saved = files.text("app.xini");
        config.reload();
        final XiniConfig again = Xini.loader().scripts(ScriptMode.ALLOW).load(XiniSource.memory(files, "app.xini"));

        assertAll(
                () -> assertThat(saved).isEqualTo(text.replace("n: int = 1", "n: int = 2")
                        .replace("[1]", "[1, 2, 3]")),
                () -> assertThat(config.getInt("t.n")).isEqualTo(2),
                () -> assertThat(again.getInt("t.n")).isEqualTo(2),
                () -> assertThat(again.getList("t.b", Integer.class)).containsExactly(1, 2, 3));
    }
}
