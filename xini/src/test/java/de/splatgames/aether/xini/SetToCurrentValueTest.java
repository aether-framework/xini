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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests that a set to the value a key already has is a no-op.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SetToCurrentValueTest {

    @Test
    @DisplayName("a key without equals sign set to its own value stays byte for byte")
    void keyWithoutEqualsSign() {
        final String text = "[s]\nflag\n";
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("a.ini", text);
        final XiniConfig config = Xini.load(XiniSource.memory(files, "a.ini"));
        final List<Object> events = new ArrayList<>();
        config.onChange(events::add);

        config.set("s.flag", config.entry("s.flag").value());
        config.set("s.flag", "");
        config.save();

        assertAll(
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(events).isEmpty(),
                () -> assertThat(files.text("a.ini")).isEqualTo(text),
                () -> assertThat(files.writeCount("a.ini")).isZero());
    }

    @Test
    @DisplayName("an empty value set to itself records nothing")
    void emptyValue() {
        final XiniConfig config = load("[s]\nk =\n");

        config.set("s.k", "");

        assertThat(config.hasUnsavedChanges()).isFalse();
    }

    @Test
    @DisplayName("a typed int key set to its value records nothing and fires no event")
    void typedInt() {
        final XiniConfig config = load("#xini 1\n[s]\nport: int = 8080\n");
        final List<Object> events = new ArrayList<>();
        config.onChange(events::add);

        config.set("s.port", 8080);
        config.set("s.port", config.entry("s.port").value());

        assertAll(
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(events).isEmpty());
    }

    @Test
    @DisplayName("a secret key set to its value records nothing and shows nothing")
    void secretKey() {
        final XiniConfig config = load("#xini 1\n[s]\nsecret pw = \"hunter2\"\n");
        final List<String> seen = new ArrayList<>();
        config.onChange(event -> seen.add(event.toString()));

        config.set("s.pw", "hunter2");

        assertAll(
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(seen).isEmpty());
    }

    @Test
    @DisplayName("a key with a pending change still records a set to the file value")
    void pendingKeepsBehaviour() {
        final XiniConfig config = load("[s]\nk = 1\n");
        config.set("s.k", "2");
        config.set("s.k", "1");

        assertThat(config.hasUnsavedChanges()).isFalse();
    }

    @Test
    @DisplayName("removing an absent key records nothing")
    void removeAbsent() {
        final XiniConfig config = load("[s]\nk = 1\n");
        final List<Object> events = new ArrayList<>();
        config.onChange(events::add);

        config.remove("s.missing");

        assertAll(
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(events).isEmpty());
    }

    @NotNull
    private static XiniConfig load(@NotNull final String text) {
        return Xini.load(XiniSource.text("a.ini", text));
    }
}
