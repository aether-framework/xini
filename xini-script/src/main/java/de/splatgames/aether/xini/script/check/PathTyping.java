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
import de.splatgames.aether.nodes.analysis.unify.Expectation;
import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.ClassifiedLiteral;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.hir.MethodRef;
import de.splatgames.aether.xini.script.hir.UnitArithmetic;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ModuleHints;
import de.splatgames.aether.xini.script.name.NearNames;
import de.splatgames.aether.xini.script.name.Repair;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.ReservedModules;
import de.splatgames.aether.xini.script.name.ScriptScopes;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.name.internal.NameAccess;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import de.splatgames.aether.xini.script.type.PreludeNames;
import de.splatgames.aether.xini.script.type.TypeTable;
import de.splatgames.aether.xini.syntax.lex.UnitLiteralShape;
import de.splatgames.aether.xini.syntax.view.script.expression.AnchorExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.CallExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.FieldExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.NameExprView;
import de.splatgames.aether.xini.syntax.view.script.pattern.NamePatternView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Types names and paths, read as a value or called.
 *
 * <p>A plain name is looked up as a local, then as an item, an import or a preprocessor symbol of the file, and last as
 * one of the names the language defines: {@code NaN}, {@code Infinity}, {@code None} and the constructors. In a path
 * {@code A::b} a type of the file named {@code A} wins over a module of that name; a path with a dotted qualifier or
 * with three parts starts with a module. A chain of field accesses such as {@code os.family} is a preprocessor symbol
 * when its first name is no local and the joined text names one.
 *
 * <p>Every lookup reports why it failed, once, and answers {@code null}; the caller returns poison.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PathTyping {

    /**
     * Number of UTF-16 units of a joined symbol name that cost one budget step.
     */
    private static final int UNITS_PER_STEP = 64;
    /**
     * Name of the local that holds the receiver of a method.
     */
    static final String RECEIVER = "self";
    /**
     * Name of a called value that has none of its own, for reports.
     */
    private static final String FUNCTION_VALUE = "function value";

    /**
     * Meaning of a resolved name or path; exactly one of {@code item}, {@code constant} and {@code builtin} is present.
     *
     * @param item the item, or the struct or enum that owns the member
     * @param constant the preprocessor symbol
     * @param variant the declaration index of an enum variant, or {@code -1}
     * @param method the method or associated function of {@code item}, or {@code null}
     * @param builtin the constant of a built-in type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Target(@Nullable XiniSymbol.Item item, @Nullable XiniSymbol.Constant constant, int variant,
                  @Nullable TypeTable.MethodType method, @Nullable BuiltinTyping.Constant builtin) {

        /**
         * Creates a target that is declared somewhere.
         *
         * @param item the item, or the struct or enum that owns the member
         * @param constant the preprocessor symbol
         * @param variant the declaration index of an enum variant, or {@code -1}
         * @param method the method or associated function of {@code item}, or {@code null}
         */
        Target(@Nullable final XiniSymbol.Item item, @Nullable final XiniSymbol.Constant constant, final int variant,
               @Nullable final TypeTable.MethodType method) {
            this(item, constant, variant, method, null);
        }

        /**
         * Creates a target that is an item itself.
         *
         * @param item the item
         * @return the target
         */
        @NotNull
        static Target of(@NotNull final XiniSymbol.Item item) {
            return new Target(item, null, -1, null);
        }
    }

    /**
     * Checker that types the arguments.
     */
    @NotNull private final TypeChecker checker;
    /**
     * Environment of the file.
     */
    @NotNull private final CheckEnvironment environment;
    /**
     * Budget charged per declaration that a search visits.
     */
    @NotNull private final Budget budget;
    /**
     * Report sink.
     */
    @NotNull private final CheckReports reports;
    /**
     * Type solver.
     */
    @NotNull private final Inference inference;
    /**
     * Literal typing, for symbols with an integer value and for {@code NaN}.
     */
    @NotNull private final LiteralTyping literals;
    /**
     * Visible locals.
     */
    @NotNull private final LocalScopes scopes;
    /**
     * Typing of the constructors.
     */
    @NotNull private final DataTyping data;
    /**
     * Typing of calls of values.
     */
    @NotNull private final FlowTyping flow;
    /**
     * Typing of calls of host functions and capabilities.
     */
    @NotNull private final ExternTyping externs;
    /**
     * Application of a unit, which the constructor form {@code M::u(e)} shares with the postfix form.
     */
    @NotNull private final PostfixUnits units;
    /**
     * Help for names that mean nothing.
     *
     * @since 0.2.0
     */
    @NotNull private final NameHelp help;
    /**
     * The call whose callee is being resolved, as written, so that a report about the callee can show it.
     *
     * @since 0.2.0
     */
    @Nullable private String call;

    /**
     * Stores the collaborators.
     *
     * @param checker checker that types the arguments
     * @param environment environment of the file
     * @param reports report sink
     * @param inference type solver
     * @param literals literal typing
     * @param scopes visible locals
     * @param data typing of the constructors
     * @param flow typing of calls of values
     * @param units application of a unit
     * @throws NullPointerException if an argument is {@code null}
     */
    PathTyping(@NotNull final TypeChecker checker, @NotNull final CheckEnvironment environment,
               @NotNull final CheckReports reports, @NotNull final Inference inference,
               @NotNull final LiteralTyping literals, @NotNull final LocalScopes scopes,
               @NotNull final DataTyping data, @NotNull final FlowTyping flow, @NotNull final PostfixUnits units) {
        this.checker = Objects.requireNonNull(checker, "checker");
        this.environment = Objects.requireNonNull(environment, "environment");
        this.budget = environment.budget();
        this.reports = Objects.requireNonNull(reports, "reports");
        this.inference = Objects.requireNonNull(inference, "inference");
        this.literals = Objects.requireNonNull(literals, "literals");
        this.scopes = Objects.requireNonNull(scopes, "scopes");
        this.data = Objects.requireNonNull(data, "data");
        this.flow = Objects.requireNonNull(flow, "flow");
        this.externs = new ExternTyping(checker, environment, reports);
        this.help = new NameHelp(environment, reports, inference, scopes);
        this.units = Objects.requireNonNull(units, "units");
    }

    // ---------------------------------------------------------------------------------------------- values

    /**
     * Types a name or a path used as a value.
     *
     * @param view the name
     * @param span its span
     * @param expected the expectation that flows in
     * @return the draft node
     */
    @NotNull
    Draft value(@NotNull final NameExprView view, @NotNull final Span span,
                @NotNull final Expectation<CheckType> expected) {
        final String name = plainName(view);
        if (name != null) {
            return this.named(name, span, expected);
        }
        if (isPrelude(view.qualifier()) && view.names().size() == 1) {
            final String member = this.preludeMember(view.names().getFirst(), span);
            return member == null ? Draft.error(span) : this.languageValue(member, pathText(view), span, expected);
        }
        final CheckType quantity = this.unitOwner(view);
        if (quantity != null) {
            final String unit = ScriptIdentifiers.normalize(view.names().getLast().text());
            if (this.literals.declaresUnit(quantity, unit) && !isQuantityConstant(unit)) {
                final String owner = view.syntax().text().strip();
                final String shown = this.reports.quoted(unit);
                this.reports.wrongKind(span, "value", "unit constructor",
                        owner.substring(0, owner.length() - view.names().getLast().text().length()) + shown,
                        "write `|n| n." + shown + "`");
                return Draft.error(span);
            }
        }
        final Target target = this.resolve(view, NamePosition.VALUE, expected);
        return target == null ? Draft.error(span) : this.use(target, pathText(view), span, expected);
    }

    /**
     * Types a plain name used as a value.
     *
     * @param name the normalised name
     * @param span the span of the name
     * @param expected the expectation that flows in
     * @return the draft node
     */
    @NotNull
    Draft named(@NotNull final String name, @NotNull final Span span, @NotNull final Expectation<CheckType> expected) {
        return this.named(name, span, NamePosition.VALUE, expected);
    }

    /**
     * Types a plain name used as a value or as the shorthand of a field.
     *
     * @param name the normalised name
     * @param span the span of the name
     * @param position what the place of the name needs
     * @param expected the expectation that flows in
     * @return the draft node
     * @since 0.2.0
     */
    @NotNull
    Draft named(@NotNull final String name, @NotNull final Span span, @NotNull final NamePosition position,
                @NotNull final Expectation<CheckType> expected) {
        final LocalScopes.Binding local = this.scopes.find(name);
        if (local != null) {
            return this.read(local, span);
        }
        final String member = this.preludeName(name);
        if (member != null) {
            this.preludeAlias(name, member, span);
            return this.languageValue(member, name, span, expected);
        }
        if ((name.equals("NaN") || name.equals("Infinity")) && this.isUndeclared(name)) {
            return this.literals.number(name, span, expected, true);
        }
        final Target target = this.lookup(null, name, span, position, expected);
        return target == null ? Draft.error(span) : this.use(target, name, span, expected);
    }

    /**
     * Types a function or a constructor of the language used as a value.
     *
     * @param member the name of the member in the library
     * @param text the name or path as written, for reports
     * @param span the span of the name
     * @param expected the expectation that flows in
     * @return the empty optional, or poison after a report
     * @since 0.2.0
     */
    @NotNull
    private Draft languageValue(@NotNull final String member, @NotNull final String text, @NotNull final Span span,
                                @NotNull final Expectation<CheckType> expected) {
        if (member.equals("None")) {
            return this.data.none(span, expected);
        }
        if (DataTyping.isConstructor(member)) {
            this.reports.wrongArgumentCount(span, text, 1, 0);
        } else {
            this.reports.wrongKind(span, "value", "built-in function", text);
        }
        return Draft.error(span);
    }

    /**
     * Turns a resolved name into a value.
     *
     * @param target what the name means
     * @param text the name or path for reports
     * @param span the span of the name
     * @param expected the expectation that flows in
     * @return the draft node
     */
    @NotNull
    Draft use(@NotNull final Target target, @NotNull final String text, @NotNull final Span span,
              @NotNull final Expectation<CheckType> expected) {
        if (target.constant() != null) {
            return this.symbol(target.constant(), span, expected);
        }
        if (target.builtin() != null) {
            return LiteralTyping.fixed(span, target.builtin().value(), target.builtin().type());
        }
        final XiniSymbol.Item item = Objects.requireNonNull(target.item(), "item");
        if (target.method() != null) {
            this.reports.wrongKind(span, "value", target.method().hasSelf() ? "method" : "associated function", text);
            return Draft.error(span);
        }
        if (target.variant() >= 0) {
            final TypeTable.Variant variant = this.variant(target);
            switch (variant.form()) {
                case UNIT -> {
                    final Draft draft = Draft.of(Draft.Kind.VARIANT, span, CheckType.declared(item));
                    draft.item = item;
                    draft.index = target.variant();
                    return draft;
                }
                case TUPLE -> this.reports.wrongArgumentCount(span, text, variant.fields().size(), 0);
                case STRUCT -> this.reports.wrongKind(span, "value", phrase(variant.form()), text);
            }
            return Draft.error(span);
        }
        if (item.kind() == ItemKind.CONST) {
            final CheckType type = this.environment.types().constantType(item);
            final Draft draft = Draft.of(Draft.Kind.CONSTANT, span, type == null ? CheckType.ERROR : type);
            draft.item = item;
            return draft;
        }
        final FunctionSignature signature = this.environment.types().signature(item);
        if (signature == null) {
            return Draft.error(span);
        }
        final Draft draft = Draft.of(Draft.Kind.FUNCTION, span,
                this.inference.limited(signature.functionType(), span));
        draft.item = item;
        return draft;
    }

    /**
     * Types {@code self} inside a method, and reports the anchors that no body supports yet.
     *
     * @param view the anchor
     * @param span its span
     * @return the read of the receiver, or poison
     */
    @NotNull
    Draft anchor(@NotNull final AnchorExprView view, @NotNull final Span span) {
        final LocalScopes.Binding receiver = view.anchor() == AnchorExprView.Anchor.SELF
                ? this.scopes.find(RECEIVER) : null;
        return receiver == null ? this.checker.unsupported(view, span) : this.read(receiver, span);
    }

    /**
     * Creates a read of a local.
     *
     * @param binding the local
     * @param span the span of the name
     * @return a {@link Draft.Kind#LOCAL} node
     */
    @NotNull
    Draft read(@NotNull final LocalScopes.Binding binding, @NotNull final Span span) {
        this.scopes.read(binding);
        final Draft draft = Draft.of(Draft.Kind.LOCAL, span, binding.type());
        draft.local = binding.id();
        return draft;
    }

    /**
     * Types a chain of field accesses that spells the dotted name of a preprocessor symbol.
     *
     * @param view the outermost access
     * @param span its span
     * @param expected the expectation that flows in
     * @return the symbol read, or {@code null} when the chain is no symbol
     */
    @Nullable
    Draft dotted(@NotNull final FieldExprView view, @NotNull final Span span,
                 @NotNull final Expectation<CheckType> expected) {
        final List<String> names = new ArrayList<>();
        ExprView current = view;
        int units = 0;
        while (current instanceof final FieldExprView access) {
            final SyntaxToken token = access.nameToken();
            if (names.size() >= TypeChecker.MAX_DEPTH || access.form() != FieldExprView.Form.NAME || token == null) {
                return null;
            }
            final String part = ScriptIdentifiers.normalize(token.text());
            units += part.length() + 1;
            names.add(part);
            current = access.receiver();
        }
        final String root = current instanceof final NameExprView name ? plainName(name) : null;
        this.budget.step(units / UNITS_PER_STEP);
        if (root == null || this.scopes.find(root) != null) {
            return null;
        }
        names.add(root);
        Collections.reverse(names);
        final String joined = String.join(".", names);
        if (!XiniSymbols.isValidName(joined) || this.environment.symbols().find(joined) == null) {
            return null;
        }
        if (this.environment.scopes().resolve(this.environment.file(), joined, XiniNamespace.VALUE).resolution()
                instanceof final Resolution.Found<XiniSymbol> found
                && found.symbol() instanceof final XiniSymbol.Constant constant) {
            this.checker.references().symbol(constant, null, joined, span);
            return this.symbol(constant, span, expected);
        }
        return null;
    }

    /**
     * Types a read of a preprocessor symbol.
     *
     * @param constant the symbol
     * @param span the span of the name
     * @param expected the expectation that flows in
     * @return the draft node
     */
    @NotNull
    private Draft symbol(@NotNull final XiniSymbol.Constant constant, @NotNull final Span span,
                         @NotNull final Expectation<CheckType> expected) {
        final String name = constant.name().text();
        if (!(this.environment.symbols().find(name) instanceof final SymbolValue.Constant value)) {
            this.reports.bug(span, "a symbol of the scope has no value");
            return Draft.error(span);
        }
        final XiniValue fixed;
        final CheckType type;
        switch (constant.type()) {
            case BOOL -> {
                fixed = XiniValue.of(value.booleanValue());
                type = CheckType.BOOLEAN;
            }
            case STRING -> {
                fixed = XiniValue.of(value.stringValue());
                type = CheckType.STRING;
            }
            default -> {
                final ClassifiedLiteral classified = LiteralClassifier.classify(Long.toString(value.longValue()));
                final XiniValue number = classified.value();
                if (number == null) {
                    this.reports.bug(span, "an integer symbol was not classified");
                    return Draft.error(span);
                }
                return this.literals.adaptable(number, name, span, expected, Draft.Kind.SYMBOL, constant);
            }
        }
        final Draft draft = Draft.of(Draft.Kind.SYMBOL, span, type);
        draft.value = fixed;
        draft.symbol = constant;
        return draft;
    }

    // ---------------------------------------------------------------------------------------------- calls

    /**
     * Types a call of an item function, an associated function, an enum variant, a constructor or a value.
     *
     * @param view the call
     * @param span its span
     * @param expected the expectation that flows in, which a constructor passes on to its value
     * @return the draft node, or poison after a report
     */
    @NotNull
    Draft call(@NotNull final CallExprView view, @NotNull final Span span,
               @NotNull final Expectation<CheckType> expected) {
        final ExprView callee = view.callee();
        final List<ExprView> arguments = view.arguments();
        if (!(callee instanceof final NameExprView nameView)) {
            if (callee == null) {
                this.checker.inferAll(arguments, 0);
                return Draft.error(span);
            }
            return this.flow.callValue(this.checker.infer(callee), FUNCTION_VALUE, arguments, span);
        }
        final Span calleeSpan = callee.syntax().span();
        final String name = plainName(nameView);
        final LocalScopes.Binding local = name == null ? null : this.scopes.find(name);
        if (local != null) {
            return this.namedValueCall(() -> this.read(local, calleeSpan), local.id().name(), calleeSpan, arguments,
                    span);
        }
        final boolean library = isPrelude(nameView.qualifier()) && nameView.names().size() == 1;
        final String member = library ? this.preludeMember(nameView.names().getFirst(), calleeSpan)
                : name == null ? null : this.preludeName(name);
        if (member != null) {
            if (!library) {
                this.preludeAlias(name, member, calleeSpan);
            }
            return DataTyping.isConstructor(member) || member.equals("None")
                    ? this.data.constructor(member, calleeSpan, arguments, span, expected)
                    : this.checker.builtins().function(member, calleeSpan, arguments, span, expected);
        }
        if (library) {
            this.checker.inferAll(arguments, 0);
            return Draft.error(span);
        }
        if (this.externs.isHostPath(nameView.qualifier(), nameView.names())) {
            return this.externs.call(nameView.qualifier().getFirst(), nameView.names(), calleeSpan, arguments, span);
        }
        final CheckType quantity = this.unitOwner(nameView);
        if (quantity != null) {
            final Draft constructed = this.construct(quantity, nameView, arguments, span);
            if (constructed != null) {
                return constructed;
            }
            this.checker.inferAll(arguments, 0);
            this.reports.notCallable(calleeSpan, pathText(nameView));
            return Draft.error(span);
        }
        if (this.isBuiltInUnitOwner(nameView)) {
            final SyntaxToken unitName = nameView.names().getLast();
            this.checker.inferAll(arguments, 0);
            this.reports.unitNotInType(unitName.span(), ScriptIdentifiers.normalize(unitName.text()),
                    ScriptIdentifiers.normalize(builtInUnitOwner(nameView).text()));
            return Draft.error(span);
        }
        this.call = view.syntax().text();
        final Target target;
        try {
            target = this.resolve(nameView, NamePosition.CALL, expected);
        } finally {
            this.call = null;
        }
        if (target == null) {
            this.checker.inferAll(arguments, 0);
            return Draft.error(span);
        }
        if (target.method() != null) {
            return this.associatedCall(target, pathText(nameView), calleeSpan, arguments, span);
        }
        if (target.variant() >= 0) {
            return this.variantCall(target, pathText(nameView), calleeSpan, arguments, span);
        }
        final XiniSymbol.Item item = target.item();
        if (item == null) {
            this.checker.inferAll(arguments, 0);
            this.reports.notCallable(calleeSpan, this.inference.show(target.builtin() != null
                    ? target.builtin().type() : symbolType(target.constant())));
            return Draft.error(span);
        }
        if (item.kind() != ItemKind.FN) {
            return this.namedValueCall(() -> this.use(target, pathText(nameView), calleeSpan, Expectation.infer()),
                    item.name().text(), calleeSpan, arguments, span);
        }
        final FunctionSignature signature = this.environment.types().signature(item);
        if (signature == null) {
            this.checker.inferAll(arguments, 0);
            return Draft.error(span);
        }
        final Draft node = Draft.of(Draft.Kind.CALL, span, signature.result());
        node.item = item;
        final CaretRecorder caret = this.checker.caret();
        if (caret != null) {
            caret.callee(span, new CaretTypes.Callee.Item(item));
        }
        return this.checker.arguments(node, item.name().text(), signature.parameterTypes(), arguments)
                ? node : Draft.error(span);
    }

    /**
     * Types the constructor form {@code M::u(e)} of a unit, which means what {@code e.u} means with the unit of
     * {@code M}.
     *
     * <p>A unit name comes before the constants, so a unit named {@code MAX} is constructed; a constant name that is
     * no unit is reported by the caller as not callable.
     *
     * @param quantity the quantity type that the qualifier names
     * @param view the callee
     * @param arguments the arguments
     * @param span the span of the call
     * @return the product, poison after a report, or {@code null} when the name is a constant of the type
     */
    @Nullable
    private Draft construct(@NotNull final CheckType quantity, @NotNull final NameExprView view,
                            @NotNull final List<ExprView> arguments, @NotNull final Span span) {
        final SyntaxToken token = view.names().getLast();
        final String unit = ScriptIdentifiers.normalize(token.text());
        if (!this.literals.declaresUnit(quantity, unit)) {
            if (isQuantityConstant(unit)) {
                return null;
            }
            this.checker.inferAll(arguments, 0);
            this.reports.unitNotInType(token.span(), unit, this.inference.show(quantity));
            return Draft.error(span);
        }
        final String text = view.syntax().text().strip();
        if (arguments.size() != 1) {
            this.reports.wrongArgumentCount(span, text.substring(0, text.length() - token.text().length())
                    + this.reports.quoted(unit), 1, arguments.size());
            this.checker.inferAll(arguments, 0);
            return Draft.error(span);
        }
        final ExprView argumentView = arguments.getFirst();
        final Draft argument = this.checker.infer(argumentView);
        final PostfixUnits.Choice choice = new PostfixUnits.Choice(quantity, unit,
                Objects.requireNonNull(UnitArithmetic.of(quantity), "arithmetic").base(), false);
        return this.units.apply(argument, argumentView, choice, token.span(), span);
    }

    /**
     * Reports whether a path is {@code duration::u} or {@code size::u} with a unit of the built-in
     * type, which has no unit constructors and whose type is undeclared.
     *
     * @param view the path
     * @return whether the qualifier is the built-in {@code duration} or {@code size}
     */
    private boolean isBuiltInUnitOwner(@NotNull final NameExprView view) {
        final boolean library = this.isPreludePath(view.qualifier(), view.names(), 2);
        if (!library && (view.qualifier().size() != 1 || view.names().size() != 1)) {
            return false;
        }
        final String owner = ScriptIdentifiers.normalize(builtInUnitOwner(view).text());
        final String unit = ScriptIdentifiers.normalize(view.names().getLast().text());
        final boolean named = owner.equals("duration") ? UnitLiteralShape.isDurationUnit(unit)
                : owner.equals("size") && UnitLiteralShape.isSizeUnit(unit);
        return named && (library
                || this.resolution(null, owner, XiniNamespace.TYPE) instanceof Resolution.NotFound<XiniSymbol>);
    }

    /**
     * Finds the name of the type in {@code duration::u} and {@code xini.prelude::duration::u}.
     *
     * @param view the path, which {@link #isBuiltInUnitOwner} accepts or tests
     * @return the name before the last one
     * @since 0.2.0
     */
    @NotNull
    private static SyntaxToken builtInUnitOwner(@NotNull final NameExprView view) {
        return view.names().size() == 1 ? view.qualifier().getFirst() : view.names().getFirst();
    }

    /**
     * Reports whether a name is one of the constants that every quantity type has.
     *
     * @param name the normalised name
     * @return whether it is {@code ZERO}, {@code MIN} or {@code MAX}
     */
    private static boolean isQuantityConstant(@NotNull final String name) {
        return name.equals("ZERO") || name.equals("MIN") || name.equals("MAX");
    }

    /**
     * Finds the quantity type that a path {@code M::name} is qualified with, without a report.
     *
     * <p>{@code M} is written as a name the file sees, also an alias, or as {@code module::M}.
     *
     * @param view the path
     * @return the quantity type that owns the last name, or {@code null} when the owner is no quantity type
     */
    @Nullable
    private CheckType unitOwner(@NotNull final NameExprView view) {
        final List<SyntaxToken> qualifier = view.qualifier();
        final List<SyntaxToken> names = view.names();
        final Resolution<XiniSymbol> owner;
        final String ownerModule;
        final String ownerName;
        if (qualifier.size() == 1 && names.size() == 1) {
            ownerModule = null;
            ownerName = ScriptIdentifiers.normalize(qualifier.getFirst().text());
            owner = this.resolution(null, ownerName, XiniNamespace.TYPE);
        } else if (!qualifier.isEmpty() && names.size() == 2) {
            final String moduleText = String.join(".", qualifier.stream().map(SyntaxToken::text).toList());
            final ModuleName module = ModuleName.lookup(moduleText);
            if (module == null || this.environment.scopes().module(this.environment.file(), module) == null) {
                return null;
            }
            ownerModule = moduleText;
            ownerName = ScriptIdentifiers.normalize(names.getFirst().text());
            owner = this.resolution(module, ownerName, XiniNamespace.TYPE);
        } else {
            return null;
        }
        if (!(owner instanceof final Resolution.Found<XiniSymbol> found)) {
            return null;
        }
        final XiniSymbol.Item item = found.symbol() instanceof final XiniSymbol.Import binding ? binding.target()
                : found.symbol() instanceof final XiniSymbol.Item declared ? declared : null;
        if (item == null) {
            return null;
        }
        if (item.kind() == ItemKind.QUANTITY) {
            final CheckType quantity = this.environment.types().typeOf(item);
            if (quantity.hasError() || UnitArithmetic.of(quantity) == null) {
                return null;
            }
            this.checker.references().symbol(found.symbol(), ownerModule, ownerName,
                    qualifier.getFirst().span());
            return quantity;
        }
        if (item.kind() != ItemKind.TYPE_ALIAS) {
            return null;
        }
        final CheckType aliased = this.environment.types().typeOf(item);
        final XiniType atom = aliased.form() == CheckType.Form.ATOM ? aliased.atom() : null;
        if (atom == null || atom.kind() != XiniValueKind.QUANTITY || UnitArithmetic.of(aliased) == null) {
            return null;
        }
        this.checker.references().symbol(found.symbol(), ownerModule, ownerName,
                    qualifier.getFirst().span());
        return aliased;
    }

    /**
     * Types the call of a value that is written as a name.
     *
     * <p>The name is a node of its own below the call, so it is one level of the tree like every other callee.
     *
     * @param callee types the name
     * @param name the name of the callee for reports
     * @param calleeSpan the span of the name
     * @param arguments the arguments
     * @param span the span of the call
     * @return the draft node, or poison after a report
     */
    @NotNull
    private Draft namedValueCall(@NotNull final Supplier<Draft> callee, @NotNull final String name,
                                 @NotNull final Span calleeSpan, @NotNull final List<ExprView> arguments,
                                 @NotNull final Span span) {
        if (!this.checker.enter(calleeSpan)) {
            this.checker.inferAll(arguments, 0);
            return Draft.error(span);
        }
        final Draft value;
        try {
            value = callee.get();
        } finally {
            this.checker.leave();
        }
        return this.flow.callValue(value, name, arguments, span);
    }

    /**
     * Types the call of an associated function.
     *
     * @param target the function and its type
     * @param text the path for reports
     * @param calleeSpan the span of the path
     * @param arguments the arguments
     * @param span the span of the call
     * @return the draft node, or poison after a report; a method needs a value before the dot
     */
    @NotNull
    private Draft associatedCall(@NotNull final Target target, @NotNull final String text,
                                 @NotNull final Span calleeSpan, @NotNull final List<ExprView> arguments,
                                 @NotNull final Span span) {
        final TypeTable.MethodType method = Objects.requireNonNull(target.method(), "method");
        if (method.hasSelf()) {
            this.checker.inferAll(arguments, 0);
            this.reports.wrongKind(calleeSpan, "associated function", "method", text);
            return Draft.error(span);
        }
        final Draft node = Draft.of(Draft.Kind.CALL_METHOD, span, method.signature().result());
        node.method = new MethodRef(Objects.requireNonNull(target.item(), "item"), method.name());
        final CaretRecorder caret = this.checker.caret();
        if (caret != null) {
            caret.callee(span, new CaretTypes.Callee.Method(target.item(), method.name()));
        }
        return this.checker.arguments(node, text, method.signature().parameterTypes(), arguments) ? node
                : Draft.error(span);
    }

    /**
     * Types the construction of a tuple variant.
     *
     * @param target the variant
     * @param text the path for reports
     * @param calleeSpan the span of the path
     * @param arguments the arguments
     * @param span the span of the call
     * @return the draft node, or poison after a report
     */
    @NotNull
    private Draft variantCall(@NotNull final Target target, @NotNull final String text,
                              @NotNull final Span calleeSpan, @NotNull final List<ExprView> arguments,
                              @NotNull final Span span) {
        final TypeTable.Variant variant = this.variant(target);
        if (variant.form() != TypeTable.Form.TUPLE) {
            this.checker.inferAll(arguments, 0);
            this.reports.wrongKind(calleeSpan, "tuple variant", phrase(variant.form()), text);
            return Draft.error(span);
        }
        final XiniSymbol.Item item = Objects.requireNonNull(target.item(), "item");
        final Draft node = Draft.of(Draft.Kind.VARIANT, span, CheckType.declared(item));
        node.item = item;
        node.index = target.variant();
        final List<CheckType> fields = variant.fields().stream().map(TypeTable.Field::type).toList();
        final CaretRecorder caret = this.checker.caret();
        if (caret != null) {
            caret.callee(span, new CaretTypes.Callee.Variant(item, variant.name()));
        }
        // the record that holds a field value is one level of the tree
        if (!this.checker.enter(span)) {
            return Draft.error(span);
        }
        try {
            if (!this.checker.arguments(node, text, fields, arguments)) {
                return Draft.error(span);
            }
        } finally {
            this.checker.leave();
        }
        for (int index = 0; index < node.children.size(); index++) {
            node.fields.add(index);
        }
        return node;
    }

    /**
     * Names the type of a preprocessor symbol for a message.
     *
     * @param constant the symbol, or {@code null}
     * @return {@code boolean}, {@code string} or {@code long}; the error type for {@code null}
     */
    @NotNull
    private static CheckType symbolType(@Nullable final XiniSymbol.Constant constant) {
        if (constant == null) {
            return CheckType.ERROR;
        }
        return switch (constant.type()) {
            case BOOL -> CheckType.BOOLEAN;
            case STRING -> CheckType.STRING;
            default -> CheckType.LONG;
        };
    }

    // --------------------------------------------------------------------------------------------- lookup

    /**
     * Resolves a plain name or a path, reporting why there is none.
     *
     * @param view the name
     * @param position what the place of the name needs
     * @param expected the expectation of the position, which decides between variants of one name
     * @return the target, or {@code null} after a report; also {@code null} without one for malformed syntax
     */
    @Nullable
    Target resolve(@NotNull final NameExprView view, @NotNull final NamePosition position,
                   @NotNull final Expectation<CheckType> expected) {
        return view.isQualified() && view.qualifier().isEmpty() ? null : this.resolve(view.qualifier(), view.names(),
                view.syntax().span(), position, expected);
    }

    /**
     * Resolves a plain name or a path given by its tokens, reporting why there is none.
     *
     * @param qualifier the parts of the dotted qualifier; empty for a plain name
     * @param names the names behind the qualifier
     * @param span the span of the whole path
     * @param position what the place of the path needs
     * @param expected the expectation of the position, which decides between variants of one name
     * @return the target, or {@code null} after a report; also {@code null} without one for malformed syntax
     */
    @Nullable
    Target resolve(@NotNull final List<SyntaxToken> qualifier, @NotNull final List<SyntaxToken> names,
                   @NotNull final Span span, @NotNull final NamePosition position,
                   @NotNull final Expectation<CheckType> expected) {
        if (qualifier.isEmpty()) {
            return names.size() != 1 ? null : this.lookup(null, ScriptIdentifiers.normalize(names.getFirst().text()),
                    names.getFirst().span(), position, expected);
        }
        if (names.isEmpty()) {
            return null;
        }
        if (isPrelude(qualifier)) {
            return this.preludeTarget(qualifier, names, span, position.wanted());
        }
        if (this.externs.isHostPath(qualifier, names)) {
            this.externs.notCalled(qualifier.getFirst(), names, span, position.wanted());
            return null;
        }
        final Span qualifierSpan = qualifier.getFirst().span().cover(qualifier.getLast().span());
        final String first = ScriptIdentifiers.normalize(qualifier.getFirst().text());
        if (qualifier.size() == 1 && names.size() == 1) {
            final Resolution<XiniSymbol> type = this.environment.scopes().resolve(this.environment.file(), first,
                    XiniNamespace.TYPE).resolution();
            if (type instanceof final Resolution.Found<XiniSymbol> found) {
                this.checker.references().symbol(found.symbol(), null, first, qualifierSpan);
                final Target owner = targetOf(found.symbol());
                return owner == null || owner.item() == null ? null
                        : this.member(owner.item(), names.getFirst(), position);
            }
        }
        final String moduleText = String.join(".", qualifier.stream().map(SyntaxToken::text).toList());
        final ModuleName module = ModuleName.lookup(moduleText);
        final String builtIn = qualifier.size() != 1 || names.size() != 1 ? null
                : PreludeNames.typeBeforeModule(this.environment.scopes(), this.environment.file(), first, module);
        if (builtIn != null) {
            this.preludeAlias(first, builtIn, qualifierSpan);
            return this.constant(CheckType.builtIn(builtIn), builtIn, names.getFirst());
        }
        if (module == null || this.environment.scopes().module(this.environment.file(), module) == null) {
            this.reports.moduleNotVisible(qualifierSpan, qualifier.size() == 1 ? ModuleHints.TYPE_OR_MODULE
                    : ModuleHints.MODULE, moduleText, this.reports.showsHelp() ? this.ownerHelp(qualifierSpan,
                    qualifier.size() == 1 ? first : null, moduleText, names, position,
                    this.isFunctionWanted(expected)) : null);
            return null;
        }
        final SyntaxToken token = names.getFirst();
        final String name = ScriptIdentifiers.normalize(token.text());
        if (names.size() == 1) {
            return this.lookup(module, name, token.span(), position, expected);
        }
        final Target owner = this.lookup(module, name, token.span(), NamePosition.OWNER, expected);
        if (owner == null || owner.item() == null) {
            return null;
        }
        final Target member = this.member(owner.item(), names.get(1), position);
        if (member != null && names.size() > 2) {
            this.reports.noMember(names.get(2).span(), ScriptIdentifiers.normalize(names.get(2).text()), name);
            return null;
        }
        return member;
    }

    /**
     * Resolves a path into the library module {@code xini.prelude}, reporting why there is none.
     *
     * <p>Functions and constructors are no targets, because the caller types them before it resolves a path. Here they
     * are names of the wrong kind.
     *
     * @param qualifier the parts of the path of the module
     * @param names the names behind the module
     * @param span the span of the whole path
     * @param wanted the kind that the position needs, for a report
     * @return the constant of a built-in type, or {@code null} after a report
     * @since 0.2.0
     */
    @Nullable
    private Target preludeTarget(@NotNull final List<SyntaxToken> qualifier, @NotNull final List<SyntaxToken> names,
                                 @NotNull final Span span, @NotNull final String wanted) {
        final SyntaxToken token = names.getFirst();
        final String first = ScriptIdentifiers.normalize(token.text());
        final int minor = this.environment.minor();
        if (names.size() == 1) {
            final String member = this.preludeMember(token, span);
            if (member != null) {
                this.reports.wrongKind(span, wanted, memberKind(member), PreludeNames.path(member));
            }
            return null;
        }
        if (minor < PreludeNames.RANKED_SINCE) {
            this.reports.needsVersion(span, PreludeNames.path(first), PreludeNames.RANKED_SINCE, minor);
            return null;
        }
        if (!isBuiltInType(first)) {
            if (PreludeNames.isVisible(first, minor)) {
                this.reports.wrongKind(qualifier.getFirst().span().cover(token.span()), "type", memberKind(first),
                        PreludeNames.path(first));
            } else {
                this.reports.nameNotFound(token.span(), first, PreludeNames.SCOPE, null);
            }
            return null;
        }
        final Target constant = this.constant(CheckType.builtIn(first), first, names.get(1));
        if (constant != null && names.size() > 2) {
            this.reports.noMember(names.get(2).span(), ScriptIdentifiers.normalize(names.get(2).text()), first);
            return null;
        }
        return constant;
    }

    /**
     * Names the kind of a value of the library, for a report.
     *
     * @param member the name of the member
     * @return the phrase
     * @since 0.2.0
     */
    @NotNull
    private static String memberKind(@NotNull final String member) {
        return DataTyping.isConstructor(member) || member.equals("None") ? "constructor" : "built-in function";
    }

    /**
     * Finds the function or the constructor behind {@code xini.prelude::}, reporting why there is none.
     *
     * @param token the name behind the module
     * @param span the span of the whole path
     * @return the name of the member, or {@code null} after a report
     * @since 0.2.0
     */
    @Nullable
    String preludeMember(@NotNull final SyntaxToken token, @NotNull final Span span) {
        final String name = ScriptIdentifiers.normalize(token.text());
        final int minor = this.environment.minor();
        final int needed = PreludeNames.pathMinor(name);
        if (needed > minor) {
            this.reports.needsVersion(span, PreludeNames.path(name), needed, minor);
            return null;
        }
        if (PreludeNames.minorOf(name) == PreludeNames.ABSENT) {
            this.reports.nameNotFound(token.span(), name, PreludeNames.SCOPE,
                    NearNames.closest(token.span(), name, PreludeNames.values(minor)));
            return null;
        }
        return name;
    }

    /**
     * Finds the function or the constructor of the language that a plain name means, without a report.
     *
     * <p>The names of the language have the lowest rank: a declaration, an import or a symbol of the file comes first.
     * An import from {@code xini.prelude} gives a member another name.
     *
     * @param name the normalised name, which is no local
     * @return the name of the member in the library, or {@code null} when the name means something else
     * @since 0.2.0
     */
    @Nullable
    String preludeName(@NotNull final String name) {
        if (!this.isUndeclared(name)) {
            return null;
        }
        final String imported = this.environment.scopes().preludeImport(this.environment.file(), name);
        // an import of a type leaves the value of its name alone
        final String member = imported == null || CheckType.isBuiltInName(imported) ? name : imported;
        return DataTyping.isConstructor(member) || member.equals("None") || this.checker.builtins().isFunction(member)
                ? member : null;
    }

    /**
     * Records that a name means a member of the language only because an import says so.
     *
     * @param name the normalised name as written
     * @param member the name of the member in the library
     * @param span the span of the name
     * @since 0.2.0
     */
    void preludeAlias(@NotNull final String name, @NotNull final String member, @NotNull final Span span) {
        if (!name.equals(member)) {
            this.checker.references().alias(name, span);
        } else {
            this.checker.references().builtInType(name, span);
        }
    }

    /**
     * Reports whether a qualifier is the path of the library module.
     *
     * @param qualifier the parts of the dotted qualifier
     * @return whether it is {@code xini.prelude}
     * @since 0.2.0
     */
    static boolean isPrelude(@NotNull final List<SyntaxToken> qualifier) {
        return qualifier.size() == 2 && ReservedModules.isPrelude(qualifier.getFirst().text() + '.'
                + qualifier.getLast().text());
    }

    /**
     * Reports whether a path leads into the library module and the version of the file has that path.
     *
     * @param qualifier the parts of the dotted qualifier
     * @param names the names behind the qualifier
     * @param count the number of names that the path must have
     * @return whether the path has that form
     * @since 0.2.0
     */
    private boolean isPreludePath(@NotNull final List<SyntaxToken> qualifier, @NotNull final List<SyntaxToken> names,
                                  final int count) {
        return names.size() == count && isPrelude(qualifier)
                && this.isRanked();
    }

    /**
     * Reports whether the file may take names of the language, which {@code xini.prelude::} then still reaches.
     *
     * @return whether the version of the file has ranked names
     * @since 0.2.0
     */
    boolean isRanked() {
        return this.environment.minor() >= PreludeNames.RANKED_SINCE;
    }

    /**
     * Looks up one name in the file or in a module, reporting why there is none.
     *
     * @param module the module, which the file can see, or {@code null} for the file itself
     * @param name the normalised name
     * @param span the span of the name
     * @param position what the place of the name needs
     * @param expected the expectation of the position, or {@code null}
     * @return the target, or {@code null} after a report
     */
    @Nullable
    Target lookup(@Nullable final ModuleName module, @NotNull final String name, @NotNull final Span span,
                  @NotNull final NamePosition position, @Nullable final Expectation<CheckType> expected) {
        final XiniNamespace namespace = position.namespace();
        final Resolution<XiniSymbol> resolution = this.resolution(module, name, namespace);
        if (resolution instanceof final Resolution.Found<XiniSymbol> found) {
            this.checker.references().symbol(found.symbol(), module == null ? null : module.toString(), name, span);
            return targetOf(found.symbol());
        }
        if (resolution instanceof Resolution.Inaccessible<XiniSymbol>) {
            this.reports.privateItem(span, name, module == null ? "this file" : module.toString(), false);
            return null;
        }
        if (!(resolution instanceof Resolution.NotFound<XiniSymbol>)) {
            this.reports.bug(span, "name resolution is ambiguous");
            return null;
        }
        if (module != null && !this.environment.scopes().moduleAnalysed(this.environment.file(), module)) {
            this.reports.privateItem(span, name, module.toString(), true);
            return null;
        }
        final XiniNamespace other = namespace == XiniNamespace.VALUE ? XiniNamespace.TYPE : XiniNamespace.VALUE;
        if (this.resolution(module, name, other) instanceof final Resolution.Found<XiniSymbol> found) {
            final Target target = targetOf(found.symbol());
            this.reports.wrongKind(span, position.wanted(), target == null || target.item() == null ? "constant"
                    : target.item().kind().phrase(), name);
            return null;
        }
        final String path = module != null ? null : this.variantPath(name, expected);
        if (path != null) {
            this.reports.unqualifiedVariant(span, path);
            return null;
        }
        if (module == null) {
            this.reports.nameNotFound(span, name, null, this.help.plain(name, span, position,
                    expected instanceof final Expectation.Check<CheckType> check ? check.expected() : null,
                    member -> member.equals(this.preludeName(member))));
        } else {
            this.reports.notInModule(span, name, position == NamePosition.CALL ? "function"
                    : position.namespace() == XiniNamespace.TYPE ? "type" : "name", module.toString(),
                    this.help.exported(name, span, position, Objects.requireNonNull(
                            this.environment.scopes().module(this.environment.file(), module), "module"),
                            this.isFunctionWanted(expected)), position == NamePosition.CALL ? this.call : null);
        }
        return null;
    }

    /**
     * Takes a local for a name that means nothing, because a report offers it in place of that name.
     *
     * @param name the normalised name that is written
     * @param meant the name that is offered
     * @return {@code true} if the written name means nothing and the offered one is a local, which then counts as read
     * @since 0.2.0
     */
    boolean readInstead(@NotNull final String name, @NotNull final String meant) {
        final LocalScopes.Binding local = this.scopes.find(meant);
        if (local == null || this.scopes.find(name) != null || this.preludeName(name) != null
                || !this.isUndeclared(name)) {
            return false;
        }
        local.read();
        return true;
    }

    /**
     * Reports whether a place expects a function.
     *
     * @param expected the expectation of the position, or {@code null}
     * @return {@code true} for an expected function type
     * @since 0.2.0
     */
    private boolean isFunctionWanted(@Nullable final Expectation<CheckType> expected) {
        return expected instanceof final Expectation.Check<CheckType> check
                && this.inference.resolve(check.expected()).form() == CheckType.Form.FUNCTION;
    }

    /**
     * Runs one lookup.
     *
     * @param module the module, or {@code null} for the file itself
     * @param name the normalised name
     * @param namespace the namespace to search
     * @return the result
     */
    @NotNull
    private Resolution<XiniSymbol> resolution(@Nullable final ModuleName module, @NotNull final String name,
                                              @NotNull final XiniNamespace namespace) {
        final ScriptScopes visible = this.environment.scopes();
        return (module == null ? visible.resolve(this.environment.file(), name, namespace)
                : visible.resolveQualified(this.environment.file(), module, name, namespace)).resolution();
    }

    /**
     * Reports whether a path in a pattern has the form {@code Value::Int} and means the type of the language.
     *
     * @param path the path
     * @return {@code false} when the file declares or imports a type named {@code Value} and the path does not name
     *         the library module
     */
    boolean isDynamicVariant(@NotNull final NamePatternView path) {
        if (this.isPreludePath(path.qualifier(), path.names(), 2)) {
            return ScriptIdentifiers.normalize(path.names().getFirst().text()).equals("Value");
        }
        if (path.qualifier().size() != 1 || path.names().size() != 1) {
            return false;
        }
        final String name = ScriptIdentifiers.normalize(path.qualifier().getFirst().text());
        return "Value".equals(PreludeNames.typeOf(this.environment.scopes(), this.environment.file(), name))
                && !(this.resolution(null, name, XiniNamespace.TYPE) instanceof Resolution.Found<XiniSymbol>);
    }

    /**
     * Reports whether the file declares no value of a name, so that a name of the language keeps its meaning.
     *
     * @param name the normalised name, which is no local
     * @return {@code true} when neither an item, an import nor a symbol has the name
     */
    boolean isUndeclared(@NotNull final String name) {
        return this.resolution(null, name, XiniNamespace.VALUE) instanceof Resolution.NotFound<XiniSymbol>;
    }

    /**
     * Finds what a plain name means as a value, without a report.
     *
     * @param name the normalised name
     * @param span the span of the name, where a reference to the value is recorded
     * @return the item or the symbol, or {@code null} when the file sees no such value
     */
    @Nullable
    Target visible(@NotNull final String name, @NotNull final Span span) {
        if (this.resolution(null, name, XiniNamespace.VALUE) instanceof final Resolution.Found<XiniSymbol> found) {
            this.checker.references().symbol(found.symbol(), null, name, span);
            return targetOf(found.symbol());
        }
        return null;
    }

    /**
     * Finds a member of a type by a path.
     *
     * <p>The members of a quantity type, and of an alias of one, are its constants {@code ZERO}, {@code MIN} and
     * {@code MAX}, which are found like the constants of a built-in type.
     *
     * @param type the type item, possibly an alias
     * @param token the name of the member
     * @param position what the place of the path needs
     * @return the variant, method, associated function or constant, or {@code null} after a report
     */
    @Nullable
    private Target member(@NotNull final XiniSymbol.Item type, @NotNull final SyntaxToken token,
                          @NotNull final NamePosition position) {
        if (type.kind() == ItemKind.QUANTITY) {
            final CheckType quantity = this.environment.types().typeOf(type);
            return quantity.hasError() ? null : this.constant(quantity, type.name().text(), token);
        }
        final CheckType aliased = type.kind() == ItemKind.TYPE_ALIAS ? this.environment.types().typeOf(type) : null;
        if (aliased != null && aliased.declaration() == null) {
            return aliased.hasError() ? null : this.constant(aliased, type.name().text(), token);
        }
        final XiniSymbol.Item owner = aliased == null ? type : aliased.declaration();
        final String name = ScriptIdentifiers.normalize(token.text());
        final TypeTable types = this.environment.types();
        final TypeTable.EnumType enumType = types.enumType(owner);
        if (enumType != null) {
            final int variant = this.variantIndex(enumType, name);
            if (variant >= 0) {
                return new Target(owner, null, variant, null);
            }
        }
        final TypeTable.MethodType method = types.method(owner, name);
        if (method != null) {
            return new Target(owner, null, -1, method);
        }
        if (enumType != null || types.struct(owner) != null) {
            this.reports.noMember(token.span(), name, owner.name().text(),
                    this.reports.showsHelp()
                            ? NearNames.closest(token.span(), name, this.members(owner, enumType, position)) : null);
        }
        return null;
    }

    /**
     * Lists the members of a declared type that would be correct behind its name.
     *
     * @param owner the struct or enum
     * @param type the enum, or {@code null} for a struct
     * @param position what the place of the path needs
     * @return the names of the variants of a fitting form, then of the associated functions if the path is called
     * @since 0.2.0
     */
    @NotNull
    private List<String> members(@NotNull final XiniSymbol.Item owner, @Nullable final TypeTable.EnumType type,
                                 @NotNull final NamePosition position) {
        final TypeTable.Form form = switch (position) {
            case CALL, TUPLE_PATTERN -> TypeTable.Form.TUPLE;
            case STRUCT -> TypeTable.Form.STRUCT;
            default -> TypeTable.Form.UNIT;
        };
        final List<String> names = new ArrayList<>();
        if (type != null) {
            type.variants().stream().filter(variant -> variant.form() == form).limit(NearNames.MAX_CANDIDATES)
                    .forEach(variant -> names.add(variant.name()));
        }
        if (position == NamePosition.CALL) {
            this.environment.types().methods(owner).stream().filter(method -> !method.hasSelf())
                    .limit(NearNames.MAX_CANDIDATES).forEach(method -> names.add(method.name()));
        }
        this.budget.step(names.size());
        return names;
    }

    /**
     * Returns the help for names that mean nothing.
     *
     * @return the help
     * @since 0.2.0
     */
    @NotNull
    NameHelp help() {
        return this.help;
    }

    /**
     * Finds a constant of a built-in type.
     *
     * @param type the type, or {@code null} for a name that is no type without arguments
     * @param typeName the name of the type as written
     * @param token the name of the constant
     * @return the constant, or {@code null} after a report
     */
    @Nullable
    private Target constant(@Nullable final CheckType type, @NotNull final String typeName,
                            @NotNull final SyntaxToken token) {
        final BuiltinTyping.Constant constant = this.checker.builtins().constant(type, typeName, token);
        return constant == null ? null : new Target(null, null, -1, null, constant);
    }

    /**
     * Finds the help for the part before {@code ::} that is neither a type nor a module.
     *
     * <p>A type or a module is only offered when it has the name behind it.
     *
     * @param span the span of the part
     * @param type the normalised part when it can be a type, else {@code null}
     * @param written the part as written
     * @param names the names behind it, at least one
     * @param position what the place of the path needs
     * @param functionWanted whether the place expects a function
     * @return the help and the changes, or {@code null} when an import with its own error was to bring the name
     * @since 0.2.0
     */
    @Nullable
    private Repair ownerHelp(@NotNull final Span span, @Nullable final String type, @NotNull final String written,
                             @NotNull final List<SyntaxToken> names, @NotNull final NamePosition position,
                             final boolean functionWanted) {
        final ScriptScopes visible = this.environment.scopes();
        final ResourceId file = this.environment.file();
        final String name = ScriptIdentifiers.normalize(names.getFirst().text());
        final boolean typed = type != null && names.size() == 1;
        if (typed) {
            if (NameAccess.isRejectedImport(visible, file, type)) {
                return null;
            }
            final Repair imported = ModuleHints.importOf(visible, file, span, new ModuleHints.Need(type,
                    XiniNamespace.TYPE, item -> this.hasMember(item, name, position)), this.environment.useSite(),
                    List::of);
            if (imported != null) {
                return imported;
            }
        }
        final List<String> modules = ModuleHints.modules(visible, file, written, names.size() == 1
                ? this.help.need(name, position, functionWanted)
                : new ModuleHints.Need(name, XiniNamespace.TYPE, item -> names.size() == 2 && this.hasMember(item,
                        ScriptIdentifiers.normalize(names.get(1).text()), position)));
        if (typed && modules.isEmpty()) {
            // the written name is a type of another file, so the name behind it is the mistake and not a module
            final ModuleHints.Need exported = new ModuleHints.Need(type, XiniNamespace.TYPE, item -> true);
            if (ModuleHints.importOf(visible, file, span, exported, List::of, List::of) != null
                    || this.isPrivateElsewhere(type)) {
                return null;
            }
        }
        final List<String> candidates = new ArrayList<>();
        if (typed) {
            for (final XiniSymbol symbol : NameAccess.spelledLike(visible, file, XiniNamespace.TYPE, written)) {
                this.budget.step();
                final Target target = targetOf(symbol);
                if (target != null && target.item() != null && this.hasMember(target.item(), name, position)) {
                    candidates.add(symbol.name().text());
                }
            }
            for (final String builtIn : XiniType.builtInNames()) {
                final CheckType known = CheckType.builtIn(builtIn);
                if (known != null && position == NamePosition.VALUE
                        && BuiltinTyping.constants(known).contains(name)) {
                    candidates.add(builtIn);
                }
            }
        }
        if (!modules.isEmpty() && modules.getFirst().endsWith("." + written)) {
            return ModuleHints.moduleRepair(span, modules);
        }
        candidates.addAll(0, modules);
        final List<String> nearest = NearNames.nearest(written, candidates);
        if (nearest.isEmpty() || modules.contains(nearest.getFirst())) {
            return ModuleHints.moduleRepair(span, nearest.isEmpty() ? nearest : modules);
        }
        return NearNames.repair(span, nearest);
    }

    /**
     * Reports whether a visible module has a private type of a name, which no import can bring.
     *
     * @param type the normalised name
     * @return {@code true} if such a type exists
     * @since 0.2.0
     */
    private boolean isPrivateElsewhere(@NotNull final String type) {
        final ScriptScopes visible = this.environment.scopes();
        final ResourceId file = this.environment.file();
        return visible.visibleModules(file).keySet().stream()
                .anyMatch(module -> visible.resolveQualifiedWithoutSuggestions(file, module, type, XiniNamespace.TYPE)
                        .resolution() instanceof Resolution.Inaccessible<XiniSymbol>);
    }

    /**
     * Reports whether a type has a member that would be correct at a position.
     *
     * @param type the type
     * @param name the normalised name of the member
     * @param position what the place of the path needs
     * @return {@code true} if {@code type::name} could stand there
     * @since 0.2.0
     */
    private boolean hasMember(@NotNull final XiniSymbol.Item type, @NotNull final String name,
                              @NotNull final NamePosition position) {
        if (position == NamePosition.ASSIGN) {
            return false;
        }
        final CheckType known = type.kind() == ItemKind.QUANTITY || type.kind() == ItemKind.TYPE_ALIAS
                ? this.environment.types().typeOf(type) : null;
        if (known != null && known.declaration() == null) {
            return position == NamePosition.VALUE && !known.hasError()
                    && BuiltinTyping.constants(known).contains(name);
        }
        final XiniSymbol.Item owner = known == null ? type : known.declaration();
        return this.members(owner, this.environment.types().enumType(owner), position).contains(name);
    }

    /**
     * Finds a variant by name.
     *
     * @param type the enum
     * @param name the normalised name
     * @return the declaration index, or {@code -1}
     */
    private int variantIndex(@NotNull final TypeTable.EnumType type, @NotNull final String name) {
        this.budget.step(type.variants().size() / UNITS_PER_STEP);
        for (int index = 0; index < type.variants().size(); index++) {
            if (type.variants().get(index).name().equals(name)) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Finds the path that an unqualified variant name stands for: in the expected enum first, then in the enums that
     * the file declares or imports, in declaration order, as far as {@link ScriptScopes#enums} lists them.
     *
     * @param name the normalised name
     * @param expected the expectation of the position, or {@code null}
     * @return the qualified path, or {@code null} when no enum has such a variant
     */
    @Nullable
    private String variantPath(@NotNull final String name, @Nullable final Expectation<CheckType> expected) {
        final List<XiniSymbol.Item> candidates = new ArrayList<>();
        if (expected instanceof final Expectation.Check<CheckType> check) {
            final XiniSymbol.Item wanted = this.inference.resolve(check.expected()).declaration();
            if (wanted != null) {
                candidates.add(wanted);
            }
        }
        candidates.addAll(NameAccess.enums(this.environment.scopes(), this.environment.file()));
        for (final XiniSymbol.Item candidate : candidates) {
            this.budget.step();
            final TypeTable.EnumType type = this.environment.types().enumType(candidate);
            if (type != null && this.variantIndex(type, name) >= 0) {
                return candidate.name().text() + "::" + name;
            }
        }
        return null;
    }

    /**
     * Returns the variant of a target.
     *
     * @param target a target with a variant index
     * @return the variant
     */
    @NotNull
    TypeTable.Variant variant(@NotNull final Target target) {
        return Objects.requireNonNull(this.environment.types().enumType(
                Objects.requireNonNull(target.item(), "item")), "enum").variants().get(target.variant());
    }

    /**
     * Turns a symbol of a scope into a target.
     *
     * @param symbol the symbol
     * @return the item behind an import, the item or the preprocessor symbol; {@code null} for any other symbol
     */
    @Nullable
    private static Target targetOf(@NotNull final XiniSymbol symbol) {
        if (symbol instanceof final XiniSymbol.Import binding) {
            return Target.of(binding.target());
        }
        if (symbol instanceof final XiniSymbol.Item item) {
            return Target.of(item);
        }
        return symbol instanceof final XiniSymbol.Constant constant ? new Target(null, constant, -1, null) : null;
    }

    /**
     * Names the shape of a variant for a report.
     *
     * @param form the shape
     * @return the phrase
     */
    @NotNull
    static String phrase(@NotNull final TypeTable.Form form) {
        return switch (form) {
            case UNIT -> "unit variant";
            case TUPLE -> "tuple variant";
            case STRUCT -> "struct variant";
        };
    }

    /**
     * Reports whether a name is a type of the language, which has no declaration in a scope.
     *
     * @param name the normalised name
     * @return {@code true} for a built-in type name
     */
    private static boolean isBuiltInType(@NotNull final String name) {
        return CheckType.isBuiltInName(name);
    }

    /**
     * Reads the text of a name without a qualifier.
     *
     * @param view the name
     * @return the normalised name, or {@code null} for a path and for malformed syntax
     */
    @Nullable
    static String plainName(@NotNull final NameExprView view) {
        final List<SyntaxToken> names = view.names();
        return view.isQualified() || names.size() != 1 ? null : ScriptIdentifiers.normalize(names.getFirst().text());
    }

    /**
     * Writes a name or path the way a report shows it.
     *
     * @param view the name
     * @return the normalised path
     */
    @NotNull
    static String pathText(@NotNull final NameExprView view) {
        return pathText(view.qualifier(), view.names());
    }

    /**
     * Writes a name or path given by its tokens the way a report shows it.
     *
     * @param qualifier the parts of the dotted qualifier; empty for a plain name
     * @param names the names behind the qualifier
     * @return the normalised path
     */
    @NotNull
    static String pathText(@NotNull final List<SyntaxToken> qualifier, @NotNull final List<SyntaxToken> names) {
        final String last = String.join("::", names.stream().map(SyntaxToken::text).toList());
        final String first = String.join(".", qualifier.stream().map(SyntaxToken::text).toList());
        return CheckReports.bounded(ScriptIdentifiers.normalize(first.isEmpty() ? last : first + "::" + last));
    }
}
