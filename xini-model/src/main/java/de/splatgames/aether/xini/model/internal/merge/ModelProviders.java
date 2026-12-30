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

package de.splatgames.aether.xini.model.internal.merge;

import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.entry.DeclaredType;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.header.EffectiveScriptMode;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ModuleTable;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.header.XiniHeader;
import de.splatgames.aether.xini.model.internal.access.EntryAccess;
import de.splatgames.aether.xini.model.internal.access.SnapshotAccess;
import de.splatgames.aether.xini.model.internal.condition.ConditionReader;
import de.splatgames.aether.xini.model.internal.entry.EntryReader;
import de.splatgames.aether.xini.model.internal.entry.ItemWalk;
import de.splatgames.aether.xini.model.internal.entry.ModelReports;
import de.splatgames.aether.xini.model.internal.entry.ScriptForms;
import de.splatgames.aether.xini.model.internal.entry.ScriptTypeNames;
import de.splatgames.aether.xini.model.internal.entry.ScriptTypeReader;
import de.splatgames.aether.xini.model.internal.entry.TypeAnnotations;
import de.splatgames.aether.xini.model.internal.entry.TypeReports;
import de.splatgames.aether.xini.model.internal.header.FileGrants;
import de.splatgames.aether.xini.model.internal.header.GrantsReader;
import de.splatgames.aether.xini.model.internal.header.HeaderReader;
import de.splatgames.aether.xini.model.internal.header.HeaderReports;
import de.splatgames.aether.xini.model.internal.header.ModuleReader;
import de.splatgames.aether.xini.model.internal.header.ModuleTables;
import de.splatgames.aether.xini.model.internal.include.GraphAssembly;
import de.splatgames.aether.xini.model.internal.modifier.LoadProtection;
import de.splatgames.aether.xini.model.internal.modifier.ModifierChecks;
import de.splatgames.aether.xini.model.internal.modifier.OverrideRules;
import de.splatgames.aether.xini.model.internal.modifier.ProtectionScan;
import de.splatgames.aether.xini.model.internal.quantity.NameableQuantities;
import de.splatgames.aether.xini.model.internal.quantity.QuantityReader;
import de.splatgames.aether.xini.model.internal.quantity.UntypedUnitLints;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.DeclarationChain;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.LocalKeyRef;
import de.splatgames.aether.xini.model.query.OpenPermit;
import de.splatgames.aether.xini.model.query.OverrideOutlook;
import de.splatgames.aether.xini.model.query.OverrideProbe;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.secret.MessageMasking;
import de.splatgames.aether.xini.model.source.FileRead;
import de.splatgames.aether.xini.model.source.OriginKind;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.model.type.AnnotationNames;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.model.type.TypeRef;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.view.FileView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Implements pure model query functions and the one explicitly untracked resource read.
 *
 * <p>Malformed files produce poison values and diagnostics. The helper retains no state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("removal") // the deprecated nested types leave the public API in 1.0, not this code
public final class ModelProviders {

    /**
     * Maximum parse diagnostics forwarded by one provider execution.
     */
    public static final int MAX_FORWARDED = 1_000_000;

    /**
     * Maximum reports of type names declared twice in one module, per file.
     *
     * @since 0.2.0
     */
    private static final int MAX_MODULE_DUPLICATES = 64;

    /**
     * Prevents instantiation of the static helper.
     */
    private ModelProviders() {
        throw new AssertionError("no instances");
    }

    /**
     * Reads and parses the root resource into its source-map lineage.
     *
     * <p>Parser diagnostics remain visible even when the marker names an unsupported language version. The lossless
     * tree remains available for tooling, while later model queries contribute no entries for that version.
     *
     * @param context active query context
     * @param key load key
     * @return successful or failed root graph
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    public static XiniSourceGraph sourceGraph(@NotNull final QueryContext context, @NotNull final LoadKey key) {
        final XiniLoadOptions options = context.input(XiniModelQueries.LOAD_OPTIONS, key);
        final LoadLimits limits = options.limits();
        XiniFileImage image = context.inputOrNull(XiniModelQueries.FILE_TEXT, key.root());
        context.reportUntrackedRead();
        if (image == null) {
            final FileRead read = XiniResolvers.read(options.resources(), key.root(), context.cancellation());
            if (read instanceof final FileRead.Failed failed) {
                ModelReports.failure(context.diagnostics(), failed, limits.maxFileBytes());
                return XiniSourceGraph.failed(failed, SourceMap.create());
            }
            image = ((FileRead.Loaded) read).image();
        }
        if (!image.resource().equals(key.root())) {
            final LoadProblem problem = new LoadProblem(key.root().canonical(), LoadProblem.Kind.IO, -1,
                    "seeded file identity does not match the load root");
            final FileRead.Failed failed = new FileRead.Failed(key.root(), problem, image.charset());
            ModelReports.failure(context.diagnostics(), failed, limits.maxFileBytes());
            return XiniSourceGraph.failed(failed, SourceMap.create());
        }
        if (image.size() > limits.maxFileBytes() || image.text().asString().length() > limits.maxFileBytes()) {
            final LoadProblem problem = new LoadProblem(image.text().name(), LoadProblem.Kind.TOO_LARGE,
                    limits.maxFileBytes(), "file is larger than the limit");
            final FileRead.Failed failed = new FileRead.Failed(key.root(), problem, image.charset());
            ModelReports.failure(context.diagnostics(), failed, limits.maxFileBytes());
            return XiniSourceGraph.failed(failed, SourceMap.create());
        }
        return GraphAssembly.assemble(context, key, options, image);
    }

    /**
     * Returns one graph document or an empty standalone poison document.
     *
     * @param context active query context
     * @param key file key
     * @return parsed graph document or poison document
     */
    @NotNull
    public static XiniDocument document(@NotNull final QueryContext context, @NotNull final FileKey key) {
        final XiniDocument document = context.get(XiniModelQueries.SOURCE_GRAPH, key.load()).find(key.resource());
        return document == null ? XiniDocument.parse(key.resource().displayName(), "") : document;
    }

    /**
     * Interprets header facts and reports level-detection diagnostics.
     *
     * @param context active query context
     * @param key file key
     * @return immutable header facts or the INI poison value
     */
    @NotNull
    public static XiniHeader header(@NotNull final QueryContext context, @NotNull final FileKey key) {
        final XiniLoadOptions options = context.input(XiniModelQueries.LOAD_OPTIONS, key.load());
        final XiniDocument document = context.get(XiniModelQueries.DOCUMENT, key);
        if (document.image() == null) {
            return XiniHeader.ini();
        }
        return ModuleReader.read(document, HeaderReader.read(document, options, context.diagnostics(),
                context.cancellation()), context.diagnostics(), context.cancellation());
    }

    /**
     * Derives one file's effective script mode and reports a host reduction.
     *
     * @param context active query context
     * @param key file key
     * @return immutable effective script policy
     */
    @NotNull
    public static EffectiveScriptMode scriptMode(@NotNull final QueryContext context, @NotNull final FileKey key) {
        final XiniLoadOptions options = context.input(XiniModelQueries.LOAD_OPTIONS, key.load());
        final XiniHeader header = context.get(XiniModelQueries.HEADER, key);
        if (Boolean.TRUE.equals(context.inputOrNull(XiniModelQueries.SCRIPTS_ASSUMED, key.load()))) {
            return EffectiveScriptMode.of(ScriptMode.ALLOW, true, ScriptMode.ALLOW);
        }
        final EffectiveScriptMode result = EffectiveScriptMode.of(header.scriptRequest(), header.hasScriptRequest(),
                ModuleTables.grant(context, key, header, options.scriptCeiling()));
        if (result.isBelowRequest() && !isLibrary(context.get(XiniModelQueries.DOCUMENT, key))) {
            final XiniDocument document = context.get(XiniModelQueries.DOCUMENT, key);
            HeaderReports.belowRequest(context.diagnostics(), document.unit().name(),
                    Objects.requireNonNull(header.scriptRequestSpan(), "script request span"), result);
        }
        return result;
    }

    /**
     * Evaluates conditional groups and file-local symbol directives for one document.
     *
     * @param context active query context
     * @param key file key
     * @return immutable active-item index or an unevaluated poison result
     */
    @NotNull
    public static ActiveItems activeItems(@NotNull final QueryContext context, @NotNull final FileKey key) {
        final XiniLoadOptions options = context.input(XiniModelQueries.LOAD_OPTIONS, key.load());
        final XiniDocument document = context.get(XiniModelQueries.DOCUMENT, key);
        if (document.image() == null || document.view() == null || document.level() != XiniLevel.XINI) {
            return ActiveItems.unconditional(options.symbols());
        }
        final XiniHeader header = context.get(XiniModelQueries.HEADER, key);
        if (!header.isVersionSupported() || ConditionReader.hasFrontendLimit(document, context.cancellation())) {
            ConditionReader.forwardUnchanged(document, context.diagnostics(), context.cancellation());
            return ActiveItems.unconditional(options.symbols());
        }
        return ConditionReader.read(document, options, context.diagnostics(), context.cancellation());
    }

    /**
     * Reads active quantity declarations from one supported XINI document.
     *
     * @param context active query context
     * @param key file key
     * @return immutable quantity table, empty when the file cannot declare quantities
     */
    @NotNull
    public static QuantityTypes quantityTypes(@NotNull final QueryContext context, @NotNull final FileKey key) {
        final XiniDocument document = context.get(XiniModelQueries.DOCUMENT, key);
        final FileView view = document.view();
        if (document.image() == null || view == null || document.level() != XiniLevel.XINI) {
            return QuantityTypes.empty(key.resource());
        }
        final XiniHeader header = context.get(XiniModelQueries.HEADER, key);
        if (!header.isVersionSupported()) {
            return QuantityTypes.empty(key.resource());
        }
        final ActiveItems active = context.get(XiniModelQueries.ACTIVE_ITEMS, key);
        return QuantityReader.read(key.resource(), view, context.get(ItemWalk.STEPS, key), active, header.moduleName(),
                header.versionMinor(), context.diagnostics(), context.cancellation());
    }

    /**
     * Collects the quantity types one file can name: its own, those of the other files of its module, and the public
     * ones of the modules it sees.
     *
     * <p>The visible set is the file and what it includes transitively. A module of the visible set contributes the
     * tables of all its files, found through the file that stands for it: its only file, or its {@code module.xini}.
     * The file's own module contributes too, so that a file of a module of several files can name the module even
     * though it does not include the {@code module.xini}, and a file of a module of several files sees what the
     * {@code module.xini} sees as well. A type name that a file before this one in the own module
     * declares is reported here, in the later file. The walk is linear in the visible set and checks cancellation
     * every 256 files.
     *
     * @param context active query context
     * @param key file key
     * @return immutable answer, holding only the empty own table for an INI-level or unreadable file
     */
    @NotNull
    public static NameableQuantities nameableQuantities(@NotNull final QueryContext context,
            @NotNull final FileKey key) {
        final XiniDocument document = context.get(XiniModelQueries.DOCUMENT, key);
        if (document.image() == null || document.level() != XiniLevel.XINI) {
            return NameableQuantities.empty(QuantityTypes.empty(key.resource()));
        }
        final QuantityTypes own = context.get(XiniModelQueries.QUANTITY_TYPES, key);
        final XiniSourceGraph graph = context.get(XiniModelQueries.SOURCE_GRAPH, key.load());
        final List<NameableQuantities.Module> modules = new ArrayList<>();
        final List<QuantityTypes> siblings = new ArrayList<>();
        final ModuleName ownName = context.get(XiniModelQueries.HEADER, key).moduleName();
        // The module table depends on every header of the load; a file that neither has nor sees a name never asks.
        ModuleTable table = ownName == null ? null : context.get(XiniModelQueries.MODULE_TABLE, key.load());
        final List<ResourceId> visible = new ArrayList<>(graph.visibleFrom(key.resource()));
        if (ownName != null && table.isMember(ownName, key.resource())) {
            final ResourceId door = table.filesOf(ownName).getFirst();
            if (!door.equals(key.resource())) {
                // A part sees what its door sees, so that every file of the module names the same modules.
                visible.addAll(graph.visibleFrom(door));
            }
            final List<QuantityTypes> files = moduleTables(context, key.load(), table.filesOf(ownName));
            final List<QuantityTypes> earlier = new ArrayList<>();
            boolean before = true;
            for (final QuantityTypes file : files) {
                if (file.resource().equals(key.resource())) {
                    before = false;
                } else {
                    siblings.add(file);
                    if (before) {
                        earlier.add(file);
                    }
                }
            }
            NameableQuantities.reportDeclaredBefore(context.diagnostics(), own, earlier, ownName,
                    MAX_MODULE_DUPLICATES);
            modules.add(new NameableQuantities.Module(table.filesOf(ownName).getFirst(), ownName, files));
        }
        final Set<ResourceId> doors = new HashSet<>();
        int inspected = 0;
        for (final ResourceId target : visible) {
            if ((inspected++ & 255) == 0) {
                context.checkCancelled();
            }
            final ModuleName name = context.get(XiniModelQueries.HEADER, new FileKey(key.load(), target))
                    .moduleName();
            if (name == null || name.equals(ownName) && !modules.isEmpty()) {
                continue;
            }
            if (table == null) {
                table = context.get(XiniModelQueries.MODULE_TABLE, key.load());
            }
            if (!target.equals(table.find(name)) || !doors.add(target)) {
                continue;
            }
            modules.add(new NameableQuantities.Module(target, name,
                    moduleTables(context, key.load(), table.filesOf(name))));
        }
        return NameableQuantities.of(own, siblings, modules);
    }

    /**
     * Reads the quantity tables of the files of one module.
     *
     * @param context active query context
     * @param load load key
     * @param files files of the module, the standing file first
     * @return the tables in the order of the files
     * @since 0.2.0
     */
    @NotNull
    private static List<QuantityTypes> moduleTables(@NotNull final QueryContext context, @NotNull final LoadKey load,
                                                    @NotNull final List<ResourceId> files) {
        final List<QuantityTypes> tables = new ArrayList<>(files.size());
        for (int index = 0; index < files.size(); index++) {
            if ((index & 255) == 0) {
                context.checkCancelled();
            }
            tables.add(context.get(XiniModelQueries.QUANTITY_TYPES, new FileKey(load, files.get(index))));
        }
        return tables;
    }

    /**
     * Reads which types the script blocks of one file declare, export and import.
     *
     * @param context active query context
     * @param key file key
     * @return the names, empty for a document that has no script blocks
     * @since 0.2.0
     */
    @NotNull
    public static ScriptTypeNames scriptTypeNames(@NotNull final QueryContext context, @NotNull final FileKey key) {
        final XiniDocument document = context.get(XiniModelQueries.DOCUMENT, key);
        if (document.image() == null || document.view() == null || document.level() != XiniLevel.XINI) {
            return ScriptTypeNames.NONE;
        }
        final XiniHeader header = context.get(XiniModelQueries.HEADER, key);
        if (!header.isVersionSupported()) {
            return ScriptTypeNames.NONE;
        }
        return ScriptTypeReader.read(document, header.versionMinor(), header.moduleName(),
                context.get(XiniModelQueries.ACTIVE_ITEMS, key), context.cancellation());
    }

    /**
     * Collects the meanings that one file gives to names in the annotations of its keys.
     *
     * <p>A type of the file comes before an import of the same name. An import counts only when the visible file it
     * names has a public type of that name, so a missing item or an imported function hides nothing.
     *
     * @param context active query context
     * @param key file key
     * @return the meanings
     * @since 0.2.0
     */
    @NotNull
    public static AnnotationNames annotationNames(@NotNull final QueryContext context, @NotNull final FileKey key) {
        final ScriptTypeNames scripts = context.get(ModelQueries.SCRIPT_TYPE_NAMES, key);
        final int minor = context.get(XiniModelQueries.HEADER, key).versionMinor();
        final Map<String, AnnotationNames.Meaning> meanings = new HashMap<>();
        for (final Map.Entry<String, ScriptTypeNames.Import> entry : scripts.imports().entrySet()) {
            final String module = entry.getValue().module();
            final String name = entry.getValue().name();
            if (AnnotationNames.PRELUDE.equals(module) || exportsType(context, key, module, name)) {
                meanings.put(entry.getKey(), new AnnotationNames.Meaning(module, name));
            }
        }
        for (final QuantityDeclaration declaration
                : context.get(XiniModelQueries.QUANTITY_TYPES, key).declarations()) {
            meanings.put(declaration.name(), new AnnotationNames.Meaning(null, declaration.name()));
        }
        for (final String name : scripts.declared()) {
            meanings.put(name, new AnnotationNames.Meaning(null, name));
        }
        meanings.keySet().removeIf(name -> ScriptTypeReader.isReserved(name, minor));
        return meanings.isEmpty() ? AnnotationNames.NONE : new AnnotationNames(meanings);
    }

    /**
     * Tells whether a module that a file sees has a public type of a name, declared or exported by any of its files.
     *
     * @param context active query context
     * @param key file that asks
     * @param module module name of the other file as written
     * @param name normalized type name
     * @return whether the module is visible and has the type
     * @since 0.2.0
     */
    private static boolean exportsType(@NotNull final QueryContext context, @NotNull final FileKey key,
                                       @NotNull final String module, @NotNull final String name) {
        final ModuleName lookup = ModuleName.lookup(module);
        if (lookup == null) {
            return false;
        }
        final NameableQuantities.Module target = context.get(ModelQueries.NAMEABLE_QUANTITIES, key).module(lookup);
        if (target == null) {
            return false;
        }
        final QuantityDeclaration quantity = target.find(name);
        if (quantity != null && quantity.isPublic()) {
            return true;
        }
        for (final QuantityTypes file : target.files()) {
            if (context.get(ModelQueries.SCRIPT_TYPE_NAMES, new FileKey(key.load(), file.resource())).exported()
                    .contains(name)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Finds a type that the scripts of one file export.
     *
     * @param context active query context
     * @param file file that declares the type
     * @param name normalized type name
     * @return the type, or {@code null} when there is none or the scripts of the file do not run
     * @since 0.2.0
     */
    @Nullable
    private static XiniType exportedType(@NotNull final QueryContext context, @NotNull final FileKey file,
                                         @NotNull final String name) {
        if (!context.get(ModelQueries.SCRIPT_TYPE_NAMES, file).exported().contains(name)) {
            return null;
        }
        final TypeResolver resolver = context.inputOrNull(XiniModelQueries.TYPE_RESOLVER, file);
        return resolver == null ? null : resolver.resolve(name);
    }

    /**
     * Finds the file whose scripts declare the named type of an annotation.
     *
     * <p>A type written {@code module::Name} comes from the file of the module whose scripts export it, so that a
     * type that a part of a module of several files declares is read with that part's types. A bare name comes from
     * the file of the annotation, unless only another file of its own module exports it.
     *
     * @param context active query context
     * @param load load key
     * @param annotation annotated declaration
     * @param quantities quantity types that the file of the annotation can name
     * @return the declaring file, or {@code null} when the annotation names no type of scripts
     * @since 0.2.0
     */
    @Nullable
    static ResourceId scriptOrigin(@NotNull final QueryContext context, @NotNull final LoadKey load,
                                   @NotNull final Declaration annotation,
                                   @NotNull final NameableQuantities quantities) {
        TypeRef leaf = annotation.typeRef();
        if (leaf == null) {
            return null;
        }
        for (int depth = 0; depth < TypeRef.MAX_DEPTH && !leaf.arguments().isEmpty(); depth++) {
            leaf = leaf.arguments().getLast();
        }
        final String module = leaf.module();
        final String name = Normalizer.normalize(leaf.name(), Normalizer.Form.NFC);
        if (module != null) {
            final ModuleName lookup = ModuleName.lookup(module);
            final NameableQuantities.Module target = lookup == null ? null : quantities.module(lookup);
            if (target == null || target.find(leaf.name()) != null) {
                return null;
            }
            final ResourceId exporter = exporterOf(context, load, target.files(), name);
            return exporter == null ? target.resource() : exporter;
        }
        if (XiniType.builtIn(leaf.name()) != null || quantities.local(leaf.name()) != null) {
            return null;
        }
        if (quantities.siblings().isEmpty() || context.get(ModelQueries.SCRIPT_TYPE_NAMES,
                new FileKey(load, annotation.resource())).exported().contains(name)) {
            return annotation.resource();
        }
        final ResourceId exporter = exporterOf(context, load, quantities.siblings(), name);
        return exporter == null ? annotation.resource() : exporter;
    }

    /**
     * Finds the first of some files whose scripts export a type name.
     *
     * @param context active query context
     * @param load load key
     * @param files quantity tables of the files to ask, in order
     * @param name normalized type name
     * @return the exporting file, or {@code null} when none exports the name
     * @since 0.2.0
     */
    @Nullable
    private static ResourceId exporterOf(@NotNull final QueryContext context, @NotNull final LoadKey load,
                                         @NotNull final List<QuantityTypes> files, @NotNull final String name) {
        for (int index = 0; index < files.size(); index++) {
            if ((index & 255) == 0) {
                context.checkCancelled();
            }
            final ResourceId resource = files.get(index).resource();
            if (context.get(ModelQueries.SCRIPT_TYPE_NAMES, new FileKey(load, resource)).exported().contains(name)) {
                return resource;
            }
        }
        return null;
    }

    /**
     * Collects load-wide protective modifiers without reading entry values.
     *
     * @param context active query context
     * @param key load key
     * @return immutable load protection
     */
    @NotNull
    public static LoadProtection protection(@NotNull final QueryContext context, @NotNull final LoadKey key) {
        return ProtectionScan.scan(context, key);
    }

    /**
     * Reads declarations from one parsed graph document.
     *
     * @param context active query context
     * @param key file key
     * @return immutable file entries or the empty poison result
     */
    @NotNull
    public static FileEntries fileEntries(@NotNull final QueryContext context, @NotNull final FileKey key) {
        final XiniLoadOptions options = context.input(XiniModelQueries.LOAD_OPTIONS, key.load());
        final XiniDocument document = context.get(XiniModelQueries.DOCUMENT, key);
        final FileView view = document.view();
        if (document.image() == null || view == null) {
            return EntryAccess.entries(key, List.of(), List.of(), 0L, FileEntries.WalkTermination.COMPLETE);
        }
        final ActiveItems active = document.level() == XiniLevel.XINI
                ? context.get(XiniModelQueries.ACTIVE_ITEMS, key) : ActiveItems.unconditional(options.symbols());
        final XiniHeader header = context.get(XiniModelQueries.HEADER, key);
        if (!header.isVersionSupported()) {
            return EntryAccess.entries(key, List.of(), List.of(), 0L, FileEntries.WalkTermination.COMPLETE,
                    List.of(), false);
        }
        final List<ItemWalk.Step> steps = context.get(ItemWalk.STEPS, key);
        if (document.level() == XiniLevel.XINI) {
            ModifierChecks.items(context.diagnostics(), steps, context.cancellation(), MAX_FORWARDED);
        }
        final EffectiveScriptMode scripts = context.get(XiniModelQueries.SCRIPT_MODE, key);
        // the graph changes with every edit, the protection seldom, and entries of unchanged files depend on both
        final LoadProtection protection = context.get(ModelQueries.PROTECTION, key.load());
        final FileEntries entries = EntryReader.read(key, document, options, protection, context.diagnostics(),
                context.cancellation(), scripts.retainsScriptText(), scripts.runsScripts(),
                MessageMasking.masks(context, key.load()), active, steps, header.versionMinor(),
                () -> context.get(XiniModelQueries.ANNOTATION_NAMES, key),
                (module, name) -> exportsType(context, key, module, name));
        if (document.level() == XiniLevel.XINI && !scripts.runsScripts() && !isLibrary(document)) {
            // the entries say which values are secret, and the warning does not point into one
            final ScriptForms.Count forms = ScriptForms.count(
                    steps, document.text(), active, context.cancellation());
            if (forms.count() > 0) {
                HeaderReports.scriptsWillNotRun(context.diagnostics(), forms.shown(entries.maskedRanges()),
                        forms.count(), scripts.reason(), document);
            }
        }
        return entries;
    }

    /**
     * Indexes load-wide paths and their defining ranks.
     *
     * @param context active query context
     * @param key load key
     * @return immutable path index
     */
    @NotNull
    public static LoadPaths loadPaths(@NotNull final QueryContext context, @NotNull final LoadKey key) {
        return LayerMerge.paths(context, key);
    }

    /**
     * Resolves the type annotation that the public definitions of one path share.
     *
     * <p>An annotation of a {@code local} entry says nothing about the public key of the same path.
     *
     * @param context active query context
     * @param reference path and load key
     * @return undeclared, declared or invalid path-type result
     */
    @NotNull
    public static DeclaredType declaredType(@NotNull final QueryContext context, @NotNull final KeyRef reference) {
        final XiniSourceGraph graph = context.get(XiniModelQueries.SOURCE_GRAPH, reference.load());
        return annotatedType(context, reference.load(), reference.path(), graph,
                LayerMerge.definingRanks(context, reference, graph), false);
    }

    /**
     * Resolves the type annotation of the {@code local} entry of one path in one file.
     *
     * @param context active query context
     * @param reference file and path
     * @return undeclared, declared or invalid path-type result; undeclared for a file outside the load
     */
    @NotNull
    public static DeclaredType localDeclaredType(@NotNull final QueryContext context,
                                          @NotNull final LocalKeyRef reference) {
        final LoadKey load = reference.file().load();
        final XiniSourceGraph graph = context.get(XiniModelQueries.SOURCE_GRAPH, load);
        final int rank = graph.rank(reference.file().resource());
        return annotatedType(context, load, reference.path(), graph, rank < 0 ? new int[0] : new int[]{rank}, true);
    }

    /**
     * Resolves the first annotation among the definitions of one path and retains incompatible later sites.
     *
     * @param context active query context
     * @param load containing load
     * @param path key path
     * @param graph source graph of the load
     * @param ranks ascending ranks of the files to read
     * @param local whether the {@code local} definitions count, or the public ones
     * @return undeclared, declared or invalid path-type result
     */
    @NotNull
    private static DeclaredType annotatedType(@NotNull final QueryContext context, @NotNull final LoadKey load,
                                              @NotNull final XiniPath path, @NotNull final XiniSourceGraph graph,
                                              @NotNull final int[] ranks, final boolean local) {
        Declaration site = null;
        String siteFile = "";
        XiniType siteType = null;
        QuantityDeclaration siteQuantity = null;
        ResourceId siteOrigin = null;
        boolean siteRanked = false;
        ModuleTable modules = null;
        boolean invalid = false;
        final List<Declaration> dissenting = new ArrayList<>();
        int inspected = 0;
        int reports = 0;
        boolean reportLimit = false;
        for (final int rank : ranks) {
            final XiniDocument document = graph.documents().get(rank);
            final XiniFileImage image = document.image();
            if (image == null) {
                continue;
            }
            final FileKey file = new FileKey(load, image.resource());
            final TypeResolver supplied = context.inputOrNull(XiniModelQueries.TYPE_RESOLVER, file);
            final TypeResolver resolver = supplied == null ? TypeResolver.NONE : supplied;
            final FileEntries entries = context.get(XiniModelQueries.FILE_ENTRIES, file);
            final List<Declaration> declarations = new ArrayList<>(EntryAccess.chainFind(entries, path));
            for (final FileEntries.DeferredComposite deferred : EntryAccess.deferredFind(entries, path)) {
                declarations.add(deferred.temporaryDeclaration(file));
            }
            declarations.sort((left, right) -> Integer.compare(left.keySpan().start(), right.keySpan().start()));
            NameableQuantities quantities = null;
            final boolean ranked = context.get(XiniModelQueries.HEADER, file).versionMinor()
                    >= TypeAnnotations.RANKED_SINCE;
            final TypeAnnotations.ExportedTypes exported = (resource, name) ->
                    ranked ? exportedType(context, new FileKey(load, resource), name) : null;
            for (final Declaration declaration : declarations) {
                if ((inspected & 1_023) == 0) {
                    context.checkCancelled();
                }
                inspected++;
                if (!declaration.hasTypeAnnotation()
                        || declaration.effectiveModifiers().contains(XiniModifier.LOCAL) != local) {
                    continue;
                }
                if (quantities == null) {
                    quantities = context.get(ModelQueries.NAMEABLE_QUANTITIES, file);
                }
                final XiniType resolved;
                QuantityDeclaration resolvedQuantity = null;
                if (declaration.typeRef() == null) {
                    resolved = null;
                } else {
                    if (modules == null) {
                        modules = context.get(XiniModelQueries.MODULE_TABLE, load);
                    }
                    if (reports == MAX_FORWARDED && !reportLimit) {
                        ModelReports.limit(context.diagnostics(), declaration.typeSpan(), document.unit().name(),
                                MAX_FORWARDED, "diagnostics", null);
                        reportLimit = true;
                    }
                    final TypeAnnotations.Resolution resolution = TypeAnnotations.resolve(
                            declaration.typeRef(), Objects.requireNonNull(quantities, "quantities"), modules,
                            resolver, exported, Objects.requireNonNull(declaration.typeSpan(), "typeSpan"),
                            document.text(), context.diagnostics(), MAX_FORWARDED - reports);
                    reports += resolution.reports();
                    resolved = resolution.type();
                    resolvedQuantity = resolution.quantity();
                }
                if (site == null) {
                    site = declaration;
                    siteType = resolved;
                    siteQuantity = resolvedQuantity;
                    siteOrigin = scriptOrigin(context, load, declaration, quantities);
                    siteRanked = ranked;
                    siteFile = document.unit().name();
                    invalid = resolved == null;
                    continue;
                }
                // files of version 1.0 alone keep the comparison by name, so that they load as they did
                final ResourceId origin = ranked || siteRanked ? scriptOrigin(context, load, declaration, quantities)
                        : siteOrigin;
                if (invalid || resolved == null || !resolved.equals(siteType)
                        || !sameDeclaration(resolvedQuantity, siteQuantity) || !Objects.equals(origin, siteOrigin)) {
                    dissenting.add(declaration);
                    if (!invalid && resolved != null && !declaration.resource().equals(site.resource())) {
                        TypeReports.declaredTypeDiffers(context.diagnostics(), site,
                                Objects.requireNonNull(siteType, "siteType"), siteQuantity, declaration, resolved,
                                resolvedQuantity,
                                context.get(XiniModelQueries.ANNOTATION_NAMES, new FileKey(load, site.resource())),
                                context.get(XiniModelQueries.ANNOTATION_NAMES, file), siteFile, siteOrigin, origin);
                    }
                }
            }
        }
        if (site == null) {
            return EntryAccess.undeclared(path);
        }
        return invalid ? EntryAccess.invalid(path, site, dissenting)
                : EntryAccess.declared(path, Objects.requireNonNull(siteType, "siteType"),
                siteQuantity, site, dissenting);
    }

    /**
     * Tells whether two annotations name the same quantity declaration.
     *
     * <p>A quantity type is its declaration, identified by the declaring file and the name. Two declarations of equal
     * name, base type and units in different files are two types, which structural type equality cannot see.
     *
     * @param first declaration named by the first annotation, or {@code null}
     * @param second declaration named by the second annotation, or {@code null}
     * @return whether both are absent or both are the same declaration
     */
    private static boolean sameDeclaration(@Nullable final QuantityDeclaration first,
                                           @Nullable final QuantityDeclaration second) {
        if (first == null || second == null) {
            return first == second;
        }
        return first.resource().equals(second.resource()) && first.name().equals(second.name());
    }

    /**
     * Resolves active quoted override grants written by one file.
     *
     * @param context active query context
     * @param key granting file key
     * @return immutable successful target mapping
     */
    @NotNull
    public static FileGrants grants(@NotNull final QueryContext context, @NotNull final FileKey key) {
        return GrantsReader.read(context, key);
    }

    /**
     * Decides whether the targets of an {@code open} modifier permit one file.
     *
     * @param context active query context
     * @param key the written targets and the two files
     * @return whether the overriding file is permitted
     */
    @NotNull
    public static Boolean openPermits(@NotNull final QueryContext context, @NotNull final OpenPermit key) {
        return OverrideRules.permits(key.targets(), key.upper(),
                () -> context.get(XiniModelQueries.MODULE_TABLE, key.lower().load()),
                () -> context.get(ModelQueries.GRANTS, key.lower()));
    }

    /**
     * Collects one path's occurrences and reports duplicates within each file.
     *
     * @param context active query context
     * @param reference path and load key
     * @return declaration chain, empty when undefined
     */
    @NotNull
    public static DeclarationChain declarationChain(@NotNull final QueryContext context,
                                              @NotNull final KeyRef reference) {
        return LayerMerge.chain(context, reference);
    }

    /**
     * Judges a definition of the root file that is not written yet by the rules that judge the written ones.
     *
     * <p>The definitions that stand are those of the declaration chain in other files. Required declarations,
     * {@code override} with nothing below and {@code local} over a visible key are refused as they are when written.
     *
     * @param context active query context
     * @param probe the key and the modifiers of the definition
     * @return the answer
     * @since 0.2.0
     */
    @NotNull
    public static OverrideOutlook overrideOutlook(@NotNull final QueryContext context,
                                                  @NotNull final OverrideProbe probe) {
        final LoadKey load = probe.key().load();
        final XiniSourceGraph graph = context.get(XiniModelQueries.SOURCE_GRAPH, load);
        final ResourceId root = graph.rootResource();
        final DeclarationChain chain = context.get(XiniModelQueries.DECLARATION_CHAIN, probe.key());
        final Set<Declaration> refused = Collections.newSetFromMap(new IdentityHashMap<>());
        refused.addAll(chain.refused());
        final Map<ResourceId, List<Declaration>> below = new LinkedHashMap<>();
        for (final Declaration occurrence : chain.occurrences()) {
            if (!occurrence.resource().equals(root) && !refused.contains(occurrence)
                    && !occurrence.effectiveModifiers().contains(XiniModifier.LOCAL)) {
                below.computeIfAbsent(occurrence.resource(), ignored -> new ArrayList<>()).add(occurrence);
            }
        }
        final Set<XiniModifier> written = probe.written();
        if (below.isEmpty()) {
            return written.contains(XiniModifier.OVERRIDE) ? OverrideOutlook.REFUSED : OverrideOutlook.ACCEPTED;
        }
        if (written.contains(XiniModifier.LOCAL) || written.contains(XiniModifier.REQUIRED)
                || ModifierChecks.clashingAcrossDefinitions(written::contains, chain.modifiers()::contains) != null) {
            return OverrideOutlook.REFUSED;
        }
        final List<OverrideRules.Layer> standing = new ArrayList<>(below.size());
        for (final Map.Entry<ResourceId, List<Declaration>> file : below.entrySet()) {
            final Declaration representative = file.getValue().getLast();
            standing.add(new OverrideRules.Layer(standing.size(),
                    Objects.requireNonNull(graph.find(file.getKey()), "document"), file.getValue(), representative,
                    OverrideRules.Form.of(representative)));
        }
        final OverrideRules.Obstacles obstacles = OverrideRules.obstacles(standing, OverrideRules.Form.DATA,
                written.contains(XiniModifier.OVERRIDE), lower -> OverrideRules.permits(
                        lower.representative().effectiveModifiers().openTargets(), root,
                        () -> context.get(XiniModelQueries.MODULE_TABLE, load),
                        () -> context.get(ModelQueries.GRANTS,
                                new FileKey(load, lower.representative().resource()))),
                context.cancellation());
        if (obstacles.closed() != null || obstacles.targeted() != null) {
            return OverrideOutlook.REFUSED;
        }
        return obstacles.needsOverride() ? OverrideOutlook.NEEDS_OVERRIDE : OverrideOutlook.ACCEPTED;
    }

    /**
     * Resolves every admitted path and removes trees and source text from the result.
     *
     * @param context active query context
     * @param key load key
     * @return immutable loaded, failed or truncated snapshot
     */
    @NotNull
    public static XiniResolvedSnapshot snapshot(@NotNull final QueryContext context, @NotNull final LoadKey key) {
        final XiniSourceGraph graph = context.get(XiniModelQueries.SOURCE_GRAPH, key);
        final XiniDocument root = graph.root();
        if (root == null || root.image() == null) {
            return SnapshotAccess.snapshot(key, false, false, List.of(), List.of());
        }
        final List<XiniFile> files = new ArrayList<>(graph.size());
        final java.util.Map<de.splatgames.aether.nodes.source.ResourceId, LoadedXiniFile> filesByResource =
                new java.util.HashMap<>();
        for (int index = graph.documents().size() - 1; index >= 0; index--) {
            context.checkCancelled();
            final XiniDocument document = graph.documents().get(index);
            final XiniFileImage image = Objects.requireNonNull(document.image(), "loaded image");
            final FileKey fileKey = new FileKey(key, image.resource());
            final EffectiveScriptMode scripts = context.get(XiniModelQueries.SCRIPT_MODE, fileKey);
            final XiniHeader header = context.get(XiniModelQueries.HEADER, fileKey);
            final ModuleName module = header.moduleName();
            final de.splatgames.aether.xini.model.load.IncludeEdgeInfo entered = graph.enteredBy(image.resource());
            final List<XiniFile> includedFrom;
            if (entered == null) {
                includedFrom = List.of();
            } else {
                final LoadedXiniFile includer = Objects.requireNonNull(filesByResource.get(entered.includer()),
                        "includer descriptor");
                final List<XiniFile> chain = new ArrayList<>(includer.includedFrom().size() + 1);
                chain.add(includer);
                chain.addAll(includer.includedFrom());
                includedFrom = List.copyOf(chain);
            }
            final LoadedXiniFile descriptor = new LoadedXiniFile(image,
                    image.resource().equals(graph.rootResource()), document.level(), header.versionMinor(),
                    scripts.request(), scripts.effective(), module == null ? null : module.text(), includedFrom);
            files.add(descriptor);
            filesByResource.put(image.resource(), descriptor);
        }
        return LayerMerge.snapshot(context, key, files, filesByResource);
    }

    /**
     * Demands the complete snapshot so accumulated diagnostics cover the whole model.
     *
     * @param context active query context
     * @param key load key
     * @return always {@link Boolean#TRUE}
     */
    @NotNull
    public static Boolean modelCheck(@NotNull final QueryContext context, @NotNull final LoadKey key) {
        context.get(XiniModelQueries.SNAPSHOT, key);
        final XiniSourceGraph graph = context.get(XiniModelQueries.SOURCE_GRAPH, key);
        for (int index = 0; index < graph.documents().size(); index++) {
            if ((index & 1_023) == 0) {
                context.checkCancelled();
            }
            final XiniFileImage image = graph.documents().get(index).image();
            if (image != null) {
                context.get(XiniModelQueries.QUANTITY_TYPES, new FileKey(key, image.resource()));
            }
        }
        context.get(XiniModelQueries.MODULE_TABLE, key);
        for (int rank = 0; rank < graph.documents().size(); rank++) {
            if ((rank & 1_023) == 0) {
                context.checkCancelled();
            }
            final XiniFileImage image = graph.documents().get(rank).image();
            if (image != null && graph.documents().get(rank).level() == XiniLevel.XINI) {
                UntypedUnitLints.check(context, new FileKey(key, image.resource()));
            }
        }
        for (int rank = 0; rank < graph.documents().size(); rank++) {
            if ((rank & 1_023) == 0) {
                context.checkCancelled();
            }
            final XiniFileImage image = graph.documents().get(rank).image();
            if (image == null) {
                continue;
            }
            final FileKey file = new FileKey(key, image.resource());
            final FileEntries entries = context.get(XiniModelQueries.FILE_ENTRIES, file);
            if (GrantsReader.hasQuotedTarget(context, entries)) {
                context.get(ModelQueries.GRANTS, file);
            }
        }
        return Boolean.TRUE;
    }
    /**
     * Reports whether a document is a module of the standard library. A warning about the script mode of such a file
     * is not reported: the user cannot act on it, and its place is a text that the user does not have. A call into a
     * module that may not run stays an error of the calling file.
     *
     * @param document the document
     * @return {@code true} for a document of the standard library
     * @since 0.2.0
     */
    private static boolean isLibrary(@NotNull final XiniDocument document) {
        final XiniFileImage image = document.image();
        return image != null && image.origin() == OriginKind.LIBRARY;
    }
}
