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

package de.splatgames.aether.xini.internal.call;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.bind.XiniCodecs;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.internal.bind.Encoded;
import de.splatgames.aether.xini.internal.bind.NodeWriter;
import de.splatgames.aether.xini.internal.bind.QuantityWrites;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.Conformance;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Converts a Java record into the struct a function parameter declares.
 *
 * <p>The record is written by its record codec, the same write path {@code set} takes for a composite, and each field
 * the struct declares is taken from the written keys by name, in the struct's field order. A field that is a struct
 * itself converts the same way; every other field converts like any argument and must conform to its declared type.
 * A record whose components do not name exactly the struct's fields is refused.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StructArguments {

    /**
     * Deepest struct nesting one argument may have.
     */
    private static final int MAX_DEPTH = 64;

    /**
     * No instances.
     */
    private StructArguments() {
    }

    /**
     * Returns the struct a parameter type declares.
     *
     * @param table type table of the load
     * @param declared checker type of the parameter
     * @return the struct, or {@code null} if the parameter is no struct
     */
    @Nullable
    static TypeTable.StructType structOf(@NotNull final TypeTable table, @NotNull final CheckType declared) {
        final XiniSymbol.Item declaration = declared.declaration();
        return declaration == null ? null : table.struct(declaration);
    }

    /**
     * Returns the resolver that knows the names of a declared type.
     *
     * <p>A value type carries only the simple name, so an enum constant given as text has to be looked up in the file
     * that declares the enum. Another file may declare a type of the same name.
     *
     * @param table type table of the load
     * @param declared checker type of a parameter or field
     * @param own resolver of the function's file, which serves types without a declaration
     * @return the resolver
     * @since 0.2.0
     */
    @NotNull
    static TypeResolver resolverOf(@NotNull final TypeTable table, @NotNull final CheckType declared,
                                   @NotNull final TypeResolver own) {
        CheckType leaf = declared;
        while (leaf.form() == CheckType.Form.LIST || leaf.form() == CheckType.Form.MAP
                || leaf.form() == CheckType.Form.OPTIONAL) {
            leaf = leaf.arguments().getLast();
        }
        final XiniSymbol.Item declaration = leaf.declaration();
        return declaration == null ? own : table.resolver(declaration.file());
    }

    /**
     * Converts one record into a struct of a declared type.
     *
     * @param state state whose registrations decide the conversion of the fields
     * @param table type table of the load
     * @param resolver type resolver of the function's file
     * @param record the record
     * @param struct the struct the parameter declares
     * @param maxNodes node budget of the conversion of one field
     * @return the struct value
     * @throws IllegalArgumentException if the record does not have the struct's shape or a field does not conform
     * @throws IllegalStateException if the record codec fails
     */
    @NotNull
    static XiniValue convert(@NotNull final PublishedState state, @NotNull final TypeTable table,
                             @NotNull final TypeResolver resolver, @NotNull final Record record,
                             @NotNull final TypeTable.StructType struct, final int maxNodes) {
        return struct(state, table, resolver, encode(record), struct, maxNodes, 0);
    }

    /**
     * Writes a record through its record codec.
     *
     * @param record the record
     * @return the written keys
     * @throws IllegalArgumentException if the codec writes no keys
     */
    @NotNull
    private static Encoded.Keys encode(@NotNull final Record record) {
        final Encoded encoded = write(record);
        if (encoded instanceof final Encoded.Keys keys) {
            return keys;
        }
        throw new IllegalArgumentException("the record codec wrote no keys");
    }

    /**
     * Writes a record of a run-time class through its record codec.
     *
     * @param <T> record class
     * @param record the record
     * @return what the codec wrote
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static <T extends Record> Encoded write(@NotNull final T record) {
        return NodeWriter.encode(XiniCodecs.recordOf((Class<T>) record.getClass()), record);
    }

    /**
     * Builds one struct from written keys.
     *
     * @param state state whose registrations decide the conversion of the fields
     * @param table type table of the load
     * @param resolver type resolver of the function's file
     * @param keys the written keys
     * @param struct the declared struct
     * @param maxNodes node budget of the conversion of one field
     * @param depth nesting depth of this struct
     * @return the struct value
     * @throws IllegalArgumentException if the keys do not have the struct's shape or a field does not conform
     */
    @NotNull
    private static XiniValue struct(@NotNull final PublishedState state, @NotNull final TypeTable table,
                                    @NotNull final TypeResolver resolver, @NotNull final Encoded.Keys keys,
                                    @NotNull final TypeTable.StructType struct, final int maxNodes,
                                    final int depth) {
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException("the record nests too deeply");
        }
        final Map<String, Encoded> written = keys.keys();
        if (written.size() != struct.fields().size()) {
            throw new IllegalArgumentException("the record does not have the struct's fields");
        }
        final List<XiniValue> fields = new ArrayList<>(struct.fields().size());
        for (final TypeTable.Field field : struct.fields()) {
            final Encoded value = written.get(field.name());
            if (value == null) {
                throw new IllegalArgumentException("the record does not have the struct's fields");
            }
            fields.add(field(state, table, resolver, value, field.type(), maxNodes, depth));
        }
        final XiniType type = XiniType.named(struct.symbol().name().text());
        return new XiniValue.Struct(type, type.name(), fields);
    }

    /**
     * Converts one written field.
     *
     * @param state state whose registrations decide the conversion
     * @param table type table of the load
     * @param resolver type resolver of the function's file
     * @param value the written field
     * @param declared checker type of the field
     * @param maxNodes node budget of the conversion
     * @param depth nesting depth of the struct that holds the field
     * @return the field value
     * @throws IllegalArgumentException if the field does not conform to its type
     */
    @NotNull
    private static XiniValue field(@NotNull final PublishedState state, @NotNull final TypeTable table,
                                   @NotNull final TypeResolver resolver, @NotNull final Encoded value,
                                   @NotNull final CheckType declared, final int maxNodes, final int depth) {
        final TypeTable.StructType nested = structOf(table, declared);
        if (nested != null) {
            final Encoded.Keys keys;
            if (value instanceof final Encoded.Keys written) {
                keys = written;
            } else if (((Encoded.Value) value).value() instanceof final Record record
                    && !(record instanceof XiniValue)) {
                keys = encode(record);
            } else {
                return conformed(state, resolverOf(table, declared, resolver), ((Encoded.Value) value).value(),
                        declared, maxNodes);
            }
            return struct(state, table, resolver, keys, nested, maxNodes, depth + 1);
        }
        if (value instanceof Encoded.Keys) {
            throw new IllegalArgumentException("a field that is no struct holds keys");
        }
        return conformed(state, resolverOf(table, declared, resolver), ((Encoded.Value) value).value(), declared,
                maxNodes);
    }

    /**
     * Converts one plain field and conforms it to its type.
     *
     * @param state state whose registrations decide the conversion
     * @param resolver type resolver of the file that declares the field's type
     * @param value the Java value of the field
     * @param declared checker type of the field
     * @param maxNodes node budget of the conversion
     * @return the conformed value
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the field has no key type or does not conform to it
     */
    @NotNull
    private static XiniValue conformed(@NotNull final PublishedState state, @NotNull final TypeResolver resolver,
                                       @NotNull final Object value, @NotNull final CheckType declared,
                                       final int maxNodes) {
        final XiniType type = declared.toKeyType();
        if (type == null) {
            throw new IllegalArgumentException("a field has no value type");
        }
        final XiniValue converted = QuantityWrites.argument(state, Objects.requireNonNull(value, "value"), type,
                maxNodes);
        final Conformance conformance = LiteralClassifier.conform(FunctionCalls.widened(converted, type), type,
                resolver, Cancellation.NONE);
        final XiniValue conformed = conformance.value();
        if (!conformance.conforms() || conformed == null) {
            throw new IllegalArgumentException("a field does not conform to its type");
        }
        return conformed;
    }
}
