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

package de.splatgames.aether.xini.script.internal.item;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.secret.MessageMasking;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.check.CheckEnvironment;
import de.splatgames.aether.xini.script.check.internal.CheckAccess;
import de.splatgames.aether.xini.script.internal.type.AnnotationLowering;
import de.splatgames.aether.xini.script.name.ScriptScopes;
import de.splatgames.aether.xini.script.name.UseSite;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Builds the environment a type checker needs for one file of a load.
 *
 * <p>The query-driven form demands the load's name scopes and type table and the file's header, active items and
 * quantity types, so a query provider that checks bodies depends on exactly those results. The plain form takes the
 * same values directly, for tests and tools that already hold them.
 *
 * <h2>Thread safety</h2>
 * The class has no state; the environments it returns are confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class CheckEnvironments {

    /**
     * Prevents construction of the static factory.
     */
    private CheckEnvironments() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds the environment of one file through a query context.
     *
     * @param context the active query context
     * @param load the load
     * @param file the file; it must be an analysed file of the load
     * @param diagnostics the sink for the checker's diagnostics
     * @param budget the budget charged by the checker
     * @return the environment, with an annotation seam over the load's type table
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code file} is not an analysed file of the load
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static CheckEnvironment forFile(@NotNull final QueryContext context, @NotNull final LoadKey load,
                                           @NotNull final ResourceId file, @NotNull final Diagnostics diagnostics,
                                           @NotNull final Budget budget) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(load, "load");
        Objects.requireNonNull(file, "file");
        final ScriptScopes scopes = context.get(XiniScriptQueries.SCOPES, load);
        if (scopes.fileScope(file) == null) {
            throw new IllegalArgumentException("the file is not an analysed file of the load: " + file);
        }
        final TypeTable types = context.get(XiniScriptQueries.TYPE_TABLE, load);
        final FileKey key = new FileKey(load, file);
        final XiniSymbols symbols = context.get(XiniModelQueries.ACTIVE_ITEMS, key).symbols();
        final QuantityTypes quantities = context.get(XiniModelQueries.QUANTITY_TYPES, key);
        final CheckEnvironment environment = of(file, scopes, types, symbols, quantities, diagnostics, budget,
                () -> context.get(XiniScriptQueries.USE_SITE, key));
        final CheckEnvironment marked = context.get(MessageMasking.MARKS_KEEP_STARTS, load)
                ? CheckAccess.withWholeStarts(environment) : environment;
        return marked
                .withExterns(context.get(XiniScriptQueries.EXTERN_DECLARATIONS, key))
                .withMinor(minor(context, key))
                .withModules(declaring -> {
                    final ModuleName named = context.get(XiniModelQueries.HEADER,
                            new FileKey(load, declaring)).moduleName();
                    return named == null ? null : named.text();
                })
                .withAllowances((lint, at) -> context.get(XiniScriptQueries.SCRIPT_ITEMS, key).isAllowed(lint, at));
    }

    /**
     * Reads the minor version of the language that a file uses.
     *
     * <p>The header of the file that contains a script is the only source of the number. Reading it through the context
     * makes it an input of the query result.
     *
     * @param context the active query context
     * @param file the file
     * @return the minor version, 0 for a file without a version
     * @since 0.2.0
     */
    public static int minor(@NotNull final QueryContext context, @NotNull final FileKey file) {
        return context.get(XiniModelQueries.HEADER, file).versionMinor();
    }

    /**
     * Builds the environment of one file from values the caller already holds.
     *
     * @param file the file
     * @param scopes name resolution of the load
     * @param types the load's type table
     * @param symbols preprocessor symbols active in the file
     * @param quantities quantity types declared in the file
     * @param diagnostics the sink for the checker's diagnostics
     * @param budget the budget charged by the checker; its cancellation token is polled while lowering annotations
     * @param useSite gives the place of the file for another import; asked only by a report
     * @return the environment, with an annotation seam over {@code types}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static CheckEnvironment of(@NotNull final ResourceId file, @NotNull final ScriptScopes scopes,
                                      @NotNull final TypeTable types, @NotNull final XiniSymbols symbols,
                                      @NotNull final QuantityTypes quantities, @NotNull final Diagnostics diagnostics,
                                      @NotNull final Budget budget,
                                      @NotNull final Supplier<List<UseSite>> useSite) {
        Objects.requireNonNull(budget, "budget");
        return CheckEnvironment.of(file, scopes, types, symbols,
                AnnotationLowering.of(file, scopes, quantities, types, diagnostics, budget.cancellation(),
                        useSite),
                diagnostics, budget).withUseSite(useSite);
    }
}
