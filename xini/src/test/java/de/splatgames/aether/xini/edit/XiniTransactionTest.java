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

package de.splatgames.aether.xini.edit;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.exception.XiniReadOnlyException;
import de.splatgames.aether.xini.exception.XiniWriteException;
import de.splatgames.aether.xini.internal.live.LiveConfig;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.store.PendingChange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Tests atomic edit, nesting, rollback, and transaction lifetime semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniTransactionTest {

    @Test
    @DisplayName("successful edit publishes one revision with all changes")
    void successfulEditPublishesOneRevisionWithAllChanges() {
        final XiniConfig config = config();
        final long revision = config.snapshot().revision();

        final XiniEditResult result = config.tryEdit(transaction -> {
            transaction.set("a", 2);
            transaction.set("b", 98);
            assertAll(
                    () -> assertThat(transaction.getInt("a")).isEqualTo(2),
                    () -> assertThat(transaction.getInt("b")).isEqualTo(98),
                    () -> assertThat(config.getInt("a")).isEqualTo(40),
                    () -> assertThat(config.getInt("b")).isEqualTo(60));
        });

        assertAll(
                () -> assertThat(result.changed()).isTrue(),
                () -> assertThat(result.changedPaths()).extracting(Object::toString).containsExactly("a", "b"),
                () -> assertThat(config.snapshot().revision()).isEqualTo(revision + 1L),
                () -> assertThat(config.getInt("a") + config.getInt("b")).isEqualTo(100));
    }

    @Test
    @DisplayName("net zero edit publishes nothing")
    void netZeroEditPublishesNothing() {
        final XiniConfig config = config();
        final long revision = config.snapshot().revision();

        final XiniEditResult result = config.tryEdit(transaction -> {
            transaction.set("a", 41);
            transaction.set("a", 40);
        });

        assertAll(
                () -> assertThat(result.changed()).isFalse(),
                () -> assertThat(config.snapshot().revision()).isEqualTo(revision),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    @Test
    @DisplayName("restoring a pending path publishes its new first change position")
    void restoringAPendingPathPublishesItsNewFirstChangePosition() {
        final XiniConfig config = config();
        config.set("a", 2);
        config.set("b", 98);
        final long revision = config.snapshot().revision();

        final XiniEditResult result = config.tryEdit(transaction -> {
            transaction.reset("a");
            transaction.set("a", 2);
        });

        assertAll(
                () -> assertThat(result.changed()).isTrue(),
                () -> assertThat(result.changedPaths()).extracting(Object::toString).containsExactly("a"),
                () -> assertThat(config.unsavedChanges()).extracting(Object::toString).containsExactly("b", "a"),
                () -> assertThat(config.snapshot().revision()).isEqualTo(revision + 1L));
    }

    @Test
    @DisplayName("callback failure escapes unchanged and publishes nothing")
    void callbackFailureEscapesUnchangedAndPublishesNothing() {
        final XiniConfig config = config();
        final IllegalStateException expected = new IllegalStateException("boom");

        final Throwable editFailure = org.junit.jupiter.api.Assertions.assertThrows(
                IllegalStateException.class, () -> config.edit(transaction -> {
                    transaction.set("a", 1);
                    transaction.set("b", 99);
                    throw expected;
                }));
        final Throwable tryFailure = org.junit.jupiter.api.Assertions.assertThrows(
                IllegalStateException.class, () -> config.tryEdit(transaction -> {
                    transaction.set("a", 1);
                    throw expected;
                }));

        assertAll(
                () -> assertSame(expected, editFailure),
                () -> assertSame(expected, tryFailure),
                () -> assertThat(config.getInt("a")).isEqualTo(40),
                () -> assertThat(config.snapshot().revision()).isEqualTo(1L));
    }

    @Test
    @DisplayName("try edit captures escaping transaction failure and rolls back earlier changes")
    void tryEditCapturesEscapingTransactionFailureAndRollsBackEarlierChanges() {
        final XiniConfig config = Xini.parse("#xini 1\na = 1\nread-only locked = 2\n");

        final XiniEditResult result = config.tryEdit(transaction -> {
            transaction.set("a", 3);
            transaction.set("locked", 4);
        });

        assertAll(
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.codes()).containsExactly("XINI4000"),
                () -> assertThat(result.changed()).isFalse(),
                () -> assertThat(config.getInt("a")).isEqualTo(1),
                () -> assertThat(config.snapshot().revision()).isEqualTo(1L));
    }

    @Test
    @DisplayName("caught transaction failure does not prevent other changes")
    void caughtTransactionFailureDoesNotPreventOtherChanges() {
        final XiniConfig config = Xini.parse("#xini 1\na = 1\nread-only locked = 2\n");

        config.edit(transaction -> {
            try {
                transaction.set("locked", 4);
            } catch (final XiniReadOnlyException ignored) {
                transaction.set("a", 3);
            }
        });

        assertAll(
                () -> assertThat(config.getInt("a")).isEqualTo(3),
                () -> assertThat(config.getInt("locked")).isEqualTo(2),
                () -> assertThat(config.snapshot().revision()).isEqualTo(2L));
    }

    @Test
    @DisplayName("rollback publishes nothing and disallows later writes")
    void rollbackPublishesNothingAndDisallowsLaterWrites() {
        final XiniConfig config = config();
        final AtomicReference<XiniTransaction> retained = new AtomicReference<>();

        config.edit(transaction -> {
            retained.set(transaction);
            transaction.set("a", 1);
            transaction.rollback();
            transaction.rollback();
            assertThat(transaction.getInt("a")).isEqualTo(1);
            assertThatThrownBy(() -> transaction.set("b", 99))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("the transaction was rolled back");
        });

        assertAll(
                () -> assertThat(config.getInt("a")).isEqualTo(40),
                () -> assertThat(config.snapshot().revision()).isEqualTo(1L),
                () -> assertThatThrownBy(() -> retained.get().getInt("a"))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the transaction is confined to its edit callback"));
    }

    @Test
    @DisplayName("nested edit and direct configuration write join outer transaction")
    void nestedEditAndDirectConfigurationWriteJoinOuterTransaction() {
        final XiniConfig config = config();

        config.edit(outer -> {
            outer.set("a", 30);
            config.edit(inner -> inner.set("b", 70));
            config.set("c", 5);
            assertAll(
                    () -> assertThat(outer.getInt("a")).isEqualTo(30),
                    () -> assertThat(outer.getInt("b")).isEqualTo(70),
                    () -> assertThat(outer.getInt("c")).isEqualTo(5),
                    () -> assertThat(config.getInt("a")).isEqualTo(40),
                    () -> assertThat(config.has("c")).isFalse());
        });

        assertAll(
                () -> assertThat(config.getInt("a")).isEqualTo(30),
                () -> assertThat(config.getInt("b")).isEqualTo(70),
                () -> assertThat(config.getInt("c")).isEqualTo(5),
                () -> assertThat(config.snapshot().revision()).isEqualTo(2L));
    }

    @Test
    @DisplayName("explicit insertion target requires a graph file and does not move existing keys")
    void explicitInsertionTargetRequiresAGraphFileAndDoesNotMoveExistingKeys() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of(
                "base.xini", "#xini 1\n[included]\nkey = 1\n"));
        final XiniConfig config = Xini.loader().files(files).load(XiniSource.text(
                "root.xini", "#xini 1\n#include 'base.xini'\n"));
        final XiniFile root = config.snapshot().files().stream().filter(XiniFile::isRoot).findFirst().orElseThrow();
        final XiniFile included = config.snapshot().files().stream().filter(file -> !file.isRoot())
                .findFirst().orElseThrow();
        final XiniFile foreign = Xini.parse("#xini 1\nforeign = 1\n").snapshot().files().getFirst();

        config.edit(transaction -> {
            final XiniWriteException outside = org.junit.jupiter.api.Assertions.assertThrows(
                    XiniWriteException.class, () -> transaction.into(foreign));
            assertAll(
                    () -> assertThat(outside.code()).isEqualTo("XINI4008"),
                    () -> assertThat(outside.reason()).isNull());
            transaction.into(included).set("included.new", 2);
            transaction.into(root).set("included.key", 3);
        });

        final LiveConfig live = (LiveConfig) config;
        final PendingChange inserted = live.state().live().pending().find(XiniPath.parse("included.new"));
        final PendingChange updated = live.state().live().pending().find(XiniPath.parse("included.key"));
        final Object includedResource = live.state().snapshot().resource(included);
        assertAll(
                () -> assertThat(inserted).isNotNull(),
                () -> assertThat(updated).isNotNull(),
                () -> assertThat(inserted.targets().getFirst().file()).isEqualTo(includedResource),
                () -> assertThat(updated.targets().getFirst().file()).isEqualTo(includedResource),
                () -> assertThat(config.getInt("included.new")).isEqualTo(2),
                () -> assertThat(config.getInt("included.key")).isEqualTo(3));
    }

    /**
     * Creates a two-key fixture whose values sum to one hundred.
     *
     * @return loaded live configuration
     */
    @NotNull
    private static XiniConfig config() {
        return Xini.parse("#xini 1\na = 40\nb = 60\n");
    }
}
