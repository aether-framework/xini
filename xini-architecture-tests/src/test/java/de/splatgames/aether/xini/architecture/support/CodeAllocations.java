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
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Defines code-enum allocations and the topic blocks of the XINI diagnostic-code space.
 *
 * <p>The topic table is complete for the code space. The allocation table contains one row for each enum whose numbers
 * have been assigned; rows whose source file or module is absent remain inert. Both tables are immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeAllocation
 */
public final class CodeAllocations {

    /**
     * Common prefix of XINI diagnostic enum binary names.
     */
    private static final String BINARY_PREFIX = "de.splatgames.aether.xini.";

    /**
     * Common prefix of layer-module artifact ids.
     */
    private static final String MODULE_PREFIX = "xini-";

    /**
     * Required shape of a code-enum simple name.
     */
    private static final Pattern CODE_ENUM_NAME = Pattern.compile("Xini[A-Z][A-Za-z0-9]*Codes");

    /**
     * Complete enum allocation table in ascending numeric order.
     */
    private static final List<CodeAllocation> ALLOCATIONS = createAllocations();

    /**
     * Complete topic table in ascending numeric order.
     */
    private static final List<TopicBlock> TOPIC_BLOCKS = createTopicBlocks();

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private CodeAllocations() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the complete code-enum allocation table.
     *
     * @return immutable allocations in ascending first-number order
     */
    @NotNull
    public static @Unmodifiable List<CodeAllocation> all() {
        return ALLOCATIONS;
    }

    /**
     * Finds an allocation by exact enum binary name.
     *
     * @param binaryName fully qualified binary name to locate
     * @return matching allocation, or {@code null} when absent
     * @throws NullPointerException if {@code binaryName} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static CodeAllocation find(@NotNull final String binaryName) {
        Objects.requireNonNull(binaryName, "binaryName");
        for (final CodeAllocation allocation : ALLOCATIONS) {
            if (allocation.binaryName().equals(binaryName)) {
                return allocation;
            }
        }
        return null;
    }

    /**
     * Returns every numeric topic block, including reserved tooling numbers.
     *
     * @return immutable topic blocks in ascending numeric order
     */
    @NotNull
    public static @Unmodifiable List<TopicBlock> topicBlocks() {
        return TOPIC_BLOCKS;
    }

    /**
     * Finds the topic block containing a numeric suffix.
     *
     * @param number numeric suffix to locate
     * @return enclosing topic block, or {@code null} when the number is unallocated
     */
    @Nullable
    @Contract(pure = true)
    public static TopicBlock blockOf(final int number) {
        for (final TopicBlock block : TOPIC_BLOCKS) {
            if (block.range().contains(number)) {
                return block;
            }
        }
        return null;
    }

    /**
     * Checks allocation-table identity, placement, topic ownership and disjointness.
     *
     * @param table enum allocation rows in checking order
     * @param blocks topic blocks used to classify ranges
     * @return immutable findings in row order followed by cross-row overlap findings
     * @throws NullPointerException if either list or any element is {@code null}
     */
    @NotNull
    public static @Unmodifiable List<String> violations(@NotNull final List<CodeAllocation> table,
                                                        @NotNull final List<TopicBlock> blocks) {
        final List<CodeAllocation> copiedTable = List.copyOf(Objects.requireNonNull(table, "table"));
        final List<TopicBlock> copiedBlocks = List.copyOf(Objects.requireNonNull(blocks, "blocks"));
        final List<String> findings = new ArrayList<>();
        for (final TopicBlock block : copiedBlocks) {
            for (final String moduleName : block.modules().stream().sorted().toList()) {
                final ModuleMap.ModuleSpec module = ModuleMap.find(moduleName);
                if (module == null || !module.published() || module.rootPackage() == null) {
                    findings.add("topic block " + render(block.range()) + ": " + moduleName
                            + " is not a published module with sources");
                }
            }
        }
        final Set<String> binaryNames = new HashSet<>();
        final Map<String, String> names = new HashMap<>();
        for (final CodeAllocation allocation : copiedTable) {
            final String binaryName = allocation.binaryName();
            if (!binaryNames.add(binaryName)) {
                findings.add(binaryName + " is allocated twice");
            }
            final String previousName = names.putIfAbsent(allocation.simpleName(), binaryName);
            if (previousName != null) {
                findings.add(allocation.simpleName() + " names two code enums: " + previousName + " and " + binaryName);
            }
            final ModuleMap.ModuleSpec module = ModuleMap.find(allocation.module());
            final boolean validModule = module != null && module.published() && module.rootPackage() != null;
            if (!validModule) {
                findings.add(binaryName + ": " + allocation.module() + " is not a published module with sources");
            } else if (!allocation.packageName().equals(module.rootPackage() + ".diagnostic")) {
                findings.add(binaryName + ": a code enum of " + allocation.module() + " lives in "
                        + module.rootPackage() + ".diagnostic");
            }
            if (allocation.simpleName().indexOf('$') >= 0
                    || !CODE_ENUM_NAME.matcher(allocation.simpleName()).matches()) {
                findings.add(binaryName + ": the simple name of a code enum is Xini<Topic>Codes");
            }
            for (final CodeRange range : allocation.ranges()) {
                final TopicBlock block = enclosingBlock(range, copiedBlocks);
                if (block == null) {
                    findings.add(binaryName + ": sub-range " + render(range) + " lies in no topic block");
                } else if (!block.modules().contains(allocation.module())) {
                    findings.add(binaryName + ": sub-range " + render(range) + " lies in the block "
                            + render(block.range()) + ", which " + allocation.module() + " does not raise");
                }
            }
        }
        for (int laterIndex = 0; laterIndex < copiedTable.size(); laterIndex++) {
            final CodeAllocation later = copiedTable.get(laterIndex);
            for (int earlierIndex = 0; earlierIndex < laterIndex; earlierIndex++) {
                final CodeAllocation earlier = copiedTable.get(earlierIndex);
                for (final CodeRange laterRange : later.ranges()) {
                    for (final CodeRange earlierRange : earlier.ranges()) {
                        if (overlaps(laterRange, earlierRange)) {
                            findings.add("sub-range " + render(laterRange) + " of " + later.binaryName()
                                    + " overlaps " + render(earlierRange) + " of " + earlier.binaryName());
                        }
                    }
                }
            }
        }
        return List.copyOf(findings);
    }

    /**
     * Renders an inclusive range without zero padding.
     *
     * @param range range to render
     * @return one number for a singleton or two numbers joined by a hyphen
     * @throws NullPointerException if {@code range} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String render(@NotNull final CodeRange range) {
        Objects.requireNonNull(range, "range");
        return range.first() == range.last()
                ? Integer.toString(range.first())
                : range.first() + "-" + range.last();
    }

    /**
     * Constructs the immutable allocation table from compact suffix declarations.
     *
     * @return complete allocation table
     */
    @NotNull
    private static List<CodeAllocation> createAllocations() {
        return List.of(
                allocation("syntax.diagnostic.XiniSyntaxCodes", "syntax",
                        range(1, 99, "levels, lexical structure, entry syntax")),
                allocation("syntax.diagnostic.XiniValueSyntaxCodes", "syntax",
                        range(1_000, 1_001, "values and literals"), range(1_003, 1_007, "values and literals"),
                        range(1_010, 1_010, "values and literals")),
                allocation("model.diagnostic.XiniValueCodes", "model",
                        range(1_011, 1_013, "values and literals"), range(1_020, 1_024, "values and literals"),
                        range(1_026, 1_026, "values and literals"), range(1_028, 1_028, "values and literals"),
                        range(1_030, 1_034, "values and literals")),
                allocation("model.diagnostic.XiniTypeCodes", "model",
                        range(1_100, 1_100, "types and conversion, quantity types"),
                        range(1_102, 1_102, "types and conversion, quantity types"),
                        range(1_104, 1_108, "types and conversion, quantity types"),
                        range(1_112, 1_117, "types and conversion, quantity types"),
                        range(1_121, 1_130, "types and conversion, quantity types"),
                        range(1_132, 1_133, "types and conversion, quantity types"),
                        range(2_812, 2_813, "script language: lexing, names, types, checks")),
                allocation("model.diagnostic.XiniPathCodes", "model",
                        range(1_201, 1_206, "sections and paths"), range(1_214, 1_214, "sections and paths")),
                allocation("syntax.diagnostic.XiniPathSyntaxCodes", "syntax",
                        range(1_200, 1_200, "sections and paths"), range(1_207, 1_207, "sections and paths"),
                        range(1_210, 1_213, "sections and paths"), range(1_215, 1_222, "sections and paths")),
                allocation("syntax.diagnostic.XiniTypeSyntaxCodes", "syntax",
                        range(1_101, 1_101, "types and conversion, quantity types"),
                        range(1_120, 1_120, "types and conversion, quantity types"),
                        range(1_131, 1_131, "types and conversion, quantity types")),
                allocation("syntax.diagnostic.XiniDirectiveCodes", "syntax",
                        range(210, 212, "header and directive recognition"),
                        range(220, 221, "header and directive recognition"),
                        range(223, 229, "header and directive recognition"),
                        range(230, 230, "header and directive recognition"),
                        range(240, 240, "header and directive recognition"),
                        range(242, 242, "header and directive recognition")),
                allocation("model.diagnostic.XiniHeaderCodes", "model",
                        range(241, 241, "header and directive recognition")),
                allocation("syntax.diagnostic.XiniModifierSyntaxCodes", "syntax",
                        range(1_300, 1_301, "modifiers"), range(1_305, 1_305, "modifiers")),
                allocation("model.diagnostic.XiniModifierCodes", "model",
                        range(1_302, 1_304, "modifiers"), range(1_306, 1_306, "modifiers"),
                        range(1_310, 1_312, "modifiers"), range(1_315, 1_316, "modifiers"),
                        range(1_319, 1_319, "modifiers")),
                allocation("model.diagnostic.XiniIncludeCodes", "model",
                        range(1_401, 1_413, "includes"), range(1_415, 1_422, "includes")),
                allocation("model.diagnostic.XiniModuleCodes", "model",
                        range(1_500, 1_503, "named files")),
                allocation("model.diagnostic.XiniOverrideCodes", "model",
                        range(1_600, 1_606, "overriding"), range(1_611, 1_611, "overriding"),
                        range(1_613, 1_613, "overriding")),
                allocation("model.diagnostic.XiniPreprocessCodes", "model",
                        range(1_700, 1_706, "preprocessor"), range(1_716, 1_716, "preprocessor"),
                        range(1_721, 1_724, "preprocessor"), range(1_726, 1_726, "preprocessor"),
                        range(1_727, 1_727, "preprocessor"), range(1_730, 1_731, "preprocessor")),
                allocation("syntax.diagnostic.XiniDocSyntaxCodes", "syntax",
                        range(100, 103, "documentation comments")),
                allocation("model.diagnostic.XiniDocCodes", "model",
                        range(120, 128, "documentation comments")),
                allocation("syntax.diagnostic.XiniPreprocessSyntaxCodes", "syntax",
                        range(1_710, 1_715, "preprocessor"), range(1_717, 1_717, "preprocessor"),
                        range(1_720, 1_720, "preprocessor"),
                        range(1_725, 1_725, "preprocessor")),
                allocation("syntax.diagnostic.XiniScriptSyntaxCodes", "syntax",
                        range(2_001, 2_010, "script language: lexing, names, types, checks"),
                        range(2_012, 2_013, "script language: lexing, names, types, checks"),
                        range(2_015, 2_017, "script language: lexing, names, types, checks"),
                        range(2_100, 2_100, "script language: lexing, names, types, checks"),
                        range(2_103, 2_108, "script language: lexing, names, types, checks"),
                        range(2_111, 2_118, "script language: lexing, names, types, checks")),
                allocation("script.diagnostic.XiniScriptCodes", "script",
                        range(2_201, 2_204, "script language: lexing, names, types, checks"),
                        range(2_206, 2_206, "script language: lexing, names, types, checks"),
                        range(2_208, 2_210, "script language: lexing, names, types, checks"),
                        range(2_211, 2_212, "script language: lexing, names, types, checks"),
                        range(2_300, 2_321, "script language: lexing, names, types, checks"),
                        range(2_322, 2_325, "script language: lexing, names, types, checks"),
                        range(2_401, 2_408, "script language: lexing, names, types, checks"),
                        range(2_501, 2_507, "script language: lexing, names, types, checks"),
                        range(2_510, 2_510, "script language: lexing, names, types, checks"),
                        range(2_511, 2_513, "script language: lexing, names, types, checks"),
                        range(2_601, 2_607, "script language: lexing, names, types, checks"),
                        range(2_609, 2_619, "script language: lexing, names, types, checks"),
                        range(2_801, 2_802, "script language: lexing, names, types, checks"),
                        range(2_806, 2_806, "script language: lexing, names, types, checks"),
                        range(2_808, 2_808, "script language: lexing, names, types, checks"),
                        range(2_811, 2_811, "script language: lexing, names, types, checks"),
                        range(2_814, 2_814, "script language: lexing, names, types, checks")),
                allocation("runtime.diagnostic.XiniRuntimeCodes", "runtime",
                        range(3_001, 3_027,
                                "script execution: traps, limits, capabilities, host functions")),
                allocation("store.diagnostic.XiniWriteCodes", "store",
                        range(4_000, 4_009, "save, reload, export"),
                        range(4_012, 4_012, "save, reload, export")),
                allocation("store.diagnostic.XiniSaveCodes", "store",
                        range(4_031, 4_035, "save, reload, export"), range(4_037, 4_044, "save, reload, export")),
                allocation("store.diagnostic.XiniExportCodes", "store",
                        range(4_100, 4_106, "save, reload, export")),
                allocation("diagnostic.XiniCommitCodes", "",
                        range(4_010, 4_011, "save, reload, export")),
                allocation("diagnostic.XiniReloadCodes", "",
                        range(4_060, 4_063, "save, reload, export")),
                allocation("diagnostic.XiniAccessCodes", "",
                        range(5_000, 5_011, "API access and binding"),
                        range(5_013, 5_013, "API access and binding")),
                allocation("diagnostic.XiniBindCodes", "",
                        range(5_050, 5_057, "API access and binding")),
                allocation("diagnostic.XiniSchemaCodes", "",
                        range(5_060, 5_063, "API access and binding")),
                allocation("isolation.diagnostic.XiniIsolationCodes", "isolation",
                        range(6_000, 6_008, "isolation")),
                allocation("format.diagnostic.XiniFormatCodes", "format",
                        range(7_000, 7_008, "formatter")),
                allocation("cli.diagnostic.XiniCliCodes", "cli",
                        range(7_100, 7_112, "command line"), range(7_150, 7_153, "command line")),
                allocation("lsp.diagnostic.XiniLspCodes", "lsp",
                        range(7_200, 7_206, "language server")));
    }

    /**
     * Constructs the complete topic table from the published module ownership rules.
     *
     * @return immutable topic table
     */
    @NotNull
    private static List<TopicBlock> createTopicBlocks() {
        return List.of(
                block(1, 99, "levels, lexical structure, entry syntax", "xini-syntax"),
                block(100, 199, "documentation comments", "xini-syntax", "xini-model"),
                block(200, 249, "header and directive recognition", "xini-syntax", "xini-model"),
                block(1_000, 1_099, "values and literals", "xini-syntax", "xini-model"),
                block(1_100, 1_199, "types and conversion, quantity types", "xini-syntax", "xini-model"),
                block(1_200, 1_299, "sections and paths", "xini-syntax", "xini-model"),
                block(1_300, 1_399, "modifiers", "xini-syntax", "xini-model"),
                block(1_400, 1_449, "includes", "xini-model"),
                block(1_500, 1_519, "named files", "xini-model"),
                block(1_600, 1_619, "overriding", "xini-model"),
                block(1_700, 1_739, "preprocessor", "xini-syntax", "xini-model", "xini-script"),
                block(2_000, 2_999, "script language: lexing, names, types, checks", "xini-syntax", "xini-model",
                        "xini-script"),
                block(3_000, 3_999, "script execution: traps, limits, capabilities, host functions", "xini-runtime"),
                block(4_000, 4_999, "save, reload, export", "xini-store", "xini"),
                block(5_000, 5_999, "API access and binding", "xini"),
                block(6_000, 6_999, "isolation", "xini-isolation"),
                block(7_000, 7_099, "formatter", "xini-format"),
                block(7_100, 7_199, "command line", "xini-cli"),
                block(7_200, 7_299, "language server", "xini-lsp"),
                block(7_300, 7_999, "reserved for tooling"),
                block(8_000, 8_999, "unfinished features", "xini-syntax", "xini-model", "xini-script", "xini-runtime",
                        "xini", "xini-cli", "xini-lsp"));
    }

    /**
     * Expands binary-name and module suffixes into one table entry.
     *
     * @param binarySuffix binary name below the XINI package
     * @param moduleSuffix module artifact id below the common prefix, or empty for the facade
     * @param ranges one or more allocated ranges
     * @return immutable allocation entry
     */
    @NotNull
    private static CodeAllocation allocation(@NotNull final String binarySuffix,
                                             @NotNull final String moduleSuffix,
                                             @NotNull final CodeRange... ranges) {
        final String module = moduleSuffix.isEmpty() ? ModuleMap.FACADE : MODULE_PREFIX + moduleSuffix;
        return new CodeAllocation(BINARY_PREFIX + binarySuffix, module, List.of(ranges));
    }

    /**
     * Creates one topic block.
     *
     * @param first inclusive first suffix
     * @param last inclusive last suffix
     * @param category human-readable topic
     * @param modules modules allowed to raise codes in the block
     * @return immutable topic block
     */
    @NotNull
    private static TopicBlock block(final int first, final int last, @NotNull final String category,
                                    @NotNull final String... modules) {
        return new TopicBlock(range(first, last, category), Set.of(modules));
    }

    /**
     * Creates one inclusive numeric range.
     *
     * @param first inclusive first suffix
     * @param last inclusive last suffix
     * @param category human-readable category
     * @return validated range value
     */
    @NotNull
    private static CodeRange range(final int first, final int last, @NotNull final String category) {
        return new CodeRange(first, last, category);
    }

    /**
     * Finds the one topic block that encloses a complete sub-range.
     *
     * @param range sub-range to classify
     * @param blocks topic blocks in checking order
     * @return enclosing block, or {@code null}
     */
    @Nullable
    private static TopicBlock enclosingBlock(@NotNull final CodeRange range,
                                             @NotNull final List<TopicBlock> blocks) {
        for (final TopicBlock block : blocks) {
            if (block.range().first() <= range.first() && block.range().last() >= range.last()) {
                return block;
            }
        }
        return null;
    }

    /**
     * Reports whether two inclusive ranges share a number.
     *
     * @param left first range
     * @param right second range
     * @return {@code true} when the ranges overlap
     */
    private static boolean overlaps(@NotNull final CodeRange left, @NotNull final CodeRange right) {
        return left.first() <= right.last() && right.first() <= left.last();
    }

    /**
     * Describes one numeric topic block and the modules that may raise its codes.
     *
     * @param range inclusive numeric block
     * @param modules modules permitted to declare codes in the block
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record TopicBlock(@NotNull CodeRange range, @NotNull @Unmodifiable Set<String> modules) {

        /**
         * Rejects null components and copies the module set.
         *
         * @throws NullPointerException if a component or module element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public TopicBlock {
            Objects.requireNonNull(range, "range");
            modules = Set.copyOf(Objects.requireNonNull(modules, "modules"));
        }
    }
}
