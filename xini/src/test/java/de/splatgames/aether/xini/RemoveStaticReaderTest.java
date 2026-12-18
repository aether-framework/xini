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

import de.splatgames.aether.xini.edit.XiniEditResult;
import de.splatgames.aether.xini.exception.XiniWriteException;
import de.splatgames.aether.xini.live.ReloadOptions;
import de.splatgames.aether.xini.live.XiniReloadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests that a key which a running script reads through a static path cannot be removed, and that a key read only
 * through {@code get} can.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class RemoveStaticReaderTest {

    /**
     * Header of a file that asks to run its scripts.
     */
    private static final String ALLOW = "#xini 1\n#scripts allow\n";

    /**
     * A key {@code a}, a computed key {@code b} that reads it statically and one that reads it by name.
     */
    private static final String TEXT = ALLOW + "[s]\na: int = 1\nb: int = ${ self.a + 1 }\n"
            + "c: long = ${ match root.get(\"s.a\") { Some(Value::Int(v)) => v, _ => 7L } }\n";

    @Test
    @DisplayName("remove of a statically read key is refused with XINI4011 and changes nothing")
    void directRemove() {
        final XiniConfig config = load(TEXT);
        assertThat(config.getInt("s.b")).isEqualTo(2);

        final XiniWriteException refused = assertThrows(XiniWriteException.class, () -> config.remove("s.a"));

        assertAll(
                () -> assertThat(refused.code()).isEqualTo("XINI4011"),
                () -> assertThat(refused.render()).contains("`s.a` cannot be removed: `s.b` reads it"),
                () -> assertThat(config.has("s.a")).isTrue(),
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(config.getInt("s.b")).isEqualTo(2));
    }

    @Test
    @DisplayName("tryRemove-like use inside tryEdit reports XINI4011 and leaves the state")
    void editRemove() {
        final XiniConfig config = load(TEXT);

        final XiniEditResult result = config.tryEdit(tx -> tx.remove("s.a"));

        assertAll(
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.render()).contains("XINI4011"),
                () -> assertThat(config.has("s.a")).isTrue(),
                () -> assertThat(config.getInt("s.b")).isEqualTo(2));
    }

    @Test
    @DisplayName("edit applies nothing of a transaction that removes a statically read key")
    void transactionIsAtomic() {
        final XiniConfig config = load(TEXT);

        assertThrows(XiniWriteException.class, () -> config.edit(tx -> {
            tx.set("s.a", 5);
            tx.remove("s.a");
        }));

        assertAll(
                () -> assertThat(config.getInt("s.a")).isEqualTo(1),
                () -> assertThat(config.getInt("s.b")).isEqualTo(2));
    }

    @Test
    @DisplayName("a computed key that reads a key statically is itself protected")
    void computedReaderTarget() {
        final XiniConfig config = load(ALLOW + "[s]\na: int = 1\nb: int = ${ self.a + 1 }\n"
                + "c: int = ${ self.b + 1 }\n");

        final XiniWriteException refused = assertThrows(XiniWriteException.class, () -> config.remove("s.b"));

        assertThat(refused.code()).isEqualTo("XINI4011");
    }

    @Test
    @DisplayName("a key read only through get can be removed and the reader sees it absent")
    void dynamicReadIsAllowed() {
        final XiniConfig config = load(ALLOW + "[s]\na: int = 1\n"
                + "c: long = ${ match root.get(\"s.a\") { Some(Value::Int(v)) => v, _ => 7L } }\n");
        assertThat(config.getLong("s.c")).isEqualTo(1L);

        config.remove("s.a");

        assertThat(config.getLong("s.c")).isEqualTo(7L);
    }

    @Test
    @DisplayName("a file that denies scripts has no static readers")
    void deniedFile() {
        final XiniConfig config = Xini.loader().scripts(ScriptMode.DENY).load(XiniSource.text("app.xini", TEXT));

        config.remove("s.a");

        assertThat(config.has("s.a")).isFalse();
    }

    @Test
    @DisplayName("a removal made before a reload is dropped with XINI4011 when the new files read the key")
    void replayedRemoval() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini",
                ALLOW + "[s]\na: int = 1\nb: int = ${ 5 }\n");
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).load(XiniSource.memory(files, "app.xini"));
        config.remove("s.a");
        files.put("app.xini", TEXT);

        final XiniReloadResult result = config.tryReload(ReloadOptions.defaults().keepPending());

        assertAll(
                () -> assertThat(result.render()).contains("XINI4011"),
                () -> assertThat(config.has("s.a")).isTrue(),
                () -> assertThat(config.getInt("s.b")).isEqualTo(2));
    }

    @Test
    @DisplayName("every code of the runtime and the removal is explained")
    void codesAreExplained() {
        assertAll(
                () -> assertThat(Xini.explain("XINI3002")).isNotNull().startsWith("# XINI3002"),
                () -> assertThat(Xini.explain("XINI3007")).isNotNull().startsWith("# XINI3007"),
                () -> assertThat(Xini.explain("XINI3011")).isNotNull().startsWith("# XINI3011"),
                () -> assertThat(Xini.explain("XINI3022")).isNotNull().startsWith("# XINI3022"),
                () -> assertThat(Xini.explain("XINI4011")).isNotNull().startsWith("# XINI4011"));
    }

    /**
     * Loads a text that asks to run its scripts, with a loader that grants it.
     *
     * @param text file text
     * @return the configuration
     */
    @NotNull
    private static XiniConfig load(@NotNull final String text) {
        return Xini.loader().scripts(ScriptMode.ALLOW).load(XiniSource.text("app.xini", text));
    }
}
