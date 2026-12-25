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

package de.splatgames.aether.xini.intellij;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the reading of an index file with the hand-written fixture.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class XiniLibraryIndexTest {

    /**
     * Text of ten characters for the damaged cases.
     */
    private static final String TEXT = "0123456789";

    /**
     * First line of the index of {@link #TEXT}.
     */
    private static final String HEAD = "xini-library-index\t2\t10\t1584875013\n";

    @Test
    @DisplayName("reads tokens, links, documentation and foldable parts")
    void readsEveryKind() {
        final XiniLibraryIndex box = fixture("box");

        assertEquals(9, box.tokens().size());
        assertEquals(new XiniLibraryIndex.Token(0, 5, "macro", List.of()), box.tokens().getFirst());
        assertEquals(new XiniLibraryIndex.Token(73, 76, "type", List.of("declaration", "defaultLibrary")),
                box.tokens().get(4));
        assertEquals(List.of(new XiniLibraryIndex.Link(62, 65, "xini:lid", 57, 60),
                new XiniLibraryIndex.Link(94, 97, "xini:box", 73, 76),
                new XiniLibraryIndex.Link(109, 112, "xini:lid", 57, 60)), box.links());
        assertEquals(List.of(new XiniLibraryIndex.Fold(32, 79)), box.folds());
        assertEquals(new XiniLibraryIndex.Hover(73, 76, new XiniPage("type", new XiniPage.Place("xini:box", null),
                "type Box<T>", List.of(new XiniPage.Token(0, 4, "keyword", List.of(), null),
                        new XiniPage.Token(5, 8, "type", List.of("declaration"), null)),
                null, "Keeps a\tvalue, not a \\ path.", List.of(), null, null)), box.hovers().get(1));
    }

    @Test
    @DisplayName("offsets count UTF-16 units and a link ends on the declared name of the other text")
    void linksEndOnNames() {
        final XiniLibraryIndex.Link toLid = fixture("box").links().getFirst();
        final XiniLibraryIndex.Link toBox = fixture("lid").links().getFirst();

        assertEquals("Lid", LibraryFixture.text("box").substring(toLid.start(), toLid.end()));
        assertEquals("Lid", LibraryFixture.text("lid").substring(toLid.targetStart(), toLid.targetEnd()));
        assertEquals("Box", LibraryFixture.text("box").substring(toBox.targetStart(), toBox.targetEnd()));
    }

    @Test
    @DisplayName("finds the documentation inside a name and directly behind it")
    void hoverCoversTheName() {
        final XiniLibraryIndex box = fixture("box");

        assertNull(box.hoverAt(61));
        assertEquals(62, box.hoverAt(62).start());
        assertEquals(62, box.hoverAt(65).start());
        assertNull(box.hoverAt(66));
        assertNull(box.hoverAt(0));
        assertNull(box.hoverAt(121));
        final XiniLibraryIndex adjacent = XiniLibraryIndex.parse(HEAD + "d\t0\t{\"signature\":{\"text\":\"a\"}}\nh\t2\t4\t0\nh\t4\t6\t0\n", TEXT);
        assertEquals(4, adjacent.hoverAt(4).start());
    }

    @Test
    @DisplayName("skips a record of an unknown kind")
    void skipsUnknownKinds() {
        final XiniLibraryIndex index = XiniLibraryIndex.parse(HEAD + "z\twhat\never\nf\t0\t10\n", TEXT);

        assertNotNull(index);
        assertEquals(List.of(new XiniLibraryIndex.Fold(0, 10)), index.folds());
    }

    @Test
    @DisplayName("does not use an index that belongs to another text")
    void refusesAnotherText() {
        assertNotNull(XiniLibraryIndex.parse(HEAD, TEXT));
        assertNull(XiniLibraryIndex.parse(HEAD, "0123456780"));
        assertNull(XiniLibraryIndex.parse(HEAD, "012345678"));
        assertNull(XiniLibraryIndex.parse(LibraryFixture.index("box"), LibraryFixture.text("lid")));
        assertTrue(fixture("lid").matches(LibraryFixture.text("lid")));
        assertFalse(fixture("lid").matches(LibraryFixture.text("box")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "\n", "xini-library-index\t1\t10\t1584875013\n", "other\t2\t10\t1584875013\n",
            "xini-library-index\t2\t10\n", "xini-library-index\t2\tten\t1584875013\n",
            "xini-library-index\t2\t10\t1584875013"})
    @DisplayName("does not use an index with another first line")
    void refusesOtherHeads(final String content) {
        assertNull(XiniLibraryIndex.parse(content, TEXT));
    }

    @ParameterizedTest
    @ValueSource(strings = {"t\t0\t2\tkeyword", "t\t0\t2\t\t-", "t\t2\t2\tkeyword\t-", "t\t0\t11\tkeyword\t-",
            "t\t-1\t2\tkeyword\t-", "t\t0\t4\tkeyword\t-\nt\t3\t5\tkeyword\t-", "t\t5\t6\ta\t-\nt\t0\t1\ta\t-",
            "t\t0\t99999999999\ta\t-", "l\t0\t2\tfile:a\t0\t2", "l\t0\t2\txini:a\t2\t2", "l\t0\t2\txini:a\t0",
            "h\t0\t2\t0", "d\t1\t{\"signature\":{\"text\":\"a\"}}", "d\t0\t{\"signature\":", "d\t0\t{}", "d\t0\ta",
            "d\t0", "f\t3\t3", "f\t0\t11"})
    @DisplayName("does not use an index with a damaged or cut record")
    void refusesDamagedRecords(final String record) {
        assertNull(XiniLibraryIndex.parse(HEAD + record + "\n", TEXT));
    }

    @Test
    @DisplayName("does not use an index that was cut anywhere inside its last line")
    void refusesCutFiles() {
        final String content = LibraryFixture.index("box");
        final String text = LibraryFixture.text("box");

        for (int end = content.lastIndexOf('\n', content.length() - 2) + 2; end < content.length(); end++) {
            assertNull(XiniLibraryIndex.parse(content.substring(0, end), text), "cut at " + end);
        }
    }

    /**
     * Returns the index of a text of the fixture.
     *
     * @param name name of the text
     * @return the index, known to be usable
     */
    @NotNull
    static XiniLibraryIndex fixture(@NotNull final String name) {
        final XiniLibraryIndex index = XiniLibraryIndex.parse(LibraryFixture.index(name), LibraryFixture.text(name));
        assertNotNull(index);
        return index;
    }
}
