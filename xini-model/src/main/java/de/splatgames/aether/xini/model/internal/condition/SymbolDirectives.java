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

package de.splatgames.aether.xini.model.internal.condition;

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.ClassifiedLiteral;
import de.splatgames.aether.xini.model.value.DecodedString;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.LiteralFinding;
import de.splatgames.aether.xini.model.value.StringLiterals;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.directive.DefineDirectiveView;
import de.splatgames.aether.xini.syntax.view.value.StringValueView;
import de.splatgames.aether.xini.syntax.view.directive.UndefDirectiveView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Applies active define and undefine directives to one file-local working symbol layer.
 *
 * <p>The helper validates each directive in language order and emits at most one primary problem for it. State is
 * confined to one conditional walk; deterministic linked-map order is retained for the final symbol table.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SymbolDirectives {

    /**
     * Lowest supported signed integer.
     */
    @NotNull
    private static final BigInteger LONG_MIN = BigInteger.valueOf(Long.MIN_VALUE);
    /**
     * Highest supported signed integer.
     */
    @NotNull
    private static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);

    /**
     * Host symbols and built-ins after the supplied file layer is separated.
     */
    @NotNull
    private final XiniSymbols host;
    /**
     * Configured maximum simultaneous file definitions.
     */
    private final int maximum;
    /**
     * Shared diagnostic factory.
     */
    @NotNull
    private final ConditionReports reports;
    /**
     * Current file definitions in insertion order.
     */
    @NotNull
    private final Map<String, SymbolValue> defined = new LinkedHashMap<>();
    /**
     * Name-token span of each current file definition.
     */
    @NotNull
    private final Map<String, Span> definedAt = new HashMap<>();
    /**
     * Names explicitly hidden by the file.
     */
    @NotNull
    private final Set<String> undefined = new HashSet<>();
    /**
     * Definitions from a supplied file layer, which behave as non-overridable host input.
     */
    @NotNull
    private final Set<String> hostInputDefinitions = new HashSet<>();
    /**
     * Current definitions created by directives in this file, excluding supplied input.
     */
    private int fileDefinitionCount;
    /**
     * Whether header-symbol exhaustion has already been reported.
     */
    private boolean limitReported;

    /**
     * Creates one file-local symbol state.
     *
     * @param host host symbols and built-ins
     * @param limits finite load limits
     * @param reports shared diagnostics
     * @throws NullPointerException if an argument is {@code null}
     */
    SymbolDirectives(@NotNull final XiniSymbols host, @NotNull final LoadLimits limits,
                     @NotNull final ConditionReports reports) {
        final XiniSymbols input = Objects.requireNonNull(host, "host");
        this.host = input.toBuilder().build();
        this.maximum = Objects.requireNonNull(limits, "limits").maxHeaderSymbols();
        this.reports = Objects.requireNonNull(reports, "reports");
        for (final String name : input.names()) {
            if (input.originOf(name) == XiniSymbols.Origin.FILE) {
                this.defined.put(name, Objects.requireNonNull(input.find(name), "input file definition"));
                this.hostInputDefinitions.add(name);
            }
        }
        for (final String name : this.host.names()) {
            if (!input.isDefined(name)) {
                this.undefined.add(name);
            }
        }
    }

    /**
     * Applies one well-formed active definition.
     *
     * @param directive definition view
     */
    void define(@NotNull final DefineDirectiveView directive) {
        final SyntaxToken nameToken = Objects.requireNonNull(directive.name(), "name");
        final String name = nameToken.text();
        final int parenthesis = name.indexOf('(');
        if (parenthesis >= 0) {
            this.reports.functionLikeMacro(nameToken, "#define " + name.substring(0, parenthesis + 1));
            return;
        }
        if (!XiniSymbols.isValidName(name)) {
            this.reports.invalidName(nameToken);
            return;
        }
        if (XiniSymbols.isReservedForFiles(name)) {
            final int dot = name.indexOf('.');
            this.reports.reservedNamespace(nameToken, (dot < 0 ? name : name.substring(0, dot)) + '.');
            return;
        }
        if (this.hostInputDefinitions.contains(name)
                || (this.host.find(name) != null && !this.host.isOverridable(name))) {
            final String origin = this.host.originOf(name) == XiniSymbols.Origin.BUILT_IN
                    ? "built in" : "defined by the host";
            this.reports.hostSymbol(nameToken, origin);
            return;
        }
        final Span first = this.definedAt.get(name);
        if (first != null) {
            this.reports.alreadyDefined(nameToken, first);
            return;
        }
        final SymbolValue value = this.readValue(directive);
        if (value == null) {
            return;
        }
        if (this.fileDefinitionCount == this.maximum) {
            if (!this.limitReported) {
                this.reports.limit(directive.syntax().span(), this.maximum, "header symbols",
                        "raise the limit with `LoadLimits.withMaxHeaderSymbols(int)`");
                this.limitReported = true;
            }
            return;
        }
        this.defined.put(name, value);
        this.definedAt.put(name, nameToken.span());
        this.undefined.remove(name);
        this.fileDefinitionCount++;
    }

    /**
     * Applies one well-formed active undefinition.
     *
     * @param directive undefinition view
     */
    void undef(@NotNull final UndefDirectiveView directive) {
        final SyntaxToken token = Objects.requireNonNull(directive.name(), "name");
        final String name = token.text();
        if (!XiniSymbols.isValidName(name)) {
            this.reports.invalidName(token);
            return;
        }
        if (this.hostInputDefinitions.contains(name)
                || (this.host.find(name) != null && !this.host.isOverridable(name))) {
            final String origin = this.host.originOf(name) == XiniSymbols.Origin.BUILT_IN
                    ? "built in" : "defined by the host";
            this.reports.hostSymbol(token, origin);
            return;
        }
        if (!this.defined.containsKey(name) && (this.undefined.contains(name) || this.host.find(name) == null)) {
            this.reports.undefNotDefined(token);
        }
        if (this.definedAt.remove(name) != null) {
            this.fileDefinitionCount--;
        }
        this.defined.remove(name);
        this.undefined.add(name);
    }

    /**
     * Finds a value in the current file state and then the host table.
     *
     * @param name valid symbol name
     * @return current value, or {@code null} when undefined
     */
    @Nullable
    SymbolValue find(@NotNull final String name) {
        final SymbolValue local = this.defined.get(name);
        if (local != null) {
            return local;
        }
        return this.undefined.contains(name) ? null : this.host.find(name);
    }

    /**
     * Reports whether a name is currently defined.
     *
     * @param name valid symbol name
     * @return whether a lookup returns a value
     */
    boolean isDefined(@NotNull final String name) {
        return this.find(name) != null;
    }

    /**
     * Creates the final immutable layered table.
     *
     * @return host table with the exact current file layer
     */
    @NotNull
    XiniSymbols finish() {
        return this.host.withFileDefinitions(this.defined, this.undefined);
    }

    /**
     * Decodes the optional one-token definition body.
     *
     * @param directive definition view
     * @return typed symbol value, or {@code null} after a diagnostic
     */
    @Nullable
    private SymbolValue readValue(@NotNull final DefineDirectiveView directive) {
        final java.util.List<SyntaxToken> body = directive.body();
        if (body.isEmpty()) {
            return SymbolValue.ofBool(true);
        }
        final SyntaxToken token = body.getFirst();
        if (body.size() != 1) {
            this.reports.notALiteral(token.span());
            return null;
        }
        if (token.kind().equals(XiniKind.STRING.kind()) || token.kind().equals(XiniKind.RAW_STRING.kind())) {
            final StringValueView.Form form = token.kind().equals(XiniKind.STRING.kind())
                    ? StringValueView.Form.STRING : StringValueView.Form.RAW_STRING;
            final DecodedString decoded = StringLiterals.decode(form, token.text());
            if (decoded.outcome() == DecodedString.Outcome.INVALID_ESCAPE) {
                this.reports.unknownEscape(token);
                return null;
            }
            if (!decoded.isDecoded()) {
                this.reports.notALiteral(token.span());
                return null;
            }
            return SymbolValue.ofString(Objects.requireNonNull(decoded.value(), "decoded.value"));
        }
        if (!token.kind().equals(XiniKind.DIRECTIVE_ARGUMENT.kind())) {
            this.reports.notALiteral(token.span());
            return null;
        }
        final ClassifiedLiteral classified = LiteralClassifier.classify(token.text());
        final XiniValue value = classified.value();
        if (value instanceof final XiniValue.Bool bool) {
            return SymbolValue.ofBool(bool.value());
        }
        if (value instanceof final XiniValue.Int integer) {
            if ((integer.type().equals(XiniType.LONG) || integer.isAdaptable())
                    && integer.value().compareTo(LONG_MIN) >= 0 && integer.value().compareTo(LONG_MAX) <= 0) {
                return SymbolValue.ofLong(integer.value().longValueExact());
            }
            this.reports.integerOutOfRange(token.span(), token.text());
            return null;
        }
        for (final LiteralFinding finding : classified.findings()) {
            if (finding.kind() == LiteralFinding.Kind.NUMBER_OUT_OF_RANGE) {
                this.reports.integerOutOfRange(token.span(), token.text());
                return null;
            }
        }
        this.reports.notALiteral(token.span());
        return null;
    }
}
