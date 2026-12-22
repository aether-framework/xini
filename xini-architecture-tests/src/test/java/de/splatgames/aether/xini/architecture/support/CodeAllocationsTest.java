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
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the enum allocations and topic blocks of the XINI code space.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeAllocationsTest {

    /**
     * Category of the block reserved for unfinished features; the code space declares no range there.
     */
    private static final String RESERVED_UNFINISHED = "reserved: unfinished features";

    @Test
    @DisplayName("the real allocation and topic tables are consistent")
    void tableIsConsistent() {
        assertThat(CodeAllocations.violations(CodeAllocations.all(), CodeAllocations.topicBlocks())).isEmpty();
    }

    @Test
    @DisplayName("topic blocks cover every code-space range without overlap")
    void topicBlocksCoverTheCodeSpace() {
        final List<CodeAllocations.TopicBlock> blocks = CodeAllocations.topicBlocks();
        for (int index = 1; index < blocks.size(); index++) {
            assertThat(blocks.get(index).range().first()).isGreaterThan(blocks.get(index - 1).range().last());
        }
        for (final CodeAllocations.TopicBlock block : blocks) {
            final CodeRange blockRange = block.range();
            if (RESERVED_UNFINISHED.equals(blockRange.category()) && block.modules().isEmpty()) {
                final boolean inSpace = XiniCodeSpace.SPACE.ranges().stream().anyMatch(spaceRange ->
                        spaceRange.first() <= blockRange.last() && spaceRange.last() >= blockRange.first());
                assertThat(inSpace).as("the reserved block %s is outside the code space", blockRange).isFalse();
                continue;
            }
            final boolean liesInSpaceRange = XiniCodeSpace.SPACE.ranges().stream().anyMatch(spaceRange ->
                    spaceRange.first() <= blockRange.first() && spaceRange.last() >= blockRange.last());
            assertThat(liesInSpaceRange).as("topic block %s lies in a code-space range", blockRange).isTrue();
        }
        for (final CodeRange spaceRange : XiniCodeSpace.SPACE.ranges()) {
            int size = 0;
            for (final CodeAllocations.TopicBlock block : blocks) {
                final CodeRange range = block.range();
                if (spaceRange.first() <= range.first() && spaceRange.last() >= range.last()) {
                    size += range.last() - range.first() + 1;
                }
            }
            assertThat(size).as("covered numbers in %s", spaceRange)
                    .isEqualTo(spaceRange.last() - spaceRange.first() + 1);
        }
    }

    @Test
    @DisplayName("topic blocks retain their literal boundaries and module owners")
    void topicBlocksAreLiteral() {
        assertThat(CodeAllocations.topicBlocks()).extracting(
                        block -> block.range().first(), block -> block.range().last())
                .containsExactly(
                        tuple(1, 99), tuple(100, 199), tuple(200, 249), tuple(1_000, 1_099),
                        tuple(1_100, 1_199), tuple(1_200, 1_299), tuple(1_300, 1_399), tuple(1_400, 1_449),
                        tuple(1_500, 1_519), tuple(1_600, 1_619), tuple(1_700, 1_739),
                        tuple(2_000, 2_999), tuple(3_000, 3_999), tuple(4_000, 4_999),
                        tuple(5_000, 5_999), tuple(6_000, 6_999), tuple(7_000, 7_099),
                        tuple(7_100, 7_199), tuple(7_200, 7_299), tuple(7_300, 7_999), tuple(8_000, 8_999));
        assertAll(
                () -> assertThat(Objects.requireNonNull(CodeAllocations.blockOf(1)).modules())
                        .containsExactly("xini-syntax"),
                () -> assertThat(Objects.requireNonNull(CodeAllocations.blockOf(1_700)).modules())
                        .containsExactlyInAnyOrder("xini-syntax", "xini-model", "xini-script"),
                () -> assertThat(Objects.requireNonNull(CodeAllocations.blockOf(4_000)).modules())
                        .containsExactlyInAnyOrder("xini-store", "xini"),
                () -> assertThat(Objects.requireNonNull(CodeAllocations.blockOf(7_100)).modules())
                        .containsExactly("xini-cli"),
                () -> assertThat(Objects.requireNonNull(CodeAllocations.blockOf(7_300)).modules()).isEmpty(),
                () -> assertThat(Objects.requireNonNull(CodeAllocations.blockOf(8_000)).range().category())
                        .isEqualTo(RESERVED_UNFINISHED),
                () -> assertThat(Objects.requireNonNull(CodeAllocations.blockOf(8_999)).modules()).isEmpty(),
                () -> assertThat(CodeAllocations.all()).allSatisfy(allocation -> assertThat(allocation.ranges())
                        .allSatisfy(range -> assertThat(range.first()).isLessThan(8_000))));
        assertThat(CodeAllocations.topicBlocks()).extracting(CodeAllocations.TopicBlock::modules)
                .containsExactly(
                        Set.of("xini-syntax"),
                        Set.of("xini-syntax", "xini-model"),
                        Set.of("xini-syntax", "xini-model"),
                        Set.of("xini-syntax", "xini-model"),
                        Set.of("xini-syntax", "xini-model"),
                        Set.of("xini-syntax", "xini-model"),
                        Set.of("xini-syntax", "xini-model"),
                        Set.of("xini-model"),
                        Set.of("xini-model"),
                        Set.of("xini-model"),
                        Set.of("xini-syntax", "xini-model", "xini-script"),
                        Set.of("xini-syntax", "xini-model", "xini-script"),
                        Set.of("xini-runtime"),
                        Set.of("xini-store", "xini"),
                        Set.of("xini"),
                        Set.of("xini-isolation"),
                        Set.of("xini-format"),
                        Set.of("xini-cli"),
                        Set.of("xini-lsp"),
                        Set.of(),
                        Set.of());
    }

    @Test
    @DisplayName("reports unknown modules assigned to topic blocks")
    void reportsUnknownTopicBlockModules() {
        final List<CodeAllocations.TopicBlock> blocks = List.of(new CodeAllocations.TopicBlock(
                range(1, 99), Set.of("xini-typ0")));

        assertThat(CodeAllocations.violations(List.of(), blocks))
                .containsExactly("topic block 1-99: xini-typ0 is not a published module with sources");
    }

    @Test
    @DisplayName("block lookup handles every allocation boundary")
    void blockOfAtBoundaries() {
        for (final int present : List.of(99, 100, 199, 200, 249, 1_739, 7_999, 8_000, 8_999)) {
            assertThat(CodeAllocations.blockOf(present)).as("block at %s", present).isNotNull();
        }
        for (final int absent : List.of(0, 250, 999, 1_740, 9_000, 10_000)) {
            assertThat(CodeAllocations.blockOf(absent)).as("no block at %s", absent).isNull();
        }
    }

    @Test
    @DisplayName("finds the literal syntax, value and path allocations")
    void findsLiteralAllocations() {
        final CodeAllocation syntax = Objects.requireNonNull(CodeAllocations.find(
                "de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes"));
        final CodeAllocation path = Objects.requireNonNull(CodeAllocations.find(
                "de.splatgames.aether.xini.model.diagnostic.XiniPathCodes"));
        final CodeAllocation valueSyntax = Objects.requireNonNull(CodeAllocations.find(
                "de.splatgames.aether.xini.syntax.diagnostic.XiniValueSyntaxCodes"));

        assertThat(syntax.ranges()).extracting(CodeRange::first, CodeRange::last)
                .containsExactly(tuple(1, 99));
        assertThat(path.module()).isEqualTo("xini-model");
        assertThat(path.ranges()).extracting(CodeRange::first, CodeRange::last)
                .containsExactly(tuple(1_201, 1_206), tuple(1_214, 1_214));
        assertThat(valueSyntax.ranges()).extracting(CodeRange::first, CodeRange::last)
                .containsExactly(tuple(1_000, 1_001), tuple(1_003, 1_007), tuple(1_010, 1_010));
    }

    @Test
    @DisplayName("returns null for an absent binary name and rejects null")
    void handlesAbsentAndNullNames() {
        assertThat(CodeAllocations.find("de.splatgames.aether.xini.nope.NopeCodes")).isNull();
        assertThatThrownBy(() -> CodeAllocations.find(null))
                .isInstanceOf(NullPointerException.class).hasMessage("binaryName");
    }

    @Test
    @DisplayName("renders singleton, ordinary and low-number ranges")
    void rendersRanges() {
        assertAll(
                () -> assertThat(CodeAllocations.render(range(1_214, 1_214))).isEqualTo("1214"),
                () -> assertThat(CodeAllocations.render(range(1_201, 1_206))).isEqualTo("1201-1206"),
                () -> assertThat(CodeAllocations.render(range(1, 99))).isEqualTo("1-99"),
                () -> assertThatThrownBy(() -> CodeAllocations.render(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("range"));
    }

    @Test
    @DisplayName("reports duplicate binary and simple names")
    void reportsDuplicateNames() {
        final CodeAllocation path = allocation(
                "de.splatgames.aether.xini.model.diagnostic.XiniPathCodes", "xini-model", 1_201, 1_206);
        final CodeAllocation sameSimple = allocation(
                "de.splatgames.aether.xini.syntax.diagnostic.XiniPathCodes", "xini-syntax", 1_218, 1_218);

        assertThat(CodeAllocations.violations(List.of(path, path), CodeAllocations.topicBlocks()))
                .containsExactly(
                        "de.splatgames.aether.xini.model.diagnostic.XiniPathCodes is allocated twice",
                        "XiniPathCodes names two code enums: "
                                + "de.splatgames.aether.xini.model.diagnostic.XiniPathCodes and "
                                + "de.splatgames.aether.xini.model.diagnostic.XiniPathCodes",
                        "sub-range 1201-1206 of de.splatgames.aether.xini.model.diagnostic.XiniPathCodes overlaps "
                                + "1201-1206 of de.splatgames.aether.xini.model.diagnostic.XiniPathCodes");
        assertThat(CodeAllocations.violations(List.of(path, sameSimple), CodeAllocations.topicBlocks()))
                .containsExactly("XiniPathCodes names two code enums: "
                        + "de.splatgames.aether.xini.model.diagnostic.XiniPathCodes and "
                        + "de.splatgames.aether.xini.syntax.diagnostic.XiniPathCodes");
    }

    @Test
    @DisplayName("reports modules without published sources")
    void reportsInvalidModules() {
        final CodeAllocation bom = allocation(
                "de.splatgames.aether.xini.model.diagnostic.XiniBomCodes", "xini-bom", 1_201, 1_201);
        final CodeAllocation examples = allocation(
                "de.splatgames.aether.xini.examples.diagnostic.XiniExampleCodes", "xini-examples", 1_202, 1_202);

        final List<CodeAllocations.TopicBlock> blocks = List.of(new CodeAllocations.TopicBlock(
                new CodeRange(1_200, 1_299, "sections and paths"), Set.of("xini-bom", "xini-examples")));

        assertThat(CodeAllocations.violations(List.of(bom, examples), blocks)).containsExactly(
                "topic block 1200-1299: xini-bom is not a published module with sources",
                "topic block 1200-1299: xini-examples is not a published module with sources",
                bom.binaryName() + ": xini-bom is not a published module with sources",
                examples.binaryName() + ": xini-examples is not a published module with sources");
    }

    @Test
    @DisplayName("reports foreign packages and malformed enum names")
    void reportsInvalidPlacementAndNames() {
        final List<CodeAllocation> table = List.of(
                allocation("de.splatgames.aether.xini.model.path.XiniPathCodes", "xini-model", 1_201, 1_201),
                allocation("de.splatgames.aether.xini.model.diagnostic.PathCodes", "xini-model", 1_202, 1_202),
                allocation("de.splatgames.aether.xini.model.diagnostic.XiniPath", "xini-model", 1_203, 1_203),
                allocation("de.splatgames.aether.xini.model.diagnostic.XinipathCodes", "xini-model", 1_204, 1_204));

        assertThat(CodeAllocations.violations(table, CodeAllocations.topicBlocks())).containsExactly(
                table.get(0).binaryName() + ": a code enum of xini-model lives in "
                        + "de.splatgames.aether.xini.model.diagnostic",
                table.get(1).binaryName() + ": the simple name of a code enum is Xini<Topic>Codes",
                table.get(2).binaryName() + ": the simple name of a code enum is Xini<Topic>Codes",
                table.get(3).binaryName() + ": the simple name of a code enum is Xini<Topic>Codes");
    }

    @Test
    @DisplayName("reports sub-ranges outside or foreign to topic blocks")
    void reportsInvalidTopicRanges() {
        final List<CodeAllocation> table = List.of(
                allocation("de.splatgames.aether.xini.syntax.diagnostic.XiniWideCodes", "xini-syntax", 1_090, 1_110),
                allocation("de.splatgames.aether.xini.syntax.diagnostic.XiniGapCodes", "xini-syntax", 250, 250),
                allocation("de.splatgames.aether.xini.syntax.diagnostic.XiniRuntimeCodes", "xini-syntax", 3_000, 3_001),
                allocation("de.splatgames.aether.xini.format.diagnostic.XiniCliCodes", "xini-format", 7_150, 7_150),
                allocation("de.splatgames.aether.xini.cli.diagnostic.XiniReservedCodes", "xini-cli", 7_300, 7_300));

        assertThat(CodeAllocations.violations(table, CodeAllocations.topicBlocks())).containsExactly(
                table.get(0).binaryName() + ": sub-range 1090-1110 lies in no topic block",
                table.get(1).binaryName() + ": sub-range 250 lies in no topic block",
                table.get(2).binaryName()
                        + ": sub-range 3000-3001 lies in the block 3000-3999, which xini-syntax does not raise",
                table.get(3).binaryName()
                        + ": sub-range 7150 lies in the block 7100-7199, which xini-format does not raise",
                table.get(4).binaryName()
                        + ": sub-range 7300 lies in the block 7300-7999, which xini-cli does not raise");
    }

    @Test
    @DisplayName("reports overlapping enum sub-ranges but accepts touching ranges")
    void reportsOverlapsAcrossRows() {
        final CodeAllocation syntax = allocation(
                "de.splatgames.aether.xini.syntax.diagnostic.XiniValueSyntaxCodes", "xini-syntax", 1_000, 1_010);
        final CodeAllocation modelOverlap = allocation(
                "de.splatgames.aether.xini.model.diagnostic.XiniValueCodes", "xini-model", 1_010, 1_013);
        final CodeAllocation modelTouch = allocation(
                "de.splatgames.aether.xini.model.diagnostic.XiniValueCodes", "xini-model", 1_011, 1_013);

        assertThat(CodeAllocations.violations(List.of(syntax, modelOverlap), CodeAllocations.topicBlocks()))
                .containsExactly("sub-range 1010-1013 of " + modelOverlap.binaryName()
                        + " overlaps 1000-1010 of " + syntax.binaryName());
        assertThat(CodeAllocations.violations(List.of(syntax, modelTouch), CodeAllocations.topicBlocks())).isEmpty();
    }

    @Test
    @DisplayName("rejects null consistency tables and elements")
    void rejectsNullViolationArguments() {
        final List<CodeAllocation> nullTable = new ArrayList<>();
        nullTable.add(null);
        final List<CodeAllocations.TopicBlock> nullBlocks = new ArrayList<>();
        nullBlocks.add(null);

        assertAll(
                () -> assertThatThrownBy(() -> CodeAllocations.violations(null, List.of()))
                        .isInstanceOf(NullPointerException.class).hasMessage("table"),
                () -> assertThatThrownBy(() -> CodeAllocations.violations(List.of(), null))
                        .isInstanceOf(NullPointerException.class).hasMessage("blocks"),
                () -> assertThatThrownBy(() -> CodeAllocations.violations(nullTable, List.of()))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> CodeAllocations.violations(List.of(), nullBlocks))
                        .isInstanceOf(NullPointerException.class));
    }

    /**
     * Creates one one-range allocation fixture.
     *
     * @param binaryName enum binary name
     * @param module declaring module
     * @param first inclusive first number
     * @param last inclusive last number
     * @return allocation fixture
     */
    @NotNull
    private static CodeAllocation allocation(@NotNull final String binaryName, @NotNull final String module,
                                             final int first, final int last) {
        return new CodeAllocation(binaryName, module, List.of(range(first, last)));
    }

    /**
     * Creates one numeric fixture range.
     *
     * @param first inclusive first number
     * @param last inclusive last number
     * @return fixture range
     */
    @NotNull
    private static CodeRange range(final int first, final int last) {
        return new CodeRange(first, last, "fixture");
    }
}
