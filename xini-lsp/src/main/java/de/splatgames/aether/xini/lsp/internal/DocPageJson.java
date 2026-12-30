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

package de.splatgames.aether.xini.lsp.internal;

import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.LspLocation;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.Function;

/**
 * Writes the parts of a documentation as JSON, for an editor that lays them out itself.
 *
 * <pre>{@code
 * Page      = {"range": Range, "kind": string, "place": Place, "signature": {"text": string, "tokens": [Token]},
 *              "deprecated": string, "text": string, "rows": [{"label": string, "entries": [Entry]}],
 *              "foot": Place, "since": string}
 * Token     = {"start": number, "end": number, "type": string, "modifiers": [string], "target": Location}
 * Place     = {"text": string, "target": Location}
 * Entry     = {"code": string, "text": string, "target": Location, "muted": boolean}
 * }</pre>
 *
 * <p>{@code Range} and {@code Location} are those of the Language Server Protocol; the offsets of a token count UTF-16
 * units of the declaration. The members {@code deprecated}, {@code text} and the {@code text} of an entry are
 * Markdown. Only the kind, the declaration and the range of a page are always present.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see DocPage
 */
@ApiStatus.Internal
public final class DocPageJson {

    /**
     * Passes objects on as they are, for a request whose answer {@link #write} has built.
     */
    @NotNull
    public static final JsonCodec<JsonObject> CODEC = new JsonCodec<>() {

        /**
         * Returns an object.
         *
         * @param value the object
         * @return the same object
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final JsonObject value) {
            return Objects.requireNonNull(value, "value");
        }

        /**
         * Reads an object.
         *
         * @param json the candidate
         * @return the object
         */
        @NotNull
        @Override
        public JsonObject decode(@NotNull final JsonValue json) {
            return JsonFields.requireObject(json);
        }
    };

    /**
     * Largest number of characters of a declaration.
     */
    private static final int MAX_SIGNATURE = 4_096;

    /**
     * Prevents construction of the namespace.
     *
     * @throws AssertionError always
     */
    private DocPageJson() {
        throw new AssertionError("no instances");
    }

    /**
     * Writes a documentation.
     *
     * @param page the documentation
     * @param range the range of the name it belongs to, or {@code null} to leave it out
     * @param locations finds the address and the position of a place
     * @return the object
     * @throws NullPointerException if {@code page} or {@code locations} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static JsonObject write(@NotNull final DocPage page, @Nullable final LspRange range,
                                   @NotNull final Function<FileRange, LspLocation> locations) {
        Objects.requireNonNull(locations, "locations");
        final JsonObject.Builder result = JsonObject.builder();
        if (range != null) {
            result.put("range", range, LspRange.CODEC);
        }
        result.put("kind", Objects.requireNonNull(page, "page").kind().id());
        if (page.place() != null) {
            result.put("place", place(page.place(), locations));
        }
        final DocSignature signature = page.signature();
        result.put("signature", JsonObject.builder()
                .put("text", DocPage.cut(signature.text(), MAX_SIGNATURE))
                .put("tokens", signature.tokens().stream().filter(token -> token.end() <= MAX_SIGNATURE)
                        .map(token -> token(token, locations)).toList(), JsonCodecs.listOf(CODEC))
                .build());
        if (page.deprecated() != null) {
            result.put("deprecated", page.deprecated());
        }
        if (!page.text().isEmpty()) {
            result.put("text", page.text());
        }
        if (!page.rows().isEmpty()) {
            result.put("rows", page.rows().stream().map(row -> JsonObject.builder()
                    .put("label", row.label())
                    .put("entries", row.entries().stream().map(entry -> entry(entry, locations)).toList(),
                            JsonCodecs.listOf(CODEC))
                    .build()).toList(), JsonCodecs.listOf(CODEC));
        }
        if (page.foot() != null) {
            result.put("foot", place(page.foot(), locations));
        }
        if (page.since() != null) {
            result.put("since", page.since());
        }
        return result.build();
    }

    /**
     * Writes a coloured word.
     *
     * @param token the word
     * @param locations finds the address and the position of a place
     * @return the object
     */
    @NotNull
    private static JsonObject token(@NotNull final DocSignature.Token token,
                                    @NotNull final Function<FileRange, LspLocation> locations) {
        final JsonObject.Builder result = JsonObject.builder()
                .put("start", token.start())
                .put("end", token.end())
                .put("type", token.kind());
        if (!token.modifiers().isEmpty()) {
            result.put("modifiers", token.modifiers(), JsonCodecs.listOf(JsonCodecs.STRING));
        }
        return target(result, token.target(), locations);
    }

    /**
     * Writes a place.
     *
     * @param place the place
     * @param locations finds the address and the position of a place
     * @return the object
     */
    @NotNull
    private static JsonObject place(@NotNull final DocPage.Place place,
                                    @NotNull final Function<FileRange, LspLocation> locations) {
        return target(JsonObject.builder().put("text", place.text()), place.target(), locations);
    }

    /**
     * Writes a fact.
     *
     * @param entry the fact
     * @param locations finds the address and the position of a place
     * @return the object
     */
    @NotNull
    private static JsonObject entry(@NotNull final DocPage.Entry entry,
                                    @NotNull final Function<FileRange, LspLocation> locations) {
        final JsonObject.Builder result = JsonObject.builder();
        if (!entry.code().isEmpty()) {
            result.put("code", entry.code());
        }
        if (!entry.text().isEmpty()) {
            result.put("text", entry.text());
        }
        if (entry.isMuted()) {
            result.put("muted", true);
        }
        return target(result, entry.target(), locations);
    }

    /**
     * Finishes an object that may lead somewhere.
     *
     * @param object the members so far
     * @param target where it leads, or {@code null}
     * @param locations finds the address and the position of a place
     * @return the object
     */
    @NotNull
    private static JsonObject target(@NotNull final JsonObject.Builder object, @Nullable final FileRange target,
                                     @NotNull final Function<FileRange, LspLocation> locations) {
        return target == null ? object.build()
                : object.put("target", locations.apply(target), LspLocation.CODEC).build();
    }
}
