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

package de.splatgames.aether.xini.runtime.value;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.xini.model.type.XiniType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies variant families, charged construction, validation and iterative structure.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniVariantTest {

    @Test
    @DisplayName("option result and tuple factories expose stable tags and exact charges")
    void createsBuiltInFamilies() {
        final ExecutionContext context = context(100L);
        final XiniVariant some = XiniVariant.some(context, 5L);
        final XiniVariant ok = XiniVariant.ok(context, "yes");
        final XiniVariant err = XiniVariant.err(context, "no");
        final XiniVariant tuple = XiniVariant.tuple(context, List.of(1L, 2L, 3L));

        assertAll(
                () -> assertThat(context.allocationUnitsUsed()).isEqualTo(10L),
                () -> assertThat(some.isSome()).isTrue(),
                () -> assertThat(some.isNone()).isFalse(),
                () -> assertThat(ok.isOk()).isTrue(),
                () -> assertThat(err.isErr()).isTrue(),
                () -> assertThat(tuple.family()).isSameAs(XiniVariant.Family.TUPLE),
                () -> assertThat(tuple.arity()).isEqualTo(3),
                () -> assertThat(tuple.field(1)).isEqualTo(2L),
                () -> assertThatExceptionOfType(UnsupportedOperationException.class)
                        .isThrownBy(() -> tuple.fields().add(4L)),
                () -> assertThat(XiniVariant.none()).isSameAs(XiniVariant.none()),
                () -> assertThat(XiniVariant.unit()).isSameAs(XiniVariant.unit()),
                () -> assertThat(XiniVariant.none().isNone()).isTrue());
    }

    @Test
    @DisplayName("declared struct and enum variants preserve metadata without fields in string forms")
    void createsDeclaredFamilies() {
        final ExecutionContext context = context(100L);
        final XiniType type = XiniType.named("Sink");
        final XiniVariant struct = XiniVariant.struct(context, type, List.of("s3cr3t", 2L));
        final XiniVariant variant = XiniVariant.variant(context, type, 3, "Syslog", List.of(1L, 2L));

        assertAll(
                () -> assertThat(struct.family()).isSameAs(XiniVariant.Family.STRUCT),
                () -> assertThat(struct.type()).isEqualTo(type),
                () -> assertThat(struct.tag()).isZero(),
                () -> assertThat(struct.name()).isEqualTo("Sink"),
                () -> assertThat(struct).hasToString("XiniVariant[STRUCT Sink, 2 fields]")
                        .asString().doesNotContain("s3cr3t"),
                () -> assertThat(variant).hasToString("XiniVariant[ENUM Sink::Syslog, 2 fields]"),
                () -> assertThat(variant.tag()).isEqualTo(3),
                () -> assertThat(variant.weight()).isEqualTo(3L),
                () -> assertThat(variant.depth()).isEqualTo(1));
    }

    @Test
    @DisplayName("one-field variants use the singular payload-free summary")
    void rendersSingularFieldCount() {
        final XiniVariant some = XiniVariant.some(context(10L), "s3cr3t");

        assertThat(some).hasToString("XiniVariant[OPTION Some, 1 field]")
                .asString().doesNotContain("s3cr3t");
    }

    @Test
    @DisplayName("tuple declared type name and field validation reject malformed variants")
    void rejectsMalformedVariants() {
        final ExecutionContext context = context(1_000L);
        final XiniType type = XiniType.named("Mode");

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        XiniVariant.tuple(context, List.of())),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        XiniVariant.tuple(context, List.of(1L))),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        XiniVariant.struct(context, XiniType.PATH, List.of())),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        XiniVariant.struct(context, type.optional(), List.of())),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        XiniVariant.struct(context, XiniType.INT, List.of())),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        XiniVariant.variant(context, type, 0, "", List.of())),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        XiniVariant.variant(context, type, 0, "\uD800", List.of())));
    }

    @Test
    @DisplayName("variant hashes distinguish tags and successive Some nesting")
    void distributesHashes() {
        final ExecutionContext context = context(1_000L);
        final XiniType type = XiniType.named("Tag");
        final Set<Integer> tagHashes = new HashSet<>();
        for (int tag = 0; tag < 100; tag++) {
            tagHashes.add(XiniVariant.variant(context, type, tag, "V", List.of()).hashCode());
        }
        final Set<Integer> optionHashes = new HashSet<>();
        XiniVariant option = XiniVariant.none();
        for (int depth = 0; depth < 200; depth++) {
            option = XiniVariant.some(context, option);
            optionHashes.add(option.hashCode());
        }

        assertAll(
                () -> assertThat(tagHashes).hasSize(100),
                () -> assertThat(optionHashes).hasSize(200));
    }

    @Test
    @DisplayName("one hundred thousand nested options compare without Java recursion")
    void comparesDeepOptionsIteratively() {
        final ExecutionContext context = context(500_000L);
        XiniVariant left = XiniVariant.none();
        XiniVariant right = XiniVariant.none();
        for (int depth = 0; depth < 100_000; depth++) {
            left = XiniVariant.some(context, left);
            right = XiniVariant.some(context, right);
        }
        final XiniVariant deepLeft = left;
        final XiniVariant deepRight = right;

        assertAll(
                () -> assertThat(deepLeft.depth()).isEqualTo(100_001),
                () -> assertThat(deepLeft.weight()).isEqualTo(100_001L),
                () -> assertThat(deepLeft).isEqualTo(deepRight).hasSameHashCodeAs(deepRight));
    }

    @Test
    @DisplayName("a replaced field gives an equal variant to one built at once and changes nothing else")
    void replacesFields() {
        final ExecutionContext context = context(1_000L);
        final XiniType type = XiniType.named("Sink");
        final XiniVariant nested = XiniVariant.some(context, XiniVariant.some(context, "long text"));
        final XiniVariant original = XiniVariant.variant(context, type, 3, "Syslog", List.of(nested, 2L));
        final long charged = context.allocationUnitsUsed();
        final XiniVariant changed = original.with(0, "ab");
        final XiniVariant expected = XiniVariant.variant(context, type, 3, "Syslog", List.of("ab", 2L));

        assertAll(
                () -> assertThat(changed).isEqualTo(expected).hasSameHashCodeAs(expected),
                () -> assertThat(changed.family()).isSameAs(XiniVariant.Family.ENUM),
                () -> assertThat(changed.type()).isEqualTo(type),
                () -> assertThat(changed.tag()).isEqualTo(3),
                () -> assertThat(changed.name()).isEqualTo("Syslog"),
                () -> assertThat(changed.fields()).containsExactly("ab", 2L),
                () -> assertThat(changed.weight()).isEqualTo(4L),
                () -> assertThat(changed.depth()).isEqualTo(1),
                () -> assertThat(original.fields()).containsExactly(nested, 2L),
                () -> assertThat(original.weight()).isEqualTo(13L),
                () -> assertThat(original.depth()).isEqualTo(3),
                () -> assertThat(charged).isEqualTo(7L));
    }

    @Test
    @DisplayName("replacing a field outside the variant or with null is refused")
    void refusesInvalidFields() {
        final XiniVariant tuple = XiniVariant.tuple(context(10L), List.of(1L, 2L));

        assertAll(
                () -> assertThatExceptionOfType(IndexOutOfBoundsException.class)
                        .isThrownBy(() -> tuple.with(2, 1L)),
                () -> assertThatExceptionOfType(IndexOutOfBoundsException.class)
                        .isThrownBy(() -> tuple.with(-1, 1L)),
                () -> assertThatExceptionOfType(IndexOutOfBoundsException.class)
                        .isThrownBy(() -> XiniVariant.none().with(0, 1L)),
                () -> assertThatNullPointerException().isThrownBy(() -> tuple.with(0, null)));
    }

    /**
     * Creates a context with one allocation-unit budget.
     *
     * @param allocationUnits allocation budget
     * @return fresh context
     */
    @NotNull
    private static ExecutionContext context(final long allocationUnits) {
        return ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxAllocationUnits(allocationUnits))
                .build();
    }
}
