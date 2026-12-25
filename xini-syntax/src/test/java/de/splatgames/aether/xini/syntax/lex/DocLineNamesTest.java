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

package de.splatgames.aether.xini.syntax.lex;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies which names of a documentation line refer to a declaration.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class DocLineNamesTest {

    @Test
    @DisplayName("a name in square brackets, a path and the names behind @see and @param refer to something")
    void findsNames() {
        assertAll(
                () -> assertThat(DocLineNames.of("/// Joins [a] and [List::push].")).containsExactly(
                        new DocLineNames.Name(11, 12), new DocLineNames.Name(19, 29)),
                () -> assertThat(names("//! Uses [server.port] and [my-key].")).containsExactly("server.port",
                        "my-key"),
                () -> assertThat(names("/// @see half")).containsExactly("half"),
                () -> assertThat(names("///@see List::push()")).containsExactly("List::push"),
                () -> assertThat(names("/// @param cores the number of [cores]")).containsExactly("cores", "cores"),
                () -> assertThat(names("/// Calls [take()] on [Box<T>].")).containsExactly("take", "Box"),
                () -> assertThat(names("/// ![a] and [ä]")).containsExactly("a", "ä"));
    }

    @Test
    @DisplayName("code, escapes, addresses, links, task boxes and footnotes refer to nothing")
    void leavesOtherBracketsAlone() {
        assertAll(
                () -> assertThat(names("/// Code `[a]` and ``x ` [b]``, open ` [c].")).containsExactly("c"),
                () -> assertThat(names("/// Escaped \\[a] here.")).isEmpty(),
                () -> assertThat(names("/// See <https://example.org/[a]>.")).isEmpty(),
                () -> assertThat(names("/// A [text](https://example.org) and [b](c).")).isEmpty(),
                () -> assertThat(names("/// - [ ] open")).isEmpty(),
                () -> assertThat(names("/// - [x] done")).isEmpty(),
                () -> assertThat(names("/// Note [1] and [c]: d")).isEmpty(),
                () -> assertThat(names("/// @see")).isEmpty(),
                () -> assertThat(names("/// @since 0.2.0")).isEmpty(),
                () -> assertThat(names("/// ```")).isEmpty(),
                () -> assertThat(names("///     let a = [b];")).isEmpty(),
                () -> assertThat(names("//")).isEmpty(),
                () -> assertThat(names("///")).isEmpty());
    }

    /**
     * Returns the texts of the names of a line.
     *
     * @param line the line
     * @return the names as written
     */
    @NotNull
    private static List<String> names(@NotNull final String line) {
        final List<String> texts = new ArrayList<>();
        for (final DocLineNames.Name name : DocLineNames.of(line)) {
            texts.add(line.substring(name.start(), name.end()));
        }
        return texts;
    }
}
