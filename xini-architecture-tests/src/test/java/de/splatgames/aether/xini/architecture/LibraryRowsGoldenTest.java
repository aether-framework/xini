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

package de.splatgames.aether.xini.architecture;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.testkit.ExpectMode;
import de.splatgames.aether.nodes.testkit.Golden;
import de.splatgames.aether.nodes.testkit.SnapshotMismatchError;
import de.splatgames.aether.xini.architecture.support.LibraryDeclarations;
import de.splatgames.aether.xini.architecture.support.LibraryDeclarations.Declared;
import de.splatgames.aether.xini.architecture.support.LibraryDeclarations.Kind;
import de.splatgames.aether.xini.architecture.support.LibrarySources;
import de.splatgames.aether.xini.architecture.support.Repository;
import de.splatgames.aether.xini.model.library.LibraryPart;
import de.splatgames.aether.xini.model.library.LibraryTexts;
import de.splatgames.aether.xini.script.type.BuiltinDeclaration;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import de.splatgames.aether.xini.script.type.CapabilityFunction;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * Compares the generated rows of the signature table with the declarations they are rendered from.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class LibraryRowsGoldenTest {

    /**
     * Repository-relative path of the generated source.
     */
    private static final String GENERATED_FILE =
            "xini-script/src/main/java/de/splatgames/aether/xini/script/type/LibraryRows.java";

    /**
     * Longest line of a Java source.
     */
    private static final int MAX_LINE = 120;

    /**
     * Source in front of the rows.
     */
    private static final String HEAD = """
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

            import org.jetbrains.annotations.NotNull;

            /**
             * Carries one row for every declaration of the standard library.
             * %s
             *
             * @author Erik Pförtner
             * @since 0.2.0
             */
            final class LibraryRows {

                /**
                 * Rejects instantiation.
                 *
                 * @throws AssertionError always
                 */
                private LibraryRows() {
                    throw new AssertionError("no instances");
                }

                // @formatter:off

                /**
                 * Returns the rows.
                 *
                 * <p>A line {@code @source} names the library file of the rows below it. A row is the minor version,
                 * the start and the end of the declaration, the start and the end of its name, the kind and the
                 * declaration itself. A method returns the text because the compiler would copy a constant into every
                 * class that names it.
                 *
                 * @return the rows, with lines that end in U+000A
                 */
                @NotNull
                static String text() {
                    return \"""
            """.formatted(LibrarySources.GENERATED_MARK);

    /**
     * Source behind the rows.
     */
    private static final String TAIL = """
            \""";
                }

                // @formatter:on
            }
            """;

    @Test
    @DisplayName("the generated rows equal the declarations")
    void generatedRowsAreCurrent() {
        final Repository repository = Repository.current();
        // Only the intrinsic modules are always loaded; a module written in XINI is reached by an include.
        final List<Declared> declared = LibraryDeclarations.read(LibrarySources.read(repository)).stream()
                .filter(each -> LibraryDeclarations.INTRINSIC_MODULES.contains(each.part().module())).toList();
        assertThat(declared).as("declarations below " + LibrarySources.DIRECTORY).isNotEmpty();
        final String source = HEAD + rows(declared) + TAIL;
        try {
            Golden.assertMatches(repository.root().resolve(GENERATED_FILE), source);
        } catch (final SnapshotMismatchError error) {
            throw new AssertionError("the generated library rows are not current; run:\n"
                    + LibrarySources.regenerationCommand() + "\n\n" + error.getMessage(), error);
        }
    }

    @Test
    @DisplayName("each built-in leads to its declaration and to its name in the library text")
    void declarationsPointAtTheirText() {
        assumeFalse(ExpectMode.current().rewritesMismatches(), "the compiled rows are older than the texts");
        final BuiltinSignatures table = BuiltinSignatures.standard();
        for (final BuiltinSignature signature : table.all()) {
            assertPointsAt(signature.declaration(), signature.name(),
                    signature.form() == BuiltinSignature.Form.CONSTANT ? "const " : "fn ");
        }
        for (final CapabilityFunction function : CapabilityFunction.values()) {
            assertPointsAt(function.declaration(), function.functionName(), "fn ");
        }
        final List<Declared> declared = LibraryDeclarations.read(LibraryTexts.parts());
        for (final Declared each : declared) {
            final String name = each.id().substring(each.id().lastIndexOf('.') + 1);
            switch (each.kind()) {
                case TYPE, ALIAS -> assertPointsAt(table.typeDeclaration(name), name, "type ");
                case ENUM -> assertPointsAt(table.typeDeclaration(name), name, "enum ");
                case VARIANT -> assertPointsAt(table.constructorDeclaration(name), name, "");
                default -> {
                }
            }
        }
        assertThat(declared).extracting(Declared::kind).contains(Kind.TYPE, Kind.ALIAS, Kind.ENUM, Kind.VARIANT);
        for (final Declared one : declared) {
            for (final Declared two : declared) {
                // a variant lies inside its enum and a unit inside its quantity type
                final boolean nested = two.kind() == Kind.VARIANT || one.kind() == Kind.VARIANT
                        || two.kind() == Kind.UNIT || one.kind() == Kind.UNIT;
                if (one != two && one.part() == two.part() && !nested) {
                    assertThat(one.range().start() >= two.range().end() || two.range().start() >= one.range().end())
                            .as(one.id() + " and " + two.id()).isTrue();
                }
            }
        }
        assertPointsAt(table.quantityMember("count"), "count", "fn ");
        for (final String name : List.of("ZERO", "MIN", "MAX")) {
            assertPointsAt(table.quantityMember(name), name, "const ");
        }
    }

    @Test
    @DisplayName("a source line stands before the rows of each part, and every kind has its word")
    void writesRows() {
        assertThat(rows(List.of(declared("clock", "clock::now", Kind.FUNCTION, "clock::now() -> long"),
                declared("prelude", "prelude.f", Kind.FUNCTION, "prelude.f() -> int"),
                declared("prelude", "int.f", Kind.METHOD, "int.f() -> int"),
                declared("prelude", "int.A", Kind.CONSTANT, "int: const A: Self"),
                declared("prelude", "int", Kind.TYPE, "int"), declared("prelude", "i32", Kind.ALIAS, "i32 = int"),
                declared("prelude", "E", Kind.ENUM, "E"), declared("prelude", "E.A", Kind.VARIANT, "E.A"),
                declared("prelude", "quantity.count", Kind.METHOD, "quantity.count"),
                declared("prelude", "quantity.MIN", Kind.CONSTANT, "quantity.MIN")))).isEqualTo("""
                @xini:clock
                1 2 9 4 5 capability clock::now() -> long
                @xini:prelude
                1 2 9 4 5 fn prelude.f() -> int
                1 2 9 4 5 method int.f() -> int
                1 2 9 4 5 const int: const A: Self
                1 2 9 4 5 type int
                1 2 9 4 5 alias i32 = int
                1 2 9 4 5 enum E
                1 2 9 4 5 variant E.A
                1 2 9 4 5 quantity quantity.count
                1 2 9 4 5 quantity quantity.MIN
                """);
    }

    @Test
    @DisplayName("a row that does not fit on one plain line of the source is refused")
    void refusesRowsThatNeedEscapes() {
        final String longest = "x".repeat(105);

        assertThat(rows(List.of(declared("clock", "a", Kind.TYPE, longest)))).contains(longest);
        for (final String row : List.of(longest + "x", "a\\b", "a\"\"\"b", "a\nb")) {
            assertThatExceptionOfType(AssertionError.class).as(row)
                    .isThrownBy(() -> rows(List.of(declared("clock", "a", Kind.TYPE, row))))
                    .withMessageContaining("xini:clock").withMessageContaining(row);
        }
    }

    /**
     * Requires that the ranges of a declaration hold what they should.
     *
     * @param declaration the declaration
     * @param name expected text of the name
     * @param keyword expected text in front of the name
     */
    private static void assertPointsAt(@Nullable final BuiltinDeclaration declaration, @NotNull final String name,
                                       @NotNull final String keyword) {
        assertThat(declaration).as(name).isNotNull();
        final LibraryPart part = LibraryTexts.find(declaration.source());
        assertThat(part).as(name).isNotNull();
        final String text = part.text();
        final int start = declaration.name().start();
        assertThat(text.substring(start, declaration.name().end())).isEqualTo(name);
        assertThat(text.substring(0, start)).as(name).endsWith(keyword);
        final String whole = text.substring(declaration.range().start(), declaration.range().end());
        assertThat(whole).as(name).matches("(?s)(///|#\\[|pub |fn |const ).*[;}]");
        assertThat(text.substring(text.lastIndexOf('\n', declaration.range().start()) + 1,
                declaration.range().start())).as(name).isBlank();
    }

    /**
     * Writes the rows.
     *
     * @param declared declarations in table order
     * @return the lines, each ended by a line feed
     */
    @NotNull
    private static String rows(@NotNull final List<Declared> declared) {
        final StringBuilder result = new StringBuilder();
        LibraryPart part = null;
        for (final Declared declaration : declared) {
            if (!declaration.part().equals(part)) {
                part = declaration.part();
                result.append('@').append(part.resource().canonical()).append('\n');
            }
            final String row = declaration.minor() + " " + declaration.range().start() + ' '
                    + declaration.range().end() + ' ' + declaration.name().start() + ' ' + declaration.name().end()
                    + ' ' + word(declaration) + ' ' + declaration.row();
            if (row.length() > MAX_LINE || row.contains("\\") || row.contains("\"\"\"") || row.contains("\n")) {
                throw new AssertionError(part.resource().canonical()
                        + " has a row that needs more than one plain line: " + row);
            }
            result.append(row).append('\n');
        }
        return result.toString();
    }

    /**
     * Names the kind of a row.
     *
     * @param declaration the declaration
     * @return the word of its kind; a function outside the prelude belongs to a capability
     */
    @NotNull
    private static String word(@NotNull final Declared declaration) {
        return switch (declaration.kind()) {
            case FUNCTION -> "prelude".equals(declaration.part().module()) ? "fn" : "capability";
            case METHOD -> declaration.id().startsWith("quantity.") ? "quantity" : "method";
            case CONSTANT -> declaration.id().startsWith("quantity.") ? "quantity" : "const";
            case TYPE -> "type";
            case ALIAS -> "alias";
            case ENUM -> declaration.nonExhaustive() ? "non_exhaustive_enum" : "enum";
            case VARIANT -> "variant";
            case QUANTITY, UNIT -> throw new AssertionError(declaration.id() + " belongs to a module that is written "
                    + "in XINI and has no row");
        };
    }

    /**
     * Makes a declaration with a fixed version and fixed offsets.
     *
     * @param module id of its module
     * @param id the id
     * @param kind the kind
     * @param row the row
     * @return the declaration
     */
    @NotNull
    private static Declared declared(@NotNull final String module, @NotNull final String id,
                                     @NotNull final Kind kind, @NotNull final String row) {
        return new Declared(id, kind, new LibraryPart(ResourceId.parse("xini:" + module), module, "text of a part"),
                row, 1, true, false, TextRange.of(2, 9), TextRange.of(4, 5));
    }
}
