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
package de.splatgames.aether.xini.script.name.internal;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.ScriptScopes;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Gives the script implementation the construction and the lookups of scopes, which the public API does not show.
 *
 * <p>The package {@code name} keeps those members to itself. It registers its own implementation of {@link Calls} when
 * {@link ScriptScopes} is initialized, which the first call here makes sure of by asking for
 * {@link ScriptScopes#empty()}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class NameAccess {

    /**
     * Maximum number of candidates that a name suggestion considers.
     */
    public static final int SUGGESTION_CANDIDATES = 256;

    /**
     * Implementation registered by the public package, or {@code null} before its first use.
     */
    private static volatile Calls calls;

    /**
     * Prevents construction.
     *
     * @throws AssertionError always
     */
    private NameAccess() {
        throw new AssertionError("no instances");
    }

    /**
     * Accepts the implementation of the public package.
     *
     * <p>Only an implementation from the package of {@link ScriptScopes} is accepted, and only once. ScriptScopes
     * registers it while it is initialized; an implementation from another package is refused and changes nothing, so
     * it can neither replace the implementation nor keep ScriptScopes from initializing.
     *
     * <p>The check tells packages apart by name, which is all the class path offers: a class that another jar declares
     * in the same package passes it. It keeps a mistaken caller out and is no defence against code that shares the
     * class path.
     *
     * @param implementation implementation inside the public package
     * @throws NullPointerException if {@code implementation} is {@code null}
     * @throws IllegalArgumentException if {@code implementation} lies in another package
     * @throws IllegalStateException if an implementation is registered already
     */
    public static synchronized void register(@NotNull final Calls implementation) {
        if (!Objects.requireNonNull(implementation, "implementation").getClass().getPackageName()
                .equals(ScriptScopes.class.getPackageName())) {
            throw new IllegalArgumentException("only ScriptScopes registers this access");
        }
        if (NameAccess.calls != null) {
            throw new IllegalStateException("access is registered already");
        }
        NameAccess.calls = implementation;
    }

    /**
     * Returns the registered implementation, after initializing the public package if necessary.
     *
     * @return registered implementation
     */
    @NotNull
    private static Calls calls() {
        final Calls registered = NameAccess.calls;
        if (registered != null) {
            return registered;
        }
        // Asking for the empty instance initializes ScriptScopes, which registers its implementation. The module
        // reaches no reflection API, so java.lang.invoke cannot do it.
        Objects.requireNonNull(ScriptScopes.empty(), "empty");
        return Objects.requireNonNull(NameAccess.calls, "ScriptScopes registers no implementation");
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
    @NotNull
    public static ScriptScopes scopes(@NotNull final List<ResourceId> analysedFiles,
            @NotNull final Map<ResourceId, List<XiniSymbol>> declarations,
            @NotNull final Map<ResourceId, List<XiniSymbol.Import>> imports, @NotNull final Map<XiniSymbol, Span> spans,
            @NotNull final Map<ResourceId, List<XiniSymbol>> exports,
            @NotNull final Map<ResourceId, Map<ModuleName, ResourceId>> modules,
            @NotNull final Map<ResourceId, Map<String, String>> preludeImports,
            @NotNull final Map<ResourceId, Integer> minors, @NotNull final Map<ResourceId, Set<String>> rejectedImports,
            @NotNull final Map<ResourceId, List<ResourceId>> moduleFiles) {
        return calls().scopes(analysedFiles, declarations, imports, spans, exports, modules, preludeImports, minors,
                rejectedImports, moduleFiles);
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
    @NotNull
    public static ScriptItems items(@NotNull final ResourceId file,
            @NotNull final List<ScriptItems.Declaration> declarations, @NotNull final List<ScriptItems.ImplBlock> impls,
            @NotNull final List<ScriptItems.UseItem> uses, @NotNull final List<ScriptItems.Declaration> capabilities,
            @NotNull final List<ScriptItems.PreludeUse> preludeUses,
            @NotNull final List<ScriptItems.Allowance> allowances) {
        return calls().items(file, declarations, impls, uses, capabilities, preludeUses, allowances);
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
    @NotNull
    public static List<XiniSymbol> spelledLike(@NotNull final ScriptScopes scopes, @NotNull final ResourceId file,
            @NotNull final XiniNamespace namespace, @NotNull final String name) {
        return calls().spelledLike(scopes, file, namespace, name);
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
    @NotNull
    public static List<XiniSymbol> exportsSpelledLike(@NotNull final ScriptScopes scopes,
            @NotNull final ResourceId target, @NotNull final XiniNamespace namespace, @NotNull final String name) {
        return calls().exportsSpelledLike(scopes, target, namespace, name);
    }

    /**
     * Returns the enums visible in a file.
     *
     * @param scopes scopes to ask
     * @param file the viewing file
     * @return the enums in the order of the declarations
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static List<XiniSymbol.Item> enums(@NotNull final ScriptScopes scopes, @NotNull final ResourceId file) {
        return calls().enums(scopes, file);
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
    public static boolean isRejectedImport(@NotNull final ScriptScopes scopes, @NotNull final ResourceId file,
            @NotNull final String local) {
        return calls().isRejectedImport(scopes, file, local);
    }

    /**
     * Returns the files of the module that a file belongs to.
     *
     * @param scopes scopes to ask
     * @param file a file of the module
     * @return the files of the module of {@code file}, or {@code file} alone
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static List<ResourceId> moduleFiles(@NotNull final ScriptScopes scopes, @NotNull final ResourceId file) {
        return calls().moduleFiles(scopes, file);
    }

    /**
     * Members of the public package that the bridge reaches.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public interface Calls {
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
        @NotNull
        ScriptScopes scopes(@NotNull final List<ResourceId> analysedFiles,
                @NotNull final Map<ResourceId, List<XiniSymbol>> declarations,
                @NotNull final Map<ResourceId, List<XiniSymbol.Import>> imports,
                @NotNull final Map<XiniSymbol, Span> spans, @NotNull final Map<ResourceId, List<XiniSymbol>> exports,
                @NotNull final Map<ResourceId, Map<ModuleName, ResourceId>> modules,
                @NotNull final Map<ResourceId, Map<String, String>> preludeImports,
                @NotNull final Map<ResourceId, Integer> minors,
                @NotNull final Map<ResourceId, Set<String>> rejectedImports,
                @NotNull final Map<ResourceId, List<ResourceId>> moduleFiles);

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
        @NotNull
        ScriptItems items(@NotNull final ResourceId file, @NotNull final List<ScriptItems.Declaration> declarations,
                @NotNull final List<ScriptItems.ImplBlock> impls, @NotNull final List<ScriptItems.UseItem> uses,
                @NotNull final List<ScriptItems.Declaration> capabilities,
                @NotNull final List<ScriptItems.PreludeUse> preludeUses,
                @NotNull final List<ScriptItems.Allowance> allowances);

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
        @NotNull
        List<XiniSymbol> spelledLike(@NotNull final ScriptScopes scopes, @NotNull final ResourceId file,
                @NotNull final XiniNamespace namespace, @NotNull final String name);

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
        @NotNull
        List<XiniSymbol> exportsSpelledLike(@NotNull final ScriptScopes scopes, @NotNull final ResourceId target,
                @NotNull final XiniNamespace namespace, @NotNull final String name);

        /**
         * Returns the enums visible in a file.
         *
         * @param scopes scopes to ask
         * @param file the viewing file
         * @return the enums in the order of the declarations
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        List<XiniSymbol.Item> enums(@NotNull final ScriptScopes scopes, @NotNull final ResourceId file);

        /**
         * Reports whether a local name of a file comes from an import that was rejected.
         *
         * @param scopes scopes to ask
         * @param file the viewing file
         * @param local the local name
         * @return whether the local name belongs to a rejected import
         * @throws NullPointerException if an argument is {@code null}
         */
        boolean isRejectedImport(@NotNull final ScriptScopes scopes, @NotNull final ResourceId file,
                @NotNull final String local);

        /**
         * Returns the files of the module that a file belongs to.
         *
         * @param scopes scopes to ask
         * @param file a file of the module
         * @return the files of the module of {@code file}, or {@code file} alone
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        List<ResourceId> moduleFiles(@NotNull final ScriptScopes scopes, @NotNull final ResourceId file);
    }
}
