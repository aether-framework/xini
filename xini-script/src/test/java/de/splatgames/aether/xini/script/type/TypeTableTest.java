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

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies immutable type-table lookups and nominal member identity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeTableTest {
    private static final ResourceId FILE = ResourceId.parse("mem:/app.xini");

    @Test
    @DisplayName("members and plain-enum checks use nominal declaration identity")
    @SuppressWarnings("removal")
    void resolvesMembersByNominalIdentity() {
        final XiniSymbol.Item struct = item("Endpoint", ItemKind.STRUCT, FILE);
        final XiniSymbol.Item sameName = item("Endpoint", ItemKind.STRUCT, ResourceId.parse("mem:/other.xini"));
        final XiniSymbol.Item enumeration = item("Mode", ItemKind.ENUM, FILE);
        final TypeTable table = TypeTable.create(
                Map.of(struct, new TypeTable.StructType(struct,
                        List.of(new TypeTable.Field("port", CheckType.INT)))),
                Map.of(enumeration, new TypeTable.EnumType(enumeration,
                        List.of(new TypeTable.Variant("On", TypeTable.Form.UNIT, List.of())))),
                Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of());

        assertThat(table.members(CheckType.declared(struct))).containsExactly(CheckType.INT);
        assertThat(table.members(CheckType.declared(sameName))).isNull();
        assertThat(table.isPlainEnum(CheckType.declared(enumeration))).isTrue();
        assertThat(table.isPlainEnum(CheckType.declared(struct))).isFalse();
    }

    @Test
    @DisplayName("method lookup normalizes names and unknown declarations return poison")
    @SuppressWarnings("removal")
    void findsMethodsAndPoisonsUnknownDeclarations() {
        final XiniSymbol.Item struct = item("Endpoint", ItemKind.STRUCT, FILE);
        final FunctionSignature signature = FunctionSignature.of("café", List.of(), CheckType.UNIT);
        final Map<XiniSymbol.Item, TypeTable.StructType> structs = Map.of(struct,
                new TypeTable.StructType(struct, List.of()));
        final Map<XiniSymbol.Item, TypeTable.EnumType> enums = Map.of();
        final Map<XiniSymbol.Item, CheckType> aliases = Map.of();
        final Map<XiniSymbol.Item, CheckType> constants = Map.of();
        final Map<XiniSymbol.Item, FunctionSignature> signatures = Map.of();
        final Map<XiniSymbol.Item, List<TypeTable.MethodType>> methods = Map.of(struct,
                List.of(new TypeTable.MethodType("café", false, signature)));
        final Map<ResourceId, List<XiniSymbol.Item>> fileTypes = Map.of(FILE, List.of(struct));
        final TypeTable table = TypeTable.create(structs, enums, aliases, constants, signatures, methods, fileTypes,
                Map.of(FILE, TypeResolver.NONE));
        final int expectedHash = 31 * (31 * (31 * (31 * (31 * (31 * (31 * structs.hashCode() + enums.hashCode())
                + aliases.hashCode()) + constants.hashCode()) + signatures.hashCode()) + methods.hashCode())
                + fileTypes.hashCode()) + Map.of().hashCode();

        assertThat(table.method(struct, "café")).isEqualTo(new TypeTable.MethodType("café", false, signature));
        assertThat(table.typeOf(struct)).isEqualTo(CheckType.declared(struct));
        assertThat(table.hashCode()).isEqualTo(expectedHash);
        assertThat(table.typeOf(item("Missing", ItemKind.TYPE_ALIAS, FILE))).isEqualTo(CheckType.ERROR);
        assertThat(table.resolver(ResourceId.parse("mem:/missing.xini"))).isSameAs(TypeResolver.NONE);
    }

    @Test
    @DisplayName("variant hashes use form ordinals rather than JVM identities")
    void hashCodesUseEnumOrdinals() {
        final TypeTable.Variant variant = new TypeTable.Variant("Some", TypeTable.Form.TUPLE,
                List.of(new TypeTable.Field("0", CheckType.INT)));
        final int expected = 31 * (31 * "Some".hashCode() + 1) + variant.fields().hashCode();

        assertThat(variant.hashCode()).isEqualTo(expected);
    }

    @Test
    @DisplayName("public table values reject invalid arguments")
    void rejectsNulls() {
        assertThatNullPointerException().isThrownBy(() -> TypeTable.empty().struct(null))
                .withMessage("declaration");
        assertThatNullPointerException().isThrownBy(() -> TypeTable.empty().method(null, "m"))
                .withMessage("type");
        assertThatNullPointerException().isThrownBy(() -> TypeTable.empty().resolver(null))
                .withMessage("file");
        assertThatIllegalArgumentException().isThrownBy(() -> new TypeTable.Field("Café", CheckType.STRING))
                .withMessage("name must be NFC");
    }

    /**
     * Creates one declaration identity.
     *
     * @param name normalized name
     * @param kind declaration kind
     * @param file declaring file
     * @return declaration identity
     */
    @NotNull
    private static XiniSymbol.Item item(@NotNull final String name, @NotNull final ItemKind kind,
                                        @NotNull final ResourceId file) {
        return new XiniSymbol.Item(Name.of(name), kind, file);
    }
}
