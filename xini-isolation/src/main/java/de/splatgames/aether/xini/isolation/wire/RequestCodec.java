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
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.SequencedMap;
import java.util.TreeMap;

/**
 * Implements the versioned worker-request codec with exact schemas and payload-free failures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RequestCodec implements JsonCodec<WorkerRequest> {

    /**
     * Encodes one already validated request in canonical member order.
     *
     * @param value worker request
     * @return immutable request object
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Override
    public JsonValue encode(@NotNull final WorkerRequest value) {
        Objects.requireNonNull(value, "value");
        final JsonObject limits = JsonObject.builder()
                .put("maxSteps", Long.toString(value.limits().maxSteps()))
                .put("maxCallDepth", Integer.toString(value.limits().maxCallDepth()))
                .put("maxAllocationUnits", Long.toString(value.limits().maxAllocationUnits()))
                .put("maxLength", Integer.toString(value.limits().maxLength()))
                .put("deadlineNanos", Long.toString(value.limits().deadline().toNanos()))
                .build();
        final List<JsonValue> overlay = new ArrayList<>(value.overlay().size());
        for (final Map.Entry<XiniPath, WireValue> entry : value.overlay().entrySet()) {
            overlay.add(JsonArray.of(List.of(path(entry.getKey()), entry.getValue().json())));
        }
        final List<JsonValue> changes = new ArrayList<>(value.changes().size());
        for (final Map.Entry<XiniPath, WireValue> entry : value.changes().entrySet()) {
            changes.add(JsonArray.of(List.of(path(entry.getKey()), entry.getValue().json())));
        }
        final List<JsonValue> files = new ArrayList<>(value.files().size());
        for (final WireFile file : value.files()) {
            files.add(JsonObject.builder()
                    .put("key", file.key())
                    .put("resource", file.resource().canonical())
                    .put("mode", file.mode().name().toLowerCase(Locale.ROOT))
                    .build());
        }
        final List<JsonValue> arguments = new ArrayList<>(value.arguments().size());
        for (final WireValue argument : value.arguments()) {
            arguments.add(argument == null ? JsonNull.INSTANCE : argument.json());
        }
        final JsonObject.Builder out = JsonObject.builder()
                .put("version", XiniWire.VERSION)
                .put("kind", kind(value.kind()))
                .put("targets", paths(value.targets()))
                .put("arguments", JsonArray.of(arguments))
                .put("limits", limits)
                .put("overlay", JsonArray.of(overlay))
                .put("files", JsonArray.of(files));
        if (!value.settings().isEmpty()) {
            final List<JsonValue> settings = new ArrayList<>(value.settings().size());
            for (final Map.Entry<String, String> entry : value.settings().entrySet()) {
                settings.add(JsonArray.of(List.of(new JsonString(entry.getKey()), new JsonString(entry.getValue()))));
            }
            out.put("settings", JsonArray.of(settings));
        }
        if (!changes.isEmpty()) {
            out.put("changes", JsonArray.of(changes));
        }
        if (!value.removed().isEmpty()) {
            out.put("removed", paths(value.removed()));
        }
        return out.build();
    }

    /**
     * Decodes and validates one request without resolving its values.
     *
     * @param value candidate request value
     * @return validated immutable request
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws JsonDecodeException if the request violates the wire format
     */
    @NotNull
    @Override
    public WorkerRequest decode(@NotNull final JsonValue value) {
        Objects.requireNonNull(value, "value");
        final JsonObject object = WireReads.object(value);
        final int version = WireReads.structuralInt(object, "version", Integer.MIN_VALUE, Integer.MAX_VALUE);
        if (version != XiniWire.VERSION) {
            throw new JsonDecodeException("the version is not supported").within("version");
        }
        WireReads.exactMembers(object, "version", "kind", "targets", "arguments", "limits", "overlay", "files",
                "settings", "changes", "removed");
        final ExecutionRequest.Kind kind = decodeKind(WireReads.string(object, "kind", 16));
        final List<XiniPath> targets = decodePaths(
                WireReads.array(object, "targets", ExecutionRequest.MAX_TARGETS), "targets");
        final JsonArray encodedArguments = WireReads.array(object, "arguments", WorkerRequest.MAX_ARGUMENTS);
        final List<WireValue> arguments = new ArrayList<>(encodedArguments.size());
        for (int index = 0; index < encodedArguments.size(); index++) {
            try {
                final JsonValue encoded = encodedArguments.get(index);
                arguments.add(encoded instanceof JsonNull ? null : XiniWire.VALUE.decode(encoded));
            } catch (final JsonDecodeException failure) {
                throw failure.within(Integer.toString(index)).within("arguments");
            }
        }
        final ScriptLimits limits = decodeLimits(WireReads.object(object, "limits"));
        final SequencedMap<XiniPath, WireValue> overlay = decodeOverlay(
                WireReads.array(object, "overlay", ExecutionRequest.MAX_TARGETS));
        final List<WireFile> files = decodeFiles(WireReads.array(object, "files", XiniWire.MAX_FILES));
        final Map<String, String> settings = object.members().containsKey("settings")
                ? decodeSettings(WireReads.array(object, "settings", XiniWire.MAX_SETTINGS)) : Map.of();
        final SequencedMap<XiniPath, WireValue> changes = object.members().containsKey("changes")
                ? decodeChanges(WireReads.array(object, "changes", ExecutionRequest.MAX_TARGETS))
                : new LinkedHashMap<>();
        final List<XiniPath> removed = object.members().containsKey("removed")
                ? decodePaths(WireReads.array(object, "removed", ExecutionRequest.MAX_TARGETS), "removed") : List.of();
        try {
            return new WorkerRequest(kind, targets, arguments, limits, overlay, files, settings, changes,
                    removed);
        } catch (final IllegalArgumentException failure) {
            throw new JsonDecodeException("the request does not form a valid execution request");
        }
    }

    /**
     * Decodes loader settings, each a pair of name and text.
     *
     * @param values encoded settings
     * @return settings by name
     * @throws JsonDecodeException if a pair is malformed or a name repeats
     */
    @NotNull
    private static Map<String, String> decodeSettings(@NotNull final JsonArray values) {
        final Map<String, String> settings = new TreeMap<>();
        for (int index = 0; index < values.size(); index++) {
            try {
                final JsonArray pair = WireReads.array(values.get(index));
                if (pair.size() != 2) {
                    throw new JsonDecodeException("a setting is not a pair of name and text");
                }
                final String name = WireReads.string(pair.get(0), XiniWire.MAX_LEXEME_CHARS);
                if (settings.put(name, WireReads.string(pair.get(1), XiniWire.MAX_LEXEME_CHARS)) != null) {
                    throw new JsonDecodeException("a setting is named twice");
                }
            } catch (final JsonDecodeException failure) {
                throw failure.within(Integer.toString(index)).within("settings");
            }
        }
        return settings;
    }

    /**
     * Returns the public singleton name.
     *
     * @return {@code XiniWire.REQUEST}
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniWire.REQUEST";
    }

    /**
     * Encodes one operation kind.
     *
     * @param value runtime operation kind
     * @return canonical lower-case spelling
     */
    @NotNull
    private static String kind(@NotNull final ExecutionRequest.Kind value) {
        return switch (value) {
            case EVALUATE -> "evaluate";
            case CHECK -> "check";
            case CALL -> "call";
        };
    }

    /**
     * Decodes one operation-kind spelling.
     *
     * @param value candidate fixed spelling
     * @return runtime operation kind
     * @throws JsonDecodeException if the spelling is unknown
     */
    @NotNull
    private static ExecutionRequest.Kind decodeKind(@NotNull final String value) {
        return switch (value) {
            case "evaluate" -> ExecutionRequest.Kind.EVALUATE;
            case "check" -> ExecutionRequest.Kind.CHECK;
            case "call" -> ExecutionRequest.Kind.CALL;
            default -> throw new JsonDecodeException("the request kind is not part of the format").within("kind");
        };
    }

    /**
     * Encodes path segments without using joined key text.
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
     * Encodes a path list in caller order.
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
     * Decodes a bounded path array with structural index pointers.
     *
     * @param values encoded path array
     * @param member fixed parent member name
     * @return immutable path list
     * @throws JsonDecodeException if a path is malformed
     */
    @NotNull
    private static List<XiniPath> decodePaths(@NotNull final JsonArray values, @NotNull final String member) {
        final List<XiniPath> result = new ArrayList<>(values.size());
        for (int index = 0; index < values.size(); index++) {
            try {
                result.add(WireReads.path(values.get(index)));
            } catch (final JsonDecodeException failure) {
                throw failure.within(Integer.toString(index)).within(member);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Decodes finite script limits while replacing framework range detail.
     *
     * @param object encoded limit object
     * @return validated runtime limits
     * @throws JsonDecodeException if the schema or range is invalid
     */
    @NotNull
    private static ScriptLimits decodeLimits(@NotNull final JsonObject object) {
        try {
            WireReads.exactMembers(object, "maxSteps", "maxCallDepth", "maxAllocationUnits", "maxLength",
                    "deadlineNanos");
            final long maxSteps = parseLong(WireReads.integer(object, "maxSteps", 20), "maxSteps");
            final int maxCallDepth = parseInt(WireReads.integer(object, "maxCallDepth", 11), "maxCallDepth");
            final long maxAllocationUnits = parseLong(
                    WireReads.integer(object, "maxAllocationUnits", 20), "maxAllocationUnits");
            final int maxLength = parseInt(WireReads.integer(object, "maxLength", 11), "maxLength");
            final long deadlineNanos = parseLong(WireReads.integer(object, "deadlineNanos", 20), "deadlineNanos");
            return ScriptLimits.defaults()
                    .withMaxSteps(maxSteps)
                    .withMaxCallDepth(maxCallDepth)
                    .withMaxAllocationUnits(maxAllocationUnits)
                    .withMaxLength(maxLength)
                    .withDeadline(Duration.ofNanos(deadlineNanos));
        } catch (final JsonDecodeException failure) {
            throw failure.within("limits");
        } catch (final IllegalArgumentException | ArithmeticException failure) {
            throw new JsonDecodeException("the limits are out of range").within("limits");
        }
    }

    /**
     * Decodes canonical ascending overlay pairs.
     *
     * @param values encoded pairs
     * @return mutable insertion-ordered map for the request constructor
     * @throws JsonDecodeException if a pair, path, value or order is invalid
     */
    @NotNull
    private static SequencedMap<XiniPath, WireValue> decodeOverlay(@NotNull final JsonArray values) {
        final SequencedMap<XiniPath, WireValue> result = new LinkedHashMap<>();
        XiniPath previous = null;
        for (int index = 0; index < values.size(); index++) {
            try {
                final JsonArray pair = WireReads.array(values.get(index));
                if (pair.size() != 2) {
                    throw new JsonDecodeException("an overlay entry does not contain two elements");
                }
                final XiniPath path = WireReads.path(pair.get(0));
                if (previous != null && previous.compareTo(path) >= 0) {
                    throw new JsonDecodeException("overlay paths are not strictly ascending").within("0");
                }
                result.put(path, decodeValue(pair.get(1)));
                previous = path;
            } catch (final JsonDecodeException failure) {
                throw failure.within(Integer.toString(index)).within("overlay");
            }
        }
        return result;
    }

    /**
     * Decodes the second element of a pair of path and value.
     *
     * @param value encoded value
     * @return the value
     * @throws JsonDecodeException if the value is malformed
     */
    @NotNull
    private static WireValue decodeValue(@NotNull final JsonValue value) {
        try {
            return XiniWire.VALUE.decode(value);
        } catch (final JsonDecodeException failure) {
            throw failure.within("1");
        }
    }

    /**
     * Decodes live changes, each a pair of path and value, in their own order.
     *
     * @param values encoded pairs
     * @return values by path in the same order
     * @throws JsonDecodeException if a pair is malformed or a path repeats
     */
    @NotNull
    private static SequencedMap<XiniPath, WireValue> decodeChanges(@NotNull final JsonArray values) {
        final SequencedMap<XiniPath, WireValue> result = new LinkedHashMap<>();
        for (int index = 0; index < values.size(); index++) {
            try {
                final JsonArray pair = WireReads.array(values.get(index));
                if (pair.size() != 2) {
                    throw new JsonDecodeException("a change is not a pair of path and value");
                }
                if (result.put(WireReads.path(pair.get(0)), decodeValue(pair.get(1))) != null) {
                    throw new JsonDecodeException("a path is changed twice").within("0");
                }
            } catch (final JsonDecodeException failure) {
                throw failure.within(Integer.toString(index)).within("changes");
            }
        }
        return result;
    }

    /**
     * Decodes source metadata while replacing resource and constructor detail.
     *
     * @param values encoded files
     * @return immutable file list
     * @throws JsonDecodeException if a file entry is malformed
     */
    @NotNull
    private static List<WireFile> decodeFiles(@NotNull final JsonArray values) {
        final List<WireFile> result = new ArrayList<>(values.size());
        for (int index = 0; index < values.size(); index++) {
            try {
                final JsonObject file = WireReads.object(values.get(index));
                WireReads.exactMembers(file, "key", "resource", "mode");
                final String key = WireReads.string(file, "key", 1_024);
                final String resource = WireReads.string(file, "resource", 4_096);
                final ResourceId resourceId;
                try {
                    resourceId = ResourceId.parse(resource);
                } catch (final IllegalArgumentException failure) {
                    throw new JsonDecodeException("the resource identifier is invalid").within("resource");
                }
                final ScriptMode mode = decodeMode(WireReads.string(file, "mode", 8));
                try {
                    result.add(new WireFile(key, resourceId, mode));
                } catch (final IllegalArgumentException failure) {
                    throw new JsonDecodeException("the file metadata is invalid");
                }
            } catch (final JsonDecodeException failure) {
                throw failure.within(Integer.toString(index)).within("files");
            }
        }
        return List.copyOf(result);
    }

    /**
     * Decodes one effective script mode.
     *
     * @param value candidate canonical spelling
     * @return script mode
     * @throws JsonDecodeException if the spelling is unknown
     */
    @NotNull
    private static ScriptMode decodeMode(@NotNull final String value) {
        return switch (value) {
            case "deny" -> ScriptMode.DENY;
            case "text" -> ScriptMode.TEXT;
            case "allow" -> ScriptMode.ALLOW;
            default -> throw new JsonDecodeException("the script mode is not part of the format").within("mode");
        };
    }

    /**
     * Parses a bounded signed decimal integer as an {@code int}.
     *
     * @param text canonical integer text
     * @param member fixed member name
     * @return primitive value
     * @throws JsonDecodeException if the value is out of range
     */
    private static int parseInt(@NotNull final String text, @NotNull final String member) {
        try {
            return Integer.parseInt(text);
        } catch (final NumberFormatException failure) {
            throw new JsonDecodeException("the integer is out of range").within(member);
        }
    }

    /**
     * Parses a bounded signed decimal integer as a {@code long}.
     *
     * @param text canonical integer text
     * @param member fixed member name
     * @return primitive value
     * @throws JsonDecodeException if the value is out of range
     */
    private static long parseLong(@NotNull final String text, @NotNull final String member) {
        try {
            return Long.parseLong(text);
        } catch (final NumberFormatException failure) {
            throw new JsonDecodeException("the integer is out of range").within(member);
        }
    }
}
