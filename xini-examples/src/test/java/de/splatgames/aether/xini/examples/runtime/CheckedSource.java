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

package de.splatgames.aether.xini.examples.runtime;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.compile.CompileSource;
import de.splatgames.aether.xini.runtime.value.VariantTypes;
import de.splatgames.aether.xini.script.ItemRef;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.check.CheckEnvironment;
import de.splatgames.aether.xini.script.check.TypeChecker;
import de.splatgames.aether.xini.script.hir.HirFunction;
import de.splatgames.aether.xini.script.hir.HirMethod;
import de.splatgames.aether.xini.script.hir.MethodRef;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.syntax.view.script.declaration.FnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ImplDeclView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Script whose functions and methods come from the type checker.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CheckedSource implements CompileSource {

    /**
     * Evaluator of the load.
     */
    @NotNull
    private final QueryEvaluator evaluator;

    /**
     * Key of the load.
     */
    @NotNull
    private final LoadKey load;

    /**
     * Loads a script block from memory.
     *
     * @param items items of the block
     */
    CheckedSource(@NotNull final String items) {
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8,
                LoadLimits.MAX_FILE_BYTES_CEILING);
        final ResourceSnapshot snapshot = XiniResolvers.snapshot(XiniResolvers.memory(Map.of("app.xini",
                text(items).getBytes(StandardCharsets.UTF_8)),
                decoder));
        this.load = LoadKey.of(((ResourceLookup.Found) snapshot.resolve("app.xini", null)).resource());
        this.evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, this.load, XiniLoadOptions.of(snapshot)
                        .withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW)))
                .build();
    }

    /**
     * Returns the text of the file around a script block.
     *
     * @param items items of the block
     * @return the whole file
     */
    @NotNull
    static String text(@NotNull final String items) {
        return "#xini 1\n#scripts allow\nscript {\n" + items + "\n}\n";
    }

    /**
     * Returns the key of the only file.
     *
     * @return file key
     */
    @NotNull
    FileKey file() {
        return new FileKey(this.load, this.load.root());
    }

    /**
     * Finds a declared type.
     *
     * @param name name of the type
     * @return its symbol
     */
    @NotNull
    XiniSymbol.Item type(@NotNull final String name) {
        return Objects.requireNonNull(this.evaluator.get(XiniScriptQueries.SCRIPT_ITEMS, this.file())
                .find(name, XiniNamespace.TYPE), name).symbol();
    }

    /**
     * Returns a checked function.
     *
     * @param name name of the function
     * @return its checked form
     */
    @NotNull
    HirFunction function(@NotNull final String name) {
        return Objects.requireNonNull(this.evaluator.get(XiniScriptQueries.FUNCTION_BODY,
                new ItemRef(this.file(), name)), name);
    }

    /**
     * Returns a checked function.
     *
     * @param function requested function
     * @return its checked form
     */
    @NotNull
    @Override
    public HirFunction function(@NotNull final XiniSymbol.Item function) {
        return this.function(function.name().text());
    }

    /**
     * Checks a method with the checker itself and requires that it finds no mistake.
     *
     * @param method requested method
     * @return its checked form
     */
    @NotNull
    @Override
    public HirMethod method(@NotNull final MethodRef method) {
        final Diagnostics diagnostics = Diagnostics.create();
        final CheckEnvironment environment = CheckEnvironment.of(this.load.root(),
                this.evaluator.get(XiniScriptQueries.SCOPES, this.load),
                this.evaluator.get(XiniScriptQueries.TYPE_TABLE, this.load),
                this.evaluator.get(XiniModelQueries.ACTIVE_ITEMS, this.file()).symbols(),
                annotation -> {
                    throw new AssertionError("no body has an annotation: " + annotation);
                }, diagnostics, Budget.builder().build());
        final HirMethod checked = TypeChecker.create(environment).checkMethod(method.owner(),
                this.declaration(method.name()));
        assertFalse(diagnostics.hasErrors(), () -> method + ": " + diagnostics.snapshot());
        return checked;
    }

    /**
     * Finds the syntax of a method.
     *
     * @param name name of the method, which only one type declares
     * @return its declaration
     */
    @NotNull
    private FnDeclView declaration(@NotNull final String name) {
        for (final SyntaxNode node : Objects.requireNonNull(this.evaluator.get(XiniScriptQueries.SCRIPT_SYNTAX,
                this.file()).tree(), "tree").root().descendants()) {
            final ImplDeclView implementation = ImplDeclView.TYPE.cast(node);
            if (implementation == null) {
                continue;
            }
            for (final FnDeclView declared : implementation.methods()) {
                if (name.equals(Objects.requireNonNull(declared.nameToken(), "name").text())) {
                    return declared;
                }
            }
        }
        throw new AssertionError("no method " + name);
    }

    /**
     * Rejects the request, because no body reads a constant.
     *
     * @param constant requested constant
     * @return never
     */
    @Nullable
    @Override
    public XiniValue constant(@NotNull final XiniSymbol.Item constant) {
        throw new AssertionError("no constant is named");
    }

    /**
     * Rejects the request, because the script has no enum.
     *
     * @param declaration enum
     * @param variant number of the variant
     * @return never
     */
    @NotNull
    @Override
    public String variantName(@NotNull final XiniSymbol.Item declaration, final int variant) {
        throw new AssertionError("no variant is named");
    }

    /**
     * Returns no layouts, because no struct leaves the script.
     *
     * @return empty layouts
     */
    @NotNull
    @Override
    public VariantTypes variants() {
        return VariantTypes.NONE;
    }
}
