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

package de.splatgames.aether.xini.lsp.rename;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a rename follows the names in documentation comments and changes no other text of them.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class RenameDocumentationTest {

    @ParameterizedTest(name = "{0}")
    @DisplayName("the references change with the name and nothing else in the comment does")
    @CsvSource(delimiter = '~', value = {
            "/// See [b], `[b]`, b, [b](https://b.org) and [root.b].\\n///\\n/// @see b\\na = 1\\n^b = 2"
                    + "~ /// See [c], `[b]`, b, [b](https://b.org) and [root.c].\\n///\\n/// @see c\\na = 1\\nc = 2",
            "/// See [s] and [s.k].\\na = 1\\n[^s]\\nk = 2"
                    + "~ /// See [c] and [c.k].\\na = 1\\n[c]\\nk = 2",
            "/// By [^b].\\na = 1\\nb = 2~ /// By [c].\\na = 1\\nc = 2",
            "script {\\n/// Takes [n], not n.\\n/// @param n the n\\nfn f(^n: int) -> int = n;\\n}"
                    + "~ script {\\n/// Takes [c], not n.\\n/// @param c the n\\nfn f(c: int) -> int = c;\\n}",
            "/// See [f] and [E::a].\\nx = 1\\nscript { fn ^f() -> int = 1; enum E { a } }"
                    + "~ /// See [c] and [E::a].\\nx = 1\\nscript { fn c() -> int = 1; enum E { a } }",
            "/// See [E::a] and [E].\\nx = 1\\nscript { enum E { ^a } }"
                    + "~ /// See [E::c] and [E].\\nx = 1\\nscript { enum E { c } }",
            "/// See [U::b] and [U].\\nx = 1\\nunit ^U: int { b = 1 }"
                    + "~ /// See [c::b] and [c].\\nx = 1\\nunit c: int { b = 1 }",
            "/// See <https://x.org/[b]>, <mailto:a[b]@x.org> and [b].\\na = 1\\n^b = 2"
                    + "~ /// See <https://x.org/[b]>, <mailto:a[b]@x.org> and [c].\\na = 1\\nc = 2",
            "/// Below [max] and [path].\\nmin = 1\\n^max = 10\\npath = x"
                    + "~ /// Below [c] and [path].\\nmin = 1\\nc = 10\\npath = x",
            "//! About [b].\\na = 1\\n//! Not about [b].\\n^b = 2"
                    + "~ //! About [c].\\na = 1\\n//! Not about [b].\\nc = 2"})
    void renamed(@NotNull final String before, @NotNull final String after) {
        final String head = "#xini 1.1\n#scripts allow\n";
        try (RenameFixture files = RenameFixture.open("a.xini", head + before.replace("\\n", "\n") + "\n")) {
            assertThat(files.renamed("c")).containsEntry("a.xini", head + after.replace("\\n", "\n") + "\n");
        }
    }

    @Test
    @DisplayName("a comment of an including file follows the name of the included one")
    void otherFile() {
        try (RenameFixture files = RenameFixture.open("a.xini", "#xini 1.1\n^b = 2\n", "b.xini",
                "#xini 1.1\n#include 'a.xini'\n/// See [b].\na = 1\n")) {
            assertThat(files.renamed("c")).containsEntry("a.xini", "#xini 1.1\nc = 2\n")
                    .containsEntry("b.xini", "#xini 1.1\n#include 'a.xini'\n/// See [c].\na = 1\n");
        }
    }
}
