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

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the table of built-in signatures, its lookups and the reader of its rows.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BuiltinSignaturesTest {

    /**
     * Table under test.
     */
    private static final BuiltinSignatures TABLE = BuiltinSignatures.standard();

    @Test
    @DisplayName("every built-in has exactly the reviewed signature")
    void equalsTheReviewedTable() throws IOException {
        final List<String> expected;
        try (InputStream stream = Objects.requireNonNull(
                BuiltinSignaturesTest.class.getResourceAsStream("builtin-signatures.txt"), "builtin-signatures.txt")) {
            expected = new String(stream.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
        }

        assertThat(TABLE.all().stream().map(BuiltinSignature::text).toList()).containsExactlyElementsOf(expected);
        assertThat(TABLE.all()).hasSize(192);
    }

    @Test
    @DisplayName("the ids are sorted, unique and lead back to their signature")
    void findsById() {
        assertThat(TABLE.all().stream().map(BuiltinSignature::id).toList()).isSorted().doesNotHaveDuplicates();
        for (final BuiltinSignature signature : TABLE.all()) {
            assertThat(TABLE.find(signature.id())).isSameAs(signature);
        }
        assertThat(TABLE.find("List.push").id()).isEqualTo("List.push");
        assertThat(TABLE.find("List.pop")).isNull();
        assertThat(TABLE.find("integer.BITS").form()).isEqualTo(BuiltinSignature.Form.CONSTANT);
        assertThat(BuiltinSignatures.standard()).isSameAs(TABLE);
    }

    @Test
    @DisplayName("a method is found at the group of types it belongs to")
    void findsMembers() {
        final CheckType list = CheckType.listOf(CheckType.INT);

        assertAll(
                () -> assertThat(TABLE.member(CheckType.INT, "abs").id()).isEqualTo("integer.abs"),
                () -> assertThat(TABLE.member(CheckType.DOUBLE, "abs").id()).isEqualTo("float.abs"),
                () -> assertThat(TABLE.member(CheckType.INT, "to").id()).isEqualTo("numeric.to"),
                () -> assertThat(TABLE.member(CheckType.CHAR, "to").id()).isEqualTo("char.to"),
                () -> assertThat(TABLE.member(CheckType.INT, "to_string").id()).isEqualTo("displayable.to_string"),
                () -> assertThat(TABLE.member(CheckType.STRING, "len").id()).isEqualTo("string.len"),
                () -> assertThat(TABLE.member(list, "len").id()).isEqualTo("List.len"),
                () -> assertThat(TABLE.member(CheckType.optionalOf(list), "map").id()).isEqualTo("Option.map"),
                () -> assertThat(TABLE.member(CheckType.DURATION, "as_nanos").id()).isEqualTo("duration.as_nanos"),
                () -> assertThat(TABLE.member(CheckType.of(XiniType.DATETIME), "hour").id())
                        .isEqualTo("datetime.hour"),
                () -> assertThat(TABLE.member(CheckType.DOUBLE, "count_ones")).isNull(),
                () -> assertThat(TABLE.member(list, "to_string")).isNull(),
                () -> assertThat(TABLE.member(CheckType.INT, "MAX")).isNull(),
                () -> assertThat(TABLE.member(CheckType.of(XiniType.named("Server")), "to_string")).isNull(),
                () -> assertThat(TABLE.member(CheckType.ERROR, "to_string")).isNull(),
                () -> assertThat(TABLE.member(CheckType.NEVER, "to_string")).isNull());
    }

    @Test
    @DisplayName("no type sees two methods or two constants of one name")
    void keepsReceiversApart() {
        final List<CheckType> types = List.of(CheckType.INT, CheckType.DOUBLE, CheckType.CHAR, CheckType.STRING,
                CheckType.BOOLEAN, CheckType.DURATION, CheckType.SIZE, CheckType.of(XiniType.DATE),
                CheckType.of(XiniType.TIME), CheckType.of(XiniType.DATETIME), CheckType.of(XiniType.OFFSET_DATETIME),
                CheckType.of(XiniType.PERIOD), CheckType.listOf(CheckType.INT),
                CheckType.mapOf(CheckType.STRING, CheckType.INT), CheckType.optionalOf(CheckType.INT),
                CheckType.resultOf(CheckType.INT, CheckType.STRING));
        for (final CheckType type : types) {
            assertThat(TABLE.all().stream().filter(signature -> signature.receiver().accepts(type))
                    .map(BuiltinSignature::name).toList()).as(type.name()).isNotEmpty().doesNotHaveDuplicates();
        }
    }

    @Test
    @DisplayName("constants and free functions have lookups of their own")
    void findsConstantsAndFunctions() {
        assertAll(
                () -> assertThat(TABLE.constant(CheckType.INT, "MAX").id()).isEqualTo("integer.MAX"),
                () -> assertThat(TABLE.constant(CheckType.SIZE, "ZERO").id()).isEqualTo("size.ZERO"),
                () -> assertThat(TABLE.constant(CheckType.DOUBLE, "MAX")).isNull(),
                () -> assertThat(TABLE.constant(CheckType.INT, "abs")).isNull(),
                () -> assertThat(TABLE.function("clamp").id()).isEqualTo("prelude.clamp"),
                () -> assertThat(TABLE.function("abs")).isNull(),
                () -> assertThat(TABLE.preludeNames()).containsExactly("Err", "None", "Ok", "Some", "assert",
                        "clamp", "debug", "fail", "max", "min", "todo", "unreachable"));
    }

    @Test
    @DisplayName("a signature becomes types once the arguments of its receiver are bound")
    void instantiates() {
        final CheckType map = CheckType.mapOf(CheckType.STRING, CheckType.INT);
        final BuiltinSignature entries = TABLE.member(map, "entries");
        final BuiltinSignature fold = TABLE.find("List.fold");
        final Map<String, CheckType> fixed = Map.of("T", CheckType.INT, "U", CheckType.STRING);

        assertAll(
                () -> assertThat(entries.receiver().bind(map)).isEqualTo(Map.of("K", CheckType.STRING, "V",
                        CheckType.INT)),
                () -> assertThat(entries.result().instantiate(entries.receiver().bind(map)).name())
                        .isEqualTo("List<(string, int)>"),
                () -> assertThat(fold.parameters().get(1).type().instantiate(fixed).name())
                        .isEqualTo("fn(string, int) -> string"),
                () -> assertThat(TABLE.find("integer.abs").result().instantiate(
                        BuiltinSignature.Receiver.INTEGER.bind(CheckType.LONG))).isEqualTo(CheckType.LONG),
                () -> assertThat(TABLE.find("Section.get").result().instantiate(Map.of()).name()).isEqualTo("Value?"),
                () -> assertThat(TABLE.find("List.push").result().instantiate(Map.of())).isEqualTo(CheckType.UNIT),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> fold.result().instantiate(Map.of())),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> BuiltinSignature.Receiver.LIST.bind(CheckType.INT)));
    }

    @Test
    @DisplayName("bounds, explicit type arguments and mutation are read from the rows")
    void readsDetails() {
        final BuiltinSignature to = TABLE.find("numeric.to");
        final BuiltinSignature contains = TABLE.find("List.contains");

        assertAll(
                () -> assertThat(to.typeParameters()).containsExactly(
                        new BuiltinSignature.TypeParameter("R", BuiltinSignature.Bound.CAST, true)),
                () -> assertThat(TABLE.find("List.map").typeParameters()).containsExactly(
                        new BuiltinSignature.TypeParameter("U", BuiltinSignature.Bound.ANY, false)),
                () -> assertThat(TABLE.find("string.parse").typeParameters().getFirst().explicit()).isTrue(),
                () -> assertThat(TABLE.find("prelude.min").typeParameters().getFirst().explicit()).isFalse(),
                () -> assertThat(contains.constraint()).isEqualTo(
                        new BuiltinSignature.TypeParameter("T", BuiltinSignature.Bound.EQUAL, false)),
                () -> assertThat(TABLE.find("List.len").constraint()).isNull(),
                () -> assertThat(TABLE.all().stream().filter(BuiltinSignature::isMutating)
                        .map(BuiltinSignature::id).toList()).containsExactly("List.insert", "List.push",
                        "List.remove", "Map.insert", "Map.remove"));
    }

    @Test
    @DisplayName("a bound accepts exactly the types of its group")
    void decidesBounds() {
        final CheckType function = CheckType.functionOf(List.of(CheckType.INT), CheckType.INT);
        final TypeMembers none = TypeMembers.OPAQUE;

        assertAll(
                () -> assertThat(BuiltinSignature.Bound.ANY.accepts(function, none)).isTrue(),
                () -> assertThat(BuiltinSignature.Bound.NUMERIC.accepts(CheckType.DOUBLE, none)).isTrue(),
                () -> assertThat(BuiltinSignature.Bound.NUMERIC.accepts(CheckType.DURATION, none)).isFalse(),
                () -> assertThat(BuiltinSignature.Bound.INTEGER.accepts(CheckType.DOUBLE, none)).isFalse(),
                () -> assertThat(BuiltinSignature.Bound.FLOAT.accepts(CheckType.DOUBLE, none)).isTrue(),
                () -> assertThat(BuiltinSignature.Bound.ORD.accepts(CheckType.DURATION, none)).isTrue(),
                () -> assertThat(BuiltinSignature.Bound.ORD.accepts(CheckType.BOOLEAN, none)).isFalse(),
                () -> assertThat(BuiltinSignature.Bound.DATA.accepts(CheckType.listOf(CheckType.INT), none)).isTrue(),
                () -> assertThat(BuiltinSignature.Bound.DATA.accepts(CheckType.UNIT, none)).isFalse(),
                () -> assertThat(BuiltinSignature.Bound.EQUAL.accepts(CheckType.UNIT, none)).isTrue(),
                () -> assertThat(BuiltinSignature.Bound.EQUAL.accepts(function, none)).isFalse(),
                () -> assertThat(BuiltinSignature.Bound.CAST.accepts(CheckType.CHAR, none)).isTrue(),
                () -> assertThat(BuiltinSignature.Bound.CAST.accepts(CheckType.STRING, none)).isFalse(),
                () -> assertThat(BuiltinSignature.Bound.PARSABLE.accepts(CheckType.SIZE, none)).isTrue(),
                () -> assertThat(BuiltinSignature.Bound.PARSABLE.accepts(CheckType.of(XiniType.quantity("Ticks",
                        XiniType.LONG, List.of(XiniUnit.of("t", 1)))), none)).isTrue(),
                () -> assertThat(BuiltinSignature.Bound.PARSABLE.accepts(CheckType.of(XiniType.DATE), none)).isFalse(),
                () -> assertThat(BuiltinSignature.Bound.PARSABLE.accepts(CheckType.STRING, none)).isFalse(),
                () -> assertThat(BuiltinSignature.Bound.U32.accepts(CheckType.builtIn("u32"), none)).isTrue(),
                () -> assertThat(BuiltinSignature.Bound.U32.accepts(CheckType.INT, none)).isFalse(),
                () -> assertThat(BuiltinSignature.Bound.STRING.accepts(CheckType.STRING, none)).isTrue(),
                () -> assertThat(BuiltinSignature.Bound.NUMERIC.accepts(CheckType.ERROR, none)).isTrue());
    }

    @Test
    @DisplayName("a malformed row stops the table")
    void rejectsMalformedRows() {
        for (final String row : List.of("", "List", "Set.len() -> int", "List.len() -> integer", "List.len()",
                "List.len() -> int int", "List.len( -> int", "List.f<T>() -> T", "List.f<U: odd>() -> U",
                "List.f(x: (T)) -> T", "List.f(x: List<T, T>) -> T", "List.f() -> int where U: ord",
                "integer: MAX: Self", "integer: const MAX", "mut integer: const MAX: Self")) {
            assertThatIllegalStateException().as(row).isThrownBy(() -> SignatureParser.parse(row))
                    .withMessageEndingWith("of: " + row);
        }
        assertThatIllegalStateException().isThrownBy(() -> BuiltinSignatures.parse("""
                        List.len() -> int
                        List.len() -> long
                        """)).withMessage("two built-ins have the id List.len");
    }

    @Test
    @DisplayName("a missing argument is named")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> TABLE.find(null)).withMessage("id"),
                () -> assertThatNullPointerException().isThrownBy(() -> TABLE.member(null, "a"))
                        .withMessage("receiver"),
                () -> assertThatNullPointerException().isThrownBy(() -> TABLE.member(CheckType.INT, null))
                        .withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(() -> TABLE.constant(null, "a"))
                        .withMessage("type"),
                () -> assertThatNullPointerException().isThrownBy(() -> TABLE.function(null)).withMessage("name"));
    }
}
