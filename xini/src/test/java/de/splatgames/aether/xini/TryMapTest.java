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

import de.splatgames.aether.xini.exception.XiniBindException;
import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.read.XiniResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies direct mapping and bounded collection of mapper access failures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TryMapTest {

    @Test
    void collectsTwoIndependentFailuresIntoOneUntargetedBindException() {
        final XiniResult<Pair> result = Xini.parse("#xini 1\n[s]\n").section("s").tryMap(
                section -> new Pair(section.getBoolean("enabled"), section.getString("cert")));
        final Throwable failure = org.assertj.core.api.Assertions.catchThrowable(result::valueOrThrow);
        assertAll(
                () -> assertThat(result.codes()).containsExactly("XINI5000", "XINI5000"),
                () -> assertThat(failure).isInstanceOf(XiniBindException.class),
                () -> assertThat(((XiniBindException) failure).target()).isNull());
    }

    @Test
    void preservesTheSingleAccessExceptionType() {
        final XiniResult<String> result = Xini.parse("#xini 1\n[s]\n").section("s")
                .tryMap(section -> section.getString("missing"));
        final Throwable first = org.assertj.core.api.Assertions.catchThrowable(result::valueOrThrow);
        final Throwable second = org.assertj.core.api.Assertions.catchThrowable(result::valueOrThrow);
        assertAll(
                () -> assertThat(first).isInstanceOf(XiniMissingKeyException.class),
                () -> assertThat(second).isSameAs(first),
                () -> assertThat(result.codes()).containsExactly("XINI5000"));
    }

    @Test
    void nestedSectionsAndLenientReadsShareTheRecorder() {
        final XiniResult<Pair> result = Xini.parse("#xini 1\n[s.child]\n").section("s").tryMap(
                section -> new Pair(section.section("child").getBoolean("missing"),
                        section.lenient().getString("alsoMissing")));
        assertThat(result.codes()).containsExactly("XINI5000", "XINI5000");
    }

    @Test
    void successfulMapperReturnsItsValue() {
        final XiniResult<Pair> result = Xini.parse("""
                #xini 1
                [s]
                enabled = true
                cert = cert.pem
                """).section("s").tryMap(
                section -> new Pair(section.getBoolean("enabled"), section.getString("cert")));
        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.valueOrThrow()).isEqualTo(new Pair(true, "cert.pem")),
                () -> assertThat(result.codes()).isEmpty());
    }

    @Test
    void directMapPassesExceptionsAndRejectsNull() {
        final XiniSection section = Xini.parse("#xini 1\n[s]\n").section("s");
        final IllegalStateException marker = new IllegalStateException("marker");
        assertAll(
                () -> assertThatThrownBy(() -> section.map(ignored -> {
                    throw marker;
                })).isSameAs(marker),
                () -> assertThatThrownBy(() -> section.map(ignored -> null))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("mapper returned null"));
    }

    @Test
    @DisplayName("returns a binding failure for a null mapper result")
    void tryMapRejectsANullMapperResult() {
        final XiniSection section = Xini.parse("#xini 1\n[s]\n").section("s");
        final XiniResult<Object> result = section.tryMap(ignored -> null);
        final Throwable failure = org.assertj.core.api.Assertions.catchThrowable(result::valueOrThrow);
        assertAll(
                () -> assertThat(result.codes()).containsExactly("XINI5055"),
                () -> assertThat(failure).isInstanceOf(XiniBindException.class),
                () -> assertThat(((XiniBindException) failure).target()).isNull());
    }

    @Test
    void tryMapRethrowsApplicationFailuresOnlyWhenNoAccessFailed() {
        final XiniSection section = Xini.parse("#xini 1\n[s]\n").section("s");
        final IllegalStateException marker = new IllegalStateException("marker");
        assertAll(
                () -> assertThatThrownBy(() -> section.tryMap(ignored -> {
                    throw marker;
                })).isSameAs(marker),
                () -> assertThat(section.tryMap(view -> {
                    view.getInt("missing");
                    throw marker;
                }).codes()).containsExactly("XINI5000"));
    }

    @Test
    void mapperStopsAfterTheBoundedFailurePrefix() {
        final int[] attempts = {0};
        final XiniResult<Integer> result = Xini.parse("#xini 1\n[s]\n").section("s").tryMap(section -> {
            for (int index = 0; index < 10_000; index++) {
                attempts[0]++;
                section.getInt("missing-" + index);
            }
            return attempts[0];
        });
        assertAll(
                () -> assertThat(attempts[0]).isEqualTo(102),
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.codes()).hasSize(101),
                () -> assertThat(result.codes().subList(0, 100)).allMatch("XINI5000"::equals),
                () -> assertThat(result.codes().getLast()).isEqualTo("XINI5010"));
    }

    /**
     * Mapper result fixture.
     *
     * @param enabled enabled flag
     * @param cert certificate text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Pair(boolean enabled, String cert) {
    }
}
