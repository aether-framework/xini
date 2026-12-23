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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that the site found for one caret is the one the sites of the whole file give there.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class SiteAtCaretTest {

    /**
     * A document with every kind of site.
     */
    private static final String TEXT = """
            #xini 1.1
            #module app.main
            #include 'lib.xini'
            #scripts allow
            #define LIMIT 3
            /// Time of the server.
            unit Ticks: long { t = 1, sec = 20t }
            limit: int = 10
            limit: int = 11
            script {
                use app.lib::twice;
                /// Adds two numbers.
                fn add(a: int, b: int) -> int { let c = a + b; c }
                struct P { x: int }
                enum Shape { Dot, Circle(int, string) }
                impl P { fn moved(self, by: int) -> P { P { x: self.x + by } } }
                impl P { fn moved(self) -> P { self } fn far(self) -> bool { self.x > LIMIT } }
                const FOUR: int = twice(2);
                fn add(a: int) -> int { a }
                fn area(s: Shape) -> int { match s { Shape::Dot => 0, Shape::Circle(r, _) => r * FOUR } }
            }
            [server]
            @Range(min = 1, max = 9)
            port: int = 8080
            override host = "root"
            pause: Ticks = 5sec
            pauses: list<Ticks> = [1sec, 2t, 3 sec]
            total = ${ add(root.server.port, limit) }
            total = ${ root.limit }
            #if DEBUG
            debug = true
            #elif LIMIT > 2
            debug = ${ LIMIT }
            #endif
            [server.inner]
            point = ${ P { x: 1 }.moved(max(1, 2)) }
            fn fee(amount: int) -> int { [1, 2].map(|x| x * amount).len() * root.shared.rate }
            check small = root.server.port < 9000
            broken = ${ add(1, }
            """;

    /**
     * The included file.
     */
    private static final String LIBRARY = """
            #xini 1.1
            #module app.lib
            #scripts allow
            script { pub fn twice(a: int) -> int { a * 2 } }
            [server]
            host = "lib"
            [shared]
            rate: int = 3
            """;

    /**
     * Texts a random edit inserts.
     */
    private static final List<String> PIECES = List.of("{", "}", "\"", "\n", "#", "[", "]", ")", "script {\n", "x",
            "${ ", "#if DEBUG\n", "#endif\n", "[server]\n", "port = 1\n", "fn add() -> int { 1 }\n", "::", ".");

    @Test
    @DisplayName("the site at every caret of a file is the one of its whole index")
    void everyCaret() {
        final Map<String, Integer> kinds = new TreeMap<>();
        compare(TEXT, 0, 1, kinds);
        assertThat(kinds.keySet()).as("kinds of sites met").hasSizeGreaterThan(12);
    }

    @Test
    @DisplayName("the site at a caret of a broken file is the one of its whole index")
    void brokenFiles() {
        final Random random = new Random(7);
        final Map<String, Integer> kinds = new TreeMap<>();
        for (int round = 0; round < 60; round++) {
            String text = TEXT;
            for (int edit = random.nextInt(4); edit >= 0; edit--) {
                final int at = random.nextInt(text.length());
                final int end = Math.min(text.length(), at + random.nextInt(12));
                text = text.substring(0, at) + PIECES.get(random.nextInt(PIECES.size()))
                        + text.substring(random.nextBoolean() ? end : at);
            }
            compare(text, random.nextInt(9), 9, kinds);
        }
        assertThat(kinds.values().stream().mapToInt(Integer::intValue).sum()).as("sites met").isGreaterThan(3_000);
    }

    /**
     * Compares both ways to a site at the carets of a text.
     *
     * @param text the text
     * @param first the first caret
     * @param step the distance of the carets
     * @param kinds receives how often each kind of site was met
     */
    private static void compare(@NotNull final String text, final int first, final int step,
                                @NotNull final Map<String, Integer> kinds) {
        final LanguageFeatures probing = XiniLanguageFeatures.builder(XiniParseOptions.defaults())
                .documentHighlights((context, _) -> {
                    try (NavigationLoad load = NavigationLoad.open(context)) {
                        assertThat(load).isNotNull();
                        final SiteIndex whole = SiteIndex.of(load.load(), load.document());
                        for (int caret = first; caret <= text.length(); caret += step) {
                            final Site expected = whole.at(caret);
                            assertThat(SiteIndex.at(load.load(), load.document(), caret))
                                    .as("caret %d of %n%s", caret, text).isEqualTo(expected);
                            if (expected != null) {
                                kinds.merge(expected.getClass().getSimpleName(), 1, Integer::sum);
                            }
                        }
                    }
                    return List.of();
                })
                .build();
        final MapFileLoader loader = new MapFileLoader().put("file:///w/lib.xini", LIBRARY);
        try (XiniAnalysis server = XiniAnalysis.open("file:///w/main.xini", text, probing, loader)) {
            assertThat(server.analysis().documentHighlights(new FilePosition(server.file(), 0), Cancellation.none()))
                    .isEmpty();
        }
    }
}
