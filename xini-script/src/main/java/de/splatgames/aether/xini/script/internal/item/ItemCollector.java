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
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.diagnostic.XiniPreprocessCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniTypeCodes;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.XiniHeader;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.script.ScriptSyntax;
import de.splatgames.aether.xini.script.diagnostic.PreludeReports;
import de.splatgames.aether.xini.script.diagnostic.XiniScriptCodes;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ModuleHints;
import de.splatgames.aether.xini.script.name.NearNames;
import de.splatgames.aether.xini.script.name.Repair;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.ReservedModules;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.name.internal.NameAccess;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.PreludeNames;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.directive.DefineDirectiveView;
import de.splatgames.aether.xini.syntax.view.item.ScriptBlockView;
import de.splatgames.aether.xini.syntax.view.script.body.ItemBlockBodyView;
import de.splatgames.aether.xini.syntax.view.script.declaration.AttributeView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ConstDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.EnumDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ExternCapabilityDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ExternFnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.FnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ImplDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ScriptItemView;
import de.splatgames.aether.xini.syntax.view.script.declaration.StructDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.TypeAliasDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.UseDeclView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Collects names and spans from active structured script blocks.
 *
 * <p>The collector preserves rejected declarations for tooling, but only accepted declarations participate in duplicate
 * detection. It retains no initializer, symbol, host, or attribute argument value.
 *
 * <p>Which types a file declares is decided a second time in the model, by {@code ScriptTypeReader}, because the keys
 * of a file need the names where no script runs. A change of the rules here belongs there as well.
 *
 * <h2>Thread safety</h2>
 * One mutable collector is confined to a provider invocation. The resulting {@link ScriptItems} is immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ItemCollector {
    /**
     * Maximum diagnostics emitted by one collection.
     */
    private static final int MAX_DIAGNOSTICS = 4_096;
    /**
     * Help for a name that only an older version of the language keeps for itself.
     *
     * @since 0.2.0
     */
    @NotNull private static final String RAISE_HEADER = "raise the header to `#xini 1." + PreludeNames.RANKED_SINCE
            + "`, where a file may use this name";
    /**
     * File identity.
     */
    @NotNull private final ResourceId file;
    /**
     * Structured syntax result.
     */
    @NotNull private final ScriptSyntax syntax;
    /**
     * Active items and final symbols.
     */
    @NotNull private final ActiveItems active;
    /**
     * Header facts.
     */
    @NotNull private final XiniHeader header;
    /**
     * Unit declarations of the file, whose names a type item must not take.
     */
    @NotNull private final QuantityTypes quantities;
    /**
     * Query diagnostic sink.
     */
    @NotNull private final Diagnostics diagnostics;
    /**
     * Cooperative cancellation token.
     */
    @NotNull private final Cancellation cancellation;
    /**
     * Accepted declarations by namespace and normalized name.
     */
    @NotNull private final Map<String, ScriptItems.Declaration> accepted = new LinkedHashMap<>();
    /**
     * First import by local normalized name.
     */
    @NotNull private final Map<String, Span> imported = new LinkedHashMap<>();
    /**
     * Active file-definition spans by symbol name.
     */
    @NotNull private final Map<String, Span> fileDefinitions = new LinkedHashMap<>();
    /**
     * Collected declarations.
     */
    @NotNull private final List<ScriptItems.Declaration> declarations = new ArrayList<>();
    /**
     * Collected implementation blocks.
     */
    @NotNull private final List<ScriptItems.ImplBlock> impls = new ArrayList<>();
    /**
     * Collected imports.
     */
    @NotNull private final List<ScriptItems.UseItem> uses = new ArrayList<>();
    /**
     * Collected capability requests.
     */
    @NotNull private final List<ScriptItems.Declaration> capabilities = new ArrayList<>();
    /**
     * Collected imports from the library module.
     *
     * @since 0.2.0
     */
    @NotNull private final List<ScriptItems.PreludeUse> preludeUses = new ArrayList<>();
    /**
     * Items that silence a lint.
     *
     * @since 0.2.0
     */
    @NotNull private final List<ScriptItems.Allowance> allowances = new ArrayList<>();
    /**
     * Number of diagnostics emitted.
     */
    private int reportCount;
    /**
     * Number of items visited for cancellation polling.
     */
    private int visited;

    /**
     * Stores one collection environment.
     *
     * @param file file identity
     * @param syntax structured syntax result
     * @param active active-item index
     * @param header header facts
     * @param quantities unit declarations of the file
     * @param diagnostics diagnostic sink
     * @param cancellation cooperative cancellation token
     */
    private ItemCollector(@NotNull final ResourceId file, @NotNull final ScriptSyntax syntax,
                          @NotNull final ActiveItems active, @NotNull final XiniHeader header,
                          @NotNull final QuantityTypes quantities, @NotNull final Diagnostics diagnostics,
                          @NotNull final Cancellation cancellation) {
        this.file = file;
        this.syntax = syntax;
        this.active = active;
        this.header = header;
        this.quantities = quantities;
        this.diagnostics = diagnostics;
        this.cancellation = cancellation;
    }

    /**
     * Collects active script items from one available structured tree.
     *
     * @param file file identity
     * @param syntax structured syntax result
     * @param active active-item index
     * @param header header facts
     * @param quantities unit declarations of the file, whose names a type item must not take
     * @param diagnostics diagnostic sink
     * @param cancellation cooperative cancellation token
     * @return immutable item result
     * @throws NullPointerException if an argument or {@link ScriptSyntax#tree()} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static ScriptItems collect(@NotNull final ResourceId file, @NotNull final ScriptSyntax syntax,
                               @NotNull final ActiveItems active, @NotNull final XiniHeader header,
                               @NotNull final QuantityTypes quantities, @NotNull final Diagnostics diagnostics,
                               @NotNull final Cancellation cancellation) {
        final ItemCollector collector = new ItemCollector(Objects.requireNonNull(file, "file"),
                Objects.requireNonNull(syntax, "syntax"), Objects.requireNonNull(active, "active"),
                Objects.requireNonNull(header, "header"), Objects.requireNonNull(quantities, "quantities"),
                Objects.requireNonNull(diagnostics, "diagnostics"),
                Objects.requireNonNull(cancellation, "cancellation"));
        collector.indexDefinitions(Objects.requireNonNull(syntax.tree(), "syntax.tree"));
        collector.collectBlocks();
        collector.checkSymbols();
        return NameAccess.items(file, collector.declarations, collector.impls, collector.uses,
                collector.capabilities, collector.preludeUses, collector.allowances);
    }

    /**
     * Collects every active script block in source order.
     */
    private void collectBlocks() {
        final SyntaxNode root = Objects.requireNonNull(this.syntax.tree(), "syntax.tree").root();
        for (final SyntaxNode node : ScriptBlockWalk.activeBlocks(root, this.active, this.cancellation)) {
            this.poll();
            final ItemBlockBodyView body = ItemBlockBodyView.find(new ScriptBlockView(node));
            if (body == null) {
                continue;
            }
            for (final ScriptItemView item : body.items()) {
                this.poll();
                this.collectItem(item);
            }
        }
    }

    /**
     * Dispatches one concrete script item view.
     *
     * @param item item to collect
     */
    private void collectItem(@NotNull final ScriptItemView item) {
        this.addAllowances(item);
        if (item instanceof final StructDeclView struct) {
            this.addDeclaration(item, struct.nameToken(), ItemKind.STRUCT, struct.isPub());
        } else if (item instanceof final EnumDeclView enumeration) {
            this.addDeclaration(item, enumeration.nameToken(), ItemKind.ENUM, enumeration.isPub());
        } else if (item instanceof final ConstDeclView constant) {
            this.addDeclaration(item, constant.nameToken(), ItemKind.CONST, constant.isPub());
        } else if (item instanceof final TypeAliasDeclView alias) {
            this.addDeclaration(item, alias.nameToken(), ItemKind.TYPE_ALIAS, alias.isPub());
        } else if (item instanceof final FnDeclView function) {
            this.addDeclaration(item, function.nameToken(), ItemKind.FN, function.isPub());
        } else if (item instanceof final ExternFnDeclView function) {
            this.addDeclaration(item, function.nameToken(), ItemKind.EXTERN_FN, false);
        } else if (item instanceof final ExternCapabilityDeclView capability) {
            this.addCapability(capability);
        } else if (item instanceof final ImplDeclView implementation) {
            this.addImpl(implementation);
        } else if (item instanceof final UseDeclView use) {
            this.addUse(use);
        }
    }

    /**
     * Adds one ordinary named declaration after applying name rules.
     *
     * @param view item view
     * @param token recovered name token, or {@code null}
     * @param kind declaration kind
     * @param requestedPublic whether {@code pub} was written
     */
    private void addDeclaration(@NotNull final ScriptItemView view, @Nullable final SyntaxToken token,
                                @NotNull final ItemKind kind, final boolean requestedPublic) {
        if (token == null) {
            return;
        }
        final String normalized = ScriptIdentifiers.normalize(token.text());
        final XiniSymbol.Item symbol = new XiniSymbol.Item(Name.of(normalized), kind, this.file);
        boolean acceptedItem = true;
        if (kind.namespace() == XiniNamespace.TYPE && this.isReservedType(normalized)) {
            this.duplicate(token.span(), normalized, null, "`" + normalized + "` is a built-in type", null,
                    CheckType.isPrimitiveName(normalized) ? null : RAISE_HEADER);
            acceptedItem = false;
        } else if (kind.namespace() == XiniNamespace.VALUE
                && this.header.versionMinor() < PreludeNames.RANKED_SINCE
                && BuiltinSignatures.standard().preludeNames().contains(normalized)) {
            this.duplicate(token.span(), normalized, null, "`" + normalized + "` is built in", null, RAISE_HEADER);
            acceptedItem = false;
        } else if (XiniSymbols.isValidName(normalized) && this.active.symbols().isDefined(normalized)) {
            this.symbolClash(token.span(), normalized);
            acceptedItem = kind.namespace() == XiniNamespace.TYPE;
        }
        final QuantityDeclaration unit = kind.namespace() == XiniNamespace.TYPE
                ? this.quantities.find(normalized) : null;
        if (acceptedItem && unit != null) {
            // the quantity type exists in every permission mode, so it keeps the name
            this.duplicate(token.span(), normalized, null, null, unit.nameSpan(), null);
            acceptedItem = false;
        }
        final String key = key(kind.namespace(), normalized);
        final ScriptItems.Declaration first = this.accepted.get(key);
        if (acceptedItem && first != null) {
            this.duplicate(token.span(), normalized, first.nameSpan(), null);
            acceptedItem = false;
        }
        final boolean isPublic = requestedPublic && this.header.moduleName() != null;
        if (requestedPublic && !isPublic) {
            this.pubWithoutModule(this.pubToken(view.syntax()), token.span());
        }
        final ScriptItems.Declaration declaration = new ScriptItems.Declaration(symbol, isPublic, acceptedItem,
                token.span(), view.syntax().span(), attributes(view.attributes()));
        this.declarations.add(declaration);
        if (acceptedItem) {
            this.accepted.put(key, declaration);
            if (kind.namespace() == XiniNamespace.VALUE) {
                this.checkFunctionHidden(token.span(), normalized, declaration.span());
            }
        }
    }

    /**
     * Records the lints that an item silences with {@code @allow("...")}.
     *
     * @param item the item with its attributes
     * @since 0.2.0
     */
    private void addAllowances(@NotNull final ScriptItemView item) {
        for (final AttributeView attribute : item.attributes()) {
            this.poll();
            final SyntaxToken name = attribute.nameToken();
            if (name == null || !"allow".equals(ScriptIdentifiers.normalize(name.text()))) {
                continue;
            }
            for (final SyntaxToken argument : attribute.arguments()) {
                final String text = argument.text();
                for (final String lint : List.of(PreludeNames.SHADOWED_CHECK, PreludeNames.MISSING_CATCH_ALL)) {
                    if (lint.length() + 2 == text.length() && lint.equals(text.substring(1, text.length() - 1))) {
                        this.allowances.add(new ScriptItems.Allowance(lint, item.syntax().span()));
                    }
                }
            }
        }
    }

    /**
     * Adds a capability request as non-scope declaration data.
     *
     * @param view capability view
     */
    private void addCapability(@NotNull final ExternCapabilityDeclView view) {
        final SyntaxToken token = view.nameToken();
        if (token == null) {
            return;
        }
        final String normalized = ScriptIdentifiers.normalize(token.text());
        final XiniSymbol.Item symbol = new XiniSymbol.Item(Name.of(normalized), ItemKind.EXTERN_CAPABILITY, this.file);
        boolean acceptedItem = true;
        if (XiniSymbols.isValidName(normalized) && this.active.symbols().isDefined(normalized)) {
            this.symbolClash(token.span(), normalized);
            acceptedItem = false;
        }
        final ScriptItems.Declaration declaration = new ScriptItems.Declaration(symbol, false, acceptedItem,
                token.span(), view.syntax().span(), attributes(view.attributes()));
        this.capabilities.add(declaration);
    }

    /**
     * Adds one implementation block and its recovered methods.
     *
     * @param view implementation view
     */
    private void addImpl(@NotNull final ImplDeclView view) {
        final SyntaxToken typeName = view.typeNameToken();
        if (typeName == null) {
            return;
        }
        final List<ScriptItems.Method> methods = new ArrayList<>();
        for (final FnDeclView method : view.methods()) {
            this.poll();
            final SyntaxToken name = method.nameToken();
            if (name == null) {
                continue;
            }
            final boolean hasSelf = method.parameters() != null && method.parameters().selfToken() != null;
            methods.add(new ScriptItems.Method(Name.of(ScriptIdentifiers.normalize(name.text())), name.span(),
                    method.syntax().span(), hasSelf));
        }
        this.impls.add(new ScriptItems.ImplBlock(Name.of(ScriptIdentifiers.normalize(typeName.text())),
                typeName.span(), view.syntax().span(), methods));
    }

    /**
     * Adds one syntactically valid module import.
     *
     * @param view import view
     */
    private void addUse(@NotNull final UseDeclView view) {
        final List<SyntaxToken> moduleTokens = view.module();
        final SyntaxToken nameToken = view.nameToken();
        if (moduleTokens.isEmpty() || nameToken == null) {
            return;
        }
        final String moduleText = String.join(".", moduleTokens.stream().map(SyntaxToken::text).toList());
        final Span moduleSpan = moduleTokens.getFirst().span().cover(moduleTokens.getLast().span());
        if (ReservedModules.isPrelude(moduleText)) {
            this.addPreludeUse(view, moduleSpan, nameToken);
            return;
        }
        // The namespace xini is reserved for the standard library, whose included modules a script may import from.
        final ModuleName module = ReservedModules.isReserved(moduleText) ? null : ModuleName.lookup(moduleText);
        if (module == null) {
            this.moduleNotVisible(moduleSpan, moduleText);
            return;
        }
        final SyntaxToken alias = view.aliasToken();
        final String name = ScriptIdentifiers.normalize(nameToken.text());
        final String local = ScriptIdentifiers.normalize(alias == null ? nameToken.text() : alias.text());
        if (!this.bindImport(local, alias == null ? nameToken.span() : alias.span())) {
            return;
        }
        this.uses.add(new ScriptItems.UseItem(module, moduleSpan, Name.of(name), nameToken.span(),
                Name.of(local), alias == null ? null : alias.span(), view.syntax().span()));
    }

    /**
     * Takes a local name for an import and reports a second import of the same name.
     *
     * @param local normalized local name
     * @param span span of the local name
     * @return whether the import is the first one of the name
     * @since 0.2.0
     */
    private boolean bindImport(@NotNull final String local, @NotNull final Span span) {
        final Span previous = this.imported.putIfAbsent(local, span);
        if (previous != null) {
            this.duplicate(span, local, previous, null);
        }
        return previous == null;
    }

    /**
     * Adds one import from the library module.
     *
     * @param view import view
     * @param moduleSpan span of the module path
     * @param nameToken name of the member
     * @since 0.2.0
     */
    @SuppressWarnings("CheckReturnValue")
    private void addPreludeUse(@NotNull final UseDeclView view, @NotNull final Span moduleSpan,
                               @NotNull final SyntaxToken nameToken) {
        final String name = ScriptIdentifiers.normalize(nameToken.text());
        final int minor = this.header.versionMinor();
        if (PreludeNames.pathMinor(name) > minor) {
            if (this.reserve()) {
                this.diagnostics.emit(PreludeReports.needsVersion(moduleSpan.cover(nameToken.span()),
                        PreludeNames.path(name), PreludeNames.pathMinor(name), minor).build());
            }
            return;
        }
        if (PreludeNames.minorOf(name) == PreludeNames.ABSENT && !CheckType.isBuiltInName(name)) {
            this.unknownMember(nameToken.span(), name, minor);
            return;
        }
        final SyntaxToken alias = view.aliasToken();
        final String local = ScriptIdentifiers.normalize(alias == null ? nameToken.text() : alias.text());
        if (this.bindImport(local, alias == null ? nameToken.span() : alias.span())) {
            this.preludeUses.add(new ScriptItems.PreludeUse(Name.of(name), nameToken.span(), Name.of(local),
                    alias == null ? null : alias.span(), view.syntax().span()));
        }
    }

    /**
     * Emits the report of an import of a name that the library module does not have.
     *
     * @param span span of the name
     * @param name normalized name
     * @param minor minor version of the file
     * @since 0.2.0
     */
    @SuppressWarnings("CheckReturnValue")
    private void unknownMember(@NotNull final Span span, @NotNull final String name, final int minor) {
        if (!this.reserve()) {
            return;
        }
        final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.NAME_NOT_FOUND,
                XiniScriptCodes.NAME_NOT_FOUND.message(Arg.text("lead", ""), Arg.code("name", name),
                        Arg.text("place", " is not defined in " + PreludeNames.SCOPE))).primary(span, null);
        final Repair repair = NearNames.closest(span, name, PreludeNames.values(minor));
        if (repair != null) {
            repair.addTo(builder);
        }
        this.diagnostics.emit(builder.build());
    }

    /**
     * Emits the warning for a declaration that hides a check function, unless its item silences the lint.
     *
     * @param span span of the declared name
     * @param name normalized name
     * @param item span of the item
     * @since 0.2.0
     */
    @SuppressWarnings("CheckReturnValue")
    private void checkFunctionHidden(@NotNull final Span span, @NotNull final String name, @NotNull final Span item) {
        if (this.header.versionMinor() < PreludeNames.RANKED_SINCE || !PreludeNames.isCheckFunction(name)
                || !this.allowances.isEmpty() && this.allowances.getLast().span().equals(item)
                || !this.diagnostics.isEnabled(XiniScriptCodes.CHECK_FUNCTION_HIDDEN, span) || !this.reserve()) {
            return;
        }
        final String path = PreludeNames.path(name);
        this.diagnostics.emit(PreludeReports.checkFunctionHidden(span, name, path)
                .help(PreludeReports.checkFunctionHelp(path)).build());
    }

    /**
     * Emits the warning for every symbol that the file defines under the name of a check function. A declaration of
     * that name is an error of its own, after which the symbol needs no second report.
     *
     * @since 0.2.0
     */
    private void checkSymbols() {
        if (this.header.versionMinor() < PreludeNames.RANKED_SINCE) {
            return;
        }
        this.fileDefinitions.forEach((name, span) -> {
            this.poll();
            if (PreludeNames.isCheckFunction(name) && this.active.symbols().originOf(name) == XiniSymbols.Origin.FILE
                    && this.declarations.stream().noneMatch(declaration -> declaration.symbol().name().text()
                    .equals(name) && declaration.symbol().namespace() == XiniNamespace.VALUE)) {
                this.checkFunctionHidden(span, name, span);
            }
        });
    }

    /**
     * Records active file-local define sites for symbol-clash labels.
     *
     * @param syntax structured syntax tree
     */
    private void indexDefinitions(@NotNull final de.splatgames.aether.nodes.syntax.SyntaxTree syntax) {
        this.fileDefinitions.putAll(definitions(syntax, this.active, this.cancellation));
    }

    /**
     * Finds the sites at which a file defines symbols, outside its inactive branches.
     *
     * <p>The same walk exists in {@code QuantityReader.indexDefinitions} of the model module, which cannot be shared
     * across the module boundary; keep both copies in step.
     *
     * @param syntax structured syntax tree
     * @param active active-item index of the file
     * @param cancellation cooperative cancellation token
     * @return the span of the name by the name, in source order
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @NotNull
    static Map<String, Span> definitions(@NotNull final de.splatgames.aether.nodes.syntax.SyntaxTree syntax,
                                         @NotNull final ActiveItems active,
                                         @NotNull final Cancellation cancellation) {
        final Map<String, Span> found = new LinkedHashMap<>();
        final ArrayDeque<SyntaxNode> stack = new ArrayDeque<>();
        stack.push(syntax.root());
        int nodes = 0;
        while (!stack.isEmpty()) {
            if ((nodes++ & 0xff) == 0) {
                cancellation.checkCancelled();
            }
            final SyntaxNode node = stack.pop();
            if (XiniKind.of(node.kind()) == XiniKind.DEFINE_DIRECTIVE
                    && active.isActive(node.range().start())) {
                final SyntaxToken name = new DefineDirectiveView(node).name();
                if (name != null) {
                    found.put(name.text(), name.span());
                }
            }
            for (int index = node.elementCount() - 1; index >= 0; index--) {
                if ((nodes++ & 0xff) == 0) {
                    cancellation.checkCancelled();
                }
                final SyntaxElement element = node.element(index);
                if (element instanceof final SyntaxNode child) {
                    stack.push(child);
                }
            }
        }
        return found;
    }

    /**
     * Emits the conditional-symbol collision diagnostic without reading a symbol value.
     *
     * @param span conflicting item name span
     * @param name normalized symbol name
     */
    @SuppressWarnings("CheckReturnValue")
    private void symbolClash(@NotNull final Span span, @NotNull final String name) {
        if (!this.reserve()) {
            return;
        }
        final Diagnostic.Builder builder = Diagnostic.builder(XiniPreprocessCodes.ITEM_NAMED_LIKE_SYMBOL,
                        XiniPreprocessCodes.ITEM_NAMED_LIKE_SYMBOL.message(Arg.code("name", name),
                                Arg.text("declaration", "a script item")))
                .primary(span, null);
        final XiniSymbols.Origin origin = this.active.symbols().originOf(name);
        final Span definition = this.fileDefinitions.get(name);
        if (origin == XiniSymbols.Origin.FILE && definition != null) {
            builder.secondary(definition, "symbol defined here");
        } else if (origin == XiniSymbols.Origin.HOST) {
            builder.note("defined by the host");
        } else if (origin == XiniSymbols.Origin.BUILT_IN) {
            builder.note("built in");
        }
        this.diagnostics.emit(builder.build());
    }

    /**
     * Emits one duplicate-definition diagnostic.
     *
     * @param span later definition span
     * @param name normalized name
     * @param first earlier definition span, or {@code null}
     * @param note explanatory note, or {@code null}
     */
    @SuppressWarnings("CheckReturnValue")
    private void duplicate(@NotNull final Span span, @NotNull final String name, @Nullable final Span first,
                           @Nullable final String note) {
        this.duplicate(span, name, first, note, null, null);
    }

    /**
     * Emits one duplicate-definition diagnostic that may point at a unit declaration of the same name.
     *
     * @param span duplicate name span
     * @param name normalized name
     * @param first first accepted declaration span, or {@code null}
     * @param note optional note
     * @param unit name span of the unit declaration that keeps the name, or {@code null}
     * @param help how to repair the declaration, or {@code null}
     */
    @SuppressWarnings("CheckReturnValue")
    private void duplicate(@NotNull final Span span, @NotNull final String name, @Nullable final Span first,
                           @Nullable final String note, @Nullable final Span unit, @Nullable final String help) {
        if (!this.reserve()) {
            return;
        }
        final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.DUPLICATE_DEFINITION,
                        XiniScriptCodes.DUPLICATE_DEFINITION.message(Arg.code("name", name)))
                .primary(span, null);
        if (first != null) {
            builder.secondary(first, "first defined here");
        }
        if (unit != null) {
            builder.secondary(unit, "the unit declaration of `" + name + "` is here");
        }
        if (note != null) {
            builder.note(note);
        }
        if (help != null) {
            builder.help(help);
        }
        this.diagnostics.emit(builder.build());
    }

    /**
     * Emits one unnamed-file public visibility warning.
     *
     * @param word public keyword, or {@code null} if the item has none of its own
     * @param name span of the item name, which is the place without the keyword
     */
    private void pubWithoutModule(@Nullable final SyntaxToken word, @NotNull final Span name) {
        if (this.reserve()) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniTypeCodes.PUB_WITHOUT_MODULE,
                    XiniTypeCodes.PUB_WITHOUT_MODULE.message()).primary(word == null ? name : word.span(), null);
            final TextEdit edit = word == null ? null : TextFixes.without(word);
            if (edit != null) {
                final Diagnostic.Builder _ = builder.suggest(TextFixes.likely("Remove `pub`", edit));
            }
            this.diagnostics.emit(builder.build());
        }
    }

    /**
     * Emits the diagnostic for a module name that no file can have.
     *
     * @param span module spelling span
     * @param module module spelling
     */
    @SuppressWarnings("CheckReturnValue")
    private void moduleNotVisible(@NotNull final Span span, @NotNull final String module) {
        if (this.reserve()) {
            this.diagnostics.emit(Diagnostic.builder(XiniScriptCodes.MODULE_NOT_VISIBLE,
                            XiniScriptCodes.MODULE_NOT_VISIBLE.message(Arg.text("what", ModuleHints.MODULE),
                                    Arg.code("module", module)))
                    .primary(span, null)
                    .help(ModuleHints.ORIGIN)
                    .build());
        }
    }

    /**
     * Reserves one slot in the provider diagnostic cap.
     *
     * @return whether the caller may emit
     */
    private boolean reserve() {
        if (this.reportCount >= MAX_DIAGNOSTICS) {
            return false;
        }
        this.reportCount++;
        return true;
    }

    /**
     * Checks cancellation every 256 visited blocks, items, and methods.
     */
    private void poll() {
        if ((this.visited++ & 0xff) == 0) {
            this.cancellation.checkCancelled();
        }
    }

    /**
     * Returns a deterministic duplicate-table key without hashing an enum instance.
     *
     * @param namespace namespace
     * @param name normalized name
     * @return table key
     */
    @NotNull
    private static String key(@NotNull final XiniNamespace namespace, @NotNull final String name) {
        return namespace.name() + '\u0000' + name;
    }

    /**
     * Reports whether a type item takes the name of a built-in type that the version of the file keeps for itself.
     *
     * @param name normalized type name
     * @return whether the spelling is reserved
     */
    private boolean isReservedType(@NotNull final String name) {
        return this.header.versionMinor() < PreludeNames.RANKED_SINCE ? CheckType.isBuiltInName(name)
                : CheckType.isPrimitiveName(name);
    }

    /**
     * Returns attribute names without retaining their argument values.
     *
     * @param attributes attribute views
     * @return immutable source-order attribute-name list
     */
    @NotNull
    private List<String> attributes(@NotNull final List<AttributeView> attributes) {
        final List<String> result = new ArrayList<>(attributes.size());
        for (final AttributeView attribute : attributes) {
            this.poll();
            final SyntaxToken token = attribute.nameToken();
            if (token != null) {
                result.add(ScriptIdentifiers.normalize(token.text()));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Finds the direct public keyword of a declaration.
     *
     * @param node declaration node
     * @return the keyword, or {@code null} under recovery
     * @since 0.2.0
     */
    @Nullable
    private SyntaxToken pubToken(@NotNull final SyntaxNode node) {
        for (int index = 0; index < node.elementCount(); index++) {
            this.poll();
            final SyntaxElement element = node.element(index);
            if (element instanceof final SyntaxToken token && XiniKind.of(token.kind()) == XiniKind.PUB) {
                return token;
            }
        }
        return null;
    }
}
