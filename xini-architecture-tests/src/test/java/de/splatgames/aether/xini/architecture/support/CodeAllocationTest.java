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

package de.splatgames.aether.xini.architecture.support;

import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies validation, name decomposition and range membership of code allocations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeAllocationTest {

    @Test
    @DisplayName("rejects null allocation components and range elements")
    void rejectsNullComponents() {
        final CodeRange range = new CodeRange(1_201, 1_206, "sections and paths");

        assertAll(
                () -> assertThatThrownBy(() -> new CodeAllocation(null, "xini-model", List.of(range)))
                        .isInstanceOf(NullPointerException.class).hasMessage("binaryName"),
                () -> assertThatThrownBy(() -> new CodeAllocation("x.Y", null, List.of(range)))
                        .isInstanceOf(NullPointerException.class).hasMessage("module"),
                () -> assertThatThrownBy(() -> new CodeAllocation("x.Y", "xini-model", null))
                        .isInstanceOf(NullPointerException.class).hasMessage("ranges"),
                () -> assertThatThrownBy(() -> new CodeAllocation(
                        "x.Y", "xini-model", Arrays.asList(range, null)))
                        .isInstanceOf(NullPointerException.class));
    }

    @Test
    @DisplayName("rejects an empty range allocation")
    void rejectsEmptyRanges() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new CodeAllocation("x.Y", "xini-model", List.of()))
                .withMessage("no ranges for x.Y");
    }

    @Test
    @DisplayName("rejects overlapping and descending ranges")
    void rejectsRangesThatAreNotAscendingAndDisjoint() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new CodeAllocation("x.Y", "xini-model", List.of(
                                new CodeRange(1_201, 1_206, "sections and paths"),
                                new CodeRange(1_206, 1_210, "sections and paths"))))
                        .withMessage("ranges of x.Y must be ascending and disjoint"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new CodeAllocation("x.Y", "xini-model", List.of(
                                new CodeRange(1_201, 1_206, "sections and paths"),
                                new CodeRange(1_100, 1_100, "types and conversion"))))
                        .withMessage("ranges of x.Y must be ascending and disjoint"));
    }

    @Test
    @DisplayName("copies and freezes the supplied ranges")
    void copiesAndFreezesRanges() {
        final List<CodeRange> ranges = new ArrayList<>();
        ranges.add(new CodeRange(1_201, 1_206, "sections and paths"));
        final CodeAllocation allocation = new CodeAllocation(
                "de.splatgames.aether.xini.model.diagnostic.XiniPathCodes", "xini-model", ranges);

        ranges.add(new CodeRange(1_214, 1_214, "sections and paths"));

        assertThat(allocation.ranges()).containsExactly(new CodeRange(1_201, 1_206, "sections and paths"));
        assertThatThrownBy(() -> allocation.ranges().add(new CodeRange(1_214, 1_214, "sections and paths")))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("splits the package and simple name at the final separator")
    void returnsSimpleAndPackageNames() {
        final CodeAllocation allocation = new CodeAllocation(
                "de.splatgames.aether.xini.model.diagnostic.XiniPathCodes",
                "xini-model",
                List.of(new CodeRange(1_201, 1_206, "sections and paths")));

        assertAll(
                () -> assertThat(allocation.simpleName()).isEqualTo("XiniPathCodes"),
                () -> assertThat(allocation.packageName())
                        .isEqualTo("de.splatgames.aether.xini.model.diagnostic"));
    }

    @Test
    @DisplayName("tests membership across every allocated range")
    void containsAllocatedNumbers() {
        final CodeAllocation allocation = new CodeAllocation("x.Y", "xini-model", List.of(
                new CodeRange(1_201, 1_206, "sections and paths"),
                new CodeRange(1_214, 1_214, "sections and paths")));

        assertAll(
                () -> assertThat(allocation.contains(1_206)).isTrue(),
                () -> assertThat(allocation.contains(1_207)).isFalse(),
                () -> assertThat(allocation.contains(1_214)).isTrue());
    }
}
