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

package de.splatgames.aether.xini.script.internal.key;

import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.entry.DeclaredType;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.DeclarationChain;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.LocalKeyRef;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.TypeRef;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.internal.graph.TypeOrder;
import de.splatgames.aether.xini.script.internal.item.OverrideKinds;
import de.splatgames.aether.xini.script.internal.type.AnnotationLowering;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.ScriptScopes;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.KeyFacts;
import de.splatgames.aether.xini.script.type.WriteFacts;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import de.splatgames.aether.xini.syntax.view.script.body.FunctionBodyView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ParamView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Computes what a script knows about a key: form, type, modifiers, and whether its script runs.
 *
 * <p>The facts come from values but contain none, so they end the propagation of a changed value.
 *
 * <p>A key counts as secret as soon as one definition of its path is, in any file. Definitions that lost, that a
 * protected layer refused, or that the model withheld count as well: a mark too many masks a value, a mark too few
 * shows one.
 *
 * <p>A {@code local} definition is unrelated to every public definition of its path. Its type and its marks come from
 * its own file.
 *
 * <h2>Thread safety</h2>
 * The class has no state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class KeyFactsBuilder {

    /**
     * Prevents construction of the static provider container.
     */
    private KeyFactsBuilder() {
        throw new AssertionError("no instances");
    }

    /**
     * Describes the definition that supplies the value of a path in the whole load.
     *
     * @param context active query context
     * @param reference the load and the path
     * @return the facts of the winner; the error type without any definition
     */
    @NotNull
    public static KeyFacts winner(@NotNull final QueryContext context, @NotNull final KeyRef reference) {
        return context.get(XiniScriptQueries.KEY_FACTS, winnerOf(context, reference));
    }

    /**
     * Finds the definition that supplies the value of a path in the whole load.
     *
     * @param context active query context
     * @param reference the load and the path
     * @return the definition; one in the root file that has no value if no file defines the path
     */
    @NotNull
    static KeyDefinition winnerOf(@NotNull final QueryContext context, @NotNull final KeyRef reference) {
        return winnerOf(context, context.get(KeyQueries.KEY_TABLE, reference.load()), reference);
    }

    /**
     * Finds the definition that supplies the value of a path in the whole load, with a table that is known already.
     *
     * @param context active query context
     * @param table the table of the load of the reference
     * @param reference the load and the path
     * @return the definition; one in the root file that has no value if no file defines the path
     */
    @NotNull
    private static KeyDefinition winnerOf(@NotNull final QueryContext context, @NotNull final KeyTable table,
                                          @NotNull final KeyRef reference) {
        final Declaration winner = context.get(XiniModelQueries.DECLARATION_CHAIN, reference).winner();
        final OverrideKinds.Refusals refusals = context.get(KeyQueries.OVERRIDE_KINDS, reference.load());
        final KeyTable.Placed top = table.standing(reference.path(), refusals);
        final ResourceId file;
        if (top != null && (winner == null
                || (top.item().kind().isFunction() && top.rank() >= table.rank(winner.resource())))) {
            file = table.files().get(top.rank()).file();
        } else {
            file = winner == null ? reference.load().root() : winner.resource();
        }
        return new KeyDefinition(new FileKey(reference.load(), file), reference.path());
    }

    /**
     * Finds the definition that a resolved path reads.
     *
     * @param context active query context
     * @param load the load
     * @param key the resolved path
     * @return the definition in the named file, or the winner of the load
     */
    @NotNull
    public static KeyDefinition definitionOf(@NotNull final QueryContext context, @NotNull final LoadKey load,
                                      @NotNull final ConfigurationTarget.Key key) {
        return key.definingFile() == null ? winnerOf(context, new KeyRef(load, key.path()))
                : new KeyDefinition(new FileKey(load, key.definingFile()), key.path());
    }

    /**
     * Finds the definitions that resolved paths read, once per path, so that a query execution that meets a path
     * many times records its dependencies once.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Winners {
        /**
         * Active query context.
         */
        @NotNull private final QueryContext context;
        /**
         * The load.
         */
        @NotNull private final LoadKey load;
        /**
         * The table of the load, read on the first use.
         */
        @Nullable private KeyTable table;
        /**
         * The definitions found so far.
         */
        @NotNull private final Map<XiniPath, KeyDefinition> found = new HashMap<>();

        /**
         * Stores the surroundings.
         *
         * @param context active query context
         * @param load the load
         */
        public Winners(@NotNull final QueryContext context, @NotNull final LoadKey load) {
            this.context = context;
            this.load = load;
        }

        /**
         * Finds the definition that a resolved path reads.
         *
         * @param key the resolved path
         * @return the definition in the named file, or the winner of the load
         */
        @NotNull
        public KeyDefinition definitionOf(@NotNull final ConfigurationTarget.Key key) {
            if (key.definingFile() != null) {
                return new KeyDefinition(new FileKey(this.load, key.definingFile()), key.path());
            }
            KeyDefinition result = this.found.get(key.path());
            if (result == null) {
                if (this.table == null) {
                    this.table = this.context.get(KeyQueries.KEY_TABLE, this.load);
                }
                result = winnerOf(this.context, this.table, new KeyRef(this.load, key.path()));
                this.found.put(key.path(), result);
            }
            return result;
        }
    }

    /**
     * Describes the definition of a path in one file, with the type of its script if none is declared.
     *
     * <p>A value that is the end of a long chain of such values first demands the types of the values further down,
     * a few at a time, so the number of open queries does not grow with the chain.
     *
     * @param context active query context
     * @param definition the file and the path
     * @return the facts; the error type if the file has no such definition or its type is unknown
     */
    @NotNull
    public static KeyFacts facts(@NotNull final QueryContext context, @NotNull final KeyDefinition definition) {
        final KeyFacts outline = context.get(KeyQueries.KEY_OUTLINE, definition);
        if (outline.declared() || outline.form() != KeyFacts.Form.COMPUTED || !outline.runs()) {
            return outline;
        }
        final LoadKey load = definition.file().load();
        final int depth = context.get(KeyQueries.KEY_ORDER, load).depth(definition);
        if (depth < 0) {
            return outline;
        }
        if (depth >= TypeOrder.LAYER) {
            context.get(KeyQueries.TYPE_LAYER, new TypeOrder.Layer(load, depth / TypeOrder.LAYER - 1));
        }
        final CheckType type = context.get(XiniScriptQueries.CHECKED_KEY, definition).type();
        return new KeyFacts(outline.file(), outline.form(), type, false, outline.secret(), true,
                outline.deprecated());
    }

    /**
     * Describes the definition of a path in one file without a look at its script.
     *
     * @param context active query context
     * @param definition the file and the path
     * @return the facts; the error type if the file has no such definition, if its type is unknown, or if only the
     *         script tells it
     */
    @NotNull
    static KeyFacts outline(@NotNull final QueryContext context, @NotNull final KeyDefinition definition) {
        final LoadKey load = definition.file().load();
        final ResourceId file = definition.file().resource();
        final KeyRef reference = new KeyRef(load, definition.path());
        final KeyTable table = context.get(KeyQueries.KEY_TABLE, load);
        final KeyTable.Placed placed = table.definition(definition.path(), file);
        final boolean local = placed != null && placed.item().local();
        final DeclarationChain chain = local ? DeclarationChain.empty(definition.path())
                : context.get(XiniModelQueries.DECLARATION_CHAIN, reference);
        final boolean secret = local ? placed.item().secret() : isSecret(table, chain, definition);
        if (placed != null && placed.item().kind().isFunction()) {
            final boolean runs = context.get(XiniModelQueries.SCRIPT_MODE, definition.file()).runsScripts();
            return new KeyFacts(file, placed.item().kind() == KeyTable.Kind.MUT_FUNCTION
                    ? KeyFacts.Form.MUT_FUNCTION : KeyFacts.Form.FUNCTION,
                    runs ? signature(context, definition, secret) : CheckType.ERROR, true, secret, runs,
                    placed.item().deprecated());
        }
        final Declaration own = occurrence(context, chain, definition, local);
        String deprecated = deprecation(chain.modifiers());
        if (own != null && deprecation(own.effectiveModifiers()) != null) {
            deprecated = deprecation(own.effectiveModifiers());
        }
        final XiniValue value = own == null ? null : own.value();
        final boolean computed = value instanceof XiniValue.Script
                || (placed != null && placed.item().kind() == KeyTable.Kind.COMPUTED);
        final DeclaredType declared = local
                ? context.get(XiniModelQueries.LOCAL_DECLARED_TYPE,
                        new LocalKeyRef(definition.file(), definition.path()))
                : context.get(XiniModelQueries.DECLARED_TYPE, reference);
        final boolean written = declared.status() != DeclaredType.Status.UNDECLARED;
        final CheckType type = written ? declaredType(context, load, declared)
                : computed || value == null ? CheckType.ERROR : valueType(value);
        return new KeyFacts(file, computed ? KeyFacts.Form.COMPUTED : KeyFacts.Form.DATA, type, written, secret,
                !computed || context.get(XiniModelQueries.SCRIPT_MODE, definition.file()).runsScripts(), deprecated);
    }

    /**
     * Describes who may write a key, without a look at its value.
     *
     * <p>{@code read-only} protects the path, whichever file asks for it, also when its definition lost. {@code final}
     * counts for the definition that supplies the value.
     *
     * @param context active query context
     * @param definition the file that supplies the value and the path
     * @return the marks
     */
    @NotNull
    static WriteFacts writeFacts(@NotNull final QueryContext context, @NotNull final KeyDefinition definition) {
        final LoadKey load = definition.file().load();
        final ResourceId file = definition.file().resource();
        final KeyTable.Placed placed = context.get(KeyQueries.KEY_TABLE, load).definition(definition.path(), file);
        if (placed != null && placed.item().local()) {
            final Declaration own = occurrence(context, DeclarationChain.empty(definition.path()), definition, true);
            return own == null ? WriteFacts.OPEN
                    : new WriteFacts(own.effectiveModifiers().contains(XiniModifier.READ_ONLY),
                            own.effectiveModifiers().contains(XiniModifier.FINAL) ? file : null);
        }
        final DeclarationChain chain = context.get(XiniModelQueries.DECLARATION_CHAIN,
                new KeyRef(load, definition.path()));
        final Declaration winner = chain.winner();
        return new WriteFacts(chain.modifiers().contains(XiniModifier.READ_ONLY),
                winner != null && winner.effectiveModifiers().contains(XiniModifier.FINAL) ? winner.resource() : null);
    }

    /**
     * Decides whether a read of a public definition yields a secret.
     *
     * @param table every definition with its marks
     * @param chain merged definitions, which know the marks of the whole load
     * @param definition the definition that is read
     * @return {@code true} if any definition is secret that the reading file can be affected by
     */
    private static boolean isSecret(@NotNull final KeyTable table, @NotNull final DeclarationChain chain,
                                    @NotNull final KeyDefinition definition) {
        if (chain.isSecret() || chain.occurrences().stream().anyMatch(Declaration::isSecret)
                || chain.refused().stream().anyMatch(Declaration::isSecret)) {
            return true;
        }
        final int rank = table.rank(definition.file().resource());
        return table.definitions(definition.path()).stream()
                .anyMatch(placed -> placed.item().secret() && (!placed.item().local() || placed.rank() == rank));
    }

    /**
     * Finds the line that gives a file's definition its value.
     *
     * @param context active query context
     * @param chain merged definitions, empty for a {@code local} definition
     * @param definition the file and the path
     * @param local whether the file defines the path as {@code local} only
     * @return the line, or {@code null} if the model has no value for the file
     */
    @Nullable
    private static Declaration occurrence(@NotNull final QueryContext context, @NotNull final DeclarationChain chain,
                                          @NotNull final KeyDefinition definition, final boolean local) {
        final Declaration winner = chain.winner();
        final ResourceId file = definition.file().resource();
        if (!local) {
            if (winner != null && winner.resource().equals(file)) {
                return winner;
            }
            for (final Declaration candidate : chain.occurrences().reversed()) {
                if (candidate.resource().equals(file)) {
                    return candidate;
                }
            }
        }
        for (final Declaration candidate : context.get(XiniModelQueries.FILE_ENTRIES, definition.file())
                .find(definition.path()).reversed()) {
            if (candidate.effectiveModifiers().contains(XiniModifier.LOCAL) == local) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * Returns the type of a written value as a typed access sees it.
     *
     * @param value the value, masked or not
     * @return its type
     */
    @NotNull
    private static CheckType valueType(@NotNull final XiniValue value) {
        final XiniValue open = SecretPayloads.unmask(value);
        return CheckType.of(LiteralClassifier.accessValue(open).type());
    }

    /**
     * Converts the declared type of a path.
     *
     * @param context active query context
     * @param load the load
     * @param declared the declaration, whose names the model knows by spelling only
     * @return the type, or the error type if the annotation is invalid
     */
    @NotNull
    private static CheckType declaredType(@NotNull final QueryContext context, @NotNull final LoadKey load,
                                          @NotNull final DeclaredType declared) {
        final XiniType type = declared.type();
        final Declaration site = declared.site();
        if (!declared.isDeclared() || type == null || site == null) {
            return CheckType.ERROR;
        }
        final List<Wrapper> wrappers = new ArrayList<>();
        XiniType atom = type;
        while (true) {
            if (atom.isOptional()) {
                wrappers.add(Wrapper.OPTIONAL);
                atom = atom.nonOptional();
            } else if (atom.elementType() != null) {
                wrappers.add(Wrapper.LIST);
                atom = atom.elementType();
            } else if (atom.valueType() != null) {
                wrappers.add(Wrapper.MAP);
                atom = atom.valueType();
            } else {
                break;
            }
        }
        TypeRef reference = site.typeRef();
        final QuantityDeclaration quantity = declared.quantity();
        if (quantity == null && (reference == null || XiniType.builtIn(atom.name()) != null)) {
            return CheckType.of(type);
        }
        CheckType result;
        if (quantity != null) {
            // quantity types are nominal: the declaration, not the spelling, is the type
            if (quantity.isPoisoned()) {
                return CheckType.ERROR;
            }
            result = CheckType.quantity(quantity);
        } else {
            while (reference.form() == TypeRef.Form.LIST || reference.form() == TypeRef.Form.MAP) {
                reference = reference.arguments().getLast();
            }
            result = named(context, load, site.resource(), reference);
            if (result.hasError()) {
                return CheckType.ERROR;
            }
        }
        for (final Wrapper wrapper : wrappers.reversed()) {
            result = switch (wrapper) {
                case OPTIONAL -> CheckType.optionalOf(result);
                case LIST -> CheckType.listOf(result);
                case MAP -> CheckType.mapOf(CheckType.STRING, result);
            };
        }
        return result;
    }

    /**
     * Finds the script declaration behind a name in an annotation.
     *
     * @param context active query context
     * @param load the load
     * @param file file that contains the annotation
     * @param reference the name
     * @return its type, or the error type without a visible declaration
     */
    @NotNull
    private static CheckType named(@NotNull final QueryContext context, @NotNull final LoadKey load,
                                   @NotNull final ResourceId file, @NotNull final TypeRef reference) {
        final ScriptScopes scopes = context.get(XiniScriptQueries.SCOPES, load);
        if (scopes.fileScope(file) == null) {
            return CheckType.ERROR;
        }
        final String name = ScriptIdentifiers.normalize(reference.name());
        final String module = reference.module();
        final ScriptScopes.Lookup lookup;
        if (module == null) {
            lookup = scopes.resolve(file, name, XiniNamespace.TYPE);
        } else if (ModuleName.check(module) != null) {
            return CheckType.ERROR;
        } else {
            lookup = scopes.resolveQualifiedWithoutSuggestions(file, ModuleName.of(module), name,
                    XiniNamespace.TYPE);
        }
        if (!(lookup.resolution() instanceof final Resolution.Found<XiniSymbol> found)) {
            return CheckType.ERROR;
        }
        final XiniSymbol.Item item = found.symbol() instanceof final XiniSymbol.Import binding ? binding.target()
                : found.symbol() instanceof final XiniSymbol.Item direct ? direct : null;
        return item == null ? CheckType.ERROR : context.get(XiniScriptQueries.TYPE_TABLE, load).typeOf(item);
    }

    /**
     * Reads the function type of a function in a section and reports problems of its annotations.
     *
     * @param context active query context
     * @param definition the function
     * @param secret whether the function is secret, so that its reports offer no name
     * @return the function type, or the error type if the syntax is not available
     */
    @NotNull
    private static CheckType signature(@NotNull final QueryContext context,
                                       @NotNull final KeyDefinition definition, final boolean secret) {
        final KeyScript script = context.get(KeyQueries.KEY_SCRIPT, definition);
        final LoadKey load = definition.file().load();
        final ResourceId file = definition.file().resource();
        final ScriptScopes scopes = context.get(XiniScriptQueries.SCOPES, load);
        if (script.node() == null || !script.kind().isFunction() || scopes.fileScope(file) == null) {
            return CheckType.ERROR;
        }
        final FunctionBodyView body = FunctionBodyView.find(new FunctionItemView(script.node()));
        if (body == null) {
            return CheckType.ERROR;
        }
        final AnnotationLowering open = AnnotationLowering.of(file, scopes,
                context.get(XiniModelQueries.QUANTITY_TYPES, definition.file()),
                context.get(XiniScriptQueries.TYPE_TABLE, load), context.diagnostics(), context.cancellation(),
                () -> context.get(XiniScriptQueries.USE_SITE, definition.file()));
        final AnnotationLowering lowering = secret ? open.masked() : open;
        final List<CheckType> parameters = new ArrayList<>();
        if (body.parameters() != null) {
            for (final ParamView parameter : body.parameters().parameters()) {
                context.checkCancelled();
                // a parameter that the parser or the check of the body reports keeps its place for the callers
                parameters.add(parameter.type() == null ? CheckType.ERROR : lowering.lower(parameter.type()));
            }
        }
        final CheckType result = body.returnType() == null ? CheckType.UNIT : lowering.lower(body.returnType());
        return CheckType.functionOf(parameters, result);
    }

    /**
     * Reads the message of {@code deprecated} from a modifier set.
     *
     * @param modifiers the set
     * @return the message, empty if none can be read, or {@code null} without the modifier
     */
    @Nullable
    static String deprecation(@NotNull final ModifierSet modifiers) {
        return modifiers.contains(XiniModifier.DEPRECATED)
                ? Objects.requireNonNullElse(modifiers.deprecation(), "") : null;
    }

    /**
     * Names a type constructor around a name.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Wrapper {
        /**
         * An optional type.
         */
        OPTIONAL,
        /**
         * A list.
         */
        LIST,
        /**
         * A map with string keys.
         */
        MAP
    }
}
