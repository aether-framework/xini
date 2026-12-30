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

package de.splatgames.aether.xini.diagnostic;

import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.xini.model.diagnostic.XiniDocCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniHeaderCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniIncludeCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniModifierCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniModuleCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniOverrideCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniPathCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniPreprocessCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniTypeCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniValueCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.script.diagnostic.XiniScriptCodes;
import de.splatgames.aether.xini.store.diagnostic.XiniExportCodes;
import de.splatgames.aether.xini.store.diagnostic.XiniSaveCodes;
import de.splatgames.aether.xini.store.diagnostic.XiniWriteCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniDirectiveCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniDocSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniModifierSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniPathSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniPreprocessSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniTypeSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniValueSyntaxCodes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;

/**
 * Lists every diagnostic code the facade knows, across the syntax, model, script, runtime, store and facade layers.
 *
 * <p>The catalog is the one place that names the code enums a load, a save, an access or a script run can report
 * through the facade. {@link de.splatgames.aether.xini.Xini#explain(String)} answers exactly the codes listed here,
 * and a tool that presents facade diagnostics, such as a command line, builds its registry from {@link #registry()}
 * so that every code a {@link de.splatgames.aether.xini.XiniDiagnostic} carries is found. Codes of the formatter, the
 * isolation layer, the language server and the command line are not part of the facade and are not listed.
 *
 * <p>The list is ordered by layer and, inside each enum, by declaration; identifiers are unique.
 *
 * <h2>Example</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=catalogFindsRuntimeCode :
 * return XiniCodeCatalog.registry().find("XINI3002") != null
 *         && XiniCodeCatalog.registry().find("XINI7100") == null;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * The list and the registry are immutable, built once on first use and safe to share between threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniCodeCatalog {

    /**
     * Prevents construction of the static catalog.
     *
     * @throws AssertionError always
     */
    private XiniCodeCatalog() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns every diagnostic code the facade knows.
     *
     * @return the immutable list of codes, ordered by layer and declaration
     */
    @NotNull
    @Unmodifiable
    public static List<DiagnosticCode> codes() {
        return Holder.CODES;
    }

    /**
     * Returns a registry holding exactly the codes of {@link #codes()}.
     *
     * @return the shared immutable registry
     */
    @NotNull
    public static CodeRegistry registry() {
        return Holder.REGISTRY;
    }

    /**
     * Builds the list and the registry on first use.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Holder {

        /**
         * Every code of the facade in layer order.
         */
        @NotNull
        private static final List<DiagnosticCode> CODES = create();

        /**
         * Registry of {@link #CODES}; building it rejects a duplicate identifier.
         */
        @NotNull
        private static final CodeRegistry REGISTRY = CodeRegistry.builder().addAll(CODES).build();

        /**
         * Prevents construction of the lazy holder.
         *
         * @throws AssertionError always
         */
        private Holder() {
            throw new AssertionError("no instances");
        }

        /**
         * Collects the constants of every code enum the facade reports through.
         *
         * @return immutable list of codes
         */
        @NotNull
        private static List<DiagnosticCode> create() {
            final List<DiagnosticCode> codes = new ArrayList<>();
            codes.addAll(List.of(XiniSyntaxCodes.values()));
            codes.addAll(List.of(XiniDirectiveCodes.values()));
            codes.addAll(List.of(XiniDocSyntaxCodes.values()));
            codes.addAll(List.of(XiniModifierSyntaxCodes.values()));
            codes.addAll(List.of(XiniPathSyntaxCodes.values()));
            codes.addAll(List.of(XiniPreprocessSyntaxCodes.values()));
            codes.addAll(List.of(XiniScriptSyntaxCodes.values()));
            codes.addAll(List.of(XiniTypeSyntaxCodes.values()));
            codes.addAll(List.of(XiniValueSyntaxCodes.values()));
            codes.addAll(List.of(XiniDocCodes.values()));
            codes.addAll(List.of(XiniHeaderCodes.values()));
            codes.addAll(List.of(XiniIncludeCodes.values()));
            codes.addAll(List.of(XiniModifierCodes.values()));
            codes.addAll(List.of(XiniModuleCodes.values()));
            codes.addAll(List.of(XiniOverrideCodes.values()));
            codes.addAll(List.of(XiniPathCodes.values()));
            codes.addAll(List.of(XiniPreprocessCodes.values()));
            codes.addAll(List.of(XiniTypeCodes.values()));
            codes.addAll(List.of(XiniValueCodes.values()));
            codes.addAll(List.of(XiniScriptCodes.values()));
            codes.addAll(List.of(XiniRuntimeCodes.values()));
            codes.addAll(List.of(XiniWriteCodes.values()));
            codes.addAll(List.of(XiniSaveCodes.values()));
            codes.addAll(List.of(XiniExportCodes.values()));
            codes.addAll(List.of(XiniAccessCodes.values()));
            codes.addAll(List.of(XiniBindCodes.values()));
            codes.addAll(List.of(XiniSchemaCodes.values()));
            codes.addAll(List.of(XiniReloadCodes.values()));
            codes.addAll(List.of(XiniCommitCodes.values()));
            return List.copyOf(codes);
        }
    }
}
