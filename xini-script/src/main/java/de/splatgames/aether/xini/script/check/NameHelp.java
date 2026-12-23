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

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.NameSuggestions;
import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ModuleHints;
import de.splatgames.aether.xini.script.name.NearNames;
import de.splatgames.aether.xini.script.name.Repair;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.PreludeNames;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.expression.NameExprView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Finds the help for a name that means nothing where it stands.
 *
 * <p>A help is only given when the script would find the offered name: a local that is visible at that point, an item
 * of the kind that the position needs, a function of the language version of the file, or a key that the script can
 * reach. Nothing is searched for a report that will not be shown or whose help would be left out.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class NameHelp {

    /**
     * Environment of the file.
     */
    @NotNull private final CheckEnvironment environment;
    /**
     * Report sink, which knows whether a help will be shown.
     */
    @NotNull private final CheckReports reports;
    /**
     * Type solver.
     */
    @NotNull private final Inference inference;
    /**
     * Visible locals.
     */
    @NotNull private final LocalScopes scopes;
    /**
     * Whether the body is the value of a constant, which calls no function of the file.
     */
    private boolean constant;
    /**
     * Name of the constant whose value is checked, or {@code null} in every other body.
     */
    @Nullable private String own;

    /**
     * Declaration of the constant whose value is checked, or {@code null}.
     */
    @Nullable private SyntaxNode declaration;
    /**
     * Most constants that are followed to find out whether one leads back to the checked constant.
     */
    private static final int MAX_FOLLOWED = 64;
    /**
     * Span of the name that an assignment changes only a part of, such as an element, or {@code null}.
     */
    @Nullable private Span assignedPart;

    /**
     * Stores the collaborators.
     *
     * @param environment environment of the file
     * @param reports report sink
     * @param inference type solver
     * @param scopes visible locals
     * @throws NullPointerException if an argument is {@code null}
     */
    NameHelp(@NotNull final CheckEnvironment environment, @NotNull final CheckReports reports,
             @NotNull final Inference inference, @NotNull final LocalScopes scopes) {
        this.environment = Objects.requireNonNull(environment, "environment");
        this.reports = Objects.requireNonNull(reports, "reports");
        this.inference = Objects.requireNonNull(inference, "inference");
        this.scopes = Objects.requireNonNull(scopes, "scopes");
    }

    /**
     * Starts the value of a constant, which can name neither itself nor a function.
     *
     * @param name the name of the constant, or {@code null} for malformed syntax
     * @param declaration the declaration of the constant, or {@code null} for malformed syntax
     */
    void beginConstant(@Nullable final String name, @Nullable final SyntaxNode declaration) {
        this.constant = true;
        this.own = name;
        this.declaration = declaration;
    }

    /**
     * Notes that an assignment changes a part of what a name stands for, so the name needs what an assigned name needs.
     *
     * @param span the span of the name at the start of the place
     * @throws NullPointerException if {@code span} is {@code null}
     */
    void assigningPart(@NotNull final Span span) {
        this.assignedPart = Objects.requireNonNull(span, "span");
    }

    /**
     * Finds the help for a plain name that the file does not have.
     *
     * <p>A local that is offered counts as read, because a report that it is unused would only repeat the mistake.
     *
     * @param name the normalised name
     * @param span the span of the name
     * @param wanted what the place of the name needs
     * @param expected the type that the place expects, or {@code null}
     * @param library whether a name of the library has its own meaning in the file
     * @return the help and the change, or {@code null} when nothing would be correct
     */
    @Nullable
    Repair plain(@NotNull final String name, @NotNull final Span span, @NotNull final NamePosition wanted,
                 @Nullable final CheckType expected, @NotNull final Predicate<String> library) {
        if (!this.reports.showsHelp()) {
            return null;
        }
        final CheckType wantedType = expected == null ? null : this.inference.resolve(expected);
        final boolean functionWanted = wantedType != null && wantedType.form() == CheckType.Form.FUNCTION;
        final NamePosition position = span.equals(this.assignedPart) ? NamePosition.ASSIGN : wanted;
        if (position == NamePosition.VALUE && (name.equals("null") || name.equals("nil"))) {
            return this.empty(span, wantedType, library);
        }
        final String key = this.environment.configuration().reads().keyNamedAt(span);
        if (key != null) {
            final boolean written = position == NamePosition.ASSIGN;
            return new Repair("a key is " + (written ? "written" : "read") + " with its section: `" + key + "`",
                    TextFixes.likely((written ? "Write" : "Read") + " the key as `" + key + "`",
                            TextEdit.replace(span, key)));
        }
        if (this.environment.scopes().isRejectedImport(this.environment.file(), name)) {
            return null;
        }
        final Repair imported = ModuleHints.importOf(this.environment.scopes(), this.environment.file(), span,
                this.need(name, position, functionWanted), this.environment.useSite(), this::locals);
        if (imported != null) {
            return imported;
        }
        return this.near(span, name, position, this.all(name, this.environment.scopes()
                .spelledLike(this.environment.file(), position.namespace(), name), position, functionWanted),
                library);
    }

    /**
     * Offers the empty value of this language in place of the word that other languages have for it.
     *
     * @param span the span of the word
     * @param expected the type that the place expects, or {@code null}
     * @param library whether a name of the library has its own meaning in the file
     * @return the help; its change is certain where an optional value is expected, and missing in a condition
     */
    @NotNull
    private Repair empty(@NotNull final Span span, @Nullable final CheckType expected,
                         @NotNull final Predicate<String> library) {
        final String help = "the empty value is `None`";
        if (expected != null && expected.equals(CheckType.BOOLEAN)) {
            return new Repair(help);
        }
        final boolean certain = expected != null && expected.form() == CheckType.Form.OPTIONAL
                && this.scopes.find("None") == null && library.test("None");
        final TextEdit edit = TextEdit.replace(span, "None");
        return new Repair(help, certain ? TextFixes.certain("Change to `None`", edit)
                : TextFixes.likely("Change to `None`", edit));
    }

    /**
     * Lists the locals that are visible at the current place, the closest declaration first.
     *
     * @return at most as many names as a search for a similar one compares
     */
    @NotNull
    private List<String> locals() {
        final List<LocalScopes.Binding> visible = this.scopes.visible(NearNames.MAX_CANDIDATES);
        this.environment.budget().step(visible.size());
        return visible.stream().map(local -> local.id().name()).toList();
    }

    /**
     * Finds the help for a name that a module does not have.
     *
     * @param name the normalised name
     * @param span the span of the name
     * @param position what the place of the name needs
     * @param module the file of the module
     * @param functionWanted whether the place expects a function
     * @return the help and the change, or {@code null} when nothing would be correct
     */
    @Nullable
    Repair exported(@NotNull final String name, @NotNull final Span span, @NotNull final NamePosition position,
                    @NotNull final ResourceId module,
                    final boolean functionWanted) {
        if (!this.reports.showsHelp()) {
            return null;
        }
        return NearNames.closest(span, name, this.all(name, this.environment.scopes()
                        .exportsSpelledLike(module, position.namespace(), name), position, functionWanted).stream()
                .filter(item -> this.accepts(item, position))
                .filter(item -> this.fitsValue(item, position, functionWanted))
                .map(item -> item.name().text()).toList());
    }

    /**
     * Describes the export of another file that would be correct at a position.
     *
     * @param name the normalised name
     * @param position what the place of the name needs
     * @param functionWanted whether the place expects a function
     * @return the name, its namespace and the items that fit
     */
    @NotNull
    ModuleHints.Need need(@NotNull final String name, @NotNull final NamePosition position,
                          final boolean functionWanted) {
        this.environment.budget().step(this.environment.scopes().visibleModules(this.environment.file()).size());
        return new ModuleHints.Need(name, position.namespace(), item -> this.accepts(item, position)
                && this.fitsValue(item, position, functionWanted));
    }

    /**
     * Puts the names with the most similar spelling in front of the others that are spelled like the wrong name, so
     * that what fits the place is chosen from all of them and not from the few most similar ones.
     *
     * @param name the wrong name
     * @param others the declarations spelled like it
     * @param position what the place needs
     * @param functionWanted whether the place expects a function
     * @return the similar ones, then the others that could stand there
     */
    @NotNull
    private List<XiniSymbol> all(@NotNull final String name, @NotNull final List<XiniSymbol> others,
                                 @NotNull final NamePosition position, final boolean functionWanted) {
        final Set<XiniSymbol> result = new LinkedHashSet<>(NameSuggestions.rank(Name.of(name), others));
        result.addAll(others);
        this.environment.budget().step(result.size());
        // a function is no value where none is expected, though its name still hides the one of the language
        return result.stream().filter(item -> !this.accepts(item, position)
                || this.fitsValue(item, position, functionWanted)).toList();
    }

    /**
     * Reports whether a symbol that the position accepts also has a type that fits it.
     *
     * @param symbol the symbol
     * @param position what the place needs
     * @param functionWanted whether the place expects a function
     * @return {@code false} for a function read as a value where no function is expected
     */
    private boolean fitsValue(@NotNull final XiniSymbol symbol, @NotNull final NamePosition position,
                              final boolean functionWanted) {
        final XiniSymbol target = symbol instanceof final XiniSymbol.Import binding ? binding.target() : symbol;
        return functionWanted || position != NamePosition.VALUE
                || !(target instanceof final XiniSymbol.Item item && item.kind() == ItemKind.FN);
    }

    /**
     * Finds the closest visible name that would be correct.
     *
     * @param span the span of the name
     * @param name the normalised name
     * @param position what the place of the name needs
     * @param items the items and symbols of the file spelled like the name, the closest ones first
     * @param library whether a name of the library has its own meaning in the file
     * @return the help and the change, or {@code null}
     */
    @Nullable
    private Repair near(@NotNull final Span span, @NotNull final String name, @NotNull final NamePosition position,
                        @NotNull final List<XiniSymbol> items, @NotNull final Predicate<String> library) {
        final Set<String> candidates = new LinkedHashSet<>();
        final Set<String> hidden = new HashSet<>();
        for (final XiniSymbol item : items) {
            (this.accepts(item, position) && this.scopes.find(item.name().text()) == null ? candidates : hidden)
                    .add(item.name().text());
        }
        final Set<String> languages = new HashSet<>();
        for (final String member : PreludeNames.values(this.environment.minor())) {
            if (accepts(member, position) && !candidates.contains(member) && !hidden.contains(member)
                    && this.environment.scopes().resolve(this.environment.file(), member, position.namespace())
                    .resolution() instanceof Resolution.NotFound<XiniSymbol>) {
                candidates.add(member);
                languages.add(member);
            }
        }
        // the locals come first, because the closest declaration is the most likely one
        final Set<String> all = new LinkedHashSet<>();
        for (final LocalScopes.Binding local : this.scopes.visible(NearNames.MAX_CANDIDATES - candidates.size())) {
            this.environment.budget().step();
            if (this.accepts(local, position)) {
                all.add(local.id().name());
            }
        }
        all.addAll(candidates);
        final List<String> nearest = NearNames.nearest(name, all);
        final List<String> usable = nearest.stream().filter(found -> {
            final LocalScopes.Binding local = this.scopes.find(found);
            return local != null ? this.accepts(local, position) : !languages.contains(found) || library.test(found);
        }).toList();
        if (usable.isEmpty() || !usable.getFirst().equals(nearest.getFirst())) {
            return null;
        }
        for (final String found : usable) {
            final LocalScopes.Binding local = this.scopes.find(found);
            if (local != null) {
                local.read();
            }
        }
        return NearNames.repair(span, usable);
    }

    /**
     * Reports whether a local would be correct at a position.
     *
     * @param local the local
     * @param position what the place needs
     * @return {@code true} if its name could stand there
     */
    private boolean accepts(@NotNull final LocalScopes.Binding local, @NotNull final NamePosition position) {
        final CheckType type = this.inference.resolve(local.type());
        // a local whose value is already reported is still the name that was meant
        if (local.id().name().equals(PathTyping.RECEIVER)) {
            return false;
        }
        return switch (position) {
            case VALUE -> true;
            case CALL -> type.hasError() || type.form() == CheckType.Form.FUNCTION
                    || type.form() == CheckType.Form.VARIABLE;
            case ASSIGN -> local.mutable() && !this.scopes.isCaptured(local);
            case CONSTANT, TUPLE_PATTERN, SHORTHAND, STRUCT, OWNER -> false;
        };
    }

    /**
     * Reports whether an item, an import or a symbol would be correct at a position.
     *
     * @param symbol the symbol
     * @param position what the place needs
     * @return {@code true} if its name could stand there
     */
    private boolean accepts(@NotNull final XiniSymbol symbol, @NotNull final NamePosition position) {
        final XiniSymbol target = symbol instanceof final XiniSymbol.Import binding ? binding.target() : symbol;
        if (target instanceof final XiniSymbol.Item item) {
            return position.accepts(item.kind()) && !(this.constant && position == NamePosition.CALL)
                    && !(this.own != null && item.file().equals(this.environment.file())
                    && item.name().text().equals(this.own))
                    && !(this.constant && item.kind() == ItemKind.CONST
                    && item.file().equals(this.environment.file()) && this.leadsBack(item));
        }
        return target instanceof XiniSymbol.Constant
                && (position == NamePosition.VALUE || position == NamePosition.CONSTANT);
    }

    /**
     * Reports whether the value of a constant of the file leads back to the checked constant, so that reading it there
     * would be a cycle.
     *
     * <p>Only the values that this constant reaches are read, because a walk over the whole file for every constant
     * with a mistake would grow with the square of the file. A chain that is longer than the limit counts as leading
     * back, so that no help is given that might not work.
     *
     * @param constantItem a constant of the file
     * @return {@code true} if it must not be offered
     */
    private boolean leadsBack(@NotNull final XiniSymbol.Item constantItem) {
        if (this.declaration == null || this.own == null) {
            return false;
        }
        SyntaxNode root = this.declaration;
        while (root.parent() != null) {
            root = root.parent();
        }
        final Set<String> seen = new HashSet<>();
        final ArrayDeque<XiniSymbol> pending = new ArrayDeque<>();
        pending.push(constantItem);
        while (!pending.isEmpty()) {
            final SyntaxNode value = this.declarationOf(root, pending.pop());
            final ArrayDeque<SyntaxNode> open = new ArrayDeque<>();
            if (value != null) {
                open.push(value);
            }
            while (!open.isEmpty()) {
                final SyntaxNode node = open.pop();
                this.environment.budget().step();
                final String read = node.kind().equals(XiniKind.NAME_EXPR.kind())
                        ? PathTyping.plainName(new NameExprView(node)) : null;
                if (this.own.equals(read)) {
                    return true;
                }
                if (read != null && seen.add(read) && this.environment.scopes()
                        .resolve(this.environment.file(), read, XiniNamespace.VALUE)
                        .resolution() instanceof final Resolution.Found<XiniSymbol> next
                        && next.symbol() instanceof final XiniSymbol.Item item && item.kind() == ItemKind.CONST
                        && item.file().equals(this.environment.file())) {
                    if (seen.size() > MAX_FOLLOWED) {
                        return true;
                    }
                    pending.push(item);
                }
                node.children().forEach(open::push);
            }
        }
        return false;
    }

    /**
     * Finds the declaration of a constant in the tree of the file.
     *
     * @param root root of the tree
     * @param symbol the constant
     * @return the declaration, or {@code null}
     */
    @Nullable
    private SyntaxNode declarationOf(@NotNull final SyntaxNode root, @NotNull final XiniSymbol symbol) {
        final Span span = this.environment.scopes().spanOf(symbol);
        if (span == null) {
            return null;
        }
        final SyntaxToken token = root.tokenAtOffset(span.start()).preferRight();
        SyntaxNode node = token == null ? null : token.parent();
        while (node != null && !node.kind().equals(XiniKind.CONST_DECL.kind())) {
            node = node.parent();
        }
        return node;
    }

    /**
     * Reports whether a function or a constructor of the language would be correct at a position.
     *
     * @param member the name of the member
     * @param position what the place needs
     * @return {@code true} if its name could stand there
     */
    private static boolean accepts(@NotNull final String member, @NotNull final NamePosition position) {
        return switch (position) {
            case VALUE, CONSTANT -> member.equals("None");
            case CALL -> !member.equals("None");
            case TUPLE_PATTERN -> DataTyping.isConstructor(member);
            case ASSIGN, SHORTHAND, STRUCT, OWNER -> false;
        };
    }
}
