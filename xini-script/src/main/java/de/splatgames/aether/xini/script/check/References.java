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
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.entry.ScriptReference;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.PreludeNames;
import de.splatgames.aether.xini.script.type.TypeTable;
import de.splatgames.aether.xini.syntax.view.script.type.FunctionTypeView;
import de.splatgames.aether.xini.syntax.view.script.type.NamedTypeView;
import de.splatgames.aether.xini.syntax.view.script.type.ParenTypeView;
import de.splatgames.aether.xini.syntax.view.script.type.TupleTypeView;
import de.splatgames.aether.xini.syntax.view.script.type.TypeView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Collects what one body takes from the files around it, at the places where the checker resolves names.
 *
 * <p>The checker records every name that resolves to a declaration of a file: a function, a constant, a type, a unit
 * type, a preprocessor symbol that a file defines, an alias made by a {@code use} declaration and a name that is
 * qualified by a module. Names of the language and of the host are no references. The list is what an export needs
 * to know to carry the body without the files.
 *
 * <h2>Thread safety</h2>
 * An instance belongs to the checker of one body and is not thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class References {

    /**
     * The environment whose scopes resolve the names.
     */
    @NotNull
    private final CheckEnvironment environment;

    /**
     * The references in the order in which the checker met them.
     */
    @NotNull
    private final List<CheckedBody.Reference> found = new ArrayList<>();

    /**
     * Creates an empty collector.
     *
     * @param environment the environment of the file the body belongs to
     */
    References(@NotNull final CheckEnvironment environment) {
        this.environment = environment;
    }

    /**
     * Returns what was recorded.
     *
     * @return the references, copied
     */
    @NotNull
    List<CheckedBody.Reference> list() {
        return List.copyOf(this.found);
    }

    /**
     * Records a name that resolved to a symbol.
     *
     * @param symbol the symbol that the name resolved to
     * @param module the module that qualified the name, or {@code null} for a name of the file itself
     * @param name the normalised name
     * @param span the span of the name
     * @throws NullPointerException if {@code symbol}, {@code name} or {@code span} is {@code null}
     */
    void symbol(@NotNull final XiniSymbol symbol, @Nullable final String module, @NotNull final String name,
                @NotNull final Span span) {
        Objects.requireNonNull(symbol, "symbol");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(span, "span");
        final ScriptReference reference = this.classify(symbol, module, name);
        if (reference != null) {
            this.found.add(new CheckedBody.Reference(reference, span));
        }
    }

    /**
     * Records a unit that the checker found by its name alone among the quantity types in scope.
     *
     * @param unit the name of the unit
     * @param span the span of the unit
     * @throws NullPointerException if an argument is {@code null}
     */
    void unit(@NotNull final String unit, @NotNull final Span span) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(span, "span");
        this.found.add(new CheckedBody.Reference(new ScriptReference.Unit(unit), span));
    }

    /**
     * Records the type whose name a {@code type_name()} call returns.
     *
     * <p>The name of a type that a file with a module declares starts with that module. An export does not write the
     * module, so the call would return another text in the written file; such a call is a reference that the export
     * cannot carry. A call about built-in types and about types of a file without a module is no reference.
     *
     * @param type the type of the receiver, resolved as far as it is known
     * @param span the span of the call
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    void typeName(@NotNull final CheckType type, @NotNull final Span span) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(span, "span");
        final Set<String> modules = new TreeSet<>();
        type.name(term -> {
            final XiniSymbol.Item declaration = term.declaration();
            final ResourceId file = declaration == null ? term.origin() : declaration.file();
            final String module = file == null ? null : this.environment.moduleOf(file);
            if (module != null) {
                modules.add(module);
            }
            return Objects.requireNonNull(term.atom(), "atom").name();
        });
        if (!modules.isEmpty()) {
            this.unsupported("`type_name()` of a type of module " + String.join(", ", modules)
                    + ", whose name the written file would not carry", span);
        }
    }

    /**
     * Records a reference of a kind that the export cannot carry.
     *
     * @param description what the script names
     * @param span the span of the name
     */
    void unsupported(@NotNull final String description, @NotNull final Span span) {
        this.found.add(new CheckedBody.Reference(new ScriptReference.Unsupported(description), span));
    }

    /**
     * Records the names in a type annotation.
     *
     * <p>The walk reads the annotation as written, so that a type which no expression of the body ever has is
     * recorded as well.
     *
     * @param root the annotation
     */
    void annotation(@NotNull final TypeView root) {
        final ArrayDeque<TypeView> pending = new ArrayDeque<>();
        pending.push(root);
        while (!pending.isEmpty()) {
            final TypeView view = pending.pop();
            if (view instanceof final NamedTypeView named) {
                this.named(named);
                named.arguments().forEach(pending::push);
            } else if (view instanceof final TupleTypeView tuple) {
                tuple.elements().forEach(pending::push);
            } else if (view instanceof final ParenTypeView parenthesized) {
                if (parenthesized.inner() != null) {
                    pending.push(parenthesized.inner());
                }
            } else if (view instanceof final FunctionTypeView function) {
                function.parameters().forEach(pending::push);
                if (function.returnType() != null) {
                    pending.push(function.returnType());
                }
            } else {
                this.unsupported("a type annotation of a kind that is not known", view.syntax().span());
            }
        }
    }

    /**
     * Records the name of one named type.
     *
     * @param view the named type
     */
    private void named(@NotNull final NamedTypeView view) {
        final SyntaxToken token = view.nameToken();
        if (token == null) {
            return;
        }
        final String name = ScriptIdentifiers.normalize(token.text());
        if (PathTyping.isPrelude(view.qualifier())) {
            return;
        }
        if (!view.qualifier().isEmpty()) {
            this.unsupported("module-qualified name `" + String.join(".", view.qualifier().stream()
                    .map(SyntaxToken::text).toList()) + "::" + name + "`", view.syntax().span());
            return;
        }
        final String builtIn = PreludeNames.typeOf(this.environment.scopes(), this.environment.file(), name);
        if (builtIn != null) {
            if (!builtIn.equals(name)) {
                this.alias(name, view.syntax().span());
            } else {
                this.builtInType(name, view.syntax().span());
            }
            return;
        }
        if (this.environment.scopes().resolve(this.environment.file(), name, XiniNamespace.TYPE)
                .resolution() instanceof final Resolution.Found<XiniSymbol> found) {
            this.symbol(found.symbol(), null, name, view.syntax().span());
        }
    }

    /**
     * Records the plain name of a built-in type that a file could give another meaning to.
     *
     * <p>Only the five names that a type of a file may hide are recorded; a primitive name always means the primitive
     * type.
     *
     * @param name the normalised name as written, which means the built-in type of that name
     * @param span the span of the name
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    void builtInType(@NotNull final String name, @NotNull final Span span) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(span, "span");
        if (CheckType.isBuiltInName(name) && !CheckType.isPrimitiveName(name)) {
            this.found.add(new CheckedBody.Reference(new ScriptReference.BuiltInType(name), span));
        }
    }

    /**
     * Records the use of a name that an import gives to a member of the language.
     *
     * @param name the normalised name as written
     * @param span the span of the name
     * @since 0.2.0
     */
    void alias(@NotNull final String name, @NotNull final Span span) {
        this.unsupported("alias `" + name + "` made by a use declaration", span);
    }

    /**
     * Decides what a resolved symbol is for an export.
     *
     * @param symbol the symbol
     * @param module the qualifying module, or {@code null}
     * @param name the normalised name
     * @return the reference, or {@code null} for a thing the host supplies again
     */
    @Nullable
    private ScriptReference classify(@NotNull final XiniSymbol symbol, @Nullable final String module,
                                     @NotNull final String name) {
        if (module != null) {
            return new ScriptReference.Unsupported("module-qualified name `" + module + "::" + name + "`");
        }
        if (symbol instanceof XiniSymbol.Import) {
            return new ScriptReference.Unsupported("alias `" + name + "` made by a use declaration");
        }
        if (symbol instanceof final XiniSymbol.Constant constant) {
            if (constant.origin() == XiniSymbols.Origin.FILE) {
                return new ScriptReference.Unsupported("preprocessor symbol `" + name + "` defined in a file");
            }
            return constant.origin() == XiniSymbols.Origin.BUILT_IN && "xini.minor".equals(name)
                    ? new ScriptReference.Minor(this.environment.minor()) : null;
        }
        if (!(symbol instanceof final XiniSymbol.Item item)) {
            return new ScriptReference.Unsupported("name `" + name + "` of a kind that is not known");
        }
        if (item.kind() == ItemKind.QUANTITY) {
            final TypeTable types = this.environment.types();
            final XiniType atom = types.typeOf(item).atom();
            return atom != null && atom.kind() == XiniValueKind.QUANTITY
                    ? new ScriptReference.Quantity(atom)
                    : new ScriptReference.Unsupported("unit type `" + name + "` that does not check");
        }
        return new ScriptReference.Item(item.kind().phrase() + " `" + item.name().text() + "`");
    }
}
