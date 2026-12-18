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

package de.splatgames.aether.xini.isolation.wire;

import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.process.isolation.IsolationProtocol;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.ScriptStats;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Implements the versioned worker-response codec with exact schemas and payload-free failures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ResponseCodec implements JsonCodec<WorkerResponse> {

    /**
     * Encodes one validated response in canonical member order.
     *
     * @param value worker response
     * @return immutable response object
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Override
    public JsonValue encode(@NotNull final WorkerResponse value) {
        Objects.requireNonNull(value, "value");
        final List<JsonValue> outcomes = new ArrayList<>(value.outcomes().size());
        for (final WireOutcome outcome : value.outcomes()) {
            outcomes.add(encodeOutcome(outcome));
        }
        final JsonObject.Builder builder = JsonObject.builder()
                .put("version", XiniWire.VERSION)
                .put("outcomes", JsonArray.of(outcomes));
        if (!value.extras().isEmpty()) {
            final List<JsonValue> extras = new ArrayList<>(value.extras().size());
            for (final WireExtra extra : value.extras()) {
                extras.add(JsonObject.builder()
                        .put("key", path(extra.key()))
                        .put("outcome", encodeOutcome(extra.outcome()))
                        .build());
            }
            builder.put("extras", JsonArray.of(extras));
        }
        return builder.build();
    }

    /**
     * Decodes and validates one worker response.
     *
     * @param value candidate response value
     * @return validated immutable response
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws JsonDecodeException if the response violates the wire format
     */
    @NotNull
    @Override
    public WorkerResponse decode(@NotNull final JsonValue value) {
        Objects.requireNonNull(value, "value");
        final JsonObject object = WireReads.object(value);
        final int version = WireReads.structuralInt(object, "version", Integer.MIN_VALUE, Integer.MAX_VALUE);
        if (version != XiniWire.VERSION) {
            throw new JsonDecodeException("the version is not supported").within("version");
        }
        final boolean hasExtras = object.find("extras") != null;
        if (hasExtras) {
            WireReads.exactMembers(object, "version", "outcomes", "extras");
        } else {
            WireReads.exactMembers(object, "version", "outcomes");
        }
        final JsonArray encoded = WireReads.array(object, "outcomes", ExecutionRequest.MAX_TARGETS);
        if (encoded.isEmpty()) {
            throw new JsonDecodeException("the response has no outcomes").within("outcomes");
        }
        final List<WireOutcome> outcomes = new ArrayList<>(encoded.size());
        for (int index = 0; index < encoded.size(); index++) {
            try {
                outcomes.add(decodeOutcome(encoded.get(index)));
            } catch (final JsonDecodeException failure) {
                throw failure.within(Integer.toString(index)).within("outcomes");
            }
        }
        final List<WireExtra> extras = hasExtras ? decodeExtras(WireReads.array(object, "extras",
                ExecutionRequest.MAX_TARGETS)) : List.of();
        try {
            return WorkerResponse.of(outcomes, extras);
        } catch (final IllegalArgumentException failure) {
            throw new JsonDecodeException("the extras name one key twice").within("extras");
        }
    }

    /**
     * Decodes the extras of a response.
     *
     * @param encoded extra objects
     * @return validated extras in transport order
     * @throws JsonDecodeException if an extra is malformed or carries another outcome than a value or nothing
     */
    @NotNull
    private static List<WireExtra> decodeExtras(@NotNull final JsonArray encoded) {
        final List<WireExtra> extras = new ArrayList<>(encoded.size());
        for (int index = 0; index < encoded.size(); index++) {
            try {
                final JsonObject object = WireReads.object(encoded.get(index));
                WireReads.exactMembers(object, "key", "outcome");
                final XiniPath key;
                try {
                    key = WireReads.path(object.require("key"));
                } catch (final JsonDecodeException failure) {
                    throw failure.within("key");
                }
                final WireOutcome outcome;
                try {
                    outcome = decodeOutcome(object.require("outcome"));
                } catch (final JsonDecodeException failure) {
                    throw failure.within("outcome");
                }
                try {
                    extras.add(new WireExtra(key, outcome));
                } catch (final IllegalArgumentException failure) {
                    throw new JsonDecodeException("an extra carries a value or nothing without writes");
                }
            } catch (final JsonDecodeException failure) {
                throw failure.within(Integer.toString(index)).within("extras");
            }
        }
        return extras;
    }

    /**
     * Returns the public singleton name.
     *
     * @return {@code XiniWire.RESPONSE}
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniWire.RESPONSE";
    }

    /**
     * Encodes one outcome in canonical member order.
     *
     * @param outcome validated wire outcome
     * @return immutable outcome object
     */
    @NotNull
    private static JsonObject encodeOutcome(@NotNull final WireOutcome outcome) {
        final JsonObject.Builder builder = JsonObject.builder().put("kind", kind(outcome.kind()));
        if (outcome.value() != null) {
            builder.put("value", outcome.value().json());
        }
        if (outcome.failure() != null) {
            builder.put("failure", encodeFailure(outcome.failure()));
        }
        builder.put("stats", encodeStats(outcome.stats()))
                .put("reads", paths(outcome.reads()))
                .put("secret", outcome.isSecret())
                .put("volatile", outcome.isVolatile());
        if (!outcome.writes().isEmpty()) {
            final List<JsonValue> writes = new ArrayList<>(outcome.writes().size());
            for (final WireWrite write : outcome.writes()) {
                final JsonObject.Builder encoded = JsonObject.builder().put("path", path(write.path()));
                if (write.value() != null) {
                    encoded.put("value", write.value().json());
                }
                writes.add(encoded.put("secret", write.secret()).build());
            }
            builder.put("writes", JsonArray.of(writes));
        }
        return builder.build();
    }

    /**
     * Encodes one trapped failure.
     *
     * @param failure failure metadata
     * @return immutable failure object
     */
    @NotNull
    private static JsonObject encodeFailure(@NotNull final WireFailure failure) {
        final JsonObject.Builder builder = JsonObject.builder()
                .put("code", failure.code())
                .put("kind", failure.kind().name())
                .put("diagnostic", failure.diagnostic())
                .put("keyChain", paths(failure.keyChain()));
        if (failure.error() != null) {
            builder.put("error", failure.error().json());
        }
        return builder.put("redacted", failure.redacted()).build();
    }

    /**
     * Encodes resource statistics as decimal string payloads.
     *
     * @param stats runtime statistics
     * @return immutable statistics object
     */
    @NotNull
    private static JsonObject encodeStats(@NotNull final ScriptStats stats) {
        return JsonObject.builder()
                .put("steps", Long.toString(stats.steps()))
                .put("maxCallDepth", Integer.toString(stats.maxCallDepth()))
                .put("allocationUnits", Long.toString(stats.allocationUnits()))
                .put("outputChars", Long.toString(stats.outputChars()))
                .put("elapsedNanos", Long.toString(stats.elapsed().toNanos()))
                .build();
    }

    /**
     * Decodes one exact outcome object.
     *
     * @param value candidate outcome
     * @return validated wire outcome
     * @throws JsonDecodeException if the outcome violates its kind's schema
     */
    @NotNull
    private static WireOutcome decodeOutcome(@NotNull final JsonValue value) {
        final JsonObject object = WireReads.object(value);
        final WireOutcome.Kind kind = decodeKind(WireReads.string(object, "kind", 16));
        final boolean hasWrites = object.find("writes") != null;
        final WireValue result;
        final WireFailure failure;
        if (kind == WireOutcome.Kind.VALUE || kind == WireOutcome.Kind.RETURNED_ERROR) {
            exactOutcomeMembers(object, hasWrites, "kind", "value", "stats", "reads", "secret", "volatile");
            final JsonValue encodedValue = object.require("value");
            try {
                result = XiniWire.VALUE.decode(encodedValue);
            } catch (final JsonDecodeException decodeFailure) {
                throw decodeFailure.within("value");
            }
            failure = null;
        } else if (kind == WireOutcome.Kind.TRAPPED) {
            exactOutcomeMembers(object, hasWrites, "kind", "failure", "stats", "reads", "secret", "volatile");
            result = null;
            final JsonValue encodedFailure = object.require("failure");
            try {
                failure = decodeFailure(encodedFailure);
            } catch (final JsonDecodeException decodeFailure) {
                throw decodeFailure.within("failure");
            }
        } else {
            exactOutcomeMembers(object, hasWrites, "kind", "stats", "reads", "secret", "volatile");
            result = null;
            failure = null;
        }
        final ScriptStats stats = decodeStats(WireReads.object(object, "stats"));
        final List<XiniPath> reads = decodePaths(
                WireReads.array(object, "reads", ScriptOutcome.MAX_READS), "reads", true);
        final boolean secret = WireReads.bool(object, "secret");
        final boolean volatileResult = WireReads.bool(object, "volatile");
        final List<WireWrite> writes = hasWrites ? decodeWrites(WireReads.array(object, "writes",
                ExecutionRequest.MAX_TARGETS)) : List.of();
        try {
            return new WireOutcome(kind, result, failure, stats, reads, secret, volatileResult, writes);
        } catch (final IllegalArgumentException failureState) {
            throw new JsonDecodeException("the outcome does not form a valid script outcome");
        }
    }

    /**
     * Requires exactly the members of an outcome variant, with the optional {@code writes} member.
     *
     * @param object outcome object
     * @param hasWrites whether the object carries writes
     * @param members required members of the variant
     * @throws JsonDecodeException if a member is missing or not part of the variant
     */
    private static void exactOutcomeMembers(@NotNull final JsonObject object, final boolean hasWrites,
                                            @NotNull final String... members) {
        if (!hasWrites) {
            WireReads.exactMembers(object, members);
            return;
        }
        final String[] withWrites = Arrays.copyOf(members, members.length + 1);
        withWrites[members.length] = "writes";
        WireReads.exactMembers(object, withWrites);
    }

    /**
     * Decodes the writes of an outcome.
     *
     * @param encoded write objects
     * @return validated writes in transport order
     * @throws JsonDecodeException if a write is malformed
     */
    @NotNull
    private static List<WireWrite> decodeWrites(@NotNull final JsonArray encoded) {
        final List<WireWrite> writes = new ArrayList<>(encoded.size());
        for (int index = 0; index < encoded.size(); index++) {
            try {
                final JsonObject object = WireReads.object(encoded.get(index));
                final boolean hasValue = object.find("value") != null;
                if (hasValue) {
                    WireReads.exactMembers(object, "path", "value", "secret");
                } else {
                    WireReads.exactMembers(object, "path", "secret");
                }
                final XiniPath path;
                try {
                    path = WireReads.path(object.require("path"));
                } catch (final JsonDecodeException failure) {
                    throw failure.within("path");
                }
                final WireValue value = hasValue ? decodeValue(object.require("value")) : null;
                final boolean secret = WireReads.bool(object, "secret");
                try {
                    writes.add(new WireWrite(path, value, secret));
                } catch (final IllegalArgumentException failure) {
                    throw new JsonDecodeException("the write is invalid");
                }
            } catch (final JsonDecodeException failure) {
                throw failure.within(Integer.toString(index)).within("writes");
            }
        }
        return writes;
    }

    /**
     * Decodes one written value.
     *
     * @param encoded encoded value
     * @return the value
     * @throws JsonDecodeException if the value is malformed, prefixed with {@code value}
     */
    @NotNull
    private static WireValue decodeValue(@NotNull final JsonValue encoded) {
        try {
            return XiniWire.VALUE.decode(encoded);
        } catch (final JsonDecodeException failure) {
            throw failure.within("value");
        }
    }

    /**
     * Decodes one exact failure object.
     *
     * @param value candidate failure value
     * @return validated failure metadata
     * @throws JsonDecodeException if the failure violates the wire format
     */
    @NotNull
    private static WireFailure decodeFailure(@NotNull final JsonValue value) {
        final JsonObject object = WireReads.object(value);
        final boolean hasError = object.find("error") != null;
        if (hasError) {
            WireReads.exactMembers(object, "code", "kind", "diagnostic", "keyChain", "error", "redacted");
        } else {
            WireReads.exactMembers(object, "code", "kind", "diagnostic", "keyChain", "redacted");
        }
        final String code = WireReads.string(object, "code", 8);
        final ScriptFailure.Kind kind = failureKind(WireReads.string(object, "kind", 32));
        final int diagnostic = WireReads.structuralInt(object, "diagnostic", 0,
                IsolationProtocol.MAX_DIAGNOSTICS - 1);
        final List<XiniPath> keyChain = decodePaths(WireReads.array(object, "keyChain", 1_024), "keyChain", false);
        final WireValue error;
        if (hasError) {
            try {
                error = XiniWire.VALUE.decode(object.require("error"));
            } catch (final JsonDecodeException failure) {
                throw failure.within("error");
            }
        } else {
            error = null;
        }
        final boolean redacted = WireReads.bool(object, "redacted");
        try {
            return new WireFailure(code, kind, diagnostic, keyChain, error, redacted);
        } catch (final IllegalArgumentException failure) {
            throw new JsonDecodeException("the failure metadata is invalid");
        }
    }

    /**
     * Decodes bounded non-negative resource statistics.
     *
     * @param object encoded statistics object
     * @return validated statistics
     * @throws JsonDecodeException if a counter or elapsed time is malformed or negative
     */
    @NotNull
    private static ScriptStats decodeStats(@NotNull final JsonObject object) {
        try {
            WireReads.exactMembers(object, "steps", "maxCallDepth", "allocationUnits", "outputChars",
                    "elapsedNanos");
            final long steps = parseLong(WireReads.integer(object, "steps", 19), "steps");
            final int maxCallDepth = parseInt(WireReads.integer(object, "maxCallDepth", 10), "maxCallDepth");
            final long allocationUnits = parseLong(WireReads.integer(object, "allocationUnits", 19),
                    "allocationUnits");
            final long outputChars = parseLong(WireReads.integer(object, "outputChars", 19), "outputChars");
            final long elapsedNanos = parseLong(WireReads.integer(object, "elapsedNanos", 19), "elapsedNanos");
            return ScriptStats.of(steps, maxCallDepth, allocationUnits, outputChars, Duration.ofNanos(elapsedNanos));
        } catch (final JsonDecodeException failure) {
            throw failure.within("stats");
        } catch (final IllegalArgumentException | ArithmeticException failure) {
            throw new JsonDecodeException("the statistics are out of range").within("stats");
        }
    }

    /**
     * Returns one canonical outcome-kind spelling.
     *
     * @param value outcome kind
     * @return lower camel-case wire spelling
     */
    @NotNull
    private static String kind(@NotNull final WireOutcome.Kind value) {
        return switch (value) {
            case VALUE -> "value";
            case NOTHING -> "nothing";
            case RETURNED_ERROR -> "returnedError";
            case TRAPPED -> "trapped";
        };
    }

    /**
     * Decodes one canonical outcome-kind spelling.
     *
     * @param value candidate spelling
     * @return outcome kind
     * @throws JsonDecodeException if the spelling is unknown
     */
    @NotNull
    private static WireOutcome.Kind decodeKind(@NotNull final String value) {
        return switch (value) {
            case "value" -> WireOutcome.Kind.VALUE;
            case "nothing" -> WireOutcome.Kind.NOTHING;
            case "returnedError" -> WireOutcome.Kind.RETURNED_ERROR;
            case "trapped" -> WireOutcome.Kind.TRAPPED;
            default -> throw new JsonDecodeException("the outcome kind is not part of the format").within("kind");
        };
    }

    /**
     * Decodes one failure-kind enum name without accepting case aliases.
     *
     * @param value candidate enum spelling
     * @return failure kind
     * @throws JsonDecodeException if the spelling is unknown
     */
    @NotNull
    private static ScriptFailure.Kind failureKind(@NotNull final String value) {
        try {
            return ScriptFailure.Kind.valueOf(value);
        } catch (final IllegalArgumentException failure) {
            throw new JsonDecodeException("the failure kind is not part of the format").within("kind");
        }
    }

    /**
     * Encodes one path as a segment array.
     *
     * @param value path to encode
     * @return immutable segment array
     */
    @NotNull
    private static JsonArray path(@NotNull final XiniPath value) {
        final List<JsonValue> segments = new ArrayList<>(value.segments().size());
        for (final String segment : value.segments()) {
            segments.add(new JsonString(segment));
        }
        return JsonArray.of(segments);
    }

    /**
     * Encodes a path list in existing order.
     *
     * @param values path list
     * @return immutable outer array
     */
    @NotNull
    private static JsonArray paths(@NotNull final List<XiniPath> values) {
        final List<JsonValue> encoded = new ArrayList<>(values.size());
        for (final XiniPath value : values) {
            encoded.add(path(value));
        }
        return JsonArray.of(encoded);
    }

    /**
     * Decodes a path array and optionally checks strict ascending order.
     *
     * @param values encoded paths
     * @param member fixed parent member
     * @param ascending whether canonical ascending order is required
     * @return immutable path list
     * @throws JsonDecodeException if a path is malformed or order is not canonical
     */
    @NotNull
    private static List<XiniPath> decodePaths(@NotNull final JsonArray values, @NotNull final String member,
                                              final boolean ascending) {
        final List<XiniPath> result = new ArrayList<>(values.size());
        XiniPath previous = null;
        for (int index = 0; index < values.size(); index++) {
            try {
                final XiniPath path = WireReads.path(values.get(index));
                if (ascending && previous != null && previous.compareTo(path) >= 0) {
                    throw new JsonDecodeException("read paths are not strictly ascending");
                }
                result.add(path);
                previous = path;
            } catch (final JsonDecodeException failure) {
                throw failure.within(Integer.toString(index)).within(member);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Parses canonical signed decimal text as an {@code int}.
     *
     * @param text canonical integer text
     * @param member fixed member name
     * @return primitive value
     * @throws JsonDecodeException if the magnitude is outside {@code int}
     */
    private static int parseInt(@NotNull final String text, @NotNull final String member) {
        try {
            return Integer.parseInt(text);
        } catch (final NumberFormatException failure) {
            throw new JsonDecodeException("the integer is out of range").within(member);
        }
    }

    /**
     * Parses canonical signed decimal text as a {@code long}.
     *
     * @param text canonical integer text
     * @param member fixed member name
     * @return primitive value
     * @throws JsonDecodeException if the magnitude is outside {@code long}
     */
    private static long parseLong(@NotNull final String text, @NotNull final String member) {
        try {
            return Long.parseLong(text);
        } catch (final NumberFormatException failure) {
            throw new JsonDecodeException("the integer is out of range").within(member);
        }
    }
}
