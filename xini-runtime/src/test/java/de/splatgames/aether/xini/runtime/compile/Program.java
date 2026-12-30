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

package de.splatgames.aether.xini.runtime.compile;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.runtime.AllocationLimitExceeded;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.value.ValueShapes;
import de.splatgames.aether.xini.runtime.value.VariantTypes;
import de.splatgames.aether.xini.script.CheckedScript;
import de.splatgames.aether.xini.script.ItemRef;
import de.splatgames.aether.xini.script.ScriptSyntax;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.check.CheckedBody;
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
import de.splatgames.aether.xini.script.type.HostSignature;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * A checked script block that answers for its own functions and records which ones are asked for.
 *
 * <p>A program is confined to one backend at a time, whose lock guards the records.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Program implements CompileSource {

    /**
     * Text of the file.
     */
    @NotNull
    private final String text;

    /**
     * Load the functions are read from.
     */
    @NotNull
    private final QueryEvaluator evaluator;

    /**
     * Key of the load.
     */
    @NotNull
    private final LoadKey key;

    /**
     * Hand-built functions by name, which win over the text.
     */
    @NotNull
    private final Map<String, HirFunction> replaced = new HashMap<>();

    /**
     * Values of the constants by name.
     */
    @NotNull
    private final Map<String, XiniValue> constants = new HashMap<>();

    /**
     * Run-time values of constants that are supplied in that form, by name.
     */
    @NotNull
    private final Map<String, Object> carriers = new HashMap<>();

    /**
     * Names of the requested functions and methods in order of the requests.
     */
    @NotNull
    private final List<String> requests = new ArrayList<>();

    /**
     * Names of the types whose fields were asked for, in order of the requests.
     */
    @NotNull
    private final List<String> shapeRequests = new ArrayList<>();

    /**
     * Whether this source answers the signatures of host functions.
     */
    private boolean externs;

    /**
     * Loads a script block after directives and unit declarations, beside other files, and the keys after it.
     *
     * @param version version of the format that the header states
     * @param units directives and unit declarations between the header and the block
     * @param items items of the block
     * @param keys sections and keys after the block
     * @param others texts of the other files by name
     */
    private Program(@NotNull final String version, @NotNull final String units, @NotNull final String items,
                    @NotNull final String keys, @NotNull final Map<String, String> others) {
        this.text = "#xini " + version + "\n#scripts allow\n" + units + "\nscript {\n" + items + "\n}\n" + keys;
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8,
                LoadLimits.MAX_FILE_BYTES_CEILING);
        final Map<String, byte[]> files = new HashMap<>();
        others.forEach((name, other) -> files.put(name, other.getBytes(StandardCharsets.UTF_8)));
        files.put("app.xini", this.text.getBytes(StandardCharsets.UTF_8));
        final ResourceSnapshot resources = XiniResolvers.snapshot(XiniResolvers.memory(files, decoder));
        final ResourceLookup.Found root = (ResourceLookup.Found) resources.resolve("app.xini", null);
        this.key = LoadKey.of(root.resource());
        this.evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, this.key, XiniLoadOptions.of(resources)
                        .withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW))
                        .withSymbols(XiniSymbols.platform()))
                .cancellation(Cancellation.NONE)
                .build();
    }

    /**
     * Loads a script block.
     *
     * @param items items of the block
     * @return the program
     */
    @NotNull
    public static Program of(@NotNull final String items) {
        return new Program("1", "", items, "", Map.of());
    }

    /**
     * Loads a script block of a file of version 1.1.
     *
     * @param directives directives and unit declarations between the header and the block
     * @param items items of the block
     * @param others texts of the other files by name
     * @return the program
     */
    @NotNull
    public static Program newer(@NotNull final String directives, @NotNull final String items,
                                @NotNull final Map<String, String> others) {
        return new Program("1.1", directives, items, "", others);
    }

    /**
     * Loads a script block of a file of version 1.1 without anything else.
     *
     * @param items items of the block
     * @return the program
     */
    @NotNull
    public static Program newer(@NotNull final String items) {
        return newer("", items, Map.of());
    }

    /**
     * Loads a script block and the sections and keys after it.
     *
     * @param items items of the block
     * @param keys sections and keys after the block
     * @return the program
     */
    @NotNull
    public static Program withKeys(@NotNull final String items, @NotNull final String keys) {
        return new Program("1", "", items, keys, Map.of());
    }

    /**
     * Creates a program whose file declares more before its script block.
     *
     * @param prelude lines between the header and the script block, such as a {@code unit} declaration
     * @param items items of the script block
     * @return the program
     */
    @NotNull
    public static Program of(@NotNull final String prelude, @NotNull final String items) {
        return new Program("1", prelude, items, "", Map.of());
    }

    /**
     * Loads a script block whose file declares units before it.
     *
     * @param units directives and unit declarations between the header and the block
     * @param items items of the block
     * @return the program
     */
    @NotNull
    public static Program withUnits(@NotNull final String units, @NotNull final String items) {
        return new Program("1", units, items, "", Map.of());
    }

    /**
     * Loads a script block whose file declares units before it and includes other files.
     *
     * @param units directives and unit declarations between the header and the block
     * @param items items of the block
     * @param others texts of the other files by name
     * @return the program
     */
    @NotNull
    public static Program withUnits(@NotNull final String units, @NotNull final String items,
                                    @NotNull final Map<String, String> others) {
        return new Program("1", units, items, "", others);
    }

    /**
     * Writes the methods and associated functions of a type together with functions of the same bodies.
     *
     * <p>The checked body of a method is not among the results of the queries. The method {@code m} of {@code T} is
     * therefore also written as the function {@code T_m} with the parameter {@code me}, from which
     * {@link #method(MethodRef)} answers.
     *
     * @param owner name of the struct or enum
     * @param methods methods, and associated functions
     * @return items to put into a program
     */
    @NotNull
    public static String methods(@NotNull final String owner, @NotNull final String methods) {
        return "impl " + owner + " { " + methods + " } " + methods
                .replaceAll("fn (\\w+)\\(", "fn " + owner + "_$1(")
                .replaceAll("(fn \\w+\\()self", "$1me: " + owner)
                .replaceAll("\\bself\\b", "me") + " ";
    }

    /**
     * Makes this source answer the signatures of host functions from the type table, so host calls compile.
     *
     * @return this program
     */
    @NotNull
    public Program withExterns() {
        this.externs = true;
        return this;
    }

    /**
     * Reads a checked function without recording a request.
     *
     * @param name name of an accepted function
     * @return the function
     */
    @NotNull
    HirFunction read(@NotNull final String name) {
        final HirFunction hand = this.replaced.get(name);
        if (hand != null) {
            return hand;
        }
        final ItemRef item = new ItemRef(new FileKey(this.key, this.key.root()), name);
        final HirFunction function = this.evaluator.get(XiniScriptQueries.FUNCTION_BODY, item);
        assertThat(this.evaluator.accumulated(XiniScriptQueries.FUNCTION_BODY, item, Accumulator.DIAGNOSTICS))
                .as("errors in %s", this.text)
                .noneMatch(diagnostic -> diagnostic.severity().isError());
        return Objects.requireNonNull(function, name);
    }

    /**
     * Reports whether the checker accepts a function.
     *
     * @param name name of a function
     * @return {@code false} if its check reports an error
     */
    public boolean accepts(@NotNull final String name) {
        final ItemRef item = new ItemRef(new FileKey(this.key, this.key.root()), name);
        final HirFunction _ = this.evaluator.get(XiniScriptQueries.FUNCTION_BODY, item);
        return this.evaluator.accumulated(XiniScriptQueries.FUNCTION_BODY, item, Accumulator.DIAGNOSTICS).stream()
                .noneMatch(diagnostic -> diagnostic.severity().isError());
    }

    /**
     * Returns the errors the parser and the checks of the items and of all functions report.
     *
     * @param functions names of the functions to check
     * @return messages of the errors, empty for a program that may run
     */
    @NotNull
    public List<String> errors(@NotNull final List<String> functions) {
        final FileKey file = new FileKey(this.key, this.key.root());
        final List<Diagnostic> found = new ArrayList<>();
        final ScriptSyntax _ = this.evaluator.get(XiniScriptQueries.SCRIPT_SYNTAX, file);
        found.addAll(this.evaluator.accumulated(XiniScriptQueries.SCRIPT_SYNTAX, file, Accumulator.DIAGNOSTICS));
        final ScriptItems _ = this.evaluator.get(XiniScriptQueries.SCRIPT_ITEMS, file);
        found.addAll(this.evaluator.accumulated(XiniScriptQueries.SCRIPT_ITEMS, file, Accumulator.DIAGNOSTICS));
        final TypeTable _ = this.evaluator.get(XiniScriptQueries.TYPE_TABLE, this.key);
        found.addAll(this.evaluator.accumulated(XiniScriptQueries.TYPE_TABLE, this.key, Accumulator.DIAGNOSTICS));
        for (final String name : functions) {
            final ItemRef item = new ItemRef(file, name);
            final HirFunction _ = this.evaluator.get(XiniScriptQueries.FUNCTION_BODY, item);
            found.addAll(this.evaluator.accumulated(XiniScriptQueries.FUNCTION_BODY, item, Accumulator.DIAGNOSTICS));
        }
        return found.stream().filter(diagnostic -> diagnostic.severity().isError())
                .map(diagnostic -> diagnostic.code() + ": " + diagnostic.message().toPlainString()).distinct().toList();
    }

    /**
     * Gives a function another body.
     *
     * @param name name of an accepted function
     * @param body hand-built body
     * @return this program
     */
    @NotNull
    Program replace(@NotNull final String name, @NotNull final HirExpr body) {
        final HirFunction old = this.read(name);
        this.replaced.put(name, new HirFunction(old.symbol(), old.signature(), old.parameters(), body, old.locals(),
                old.span()));
        return this;
    }

    /**
     * Gives a constant its value, which the program does not compute itself.
     *
     * @param name name of an accepted constant
     * @param value value of the declared type
     * @return this program
     */
    @NotNull
    Program define(@NotNull final String name, @NotNull final XiniValue value) {
        this.constants.put(name, value);
        return this;
    }

    /**
     * Gives a constant its run-time value, as a compiled initializer returns it.
     *
     * @param name name of an accepted constant
     * @param carrier run-time value of the declared type
     * @return this program
     */
    @NotNull
    Program carry(@NotNull final String name, @NotNull final Object carrier) {
        this.carriers.put(name, carrier);
        return this;
    }

    /**
     * Returns the checked initializer of a constant.
     *
     * @param name name of an accepted constant
     * @return its checked initializer
     */
    @NotNull
    CheckedBody constantBody(@NotNull final String name) {
        final ItemRef item = new ItemRef(new FileKey(this.key, this.key.root()), name);
        final CheckedBody body = this.evaluator.get(XiniScriptQueries.CONSTANT_BODY, item);
        assertThat(this.evaluator.accumulated(XiniScriptQueries.CONSTANT_BODY, item, Accumulator.DIAGNOSTICS))
                .as("errors in %s", this.text)
                .noneMatch(diagnostic -> diagnostic.severity().isError());
        return Objects.requireNonNull(body, name);
    }

    /**
     * Returns the checked script of a computed key of the root file.
     *
     * @param path path of the key
     * @return its checked body
     */
    @NotNull
    public CheckedBody key(@NotNull final String path) {
        final KeyDefinition definition = new KeyDefinition(new FileKey(this.key, this.key.root()),
                XiniPath.parse(path));
        final CheckedScript script = this.evaluator.get(XiniScriptQueries.CHECKED_KEY, definition);
        assertThat(this.evaluator.accumulated(XiniScriptQueries.CHECKED_KEY, definition, Accumulator.DIAGNOSTICS))
                .as("errors in %s", this.text)
                .noneMatch(diagnostic -> diagnostic.severity().isError());
        return Objects.requireNonNull(script, path).body();
    }

    /**
     * Returns the symbol of a function.
     *
     * @param name name of an accepted function
     * @return its symbol
     */
    @NotNull
    public XiniSymbol.Item item(@NotNull final String name) {
        return this.read(name).symbol();
    }

    /**
     * Returns the boundary signature the file declares for a host function.
     *
     * @param name declared name of the {@code extern fn}
     * @return its signature
     */
    @NotNull
    public HostSignature hostSignature(@NotNull final String name) {
        return Objects.requireNonNull(this.declaredSignature(name).toHostSignature(), name);
    }

    /**
     * Returns the checked signature of a declared function or {@code extern fn}, from the type table.
     *
     * @param name declared name of the function
     * @return its signature, with checked types
     */
    @NotNull
    public FunctionSignature declaredSignature(@NotNull final String name) {
        final XiniSymbol.Item symbol = this.evaluator.get(XiniScriptQueries.SCRIPT_ITEMS,
                        new FileKey(this.key, this.key.root())).declarations().stream()
                .map(ScriptItems.Declaration::symbol).filter(item -> item.name().text().equals(name)).findFirst()
                .orElseThrow();
        return Objects.requireNonNull(this.evaluator.get(XiniScriptQueries.TYPE_TABLE, this.key).signature(symbol),
                name);
    }

    /**
     * Returns the body of a function without parameters as the body of a computed value.
     *
     * @param name name of an accepted function
     * @return its body
     */
    @NotNull
    public CheckedBody body(@NotNull final String name) {
        final HirFunction function = this.read(name);
        return new CheckedBody((HirExpr.Block) function.body(), function.locals());
    }

    /**
     * Compiles the body of a computed integer key that only reads another integer key, without loading anything.
     *
     * @param path dotted path of the key read
     * @return the compiled script
     */
    @NotNull
    public static CompiledScript readingKey(@NotNull final String path) {
        return CompileSupport.compile(CompileSupport.body(List.of(), new HirExpr.KeyRead(
                new ConfigurationTarget.Key(XiniPath.parse(path), null), CheckType.INT, CompileSupport.SPAN),
                CheckType.INT));
    }

    /**
     * Compiles the function {@code t} as the body of a computed value with a new backend.
     *
     * @return the compiled script
     */
    @NotNull
    public CompiledScript compile() {
        return this.compile("t");
    }

    /**
     * Compiles a function as the body of a computed value with a new backend.
     *
     * @param name name of an accepted function without parameters
     * @return the compiled script
     */
    @NotNull
    public CompiledScript compile(@NotNull final String name) {
        return ClosureBackend.create(this).compileBody(this.body(name), "server.port", false, false);
    }

    /**
     * Compiles the computed value {@code name()?} with a new backend, whose error nothing handles.
     *
     * @param name name of an accepted function without parameters and with a result of the form {@code Result<T, E>}
     * @return the compiled script of the type {@code T}
     */
    @NotNull
    public CompiledScript compileUnhandled(@NotNull final String name) {
        final HirFunction function = this.read(name);
        final CheckType result = function.signature().result();
        final CheckType type = result.arguments().getFirst();
        final HirExpr value = new HirExpr.Try(new HirExpr.Call(function.symbol(), List.of(), result, function.span()),
                HirExpr.Try.Mode.TRAP, type, function.span());
        return ClosureBackend.create(this).compileBody(new CheckedBody(
                new HirExpr.Block(List.of(), value, type, function.span()), List.of()), "server.port", false, false);
    }

    /**
     * Runs the function {@code t} as the body of a computed value.
     *
     * @param context execution context
     * @return the result as {@link CompileSupport#show(XiniValue)} writes it
     */
    @NotNull
    String run(@NotNull final ExecutionContext context) {
        return CompileSupport.show(this.compile().evaluate(context, CompileSupport.ENVIRONMENT));
    }

    /**
     * Requires that the function {@code t} passes with exactly the steps and allocation units given, and no fewer.
     *
     * <p>A limit of at least one unit is kept, because the result of a script is weighed against it.
     *
     * @param expected result as {@link CompileSupport#show(XiniValue)} writes it
     * @param steps number of steps
     * @param units number of allocation units
     */
    void requireCharges(@NotNull final String expected, final long steps, final long units) {
        final CompiledScript script = this.compile();
        final ExecutionLimits exact = ExecutionLimits.DEFAULTS.withMaxSteps(steps)
                .withMaxAllocationUnits(Math.max(1, units));
        final ExecutionContext context = ExecutionContext.builder().limits(exact).build();

        assertThat(CompileSupport.show(script.evaluate(context, CompileSupport.ENVIRONMENT))).isEqualTo(expected);
        assertThat(context.stepsUsed()).as("steps").isEqualTo(steps);
        assertThat(context.allocationUnitsUsed()).as("units").isEqualTo(units);
        assertThat(context.depth()).isZero();
        if (steps > 0) {
            assertThatExceptionOfType(StepLimitExceeded.class).isThrownBy(() -> script.evaluate(
                    ExecutionContext.builder().limits(exact.withMaxSteps(steps - 1)).build(),
                    CompileSupport.ENVIRONMENT));
        }
        if (units > 1) {
            assertThatExceptionOfType(AllocationLimitExceeded.class).isThrownBy(() -> script.evaluate(
                    ExecutionContext.builder().limits(exact.withMaxAllocationUnits(units - 1)).build(),
                    CompileSupport.ENVIRONMENT));
        }
    }

    /**
     * Returns the whole text.
     *
     * @return text of the file
     */
    @NotNull
    String text() {
        return this.text;
    }

    /**
     * Returns the source text a location covers.
     *
     * @param span location, or {@code null}
     * @return covered text
     */
    @NotNull
    public String at(@Nullable final Span span) {
        final Span location = Objects.requireNonNull(span, "span");
        return this.text.substring(location.start(), location.end());
    }

    /**
     * Returns the names of the functions and methods a backend has asked for.
     *
     * @return names in order of the requests
     */
    @NotNull
    List<String> requests() {
        return List.copyOf(this.requests);
    }

    @NotNull
    @Override
    public HirFunction function(@NotNull final XiniSymbol.Item function) {
        this.requests.add(function.name().text());
        return this.read(function.name().text());
    }

    @NotNull
    @Override
    public HirMethod method(@NotNull final MethodRef method) {
        final String owner = method.owner().name().text();
        this.requests.add(owner + "::" + method.name());
        final HirFunction twin = this.read(owner + "_" + method.name());
        return new HirMethod(method, twin.signature(), twin.parameters(), twin.body(), twin.locals(), twin.span());
    }

    @Nullable
    @Override
    public Object constantCarrier(@NotNull final XiniSymbol.Item constant) {
        return this.carriers.get(constant.name().text());
    }

    @Nullable
    @Override
    public XiniValue constant(@NotNull final XiniSymbol.Item constant) {
        return Objects.requireNonNull(this.constants.get(constant.name().text()), constant.name().text());
    }

    @NotNull
    @Override
    public String variantName(@NotNull final XiniSymbol.Item declaration, final int variant) {
        final TypeTable.EnumType type = Objects.requireNonNull(
                this.evaluator.get(XiniScriptQueries.TYPE_TABLE, this.key).enumType(declaration), "enum");
        return type.variants().get(variant).name();
    }

    /**
     * Answers the signature of a host function when {@link #withExterns()} was called.
     *
     * @param function {@code extern fn} item
     * @return the signature of the type table, or {@code null} without {@link #withExterns()}
     */
    @Nullable
    @Override
    public FunctionSignature externSignature(@NotNull final XiniSymbol.Item function) {
        if (!this.externs) {
            return null;
        }
        this.requests.add("host::" + function.name().text());
        return this.evaluator.get(XiniScriptQueries.TYPE_TABLE, this.key).signature(function);
    }

    @NotNull
    @Override
    public ValueShapes shapes() {
        final TypeTable table = this.evaluator.get(XiniScriptQueries.TYPE_TABLE, this.key);
        return new ValueShapes() {
            @NotNull
            @Unmodifiable
            @Override
            public List<TypeTable.Variant> variants(@NotNull final XiniSymbol.Item declaration) {
                Program.this.shapeRequests.add(declaration.name().text());
                final TypeTable.StructType struct = table.struct(declaration);
                return struct == null ? Objects.requireNonNull(table.enumType(declaration), "enum").variants()
                        : List.of(new TypeTable.Variant(declaration.name().text(), TypeTable.Form.STRUCT,
                        struct.fields()));
            }

            @Nullable
            @Override
            public String moduleOf(@NotNull final CheckType type) {
                final ResourceId file = type.declaration() == null ? type.origin() : type.declaration().file();
                final ModuleName module = file == null ? null : Program.this.evaluator.get(XiniModelQueries.HEADER,
                        new FileKey(Program.this.key, file)).moduleName();
                return module == null ? null : module.text();
            }
        };
    }

    /**
     * Returns the names of the types whose fields were asked for.
     *
     * @return names in order of the requests
     */
    @NotNull
    List<String> shapeRequests() {
        return List.copyOf(this.shapeRequests);
    }

    @NotNull
    @Override
    public VariantTypes variants() {
        return (type, variant) -> this.layout(type.name(), variant);
    }

    /**
     * Reads the layout of a struct or of a variant of an enum.
     *
     * @param declared name of the type
     * @param variant name of the struct or variant
     * @return the layout, or {@code null} for an unknown name and for a field a layout cannot have
     */
    @Nullable
    private VariantTypes.Layout layout(@NotNull final String declared, @NotNull final String variant) {
        final ScriptItems items = this.evaluator.get(XiniScriptQueries.SCRIPT_ITEMS,
                new FileKey(this.key, this.key.root()));
        final XiniSymbol.Item symbol = items.declarations().stream().map(ScriptItems.Declaration::symbol)
                .filter(item -> item.name().text().equals(declared)).findFirst().orElse(null);
        if (symbol == null) {
            return null;
        }
        final TypeTable table = this.evaluator.get(XiniScriptQueries.TYPE_TABLE, this.key);
        final TypeTable.StructType struct = table.struct(symbol);
        if (struct != null) {
            return layout(true, 0, struct.fields());
        }
        final TypeTable.EnumType choice = table.enumType(symbol);
        if (choice != null) {
            for (int tag = 0; tag < choice.variants().size(); tag++) {
                if (choice.variants().get(tag).name().equals(variant)) {
                    return layout(false, tag, choice.variants().get(tag).fields());
                }
            }
        }
        return null;
    }

    /**
     * Creates a layout.
     *
     * @param struct whether the fields belong to a struct
     * @param tag number of the variant
     * @param fields declared fields
     * @return the layout, or {@code null} if a field is optional or of a type no key can have
     */
    @Nullable
    private static VariantTypes.Layout layout(final boolean struct, final int tag,
                                              @NotNull final List<TypeTable.Field> fields) {
        final List<XiniType> types = new ArrayList<>();
        for (final TypeTable.Field field : fields) {
            final XiniType type = field.type().toKeyType();
            if (type == null || type.isOptional()) {
                return null;
            }
            types.add(type);
        }
        return new VariantTypes.Layout(struct, tag, types);
    }
}
