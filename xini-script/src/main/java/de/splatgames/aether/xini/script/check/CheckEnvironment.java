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

package de.splatgames.aether.xini.script.check;

import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.analysis.scope.Scope;
import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.script.check.internal.CheckAccess;
import de.splatgames.aether.xini.script.hir.HirFunction;
import de.splatgames.aether.xini.script.hir.HirMethod;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ScriptScopes;
import de.splatgames.aether.xini.script.name.UseSite;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.name.internal.NameAccess;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.ExternDeclarations;
import de.splatgames.aether.xini.script.type.PreludeNames;
import de.splatgames.aether.xini.script.type.TypeTable;
import de.splatgames.aether.xini.syntax.view.script.declaration.FnDeclView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Bundles everything a type checker needs to know about the file and the load around one body.
 *
 * <p>The environment is a session object: it holds the diagnostic sink and the budget that the checker writes to
 * and charges, so it has no value semantics and no {@code equals}. {@code symbols} is the set of preprocessor symbols
 * active in the file. The budget is the load's; its cancellation token is the one the checker polls.
 *
 * <h2>Thread safety</h2>
 * The instance is not thread-safe. A checker and the environment it runs on belong to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TypeChecker
 */
@ApiStatus.Experimental
public final class CheckEnvironment {

    static {
        CheckAccess.register(new Calls());
    }

    /**
     * File whose bodies are checked.
     */
    @NotNull private final ResourceId file;
    /**
     * Name resolution of the load.
     */
    @NotNull private final ScriptScopes scopes;
    /**
     * Declared types and signatures of the load.
     */
    @NotNull private final TypeTable types;
    /**
     * Preprocessor symbols active in the file.
     */
    @NotNull private final XiniSymbols symbols;
    /**
     * Annotation lowering seam.
     */
    @NotNull private final TypeAnnotations annotations;
    /**
     * Diagnostic sink.
     */
    @NotNull private final Diagnostics diagnostics;
    /**
     * Work and cancellation budget.
     */
    @NotNull private final Budget budget;
    /**
     * Resolved configuration paths of the body.
     */
    @NotNull private final ConfigurationFacts configuration;
    /**
     * Whether the body belongs to a secret key.
     */
    private final boolean masked;
    /**
     * Whether a mark inside an expression over several lines starts where the expression does.
     *
     * @since 0.2.0
     */
    private final boolean wholeStarts;
    /**
     * Host functions and capabilities that the file declares.
     */
    @NotNull private final ExternDeclarations externs;
    /**
     * Quantity types in scope, computed on the first request and shared by every environment derived from this one,
     * so that a file with many keys computes the list once; empty before the first request.
     */
    @NotNull private final AtomicReference<Scoped> quantities;
    /**
     * Minor version of the language that the file uses.
     *
     * @since 0.2.0
     */
    private final int minor;
    /**
     * Name of the module of a file, which {@code null} says is none.
     *
     * @since 0.2.0
     */
    @NotNull private final Function<ResourceId, String> modules;
    /**
     * Tells whether an item around a place of the file silences a lint.
     *
     * @since 0.2.0
     */
    @NotNull private final BiPredicate<String, Span> allowances;
    /**
     * Collector of what is known at a caret, or {@code null} for an ordinary check.
     *
     * @since 0.2.0
     */
    @Nullable private final CaretRecorder caret;
    /**
     * Gives the place of the file for another import.
     *
     * @since 0.2.0
     */
    @NotNull private final Supplier<List<UseSite>> useSite;

    /**
     * Stores the components.
     *
     * @param file file whose bodies are checked
     * @param scopes name resolution of the load
     * @param types declared types and signatures
     * @param symbols preprocessor symbols active in the file
     * @param annotations annotation lowering seam
     * @param diagnostics diagnostic sink
     * @param budget work and cancellation budget
     * @param configuration resolved configuration paths of the body
     * @param masked whether the body belongs to a secret key
     * @param wholeStarts whether a mark inside an expression over several lines starts where the expression does
     * @param externs host functions and capabilities that the file declares
     * @param quantities the cache of the quantity types in scope
     * @param minor minor version of the language that the file uses
     * @param modules the name of the module of a file, or {@code null} for a file without one
     * @param allowances tells whether an item around a place of the file silences a lint
     * @param caret collector of what is known at a caret, or {@code null} for an ordinary check
     * @param useSite gives the place of the file for another import
     */
    private CheckEnvironment(@NotNull final ResourceId file, @NotNull final ScriptScopes scopes,
                             @NotNull final TypeTable types, @NotNull final XiniSymbols symbols,
                             @NotNull final TypeAnnotations annotations, @NotNull final Diagnostics diagnostics,
                             @NotNull final Budget budget, @NotNull final ConfigurationFacts configuration,
                             final boolean masked, final boolean wholeStarts,
                             @NotNull final ExternDeclarations externs,
                             @NotNull final AtomicReference<Scoped> quantities, final int minor,
                             @NotNull final Function<ResourceId, String> modules,
                             @NotNull final BiPredicate<String, Span> allowances,
                             @Nullable final CaretRecorder caret,
                             @NotNull final Supplier<List<UseSite>> useSite) {
        this.file = file;
        this.scopes = scopes;
        this.types = types;
        this.symbols = symbols;
        this.annotations = annotations;
        this.diagnostics = diagnostics;
        this.budget = budget;
        this.configuration = configuration;
        this.masked = masked;
        this.wholeStarts = wholeStarts;
        this.externs = externs;
        this.quantities = quantities;
        this.minor = minor;
        this.modules = modules;
        this.allowances = allowances;
        this.caret = caret;
        this.useSite = useSite;
    }

    /**
     * Creates an environment.
     *
     * @param file file whose bodies are checked
     * @param scopes name resolution of the load
     * @param types declared types and signatures of the load
     * @param symbols preprocessor symbols active in the file
     * @param annotations seam that lowers type annotations
     * @param diagnostics sink that receives every diagnostic of the checker
     * @param budget budget charged once per node; it also carries the cancellation token
     * @return a new environment
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static CheckEnvironment of(@NotNull final ResourceId file, @NotNull final ScriptScopes scopes,
                                      @NotNull final TypeTable types, @NotNull final XiniSymbols symbols,
                                      @NotNull final TypeAnnotations annotations,
                                      @NotNull final Diagnostics diagnostics, @NotNull final Budget budget) {
        return new CheckEnvironment(Objects.requireNonNull(file, "file"), Objects.requireNonNull(scopes, "scopes"),
                Objects.requireNonNull(types, "types"), Objects.requireNonNull(symbols, "symbols"),
                Objects.requireNonNull(annotations, "annotations"),
                Objects.requireNonNull(diagnostics, "diagnostics"), Objects.requireNonNull(budget, "budget"),
                ConfigurationFacts.NONE, false, false, ExternDeclarations.EMPTY, new AtomicReference<>(), 0,
                unknown -> null,
                (lint, at) -> false, null, List::of);
    }

    /**
     * Returns an environment with the same components and the given configuration.
     *
     * <p>An environment made by {@link #of} knows no configuration; a path in a body is unknown to it.
     *
     * @param configuration resolved paths and key facts of the body that will be checked
     * @return a new environment that shares the sink and the budget with this one
     * @throws NullPointerException if {@code configuration} is {@code null}
     */
    @NotNull
    public CheckEnvironment withConfiguration(@NotNull final ConfigurationFacts configuration) {
        return new CheckEnvironment(this.file, this.scopes, this.types, this.symbols, this.annotations,
                this.diagnostics, this.budget, Objects.requireNonNull(configuration, "configuration"),
                this.masked, this.wholeStarts, this.externs, this.quantities, this.minor, this.modules,
                this.allowances, this.caret,
                this.useSite);
    }

    /**
     * Returns an environment with the same components and the given declarations of the host.
     *
     * <p>An environment made by {@link #of} knows no declaration: a call of the clock, of the random source or of the
     * environment is reported there, and no host function counts as {@code @volatile}. What the host grants plays no
     * part, because a missing grant is a finding of the load and not of a body:
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=checkWithExterns :
     * final ExternDeclarations externs = evaluator.get(XiniScriptQueries.EXTERN_DECLARATIONS, key);
     * final CheckEnvironment environment = CheckEnvironment.of(file, scopes, types, symbols,
     *         annotation -> CheckType.ERROR, diagnostics, Budget.builder().build()).withExterns(externs);
     * final HirFunction checked = TypeChecker.create(environment).checkFunction(function, declaration);
     * return checked.body().type().name();
     * }
     * <!-- @formatter:on -->
     *
     * @param externs host functions and capabilities that the file declares
     * @return a new environment that shares the sink and the budget with this one
     * @throws NullPointerException if {@code externs} is {@code null}
     */
    @NotNull
    public CheckEnvironment withExterns(@NotNull final ExternDeclarations externs) {
        return new CheckEnvironment(this.file, this.scopes, this.types, this.symbols, this.annotations,
                this.diagnostics, this.budget, this.configuration, this.masked, this.wholeStarts,
                Objects.requireNonNull(externs, "externs"), this.quantities, this.minor, this.modules, this.allowances,
                this.caret, this.useSite);
    }

    /**
     * Returns an environment for the body of a {@code secret} key.
     *
     * <p>A literal of such a body is a part of the secret. The checker reports the same mistakes with the same codes,
     * but no diagnostic quotes a literal or a text that is derived from one. Names of keys, functions and types stay.
     *
     * @return a new environment that shares the sink and the budget with this one
     */
    @NotNull
    public CheckEnvironment masked() {
        return new CheckEnvironment(this.file, this.scopes, this.types, this.symbols, this.annotations.masked(),
                this.diagnostics, this.budget, this.configuration, true, this.wholeStarts, this.externs,
                this.quantities, this.minor, this.modules, this.allowances, this.caret,
                this.useSite);
    }

    /**
     * Returns an environment whose marks inside an expression over several lines start where the expression does.
     *
     * <p>It is for a load that writes a secret: the start of a part of an expression would tell how long the literals
     * before it are.
     *
     * @return a new environment that shares the sink and the budget with this one
     * @since 0.2.0
     */
    @NotNull
    CheckEnvironment withWholeStarts() {
        return new CheckEnvironment(this.file, this.scopes, this.types, this.symbols, this.annotations,
                this.diagnostics, this.budget, this.configuration, this.masked, true, this.externs,
                this.quantities, this.minor, this.modules, this.allowances, this.caret, this.useSite);
    }

    /**
     * Returns whether a mark inside an expression over several lines starts where the expression does.
     *
     * @return {@code true} for a secret script and for a load that writes a secret
     * @since 0.2.0
     */
    boolean keepsStarts() {
        return this.wholeStarts || this.masked;
    }

    /**
     * Returns an environment for a file that uses another minor version of the language.
     *
     * <p>An environment made by {@link #of} checks for minor version 0. The version decides which built-in functions
     * and methods exist: {@code to_string} of a list, for example, needs {@code #xini 1.1}. Only the file that contains
     * the body counts. A function that the body calls is checked under the version of its own file.
     *
     * @param minor the minor version that the header of the file names
     * @return a new environment that shares the sink and the budget with this one
     * @throws IllegalArgumentException if {@code minor} is negative
     * @since 0.2.0
     */
    @NotNull
    public CheckEnvironment withMinor(final int minor) {
        if (minor < 0) {
            throw new IllegalArgumentException("minor must not be negative: " + minor);
        }
        return new CheckEnvironment(this.file, this.scopes, this.types, this.symbols, this.annotations,
                this.diagnostics, this.budget, this.configuration, this.masked, this.wholeStarts,
                this.externs, this.quantities, minor,
                this.modules, this.allowances, this.caret,
                this.useSite);
    }

    /**
     * Returns an environment that can tell the module of the files of the load.
     *
     * <p>An environment made by {@link #of} knows no module. The checker asks for it where a result names a type
     * together with its module, which an export has to know, because it does not write the module.
     *
     * @param modules gives the {@code #module} name of a file, or {@code null} for a file without one
     * @return a new environment that shares the sink and the budget with this one
     * @throws NullPointerException if {@code modules} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    public CheckEnvironment withModules(@NotNull final Function<ResourceId, String> modules) {
        return new CheckEnvironment(this.file, this.scopes, this.types, this.symbols, this.annotations,
                this.diagnostics, this.budget, this.configuration, this.masked, this.wholeStarts,
                this.externs, this.quantities,
                this.minor, Objects.requireNonNull(modules, "modules"), this.allowances, this.caret,
                this.useSite);
    }

    /**
     * Returns an environment that knows which lints the items of the file silence.
     *
     * <p>An environment made by {@link #of} knows no such item. The checker asks only where it is about to warn.
     *
     * @param allowances tells for the name of a lint and a place of the file whether an item with
     *        {@code @allow("...")} contains the place
     * @return a new environment that shares the sink and the budget with this one
     * @throws NullPointerException if {@code allowances} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    public CheckEnvironment withAllowances(@NotNull final BiPredicate<String, Span> allowances) {
        return new CheckEnvironment(this.file, this.scopes, this.types, this.symbols, this.annotations,
                this.diagnostics, this.budget, this.configuration, this.masked, this.wholeStarts,
                this.externs, this.quantities,
                this.minor, this.modules, Objects.requireNonNull(allowances, "allowances"), this.caret,
                this.useSite);
    }

    /**
     * Returns an environment whose checker notes what it knows at a caret.
     *
     * @param recorder the collector, which serves one check
     * @return a new environment that shares everything else with this one
     * @throws NullPointerException if {@code recorder} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    CheckEnvironment withCaret(@NotNull final CaretRecorder recorder) {
        return new CheckEnvironment(this.file, this.scopes, this.types, this.symbols, this.annotations,
                this.diagnostics, this.budget, this.configuration, this.masked, this.wholeStarts,
                this.externs, this.quantities,
                this.minor, this.modules, this.allowances, Objects.requireNonNull(recorder, "recorder"),
                this.useSite);
    }

    /**
     * Returns the collector of what is known at a caret.
     *
     * @return the collector, or {@code null} for an ordinary check
     * @since 0.2.0
     */
    @Nullable
    CaretRecorder caret() {
        return this.caret;
    }

    /**
     * Returns an environment that can tell where the file takes another import.
     *
     * <p>An environment made by {@link #of} knows no such place. The checker asks only when it reports a name that an
     * import would bring.
     *
     * @param useSite gives the one place, or nothing for a file that takes no import
     * @return a new environment that shares the sink and the budget with this one
     * @throws NullPointerException if {@code useSite} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    public CheckEnvironment withUseSite(@NotNull final Supplier<List<UseSite>> useSite) {
        return new CheckEnvironment(this.file, this.scopes, this.types, this.symbols, this.annotations,
                this.diagnostics, this.budget, this.configuration, this.masked, this.wholeStarts,
                this.externs, this.quantities,
                this.minor, this.modules, this.allowances, this.caret,
                Objects.requireNonNull(useSite, "useSite"));
    }

    /**
     * Returns what gives the place of the file for another import.
     *
     * @return the source of the place, which computes it when asked
     * @since 0.2.0
     */
    @NotNull
    Supplier<List<UseSite>> useSite() {
        return this.useSite;
    }

    /**
     * Reports whether an item of the file silences a lint at a place.
     *
     * @param lint name of the lint
     * @param at the place, in the file whose bodies are checked
     * @return whether an item with {@code @allow("...")} contains the place
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    public boolean isAllowed(@NotNull final String lint, @NotNull final Span at) {
        return this.allowances.test(Objects.requireNonNull(lint, "lint"), Objects.requireNonNull(at, "at"));
    }

    /**
     * Returns the name of the module of a file.
     *
     * @param file the file
     * @return the module name, or {@code null} if the file has none or the environment does not know it
     * @throws NullPointerException if {@code file} is {@code null}
     * @since 0.2.0
     */
    @Nullable
    public String moduleOf(@NotNull final ResourceId file) {
        return this.modules.apply(Objects.requireNonNull(file, "file"));
    }

    /**
     * Returns the file whose bodies are checked.
     *
     * @return the file identity
     */
    @NotNull
    public ResourceId file() {
        return this.file;
    }

    /**
     * Returns the name resolution of the load.
     *
     * @return the scopes
     */
    @NotNull
    public ScriptScopes scopes() {
        return this.scopes;
    }

    /**
     * Returns the declared types and signatures of the load.
     *
     * @return the type table
     */
    @NotNull
    public TypeTable types() {
        return this.types;
    }

    /**
     * Returns the preprocessor symbols active in the file.
     *
     * @return the symbols
     */
    @NotNull
    public XiniSymbols symbols() {
        return this.symbols;
    }

    /**
     * Returns the seam that lowers type annotations.
     *
     * @return the annotation seam
     */
    @NotNull
    public TypeAnnotations annotations() {
        return this.annotations;
    }

    /**
     * Returns the diagnostic sink.
     *
     * @return the sink the checker reports to
     */
    @NotNull
    public Diagnostics diagnostics() {
        return this.diagnostics;
    }

    /**
     * Returns the budget charged by the checker.
     *
     * @return the budget
     */
    @NotNull
    public Budget budget() {
        return this.budget;
    }

    /**
     * Returns the resolved configuration paths of the body.
     *
     * @return the facts, {@link ConfigurationFacts#NONE} unless the caller supplied others
     */
    @NotNull
    public ConfigurationFacts configuration() {
        return this.configuration;
    }

    /**
     * Returns the host functions and capabilities that the file declares.
     *
     * @return the declarations, {@link ExternDeclarations#EMPTY} unless the caller supplied others
     */
    @NotNull
    public ExternDeclarations externs() {
        return this.externs;
    }

    /**
     * Returns the minor version of the language that the file uses.
     *
     * @return the version, 0 unless the caller supplied another
     * @since 0.2.0
     */
    public int minor() {
        return this.minor;
    }

    /**
     * Returns the quantity types in scope of the file, which decide the type of a unit literal without an expectation.
     *
     * <p>The list holds the file's own unit declarations that are not poisoned, in file order, then the quantity types
     * that the file imports with {@code use}, in import order and renamed ones included. A type imported twice is
     * listed once, at its first place. A quantity type that the file names only qualified is not in scope, and neither
     * is an imported one whose name an own declaration of the file shadows or another import takes. The list is
     * computed on the first call and kept, also for the environments derived from this one.
     *
     * @return the nominal quantity atoms, unmodifiable
     */
    @NotNull
    public @Unmodifiable List<CheckType> quantitiesInScope() {
        return this.scoped().types();
    }

    /**
     * Returns the quantity types in scope by their rank, of which the first that declares a unit decides.
     *
     * <p>From minor version {@value PreludeNames#RANKED_SINCE} on, the own types of the file come before the imported
     * ones. An older file has one rank with all types of {@link #quantitiesInScope()}.
     *
     * @return the ranks, each in scope order, unmodifiable
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    List<List<CheckType>> quantityRanks() {
        final Scoped found = this.scoped();
        final List<CheckType> all = found.types();
        return this.minor < PreludeNames.RANKED_SINCE ? List.of(all)
                : List.of(all.subList(0, found.own()), all.subList(found.own(), all.size()));
    }

    /**
     * Reports whether a quantity type in scope that has errors in its declaration still has a unit of a name.
     *
     * <p>Such a type is no candidate of a unit literal, because its type does not exist; but a literal that spells
     * one of its resolved units is no unknown unit, since the declaration already reported what is wrong, so the
     * checker stays silent about it.
     *
     * @param unit the unit name
     * @return whether a poisoned declaration in scope resolved a unit with this name
     */
    boolean poisonedDeclares(@NotNull final String unit) {
        return this.scoped().withheld().contains(unit);
    }

    /**
     * Finds the import that would bring a quantity type with a unit name into scope.
     *
     * <p>The candidates are the public quantity types of the named files visible from this file, taken by module name
     * and then by type name, without those already in scope. At most
     * {@link ScriptScopes#MAX_SUGGESTION_CANDIDATES} exports are looked at.
     *
     * @param unit the unit name
     * @return {@code module::Name} of the first such type, or {@code null} when there is none
     */
    @Nullable
    String importableQuantity(@NotNull final String unit) {
        final List<Map.Entry<ModuleName, ResourceId>> modules = new ArrayList<>(
                this.scopes.visibleModules(this.file).entrySet());
        modules.sort(Comparator.comparing(entry -> entry.getKey().toString()));
        final List<CheckType> inScope = this.quantitiesInScope();
        int looked = 0;
        for (final Map.Entry<ModuleName, ResourceId> module : modules) {
            if (module.getValue().equals(this.file)) {
                continue;
            }
            final List<XiniSymbol.Item> items = new ArrayList<>();
            for (final XiniSymbol symbol : this.scopes.exports(module.getValue())) {
                if (looked++ >= NameAccess.SUGGESTION_CANDIDATES) {
                    return null;
                }
                if (symbol instanceof final XiniSymbol.Item item && item.kind() == ItemKind.QUANTITY) {
                    items.add(item);
                }
            }
            items.sort(Comparator.comparing(item -> item.name().text()));
            for (final XiniSymbol.Item item : items) {
                final QuantityDeclaration declaration = this.types.quantity(item);
                if (declaration == null || declaration.isPoisoned()) {
                    continue;
                }
                final CheckType type = CheckType.quantity(declaration);
                if (!inScope.contains(type) && declares(type, unit)) {
                    return module.getKey() + "::" + item.name().text();
                }
            }
        }
        return null;
    }

    /**
     * Reports whether a quantity type declares a unit name.
     *
     * @param type the quantity atom
     * @param unit the unit name
     * @return whether one of its units has the name
     */
    private static boolean declares(@NotNull final CheckType type, @NotNull final String unit) {
        final XiniType atom = type.atom();
        if (atom == null) {
            return false;
        }
        for (final XiniUnit declared : atom.units()) {
            if (declared.name().equals(unit)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns how the file spells a quantity type that is in scope.
     *
     * @param type a quantity type of {@link #quantitiesInScope()}
     * @return the local name, an alias included, or the display name of the type when the file does not name it
     */
    @NotNull
    String spelling(@NotNull final CheckType type) {
        return this.scoped().spellings().getOrDefault(type, type.name());
    }

    /**
     * Finds the name by which the file reaches a type.
     *
     * @param item the declaration of the type
     * @return its own name or the one of an import, or {@code null} when the file cannot name it
     * @since 0.2.0
     */
    @Nullable
    String typeName(@NotNull final XiniSymbol.Item item) {
        if (this.isNamed(item, item.name().text())) {
            return item.name().text();
        }
        final Scope<XiniSymbol> fileScope = this.scopes.fileScope(this.file);
        final Scope<XiniSymbol> importScope = fileScope == null ? null : fileScope.parent();
        if (importScope != null) {
            for (final XiniSymbol symbol : importScope.declarations()) {
                if (symbol instanceof final XiniSymbol.Import binding && binding.target().equals(item)
                        && this.isNamed(item, binding.name().text())) {
                    return binding.name().text();
                }
            }
        }
        return null;
    }

    /**
     * Reports whether a name of the file means a type.
     *
     * @param item the declaration of the type
     * @param name the name
     * @return {@code true} if the name resolves to the declaration, directly or by an import
     * @since 0.2.0
     */
    private boolean isNamed(@NotNull final XiniSymbol.Item item, @NotNull final String name) {
        return this.scopes.resolve(this.file, name, XiniNamespace.TYPE).resolution()
                instanceof final Resolution.Found<XiniSymbol> found && item.equals(
                found.symbol() instanceof final XiniSymbol.Import binding ? binding.target() : found.symbol());
    }

    /**
     * Returns the quantity types in scope, computing them on the first request.
     *
     * @return the types and their spellings
     */
    @NotNull
    private Scoped scoped() {
        Scoped result = this.quantities.get();
        if (result == null) {
            result = this.collectQuantities();
            this.quantities.set(result);
        }
        return result;
    }

    /**
     * The quantity types in scope and the local name of each.
     *
     * @param types the nominal quantity atoms in scope order, without repetition
     * @param own the number of types at the start that the file itself declares
     * @param spellings the first local name of each type
     * @param withheld the unit names of declarations with errors, which no literal reports as unknown
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Scoped(@NotNull List<CheckType> types, int own, @NotNull Map<CheckType, String> spellings,
                          @NotNull Set<String> withheld) {
    }

    /**
     * Collects the quantity types in scope from the file scope and the import scope above it.
     *
     * @return the nominal quantity atoms in scope order, without repetition
     */
    @NotNull
    private Scoped collectQuantities() {
        final Scope<XiniSymbol> fileScope = this.scopes.fileScope(this.file);
        if (fileScope == null) {
            return new Scoped(List.of(), 0, Map.of(), Set.of());
        }
        final Map<CheckType, String> found = new LinkedHashMap<>();
        final Set<String> withheld = new TreeSet<>();
        for (final XiniSymbol symbol : fileScope.declarations()) {
            if (symbol instanceof final XiniSymbol.Item item) {
                this.addQuantity(item, item.name().text(), found, withheld);
            }
        }
        final int own = found.size();
        final Scope<XiniSymbol> importScope = fileScope.parent();
        if (importScope != null) {
            for (final XiniSymbol symbol : importScope.declarations()) {
                if (symbol instanceof final XiniSymbol.Import binding && this.isNamed(binding)) {
                    this.addQuantity(binding.target(), binding.name().text(), found, withheld);
                }
            }
        }
        return new Scoped(List.copyOf(found.keySet()), own, Map.copyOf(found), Set.copyOf(withheld));
    }

    /**
     * Reports whether the file reaches an import by its local name.
     *
     * @param binding the import
     * @return {@code false} when an own declaration or another import takes the name in the type namespace
     */
    private boolean isNamed(@NotNull final XiniSymbol.Import binding) {
        return this.scopes.resolve(this.file, binding.name().text(), XiniNamespace.TYPE)
                .resolution() instanceof final Resolution.Found<XiniSymbol> found && found.symbol().equals(binding);
    }

    /**
     * Adds the quantity type of an item, if the item is a quantity item whose declaration is not poisoned.
     *
     * @param item the declared or imported item
     * @param spelling the local name of the item
     * @param found the quantity types collected so far, with their spellings
     * @param withheld the unit names that poisoned declarations resolved, collected so far
     */
    private void addQuantity(@NotNull final XiniSymbol.Item item, @NotNull final String spelling,
                             @NotNull final Map<CheckType, String> found, @NotNull final Set<String> withheld) {
        if (item.kind() != ItemKind.QUANTITY) {
            return;
        }
        final QuantityDeclaration declaration = this.types.quantity(item);
        if (declaration == null) {
            return;
        }
        if (declaration.isPoisoned()) {
            for (final QuantityDeclaration.UnitSite site : declaration.units()) {
                if (site.factor() != null) {
                    withheld.add(site.name());
                }
            }
        } else {
            found.putIfAbsent(CheckType.quantity(declaration), spelling);
        }
    }

    /**
     * Reports whether the body belongs to a {@code secret} key.
     *
     * @return {@code true} if no diagnostic may quote a literal
     */
    public boolean isMasked() {
        return this.masked;
    }

    /**
     * Describes the environment by its file only.
     *
     * @return a short description that names no symbol value
     */
    @NotNull
    @Override
    public String toString() {
        return "CheckEnvironment[file=" + this.file + "]";
    }

    /**
     * Gives the script implementation the members of the package {@code check} that the public API does not show.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @SuppressWarnings("removal") // TypeChecker.checkFirstMethod leaves the public API in 1.0, not this code
    private static final class Calls implements CheckAccess.Calls {

        /**
         * Creates the implementation that {@link CheckAccess} holds.
         */
        Calls() {
        }

        /**
         * Returns a copy of an environment that reports the whole start of a construct.
         *
         * @param environment environment to copy
         * @return a copy that reports whole start positions
         */
        @Override
        @NotNull
        public CheckEnvironment withWholeStarts(@NotNull final CheckEnvironment environment) {
            return environment.withWholeStarts();
        }

        /**
         * Returns a copy of an environment that records the facts at a caret.
         *
         * @param environment environment to copy
         * @param recorder recorder of the caret facts
         * @return a copy that records the caret facts
         * @throws NullPointerException if {@code recorder} is {@code null}
         */
        @Override
        @NotNull
        public CheckEnvironment withCaret(@NotNull final CheckEnvironment environment,
                @NotNull final CaretRecorder recorder) {
            return environment.withCaret(recorder);
        }

        /**
         * Checks the first body of a function, reporting its findings.
         *
         * @param checker checker of the file
         * @param function the function item
         * @param declaration its declaration
         * @return the checked function
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
         * @throws de.splatgames.aether.nodes.control.BudgetExceededException if the budget is exhausted
         * @throws IllegalStateException if this checker has checked a body already
         * @throws IllegalArgumentException if {@code function} is not an {@code fn} item or belongs to another file
         * @throws NullPointerException if an argument is {@code null}
         */
        @Override
        @NotNull
        public HirFunction checkFirstFunction(@NotNull final TypeChecker checker,
                @NotNull final XiniSymbol.Item function, @NotNull final FnDeclView declaration) {
            return checker.checkFirstFunction(function, declaration);
        }

        /**
         * Checks the first body of a method, reporting its findings.
         *
         * @param checker checker of the file
         * @param owner the owning struct or enum
         * @param declaration its declaration
         * @return the checked method
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
         * @throws de.splatgames.aether.nodes.control.BudgetExceededException if the budget is exhausted
         * @throws IllegalStateException if this checker has checked a body already
         * @throws IllegalArgumentException if {@code owner} is neither a struct nor an enum, or belongs to another
         *         module
         * @throws NullPointerException if an argument is {@code null}
         */
        @Override
        @NotNull
        public HirMethod checkFirstMethod(@NotNull final TypeChecker checker, @NotNull final XiniSymbol.Item owner,
                @NotNull final FnDeclView declaration) {
            return checker.checkFirstMethod(owner, declaration);
        }
    }
}
