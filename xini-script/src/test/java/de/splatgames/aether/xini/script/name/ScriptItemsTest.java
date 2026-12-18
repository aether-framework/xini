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

package de.splatgames.aether.xini.script.name;

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies immutable per-file script item results.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptItemsTest {
    private static final ResourceId FILE = ResourceId.parse("mem:/app.xini");
    private static final Span NAME = Span.of(0, 1, 2);
    private static final Span ITEM = Span.of(0, 0, 3);

    @Test
    @DisplayName("results copy lists retain rejected declarations and find only accepted ones")
    void copiesAndFindsAcceptedDeclarations() {
        final ScriptItems.Declaration accepted = declaration("Café", ItemKind.STRUCT, true);
        final ScriptItems.Declaration rejected = declaration("Bad", ItemKind.STRUCT, false);
        final List<ScriptItems.Declaration> declarations = new ArrayList<>(List.of(accepted, rejected));
        final ScriptItems items = ScriptItems.of(FILE, true, declarations, List.of(), List.of(), List.of());
        declarations.clear();
        final int declarationsHash = List.of(accepted, rejected).hashCode();
        final int emptyHash = List.of().hashCode();
        final int expectedHash = 31 * (31 * (31 * (31 * (31 * FILE.hashCode() + Boolean.hashCode(true))
                + declarationsHash) + emptyHash) + emptyHash) + emptyHash;

        assertThat(items.declarations()).containsExactly(accepted, rejected);
        assertThat(items.find("Café", XiniNamespace.TYPE)).isEqualTo(accepted);
        assertThat(items.find("Bad", XiniNamespace.TYPE)).isNull();
        assertThat(items.size()).isEqualTo(2);
        assertThat(items.hashCode()).isEqualTo(expectedHash);
        assertThat(items.toString()).isEqualTo("ScriptItems[mem:/app.xini, 2 items]");
        assertThatThrownBy(() -> items.declarations().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("empty results are unanalysed and file-specific")
    void createsFileSpecificEmptyResults() {
        final ScriptItems first = ScriptItems.empty(FILE);
        final ScriptItems second = ScriptItems.empty(ResourceId.parse("mem:/other.xini"));

        assertThat(first.isAnalysed()).isFalse();
        assertThat(first.size()).isZero();
        assertThat(first).isNotEqualTo(second);
    }

    @Test
    @DisplayName("capability descriptors remain outside ordinary declarations")
    void separatesCapabilities() {
        final ScriptItems.Declaration capability = declaration("clock", ItemKind.EXTERN_CAPABILITY, true);
        final ScriptItems items = ScriptItems.of(FILE, true, List.of(), List.of(), List.of(), List.of(capability));

        assertThat(items.capabilities()).containsExactly(capability);
        assertThatIllegalArgumentException().isThrownBy(() ->
                ScriptItems.of(FILE, true, List.of(capability), List.of(), List.of(), List.of()));
        assertThatIllegalArgumentException().isThrownBy(() ->
                ScriptItems.of(FILE, true, List.of(), List.of(), List.of(),
                        List.of(declaration("C", ItemKind.CONST, true))));
    }

    @Test
    @DisplayName("a method is found by its type and name, and the first one of a name counts over all blocks")
    void findsMethods() {
        final ScriptItems.Method first = method("café", false);
        final ScriptItems.Method other = method("b", false);
        final ScriptItems items = ScriptItems.of(FILE, true, List.of(), List.of(
                block("S", first), block("T", other), block("S", method("café", true), method("c", true))),
                List.of(), List.of());

        assertThat(items.findMethod("S", "cafe\u0301")).isSameAs(first);
        assertThat(items.findMethod("S", "c")).isEqualTo(method("c", true));
        assertThat(items.findMethod("T", "b")).isSameAs(other);
        assertThat(items.findMethod("S", "b")).isNull();
        assertThat(items.findMethod("U", "b")).isNull();
        assertThatNullPointerException().isThrownBy(() -> items.findMethod(null, "b")).withMessage("typeName");
        assertThatNullPointerException().isThrownBy(() -> items.findMethod("S", null)).withMessage("name");
    }

    @Test
    @DisplayName("factories and records reject null collection elements")
    void rejectsNulls() {
        assertThatNullPointerException().isThrownBy(() -> ScriptItems.empty(null)).withMessage("file");
        assertThatNullPointerException().isThrownBy(() ->
                ScriptItems.of(FILE, true, List.of(), null, List.of(), List.of())).withMessage("impls");
        assertThatNullPointerException().isThrownBy(() ->
                new ScriptItems.Method(null, NAME, ITEM, false)).withMessage("name");
    }

    /**
     * Creates one method descriptor.
     *
     * @param name normalized name
     * @param hasSelf whether it has a receiver
     * @return method descriptor
     */
    @NotNull
    private static ScriptItems.Method method(@NotNull final String name, final boolean hasSelf) {
        return new ScriptItems.Method(Name.of(name), NAME, ITEM, hasSelf);
    }

    /**
     * Creates one implementation block.
     *
     * @param type normalized type name
     * @param methods methods in source order
     * @return block descriptor
     */
    @NotNull
    private static ScriptItems.ImplBlock block(@NotNull final String type,
                                               @NotNull final ScriptItems.Method... methods) {
        return new ScriptItems.ImplBlock(Name.of(type), NAME, ITEM, List.of(methods));
    }

    /**
     * Creates one declaration descriptor.
     *
     * @param name normalized name
     * @param kind item kind
     * @param accepted accepted state
     * @return declaration descriptor
     */
    @NotNull
    private static ScriptItems.Declaration declaration(@NotNull final String name, @NotNull final ItemKind kind,
                                                       final boolean accepted) {
        return new ScriptItems.Declaration(new XiniSymbol.Item(Name.of(name), kind, FILE), false, accepted,
                NAME, ITEM, List.of());
    }
}
