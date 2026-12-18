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
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.load.XiniSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.RejectedExecutionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests that change notifications report secret keys without their values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class ChangeSecretTest {

    /**
     * Marker that does not occur in fixture or view metadata.
     */
    @NotNull
    private static final String MARKER = "Q7vK9mR2pL4x";

    @Test
    @DisplayName("set, edit and reset of a secret key name the path and mask the value")
    void secretKeyIsNamedAndMasked() {
        final XiniConfig config = Xini.parse("#xini 1\n[auth]\nsecret password = \"file-text\"\n");
        final List<XiniChange> seen = new ArrayList<>();
        config.onChange(seen::add);

        config.set("auth.password", MARKER);
        config.reset("auth.password");
        config.edit(tx -> tx.set("auth.password", MARKER));

        assertAll(
                () -> assertThat(seen.stream().map(change -> change.cause() + " " + change.changedPaths()))
                        .containsExactly("SET [auth.password]", "RESET [auth.password]", "EDIT [auth.password]"),
                () -> assertThat(seen.get(0).current().getString("auth.password")).isEqualTo(MARKER),
                () -> assertThat(seen.get(1).previous().getString("auth.password")).isEqualTo(MARKER),
                () -> assertThat(seen.get(2).current().getString("auth.password")).isEqualTo(MARKER),
                () -> assertMasked(seen, "auth.password"));
    }

    @Test
    @DisplayName("an insertion below a secret section is masked")
    void insertionBelowSecretSectionIsMasked() {
        final XiniConfig config = Xini.parse("#xini 1\nsecret [auth]\nexisting = \"x\"\n");
        final List<XiniChange> seen = new ArrayList<>();
        config.onChange(seen::add);

        config.set("auth.added", MARKER);
        config.set("auth.existing", MARKER);

        assertAll(
                () -> assertThat(seen).hasSize(2),
                () -> assertThat(seen.get(0).changedPaths().toString()).isEqualTo("[auth.added]"),
                () -> assertThat(seen.get(0).current().getString("auth.added")).isEqualTo(MARKER),
                () -> assertMasked(seen, "auth.added"),
                () -> assertMasked(seen, "auth.existing"));
    }

    @Test
    @DisplayName("a rejection quotes no value")
    void rejectionQuotesNoValue() throws Exception {
        final XiniConfig config = Xini.loader().listenerExecutor(task -> {
            throw new RejectedExecutionException("Task " + task + " rejected");
        }).load(XiniSource.text("secret.xini", "#xini 1\nsecret token = \"file-text\"\n"));
        final List<Throwable> handled = new CopyOnWriteArrayList<>();
        config.onChange(change -> { });
        final Thread writer = new Thread(() -> config.set("token", MARKER), "secret-writer");
        writer.setDaemon(true);
        writer.setUncaughtExceptionHandler((thread, failure) -> handled.add(failure));
        writer.start();
        writer.join(60_000L);
        assertThat(writer.isAlive()).isFalse();

        assertThat(handled).hasSize(1);
        final StringWriter trace = new StringWriter();
        handled.getFirst().printStackTrace(new PrintWriter(trace));
        assertAll(
                () -> assertThat(config.getString("token")).isEqualTo(MARKER),
                () -> assertThat(handled.getFirst()).hasMessage("Task XINI change delivery rejected"),
                () -> assertNoMarkerWindow(List.of(trace.toString(), handled.getFirst().toString())));
    }

    /**
     * Requires every masked surface of the changes to be free of the marker.
     *
     * @param changes received changes
     * @param path secret path, present in at least one state
     */
    private static void assertMasked(@NotNull final List<XiniChange> changes, @NotNull final String path) {
        final List<String> surfaces = new ArrayList<>();
        for (final XiniChange change : changes) {
            surfaces.add(change.toString());
            surfaces.add(change.changedPaths().toString());
            for (final XiniSnapshot snapshot : List.of(change.previous(), change.current())) {
                surfaces.add(snapshot.toString());
                surfaces.add(snapshot.toMap().toString());
                surfaces.add(snapshot.toTree().toString());
                if (snapshot.hasKey(path)) {
                    surfaces.add(snapshot.getValue(path).toString());
                    surfaces.add(snapshot.getValue(path).text());
                    surfaces.add(snapshot.entry(path).toString());
                    surfaces.add(snapshot.entry(path).value().toString());
                }
            }
        }
        assertNoMarkerWindow(surfaces);
    }

    /**
     * Requires every four-character marker window to be absent.
     *
     * @param surfaces rendered surfaces
     */
    private static void assertNoMarkerWindow(@NotNull final List<String> surfaces) {
        for (int offset = 0; offset <= MARKER.length() - 4; offset++) {
            final String window = MARKER.substring(offset, offset + 4);
            assertThat(surfaces).allSatisfy(surface -> assertThat(surface).doesNotContain(window));
        }
    }
}
