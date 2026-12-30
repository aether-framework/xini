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

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.model.type.XiniType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies the reader of the generated library rows and the names that the rows reserve.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class BuiltinRowsTest {

    @Test
    @DisplayName("a source line applies to every row up to the next one")
    void readsRows() {
        final List<BuiltinRow> rows = BuiltinRow.read("""
                @xini:prelude/core/any
                1 10 40 20 23 type Any
                @xini:clock/time
                0 0 9 2 5 alias i32 = int
                0 0 9 2 5 capability clock::now() -> offsetdatetime
                """);

        assertThat(rows).containsExactly(
                new BuiltinRow(new BuiltinDeclaration(ResourceId.parse("xini:prelude/core/any"), TextRange.of(10, 40),
                        TextRange.of(20, 23)), 1, BuiltinRow.Kind.TYPE, "Any"),
                new BuiltinRow(new BuiltinDeclaration(ResourceId.parse("xini:clock/time"), TextRange.of(0, 9),
                        TextRange.of(2, 5)), 0, BuiltinRow.Kind.ALIAS, "i32 = int"),
                new BuiltinRow(new BuiltinDeclaration(ResourceId.parse("xini:clock/time"), TextRange.of(0, 9),
                        TextRange.of(2, 5)), 0, BuiltinRow.Kind.CAPABILITY, "clock::now() -> offsetdatetime"));
        assertThat(rows).isUnmodifiable();
        assertThat(rows.get(1).name()).isEqualTo("i32");
        assertThatIllegalStateException().isThrownBy(() -> rows.get(2).name());
        assertThat(BuiltinRow.read("")).isEmpty();
    }

    @Test
    @DisplayName("a malformed line is quoted")
    void rejectsMalformedLines() {
        for (final String line : List.of("", "type int", "0 0 9 2 5 type", "0 0 9 2 5 type ", "0 0 9 2 5 class int",
                "x 0 9 2 5 type int", "-1 0 9 2 5 type int", "0 9 0 2 5 type int", "0 -1 9 2 5 type int",
                "0 3 9 2 5 type int", "0 0 9 2 99999999999 type int", "0 0 9 2 5 alias i32", "0 0 9 2 5 variant Some",
                "0 0 9 2 5 quantity count", "@nothing")) {
            assertThatIllegalStateException().as(line)
                    .isThrownBy(() -> BuiltinRow.read("@xini:clock/time\n" + line + "\n"))
                    .withMessage("malformed library row: " + line);
        }
        assertThatIllegalStateException().isThrownBy(() -> BuiltinRow.read("0 0 9 2 5 type int"))
                .withMessage("malformed library row: 0 0 9 2 5 type int");
        assertThatNullPointerException().isThrownBy(() -> BuiltinRow.read(null)).withMessage("table");
    }

    @Test
    @DisplayName("the declared types are the built-in types of the language, and Any and Option besides")
    void equalsTheTypesOfTheLanguage() {
        final Set<String> expected = new TreeSet<>(XiniType.builtInNames());
        expected.addAll(List.of("never", "List", "Map", "Result", "Section", "Value"));

        assertThat(BuiltinRows.typeNames().stream().filter(BuiltinRows::isReserved).toList())
                .containsExactlyElementsOf(expected);
        expected.addAll(List.of("Any", "Option"));
        assertThat(BuiltinRows.typeNames()).containsExactlyElementsOf(expected);
        assertThat(BuiltinRows.isReserved("Any")).isFalse();
        assertThat(BuiltinRows.isReserved("Option")).isFalse();
        assertThat(BuiltinRows.isReserved("Int")).isFalse();
        assertThat(BuiltinRows.isReserved("Server")).isFalse();
    }

    @Test
    @DisplayName("an alias names the type that the language gives it")
    void aliasesNameTheirType() {
        final List<BuiltinRow> aliases = BuiltinRows.of(BuiltinRow.Kind.ALIAS);

        assertThat(aliases).extracting(BuiltinRow::text).containsExactlyInAnyOrder("bool = boolean", "i32 = int",
                "i64 = long", "f32 = float", "f64 = double");
        for (final BuiltinRow alias : aliases) {
            assertThat(XiniType.builtIn(alias.name())).as(alias.text()).isNotNull()
                    .isEqualTo(XiniType.builtIn(alias.text().substring(alias.text().indexOf("= ") + 2)));
        }
    }

    @Test
    @DisplayName("a declaration names its file and holds its name")
    void checksDeclarations() {
        final ResourceId source = ResourceId.parse("xini:clock/time");
        final TextRange range = TextRange.of(2, 9);

        assertThat(new BuiltinDeclaration(source, range, range).name()).isEqualTo(range);
        assertThatIllegalArgumentException().isThrownBy(
                () -> new BuiltinDeclaration(source, range, TextRange.of(1, 4)));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new BuiltinDeclaration(source, range, TextRange.of(8, 10)));
        assertThatNullPointerException().isThrownBy(() -> new BuiltinDeclaration(null, range, range))
                .withMessage("source");
        assertThatNullPointerException().isThrownBy(() -> new BuiltinDeclaration(source, null, range))
                .withMessage("range");
        assertThatNullPointerException().isThrownBy(() -> new BuiltinDeclaration(source, range, null))
                .withMessage("name");
    }
}
