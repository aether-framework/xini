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
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.script.hir.ValueVariant;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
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

        assertThat(expected).hasSize(192);
        assertThat(TABLE.all().stream().filter(signature -> signature.minor() == 0).map(BuiltinSignature::text)
                .toList()).containsExactlyElementsOf(expected);
        assertThat(TABLE.all().stream().filter(signature -> signature.minor() != 0)
                .map(signature -> signature.minor() + " " + signature.text()).toList())
                .containsExactly("1 Any.to_string() -> string", "1 Any.type_name() -> string");
        assertThat(TABLE.all()).hasSize(194);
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
            assertThat(TABLE.all().stream().filter(signature -> signature.minor() == 0)
                    .filter(signature -> signature.receiver().accepts(type))
                    .map(BuiltinSignature::name).toList()).as(type.name()).isNotEmpty().doesNotHaveDuplicates();
            assertThat(TABLE.members(type, 1)).as(type.name()).extracting(BuiltinSignature::name)
                    .contains("to_string", "type_name").isSorted().doesNotHaveDuplicates();
        }
    }

    @Test
    @DisplayName("a lookup skips what a newer version introduced, and a nearer receiver comes before Any")
    void respectsTheMinorVersion() {
        final CheckType list = CheckType.listOf(CheckType.INT);

        assertAll(
                () -> assertThat(TABLE.member(list, "to_string")).isNull(),
                () -> assertThat(TABLE.member(list, "to_string", 0)).isNull(),
                () -> assertThat(TABLE.member(list, "to_string", 1).id()).isEqualTo("Any.to_string"),
                () -> assertThat(TABLE.member(list, "to_string", 7).id()).isEqualTo("Any.to_string"),
                () -> assertThat(TABLE.member(CheckType.INT, "to_string", 1).id()).isEqualTo("displayable.to_string"),
                () -> assertThat(TABLE.member(CheckType.INT, "type_name", 1).id()).isEqualTo("Any.type_name"),
                () -> assertThat(TABLE.member(CheckType.UNIT, "type_name", 1).id()).isEqualTo("Any.type_name"),
                () -> assertThat(TABLE.member(CheckType.ERROR, "to_string", 1)).isNull(),
                () -> assertThat(TABLE.member(CheckType.NEVER, "to_string", 1)).isNull(),
                () -> assertThat(TABLE.member(CheckType.INT, "MAX", 1)).isNull(),
                () -> assertThat(TABLE.find("Any.to_string").minor()).isEqualTo(1),
                () -> assertThat(BuiltinSignature.Receiver.ANY.bind(CheckType.UNIT))
                        .isEqualTo(Map.of("Self", CheckType.UNIT)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> TABLE.member(list, "len", -1))
                        .withMessage("minor must not be negative: -1"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> TABLE.members(list, -1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> TABLE.functions(-1)));
    }

    @Test
    @DisplayName("the members, constants and functions are listed by name")
    void listsByName() {
        final CheckType bool = CheckType.BOOLEAN;

        assertAll(
                () -> assertThat(TABLE.members(bool, 0)).extracting(BuiltinSignature::id)
                        .containsExactly("displayable.to_string"),
                () -> assertThat(TABLE.members(bool, 1)).extracting(BuiltinSignature::id)
                        .containsExactly("displayable.to_string", "Any.type_name"),
                () -> assertThat(TABLE.members(CheckType.ERROR, 1)).isEmpty(),
                () -> assertThat(TABLE.constants(CheckType.INT)).extracting(BuiltinSignature::id)
                        .containsExactly("integer.BITS", "integer.MAX", "integer.MIN"),
                () -> assertThat(TABLE.constants(CheckType.STRING)).isEmpty(),
                () -> assertThat(TABLE.functions(0)).extracting(BuiltinSignature::name).containsExactly("assert",
                        "clamp", "debug", "fail", "max", "min", "todo", "unreachable"),
                () -> assertThat(TABLE.functions(0)).isUnmodifiable(),
                () -> assertThat(TABLE.members(bool, 1)).isUnmodifiable(),
                () -> assertThat(TABLE.constants(CheckType.INT)).isUnmodifiable());
    }

    @Test
    @DisplayName("a type leads to its declaration, and a type of a file to none")
    void findsTypeDeclarations() {
        assertAll(
                () -> assertThat(TABLE.typeDeclaration("int")).isNotEqualTo(TABLE.typeDeclaration("i32")),
                () -> assertThat(sourceOf(TABLE.typeDeclaration("i32"))).isEqualTo("xini:prelude/numeric/integer"),
                () -> assertThat(sourceOf(TABLE.typeDeclaration("Option"))).isEqualTo("xini:prelude/outcome/option"),
                () -> assertThat(sourceOf(TABLE.typeDeclaration("Any"))).isEqualTo("xini:prelude/core/any"),
                () -> assertThat(TABLE.typeDeclaration("Server")).isNull(),
                () -> assertThat(TABLE.declarationOf(CheckType.INT)).isSameAs(TABLE.typeDeclaration("int")),
                () -> assertThat(TABLE.declarationOf(CheckType.BOOLEAN)).isSameAs(TABLE.typeDeclaration("boolean")),
                () -> assertThat(TABLE.declarationOf(CheckType.of(XiniType.PATH)))
                        .isSameAs(TABLE.typeDeclaration("path")).isNotNull(),
                () -> assertThat(TABLE.declarationOf(CheckType.listOf(CheckType.UNIT)))
                        .isSameAs(TABLE.typeDeclaration("List")).isNotNull(),
                () -> assertThat(TABLE.declarationOf(CheckType.mapOf(CheckType.STRING, CheckType.INT)))
                        .isSameAs(TABLE.typeDeclaration("Map")).isNotNull(),
                () -> assertThat(TABLE.declarationOf(CheckType.resultOf(CheckType.INT, CheckType.INT)))
                        .isSameAs(TABLE.typeDeclaration("Result")).isNotNull(),
                () -> assertThat(TABLE.declarationOf(CheckType.optionalOf(CheckType.INT)))
                        .isSameAs(TABLE.typeDeclaration("Option")).isNotNull(),
                () -> assertThat(TABLE.declarationOf(CheckType.SECTION)).isSameAs(TABLE.typeDeclaration("Section"))
                        .isNotNull(),
                () -> assertThat(TABLE.declarationOf(CheckType.VALUE)).isSameAs(TABLE.typeDeclaration("Value"))
                        .isNotNull(),
                () -> assertThat(TABLE.declarationOf(CheckType.NEVER)).isSameAs(TABLE.typeDeclaration("never"))
                        .isNotNull(),
                () -> assertThat(TABLE.declarationOf(CheckType.UNIT)).isNull(),
                () -> assertThat(TABLE.declarationOf(CheckType.ERROR)).isNull(),
                () -> assertThat(TABLE.declarationOf(CheckType.functionOf(List.of(), CheckType.INT))).isNull(),
                () -> assertThat(TABLE.declarationOf(CheckType.of(XiniType.named("Option")))).isNull(),
                () -> assertThat(TABLE.declarationOf(CheckType.of(XiniType.quantity("Any", XiniType.LONG,
                        List.of(XiniUnit.of("t", 1)))))).isNull());
    }

    @Test
    @DisplayName("a constructor and a member of every quantity type lead to their declaration")
    void findsConstructorsAndQuantityMembers() {
        assertAll(
                () -> assertThat(BuiltinRows.of(BuiltinRow.Kind.VARIANT)).extracting(BuiltinRow::name)
                        .filteredOn(name -> !List.of("Some", "None", "Ok", "Err").contains(name))
                        .containsExactlyInAnyOrderElementsOf(Arrays.stream(ValueVariant.values())
                                .map(ValueVariant::text).toList()),
                () -> assertThat(sourceOf(TABLE.constructorDeclaration("Some")))
                        .isEqualTo("xini:prelude/outcome/option"),
                () -> assertThat(TABLE.constructorDeclaration("Err").range())
                        .isEqualTo(TABLE.typeDeclaration("Result").range()),
                () -> assertThat(sourceOf(TABLE.constructorDeclaration("Int"))).isEqualTo("xini:prelude/config/value"),
                () -> assertThat(TABLE.constructorDeclaration("Value::Int")).isNull(),
                () -> assertThat(BuiltinRows.of(BuiltinRow.Kind.QUANTITY)).extracting(BuiltinRow::name)
                        .containsExactlyInAnyOrder("ZERO", "MIN", "MAX", "count"),
                () -> assertThat(sourceOf(TABLE.quantityMember("count"))).isEqualTo("xini:prelude/quantity/quantity"),
                () -> assertThat(TABLE.quantityMember("to")).isNull(),
                () -> assertThat(TABLE.find("quantity.count")).isNull(),
                () -> assertThat(sourceOf(TABLE.find("List.push").declaration()))
                        .isEqualTo("xini:prelude/collections/list"));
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
            assertThatIllegalStateException().as(row)
                    .isThrownBy(() -> SignatureParser.parse(row(BuiltinRow.Kind.METHOD, row)))
                    .withMessageEndingWith("of: " + row);
        }
        assertThatIllegalStateException().isThrownBy(() -> new BuiltinSignatures(List.of(
                row(BuiltinRow.Kind.METHOD, "List.len() -> int"), row(BuiltinRow.Kind.METHOD, "List.len() -> long"))))
                .withMessage("two built-ins have the id List.len");
        assertThatIllegalStateException().isThrownBy(() -> new BuiltinSignatures(List.of(
                row(BuiltinRow.Kind.VARIANT, "A.One"), row(BuiltinRow.Kind.VARIANT, "B.One"))))
                .withMessage("two declarations have the name One");
    }

    @Test
    @DisplayName("a function of a later minor version is found only with that minor")
    void functionsFollowTheirMinor() {
        final BuiltinSignatures table = new BuiltinSignatures(List.of(
                new BuiltinRow(new BuiltinDeclaration(ResourceId.parse("xini:prelude/test"), TextRange.of(0, 9),
                        TextRange.of(4, 8)), 1, BuiltinRow.Kind.FUNCTION, "prelude.fresh() -> int")));

        assertThat(table.function("fresh")).isNull();
        assertThat(table.function("fresh", 0)).isNull();
        assertThat(table.function("fresh", 1)).isNotNull();
        assertThat(table.functions(0)).isEmpty();
        assertThat(table.functions(1)).hasSize(1);
        assertThat(table.preludeNames()).doesNotContain("fresh");
    }

    @Test
    @DisplayName("a row of another kind than its text stops the table")
    void rejectsOtherKinds() {
        for (final BuiltinRow row : List.of(row(BuiltinRow.Kind.FUNCTION, "List.len() -> int"),
                row(BuiltinRow.Kind.METHOD, "prelude.f() -> int"), row(BuiltinRow.Kind.CONSTANT, "List.len() -> int"),
                row(BuiltinRow.Kind.METHOD, "integer: const MAX: Self"), row(BuiltinRow.Kind.TYPE, "List.len() -> int"),
                row(BuiltinRow.Kind.METHOD, "List.first | last() -> T?"))) {
            assertThatIllegalStateException().as(row.text()).isThrownBy(() -> SignatureParser.parse(row))
                    .withMessageEndingWith("of: " + row.text());
        }
    }

    @Test
    @DisplayName("the row of a capability function gives its types")
    void readsCapabilityRows() {
        assertThat(SignatureParser.parseCapability(row(BuiltinRow.Kind.CAPABILITY,
                "env::get(name: string, n: int) -> string?")).name()).isEqualTo("fn(string, int) -> string?");
        for (final String text : List.of("clock.now() -> int", "clock::now()", "clock::now() -> T",
                "clock::now() -> int int", "clock::now<T>(x: T) -> int")) {
            assertThatIllegalStateException().as(text)
                    .isThrownBy(() -> SignatureParser.parseCapability(row(BuiltinRow.Kind.CAPABILITY, text)))
                    .withMessageEndingWith("of: " + text);
        }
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
                () -> assertThatNullPointerException().isThrownBy(() -> TABLE.function(null)).withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(() -> TABLE.member(null, "a", 1))
                        .withMessage("receiver"),
                () -> assertThatNullPointerException().isThrownBy(() -> TABLE.member(CheckType.INT, null, 1))
                        .withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(() -> TABLE.members(null, 1))
                        .withMessage("receiver"),
                () -> assertThatNullPointerException().isThrownBy(() -> TABLE.constants(null)).withMessage("type"),
                () -> assertThatNullPointerException().isThrownBy(() -> TABLE.typeDeclaration(null))
                        .withMessage("writtenName"),
                () -> assertThatNullPointerException().isThrownBy(() -> TABLE.declarationOf(null))
                        .withMessage("type"),
                () -> assertThatNullPointerException().isThrownBy(() -> TABLE.constructorDeclaration(null))
                        .withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(() -> TABLE.quantityMember(null))
                        .withMessage("name"));
    }

    /**
     * Names the library file of a declaration.
     *
     * @param declaration the declaration
     * @return the written identity of the file
     */
    @NotNull
    private static String sourceOf(@NotNull final BuiltinDeclaration declaration) {
        return declaration.source().canonical();
    }

    /**
     * Makes a row with a fixed place.
     *
     * @param kind kind of the row
     * @param text the declaration
     * @return the row
     */
    @NotNull
    private static BuiltinRow row(@NotNull final BuiltinRow.Kind kind, @NotNull final String text) {
        return new BuiltinRow(new BuiltinDeclaration(ResourceId.parse("xini:prelude/test"), TextRange.of(0, 9),
                TextRange.of(4, 8)), 0, kind, text);
    }
}
