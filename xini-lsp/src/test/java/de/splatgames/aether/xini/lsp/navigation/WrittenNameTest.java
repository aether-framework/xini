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
import de.splatgames.aether.nodes.ide.highlight.HighlightModifier;
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins that a written name means what the checker resolves it to: a module or an import alias that spells a built-in
 * name, a value written to a secret key, a unit that spells a method and an own function that spells a method.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class WrittenNameTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * What every script fixture starts with.
     */
    private static final String HEAD = "#xini 1\n#scripts allow\n";

    @ParameterizedTest
    @DisplayName("a module that is named like a quantity type owns its own type, not the library")
    @ValueSource(strings = {"duration", "size"})
    void moduleNameIsNoOwnerType(@NotNull final String module) {
        final MapFileLoader disk = new MapFileLoader().put("file:///w/b.xini", "#xini 1\n#module " + module
                + "\n#scripts allow\nscript { pub type Small = int; }\n");
        final String text = HEAD + "#include 'b.xini'\nscript { fn f() -> int = " + module + "::Small::MAX; }\n";
        try (XiniAnalysis fixture = open(text, disk)) {
            final int caret = text.indexOf("MAX");
            assertThat(inLibrary(fixture, caret, "numeric/integer")).isTrue();
            assertThat(inLibrary(fixture, caret, "quantity")).isFalse();
        }
    }

    @Test
    @DisplayName("an import alias that is spelled like a built-in name means the import before ::")
    void aliasBeforeColons() {
        final MapFileLoader disk = new MapFileLoader().put("file:///w/b.xini", "#xini 1\n#module b\n#scripts allow\n"
                + "script { pub type A = int; pub enum V { Int(long), Other } }\n");
        final String text = HEAD + "#include 'b.xini'\nscript { use b::A as duration; use b::V as Value;\n"
                + "use b::V as V2; fn f() -> int = duration::MAX;\n"
                + "fn h(v: V2) -> bool = match v { Value::Int(_) => true, Value::Other => false };\n"
                + "fn k(v: Value) -> bool = true; }\n";
        try (XiniAnalysis fixture = open(text, disk)) {
            assertThat(inLibrary(fixture, text.indexOf("duration::MAX"), "")).isFalse();
            assertThat(inLibrary(fixture, text.indexOf("MAX"), "quantity")).isFalse();
            assertThat(inLibrary(fixture, text.indexOf("Value::Int"), "")).isFalse();
            assertThat(inLibrary(fixture, text.indexOf("Int(_)"), "config/value")).isFalse();
            assertThat(inLibrary(fixture, text.indexOf("Value::Other"), "")).isFalse();
            assertThat(inLibrary(fixture, text.indexOf("v: Value") + 3, "config/value")).isTrue();
        }
    }

    @ParameterizedTest
    @DisplayName("a value that is written to a secret key answers like any other")
    @ValueSource(strings = {
            "mut fn f() { self.l = [int::MAX]; }",
            "mut fn f() { self.l[0] = int::MAX; }",
            "fn g() { self.t = u16::MAX; }"})
    void secretWrite(@NotNull final String function) {
        final String text = HEAD + "[s]\nsecret t: int = 1\nsecret l: List<int> = [1]\n" + function + "\n";
        // the plain text has every place at the same offset
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text);
             XiniAnalysis plain = XiniAnalysis.open(ROOT, text.replace("secret ", "       "))) {
            final int constant = text.lastIndexOf("MAX");
            for (final int offset : new int[] {text.lastIndexOf("::") - 1, constant}) {
                assertThat(fixture.analysis().hover(new FilePosition(fixture.file(), offset), Cancellation.none()))
                        .isNotNull()
                        .isEqualTo(plain.analysis().hover(new FilePosition(plain.file(), offset), Cancellation.none()));
                assertThat(fixture.analysis().definition(new FilePosition(fixture.file(), offset),
                        Cancellation.none())).isEqualTo(plain.analysis()
                        .definition(new FilePosition(plain.file(), offset), Cancellation.none()));
            }
            assertThat(fixture.analysis().highlights(fixture.file(), null, Cancellation.none()))
                    .anyMatch(token -> token.start() == constant && token.has(HighlightModifier.DEFAULT_LIBRARY));
        }
    }

    @Test
    @DisplayName("count() of a quantity is a method even when the quantity has a unit of that name")
    void countIsAMethod() {
        final String text = HEAD + "unit Pieces { count = 1, dozen = 12count }\nd: Pieces = 2dozen\n"
                + "a = ${ self.d.count() }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final int at = text.indexOf("count()");
            assertThat(tokensAt(fixture, at)).isEqualTo("method+defaultLibrary");
        }
    }

    @Test
    @DisplayName("an own function with the name of a method does not silence the method")
    void ownFunctionKeepsMethod() {
        final String text = HEAD + "script { fn max(a: int, b: int) -> int = a; }\na = ${ [1, 2].max() }\n"
                + "b = ${ max(1, 2) }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final int method = text.indexOf("max()");
            assertThat(tokensAt(fixture, method)).contains("defaultLibrary");
            assertThat(fixture.analysis().hover(new FilePosition(fixture.file(), method), Cancellation.none()))
                    .isNotNull();
            assertThat(tokensAt(fixture, text.lastIndexOf("max"))).doesNotContain("defaultLibrary");
        }
    }

    /**
     * Opens a document in a host that serves the library texts.
     *
     * @param text the document text
     * @param disk the other files
     * @return the fixture
     */
    @NotNull
    private static XiniAnalysis open(@NotNull final String text, @NotNull final MapFileLoader disk) {
        return XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), LibraryDocuments.over(disk));
    }

    /**
     * Reports whether the definition at an offset lies in a library part whose address contains a piece.
     *
     * @param fixture the open fixture
     * @param offset the caret offset
     * @param piece the piece of the address; empty for any library part
     * @return whether some target lies there
     */
    private static boolean inLibrary(@NotNull final XiniAnalysis fixture, final int offset,
                                     @NotNull final String piece) {
        final List<NavigationTarget> targets = fixture.analysis()
                .definition(new FilePosition(fixture.file(), offset), Cancellation.none());
        return targets.stream().map(target -> fixture.analysis().path(target.file()).value())
                .anyMatch(path -> path.startsWith("xini:") && path.contains(piece));
    }

    /**
     * Describes the token that starts at an offset.
     *
     * @param fixture the open fixture
     * @param start the offset
     * @return kind and modifiers, joined by commas
     */
    @NotNull
    private static String tokensAt(@NotNull final XiniAnalysis fixture, final int start) {
        final List<String> found = new ArrayList<>();
        for (final HighlightToken token : fixture.analysis().highlights(fixture.file(), null, Cancellation.none())) {
            if (token.start() == start) {
                final StringBuilder one = new StringBuilder(token.kind().name());
                for (final HighlightModifier modifier : HighlightModifier.standard()) {
                    if (token.has(modifier)) {
                        one.append('+').append(modifier.name());
                    }
                }
                found.add(one.toString());
            }
        }
        return String.join(",", found);
    }
}
