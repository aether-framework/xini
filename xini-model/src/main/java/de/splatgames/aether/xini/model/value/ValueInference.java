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

package de.splatgames.aether.xini.model.value;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.UnitLiteralShape;
import de.splatgames.aether.xini.syntax.view.value.ListValueView;
import de.splatgames.aether.xini.syntax.view.value.MapEntryView;
import de.splatgames.aether.xini.syntax.view.value.MapValueView;
import de.splatgames.aether.xini.syntax.view.value.PlainValueView;
import de.splatgames.aether.xini.syntax.view.value.StringValueView;
import de.splatgames.aether.xini.syntax.view.value.ValueView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Infers a typed immutable value from one lossless syntax-tree value view.
 *
 * <p>Bare values use the narrow literal grammar and fall back to text. Strings are decoded according to their token
 * form. Lists and maps require quoted text or literals as elements, infer one homogeneous element type, adapt exact
 * unsuffixed numerics, retain map order, and reject repeated decoded keys. Empty lists and maps default to string
 * elements unless a typed sibling supplies their shape.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=inferList :
 * final InferredValue inferred = CompositeExamples.infer("ports = [80, 443, 8080L]");
 * final XiniValue value = inferred.value();
 * if (value == null) {
 *     throw new IllegalStateException(inferred.status().name());
 * }
 * return List.of(value.type().name(), value.toJava());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Malformed syntax</h2>
 * Inference never repairs a damaged value tree. It returns {@link InferredValue.Status#SYNTAX} when the lexer or parser
 * has already rejected a delimiter, separator, string boundary, map-entry shape, interpolation escape, or nesting
 * depth. A new view subtype unknown to this version returns {@link InferredValue.Status#UNSUPPORTED}.
 *
 * <h2>Bounds and thread safety</h2>
 * Both composite passes and shape operations are iterative. Work is linear in the value subtree, bounded by the
 * frontend token and nesting limits. At most {@value #MAX_FINDINGS} findings are retained. The cancellable overload
 * checks before work and after each 1,024 inspected value nodes in both passes. The type has no mutable state and is
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see InferredValue
 */
@ApiStatus.Experimental
public final class ValueInference {

    /**
     * Maximum number of findings retained for one inferred value.
     */
    public static final int MAX_FINDINGS = 256;
    /**
     * Node interval between cancellation polls during each composite pass.
     */
    private static final long CANCELLATION_INTERVAL = 1_024L;

    /**
     * Prevents construction of the stateless inference entry point.
     */
    private ValueInference() {
    }

    /**
     * Infers one parsed value without a cancellation source.
     *
     * @param view parsed value view
     * @return immutable value or findings explaining why none was built
     * @throws NullPointerException if {@code view} is {@code null}
     * @throws IllegalStateException if a value constructor rejects a shape validated by inference
     */
    @NotNull
    public static InferredValue infer(@NotNull final ValueView view) {
        return infer(view, Cancellation.NONE);
    }

    /**
     * Infers one parsed value with cooperative cancellation.
     *
     * <p>Malformed or recovered input is represented by the returned status and findings. Cancellation is the only
     * input-dependent abort and is not converted into a result.
     *
     * @param view parsed value view
     * @param cancellation cooperative cancellation token
     * @return immutable value or findings explaining why none was built
     * @throws NullPointerException if {@code view} or {@code cancellation} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws IllegalStateException if a value constructor rejects a shape validated by inference
     */
    @NotNull
    public static InferredValue infer(@NotNull final ValueView view, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        if (view instanceof PlainValueView plain) {
            final SyntaxToken token = plain.valueToken();
            if (token == null) {
                return result(InferredValue.Form.BARE, InferredValue.Status.UNSUPPORTED, null,
                        LiteralClassifier.classify(""), List.of(), false, 1L);
            }
            return inferBare(plain.rawText(), token.range().start());
        }
        if (view instanceof StringValueView string) {
            return inferString(string);
        }
        if (view instanceof ListValueView || view instanceof MapValueView) {
            return inferComposite(view, null, cancellation);
        }
        return result(InferredValue.Form.UNKNOWN, InferredValue.Status.UNSUPPORTED,
                null, null, List.of(), false, 1L);
    }

    /**
     * Infers a parsed value while using one declared type to interpret unit-shaped composite elements.
     *
     * <p>A scalar delegates to context-free inference. A list or map carries the non-optional expected type through its
     * syntax shape without recursion. Unit-shaped leaves become quantities only below matching list or map nodes whose
     * expected element type is a quantity; otherwise they remain deferred findings. Malformed input returns a status
     * and findings rather than throwing.
     *
     * @param view parsed value view
     * @param declared declared root type, including optionality
     * @param cancellation cooperative cancellation token
     * @return immutable value or findings explaining why none was built
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws IllegalStateException if a value constructor rejects a shape validated by inference
     */
    @NotNull
    public static InferredValue infer(@NotNull final ValueView view, @NotNull final XiniType declared,
                                      @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(declared, "declared");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        if (!(view instanceof ListValueView) && !(view instanceof MapValueView)) {
            return infer(view, cancellation);
        }
        return inferComposite(view, declared.nonOptional(), cancellation);
    }

    /**
     * Infers one bare value whose supplied text begins at an absolute source offset.
     *
     * <p>The whole character sequence is classified without trimming. Text is represented by a string value retaining
     * the same text as source spelling. Every literal finding covers the complete supplied range. This operation is
     * linear in held text and has no cancellation overload because callers already hold the complete scalar.
     *
     * @param text complete bare text
     * @param start non-negative absolute UTF-16 start offset
     * @return immutable bare inference result
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code start} is negative
     * @throws IllegalStateException if classification produces a value rejected by its carrier contract
     */
    @NotNull
    @Contract(pure = true)
    public static InferredValue inferBare(@NotNull final CharSequence text,
                                          @Range(from = 0, to = Integer.MAX_VALUE) final int start) {
        Objects.requireNonNull(text, "text");
        if (start < 0) {
            throw new IllegalArgumentException("start must not be negative");
        }
        final ClassifiedLiteral literal = LiteralClassifier.classify(text);
        final String source = literal.text();
        final int malformed = malformedIndex(source, Cancellation.NONE);
        if (malformed >= 0) {
            final int problemStart = absolute(start, malformed);
            final ValueFinding finding = payloadFree(ValueFinding.Kind.MALFORMED_UTF16,
                    problemStart, absolute(start, malformed + 1));
            return result(InferredValue.Form.BARE, InferredValue.Status.REJECTED, null, literal,
                    List.of(finding), false, 1L);
        }
        final XiniValue value = literal.value() == null
                ? new XiniValue.Text(source, XiniType.STRING, source) : literal.value();
        final List<ValueFinding> findings = new ArrayList<>(literal.findings().size());
        final int end = absolute(start, source.length());
        for (final LiteralFinding finding : literal.findings()) {
            findings.add(new ValueFinding(ValueFinding.Kind.LITERAL, start, end,
                    ValueFinding.NO_RANGE, ValueFinding.NO_RANGE, source, null, finding));
        }
        return result(InferredValue.Form.BARE, InferredValue.Status.VALUE, value, literal,
                findings, false, 1L);
    }

    /**
     * Infers one top-level string view.
     *
     * @param view parsed string view
     * @return immutable string result
     */
    @NotNull
    private static InferredValue inferString(@NotNull final StringValueView view) {
        final StringValueView.Form stringForm = view.form();
        final SyntaxToken token = view.token();
        if (stringForm == null || token == null) {
            return result(InferredValue.Form.UNKNOWN, InferredValue.Status.UNSUPPORTED,
                    null, null, List.of(), false, 1L);
        }
        final DecodedString decoded = StringLiterals.decode(stringForm, view.rawText());
        final List<ValueFinding> findings = shift(decoded.findings(), token.range().start());
        final InferredValue.Form form = formOf(stringForm);
        return switch (decoded.outcome()) {
            case DECODED -> result(form, InferredValue.Status.VALUE,
                    new XiniValue.Text(Objects.requireNonNull(decoded.value(), "decoded.value"),
                            XiniType.STRING, view.rawText()), null, findings, false, 1L);
            case INVALID_ESCAPE -> result(form, interpolationOnly(findings)
                            ? InferredValue.Status.SYNTAX : InferredValue.Status.REJECTED,
                    null, null, findings, decoded.truncated(), 1L);
            case MALFORMED_TEXT -> result(form, InferredValue.Status.REJECTED,
                    null, null, findings, false, 1L);
            case UNTERMINATED, MALFORMED_OPENER -> result(form, InferredValue.Status.SYNTAX,
                    null, null, List.of(), false, 1L);
        };
    }

    /**
     * Performs the shape and value passes for a list or map root.
     *
     * @param root parsed composite root
     * @param declared non-optional declared type, or {@code null} for context-free inference
     * @param cancellation cooperative token
     * @return completed inference result
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws IllegalStateException if a validated value shape is rejected during construction
     */
    @NotNull
    private static InferredValue inferComposite(@NotNull final ValueView root,
                                                @Nullable final XiniType declared,
                                                @NotNull final Cancellation cancellation) {
        final SyntaxNode rootSyntax = root.syntax();
        final String source = rootSyntax.text();
        final int malformed = malformedIndex(source, cancellation);
        final InferredValue.Form form = root instanceof ListValueView
                ? InferredValue.Form.LIST : InferredValue.Form.MAP;
        if (malformed >= 0) {
            final int start = absolute(rootSyntax.range().start(), malformed);
            return result(form, InferredValue.Status.REJECTED, null, null,
                    List.of(payloadFree(ValueFinding.Kind.MALFORMED_UTF16, start, absolute(start, 1))),
                    false, 1L);
        }

        final FindingCollector findings = new FindingCollector();
        final List<ElementConformance> elementFailures = new ArrayList<>();
        final DeferredState deferred = new DeferredState();
        final WalkCounter counter = new WalkCounter(cancellation);
        final TypeConformer.QuantityCache quantityCache = new TypeConformer.QuantityCache();
        final NodeResult rootResult = shapePass(root, declared, findings, elementFailures, deferred, counter,
                quantityCache);
        if (rootResult.status != InferredValue.Status.VALUE) {
            if (declared != null && rootResult.status == InferredValue.Status.REJECTED && !deferred.seen) {
                final InferredValue contextFree = inferComposite(root, null, cancellation);
                return result(contextFree.form(), contextFree.status(), contextFree.value(), contextFree.literal(),
                        contextFree.findings(), contextFree.hasDeferredUnits(), contextFree.elementFailures(),
                        contextFree.findingsTruncated(), counter.steps() + contextFree.steps());
            }
            return result(form, rootResult.status, null, null, findings.ordered(), deferred.seen,
                    elementFailures, findings.truncated(), counter.steps());
        }
        final XiniType target = Objects.requireNonNull(rootResult.shape, "root.shape").type();
        final XiniValue value;
        try {
            value = valuePass(rootResult, target, source, cancellation);
        } catch (final IllegalArgumentException exception) {
            throw new IllegalStateException("validated inferred value was rejected", exception);
        }
        return result(form, InferredValue.Status.VALUE, value, null, findings.ordered(), deferred.seen,
                elementFailures, findings.truncated(), counter.steps());
    }

    /**
     * Walks direct syntax elements bottom-up with explicit frames and computes deferred element shapes.
     *
     * @param root root composite view
     * @param declared non-optional root expected type, or {@code null}
     * @param findings bounded finding collector
     * @param elementFailures bounded deferred element failures
     * @param deferred deferred-unit marker independent of finding truncation
     * @param counter value-node and cancellation counter
     * @param quantityCache unit evaluators reused by this one inference walk
     * @return private root result
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws IllegalStateException if an internal frame loses its completed child or root result
     */
    @NotNull
    private static NodeResult shapePass(@NotNull final ValueView root, @Nullable final XiniType declared,
                                        @NotNull final FindingCollector findings,
                                        @NotNull final List<ElementConformance> elementFailures,
                                        @NotNull final DeferredState deferred,
                                        @NotNull final WalkCounter counter,
                                        @NotNull final TypeConformer.QuantityCache quantityCache) {
        final Deque<ShapeFrame> stack = new ArrayDeque<>();
        counter.inspect();
        final ShapeFrame rootFrame = ShapeFrame.create(root, 1, declared, declared != null);
        if (rootFrame.damaged) {
            return NodeResult.dead(root.syntax().range(), InferredValue.Status.SYNTAX);
        }
        stack.push(rootFrame);
        while (!stack.isEmpty()) {
            final ShapeFrame frame = stack.peek();
            if (frame.index < frame.children.size()) {
                final ChildSyntax child = frame.children.get(frame.index);
                if (!child.keyProcessed) {
                    child.keyProcessed = true;
                    processKey(frame, child, findings);
                }
                if (child.result != null) {
                    acceptChild(frame, child, findings);
                    frame.index++;
                    continue;
                }
                counter.inspect();
                final ValueView childView = child.view;
                final XiniType childExpected = frame.childExpected();
                if ((childView instanceof ListValueView || childView instanceof MapValueView)
                        && frame.depth >= XiniValue.MAX_DEPTH) {
                    child.result = NodeResult.dead(childView.syntax().range(), InferredValue.Status.SYNTAX);
                    continue;
                }
                if (childView instanceof ListValueView || childView instanceof MapValueView) {
                    final ShapeFrame nested = ShapeFrame.create(
                            childView, frame.depth + 1, childExpected, frame.typedPass);
                    if (nested.damaged) {
                        child.result = NodeResult.dead(childView.syntax().range(), InferredValue.Status.SYNTAX);
                    } else {
                        stack.push(nested);
                    }
                    continue;
                }
                child.result = leaf(childView, childExpected, findings, elementFailures, deferred,
                        counter.cancellation(), quantityCache);
                continue;
            }
            final NodeResult completed = frame.finish();
            stack.pop();
            if (stack.isEmpty()) {
                return completed;
            }
            final ShapeFrame parent = stack.peek();
            parent.children.get(parent.index).result = completed;
        }
        throw new IllegalStateException("shape walk ended without a root result");
    }

    /**
     * Processes one optional map key immediately before its value subtree.
     *
     * @param frame owning map frame
     * @param child map child descriptor
     * @param findings bounded collector
     */
    private static void processKey(@NotNull final ShapeFrame frame, @NotNull final ChildSyntax child,
                                   @NotNull final FindingCollector findings) {
        if (child.key == null) {
            return;
        }
        final KeyResult key = decodeKey(child.key);
        child.decodedKey = key.value;
        if (key.truncated) {
            findings.markTruncated();
        }
        if (!key.findings.isEmpty()) {
            findings.addAll(key.findings);
            frame.status = strongest(frame.status, key.status);
        }
        if (key.value == null) {
            frame.status = strongest(frame.status, key.status);
            return;
        }
        final TextRange first = frame.mapKeys.putIfAbsent(key.value, child.key.range());
        if (first != null) {
            findings.add(new ValueFinding(ValueFinding.Kind.DUPLICATE_MAP_KEY,
                    child.key.range().start(), child.key.range().end(), first.start(), first.end(),
                    key.value, null, null));
            frame.status = InferredValue.Status.REJECTED;
        }
    }

    /**
     * Incorporates a completed child status and shape into its owning composite frame.
     *
     * @param frame owning composite frame
     * @param child completed child descriptor
     * @param findings bounded collector
     */
    private static void acceptChild(@NotNull final ShapeFrame frame, @NotNull final ChildSyntax child,
                                    @NotNull final FindingCollector findings) {
        final NodeResult result = Objects.requireNonNull(child.result, "child.result");
        frame.results.add(result);
        frame.hasDeferredUnit |= result.hasDeferredUnit;
        frame.status = strongest(frame.status, result.status);
        if (result.status != InferredValue.Status.VALUE) {
            return;
        }
        final ElementTyping.Shape shape = Objects.requireNonNull(result.shape, "child.shape");
        if (frame.joined == null) {
            frame.joined = shape;
            frame.firstRange = result.range;
            frame.joinedHasDeferredUnit = result.hasDeferredUnit;
            return;
        }
        final ElementTyping.Shape joined = ElementTyping.join(frame.joined, shape);
        if (joined != null) {
            frame.joined = joined;
            frame.joinedHasDeferredUnit |= result.hasDeferredUnit;
            return;
        }
        if (!frame.mismatchReported && (!frame.typedPass
                || frame.joinedHasDeferredUnit || result.hasDeferredUnit)) {
            findings.add(new ValueFinding(ValueFinding.Kind.ELEMENT_TYPE_MISMATCH,
                    result.range.start(), result.range.end(), frame.firstRange.start(), frame.firstRange.end(),
                    frame.joined.type().name(), shape.type().name(), null));
            frame.mismatchReported = true;
        }
        frame.status = InferredValue.Status.REJECTED;
    }

    /**
     * Infers one scalar child without recursive descent.
     *
     * @param view scalar value view
     * @param expected expected leaf type, or {@code null}
     * @param findings bounded collector
     * @param elementFailures bounded element failure list
     * @param deferred deferred-unit marker
     * @param cancellation cooperative token
     * @param quantityCache unit evaluators reused by this one inference walk
     * @return private scalar result
     */
    @NotNull
    private static NodeResult leaf(@NotNull final ValueView view, @Nullable final XiniType expected,
                                   @NotNull final FindingCollector findings,
                                   @NotNull final List<ElementConformance> elementFailures,
                                   @NotNull final DeferredState deferred,
                                   @NotNull final Cancellation cancellation,
                                   @NotNull final TypeConformer.QuantityCache quantityCache) {
        if (view instanceof PlainValueView plain) {
            final SyntaxToken token = plain.valueToken();
            if (token == null) {
                return NodeResult.dead(view.syntax().range(), InferredValue.Status.UNSUPPORTED);
            }
            final ClassifiedLiteral literal = LiteralClassifier.classify(plain.rawText());
            if (literal.value() == null) {
                final UnitLiteralShape shape = UnitLiteralShape.split(literal.text());
                if (shape != null) {
                    deferred.seen = true;
                    if (expected != null && expected.kind() == XiniValueKind.QUANTITY) {
                        final XiniValue.Text text = new XiniValue.Text(literal.text(), XiniType.STRING, literal.text());
                        final Conformance conformance = TypeConformer.conform(
                                text, expected, TypeResolver.NONE, cancellation, quantityCache);
                        if (conformance.conforms()) {
                            final XiniValue value = Objects.requireNonNull(conformance.value(), "conformance.value");
                            return NodeResult.leaf(token.range(), value, ElementTyping.shapeOf(value), true);
                        }
                        if (elementFailures.size() < MAX_FINDINGS) {
                            elementFailures.add(new ElementConformance(token.range().start(), token.range().end(),
                                    conformance));
                        } else {
                            findings.markTruncated();
                        }
                        return NodeResult.dead(token.range(), InferredValue.Status.REJECTED, true);
                    }
                    findings.add(new ValueFinding(ValueFinding.Kind.UNIT_ELEMENT,
                            token.range().start(), token.range().end(), ValueFinding.NO_RANGE, ValueFinding.NO_RANGE,
                            literal.text(), null, null));
                } else {
                    findings.add(new ValueFinding(ValueFinding.Kind.BARE_ELEMENT,
                            token.range().start(), token.range().end(), ValueFinding.NO_RANGE, ValueFinding.NO_RANGE,
                            literal.text(), null, null));
                }
                addLiteralFindings(literal, token, findings);
                return NodeResult.dead(token.range(), InferredValue.Status.REJECTED, shape != null);
            }
            addLiteralFindings(literal, token, findings);
            return NodeResult.leaf(token.range(), literal.value(), ElementTyping.shapeOf(literal.value()));
        }
        if (view instanceof StringValueView string) {
            final StringValueView.Form form = string.form();
            final SyntaxToken token = string.token();
            if (form == null || token == null) {
                return NodeResult.dead(view.syntax().range(), InferredValue.Status.UNSUPPORTED);
            }
            final DecodedString decoded = StringLiterals.decode(form, string.rawText());
            final List<ValueFinding> shifted = shift(decoded.findings(), token.range().start());
            findings.addAll(shifted);
            if (decoded.truncated()) {
                findings.markTruncated();
            }
            return switch (decoded.outcome()) {
                case DECODED -> {
                    final XiniValue value = new XiniValue.Text(
                            Objects.requireNonNull(decoded.value(), "decoded.value"), XiniType.STRING,
                            string.rawText());
                    yield NodeResult.leaf(token.range(), value, ElementTyping.shapeOf(value));
                }
                case INVALID_ESCAPE -> NodeResult.dead(token.range(), interpolationOnly(shifted)
                        ? InferredValue.Status.SYNTAX : InferredValue.Status.REJECTED);
                case MALFORMED_TEXT -> NodeResult.dead(token.range(), InferredValue.Status.REJECTED);
                case UNTERMINATED, MALFORMED_OPENER ->
                        NodeResult.dead(token.range(), InferredValue.Status.SYNTAX);
            };
        }
        return NodeResult.dead(view.syntax().range(), InferredValue.Status.UNSUPPORTED);
    }

    /**
     * Retains the classifier findings of one plain element after its primary element finding.
     *
     * <p>The primary-before-lint order preserves the diagnostic order of context-free inference and lets deferred
     * emission reproduce that order after a declared-type pass.
     *
     * @param literal classified plain element
     * @param token token that supplies the absolute source range
     * @param findings bounded destination collector
     */
    private static void addLiteralFindings(@NotNull final ClassifiedLiteral literal,
                                           @NotNull final SyntaxToken token,
                                           @NotNull final FindingCollector findings) {
        for (final LiteralFinding finding : literal.findings()) {
            findings.add(new ValueFinding(ValueFinding.Kind.LITERAL, token.range().start(), token.range().end(),
                    ValueFinding.NO_RANGE, ValueFinding.NO_RANGE, literal.text(), null, finding));
        }
    }

    /**
     * Builds values top-down by target type and bottom-up by constructor order using an explicit frame stack.
     *
     * @param root private typed root
     * @param target resolved root type
     * @param source exact root composite source text
     * @param cancellation cooperative token
     * @return constructed root value
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws IllegalArgumentException if a value constructor rejects validated state
     * @throws IllegalStateException if the frame walk ends without a constructed root
     */
    @NotNull
    private static XiniValue valuePass(@NotNull final NodeResult root, @NotNull final XiniType target,
                                       @NotNull final String source, @NotNull final Cancellation cancellation) {
        final Deque<ValueFrame> stack = new ArrayDeque<>();
        long inspected = 1L;
        cancellation.checkCancelled();
        stack.push(new ValueFrame(root, target, true));
        while (!stack.isEmpty()) {
            final ValueFrame frame = stack.peek();
            if (frame.node.leaf != null) {
                frame.value = ElementTyping.adapt(frame.node.leaf, frame.target);
                stack.pop();
                if (stack.isEmpty()) {
                    return frame.value;
                }
                stack.peek().values.add(frame.value);
                continue;
            }
            if (frame.index < frame.node.children.size()) {
                final NodeResult child = frame.node.children.get(frame.index++);
                final XiniType childTarget = frame.node.list
                        ? Objects.requireNonNull(frame.target.elementType(), "target.elementType")
                        : Objects.requireNonNull(frame.target.valueType(), "target.valueType");
                inspected++;
                if (inspected % CANCELLATION_INTERVAL == 0L) {
                    cancellation.checkCancelled();
                }
                stack.push(new ValueFrame(child, childTarget, false));
                continue;
            }
            if (frame.node.list) {
                frame.value = new XiniValue.ListValue(frame.values, frame.target, frame.root ? source : null);
            } else {
                final LinkedHashMap<String, XiniValue> entries = new LinkedHashMap<>();
                for (int index = 0; index < frame.values.size(); index++) {
                    entries.put(frame.node.keys.get(index), frame.values.get(index));
                }
                frame.value = new XiniValue.MapValue(entries, frame.target, frame.root ? source : null);
            }
            stack.pop();
            if (stack.isEmpty()) {
                return frame.value;
            }
            stack.peek().values.add(frame.value);
        }
        throw new IllegalStateException("value walk ended without a root value");
    }

    /**
     * Decodes one accepted map key token without applying path normalization.
     *
     * @param token key token
     * @return decoded key, findings and status
     */
    @NotNull
    private static KeyResult decodeKey(@NotNull final SyntaxToken token) {
        if (token.kind().equals(XiniKind.KEY_TEXT.kind())) {
            return new KeyResult(token.text(), List.of(), InferredValue.Status.VALUE, false);
        }
        if (token.kind().equals(XiniKind.RAW_STRING.kind())) {
            if (!StringLiterals.isClosed(StringValueView.Form.RAW_STRING, token.text())) {
                return new KeyResult(null, List.of(), InferredValue.Status.SYNTAX, false);
            }
            return new KeyResult(token.text().substring(1, token.text().length() - 1),
                    List.of(), InferredValue.Status.VALUE, false);
        }
        final DecodedString decoded = StringLiterals.decode(StringValueView.Form.STRING, token.text());
        final List<ValueFinding> shifted = shift(decoded.findings(), token.range().start()).stream()
                .filter(finding -> finding.kind() != ValueFinding.Kind.SUSPICIOUS_ESCAPE).toList();
        return switch (decoded.outcome()) {
            case DECODED -> new KeyResult(decoded.value(), shifted, InferredValue.Status.VALUE, false);
            case INVALID_ESCAPE -> new KeyResult(null, shifted, interpolationOnly(shifted)
                    ? InferredValue.Status.SYNTAX : InferredValue.Status.REJECTED, decoded.truncated());
            case MALFORMED_TEXT -> new KeyResult(null, shifted, InferredValue.Status.REJECTED, false);
            case UNTERMINATED, MALFORMED_OPENER ->
                    new KeyResult(null, List.of(), InferredValue.Status.SYNTAX, false);
        };
    }

    /**
     * Shifts token-relative findings to absolute source offsets.
     *
     * @param findings relative findings
     * @param delta token start
     * @return immutable shifted list
     */
    @NotNull
    private static List<ValueFinding> shift(@NotNull final List<ValueFinding> findings, final int delta) {
        return findings.stream().map(finding -> finding.shifted(delta)).toList();
    }

    /**
     * Tests whether every finding is the reserved interpolation escape.
     *
     * @param findings findings of one decoded token
     * @return whether the non-empty list contains no other kind
     */
    private static boolean interpolationOnly(@NotNull final List<ValueFinding> findings) {
        return !findings.isEmpty() && findings.stream().allMatch(finding ->
                finding.kind() == ValueFinding.Kind.INTERPOLATION_ESCAPE);
    }

    /**
     * Maps a syntax string form to the public result form.
     *
     * @param form syntax form
     * @return corresponding inference form
     */
    @NotNull
    private static InferredValue.Form formOf(@NotNull final StringValueView.Form form) {
        return switch (form) {
            case STRING -> InferredValue.Form.STRING;
            case RAW_STRING -> InferredValue.Form.RAW_STRING;
            case TEXT_BLOCK -> InferredValue.Form.TEXT_BLOCK;
            case RAW_TEXT_BLOCK -> InferredValue.Form.RAW_TEXT_BLOCK;
        };
    }

    /**
     * Selects the stronger failure status while preserving a value only when neither side failed.
     *
     * @param first current status
     * @param second new status
     * @return status under rejection, syntax, unsupported, value precedence
     */
    @NotNull
    private static InferredValue.Status strongest(@NotNull final InferredValue.Status first,
                                                   @NotNull final InferredValue.Status second) {
        if (first == InferredValue.Status.REJECTED || second == InferredValue.Status.REJECTED) {
            return InferredValue.Status.REJECTED;
        }
        if (first == InferredValue.Status.SYNTAX || second == InferredValue.Status.SYNTAX) {
            return InferredValue.Status.SYNTAX;
        }
        if (first == InferredValue.Status.UNSUPPORTED || second == InferredValue.Status.UNSUPPORTED) {
            return InferredValue.Status.UNSUPPORTED;
        }
        return InferredValue.Status.VALUE;
    }

    /**
     * Finds one unpaired surrogate with bounded cooperative polling.
     *
     * @param text text to inspect
     * @param cancellation cooperative token
     * @return first malformed UTF-16 index, or {@code -1}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private static int malformedIndex(@NotNull final String text, @NotNull final Cancellation cancellation) {
        int nextPoll = 0;
        for (int index = 0; index < text.length(); index++) {
            if (index >= nextPoll) {
                cancellation.checkCancelled();
                nextPoll = index + (int) CANCELLATION_INTERVAL;
            }
            final char current = text.charAt(index);
            if (Character.isHighSurrogate(current)) {
                if (index + 1 >= text.length() || !Character.isLowSurrogate(text.charAt(index + 1))) {
                    return index;
                }
                index++;
            } else if (Character.isLowSurrogate(current)) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Adds a relative endpoint to an absolute start without exposing impossible negative offsets.
     *
     * @param start non-negative absolute start
     * @param relative non-negative relative offset
     * @return sum saturated at the largest representable source offset
     */
    private static int absolute(final int start, final int relative) {
        final long result = (long) start + relative;
        return result > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) result;
    }

    /**
     * Creates one payload-free finding.
     *
     * @param kind finding kind
     * @param start inclusive start
     * @param end exclusive end
     * @return new finding
     */
    @NotNull
    private static ValueFinding payloadFree(@NotNull final ValueFinding.Kind kind, final int start, final int end) {
        return new ValueFinding(kind, start, end, ValueFinding.NO_RANGE, ValueFinding.NO_RANGE,
                null, null, null);
    }

    /**
     * Creates the public result through one argument ordering site.
     *
     * @param form parsed form
     * @param status terminal status
     * @param value optional value
     * @param literal optional bare classification
     * @param findings findings
     * @param truncated truncation flag
     * @param steps inspected node count
     * @return new result
     */
    @NotNull
    private static InferredValue result(@NotNull final InferredValue.Form form,
                                        @NotNull final InferredValue.Status status,
                                        @Nullable final XiniValue value,
                                        @Nullable final ClassifiedLiteral literal,
                                        @NotNull final List<ValueFinding> findings,
                                        final boolean truncated, final long steps) {
        return new InferredValue(form, status, value, literal, findings, truncated, steps);
    }

    /**
     * Creates a public result carrying deferred-unit facts.
     *
     * @param form parsed form
     * @param status terminal status
     * @param value optional value
     * @param literal optional bare classification
     * @param findings source findings
     * @param hasDeferredUnits deferred-unit marker
     * @param elementFailures positioned element failures
     * @param truncated truncation flag
     * @param steps inspected node count
     * @return new result
     */
    @NotNull
    private static InferredValue result(@NotNull final InferredValue.Form form,
                                        @NotNull final InferredValue.Status status,
                                        @Nullable final XiniValue value,
                                        @Nullable final ClassifiedLiteral literal,
                                        @NotNull final List<ValueFinding> findings,
                                        final boolean hasDeferredUnits,
                                        @NotNull final List<ElementConformance> elementFailures,
                                        final boolean truncated, final long steps) {
        return new InferredValue(form, status, value, literal, findings, hasDeferredUnits, elementFailures,
                truncated, steps);
    }

    /**
     * Stores one syntactically validated composite child and its eventual private result.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ChildSyntax {
        /**
         * Child value view.
         */
        @NotNull
        private final ValueView view;
        /**
         * Map key token, absent for list children.
         */
        @Nullable
        private final SyntaxToken key;
        /**
         * Whether key semantics have been processed.
         */
        private boolean keyProcessed;
        /**
         * Decoded map key, absent until successful processing.
         */
        @Nullable
        private String decodedKey;
        /**
         * Completed child result.
         */
        @Nullable
        private NodeResult result;

        /**
         * Creates one child descriptor.
         *
         * @param view child value view
         * @param key optional map key token
         */
        private ChildSyntax(@NotNull final ValueView view, @Nullable final SyntaxToken key) {
            this.view = view;
            this.key = key;
        }
    }

    /**
     * Holds one active composite during the bottom-up shape pass.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ShapeFrame {
        /**
         * Composite view.
         */
        @NotNull
        private final ValueView view;
        /**
         * Expected type at this composite node, or {@code null} after a shape mismatch.
         */
        @Nullable
        private final XiniType expected;
        /**
         * Whether the root inference carries a declared type.
         */
        private final boolean typedPass;
        /**
         * Value depth with root equal to one.
         */
        private final int depth;
        /**
         * Whether direct-element validation failed.
         */
        private final boolean damaged;
        /**
         * Validated children in source order.
         */
        @NotNull
        private final List<ChildSyntax> children;
        /**
         * Completed child results in source order.
         */
        @NotNull
        private final List<NodeResult> results = new ArrayList<>();
        /**
         * First occurrence range of each decoded map key.
         */
        @NotNull
        private final Map<String, TextRange> mapKeys = new HashMap<>();
        /**
         * Current child index.
         */
        private int index;
        /**
         * Strongest status observed in the frame.
         */
        @NotNull
        private InferredValue.Status status = InferredValue.Status.VALUE;
        /**
         * Joined shape of live children.
         */
        @Nullable
        private ElementTyping.Shape joined;
        /**
         * Range of the first live child.
         */
        @Nullable
        private TextRange firstRange;
        /**
         * Whether the current joined shape contains a declared-unit-derived leaf.
         */
        private boolean joinedHasDeferredUnit;
        /**
         * Whether any child subtree contains a deferred unit-shaped leaf.
         */
        private boolean hasDeferredUnit;
        /**
         * Whether the one type-mismatch finding has been emitted.
         */
        private boolean mismatchReported;

        /**
         * Stores a direct-element validation result.
         *
         * @param view composite view
         * @param depth value depth
         * @param expected expected type at this node, or {@code null}
         * @param typedPass whether the root inference carries a declaration
         * @param damaged whether syntax shape is damaged
         * @param children validated children
         */
        private ShapeFrame(@NotNull final ValueView view, final int depth, @Nullable final XiniType expected,
                           final boolean typedPass, final boolean damaged,
                           @NotNull final List<ChildSyntax> children) {
            this.view = view;
            this.expected = expected;
            this.typedPass = typedPass;
            this.depth = depth;
            this.damaged = damaged;
            this.children = children;
        }

        /**
         * Validates direct syntax shape and creates a frame without descending.
         *
         * @param view list or map view
         * @param depth value depth
         * @param expected expected type at this node, or {@code null}
         * @param typedPass whether the root inference carries a declaration
         * @return frame whose damaged flag records any shape failure
         */
        @NotNull
        private static ShapeFrame create(@NotNull final ValueView view, final int depth,
                                         @Nullable final XiniType expected, final boolean typedPass) {
            final List<ChildSyntax> children = new ArrayList<>();
            final boolean sound = view instanceof ListValueView
                    ? inspectList(view.syntax(), children) : inspectMap(view.syntax(), children);
            return new ShapeFrame(view, depth, expected, typedPass, !sound, children);
        }

        /**
         * Returns the expected type of every direct value child when the current shapes agree.
         *
         * @return non-optional child type, or {@code null} after a list/map shape mismatch
         */
        @Nullable
        private XiniType childExpected() {
            if (this.expected == null) {
                return null;
            }
            if (this.view instanceof ListValueView && this.expected.kind() == XiniValueKind.LIST) {
                return Objects.requireNonNull(this.expected.elementType(), "expected.elementType").nonOptional();
            }
            if (this.view instanceof MapValueView && this.expected.kind() == XiniValueKind.MAP) {
                return Objects.requireNonNull(this.expected.valueType(), "expected.valueType").nonOptional();
            }
            return null;
        }

        /**
         * Completes the private node after every child has been accepted.
         *
         * @return dead or typed composite result
         */
        @NotNull
        private NodeResult finish() {
            final TextRange range = this.view.syntax().range();
            if (this.status != InferredValue.Status.VALUE) {
                return NodeResult.dead(range, this.status);
            }
            final boolean list = this.view instanceof ListValueView;
            final ElementTyping.Shape shape;
            if (this.joined == null) {
                final XiniType childExpected = this.childExpected();
                if (childExpected == null) {
                    shape = list ? ElementTyping.Shape.emptyList() : ElementTyping.Shape.emptyMap();
                } else {
                    final ElementTyping.Shape childShape = ElementTyping.Shape.fixed(childExpected);
                    shape = list ? ElementTyping.Shape.list(childShape) : ElementTyping.Shape.map(childShape);
                }
            } else {
                shape = list ? ElementTyping.Shape.list(this.joined) : ElementTyping.Shape.map(this.joined);
            }
            final List<String> keys = new ArrayList<>();
            if (!list) {
                for (final ChildSyntax child : this.children) {
                    keys.add(Objects.requireNonNull(child.decodedKey, "child.decodedKey"));
                }
            }
            return NodeResult.composite(range, shape, list, this.results, keys, this.hasDeferredUnit);
        }
    }

    /**
     * Holds one completed private value node between the two passes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NodeResult {
        /**
         * Absolute source range.
         */
        @NotNull
        private final TextRange range;
        /**
         * Terminal private status.
         */
        @NotNull
        private final InferredValue.Status status;
        /**
         * Deferred shape for a live node.
         */
        @Nullable
        private final ElementTyping.Shape shape;
        /**
         * Classified scalar carrier for a leaf.
         */
        @Nullable
        private final XiniValue leaf;
        /**
         * Whether a composite is a list rather than a map.
         */
        private final boolean list;
        /**
         * Composite children.
         */
        @NotNull
        private final List<NodeResult> children;
        /**
         * Decoded map keys aligned with children.
         */
        @NotNull
        private final List<String> keys;
        /**
         * Whether this subtree contains a unit-shaped leaf handled by the declared pass.
         */
        private final boolean hasDeferredUnit;

        /**
         * Stores one completed private node.
         *
         * @param range source range
         * @param status terminal status
         * @param shape optional live shape
         * @param leaf optional scalar carrier
         * @param list list marker
         * @param children composite children
         * @param keys map keys
         * @param hasDeferredUnit whether the subtree contains a declared-unit-derived leaf
         */
        private NodeResult(@NotNull final TextRange range, @NotNull final InferredValue.Status status,
                           @Nullable final ElementTyping.Shape shape, @Nullable final XiniValue leaf,
                           final boolean list, @NotNull final List<NodeResult> children,
                           @NotNull final List<String> keys, final boolean hasDeferredUnit) {
            this.range = range;
            this.status = status;
            this.shape = shape;
            this.leaf = leaf;
            this.list = list;
            this.children = List.copyOf(children);
            this.keys = List.copyOf(keys);
            this.hasDeferredUnit = hasDeferredUnit;
        }

        /**
         * Creates a dead node.
         *
         * @param range source range
         * @param status non-value status
         * @return dead result
         */
        @NotNull
        private static NodeResult dead(@NotNull final TextRange range,
                                       @NotNull final InferredValue.Status status) {
            return dead(range, status, false);
        }

        /**
         * Creates a dead node with a deferred-unit marker.
         *
         * @param range source range
         * @param status non-value status
         * @param hasDeferredUnit whether the failed leaf was unit-shaped
         * @return dead result
         */
        @NotNull
        private static NodeResult dead(@NotNull final TextRange range,
                                       @NotNull final InferredValue.Status status,
                                       final boolean hasDeferredUnit) {
            return new NodeResult(range, status, null, null, false, List.of(), List.of(), hasDeferredUnit);
        }

        /**
         * Creates a live scalar node.
         *
         * @param range source range
         * @param value classified carrier
         * @param shape deferred scalar shape
         * @return live leaf result
         */
        @NotNull
        private static NodeResult leaf(@NotNull final TextRange range, @NotNull final XiniValue value,
                                       @NotNull final ElementTyping.Shape shape) {
            return leaf(range, value, shape, false);
        }

        /**
         * Creates a live scalar node with a deferred-unit origin marker.
         *
         * @param range source range
         * @param value classified carrier
         * @param shape deferred scalar shape
         * @param hasDeferredUnit whether declared-unit interpretation produced the leaf
         * @return live leaf result
         */
        @NotNull
        private static NodeResult leaf(@NotNull final TextRange range, @NotNull final XiniValue value,
                                       @NotNull final ElementTyping.Shape shape, final boolean hasDeferredUnit) {
            return new NodeResult(range, InferredValue.Status.VALUE, shape, value, false, List.of(), List.of(),
                    hasDeferredUnit);
        }

        /**
         * Creates a live composite node.
         *
         * @param range source range
         * @param shape deferred composite shape
         * @param list list marker
         * @param children live children
         * @param keys map keys
         * @param hasDeferredUnit whether the subtree contains a declared-unit-derived leaf
         * @return live composite result
         */
        @NotNull
        private static NodeResult composite(@NotNull final TextRange range,
                                            @NotNull final ElementTyping.Shape shape, final boolean list,
                                            @NotNull final List<NodeResult> children,
                                            @NotNull final List<String> keys, final boolean hasDeferredUnit) {
            return new NodeResult(range, InferredValue.Status.VALUE, shape, null, list, children, keys,
                    hasDeferredUnit);
        }
    }

    /**
     * Holds one active composite during top-down adaptation and bottom-up value construction.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ValueFrame {
        /**
         * Private typed node.
         */
        @NotNull
        private final NodeResult node;
        /**
         * Concrete target type.
         */
        @NotNull
        private final XiniType target;
        /**
         * Whether the frame is the source-retaining root.
         */
        private final boolean root;
        /**
         * Constructed child values.
         */
        @NotNull
        private final List<XiniValue> values = new ArrayList<>();
        /**
         * Next child index.
         */
        private int index;
        /**
         * Constructed value of this frame.
         */
        @Nullable
        private XiniValue value;

        /**
         * Creates an active value-building frame.
         *
         * @param node private typed node
         * @param target concrete target type
         * @param root whether source text belongs to this frame
         */
        private ValueFrame(@NotNull final NodeResult node, @NotNull final XiniType target, final boolean root) {
            this.node = node;
            this.target = target;
            this.root = root;
        }
    }

    /**
     * Carries decoded map-key semantics before its value is visited.
     *
     * @param value decoded key, or {@code null}
     * @param findings key findings
     * @param status key status
     * @param truncated whether the key decoder omitted further findings
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record KeyResult(@Nullable String value, @NotNull List<ValueFinding> findings,
                             @NotNull InferredValue.Status status, boolean truncated) {
    }

    /**
     * Records deferred-unit discovery independently of the bounded finding list.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DeferredState {
        /**
         * Whether any complete unit-shaped leaf was encountered.
         */
        private boolean seen;

        /**
         * Creates an unmarked state.
         */
        private DeferredState() {
        }
    }

    /**
     * Retains a bounded set of findings and returns them in deterministic source order.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FindingCollector {
        /**
         * Retained findings before final source ordering.
         */
        @NotNull
        private final List<ValueFinding> findings = new ArrayList<>(MAX_FINDINGS);
        /**
         * Whether a later finding was dropped.
         */
        private boolean truncated;

        /**
         * Creates an empty collector.
         */
        private FindingCollector() {
        }

        /**
         * Retains one finding when capacity remains.
         *
         * <p>A rejected result must retain an ordinary error finding. When the early retained findings are all lints
         * or interpolation escapes, a later ordinary error replaces the latest of them instead of leaving a rejected
         * result that cannot explain itself.
         *
         * @param finding finding to retain or count
         */
        private void add(@NotNull final ValueFinding finding) {
            if (this.findings.size() < MAX_FINDINGS) {
                this.findings.add(finding);
                return;
            }
            this.truncated = true;
            final int replacement = ordinaryErrorReplacement(finding);
            if (replacement >= 0) {
                this.findings.set(replacement, finding);
                return;
            }
            int latest = 0;
            for (int index = 1; index < this.findings.size(); index++) {
                if (compare(this.findings.get(latest), this.findings.get(index)) < 0) {
                    latest = index;
                }
            }
            if (compare(finding, this.findings.get(latest)) < 0) {
                this.findings.set(latest, finding);
            }
        }

        /**
         * Selects an expendable retained observation for an ordinary late error.
         *
         * @param finding candidate finding
         * @return index of the latest non-error retained finding, or {@code -1}
         */
        private int ordinaryErrorReplacement(@NotNull final ValueFinding finding) {
            if (!finding.isError() || finding.kind() == ValueFinding.Kind.INTERPOLATION_ESCAPE
                    || this.findings.stream().anyMatch(existing -> existing.isError()
                    && existing.kind() != ValueFinding.Kind.INTERPOLATION_ESCAPE)) {
                return -1;
            }
            int latest = -1;
            for (int index = 0; index < this.findings.size(); index++) {
                final ValueFinding existing = this.findings.get(index);
                if (!existing.isError() || existing.kind() == ValueFinding.Kind.INTERPOLATION_ESCAPE) {
                    if (latest < 0 || compare(this.findings.get(latest), existing) < 0) {
                        latest = index;
                    }
                }
            }
            return latest;
        }

        /**
         * Retains each finding in supplied order while capacity remains.
         *
         * @param additions findings to add
         */
        private void addAll(@NotNull final List<ValueFinding> additions) {
            for (final ValueFinding finding : additions) {
                this.add(finding);
            }
        }

        /**
         * Records that an upstream bounded decoder omitted at least one finding.
         */
        private void markTruncated() {
            this.truncated = true;
        }

        /**
         * Compares findings by their source range for cap retention and final ordering.
         *
         * @param first first finding
         * @param second second finding
         * @return negative, zero, or positive according to source order
         */
        private static int compare(@NotNull final ValueFinding first, @NotNull final ValueFinding second) {
            final int byStart = Integer.compare(first.start(), second.start());
            return byStart != 0 ? byStart : Integer.compare(first.end(), second.end());
        }

        /**
         * Returns a stable source-ordered immutable copy.
         *
         * @return findings ordered by primary start and end
         */
        @NotNull
        private List<ValueFinding> ordered() {
            final List<ValueFinding> ordered = new ArrayList<>(this.findings);
            ordered.sort(Comparator.comparingInt(ValueFinding::start).thenComparingInt(ValueFinding::end));
            return List.copyOf(ordered);
        }

        /**
         * Reports whether at least one finding was dropped.
         *
         * @return truncation flag
         */
        private boolean truncated() {
            return this.truncated;
        }
    }

    /**
     * Counts inspected nodes and performs bounded cancellation polls during the shape pass.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class WalkCounter {
        /**
         * Cooperative token.
         */
        @NotNull
        private final Cancellation cancellation;
        /**
         * Inspected value-node count.
         */
        private long steps;

        /**
         * Creates a zero-count counter.
         *
         * @param cancellation cooperative token
         */
        private WalkCounter(@NotNull final Cancellation cancellation) {
            this.cancellation = cancellation;
        }

        /**
         * Counts one node and polls after each fixed-size interval.
         *
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
         */
        private void inspect() {
            this.steps++;
            if (this.steps % CANCELLATION_INTERVAL == 0L) {
                this.cancellation.checkCancelled();
            }
        }

        /**
         * Returns the cooperative token shared by leaf conformance.
         *
         * @return cancellation token
         */
        @NotNull
        private Cancellation cancellation() {
            return this.cancellation;
        }

        /**
         * Returns the positive inspected-node count.
         *
         * @return node count
         */
        private long steps() {
            return this.steps;
        }
    }

    /**
     * Validates a list's opener, alternating values and commas, optional trailing comma, and final closer.
     *
     * @param node list syntax node
     * @param children destination for validated value children
     * @return whether direct elements form a complete list
     */
    private static boolean inspectList(@NotNull final SyntaxNode node,
                                       @NotNull final List<ChildSyntax> children) {
        final int count = node.elementCount();
        if (count < 2 || !tokenKind(node.element(0), XiniKind.L_BRACKET)
                || !tokenKind(node.element(count - 1), XiniKind.R_BRACKET)) {
            return false;
        }
        boolean expectValue = true;
        for (int index = 1; index < count - 1; index++) {
            final SyntaxElement element = node.element(index);
            if (expectValue) {
                if (!(element instanceof SyntaxNode childNode)) {
                    return false;
                }
                final ValueView child = ValueView.TYPE.cast(childNode);
                if (child == null) {
                    return false;
                }
                children.add(new ChildSyntax(child, null));
                expectValue = false;
            } else {
                if (!tokenKind(element, XiniKind.COMMA)) {
                    return false;
                }
                expectValue = true;
            }
        }
        return children.isEmpty() || !expectValue || tokenKind(node.element(count - 2), XiniKind.COMMA);
    }

    /**
     * Validates a map's opener, alternating entries and commas, optional trailing comma, and final closer.
     *
     * @param node map syntax node
     * @param children destination for validated entry values and keys
     * @return whether direct elements form a complete map
     */
    private static boolean inspectMap(@NotNull final SyntaxNode node,
                                      @NotNull final List<ChildSyntax> children) {
        final int count = node.elementCount();
        if (count < 2 || !tokenKind(node.element(0), XiniKind.L_BRACE)
                || !tokenKind(node.element(count - 1), XiniKind.R_BRACE)) {
            return false;
        }
        boolean expectEntry = true;
        for (int index = 1; index < count - 1; index++) {
            final SyntaxElement element = node.element(index);
            if (expectEntry) {
                if (!(element instanceof SyntaxNode entryNode)
                        || !entryNode.kind().equals(XiniKind.MAP_ENTRY.kind())
                        || entryNode.elementCount() != 3) {
                    return false;
                }
                final MapEntryView entry = new MapEntryView(entryNode);
                final SyntaxToken key = entry.keyToken();
                final ValueView value = entry.value();
                if (key == null || !entry.hasDelimiter() || value == null
                        || !(entryNode.element(0) instanceof SyntaxToken firstToken)
                        || !firstToken.range().equals(key.range())
                        || !tokenKind(entryNode.element(1), XiniKind.EQUALS)
                        || !(entryNode.element(2) instanceof SyntaxNode valueNode)
                        || !valueNode.range().equals(value.syntax().range())) {
                    return false;
                }
                children.add(new ChildSyntax(value, key));
                expectEntry = false;
            } else {
                if (!tokenKind(element, XiniKind.COMMA)) {
                    return false;
                }
                expectEntry = true;
            }
        }
        return children.isEmpty() || !expectEntry || tokenKind(node.element(count - 2), XiniKind.COMMA);
    }

    /**
     * Tests one syntax element against a XINI token kind.
     *
     * @param element direct syntax element
     * @param kind expected token kind
     * @return whether the element is a token of that kind
     */
    private static boolean tokenKind(@NotNull final SyntaxElement element, @NotNull final XiniKind kind) {
        return element instanceof SyntaxToken token && token.kind().equals(kind.kind());
    }
}
