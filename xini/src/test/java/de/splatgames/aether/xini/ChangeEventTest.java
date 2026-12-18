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
import de.splatgames.aether.xini.event.XiniChange.Cause;
import de.splatgames.aether.xini.event.XiniChange;
import de.splatgames.aether.xini.event.XiniChangeListener;
import de.splatgames.aether.xini.event.XiniSubscription;
import de.splatgames.aether.xini.live.XiniSnapshot;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests which publications raise a notification and what it contains.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class ChangeEventTest {

    /**
     * Fixture with persistent, volatile and computed keys.
     */
    @NotNull
    private static final String TEXT = """
            #xini 1
            a = 1
            b = 2
            c = 3
            volatile v = 1
            script: int = ${ 1 + 2 }
            [server]
            port = 8080
            [server2]
            port = 8081
            """;

    @Test
    @DisplayName("every operation reports its cause and its path")
    void everyOperationReportsItsCause() {
        final XiniConfig config = Xini.parse(TEXT);
        final List<XiniChange> seen = listen(config);

        config.set("a", 10);
        config.trySet("b", 20).orThrow();
        config.reset("a");
        config.remove("c");
        config.replaceScript("script", 4);
        config.section("server").set("port", 9090);
        config.edit(tx -> tx.reset("server.port"));
        config.tryEdit(tx -> tx.remove("server2.port")).orThrow();
        config.discardChanges();

        assertThat(seen.stream().map(change -> change.cause() + " " + change.changedPaths())).containsExactly(
                "SET [a]", "SET [b]", "RESET [a]", "SET [c]", "SET [script]", "SET [server.port]",
                "EDIT [server.port]", "EDIT [server2.port]", "RESET [b, c, script, server2.port]");
    }

    @Test
    @DisplayName("volatile set, remove and reset are reported")
    void volatileChangesAreReported() {
        final XiniConfig config = Xini.parse(TEXT);
        final List<XiniChange> seen = listen(config);

        config.set("v", 2);
        config.remove("v");
        config.reset("v");

        assertAll(
                () -> assertThat(seen.stream().map(change -> change.cause() + " " + change.changedPaths()))
                        .containsExactly("SET [v]", "SET [v]", "RESET [v]"),
                () -> assertThat(seen.get(0).current().getInt("v")).isEqualTo(2),
                () -> assertThat(seen.get(1).current().hasKey("v")).isFalse(),
                () -> assertThat(seen.get(2).current().getInt("v")).isEqualTo(1));
    }

    @Test
    @DisplayName("removing a key without a value raises nothing and giving it one is a change")
    void keyWithoutValueCountsAsAbsent() {
        final XiniConfig config = Xini.parse("#xini 1\nk: int?\nb = 1\n");
        final List<XiniChange> seen = listen(config);

        config.remove("k");
        config.reset("k");
        final int silent = seen.size();
        config.set("k", 1);
        config.reset("k");

        assertAll(
                () -> assertThat(silent).isZero(),
                () -> assertThat(seen.stream().map(change -> change.cause() + " " + change.changedPaths()))
                        .containsExactly("SET [k]", "RESET [k]"));
    }

    @Test
    @DisplayName("refused, equal and empty operations raise nothing")
    void refusedEqualAndEmptyOperationsRaiseNothing() {
        final XiniConfig config = Xini.parse("#xini 1\na = 1\nread-only fixed = 1\n");
        final List<XiniChange> seen = listen(config);

        final XiniEditResult refused = config.trySet("fixed", 2);
        config.set("a", 1);
        config.reset("a");
        config.discardChanges();
        config.edit(tx -> { });

        assertAll(
                () -> assertThat(refused.codes()).containsExactly("XINI4000"),
                () -> assertThat(seen).isEmpty(),
                () -> assertThat(config.snapshot().revision()).isEqualTo(1L));
    }

    @Test
    @DisplayName("a publication that changes no key moves the revision only")
    void publicationWithoutChangedKeyRaisesNothing() {
        final XiniConfig config = Xini.parse(TEXT);
        config.set("a", 10);
        config.set("b", 20);
        final List<XiniChange> seen = listen(config);

        config.edit(tx -> {
            tx.reset("a");
            tx.set("a", 10);
        });
        final long moved = config.snapshot().revision();
        config.set("c", 30);

        assertAll(
                () -> assertThat(moved).isEqualTo(4L),
                () -> assertThat(seen).hasSize(1),
                () -> assertThat(seen.getFirst().previous().revision()).isEqualTo(4L),
                () -> assertThat(seen.getFirst().changedPaths().toString()).isEqualTo("[c]"));
    }

    @Test
    @DisplayName("changed paths follow the file, not the order of the writes")
    void changedPathsFollowFileOrder() {
        final XiniConfig config = Xini.parse("#xini 1\na = 1\nb = 2\nc = 3\n");
        final List<XiniChange> seen = listen(config);

        config.edit(tx -> {
            tx.set("c", 30);
            tx.remove("a");
            tx.set("new.k", 1);
            tx.set("b", 20);
        });

        assertAll(
                () -> assertThat(seen).hasSize(1),
                () -> assertThat(seen.getFirst().changedPaths().toString()).isEqualTo("[a, b, c, new.k]"),
                () -> assertThat(seen.getFirst().toString())
                        .isEqualTo("XiniChange[EDIT, 4 keys, revision 1 -> 2]"),
                () -> assertThatThrownBy(() -> seen.getFirst().changedPaths().clear())
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("nested edits and writes raise one notification after the outermost release")
    void nestedEditsRaiseOneNotification() {
        final XiniConfig config = Xini.parse(TEXT);
        final List<XiniChange> seen = listen(config);
        final List<Integer> inside = new ArrayList<>();

        config.edit(tx -> {
            config.set("a", 10);
            inside.add(seen.size());
            config.edit(inner -> inner.set("b", 20));
            inside.add(seen.size());
            config.reset("a");
            config.set("a", 11);
            inside.add(seen.size());
        });

        assertAll(
                () -> assertThat(inside).containsExactly(0, 0, 0),
                () -> assertThat(seen.stream().map(Object::toString))
                        .containsExactly("XiniChange[EDIT, 2 keys, revision 1 -> 2]"));
    }

    @Test
    @DisplayName("a failed or rolled back edit raises nothing")
    void failedOrRolledBackEditRaisesNothing() {
        final XiniConfig config = Xini.parse(TEXT);
        final List<XiniChange> seen = listen(config);

        assertThatThrownBy(() -> config.edit(tx -> {
            tx.set("a", 10);
            throw new IllegalStateException("stop");
        })).hasMessage("stop");
        config.edit(tx -> {
            tx.set("a", 10);
            tx.rollback();
        });

        assertThat(seen).isEmpty();
    }

    @Test
    @DisplayName("a change keeps both states while the configuration moves on")
    void changeKeepsBothStates() {
        final XiniConfig config = Xini.parse(TEXT);
        final XiniSnapshot loaded = config.snapshot();
        final List<XiniChange> seen = listen(config);

        config.set("a", 10);
        final XiniSnapshot written = config.snapshot();
        config.set("a", 100);

        final XiniChange first = seen.getFirst();
        assertAll(
                () -> assertThat(first.previous()).isSameAs(loaded),
                () -> assertThat(first.current()).isSameAs(written),
                () -> assertThat(first.previous().getInt("a")).isEqualTo(1),
                () -> assertThat(first.current().getInt("a")).isEqualTo(10),
                () -> assertThat(config.getInt("a")).isEqualTo(100),
                () -> assertThat(first.toString()).isEqualTo("XiniChange[SET, 1 key, revision 1 -> 2]"));
    }

    @Test
    @DisplayName("affects compares whole segments")
    void affectsComparesWholeSegments() {
        final XiniConfig config = Xini.parse(TEXT);
        final List<XiniChange> seen = listen(config);

        config.set("server2.port", 1);
        config.remove("a");

        final XiniChange port = seen.get(0);
        final XiniChange removed = seen.get(1);
        assertAll(
                () -> assertThat(port.affects("")).isTrue(),
                () -> assertThat(port.affects("server2")).isTrue(),
                () -> assertThat(port.affects("server2.port")).isTrue(),
                () -> assertThat(port.affects("server")).isFalse(),
                () -> assertThat(port.affects("server2.port.x")).isFalse(),
                () -> assertThat(removed.affects("a")).isTrue(),
                () -> assertThat(removed.affects("a.b")).isFalse(),
                () -> assertThatThrownBy(() -> port.affects("a..b")).isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    @DisplayName("a prefix selects changes, which are then reported completely")
    void prefixSelectsChanges() {
        final XiniConfig config = Xini.parse(TEXT);
        final List<XiniChange> seen = new ArrayList<>();
        final List<XiniChange> later = new ArrayList<>();
        final XiniSubscription subscription = config.onChange("server", seen::add);
        config.onChange("not.there", later::add);

        config.set("server2.port", 1);
        config.set("a", 5);
        config.edit(tx -> {
            tx.set("server.port", 1);
            tx.set("b", 5);
        });
        config.set("not.there.yet", true);
        subscription.close();
        config.set("server.port", 2);

        assertAll(
                () -> assertThat(seen.stream().map(change -> change.changedPaths().toString()))
                        .containsExactly("[b, server.port]"),
                () -> assertThat(later.stream().map(change -> change.changedPaths().toString()))
                        .containsExactly("[not.there.yet]"),
                () -> assertThatThrownBy(() -> config.onChange("a..b", change -> { }))
                        .isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    @DisplayName("a listener registered twice is called twice and listeners run in registration order")
    void listenersRunInRegistrationOrder() {
        final XiniConfig config = Xini.parse(TEXT);
        final List<String> calls = new ArrayList<>();
        final XiniChangeListener twice = change -> calls.add("twice");
        config.onChange(twice);
        config.onChange("a", change -> calls.add("between"));
        config.onChange(twice);

        config.set("a", 2);

        assertThat(calls).containsExactly("twice", "between", "twice");
    }

    @Test
    @DisplayName("causes keep their order")
    void causesKeepTheirOrder() {
        assertThat(Cause.values()).containsExactly(Cause.SET, Cause.EDIT, Cause.RESET, Cause.RELOAD, Cause.SCRIPT,
                Cause.EXTERNAL);
    }

    /**
     * Collects every change of a configuration.
     *
     * @param config configuration to observe
     * @return live list of received changes
     */
    @NotNull
    private static List<XiniChange> listen(@NotNull final XiniConfig config) {
        final List<XiniChange> seen = new ArrayList<>();
        config.onChange(seen::add);
        return seen;
    }
}
