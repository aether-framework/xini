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

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.NameSuggestions;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ModuleTable;
import de.splatgames.aether.xini.model.header.XiniHeader;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.diagnostic.XiniScriptCodes;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.ScriptModuleNames;
import de.splatgames.aether.xini.script.name.ScriptScopes;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Builds per-file script scopes and resolves imports through visible unique modules.
 *
 * <p>Module identity always passes through {@link ModuleTable#find(ModuleName)}. Symbols are represented by type and
 * origin only; neither diagnostics nor result objects inspect or retain a symbol value.
 *
 * <h2>Thread safety</h2>
 * The helper holds only provider-local mutable collections and publishes an immutable {@link ScriptScopes} result.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ScopeBuilder {
    /**
     * Maximum diagnostics emitted by one build.
     */
    private static final int MAX_DIAGNOSTICS = 4_096;

    /**
     * Prevents construction of the static helper.
     */
    private ScopeBuilder() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds script scopes for a complete load.
     *
     * @param context active query context
     * @param key load key
     * @return immutable scope result
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static ScriptScopes build(@NotNull final QueryContext context, @NotNull final LoadKey key) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(key, "key");
        final XiniSourceGraph graph = context.get(XiniModelQueries.SOURCE_GRAPH, key);
        final ModuleTable moduleTable = context.get(XiniModelQueries.MODULE_TABLE, key);
        final List<ResourceId> analysed = new ArrayList<>();
        final Map<ResourceId, ScriptItems> itemsByFile = new LinkedHashMap<>();
        final Map<ResourceId, XiniHeader> headers = new LinkedHashMap<>();
        final Map<ResourceId, List<XiniSymbol>> declarations = new LinkedHashMap<>();
        final Map<ResourceId, List<XiniSymbol.Import>> imports = new LinkedHashMap<>();
        final Map<XiniSymbol, Span> spans = new LinkedHashMap<>();
        final Map<ResourceId, List<XiniSymbol>> exports = new LinkedHashMap<>();
        final Map<ResourceId, Map<ModuleName, ResourceId>> modules = new LinkedHashMap<>();
        final Map<ResourceId, Map<String, XiniSymbol.Item>> units = new LinkedHashMap<>();
        final Set<XiniSymbol.Item> publicUnits = new HashSet<>();
        int visited = 0;
        for (final XiniDocument document : graph.documents()) {
            if ((visited++ & 0xff) == 0) {
                context.checkCancelled();
            }
            final ResourceId file = resourceOf(document);
            final FileKey fileKey = new FileKey(key, file);
            final ScriptItems items = context.get(XiniScriptQueries.SCRIPT_ITEMS, fileKey);
            final XiniHeader header = context.get(XiniModelQueries.HEADER, fileKey);
            itemsByFile.put(file, items);
            headers.put(file, header);
            final List<XiniSymbol> ownUnits = new ArrayList<>();
            final List<XiniSymbol> publicOwnUnits = new ArrayList<>();
            units.put(file, quantityItems(context, fileKey, spans, ownUnits, publicOwnUnits, publicUnits));
            if (!items.isAnalysed()) {
                if (!ownUnits.isEmpty()) {
                    declarations.put(file, ownUnits);
                    exports.put(file, publicOwnUnits);
                }
                continue;
            }
            analysed.add(file);
            final List<XiniSymbol> own = new ArrayList<>();
            final XiniSymbols symbols = context.get(XiniModelQueries.ACTIVE_ITEMS, fileKey).symbols();
            for (final String name : symbols.names()) {
                context.checkCancelled();
                own.add(new XiniSymbol.Constant(Name.of(name),
                        Objects.requireNonNull(symbols.find(name), "symbols.find").type(),
                        Objects.requireNonNull(symbols.originOf(name), "symbols.originOf"), file));
            }
            final List<XiniSymbol> publicItems = new ArrayList<>();
            for (final ScriptItems.Declaration declaration : items.declarations()) {
                context.checkCancelled();
                if (!declaration.isAccepted()) {
                    continue;
                }
                own.add(declaration.symbol());
                spans.put(declaration.symbol(), declaration.nameSpan());
                if (declaration.isPublic()) {
                    publicItems.add(declaration.symbol());
                }
            }
            own.addAll(ownUnits);
            publicItems.addAll(publicOwnUnits);
            declarations.put(file, own);
            exports.put(file, publicItems);
        }
        for (final ResourceId viewer : itemsByFile.keySet()) {
            context.checkCancelled();
            final Map<ModuleName, ResourceId> visible = new LinkedHashMap<>();
            for (final ResourceId target : graph.visibleFrom(viewer)) {
                context.checkCancelled();
                final XiniHeader header = headers.get(target);
                if (header == null) {
                    continue;
                }
                final ModuleName module = header.moduleName();
                if (module == null || ScriptModuleNames.isReserved(module.toString())) {
                    continue;
                }
                final ResourceId unique = moduleTable.find(module);
                if (unique != null && unique.equals(target)) {
                    visible.put(module, unique);
                }
            }
            modules.put(viewer, visible);
        }
        final Counter reports = new Counter();
        for (final ResourceId viewer : analysed) {
            context.checkCancelled();
            final ScriptItems items = itemsByFile.get(viewer);
            final List<XiniSymbol.Import> acceptedImports = new ArrayList<>();
            for (final ScriptItems.UseItem use : items.uses()) {
                if ((visited++ & 0xff) == 0) {
                    context.checkCancelled();
                }
                final ResourceId target = modules.getOrDefault(viewer, Map.of()).get(use.module());
                if (target == null) {
                    moduleNotVisible(context, use.moduleSpan(), use.module(), reports);
                    continue;
                }
                final ScriptItems targetItems = itemsByFile.get(target);
                final XiniSymbol.Item unit = units.getOrDefault(target, Map.of()).get(use.name().text());
                final boolean analysedTarget = targetItems != null && targetItems.isAnalysed();
                if (!analysedTarget && unit == null) {
                    scriptsDisabled(context, use.nameSpan(), use.name().text(), use.module(), reports);
                    continue;
                }
                boolean declared = unit != null;
                boolean imported = false;
                if (unit != null && publicUnits.contains(unit)) {
                    final XiniSymbol.Import binding = new XiniSymbol.Import(use.localName(), unit, viewer);
                    acceptedImports.add(binding);
                    spans.put(binding, use.aliasSpan() == null ? use.nameSpan() : use.aliasSpan());
                    imported = true;
                }
                if (analysedTarget) {
                    for (final XiniNamespace namespace : XiniNamespace.values()) {
                        final ScriptItems.Declaration declaration = targetItems.find(use.name().text(), namespace);
                        if (declaration == null) {
                            continue;
                        }
                        declared = true;
                        if (!declaration.isPublic()) {
                            continue;
                        }
                        final XiniSymbol.Import binding = new XiniSymbol.Import(use.localName(), declaration.symbol(),
                                viewer);
                        acceptedImports.add(binding);
                        spans.put(binding, use.aliasSpan() == null ? use.nameSpan() : use.aliasSpan());
                        imported = true;
                    }
                }
                if (!declared) {
                    nameNotFound(context, use, targetItems, reports);
                } else if (!imported) {
                    privateItem(context, use.nameSpan(), use.name().text(), use.module(), reports);
                }
            }
            imports.put(viewer, acceptedImports);
        }
        return ScriptScopes.create(analysed, declarations, imports, spans, exports, modules);
    }

    /**
     * Makes the quantity items of one file and records their spans and visibility.
     *
     * @param context query context
     * @param file the file
     * @param spans name spans by symbol, which receives the unit names
     * @param own receives every item of the file
     * @param exported receives the public items of the file
     * @param publicUnits receives the public items of every file
     * @return the items by name
     */
    @NotNull
    private static Map<String, XiniSymbol.Item> quantityItems(@NotNull final QueryContext context,
                                                               @NotNull final FileKey file,
                                                               @NotNull final Map<XiniSymbol, Span> spans,
                                                               @NotNull final List<XiniSymbol> own,
                                                               @NotNull final List<XiniSymbol> exported,
                                                               @NotNull final Set<XiniSymbol.Item> publicUnits) {
        final Map<String, XiniSymbol.Item> result = new LinkedHashMap<>();
        for (final Map.Entry<XiniSymbol.Item, QuantityDeclaration> entry : quantityItems(
                context.get(XiniModelQueries.QUANTITY_TYPES, file), file.resource(), context.cancellation())
                .entrySet()) {
            final XiniSymbol.Item item = entry.getKey();
            result.put(item.name().text(), item);
            spans.put(item, entry.getValue().nameSpan());
            own.add(item);
            if (entry.getValue().isPublic()) {
                exported.add(item);
                publicUnits.add(item);
            }
        }
        return result;
    }

    /**
     * Makes the quantity items of one file from its unit declarations, whatever the permission mode of the file is.
     *
     * <p>Only the first declaration of a name becomes an item; the model reports the later ones. A poisoned
     * declaration still becomes an item, so that its name resolves and the model's report stays the only one.
     *
     * @param quantities unit declarations of the file
     * @param file the file
     * @param cancellation token polled per declaration
     * @return the declarations by item, in file order
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static Map<XiniSymbol.Item, QuantityDeclaration> quantityItems(@NotNull final QuantityTypes quantities,
                                                                   @NotNull final ResourceId file,
                                                                   @NotNull final Cancellation cancellation) {
        final Map<XiniSymbol.Item, QuantityDeclaration> result = new LinkedHashMap<>();
        for (final QuantityDeclaration declaration : quantities.declarations()) {
            cancellation.checkCancelled();
            final String name = ScriptIdentifiers.normalize(declaration.name());
            if (declaration.equals(quantities.find(name))) {
                result.putIfAbsent(new XiniSymbol.Item(Name.of(name), ItemKind.QUANTITY, file), declaration);
            }
        }
        return result;
    }

    /**
     * Returns the canonical resource carried by a graph document.
     *
     * @param document graph document
     * @return non-null canonical resource
     */
    @NotNull
    private static ResourceId resourceOf(@NotNull final XiniDocument document) {
        return Objects.requireNonNull(document.unit().resource(), "document.unit.resource");
    }

    /**
     * Reports an invisible module.
     *
     * @param context query context
     * @param span module span
     * @param module module name
     * @param reports diagnostic counter
     */
    @SuppressWarnings("CheckReturnValue")
    private static void moduleNotVisible(@NotNull final QueryContext context, @NotNull final Span span,
                                         @NotNull final ModuleName module, @NotNull final Counter reports) {
        if (reports.reserve()) {
            context.diagnostics().emit(Diagnostic.builder(XiniScriptCodes.MODULE_NOT_VISIBLE,
                            XiniScriptCodes.MODULE_NOT_VISIBLE.message(Arg.code("module", module.toString())))
                    .primary(span, null)
                    .build());
        }
    }

    /**
     * Reports an import from a file whose scripts are unavailable.
     *
     * @param context query context
     * @param span imported name span
     * @param name imported name
     * @param module module name
     * @param reports diagnostic counter
     */
    @SuppressWarnings("CheckReturnValue")
    private static void scriptsDisabled(@NotNull final QueryContext context, @NotNull final Span span,
                                        @NotNull final String name, @NotNull final ModuleName module,
                                        @NotNull final Counter reports) {
        if (reports.reserve()) {
            context.diagnostics().emit(Diagnostic.builder(XiniScriptCodes.PRIVATE_ITEM,
                            XiniScriptCodes.PRIVATE_ITEM.message(Arg.code("name", name),
                                    Arg.code("module", module.toString())))
                    .primary(span, null)
                    .note("scripts are not enabled in `" + module + "`")
                    .build());
        }
    }

    /**
     * Reports a private target item.
     *
     * @param context query context
     * @param span imported name span
     * @param name imported name
     * @param module module name
     * @param reports diagnostic counter
     */
    @SuppressWarnings("CheckReturnValue")
    private static void privateItem(@NotNull final QueryContext context, @NotNull final Span span,
                                    @NotNull final String name, @NotNull final ModuleName module,
                                    @NotNull final Counter reports) {
        if (reports.reserve()) {
            context.diagnostics().emit(Diagnostic.builder(XiniScriptCodes.PRIVATE_ITEM,
                            XiniScriptCodes.PRIVATE_ITEM.message(Arg.code("name", name),
                                    Arg.code("module", module.toString())))
                    .primary(span, null)
                    .build());
        }
    }

    /**
     * Reports a name absent from a visible analysed module.
     *
     * <p>Suggestion ranking stops after the shared bounded source-order candidate prefix.
     *
     * @param context query context
     * @param use import syntax data
     * @param targetItems target file items
     * @param reports diagnostic counter
     */
    @SuppressWarnings("CheckReturnValue")
    private static void nameNotFound(@NotNull final QueryContext context, @NotNull final ScriptItems.UseItem use,
                                     @NotNull final ScriptItems targetItems, @NotNull final Counter reports) {
        if (!reports.reserve()) {
            return;
        }
        final List<XiniSymbol.Item> candidates = new ArrayList<>();
        for (final ScriptItems.Declaration declaration : targetItems.declarations()) {
            context.checkCancelled();
            if (declaration.isAccepted()) {
                candidates.add(declaration.symbol());
                if (candidates.size() == ScriptScopes.MAX_SUGGESTION_CANDIDATES) {
                    break;
                }
            }
        }
        final List<XiniSymbol.Item> suggestions = NameSuggestions.rank(use.name(), candidates);
        final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.NAME_NOT_FOUND,
                        XiniScriptCodes.NAME_NOT_FOUND.message(Arg.code("name", use.name().text()),
                                Arg.code("scope", use.module().toString())))
                .primary(use.nameSpan(), null);
        if (!suggestions.isEmpty()) {
            builder.help("did you mean `" + suggestions.getFirst().name().text() + "`?");
        }
        context.diagnostics().emit(builder.build());
    }

    /**
     * Mutable provider-local diagnostic counter.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Counter {
        /**
         * Reserved diagnostic count.
         */
        private int count;

        /**
         * Reserves one diagnostic slot.
         *
         * @return whether the caller may emit
         */
        private boolean reserve() {
            if (this.count >= MAX_DIAGNOSTICS) {
                return false;
            }
            this.count++;
            return true;
        }
    }
}
