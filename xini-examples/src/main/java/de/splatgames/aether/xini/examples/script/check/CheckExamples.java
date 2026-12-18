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

package de.splatgames.aether.xini.examples.script.check;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.script.ScriptSyntax;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.check.CheckEnvironment;
import de.splatgames.aether.xini.script.check.TypeChecker;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirFunction;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.ScriptScopes;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.ExternDeclarations;
import de.splatgames.aether.xini.script.type.TypeTable;
import de.splatgames.aether.xini.syntax.view.script.declaration.FnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ScriptItemView;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Supplies compiled regions used by the type checker documentation.
 *
 * <p>The class holds no state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CheckExamples {

    /**
     * Prevents instantiation of the example namespace.
     */
    private CheckExamples() {
    }

    /**
     * The inputs of a check of one item function.
     *
     * @param file the file
     * @param scopes the names of the load
     * @param types the type table of the load
     * @param symbols the preprocessor symbols of the file
     * @param function the function
     * @param declaration the syntax of the function
     * @param evaluator the evaluator of the load
     * @param key the key of the file
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Prepared(@NotNull ResourceId file, @NotNull ScriptScopes scopes, @NotNull TypeTable types,
                            @NotNull XiniSymbols symbols, @NotNull XiniSymbol.Item function,
                            @NotNull FnDeclView declaration, @NotNull QueryEvaluator evaluator,
                            @NotNull FileKey key) {
    }

    /**
     * Loads an in-memory file and finds one of its functions.
     *
     * @param script the script block of the file
     * @param name the name of the function
     * @return the inputs of a check
     */
    @NotNull
    private static Prepared prepare(@NotNull final String script, @NotNull final String name) {
        final Map<String, byte[]> sources = Map.of("app.xini", ("#xini 1\n#scripts allow\n" + script
                + "\n").getBytes(StandardCharsets.UTF_8));
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8,
                LoadLimits.MAX_FILE_BYTES_CEILING);
        final ResourceSnapshot snapshot = XiniResolvers.snapshot(XiniResolvers.memory(sources, decoder));
        final LoadKey load = LoadKey.of(((ResourceLookup.Found) snapshot.resolve("app.xini", null)).resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, load, XiniLoadOptions.of(snapshot)
                        .withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW)))
                .build();
        final ResourceId file = load.root();
        final FileKey key = new FileKey(load, file);
        final ScriptScopes scopes = evaluator.get(XiniScriptQueries.SCOPES, load);
        final TypeTable types = evaluator.get(XiniScriptQueries.TYPE_TABLE, load);
        final XiniSymbols symbols = evaluator.get(XiniModelQueries.ACTIVE_ITEMS, key).symbols();
        final ScriptItems.Declaration item = Objects.requireNonNull(
                evaluator.get(XiniScriptQueries.SCRIPT_ITEMS, key).find(name, XiniNamespace.VALUE), name);
        final ScriptSyntax syntax = evaluator.get(XiniScriptQueries.SCRIPT_SYNTAX, key);
        final FnDeclView declaration = (FnDeclView) Objects.requireNonNull(ScriptItemView.TYPE.cast(
                Objects.requireNonNull(syntax.tree(), "tree").root().coveringNode(item.span().range())), "view");
        return new Prepared(file, scopes, types, symbols, item.symbol(), declaration, evaluator, key);
    }

    /**
     * Checks an item function of an in-memory file and returns the type of its body.
     *
     * @return the name of the body's type
     */
    @NotNull
    public static String checkItemFunction() {
        final Prepared prepared = prepare(
                "script { fn area(width: int, height: int) -> int { width * height + 1 } }", "area");
        final ResourceId file = prepared.file();
        final ScriptScopes scopes = prepared.scopes();
        final TypeTable types = prepared.types();
        final XiniSymbols symbols = prepared.symbols();
        final XiniSymbol.Item function = prepared.function();
        final FnDeclView declaration = prepared.declaration();
        final Diagnostics diagnostics = Diagnostics.create();

        // @formatter:off
        // @start region="checkItemFunction"
        final CheckEnvironment environment = CheckEnvironment.of(file, scopes, types, symbols,
                annotation -> CheckType.ERROR, diagnostics, Budget.builder().build());
        final HirFunction checked = TypeChecker.create(environment).checkFunction(function, declaration);
        return checked.body().type().name();
        // @end
        // @formatter:on
    }

    /**
     * Checks a function that asks the clock, which the file declares.
     *
     * @return the name of the body's type
     */
    @NotNull
    public static String checkWithExterns() {
        final Prepared prepared = prepare(
                "script { extern clock; fn started() -> offsetdatetime { clock::now() } }", "started");
        final QueryEvaluator evaluator = prepared.evaluator();
        final FileKey key = prepared.key();
        final ResourceId file = prepared.file();
        final ScriptScopes scopes = prepared.scopes();
        final TypeTable types = prepared.types();
        final XiniSymbols symbols = prepared.symbols();
        final XiniSymbol.Item function = prepared.function();
        final FnDeclView declaration = prepared.declaration();
        final Diagnostics diagnostics = Diagnostics.create();

        // @formatter:off
        // @start region="checkWithExterns"
        final ExternDeclarations externs = evaluator.get(XiniScriptQueries.EXTERN_DECLARATIONS, key);
        final CheckEnvironment environment = CheckEnvironment.of(file, scopes, types, symbols,
                annotation -> CheckType.ERROR, diagnostics, Budget.builder().build()).withExterns(externs);
        final HirFunction checked = TypeChecker.create(environment).checkFunction(function, declaration);
        return checked.body().type().name();
        // @end
        // @formatter:on
    }

    /**
     * Checks a function that returns a closure and lists what the closure reads from the function.
     *
     * @return the names of the captured locals
     */
    @NotNull
    public static List<String> listCaptures() {
        final Prepared prepared = prepare(
                "script { fn scale(factor: int) -> fn(int) -> int = |x| x * factor; }", "scale");
        final XiniSymbol.Item function = prepared.function();
        final FnDeclView declaration = prepared.declaration();
        final CheckEnvironment environment = CheckEnvironment.of(prepared.file(), prepared.scopes(),
                prepared.types(), prepared.symbols(), annotation -> CheckType.ERROR, Diagnostics.create(),
                Budget.builder().build());

        // @formatter:off
        // @start region="listCaptures"
        final HirFunction checked = TypeChecker.create(environment).checkFunction(function, declaration);
        final HirExpr.Closure closure = (HirExpr.Closure) checked.body();
        return closure.captures().stream().map(LocalId::name).toList();
        // @end
        // @formatter:on
    }
}
