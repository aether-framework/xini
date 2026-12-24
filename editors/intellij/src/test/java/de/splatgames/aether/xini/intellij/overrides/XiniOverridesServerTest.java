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

package de.splatgames.aether.xini.intellij.overrides;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Tests what the plugin takes from an answer about overridden keys.
 *
 * <p>The answers are filled as the platform fills them from JSON: a part the server leaves out is {@code null}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The answer about overridden keys")
class XiniOverridesServerTest {

    @Test
    @DisplayName("keeps keys and places in the order of the server")
    void readsAnAnswer() {
        final XiniOverridesServer.Answer answer = answer(true, key("db.port", range(3, 9, 3, 13),
                List.of(location("file:///z.xini", range(2, 0, 2, 4)), location("file:///a.xini", range(5, 1, 5, 5))),
                List.of(location("file:///app.xini", range(7, 2, 7, 6)))));

        assertEquals(new KeyOverrides(true, List.of(new KeyOverrides.Key("db.port", new KeyOverrides.Place(3, 9, 3, 13),
                List.of(new KeyOverrides.Target("file:///z.xini", 2, 0),
                        new KeyOverrides.Target("file:///a.xini", 5, 1)),
                List.of(new KeyOverrides.Target("file:///app.xini", 7, 2))))), answer.read());
    }

    @ParameterizedTest
    @MethodSource("unusable")
    @DisplayName("is empty and not complete without a usable key")
    void takesUnusableAnswersAsEmpty(@NotNull final XiniOverridesServer.Answer answer) {
        assertEquals(new KeyOverrides(false, List.of()), answer.read());
    }

    @Test
    @DisplayName("skips places that lead nowhere and keeps the others")
    void skipsUnusablePlaces() {
        final XiniOverridesServer.Answer answer = answer(true, key("a", range(0, 0, 0, 1),
                Arrays.asList(null, location("file:///x.xini", null), location(null, range(1, 2, 1, 3)),
                        location("file:///b.xini", range(1, 2, 1, 3))), null));

        assertEquals(new KeyOverrides(true, List.of(new KeyOverrides.Key("a", new KeyOverrides.Place(0, 0, 0, 1),
                List.of(new KeyOverrides.Target("file:///b.xini", 1, 2)), List.of()))), answer.read());
    }

    @Test
    @DisplayName("and the one about uses keeps the usable places, marks the inactive ones and names the reason")
    void readsUses() {
        final XiniOverridesServer.UsesAnswer answer = new XiniOverridesServer.UsesAnswer();
        answer.places = Arrays.asList(null, place("file:///a.xini", range(1, 0, 1, 4), true), place(null,
                range(1, 0, 1, 4), false), place("file:///b.xini", null, false),
                place("file:///b.xini", range(2, 5, 2, 9), false));
        answer.reason = "`/huge.xini` cannot be read.";

        assertEquals(new XiniOverridesServer.Uses(List.of(
                new XiniOverridesServer.Use("file:///a.xini", 1, 0, 1, 4, true),
                new XiniOverridesServer.Use("file:///b.xini", 2, 5, 2, 9, false)), "`/huge.xini` cannot be read."),
                answer.read());
        answer.complete = true;
        assertNull(answer.read().reason());
    }

    @Test
    @DisplayName("and an empty one about uses never reads as a name without uses")
    void takesNoUsesAsIncomplete() {
        assertEquals(new XiniOverridesServer.Uses(List.of(), "Not every file was searched, so uses may be missing."),
                new XiniOverridesServer.UsesAnswer().read());
    }

    /**
     * Fills a place of a name.
     *
     * @param uri address of the file
     * @param range part of the file
     * @param inactive whether it stands in an inactive branch
     * @return the place
     */
    @NotNull
    private static XiniOverridesServer.NamePlace place(@Nullable final String uri,
                                                       @Nullable final XiniOverridesServer.Range range,
                                                       final boolean inactive) {
        final XiniOverridesServer.NamePlace place = new XiniOverridesServer.NamePlace();
        place.uri = uri;
        place.range = range;
        place.inactive = inactive;
        return place;
    }

    /**
     * Returns answers in which no key can be used.
     *
     * @return the answers
     */
    @NotNull
    static Stream<XiniOverridesServer.Answer> unusable() {
        return Stream.of(new XiniOverridesServer.Answer(), answer(false),
                answer(false, null, key(null, null, null, null)), answer(false, key("a", null, null, null)),
                answer(false, key("a", new XiniOverridesServer.Range(), null, null)),
                answer(false, key(null, range(0, 0, 0, 1), null, null)),
                answer(false, key("a", range(-1, 0, 0, 1), null, null)));
    }

    /**
     * Fills an answer.
     *
     * @param complete whether the server has read every file
     * @param keys its keys
     * @return the answer
     */
    @NotNull
    private static XiniOverridesServer.Answer answer(final boolean complete,
                                                     @Nullable final XiniOverridesServer.Key... keys) {
        final XiniOverridesServer.Answer answer = new XiniOverridesServer.Answer();
        answer.complete = complete;
        answer.keys = Arrays.asList(keys);
        return answer;
    }

    /**
     * Fills a key.
     *
     * @param name its name
     * @param range its place
     * @param overrides places it overrides
     * @param overriddenBy places that override it
     * @return the key
     */
    @NotNull
    private static XiniOverridesServer.Key key(@Nullable final String name,
                                               @Nullable final XiniOverridesServer.Range range,
                                               @Nullable final List<XiniOverridesServer.Location> overrides,
                                               @Nullable final List<XiniOverridesServer.Location> overriddenBy) {
        final XiniOverridesServer.Key key = new XiniOverridesServer.Key();
        key.name = name;
        key.range = range;
        key.overrides = overrides;
        key.overriddenBy = overriddenBy;
        return key;
    }

    /**
     * Fills a place.
     *
     * @param uri address of the file
     * @param range part of the file
     * @return the place
     */
    @NotNull
    private static XiniOverridesServer.Location location(@Nullable final String uri,
                                                         @Nullable final XiniOverridesServer.Range range) {
        final XiniOverridesServer.Location location = new XiniOverridesServer.Location();
        location.uri = uri;
        location.range = range;
        return location;
    }

    /**
     * Fills a range.
     *
     * @param line line of its start
     * @param character character of its start
     * @param endLine line of its end
     * @param endCharacter character of its end
     * @return the range
     */
    @NotNull
    private static XiniOverridesServer.Range range(final int line, final int character, final int endLine,
                                                   final int endCharacter) {
        final XiniOverridesServer.Range range = new XiniOverridesServer.Range();
        range.start = new XiniOverridesServer.Position();
        range.start.line = line;
        range.start.character = character;
        range.end = new XiniOverridesServer.Position();
        range.end.line = endLine;
        range.end.character = endCharacter;
        return range;
    }
}
