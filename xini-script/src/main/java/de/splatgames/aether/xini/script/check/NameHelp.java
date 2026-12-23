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

import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ModuleHints;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.NearNames;
import de.splatgames.aether.xini.script.name.Repair;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.PreludeNames;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.expression.NameExprView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ConstDeclView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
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
     * Constants whose value leads back to the checked one, found when a help first asks.
     */
    @Nullable private Set<String> circular;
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
     * @param items the items and symbols of the file with a similar name, the closest ones first
     * @param functionWanted whether the place expects a function, so that the name of one can stand for a value
     * @param library whether a name of the library has its own meaning in the file
     * @return the help and the change, or {@code null} when nothing would be correct
     */
    @Nullable
    Repair plain(@NotNull final String name, @NotNull final Span span, @NotNull final NamePosition wanted,
                 @NotNull final List<XiniSymbol> items, final boolean functionWanted,
                 @NotNull final Predicate<String> library) {
        if (!this.reports.showsHelp()) {
            return null;
        }
        final NamePosition position = span.equals(this.assignedPart) ? NamePosition.ASSIGN : wanted;
        if (position == NamePosition.VALUE && (name.equals("null") || name.equals("nil"))) {
            return new Repair("the empty value is `None`",
                    TextFixes.certain("Change to `None`", TextEdit.replace(span, "None")));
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
        final String imported = ModuleHints.importOf(this.environment.scopes(), this.environment.file(),
                this.need(name, position, functionWanted));
        if (imported != null) {
            return new Repair(ModuleHints.importHelp(imported));
        }
        return this.near(span, name, position, this.all(items, this.environment.scopes()
                .fileScope(this.environment.file()).visible(position.namespace()), position, functionWanted), library);
    }

    /**
     * Finds the help for a name that a module does not have.
     *
     * @param name the normalised name
     * @param span the span of the name
     * @param position what the place of the name needs
     * @param items the exported items of the module with a similar name, the closest ones first
     * @param module the file of the module
     * @param functionWanted whether the place expects a function
     * @return the help and the change, or {@code null} when nothing would be correct
     */
    @Nullable
    Repair exported(@NotNull final String name, @NotNull final Span span, @NotNull final NamePosition position,
                    @NotNull final List<XiniSymbol> items, @NotNull final ResourceId module,
                    final boolean functionWanted) {
        if (!this.reports.showsHelp()) {
            return null;
        }
        return NearNames.closest(span, name, this.all(items, this.environment.scopes().exports(module).stream()
                        .filter(item -> item.namespace().equals(position.namespace())).toList(), position,
                functionWanted).stream().filter(item -> this.accepts(item, position))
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
     * Puts the names with a similar spelling in front of all other declarations, so that what fits the place is chosen
     * from all of them and not from the few most similar ones.
     *
     * @param similar the similar ones, the closest ones first
     * @param others all declarations
     * @param position what the place needs
     * @param functionWanted whether the place expects a function
     * @return the similar ones, then the others that could stand there
     */
    @NotNull
    private List<XiniSymbol> all(@NotNull final List<XiniSymbol> similar, @NotNull final List<XiniSymbol> others,
                                 @NotNull final NamePosition position, final boolean functionWanted) {
        final Set<XiniSymbol> result = new LinkedHashSet<>(similar);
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
     * @param items the items and symbols of the file with a similar name, the closest ones first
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
            if (accepts(member, position) && !candidates.contains(member) && !hidden.contains(member)) {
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
                    && item.file().equals(this.environment.file()) && this.circular().contains(item.name().text()));
        }
        return target instanceof XiniSymbol.Constant
                && (position == NamePosition.VALUE || position == NamePosition.CONSTANT);
    }

    /**
     * Finds the constants of the file whose value leads back to the checked constant.
     *
     * @return their names
     */
    @NotNull
    private Set<String> circular() {
        if (this.circular != null) {
            return this.circular;
        }
        final Set<String> found = new HashSet<>();
        this.circular = found;
        if (this.declaration == null || this.own == null) {
            return found;
        }
        SyntaxNode root = this.declaration;
        while (root.parent() != null) {
            root = root.parent();
        }
        final Map<String, List<String>> users = new HashMap<>();
        final ArrayDeque<SyntaxNode> open = new ArrayDeque<>();
        open.push(root);
        while (!open.isEmpty()) {
            final SyntaxNode node = open.pop();
            this.environment.budget().step();
            if (node.kind().equals(XiniKind.CONST_DECL.kind())) {
                this.uses(node, users);
            } else {
                node.children().forEach(open::push);
            }
        }
        final ArrayDeque<String> reached = new ArrayDeque<>();
        reached.push(this.own);
        while (!reached.isEmpty()) {
            for (final String user : users.getOrDefault(reached.pop(), List.of())) {
                if (found.add(user)) {
                    reached.push(user);
                }
            }
        }
        return found;
    }

    /**
     * Records which plain names the value of one constant reads.
     *
     * @param constantNode the declaration
     * @param users the constants that read a name, by that name
     */
    private void uses(@NotNull final SyntaxNode constantNode, @NotNull final Map<String, List<String>> users) {
        final SyntaxToken token = new ConstDeclView(constantNode).nameToken();
        if (token == null) {
            return;
        }
        final String name = ScriptIdentifiers.normalize(token.text());
        final ArrayDeque<SyntaxNode> open = new ArrayDeque<>(constantNode.children());
        while (!open.isEmpty()) {
            final SyntaxNode node = open.pop();
            this.environment.budget().step();
            if (node.kind().equals(XiniKind.NAME_EXPR.kind())) {
                final String read = PathTyping.plainName(new NameExprView(node));
                if (read != null) {
                    users.computeIfAbsent(read, key -> new ArrayList<>()).add(name);
                }
            }
            node.children().forEach(open::push);
        }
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
