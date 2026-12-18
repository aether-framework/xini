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

package de.splatgames.aether.xini.runtime.compile;

import de.splatgames.aether.nodes.runtime.code.BooleanCode;
import de.splatgames.aether.nodes.runtime.code.Completion;
import de.splatgames.aether.nodes.runtime.code.StatementCode;
import de.splatgames.aether.xini.runtime.value.Floats;
import de.splatgames.aether.xini.runtime.value.IntegerKind;
import de.splatgames.aether.xini.runtime.value.Integers;
import de.splatgames.aether.xini.runtime.value.Values;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import de.splatgames.aether.xini.script.check.TypeChecker;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirPattern;
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Compiles patterns to code that tests a value in a slot and binds the names of the pattern in the same pass.
 *
 * <p>The tested value is already in a slot of the frame, so it is evaluated once however many patterns look at it.
 * Alternatives are tried from left to right and bind the same locals. A test that fails may leave locals behind that it
 * bound on the way; nothing reads them, because whatever a pattern guards only runs after it matched.
 *
 * <p>Patterns run no script code, so no call is ever active inside one. They count neither steps nor active levels, and
 * only comparisons of text and decimals are charged, as {@link Values#equal} says.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Patterns {

    /**
     * Test that always holds.
     */
    @NotNull
    private static final BooleanCode ALWAYS = (_, _) -> true;

    /**
     * Test that never holds.
     */
    @NotNull
    private static final BooleanCode NEVER = (_, _) -> false;

    /**
     * Compiler of the unit.
     */
    @NotNull
    private final Expressions expressions;

    /**
     * Slots of the unit.
     */
    @NotNull
    private final Slots slots;

    /**
     * Number of patterns around the one being compiled.
     */
    private int depth;

    /**
     * Creates the part of a compiler that handles patterns.
     *
     * @param expressions compiler of the unit
     * @param slots slots of the unit
     */
    Patterns(@NotNull final Expressions expressions, @NotNull final Slots slots) {
        this.expressions = expressions;
        this.slots = slots;
    }

    /**
     * Takes the slot of a tested value.
     *
     * @param value tested expression
     * @return the slot, without a carrier if the value never exists
     */
    @NotNull
    Slots.Slot tested(@NotNull final HirExpr value) {
        return Expressions.isNever(value) ? new Slots.Slot(null, -1)
                : this.slots.temporary(this.expressions.carrier(value));
    }

    /**
     * Compiles a pattern and declares its locals.
     *
     * @param pattern pattern
     * @param value slot of the tested value
     * @return code that holds if the value matches, and has bound every local then
     * @throws IllegalArgumentException if the pattern does not fit the value
     */
    @NotNull
    BooleanCode compile(@NotNull final HirPattern pattern, @NotNull final Slots.Slot value) {
        this.declare(pattern);
        return this.test(pattern, value);
    }

    /**
     * Compiles a binding of several names at once, whose pattern the checker has proved to match every value.
     *
     * @param node statement
     * @return code that binds the names
     */
    @NotNull
    StatementCode destructure(@NotNull final HirStmt.Destructure node) {
        final Slots.Slot slot = this.tested(node.value());
        final StatementCode value = this.expressions.storing(slot, node.value());
        final BooleanCode test = this.compile(node.pattern(), slot);
        return (frame, context) -> {
            final Completion completion = value.execute(frame, context);
            if (completion != Completion.NORMAL) {
                return completion;
            }
            if (!test.executeBoolean(frame, context)) {
                throw new IllegalStateException("a pattern that always matches did not match");
            }
            return Completion.NORMAL;
        };
    }

    /**
     * Declares every local of a pattern once, although each alternative names all of them.
     *
     * <p>A name that one alternative binds and another can never bind has the carrier of the one that does.
     *
     * @param pattern whole pattern
     * @throws IllegalArgumentException if two alternatives bind a local to different kinds of values
     */
    private void declare(@NotNull final HirPattern pattern) {
        final Map<LocalId, Carrier> carriers = new LinkedHashMap<>();
        final Deque<HirPattern> pending = new ArrayDeque<>();
        pending.push(pattern);
        while (!pending.isEmpty()) {
            final HirPattern next = pending.pop();
            switch (next) {
                case final HirPattern.Binding binding -> {
                    final Carrier carrier = carrier(binding);
                    final Carrier known = carriers.putIfAbsent(binding.local(), carrier);
                    if (known != null && carrier != null && known != carrier) {
                        throw new IllegalArgumentException("the local " + binding.local().index()
                                + " is bound to different kinds of values");
                    }
                }
                case final HirPattern.Never never -> never.locals().forEach(local -> carriers.putIfAbsent(local, null));
                default -> {
                    // binds nothing itself
                }
            }
            children(next).reversed().forEach(pending::push);
        }
        carriers.forEach(this.slots::declare);
    }

    /**
     * Returns the patterns directly inside a pattern.
     *
     * @param pattern pattern
     * @return its parts in source order
     */
    @NotNull
    private static List<HirPattern> children(@NotNull final HirPattern pattern) {
        return switch (pattern) {
            case final HirPattern.Binding binding -> optional(binding.pattern());
            case final HirPattern.Tuple tuple -> tuple.elements();
            case final HirPattern.OptionalOf optional -> optional(optional.value());
            case final HirPattern.ResultOf result -> List.of(result.value());
            case final HirPattern.Struct struct -> struct.fields().stream()
                    .map(HirPattern.FieldPattern::pattern).toList();
            case final HirPattern.Variant variant -> variant.fields().stream()
                    .map(HirPattern.FieldPattern::pattern).toList();
            case final HirPattern.Or or -> or.alternatives();
            case final HirPattern.DynamicValue dynamic -> List.of(dynamic.value());
            default -> List.of();
        };
    }

    /**
     * Puts a part that may be missing in a list.
     *
     * @param pattern part, or {@code null}
     * @return the part, or nothing
     */
    @NotNull
    private static List<HirPattern> optional(@Nullable final HirPattern pattern) {
        return pattern == null ? List.of() : List.of(pattern);
    }

    /**
     * Compiles the test of one pattern whose locals are declared.
     *
     * @param pattern pattern
     * @param value slot of the tested value
     * @return code that tests and binds
     * @throws IllegalArgumentException if the pattern does not fit the value or is nested too deep
     * @throws UnsupportedFormException if the backend does not compile the pattern
     */
    @NotNull
    private BooleanCode test(@NotNull final HirPattern pattern, @NotNull final Slots.Slot value) {
        if (pattern instanceof HirPattern.Error || pattern.type().hasError()) {
            throw Expressions.erroneous();
        }
        this.depth++;
        if (this.depth > TypeChecker.MAX_DEPTH) {
            throw new IllegalArgumentException("a pattern is deeper than " + TypeChecker.MAX_DEPTH + " levels");
        }
        final Carrier carrier = carrier(pattern);
        if (carrier == null) {
            this.depth--;
            return NEVER;
        }
        if (value.carrier() != null && carrier != value.carrier()) {
            throw new IllegalArgumentException("a pattern of the type " + pattern.type().name()
                    + " does not fit the tested value");
        }
        final BooleanCode code = switch (pattern) {
            case final HirPattern.Wildcard _ -> ALWAYS;
            case final HirPattern.Never _ -> NEVER;
            case final HirPattern.Binding binding -> this.binding(binding, value);
            case final HirPattern.Literal literal -> equality(value, this.expressions.constant(literal));
            case final HirPattern.Constant constant -> equality(value,
                    this.expressions.constant(constant.value()));
            case final HirPattern.Range range -> this.range(range, value);
            case final HirPattern.Tuple tuple -> this.tuple(tuple, value);
            case final HirPattern.OptionalOf optional -> this.optional(optional, value);
            case final HirPattern.ResultOf result -> this.result(result, value);
            case final HirPattern.Struct struct -> {
                struct.fields().forEach(field -> this.expressions.composites()
                        .requireField(struct.type(), null, field.index()));
                yield this.fields(struct.fields(), value);
            }
            case final HirPattern.Variant variant -> {
                final String name = this.expressions.composites().variantName(variant.declaration(),
                        variant.variant());
                variant.fields().forEach(field -> this.expressions.composites()
                        .requireField(variant.type(), name, field.index()));
                final int tag = variant.variant();
                final int slot = value.index();
                final BooleanCode fields = this.fields(variant.fields(), value);
                yield (frame, context) -> variant(frame.get(slot)).tag() == tag
                        && fields.executeBoolean(frame, context);
            }
            case final HirPattern.Or or -> this.alternatives(or, value);
            case final HirPattern.DynamicValue dynamic -> {
                // a Value carries the ordinal of its variant as its tag and the payload as its only field
                final int tag = dynamic.variant().ordinal();
                final int slot = value.index();
                final BooleanCode payload = this.fields(List.of(new HirPattern.FieldPattern(0, dynamic.value())),
                        value);
                yield (frame, context) -> variant(frame.get(slot)).tag() == tag
                        && payload.executeBoolean(frame, context);
            }
            default -> throw new UnsupportedFormException(pattern.getClass().getSimpleName(), pattern.span());
        };
        this.depth--;
        // the parts are compiled all the same, because what is wrong in them is wrong here too
        return value.carrier() == null ? NEVER : code;
    }

    /**
     * Compiles a name, with the pattern its value must match.
     *
     * @param binding pattern
     * @param value slot of the tested value
     * @return code that tests and binds
     */
    @NotNull
    private BooleanCode binding(@NotNull final HirPattern.Binding binding, @NotNull final Slots.Slot value) {
        final BooleanCode inner = binding.pattern() == null ? ALWAYS : this.test(binding.pattern(), value);
        final int source = value.index();
        final int target = this.slots.find(binding.local()).index();
        if (value.carrier() == null || target < 0) {
            return NEVER;
        }
        return switch (value.carrier()) {
            case LONG, BOOLEAN -> (frame, context) -> {
                if (!inner.executeBoolean(frame, context)) {
                    return false;
                }
                frame.setLong(target, frame.getLong(source));
                return true;
            };
            case DOUBLE -> (frame, context) -> {
                if (!inner.executeBoolean(frame, context)) {
                    return false;
                }
                frame.setDouble(target, frame.getDouble(source));
                return true;
            };
            case OBJECT -> (frame, context) -> {
                if (!inner.executeBoolean(frame, context)) {
                    return false;
                }
                frame.set(target, frame.get(source));
                return true;
            };
        };
    }

    /**
     * Compiles the comparison with a constant, as the operator {@code ==} compares.
     *
     * @param value slot of the tested value
     * @param expected constant as a composite holds it
     * @return code that compares
     */
    @NotNull
    private static BooleanCode equality(@NotNull final Slots.Slot value, @NotNull final Object expected) {
        final int slot = value.index();
        return switch (value.carrier()) {
            case null -> NEVER;
            case LONG -> {
                final long number = (Long) expected;
                yield (frame, _) -> frame.getLong(slot) == number;
            }
            case DOUBLE -> {
                final double number = (Double) expected;
                yield (frame, _) -> Floats.equal(frame.getDouble(slot), number);
            }
            case BOOLEAN -> {
                final boolean truth = (Boolean) expected;
                yield (frame, _) -> frame.getLong(slot) != 0L == truth;
            }
            case OBJECT -> (frame, context) -> Values.equal(context, frame.get(slot), expected);
        };
    }

    /**
     * Compiles a range of integers or characters.
     *
     * @param range pattern
     * @param value slot of the tested value
     * @return code that compares with both ends
     */
    @NotNull
    private BooleanCode range(@NotNull final HirPattern.Range range, @NotNull final Slots.Slot value) {
        final IntegerKind kind = Loops.rangeKind(range.type());
        final long start = this.bound(range, range.start());
        final long end = this.bound(range, range.end());
        final int greatest = range.inclusive() ? 0 : -1;
        final int slot = value.index();
        return (frame, _) -> {
            final long tested = frame.getLong(slot);
            return Integers.compare(kind, start, tested) <= 0 && Integers.compare(kind, tested, end) <= greatest;
        };
    }

    /**
     * Evaluates one end of a range.
     *
     * @param range pattern
     * @param end literal or constant of the same type
     * @return the end
     * @throws IllegalArgumentException if the end is something else
     */
    private long bound(@NotNull final HirPattern.Range range, @NotNull final HirPattern end) {
        if (!end.type().equals(range.type())) {
            throw new IllegalArgumentException("a range of " + range.type().name() + " ends with "
                    + end.type().name());
        }
        return switch (end) {
            case final HirPattern.Literal literal -> (Long) this.expressions.constant(literal);
            case final HirPattern.Constant constant -> (Long) this.expressions.constant(constant.value());
            default -> throw new IllegalArgumentException("the end of a range is no constant");
        };
    }

    /**
     * Compiles a tuple.
     *
     * @param tuple pattern
     * @param value slot of the tested value
     * @return code that tests every element
     * @throws IllegalArgumentException if the type has another number of elements
     */
    @NotNull
    private BooleanCode tuple(@NotNull final HirPattern.Tuple tuple, @NotNull final Slots.Slot value) {
        final CheckType type = tuple.type();
        if (type.form() != CheckType.Form.TUPLE || type.arguments().size() != tuple.elements().size()) {
            throw new IllegalArgumentException("a pattern of " + tuple.elements().size()
                    + " elements does not fit " + type.name());
        }
        final List<HirPattern.FieldPattern> fields = new ArrayList<>(tuple.elements().size());
        for (final HirPattern element : tuple.elements()) {
            fields.add(new HirPattern.FieldPattern(fields.size(), element));
        }
        return this.fields(fields, value);
    }

    /**
     * Compiles {@code Some} and {@code None}.
     *
     * @param optional pattern
     * @param value slot of the tested value
     * @return code that tests the form and the content
     */
    @NotNull
    private BooleanCode optional(@NotNull final HirPattern.OptionalOf optional, @NotNull final Slots.Slot value) {
        requireForm(optional, CheckType.Form.OPTIONAL);
        final int slot = value.index();
        if (optional.value() == null) {
            return (frame, _) -> variant(frame.get(slot)).isNone();
        }
        final BooleanCode content = this.fields(List.of(new HirPattern.FieldPattern(0, optional.value())), value);
        return (frame, context) -> variant(frame.get(slot)).isSome() && content.executeBoolean(frame, context);
    }

    /**
     * Compiles {@code Ok} and {@code Err}.
     *
     * @param result pattern
     * @param value slot of the tested value
     * @return code that tests the form and the content
     */
    @NotNull
    private BooleanCode result(@NotNull final HirPattern.ResultOf result, @NotNull final Slots.Slot value) {
        requireForm(result, CheckType.Form.RESULT);
        final int slot = value.index();
        final boolean ok = result.ok();
        final BooleanCode content = this.fields(List.of(new HirPattern.FieldPattern(0, result.value())), value);
        return (frame, context) -> variant(frame.get(slot)).isOk() == ok && content.executeBoolean(frame, context);
    }

    /**
     * Requires the form of the type a pattern belongs to.
     *
     * @param pattern pattern
     * @param form required form
     * @throws IllegalArgumentException if the type has another form
     */
    private static void requireForm(@NotNull final HirPattern pattern, @NotNull final CheckType.Form form) {
        if (pattern.type().form() != form) {
            throw new IllegalArgumentException("a pattern does not fit the type " + pattern.type().name());
        }
    }

    /**
     * Compiles the tests of some fields of a composite.
     *
     * @param patterns patterns with the numbers of their fields
     * @param value slot of the composite
     * @return code that tests the fields in order until one does not match
     */
    @NotNull
    private BooleanCode fields(@NotNull final List<HirPattern.FieldPattern> patterns,
                               @NotNull final Slots.Slot value) {
        final List<Part> parts = new ArrayList<>(patterns.size());
        boolean possible = true;
        for (final HirPattern.FieldPattern field : patterns) {
            final HirPattern pattern = field.pattern();
            if (pattern instanceof HirPattern.Wildcard) {
                continue;
            }
            final Carrier carrier = carrier(pattern);
            final Slots.Slot slot = carrier == null ? new Slots.Slot(null, -1) : this.slots.temporary(carrier);
            final BooleanCode test = this.test(pattern, slot);
            possible &= test != NEVER;
            parts.add(new Part(field.index(), slot, test));
        }
        if (!possible) {
            return NEVER;
        }
        if (parts.isEmpty()) {
            return ALWAYS;
        }
        final Part[] tests = parts.toArray(Part[]::new);
        final int slot = value.index();
        return (frame, context) -> {
            final XiniVariant composite = variant(frame.get(slot));
            for (final Part part : tests) {
                part.slot.store(frame, composite.field(part.index));
                if (!part.test.executeBoolean(frame, context)) {
                    return false;
                }
            }
            return true;
        };
    }

    /**
     * Compiles alternatives.
     *
     * @param or pattern
     * @param value slot of the tested value
     * @return code that holds with the first alternative that matches
     */
    @NotNull
    private BooleanCode alternatives(@NotNull final HirPattern.Or or, @NotNull final Slots.Slot value) {
        final BooleanCode[] tests = new BooleanCode[or.alternatives().size()];
        for (int index = 0; index < tests.length; index++) {
            tests[index] = this.test(or.alternatives().get(index), value);
        }
        return (frame, context) -> {
            for (final BooleanCode test : tests) {
                if (test.executeBoolean(frame, context)) {
                    return true;
                }
            }
            return false;
        };
    }

    /**
     * Finds how the values a pattern looks at are held.
     *
     * @param pattern pattern
     * @return the carrier, or {@code null} if no such value exists
     */
    @Nullable
    private static Carrier carrier(@NotNull final HirPattern pattern) {
        if (pattern.type().hasError()) {
            throw Expressions.erroneous();
        }
        return pattern.type().form() == CheckType.Form.NEVER ? null : Carrier.of(pattern.type());
    }

    /**
     * Reads the composite a pattern takes apart.
     *
     * @param value tested value
     * @return the composite
     * @throws IllegalStateException if the value is no composite
     */
    @NotNull
    private static XiniVariant variant(@Nullable final Object value) {
        if (value instanceof final XiniVariant variant) {
            return variant;
        }
        throw new IllegalStateException("a pattern met a value of another form");
    }

    /**
     * Test of one field.
     *
     * @param index number of the field
     * @param slot slot the field is copied to
     * @param test test of that slot
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Part(int index, @NotNull Slots.Slot slot, @NotNull BooleanCode test) {
    }
}
