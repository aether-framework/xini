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


package de.splatgames.aether.xini.script.internal.item;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.diagnostic.XiniValueCodes;
import de.splatgames.aether.xini.model.value.DecodedString;
import de.splatgames.aether.xini.model.value.StringLiterals;
import de.splatgames.aether.xini.model.value.ValueFinding;
import de.splatgames.aether.xini.script.check.TypeChecker;
import de.splatgames.aether.xini.script.diagnostic.XiniScriptCodes;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.type.ExternDeclarations;
import de.splatgames.aether.xini.syntax.diagnostic.XiniValueSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.item.ScriptBlockView;
import de.splatgames.aether.xini.syntax.view.value.StringValueView;
import de.splatgames.aether.xini.syntax.view.script.declaration.AttributeView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ConstDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.EnumDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ExternCapabilityDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ExternFnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.FnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ImplDeclView;
import de.splatgames.aether.xini.syntax.view.script.body.ItemBlockBodyView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ParamListView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ParamView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ScriptItemView;
import de.splatgames.aether.xini.syntax.view.script.declaration.StructDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.TypeAliasDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.UseDeclView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Collects the host functions and capabilities that one file declares.
 *
 * <p>The collector knows nothing of the host. It reads the names of environment variables, reports a bad escape in one,
 * and reports {@code @volatile} where it has no meaning.
 *
 * <h2>Thread safety</h2>
 * One mutable collector is confined to a provider invocation. The resulting {@link ExternDeclarations} is immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ExternCollector {
    /**
     * Name of the attribute that marks a function whose result may change.
     */
    private static final String VOLATILE = "volatile";
    /**
     * Longest source text shown in a message.
     */
    private static final int MAX_TEXT = 60;
    /**
     * Start offsets of the name tokens of accepted host functions.
     */
    @NotNull private final Set<Integer> acceptedStarts = new HashSet<>();
    /**
     * Query diagnostic sink.
     */
    @NotNull private final Diagnostics diagnostics;
    /**
     * Cooperative cancellation token.
     */
    @NotNull private final Cancellation cancellation;
    /**
     * Names of accepted host functions.
     */
    @NotNull private final Set<String> accepted = new HashSet<>();
    /**
     * Names of refused host functions and of those with a damaged signature.
     */
    @NotNull private final Set<String> rejected = new HashSet<>();
    /**
     * Names of accepted host functions marked as volatile.
     */
    @NotNull private final Set<String> volatileFunctions = new HashSet<>();
    /**
     * First request of each variable in source order.
     */
    @NotNull private final Map<String, ExternDeclarations.Variable> variables = new LinkedHashMap<>();
    /**
     * First request of the clock, or {@code null}.
     */
    @Nullable private Span clock;
    /**
     * First request of random numbers, or {@code null}.
     */
    @Nullable private Span random;
    /**
     * Number of diagnostics emitted.
     */
    private int reportCount;
    /**
     * Number of elements visited for cancellation polling.
     */
    private int visited;

    /**
     * Stores one collection environment.
     *
     * @param diagnostics diagnostic sink
     * @param cancellation cooperative cancellation token
     */
    private ExternCollector(@NotNull final Diagnostics diagnostics, @NotNull final Cancellation cancellation) {
        this.diagnostics = diagnostics;
        this.cancellation = cancellation;
    }

    /**
     * Collects the active {@code extern} items of one structured tree.
     *
     * @param root root of the structured tree
     * @param active active-item index
     * @param items collected items of the same file
     * @param diagnostics diagnostic sink
     * @param cancellation cooperative cancellation token
     * @return immutable declarations
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static ExternDeclarations collect(@NotNull final SyntaxNode root, @NotNull final ActiveItems active,
                                      @NotNull final ScriptItems items, @NotNull final Diagnostics diagnostics,
                                      @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(active, "active");
        Objects.requireNonNull(items, "items");
        final ExternCollector collector = new ExternCollector(Objects.requireNonNull(diagnostics, "diagnostics"),
                Objects.requireNonNull(cancellation, "cancellation"));
        for (final ScriptItems.Declaration declaration : items.declarations()) {
            collector.poll();
            if (declaration.isAccepted() && declaration.symbol().kind() == ItemKind.EXTERN_FN) {
                collector.acceptedStarts.add(declaration.nameSpan().start());
            }
        }
        for (final SyntaxNode node : ScriptBlockWalk.activeBlocks(root, active, cancellation)) {
            collector.poll();
            final ItemBlockBodyView body = ItemBlockBodyView.find(new ScriptBlockView(node));
            if (body == null) {
                continue;
            }
            for (final ScriptItemView item : body.items()) {
                collector.poll();
                collector.collectItem(item);
            }
        }
        collector.rejected.removeAll(collector.accepted);
        return ExternDeclarations.create(collector.volatileFunctions, collector.rejected, collector.clock,
                collector.random, new ArrayList<>(collector.variables.values()));
    }

    /**
     * Shortens a source text for a message without splitting a character.
     *
     * @param text source text
     * @return the text, cut to {@link #MAX_TEXT} units with an ellipsis when longer
     */
    @NotNull
    static String bounded(@NotNull final String text) {
        if (text.length() <= MAX_TEXT) {
            return text;
        }
        final int end = Character.isHighSurrogate(text.charAt(MAX_TEXT - 1)) ? MAX_TEXT - 1 : MAX_TEXT;
        return text.substring(0, end) + "...";
    }

    /**
     * Collects one item and checks its attributes.
     *
     * @param item item view
     */
    private void collectItem(@NotNull final ScriptItemView item) {
        switch (item) {
            case final ExternFnDeclView function -> this.collectFunction(function);
            case final ExternCapabilityDeclView capability -> {
                this.refuseVolatile(capability.attributes());
                this.collectCapability(capability);
            }
            case final ImplDeclView implementation -> {
                this.refuseVolatile(implementation.attributes());
                for (final FnDeclView method : implementation.methods()) {
                    this.poll();
                    this.refuseVolatile(method.attributes());
                }
            }
            case final FnDeclView function -> this.refuseVolatile(function.attributes());
            case final StructDeclView struct -> this.refuseVolatile(struct.attributes());
            case final EnumDeclView enumeration -> this.refuseVolatile(enumeration.attributes());
            case final ConstDeclView constant -> this.refuseVolatile(constant.attributes());
            case final TypeAliasDeclView alias -> this.refuseVolatile(alias.attributes());
            case final UseDeclView use -> this.refuseVolatile(use.attributes());
        }
    }

    /**
     * Collects one host function.
     *
     * @param function declaration view
     */
    private void collectFunction(@NotNull final ExternFnDeclView function) {
        final SyntaxToken token = function.nameToken();
        if (token == null) {
            return;
        }
        final String name = ScriptIdentifiers.normalize(token.text());
        if (!this.acceptedStarts.contains(token.span().start()) || this.isDamaged(function)) {
            this.rejected.add(name);
            return;
        }
        this.accepted.add(name);
        for (final AttributeView attribute : function.attributes()) {
            this.poll();
            if (isVolatile(attribute)) {
                this.volatileFunctions.add(name);
            }
        }
    }

    /**
     * Reports whether the written signature has an error that hides the number or a type of its parameters.
     *
     * <p>The parser or the type table reports each of these errors. A signature with one of them cannot be compared
     * with a call, so a call would only repeat the error in other words. A type name that means nothing is not found
     * here; such a signature carries an error type.
     *
     * @param function declaration view
     * @return whether the parameter list has a syntax error, a part of it or the result is missing, or a name stands
     *         twice
     */
    private boolean isDamaged(@NotNull final ExternFnDeclView function) {
        final ParamListView list = function.parameters();
        if (list == null || list.syntax().containsError()
                || (function.returnType() == null && function.syntax().token(XiniKind.ARROW.kind()) != null)) {
            return true;
        }
        final Set<String> names = new HashSet<>();
        for (final ParamView parameter : list.parameters()) {
            this.poll();
            final SyntaxToken name = parameter.nameToken();
            if (name == null || parameter.type() == null
                    || !names.add(ScriptIdentifiers.normalize(name.text()))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Collects one capability request.
     *
     * @param capability declaration view
     */
    private void collectCapability(@NotNull final ExternCapabilityDeclView capability) {
        final SyntaxToken token = capability.nameToken();
        if (token == null) {
            return;
        }
        switch (token.text()) {
            case "clock" -> this.clock = this.clock == null ? token.span() : this.clock;
            case "random" -> this.random = this.random == null ? token.span() : this.random;
            case "env" -> {
                for (final SyntaxToken argument : capability.arguments()) {
                    this.poll();
                    this.collectVariable(argument);
                }
            }
            default -> {
            }
        }
    }

    /**
     * Collects the name of one environment variable.
     *
     * @param token plain string token
     */
    private void collectVariable(@NotNull final SyntaxToken token) {
        final DecodedString decoded = StringLiterals.decode(StringValueView.Form.STRING, token.text());
        for (final ValueFinding finding : decoded.findings()) {
            this.poll();
            this.escape(Span.of(token.span().unit(), token.span().start() + finding.start(),
                    token.span().start() + finding.end()), finding);
        }
        if (decoded.isDecoded()) {
            this.variables.putIfAbsent(decoded.value(),
                    new ExternDeclarations.Variable(decoded.value(), token.text(), token.span()));
        }
    }

    /**
     * Reports one escape of a variable name with the code of the value syntax.
     *
     * <p>The type checker reports the escapes of string literals in {@code CheckReports.unknownEscape} and
     * {@code CheckReports.suspiciousEscape}, which are private to its package. The codes and the texts here are the
     * same and change together with those.
     *
     * @param span span of the escape
     * @param finding finding of the decoder
     */
    private void escape(@NotNull final Span span, @NotNull final ValueFinding finding) {
        if (finding.kind() == ValueFinding.Kind.SUSPICIOUS_ESCAPE) {
            this.emit(Diagnostic.builder(XiniValueCodes.SUSPICIOUS_ESCAPE, XiniValueCodes.SUSPICIOUS_ESCAPE.message(
                    Arg.code("escape", bounded(Objects.requireNonNull(finding.first(), "first")))))
                    .primary(span, null).build());
            return;
        }
        final Diagnostic.Builder builder = Diagnostic.builder(XiniValueSyntaxCodes.UNKNOWN_ESCAPE,
                XiniValueSyntaxCodes.UNKNOWN_ESCAPE.message()).primary(span, null);
        final Diagnostic.Builder explained = switch (finding.kind()) {
            case UNKNOWN_ESCAPE -> builder.help("write `\\\\` for a backslash, or use a raw string `'...'`");
            case MALFORMED_ESCAPE -> builder.note(
                    "a `\\u` escape is `\\uXXXX` with four hexadecimal digits or `\\u{...}` with one to six");
            case CODE_POINT_OUT_OF_RANGE -> builder.note("the largest code point is `10FFFF`");
            case SURROGATE_ESCAPE ->
                    builder.note("a surrogate is written as a pair `\\uD83D\\uDE00` or as one `\\u{1F600}`");
            case NUL_BEFORE_DIGIT -> builder.note("a digit must not follow `\\0`; write `\\u{0}`");
            default -> null;
        };
        if (explained != null) {
            this.emit(explained.build());
        }
    }

    /**
     * Reports every {@code @volatile} of an item that is no host function.
     *
     * @param attributes attribute views
     */
    private void refuseVolatile(@NotNull final List<AttributeView> attributes) {
        for (final AttributeView attribute : attributes) {
            this.poll();
            if (isVolatile(attribute)) {
                this.emit(Diagnostic.builder(XiniScriptCodes.VOLATILE_NOT_ALLOWED,
                                XiniScriptCodes.VOLATILE_NOT_ALLOWED.message())
                        .primary(attribute.syntax().span(), null).build());
            }
        }
    }

    /**
     * Reports whether an attribute is {@code @volatile}.
     *
     * @param attribute attribute view
     * @return whether the name is exactly {@code volatile}
     */
    private static boolean isVolatile(@NotNull final AttributeView attribute) {
        final SyntaxToken name = attribute.nameToken();
        return name != null && VOLATILE.equals(name.text());
    }

    /**
     * Emits a diagnostic while the bound of one file allows it.
     *
     * @param diagnostic diagnostic to emit
     */
    @SuppressWarnings("CheckReturnValue")
    private void emit(@NotNull final Diagnostic diagnostic) {
        if (this.reportCount < TypeChecker.MAX_DIAGNOSTICS) {
            this.reportCount++;
            this.diagnostics.emit(diagnostic);
        }
    }

    /**
     * Checks cancellation once for a group of visited elements.
     */
    private void poll() {
        if ((this.visited++ & 0xff) == 0) {
            this.cancellation.checkCancelled();
        }
    }
}
