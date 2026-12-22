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

package de.splatgames.aether.xini.model.secret;

import de.splatgames.aether.nodes.control.CancelledException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies what the search takes for a {@code secret} modifier and which hits shorten the warnings of a load.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class SecretHitsTest {

    @ParameterizedTest(name = "[{index}]")
    @DisplayName("a secret modifier in front of a key or a section is only a modifier")
    @ValueSource(strings = {
            "secret pw = \"x\"\n",
            "final secret pw = \"x\"\n",
            "secret [db]\npw = \"x\"\n",
            "secret pw = \"\"\"\nx\n\"\"\"\n",
            "secret pw = [\n1,\n2\n]\n",
            "#if false\nsecret pw = \"x\"\n#endif\n"})
    void modifiersAreModifiers(@NotNull final String text) {
        final SecretHits hits = hits(text);
        assertThat(hits.isEmpty()).isFalse();
        assertThat(hits.allModifiers()).isTrue();
        assertThat(hits.allModifiersOrMisspelled()).isTrue();
        assertThat(hits.shortensWarnings()).isFalse();
    }

    @ParameterizedTest(name = "[{index}]")
    @DisplayName("a misspelled modifier is no modifier, but it is known")
    @ValueSource(strings = {"secrt pw = \"x\"\n", "final Secret pw = \"x\"\n", "secret a = 1\nsecert b = 2\n"})
    void misspelledModifiersAreKnown(@NotNull final String text) {
        final SecretHits hits = hits(text);
        assertThat(hits.allModifiers()).isFalse();
        assertThat(hits.allModifiersOrMisspelled()).isTrue();
    }

    @ParameterizedTest(name = "[{index}]")
    @DisplayName("a hit in a name, a comment or a text is something else and leaves healthy warnings alone")
    @ValueSource(strings = {
            "[secret.db]\na = 1\n",
            "[secrt.db]\na = 1\n",
            "secret = \"x\"\n",
            "db.secret = 1\n",
            "# the secret of the shop\na = 1\n",
            "# don't share the secret (ever)\na = 1\n",
            "a = \"secrets.xini\"\n",
            "a = 'the secret \"word\"'\n",
            "secret k = \"it's\"\n"})
    void otherHitsKeepHealthyWarnings(@NotNull final String text) {
        final SecretHits hits = hits(text);
        assertThat(hits.isEmpty()).isFalse();
        assertThat(hits.shortensWarnings()).isFalse();
    }

    @ParameterizedTest(name = "[{index}]")
    @DisplayName("a hit whose secret can go on below it shortens warnings")
    @ValueSource(strings = {
            "# secret key = \"\"\"\na = 1\n",
            "# secret key = {\na = 1\n",
            "x = 1 secret key = \"\"\"\na = 1\n",
            "note = \"\"\"\nsecret key = 1\n\"\"\"\n",
            "#scripts allow\nk = ${ \"secret\" }\n"})
    void openHitsShortenWarnings(@NotNull final String text) {
        final SecretHits hits = hits(text);
        assertThat(hits.allModifiers()).isFalse();
        assertThat(hits.shortensWarnings()).isTrue();
    }

    @ParameterizedTest(name = "[{index}]")
    @DisplayName("ordinary words and an empty file have no hit")
    @ValueSource(strings = {"", "[socket]\nsecure = true\nsecured = true\n", "client-secret = 1\n"})
    void ordinaryWordsAreNoHits(@NotNull final String text) {
        final SecretHits hits = hits(text);
        assertThat(hits.isEmpty()).isTrue();
        assertThat(hits.allModifiers()).isTrue();
        assertThat(hits.shortensWarnings()).isFalse();
    }

    @Test
    @DisplayName("every file of a load is searched")
    void everyFileIsSearched() {
        final SecretHits hits = CheckedLoad.of(Map.of(
                CheckedLoad.ROOT, "#xini 1\n#include 'b.xini'\na = 1\n",
                "b.xini", "#xini 1\n# secret key = \"\"\"\n")).hits();
        assertThat(hits.files()).isEqualTo(2);
        assertThat(hits.shortensWarnings()).isTrue();
    }

    @Test
    @DisplayName("5,000 nested brackets around a hit need no recursion")
    @Timeout(60)
    void deepNestingNeedsNoRecursion() {
        final String text = "a = " + "[".repeat(5_000) + "\"secret\"" + "]".repeat(5_000) + "\n";
        assertThat(hits(text).isEmpty()).isFalse();
    }

    @Test
    @DisplayName("cancellation is observed at least once for each 1,024 hits")
    void cancellationIsPolled() {
        final CheckedLoad load = CheckedLoad.of("#xini 1\n" + "# secret\n".repeat(10_240));
        final AtomicInteger polls = new AtomicInteger();
        final SecretHits hits = SecretHits.of(load.graph(), () -> {
            polls.incrementAndGet();
            return false;
        });
        assertThat(hits.isEmpty()).isFalse();
        assertThat(polls.get()).isGreaterThanOrEqualTo(10);
        assertThatThrownBy(() -> SecretHits.of(load.graph(), () -> true)).isInstanceOf(CancelledException.class);
    }

    /**
     * Searches one file of the XINI level.
     *
     * @param text text below the header line
     * @return its hits
     */
    @NotNull
    private static SecretHits hits(@NotNull final String text) {
        return CheckedLoad.of("#xini 1\n" + text).hits();
    }
}
