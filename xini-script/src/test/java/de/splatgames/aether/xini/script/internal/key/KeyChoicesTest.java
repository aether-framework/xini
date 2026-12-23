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

package de.splatgames.aether.xini.script.internal.key;

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.script.KeyPlace;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies which names a script can write behind a section.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(60)
class KeyChoicesTest {

    @NotNull
    private static String names(@NotNull final KeyLoads loads, @Nullable final String module,
                                @NotNull final String section, @Nullable final String own,
                                @NotNull final KeyPlace.Use use) {
        final KeyPlace place = new KeyPlace(loads.file("root.xini"), module == null ? null
                : loads.file(module).resource(), section.isEmpty() ? XiniPath.root() : XiniPath.parse(section),
                own == null ? null : XiniPath.parse(own), use);
        return loads.load().evaluator().get(XiniScriptQueries.KEY_CHOICES, place).stream()
                .map(choice -> choice.name() + (choice.key() == null ? "" : "=") + (choice.section() ? "." : ""))
                .collect(Collectors.joining(" "));
    }

    @Test
    @DisplayName("a section lists its keys and the sections below it, without checks")
    void section() {
        final KeyLoads loads = KeyLoads.script("""
                port = 80
                twice = ${ root.port * 2 }
                fn f(n: int) -> int = n
                check c = true
                [a]
                n = 5
                [a.b]
                deep = 1
                """);
        assertThat(names(loads, null, "", null, KeyPlace.Use.READ)).isEqualTo("a. f= port= twice=");
        assertThat(names(loads, null, "a", null, KeyPlace.Use.READ)).isEqualTo("n= b.");
        assertThat(names(loads, null, "none", null, KeyPlace.Use.READ)).isEmpty();
    }

    @Test
    @DisplayName("a computed value is not offered itself or what leads back to it")
    void cycles() {
        final KeyLoads loads = KeyLoads.script("""
                price = 80
                tax = ${ root.price / 5 }
                total = ${ root.price + root.tax }
                shown = ${ root.f() }
                fn f() -> int = root.total
                """);
        assertThat(names(loads, null, "", "total", KeyPlace.Use.READ)).isEqualTo("price= tax=");
        assertThat(names(loads, null, "", "tax", KeyPlace.Use.READ)).isEqualTo("price=");
        assertThat(names(loads, null, "", "shown", KeyPlace.Use.READ)).isEqualTo("f= price= tax= total=");
    }

    @Test
    @DisplayName("an assignment gets written values only that nothing protects")
    void writable() {
        final KeyLoads loads = KeyLoads.files("root.xini", KeyLoads.ALLOW + """
                #include "base.xini"
                open = 1
                read-only fixed = 2
                local hidden = 3
                twice = ${ 2 }
                fn f() -> int = 1
                """, "base.xini", "#xini 1\nfinal last = 4\nfree = 5\n");
        assertThat(names(loads, null, "", null, KeyPlace.Use.WRITE).split(" "))
                .containsExactlyInAnyOrder("open=", "free=");
        assertThat(names(loads, null, "", null, KeyPlace.Use.READ).split(" ")).containsExactlyInAnyOrder("open=",
                "fixed=", "hidden=", "twice=", "f=", "last=", "free=");
    }

    @Test
    @DisplayName("a module name reaches the public keys of its file only, and a script that does not run is left out")
    void modules() {
        final KeyLoads loads = KeyLoads.files("root.xini", KeyLoads.ALLOW + """
                #include "base.xini"
                own = 1
                """, "base.xini", """
                #xini 1
                #module base
                shared = 4
                local mine = 5
                fn f() -> int = 1
                """);
        assertThat(names(loads, "base.xini", "", null, KeyPlace.Use.READ)).isEqualTo("shared=");
        assertThat(names(loads, "base.xini", "", null, KeyPlace.Use.WRITE)).isEmpty();
    }
}
