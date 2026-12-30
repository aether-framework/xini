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
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.MethodRef;
import de.splatgames.aether.xini.script.hir.UnitArithmetic;
import de.splatgames.aether.xini.script.name.NearNames;
import de.splatgames.aether.xini.script.name.Repair;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeRules;
import de.splatgames.aether.xini.script.type.TypeTable;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.view.script.expression.AnchorExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.FieldExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.IndexExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.MethodCallExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.NameExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ParenExprView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Types access to the parts of a value: {@code value.name}, {@code tuple.0}, {@code value[index]}, the method call
 * {@code value.name(arguments)} and the assignment to a part of a local.
 *
 * <p>All of them need the type of the receiver at once. A literal receiver takes its default type, and a
 * receiver that nothing has determined yet is {@code XINI2304}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MemberTyping {


    /**
     * Checker that types receiver and index.
     */
    @NotNull private final TypeChecker checker;
    /**
     * Declared types.
     */
    @NotNull private final TypeTable types;
    /**
     * Report sink.
     */
    @NotNull private final CheckReports reports;
    /**
     * Type solver.
     */
    @NotNull private final Inference inference;
    /**
     * Typing of names, for symbols with a dotted name.
     */
    @NotNull private final PathTyping paths;
    /**
     * Visible locals, for the root of an assigned place.
     */
    @NotNull private final LocalScopes scopes;
    /**
     * Typing of configuration paths, for a call of a function in a section.
     */
    @NotNull private final ConfigurationTyping configuration;
    /**
     * Application of a unit, for the postfix form {@code e.u}.
     */
    @NotNull private final PostfixUnits units;

    /**
     * Stores the collaborators.
     *
     * @param checker checker that types receiver and index
     * @param types declared types
     * @param reports report sink
     * @param inference type solver
     * @param paths typing of names
     * @param scopes visible locals
     * @param configuration typing of configuration paths
     * @param units application of a unit
     * @throws NullPointerException if an argument is {@code null}
     */
    MemberTyping(@NotNull final TypeChecker checker, @NotNull final TypeTable types,
                 @NotNull final CheckReports reports, @NotNull final Inference inference,
                 @NotNull final PathTyping paths, @NotNull final LocalScopes scopes,
                 @NotNull final ConfigurationTyping configuration, @NotNull final PostfixUnits units) {
        this.checker = Objects.requireNonNull(checker, "checker");
        this.types = Objects.requireNonNull(types, "types");
        this.reports = Objects.requireNonNull(reports, "reports");
        this.inference = Objects.requireNonNull(inference, "inference");
        this.paths = Objects.requireNonNull(paths, "paths");
        this.scopes = Objects.requireNonNull(scopes, "scopes");
        this.configuration = Objects.requireNonNull(configuration, "configuration");
        this.units = Objects.requireNonNull(units, "units");
    }

    /**
     * Types a field access, the preprocessor symbol that the chain of names spells, or a postfix unit.
     *
     * <p>A configuration path was read before this point, and a symbol is tried first here. A tuple or a struct
     * receiver then has its field; a name after an integer is a unit; a name after a float, a {@code duration}, a
     * {@code size} or a quantity that would be a unit is {@code XINI2323}. An integer literal or symbol is not given
     * its default type before the unit is known, because it takes the base type of the unit.
     *
     * @param view the access
     * @param span its span
     * @param expected the expectation that flows in
     * @param partner the resolved type of the operand beside the access, which chooses among the quantity types that
     *         declare the unit, or {@code null}; when it is an error already, an ambiguity is not reported again
     * @return the draft node, or poison after a report
     */
    @NotNull
    Draft field(@NotNull final FieldExprView view, @NotNull final Span span,
                @NotNull final Expectation<CheckType> expected, @Nullable final CheckType partner) {
        final Draft symbol = this.paths.dotted(view, span, expected);
        if (symbol != null) {
            return symbol;
        }
        final ExprView receiverView = view.receiver();
        if (receiverView == null) {
            return Draft.error(span);
        }
        final Draft receiver = this.checker.infer(receiverView);
        this.receiver(span, receiver);
        if (isMalformed(view)) {
            this.inference.poison(receiver.type);
            return Draft.error(span);
        }
        final SyntaxToken token = view.nameToken();
        final boolean named = view.form() == FieldExprView.Form.NAME && token != null;
        final boolean report = partner == null || !partner.hasError();
        if (named && this.units.adapts(receiver)) {
            return this.adapted(receiver, receiverView, token, span, expected, partner, report);
        }
        final CheckType type = this.inference.known(receiver);
        final Draft node = Draft.with(Draft.Kind.FIELD, span, CheckType.ERROR, receiver);
        if (type.hasError() || type.form() == CheckType.Form.NEVER) {
            return this.inference.strict(node);
        }
        if (named) {
            final String name = ScriptIdentifiers.normalize(token.text());
            if (TypeRules.isInteger(type)) {
                final PostfixUnits.Choice choice = this.units.lookup(name, expected, partner, span, receiverView,
                        report);
                if (choice != null && !choice.ambiguous()) {
                    return this.units.apply(receiver, receiverView, choice, token.span(), span);
                }
                if (choice == null) {
                    this.units.unknown(token.span(), name, this.inference.show(type));
                }
                this.inference.poison(type);
                return Draft.error(span);
            }
            if (TypeRules.isFloat(type) || UnitArithmetic.of(type) != null) {
                final PostfixUnits.Choice choice = this.units.lookup(name, expected, partner, span, receiverView,
                        false);
                if (choice != null) {
                    this.units.notAnInteger(receiver, receiverView, choice, type);
                    this.inference.poison(type);
                    return Draft.error(span);
                }
            }
        }
        if (this.part(node, type, view)) {
            return node;
        }
        this.inference.poison(type);
        return Draft.error(span);
    }

    /**
     * Types a name after an integer literal or symbol, which takes the base type of the unit it names.
     *
     * @param receiver the receiver, still an open literal variable
     * @param receiverView the receiver as written
     * @param token the name
     * @param span the span of the access
     * @param expected the expectation that flows in
     * @param partner the resolved type of the operand beside the access, or {@code null}
     * @param report whether an ambiguity is reported
     * @return the product, or poison after a report
     */
    @NotNull
    private Draft adapted(@NotNull final Draft receiver, @NotNull final ExprView receiverView,
                          @NotNull final SyntaxToken token, @NotNull final Span span,
                          @NotNull final Expectation<CheckType> expected, @Nullable final CheckType partner,
                          final boolean report) {
        final String name = ScriptIdentifiers.normalize(token.text());
        final PostfixUnits.Choice choice = this.units.lookup(name, expected, partner, span, receiverView, report);
        if (choice != null && !choice.ambiguous()) {
            return this.units.apply(receiver, receiverView, choice, token.span(), span);
        }
        if (choice != null) {
            this.inference.poison(receiver.type);
            return Draft.error(span);
        }
        final CheckType type = this.inference.known(receiver);
        if (!type.hasError()) {
            this.units.unknown(token.span(), name, this.inference.show(type));
        }
        this.inference.poison(type);
        return Draft.error(span);
    }

    /**
     * Reports whether a field access lacks the name, which the parser reported.
     *
     * @param view the access
     * @return {@code true} when there is no name to look up
     */
    private static boolean isMalformed(@NotNull final FieldExprView view) {
        final FieldExprView.Form form = view.form();
        return form == null || (view.nameToken() == null && form != FieldExprView.Form.TEMPLATE);
    }

    /**
     * Looks up the field or tuple element that an access names and stores its position and type in a node.
     *
     * @param node the node to complete
     * @param type the type of the receiver
     * @param view the access, which has a name
     * @return {@code false} after a report
     */
    private boolean part(@NotNull final Draft node, @NotNull final CheckType type, @NotNull final FieldExprView view) {
        final Span span = view.syntax().span();
        final FieldExprView.Form form = Objects.requireNonNull(view.form(), "form");
        final SyntaxToken token = view.nameToken();
        final String text = token == null ? "" : token.text();
        final int index = this.index(type, form, text);
        if (index < 0) {
            final String name = switch (form) {
                case NAME -> ScriptIdentifiers.normalize(text);
                case TUPLE_INDEX -> text;
                case QUOTED, TEMPLATE -> "\"...\"";
            };
            this.reports.noMember(token == null ? span : token.span(), name, this.inference.show(type),
                    form == FieldExprView.Form.NAME && token != null && this.reports.showsHelp()
                            ? this.nearField(type, token.span(), name) : null);
            return false;
        }
        node.index = index;
        node.type = type.form() == CheckType.Form.TUPLE ? type.arguments().get(index)
                : Objects.requireNonNull(this.types.struct(Objects.requireNonNull(type.declaration(),
                        "declaration")), "struct").fields().get(index).type();
        return true;
    }

    /**
     * Finds the field of a struct that an unknown name most likely means.
     *
     * @param type the type of the receiver
     * @param span the span of the name
     * @param name the normalised name
     * @return the help and the change, or {@code null}
     * @since 0.2.0
     */
    @Nullable
    private Repair nearField(@NotNull final CheckType type, @NotNull final Span span, @NotNull final String name) {
        final TypeTable.StructType struct = type.declaration() == null ? null : this.types.struct(type.declaration());
        return struct == null ? null
                : NearNames.closest(span, name, struct.fields().stream().map(TypeTable.Field::name).toList());
    }

    /**
     * Finds the position of a field.
     *
     * @param type the type of the receiver
     * @param form the form of the name
     * @param text the source text of the name
     * @return the position, or {@code -1} when the type has no such field
     */
    private int index(@NotNull final CheckType type, @NotNull final FieldExprView.Form form,
                      @NotNull final String text) {
        if (type.form() == CheckType.Form.TUPLE && form == FieldExprView.Form.TUPLE_INDEX) {
            for (int index = 0; index < type.arguments().size(); index++) {
                if (Integer.toString(index).equals(text)) {
                    return index;
                }
            }
            return -1;
        }
        final TypeTable.StructType struct = type.declaration() == null ? null : this.types.struct(type.declaration());
        if (struct == null || form != FieldExprView.Form.NAME) {
            return -1;
        }
        final String name = ScriptIdentifiers.normalize(text);
        final List<TypeTable.Field> fields = struct.fields();
        for (int index = 0; index < fields.size(); index++) {
            if (fields.get(index).name().equals(name)) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Types an index access: a list by an {@code int}, a map by its key type.
     *
     * @param view the access
     * @param span its span
     * @return the draft node, or poison after a report
     */
    @NotNull
    Draft index(@NotNull final IndexExprView view, @NotNull final Span span) {
        final ExprView receiverView = view.receiver();
        final ExprView indexView = view.index();
        if (receiverView == null || indexView == null) {
            if (receiverView != null) {
                this.checker.infer(receiverView);
            }
            if (indexView != null) {
                this.checker.infer(indexView);
            }
            return Draft.error(span);
        }
        final Draft receiver = this.checker.infer(receiverView);
        final CheckType type = this.inference.known(receiver);
        final Draft node = Draft.with(Draft.Kind.INDEX, span, CheckType.ERROR, receiver);
        this.element(node, type, indexView);
        if (node.type.hasError()) {
            this.inference.poison(type);
        }
        return this.inference.strict(node);
    }

    /**
     * Types the index of an access, adds it to a node and stores the type of the element in the node.
     *
     * @param node the node to complete; its type stays the error type after a report
     * @param type the type of the receiver
     * @param view the index
     */
    private void element(@NotNull final Draft node, @NotNull final CheckType type, @NotNull final ExprView view) {
        if (type.form() != CheckType.Form.LIST && type.form() != CheckType.Form.MAP) {
            final Draft index = this.checker.infer(view);
            node.children.add(index);
            if (!type.hasError() && type.form() != CheckType.Form.NEVER) {
                this.reports.operatorNotDefined(node.span, "[]", this.inference.show(type), null);
            }
            if (type.form() != CheckType.Form.NEVER) {
                this.inference.poison(index.type);
            }
            return;
        }
        final boolean list = type.form() == CheckType.Form.LIST;
        node.children.add(this.checker.check(view, list ? CheckType.INT : type.arguments().getFirst(),
                Inference.Style.MISMATCH));
        node.type = type.arguments().getLast();
    }

    /**
     * Notes the type of a receiver when the caret is behind it.
     *
     * @param span span of the field access or the method call
     * @param value the value before the dot
     * @since 0.2.0
     */
    private void receiver(@NotNull final Span span, @NotNull final Draft value) {
        final CaretRecorder caret = this.checker.caret();
        if (caret != null) {
            caret.receiver(span, value.type, this.checker.builtins().isChangeable(value));
        }
    }

    // ---------------------------------------------------------------------------------------- method calls

    /**
     * Types a method call. The methods that a struct or an enum declares are found here, all others are built in.
     *
     * <p>A declared method hides a built-in one of the same name, also when it has no {@code self}.
     *
     * @param view the call
     * @param span its span
     * @return the draft node, or poison after a report
     */
    @NotNull
    Draft method(@NotNull final MethodCallExprView view, @NotNull final Span span) {
        final Draft called = this.configuration.call(view, span);
        if (called != null) {
            return called;
        }
        final ExprView receiverView = view.receiver();
        final SyntaxToken token = view.nameToken();
        final List<ExprView> arguments = view.arguments();
        final Draft receiver = receiverView == null ? Draft.error(span) : this.checker.infer(receiverView);
        this.receiver(span, receiver);
        if (token == null) {
            this.checker.inferAll(arguments, 0);
            return Draft.error(span);
        }
        final CheckType type = this.inference.known(receiver);
        if (type.form() == CheckType.Form.NEVER) {
            // the call is never reached, and without a type there is no method to name
            this.checker.inferAll(arguments, 0);
            return receiver;
        }
        final XiniSymbol.Item owner = type.declaration();
        if (type.hasError()) {
            this.checker.inferAll(arguments, 0);
            return Draft.error(span);
        }
        if (owner == null) {
            return this.checker.builtins().method(this, view, token, receiver, type, span);
        }
        final String name = ScriptIdentifiers.normalize(token.text());
        final TypeTable.MethodType method = this.types.method(owner, name);
        if (method == null && this.checker.builtins().hasMethod(type, name)) {
            return this.checker.builtins().method(this, view, token, receiver, type, span);
        }
        if (method == null || !method.hasSelf()) {
            this.checker.inferAll(arguments, 0);
            if (method == null) {
                this.checker.builtins().reportMissing(token, name, receiver, type);
            } else {
                this.reports.wrongKind(token.span(), "method", "associated function", name);
            }
            return Draft.error(span);
        }
        if (!view.typeArguments().isEmpty()) {
            this.checker.inferAll(arguments, 0);
            this.reports.wrongKind(token.span(), "method with type parameters", "method", name);
            return Draft.error(span);
        }
        final Draft node = Draft.with(Draft.Kind.CALL_METHOD, span, method.signature().result(), receiver);
        node.method = new MethodRef(owner, method.name());
        final List<CheckType> parameters = method.signature().parameterTypes();
        final CaretRecorder caret = this.checker.caret();
        if (caret != null) {
            caret.callee(span, new CaretTypes.Callee.Method(owner, method.name()));
        }
        return this.checker.arguments(node, name, parameters.subList(1, parameters.size()), arguments) ? node
                : Draft.error(span);
    }

    // ---------------------------------------------------------------------------------------------- places

    /**
     * Types an assignment whose place is not a plain name: a path of fields and indexes, or no place at all.
     *
     * <p>The path has to start at a local declared {@code let mut}, or name a data key. The links are collected by a
     * loop, so a path of any length costs one level of the tree.
     *
     * @param place the assigned place
     * @param operator the operator of a compound assignment, or {@code null}
     * @param valueView the value
     * @param span the span of the statement
     * @return the statement node
     */
    @NotNull
    Draft assign(@NotNull final ExprView place, @Nullable final BinaryOperator operator,
                 @NotNull final ExprView valueView, @NotNull final Span span) {
        final List<ExprView> links = new ArrayList<>();
        ExprView root = place;
        while (root != null) {
            this.checker.step();
            final ExprView inner;
            if (root instanceof final FieldExprView field) {
                inner = field.receiver();
                links.add(root);
            } else if (root instanceof final IndexExprView index) {
                inner = index.receiver();
                links.add(root);
            } else if (root instanceof final ParenExprView paren) {
                inner = paren.inner();
            } else {
                break;
            }
            root = inner;
        }
        if (root != place && root instanceof NameExprView) {
            this.checker.paths().help().assigningPart(root.syntax().span());
        }
        final LocalScopes.Binding local = this.root(root);
        if (root != null && local == null) {
            final Draft written = this.configuration.write(root, links, place, operator, valueView, span);
            if (written != null) {
                return written;
            }
        }
        if (root == null || local == null) {
            return this.notPlace(root, place, valueView, span);
        }
        final boolean lacksMut = this.lacksMut(local);
        if (lacksMut) {
            this.inference.poison(local.type());
        }
        final boolean writable = !lacksMut && this.isWritable(local, place.syntax().span());
        final Draft node = Draft.of(Draft.Kind.UPDATE, span, CheckType.UNIT);
        node.local = local.id();
        node.binary = operator;
        final List<Diagnostic> outer = lacksMut ? this.reports.hold() : null;
        final CheckType type = this.path(node, local, links.reversed());
        if (type == null || !writable) {
            final Draft value = this.checker.infer(valueView);
            if (lacksMut) {
                this.reports.release(outer, () -> this.notMutable(local, place.syntax().span(),
                        this.inference.accepts(type, value.type)));
            }
            this.inference.poison(value.type);
            return Draft.with(Draft.Kind.EXPR, span, CheckType.UNIT, value);
        }
        if (operator == null) {
            node.children.add(this.checker.check(valueView, type, Inference.Style.MISMATCH));
            return node;
        }
        this.scopes.read(local);
        final Draft operand = this.checker.infer(valueView);
        final Draft current = Draft.of(Draft.Kind.LOCAL, place.syntax().span(), type);
        this.inference.coerce(this.checker.operation(operator, current, operand, span), type,
                Inference.Style.MISMATCH);
        node.children.add(operand);
        return node;
    }

    /**
     * Finds the local that a place starts at.
     *
     * @param root the innermost receiver, or {@code null} for malformed syntax
     * @return the local, or {@code null} when the place starts at something else
     */
    @Nullable
    private LocalScopes.Binding root(@Nullable final ExprView root) {
        if (root instanceof final AnchorExprView anchor) {
            return anchor.anchor() == AnchorExprView.Anchor.SELF ? this.scopes.find(PathTyping.RECEIVER) : null;
        }
        final String name = root instanceof final NameExprView view ? PathTyping.plainName(view) : null;
        return name == null ? null : this.scopes.find(name);
    }

    /**
     * Reports whether a local can be assigned here.
     *
     * <p>The assignment could have been what decides an open type of the local, so a report poisons that type. It comes
     * before the path of the place is typed, which would otherwise ask for the type again.
     *
     * @param local the local
     * @param span the span of the place
     * @return {@code false} after a report
     */
    boolean isWritable(@NotNull final LocalScopes.Binding local, @NotNull final Span span) {
        final String name = local.id().name();
        if (this.scopes.isCaptured(local)) {
            local.read();
            this.reports.capturedAssignment(span, name);
            this.inference.poison(local.type());
            return false;
        }
        if (!local.mutable()) {
            this.notMutable(local, span, true);
            this.inference.poison(local.type());
            return false;
        }
        // another name would have to change here as well
        local.renamedAs(LocalScopes.Renaming.NONE);
        return true;
    }

    /**
     * Reports whether a local could be assigned if its declaration had {@code mut}.
     *
     * @param local the local
     * @return {@code true} if the word is all that is missing
     * @since 0.2.0
     */
    boolean lacksMut(@NotNull final LocalScopes.Binding local) {
        return !local.mutable() && local.changeable() && !this.scopes.isCaptured(local);
    }

    /**
     * Reports an assignment to a local that is not declared {@code mut}.
     *
     * @param local the local
     * @param span the span of the place
     * @param fits whether the value has the type of the place, so that the word is all that is missing
     * @since 0.2.0
     */
    void notMutable(@NotNull final LocalScopes.Binding local, @NotNull final Span span, final boolean fits) {
        final String name = local.id().name();
        final boolean receiver = name.equals(PathTyping.RECEIVER);
        if (!receiver && !local.changeable()) {
            this.reports.neverMutable(span, name, local.parameter());
            return;
        }
        this.reports.notMutable(span, name, receiver
                ? new Repair("a method cannot change its receiver; return the changed value")
                : Repair.of("declare it `let mut " + name + "`", !fits ? null : TextFixes.likely(
                "Declare with `let mut`", TextEdit.insert(local.span().unit(), local.span().start(), "mut "))));
    }

    /**
     * Types an assignment that does not start at a local.
     *
     * <p>The mistake is reported once: an error inside the place stands for it, and otherwise the report about the
     * place covers what would follow from its parts, such as a {@code ?} that the body could not carry. A place that
     * starts at no name, such as a literal or a call, is not named in the message.
     *
     * @param root the innermost receiver, or {@code null} for malformed syntax
     * @param place the whole place
     * @param valueView the value
     * @param span the span of the statement
     * @return an expression statement of the value
     */
    @NotNull
    private Draft notPlace(@Nullable final ExprView root, @NotNull final ExprView place,
                           @NotNull final ExprView valueView, @NotNull final Span span) {
        if (root != null) {
            final int errors = this.reports.errors();
            final int pending = this.checker.flow().pending();
            final CheckType type = this.inference.resolve(this.checker.infer(place).type);
            if (!type.hasError() && this.reports.errors() == errors) {
                this.checker.flow().forget(pending);
                this.reports.notMutable(place.syntax().span(),
                        root instanceof final NameExprView view ? PathTyping.pathText(view) : null,
                        "only a local declared `let mut` and its parts can be assigned");
            }
            this.inference.poison(type);
        }
        final Draft value = this.checker.infer(valueView);
        this.inference.poison(value.type);
        return Draft.with(Draft.Kind.EXPR, span, CheckType.UNIT, value);
    }

    /**
     * Types the links of a place and adds them to the statement.
     *
     * @param node the statement node
     * @param local the local the place starts at
     * @param links the links from the local outwards
     * @return the type of the part, or {@code null} after a report; the indexes of all links are typed in any case
     */
    @Nullable
    private CheckType path(@NotNull final Draft node, @NotNull final LocalScopes.Binding local,
                           @NotNull final List<ExprView> links) {
        // stands for the value that the next link is applied to
        Draft current = Draft.of(Draft.Kind.LOCAL, node.span, local.type());
        current.local = local.id();
        for (final ExprView link : links) {
            this.checker.step();
            final Span span = link.syntax().span();
            final CheckType type = this.inference.known(current);
            final Draft step;
            if (link instanceof final FieldExprView field) {
                final CaretRecorder caret = this.checker.caret();
                if (caret != null) {
                    caret.receiver(span, current.type, this.scopes.isAssignable(local));
                }
                step = Draft.of(Draft.Kind.STEP_FIELD, span, CheckType.ERROR);
                // after a local that is never set there is no part to name, and nothing to report
                if (!isMalformed(field) && !type.hasError() && type.form() != CheckType.Form.NEVER) {
                    this.part(step, type, field);
                }
            } else {
                step = Draft.of(Draft.Kind.STEP_INDEX, span, CheckType.ERROR);
                final ExprView index = ((IndexExprView) link).index();
                if (index == null || !this.checker.enter(span)) {
                    step.children.add(Draft.error(span));
                } else {
                    try {
                        this.element(step, type, index);
                    } finally {
                        this.checker.leave();
                    }
                }
            }
            node.children.add(step);
            current = step;
        }
        return this.inference.resolve(current.type).form() == CheckType.Form.ERROR ? null : current.type;
    }
}
