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
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.UnitArithmetic;
import de.splatgames.aether.xini.script.name.NearNames;
import de.splatgames.aether.xini.script.name.Repair;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.SignatureType;
import de.splatgames.aether.xini.script.type.TypeTable;
import de.splatgames.aether.xini.syntax.view.script.expression.BlockExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.CallExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.IfArmView;
import de.splatgames.aether.xini.syntax.view.script.expression.IfExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.LiteralExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.MatchArmView;
import de.splatgames.aether.xini.syntax.view.script.expression.MatchExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.MethodCallExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.NameExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ParenExprView;
import de.splatgames.aether.xini.syntax.view.script.type.TypeView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Types calls of built-in functions and methods, and the constants of built-in types.
 *
 * <p>What exists is read from {@link BuiltinSignatures}; only the application of a signature is written here. A type
 * parameter becomes a variable of the body, which the arguments solve from left to right, so a closure behind the value
 * that fixes its parameter types needs no annotation. A bound on a type that is still open waits until the body is
 * finished.
 *
 * <p>Every path that drops a call after a report poisons the receiver and the variables of the call, so that one
 * mistake stays one report.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class BuiltinTyping {

    /**
     * The signatures of the language.
     */
    @NotNull private static final BuiltinSignatures SIGNATURES = BuiltinSignatures.standard();
    /**
     * Names of the constants of every quantity type.
     *
     * @since 0.2.0
     */
    private static final List<String> QUANTITY_CONSTANTS = List.of("ZERO", "MIN", "MAX");
    /**
     * Help for a mutating method on something else than a local.
     */
    private static final String NOT_A_PLACE = "only a local declared `let mut` and its parts can be changed";

    /**
     * Checker that types the arguments.
     */
    @NotNull private final TypeChecker checker;
    /**
     * Members of the declared types, for the bounds.
     */
    @NotNull private final TypeTable types;
    /**
     * Conversions between built-in types.
     *
     * @since 0.2.0
     */
    @NotNull private final Conversions conversions;
    /**
     * Report sink.
     */
    @NotNull private final CheckReports reports;
    /**
     * Type solver.
     */
    @NotNull private final Inference inference;
    /**
     * Visible locals, for the receiver of a mutating method.
     */
    @NotNull private final LocalScopes scopes;
    /**
     * Checks that wait for the literal variables.
     */
    @NotNull private final List<Deferred> deferred;
    /**
     * Minor version of the language that the file uses. It decides which functions and methods exist.
     *
     * @since 0.2.0
     */
    private final int minor;

    /**
     * Stores the collaborators.
     *
     * @param checker checker that types the arguments
     * @param types members of the declared types
     * @param conversions conversions between built-in types
     * @param reports report sink
     * @param inference type solver
     * @param scopes visible locals
     * @param deferred checks that wait for the literal variables
     * @param minor minor version of the language that the file uses
     * @throws NullPointerException if an argument is {@code null}
     */
    BuiltinTyping(@NotNull final TypeChecker checker, @NotNull final TypeTable types,
                  @NotNull final Conversions conversions, @NotNull final CheckReports reports,
                  @NotNull final Inference inference, @NotNull final LocalScopes scopes,
                  @NotNull final List<Deferred> deferred, final int minor) {
        this.checker = Objects.requireNonNull(checker, "checker");
        this.types = Objects.requireNonNull(types, "types");
        this.conversions = Objects.requireNonNull(conversions, "conversions");
        this.reports = Objects.requireNonNull(reports, "reports");
        this.inference = Objects.requireNonNull(inference, "inference");
        this.scopes = Objects.requireNonNull(scopes, "scopes");
        this.deferred = Objects.requireNonNull(deferred, "deferred");
        this.minor = minor;
    }

    /**
     * The value of a constant such as {@code int::MAX}.
     *
     * @param value the value
     * @param type its type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Constant(@NotNull XiniValue value, @NotNull CheckType type) {
    }

    // ------------------------------------------------------------------------------------------- functions

    /**
     * Reports whether a name is a function that every script of this version can call.
     *
     * @param name the normalised name
     * @return {@code true} for a name such as {@code min}; {@code false} for a constructor such as {@code Some}
     */
    boolean isFunction(@NotNull final String name) {
        return SIGNATURES.function(name, this.minor) != null;
    }

    /**
     * Types a call of a built-in function.
     *
     * @param name the name of the function
     * @param nameSpan the span of the name
     * @param arguments the arguments
     * @param span the span of the call
     * @param expected the expectation that flows in
     * @return the draft node, or poison after a report
     */
    @NotNull
    Draft function(@NotNull final String name, @NotNull final Span nameSpan, @NotNull final List<ExprView> arguments,
                   @NotNull final Span span, @NotNull final Expectation<CheckType> expected) {
        this.checker.step();
        final BuiltinSignature signature = Objects.requireNonNull(SIGNATURES.function(name, this.minor),
                "signature");
        final Map<String, CheckType> variables = new HashMap<>();
        this.open(signature, variables);
        final Draft node = Draft.of(Draft.Kind.CALL_BUILTIN, span, CheckType.ERROR);
        node.builtin = signature;
        final CaretRecorder caret = this.checker.caret();
        if (caret != null) {
            caret.callee(span, new CaretTypes.Callee.Builtin(signature, variables));
        }
        final boolean counted;
        if (!signature.typeParameters().isEmpty() && arguments.size() == signature.parameters().size()) {
            this.join(node, parameterTypes(signature, variables), arguments, expected);
            counted = true;
        } else {
            counted = this.checker.arguments(node, name, parameterTypes(signature, variables), arguments);
        }
        return counted && this.finish(node, 0, signature, variables, nameSpan) ? node : this.dropped(variables, span);
    }

    /**
     * Types arguments that share one type, whatever their order.
     *
     * <p>Once the type is known, an argument is checked against it, as an argument of a declared function is. Until
     * then the order matters for one thing only: a string literal of one character is a {@code char} where one is
     * expected and a {@code string} elsewhere. So an argument that can end in such a literal waits until the others
     * have said what the type is, and after them the expected type of the call may say that it is {@code char};
     * otherwise {@code min(c, "a")} and {@code min("a", c)} would differ.
     *
     * @param node the node of the call, which gets the arguments in source order
     * @param parameters the parameter types, as many as arguments
     * @param arguments the arguments
     * @param expected the expectation for the call, whose result has the type of the arguments
     */
    private void join(@NotNull final Draft node, @NotNull final List<CheckType> parameters,
                      @NotNull final List<ExprView> arguments, @NotNull final Expectation<CheckType> expected) {
        final List<Integer> mixed = new ArrayList<>();
        final List<Integer> texts = new ArrayList<>();
        for (int index = 0; index < arguments.size(); index++) {
            final ExprView argument = arguments.get(index);
            final CheckType parameter = parameters.get(index);
            if (this.inference.resolve(parameter).isResolved()) {
                node.children.add(this.checker.check(argument, parameter, Inference.Style.MISMATCH));
                continue;
            }
            final TextShare share = this.textShare(argument);
            if (share == TextShare.NONE) {
                final Draft draft = this.checker.infer(argument);
                this.inference.coerce(draft, parameter, Inference.Style.MISMATCH);
                node.children.add(draft);
            } else {
                node.children.add(Draft.error(node.span));
                (share == TextShare.SOME ? mixed : texts).add(index);
            }
        }
        // an argument that is text in some branches only can still tell the type
        mixed.addAll(texts);
        if (!mixed.isEmpty() && expected instanceof final Expectation.Check<CheckType> check
                && this.inference.resolve(check.expected()).equals(CheckType.CHAR)) {
            final CheckType parameter = this.inference.resolve(parameters.getFirst());
            if (parameter.form() == CheckType.Form.VARIABLE) {
                // numbers rule the type out; then the call as a whole is reported
                final CheckType _ = this.inference.unifyOperands(parameter, CheckType.CHAR);
            }
        }
        for (final int index : mixed) {
            node.children.set(index, this.checker.check(arguments.get(index), parameters.get(index),
                    Inference.Style.MISMATCH));
        }
        this.inference.strict(node);
    }

    /**
     * Tells how many of the values that an expression can have are string literals.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum TextShare {
        /**
         * No value is a string literal, or the expression is not looked into.
         */
        NONE,
        /**
         * Some values are string literals.
         */
        SOME,
        /**
         * Every value is a string literal.
         */
        ALL
    }

    /**
     * Looks for string literals at the ends of an argument.
     *
     * <p>Parentheses, blocks, conditionals, {@code match} and calls of the functions whose result has the type of their
     * arguments are looked into, because an expected type flows through them. A block with statements is not: its
     * statements may decide types that a later argument needs, so it keeps its place in the order. A loop keeps the
     * depth of the search independent of the source.
     *
     * @param view the argument
     * @return the share of string literals without interpolation
     */
    @NotNull
    private TextShare textShare(@NotNull final ExprView view) {
        boolean text = false;
        boolean other = false;
        final ArrayDeque<ExprView> pending = new ArrayDeque<>();
        pending.add(view);
        while (!pending.isEmpty()) {
            this.checker.step();
            final List<ExprView> inner = this.ends(pending.removeLast());
            if (inner == null) {
                text = true;
            } else if (inner.isEmpty()) {
                other = true;
            } else {
                pending.addAll(inner);
            }
        }
        return !text ? TextShare.NONE : other ? TextShare.SOME : TextShare.ALL;
    }

    /**
     * Finds the expressions that give an expression its value.
     *
     * @param view the expression
     * @return the expressions, empty when the expression is not looked into, or {@code null} for a string literal
     */
    @Nullable
    private List<ExprView> ends(@NotNull final ExprView view) {
        final List<ExprView> ends = new ArrayList<>();
        switch (view) {
            case final LiteralExprView literal -> {
                return literal.form() == LiteralExprView.Form.STRING
                        || literal.form() == LiteralExprView.Form.RAW_STRING ? null : ends;
            }
            case final ParenExprView paren -> ends.add(paren.inner());
            case final BlockExprView block -> ends.add(block.statements().isEmpty() ? block.tail() : null);
            case final IfExprView conditional -> {
                for (final IfArmView arm : conditional.arms()) {
                    ends.add(arm.block());
                }
                ends.add(conditional.elseBlock());
            }
            case final MatchExprView match -> {
                for (final MatchArmView arm : match.arms()) {
                    ends.add(arm.body());
                }
            }
            case final CallExprView call -> {
                final String name = call.callee() instanceof final NameExprView callee
                        ? PathTyping.plainName(callee) : null;
                final BuiltinSignature signature = name == null ? null
                        : SIGNATURES.function(name, this.minor);
                if (signature != null && signature.result() instanceof SignatureType.Variable) {
                    ends.addAll(call.arguments());
                }
            }
            default -> {
                return ends;
            }
        }
        // a missing part is malformed syntax or a conditional without a value
        return ends.contains(null) ? List.of() : ends;
    }

    // --------------------------------------------------------------------------------------------- methods

    /**
     * Reports whether a type has a built-in method in this version.
     *
     * @param type the type, which is no variable, no error and not {@code never}
     * @param name the normalised name
     * @return {@code true} if {@link #method} finds the name
     * @since 0.2.0
     */
    boolean hasMethod(@NotNull final CheckType type, @NotNull final String name) {
        return SIGNATURES.member(type, name, this.minor) != null;
    }

    /**
     * Reports a called method that does not exist, with the version of the language that has it, if one does, and
     * otherwise with the method that has a similar name.
     *
     * @param token the name of the method
     * @param name the normalised name
     * @param receiver the receiver
     * @param type the type of the receiver
     * @since 0.2.0
     */
    void reportMissing(@NotNull final SyntaxToken token, @NotNull final String name, @NotNull final Draft receiver,
                       @NotNull final CheckType type) {
        final BuiltinSignature newer = SIGNATURES.member(type, name, Integer.MAX_VALUE);
        final Repair repair;
        if (newer != null) {
            repair = new Repair("raise the header to `#xini 1." + newer.minor() + "`");
        } else {
            repair = this.reports.showsHelp() ? NearNames.closest(token.span(), name, this.methods(receiver, type))
                    : null;
        }
        this.reports.noMember(token.span(), name, this.inference.show(type), repair);
    }

    /**
     * Lists the methods that can be called on a receiver.
     *
     * @param receiver the receiver
     * @param type its type
     * @return the declared methods, then the built-in ones; one that changes the receiver only if it can be changed
     * @since 0.2.0
     */
    @NotNull
    private List<String> methods(@NotNull final Draft receiver, @NotNull final CheckType type) {
        final List<String> names = new ArrayList<>();
        if (type.declaration() != null) {
            this.types.methods(type.declaration()).stream().filter(TypeTable.MethodType::hasSelf)
                    .limit(NearNames.MAX_CANDIDATES).forEach(method -> names.add(method.name()));
        }
        final boolean changeable = this.isChangeable(receiver);
        SIGNATURES.members(type, this.minor).stream().filter(method -> changeable || !method.isMutating())
                .forEach(method -> names.add(method.name()));
        return names;
    }

    /**
     * Reports whether a receiver is a place that a method can change, without a report.
     *
     * @param receiver the receiver
     * @return {@code true} for a mutable local and the places inside it
     * @since 0.2.0
     */
    boolean isChangeable(@NotNull final Draft receiver) {
        final LocalScopes.Binding local = this.rootLocal(receiver);
        return local != null && this.scopes.isAssignable(local);
    }

    /**
     * Finds the local that a place starts at.
     *
     * @param receiver the place
     * @return the local, or {@code null} when the place starts at something else
     * @since 0.2.0
     */
    @Nullable
    private LocalScopes.Binding rootLocal(@NotNull final Draft receiver) {
        Draft root = receiver;
        while (root.kind == Draft.Kind.FIELD || root.kind == Draft.Kind.INDEX) {
            this.checker.step();
            root = root.children.getFirst();
        }
        final LocalScopes.Binding local = root.kind != Draft.Kind.LOCAL || root.local == null ? null
                : this.scopes.find(root.local.name());
        return local != null && local.id().equals(root.local) ? local : null;
    }

    /**
     * Finds the local that a changing method is called on when only {@code mut} is missing there.
     *
     * @param members typing of places
     * @param receiver the receiver
     * @return the local, or {@code null} when the receiver can be changed or cannot for another reason
     * @since 0.2.0
     */
    @Nullable
    private LocalScopes.Binding withoutMut(@NotNull final MemberTyping members, @NotNull final Draft receiver) {
        final LocalScopes.Binding local = this.rootLocal(receiver);
        return local != null && members.lacksMut(local) ? local : null;
    }

    /**
     * Reports a changing method on a local without {@code mut}. The arguments are typed first, because the change that
     * adds the word is only worth offering where the call is right otherwise.
     *
     * @param members typing of places
     * @param local the local
     * @param place the span of the receiver
     * @param parameters the types of the method's parameters
     * @param arguments the arguments as written
     * @param bounded tells whether the type that the method is limited to may still be one it has
     * @since 0.2.0
     */
    private void notChangeable(@NotNull final MemberTyping members, @NotNull final LocalScopes.Binding local,
                               @NotNull final Span place, @NotNull final List<CheckType> parameters,
                               @NotNull final List<ExprView> arguments, @NotNull final BooleanSupplier bounded) {
        this.inference.poison(local.type());
        final List<Diagnostic> outer = this.reports.hold();
        boolean fits = parameters.size() == arguments.size();
        for (int index = 0; index < arguments.size(); index++) {
            final CheckType value = this.checker.infer(arguments.get(index)).type;
            fits &= index < parameters.size() && this.inference.accepts(parameters.get(index), value);
            this.inference.poison(value);
        }
        final boolean offered = fits && bounded.getAsBoolean();
        this.reports.release(outer, () -> members.notMutable(local, place, offered));
    }

    /**
     * Types a call of a built-in method.
     *
     * <p>A struct or an enum comes here only for a method that all types share and that it does not declare itself.
     *
     * @param members typing of places, which decides whether a local can be changed
     * @param view the call
     * @param token the name of the method
     * @param receiver the receiver
     * @param type its type, which is no variable, no error and not {@code never}
     * @param span the span of the call
     * @return the draft node, or poison after a report
     */
    @NotNull
    Draft method(@NotNull final MemberTyping members, @NotNull final MethodCallExprView view,
                 @NotNull final SyntaxToken token, @NotNull final Draft receiver, @NotNull final CheckType type,
                 @NotNull final Span span) {
        this.checker.step();
        final List<ExprView> arguments = view.arguments();
        final Map<String, CheckType> variables = new HashMap<>();
        // the receiver is poisoned together with the variables of the call
        variables.put("Self", type);
        final String name = ScriptIdentifiers.normalize(token.text());
        if (name.equals("count") && UnitOperators.baseUnit(type) != null) {
            return this.count(view, token, receiver, type, span);
        }
        final BuiltinSignature signature = SIGNATURES.member(type, name, this.minor);
        final CheckType argument = this.typeArgument(view, token, name, receiver, type, signature);
        if (signature == null || argument.hasError()) {
            this.checker.inferAll(arguments, 0);
            return this.dropped(variables, span);
        }
        if (name.equals("type_name")) {
            this.checker.references().typeName(type, span);
        }
        variables.putAll(signature.receiver().bind(type));
        this.open(signature, variables);
        final Draft node = Draft.of(signature.isMutating() ? Draft.Kind.UPDATE_BUILTIN : Draft.Kind.CALL_BUILTIN, span,
                CheckType.ERROR);
        node.builtin = signature;
        final CaretRecorder caret = this.checker.caret();
        if (caret != null) {
            caret.callee(span, new CaretTypes.Callee.Builtin(signature, variables));
        }
        for (final BuiltinSignature.TypeParameter parameter : signature.typeParameters()) {
            if (parameter.explicit()) {
                node.typeArgument = argument;
                variables.put(parameter.name(), argument);
            }
        }
        final BuiltinSignature.TypeParameter constraint = signature.constraint();
        final CheckType limited = constraint == null ? CheckType.UNIT
                : Objects.requireNonNull(variables.get(constraint.name()), "constraint");
        // a receiver that can never have the method is reported before its arguments
        final boolean early = constraint != null && this.inference.resolve(limited).isResolved();
        if (early && !this.isBounded(constraint.bound(), limited, token.span())) {
            this.checker.inferAll(arguments, 0);
            return this.dropped(variables, span);
        }
        final LocalScopes.Binding constant = signature.isMutating() ? this.withoutMut(members, receiver) : null;
        if (constant != null) {
            this.notChangeable(members, constant, receiver.span, parameterTypes(signature, variables), arguments,
                    () -> constraint == null || early || this.mayBeBounded(constraint.bound(), limited));
            return this.dropped(variables, span);
        }
        if (signature.isMutating() && !this.place(members, node, receiver)) {
            this.checker.inferAll(arguments, 0);
            return this.dropped(variables, span);
        }
        if (!signature.isMutating()) {
            node.children.add(receiver);
        }
        final int first = node.children.size();
        if (!this.checker.arguments(node, name, parameterTypes(signature, variables), arguments)
                || (constraint != null && !early && !this.isBounded(constraint.bound(), limited, token.span()))
                || !this.finish(node, first, signature, variables, token.span())) {
            return this.dropped(variables, span);
        }
        return node;
    }

    /**
     * Builds the conversion {@code e.to<T>()} of an integer to a type that holds all its values.
     *
     * <p>The node is exactly the one that the written call lowers to, so a later stage sees no difference.
     *
     * @param receiver the typed integer
     * @param type the resolved type of the receiver
     * @param target the integer type to convert to
     * @param span the span of the converted expression
     * @return a {@link Draft.Kind#CALL_BUILTIN} node of type {@code target}
     */
    @NotNull
    static Draft conversion(@NotNull final Draft receiver, @NotNull final CheckType type,
                            @NotNull final CheckType target, @NotNull final Span span) {
        final Draft node = Draft.of(Draft.Kind.CALL_BUILTIN, span, target);
        node.builtin = Objects.requireNonNull(SIGNATURES.member(type, "to"), "conversion");
        node.typeArgument = target;
        node.children.add(receiver);
        return node;
    }

    /**
     * Types {@code m.count()} of a quantity type {@code M} over {@code B} as {@code m / (1 base unit of M)}.
     *
     * <p>The quotient of two values of {@code M} is exactly the count in base units, of type {@code B}, and a division
     * by one base unit never traps, so the call needs neither a node nor a row of the built-in table of its own.
     *
     * @param view the call
     * @param token the name of the method
     * @param receiver the typed receiver
     * @param type the quantity type of the receiver
     * @param span the span of the call
     * @return the division node, or poison after {@code XINI2305} for arguments or a report for type arguments
     */
    @NotNull
    private Draft count(@NotNull final MethodCallExprView view, @NotNull final SyntaxToken token,
                        @NotNull final Draft receiver, @NotNull final CheckType type, @NotNull final Span span) {
        final List<ExprView> arguments = view.arguments();
        if (!view.typeArguments().isEmpty()) {
            this.checker.inferAll(arguments, 0);
            this.reports.wrongKind(token.span(), "method with type parameters", "method", "count");
            return Draft.error(span);
        }
        if (!arguments.isEmpty()) {
            this.checker.inferAll(arguments, 0);
            this.reports.wrongArgumentCount(token.span(), "count", 0, arguments.size());
            return Draft.error(span);
        }
        final UnitArithmetic arithmetic = Objects.requireNonNull(UnitArithmetic.of(type), "arithmetic");
        final Draft node = Draft.of(Draft.Kind.BINARY, span, arithmetic.base());
        node.binary = BinaryOperator.DIVIDE;
        node.children.add(receiver);
        node.children.add(LiteralTyping.fixed(token.span(), XiniValue.of(XiniQuantity.of(type.toKeyType(), 1L)),
                type));
        return node;
    }

    /**
     * Reads the type argument of a method call and reports a method that does not exist.
     *
     * @param view the call
     * @param token the name of the method
     * @param name the normalised name
     * @param receiver the checked receiver
     * @param type the type of the receiver
     * @param signature the signature, or {@code null} when the type has no such method
     * @return the type argument, {@code ()} for a method that takes none, or the error type after a report
     */
    @NotNull
    private CheckType typeArgument(@NotNull final MethodCallExprView view, @NotNull final SyntaxToken token,
                                   @NotNull final String name, @NotNull final Draft receiver,
                                   @NotNull final CheckType type, @Nullable final BuiltinSignature signature) {
        final List<TypeView> written = view.typeArguments();
        final boolean conversion = isConversion(name);
        final BuiltinSignature.TypeParameter explicit = signature == null ? null : Conversions.named(signature);
        if (signature != null) {
            if (explicit == null) {
                if (written.isEmpty()) {
                    return CheckType.UNIT;
                }
                this.reports.wrongKind(token.span(), "method with type parameters", "method", name);
                return CheckType.ERROR;
            }
        } else if (!conversion) {
            this.reportMissing(token, name, receiver, type);
            return CheckType.ERROR;
        } else if (written.isEmpty()) {
            // no type argument would help, so the missing one is not the mistake
            this.reports.noConversion(token.span(), this.inference.show(type), "_", type.equals(CheckType.STRING)
                    ? "read the text with `.parse<..>()`" : this.conversions.methodHelp(name, type, CheckType.LONG,
                            this.inference.show(CheckType.LONG)));
            return CheckType.ERROR;
        }
        if (written.isEmpty()) {
            this.reports.cannotInfer(token.span(), null, "write it, as in `." + name + "<int>()`");
            return CheckType.ERROR;
        }
        if (written.size() > 1) {
            this.reports.wrongArgumentCount(token.span(), name, 1, written.size());
            return CheckType.ERROR;
        }
        final CheckType argument = this.checker.annotation(written.getFirst());
        if (argument.hasError()) {
            return CheckType.ERROR;
        }
        if (conversion) {
            if (this.conversions.accepts(signature, type, argument)) {
                return argument;
            }
            final String shown = this.inference.show(argument);
            this.reports.noConversion(token.span(), this.inference.show(type), shown,
                    this.conversions.methodHelp(name, type, argument, shown));
            return CheckType.ERROR;
        }
        return this.isBounded(Objects.requireNonNull(explicit, "explicit").bound(), argument,
                written.getFirst().syntax().span()) ? argument : CheckType.ERROR;
    }

    /**
     * Reports whether a method converts its receiver to the type that the call names.
     *
     * @param name the normalised name
     * @return {@code true} for the five conversion methods
     */
    private static boolean isConversion(@NotNull final String name) {
        return switch (name) {
            case "to", "try_to", "wrapping_to", "saturating_to", "rounding_to" -> true;
            default -> false;
        };
    }

    /**
     * Finds the place that a mutating method changes and adds the steps to it to the node.
     *
     * <p>The receiver is typed already; its nodes are turned into steps by a loop.
     *
     * @param members typing of places
     * @param node the node of the call
     * @param receiver the receiver
     * @return {@code false} after a report
     */
    private boolean place(@NotNull final MemberTyping members, @NotNull final Draft node,
                          @NotNull final Draft receiver) {
        final List<Draft> steps = new ArrayList<>();
        Draft root = receiver;
        while (root.kind == Draft.Kind.FIELD || root.kind == Draft.Kind.INDEX) {
            this.checker.step();
            final Draft step = Draft.of(root.kind == Draft.Kind.FIELD ? Draft.Kind.STEP_FIELD
                    : Draft.Kind.STEP_INDEX, root.span, root.type);
            step.index = root.index;
            if (root.kind == Draft.Kind.INDEX) {
                step.children.add(root.children.getLast());
            }
            steps.add(step);
            root = root.children.getFirst();
        }
        final LocalScopes.Binding local = root.kind != Draft.Kind.LOCAL || root.local == null ? null
                : this.scopes.find(root.local.name());
        if (local == null || !local.id().equals(root.local)) {
            this.reports.notMutable(receiver.span, root.kind == Draft.Kind.CONSTANT && root.item != null
                    ? root.item.name().text() : null, NOT_A_PLACE);
            return false;
        }
        if (!members.isWritable(local, receiver.span)) {
            return false;
        }
        node.local = local.id();
        node.children.addAll(steps.reversed());
        node.index = steps.size();
        return true;
    }

    // ------------------------------------------------------------------------------------------ signatures

    /**
     * Creates the variables of the type parameters that the arguments decide.
     *
     * @param signature the signature
     * @param variables the map that gets the variables
     */
    private void open(@NotNull final BuiltinSignature signature, @NotNull final Map<String, CheckType> variables) {
        for (final BuiltinSignature.TypeParameter parameter : signature.typeParameters()) {
            if (!parameter.explicit()) {
                variables.put(parameter.name(), this.inference.literals().fresh());
            }
        }
    }

    /**
     * Writes the parameter types of a signature with the variables of one call.
     *
     * @param signature the signature
     * @param variables the types of its variables
     * @return the parameter types in order
     */
    @NotNull
    private static List<CheckType> parameterTypes(@NotNull final BuiltinSignature signature,
                                                  @NotNull final Map<String, CheckType> variables) {
        return signature.parameters().stream().map(parameter -> parameter.type().instantiate(variables)).toList();
    }

    /**
     * Checks the bounds of a call whose arguments are typed, and gives the node its type.
     *
     * @param node the node
     * @param first index of the child that is the first argument
     * @param signature the signature
     * @param variables the types of its variables
     * @param span the span of the name, for the report of a variable that nothing decides
     * @return {@code false} after the report of a bound
     */
    private boolean finish(@NotNull final Draft node, final int first, @NotNull final BuiltinSignature signature,
                           @NotNull final Map<String, CheckType> variables, @NotNull final Span span) {
        final List<Draft> arguments = node.children.subList(first, node.children.size());
        final boolean never = node.type.form() == CheckType.Form.NEVER;
        final boolean broken = arguments.stream().anyMatch(child -> this.inference.resolve(child.type).hasError());
        for (final BuiltinSignature.TypeParameter parameter : signature.typeParameters()) {
            final CheckType type = Objects.requireNonNull(variables.get(parameter.name()), "variable");
            if (parameter.explicit()) {
                continue;
            }
            // an argument that leaves the type open is named before the call
            this.inference.site(span, type);
            if (never || this.isLeftOpen(signature, parameter.name(), type, arguments)) {
                this.inference.literals().diverge(type);
            }
            if (!broken && !this.isBounded(parameter.bound(), type,
                    arguments.get(position(signature, parameter.name())).span)) {
                return false;
            }
        }
        if (!never) {
            node.type = this.inference.limited(this.inference.yielded(signature.result().instantiate(variables)),
                    node.span);
        }
        return true;
    }

    /**
     * Reports whether a type parameter stays open because the closure that yields it never ends.
     *
     * @param signature the signature
     * @param name the type parameter
     * @param type its variable
     * @param arguments the arguments
     * @return {@code true} for a call such as {@code xs.map(|x| fail("no"))}
     */
    private boolean isLeftOpen(@NotNull final BuiltinSignature signature, @NotNull final String name,
                               @NotNull final CheckType type, @NotNull final List<Draft> arguments) {
        if (this.inference.resolve(type).form() != CheckType.Form.VARIABLE) {
            return false;
        }
        for (int index = 0; index < arguments.size(); index++) {
            final Draft argument = arguments.get(index);
            if (argument.kind == Draft.Kind.CLOSURE
                    && signature.parameters().get(index).type() instanceof final SignatureType.Applied function
                    && mentions(function.arguments().getLast(), name)
                    && this.inference.resolve(argument.children.getFirst().type).form() == CheckType.Form.NEVER) {
                return true;
            }
        }
        return false;
    }

    /**
     * Finds the first parameter whose type mentions a type parameter.
     *
     * @param signature the signature
     * @param name the type parameter
     * @return the index of the parameter
     * @throws IllegalStateException if no parameter mentions it, which a signature rules out
     */
    private static int position(@NotNull final BuiltinSignature signature, @NotNull final String name) {
        for (int index = 0; index < signature.parameters().size(); index++) {
            if (mentions(signature.parameters().get(index).type(), name)) {
                return index;
            }
        }
        throw new IllegalStateException("no argument decides " + name + " of " + signature.id());
    }

    /**
     * Reports whether a written type contains a type parameter.
     *
     * <p>The recursion is as deep as the type in the table of the language, which no input changes.
     *
     * @param type the written type
     * @param name the type parameter
     * @return whether the name occurs in the type
     */
    private static boolean mentions(@NotNull final SignatureType type, @NotNull final String name) {
        return switch (type) {
            case SignatureType.Fixed _ -> false;
            case final SignatureType.Variable variable -> variable.name().equals(name);
            case final SignatureType.Applied applied -> applied.arguments().stream()
                    .anyMatch(argument -> mentions(argument, name));
        };
    }

    /**
     * Checks a bound now, or at the end of the body when the type is still open.
     *
     * @param bound the bound
     * @param type the type
     * @param span the span to report at
     * @return {@code false} after {@code XINI2301}
     */
    private boolean isBounded(@NotNull final BuiltinSignature.Bound bound, @NotNull final CheckType type,
                              @NotNull final Span span) {
        final CheckType resolved = this.inference.resolve(type);
        if (!resolved.isResolved()) {
            if (bound != BuiltinSignature.Bound.ANY) {
                this.deferred.add(Deferred.of(bound, resolved, span));
            }
            return true;
        }
        if (resolved.form() == CheckType.Form.NEVER || bound.accepts(resolved, this.types)) {
            return true;
        }
        this.reports.outsideBound(span, bound, this.inference.show(resolved));
        return false;
    }

    /**
     * Tells whether a method that is limited to some types may belong to a type, without a report.
     *
     * @param bound the limit
     * @param type the type
     * @return {@code true} if the type is within the limit or not decided
     * @since 0.2.0
     */
    private boolean mayBeBounded(@NotNull final BuiltinSignature.Bound bound, @NotNull final CheckType type) {
        final CheckType resolved = this.inference.resolve(type);
        return !resolved.isResolved() || resolved.form() == CheckType.Form.NEVER
                || bound.accepts(resolved, this.types);
    }

    /**
     * Gives up a call that was reported.
     *
     * @param variables the types of the receiver and of the variables of the call
     * @param span the span of the call
     * @return a poison node
     */
    @NotNull
    private Draft dropped(@NotNull final Map<String, CheckType> variables, @NotNull final Span span) {
        variables.values().forEach(this.inference::poison);
        return Draft.error(span);
    }

    // ------------------------------------------------------------------------------------------- constants

    /**
     * Finds the constant of a type that a path such as {@code int::MAX} or {@code Ticks::ZERO} names.
     *
     * <p>A quantity type has {@code ZERO}, {@code MIN} and {@code MAX}: the count zero and the bounds of its base type.
     *
     * @param type the type, or {@code null} for a type name that needs arguments
     * @param typeName the name of the type for a report
     * @param token the name behind the {@code ::}
     * @return the constant, or {@code null} after a report
     */
    @Nullable
    Constant constant(@Nullable final CheckType type, @NotNull final String typeName,
                      @NotNull final SyntaxToken token) {
        final String name = ScriptIdentifiers.normalize(token.text());
        if (type != null && UnitOperators.baseUnit(type) != null
                && QUANTITY_CONSTANTS.contains(name)) {
            return quantityConstant(type, name);
        }
        final BuiltinSignature signature = type == null ? null : SIGNATURES.constant(type, name);
        if (signature != null) {
            return valueOf(type, name);
        }
        if (type != null && SIGNATURES.member(type, name, this.minor) != null) {
            this.reports.wrongKind(token.span(), "value", "method", name);
        } else {
            this.reports.noMember(token.span(), name, typeName,
                    type == null || !this.reports.showsHelp() ? null
                            : NearNames.closest(token.span(), name, constants(type)));
        }
        return null;
    }

    /**
     * Lists the constants of a type.
     *
     * @param type the type
     * @return their names
     * @since 0.2.0
     */
    @NotNull
    static List<String> constants(@NotNull final CheckType type) {
        return UnitOperators.baseUnit(type) != null ? QUANTITY_CONSTANTS
                : SIGNATURES.constants(type).stream().map(BuiltinSignature::name).toList();
    }

    /**
     * Computes a constant of a quantity type: the count zero or a bound of the base type.
     *
     * @param type a quantity type
     * @param name {@code ZERO}, {@code MIN} or {@code MAX}
     * @return value and type
     * @throws IllegalStateException if the base type has no bounds, which a unit declaration rules out
     */
    @NotNull
    private static Constant quantityConstant(@NotNull final CheckType type, @NotNull final String name) {
        final XiniType key = type.toKeyType();
        final XiniType base = Objects.requireNonNull(key.baseType(), "base type");
        final BigInteger low = base.minValue();
        final BigInteger high = base.maxValue();
        if (low == null || high == null) {
            throw new IllegalStateException("a quantity base type without bounds: " + base.name());
        }
        final BigInteger count = switch (name) {
            case "MIN" -> low;
            case "MAX" -> high;
            default -> BigInteger.ZERO;
        };
        return new Constant(XiniValue.of(XiniQuantity.of(key, count)), type);
    }

    /**
     * Computes a constant.
     *
     * @param type an integer type, {@code duration} or {@code size}
     * @param name one of the constants of the type
     * @return value and type
     * @throws IllegalStateException if the type has no bounds, which the table of the signatures rules out
     */
    @NotNull
    private static Constant valueOf(@NotNull final CheckType type, @NotNull final String name) {
        if (type.equals(CheckType.DURATION)) {
            return new Constant(XiniValue.of(Duration.ofNanos(count(name, Long.MIN_VALUE))), type);
        }
        if (type.equals(CheckType.SIZE)) {
            return new Constant(XiniValue.ofSize(count(name, 0)), type);
        }
        final XiniType atom = Objects.requireNonNull(type.atom(), "atom");
        final BigInteger low = atom.minValue();
        final BigInteger high = atom.maxValue();
        if (low == null || high == null) {
            throw new IllegalStateException("a type without bounds has no constants: " + type.name());
        }
        if (name.equals("BITS")) {
            final CheckType result = Objects.requireNonNull(CheckType.builtIn("u32"), "u32");
            return new Constant(new XiniValue.Int(BigInteger.valueOf(high.bitLength() + (low.signum() < 0 ? 1 : 0)),
                    Objects.requireNonNull(result.atom(), "atom"), false, null), result);
        }
        return new Constant(new XiniValue.Int(name.equals("MIN") ? low : high, atom, false, null), type);
    }

    /**
     * Computes the count that a constant of {@code duration} or {@code size} stands for.
     *
     * @param name {@code ZERO}, {@code MIN} or {@code MAX}
     * @param lowest the count of {@code MIN}
     * @return the number of base units
     */
    private static long count(@NotNull final String name, final long lowest) {
        return switch (name) {
            case "MIN" -> lowest;
            case "MAX" -> Long.MAX_VALUE;
            default -> 0;
        };
    }
}
