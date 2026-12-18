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

import de.splatgames.aether.nodes.analysis.unify.UnificationTable;
import de.splatgames.aether.nodes.analysis.unify.Unifier;
import de.splatgames.aether.xini.model.type.XiniType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks deterministic algebraic properties over seeded generated types.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CheckTypePropertyTest {

    /**
     * Supplies the atom alternatives used by the builder.
     */
    @NotNull private static final XiniType[] ATOMS = {XiniType.INT, XiniType.LONG, XiniType.STRING, XiniType.BOOLEAN};

    @Test
    @DisplayName("seeded generated types preserve equality hashes conversions names and reflexive unification")
    void checksGeneratedTypes() {
        final SplittableRandom random = new SplittableRandom(20261013L);
        for (int sample = 0; sample < 2_000; sample++) {
            final long seed = random.nextLong();
            final CheckType built = build(new SplittableRandom(seed), 6);
            final CheckType rebuilt = build(new SplittableRandom(seed), 6);
            final CheckType other = build(new SplittableRandom(~seed), 6);

            assertThat(rebuilt).isEqualTo(built).isNotSameAs(built).hasSameHashCodeAs(built);
            final XiniType key = built.toKeyType();
            if (key != null) {
                assertThat(CheckType.of(key)).isEqualTo(built);
            }
            if (TypeRules.keyStorable(built, TypeMembers.OPAQUE).isAccepted()) {
                assertThat(built.toKeyType()).isNotNull();
            }
            if (!built.equals(other)) {
                assertThat(built.name()).isNotEqualTo(other.name());
            }
            final UnificationTable<CheckType> table = UnificationTable.create();
            assertThat(Unifier.of(table, XiniTypeStructure.INSTANCE).unify(built, built).isUnified()).isTrue();
        }
    }

    /**
     * Builds a bounded checker term from a deterministic byte-free program.
     *
     * @param random source of structural choices
     * @param remaining maximum additional nesting depth
     * @return independently allocated checker term
     */
    @NotNull
    private static CheckType build(@NotNull final SplittableRandom random, final int remaining) {
        if (remaining == 0 || random.nextInt(5) == 0) {
            return CheckType.of(ATOMS[random.nextInt(ATOMS.length)]);
        }
        return switch (random.nextInt(6)) {
            case 0 -> CheckType.listOf(build(random, remaining - 1));
            case 1 -> CheckType.optionalOf(build(random, remaining - 1));
            case 2 -> CheckType.mapOf(CheckType.STRING, build(random, remaining - 1));
            case 3 -> CheckType.tupleOf(children(random, remaining - 1, 2 + random.nextInt(3)));
            case 4 -> CheckType.resultOf(build(random, remaining - 1), build(random, remaining - 1));
            default -> CheckType.functionOf(children(random, remaining - 1, random.nextInt(4)),
                    build(random, remaining - 1));
        };
    }

    /**
     * Builds between zero and four independent child terms.
     *
     * @param random source of structural choices
     * @param remaining maximum additional nesting depth of each child
     * @param count exact child count
     * @return ordered independently allocated children
     */
    @NotNull
    private static List<CheckType> children(@NotNull final SplittableRandom random, final int remaining,
                                            final int count) {
        final List<CheckType> children = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            children.add(build(random, remaining));
        }
        return List.copyOf(children);
    }
}
