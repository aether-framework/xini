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

package de.splatgames.aether.xini.model.library;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the compiled library texts, their order and their identities.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class LibraryTextsTest {

    @Test
    @DisplayName("the parts stand module by module, the module text first, then by path")
    void ordersTheParts() {
        assertThat(LibraryTexts.parts()).extracting(part -> part.module() + " " + part.resource().canonical())
                .containsExactly(
                        "checks xini:checks/module",
                        "checks xini:checks/rules",
                        "clock xini:clock/module",
                        "clock xini:clock/time",
                        "env xini:env/module",
                        "env xini:env/variables",
                        "prelude xini:prelude/module",
                        "prelude xini:prelude/collections/list",
                        "prelude xini:prelude/collections/map",
                        "prelude xini:prelude/config/section",
                        "prelude xini:prelude/config/value",
                        "prelude xini:prelude/core/any",
                        "prelude xini:prelude/core/assertions",
                        "prelude xini:prelude/core/boolean",
                        "prelude xini:prelude/core/comparison",
                        "prelude xini:prelude/core/display",
                        "prelude xini:prelude/core/never",
                        "prelude xini:prelude/numeric/big",
                        "prelude xini:prelude/numeric/conversion",
                        "prelude xini:prelude/numeric/float",
                        "prelude xini:prelude/numeric/integer",
                        "prelude xini:prelude/outcome/option",
                        "prelude xini:prelude/outcome/result",
                        "prelude xini:prelude/quantity/duration",
                        "prelude xini:prelude/quantity/quantity",
                        "prelude xini:prelude/quantity/size",
                        "prelude xini:prelude/temporal/date",
                        "prelude xini:prelude/temporal/datetime",
                        "prelude xini:prelude/temporal/offsetdatetime",
                        "prelude xini:prelude/temporal/period",
                        "prelude xini:prelude/temporal/time",
                        "prelude xini:prelude/text/char",
                        "prelude xini:prelude/text/path",
                        "prelude xini:prelude/text/string",
                        "prelude xini:prelude/text/uri",
                        "random xini:random/module",
                        "random xini:random/numbers",
                        "units xini:units/module",
                        "units xini:units/length",
                        "units xini:units/mass",
                        "units xini:units/rate",
                        "units xini:units/ratio");
    }

    @Test
    @DisplayName("a part is found by its identity, and only by that")
    void findsAPartByIdentity() {
        final LibraryPart list = LibraryTexts.find(ResourceId.parse("xini:prelude/collections/list"));

        assertThat(list).isNotNull();
        assertThat(list.text()).startsWith("#xini 1.1\n#module xini.prelude\n//! Methods of `List<T>`.\n")
                .endsWith("}\n");
        assertThat(LibraryTexts.find(ResourceId.parse("xini:prelude"))).isNull();
        assertThat(LibraryTexts.find(ResourceId.parse("file:///prelude/collections/list"))).isNull();
        assertThatThrownBy(() -> LibraryTexts.find(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("resource");
    }

    @Test
    @DisplayName("every part has the version of its module and names its author")
    void partsStateVersionAndAuthor() {
        final LibraryPart foreign = new LibraryPart(ResourceId.parse("xini:zed"), "zed",
                "#![stable(version = \"1.7\")]");

        assertThat(LibraryTexts.parts()).allSatisfy(part -> {
            // the modules written in XINI arrived with version 1.1, the intrinsic ones with 1.0
            assertThat(LibraryTexts.moduleMinor(part)).as(part.module())
                    .isEqualTo(Set.of("checks", "units").contains(part.module()) ? 1 : 0);
            assertThat(LibraryDoc.file(part.text()).authors())
                    .contains(new LibraryDoc.Author("Erik Pförtner", null));
        });
        assertThat(LibraryTexts.moduleMinor(foreign)).isZero();
        final LibraryPart second = new LibraryPart(ResourceId.parse("xini:zed/b"), "zed", "#module xini.zed\n");
        final LibraryPart bare = new LibraryPart(ResourceId.parse("xini:bare"), "bare", "#module xini.bare\n");
        assertThat(LibraryTexts.moduleMinor(List.of(bare, foreign, second), second)).isEqualTo(7);
        assertThat(LibraryTexts.moduleMinor(List.of(bare, foreign, second), bare)).isZero();
        final LibraryPart later = new LibraryPart(ResourceId.parse("xini:later"), "later",
                "#!module xini.later\n#![stable(version = \"2.0\")]\n");
        assertThat(LibraryTexts.moduleMinor(List.of(later), later)).isEqualTo(10_000);
        assertThatThrownBy(() -> LibraryTexts.moduleMinor(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("part");
    }

    @Test
    @DisplayName("the list of parts cannot be changed")
    void partsAreUnmodifiable() {
        assertThatThrownBy(() -> LibraryTexts.parts().removeFirst()).isInstanceOf(UnsupportedOperationException.class);
    }

    @TestFactory
    @DisplayName("every doc comment of the library reads completely")
    @NotNull
    Stream<DynamicTest> everyDocCommentReads() {
        return LibraryTexts.parts().stream().map(part -> DynamicTest.dynamicTest(part.resource().canonical(), () -> {
            assertThat(LibraryDoc.file(part.text()).summary()).as("file doc").endsWith(".");
            final String text = part.text();
            boolean inside = false;
            int offset = 0;
            for (final String line : text.split("\n", -1)) {
                final boolean doc = line.strip().startsWith("///");
                if (doc && !inside) {
                    final LibraryDoc read = LibraryDoc.of(text, TextRange.empty(offset));
                    assertThat(read.summary()).as("summary at %s", offset).endsWith(".");
                    assertThat(read.examples()).as("examples of %s", read).allSatisfy(example -> {
                        assertThat(example.text()).startsWith("#xini 1").endsWith("\n");
                        assertThat(text.substring(example.range().start(), example.range().end()))
                                .startsWith("```").endsWith("\n" + " ".repeat(line.indexOf('/')) + "/// ```");
                    });
                    assertThat(read.traps().keySet()).allMatch(code -> code.matches("XINI[0-9]{4}"));
                }
                inside = doc;
                offset += line.length() + 1;
            }
        }));
    }

    @TestFactory
    @DisplayName("the cost of a declaration is its whole Cost paragraph")
    @NotNull
    Stream<DynamicTest> costIsTheWholeParagraph() {
        return LibraryTexts.parts().stream().map(part -> DynamicTest.dynamicTest(part.resource().canonical(), () -> {
            final String text = part.text();
            int offset = 0;
            boolean inside = false;
            final String[] lines = text.split("\n", -1);
            for (int index = 0; index < lines.length; index++) {
                final boolean doc = lines[index].strip().startsWith("///");
                if (doc && !inside) {
                    final StringBuilder paragraph = new StringBuilder();
                    boolean cost = false;
                    for (int next = index; next < lines.length && lines[next].strip().startsWith("///"); next++) {
                        final String words = lines[next].strip().substring(3).strip();
                        if (words.startsWith("Cost: ")) {
                            cost = true;
                        }
                        if (cost && words.isEmpty()) {
                            break;
                        }
                        if (cost) {
                            paragraph.append(paragraph.isEmpty() ? "" : " ").append(words);
                        }
                    }
                    if (cost) {
                        final String stated = paragraph.substring("Cost: ".length());
                        assertThat(LibraryDoc.of(text, TextRange.empty(offset)).cost())
                                .as("cost at %s", offset)
                                .isEqualTo(stated.endsWith(".") ? stated.substring(0, stated.length() - 1) : stated);
                    }
                }
                inside = doc;
                offset += lines[index].length() + 1;
            }
        }));
    }
}
