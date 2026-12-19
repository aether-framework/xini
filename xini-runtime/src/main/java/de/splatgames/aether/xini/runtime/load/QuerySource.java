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

package de.splatgames.aether.xini.runtime.load;

import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.compile.CompileSource;
import de.splatgames.aether.xini.runtime.value.ValueShapes;
import de.splatgames.aether.xini.runtime.value.VariantTypes;
import de.splatgames.aether.xini.script.CheckedScript;
import de.splatgames.aether.xini.script.ItemRef;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirFunction;
import de.splatgames.aether.xini.script.hir.HirMethod;
import de.splatgames.aether.xini.script.hir.MethodRef;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import de.splatgames.aether.xini.script.type.KeyFacts;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Answers the backend of one load from the script queries.
 *
 * <p>A query provider must not call the evaluator that runs it, so the source reads through whatever it is bound to:
 * the {@link QueryContext} of the {@code COMPILED_KEY} provider that compiles, or the evaluator itself while the
 * constants are prepared outside every provider. {@link LoadScripts} binds it under its lock and unbinds it before the
 * lock is released, so the backend, which asks only while it compiles, always meets a binding.
 *
 * <p>Constants are answered from the carriers the preparation evaluated, never computed inside an answer: the backend
 * would have to compile the initializer while it compiles the asker. While the constants are prepared, a constant that
 * has no carrier yet ends the compilation with {@link Pending}, so the preparation evaluates that one first and then
 * asks again with a fresh backend. Layouts of structs and enums are read once, before the first compilation, because
 * compiled code keeps the lookup and uses it while it runs, when no binding exists.
 *
 * <p>Not thread-safe on its own; {@link LoadScripts} confines every binding and every compilation to its lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class QuerySource implements CompileSource {

    /**
     * The load whose items are answered.
     */
    @NotNull
    private final LoadKey load;

    /**
     * Run-time values of the evaluated constants, written by the preparation only.
     */
    @NotNull
    private final Map<XiniSymbol.Item, Object> carriers = new HashMap<>();

    /**
     * Layouts by declared name, set once before the first compilation.
     */
    @NotNull
    private Map<String, VariantTypes.Layout> layouts = Map.of();

    /**
     * Where queries are read from, or {@code null} while no compilation runs.
     */
    @Nullable
    private Reader reader;

    /**
     * Whether a constant without a carrier ends the compilation with {@link Pending}.
     */
    private boolean preparing;

    /**
     * Creates the source of one load.
     *
     * @param load the load
     */
    QuerySource(@NotNull final LoadKey load) {
        this.load = load;
    }

    /**
     * Binds the source to the context of a provider.
     *
     * @param context context of the {@code COMPILED_KEY} provider that compiles
     */
    void bind(@NotNull final QueryContext context) {
        this.reader = new ContextReader(context);
        this.preparing = false;
    }

    /**
     * Binds the source to the evaluator for the preparation of the constants.
     *
     * @param queries evaluator, called outside every provider
     */
    void bindPreparing(@NotNull final QueryEvaluator queries) {
        this.reader = new EvaluatorReader(queries);
        this.preparing = true;
    }

    /**
     * Removes the binding.
     */
    void unbind() {
        this.reader = null;
        this.preparing = false;
    }

    /**
     * Keeps the run-time value of an evaluated constant.
     *
     * @param constant the constant
     * @param carrier its value as compiled code holds it
     */
    void keep(@NotNull final XiniSymbol.Item constant, @NotNull final Object carrier) {
        this.carriers.put(constant, carrier);
    }

    /**
     * Reports whether a constant has been evaluated.
     *
     * @param constant the constant
     * @return whether its carrier is kept
     */
    boolean isKept(@NotNull final XiniSymbol.Item constant) {
        return this.carriers.containsKey(constant);
    }

    /**
     * Reads the layouts of every struct and enum of the analysed files of the load, the first declaration of a name
     * in file order winning, as the lookup by name that compiled code keeps.
     *
     * @param queries evaluator, called outside every provider
     */
    void readLayouts(@NotNull final QueryEvaluator queries) {
        final TypeTable table = queries.get(XiniScriptQueries.TYPE_TABLE, this.load);
        final Map<String, VariantTypes.Layout> found = new HashMap<>();
        for (final ResourceId file : queries.get(XiniScriptQueries.SCOPES, this.load).analysedFiles()) {
            final ScriptItems items = queries.get(XiniScriptQueries.SCRIPT_ITEMS, new FileKey(this.load, file));
            for (final ScriptItems.Declaration declaration : items.declarations()) {
                final XiniSymbol.Item symbol = declaration.symbol();
                if (!declaration.isAccepted() || found.containsKey(symbol.name().text())) {
                    continue;
                }
                final TypeTable.StructType struct = table.struct(symbol);
                final TypeTable.EnumType choice = struct == null ? table.enumType(symbol) : null;
                if (struct != null) {
                    final VariantTypes.Layout layout = layout(true, 0, struct.fields());
                    if (layout != null) {
                        found.put(symbol.name().text(), layout);
                    }
                } else if (choice != null) {
                    for (int tag = 0; tag < choice.variants().size(); tag++) {
                        final VariantTypes.Layout layout = layout(false, tag, choice.variants().get(tag).fields());
                        if (layout != null) {
                            found.put(symbol.name().text() + "::" + choice.variants().get(tag).name(), layout);
                        }
                    }
                }
            }
        }
        this.layouts = Map.copyOf(found);
    }

    /**
     * Returns the checked body of a function from {@code FUNCTION_BODY}.
     *
     * @param function accepted {@code fn} item
     * @return checked function
     */
    @NotNull
    @Override
    public HirFunction function(@NotNull final XiniSymbol.Item function) {
        return this.reader().get(XiniScriptQueries.FUNCTION_BODY, new ItemRef(this.file(function.file()),
                function.name().text()));
    }

    /**
     * Returns the checked body of a method from {@code METHOD_BODY}.
     *
     * @param method accepted method
     * @return checked method
     */
    @NotNull
    @Override
    public HirMethod method(@NotNull final MethodRef method) {
        return this.reader().get(XiniScriptQueries.METHOD_BODY, new ItemRef(this.file(method.owner().file()),
                method.owner().name().text(), method.name()));
    }

    /**
     * Refuses a constant whose carrier is not kept.
     *
     * <p>Every evaluated constant is answered by {@link #constantCarrier}, so the backend asks here only for one that
     * has none.
     *
     * @param constant accepted {@code const} item
     * @return never
     * @throws Pending while the constants are prepared
     * @throws IllegalStateException otherwise, because the constant could not be evaluated
     */
    @Nullable
    @Override
    public XiniValue constant(@NotNull final XiniSymbol.Item constant) {
        if (this.preparing) {
            throw new Pending(constant);
        }
        throw new IllegalStateException("the constant " + constant.name().text() + " has no value");
    }

    /**
     * Returns the kept value of a constant.
     *
     * @param constant accepted {@code const} item
     * @return the carrier, or {@code null} for a constant that could not be evaluated
     * @throws Pending if the constants are prepared and this one has not been evaluated yet
     */
    @Nullable
    @Override
    public Object constantCarrier(@NotNull final XiniSymbol.Item constant) {
        final Object carrier = this.carriers.get(constant);
        if (carrier == null && this.preparing) {
            throw new Pending(constant);
        }
        return carrier;
    }

    /**
     * Returns the declared signature of a host function from the type table of the load.
     *
     * @param function accepted {@code extern fn} item
     * @return its signature, or {@code null} if the type table lowered none
     */
    @Nullable
    @Override
    public FunctionSignature externSignature(@NotNull final XiniSymbol.Item function) {
        return this.reader().get(XiniScriptQueries.TYPE_TABLE, this.load).signature(function);
    }

    /**
     * Returns the checked function a key of a section defines, from {@code CHECKED_KEY}.
     *
     * <p>The definition is the one of the given file for an {@code m::} read, else the winner that {@code KEY_TYPE}
     * names. A {@code mut fn} is answered as well: the checker admits its call only from another {@code mut fn}, whose
     * run collects the writes of both. A key that is no function, or whose file does not run scripts, gets no answer,
     * so the call that names it is refused.
     *
     * @param key the key the call reads
     * @return the checked function, or {@code null} if the key is no function whose script runs
     */
    @Nullable
    @Override
    public CheckedScript keyFunction(@NotNull final ConfigurationTarget.Key key) {
        final Reader reader = this.reader();
        final ResourceId file = key.definingFile() != null ? key.definingFile()
                : reader.get(XiniScriptQueries.KEY_TYPE, new KeyRef(this.load, key.path())).file();
        final KeyDefinition definition = new KeyDefinition(this.file(file), key.path());
        final KeyFacts facts = reader.get(XiniScriptQueries.KEY_FACTS, definition);
        if ((facts.form() != KeyFacts.Form.FUNCTION && facts.form() != KeyFacts.Form.MUT_FUNCTION) || !facts.runs()) {
            return null;
        }
        final CheckedScript checked = reader.get(XiniScriptQueries.CHECKED_KEY, definition);
        if (checked.type().form() != CheckType.Form.FUNCTION || checked.type().hasError()
                || checked.body().body().tail() instanceof HirExpr.Error) {
            return null;
        }
        return checked;
    }

    /**
     * Returns the name of a variant from the type table of the load.
     *
     * @param declaration accepted {@code enum} item
     * @param variant number of the variant
     * @return its name
     * @throws IllegalArgumentException if the item is no enum of the load
     */
    @NotNull
    @Override
    public String variantName(@NotNull final XiniSymbol.Item declaration, final int variant) {
        final TypeTable.EnumType type = this.reader().get(XiniScriptQueries.TYPE_TABLE, this.load)
                .enumType(declaration);
        if (type == null) {
            throw new IllegalArgumentException("no enum of the load: " + declaration.name().text());
        }
        return type.variants().get(variant).name();
    }

    /**
     * Returns the fields and modules of declared types, read when a compilation asks for them.
     *
     * @return view of this source, usable while the source is bound
     * @since 0.2.0
     */
    @NotNull
    @Override
    public ValueShapes shapes() {
        return new Declarations(this);
    }

    /**
     * Returns the layouts read before the first compilation.
     *
     * @return immutable lookup by declared name
     */
    @NotNull
    @Override
    public VariantTypes variants() {
        final Map<String, VariantTypes.Layout> table = this.layouts;
        return (type, variant) -> {
            final VariantTypes.Layout struct = table.get(type.name());
            return struct != null && struct.isStruct() ? struct : table.get(type.name() + "::" + variant);
        };
    }

    /**
     * Returns the current binding.
     *
     * @return the reader
     * @throws IllegalStateException if the backend asks outside a compilation of this load
     */
    @NotNull
    private Reader reader() {
        final Reader bound = this.reader;
        if (bound == null) {
            throw new IllegalStateException("the source of the load is asked outside a compilation");
        }
        return bound;
    }

    /**
     * Names a file of the load.
     *
     * @param resource the file
     * @return its key
     */
    @NotNull
    private FileKey file(@NotNull final ResourceId resource) {
        return new FileKey(this.load, resource);
    }

    /**
     * Converts the fields of a declared type into a layout.
     *
     * @param struct whether the type is a struct
     * @param tag number of the variant, zero for a struct
     * @param fields the fields
     * @return the layout, or {@code null} if a field has a type no configuration value has
     */
    @Nullable
    private static VariantTypes.Layout layout(final boolean struct, final int tag,
                                              @NotNull final List<TypeTable.Field> fields) {
        final List<XiniType> types = new ArrayList<>(fields.size());
        for (final TypeTable.Field field : fields) {
            final XiniType type = field.type().toKeyType();
            if (type == null || type.isOptional()) {
                return null;
            }
            types.add(type);
        }
        return new VariantTypes.Layout(struct, tag, types);
    }

    /**
     * Reads one query from whatever the source is bound to.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface Reader {

        /**
         * Reads one query.
         *
         * @param <K> key type
         * @param <V> value type
         * @param query the query
         * @param key its key
         * @return its value
         */
        @NotNull
        <K, V> V get(@NotNull final QueryDef<K, V> query, @NotNull final K key);
    }

    /**
     * Answers what the structural text of a value and the name of its type need.
     *
     * @param source the source, bound while it is asked
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Declarations(@NotNull QuerySource source) implements ValueShapes {

        /**
         * Returns the variants of a struct or an enum from the type table of the load.
         *
         * @param declaration accepted {@code struct} or {@code enum} item
         * @return one entry for a struct, else every variant in declared order
         * @throws IllegalArgumentException if the load has no such type
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<TypeTable.Variant> variants(@NotNull final XiniSymbol.Item declaration) {
            final TypeTable table = this.source.reader().get(XiniScriptQueries.TYPE_TABLE, this.source.load);
            final TypeTable.StructType struct = table.struct(declaration);
            if (struct != null) {
                return List.of(new TypeTable.Variant(declaration.name().text(), TypeTable.Form.STRUCT,
                        struct.fields()));
            }
            final TypeTable.EnumType choice = table.enumType(declaration);
            if (choice == null) {
                throw new IllegalArgumentException("no type of the load: " + declaration.name().text());
            }
            return choice.variants();
        }

        /**
         * Returns the module of the file that declares a type, from the header of that file.
         *
         * @param type atom
         * @return module name, or {@code null} if the type has no file or the file no module
         */
        @Nullable
        @Override
        public String moduleOf(@NotNull final CheckType type) {
            final XiniSymbol.Item declaration = type.declaration();
            final ResourceId file = declaration == null ? type.origin() : declaration.file();
            final ModuleName module = file == null ? null : this.source.reader().get(XiniModelQueries.HEADER,
                    this.source.file(file)).moduleName();
            return module == null ? null : module.text();
        }
    }

    /**
     * Reads through the context of a provider, so the provider depends on what it reads.
     *
     * @param context the context
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ContextReader(@NotNull QueryContext context) implements Reader {

        /**
         * Reads one query through the context.
         *
         * @param <K> key type
         * @param <V> value type
         * @param query the query
         * @param key its key
         * @return its value
         */
        @NotNull
        @Override
        public <K, V> V get(@NotNull final QueryDef<K, V> query, @NotNull final K key) {
            return this.context.get(query, key);
        }
    }

    /**
     * Reads through the evaluator, outside every provider.
     *
     * @param queries the evaluator
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record EvaluatorReader(@NotNull QueryEvaluator queries) implements Reader {

        /**
         * Reads one query through the evaluator.
         *
         * @param <K> key type
         * @param <V> value type
         * @param query the query
         * @param key its key
         * @return its value
         */
        @NotNull
        @Override
        public <K, V> V get(@NotNull final QueryDef<K, V> query, @NotNull final K key) {
            return this.queries.get(query, key);
        }
    }

    /**
     * Ends a compilation during the preparation because it names a constant that is not evaluated yet.
     *
     * <p>The backend lets an exception of its source reach its caller unchanged; the preparation throws that backend
     * away, evaluates the named constant and compiles the asker again.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Pending extends RuntimeException {

        /**
         * Serialization version.
         */
        private static final long serialVersionUID = 1L;

        /**
         * The constant that is needed first.
         */
        @NotNull
        private final transient XiniSymbol.Item constant;

        /**
         * Creates the signal.
         *
         * @param constant the constant that is needed first
         * @throws NullPointerException if {@code constant} is {@code null}
         */
        Pending(@NotNull final XiniSymbol.Item constant) {
            super("the constant " + constant.name().text() + " is needed first", null, false, false);
            this.constant = Objects.requireNonNull(constant, "constant");
        }

        /**
         * Returns the constant that is needed first.
         *
         * @return the constant
         */
        @NotNull
        XiniSymbol.Item constant() {
            return this.constant;
        }
    }
}
