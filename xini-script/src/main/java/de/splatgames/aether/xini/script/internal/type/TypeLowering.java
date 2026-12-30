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

import de.splatgames.aether.nodes.analysis.NameSuggestions;
import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.script.diagnostic.ArgumentReports;
import de.splatgames.aether.xini.script.diagnostic.PreludeReports;
import de.splatgames.aether.xini.script.diagnostic.XiniScriptCodes;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ModuleHints;
import de.splatgames.aether.xini.script.name.NearNames;
import de.splatgames.aether.xini.script.name.Repair;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.ReservedModules;
import de.splatgames.aether.xini.script.name.ScriptScopes;
import de.splatgames.aether.xini.script.name.UseSite;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.name.internal.NameAccess;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.PreludeNames;
import de.splatgames.aether.xini.script.type.TypeNames;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.type.FunctionTypeView;
import de.splatgames.aether.xini.syntax.view.script.type.NamedTypeView;
import de.splatgames.aether.xini.syntax.view.script.type.ParenTypeView;
import de.splatgames.aether.xini.syntax.view.script.type.TupleTypeView;
import de.splatgames.aether.xini.syntax.view.script.type.TypeView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Lowers script type syntax to bounded checker terms without recursive syntax traversal.
 *
 * <p>Alias targets are supplied after an iterative dependency pass, so lowering never follows an alias recursively.
 * Name lookup uses one file's script scopes, in which unit declarations are quantity items, and reports all
 * malformed user input as poison types. A quantity type lowers to the nominal atom of its declaration.
 *
 * <h2>Thread safety</h2>
 * An instance is confined to one provider execution. It retains only immutable query results and a provider-local
 * diagnostic counter.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
final class TypeLowering {
    /**
     * Maximum diagnostics shared by one type-table provider.
     */
    private static final int MAX_DIAGNOSTICS = 4_096;
    /**
     * Current file.
     */
    @NotNull private final ResourceId file;
    /**
     * Script scopes.
     */
    @NotNull private final ScriptScopes scopes;
    /**
     * Unit declarations behind quantity items; {@code null} answers mean "no declaration".
     */
    @NotNull private final Function<XiniSymbol.Item, QuantityDeclaration> quantities;
    /**
     * Lookup of already lowered aliases; {@code null} answers mean "not lowered".
     */
    @NotNull private final Function<XiniSymbol.Item, CheckType> aliases;
    /**
     * Diagnostic sink.
     */
    @NotNull private final Diagnostics diagnostics;
    /**
     * Cooperative cancellation token.
     */
    @NotNull private final Cancellation cancellation;
    /**
     * Shared one-element diagnostic count.
     */
    @NotNull private final int[] reportCount;
    /**
     * Whether the types belong to a secret script, whose reports offer no name.
     *
     * @since 0.2.0
     */
    private final boolean masked;
    /**
     * Gives the place of the file for another import.
     *
     * @since 0.2.0
     */
    @NotNull private final Supplier<List<UseSite>> useSite;

    /**
     * Stores one lowering environment.
     *
     * @param file current file
     * @param scopes script scopes
     * @param quantities unit declarations behind quantity items
     * @param aliases already lowered aliases
     * @param diagnostics diagnostic sink
     * @param cancellation cancellation token
     * @param reportCount shared one-element diagnostic count
     * @param useSite gives the place of the file for another import; asked only by a report
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code reportCount} does not contain exactly one element
     */
    TypeLowering(@NotNull final ResourceId file, @NotNull final ScriptScopes scopes,
                 @NotNull final Function<XiniSymbol.Item, QuantityDeclaration> quantities,
                 @NotNull final Map<XiniSymbol.Item, CheckType> aliases,
                 @NotNull final Diagnostics diagnostics, @NotNull final Cancellation cancellation,
                 @NotNull final int[] reportCount,
                 @NotNull final Supplier<List<UseSite>> useSite) {
        this(file, scopes, quantities, Objects.requireNonNull(aliases, "aliases")::get, diagnostics, cancellation,
                reportCount, useSite);
    }

    /**
     * Stores one lowering environment whose aliases are answered by a function.
     *
     * @param file current file
     * @param scopes script scopes
     * @param quantities unit declarations behind quantity items
     * @param aliases lookup of already lowered aliases, answering {@code null} for an alias that is not lowered
     * @param diagnostics diagnostic sink
     * @param cancellation cooperative cancellation token
     * @param reportCount shared one-element diagnostic count
     * @param useSite gives the place of the file for another import; asked only by a report
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code reportCount} does not contain exactly one element
     */
    TypeLowering(@NotNull final ResourceId file, @NotNull final ScriptScopes scopes,
                 @NotNull final Function<XiniSymbol.Item, QuantityDeclaration> quantities,
                 @NotNull final Function<XiniSymbol.Item, CheckType> aliases,
                 @NotNull final Diagnostics diagnostics, @NotNull final Cancellation cancellation,
                 @NotNull final int[] reportCount,
                 @NotNull final Supplier<List<UseSite>> useSite) {
        this.file = Objects.requireNonNull(file, "file");
        this.scopes = Objects.requireNonNull(scopes, "scopes");
        this.quantities = Objects.requireNonNull(quantities, "quantities");
        this.aliases = Objects.requireNonNull(aliases, "aliases");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        this.reportCount = Objects.requireNonNull(reportCount, "reportCount");
        this.masked = false;
        this.useSite = Objects.requireNonNull(useSite, "useSite");
        if (reportCount.length != 1) {
            throw new IllegalArgumentException("reportCount must have one element");
        }
    }

    /**
     * Copies a lowering for a secret script.
     *
     * @param open the lowering of the same file
     * @since 0.2.0
     */
    private TypeLowering(@NotNull final TypeLowering open) {
        this.file = open.file;
        this.scopes = open.scopes;
        this.quantities = open.quantities;
        this.aliases = open.aliases;
        this.diagnostics = open.diagnostics;
        this.cancellation = open.cancellation;
        this.reportCount = open.reportCount;
        this.masked = true;
        this.useSite = open.useSite;
    }

    /**
     * Returns a lowering whose reports offer no name.
     *
     * @return the lowering, which counts its reports together with this one
     * @since 0.2.0
     */
    @NotNull
    TypeLowering masked() {
        return new TypeLowering(this);
    }

    /**
     * Lowers one type syntax tree with an explicit post-order stack.
     *
     * @param root type syntax
     * @return lowered checker term or {@link CheckType#ERROR}
     * @throws NullPointerException if {@code root} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    CheckType lower(@NotNull final TypeView root) {
        Objects.requireNonNull(root, "root");
        final Map<TypeView, CheckType> lowered = new HashMap<>();
        final ArrayDeque<Frame> stack = new ArrayDeque<>();
        stack.push(new Frame(root, false));
        int visited = 0;
        while (!stack.isEmpty()) {
            if ((visited++ & 0xff) == 0) {
                this.cancellation.checkCancelled();
            }
            final Frame frame = stack.pop();
            if (!frame.expanded) {
                stack.push(new Frame(frame.view, true));
                final List<TypeView> children = this.children(frame.view);
                for (int index = children.size() - 1; index >= 0; index--) {
                    if ((visited++ & 0xff) == 0) {
                        this.cancellation.checkCancelled();
                    }
                    stack.push(new Frame(children.get(index), false));
                }
                continue;
            }
            CheckType result = this.lowerDirect(frame.view, lowered);
            result = this.applyOptional(frame.view, result);
            if (!result.withinLimits()) {
                this.typeTooLarge(frame.view.syntax().span());
                result = CheckType.ERROR;
            }
            lowered.put(frame.view, result);
        }
        return Objects.requireNonNull(lowered.get(root), "lowered root");
    }

    /**
     * Lowers one view after all direct children have been lowered.
     *
     * @param view current view
     * @param lowered child results
     * @return direct result before optional markers
     */
    @NotNull
    private CheckType lowerDirect(@NotNull final TypeView view, @NotNull final Map<TypeView, CheckType> lowered) {
        if (view instanceof final NamedTypeView named) {
            return this.lowerNamed(named, lowered);
        }
        if (view instanceof final TupleTypeView tuple) {
            if (tuple.isUnit()) {
                return CheckType.UNIT;
            }
            final List<CheckType> elements = this.results(tuple.elements(), lowered);
            return elements.size() < 2 ? CheckType.ERROR : CheckType.tupleOf(elements);
        }
        if (view instanceof final ParenTypeView parenthesized) {
            final TypeView inner = parenthesized.inner();
            return inner == null ? CheckType.ERROR : result(inner, lowered);
        }
        final FunctionTypeView function = (FunctionTypeView) view;
        final TypeView returnType = function.returnType();
        // no `->` means a function without a result, like a declaration without one; a `->` without a type was
        // already reported by the parser and stays silent here
        final CheckType returned;
        if (returnType != null) {
            returned = result(returnType, lowered);
        } else if (function.syntax().token(XiniKind.ARROW.kind()) != null) {
            returned = CheckType.ERROR;
        } else {
            returned = CheckType.UNIT;
        }
        return CheckType.functionOf(this.results(function.parameters(), lowered), returned);
    }

    /**
     * Lowers one named or generic type.
     *
     * @param view named type view
     * @param lowered child results
     * @return lowered type
     */
    @NotNull
    private CheckType lowerNamed(@NotNull final NamedTypeView view,
                                 @NotNull final Map<TypeView, CheckType> lowered) {
        final SyntaxToken token = view.nameToken();
        if (token == null) {
            return CheckType.ERROR;
        }
        final String name = ScriptIdentifiers.normalize(token.text());
        final List<CheckType> arguments = this.results(view.arguments(), lowered);
        final List<SyntaxToken> qualifier = view.qualifier();
        if (!qualifier.isEmpty()) {
            if (this.needsVersion(view, name)) {
                return CheckType.ERROR;
            }
            final String moduleText = String.join(".", qualifier.stream().map(SyntaxToken::text).toList());
            if (ReservedModules.isPrelude(moduleText)) {
                if (CheckType.isBuiltInName(name)) {
                    return this.lowerBuiltIn(view.syntax().span(), name, arguments);
                }
                this.unknownType(view.syntax().span(), name, null);
                return CheckType.ERROR;
            }
            if (!arguments.isEmpty()) {
                this.wrongArguments(view.syntax().span(), name, 0, arguments.size());
                return CheckType.ERROR;
            }
            final ModuleName module = ReservedModules.isReserved(moduleText) ? null : ModuleName.lookup(moduleText);
            if (module == null) {
                final Span written = qualifier.getFirst().span().cover(qualifier.getLast().span());
                this.moduleNotVisible(written, written, moduleText, null);
                return CheckType.ERROR;
            }
            return this.resolved(view, name,
                    this.scopes.resolveQualified(this.file, module, name, XiniNamespace.TYPE), module);
        }
        final String builtIn = PreludeNames.typeOf(this.scopes, this.file, name);
        if (builtIn != null) {
            return this.lowerBuiltIn(view.syntax().span(), builtIn, arguments);
        }
        if (!arguments.isEmpty()) {
            this.wrongArguments(view.syntax().span(), name, 0, arguments.size());
            return CheckType.ERROR;
        }
        return this.resolved(view, name,
                this.scopes.resolve(this.file, name, XiniNamespace.TYPE), null);
    }

    /**
     * Lowers a built-in type with its arguments.
     *
     * @param span span of the written type
     * @param name name of the type in the library
     * @param arguments lowered type arguments
     * @return the type, or poison after a report of a wrong number of arguments
     * @since 0.2.0
     */
    @NotNull
    private CheckType lowerBuiltIn(@NotNull final Span span, @NotNull final String name,
                                   @NotNull final List<CheckType> arguments) {
        final int expected = switch (name) {
            case "List" -> 1;
            case "Map", "Result" -> 2;
            default -> 0;
        };
        if (arguments.size() != expected) {
            this.wrongArguments(span, name, expected, arguments.size());
            return CheckType.ERROR;
        }
        return switch (name) {
            case "List" -> CheckType.listOf(arguments.getFirst());
            case "Map" -> CheckType.mapOf(arguments.get(0), arguments.get(1));
            case "Result" -> CheckType.resultOf(arguments.get(0), arguments.get(1));
            case "Section" -> CheckType.SECTION;
            case "Value" -> CheckType.VALUE;
            default -> Objects.requireNonNull(CheckType.builtIn(name), "builtIn");
        };
    }

    /**
     * Converts one script name-resolution result to a checker type.
     *
     * @param view referenced type, which has a name
     * @param name normalized type name
     * @param lookup lookup result
     * @param module qualified module, or {@code null}
     * @return lowered type or poison
     */
    @NotNull
    private CheckType resolved(@NotNull final NamedTypeView view, @NotNull final String name,
                               @NotNull final ScriptScopes.Lookup lookup, @Nullable final ModuleName module) {
        final Span span = view.syntax().span();
        final Resolution<XiniSymbol> resolution = lookup.resolution();
        if (resolution instanceof final Resolution.Found<XiniSymbol> found) {
            final XiniSymbol symbol = found.symbol();
            final XiniSymbol.Item item = symbol instanceof final XiniSymbol.Import binding
                    ? binding.target() : symbol instanceof final XiniSymbol.Item direct ? direct : null;
            if (item == null) {
                this.wrongKind(span, "type", "constant", name);
                return CheckType.ERROR;
            }
            if (item.kind() == ItemKind.STRUCT || item.kind() == ItemKind.ENUM) {
                return CheckType.declared(item);
            }
            if (item.kind() == ItemKind.TYPE_ALIAS) {
                return Objects.requireNonNullElse(this.aliases.apply(item), CheckType.ERROR);
            }
            if (item.kind() == ItemKind.QUANTITY) {
                // the model has reported a poisoned declaration already
                final QuantityDeclaration quantity = this.quantities.apply(item);
                return quantity == null || quantity.isPoisoned() ? CheckType.ERROR : CheckType.quantity(quantity);
            }
            this.wrongKind(span, "type", item.kind().phrase(), name);
            return CheckType.ERROR;
        }
        if (resolution instanceof Resolution.Inaccessible<XiniSymbol>) {
            this.privateItem(span, name, module == null ? "this file" : module.toString(), false);
            return CheckType.ERROR;
        }
        if (module != null && this.scopes.module(this.file, module) == null) {
            this.moduleNotVisible(span, view.qualifier().getFirst().span().cover(view.qualifier().getLast().span()),
                    module.toString(), name);
            return CheckType.ERROR;
        }
        if (module != null && !this.scopes.moduleAnalysed(this.file, module)) {
            this.privateItem(span, name, module.toString(), true);
            return CheckType.ERROR;
        }
        final XiniSymbol wrongKind = this.findWrongKind(name, module);
        if (wrongKind != null) {
            this.wrongKind(span, "type", phraseOf(wrongKind), name);
            return CheckType.ERROR;
        }
        // a lookup in a module ranks a bounded list; the file is searched through the names spelled like this one
        final List<XiniSymbol> suggestions = !(resolution instanceof final Resolution.NotFound<XiniSymbol> missing)
                ? List.of() : module != null ? missing.suggestions() : NameSuggestions.rank(missing.name(),
                NameAccess.spelledLike(this.scopes, this.file, XiniNamespace.TYPE, missing.name().text()));
        Repair repair = module == null && !this.masked
                ? ModuleHints.importOf(this.scopes, this.file, span, need(name), this.useSite, List::of) : null;
        if (repair == null && !suggestions.isEmpty()) {
            // the question and the changes name the same types: none that no change is offered for
            repair = NearNames.closest(Objects.requireNonNull(view.nameToken(), "nameToken").span(), name,
                    suggestions.stream().map(symbol -> symbol.name().text()).toList());
        }
        // the parser has refused the generic list already; its parameters are no further mistake
        if (module != null || !isRefusedTypeParameter(view.syntax(), name)) {
            this.unknownType(span, name, repair);
        }
        return CheckType.ERROR;
    }

    /**
     * Tells whether a name is a parameter of a generic list of a declaration around a reference. The parser has refused
     * such a list and kept its tokens in an error node that opens with {@code <}.
     *
     * @param reference the node of the reference
     * @param name normalized name
     * @return {@code true} when an enclosing declaration writes the name as a type parameter
     * @since 0.2.0
     */
    private static boolean isRefusedTypeParameter(@NotNull final SyntaxNode reference, @NotNull final String name) {
        for (SyntaxNode node = reference.parent(); node != null; node = node.parent()) {
            for (final SyntaxNode child : node.children()) {
                final SyntaxToken opener = child.kind().equals(XiniKind.ERROR.kind()) ? child.firstToken() : null;
                if (opener == null || !opener.kind().equals(XiniKind.LT.kind())) {
                    continue;
                }
                for (int index = 0; index < child.elementCount(); index++) {
                    if (child.element(index) instanceof final SyntaxToken token
                            && token.kind().equals(XiniKind.IDENT.kind())
                            && ScriptIdentifiers.normalize(token.text()).equals(name)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Finds a value or external declaration when type-namespace lookup failed.
     *
     * @param name normalized reference name
     * @param module qualified module, or {@code null}
     * @return declaration from another namespace, or {@code null}
     */
    @Nullable
    private XiniSymbol findWrongKind(@NotNull final String name, @Nullable final ModuleName module) {
        for (final XiniNamespace namespace : List.of(XiniNamespace.VALUE, XiniNamespace.EXTERN)) {
            final ScriptScopes.Lookup lookup = module == null
                    ? this.scopes.resolve(this.file, name, namespace)
                    : this.scopes.resolveQualifiedWithoutSuggestions(this.file, module, name, namespace);
            if (lookup.resolution() instanceof final Resolution.Found<XiniSymbol> found) {
                return found.symbol();
            }
            if (lookup.resolution() instanceof final Resolution.Inaccessible<XiniSymbol> inaccessible) {
                return inaccessible.symbol();
            }
        }
        return null;
    }

    /**
     * Returns the declaration phrase used in a wrong-kind diagnostic.
     *
     * @param symbol resolved symbol
     * @return stable declaration-kind phrase
     */
    @NotNull
    private static String phraseOf(@NotNull final XiniSymbol symbol) {
        if (symbol instanceof final XiniSymbol.Item item) {
            return item.kind().phrase();
        }
        if (symbol instanceof final XiniSymbol.Import binding) {
            return binding.target().kind().phrase();
        }
        return "constant";
    }

    /**
     * Applies direct optional markers to a lowered base type.
     *
     * <p>A poisoned base retains its earlier diagnostic rather than producing a nested-optional cascade.
     *
     * @param view source type view
     * @param base direct base result
     * @return optionally wrapped result or poison
     */
    @NotNull
    private CheckType applyOptional(@NotNull final TypeView view, @NotNull final CheckType base) {
        if (view.optionalMarks() >= 2 && !base.equals(CheckType.ERROR)) {
            this.nestedOptional(view.syntax().span(), base.name());
            return CheckType.ERROR;
        }
        return view.optionalMarks() == 1 && !base.equals(CheckType.ERROR) ? CheckType.optionalOf(base) : base;
    }

    /**
     * Returns direct child views in grammar order.
     *
     * @param view parent view
     * @return immutable child list
     */
    @NotNull
    private List<TypeView> children(@NotNull final TypeView view) {
        if (view instanceof final NamedTypeView named) {
            return named.arguments();
        }
        if (view instanceof final TupleTypeView tuple) {
            return tuple.elements();
        }
        if (view instanceof final ParenTypeView parenthesized) {
            return parenthesized.inner() == null ? List.of() : List.of(parenthesized.inner());
        }
        final FunctionTypeView function = (FunctionTypeView) view;
        final List<TypeView> parameters = function.parameters();
        final List<TypeView> result = new ArrayList<>(parameters.size() + 1);
        int visited = 0;
        for (final TypeView parameter : parameters) {
            if ((visited++ & 0xff) == 0) {
                this.cancellation.checkCancelled();
            }
            result.add(parameter);
        }
        if (function.returnType() != null) {
            result.add(function.returnType());
        }
        return List.copyOf(result);
    }

    /**
     * Reads ordered lowered child results.
     *
     * @param views child views
     * @param lowered result table
     * @return immutable checker-type list
     */
    @NotNull
    private List<CheckType> results(@NotNull final List<? extends TypeView> views,
                                    @NotNull final Map<TypeView, CheckType> lowered) {
        final List<CheckType> result = new ArrayList<>(views.size());
        int visited = 0;
        for (final TypeView view : views) {
            if ((visited++ & 0xff) == 0) {
                this.cancellation.checkCancelled();
            }
            result.add(result(view, lowered));
        }
        return List.copyOf(result);
    }

    /**
     * Reads one required child result.
     *
     * @param view child view
     * @param lowered result table
     * @return child result
     */
    @NotNull
    private static CheckType result(@NotNull final TypeView view,
                                    @NotNull final Map<TypeView, CheckType> lowered) {
        return Objects.requireNonNull(lowered.get(view), "lowered child");
    }

    /**
     * Emits the structural-limit diagnostic for one lowered type.
     *
     * @param span complete source type span
     */
    @SuppressWarnings("CheckReturnValue")
    private void typeTooLarge(@NotNull final Span span) {
        if (this.reserve()) {
            this.diagnostics.emit(Diagnostic.builder(XiniScriptCodes.TYPE_TOO_LARGE,
                            XiniScriptCodes.TYPE_TOO_LARGE.message())
                    .primary(span, null)
                    .build());
        }
    }

    /**
     * Emits an unknown-type diagnostic with a bounded hint.
     *
     * @param span reference span
     * @param name normalized name
     * @param repair the import of the name or a similar name, or {@code null}
     */
    @SuppressWarnings("CheckReturnValue")
    private void unknownType(@NotNull final Span span, @NotNull final String name,
                             @Nullable final Repair repair) {
        if (!this.reserve()) {
            return;
        }
        final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.UNKNOWN_TYPE,
                        XiniScriptCodes.UNKNOWN_TYPE.message(Arg.code("name", name)))
                .primary(span, null);
        final String builtInHint = switch (name) {
            case "Any" ->
                    "`Any` only declares what all types share; use `Value` for a value whose type is not known";
            case "Option" -> "write `T?` for a value that may be missing";
            default -> TypeNames.hint(name);
        };
        if (builtInHint != null) {
            builder.help(builtInHint);
        } else if (repair != null) {
            repair.addTo(builder);
        }
        this.diagnostics.emit(builder.build());
    }

    /**
     * Emits a wrong-kind diagnostic.
     *
     * @param span reference span
     * @param expected expected kind phrase
     * @param kind actual kind phrase
     * @param name normalized name
     */
    @SuppressWarnings("CheckReturnValue")
    private void wrongKind(@NotNull final Span span, @NotNull final String expected, @NotNull final String kind,
                           @NotNull final String name) {
        if (this.reserve()) {
            this.diagnostics.emit(Diagnostic.builder(XiniScriptCodes.WRONG_KIND,
                            XiniScriptCodes.WRONG_KIND.message(Arg.text("expected", expected), Arg.text("kind", kind),
                                    Arg.code("name", name)))
                    .primary(span, null)
                    .build());
        }
    }

    /**
     * Emits a wrong-argument-count diagnostic.
     *
     * @param span complete type span
     * @param name constructor name
     * @param expected expected arity
     * @param found actual arity
     */
    @SuppressWarnings("CheckReturnValue")
    private void wrongArguments(@NotNull final Span span, @NotNull final String name, final int expected,
                                final int found) {
        if (this.reserve()) {
            this.diagnostics.emit(ArgumentReports.wrongCount(span, name, expected, found));
        }
    }

    /**
     * Emits a nested-optional diagnostic.
     *
     * @param span complete type span
     * @param type bounded base type name
     */
    @SuppressWarnings("CheckReturnValue")
    private void nestedOptional(@NotNull final Span span, @NotNull final String type) {
        if (this.reserve()) {
            this.diagnostics.emit(Diagnostic.builder(XiniScriptCodes.NESTED_OPTIONAL,
                            XiniScriptCodes.NESTED_OPTIONAL.message(Arg.code("type", type),
                                    Arg.code("optional", "(" + type + "?)?")))
                    .primary(span, null)
                    .build());
        }
    }

    /**
     * Reports a path into the library module in a file whose version has no such path.
     *
     * @param view the type, which has a qualifier
     * @param name normalized type name
     * @return whether the type was such a path
     * @since 0.2.0
     */
    @SuppressWarnings("CheckReturnValue")
    private boolean needsVersion(@NotNull final NamedTypeView view, @NotNull final String name) {
        final int minor = this.scopes.minor(this.file);
        if (minor >= PreludeNames.RANKED_SINCE || !ReservedModules.isPrelude(
                String.join(".", view.qualifier().stream().map(SyntaxToken::text).toList()))) {
            return false;
        }
        if (this.reserve()) {
            this.diagnostics.emit(PreludeReports.needsVersion(view.syntax().span(), PreludeNames.path(name),
                    PreludeNames.RANKED_SINCE, minor).build());
        }
        return true;
    }

    /**
     * Emits an invisible-module diagnostic.
     *
     * @param span module or qualified type span
     * @param written span of the module spelling
     * @param module module spelling
     * @param name normalized name of the type, or {@code null} for a spelling that no module can have
     */
    @SuppressWarnings("CheckReturnValue")
    private void moduleNotVisible(@NotNull final Span span, @NotNull final Span written,
                                  @NotNull final String module, @Nullable final String name) {
        if (!this.reserve()) {
            return;
        }
        final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.MODULE_NOT_VISIBLE,
                        XiniScriptCodes.MODULE_NOT_VISIBLE.message(Arg.text("what", ModuleHints.MODULE),
                                Arg.code("module", module)))
                .primary(span, null);
        if (!this.masked) {
            ModuleHints.moduleRepair(written, name == null ? List.of()
                    : ModuleHints.modules(this.scopes, this.file, module, need(name))).addTo(builder);
        }
        this.diagnostics.emit(builder.build());
    }

    /**
     * Describes the export that a type position needs.
     *
     * @param name normalized name
     * @return a type of any kind with this name
     * @since 0.2.0
     */
    @NotNull
    private static ModuleHints.Need need(@NotNull final String name) {
        return new ModuleHints.Need(name, XiniNamespace.TYPE, item -> true);
    }

    /**
     * Emits an inaccessible-type diagnostic.
     *
     * @param span type span
     * @param name normalized type name
     * @param module module spelling or scope phrase
     * @param scriptsDisabled whether the target file has no analysed script declarations
     */
    @SuppressWarnings("CheckReturnValue")
    private void privateItem(@NotNull final Span span, @NotNull final String name, @NotNull final String module,
                             final boolean scriptsDisabled) {
        if (!this.reserve()) {
            return;
        }
        final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.PRIVATE_ITEM,
                        XiniScriptCodes.PRIVATE_ITEM.message(Arg.code("name", name), Arg.code("module", module)))
                .primary(span, null);
        if (scriptsDisabled) {
            builder.note("scripts are not enabled in `" + module + "`");
        }
        this.diagnostics.emit(builder.build());
    }

    /**
     * Reserves one shared diagnostic slot.
     *
     * @return whether the caller may emit
     */
    private boolean reserve() {
        if (this.reportCount[0] >= MAX_DIAGNOSTICS) {
            return false;
        }
        this.reportCount[0]++;
        return true;
    }

    /**
     * Stores one iterative type-walk frame.
     *
     * @param view current type view
     * @param expanded whether direct children were processed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Frame(@NotNull TypeView view, boolean expanded) {
        /**
         * Validates the retained view.
         *
         * @throws NullPointerException if {@code view} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Frame {
            Objects.requireNonNull(view, "view");
        }
    }
}
