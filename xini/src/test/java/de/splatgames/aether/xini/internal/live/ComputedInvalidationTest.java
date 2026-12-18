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
package de.splatgames.aether.xini.internal.live;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.exception.XiniWriteException;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.live.ReloadOptions;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests that every computed read after {@code set}, {@code remove}, {@code edit}, {@code replaceScript},
 * {@code reset}, a save and a reload equals a fresh evaluation of the new state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class ComputedInvalidationTest {

    /**
     * Header of a file that asks to run its scripts.
     */
    private static final String ALLOW = "#xini 1\n#scripts allow\n";

    /**
     * A chain {@code c} reads {@code b} reads {@code a}, and an unrelated {@code d}.
     */
    private static final String CHAIN = ALLOW + "[s]\na: int = 1\nb: int = ${ self.a + 1 }\n"
            + "c: int = ${ self.b + 1 }\nd: int = ${ 5 }\n";

    @Test
    @DisplayName("a direct read after set sees the new input")
    void directRead() {
        final XiniConfig config = load(ALLOW + "[s]\na: int = 1\nb: int = ${ self.a + 1 }\n");
        assertThat(config.getInt("s.b")).isEqualTo(2);

        config.set("s.a", 10);

        assertThat(config.getInt("s.b")).isEqualTo(11);
    }

    @Test
    @DisplayName("set re-evaluates a chain c -> b -> a and keeps an unrelated key")
    void chainIsInvalidated() {
        final XiniConfig config = load(CHAIN);
        assertThat(config.getInt("s.c")).isEqualTo(3);
        assertThat(config.getInt("s.d")).isEqualTo(5);

        config.set("s.a", 10);

        assertAll(
                () -> assertThat(config.getInt("s.c")).isEqualTo(12),
                () -> assertThat(config.getInt("s.b")).isEqualTo(11),
                () -> assertThat(config.getInt("s.d")).isEqualTo(5),
                () -> assertThat(evaluations(config, "s.c")).isEqualTo(2L),
                () -> assertThat(evaluations(config, "s.d")).isEqualTo(1L));
    }

    @Test
    @DisplayName("a read through root.get sees a changed, an inserted and a removed key")
    void dynamicReads() {
        final XiniConfig config = load(ALLOW + "[s]\nx = 1\n[p]\n"
                + "r: long = ${ match root.get(\"s.x\") { Some(Value::Int(v)) => v, _ => 0L } }\n"
                + "n: boolean = ${ root.has(\"s.fresh\") }\n"
                + "g: long = ${ match root.get(\"s.fresh\") { Some(Value::Int(v)) => v, _ => 0L } }\n");
        assertThat(config.getLong("p.r")).isEqualTo(1L);
        assertThat(config.getBoolean("p.n")).isFalse();
        assertThat(config.getLong("p.g")).isZero();

        config.set("s.x", 7);
        config.set("s.fresh", 4);

        assertAll(
                () -> assertThat(config.getLong("p.r")).isEqualTo(7L),
                () -> assertThat(config.getBoolean("p.n")).isTrue(),
                () -> assertThat(config.getLong("p.g")).isEqualTo(4L));

        config.remove("s.fresh");

        assertAll(
                () -> assertThat(config.getBoolean("p.n")).isFalse(),
                () -> assertThat(config.getLong("p.g")).isZero());
    }

    @Test
    @DisplayName("a section listing sees an inserted and a removed key, also in a new section")
    void sectionListing() {
        final XiniConfig config = load(ALLOW + "[s]\nx = 1\ny = 2\n[p]\nk: int = ${ root.s.keys().len() }\n"
                + "deep: boolean = ${ root.has(\"s.inner.z\") }\n");
        assertThat(config.getInt("p.k")).isEqualTo(2);
        assertThat(config.getBoolean("p.deep")).isFalse();

        config.set("s.z", 3);
        config.set("s.inner.z", 1);

        assertAll(
                () -> assertThat(config.getInt("p.k")).isEqualTo(3),
                () -> assertThat(config.getBoolean("p.deep")).isTrue());

        config.remove("s.x");

        assertThat(config.getInt("p.k")).isEqualTo(2);
    }

    @Test
    @DisplayName("a secret input is followed, and the result stays secret")
    void secretInput() {
        final XiniConfig config = load(ALLOW + "[s]\nsecret base: int = 3\nsecret twice: int = ${ self.base * 2 }\n");
        assertThat(config.getInt("s.twice")).isEqualTo(6);

        config.set("s.base", 21);

        assertAll(
                () -> assertThat(config.getInt("s.twice")).isEqualTo(42),
                () -> assertThat(config.getValue("s.twice").toString()).doesNotContain("42"));
    }

    @Test
    @DisplayName("an edit invalidates like a set")
    void editInvalidates() {
        final XiniConfig config = load(CHAIN);
        assertThat(config.getInt("s.c")).isEqualTo(3);

        config.edit(tx -> tx.set("s.a", 20));

        assertThat(config.getInt("s.c")).isEqualTo(22);
    }

    @Test
    @DisplayName("a removed key read through a static path is refused with XINI4011 and stays")
    void removedStaticInput() {
        final XiniConfig config = load(CHAIN);
        assertThat(config.getInt("s.b")).isEqualTo(2);

        final XiniWriteException refused = assertThrows(XiniWriteException.class, () -> config.remove("s.a"));

        assertAll(
                () -> assertThat(refused.code()).isEqualTo("XINI4011"),
                () -> assertThat(config.has("s.a")).isTrue(),
                () -> assertThat(config.getInt("s.b")).isEqualTo(2));
    }

    @Test
    @DisplayName("replaceScript of a computed key and then reset evaluate it afresh")
    void replaceAndReset() {
        final XiniConfig config = load(CHAIN);
        assertThat(config.getInt("s.c")).isEqualTo(3);

        config.replaceScript("s.b", 40);

        assertAll(
                () -> assertThat(config.getInt("s.b")).isEqualTo(40),
                () -> assertThat(config.getInt("s.c")).isEqualTo(41));

        config.reset("s.b");

        assertAll(
                () -> assertThat(config.getInt("s.b")).isEqualTo(2),
                () -> assertThat(config.getInt("s.c")).isEqualTo(3));
    }

    @Test
    @DisplayName("a volatile overlay invalidates like a set")
    void volatileOverlay() {
        final XiniConfig config = load(ALLOW + "volatile [v]\nlevel: int = 1\n[s]\nx: int = ${ root.v.level * 3 }\n");
        assertThat(config.getInt("s.x")).isEqualTo(3);

        config.set("v.level", 2);

        assertAll(
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(config.getInt("s.x")).isEqualTo(6));
    }

    @Test
    @DisplayName("a snapshot taken before set keeps the old value, also when it first evaluates after the set")
    void snapshotKeepsOldValue() {
        final XiniConfig config = load(CHAIN);
        final XiniSnapshot before = config.snapshot();

        config.set("s.a", 10);

        assertAll(
                () -> assertThat(before.getInt("s.c")).isEqualTo(3),
                () -> assertThat(config.getInt("s.c")).isEqualTo(12),
                () -> assertThat(before.getInt("s.b")).isEqualTo(2));
    }

    @Test
    @DisplayName("after a save the settled cells are carried over and an unread key evaluates on the saved files")
    void saveCarriesCells() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", CHAIN);
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).load(XiniSource.memory(files, "app.xini"));
        config.set("s.a", 10);
        assertThat(config.getInt("s.b")).isEqualTo(11);

        config.save();

        assertAll(
                () -> assertThat(files.text("app.xini")).contains("a: int = 10"),
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(config.getInt("s.b")).isEqualTo(11),
                () -> assertThat(evaluations(config, "s.b")).isEqualTo(1L),
                () -> assertThat(config.getInt("s.c")).isEqualTo(12));

        config.set("s.a", 100);

        assertThat(config.getInt("s.c")).isEqualTo(102);
    }

    @Test
    @DisplayName("after a reload the computed keys follow the new files and the replayed changes")
    void reloadFollowsFiles() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", CHAIN + "[t]\nm = 1\n");
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).load(XiniSource.memory(files, "app.xini"));
        assertThat(config.getInt("s.c")).isEqualTo(3);
        files.put("app.xini", CHAIN.replace("a: int = 1", "a: int = 5") + "[t]\nm = 1\n");

        config.reload();

        assertThat(config.getInt("s.c")).isEqualTo(7);

        config.set("s.a", 8);
        assertThat(config.getInt("s.c")).isEqualTo(10);
        files.put("app.xini", CHAIN.replace("a: int = 1", "a: int = 5") + "[t]\nm = 2\n");
        config.reload(ReloadOptions.defaults().keepPending());

        assertThat(config.getInt("s.c")).isEqualTo(10);

        config.reload();

        assertThat(config.getInt("s.c")).isEqualTo(7);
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

    /**
     * Returns how often a key was evaluated in a configuration.
     *
     * @param config the configuration
     * @param path absolute key path
     * @return the number of evaluations of the key
     */
    private static long evaluations(@NotNull final XiniConfig config, @NotNull final String path) {
        final PublishedState state = ((LiveConfig) config).state();
        return state.scripts().log().evaluations(XiniPath.parse(path));
    }
}
