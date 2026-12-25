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

import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.DecodedString;
import de.splatgames.aether.xini.model.value.StringLiterals;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.check.TypeChecker;
import de.splatgames.aether.xini.script.diagnostic.XiniScriptCodes;
import de.splatgames.aether.xini.script.internal.syntax.ScriptNodes;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.ScriptScopes;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.ExternBindings;
import de.splatgames.aether.xini.script.type.ExternDeclarations;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import de.splatgames.aether.xini.script.type.HostGrants;
import de.splatgames.aether.xini.script.type.HostSignature;
import de.splatgames.aether.xini.script.type.TypeMembers;
import de.splatgames.aether.xini.script.type.TypeRules;
import de.splatgames.aether.xini.script.type.TypeTable;
import de.splatgames.aether.xini.script.type.TypeVerdict;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.declaration.ExternCapabilityDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ExternFnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ParamListView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ParamView;
import de.splatgames.aether.xini.syntax.view.script.type.TypeView;
import de.splatgames.aether.xini.syntax.view.value.StringValueView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Matches the host functions and capabilities that the files of a load declare against the grants of the host.
 *
 * <p>Only a declaration that is correct on its own is matched. One that already has a diagnostic gets no second one and
 * no binding. The host registers types by name, and a name means what it means in the file that declares the function.
 *
 * <h2>Thread safety</h2>
 * One mutable matcher is confined to a provider invocation. The resulting {@link ExternBindings} is immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ExternMatcher {
    /**
     * Most type names that one note lists.
     */
    private static final int MAX_PLACES = 5;
    /**
     * Query context.
     */
    @NotNull private final QueryContext context;
    /**
     * Load key.
     */
    @NotNull private final LoadKey key;
    /**
     * Grants of the host.
     */
    @NotNull private final HostGrants grants;
    /**
     * Name scopes of the load.
     */
    @NotNull private final ScriptScopes scopes;
    /**
     * Lowered types and signatures of the load.
     */
    @NotNull private final TypeTable types;
    /**
     * Bound functions in file and source order.
     */
    @NotNull private final List<ExternBindings.Function> functions = new ArrayList<>();
    /**
     * Files that get the clock.
     */
    @NotNull private final Set<ResourceId> clocks = new HashSet<>();
    /**
     * Files that get random numbers.
     */
    @NotNull private final Set<ResourceId> randoms = new HashSet<>();
    /**
     * Readable variables by file.
     */
    @NotNull private final Map<ResourceId, Set<String>> variables = new LinkedHashMap<>();
    /**
     * Meanings of registered type names in the current file; a missing type is stored as an empty list.
     */
    @NotNull private final Map<String, List<CheckType>> meanings = new HashMap<>();
    /**
     * Verdicts about parameter types; many functions share one type.
     */
    @NotNull private final Map<CheckType, TypeVerdict> parameterVerdicts = new HashMap<>();
    /**
     * Verdicts about result types.
     */
    @NotNull private final Map<CheckType, TypeVerdict> resultVerdicts = new HashMap<>();
    /**
     * Declared types with the memory of those that can cross.
     */
    @NotNull private final CrossingTypes crossing;
    /**
     * Number of diagnostics emitted for the current file.
     */
    private int reportCount;
    /**
     * Number of elements visited for cancellation polling.
     */
    private int visited;

    /**
     * Reads the inputs of one match.
     *
     * @param context query context
     * @param key load key
     */
    private ExternMatcher(@NotNull final QueryContext context, @NotNull final LoadKey key) {
        this.context = context;
        this.key = key;
        final HostGrants granted = context.inputOrNull(XiniScriptQueries.HOST_GRANTS, key);
        this.grants = granted == null ? HostGrants.NONE : granted;
        this.scopes = context.get(XiniScriptQueries.SCOPES, key);
        this.types = context.get(XiniScriptQueries.TYPE_TABLE, key);
        this.crossing = new CrossingTypes(this.types);
    }

    /**
     * Matches every analysed file of one load.
     *
     * @param context query context
     * @param key load key
     * @return immutable bindings
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static ExternBindings match(@NotNull final QueryContext context, @NotNull final LoadKey key) {
        final ExternMatcher matcher = new ExternMatcher(Objects.requireNonNull(context, "context"),
                Objects.requireNonNull(key, "key"));
        for (final ResourceId file : matcher.scopes.analysedFiles()) {
            matcher.poll();
            matcher.matchFile(file);
        }
        return ExternBindings.create(matcher.functions, matcher.clocks, matcher.randoms, matcher.variables);
    }

    /**
     * Matches the declarations of one file.
     *
     * @param file analysed file
     */
    private void matchFile(@NotNull final ResourceId file) {
        final FileKey fileKey = new FileKey(this.key, file);
        final SyntaxNode root = Objects.requireNonNull(
                this.context.get(XiniScriptQueries.SCRIPT_SYNTAX, fileKey).tree(), "syntax.tree").root();
        final ScriptItems items = this.context.get(XiniScriptQueries.SCRIPT_ITEMS, fileKey);
        final ExternDeclarations externs = this.context.get(XiniScriptQueries.EXTERN_DECLARATIONS, fileKey);
        final QuantityTypes quantities = this.context.get(XiniModelQueries.QUANTITY_TYPES, fileKey);
        this.meanings.clear();
        this.reportCount = 0;
        for (final ScriptItems.Declaration declaration : items.declarations()) {
            this.poll();
            if (declaration.isAccepted() && declaration.symbol().kind() == ItemKind.EXTERN_FN
                    && ScriptNodes.itemAt(root, declaration.span().range())
                            instanceof final ExternFnDeclView function) {
                this.matchFunction(declaration, function, externs, quantities);
            }
        }
        for (final ScriptItems.Declaration declaration : items.capabilities()) {
            this.poll();
            if (declaration.isAccepted()
                    && ScriptNodes.itemAt(root, declaration.span().range())
                            instanceof final ExternCapabilityDeclView capability
                    && capability.isWellFormed()) {
                this.matchCapability(file, capability, externs);
            }
        }
    }

    /**
     * Matches one accepted host function.
     *
     * @param declaration accepted declaration
     * @param view declaration view
     * @param externs declarations of the file
     * @param quantities quantity types of the file
     */
    private void matchFunction(@NotNull final ScriptItems.Declaration declaration,
                               @NotNull final ExternFnDeclView view, @NotNull final ExternDeclarations externs,
                               @NotNull final QuantityTypes quantities) {
        final FunctionSignature declared = this.types.signature(declaration.symbol());
        if (declared == null || !view.isWellFormed() || !this.canCross(view, declared)) {
            return;
        }
        final String name = declaration.symbol().name().text();
        final HostSignature registered = this.grants.functions().find(name);
        if (registered == null) {
            this.report(Diagnostic.builder(XiniScriptCodes.HOST_FUNCTION_NOT_REGISTERED,
                            XiniScriptCodes.HOST_FUNCTION_NOT_REGISTERED.message(Arg.code("name", name)))
                    .primary(declaration.nameSpan(), null));
            return;
        }
        final List<CheckType> parameters = new ArrayList<>(registered.parameters().size());
        for (final XiniType parameter : registered.parameters()) {
            this.poll();
            parameters.add(CheckType.of(parameter));
        }
        final CheckType registeredType = CheckType.functionOf(parameters, registered.result().toCheckType());
        switch (this.compare(declaration.symbol().file(), quantities, registeredType, declared.functionType())) {
            case EQUAL -> this.functions.add(new ExternBindings.Function(declaration.symbol(), declared, registered,
                    externs.isVolatile(name)));
            case DIFFERENT -> this.reportDifference(declaration, quantities, registeredType,
                    declared.functionType());
            case UNDECIDED -> {
            }
        }
    }

    /**
     * Decides whether the signature is complete and every type of it can cross the host boundary.
     *
     * @param view declaration view
     * @param declared lowered signature
     * @return whether the declaration can be matched; every refusal is reported here or was reported before
     */
    private boolean canCross(@NotNull final ExternFnDeclView view, @NotNull final FunctionSignature declared) {
        final ParamListView list = view.parameters();
        final List<ParamView> written = list == null ? List.of() : list.parameters();
        final List<FunctionSignature.Parameter> lowered = declared.parameters();
        if (list == null || written.size() != lowered.size() || declared.result().hasError()
                || (view.returnType() == null && view.syntax().token(XiniKind.ARROW.kind()) != null)) {
            return false;
        }
        for (final FunctionSignature.Parameter parameter : lowered) {
            this.poll();
            if (parameter.type().hasError()) {
                return false;
            }
        }
        boolean accepted = true;
        for (int index = 0; index < lowered.size(); index++) {
            this.poll();
            accepted &= this.accept(this.parameterVerdict(lowered.get(index).type()),
                    written.get(index).type());
        }
        return this.accept(this.resultVerdict(declared.result()), view.returnType()) && accepted;
    }

    /**
     * Decides once for each type whether a parameter can have it.
     *
     * @param type declared parameter type
     * @return verdict about the type
     */
    @NotNull
    private TypeVerdict parameterVerdict(@NotNull final CheckType type) {
        final TypeVerdict known = this.parameterVerdicts.get(type);
        if (known != null) {
            return known;
        }
        final TypeVerdict verdict = this.crossing.decided(TypeRules.hostParameter(type, this.crossing));
        this.parameterVerdicts.put(type, verdict);
        return verdict;
    }

    /**
     * Decides once for each type whether a host function can return it.
     *
     * @param type declared result type
     * @return verdict about the type
     */
    @NotNull
    private TypeVerdict resultVerdict(@NotNull final CheckType type) {
        final TypeVerdict known = this.resultVerdicts.get(type);
        if (known != null) {
            return known;
        }
        final TypeVerdict verdict = this.crossing.decided(TypeRules.hostResult(type, this.crossing));
        this.resultVerdicts.put(type, verdict);
        return verdict;
    }

    /**
     * Reports a type that cannot cross the host boundary.
     *
     * @param verdict verdict about the type
     * @param view written type, or {@code null} for an omitted result
     * @return whether the type is accepted
     */
    private boolean accept(@NotNull final TypeVerdict verdict, @Nullable final TypeView view) {
        if (verdict.isAccepted()) {
            return true;
        }
        if (verdict.isReportable() && view != null) {
            this.report(Diagnostic.builder(XiniScriptCodes.TYPE_NOT_HOST_PASSABLE,
                            XiniScriptCodes.TYPE_NOT_HOST_PASSABLE.message(Arg.text("type", verdict.phrase())))
                    .primary(TypeChecker.spansLines(view.syntax())
                            ? TypeChecker.firstLine(Objects.requireNonNull(view.syntax().firstToken(), "firstToken"))
                            : view.syntax().span(), null));
        }
        return false;
    }

    /**
     * Compares a registered type with a declared one.
     *
     * <p>The walk keeps its own stack. It never builds a type, so a registration of any shape is compared and none can
     * fail. A name of the host that the file does not know is a difference.
     *
     * @param file declaring file
     * @param quantities quantity types of the file
     * @param registered registered function type with unresolved names
     * @param declared lowered function type without an error
     * @return the outcome; {@link Comparison#DIFFERENT} wins over {@link Comparison#UNDECIDED}
     */
    @NotNull
    private Comparison compare(@NotNull final ResourceId file, @NotNull final QuantityTypes quantities,
                               @NotNull final CheckType registered, @NotNull final CheckType declared) {
        Comparison result = Comparison.EQUAL;
        final ArrayDeque<CheckType> pending = new ArrayDeque<>();
        pending.push(declared);
        pending.push(registered);
        while (!pending.isEmpty()) {
            this.poll();
            final CheckType left = pending.pop();
            final CheckType right = pending.pop();
            final XiniType atom = left.atom();
            if (atom != null && isNamed(atom)) {
                final CheckType meaning = this.meaning(file, quantities, atom.name());
                if (meaning == null) {
                    return Comparison.DIFFERENT;
                }
                if (meaning.hasError()) {
                    result = Comparison.UNDECIDED;
                } else if (!meaning.equals(right)) {
                    return Comparison.DIFFERENT;
                }
                continue;
            }
            final List<CheckType> inner = left.arguments();
            final List<CheckType> other = right.arguments();
            if (left.form() != right.form() || !Objects.equals(atom, right.atom()) || inner.size() != other.size()) {
                return Comparison.DIFFERENT;
            }
            for (int index = 0; index < inner.size(); index++) {
                pending.push(other.get(index));
                pending.push(inner.get(index));
            }
        }
        return result;
    }

    /**
     * Reports whether a registered atom is a name that the file gives its meaning.
     *
     * @param atom registered atom
     * @return whether the atom is neither built in nor a quantity type
     */
    private static boolean isNamed(@NotNull final XiniType atom) {
        return atom.baseType() == null && XiniType.builtIn(atom.name()) == null;
    }

    /**
     * Returns the meaning of a type name in the current file.
     *
     * @param file declaring file
     * @param quantities quantity types of the file
     * @param name registered type name
     * @return type with aliases followed, a poisoned type when its declaration is in error, or {@code null} when the
     *         file knows no type of that name
     */
    @Nullable
    private CheckType meaning(@NotNull final ResourceId file, @NotNull final QuantityTypes quantities,
                              @NotNull final String name) {
        List<CheckType> known = this.meanings.get(name);
        if (known == null) {
            final CheckType resolved = this.resolve(file, quantities, name);
            known = resolved == null ? List.of() : List.of(resolved);
            this.meanings.put(name, known);
        }
        return known.isEmpty() ? null : known.getFirst();
    }

    /**
     * Resolves a type name in the order in which a written type is resolved.
     *
     * @param file declaring file
     * @param quantities quantity types of the file
     * @param name registered type name
     * @return type, poisoned type or {@code null}
     */
    @Nullable
    private CheckType resolve(@NotNull final ResourceId file, @NotNull final QuantityTypes quantities,
                              @NotNull final String name) {
        final QuantityDeclaration quantity = quantities.find(name);
        if (quantity != null) {
            return quantity.isPoisoned() ? CheckType.ERROR : CheckType.quantity(quantity);
        }
        if (!(this.scopes.resolve(file, name, XiniNamespace.TYPE).resolution()
                instanceof final Resolution.Found<XiniSymbol> found)) {
            return null;
        }
        if (found.symbol() instanceof final XiniSymbol.Import binding) {
            return this.types.typeOf(binding.target());
        }
        return found.symbol() instanceof final XiniSymbol.Item item ? this.types.typeOf(item) : null;
    }

    /**
     * Reports a registration whose signature differs from the declaration.
     *
     * <p>Two signatures can differ and read the same. A note then says where, and a help names the import that gives
     * the host's name the declared type.
     *
     * @param declaration accepted declaration
     * @param quantities quantity types of the file
     * @param registered registered function type with the names that the host gave
     * @param declared declared function type
     */
    private void reportDifference(@NotNull final ScriptItems.Declaration declaration,
                                  @NotNull final QuantityTypes quantities, @NotNull final CheckType registered,
                                  @NotNull final CheckType declared) {
        final String name = declaration.symbol().name().text();
        final String registeredText = registered.name();
        final String declaredText = declared.name();
        final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.HOST_SIGNATURE_DIFFERS,
                        XiniScriptCodes.HOST_SIGNATURE_DIFFERS.message(Arg.code("name", name),
                                Arg.code("declared", declaredText), Arg.code("registered", registeredText)))
                .primary(declaration.nameSpan(), null);
        if (!declaredText.equals(registeredText) || this.reportCount >= TypeChecker.MAX_DIAGNOSTICS) {
            this.report(builder);
            return;
        }
        final ResourceId file = declaration.symbol().file();
        final Set<CheckType> places = this.hiddenPlaces(file, quantities, registered, declared);
        final Diagnostic.Builder noted = builder.note(
                this.hiddenDifference(file, quantities, places, registered, declared));
        final String help = this.importHelp(file, quantities, places);
        this.report(help == null ? noted : noted.help(help));
    }

    /**
     * Finds the import that lets a name of the host mean the declared type.
     *
     * @param file declaring file
     * @param quantities quantity types of the file
     * @param places types that differ from a registered type of the same name
     * @return help for the first type of another module whose name the file does not know, or {@code null}
     */
    @Nullable
    private String importHelp(@NotNull final ResourceId file, @NotNull final QuantityTypes quantities,
                              @NotNull final Set<CheckType> places) {
        for (final CheckType place : places) {
            this.poll();
            final XiniSymbol.Item declaration = place.declaration();
            final ResourceId home = declaration == null ? place.origin() : declaration.file();
            final String name = Objects.requireNonNull(place.atom(), "place.atom").name();
            if (home == null || home.equals(file) || this.meaning(file, quantities, name) != null) {
                continue;
            }
            final ModuleName module = this.context.get(XiniModelQueries.HEADER, new FileKey(this.key, home))
                    .moduleName();
            if (module != null) {
                return "import the type with `use " + ExternCollector.bounded(module + "::" + name) + ";`";
            }
        }
        return null;
    }

    /**
     * Collects the types that differ from a registered type of the same name.
     *
     * @param file declaring file
     * @param quantities quantity types of the file
     * @param registered registered function type with unresolved names
     * @param declared declared function type that differs from it
     * @return the types in the order of the signature, empty when no name stands for two types
     */
    @NotNull
    private Set<CheckType> hiddenPlaces(@NotNull final ResourceId file, @NotNull final QuantityTypes quantities,
                                        @NotNull final CheckType registered, @NotNull final CheckType declared) {
        final Set<CheckType> places = new LinkedHashSet<>();
        final ArrayDeque<CheckType> pending = new ArrayDeque<>();
        pending.push(declared);
        pending.push(registered);
        while (!pending.isEmpty()) {
            this.poll();
            final CheckType left = pending.pop();
            final CheckType right = pending.pop();
            final XiniType atom = left.atom();
            final XiniType other = right.atom();
            if (atom != null && other != null) {
                if (atom.name().equals(other.name())
                        && this.compare(file, quantities, left, right) == Comparison.DIFFERENT) {
                    // a registered structure has no home; against a quantity type only its units can differ
                    places.add(isNamed(atom) || right.declaration() != null ? right : left);
                }
                continue;
            }
            for (int index = Math.min(left.arguments().size(), right.arguments().size()) - 1; index >= 0; index--) {
                pending.push(right.arguments().get(index));
                pending.push(left.arguments().get(index));
            }
        }
        return places;
    }

    /**
     * Describes the difference of two signatures that have the same text.
     *
     * <p>Either a name stands for two types, or the text of a long signature was cut before the difference.
     *
     * @param file declaring file
     * @param quantities quantity types of the file
     * @param places types that differ from a registered type of the same name
     * @param registered registered function type with unresolved names
     * @param declared declared function type that differs from it
     * @return text of the note
     */
    @NotNull
    private String hiddenDifference(@NotNull final ResourceId file, @NotNull final QuantityTypes quantities,
                                    @NotNull final Set<CheckType> places, @NotNull final CheckType registered,
                                    @NotNull final CheckType declared) {
        if (places.isEmpty()) {
            return this.cutDifference(file, quantities, registered.arguments(), declared.arguments());
        }
        final StringBuilder text = new StringBuilder("the declaration uses ");
        int shown = 0;
        for (final CheckType place : places) {
            if (shown == MAX_PLACES) {
                break;
            }
            text.append(shown == 0 ? "" : ", ").append(this.origin(file, place));
            shown++;
        }
        if (places.size() > shown) {
            text.append(" and ").append(places.size() - shown).append(" more");
        }
        return text.append("; a type name of the host means the type of that name in this file").toString();
    }

    /**
     * Describes the first difference behind the end of two cut texts.
     *
     * @param file declaring file
     * @param quantities quantity types of the file
     * @param registered registered parameter types, followed by the result type
     * @param declared declared parameter types, followed by the result type
     * @return text of the note
     */
    @NotNull
    private String cutDifference(@NotNull final ResourceId file, @NotNull final QuantityTypes quantities,
                                 @NotNull final List<CheckType> registered, @NotNull final List<CheckType> declared) {
        if (registered.size() != declared.size()) {
            return "the declaration has " + (declared.size() - 1) + " parameters, the registration has "
                    + (registered.size() - 1);
        }
        int index = 0;
        while (index < declared.size() - 1 && this.compare(file, quantities, registered.get(index),
                declared.get(index)) != Comparison.DIFFERENT) {
            this.poll();
            index++;
        }
        return "the first difference is " + (index == declared.size() - 1 ? "the result" : "parameter " + (index + 1))
                + ": declared `" + declared.get(index).name() + "`, registered `" + registered.get(index).name() + "`";
    }

    /**
     * Names a type together with the place of its declaration.
     *
     * <p>A declared struct or enum and a quantity type of a unit declaration are named with their file; a quantity
     * type that the host registered by its structure has no file and differs in its units.
     *
     * @param file file that uses the type
     * @param type declared type, quantity type of a unit declaration or registered quantity type
     * @return name and module, as a note shows them
     */
    @NotNull
    private String origin(@NotNull final ResourceId file, @NotNull final CheckType type) {
        final String name = "`" + ExternCollector.bounded(Objects.requireNonNull(type.atom(), "type.atom").name())
                + "`";
        final XiniSymbol.Item declaration = type.declaration();
        final ResourceId home = declaration == null ? type.origin() : declaration.file();
        if (home == null) {
            return "the quantity type " + name + " with other units";
        }
        if (home.equals(file)) {
            return name + " of this file";
        }
        final ModuleName module = this.context.get(XiniModelQueries.HEADER, new FileKey(this.key, home)).moduleName();
        // a type of another file is reached through its module, so there is one unless the header is in error
        return name + (module == null ? " of another file"
                : " of module `" + ExternCollector.bounded(module.toString()) + "`");
    }

    /**
     * Matches one capability request.
     *
     * @param file declaring file
     * @param view accepted, complete request
     * @param externs declarations of the file
     */
    private void matchCapability(@NotNull final ResourceId file, @NotNull final ExternCapabilityDeclView view,
                                 @NotNull final ExternDeclarations externs) {
        final SyntaxToken token = view.nameToken();
        if (token == null) {
            return;
        }
        switch (token.text()) {
            case "clock" -> this.matchSwitch(file, token.span(), externs.clock(), "clock", this.grants.grantsClock(),
                    this.clocks);
            case "random" -> this.matchSwitch(file, token.span(), externs.random(), "random",
                    this.grants.grantsRandom(), this.randoms);
            case "env" -> {
                for (final SyntaxToken argument : view.arguments()) {
                    this.poll();
                    this.matchVariable(file, argument, externs);
                }
            }
            default -> {
            }
        }
    }

    /**
     * Matches a capability that is either granted or not.
     *
     * @param file declaring file
     * @param span span of the request
     * @param first span of the first request in the file
     * @param name capability name
     * @param granted whether the host grants the capability
     * @param bound files that get the capability
     */
    private void matchSwitch(@NotNull final ResourceId file, @NotNull final Span span, @Nullable final Span first,
                             @NotNull final String name, final boolean granted,
                             @NotNull final Set<ResourceId> bound) {
        if (!span.equals(first)) {
            return;
        }
        if (granted) {
            bound.add(file);
        } else {
            this.reportDenied(span, name);
        }
    }

    /**
     * Matches one requested environment variable.
     *
     * @param file declaring file
     * @param token name literal
     * @param externs declarations of the file
     */
    private void matchVariable(@NotNull final ResourceId file, @NotNull final SyntaxToken token,
                               @NotNull final ExternDeclarations externs) {
        final DecodedString decoded = StringLiterals.decode(StringValueView.Form.STRING, token.text());
        final ExternDeclarations.Variable variable = decoded.isDecoded() ? externs.variable(decoded.value()) : null;
        if (variable == null || !variable.span().equals(token.span())) {
            return;
        }
        if (this.grants.grantsVariable(variable.name())) {
            this.variables.computeIfAbsent(file, ignored -> new HashSet<>()).add(variable.name());
        } else {
            this.reportDenied(variable.span(), "env(" + ExternCollector.bounded(variable.written()) + ")");
        }
    }

    /**
     * Reports a capability that the host does not grant.
     *
     * @param span span of the request
     * @param name capability as written
     */
    private void reportDenied(@NotNull final Span span, @NotNull final String name) {
        this.report(Diagnostic.builder(XiniScriptCodes.CAPABILITY_NOT_GRANTED,
                XiniScriptCodes.CAPABILITY_NOT_GRANTED.message(Arg.code("name", name))).primary(span, null));
    }

    /**
     * Emits a diagnostic while the bound of the current file allows it.
     *
     * @param builder complete diagnostic
     */
    @SuppressWarnings("CheckReturnValue")
    private void report(@NotNull final Diagnostic.Builder builder) {
        if (this.reportCount < TypeChecker.MAX_DIAGNOSTICS) {
            this.reportCount++;
            this.context.diagnostics().emit(builder.build());
        }
    }

    /**
     * Checks cancellation once for a group of visited elements.
     */
    private void poll() {
        if ((this.visited++ & 0xff) == 0) {
            this.context.checkCancelled();
        }
    }

    /**
     * Gives the members of declared types, but those of a type that can cross the host boundary only once.
     *
     * <p>Such a type can be part of any other type that crosses. Without this memory every function and every type that
     * mentions a large struct would walk all its fields again. The bound on the steps of one rule therefore counts a
     * declared type once for a load, not once for each use.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CrossingTypes implements TypeMembers {
        /**
         * Types of the load.
         */
        @NotNull private final TypeMembers types;
        /**
         * Declared types whose members can all cross.
         */
        @NotNull private final Set<CheckType> accepted = new HashSet<>();
        /**
         * Declared types that the current rule looked into.
         */
        @NotNull private final List<CheckType> visited = new ArrayList<>();

        /**
         * Starts without a decided type.
         *
         * @param types types of the load
         */
        private CrossingTypes(@NotNull final TypeMembers types) {
            this.types = types;
        }

        /**
         * Returns the members of a declared type that still need a look.
         *
         * @param declared declared type
         * @return member types, empty for a type that is known to cross, or {@code null} without a usable declaration
         */
        @Nullable
        @Override
        public List<CheckType> members(@NotNull final CheckType declared) {
            if (this.accepted.contains(declared)) {
                return List.of();
            }
            this.visited.add(declared);
            return this.types.members(declared);
        }

        /**
         * Reports whether a type is an enumeration of unit variants.
         *
         * @param declared declared type
         * @return whether every variant has unit form
         */
        @Override
        public boolean isPlainEnum(@NotNull final CheckType declared) {
            return this.types.isPlainEnum(declared);
        }

        /**
         * Ends one rule and remembers the types of an accepted one.
         *
         * @param verdict verdict of the rule
         * @return the verdict
         */
        @NotNull
        private TypeVerdict decided(@NotNull final TypeVerdict verdict) {
            if (verdict.isAccepted()) {
                this.accepted.addAll(this.visited);
            }
            this.visited.clear();
            return verdict;
        }
    }

    /**
     * Describes the outcome of a comparison.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Comparison {
        /**
         * The registration has the declared types.
         */
        EQUAL,
        /**
         * At least one type differs.
         */
        DIFFERENT,
        /**
         * Nothing differs, but a registered name belongs to a declaration that is in error.
         */
        UNDECIDED
    }
}
