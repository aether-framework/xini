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
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ModuleTable;
import de.splatgames.aether.xini.model.header.XiniHeader;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.diagnostic.PreludeReports;
import de.splatgames.aether.xini.script.diagnostic.XiniScriptCodes;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ModuleHints;
import de.splatgames.aether.xini.script.name.NearNames;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.ReservedModules;
import de.splatgames.aether.xini.script.name.ScriptScopes;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.name.internal.NameAccess;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.PreludeNames;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Builds per-file script scopes and resolves imports through visible unique modules.
 *
 * <p>Module identity always passes through {@code ModuleFiles}, which answers which files make up a module. The files
 * of one module share their items: each sees the items of the others below its own imports, and a name that two of
 * them declare is a duplicate. Symbols are represented by type and origin only; neither diagnostics nor result objects
 * inspect or retain a symbol value.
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
        final ModuleFiles moduleFiles = ModuleFiles.of(moduleTable, headers, context.cancellation());
        final Map<ResourceId, List<ResourceId>> byDoor = moduleFiles.byDoor();
        final Counter reports = new Counter();
        duplicates(context, byDoor, declarations, spans, reports);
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
                if (module == null || ReservedModules.isReserved(module.toString())) {
                    continue;
                }
                final ResourceId unique = moduleFiles.find(module);
                if (unique != null && unique.equals(target)) {
                    visible.put(module, unique);
                }
            }
            modules.put(viewer, visible);
        }
        // the other files of a module see what the file that stands for it sees, since an include only goes down
        for (final Map.Entry<ResourceId, List<ResourceId>> module : byDoor.entrySet()) {
            final Map<ModuleName, ResourceId> fromDoor = modules.getOrDefault(module.getKey(), Map.of());
            for (final ResourceId part : module.getValue()) {
                context.checkCancelled();
                if (!part.equals(module.getKey())) {
                    final Map<ModuleName, ResourceId> merged = new LinkedHashMap<>(fromDoor);
                    merged.putAll(modules.getOrDefault(part, Map.of()));
                    modules.put(part, merged);
                }
            }
        }
        final Map<ResourceId, Map<String, String>> preludeImports = new LinkedHashMap<>();
        final Map<ResourceId, Integer> minors = new LinkedHashMap<>();
        headers.forEach((file, header) -> minors.put(file, header.versionMinor()));
        // what the files export, for the help of an import that names no module
        ScriptScopes exported = null;
        final Map<ResourceId, Set<String>> rejected = new LinkedHashMap<>();
        for (final ResourceId viewer : analysed) {
            context.checkCancelled();
            final ScriptItems items = itemsByFile.get(viewer);
            final List<XiniSymbol.Import> acceptedImports = new ArrayList<>();
            final ImportRules rules = new ImportRules(context, new FileKey(key, viewer), items,
                    minors.getOrDefault(viewer, 0), declarations.getOrDefault(viewer, List.of()), spans, reports);
            for (final ScriptItems.UseItem use : items.uses()) {
                if ((visited++ & 0xff) == 0) {
                    context.checkCancelled();
                }
                final ResourceId target = modules.getOrDefault(viewer, Map.of()).get(use.module());
                if (target == null) {
                    if (exported == null) {
                        exported = NameAccess.scopes(analysed, declarations, Map.of(), spans, exports, modules,
                                Map.of(), Map.of(), Map.of(), byDoor);
                    }
                    moduleNotVisible(context, exported, viewer, use, reports);
                    continue;
                }
                final List<ResourceId> targetFiles = moduleFiles.filesOf(use.module()).isEmpty() ? List.of(target)
                        : moduleFiles.filesOf(use.module());
                final List<ScriptItems> targetItems = new ArrayList<>(targetFiles.size());
                XiniSymbol.Item unit = null;
                for (final ResourceId targetFile : targetFiles) {
                    final ScriptItems fileItems = itemsByFile.get(targetFile);
                    if (fileItems != null && fileItems.isAnalysed()) {
                        targetItems.add(fileItems);
                    }
                    if (unit == null) {
                        unit = units.getOrDefault(targetFile, Map.of()).get(use.name().text());
                    }
                }
                final boolean analysedTarget = !targetItems.isEmpty();
                if (!analysedTarget && unit == null) {
                    scriptsDisabled(context, use.nameSpan(), use.name().text(), use.module(), reports);
                    continue;
                }
                boolean declared = unit != null;
                boolean imported = false;
                final Span localSpan = use.aliasSpan() == null ? use.nameSpan() : use.aliasSpan();
                final String localName = use.localName().text();
                if (unit != null && publicUnits.contains(unit)) {
                    imported = true;
                    if (rules.accepts(localName, localSpan, unit.kind().namespace())) {
                        final XiniSymbol.Import binding = new XiniSymbol.Import(use.localName(), unit, viewer);
                        acceptedImports.add(binding);
                        spans.put(binding, localSpan);
                    }
                }
                final Set<XiniNamespace> found = EnumSet.noneOf(XiniNamespace.class);
                for (final ScriptItems fileItems : targetItems) {
                    for (final XiniNamespace namespace : XiniNamespace.values()) {
                        final ScriptItems.Declaration declaration = fileItems.find(use.name().text(), namespace);
                        // a name that two files of the module declare is a duplicate, and the first one counts
                        if (declaration == null || !found.add(namespace)) {
                            continue;
                        }
                        declared = true;
                        if (!declaration.isPublic()) {
                            continue;
                        }
                        imported = true;
                        if (rules.accepts(localName, localSpan, namespace)) {
                            final XiniSymbol.Import binding = new XiniSymbol.Import(use.localName(),
                                    declaration.symbol(), viewer);
                            acceptedImports.add(binding);
                            spans.put(binding, localSpan);
                        }
                    }
                }
                if (!declared) {
                    nameNotFound(context, use, targetItems, reports);
                } else if (!imported) {
                    privateItem(context, use.nameSpan(), use.name().text(), use.module(), reports);
                }
            }
            imports.put(viewer, acceptedImports);
            final Set<String> missing = new HashSet<>();
            items.uses().forEach(use -> missing.add(use.localName().text()));
            acceptedImports.forEach(binding -> missing.remove(binding.name().text()));
            if (!missing.isEmpty()) {
                rejected.put(viewer, missing);
            }
            final Map<String, String> members = new LinkedHashMap<>();
            for (final ScriptItems.PreludeUse use : items.preludeUses()) {
                context.checkCancelled();
                final String local = use.localName().text();
                final Span span = use.aliasSpan() == null ? use.nameSpan() : use.aliasSpan();
                final XiniNamespace namespace = PreludeNames.namespaceOf(use.name().text());
                // an import of a check function under its own name hides nothing
                if (local.equals(use.name().text()) ? rules.isFree(local, span, namespace)
                        : rules.accepts(local, span, namespace)) {
                    members.put(local, use.name().text());
                }
            }
            if (!members.isEmpty()) {
                preludeImports.put(viewer, members);
            }
        }
        return NameAccess.scopes(analysed, declarations, imports, spans, exports, modules, preludeImports, minors,
                rejected, byDoor);
    }

    /**
     * Reports each name that two files of one module declare in the same namespace.
     *
     * <p>The files share one namespace, so the second declaration in module order is the duplicate; the report names
     * both places. The functions that a file declares for the host belong to the file alone and are not compared.
     *
     * @param context query context
     * @param byDoor files of each module of several files, in module order
     * @param declarations own symbols by file
     * @param spans name spans by symbol
     * @param reports diagnostic counter
     * @since 0.2.0
     */
    @SuppressWarnings("CheckReturnValue")
    private static void duplicates(@NotNull final QueryContext context,
                                   @NotNull final Map<ResourceId, List<ResourceId>> byDoor,
                                   @NotNull final Map<ResourceId, List<XiniSymbol>> declarations,
                                   @NotNull final Map<XiniSymbol, Span> spans, @NotNull final Counter reports) {
        for (final List<ResourceId> files : byDoor.values()) {
            final Map<XiniNamespace, Map<String, XiniSymbol.Item>> first = new EnumMap<>(XiniNamespace.class);
            for (final ResourceId file : files) {
                final Map<XiniNamespace, Map<String, XiniSymbol.Item>> own = new EnumMap<>(XiniNamespace.class);
                for (final XiniSymbol symbol : declarations.getOrDefault(file, List.of())) {
                    context.checkCancelled();
                    if (!(symbol instanceof final XiniSymbol.Item item) || item.namespace() == XiniNamespace.EXTERN) {
                        continue;
                    }
                    final String name = item.name().text();
                    final XiniSymbol.Item earlier = first.getOrDefault(item.namespace(), Map.of()).get(name);
                    if (earlier == null) {
                        own.computeIfAbsent(item.namespace(), ignored -> new HashMap<>()).putIfAbsent(name, item);
                        continue;
                    }
                    final Span span = spans.get(item);
                    if (span == null || !reports.reserve()) {
                        continue;
                    }
                    final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.DUPLICATE_DEFINITION,
                            XiniScriptCodes.DUPLICATE_DEFINITION.message(Arg.code("name", name))).primary(span, null);
                    final Span earlierSpan = spans.get(earlier);
                    if (earlierSpan != null) {
                        builder.secondary(earlierSpan, "first defined here");
                    }
                    context.diagnostics().emit(builder
                            .note("the files of a module share one namespace").build());
                }
                own.forEach((namespace, names) -> names.forEach((name, item) ->
                        first.computeIfAbsent(namespace, ignored -> new HashMap<>()).putIfAbsent(name, item)));
            }
        }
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
     * @param scopes scopes that know the exports of the load
     * @param viewer file of the import
     * @param use the import
     * @param reports diagnostic counter
     */
    @SuppressWarnings("CheckReturnValue")
    private static void moduleNotVisible(@NotNull final QueryContext context, @NotNull final ScriptScopes scopes,
                                         @NotNull final ResourceId viewer, @NotNull final ScriptItems.UseItem use,
                                         @NotNull final Counter reports) {
        if (reports.reserve()) {
            final String written = use.module().toString();
            final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.MODULE_NOT_VISIBLE,
                            XiniScriptCodes.MODULE_NOT_VISIBLE.message(Arg.text("what", ModuleHints.MODULE),
                                    Arg.code("module", written)))
                    .primary(use.moduleSpan(), null);
            ModuleHints.moduleRepair(use.moduleSpan(), ModuleHints.modules(scopes, viewer, written,
                    new ModuleHints.Need(use.name().text(), null, item -> true))).addTo(builder);
            context.diagnostics().emit(builder.build());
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
     * Reports a name absent from a visible analysed module, and suggests a public name that is spelled much like it.
     *
     * <p>Suggestion ranking stops after the shared bounded source-order candidate prefix.
     *
     * @param context query context
     * @param use import syntax data
     * @param targetItems items of the analysed files of the target module, in module order
     * @param reports diagnostic counter
     */
    @SuppressWarnings("CheckReturnValue")
    private static void nameNotFound(@NotNull final QueryContext context, @NotNull final ScriptItems.UseItem use,
                                     @NotNull final List<ScriptItems> targetItems, @NotNull final Counter reports) {
        if (!reports.reserve()) {
            return;
        }
        final List<XiniSymbol.Item> candidates = new ArrayList<>();
        search:
        for (final ScriptItems fileItems : targetItems) {
            for (final ScriptItems.Declaration declaration : fileItems.declarations()) {
                context.checkCancelled();
                if (declaration.isAccepted() && declaration.isPublic()) {
                    candidates.add(declaration.symbol());
                    if (candidates.size() == NameAccess.SUGGESTION_CANDIDATES) {
                        break search;
                    }
                }
            }
        }
        final List<XiniSymbol.Item> suggestions = NameSuggestions.rank(use.name(), candidates);
        final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.NAME_NOT_FOUND,
                        XiniScriptCodes.NAME_NOT_FOUND.message(Arg.text("lead", "cannot resolve name "),
                                Arg.text("name", "`" + use.name().text() + "`"),
                                Arg.text("place", " in module `" + use.module() + "`")))
                .primary(use.nameSpan(), null);
        if (!suggestions.isEmpty()) {
            Objects.requireNonNull(NearNames.repair(use.nameSpan(), List.of(suggestions.getFirst().name().text())),
                    "repair").addTo(builder);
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

    /**
     * Decides which local names the imports of one file may take.
     *
     * <p>From minor version {@value PreludeNames#RANKED_SINCE} on, a name that a file both declares and imports is an
     * error, and an import may hide a name of the library. An older file keeps its declaration silently.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class ImportRules {
        /**
         * Query context.
         */
        @NotNull private final QueryContext context;
        /**
         * Key of the file.
         */
        @NotNull private final FileKey file;
        /**
         * Items of the file.
         */
        @NotNull private final ScriptItems items;
        /**
         * Whether the file has the rules of ranked names.
         */
        private final boolean ranked;
        /**
         * Own names of the file by namespace; empty in an older file.
         */
        @NotNull private final Map<XiniNamespace, Map<String, XiniSymbol>> own = new EnumMap<>(XiniNamespace.class);
        /**
         * Name spans by symbol.
         */
        @NotNull private final Map<XiniSymbol, Span> spans;
        /**
         * Diagnostic counter of the build.
         */
        @NotNull private final Counter reports;
        /**
         * Span of the last local name that clashed, so that one import is reported once.
         */
        @Nullable private Span clashed;
        /**
         * Sites at which the file defines symbols, or {@code null} before the first report that needs one.
         */
        @Nullable private Map<String, Span> definitions;

        /**
         * Indexes the own names of one file.
         *
         * @param context query context
         * @param file key of the file
         * @param items items of the file
         * @param minor minor version of the file
         * @param declarations own symbols of the file
         * @param spans name spans by symbol
         * @param reports diagnostic counter of the build
         */
        private ImportRules(@NotNull final QueryContext context, @NotNull final FileKey file,
                            @NotNull final ScriptItems items, final int minor,
                            @NotNull final List<XiniSymbol> declarations, @NotNull final Map<XiniSymbol, Span> spans,
                            @NotNull final Counter reports) {
            this.context = context;
            this.file = file;
            this.items = items;
            this.ranked = minor >= PreludeNames.RANKED_SINCE;
            this.spans = spans;
            this.reports = reports;
            if (!this.ranked || items.uses().isEmpty() && items.preludeUses().isEmpty()) {
                return;
            }
            for (final XiniSymbol symbol : declarations) {
                context.checkCancelled();
                if (symbol instanceof final XiniSymbol.Item item) {
                    this.index(item.kind().namespace(), item);
                } else if (symbol instanceof final XiniSymbol.Constant constant
                        && constant.origin() == XiniSymbols.Origin.FILE) {
                    this.index(XiniNamespace.VALUE, constant);
                }
            }
        }

        /**
         * Adds one own name.
         *
         * @param namespace namespace of the name
         * @param symbol the symbol
         */
        private void index(@NotNull final XiniNamespace namespace, @NotNull final XiniSymbol symbol) {
            this.own.computeIfAbsent(namespace, ignored -> new HashMap<>()).putIfAbsent(symbol.name().text(), symbol);
        }

        /**
         * Decides about one name of an import and warns where it hides a check function.
         *
         * @param name normalized local name
         * @param span span of the local name
         * @param namespace namespace in which the import binds it
         * @return whether the import binds the name
         */
        @SuppressWarnings("CheckReturnValue")
        private boolean accepts(@NotNull final String name, @NotNull final Span span,
                                @NotNull final XiniNamespace namespace) {
            if (!this.isFree(name, span, namespace)) {
                return false;
            }
            if (this.ranked && namespace == XiniNamespace.VALUE && PreludeNames.isCheckFunction(name)
                    && !this.items.isAllowed(PreludeNames.SHADOWED_CHECK, span)
                    && this.context.diagnostics().isEnabled(XiniScriptCodes.CHECK_FUNCTION_HIDDEN, span)
                    && this.reports.reserve()) {
                final String path = PreludeNames.path(name);
                this.context.diagnostics().emit(PreludeReports.checkFunctionHidden(span, name, path)
                        .help(PreludeReports.checkFunctionHelp(path)).build());
            }
            return true;
        }

        /**
         * Reports a name that the file also declares, and a type under the name of a primitive type.
         *
         * @param name normalized local name
         * @param span span of the local name
         * @param namespace namespace in which the import binds it
         * @return whether the file leaves the name to the import
         */
        @SuppressWarnings("CheckReturnValue")
        private boolean isFree(@NotNull final String name, @NotNull final Span span,
                               @NotNull final XiniNamespace namespace) {
            if (this.ranked && namespace == XiniNamespace.TYPE && CheckType.isPrimitiveName(name)) {
                if (!span.equals(this.clashed) && this.reports.reserve()) {
                    this.context.diagnostics().emit(Diagnostic.builder(XiniScriptCodes.DUPLICATE_DEFINITION,
                                    XiniScriptCodes.DUPLICATE_DEFINITION.message(Arg.code("name", name)))
                            .primary(span, null)
                            .note("`" + name + "` is a built-in type")
                            .help("rename the import with `as`")
                            .build());
                }
                this.clashed = span;
                return false;
            }
            final XiniSymbol symbol = this.own.getOrDefault(namespace, Map.of()).get(name);
            if (symbol == null) {
                return true;
            }
            if (!span.equals(this.clashed) && this.reports.reserve()) {
                final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.DUPLICATE_DEFINITION,
                        XiniScriptCodes.DUPLICATE_DEFINITION.message(Arg.code("name", name))).primary(span, null);
                final Span declaration = symbol instanceof XiniSymbol.Constant ? this.definitions().get(name)
                        : this.spans.get(symbol);
                if (declaration == null) {
                    builder.note("`" + name + "` is a symbol that this file defines");
                } else {
                    builder.secondary(declaration, symbol instanceof XiniSymbol.Constant ? "symbol defined here"
                            : "declared here");
                }
                this.context.diagnostics().emit(builder.help("rename the import with `as`").build());
            }
            this.clashed = span;
            return false;
        }

        /**
         * Returns the sites at which the file defines symbols, which are read only for a report.
         *
         * @return the span of the name by the name
         */
        @NotNull
        private Map<String, Span> definitions() {
            if (this.definitions == null) {
                final SyntaxTree tree = this.context.get(XiniScriptQueries.SCRIPT_SYNTAX, this.file).tree();
                this.definitions = tree == null ? Map.of() : ItemCollector.definitions(tree,
                        this.context.get(XiniModelQueries.ACTIVE_ITEMS, this.file), this.context.cancellation());
            }
            return this.definitions;
        }
    }
}
