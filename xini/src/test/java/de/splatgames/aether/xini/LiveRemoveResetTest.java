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

import de.splatgames.aether.xini.exception.XiniReadOnlyException;
import de.splatgames.aether.xini.live.XiniSnapshot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests live removal, reset, and pending-change discard behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LiveRemoveResetTest {

    @Test
    @DisplayName("removing and reinserting a key coalesces to one visible update")
    void removingAndReinsertingAKeyCoalescesToOneVisibleUpdate() {
        final XiniConfig config = Xini.parse("#xini 1\n[s]\na = 1\nb = 2\n");

        config.remove("s.a");
        final XiniSnapshot removed = config.snapshot();
        config.set("s.a", 3);

        assertAll(
                () -> assertThat(removed.has("s.a")).isFalse(),
                () -> assertThat(removed.hasSection("s")).isTrue(),
                () -> assertThat(config.getInt("s.a")).isEqualTo(3),
                () -> assertThat(config.unsavedChanges()).containsExactly(
                        de.splatgames.aether.xini.model.path.XiniPath.parse("s.a")));
    }

    @Test
    @DisplayName("removing only key of implicit section removes the section")
    void removingOnlyKeyOfImplicitSectionRemovesTheSection() {
        final XiniConfig config = Xini.parse("#xini 1\nx.y = 1\n");

        config.remove("x.y");

        assertAll(
                () -> assertThat(config.has("x.y")).isFalse(),
                () -> assertThat(config.hasSection("x")).isFalse(),
                () -> assertThat(config.sections()).isEmpty());
    }

    @Test
    @DisplayName("removing an inserted key reverts its insertion and implicit sections")
    void removingAnInsertedKeyRevertsItsInsertionAndImplicitSections() {
        final XiniConfig config = Xini.parse("#xini 1\nbase = 1\n");
        config.set("new.deep.value", "v");

        config.remove("new.deep.value");

        assertAll(
                () -> assertThat(config.has("new.deep.value")).isFalse(),
                () -> assertThat(config.hasSection("new")).isFalse(),
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(config.unsavedChanges()).isEmpty());
    }

    @Test
    @DisplayName("discard changes restores persistent values but retains volatile overlay")
    void discardChangesRestoresPersistentValuesButRetainsVolatileOverlay() {
        final XiniConfig config = Xini.parse("""
                #xini 1
                [s]
                persistent = 1
                volatile transient = "file"
                """);
        config.set("s.persistent", 2);
        config.set("s.transient", "memory");

        config.discardChanges();

        assertAll(
                () -> assertThat(config.getInt("s.persistent")).isEqualTo(1),
                () -> assertThat(config.getString("s.transient")).isEqualTo("memory"),
                () -> assertThat(config.isModified("s.persistent")).isFalse(),
                () -> assertThat(config.isModified("s.transient")).isTrue(),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    @Test
    @DisplayName("reset of untouched writable key is a no op")
    void resetOfUntouchedWritableKeyIsANoOp() {
        final XiniConfig config = Xini.parse("#xini 1\nk = 1\n");
        final long revision = config.snapshot().revision();

        config.reset("k");

        assertThat(config.snapshot().revision()).isEqualTo(revision);
    }

    @Test
    @DisplayName("read only section refuses insertion below it")
    void readOnlySectionRefusesInsertionBelowIt() {
        final XiniConfig config = Xini.parse("#xini 1\nread-only [ro]\nk = 1\n");

        final XiniReadOnlyException failure = org.junit.jupiter.api.Assertions.assertThrows(
                XiniReadOnlyException.class, () -> config.set("ro.new", 2));

        assertAll(
                () -> assertThat(failure.code()).isEqualTo("XINI4000"),
                () -> assertThat(config.has("ro.new")).isFalse(),
                () -> assertThat(config.snapshot().revision()).isEqualTo(1L));
    }

    @Test
    @DisplayName("reset of an absent path below a read only section changes nothing")
    void resetOfAnAbsentPathBelowAReadOnlySectionChangesNothing() {
        final XiniConfig config = Xini.parse("#xini 1\nread-only [ro]\nk = 1\n");

        config.reset("ro.absent");
        config.edit(tx -> tx.reset("ro.absent"));

        assertAll(
                () -> assertThat(config.has("ro.absent")).isFalse(),
                () -> org.junit.jupiter.api.Assertions.assertThrows(
                        XiniReadOnlyException.class, () -> config.reset("ro.k")));
    }
}
