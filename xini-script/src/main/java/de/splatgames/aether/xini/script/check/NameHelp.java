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

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.script.name.NearNames;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.PreludeNames;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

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
     */
    void beginConstant(@Nullable final String name) {
        this.constant = true;
        this.own = name;
    }

    /**
     * Finds the help for a plain name that the file does not have.
     *
     * <p>A local that is offered counts as read, because a report that it is unused would only repeat the mistake.
     *
     * @param name the normalised name
     * @param span the span of the name
     * @param position what the place of the name needs
     * @param items the items and symbols of the file with a similar name, the closest ones first
     * @param library whether a name of the library has its own meaning in the file
     * @return the help, or {@code null} when nothing would be correct
     */
    @Nullable
    String plain(@NotNull final String name, @NotNull final Span span, @NotNull final NamePosition position,
                 @NotNull final List<XiniSymbol> items, @NotNull final Predicate<String> library) {
        if (!this.reports.showsHelp()) {
            return null;
        }
        if (position == NamePosition.VALUE && (name.equals("null") || name.equals("nil"))) {
            return "the empty value is `None`";
        }
        final String key = this.environment.configuration().reads().keyNamedAt(span);
        if (key != null) {
            return position == NamePosition.ASSIGN ? "a key is written with its section: `" + key + "`"
                    : "a key is read with its section: `" + key + "`";
        }
        return this.near(name, position, items, library);
    }

    /**
     * Finds the help for a name that a module does not have.
     *
     * @param name the normalised name
     * @param position what the place of the name needs
     * @param items the exported items of the module with a similar name, the closest ones first
     * @return the help, or {@code null} when nothing would be correct
     */
    @Nullable
    String exported(@NotNull final String name, @NotNull final NamePosition position,
                    @NotNull final List<XiniSymbol> items) {
        return this.reports.showsHelp() ? NearNames.help(name, items.stream()
                .filter(item -> this.accepts(item, position)).map(item -> item.name().text()).toList()) : null;
    }

    /**
     * Finds the closest visible name that would be correct.
     *
     * @param name the normalised name
     * @param position what the place of the name needs
     * @param items the items and symbols of the file with a similar name, the closest ones first
     * @param library whether a name of the library has its own meaning in the file
     * @return the help, or {@code null}
     */
    @Nullable
    private String near(@NotNull final String name, @NotNull final NamePosition position,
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
        final String found = NearNames.closest(name, all);
        if (found == null) {
            return null;
        }
        final LocalScopes.Binding local = this.scopes.find(found);
        if (local != null) {
            if (!this.accepts(local, position)) {
                return null;
            }
            local.read();
        } else if (languages.contains(found) && !library.test(found)) {
            return null;
        }
        return NearNames.question(found);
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
        if (type.hasError() || local.id().name().equals(PathTyping.RECEIVER)) {
            return false;
        }
        return switch (position) {
            case VALUE -> true;
            case CALL -> type.form() == CheckType.Form.FUNCTION || type.form() == CheckType.Form.VARIABLE;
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
                    && item.name().text().equals(this.own));
        }
        return target instanceof XiniSymbol.Constant
                && (position == NamePosition.VALUE || position == NamePosition.CONSTANT);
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
