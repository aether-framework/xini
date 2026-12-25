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

package de.splatgames.aether.xini.lsp;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.LspLocation;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * The JSON form of the request {@code xini/keyOverrides}.
 *
 * <p>The parameters are {@code {"textDocument": {"uri": string}}}. The result is
 * {@code {"complete": boolean, "keys": [{"name": string, "range": Range, "overrides": [Location],
 * "overriddenBy": [Location]}]}} with the ranges and locations of the Language Server Protocol.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class KeyOverridesCodec {

    /**
     * Codec of the parameters.
     */
    @NotNull
    static final JsonCodec<LspTextDocumentIdentifier> PARAMS = codec(
            document -> JsonObject.builder().put("textDocument", document, LspTextDocumentIdentifier.CODEC).build(),
            object -> JsonFields.require(object, "textDocument", LspTextDocumentIdentifier.CODEC));

    /**
     * Codec of one key.
     */
    @NotNull
    private static final JsonCodec<Key> KEY = codec(
            key -> JsonObject.builder()
                    .put("name", key.name())
                    .put("range", key.range(), LspRange.CODEC)
                    .put("overrides", key.overrides(), JsonCodecs.listOf(LspLocation.CODEC))
                    .put("overriddenBy", key.overriddenBy(), JsonCodecs.listOf(LspLocation.CODEC))
                    .build(),
            object -> new Key(
                    JsonFields.require(object, "name", JsonCodecs.STRING),
                    JsonFields.require(object, "range", LspRange.CODEC),
                    JsonFields.require(object, "overrides", JsonCodecs.listOf(LspLocation.CODEC)),
                    JsonFields.require(object, "overriddenBy", JsonCodecs.listOf(LspLocation.CODEC))));

    /**
     * Codec of the result.
     */
    @NotNull
    static final JsonCodec<Answer> ANSWER = codec(
            answer -> JsonObject.builder()
                    .put("complete", answer.complete())
                    .put("keys", answer.keys(), JsonCodecs.listOf(KEY))
                    .build(),
            object -> new Answer(
                    JsonFields.require(object, "complete", JsonCodecs.BOOLEAN),
                    JsonFields.require(object, "keys", JsonCodecs.listOf(KEY))));

    /**
     * Prevents construction of the namespace.
     *
     * @throws AssertionError always
     */
    private KeyOverridesCodec() {
        throw new AssertionError("no instances");
    }

    /**
     * Makes the codec of a type whose JSON form is an object.
     *
     * @param <T> the type
     * @param encode writes a value as an object
     * @param decode reads a value from an object
     * @return the codec
     */
    @NotNull
    private static <T> JsonCodec<T> codec(@NotNull final Function<T, JsonObject> encode,
                                          @NotNull final Function<JsonObject, T> decode) {
        return new JsonCodec<>() {

            /**
             * Encodes a value.
             *
             * @param value the value
             * @return its object
             */
            @NotNull
            @Override
            public JsonValue encode(@NotNull final T value) {
                return encode.apply(Objects.requireNonNull(value, "value"));
            }

            /**
             * Decodes a value.
             *
             * @param json the candidate
             * @return the value
             */
            @NotNull
            @Override
            public T decode(@NotNull final JsonValue json) {
                return decode.apply(JsonFields.requireObject(json));
            }
        };
    }

    /**
     * The result of the request.
     *
     * @param complete whether every relation is listed; what is listed is correct even if not
     * @param keys the keys with a relation, in document order
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Answer(boolean complete, @NotNull @Unmodifiable List<Key> keys) {

        /**
         * The complete answer without a key.
         */
        @NotNull
        static final Answer EMPTY = new Answer(true, List.of());

        /**
         * Copies the keys.
         *
         * @throws NullPointerException if {@code keys} or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Answer {
            keys = List.copyOf(Objects.requireNonNull(keys, "keys"));
        }
    }

    /**
     * One key that overrides another occurrence or is overridden.
     *
     * @param name the full path of the key
     * @param range the last part of its written name
     * @param overrides the lower occurrences, the nearest first
     * @param overriddenBy the higher occurrences, the nearest first
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Key(@NotNull String name, @NotNull LspRange range, @NotNull @Unmodifiable List<LspLocation> overrides,
               @NotNull @Unmodifiable List<LspLocation> overriddenBy) {

        /**
         * Checks the components and copies the lists.
         *
         * @throws NullPointerException if a component or an element of a list is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Key {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(range, "range");
            overrides = List.copyOf(Objects.requireNonNull(overrides, "overrides"));
            overriddenBy = List.copyOf(Objects.requireNonNull(overriddenBy, "overriddenBy"));
        }
    }
}
