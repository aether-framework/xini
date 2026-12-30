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

package de.splatgames.aether.xini.script.internal.type;

import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ModuleTable;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.script.ScriptSyntax;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.diagnostic.XiniScriptCodes;
import de.splatgames.aether.xini.script.internal.item.ScopeBuilder;
import de.splatgames.aether.xini.script.internal.syntax.ScriptNodes;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.ScriptScopes;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import de.splatgames.aether.xini.script.type.PreludeNames;
import de.splatgames.aether.xini.script.type.TypeTable;
import de.splatgames.aether.xini.script.type.internal.TypeAccess;
import de.splatgames.aether.xini.syntax.view.script.declaration.ConstDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.EnumDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ExternFnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.FieldDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.FnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ImplDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ParamListView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ParamView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ScriptItemView;
import de.splatgames.aether.xini.syntax.view.script.declaration.StructDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.TypeAliasDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.VariantView;
import de.splatgames.aether.xini.syntax.view.script.type.NamedTypeView;
import de.splatgames.aether.xini.syntax.view.script.type.TypeView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Builds lowered script declaration types for one source graph.
 *
 * <p>The builder first indexes syntax by accepted declaration identity, then lowers aliases in dependency order, then
 * materialises declaration and implementation signatures. Alias, syntax-type, and finite-value traversals are iterative
 * and poll cancellation at bounded intervals.
 *
 * <h2>Thread safety</h2>
 * One mutable builder is confined to a query invocation and publishes only immutable result data.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class TypeTableBuilder {
    /**
     * Maximum diagnostics emitted by one table build.
     */
    private static final int MAX_DIAGNOSTICS = 4_096;
    /**
     * Active query context.
     */
    @NotNull private final QueryContext context;
    /**
     * Load key.
     */
    @NotNull private final LoadKey key;
    /**
     * Name-resolution result.
     */
    @NotNull private final ScriptScopes scopes;
    /**
     * Shared diagnostic counter used by lowerers.
     */
    @NotNull private final int[] reportCount = {0};
    /**
     * Script items by file.
     */
    @NotNull private final Map<ResourceId, ScriptItems> itemsByFile = new LinkedHashMap<>();
    /**
     * Quantity declarations by file.
     */
    @NotNull private final Map<ResourceId, QuantityTypes> quantitiesByFile = new LinkedHashMap<>();
    /**
     * Unit declarations by quantity item, for every file of the load.
     */
    @NotNull private final Map<XiniSymbol.Item, QuantityDeclaration> quantityItems = new LinkedHashMap<>();
    /**
     * Accepted declaration syntax by symbol.
     */
    @NotNull private final Map<XiniSymbol.Item, ScriptItemView> views = new LinkedHashMap<>();
    /**
     * Owning file by symbol.
     */
    @NotNull private final Map<XiniSymbol.Item, ResourceId> owners = new LinkedHashMap<>();
    /**
     * Name spans by symbol.
     */
    @NotNull private final Map<XiniSymbol.Item, Span> nameSpans = new LinkedHashMap<>();
    /**
     * Public visibility by symbol.
     */
    @NotNull private final Map<XiniSymbol.Item, Boolean> visibility = new LinkedHashMap<>();
    /**
     * Implementation views by file.
     */
    @NotNull private final Map<ResourceId, List<ImplDeclView>> implViews = new LinkedHashMap<>();
    /**
     * Own accepted type declarations by file.
     */
    @NotNull private final Map<ResourceId, List<XiniSymbol.Item>> fileTypes = new LinkedHashMap<>();
    /**
     * Lowered structures.
     */
    @NotNull private final Map<XiniSymbol.Item, TypeTable.StructType> structs = new LinkedHashMap<>();
    /**
     * Lowered enumerations.
     */
    @NotNull private final Map<XiniSymbol.Item, TypeTable.EnumType> enums = new LinkedHashMap<>();
    /**
     * Lowered aliases.
     */
    @NotNull private final Map<XiniSymbol.Item, CheckType> aliases = new LinkedHashMap<>();
    /**
     * Lowered constant annotations.
     */
    @NotNull private final Map<XiniSymbol.Item, CheckType> constants = new LinkedHashMap<>();
    /**
     * Lowered function signatures.
     */
    @NotNull private final Map<XiniSymbol.Item, FunctionSignature> signatures = new LinkedHashMap<>();
    /**
     * Accepted methods by target type.
     */
    @NotNull private final Map<XiniSymbol.Item, List<TypeTable.MethodType>> methods = new LinkedHashMap<>();
    /**
     * Accepted field and method names with source spans by target type.
     */
    @NotNull private final Map<XiniSymbol.Item, Map<String, Span>> memberNames = new LinkedHashMap<>();

    /**
     * Stores one provider environment.
     *
     * @param context active query context
     * @param key load key
     */
    private TypeTableBuilder(@NotNull final QueryContext context, @NotNull final LoadKey key) {
        this.context = context;
        this.key = key;
        this.scopes = context.get(XiniScriptQueries.SCOPES, key);
    }

    /**
     * Builds one complete type table.
     *
     * @param context active query context
     * @param key load key
     * @return immutable table
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static TypeTable build(@NotNull final QueryContext context, @NotNull final LoadKey key) {
        final TypeTableBuilder builder = new TypeTableBuilder(Objects.requireNonNull(context, "context"),
                Objects.requireNonNull(key, "key"));
        builder.index();
        builder.lowerAliases();
        builder.lowerDeclarations();
        builder.lowerImpls();
        builder.checkFiniteTypes();
        final Map<XiniSymbol.Item, TypeTable.EnumType> enums = Map.copyOf(builder.enums);
        final Map<XiniSymbol.Item, CheckType> aliases = Map.copyOf(builder.aliases);
        final Map<ResourceId, TypeResolver> resolvers = new LinkedHashMap<>();
        for (final Map.Entry<ResourceId, List<XiniSymbol.Item>> entry : builder.fileTypes.entrySet()) {
            builder.context.checkCancelled();
            resolvers.put(entry.getKey(), new FileTypeResolver(entry.getKey(), entry.getValue(), aliases, enums));
        }
        return TypeAccess.table(builder.structs, enums, aliases, builder.constants,
                builder.signatures, builder.methods, builder.fileTypes, resolvers, builder.quantityItems);
    }

    /**
     * Indexes accepted declaration views and implementation blocks for every analysed file.
     */
    private void index() {
        int visited = 0;
        for (final de.splatgames.aether.xini.model.load.XiniDocument document
                : this.context.get(XiniModelQueries.SOURCE_GRAPH, this.key).documents()) {
            if ((visited++ & 0xff) == 0) {
                this.context.checkCancelled();
            }
            final ResourceId file = Objects.requireNonNull(document.unit().resource(), "document.unit.resource");
            final FileKey fileKey = new FileKey(this.key, file);
            final ScriptItems items = this.context.get(XiniScriptQueries.SCRIPT_ITEMS, fileKey);
            this.itemsByFile.put(file, items);
            this.quantitiesByFile.put(file, this.context.get(XiniModelQueries.QUANTITY_TYPES, fileKey));
            for (final Map.Entry<XiniSymbol.Item, QuantityDeclaration> unit : ScopeBuilder.quantityItems(
                    this.quantitiesByFile.get(file), file, this.context.cancellation()).entrySet()) {
                this.quantityItems.put(unit.getKey(), unit.getValue());
                this.visibility.put(unit.getKey(), unit.getValue().isPublic());
            }
            if (!items.isAnalysed()) {
                continue;
            }
            final ScriptSyntax syntax = this.context.get(XiniScriptQueries.SCRIPT_SYNTAX, fileKey);
            final SyntaxNode root = Objects.requireNonNull(syntax.tree(), "syntax.tree").root();
            final List<XiniSymbol.Item> ownTypes = new ArrayList<>();
            for (final ScriptItems.Declaration declaration : items.declarations()) {
                if ((visited++ & 0xff) == 0) {
                    this.context.checkCancelled();
                }
                if (!declaration.isAccepted()) {
                    continue;
                }
                this.nameSpans.put(declaration.symbol(), declaration.nameSpan());
                this.visibility.put(declaration.symbol(), declaration.isPublic());
                this.owners.put(declaration.symbol(), file);
                if (declaration.symbol().namespace() == XiniNamespace.TYPE) {
                    ownTypes.add(declaration.symbol());
                }
                final ScriptItemView view = ScriptNodes.itemAt(root, declaration.span().range());
                if (view != null) {
                    this.views.put(declaration.symbol(), view);
                }
            }
            this.fileTypes.put(file, ownTypes);
            final List<ImplDeclView> implementations = new ArrayList<>();
            for (final ScriptItems.ImplBlock implementation : items.impls()) {
                if ((visited++ & 0xff) == 0) {
                    this.context.checkCancelled();
                }
                if (ScriptNodes.itemAt(root, implementation.span().range()) instanceof final ImplDeclView view) {
                    implementations.add(view);
                }
            }
            this.implViews.put(file, implementations);
        }
    }

    /**
     * Lowers aliases in dependency order and poisons cyclic dependents.
     */
    private void lowerAliases() {
        final Map<XiniSymbol.Item, TypeView> targets = new LinkedHashMap<>();
        for (final Map.Entry<XiniSymbol.Item, ScriptItemView> entry : this.views.entrySet()) {
            this.context.checkCancelled();
            if (entry.getValue() instanceof final TypeAliasDeclView alias) {
                final TypeView target = alias.target();
                if (target == null) {
                    this.aliases.put(entry.getKey(), CheckType.ERROR);
                } else {
                    targets.put(entry.getKey(), target);
                }
            }
        }
        final Map<XiniSymbol.Item, List<XiniSymbol.Item>> dependencies = new LinkedHashMap<>();
        final Map<XiniSymbol.Item, List<XiniSymbol.Item>> reverse = new LinkedHashMap<>();
        final Map<XiniSymbol.Item, Integer> remaining = new LinkedHashMap<>();
        for (final Map.Entry<XiniSymbol.Item, TypeView> entry : targets.entrySet()) {
            this.context.checkCancelled();
            final Set<XiniSymbol.Item> found = this.aliasDependencies(entry.getKey(), entry.getValue(),
                    targets.keySet());
            dependencies.put(entry.getKey(), List.copyOf(found));
            remaining.put(entry.getKey(), found.size());
            for (final XiniSymbol.Item dependency : found) {
                this.context.checkCancelled();
                reverse.computeIfAbsent(dependency, ignored -> new ArrayList<>()).add(entry.getKey());
            }
        }
        final ArrayDeque<XiniSymbol.Item> queue = new ArrayDeque<>();
        for (final Map.Entry<XiniSymbol.Item, Integer> entry : remaining.entrySet()) {
            this.context.checkCancelled();
            if (entry.getValue() == 0) {
                queue.addLast(entry.getKey());
            }
        }
        while (!queue.isEmpty()) {
            this.context.checkCancelled();
            final XiniSymbol.Item alias = queue.removeFirst();
            final ResourceId file = this.owners.get(alias);
            final TypeView target = targets.get(alias);
            final CheckType lowered = this.lowerer(file).lower(target);
            this.aliases.put(alias, lowered);
            this.checkPublic(alias, target);
            for (final XiniSymbol.Item dependent : reverse.getOrDefault(alias, List.of())) {
                this.context.checkCancelled();
                final int count = remaining.get(dependent) - 1;
                remaining.put(dependent, count);
                if (count == 0) {
                    queue.addLast(dependent);
                }
            }
        }
        final Set<XiniSymbol.Item> cycles = FiniteTypes.cycleNodes(dependencies, this.context.cancellation());
        for (final XiniSymbol.Item alias : targets.keySet()) {
            this.context.checkCancelled();
            if (!this.aliases.containsKey(alias)) {
                this.aliases.put(alias, CheckType.ERROR);
                if (cycles.contains(alias)) {
                    this.infinite(alias);
                }
            }
        }
    }

    /**
     * Lowers structures, enumerations, constants, and functions in source order.
     */
    private void lowerDeclarations() {
        int visited = 0;
        for (final Map.Entry<XiniSymbol.Item, ScriptItemView> entry : this.views.entrySet()) {
            if ((visited++ & 0xff) == 0) {
                this.context.checkCancelled();
            }
            final XiniSymbol.Item symbol = entry.getKey();
            final ResourceId file = this.owners.get(symbol);
            final TypeLowering lowering = this.lowerer(file);
            if (entry.getValue() instanceof final StructDeclView struct) {
                this.lowerStruct(symbol, struct, lowering);
            } else if (entry.getValue() instanceof final EnumDeclView enumeration) {
                this.lowerEnum(symbol, enumeration, lowering);
            } else if (entry.getValue() instanceof final ConstDeclView constant) {
                final TypeView typeView = constant.type();
                final CheckType type = typeView == null ? CheckType.ERROR : lowering.lower(typeView);
                this.constants.put(symbol, type);
                if (typeView != null) {
                    this.checkPublic(symbol, typeView);
                }
            } else if (entry.getValue() instanceof final FnDeclView function) {
                this.signatures.put(symbol, this.signature(symbol, function.nameToken(), function.parameters(),
                        function.returnType(), lowering, false, true));
            } else if (entry.getValue() instanceof final ExternFnDeclView function) {
                this.signatures.put(symbol, this.signature(symbol, function.nameToken(), function.parameters(),
                        function.returnType(), lowering, false, true));
            }
        }
    }

    /**
     * Lowers one structure and checks field uniqueness.
     *
     * @param symbol structure identity
     * @param view structure view
     * @param lowering type lowerer
     */
    private void lowerStruct(@NotNull final XiniSymbol.Item symbol, @NotNull final StructDeclView view,
                             @NotNull final TypeLowering lowering) {
        final List<TypeTable.Field> fields = new ArrayList<>();
        final Map<String, Span> names = new LinkedHashMap<>();
        for (final FieldDeclView field : view.fields()) {
            this.context.checkCancelled();
            final SyntaxToken name = field.nameToken();
            final TypeView typeView = field.type();
            if (name == null || typeView == null) {
                continue;
            }
            final String normalized = ScriptIdentifiers.normalize(name.text());
            final Span first = names.putIfAbsent(normalized, name.span());
            if (first != null) {
                this.duplicate(name.span(), normalized, first);
                continue;
            }
            final CheckType type = lowering.lower(typeView);
            fields.add(new TypeTable.Field(normalized, type));
            this.checkPublic(symbol, typeView);
        }
        this.memberNames.put(symbol, names);
        this.structs.put(symbol, new TypeTable.StructType(symbol, fields));
    }

    /**
     * Lowers one enumeration and checks variant and field uniqueness.
     *
     * @param symbol enumeration identity
     * @param view enumeration view
     * @param lowering type lowerer
     */
    private void lowerEnum(@NotNull final XiniSymbol.Item symbol, @NotNull final EnumDeclView view,
                           @NotNull final TypeLowering lowering) {
        final List<TypeTable.Variant> variants = new ArrayList<>();
        final Map<String, Span> variantNames = new LinkedHashMap<>();
        for (final VariantView variant : view.variants()) {
            this.context.checkCancelled();
            final SyntaxToken name = variant.nameToken();
            if (name == null) {
                continue;
            }
            final String normalized = ScriptIdentifiers.normalize(name.text());
            final Span firstVariant = variantNames.putIfAbsent(normalized, name.span());
            if (firstVariant != null) {
                this.duplicate(name.span(), normalized, firstVariant);
                continue;
            }
            final List<TypeTable.Field> fields = new ArrayList<>();
            if (variant.form() == VariantView.Form.TUPLE) {
                int index = 0;
                for (final TypeView element : variant.elements()) {
                    this.context.checkCancelled();
                    final CheckType type = lowering.lower(element);
                    fields.add(new TypeTable.Field(Integer.toString(index++), type));
                    this.checkPublic(symbol, element);
                }
            } else if (variant.form() == VariantView.Form.STRUCT) {
                final Map<String, Span> fieldNames = new LinkedHashMap<>();
                for (final FieldDeclView field : variant.fields()) {
                    this.context.checkCancelled();
                    final SyntaxToken fieldName = field.nameToken();
                    final TypeView typeView = field.type();
                    if (fieldName == null || typeView == null) {
                        continue;
                    }
                    final String fieldText = ScriptIdentifiers.normalize(fieldName.text());
                    final Span first = fieldNames.putIfAbsent(fieldText, fieldName.span());
                    if (first != null) {
                        this.duplicate(fieldName.span(), fieldText, first);
                        continue;
                    }
                    final CheckType type = lowering.lower(typeView);
                    fields.add(new TypeTable.Field(fieldText, type));
                    this.checkPublic(symbol, typeView);
                }
            }
            variants.add(new TypeTable.Variant(normalized, variantForm(variant.form()), fields));
        }
        this.memberNames.put(symbol, new LinkedHashMap<>());
        this.enums.put(symbol, new TypeTable.EnumType(symbol, variants));
    }

    /**
     * Lowers all implementation methods and validates their target, a type of any file of the same module.
     *
     * <p>The method names of one type are checked across all files of its module, so a name that two files declare
     * for the same type is a duplicate.
     */
    private void lowerImpls() {
        for (final Map.Entry<ResourceId, List<ImplDeclView>> fileEntry : this.implViews.entrySet()) {
            this.context.checkCancelled();
            final ResourceId file = fileEntry.getKey();
            final TypeLowering lowering = this.lowerer(file);
            for (final ImplDeclView implementation : fileEntry.getValue()) {
                this.context.checkCancelled();
                final SyntaxToken targetToken = implementation.typeNameToken();
                if (targetToken == null) {
                    continue;
                }
                final String targetName = ScriptIdentifiers.normalize(targetToken.text());
                final XiniSymbol.Item target = this.implTarget(file, targetToken.span(), targetName);
                if (target == null) {
                    continue;
                }
                final Map<String, Span> names = this.memberNames.computeIfAbsent(target,
                        ignored -> new LinkedHashMap<>());
                final List<TypeTable.MethodType> accepted = this.methods.computeIfAbsent(target,
                        ignored -> new ArrayList<>());
                for (final FnDeclView method : implementation.methods()) {
                    this.context.checkCancelled();
                    final SyntaxToken methodName = method.nameToken();
                    if (methodName == null) {
                        continue;
                    }
                    final String normalized = ScriptIdentifiers.normalize(methodName.text());
                    final Span first = names.putIfAbsent(normalized, methodName.span());
                    if (first != null) {
                        this.duplicate(methodName.span(), normalized, first);
                        continue;
                    }
                    final boolean hasSelf = method.parameters() != null && method.parameters().selfToken() != null;
                    final FunctionSignature signature = this.signature(target, methodName, method.parameters(),
                            method.returnType(), lowering, hasSelf, false);
                    accepted.add(new TypeTable.MethodType(normalized, hasSelf, signature));
                }
            }
        }
    }

    /**
     * Builds one function signature and reports duplicate parameters.
     *
     * <p>Inherent methods are private helpers because their grammar carries no public modifier, even when their owner
     * is public. Their parameter and result types therefore do not form an exported signature.
     *
     * @param owner declaration that owns the function or method
     * @param name function name token
     * @param parameters parameter list, or {@code null}
     * @param returnType return type, or {@code null} for unit
     * @param lowering type lowerer
     * @param self whether to prepend a nominal receiver
     * @param checkPublicSignature whether the written types form an exported signature
     * @return immutable signature
     */
    @NotNull
    private FunctionSignature signature(@NotNull final XiniSymbol.Item owner, @Nullable final SyntaxToken name,
                                        @Nullable final ParamListView parameters, @Nullable final TypeView returnType,
                                        @NotNull final TypeLowering lowering, final boolean self,
                                        final boolean checkPublicSignature) {
        final List<FunctionSignature.Parameter> result = new ArrayList<>();
        final Map<String, Span> names = new LinkedHashMap<>();
        if (self) {
            result.add(new FunctionSignature.Parameter("self", CheckType.declared(owner)));
        }
        if (parameters != null) {
            for (final ParamView parameter : parameters.parameters()) {
                this.context.checkCancelled();
                final SyntaxToken parameterName = parameter.nameToken();
                final TypeView typeView = parameter.type();
                if (parameterName == null) {
                    continue;
                }
                final String normalized = ScriptIdentifiers.normalize(parameterName.text());
                final Span first = names.putIfAbsent(normalized, parameterName.span());
                if (first != null) {
                    this.duplicate(parameterName.span(), normalized, first);
                    continue;
                }
                // a parameter without a type keeps its place, so a call is not told a wrong number of arguments
                final CheckType type = typeView == null ? CheckType.ERROR : lowering.lower(typeView);
                result.add(new FunctionSignature.Parameter(normalized, type));
                if (checkPublicSignature && typeView != null) {
                    this.checkPublic(owner, typeView);
                }
            }
        }
        final CheckType resultType = returnType == null ? CheckType.UNIT : lowering.lower(returnType);
        if (returnType != null && checkPublicSignature) {
            this.checkPublic(owner, returnType);
        }
        final String functionName = name == null ? owner.name().text() : ScriptIdentifiers.normalize(name.text());
        return FunctionSignature.of(functionName, result, resultType);
    }

    /**
     * Resolves and validates an implementation target.
     *
     * @param file implementation file
     * @param span target name span
     * @param name normalized target name
     * @return struct or enum of a file of the same module, or {@code null}
     */
    @Nullable
    private XiniSymbol.Item implTarget(@NotNull final ResourceId file, @NotNull final Span span,
                                       @NotNull final String name) {
        final boolean inModule = this.context.get(XiniModelQueries.HEADER, new FileKey(this.key, file))
                .moduleName() != null;
        final String expected = inModule ? "struct or enum of this module" : "struct or enum of this file";
        final ScriptScopes.Lookup lookup = this.scopes.resolve(file, name, XiniNamespace.TYPE);
        if (lookup.resolution() instanceof final Resolution.Found<XiniSymbol> found) {
            final XiniSymbol.Item target = this.scopes.implTarget(file, name);
            if (target != null) {
                return target;
            }
            final String kind = found.symbol() instanceof final XiniSymbol.Item item
                    ? item.kind().phrase() : found.symbol() instanceof XiniSymbol.Import ? "imported type" : "symbol";
            this.wrongKind(span, expected, kind, name);
            return null;
        }
        for (final XiniNamespace namespace : List.of(XiniNamespace.VALUE, XiniNamespace.EXTERN)) {
            final ScriptScopes.Lookup other = this.scopes.resolve(file, name, namespace);
            if (other.resolution() instanceof final Resolution.Found<XiniSymbol> found) {
                final String kind = found.symbol() instanceof final XiniSymbol.Item item
                        ? item.kind().phrase()
                        : found.symbol() instanceof final XiniSymbol.Import binding
                        ? binding.target().kind().phrase() : "constant";
                this.wrongKind(span, expected, kind, name);
                return null;
            }
        }
        if (isBuiltInType(name) || this.quantitiesByFile.get(file).find(name) != null) {
            this.wrongKind(span, expected, "type", name);
        } else {
            this.unknown(span, name);
        }
        return null;
    }

    /**
     * Reports infinite nominal declarations after a linear finite-value propagation.
     */
    private void checkFiniteTypes() {
        final List<FiniteTypes.Definition> definitions = new ArrayList<>();
        for (final XiniSymbol.Item symbol : this.views.keySet()) {
            this.context.checkCancelled();
            final TypeTable.StructType struct = this.structs.get(symbol);
            if (struct != null) {
                final List<CheckType> fields = new ArrayList<>(struct.fields().size());
                for (final TypeTable.Field field : struct.fields()) {
                    this.context.checkCancelled();
                    fields.add(field.type());
                }
                definitions.add(new FiniteTypes.Definition(struct.symbol(), List.of(fields)));
                continue;
            }
            final TypeTable.EnumType enumeration = this.enums.get(symbol);
            if (enumeration == null) {
                continue;
            }
            final List<List<CheckType>> alternatives = new ArrayList<>();
            for (final TypeTable.Variant variant : enumeration.variants()) {
                this.context.checkCancelled();
                final List<CheckType> fields = new ArrayList<>(variant.fields().size());
                for (final TypeTable.Field field : variant.fields()) {
                    this.context.checkCancelled();
                    fields.add(field.type());
                }
                alternatives.add(fields);
            }
            definitions.add(new FiniteTypes.Definition(enumeration.symbol(), alternatives));
        }
        for (final XiniSymbol.Item declaration
                : FiniteTypes.cyclicNonFinite(definitions, this.context.cancellation())) {
            this.context.checkCancelled();
            this.infinite(declaration);
        }
    }

    /**
     * Returns a type lowerer for one file.
     *
     * @param file file identity
     * @return provider-local lowerer
     */
    @NotNull
    private TypeLowering lowerer(@NotNull final ResourceId file) {
        return new TypeLowering(file, this.scopes, this.quantityItems::get, this.aliases,
                this.context.diagnostics(), this.context.cancellation(), this.reportCount,
                () -> this.context.get(XiniScriptQueries.USE_SITE, new FileKey(this.key, file)));
    }

    /**
     * Collects alias dependencies found in a type syntax tree.
     *
     * @param owner alias declaration
     * @param root alias target
     * @param aliases all alias declarations
     * @return deterministic dependency set
     */
    @NotNull
    private Set<XiniSymbol.Item> aliasDependencies(@NotNull final XiniSymbol.Item owner,
                                                    @NotNull final TypeView root,
                                                    @NotNull final Set<XiniSymbol.Item> aliases) {
        final LinkedHashSet<XiniSymbol.Item> result = new LinkedHashSet<>();
        final ArrayDeque<TypeView> stack = new ArrayDeque<>();
        stack.push(root);
        int visited = 0;
        while (!stack.isEmpty()) {
            if ((visited++ & 0xff) == 0) {
                this.context.checkCancelled();
            }
            final TypeView view = stack.pop();
            if (view instanceof final NamedTypeView named && named.nameToken() != null) {
                final XiniSymbol.Item target = this.aliasTarget(owner.file(), named);
                if (target != null && aliases.contains(target)) {
                    result.add(target);
                }
            }
            final List<TypeView> children = this.typeChildren(view);
            for (int index = children.size() - 1; index >= 0; index--) {
                if ((visited++ & 0xff) == 0) {
                    this.context.checkCancelled();
                }
                stack.push(children.get(index));
            }
        }
        return result;
    }

    /**
     * Resolves one named type syntax to an alias declaration without reporting.
     *
     * @param file referencing file
     * @param view named type
     * @return alias declaration, or {@code null}
     */
    @Nullable
    private XiniSymbol.Item aliasTarget(@NotNull final ResourceId file, @NotNull final NamedTypeView view) {
        final XiniSymbol.Item item = this.typeTarget(file, view);
        return item != null && item.kind() == ItemKind.TYPE_ALIAS ? item : null;
    }

    /**
     * Resolves one named type syntax to a script item without reporting.
     *
     * @param file referencing file
     * @param view named type
     * @return direct or imported type declaration, or {@code null}
     */
    @Nullable
    private XiniSymbol.Item typeTarget(@NotNull final ResourceId file, @NotNull final NamedTypeView view) {
        final String name = ScriptIdentifiers.normalize(view.nameToken().text());
        final ScriptScopes.Lookup lookup;
        if (view.qualifier().isEmpty()) {
            if (PreludeNames.typeOf(this.scopes, file, name) != null) {
                return null;
            }
            lookup = this.scopes.resolve(file, name, XiniNamespace.TYPE);
        } else {
            final String text = String.join(".", view.qualifier().stream().map(SyntaxToken::text).toList());
            if (ModuleName.check(text) != null) {
                return null;
            }
            lookup = this.scopes.resolveQualifiedWithoutSuggestions(file, ModuleName.of(text), name,
                    XiniNamespace.TYPE);
        }
        if (lookup.resolution() instanceof final Resolution.Found<XiniSymbol> found) {
            return found.symbol() instanceof final XiniSymbol.Import binding
                    ? binding.target() : found.symbol() instanceof final XiniSymbol.Item direct ? direct : null;
        }
        return null;
    }

    /**
     * Checks whether a public declaration writes a private nominal type or alias of its own module in its signature.
     *
     * <p>The check applies to each written name and does not expand a public alias after reporting its own target.
     * This keeps a signature that writes a public alias valid even when the alias transparently lowers to a private
     * type.
     *
     * @param owner public signature owner
     * @param source source type syntax
     */
    private void checkPublic(@NotNull final XiniSymbol.Item owner, @NotNull final TypeView source) {
        if (!this.visibility.getOrDefault(owner, false)) {
            return;
        }
        final ArrayDeque<TypeView> syntax = new ArrayDeque<>();
        syntax.push(source);
        int visited = 0;
        while (!syntax.isEmpty()) {
            if ((visited++ & 0xff) == 0) {
                this.context.checkCancelled();
            }
            final TypeView current = syntax.pop();
            if (current instanceof final NamedTypeView named && named.nameToken() != null) {
                final XiniSymbol.Item declaration = this.typeTarget(owner.file(), named);
                if (declaration != null && this.sameModule(declaration.file(), owner.file())
                        && !this.visibility.getOrDefault(declaration, false)) {
                    this.privateType(named.syntax().span(), declaration);
                    return;
                }
            }
            final List<TypeView> children = this.typeChildren(current);
            for (int index = children.size() - 1; index >= 0; index--) {
                if ((visited++ & 0xff) == 0) {
                    this.context.checkCancelled();
                }
                syntax.push(children.get(index));
            }
        }
    }

    /**
     * Reports whether two files are one file or files of the same module, which share their private names.
     *
     * @param first one file
     * @param second the other file
     * @return whether private declarations of one are visible in the other
     * @since 0.2.0
     */
    private boolean sameModule(@NotNull final ResourceId first, @NotNull final ResourceId second) {
        if (first.equals(second)) {
            return true;
        }
        final ModuleTable table = this.context.get(XiniModelQueries.MODULE_TABLE, this.key);
        final ModuleName module = table.nameOf(first);
        return module != null && table.isMember(module, first) && table.isMember(module, second);
    }

    /**
     * Reports whether a name denotes a built-in checker type constructor.
     *
     * @param name normalized type name
     * @return whether implementation blocks cannot target the name
     */
    private static boolean isBuiltInType(@NotNull final String name) {
        return CheckType.isBuiltInName(name);
    }

    /**
     * Maps a syntax variant form to the public result form.
     *
     * @param form syntax form
     * @return result form
     */
    @NotNull
    private static TypeTable.Form variantForm(@NotNull final VariantView.Form form) {
        return switch (form) {
            case UNIT -> TypeTable.Form.UNIT;
            case TUPLE -> TypeTable.Form.TUPLE;
            case STRUCT -> TypeTable.Form.STRUCT;
        };
    }

    /**
     * Returns direct child type views for an iterative syntax walk.
     *
     * @param view parent type view
     * @return immutable direct child list
     */
    @NotNull
    private List<TypeView> typeChildren(@NotNull final TypeView view) {
        if (view instanceof final NamedTypeView named) {
            return named.arguments();
        }
        if (view instanceof final de.splatgames.aether.xini.syntax.view.script.type.TupleTypeView tuple) {
            return tuple.elements();
        }
        if (view instanceof final de.splatgames.aether.xini.syntax.view.script.type.ParenTypeView parenthesized) {
            return parenthesized.inner() == null ? List.of() : List.of(parenthesized.inner());
        }
        final de.splatgames.aether.xini.syntax.view.script.type.FunctionTypeView function =
                (de.splatgames.aether.xini.syntax.view.script.type.FunctionTypeView) view;
        final List<TypeView> parameters = function.parameters();
        final List<TypeView> result = new ArrayList<>(parameters.size() + 1);
        int visited = 0;
        for (final TypeView parameter : parameters) {
            if ((visited++ & 0xff) == 0) {
                this.context.checkCancelled();
            }
            result.add(parameter);
        }
        if (function.returnType() != null) {
            result.add(function.returnType());
        }
        return List.copyOf(result);
    }

    /**
     * Emits a duplicate member diagnostic.
     *
     * @param span later span
     * @param name duplicate name
     * @param first first span
     */
    @SuppressWarnings("CheckReturnValue")
    private void duplicate(@NotNull final Span span, @NotNull final String name, @NotNull final Span first) {
        if (this.reserve()) {
            this.context.diagnostics().emit(Diagnostic.builder(XiniScriptCodes.DUPLICATE_DEFINITION,
                            XiniScriptCodes.DUPLICATE_DEFINITION.message(Arg.code("name", name)))
                    .primary(span, null)
                    .secondary(first, "first defined here")
                    .build());
        }
    }

    /**
     * Emits an infinite-type diagnostic for one declaration.
     *
     * @param declaration declaration identity
     */
    @SuppressWarnings("CheckReturnValue")
    private void infinite(@NotNull final XiniSymbol.Item declaration) {
        if (this.reserve()) {
            this.context.diagnostics().emit(Diagnostic.builder(XiniScriptCodes.INFINITE_TYPE,
                            XiniScriptCodes.INFINITE_TYPE.message(Arg.code("name", declaration.name().text())))
                    .primary(this.nameSpans.get(declaration), null)
                    .build());
        }
    }

    /**
     * Emits an unknown implementation target diagnostic.
     *
     * @param span target span
     * @param name target name
     */
    @SuppressWarnings("CheckReturnValue")
    private void unknown(@NotNull final Span span, @NotNull final String name) {
        if (this.reserve()) {
            this.context.diagnostics().emit(Diagnostic.builder(XiniScriptCodes.UNKNOWN_TYPE,
                            XiniScriptCodes.UNKNOWN_TYPE.message(Arg.code("name", name)))
                    .primary(span, null)
                    .build());
        }
    }

    /**
     * Emits a wrong implementation target diagnostic.
     *
     * @param span target span
     * @param expected expected phrase
     * @param kind actual phrase
     * @param name target name
     */
    @SuppressWarnings("CheckReturnValue")
    private void wrongKind(@NotNull final Span span, @NotNull final String expected, @NotNull final String kind,
                           @NotNull final String name) {
        if (this.reserve()) {
            this.context.diagnostics().emit(Diagnostic.builder(XiniScriptCodes.WRONG_KIND,
                            XiniScriptCodes.WRONG_KIND.message(Arg.text("expected", expected), Arg.text("kind", kind),
                                    Arg.code("name", name)))
                    .primary(span, null)
                    .build());
        }
    }

    /**
     * Emits a private-type-in-public-signature diagnostic.
     *
     * @param span reference span
     * @param declaration private declaration
     */
    @SuppressWarnings("CheckReturnValue")
    private void privateType(@NotNull final Span span, @NotNull final XiniSymbol.Item declaration) {
        if (this.reserve()) {
            final ModuleName module = this.context.get(XiniModelQueries.HEADER,
                    new FileKey(this.key, declaration.file())).moduleName();
            final String moduleText = module == null ? "this module" : module.toString();
            this.context.diagnostics().emit(Diagnostic.builder(XiniScriptCodes.PRIVATE_ITEM,
                            XiniScriptCodes.PRIVATE_ITEM.message(Arg.code("name", declaration.name().text()),
                                    Arg.code("module", moduleText)))
                    .primary(span, "used in a `pub` signature")
                    .help("a `pub` signature needs `pub` types; add `pub` to `"
                            + declaration.name().text() + "`")
                    .build());
        }
    }

    /**
     * Reserves one diagnostic slot shared with type lowering.
     *
     * @return whether emission is allowed
     */
    private boolean reserve() {
        if (this.reportCount[0] >= MAX_DIAGNOSTICS) {
            return false;
        }
        this.reportCount[0]++;
        return true;
    }
}
