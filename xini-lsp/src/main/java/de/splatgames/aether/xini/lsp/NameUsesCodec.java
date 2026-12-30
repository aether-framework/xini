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

import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * The JSON form of the result of {@code xini/uses}.
 *
 * <p>It is {@code {"places": [{"uri": string, "range": Range, "inactive": boolean}], "complete": boolean,
 * "reason": string | null}}. Every member is always there, and {@code reason} is {@code null} exactly when
 * {@code complete} is {@code true}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class NameUsesCodec {

    /**
     * Codec of one place.
     */
    @NotNull
    private static final JsonCodec<Place> PLACE = codec(
            place -> JsonObject.builder()
                    .put("uri", place.uri())
                    .put("range", place.range(), LspRange.CODEC)
                    .put("inactive", place.inactive())
                    .build(),
            object -> new Place(
                    JsonFields.require(object, "uri", JsonCodecs.STRING),
                    JsonFields.require(object, "range", LspRange.CODEC),
                    JsonFields.require(object, "inactive", JsonCodecs.BOOLEAN)));

    /**
     * Codec of the result.
     */
    @NotNull
    static final JsonCodec<Answer> ANSWER = codec(
            answer -> {
                final JsonObject.Builder object = JsonObject.builder()
                        .put("places", answer.places(), JsonCodecs.listOf(PLACE))
                        .put("complete", answer.reason() == null);
                return (answer.reason() == null ? object.put("reason", JsonNull.INSTANCE)
                        : object.put("reason", answer.reason())).build();
            },
            object -> new Answer(JsonFields.require(object, "places", JsonCodecs.listOf(PLACE)),
                    JsonFields.find(object, "reason", JsonCodecs.STRING)));

    /**
     * Prevents construction of the namespace.
     *
     * @throws AssertionError always
     */
    private NameUsesCodec() {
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
     * @param places the places by address and position, the declaration of the name among them
     * @param reason why places may be missing, written for the user, or {@code null} when all are listed
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Answer(@NotNull @Unmodifiable List<Place> places, @Nullable String reason) {

        /**
         * Copies the places.
         *
         * @throws NullPointerException if {@code places} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Answer {
            places = List.copyOf(places);
        }
    }

    /**
     * One place of a name.
     *
     * @param uri the address of the file
     * @param range the place in it
     * @param inactive whether it stands in a branch of the preprocessor that is not active
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Place(@NotNull String uri, @NotNull LspRange range, boolean inactive) {
    }
}
