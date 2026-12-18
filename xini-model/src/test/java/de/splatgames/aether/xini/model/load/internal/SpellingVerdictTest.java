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

package de.splatgames.aether.xini.model.load.internal;

import de.splatgames.aether.nodes.source.ResourceId;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the textual comparison of include requests with the identities found for them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SpellingVerdictTest {

    @ParameterizedTest(name = "[{index}] {0} against {1} is {2}")
    @DisplayName("a request is classified against the trailing or complete names of the identity")
    @CsvSource({
            "base.xini, mem:/base.xini, EXACT",
            "conf/db.xini, file:///srv/app/conf/db.xini, EXACT",
            "conf/DB.xini, file:///srv/app/conf/db.xini, CASE",
            "Conf/db.xini, file:///srv/app/conf/db.xini, CASE",
            "conf/db.xini, file:///srv/App/conf/db.xini, EXACT",
            "./conf//db.xini, file:///srv/app/conf/db.xini, EXACT",
            "./Conf/./db.xini, file:///srv/app/conf/db.xini, CASE",
            "../shared/db.xini, file:///srv/shared/db.xini, EXACT",
            "../../Shared/db.xini, file:///srv/shared/db.xini, CASE",
            "conf/Gone/../db.xini, file:///srv/app/conf/db.xini, EXACT",
            "conf/gone/../DB.xini, file:///srv/app/conf/db.xini, CASE",
            "conf\\db.xini, file:///srv/app/conf/db.xini, EXACT",
            "conf\\DB.xini, file:///srv/app/conf/db.xini, CASE",
            "a.xini, file:///srv/b.xini, OTHER",
            "alias.xini, file:///srv/target.xini, OTHER",
            "Conf/alias.xini, file:///srv/conf/target.xini, OTHER",
            "a/b/c.xini, mem:/c.xini, OTHER"
    })
    void relativeRequests(@NotNull final String request, @NotNull final String identity,
                          @NotNull final SpellingVerdict expected) {
        assertThat(SpellingVerdict.of(request, ResourceId.parse(identity))).isEqualTo(expected);
    }

    @ParameterizedTest(name = "[{index}] {0} against {1} is {2}")
    @DisplayName("an absolute request compares every name and ignores the drive")
    @CsvSource({
            "/srv/app/db.xini, file:///srv/app/db.xini, EXACT",
            "/Srv/app/db.xini, file:///srv/app/db.xini, CASE",
            "/srv/../srv/app/db.xini, file:///srv/app/db.xini, EXACT",
            "/../srv/app/db.xini, file:///srv/app/db.xini, EXACT",
            "/app/db.xini, file:///srv/app/db.xini, OTHER",
            "/mnt/srv/app/db.xini, file:///srv/app/db.xini, OTHER",
            "C:/app/db.xini, file:///c:/app/db.xini, EXACT",
            "c:\\app\\db.xini, file:///c:/app/db.xini, EXACT",
            "c:/App/db.xini, file:///c:/app/db.xini, CASE",
            "/C:/app/db.xini, file:///c:/app/db.xini, EXACT",
            "d:/app/db.xini, file:///srv/app/db.xini, OTHER"
    })
    void absoluteRequests(@NotNull final String request, @NotNull final String identity,
                          @NotNull final SpellingVerdict expected) {
        assertThat(SpellingVerdict.of(request, ResourceId.parse(identity))).isEqualTo(expected);
    }

    @Test
    @DisplayName("the normal form alone is NORM and case on top of it is CASE")
    void normalForms() {
        assertAll(
                () -> assertThat(SpellingVerdict.ofPath("caf\u00e9.xini", "/srv/cafe\u0301.xini"))
                        .isEqualTo(SpellingVerdict.NORM),
                () -> assertThat(SpellingVerdict.ofPath("cafe\u0301.xini", "/srv/caf\u00e9.xini"))
                        .isEqualTo(SpellingVerdict.NORM),
                () -> assertThat(SpellingVerdict.ofPath("CAF\u00c9.xini", "/srv/cafe\u0301.xini"))
                        .isEqualTo(SpellingVerdict.CASE),
                () -> assertThat(SpellingVerdict.ofPath("Conf/caf\u00e9.xini", "/srv/conf/cafe\u0301.xini"))
                        .isEqualTo(SpellingVerdict.CASE),
                () -> assertThat(SpellingVerdict.ofPath("caf\u00e9/Db.xini", "/srv/cafe\u0301/db.xini"))
                        .isEqualTo(SpellingVerdict.CASE),
                () -> assertThat(SpellingVerdict.ofPath("stra\u00dfe.xini", "/srv/STRASSE.xini"))
                        .isEqualTo(SpellingVerdict.OTHER));
    }

    @Test
    @DisplayName("a host in an identity is no directory name")
    void authorityIsNoName() {
        assertAll(
                () -> assertThat(SpellingVerdict.of("Share/a.xini", ResourceId.parse("file://server/share/a.xini")))
                        .isEqualTo(SpellingVerdict.CASE),
                () -> assertThat(SpellingVerdict.of("Server/share/a.xini",
                        ResourceId.parse("file://server/share/a.xini"))).isEqualTo(SpellingVerdict.OTHER));
    }

    @ParameterizedTest(name = "[{index}] \"{0}\"")
    @DisplayName("a request without a name has nothing to compare")
    @ValueSource(strings = {"", ".", "/", "..", "a/..", "c:", "\\"})
    void requestsWithoutName(@NotNull final String request) {
        assertThat(SpellingVerdict.of(request, ResourceId.parse("mem:/a.xini"))).isEqualTo(SpellingVerdict.OTHER);
    }

    @Test
    @DisplayName("an identity that is not hierarchical has no comparable path")
    void opaqueIdentity() {
        assertThat(SpellingVerdict.of("a.xini", ResourceId.parse("db:a.xini"))).isEqualTo(SpellingVerdict.OTHER);
    }

    @ParameterizedTest(name = "[{index}] {0} becomes {2}")
    @DisplayName("the actual spelling keeps the shape of the request")
    @CsvSource({
            "conf/DB.xini, file:///srv/conf/db.xini, conf/db.xini",
            "./Conf/x/../db.xini, file:///srv/conf/db.xini, conf/db.xini",
            "../../Conf/db.xini, file:///srv/conf/db.xini, ../../conf/db.xini",
            "/Srv/db.xini, file:///srv/db.xini, /srv/db.xini",
            "c:/App/db.xini, file:///c:/app/db.xini, c:/app/db.xini"
    })
    void actualSpelling(@NotNull final String request, @NotNull final String identity,
                        @NotNull final String expected) {
        assertThat(SpellingVerdict.actualSpelling(request, ResourceId.parse(identity))).isEqualTo(expected);
    }

    @Test
    @DisplayName("the actual spelling exists only for a difference in case")
    void actualSpellingNeedsCase() {
        assertAll(
                () -> assertThatThrownBy(() -> SpellingVerdict.actualSpelling("a", ResourceId.parse("mem:/a")))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> SpellingVerdict.actualSpelling("b", ResourceId.parse("mem:/a")))
                        .isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    @DisplayName("null arguments are rejected by name")
    @SuppressWarnings("DataFlowIssue")
    void rejectsNulls() {
        final ResourceId identity = ResourceId.parse("mem:/a");
        assertAll(
                () -> assertThatThrownBy(() -> SpellingVerdict.of(null, identity))
                        .isInstanceOf(NullPointerException.class).hasMessage("request"),
                () -> assertThatThrownBy(() -> SpellingVerdict.of("a", null))
                        .isInstanceOf(NullPointerException.class).hasMessage("identity"),
                () -> assertThatThrownBy(() -> SpellingVerdict.ofPath(null, "a"))
                        .isInstanceOf(NullPointerException.class).hasMessage("request"),
                () -> assertThatThrownBy(() -> SpellingVerdict.ofPath("a", null))
                        .isInstanceOf(NullPointerException.class).hasMessage("foundPath"));
    }
}
