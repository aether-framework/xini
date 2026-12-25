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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.code.LongCode;
import de.splatgames.aether.nodes.runtime.code.ObjectCode;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.Charges;
import de.splatgames.aether.xini.runtime.value.Values;
import de.splatgames.aether.xini.runtime.value.VariantTypes;
import de.splatgames.aether.xini.runtime.value.XiniList;
import de.splatgames.aether.xini.runtime.value.XiniMap;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Compiles the expressions that build composite values, take them apart, or ask whether one has a value.
 *
 * <p>Operands are evaluated from left to right. Then the new object is charged, and then it is built, so a limit ends
 * the evaluation before the memory is taken. Composites hold their parts boxed; the code here works on boxed values,
 * and the caller takes a number or a truth value out of the box.
 *
 * <p>A failing operation is located at its node. The location is added around the operation alone, because an operand
 * may fail in a function whose own location must stay.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Composites {

    /**
     * Greatest length of the text of an error value in a message, in UTF-16 units.
     */
    private static final int MAX_ERROR_TEXT = 1_024;

    /**
     * Compiler of the unit.
     */
    @NotNull
    private final Expressions expressions;

    /**
     * Supplier of layouts and names.
     */
    @NotNull
    private final CompileSource source;

    /**
     * What a failing {@code ?} of a computed value reports, or {@code null} where none can stand.
     */
    @Nullable
    private final String subject;

    /**
     * Creates the part of a compiler that handles composites.
     *
     * @param expressions compiler of the unit
     * @param source supplier of layouts and names
     * @param subject what a failing {@code ?} of a computed value reports, or {@code null} for a function or closure
     */
    Composites(@NotNull final Expressions expressions, @NotNull final CompileSource source,
               @Nullable final String subject) {
        this.expressions = expressions;
        this.source = source;
        this.subject = subject;
    }

    /**
     * Compiles a list.
     *
     * @param node list expression
     * @return code of the list
     */
    @NotNull
    ObjectCode list(@NotNull final HirExpr.ListOf node) {
        final CheckType element = argument(node.type(), CheckType.Form.LIST, 0);
        final Operands elements = new Operands(this.expressions, node.elements().size());
        node.elements().forEach(operand -> elements.add(operand, element));
        final Span span = node.span();
        return (frame, context) -> {
            final List<Object> values = elements.evaluate(frame, context);
            try {
                return XiniList.of(context, maxLength(frame), values);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        };
    }

    /**
     * Compiles a map. Each key is evaluated before its value.
     *
     * @param node map expression
     * @return code of the map
     */
    @NotNull
    ObjectCode map(@NotNull final HirExpr.MapOf node) {
        final CheckType key = argument(node.type(), CheckType.Form.MAP, 0);
        final CheckType value = argument(node.type(), CheckType.Form.MAP, 1);
        final Operands entries = new Operands(this.expressions, 2 * node.entries().size());
        node.entries().forEach(entry -> {
            entries.add(entry.key(), key);
            entries.add(entry.value(), value);
        });
        final Span span = node.span();
        return (frame, context) -> {
            final List<Object> written = entries.evaluate(frame, context);
            final int size = written.size() / 2;
            final List<Object> keys = new ArrayList<>(size);
            final List<Object> values = new ArrayList<>(size);
            for (int index = 0; index < size; index++) {
                keys.add(written.get(2 * index));
                values.add(written.get(2 * index + 1));
                Charges.key(context, keys.getLast());
            }
            try {
                return XiniMap.of(context, maxLength(frame), keys, values);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        };
    }

    /**
     * Compiles a tuple.
     *
     * @param node tuple expression
     * @return code of the tuple
     */
    @NotNull
    ObjectCode tuple(@NotNull final HirExpr.TupleOf node) {
        if (node.type().form() != CheckType.Form.TUPLE
                || node.type().arguments().size() != node.elements().size()) {
            throw unfit(node.type());
        }
        final Operands elements = new Operands(this.expressions, node.elements().size());
        for (int index = 0; index < node.elements().size(); index++) {
            elements.add(node.elements().get(index), node.type().arguments().get(index));
        }
        return (frame, context) -> XiniVariant.tuple(context, elements.evaluate(frame, context));
    }

    /**
     * Compiles {@code Some} and {@code None}.
     *
     * @param node optional expression
     * @return code of the optional value
     */
    @NotNull
    ObjectCode optional(@NotNull final HirExpr.OptionalOf node) {
        final CheckType content = argument(node.type(), CheckType.Form.OPTIONAL, 0);
        if (node.value() == null) {
            return (_, _) -> XiniVariant.none();
        }
        final Operands value = new Operands(this.expressions, 1);
        value.add(node.value(), content);
        return (frame, context) -> XiniVariant.some(context, value.first(frame, context));
    }

    /**
     * Compiles {@code Ok} and {@code Err}.
     *
     * @param node result expression
     * @return code of the result
     */
    @NotNull
    ObjectCode result(@NotNull final HirExpr.ResultOf node) {
        final Operands value = new Operands(this.expressions, 1);
        value.add(node.value(), argument(node.type(), CheckType.Form.RESULT, node.ok() ? 0 : 1));
        return node.ok() ? (frame, context) -> XiniVariant.ok(context, value.first(frame, context))
                : (frame, context) -> XiniVariant.err(context, value.first(frame, context));
    }

    /**
     * Compiles a struct. Its fields are evaluated in the order they are written in, then the base that supplies the
     * others.
     *
     * @param node struct expression
     * @return code of the struct
     */
    @NotNull
    ObjectCode struct(@NotNull final HirExpr.StructOf node) {
        final XiniType type = this.declaredType(node.type());
        final Operands fields = new Operands(this.expressions, node.fields().size() + 1);
        final int[] targets = this.targets(node.fields(), node.type(), null, fields);
        if (node.base() == null) {
            requireAll(targets, node.type());
            return (frame, context) -> XiniVariant.struct(context, type,
                    place(targets, fields.evaluate(frame, context), new Object[targets.length]));
        }
        fields.add(node.base(), node.type());
        return (frame, context) -> {
            final List<Object> values = fields.evaluate(frame, context);
            final Object[] placed = ((XiniVariant) values.getLast()).fields().toArray();
            return XiniVariant.struct(context, type, place(targets, values, placed));
        };
    }

    /**
     * Compiles a variant of an enum. Its fields are evaluated in the order they are written in.
     *
     * @param node variant expression
     * @return code of the variant
     */
    @NotNull
    ObjectCode variant(@NotNull final HirExpr.VariantOf node) {
        final XiniType type = this.declaredType(node.type());
        final int tag = node.variant();
        final String name = this.variantName(node.declaration(), tag);
        final Operands fields = new Operands(this.expressions, node.fields().size());
        final int[] targets = this.targets(node.fields(), node.type(), name, fields);
        requireAll(targets, node.type());
        return (frame, context) -> XiniVariant.variant(context, type, tag, name,
                place(targets, fields.evaluate(frame, context), new Object[targets.length]));
    }

    /**
     * Compiles a string with embedded expressions.
     *
     * <p>Each part is evaluated and turned into its text before the next one. The string is built only after its length
     * was charged.
     *
     * @param node string expression
     * @return code of the string
     * @throws IllegalArgumentException if a part has a type without a text
     */
    @NotNull
    ObjectCode interpolation(@NotNull final HirExpr.Interpolation node) {
        final int count = node.parts().size();
        final Operands parts = new Operands(this.expressions, count);
        final XiniType[] types = new XiniType[count];
        for (int index = 0; index < count; index++) {
            final HirExpr part = node.parts().get(index);
            if (!Expressions.isNever(part)) {
                if (!isDisplayable(part.type())) {
                    throw new IllegalArgumentException("a value of the type " + part.type().name() + " has no text");
                }
                types[index] = part.type().atom();
            }
            parts.add(part, null);
        }
        final Span span = node.span();
        return (frame, context) -> {
            final String[] texts = new String[count];
            long length = 0L;
            for (int index = 0; index < count; index++) {
                texts[index] = Values.text(types[index], parts.evaluate(index, frame, context));
                length += texts[index].length();
            }
            return join(context, maxLength(frame), texts, length, span);
        };
    }

    /**
     * Charges and builds a string.
     *
     * @param context active execution context
     * @param maxLength greatest length of a string
     * @param texts texts in order
     * @param length sum of their lengths
     * @param span location of the string
     * @return the joined text
     */
    @NotNull
    private static String join(@NotNull final ExecutionContext context, final int maxLength,
                               @NotNull final String[] texts, final long length, @NotNull final Span span) {
        try {
            Charges.string(context, length, maxLength);
        } catch (final XiniTrap trap) {
            throw trap.at(span);
        }
        final StringBuilder joined = new StringBuilder(Math.toIntExact(length));
        for (final String text : texts) {
            joined.append(text);
        }
        return joined.toString();
    }

    /**
     * Compiles the access to a field of a tuple or a struct.
     *
     * @param node field expression
     * @return code of the boxed field
     */
    @NotNull
    ObjectCode field(@NotNull final HirExpr.Field node) {
        final int index = node.index();
        this.requireMember(node.receiver().type(), index, node.type());
        final ObjectCode receiver = this.expressions.asObject(node.receiver());
        return (frame, context) -> ((XiniVariant) receiver.execute(frame, context)).field(index);
    }

    /**
     * Compiles the access to an element of a list or a map.
     *
     * @param node index expression
     * @return code of the boxed element
     */
    @NotNull
    ObjectCode index(@NotNull final HirExpr.Index node) {
        final CheckType type = node.receiver().type();
        final Span span = node.span();
        final ObjectCode receiver = this.expressions.asObject(node.receiver());
        if (type.form() == CheckType.Form.LIST) {
            final LongCode position = this.expressions.asLong(node.index());
            return (frame, context) -> {
                final XiniList list = (XiniList) receiver.execute(frame, context);
                final long index = position.executeLong(frame, context);
                try {
                    return list.at(context, index);
                } catch (final XiniTrap trap) {
                    throw trap.at(span);
                }
            };
        }
        final CheckType keyType = argument(type, CheckType.Form.MAP, 0);
        final Operands key = new Operands(this.expressions, 1);
        key.add(node.index(), keyType);
        final XiniType shown = shownKey(type);
        return (frame, context) -> {
            final XiniMap map = (XiniMap) receiver.execute(frame, context);
            final Object wanted = key.first(frame, context);
            Charges.key(context, wanted);
            try {
                return map.at(context, wanted, shown);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        };
    }

    /**
     * Compiles {@code ??}, whose right side is evaluated only if the left one has no value.
     *
     * @param node expression
     * @return code of the boxed value
     */
    @NotNull
    ObjectCode coalesce(@NotNull final HirExpr.Coalesce node) {
        final CheckType type = node.left().type();
        final CheckType content = content(type);
        final ObjectCode left = this.expressions.asObject(node.left());
        final boolean whole = node.type().equals(type);
        if (!whole && !node.type().equals(content)) {
            throw unfit(type);
        }
        final Operands right = new Operands(this.expressions, 1);
        right.add(node.right(), node.type());
        return (frame, context) -> {
            final XiniVariant value = (XiniVariant) left.execute(frame, context);
            if (value.isNone() || value.isErr()) {
                return right.first(frame, context);
            }
            return whole ? value : value.field(0);
        };
    }

    /**
     * Compiles {@code ?}.
     *
     * <p>Without a value the operation leaves the unit with the operand itself, or ends the evaluation of a computed
     * value. A check returns its {@code Err} as a function does.
     *
     * @param node expression
     * @return code of the boxed value
     * @throws IllegalArgumentException if the operand has no such value or its error cannot leave the body here
     */
    @NotNull
    ObjectCode attempt(@NotNull final HirExpr.Try node) {
        final CheckType type = node.operand().type();
        final CheckType content = content(type);
        if (!node.type().equals(content)) {
            throw unfit(type);
        }
        final ObjectCode operand = this.expressions.asObject(node.operand());
        final boolean optional = type.form() == CheckType.Form.OPTIONAL;
        if (node.mode() == HirExpr.Try.Mode.TRAP) {
            if (optional || this.subject == null) {
                throw new IllegalArgumentException("an error cannot end the evaluation here");
            }
            final String failing = this.subject;
            final CheckType error = type.arguments().get(1);
            final Span span = node.span();
            return (frame, context) -> {
                final XiniVariant value = (XiniVariant) operand.execute(frame, context);
                if (value.isErr()) {
                    throw unhandled(context, failing, error, value.field(0)).at(span);
                }
                return value.field(0);
            };
        }
        if (node.mode() == HirExpr.Try.Mode.YIELD_NONE && !optional) {
            throw unfit(type);
        }
        this.expressions.recordFailure(type);
        return (frame, context) -> {
            final XiniVariant value = (XiniVariant) operand.execute(frame, context);
            if (value.isNone() || value.isErr()) {
                frame.returnValue(value);
                throw ReturnJump.INSTANCE;
            }
            return value.field(0);
        };
    }

    /**
     * Asks for the name of a variant.
     *
     * @param declaration enum
     * @param variant number of the variant in its declaration
     * @return the name
     */
    @NotNull
    String variantName(@NotNull final XiniSymbol.Item declaration, final int variant) {
        return this.source.variantName(declaration, variant);
    }

    /**
     * Requires that a declared type has a field, as far as its layout is known.
     *
     * @param type declared type
     * @param variant name of the variant, or {@code null} for a struct
     * @param index number of the field
     * @throws IllegalArgumentException if the layout has no such field
     */
    void requireField(@NotNull final CheckType type, @Nullable final String variant, final int index) {
        final XiniType declared = this.declaredType(type);
        final VariantTypes.Layout layout = this.source.variants(type).layout(declared,
                variant == null ? declared.name() : variant);
        if (index < 0 || layout != null && index >= layout.fieldTypes().size()) {
            throw unfit(type);
        }
    }

    /**
     * Requires that a tuple or a struct has a field, as far as its layout is known.
     *
     * @param type type of the value
     * @param index number of the field
     * @param field type the field must have, which only a tuple can confirm
     * @throws IllegalArgumentException if the value has no such field
     */
    void requireMember(@NotNull final CheckType type, final int index, @NotNull final CheckType field) {
        if (type.form() != CheckType.Form.TUPLE) {
            this.requireField(type, null, index);
        } else if (index < 0 || index >= type.arguments().size() || !type.arguments().get(index).equals(field)) {
            throw unfit(type);
        }
    }

    /**
     * Converts the type of a struct or an enum.
     *
     * @param type type of the node
     * @return the type its values carry
     * @throws IllegalArgumentException if the type is not declared
     */
    @NotNull
    private XiniType declaredType(@NotNull final CheckType type) {
        final XiniType declared = type.form() == CheckType.Form.ATOM && type.isDeclared() ? type.toKeyType() : null;
        if (declared == null) {
            throw unfit(type);
        }
        return declared;
    }

    /**
     * Compiles the written fields of a struct or a variant.
     *
     * @param fields fields in source order
     * @param type declared type
     * @param variant name of the variant, or {@code null} for a struct
     * @param operands receives the code of the fields
     * @return number of each field in its declaration, in source order
     * @throws IllegalArgumentException if a field does not exist or is written twice
     */
    private int @NotNull [] targets(@NotNull final List<HirExpr.FieldValue> fields, @NotNull final CheckType type,
                                    @Nullable final String variant, @NotNull final Operands operands) {
        final int[] targets = new int[fields.size()];
        for (int index = 0; index < targets.length; index++) {
            final HirExpr.FieldValue field = fields.get(index);
            this.requireField(type, variant, field.index());
            targets[index] = field.index();
            operands.add(field.value(), null);
        }
        if (Arrays.stream(targets).distinct().count() != targets.length) {
            throw unfit(type);
        }
        return targets;
    }

    /**
     * Requires that the written fields are all fields there are.
     *
     * @param targets distinct numbers of the written fields
     * @param type declared type
     * @throws IllegalArgumentException if the numbers leave a gap
     */
    private static void requireAll(@NotNull final int[] targets, @NotNull final CheckType type) {
        if (Arrays.stream(targets).anyMatch(target -> target >= targets.length)) {
            throw unfit(type);
        }
    }

    /**
     * Puts evaluated fields where their declaration has them.
     *
     * @param targets number of each field, in source order
     * @param values values in source order, perhaps followed by a base
     * @param fields fields in declaration order, which receives the values
     * @return the fields
     */
    @NotNull
    private static List<Object> place(@NotNull final int[] targets, @NotNull final List<Object> values,
                                      @NotNull final Object[] fields) {
        for (int index = 0; index < targets.length; index++) {
            fields[targets[index]] = values.get(index);
        }
        return Arrays.asList(fields);
    }

    /**
     * Returns the type of the value an optional or a result may have.
     *
     * @param type optional or result type
     * @return type of its value
     * @throws IllegalArgumentException if the type is neither
     */
    @NotNull
    private static CheckType content(@NotNull final CheckType type) {
        return type.form() == CheckType.Form.RESULT ? type.arguments().getFirst()
                : argument(type, CheckType.Form.OPTIONAL, 0);
    }

    /**
     * Returns an argument of a type that must have a certain form.
     *
     * @param type type
     * @param form required form
     * @param index number of the argument
     * @return the argument
     * @throws IllegalArgumentException if the type has another form
     */
    @NotNull
    static CheckType argument(@NotNull final CheckType type, @NotNull final CheckType.Form form,
                              final int index) {
        if (type.form() != form) {
            throw unfit(type);
        }
        return type.arguments().get(index);
    }

    /**
     * Returns the type that says how a trap shows a missing key.
     *
     * @param type map type
     * @return type of its keys
     * @throws IllegalArgumentException if the type is no map or a key of the type has no text
     */
    @NotNull
    static XiniType shownKey(@NotNull final CheckType type) {
        final XiniType shown = argument(type, CheckType.Form.MAP, 0).toKeyType();
        if (shown == null) {
            throw unfit(type);
        }
        return shown;
    }

    /**
     * Creates the trap of a computed value that ends with an error.
     *
     * @param context active execution context
     * @param subject computed value
     * @param type type of the error
     * @param error error as a composite holds it
     * @return the trap, without a location
     */
    @NotNull
    private static XiniTrap unhandled(@NotNull final ExecutionContext context, @NotNull final String subject,
                                      @NotNull final CheckType type, @NotNull final Object error) {
        return XiniTrap.of(context, XiniRuntimeCodes.UNHANDLED_ERROR, Arg.text("path", subject),
                Arg.text("error", text(type, error)));
    }

    /**
     * Writes an error for a message.
     *
     * @param type type of the error
     * @param error error as a composite holds it
     * @return its text, cut at {@link #MAX_ERROR_TEXT}, or the name of the type if it has none
     */
    @NotNull
    static String text(@NotNull final CheckType type, @NotNull final Object error) {
        if (!isDisplayable(type)) {
            return type.name();
        }
        final String shown = Values.text(Objects.requireNonNull(type.atom(), "atom"), error);
        if (shown.length() <= MAX_ERROR_TEXT) {
            return shown;
        }
        final boolean split = Character.isHighSurrogate(shown.charAt(MAX_ERROR_TEXT - 1));
        return shown.substring(0, split ? MAX_ERROR_TEXT - 1 : MAX_ERROR_TEXT);
    }

    /**
     * Reports whether the values of a type have a text.
     *
     * @param type resolved type
     * @return {@code true} for every scalar and quantity type, {@code false} for composites, structs and enums
     */
    private static boolean isDisplayable(@NotNull final CheckType type) {
        return type.form() == CheckType.Form.ATOM && !type.isDeclared();
    }

    /**
     * Reads the greatest length of a value the environment allows.
     *
     * @param frame frame of the body
     * @return greatest number of elements
     */
    static int maxLength(@NotNull final Frame frame) {
        return Run.of(frame).environment().maxLength();
    }

    /**
     * Creates the exception for a node that does not fit its type.
     *
     * @param type type of the composite
     * @return the exception
     */
    @NotNull
    static IllegalArgumentException unfit(@NotNull final CheckType type) {
        return new IllegalArgumentException("an expression does not fit the type " + type.name());
    }
}
