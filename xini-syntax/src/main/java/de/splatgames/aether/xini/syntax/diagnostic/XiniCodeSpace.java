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

package de.splatgames.aether.xini.syntax.diagnostic;

import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.ExplanationRequirement;
import org.jetbrains.annotations.NotNull;

/**
 * Owns the single diagnostic code space of XINI.
 *
 * <p>Every diagnostic-code enum in every XINI module returns {@link #SPACE}. A second code space with the key
 * {@code XINI} is a different object and a code registry rejects it beside this one. Numbers outside the eighteen topic
 * ranges are unallocated. Error and warning explanations are class-path resources read from the jar containing the enum
 * that declares a code.
 *
 * <h2>Usage</h2>
 * Explanations are available through the shared space for every declared syntax code.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=explainCode :
 * return XiniCodeSpace.SPACE.explanation(XiniSyntaxCodes.KEY_WITHOUT_VALUE);
 * }
 * <!-- @formatter:on -->
 *
 * <p>The code space is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniSyntaxCodes
 */
public final class XiniCodeSpace {

    /**
     * Shared numeric space for all XINI diagnostic codes.
     */
    @NotNull
    public static final CodeSpace SPACE = CodeSpace.numeric("XINI")
            .displayName("XINI")
            .explanationRequirement(ExplanationRequirement.ERRORS_AND_WARNINGS)
            .range(1, 99, "levels, lexical structure, entry syntax")
            .range(100, 199, "documentation comments")
            .range(200, 249, "header and directive recognition")
            .range(1_000, 1_099, "values and literals")
            .range(1_100, 1_199, "types and conversion, quantity types")
            .range(1_200, 1_299, "sections and paths")
            .range(1_300, 1_399, "modifiers")
            .range(1_400, 1_449, "includes")
            .range(1_500, 1_519, "named files")
            .range(1_600, 1_619, "overriding")
            .range(1_700, 1_739, "preprocessor")
            .range(2_000, 2_999, "script language: lexing, names, types, checks")
            .range(3_000, 3_999, "script execution: traps, limits, capabilities, host functions")
            .range(4_000, 4_999, "save, reload, export")
            .range(5_000, 5_999, "API access and binding")
            .range(6_000, 6_999, "isolation")
            .range(7_000, 7_999, "formatter, command line, language server")
            .range(8_000, 8_999, "unfinished features")
            .build();

    /**
     * Prevents construction of another code-space namespace object.
     */
    private XiniCodeSpace() {
    }
}
