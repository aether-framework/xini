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
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.name.NearNames;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.ScriptModuleNames;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.name.internal.NameAccess;
import de.splatgames.aether.xini.script.type.CapabilityFunction;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.ExternDeclarations;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.LiteralExprView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Types the paths that lead out of the file: {@code host::}, {@code clock::}, {@code random::} and {@code env::}.
 *
 * <p>Only the declarations of the file decide here. Whether the host registers a function or grants a capability is
 * reported once for the declaration and never for a call, so a body checks to the same tree whatever the host grants.
 *
 * <h2>Thread safety</h2>
 * The instance belongs to one type checker and is not thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExternTyping {

    /**
     * Qualifier of the host functions.
     */
    private static final String HOST = "host";

    /**
     * Checker that types the arguments.
     */
    @NotNull private final TypeChecker checker;
    /**
     * Environment of the file.
     */
    @NotNull private final CheckEnvironment environment;
    /**
     * Report sink.
     */
    @NotNull private final CheckReports reports;

    /**
     * Stores the collaborators.
     *
     * @param checker checker that types the arguments
     * @param environment environment of the file
     * @param reports report sink
     * @throws NullPointerException if an argument is {@code null}
     */
    ExternTyping(@NotNull final TypeChecker checker, @NotNull final CheckEnvironment environment,
                 @NotNull final CheckReports reports) {
        this.checker = Objects.requireNonNull(checker, "checker");
        this.environment = Objects.requireNonNull(environment, "environment");
        this.reports = Objects.requireNonNull(reports, "reports");
    }

    /**
     * Reports whether a path leads out of the file.
     *
     * <p>A type of the file with the name of the qualifier comes first, as it does before a module of that name.
     *
     * @param qualifier the parts of the dotted qualifier; empty for a plain name
     * @param names the names behind the qualifier
     * @return whether the path names a host function or a function of a capability
     */
    boolean isHostPath(@NotNull final List<SyntaxToken> qualifier, @NotNull final List<SyntaxToken> names) {
        if (qualifier.size() != 1 || names.isEmpty()) {
            return false;
        }
        final String module = ScriptIdentifiers.normalize(qualifier.getFirst().text());
        return ScriptModuleNames.isReserved(module) && (names.size() > 1
                || !(this.environment.scopes().resolve(this.environment.file(), module, XiniNamespace.TYPE)
                        .resolution() instanceof Resolution.Found<XiniSymbol>));
    }

    /**
     * Types a call.
     *
     * @param qualifier the qualifier of the path
     * @param names the names behind it, at least one
     * @param calleeSpan the span of the path
     * @param arguments the arguments
     * @param span the span of the call
     * @return the draft node, or poison after a report
     */
    @NotNull
    Draft call(@NotNull final SyntaxToken qualifier, @NotNull final List<SyntaxToken> names,
               @NotNull final Span calleeSpan, @NotNull final List<ExprView> arguments, @NotNull final Span span) {
        final String module = ScriptIdentifiers.normalize(qualifier.text());
        final String name = ScriptIdentifiers.normalize(names.getFirst().text());
        final Draft node = names.size() > 1 ? this.tooLong(module, name, names.get(1))
                : module.equals(HOST) ? this.hostCall(name, calleeSpan, span)
                : this.capabilityCall(module, name, names.getFirst().span(), qualifier.span(), span);
        if (node == null) {
            this.checker.inferAll(arguments, 0);
            return Draft.error(span);
        }
        final String path = CheckReports.bounded(module + "::" + name);
        final List<CheckType> parameters = node.capability != null
                ? node.capability.parameterTypes()
                : Objects.requireNonNull(this.signature(Objects.requireNonNull(node.item, "item")), "signature")
                        .parameterTypes();
        final CaretRecorder caret = this.checker.caret();
        if (caret != null) {
            caret.callee(span, node.capability != null ? new CaretTypes.Callee.Capability(node.capability)
                    : new CaretTypes.Callee.Item(node.item));
        }
        if (node.capability == CapabilityFunction.ENV_GET && arguments.size() == 1) {
            return this.variable(node, arguments.getFirst());
        }
        return this.checker.arguments(node, path, parameters, arguments) ? node : Draft.error(span);
    }

    /**
     * Reports a path that stands where no call is.
     *
     * @param qualifier the qualifier of the path
     * @param names the names behind it, at least one
     * @param span the span of the path
     * @param wanted the kind that the position needs
     */
    void notCalled(@NotNull final SyntaxToken qualifier, @NotNull final List<SyntaxToken> names,
                   @NotNull final Span span, @NotNull final String wanted) {
        final String module = ScriptIdentifiers.normalize(qualifier.text());
        final String name = ScriptIdentifiers.normalize(names.getFirst().text());
        if (names.size() > 1) {
            this.tooLong(module, name, names.get(1));
        } else if (module.equals(HOST)) {
            this.reports.wrongKind(span, wanted, "host function", CheckReports.bounded(module + "::" + name));
        } else if (CapabilityFunction.find(module, name) == null) {
            this.unknownFunction(module, name, names.getFirst().span());
        } else {
            this.reports.wrongKind(span, wanted, "capability function", module + "::" + name);
        }
    }

    /**
     * Reports a path that goes on behind the name of a function.
     *
     * @param module the qualifier
     * @param name the function name
     * @param next the name behind it
     * @return {@code null}, because the path names nothing
     */
    @Nullable
    private Draft tooLong(@NotNull final String module, @NotNull final String name, @NotNull final SyntaxToken next) {
        this.reports.noMember(next.span(), ScriptIdentifiers.normalize(next.text()),
                CheckReports.bounded(module + "::" + name));
        return null;
    }

    /**
     * Reports a function that a capability does not have.
     *
     * @param module the name of the capability
     * @param name the function name
     * @param span the span of the function name
     */
    private void unknownFunction(@NotNull final String module, @NotNull final String name, @NotNull final Span span) {
        this.reports.notInModule(span, CheckReports.bounded(name), "function", module,
                this.reports.showsHelp() ? NearNames.closest(span, name, Arrays.stream(CapabilityFunction.values())
                        .filter(function -> function.module().equals(module))
                        .map(CapabilityFunction::functionName).toList()) : null, null);
    }

    /**
     * Finds a declared host function and opens the node of its call.
     *
     * <p>A declaration that was refused or whose signature is in error has its own report, so a call of it gets none.
     * Not even its sound parameters are compared: the author changes the declaration first.
     *
     * @param name the function name
     * @param calleeSpan the span of the path
     * @param span the span of the call
     * @return the node without arguments, or {@code null} if the file declares no usable function of the name
     */
    @Nullable
    private Draft hostCall(@NotNull final String name, @NotNull final Span calleeSpan, @NotNull final Span span) {
        final ExternDeclarations declared = this.environment.externs();
        final Resolution<XiniSymbol> resolution = this.environment.scopes()
                .resolve(this.environment.file(), name, XiniNamespace.EXTERN).resolution();
        if (!(resolution instanceof final Resolution.Found<XiniSymbol> found)
                || !(found.symbol() instanceof final XiniSymbol.Item item)) {
            if (!declared.isRejected(name)) {
                final String near = this.reports.showsHelp()
                        && resolution instanceof Resolution.NotFound<XiniSymbol>
                        ? NearNames.closest(name, NameAccess.spelledLike(this.environment.scopes(),
                        this.environment.file(), XiniNamespace.EXTERN, name).stream()
                        .map(symbol -> symbol.name().text()).toList()) : null;
                this.reports.hostFunctionNotDeclared(calleeSpan, name,
                        near == null ? null : NearNames.question(HOST + "::" + near));
            }
            return null;
        }
        final FunctionSignature signature = this.signature(item);
        if (signature == null || declared.isRejected(name) || signature.result().hasError()
                || signature.parameterTypes().stream().anyMatch(CheckType::hasError)) {
            return null;
        }
        final Draft node = Draft.of(Draft.Kind.CALL_HOST, span, signature.result());
        node.item = item;
        node.flag = declared.isVolatile(name);
        return node;
    }

    /**
     * Returns the signature of a host function.
     *
     * @param item the declared function
     * @return the signature, or {@code null} if the declaration has a report
     */
    @Nullable
    private FunctionSignature signature(@NotNull final XiniSymbol.Item item) {
        return this.environment.types().signature(item);
    }

    /**
     * Finds a function of a capability and opens the node of its call.
     *
     * <p>The environment is not asked for here: what it needs is a declared variable, and {@link #variable} sees to
     * that.
     *
     * @param module the name of the capability
     * @param name the function name
     * @param nameSpan the span of the function name
     * @param moduleSpan the span of the capability's name in the path
     * @param span the span of the call
     * @return the node without arguments, or {@code null} after a report
     */
    @Nullable
    private Draft capabilityCall(@NotNull final String module, @NotNull final String name,
                                 @NotNull final Span nameSpan, @NotNull final Span moduleSpan,
                                 @NotNull final Span span) {
        final CapabilityFunction function = CapabilityFunction.find(module, name);
        if (function == null) {
            this.unknownFunction(module, name, nameSpan);
            return null;
        }
        final ExternDeclarations declared = this.environment.externs();
        final boolean missing = switch (function) {
            case CLOCK_NOW, CLOCK_UNIX_MILLIS -> declared.clock() == null;
            case RANDOM_NEXT_LONG, RANDOM_NEXT_INT, RANDOM_NEXT_DOUBLE -> declared.random() == null;
            case ENV_GET -> false;
        };
        if (missing) {
            this.reports.capabilityNotDeclared(moduleSpan, module);
            return null;
        }
        final Draft node = Draft.of(Draft.Kind.CALL_CAPABILITY, span, function.result());
        node.capability = function;
        return node;
    }

    /**
     * Types the name of an environment variable.
     *
     * <p>The name is a plain string literal and nothing that yields the same text, so that the variables of a file can
     * be read off its declarations.
     *
     * @param node the node of the call
     * @param argument the argument
     * @return the node, or poison after a report
     */
    @NotNull
    private Draft variable(@NotNull final Draft node, @NotNull final ExprView argument) {
        if (TypeChecker.spansLines(argument.syntax())) {
            this.reports.narrow(argument.syntax().span(), TypeChecker.mark(argument.syntax()));
        }
        if (!(argument instanceof final LiteralExprView literal) || literal.form() != LiteralExprView.Form.STRING) {
            this.reports.variableNotDeclared(argument.syntax().span());
            this.checker.inferAll(List.of(argument), 0);
            return Draft.error(node.span);
        }
        final Draft name = this.checker.infer(argument);
        if (name.value == null) {
            return Draft.error(node.span);
        }
        if (!(name.value instanceof final XiniValue.Text text)
                || this.environment.externs().variable(text.value()) == null) {
            this.reports.variableNotDeclared(argument.syntax().span());
            return Draft.error(node.span);
        }
        node.children.add(name);
        return node;
    }
}
