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
package de.splatgames.aether.xini.model.entry;

import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.XiniType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies declared-type result states, equality and hash distribution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DeclaredTypeTest {

    /**
     * Factories expose exactly the fields permitted by their status.
     */
    @Test
    @SuppressWarnings("removal")
    void factoriesPreserveStatusInvariants() {
        final XiniPath path = XiniPath.of("port");
        final Declaration site = declaration("port: int = 1\n");
        final DeclaredType undeclared = DeclaredType.undeclared(path);
        final DeclaredType declared = DeclaredType.declared(path, XiniType.INT, null, site, List.of());
        final DeclaredType invalid = DeclaredType.invalid(path, site, List.of());
        assertThat(undeclared.status()).isEqualTo(DeclaredType.Status.UNDECLARED);
        assertThat(undeclared.type()).isNull();
        assertThat(undeclared.site()).isNull();
        assertThat(undeclared.dissenting()).isEmpty();
        assertThat(undeclared.isDeclared()).isFalse();
        assertThat(declared.status()).isEqualTo(DeclaredType.Status.DECLARED);
        assertThat(declared.type()).isEqualTo(XiniType.INT);
        assertThat(declared.site()).isSameAs(site);
        assertThat(declared.isDeclared()).isTrue();
        assertThat(invalid.status()).isEqualTo(DeclaredType.Status.INVALID);
        assertThat(invalid.type()).isNull();
        assertThat(invalid.site()).isSameAs(site);
    }

    /**
     * Equality includes state while display remains bounded.
     */
    @Test
    @SuppressWarnings("removal")
    void equalityAndDisplayAreStructuralAndBounded() {
        final XiniPath path = XiniPath.of("port");
        final Declaration site = declaration("port: int = 1\n");
        final DeclaredType first = DeclaredType.declared(path, XiniType.INT, null, site, List.of());
        final DeclaredType same = DeclaredType.declared(path, XiniType.INT, null, site, List.of());
        final DeclaredType other = DeclaredType.declared(path, XiniType.LONG, null, site, List.of());
        assertThat(first).isEqualTo(same).hasSameHashCodeAs(same).isNotEqualTo(other);
        assertThat(first.toString()).isEqualTo("DeclaredType[port: int]");
        final DeclaredType longPath = DeclaredType.undeclared(XiniPath.of("a".repeat(5_000)));
        assertThat(longPath.toString()).hasSizeLessThan(400).endsWith(" undeclared]");
    }

    /**
     * Path identity contributes enough entropy for large same-type declared results.
     */
    @Test
    @SuppressWarnings("removal")
    void hashesSameTypeAcrossPaths() {
        final StringBuilder source = new StringBuilder();
        for (int index = 0; index < 1_000; index++) {
            source.append("key").append(index).append(": int = 1\n");
        }
        final ModelLoads.Load load = ModelLoads.load("app.xini", source.toString());
        final List<Declaration> declarations = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root())).declarations();
        final Set<Integer> hashes = new HashSet<>();
        for (final Declaration declaration : declarations) {
            hashes.add(DeclaredType.declared(declaration.path(), XiniType.INT, null, declaration, List.of())
                    .hashCode());
        }

        assertThat(hashes).hasSizeGreaterThan(900);
    }

    /**
     * Dissenting annotations retain their public order and offer constant-time membership.
     */
    @Test
    @SuppressWarnings("removal")
    void indexesDissentingOccurrences() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "k: int = 1\nk: long = 2\nk: long = 3\n");
        final List<Declaration> declarations = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root())).declarations();
        final DeclaredType declared = DeclaredType.declared(XiniPath.of("k"), XiniType.INT, null,
                declarations.getFirst(),
                declarations.subList(1, declarations.size()));

        assertThat(declared.dissenting()).containsExactly(declarations.get(1), declarations.get(2));
        assertThat(declared.isDissenting(declarations.get(1))).isTrue();
        assertThat(declared.isDissenting(declarations.get(2))).isTrue();
        assertThat(declared.isDissenting(declarations.getFirst())).isFalse();
    }

    /**
     * A declaring site must belong to the queried path.
     */
    @Test
    @SuppressWarnings("removal")
    void rejectsForeignSite() {
        final Declaration site = declaration("port: int = 1\n");
        assertThatThrownBy(() -> DeclaredType.declared(
                XiniPath.of("other"), XiniType.INT, null, site, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * Reads the sole declaration from a source fixture.
     *
     * @param source one-entry XINI source
     * @return parsed declaration
     */
    @NotNull
    private static Declaration declaration(@NotNull final String source) {
        final ModelLoads.Load load = ModelLoads.load("app.xini", source);
        return load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root())).declarations().getFirst();
    }
}
