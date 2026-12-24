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

package de.splatgames.aether.xini.script.type;

import de.splatgames.aether.xini.script.name.NearNames;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies which names the library module has for a version and which version a path needs.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class PreludeNamesTest {
    @ParameterizedTest(name = "{0} exists since {1}, its path since {2}")
    @CsvSource({"clamp, 0, 1", "Some, 0, 1", "None, 0, 1", "Ok, 0, 1", "Err, 0, 1", "assert, 0, 1",
            "nothing_like_it, -1, 1", "List, -1, 1", "NaN, -1, 1", "'', -1, 1"})
    @DisplayName("a name has the version that added it, and its path needs at least the first ranked version")
    void namesHaveVersions(@NotNull final String name, final int minor, final int path) {
        assertAll(
                () -> assertThat(PreludeNames.minorOf(name)).isEqualTo(minor),
                () -> assertThat(PreludeNames.pathMinor(name)).isEqualTo(path),
                () -> assertThat(PreludeNames.isVisible(name, 0)).isEqualTo(minor == 0)
        );
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"assert", "fail", "todo", "unreachable"})
    @DisplayName("the four functions that stop a script are check functions")
    void checkFunctions(@NotNull final String name) {
        assertThat(PreludeNames.isCheckFunction(name)).isTrue();
    }

    @Test
    @DisplayName("another function is no check function, and a path names the module")
    void otherFunctions() {
        assertAll(
                () -> assertThat(PreludeNames.isCheckFunction("clamp")).isFalse(),
                () -> assertThat(PreludeNames.isCheckFunction("assert_eq")).isFalse(),
                () -> assertThat(PreludeNames.path("clamp")).isEqualTo("xini.prelude::clamp"),
                () -> assertThat(NearNames.closest("clmp", PreludeNames.values(1))).isEqualTo("clamp"),
                () -> assertThat(NearNames.closest("qqqqqqqq", PreludeNames.values(1))).isNull()
        );
    }

    @Test
    @DisplayName("a member is a type or a value, never both, so that an import binds one name in one namespace")
    void membersHaveOneNamespace() {
        assertAll(
                () -> assertThat(BuiltinSignatures.standard().preludeNames()).noneMatch(CheckType::isBuiltInName),
                () -> assertThat(List.of("Some", "None", "Ok", "Err")).noneMatch(CheckType::isBuiltInName),
                () -> assertThat(PreludeNames.namespaceOf("List")).isEqualTo(XiniNamespace.TYPE),
                () -> assertThat(PreludeNames.namespaceOf("int")).isEqualTo(XiniNamespace.TYPE),
                () -> assertThat(PreludeNames.namespaceOf("clamp")).isEqualTo(XiniNamespace.VALUE),
                () -> assertThat(PreludeNames.namespaceOf("Ok")).isEqualTo(XiniNamespace.VALUE)
        );
    }
}
