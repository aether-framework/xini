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

import de.splatgames.aether.xini.live.XiniLiveSection;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.read.XiniEntry;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.invoke.MethodHandles;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests that every facade read family observes the published live layers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LiveReadsTest {

    @Test
    @DisplayName("listing and lookup families see updates insertions removals and volatile values")
    void listingAndLookupFamiliesSeeUpdatesInsertionsRemovalsAndVolatileValues() {
        final XiniConfig config = Xini.parse("""
                #xini 1
                [s]
                keep = 1
                removed = 2
                volatile transient = "file"
                """);
        final XiniLiveSection section = config.section("s");

        config.set("s.keep", 3);
        config.set("s.inserted", 4);
        config.remove("s.removed");
        config.set("s.transient", "memory");

        assertAll(
                () -> assertThat(config.getInt("s.keep")).isEqualTo(3),
                () -> assertThat(config.findInt("s.keep")).isEqualTo(3),
                () -> assertThat(config.getValue("s.keep")).isEqualTo(XiniValue.of(3)),
                () -> assertThat(config.has("s.inserted")).isTrue(),
                () -> assertThat(config.hasKey("s.inserted")).isTrue(),
                () -> assertThat(config.has("s.removed")).isFalse(),
                () -> assertThat(config.findInt("s.removed")).isNull(),
                () -> assertThat(config.hasSection("s")).isTrue(),
                () -> assertThat(section.ownKeys()).containsExactly("keep", "transient", "inserted"),
                () -> assertThat(section.keys()).containsExactly("keep", "transient", "inserted"),
                () -> assertThat(section.ownEntries()).extracting(XiniEntry::key)
                        .containsExactly("keep", "transient", "inserted"),
                () -> assertThat(section.entries()).extracting(XiniEntry::key)
                        .containsExactly("keep", "transient", "inserted"),
                () -> assertThat(section.toMap()).containsEntry("keep", 3)
                        .containsEntry("transient", "memory")
                        .containsEntry("inserted", 4)
                        .doesNotContainKey("removed"),
                () -> assertThat(section.entry("inserted").fileValue()).isNull(),
                () -> assertThat(section.findEntry("removed")).isNull(),
                () -> assertThat(section.lenient().getInt("keep")).isEqualTo(3),
                () -> assertThat(section.<List<Integer>>map(
                        view -> List.of(view.getInt("keep"), view.getInt("inserted"))))
                        .containsExactly(3, 4));
    }

    @Test
    @DisplayName("binding after set uses persistent and volatile live values")
    void bindingAfterSetUsesPersistentAndVolatileLiveValues() {
        final XiniConfig config = Xini.parse("""
                #xini 1
                [server]
                port = 8080
                volatile motd = "ready"
                """);
        config.set("server.port", 9090);
        config.set("server.motd", "maintenance");

        final Server server = config.section("server").bind(Server.class, MethodHandles.lookup());

        assertAll(
                () -> assertThat(server.port()).isEqualTo(9090),
                () -> assertThat(server.motd()).isEqualTo("maintenance"));
    }

    @Test
    @DisplayName("transaction views read candidate state while configuration reads published state")
    void transactionViewsReadCandidateStateWhileConfigurationReadsPublishedState() {
        final XiniConfig config = Xini.parse("#xini 1\n[s]\nk = 1\n");

        config.edit(transaction -> {
            final XiniLiveSection section = transaction.section("s");
            section.set("k", 2);
            section.set("new", 3);
            assertAll(
                    () -> assertThat(transaction.getInt("s.k")).isEqualTo(2),
                    () -> assertThat(section.getInt("k")).isEqualTo(2),
                    () -> assertThat(section.getInt("new")).isEqualTo(3),
                    () -> assertThat(section.keys()).containsExactly("k", "new"),
                    () -> assertThat(config.getInt("s.k")).isEqualTo(1),
                    () -> assertThat(config.has("s.new")).isFalse());
        });

        assertAll(
                () -> assertThat(config.getInt("s.k")).isEqualTo(2),
                () -> assertThat(config.getInt("s.new")).isEqualTo(3));
    }

    /**
     * Binding fixture for live values.
     *
     * @param port current port
     * @param motd current message
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Server(int port, @NotNull String motd) {
    }
}
