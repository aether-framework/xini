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
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.header.ModuleName;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Describes the script items collected from one source file.
 *
 * <p>Every list follows source order. Rejected declarations remain available to tooling, while {@link #find(String,
 * XiniNamespace)} returns only the first accepted declaration. No syntax node is retained; spans identify the
 * corresponding nodes in the structured script tree.
 *
 * <h2>Thread safety</h2>
 * Instances and their nested records are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class ScriptItems {
    /**
     * File described by this result.
     */
    @NotNull private final ResourceId file;
    /**
     * Whether the file was eligible for script analysis.
     */
    private final boolean analysed;
    /**
     * Collected declarations.
     */
    @NotNull private final List<Declaration> declarations;
    /**
     * Accepted declarations by normalized name and namespace.
     */
    @NotNull private final Map<String, Map<XiniNamespace, Declaration>> accepted;
    /**
     * Collected implementation blocks.
     */
    @NotNull private final List<ImplBlock> impls;
    /**
     * First method of each name by normalized type name, derived from {@link #impls} and excluded from equality.
     */
    @NotNull private final Map<String, Map<String, Method>> methods;
    /**
     * Collected imports.
     */
    @NotNull private final List<UseItem> uses;
    /**
     * Collected capability requests.
     */
    @NotNull private final List<Declaration> capabilities;
    /**
     * Collected imports from the library module {@code xini.prelude}.
     *
     * @since 0.2.0
     */
    @NotNull private final List<PreludeUse> preludeUses;
    /**
     * Spans of the items that silence a lint, by lint name and start offset; the spans of one lint are disjoint.
     *
     * @since 0.2.0
     */
    @NotNull private final Map<String, NavigableMap<Integer, Span>> allowances;
    /**
     * Sum of all list sizes.
     */
    private final int size;

    /**
     * Stores validated immutable item lists.
     *
     * @param file file identity
     * @param analysed whether analysis was available
     * @param declarations declarations in source order
     * @param impls implementation blocks in source order
     * @param uses imports in source order
     * @param capabilities capability requests in source order
     * @param preludeUses imports from {@code xini.prelude} in source order
     * @param allowances items that silence a lint, in source order
     * @throws NullPointerException if a reference argument or list element is {@code null}
     * @throws IllegalArgumentException if a capability appears in {@code declarations}, a non-capability appears in
     *         {@code capabilities}, or the combined size exceeds {@link Integer#MAX_VALUE}
     */
    private ScriptItems(@NotNull final ResourceId file, final boolean analysed,
                        @NotNull final List<Declaration> declarations, @NotNull final List<ImplBlock> impls,
                        @NotNull final List<UseItem> uses, @NotNull final List<Declaration> capabilities,
                        @NotNull final List<PreludeUse> preludeUses, @NotNull final List<Allowance> allowances) {
        this.file = Objects.requireNonNull(file, "file");
        this.analysed = analysed;
        this.declarations = List.copyOf(Objects.requireNonNull(declarations, "declarations"));
        final Map<String, Map<XiniNamespace, Declaration>> accepted = new LinkedHashMap<>();
        for (final Declaration declaration : this.declarations) {
            if (declaration.isAccepted()) {
                accepted.computeIfAbsent(declaration.symbol().name().text(), ignored -> new LinkedHashMap<>())
                        .putIfAbsent(declaration.symbol().namespace(), declaration);
            }
        }
        final Map<String, Map<XiniNamespace, Declaration>> immutableAccepted = new LinkedHashMap<>();
        for (final Map.Entry<String, Map<XiniNamespace, Declaration>> entry : accepted.entrySet()) {
            immutableAccepted.put(entry.getKey(), Map.copyOf(entry.getValue()));
        }
        this.accepted = Map.copyOf(immutableAccepted);
        this.impls = List.copyOf(Objects.requireNonNull(impls, "impls"));
        final Map<String, Map<String, Method>> methods = new HashMap<>();
        for (final ImplBlock block : this.impls) {
            final Map<String, Method> names = methods.computeIfAbsent(block.typeName().text(),
                    ignored -> new HashMap<>());
            for (final Method method : block.methods()) {
                names.putIfAbsent(method.name().text(), method);
            }
        }
        // the maps stay private and are never changed again
        this.methods = methods;
        this.uses = List.copyOf(Objects.requireNonNull(uses, "uses"));
        this.capabilities = List.copyOf(Objects.requireNonNull(capabilities, "capabilities"));
        this.preludeUses = List.copyOf(Objects.requireNonNull(preludeUses, "preludeUses"));
        this.allowances = disjoint(Objects.requireNonNull(allowances, "allowances"));
        for (final Declaration declaration : this.declarations) {
            if (declaration.symbol().kind() == ItemKind.EXTERN_CAPABILITY) {
                throw new IllegalArgumentException("capability requests belong in capabilities");
            }
        }
        for (final Declaration capability : this.capabilities) {
            if (capability.symbol().kind() != ItemKind.EXTERN_CAPABILITY) {
                throw new IllegalArgumentException("capabilities must contain capability requests");
            }
        }
        final long total = (long) this.declarations.size() + this.impls.size() + this.uses.size()
                + this.capabilities.size() + this.preludeUses.size();
        if (total > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("combined item count exceeds Integer.MAX_VALUE");
        }
        this.size = (int) total;
    }

    /**
     * Indexes the items that silence a lint and drops an item inside another one that silences the same lint.
     *
     * @param allowances the items in source order
     * @return the spans by lint name and start offset
     * @since 0.2.0
     */
    @NotNull
    private static Map<String, NavigableMap<Integer, Span>> disjoint(@NotNull final List<Allowance> allowances) {
        final Map<String, NavigableMap<Integer, Span>> result = new HashMap<>();
        for (final Allowance allowance : allowances) {
            final NavigableMap<Integer, Span> spans = result.computeIfAbsent(allowance.lint(),
                    ignored -> new TreeMap<>());
            if (!covers(spans, allowance.span())) {
                spans.put(allowance.span().start(), allowance.span());
            }
        }
        // the maps stay private and are never changed again
        return result;
    }

    /**
     * Reports whether one of some disjoint spans contains a place.
     *
     * @param spans the disjoint spans by start offset
     * @param at the place
     * @return whether one of them contains the whole place
     * @since 0.2.0
     */
    private static boolean covers(@NotNull final NavigableMap<Integer, Span> spans, @NotNull final Span at) {
        final Map.Entry<Integer, Span> before = spans.floorEntry(at.start());
        return before != null && at.end() <= before.getValue().end();
    }

    /**
     * Creates an unavailable result for one file.
     *
     * @param file file identity
     * @return unanalysed empty result
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    public static ScriptItems empty(@NotNull final ResourceId file) {
        return new ScriptItems(file, false, List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
    }

    /**
     * Creates a script-item result.
     *
     * @param file file identity
     * @param analysed whether the file was eligible for script analysis
     * @param declarations declarations in source order
     * @param impls implementation blocks in source order
     * @param uses imports in source order
     * @param capabilities capability requests in source order
     * @return immutable result
     * @throws NullPointerException if a reference argument or list element is {@code null}
     * @throws IllegalArgumentException if an item is in the wrong list or the combined size is too large
     */
    @NotNull
    public static ScriptItems of(@NotNull final ResourceId file, final boolean analysed,
                                 @NotNull final List<Declaration> declarations,
                                 @NotNull final List<ImplBlock> impls, @NotNull final List<UseItem> uses,
                                 @NotNull final List<Declaration> capabilities) {
        return new ScriptItems(file, analysed, declarations, impls, uses, capabilities, List.of(), List.of());
    }

    /**
     * Creates the result of one collection, with the imports from the library and the silenced lints.
     *
     * @param file file identity
     * @param declarations declarations in source order
     * @param impls implementation blocks in source order
     * @param uses imports in source order
     * @param capabilities capability requests in source order
     * @param preludeUses imports from {@code xini.prelude} in source order
     * @param allowances items that silence a lint, in source order; an outer item comes before an inner one
     * @return immutable result of an analysed file
     * @throws NullPointerException if a reference argument or list element is {@code null}
     * @throws IllegalArgumentException if an item is in the wrong list or the combined size is too large
     * @since 0.2.0
     */
    @NotNull
    static ScriptItems collected(@NotNull final ResourceId file,
                                        @NotNull final List<Declaration> declarations,
                                        @NotNull final List<ImplBlock> impls, @NotNull final List<UseItem> uses,
                                        @NotNull final List<Declaration> capabilities,
                                        @NotNull final List<PreludeUse> preludeUses,
                                        @NotNull final List<Allowance> allowances) {
        return new ScriptItems(file, true, declarations, impls, uses, capabilities, preludeUses, allowances);
    }

    /**
     * Returns the described file.
     *
     * @return file identity
     */
    @NotNull
    public ResourceId file() {
        return this.file;
    }

    /**
     * Reports whether script analysis was available for the file.
     *
     * @return {@code true} when items were analysed
     */
    public boolean isAnalysed() {
        return this.analysed;
    }

    /**
     * Returns declarations in source order, including rejected declarations.
     *
     * @return immutable declaration list
     */
    @NotNull
    @Unmodifiable
    public List<Declaration> declarations() {
        return this.declarations;
    }

    /**
     * Finds the first accepted declaration under a normalized name and namespace.
     *
     * @param name source spelling to normalize to NFC
     * @param namespace declaration namespace
     * @return accepted declaration, or {@code null}
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public Declaration find(@NotNull final String name, @NotNull final XiniNamespace namespace) {
        final String normalized = ScriptIdentifiers.normalize(Objects.requireNonNull(name, "name"));
        Objects.requireNonNull(namespace, "namespace");
        return this.accepted.getOrDefault(normalized, Map.of()).get(namespace);
    }

    /**
     * Returns implementation blocks in source order.
     *
     * @return immutable implementation-block list
     */
    @NotNull
    @Unmodifiable
    public List<ImplBlock> impls() {
        return this.impls;
    }

    /**
     * Finds the method that counts for a name, which is the first one in the implementation blocks of a type.
     *
     * @param typeName source spelling of the type to normalize to NFC
     * @param name source spelling of the method to normalize to NFC
     * @return the method, or {@code null}
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public Method findMethod(@NotNull final String typeName, @NotNull final String name) {
        final String owner = ScriptIdentifiers.normalize(Objects.requireNonNull(typeName, "typeName"));
        final String normalized = ScriptIdentifiers.normalize(Objects.requireNonNull(name, "name"));
        return this.methods.getOrDefault(owner, Map.of()).get(normalized);
    }

    /**
     * Returns imports in source order.
     *
     * @return immutable import list
     */
    @NotNull
    @Unmodifiable
    public List<UseItem> uses() {
        return this.uses;
    }

    /**
     * Returns capability requests in source order.
     *
     * @return immutable capability list
     */
    @NotNull
    @Unmodifiable
    public List<Declaration> capabilities() {
        return this.capabilities;
    }

    /**
     * Returns the imports from the library module {@code xini.prelude} in source order.
     *
     * <p>They are not part of {@link #uses()}, because the library is no module that a file can declare or include.
     *
     * @return immutable import list
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    public List<PreludeUse> preludeUses() {
        return this.preludeUses;
    }

    /**
     * Reports whether an item around a place silences a lint with {@code @allow("...")}.
     *
     * @param lint name of the lint
     * @param at the place, in the file of this result
     * @return whether an item with the attribute contains the place
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    public boolean isAllowed(@NotNull final String lint, @NotNull final Span at) {
        Objects.requireNonNull(lint, "lint");
        Objects.requireNonNull(at, "at");
        final NavigableMap<Integer, Span> spans = this.allowances.get(lint);
        return spans != null && covers(spans, at);
    }

    /**
     * Returns the number of declarations, implementation blocks, imports, and capabilities.
     *
     * @return combined item count
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int size() {
        return this.size;
    }

    /**
     * Compares all result components structurally.
     *
     * @param other candidate value
     * @return whether all components are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ScriptItems that && this.analysed == that.analysed
                && this.file.equals(that.file) && this.declarations.equals(that.declarations)
                && this.impls.equals(that.impls) && this.uses.equals(that.uses)
                && this.capabilities.equals(that.capabilities) && this.preludeUses.equals(that.preludeUses)
                && this.allowances.equals(that.allowances));
    }

    /**
     * Returns a deterministic structural hash.
     *
     * @return hash of all result components
     */
    @Override
    public int hashCode() {
        int result = this.file.hashCode();
        result = 31 * result + Boolean.hashCode(this.analysed);
        result = 31 * result + this.declarations.hashCode();
        result = 31 * result + this.impls.hashCode();
        result = 31 * result + this.uses.hashCode();
        // the imports from the library and the silenced lints are rare, so only equals compares them
        return 31 * result + this.capabilities.hashCode();
    }

    /**
     * Returns a bounded result description.
     *
     * @return file identity and combined item count
     */
    @NotNull
    @Override
    public String toString() {
        return "ScriptItems[" + this.file + ", " + this.size + " items]";
    }

    /**
     * Describes one named declaration or capability request.
     *
     * @param symbol declaration descriptor
     * @param isPublic whether effective public visibility was accepted
     * @param isAccepted whether the declaration participates in lookup
     * @param nameSpan name token span
     * @param span whole declaration span
     * @param attributes immutable attribute spellings in source order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public record Declaration(@NotNull XiniSymbol.Item symbol, boolean isPublic, boolean isAccepted,
                              @NotNull Span nameSpan, @NotNull Span span,
                              @NotNull @Unmodifiable List<String> attributes) {
        /**
         * Copies and validates declaration components.
         *
         * @throws NullPointerException if a component or list element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Declaration {
            Objects.requireNonNull(symbol, "symbol");
            Objects.requireNonNull(nameSpan, "nameSpan");
            Objects.requireNonNull(span, "span");
            attributes = List.copyOf(Objects.requireNonNull(attributes, "attributes"));
        }
    }

    /**
     * Describes one implementation block.
     *
     * @param typeName normalized target type name
     * @param typeNameSpan target name span
     * @param span whole implementation span
     * @param methods immutable methods in source order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public record ImplBlock(@NotNull Name typeName, @NotNull Span typeNameSpan, @NotNull Span span,
                            @NotNull @Unmodifiable List<Method> methods) {
        /**
         * Copies and validates implementation components.
         *
         * @throws NullPointerException if a component or list element is {@code null}
         * @throws IllegalArgumentException if {@code typeName} is not NFC
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ImplBlock {
            Objects.requireNonNull(typeName, "typeName");
            Objects.requireNonNull(typeNameSpan, "typeNameSpan");
            Objects.requireNonNull(span, "span");
            methods = List.copyOf(Objects.requireNonNull(methods, "methods"));
            if (!ScriptIdentifiers.isNormalized(typeName.text())) {
                throw new IllegalArgumentException("typeName must be NFC");
            }
        }
    }

    /**
     * Describes one method in an implementation block.
     *
     * @param name normalized method name
     * @param nameSpan method name span
     * @param span whole method span
     * @param hasSelf whether the parameter list starts with {@code self}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public record Method(@NotNull Name name, @NotNull Span nameSpan, @NotNull Span span, boolean hasSelf) {
        /**
         * Validates method components.
         *
         * @throws NullPointerException if a reference component is {@code null}
         * @throws IllegalArgumentException if {@code name} is not NFC
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Method {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(nameSpan, "nameSpan");
            Objects.requireNonNull(span, "span");
            if (!ScriptIdentifiers.isNormalized(name.text())) {
                throw new IllegalArgumentException("name must be NFC");
            }
        }
    }

    /**
     * Describes one module import and its local binding.
     *
     * @param module requested module name
     * @param moduleSpan module-name span
     * @param name normalized target item name
     * @param nameSpan target-name span
     * @param localName normalized alias or target name
     * @param aliasSpan alias span, or {@code null} when no alias was written
     * @param span whole import span
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public record UseItem(@NotNull ModuleName module, @NotNull Span moduleSpan, @NotNull Name name,
                          @NotNull Span nameSpan, @NotNull Name localName, @Nullable Span aliasSpan,
                          @NotNull Span span) {
        /**
         * Validates import components.
         *
         * @throws NullPointerException if a required component is {@code null}
         * @throws IllegalArgumentException if an item name is not NFC
         */
        @SuppressWarnings("RequireJavadocComplete")
        public UseItem {
            Objects.requireNonNull(module, "module");
            Objects.requireNonNull(moduleSpan, "moduleSpan");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(nameSpan, "nameSpan");
            Objects.requireNonNull(localName, "localName");
            Objects.requireNonNull(span, "span");
            if (!ScriptIdentifiers.isNormalized(name.text()) || !ScriptIdentifiers.isNormalized(localName.text())) {
                throw new IllegalArgumentException("item names must be NFC");
            }
        }
    }

    /**
     * Describes one import from the library module {@code xini.prelude}.
     *
     * @param name normalized name of the imported member
     * @param nameSpan member name span
     * @param localName normalized name that the import binds
     * @param aliasSpan span of the name behind {@code as}, or {@code null} without one
     * @param span whole import span
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    public record PreludeUse(@NotNull Name name, @NotNull Span nameSpan, @NotNull Name localName,
                             @Nullable Span aliasSpan, @NotNull Span span) {
        /**
         * Validates import components.
         *
         * @throws NullPointerException if a required component is {@code null}
         * @throws IllegalArgumentException if a name is not NFC
         */
        @SuppressWarnings("RequireJavadocComplete")
        public PreludeUse {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(nameSpan, "nameSpan");
            Objects.requireNonNull(localName, "localName");
            Objects.requireNonNull(span, "span");
            if (!ScriptIdentifiers.isNormalized(name.text()) || !ScriptIdentifiers.isNormalized(localName.text())) {
                throw new IllegalArgumentException("item names must be NFC");
            }
        }
    }

    /**
     * Describes one item that silences a lint with {@code @allow("...")}.
     *
     * @param lint name of the lint as written
     * @param span span of the item that carries the attribute
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    public record Allowance(@NotNull String lint, @NotNull Span span) {
        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Allowance {
            Objects.requireNonNull(lint, "lint");
            Objects.requireNonNull(span, "span");
        }
    }
}
