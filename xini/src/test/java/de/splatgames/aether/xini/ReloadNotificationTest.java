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

import de.splatgames.aether.xini.event.XiniChange;
import de.splatgames.aether.xini.live.XiniReloadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests what listeners learn about a reload.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class ReloadNotificationTest {

    @Test
    @DisplayName("a reload is one event with every changed key, and only listeners of those keys hear it")
    void notifiesOnce() {
        final XiniMemoryFiles files = XiniMemoryFiles.create()
                .put("app.xini", "#xini 1\na = 1\nb = 1\n[s]\nk = 1\n");
        final XiniConfig config = Xini.load(XiniSource.memory(files, "app.xini"));
        config.set("b", 5);
        final List<XiniChange> all = new ArrayList<>();
        final List<XiniChange> section = new ArrayList<>();
        config.onChange(all::add);
        config.onChange("s", section::add);
        files.put("app.xini", "#xini 1\na = 2\nb = 1\nc = 1\n[s]\nk = 1\n");

        config.reload();

        assertAll(
                () -> assertThat(all).hasSize(1),
                () -> assertThat(section).isEmpty(),
                () -> assertThat(all.getFirst().cause()).isEqualTo(XiniChange.Cause.RELOAD),
                () -> assertThat(all.getFirst().changedPaths()).extracting(Object::toString)
                        .containsExactly("a", "b", "c"),
                () -> assertThat(all.getFirst().previous().getInt("b")).isEqualTo(5),
                () -> assertThat(all.getFirst().current().getInt("b")).isEqualTo(1),
                () -> assertThat(all.getFirst().previous().has("c")).isFalse());
    }

    @Test
    @DisplayName("a listener may change the configuration, and a failed reload is no event")
    void writesFromAListener() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", "#xini 1\na = 1\nb = 1\n");
        final XiniConfig config = Xini.load(XiniSource.memory(files, "app.xini"));
        final List<XiniChange.Cause> causes = new ArrayList<>();
        config.onChange(change -> {
            causes.add(change.cause());
            if (change.cause() == XiniChange.Cause.RELOAD) {
                config.set("b", change.current().getInt("a") + 10);
            }
        });
        files.put("app.xini", "#xini 1\na = 2\nb = 1\n");

        config.reload();
        files.put("app.xini", "#xini 1\na = \"\n");
        final XiniReloadResult failed = config.tryReload();

        assertAll(
                () -> assertThat(failed.hasErrors()).isTrue(),
                () -> assertThat(causes).hasSize(2).first().isEqualTo(XiniChange.Cause.RELOAD),
                () -> assertThat(config.getInt("b")).isEqualTo(12),
                () -> assertThat(config.hasUnsavedChanges()).isTrue());
    }
}
