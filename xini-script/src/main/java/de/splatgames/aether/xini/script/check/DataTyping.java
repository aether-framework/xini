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

import de.splatgames.aether.nodes.analysis.unify.Expectation;
import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.value.DecodedString;
import de.splatgames.aether.xini.model.value.StringLiterals;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeRules;
import de.splatgames.aether.xini.script.type.TypeTable;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.value.StringValueView;
import de.splatgames.aether.xini.syntax.view.script.expression.AnchorExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.BlockExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.FieldExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.FieldInitView;
import de.splatgames.aether.xini.syntax.view.script.expression.IfExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.LoopExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.InterpolationView;
import de.splatgames.aether.xini.syntax.view.script.expression.ListExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.MapEntryExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.MapExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.MatchExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.NameExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ParenExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.StructExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.TemplateExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.TupleExprView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * Types the expressions that build composite values: list, map, tuple and struct literals, {@code None} and the
 * constructors, {@code ??} and interpolation.
 *
 * <p>An expectation of the same form types the parts, so {@code let xs: List<long> = [1]} needs no suffix; any other
 * expectation is left to the caller, which compares it with the finished type. Parts without an expectation agree on
 * one type among each other, and a part that nothing determines is an inference site that the end of the body settles
 * or reports.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DataTyping {

    /**
     * Number of UTF-16 units of template text that cost one budget step.
     */
    private static final int UNITS_PER_STEP = 64;
    /**
     * Longest expression that a help writes back, in UTF-16 units.
     *
     * @since 0.2.0
     */
    private static final int MAX_SHOWN = 64;

    /**
     * Checker that types the parts.
     */
    @NotNull private final TypeChecker checker;
    /**
     * Environment of the file.
     */
    @NotNull private final CheckEnvironment environment;
    /**
     * Budget charged per field and per stretch of text.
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
     * Literal typing, for the findings of escape sequences.
     */
    @NotNull private final LiteralTyping literals;
    /**
     * Checks that wait for the literal variables.
     */
    @NotNull private final List<Deferred> deferred;

    /**
     * Stores the collaborators.
     *
     * @param checker checker that types the parts
     * @param environment environment of the file
     * @param reports report sink
     * @param inference type solver
     * @param literals literal typing
     * @param deferred list that receives the checks that have to wait
     * @throws NullPointerException if an argument is {@code null}
     */
    DataTyping(@NotNull final TypeChecker checker, @NotNull final CheckEnvironment environment,
               @NotNull final CheckReports reports, @NotNull final Inference inference,
               @NotNull final LiteralTyping literals, @NotNull final List<Deferred> deferred) {
        this.checker = Objects.requireNonNull(checker, "checker");
        this.environment = Objects.requireNonNull(environment, "environment");
        this.budget = environment.budget();
        this.reports = Objects.requireNonNull(reports, "reports");
        this.inference = Objects.requireNonNull(inference, "inference");
        this.literals = Objects.requireNonNull(literals, "literals");
        this.deferred = Objects.requireNonNull(deferred, "deferred");
    }

    /**
     * Reads the type arguments of an expectation that has the wanted form.
     *
     * @param expected the expectation
     * @param form the form of the expression
     * @return the type arguments, or {@code null} when nothing or another form is expected
     */
    @Nullable
    private List<CheckType> parts(@NotNull final Expectation<CheckType> expected, @NotNull final CheckType.Form form) {
        if (!(expected instanceof final Expectation.Check<CheckType> check)) {
            return null;
        }
        final CheckType type = this.inference.resolve(check.expected());
        return type.form() == form ? type.arguments() : null;
    }

    /**
     * Finishes a node whose parts are typed.
     *
     * @param node the node with its children and its type
     * @return the same node
     */
    @NotNull
    private Draft finished(@NotNull final Draft node) {
        node.type = this.inference.limited(node.type, node.span);
        return this.inference.strict(node);
    }

    // ------------------------------------------------------------------------------- lists, maps and tuples

    /**
     * Types a list literal.
     *
     * @param view the literal
     * @param span its span
     * @param expected the expectation that flows in
     * @return the draft node
     */
    @NotNull
    Draft list(@NotNull final ListExprView view, @NotNull final Span span,
               @NotNull final Expectation<CheckType> expected) {
        final List<ExprView> elements = view.elements();
        final List<CheckType> wanted = this.parts(expected, CheckType.Form.LIST);
        final CheckType element;
        if (wanted != null) {
            element = wanted.getFirst();
        } else {
            element = elements.isEmpty() ? this.inference.site(span) : this.inference.literals().fresh();
        }
        final Draft node = Draft.of(Draft.Kind.LIST, span, CheckType.listOf(element));
        for (final ExprView part : elements) {
            node.children.add(this.checker.check(part, element, Inference.Style.MISMATCH));
        }
        return this.finished(node);
    }

    /**
     * Types a map literal. Whether the key type can be a key is judged when the body is finished.
     *
     * @param view the literal
     * @param span its span
     * @param expected the expectation that flows in
     * @return the draft node
     */
    @NotNull
    Draft map(@NotNull final MapExprView view, @NotNull final Span span,
              @NotNull final Expectation<CheckType> expected) {
        final List<MapEntryExprView> entries = view.entries();
        final List<CheckType> wanted = this.parts(expected, CheckType.Form.MAP);
        // the record that holds key and value is one level of the tree; a literal beyond the limit makes no sites
        if (!this.checker.enter(span)) {
            return Draft.error(span);
        }
        final CheckType key;
        final CheckType value;
        if (wanted != null) {
            key = wanted.get(0);
            value = wanted.get(1);
        } else if (entries.isEmpty()) {
            key = this.inference.literals().fresh();
            value = this.inference.literals().fresh();
            this.inference.site(span, CheckType.mapOf(key, value));
        } else {
            key = this.inference.literals().fresh();
            value = this.inference.literals().fresh();
        }
        final Draft node = Draft.of(Draft.Kind.MAP, span, CheckType.mapOf(key, value));
        boolean complete = true;
        try {
            for (final MapEntryExprView entry : entries) {
                complete &= this.part(entry.key(), key, node);
                complete &= this.part(entry.value(), value, node);
            }
        } finally {
            this.checker.leave();
        }
        if (!complete) {
            this.inference.poison(node.type);
            return Draft.error(span);
        }
        if (!node.children.isEmpty()) {
            this.deferred.add(new Deferred(Deferred.Kind.MAP_KEY, null, null, key, node.children.getFirst().span));
        }
        return this.finished(node);
    }

    /**
     * Types the key or the value of a map entry and adds it to the node.
     *
     * @param view the expression, or {@code null} for malformed syntax
     * @param expected the type of the key or value
     * @param node the node of the map
     * @return whether the expression is there
     */
    private boolean part(@Nullable final ExprView view, @NotNull final CheckType expected, @NotNull final Draft node) {
        if (view == null) {
            return false;
        }
        node.children.add(this.checker.check(view, expected, Inference.Style.MISMATCH));
        return true;
    }

    /**
     * Types a tuple or the unit value.
     *
     * @param view the tuple
     * @param span its span
     * @param expected the expectation that flows in
     * @return the draft node
     */
    @NotNull
    Draft tuple(@NotNull final TupleExprView view, @NotNull final Span span,
                @NotNull final Expectation<CheckType> expected) {
        if (view.isUnit()) {
            return Draft.of(Draft.Kind.UNIT, span, CheckType.UNIT);
        }
        final List<ExprView> elements = view.elements();
        if (elements.size() < 2) {
            this.checker.inferAll(elements, 0);
            return Draft.error(span);
        }
        final List<CheckType> parts = this.parts(expected, CheckType.Form.TUPLE);
        final List<CheckType> wanted = parts != null && parts.size() == elements.size() ? parts : null;
        final List<CheckType> types = new ArrayList<>(elements.size());
        final Draft node = Draft.of(Draft.Kind.TUPLE, span, CheckType.ERROR);
        for (int index = 0; index < elements.size(); index++) {
            final Draft element = wanted == null ? this.checker.infer(elements.get(index))
                    : this.checker.check(elements.get(index), wanted.get(index), Inference.Style.MISMATCH);
            node.children.add(element);
            types.add(wanted == null ? element.type : wanted.get(index));
        }
        node.type = CheckType.tupleOf(types);
        return this.finished(node);
    }

    // ------------------------------------------------------------------------------ optionals and results

    /**
     * Reports whether a name is one of the constructors {@code Some}, {@code Ok} and {@code Err}.
     *
     * @param name the normalised name
     * @return {@code true} for a constructor
     */
    static boolean isConstructor(@NotNull final String name) {
        return name.equals("Some") || name.equals("Ok") || name.equals("Err");
    }

    /**
     * Types {@code None}.
     *
     * @param span the span of the name
     * @param expected the expectation that flows in
     * @return the draft node
     */
    @NotNull
    Draft none(@NotNull final Span span, @NotNull final Expectation<CheckType> expected) {
        final List<CheckType> wanted = this.parts(expected, CheckType.Form.OPTIONAL);
        return Draft.of(Draft.Kind.OPTIONAL, span, CheckType.optionalOf(wanted == null
                ? this.inference.site(span) : wanted.getFirst()));
    }

    /**
     * Types a call of {@code Some}, {@code Ok} or {@code Err}, and rejects a call of {@code None}.
     *
     * @param name the name that is called
     * @param nameSpan the span of the name
     * @param arguments the arguments
     * @param span the span of the call
     * @param expected the expectation that flows in
     * @return the draft node, or poison after a report
     */
    @NotNull
    Draft constructor(@NotNull final String name, @NotNull final Span nameSpan,
                      @NotNull final List<ExprView> arguments, @NotNull final Span span,
                      @NotNull final Expectation<CheckType> expected) {
        if (!isConstructor(name)) {
            this.checker.inferAll(arguments, 0);
            this.reports.notCallable(nameSpan,
                    this.inference.show(CheckType.optionalOf(this.inference.literals().fresh())));
            return Draft.error(span);
        }
        final boolean some = name.equals("Some");
        final int side = name.equals("Err") ? 1 : 0;
        final List<CheckType> wanted = this.parts(expected, some ? CheckType.Form.OPTIONAL : CheckType.Form.RESULT);
        final CaretRecorder caret = this.checker.caret();
        if (caret != null) {
            caret.callee(span, new CaretTypes.Callee.Constructor(name, wanted == null ? CheckType.ERROR
                    : wanted.get(side)));
        }
        if (arguments.size() != 1) {
            this.checker.inferAll(arguments, 0);
            this.reports.wrongArgumentCount(span, name, 1, arguments.size());
            return Draft.error(span);
        }
        final Draft value = wanted == null ? this.checker.infer(arguments.getFirst())
                : this.checker.check(arguments.getFirst(), wanted.get(side), Inference.Style.MISMATCH);
        final CheckType type = wanted == null ? value.type : wanted.get(side);
        if (caret != null) {
            caret.callee(span, new CaretTypes.Callee.Constructor(name, type));
        }
        final Draft node = Draft.of(some ? Draft.Kind.OPTIONAL : Draft.Kind.RESULT, span, CheckType.ERROR);
        node.children.add(value);
        if (some) {
            node.type = CheckType.optionalOf(type);
        } else {
            // a value that never yields leaves the other side without a use, and nothing is left to infer
            final CheckType other = wanted != null ? wanted.get(1 - side)
                    : this.inference.resolve(type).form() == CheckType.Form.NEVER ? CheckType.NEVER
                    : this.inference.site(span);
            node.flag = side == 0;
            node.type = side == 0 ? CheckType.resultOf(type, other) : CheckType.resultOf(other, type);
        }
        return this.finished(node);
    }

    /**
     * Types {@code a ?? b}.
     *
     * <p>The left side is a {@code T?} or a {@code Result<T, E>}. The right side is a {@code T}, or again the type of
     * the left side, so that the operator chains; which of the two it is follows from how often the type of the right
     * side wraps its value, compared with {@code T}.
     *
     * @param leftView the left side, or {@code null} for malformed syntax
     * @param rightView the right side, or {@code null} for malformed syntax
     * @param span the span of the operation
     * @return the draft node, or poison after a report
     */
    @NotNull
    Draft coalesce(@Nullable final ExprView leftView, @Nullable final ExprView rightView, @NotNull final Span span) {
        final Draft left = leftView == null ? null : this.checker.infer(leftView);
        if (left == null || rightView == null) {
            if (rightView != null) {
                this.checker.infer(rightView);
            }
            return Draft.error(span);
        }
        final CheckType wrapped = this.inference.known(left);
        if (wrapped.form() != CheckType.Form.OPTIONAL && wrapped.form() != CheckType.Form.RESULT) {
            final Draft other = this.checker.infer(rightView);
            if (wrapped.form() == CheckType.Form.NEVER) {
                final Draft node = Draft.of(Draft.Kind.COALESCE, span, CheckType.NEVER);
                node.children.add(left);
                node.children.add(other);
                return node;
            }
            this.inference.poison(other.type);
            this.inference.poison(wrapped);
            if (!wrapped.hasError()) {
                this.reports.operatorNotDefined(span, "??", this.inference.show(wrapped), null);
            }
            return Draft.error(span);
        }
        final CheckType value = wrapped.arguments().getFirst();
        final Draft right = this.inference.resolve(value).form() == wrapped.form() || isBlock(rightView)
                ? this.checker.infer(rightView) : this.checker.expression(rightView, Expectation.check(value));
        final CheckType type = this.wrappings(right.type, wrapped.form()) > this.wrappings(value, wrapped.form())
                ? wrapped : value;
        final Draft node = Draft.of(Draft.Kind.COALESCE, span, type);
        this.inference.coerce(right, type, Inference.Style.MISMATCH);
        node.children.add(left);
        node.children.add(right);
        return node;
    }

    /**
     * Reports whether an expression is a block, an {@code if}, a {@code match} or a {@code loop}, which would report
     * an expectation inside themselves.
     *
     * @param view the expression
     * @return {@code true} for a block, an {@code if}, a {@code match} or a {@code loop}, also in parentheses
     */
    private static boolean isBlock(@NotNull final ExprView view) {
        ExprView inner = view;
        while (inner instanceof final ParenExprView paren && paren.inner() != null) {
            inner = paren.inner();
        }
        return inner instanceof BlockExprView || inner instanceof IfExprView || inner instanceof MatchExprView
                || inner instanceof LoopExprView;
    }

    /**
     * Counts how often a type wraps its value in optionals or results.
     *
     * @param type the type
     * @param form the form to count
     * @return the number of directly nested types of the form
     */
    private int wrappings(@NotNull final CheckType type, @NotNull final CheckType.Form form) {
        CheckType current = this.inference.resolve(type);
        int count = 0;
        while (current.form() == form) {
            count++;
            current = this.inference.resolve(current.arguments().getFirst());
        }
        return count;
    }

    // ------------------------------------------------------------------------------------ struct literals

    /**
     * Types a struct literal, also one of a struct variant.
     *
     * <p>A report about the fields keeps the declared type of the literal, so one wrong field causes no second report
     * where the value is used.
     *
     * @param view the literal
     * @param span its span
     * @param expected the expectation that flows in, which helps to explain an unqualified variant
     * @return the draft node, poison after a report
     */
    @NotNull
    Draft struct(@NotNull final StructExprView view, @NotNull final Span span,
                 @NotNull final Expectation<CheckType> expected) {
        final NameExprView name = view.name();
        final PathTyping.Target target = name == null ? null
                : this.checker.paths().resolve(name, NamePosition.STRUCT, expected);
        final String text = name == null ? "" : PathTyping.pathText(name);
        final Span nameSpan = name == null ? span : name.syntax().span();
        final boolean based = hasBase(view);
        final Draft node = Draft.of(Draft.Kind.STRUCT, span, CheckType.ERROR);
        final List<TypeTable.Field> declared = target == null ? null
                : this.declared(target, text, nameSpan, based, node);
        // the record that holds a field value is one level of the tree
        if (!this.checker.enter(span)) {
            return Draft.error(span);
        }
        final List<FieldInitView> fields = view.fields();
        final GivenFields given = new GivenFields(this.reports, this.budget, text, declared,
                fields.stream().map(FieldInitView::nameToken).filter(Objects::nonNull)
                        .map(token -> ScriptIdentifiers.normalize(token.text())).toList(),
                !based && !view.syntax().containsError());
        boolean valid;
        try {
            valid = this.fields(fields, declared, node, given);
        } finally {
            this.checker.leave();
        }
        if (declared == null) {
            return Draft.error(span);
        }
        if (based) {
            valid &= this.part(view.base(), node.type, node);
            node.flag = true;
        } else if (view.syntax().containsError()) {
            // a field that the parser could not read is reported there; it is not missing as well
            valid = false;
        } else {
            valid &= given.complete(nameSpan, missing -> this.missingFields(view, missing));
        }
        if (!valid) {
            final Draft poison = Draft.error(span);
            poison.type = node.type;
            return poison;
        }
        return this.inference.strict(node);
    }

    /**
     * Builds the change that adds the missing fields to a struct literal.
     *
     * @param view the literal
     * @param missing the missing fields in declaration order
     * @return the change, or {@code null} if a field has a type without a plain first value
     * @since 0.2.0
     */
    @Nullable
    private Suggestion missingFields(@NotNull final StructExprView view, @NotNull final List<TypeTable.Field> missing) {
        final List<String> parts = new ArrayList<>();
        for (final TypeTable.Field field : missing) {
            this.checker.step();
            final String value = this.placeholder(field.type());
            if (value == null) {
                return null;
            }
            parts.add(field.name() + ": " + value);
        }
        final List<FieldInitView> fields = view.fields();
        final TextEdit[] edits = AddedParts.edits(view.syntax(), fields.isEmpty() ? null : fields.getLast().syntax(),
                parts);
        return edits == null ? null : TextFixes.likely("Add missing fields", edits);
    }

    /**
     * Writes a value that stands in a new field until the author decides.
     *
     * @param type the type of the field
     * @return the source of the value, or {@code null} if no value of the type is as good as another
     * @since 0.2.0
     */
    @Nullable
    private String placeholder(@NotNull final CheckType type) {
        if (type.form() == CheckType.Form.OPTIONAL) {
            return this.checker.meansLibrary("None") ? "None" : null;
        }
        if (type.form() == CheckType.Form.LIST) {
            return "[]";
        }
        final XiniSymbol.Item declaration = type.declaration();
        if (declaration != null) {
            final TypeTable.EnumType choices = this.environment.types().enumType(declaration);
            final String name = choices == null ? null : this.environment.typeName(declaration);
            return name == null ? null : choices.variants().stream()
                    .filter(variant -> variant.form() == TypeTable.Form.UNIT).findFirst()
                    .map(variant -> name + "::" + variant.name()).orElse(null);
        }
        if (TypeRules.isInteger(type)) {
            return "0";
        }
        if (TypeRules.isFloat(type)) {
            return "0.0";
        }
        return type.equals(CheckType.STRING) ? "\"\"" : type.equals(CheckType.BOOLEAN) ? "false"
                : type.equals(CheckType.DURATION) ? "0s" : type.equals(CheckType.SIZE) ? "0B" : null;
    }

    /**
     * Finds the fields that a struct literal or a struct pattern has to give and sets declaration and type of the node.
     *
     * @param target what the name of the literal means
     * @param text the name for reports
     * @param span the span of the name
     * @param based whether the literal has a base
     * @param node the node of the literal
     * @return the declared fields, or {@code null} after a report and for a rejected declaration
     */
    @Nullable
    List<TypeTable.Field> declared(@NotNull final PathTyping.Target target, @NotNull final String text,
                                   @NotNull final Span span, final boolean based, @NotNull final Draft node) {
        if (target.item() == null) {
            if (target.builtin() != null) {
                this.reports.wrongKind(span, "struct", "constant", text);
            }
            return null;
        }
        if (target.method() != null) {
            this.reports.wrongKind(span, "struct", target.method().hasSelf() ? "method" : "associated function",
                    text);
            return null;
        }
        if (target.variant() >= 0) {
            final TypeTable.Variant variant = this.checker.paths().variant(target);
            if (variant.form() != TypeTable.Form.STRUCT || based) {
                this.reports.wrongKind(span, based ? "struct" : "struct variant", PathTyping.phrase(variant.form()),
                        text);
                return null;
            }
            node.kind = Draft.Kind.VARIANT;
            node.index = target.variant();
            node.item = target.item();
            node.type = CheckType.declared(target.item());
            return variant.fields();
        }
        XiniSymbol.Item item = target.item();
        if (item.kind() == ItemKind.TYPE_ALIAS) {
            final CheckType aliased = this.environment.types().typeOf(item);
            if (aliased.hasError()) {
                return null;
            }
            item = aliased.declaration() == null ? item : aliased.declaration();
        }
        if (item.kind() != ItemKind.STRUCT) {
            this.reports.wrongKind(span, "struct", item.kind().phrase(), text);
            return null;
        }
        final TypeTable.StructType struct = this.environment.types().struct(item);
        if (struct == null) {
            return null;
        }
        node.item = item;
        node.type = CheckType.declared(item);
        return struct.fields();
    }

    /**
     * Types the fields of a struct literal in source order.
     *
     * @param fields the written fields
     * @param declared the declared fields, or {@code null} when they are unknown and the values are only typed
     * @param node the node that receives the values
     * @param given counts and reports the fields
     * @return whether every field is well-formed, declared and given once
     */
    private boolean fields(@NotNull final List<FieldInitView> fields, @Nullable final List<TypeTable.Field> declared,
                           @NotNull final Draft node, @NotNull final GivenFields given) {
        boolean valid = true;
        for (final FieldInitView field : fields) {
            this.budget.step();
            final SyntaxToken token = field.nameToken();
            final String name = token == null ? null : ScriptIdentifiers.normalize(token.text());
            final Integer position = given.position(name);
            final CheckType type = position == null || declared == null ? null : declared.get(position).type();
            final String meant = name == null || !field.isShorthand() ? null : given.meant(name);
            if (meant != null && this.checker.paths().readInstead(name, meant)) {
                // the local of the field is what the shorthand names, so writing it repairs both
                valid &= given.give(token.span(), name, near -> near);
                continue;
            }
            final Draft value = this.fieldValue(field, name, type);
            if (name == null || value == null) {
                valid = false;
                // the parser reported the field
                given.skip(name);
            } else {
                valid &= given.give(token.span(), name, repair(field, name, value));
            }
            if (value != null && position != null) {
                node.fields.add(position);
                node.children.add(value);
            }
        }
        return valid;
    }

    /**
     * Tells how a field is written with another name.
     *
     * @param field the field
     * @param name its normalised name
     * @param value the typed value
     * @return a function of the other name, or {@code null} for a shorthand whose value does not exist either
     * @since 0.2.0
     */
    @Nullable
    private static UnaryOperator<String> repair(@NotNull final FieldInitView field, @NotNull final String name,
                                                @NotNull final Draft value) {
        if (field.value() != null) {
            return near -> near;
        }
        return value.kind == Draft.Kind.ERROR ? null : near -> near + ": " + name;
    }

    /**
     * Types the value of one field.
     *
     * @param field the field
     * @param name the normalised name, or {@code null} for malformed syntax
     * @param type the declared type, or {@code null} when it is unknown
     * @return the draft node, or {@code null} for malformed syntax
     */
    @Nullable
    private Draft fieldValue(@NotNull final FieldInitView field, @Nullable final String name,
                             @Nullable final CheckType type) {
        final ExprView view = field.value();
        if (view != null) {
            if (type == null) {
                return this.dropped(this.checker.infer(view));
            }
            return this.checker.check(view, type, Inference.Style.MISMATCH);
        }
        final SyntaxToken token = field.nameToken();
        if (name == null || token == null || !field.isShorthand()) {
            return null;
        }
        final Draft draft = this.checker.paths().named(name, token.span(), NamePosition.SHORTHAND,
                type == null ? Expectation.infer() : Expectation.check(type));
        if (type == null) {
            return this.dropped(draft);
        }
        this.inference.coerce(draft, type, Inference.Style.MISMATCH);
        return draft;
    }

    /**
     * Marks a value that is typed only to find the names inside it, because its place was reported.
     *
     * @param draft the typed value
     * @return the same draft, whose open variables are poisoned and never reported
     */
    @NotNull
    private Draft dropped(@NotNull final Draft draft) {
        this.inference.poison(draft.type);
        return draft;
    }

    /**
     * Reports whether a struct literal has a {@code ..}, even one without an expression behind it.
     *
     * @param view the literal
     * @return {@code true} for a literal with a base
     */
    private static boolean hasBase(@NotNull final StructExprView view) {
        for (int index = 0; index < view.syntax().elementCount(); index++) {
            if (view.syntax().element(index) instanceof final SyntaxNode child
                    && child.kind().equals(XiniKind.STRUCT_BASE.kind())) {
                return true;
            }
        }
        return false;
    }

    // --------------------------------------------------------------------------------------- interpolation

    /**
     * Types a string with interpolations.
     *
     * <p>The text parts are decoded as one literal in which every interpolation is replaced by a run of one placeholder
     * character as long as its source. That keeps the offsets of the findings right and lets the layout of a text
     * block see whole lines. The decoded text is then cut at the runs, whose lengths are known.
     *
     * @param view the template
     * @param span its span
     * @return a {@link Draft.Kind#TEMPLATE} node, or poison
     */
    @NotNull
    Draft template(@NotNull final TemplateExprView view, @NotNull final Span span) {
        final List<SyntaxElement> parts = new ArrayList<>();
        final StringBuilder texts = new StringBuilder();
        final SyntaxNode syntax = view.syntax();
        SyntaxToken start = null;
        boolean valid = view.isTerminated();
        for (int index = 0; index < syntax.elementCount(); index++) {
            final SyntaxElement element = syntax.element(index);
            this.budget.step();
            if (element.kind().equals(XiniKind.TEMPLATE_START.kind()) && element instanceof final SyntaxToken token) {
                start = token;
            } else if (element.kind().equals(XiniKind.TEMPLATE_TEXT.kind())
                    && element instanceof final SyntaxToken token) {
                parts.add(token);
                texts.append(token.text());
            } else if (element.kind().equals(XiniKind.INTERPOLATION.kind())) {
                parts.add(element);
            } else if (!element.kind().equals(XiniKind.TEMPLATE_END.kind())) {
                valid = false;
            }
        }
        final StringValueView.Form form = view.isTextBlock() ? StringValueView.Form.TEXT_BLOCK
                : StringValueView.Form.STRING;
        final String decoded = start == null || !valid ? null : this.decode(form, start, parts, texts.toString());
        final Draft node = Draft.of(Draft.Kind.TEMPLATE, span, CheckType.STRING);
        valid = this.assemble(node, parts, decoded) && decoded != null;
        return valid ? node : Draft.error(span);
    }

    /**
     * Decodes the text of a template with placeholders for the interpolations.
     *
     * @param form the form of the literal
     * @param start the opening delimiter
     * @param parts the text tokens and interpolations in source order
     * @param texts the joined text parts
     * @return the placeholder character followed by the decoded text, or {@code null} after a report
     */
    @Nullable
    private String decode(@NotNull final StringValueView.Form form, @NotNull final SyntaxToken start,
                          @NotNull final List<SyntaxElement> parts, @NotNull final String texts) {
        long placeholders = 0;
        for (final SyntaxElement part : parts) {
            placeholders += part instanceof SyntaxNode ? part.range().length() : 0;
        }
        String avoid = texts;
        // an escape can produce the first placeholder; the second one avoids the decoded text as well
        for (int attempt = 0; attempt < 2; attempt++) {
            final char placeholder = placeholder(avoid);
            final StringBuilder raw = new StringBuilder(start.text());
            for (final SyntaxElement part : parts) {
                if (part instanceof final SyntaxToken token) {
                    raw.append(token.text());
                } else {
                    raw.repeat(placeholder, part.range().length());
                }
            }
            this.budget.step(raw.length() / UNITS_PER_STEP);
            final DecodedString decoded = StringLiterals.decode(form, raw.append(start.text()).toString());
            if (!decoded.isDecoded()) {
                this.literals.escapes(start.span(), decoded);
                return null;
            }
            if (decoded.value().chars().filter(unit -> unit == placeholder).count() == placeholders) {
                this.literals.escapes(start.span(), decoded);
                return placeholder + decoded.value();
            }
            avoid = texts + decoded.value();
        }
        this.reports.bug(start.span(), "the text of a template has no free placeholder");
        return null;
    }

    /**
     * Chooses a character that a text does not contain.
     *
     * @param text the text
     * @return the first free character from U+E000, or U+E000 when every candidate occurs
     */
    private static char placeholder(@NotNull final String text) {
        final BitSet used = new BitSet();
        text.chars().forEach(used::set);
        final int free = used.nextClearBit('\uE000');
        return free < '\uFFFE' ? (char) free : '\uE000';
    }

    /**
     * Tells how an expression without a text form gets into a text.
     *
     * @param view the interpolated expression
     * @return the help, or {@code null} in a version in which such a value has no {@code to_string}
     * @since 0.2.0
     */
    @Nullable
    private String textHelp(@NotNull final ExprView view) {
        if (this.environment.minor() < 1) {
            return null;
        }
        return isShortPath(view) ? "write `" + view.syntax().text() + ".to_string()`"
                : "convert it with `to_string()`";
    }

    /**
     * Reports whether an expression is a plain path such as {@code xs} or {@code self.ports} that fits into a help.
     *
     * <p>The length is compared first, so the loop is short whatever the source contains.
     *
     * @param view the expression
     * @return {@code true} for names behind a name or an anchor, without white space
     * @since 0.2.0
     */
    private static boolean isShortPath(@NotNull final ExprView view) {
        if (view.syntax().range().length() > MAX_SHOWN
                || view.syntax().text().chars().anyMatch(Character::isWhitespace)) {
            return false;
        }
        ExprView part = view;
        while (part instanceof final FieldExprView field) {
            if (field.form() != FieldExprView.Form.NAME) {
                return false;
            }
            part = field.receiver();
        }
        return part instanceof NameExprView || part instanceof AnchorExprView;
    }

    /**
     * Types the interpolations and adds them and the decoded text to the node.
     *
     * @param node the node of the template
     * @param parts the text tokens and interpolations in source order
     * @param decoded the placeholder character followed by the decoded text, or {@code null} to add no text
     * @return whether every interpolation has an expression
     */
    private boolean assemble(@NotNull final Draft node, @NotNull final List<SyntaxElement> parts,
                             @Nullable final String decoded) {
        boolean complete = true;
        int position = 1;
        for (final SyntaxElement part : parts) {
            if (part instanceof final SyntaxNode interpolation) {
                final ExprView inner = new InterpolationView(interpolation).expression();
                position += interpolation.range().length();
                if (inner == null) {
                    complete = false;
                    continue;
                }
                final Draft value = this.checker.infer(inner);
                this.deferred.add(new Deferred(Deferred.Kind.DISPLAYABLE, null, null, value.type, value.span, null,
                        this.textHelp(inner)));
                node.children.add(value);
            } else if (decoded != null && position < decoded.length()) {
                final int next = decoded.indexOf(decoded.charAt(0), position);
                final int end = next < 0 ? decoded.length() : next;
                if (end > position) {
                    node.children.add(LiteralTyping.fixed(part.span(),
                            XiniValue.of(decoded.substring(position, end)), CheckType.STRING));
                }
                position = end;
            }
        }
        return complete;
    }
}
