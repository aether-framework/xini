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

package de.splatgames.aether.xini.script.name;

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.NameSuggestions;
import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.analysis.scope.Scope;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.script.name.internal.NameAccess;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Resolves script declarations through immutable per-file scope chains.
 *
 * <p>Each analysed file owns a frozen prelude, import, and file scope. File declarations shadow imports, imports shadow
 * the currently empty prelude, and imports are never re-exported. Qualified lookup uses a precomputed map containing
 * only module declarations visible from the requesting file.
 *
 * <h2>Equality</h2>
 * Framework scopes have identity equality and are derived state. Equality and hashing therefore use the declaration,
 * import, span, export, and module maps from which the scopes were built.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Every retained framework scope is frozen before publication.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class ScriptScopes {

    static {
        NameAccess.register(new Calls());
    }
    /**
     * Maximum source-order candidates ranked for one missing-name suggestion.
     *
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public static final int MAX_SUGGESTION_CANDIDATES = NameAccess.SUGGESTION_CANDIDATES;
    /**
     * Shared empty result.
     */
    @NotNull private static final ScriptScopes EMPTY = new ScriptScopes(List.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
    /**
     * Analysed files in source-graph post-order.
     */
    @NotNull private final List<ResourceId> analysedFiles;
    /**
     * Own symbols and accepted items by file, in declaration order.
     */
    @NotNull private final Map<ResourceId, List<XiniSymbol>> declarations;
    /**
     * Accepted import bindings by file, in source order.
     */
    @NotNull private final Map<ResourceId, List<XiniSymbol.Import>> imports;
    /**
     * Declaration name spans.
     */
    @NotNull private final Map<XiniSymbol, Span> spans;
    /**
     * Public exports by file, in source order.
     */
    @NotNull private final Map<ResourceId, List<XiniSymbol>> exports;
    /**
     * Files of each module of several files by the file that stands for the module, which comes first.
     *
     * @since 0.2.0
     */
    @NotNull private final Map<ResourceId, List<ResourceId>> moduleFiles;
    /**
     * The file that stands for the module, by every file of a module of several files.
     *
     * @since 0.2.0
     */
    @NotNull private final Map<ResourceId, ResourceId> doors;
    /**
     * Public exports by the file that stands for a module: those of all its files for a module of several files.
     *
     * @since 0.2.0
     */
    @NotNull private final Map<ResourceId, List<XiniSymbol>> moduleExports;
    /**
     * Visible unique module targets by viewer and module name.
     */
    @NotNull private final Map<ResourceId, Map<ModuleName, ResourceId>> modules;
    /**
     * Members of the library module {@code xini.prelude} by file and the local name that an import gives them.
     *
     * @since 0.2.0
     */
    @NotNull private final Map<ResourceId, Map<String, String>> preludeImports;
    /**
     * Minor version of the language by file; a file that is missing has version 0.
     *
     * @since 0.2.0
     */
    @NotNull private final Map<ResourceId, Integer> minors;
    /**
     * Local names by file that an import was to give and that no import gives, because it was rejected.
     *
     * @since 0.2.0
     */
    @NotNull private final Map<ResourceId, Set<String>> rejectedImports;
    /**
     * Item declarations by the file that stands for a module, name, and namespace for qualified lookup; those of all
     * its files for a module of several files.
     */
    @NotNull private final Map<ResourceId, Map<QualifiedName, XiniSymbol.Item>> declarationIndex;
    /**
     * Exported item declarations by file, name, and namespace for qualified lookup.
     */
    @NotNull private final Map<ResourceId, Map<QualifiedName, XiniSymbol.Item>> exportIndex;
    /**
     * Export candidates by file and namespace for qualified-name suggestions.
     */
    @NotNull private final Map<ResourceId, Map<XiniNamespace, List<XiniSymbol>>> exportCandidates;
    /**
     * Names arranged for spelling searches, built when a name first fails; no part of the value.
     *
     * @since 0.2.0
     */
    @NotNull private final Map<WindowKey, NameWindow> windows = new ConcurrentHashMap<>();
    /**
     * Enums of a file, listed when a name first fails; no part of the value.
     *
     * @since 0.2.0
     */
    @NotNull private final Map<ResourceId, List<XiniSymbol.Item>> enums = new ConcurrentHashMap<>();
    /**
     * Derived final scope in each file's chain.
     */
    @NotNull private final Map<ResourceId, Scope<XiniSymbol>> scopes;

    /**
     * Copies stable data and builds all frozen scope chains.
     *
     * @param analysedFiles analysed files in graph post-order
     * @param declarations own symbols and accepted items by file
     * @param imports accepted import bindings by file
     * @param spans name spans by symbol
     * @param exports public accepted declarations by file
     * @param modules unique visible module targets by viewer
     * @param preludeImports members of {@code xini.prelude} by file and local name
     * @param minors minor version of the language by file
     * @param rejectedImports local names by file that a rejected import was to give
     * @param moduleFiles files of each module of several files by the file that stands for it, which comes first
     * @throws NullPointerException if a collection, key, value, or nested element is {@code null}
     */
    private ScriptScopes(@NotNull final List<ResourceId> analysedFiles,
                         @NotNull final Map<ResourceId, List<XiniSymbol>> declarations,
                         @NotNull final Map<ResourceId, List<XiniSymbol.Import>> imports,
                         @NotNull final Map<XiniSymbol, Span> spans,
                         @NotNull final Map<ResourceId, List<XiniSymbol>> exports,
                         @NotNull final Map<ResourceId, Map<ModuleName, ResourceId>> modules,
                         @NotNull final Map<ResourceId, Map<String, String>> preludeImports,
                         @NotNull final Map<ResourceId, Integer> minors,
                         @NotNull final Map<ResourceId, Set<String>> rejectedImports,
                         @NotNull final Map<ResourceId, List<ResourceId>> moduleFiles) {
        this.analysedFiles = List.copyOf(Objects.requireNonNull(analysedFiles, "analysedFiles"));
        this.declarations = copyListMap(declarations, "declarations");
        this.imports = copyListMap(imports, "imports");
        this.spans = copyMap(spans, "spans");
        this.exports = copyListMap(exports, "exports");
        this.modules = copyNestedMap(modules, "modules");
        this.preludeImports = copyNestedMap(preludeImports, "preludeImports");
        this.minors = copyMap(minors, "minors");
        final Map<ResourceId, Set<String>> rejected = new LinkedHashMap<>();
        copyMap(rejectedImports, "rejectedImports").forEach((file, names) -> rejected.put(file, Set.copyOf(names)));
        this.rejectedImports = Collections.unmodifiableMap(rejected);
        this.moduleFiles = copyListMap(moduleFiles, "moduleFiles");
        final Map<ResourceId, ResourceId> doorsByFile = new LinkedHashMap<>();
        this.moduleFiles.forEach((door, files) -> files.forEach(file -> doorsByFile.put(file, door)));
        this.doors = Collections.unmodifiableMap(doorsByFile);
        this.moduleExports = united(this.exports, this.moduleFiles);
        this.declarationIndex = itemIndex(united(this.declarations, this.moduleFiles));
        this.exportIndex = itemIndex(this.moduleExports);
        this.exportCandidates = exportCandidates(this.moduleExports);
        final Map<ResourceId, Scope<XiniSymbol>> builtScopes = new LinkedHashMap<>();
        final Scope<XiniSymbol> prelude = Scope.<XiniSymbol>root().freeze();
        for (final ResourceId file : this.analysedFiles) {
            final Scope<XiniSymbol> importScope = this.siblingScope(prelude, file).child();
            for (final XiniSymbol.Import binding : this.imports.getOrDefault(file, List.of())) {
                importScope.declare(binding);
            }
            importScope.freeze();
            final Scope<XiniSymbol> fileScope = importScope.child();
            for (final XiniSymbol declaration : this.declarations.getOrDefault(file, List.of())) {
                fileScope.declare(declaration);
            }
            builtScopes.put(file, fileScope.freeze());
        }
        this.scopes = Collections.unmodifiableMap(builtScopes);
    }

    /**
     * Builds the scope that holds the items of the other files of the module of a file, below its imports.
     *
     * <p>An import of the file therefore hides an item of another file of its module, and a declaration of the file
     * hides both. The functions that a file declares for the host stay its own.
     *
     * @param prelude the shared frozen root scope
     * @param file the file
     * @return the frozen scope of the other files, or {@code prelude} for a file of a module of one file
     * @since 0.2.0
     */
    @NotNull
    private Scope<XiniSymbol> siblingScope(@NotNull final Scope<XiniSymbol> prelude, @NotNull final ResourceId file) {
        final ResourceId door = this.doors.get(file);
        if (door == null) {
            return prelude;
        }
        final Scope<XiniSymbol> siblings = prelude.child();
        for (final ResourceId sibling : this.moduleFiles.getOrDefault(door, List.of())) {
            if (sibling.equals(file)) {
                continue;
            }
            for (final XiniSymbol declaration : this.declarations.getOrDefault(sibling, List.of())) {
                if (declaration instanceof final XiniSymbol.Item item && item.namespace() != XiniNamespace.EXTERN) {
                    siblings.declare(item);
                }
            }
        }
        return siblings.freeze();
    }

    /**
     * Joins the symbols of the files of each module of several files under the file that stands for it.
     *
     * @param source symbols by file
     * @param moduleFiles files of each module of several files
     * @return immutable symbols by file, where the file that stands for a module of several files has those of all
     *         its files in module order
     * @since 0.2.0
     */
    @NotNull
    private static Map<ResourceId, List<XiniSymbol>> united(
            @NotNull final Map<ResourceId, List<XiniSymbol>> source,
            @NotNull final Map<ResourceId, List<ResourceId>> moduleFiles) {
        if (moduleFiles.isEmpty()) {
            return source;
        }
        final Map<ResourceId, List<XiniSymbol>> result = new LinkedHashMap<>(source);
        moduleFiles.forEach((door, files) -> {
            final List<XiniSymbol> joined = new ArrayList<>();
            files.forEach(file -> joined.addAll(source.getOrDefault(file, List.of())));
            result.put(door, List.copyOf(joined));
        });
        return Collections.unmodifiableMap(result);
    }

    /**
     * Returns an empty scope result.
     *
     * @return shared immutable empty result
     */
    @NotNull
    public static ScriptScopes empty() {
        return EMPTY;
    }

    /**
     * Creates scope data from analysis-owned declarations and routing maps.
     *
     * <p>This factory is public only for the query implementation. Callers normally obtain an instance from
     * {@link de.splatgames.aether.xini.script.XiniScriptQueries#SCOPES}.
     *
     * @param analysedFiles analysed files in graph post-order
     * @param declarations own symbols and accepted items by file, and the quantity items of files without scripts
     * @param imports accepted import bindings by file
     * @param spans name spans by symbol
     * @param exports public accepted declarations by file, quantity items included
     * @param modules unique visible module targets by viewer
     * @return immutable scope result
     * @throws NullPointerException if a collection, key, value, or nested element is {@code null}
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    @NotNull
    public static ScriptScopes create(@NotNull final List<ResourceId> analysedFiles,
                                      @NotNull final Map<ResourceId, List<XiniSymbol>> declarations,
                                      @NotNull final Map<ResourceId, List<XiniSymbol.Import>> imports,
                                      @NotNull final Map<XiniSymbol, Span> spans,
                                      @NotNull final Map<ResourceId, List<XiniSymbol>> exports,
                                      @NotNull final Map<ResourceId, Map<ModuleName, ResourceId>> modules) {
        return create(analysedFiles, declarations, imports, spans, exports, modules, Map.of(), Map.of(), Map.of());
    }

    /**
     * Creates scope data that also knows the imports from the library and the versions of the files.
     *
     * <p>This factory is public only for the query implementation, like the one without the last three maps.
     *
     * @param analysedFiles analysed files in graph post-order
     * @param declarations own symbols and accepted items by file, and the quantity items of files without scripts
     * @param imports accepted import bindings by file
     * @param spans name spans by symbol
     * @param exports public accepted declarations by file, quantity items included
     * @param modules unique visible module targets by viewer
     * @param preludeImports members of {@code xini.prelude} by file and the local name that an import gives them
     * @param minors minor version of the language by file
     * @param rejectedImports local names by file that a rejected import was to give
     * @return immutable scope result
     * @throws NullPointerException if a collection, key, value, or nested element is {@code null}
     * @since 0.2.0
     */
    @NotNull
    static ScriptScopes create(@NotNull final List<ResourceId> analysedFiles,
                                      @NotNull final Map<ResourceId, List<XiniSymbol>> declarations,
                                      @NotNull final Map<ResourceId, List<XiniSymbol.Import>> imports,
                                      @NotNull final Map<XiniSymbol, Span> spans,
                                      @NotNull final Map<ResourceId, List<XiniSymbol>> exports,
                                      @NotNull final Map<ResourceId, Map<ModuleName, ResourceId>> modules,
                                      @NotNull final Map<ResourceId, Map<String, String>> preludeImports,
                                      @NotNull final Map<ResourceId, Integer> minors,
                                      @NotNull final Map<ResourceId, Set<String>> rejectedImports) {
        return create(analysedFiles, declarations, imports, spans, exports, modules, preludeImports, minors,
                rejectedImports, Map.of());
    }

    /**
     * Creates scope data that also knows the modules of several files.
     *
     * <p>This factory is public only for the query implementation, like the others. The files of one module see the
     * items of each other without a qualifier, private ones included, and another module names the public items of
     * all of them through the module's name.
     *
     * @param analysedFiles analysed files in graph post-order
     * @param declarations own symbols and accepted items by file, and the quantity items of files without scripts
     * @param imports accepted import bindings by file
     * @param spans name spans by symbol
     * @param exports public accepted declarations by file, quantity items included
     * @param modules visible module targets by viewer, the file that stands for each module
     * @param preludeImports members of {@code xini.prelude} by file and the local name that an import gives them
     * @param minors minor version of the language by file
     * @param rejectedImports local names by file that a rejected import was to give
     * @param moduleFiles files of each module of several files by the file that stands for it, which comes first
     * @return immutable scope result
     * @throws NullPointerException if a collection, key, value, or nested element is {@code null}
     * @since 0.2.0
     */
    @NotNull
    static ScriptScopes create(@NotNull final List<ResourceId> analysedFiles,
                                      @NotNull final Map<ResourceId, List<XiniSymbol>> declarations,
                                      @NotNull final Map<ResourceId, List<XiniSymbol.Import>> imports,
                                      @NotNull final Map<XiniSymbol, Span> spans,
                                      @NotNull final Map<ResourceId, List<XiniSymbol>> exports,
                                      @NotNull final Map<ResourceId, Map<ModuleName, ResourceId>> modules,
                                      @NotNull final Map<ResourceId, Map<String, String>> preludeImports,
                                      @NotNull final Map<ResourceId, Integer> minors,
                                      @NotNull final Map<ResourceId, Set<String>> rejectedImports,
                                      @NotNull final Map<ResourceId, List<ResourceId>> moduleFiles) {
        return new ScriptScopes(analysedFiles, declarations, imports, spans, exports, modules, preludeImports, minors,
                rejectedImports, moduleFiles);
    }

    /**
     * Returns analysed files in source-graph post-order.
     *
     * @return immutable file list
     */
    @NotNull
    @Unmodifiable
    public List<ResourceId> analysedFiles() {
        return this.analysedFiles;
    }

    /**
     * Returns the frozen final scope of an analysed file.
     *
     * @param file file identity
     * @return file scope, or {@code null} when the file was not analysed
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @Nullable
    public Scope<XiniSymbol> fileScope(@NotNull final ResourceId file) {
        return this.scopes.get(Objects.requireNonNull(file, "file"));
    }

    /**
     * Resolves one unqualified name through the file, import, and prelude tiers.
     *
     * @param file requesting file
     * @param name source spelling; dotted symbol names remain exact and other names are normalized to NFC
     * @param namespace requested namespace
     * @return complete framework resolution and the tier that answered it
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Lookup resolve(@NotNull final ResourceId file, @NotNull final String name,
                          @NotNull final XiniNamespace namespace) {
        Objects.requireNonNull(file, "file");
        final Name normalized = normalizedName(name);
        Objects.requireNonNull(namespace, "namespace");
        final Scope<XiniSymbol> scope = this.scopes.get(file);
        if (scope == null) {
            return new Lookup(new Resolution.NotFound<>(normalized, List.of()), null);
        }
        final Resolution<XiniSymbol> resolution = scope.resolve(normalized, namespace);
        return new Lookup(resolution, edgeOf(resolution));
    }

    /**
     * Finds the member of the library module {@code xini.prelude} that an import of a file gives a local name.
     *
     * <p>A declaration of the file with the same name has the higher rank, and {@link #resolve} finds it. An import
     * beside such a declaration is an error and gives no name.
     *
     * @param file requesting file
     * @param local source spelling of the local name, normalized to NFC
     * @return name of the member, or {@code null} when no import from the library gives the name
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @Nullable
    public String preludeImport(@NotNull final ResourceId file, @NotNull final String local) {
        Objects.requireNonNull(file, "file");
        final String normalized = ScriptIdentifiers.normalize(Objects.requireNonNull(local, "local"));
        return this.preludeImports.getOrDefault(file, Map.of()).get(normalized);
    }

    /**
     * Returns the minor version of the language that a file uses.
     *
     * @param file file identity
     * @return the minor version, 0 for a file that this result does not know
     * @throws NullPointerException if {@code file} is {@code null}
     * @since 0.2.0
     */
    public int minor(@NotNull final ResourceId file) {
        return this.minors.getOrDefault(Objects.requireNonNull(file, "file"), 0);
    }

    /**
     * Finds the symbols of a file whose names can be what a wrong name stands for.
     *
     * <p>Public only for the type checker. The names of the file are arranged once, so a search does not get slower
     * with the number of declarations.
     *
     * @param file file identity
     * @param namespace the namespace of the wrong name
     * @param name the wrong name, normalized to NFC
     * @return at most {@value #MAX_SUGGESTION_CANDIDATES} visible symbols in the order of the scope; empty for a file
     *         without one
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable List<XiniSymbol> spelledLike(@NotNull final ResourceId file,
                                                      @NotNull final XiniNamespace namespace,
                                                      @NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return this.windows.computeIfAbsent(new WindowKey(file, namespace, false), key -> {
            final Scope<XiniSymbol> scope = this.scopes.get(key.file());
            return new NameWindow(scope == null ? List.of() : List.copyOf(scope.visible(key.namespace())));
        }).near(name);
    }

    /**
     * Finds the exports of a file whose names can be what a wrong name stands for.
     *
     * <p>Public only for the type checker.
     *
     * @param target the exporting file
     * @param namespace the namespace of the wrong name
     * @param name the wrong name, normalized to NFC
     * @return at most {@value #MAX_SUGGESTION_CANDIDATES} exports in source order
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable List<XiniSymbol> exportsSpelledLike(@NotNull final ResourceId target,
                                                             @NotNull final XiniNamespace namespace,
                                                             @NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return this.windows.computeIfAbsent(new WindowKey(target, namespace, true),
                key -> new NameWindow(this.moduleExports.getOrDefault(key.file(), List.of()).stream()
                        .filter(symbol -> symbol.namespace().equals(key.namespace())).toList())).near(name);
    }

    /**
     * Lists the enums that a file declares or imports.
     *
     * <p>Public only for the type checker, which looks for the enum of an unqualified variant.
     *
     * @param file file identity
     * @return the enums in the order of the declarations, at most {@value #MAX_SUGGESTION_CANDIDATES}
     * @throws NullPointerException if {@code file} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable List<XiniSymbol.Item> enums(@NotNull final ResourceId file) {
        return this.enums.computeIfAbsent(Objects.requireNonNull(file, "file"), key -> {
            final Scope<XiniSymbol> scope = this.scopes.get(key);
            return scope == null ? List.of() : scope.declarations().stream()
                    .map(symbol -> symbol instanceof final XiniSymbol.Import binding ? binding.target() : symbol)
                    .flatMap(symbol -> symbol instanceof final XiniSymbol.Item item && item.kind() == ItemKind.ENUM
                            ? Stream.of(item) : Stream.empty())
                    .limit(MAX_SUGGESTION_CANDIDATES).toList();
        });
    }

    /**
     * Reports whether an import of a file was to give a local name and was rejected.
     *
     * @param file file identity
     * @param local source spelling of the local name, normalized to NFC
     * @return whether the name is missing because of an import with an error of its own
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    boolean isRejectedImport(@NotNull final ResourceId file, @NotNull final String local) {
        return this.rejectedImports.getOrDefault(Objects.requireNonNull(file, "file"), Set.of())
                .contains(ScriptIdentifiers.normalize(Objects.requireNonNull(local, "local")));
    }

    /**
     * Finds a unique module visible from one file.
     *
     * @param viewer requesting file
     * @param module requested module name
     * @return target file, or {@code null} when absent, duplicated, or invisible
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public ResourceId module(@NotNull final ResourceId viewer, @NotNull final ModuleName module) {
        Objects.requireNonNull(viewer, "viewer");
        Objects.requireNonNull(module, "module");
        return this.modules.getOrDefault(viewer, Map.of()).get(module);
    }

    /**
     * Returns the files of the module that one file belongs to.
     *
     * <p>Public only for the query implementation, which looks for the methods of a type in every file of its module.
     *
     * @param file a file of the load
     * @return the files of its module of several files, the file that stands for it first; the file alone otherwise
     * @throws NullPointerException if {@code file} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable List<ResourceId> moduleFiles(@NotNull final ResourceId file) {
        final ResourceId door = this.doors.get(Objects.requireNonNull(file, "file"));
        return door == null ? List.of(file) : this.moduleFiles.getOrDefault(door, List.of(file));
    }

    /**
     * Finds the struct or enum that an {@code impl} block of a file names.
     *
     * <p>Public only for the query implementation. The block may name a type of its own file or of another file of its
     * module, directly or through an import of its own module; a type of another module is no target.
     *
     * @param file the file of the block
     * @param name the name that the block writes
     * @return the type, or {@code null} when the name finds no struct or enum of the module
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @Nullable
    public XiniSymbol.Item implTarget(@NotNull final ResourceId file, @NotNull final String name) {
        final Resolution<XiniSymbol> resolution = this.resolve(file, name, XiniNamespace.TYPE).resolution();
        if (!(resolution instanceof final Resolution.Found<XiniSymbol> found)) {
            return null;
        }
        final XiniSymbol.Item item = switch (found.symbol()) {
            case final XiniSymbol.Item declared -> declared;
            case final XiniSymbol.Import binding -> binding.target();
            case final XiniSymbol.Constant ignored -> null;
        };
        if (item != null && (item.kind() == ItemKind.STRUCT || item.kind() == ItemKind.ENUM)
                && this.moduleFiles(file).contains(item.file())) {
            return item;
        }
        return null;
    }

    /**
     * Lists the unique modules visible from one file.
     *
     * <p>Public only for the type checker, which suggests an import from these modules.
     *
     * @param viewer requesting file
     * @return module names and their files, unmodifiable; empty when the file sees no module
     * @throws NullPointerException if {@code viewer} is {@code null}
     */
    @NotNull
    public @Unmodifiable Map<ModuleName, ResourceId> visibleModules(@NotNull final ResourceId viewer) {
        Objects.requireNonNull(viewer, "viewer");
        return this.modules.getOrDefault(viewer, Map.of());
    }

    /**
     * Reports whether a requested visible module is eligible for script analysis.
     *
     * @param viewer requesting file
     * @param module requested module name
     * @return whether the unique target exists and was analysed
     * @throws NullPointerException if an argument is {@code null}
     */
    public boolean moduleAnalysed(@NotNull final ResourceId viewer, @NotNull final ModuleName module) {
        final ResourceId target = this.module(viewer, module);
        return target != null && this.isAnalysedModule(target);
    }

    /**
     * Reports whether a file that stands for a module, or another file of its module, was analysed.
     *
     * @param target the file that stands for the module
     * @return whether the scripts of one of its files were analysed
     * @since 0.2.0
     */
    private boolean isAnalysedModule(@NotNull final ResourceId target) {
        if (this.scopes.containsKey(target)) {
            return true;
        }
        for (final ResourceId file : this.moduleFiles.getOrDefault(target, List.of())) {
            if (this.scopes.containsKey(file)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Resolves one exported name from a visible module.
     *
     * <p>A file that names its own module finds its private items too, since they are private to the module itself.
     *
     * <p>A missing result ranks at most {@value #MAX_SUGGESTION_CANDIDATES} source-order exports of its namespace. A
     * file whose scripts are not analysed answers for its quantity items, which exist in every permission mode.
     *
     * @param viewer requesting file
     * @param module requested module name
     * @param name source spelling to normalize to NFC
     * @param namespace requested namespace
     * @return qualified lookup outcome
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Lookup resolveQualified(@NotNull final ResourceId viewer, @NotNull final ModuleName module,
                                   @NotNull final String name, @NotNull final XiniNamespace namespace) {
        return this.resolveQualified(viewer, module, name, namespace, true);
    }

    /**
     * Resolves one exported name without calculating suggestions for a missing result.
     *
     * <p>Internal callers use this form when they discard suggestions while checking a different namespace or
     * extracting a declaration identity.
     *
     * @param viewer requesting file
     * @param module requested module name
     * @param name source spelling to normalize to NFC
     * @param namespace requested namespace
     * @return qualified lookup outcome without missing-name suggestions
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Lookup resolveQualifiedWithoutSuggestions(@NotNull final ResourceId viewer, @NotNull final ModuleName module,
                                                     @NotNull final String name,
                                                     @NotNull final XiniNamespace namespace) {
        return this.resolveQualified(viewer, module, name, namespace, false);
    }

    /**
     * Resolves a qualified name with an optional bounded suggestion ranking.
     *
     * @param viewer requesting file
     * @param module requested module name
     * @param name source spelling to normalize to NFC
     * @param namespace requested namespace
     * @param includeSuggestions whether a missing result ranks export candidates
     * @return qualified lookup outcome
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    private Lookup resolveQualified(@NotNull final ResourceId viewer, @NotNull final ModuleName module,
                                    @NotNull final String name, @NotNull final XiniNamespace namespace,
                                    final boolean includeSuggestions) {
        final Name normalized = normalizedName(name);
        Objects.requireNonNull(namespace, "namespace");
        final ResourceId target = this.module(viewer, module);
        if (target == null || (!this.isAnalysedModule(target)
                && this.declarationIndex.getOrDefault(target, Map.of()).isEmpty())) {
            return new Lookup(new Resolution.NotFound<>(normalized, List.of()), null);
        }
        final QualifiedName qualified = new QualifiedName(normalized, namespace);
        final XiniSymbol.Item exported = this.exportIndex.getOrDefault(target, Map.of()).get(qualified);
        if (exported != null) {
            return new Lookup(new Resolution.Found<>(exported), XiniEdge.MODULE);
        }
        final XiniSymbol.Item privateMatch = this.declarationIndex.getOrDefault(target, Map.of()).get(qualified);
        if (privateMatch != null && (target.equals(viewer) || target.equals(this.doors.get(viewer)))) {
            // a file may name the private items of its own module through the module's name
            return new Lookup(new Resolution.Found<>(privateMatch), XiniEdge.MODULE);
        }
        if (privateMatch != null) {
            return new Lookup(new Resolution.Inaccessible<>(privateMatch, "private to " + module), XiniEdge.MODULE);
        }
        final List<XiniSymbol> eligible = this.exportCandidates.getOrDefault(target, Map.of())
                .getOrDefault(namespace, List.of());
        final List<XiniSymbol> suggestions = includeSuggestions ? NameSuggestions.rank(normalized, eligible)
                : List.of();
        return new Lookup(new Resolution.NotFound<>(normalized, suggestions), XiniEdge.MODULE);
    }

    /**
     * Returns the name span associated with a declaration or import binding.
     *
     * @param symbol symbol to inspect
     * @return name span, or {@code null} when the symbol is not part of this result
     * @throws NullPointerException if {@code symbol} is {@code null}
     */
    @Nullable
    public Span spanOf(@NotNull final XiniSymbol symbol) {
        return this.spans.get(Objects.requireNonNull(symbol, "symbol"));
    }

    /**
     * Returns public accepted declarations of one file in source order.
     *
     * <p>For the file that stands for a module of several files, which is the file that {@link #module} answers, they
     * are those of all files of the module in module order.
     *
     * @param file file identity
     * @return immutable export list
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<XiniSymbol> exports(@NotNull final ResourceId file) {
        return this.moduleExports.getOrDefault(Objects.requireNonNull(file, "file"), List.of());
    }

    /**
     * Compares stable declarations and routing data, excluding identity-based scopes.
     *
     * @param other candidate value
     * @return whether both results describe the same resolution world
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ScriptScopes that
                && this.analysedFiles.equals(that.analysedFiles) && this.declarations.equals(that.declarations)
                && this.imports.equals(that.imports) && this.spans.equals(that.spans)
                && this.exports.equals(that.exports) && this.modules.equals(that.modules)
                && this.preludeImports.equals(that.preludeImports) && this.minors.equals(that.minors)
                && this.rejectedImports.equals(that.rejectedImports) && this.moduleFiles.equals(that.moduleFiles));
    }

    /**
     * Returns a deterministic structural hash of stable declaration data.
     *
     * @return complete content hash
     */
    @Override
    public int hashCode() {
        int result = this.analysedFiles.hashCode();
        result = 31 * result + this.declarations.hashCode();
        result = 31 * result + this.imports.hashCode();
        result = 31 * result + this.spans.hashCode();
        result = 31 * result + this.exports.hashCode();
        // the imports from the library, the versions and the rejected imports are rarely all that differs, so only
        // equals compares them
        return 31 * result + this.modules.hashCode();
    }

    /**
     * Returns a bounded summary without declaration names or values.
     *
     * @return analysed-file and export counts
     */
    @NotNull
    @Override
    public String toString() {
        int exportCount = 0;
        for (final List<XiniSymbol> fileExports : this.exports.values()) {
            exportCount += fileExports.size();
        }
        return "ScriptScopes[" + this.analysedFiles.size() + " files, " + exportCount + " exports]";
    }

    /**
     * Normalizes a script item spelling while preserving dotted ASCII conditional-symbol names.
     *
     * @param name source spelling
     * @return framework name used for lookup
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    private static Name normalizedName(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return Name.of(name.indexOf('.') >= 0 ? name : ScriptIdentifiers.normalize(name));
    }

    /**
     * Identifies the scope tier represented by a resolution result.
     *
     * @param resolution framework resolution
     * @return lookup edge, or {@code null} for a missing name
     */
    @Nullable
    private static XiniEdge edgeOf(@NotNull final Resolution<XiniSymbol> resolution) {
        if (resolution instanceof final Resolution.Found<XiniSymbol> found) {
            return found.symbol() instanceof XiniSymbol.Import ? XiniEdge.IMPORT : XiniEdge.FILE;
        }
        if (resolution instanceof final Resolution.Inaccessible<XiniSymbol> inaccessible) {
            return inaccessible.symbol() instanceof XiniSymbol.Import ? XiniEdge.IMPORT : XiniEdge.FILE;
        }
        return null;
    }

    /**
     * Indexes item declarations by their file-qualified script names.
     *
     * @param source source symbols by file
     * @return immutable item index
     */
    @NotNull
    private static Map<ResourceId, Map<QualifiedName, XiniSymbol.Item>> itemIndex(
            @NotNull final Map<ResourceId, List<XiniSymbol>> source) {
        final Map<ResourceId, Map<QualifiedName, XiniSymbol.Item>> result = new LinkedHashMap<>();
        for (final Map.Entry<ResourceId, List<XiniSymbol>> entry : source.entrySet()) {
            final Map<QualifiedName, XiniSymbol.Item> items = new LinkedHashMap<>();
            for (final XiniSymbol symbol : entry.getValue()) {
                if (symbol instanceof final XiniSymbol.Item item) {
                    items.putIfAbsent(new QualifiedName(item.name(), item.namespace()), item);
                }
            }
            result.put(entry.getKey(), Collections.unmodifiableMap(items));
        }
        return Collections.unmodifiableMap(result);
    }

    /**
     * Groups export candidates by namespace for qualified-name suggestions.
     *
     * @param source exported symbols by file
     * @return immutable candidates by file and namespace
     */
    @NotNull
    private static Map<ResourceId, Map<XiniNamespace, List<XiniSymbol>>> exportCandidates(
            @NotNull final Map<ResourceId, List<XiniSymbol>> source) {
        final Map<ResourceId, Map<XiniNamespace, List<XiniSymbol>>> result = new LinkedHashMap<>();
        for (final Map.Entry<ResourceId, List<XiniSymbol>> entry : source.entrySet()) {
            final Map<XiniNamespace, List<XiniSymbol>> namespaces = new LinkedHashMap<>();
            for (final XiniSymbol symbol : entry.getValue()) {
                if (symbol instanceof final XiniSymbol.Item item) {
                    final List<XiniSymbol> candidates = namespaces.computeIfAbsent(item.namespace(),
                            ignored -> new ArrayList<>());
                    if (candidates.size() < MAX_SUGGESTION_CANDIDATES) {
                        candidates.add(item);
                    }
                }
            }
            final Map<XiniNamespace, List<XiniSymbol>> immutableNamespaces = new LinkedHashMap<>();
            for (final Map.Entry<XiniNamespace, List<XiniSymbol>> namespace : namespaces.entrySet()) {
                immutableNamespaces.put(namespace.getKey(), List.copyOf(namespace.getValue()));
            }
            result.put(entry.getKey(), Collections.unmodifiableMap(immutableNamespaces));
        }
        return Collections.unmodifiableMap(result);
    }

    /**
     * Identifies one declaration in a module namespace.
     *
     * @param name normalized script name
     * @param namespace declaration namespace
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record QualifiedName(@NotNull Name name, @NotNull XiniNamespace namespace) {
    }

    /**
     * Identifies one arrangement of names.
     *
     * @param file the file whose names are arranged
     * @param namespace their namespace
     * @param exported whether they are the exports of the file, not what it sees
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record WindowKey(@NotNull ResourceId file, @NotNull XiniNamespace namespace, boolean exported) {
    }

    /**
     * Copies a map while preserving insertion order.
     *
     * @param <K> key type
     * @param <V> value type
     * @param source source map
     * @param parameter parameter name for validation errors
     * @return immutable insertion-order copy
     * @throws NullPointerException if the map, a key, or a value is {@code null}
     */
    @NotNull
    private static <K, V> Map<K, V> copyMap(@NotNull final Map<K, V> source,
                                            @NotNull final String parameter) {
        Objects.requireNonNull(source, parameter);
        final Map<K, V> copy = new LinkedHashMap<>();
        for (final Map.Entry<K, V> entry : source.entrySet()) {
            copy.put(Objects.requireNonNull(entry.getKey(), parameter + " key"),
                    Objects.requireNonNull(entry.getValue(), parameter + " value"));
        }
        return Collections.unmodifiableMap(copy);
    }

    /**
     * Copies a map whose values are immutable lists.
     *
     * @param <K> key type
     * @param <V> list element type
     * @param source source map
     * @param parameter parameter name for validation errors
     * @return immutable insertion-order map
     * @throws NullPointerException if the map, a key, a list, or a list element is {@code null}
     */
    @NotNull
    private static <K, V> Map<K, List<V>> copyListMap(@NotNull final Map<K, List<V>> source,
                                                      @NotNull final String parameter) {
        Objects.requireNonNull(source, parameter);
        final Map<K, List<V>> copy = new LinkedHashMap<>();
        for (final Map.Entry<K, List<V>> entry : source.entrySet()) {
            copy.put(Objects.requireNonNull(entry.getKey(), parameter + " key"),
                    List.copyOf(Objects.requireNonNull(entry.getValue(), parameter + " value")));
        }
        return Collections.unmodifiableMap(copy);
    }

    /**
     * Copies a two-level map while preserving insertion order at both levels.
     *
     * @param <K1> outer key type
     * @param <K2> inner key type
     * @param <V> value type
     * @param source source map
     * @param parameter parameter name for validation errors
     * @return immutable nested map
     * @throws NullPointerException if a map, key, or value at either level is {@code null}
     */
    @NotNull
    private static <K1, K2, V> Map<K1, Map<K2, V>> copyNestedMap(
            @NotNull final Map<K1, Map<K2, V>> source, @NotNull final String parameter) {
        Objects.requireNonNull(source, parameter);
        final Map<K1, Map<K2, V>> copy = new LinkedHashMap<>();
        for (final Map.Entry<K1, Map<K2, V>> entry : source.entrySet()) {
            copy.put(Objects.requireNonNull(entry.getKey(), parameter + " key"),
                    copyMap(Objects.requireNonNull(entry.getValue(), parameter + " value"), parameter + " value"));
        }
        return Collections.unmodifiableMap(copy);
    }

    /**
     * Couples a framework resolution with the route that produced it.
     *
     * @param resolution complete framework resolution
     * @param edge route tier, or {@code null} when no declaration was found
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public record Lookup(@NotNull Resolution<XiniSymbol> resolution, @Nullable XiniEdge edge) {
        /**
         * Validates the resolution component.
         *
         * @throws NullPointerException if {@code resolution} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Lookup {
            Objects.requireNonNull(resolution, "resolution");
        }

        /**
         * Returns the item that the name stands for, directly or through an import.
         *
         * @return the item, or {@code null} when the lookup found none
         * @since 0.2.0
         */
        @Nullable
        public XiniSymbol.Item item() {
            if (!(this.resolution instanceof final Resolution.Found<XiniSymbol> found)) {
                return null;
            }
            return switch (found.symbol()) {
                case final XiniSymbol.Item item -> item;
                case final XiniSymbol.Import imported -> imported.target();
                default -> null;
            };
        }

        /**
         * Compares the resolution and route tier structurally.
         *
         * @param other candidate value
         * @return whether both lookups carry the same resolution and route
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof final Lookup that && this.resolution.equals(that.resolution)
                    && this.edge == that.edge);
        }

        /**
         * Hashes the route by its stable ordinal rather than enum identity.
         *
         * @return deterministic lookup hash
         */
        @SuppressWarnings("EnumOrdinal")
        @Override
        public int hashCode() {
            return 31 * this.resolution.hashCode() + (this.edge == null ? 0 : this.edge.ordinal());
        }
    }

    /**
     * Gives the script implementation the members of the package {@code name} that the public API does not show.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Calls implements NameAccess.Calls {

        /**
         * Creates the implementation that {@link NameAccess} holds.
         */
        Calls() {
        }

        /**
         * Creates the scopes of an analysed graph.
         *
         * @param analysedFiles analysed files in load order
         * @param declarations declared symbols per file
         * @param imports imports per file
         * @param spans declaration spans
         * @param exports exported symbols per file
         * @param modules visible modules per file
         * @param preludeImports prelude imports per file
         * @param minors declared minor versions per file
         * @param rejectedImports rejected import names per file
         * @param moduleFiles the files of each module per door
         * @return new immutable scopes
         * @throws NullPointerException if a collection, key, value, or nested element is {@code null}
         */
        @Override
        @NotNull
        public ScriptScopes scopes(@NotNull final List<ResourceId> analysedFiles,
                @NotNull final Map<ResourceId, List<XiniSymbol>> declarations,
                @NotNull final Map<ResourceId, List<XiniSymbol.Import>> imports,
                @NotNull final Map<XiniSymbol, Span> spans, @NotNull final Map<ResourceId, List<XiniSymbol>> exports,
                @NotNull final Map<ResourceId, Map<ModuleName, ResourceId>> modules,
                @NotNull final Map<ResourceId, Map<String, String>> preludeImports,
                @NotNull final Map<ResourceId, Integer> minors,
                @NotNull final Map<ResourceId, Set<String>> rejectedImports,
                @NotNull final Map<ResourceId, List<ResourceId>> moduleFiles) {
            return ScriptScopes.create(analysedFiles, declarations, imports, spans, exports, modules, preludeImports,
                minors, rejectedImports, moduleFiles);
        }

        /**
         * Creates the collected items of one file.
         *
         * @param file the file
         * @param declarations declarations in source order
         * @param impls impl blocks in source order
         * @param uses use items in source order
         * @param capabilities capability declarations in source order
         * @param preludeUses prelude uses in source order
         * @param allowances allowances in source order
         * @return new immutable items
         * @throws IllegalArgumentException if an item is in the wrong list or the combined size is too large
         * @throws NullPointerException if a reference argument or list element is {@code null}
         */
        @Override
        @NotNull
        public ScriptItems items(@NotNull final ResourceId file,
                @NotNull final List<ScriptItems.Declaration> declarations,
                @NotNull final List<ScriptItems.ImplBlock> impls, @NotNull final List<ScriptItems.UseItem> uses,
                @NotNull final List<ScriptItems.Declaration> capabilities,
                @NotNull final List<ScriptItems.PreludeUse> preludeUses,
                @NotNull final List<ScriptItems.Allowance> allowances) {
            return ScriptItems.collected(file, declarations, impls, uses, capabilities, preludeUses, allowances);
        }

        /**
         * Returns the visible symbols of a namespace whose spelling is close to a name.
         *
         * @param scopes scopes to ask
         * @param file the viewing file
         * @param namespace namespace to search
         * @param name the written name
         * @return visible symbols spelled like {@code name}, in the order of the scope
         * @throws NullPointerException if an argument is {@code null}
         */
        @Override
        @NotNull
        public List<XiniSymbol> spelledLike(@NotNull final ScriptScopes scopes, @NotNull final ResourceId file,
                @NotNull final XiniNamespace namespace, @NotNull final String name) {
            return scopes.spelledLike(file, namespace, name);
        }

        /**
         * Returns the exports of a module whose spelling is close to a name.
         *
         * @param scopes scopes to ask
         * @param target the module door
         * @param namespace namespace to search
         * @param name the written name
         * @return exports spelled like {@code name}, in source order
         * @throws NullPointerException if an argument is {@code null}
         */
        @Override
        @NotNull
        public List<XiniSymbol> exportsSpelledLike(@NotNull final ScriptScopes scopes, @NotNull final ResourceId target,
                @NotNull final XiniNamespace namespace, @NotNull final String name) {
            return scopes.exportsSpelledLike(target, namespace, name);
        }

        /**
         * Returns the enums visible in a file.
         *
         * @param scopes scopes to ask
         * @param file the viewing file
         * @return the enums in the order of the declarations
         * @throws NullPointerException if an argument is {@code null}
         */
        @Override
        @NotNull
        public List<XiniSymbol.Item> enums(@NotNull final ScriptScopes scopes, @NotNull final ResourceId file) {
            return scopes.enums(file);
        }

        /**
         * Reports whether a local name of a file comes from an import that was rejected.
         *
         * @param scopes scopes to ask
         * @param file the viewing file
         * @param local the local name
         * @return whether the local name belongs to a rejected import
         * @throws NullPointerException if an argument is {@code null}
         */
        @Override
        public boolean isRejectedImport(@NotNull final ScriptScopes scopes, @NotNull final ResourceId file,
                @NotNull final String local) {
            return scopes.isRejectedImport(file, local);
        }

        /**
         * Returns the files of the module that a file belongs to.
         *
         * @param scopes scopes to ask
         * @param file a file of the module
         * @return the files of the module of {@code file}, or {@code file} alone
         * @throws NullPointerException if an argument is {@code null}
         */
        @Override
        @NotNull
        public List<ResourceId> moduleFiles(@NotNull final ScriptScopes scopes, @NotNull final ResourceId file) {
            return scopes.moduleFiles(file);
        }
    }
}
