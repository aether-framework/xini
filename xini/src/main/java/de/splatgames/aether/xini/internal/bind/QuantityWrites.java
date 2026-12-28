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

package de.splatgames.aether.xini.internal.bind;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.exception.XiniWriteException;
import de.splatgames.aether.xini.internal.access.Exceptions;
import de.splatgames.aether.xini.internal.failure.Bounded;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.failure.WriteFailures;
import de.splatgames.aether.xini.internal.quantity.QuantityRecord;
import de.splatgames.aether.xini.internal.read.EntryRead;
import de.splatgames.aether.xini.internal.read.JavaValueConversion;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.diagnostic.XiniWriteCodes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Converts a Java carrier for one key, turning registered quantity records into quantities of the key's type.
 *
 * <p>A record registered with {@link XiniLoader.Builder#quantity(String, Class)}, and the carrier that
 * {@link de.splatgames.aether.xini.bind.XiniCodecs#quantityOf(String, Class)} writes, name a quantity type but not
 * its declaration. At each position, the root, a list element or a map value, the type is taken from, in this order:
 * the type the key declares there, without its optional flag, if it is a quantity type of that name; else the type of
 * the key's current value there, by the same test; else the first declared type of that name, as
 * {@link XiniSnapshot#findQuantityType(String)} finds it. If none exists, a present key is refused with
 * {@code XINI4001} and a new one with {@code XINI4012}. A count outside the base type of the chosen type is
 * {@code XINI5002}. Everything else is left to the edit planner, which refuses a quantity of another type than the
 * key's with {@code XINI4001}, also when a reload changed the key's type in between.
 *
 * <p>No failure names an amount: messages carry paths and type names only.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class QuantityWrites {

    /**
     * Prevents construction of the static helper.
     *
     * @throws AssertionError always
     */
    private QuantityWrites() {
        throw new AssertionError("no instances");
    }

    /**
     * Converts one Java carrier for one key of one state.
     *
     * @param state state whose types, registrations and current values decide
     * @param path absolute key path
     * @param value Java carrier
     * @param into explicit insertion file, or {@code null}
     * @param maxNodes node budget of the conversion
     * @return immutable model value
     * @throws NullPointerException if {@code state}, {@code path} or {@code value} is {@code null}
     * @throws XiniTypeException with {@code XINI4001} or {@code XINI5002} for a record that cannot be written
     * @throws XiniWriteException with {@code XINI4012} for a new key of a type no file declares
     * @throws IllegalArgumentException if the carrier is not supported, an unregistered record included
     */
    @NotNull
    public static XiniValue convert(@NotNull final PublishedState state, @NotNull final XiniPath path,
                             @NotNull final Object value, @Nullable final XiniFileImage into, final int maxNodes) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(value, "value");
        try {
            return containsRecord(value) ? convertRecords(state, path, value, into, maxNodes)
                    : JavaValueConversion.convert(value, maxNodes);
        } catch (final IllegalArgumentException refused) {
            // The value model refuses such text for every file; report it like other values no charset can hold.
            final String message = refused.getMessage();
            if (message != null && message.contains("unpaired surrogate")) {
                throw unencodable(state, path, into);
            }
            throw refused;
        }
    }

    /**
     * Converts a carrier that holds a registered quantity record.
     *
     * @param state state whose types, registrations and current values decide
     * @param path absolute key path
     * @param value Java carrier
     * @param into explicit insertion file, or {@code null}
     * @param maxNodes node budget of the conversion
     * @return immutable model value
     */
    @NotNull
    private static XiniValue convertRecords(@NotNull final PublishedState state, @NotNull final XiniPath path,
                                            @NotNull final Object value, @Nullable final XiniFileImage into,
                                            final int maxNodes) {
        final EntryRead read = state.read(path);
        final XiniType live = read.kind() == EntryRead.Kind.VALUE ? revealed(read.value()).type() : null;
        return JavaValueConversion.convert(value, maxNodes, read.declaredType(), live,
                (record, declaredHere, liveHere) -> quantity(state, path, read, into, record, declaredHere, liveHere));
    }

    /**
     * Converts one Java carrier for a parameter of a function.
     *
     * <p>A registered quantity record becomes a quantity of the parameter's type, or of the first declared type of the
     * record's name; no key is involved.
     *
     * @param state state whose registrations and declared types decide
     * @param value Java carrier
     * @param declared type of the parameter
     * @param maxNodes node budget of the conversion
     * @return immutable model value
     * @throws NullPointerException if {@code state}, {@code value} or {@code declared} is {@code null}, or a list
     *                              element is
     * @throws IllegalArgumentException if the carrier is not supported, or a record names a quantity type no file
     *                                  declares or holds a count the type cannot hold
     */
    @NotNull
    public static XiniValue argument(@NotNull final PublishedState state, @NotNull final Object value,
                              @NotNull final XiniType declared, final int maxNodes) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(declared, "declared");
        return JavaValueConversion.convert(value, maxNodes, declared, null,
                (record, declaredHere, liveHere) -> {
                    final QuantityRecord.Carrier carrier;
                    if (record instanceof final QuantityRecord.Carrier given) {
                        carrier = given;
                    } else {
                        final QuantityRecord<?> registered = state.quantityRecords().find(record.getClass());
                        if (registered == null) {
                            return null;
                        }
                        carrier = carry(registered, record);
                    }
                    XiniType type = named(declaredHere, carrier.typeName());
                    if (type == null) {
                        type = state.declaredQuantities().find(carrier.typeName());
                    }
                    if (type == null) {
                        throw new IllegalArgumentException("no loaded file declares the quantity type");
                    }
                    return XiniValue.of(XiniQuantity.of(type, carrier.count()));
                });
    }

    /**
     * Tells cheaply whether a carrier may hold a record, so that plain values skip the key lookup.
     *
     * @param value Java carrier
     * @return {@code true} for a record and for any list or map
     */
    private static boolean containsRecord(@NotNull final Object value) {
        return value instanceof List<?> || value instanceof Map<?, ?>
                || (value instanceof Record && !(value instanceof XiniValue));
    }

    /**
     * Resolves one record at one position of a key.
     *
     * @param state captured state
     * @param path absolute key path
     * @param read classified read of the key
     * @param into explicit insertion file, or {@code null}
     * @param value record or carrier
     * @param declared type the key declares at the position, or {@code null}
     * @param live type of the key's current value at the position, or {@code null}
     * @return quantity value, or {@code null} if the record is not registered
     */
    @Nullable
    private static XiniValue quantity(@NotNull final PublishedState state, @NotNull final XiniPath path,
                                      @NotNull final EntryRead read, @Nullable final XiniFileImage into,
                                      @NotNull final Object value, @Nullable final XiniType declared,
                                      @Nullable final XiniType live) {
        final QuantityRecord.Carrier carrier;
        if (value instanceof final QuantityRecord.Carrier given) {
            carrier = given;
        } else {
            final QuantityRecord<?> record = state.quantityRecords().find(value.getClass());
            if (record == null) {
                return null;
            }
            carrier = carry(record, value);
        }
        final String name = carrier.typeName();
        XiniType type = named(declared, name);
        if (type == null) {
            type = named(live, name);
        }
        if (type == null) {
            type = state.declaredQuantities().find(name);
        }
        if (type == null) {
            if (read.kind() == EntryRead.Kind.ABSENT) {
                throw unnamed(state, path, into, name);
            }
            throw mismatch(state, path, declared != null ? declared : live, name);
        }
        final XiniQuantity quantity;
        try {
            quantity = XiniQuantity.of(type, carrier.count());
        } catch (final IllegalArgumentException outside) {
            final Failure failure = WriteFailures.numericTypeFailure(state, read.entry(), path, type.name(), name);
            throw Exceptions.type(failure, path, type.name(), name);
        }
        return XiniValue.of(quantity);
    }

    /**
     * Reads the carrier of one registered record.
     *
     * @param <T> record class
     * @param record registration of the record's class
     * @param value record of that class
     * @return type name and count
     */
    @NotNull
    private static <T extends Record> QuantityRecord.Carrier carry(@NotNull final QuantityRecord<T> record,
                                                                   @NotNull final Object value) {
        return record.carrier(record.type().cast(value));
    }

    /**
     * Returns a type if it is a quantity type of a name, without its optional flag.
     *
     * @param type candidate type, or {@code null}
     * @param name quantity type name
     * @return the non-optional quantity type, or {@code null}
     */
    @Nullable
    private static XiniType named(@Nullable final XiniType type, @NotNull final String name) {
        if (type == null) {
            return null;
        }
        final XiniType plain = type.nonOptional();
        return plain.kind() == XiniValueKind.QUANTITY && plain.name().equals(name) ? plain : null;
    }

    /**
     * Removes one secret wrapper for type inspection.
     *
     * @param value possibly secret value
     * @return revealed value
     */
    @NotNull
    private static XiniValue revealed(@NotNull final XiniValue value) {
        return SecretPayloads.unmask(value);
    }

    /**
     * Builds {@code XINI4001} for a present key and a quantity type no file declares.
     *
     * @param state captured state
     * @param path absolute key path
     * @param expected type at the position, or {@code null}
     * @param name quantity type name of the record
     * @return type exception
     */
    @NotNull
    private static XiniTypeException mismatch(@NotNull final PublishedState state, @NotNull final XiniPath path,
                                              @Nullable final XiniType expected, @NotNull final String name) {
        final String expectedName = expected == null ? "value" : expected.name();
        final Diagnostic diagnostic = Diagnostic.builder(XiniWriteCodes.TYPE_MISMATCH,
                        XiniWriteCodes.TYPE_MISMATCH.message(
                                Arg.code("path", Bounded.head(path.toString())),
                                Arg.code("expected", Bounded.head(expectedName)),
                                Arg.code("found", Bounded.head(name))))
                .help("no loaded file declares the quantity type `" + Bounded.head(name) + '`')
                .build();
        final Failure failure = Failure.of(DiagnosticList.of(List.of(diagnostic)), state.plan());
        return Exceptions.type(failure, path, expectedName, name);
    }

    /**
     * Builds {@code XINI4006} for text that no charset can encode.
     *
     * @param state captured state
     * @param path absolute key path
     * @param into explicit insertion file, or {@code null}
     * @return write exception without the value
     */
    @NotNull
    private static XiniWriteException unencodable(@NotNull final PublishedState state, @NotNull final XiniPath path,
                                                  @Nullable final XiniFileImage into) {
        final XiniSourceGraph graph = state.evaluator().get(XiniModelQueries.SOURCE_GRAPH, state.snapshot().load());
        final XiniFileImage image = into != null ? into : graph.root().image();
        final Diagnostic diagnostic = Diagnostic.builder(XiniWriteCodes.UNENCODABLE,
                        XiniWriteCodes.UNENCODABLE.message(
                                Arg.code("path", Bounded.head(path.toString())),
                                Arg.code("charset", image == null ? "UTF-8" : image.charset().name())))
                .help("the text holds half of a surrogate pair")
                .build();
        final Failure failure = Failure.of(DiagnosticList.of(List.of(diagnostic)), state.plan());
        return Exceptions.write(failure, path, null);
    }

    /**
     * Builds {@code XINI4012} for a new key and a quantity type no file declares.
     *
     * @param state captured state
     * @param path absolute key path
     * @param into explicit insertion file, or {@code null}
     * @param name quantity type name of the record
     * @return write exception
     */
    @NotNull
    private static XiniWriteException unnamed(@NotNull final PublishedState state, @NotNull final XiniPath path,
                                              @Nullable final XiniFileImage into, @NotNull final String name) {
        final XiniSourceGraph graph = state.evaluator().get(XiniModelQueries.SOURCE_GRAPH, state.snapshot().load());
        final XiniDocument target = into != null ? graph.find(into.resource()) : graph.root();
        final String file = target == null ? "the target file" : target.unit().name();
        final Diagnostic diagnostic = Diagnostic.builder(XiniWriteCodes.QUANTITY_TYPE_UNNAMED,
                        XiniWriteCodes.QUANTITY_TYPE_UNNAMED.message(
                                Arg.code("file", Bounded.tail(file)),
                                Arg.code("type", Bounded.head(name)),
                                Arg.code("path", Bounded.head(path.toString()))))
                .help("declare the quantity type `" + Bounded.head(name) + "` in a loaded file first")
                .build();
        final Failure failure = Failure.of(DiagnosticList.of(List.of(diagnostic)), state.plan());
        return Exceptions.write(failure, path, null);
    }
}
