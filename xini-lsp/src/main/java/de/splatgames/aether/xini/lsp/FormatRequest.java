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

import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.LspRequestContext;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspFormattingOptions;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.lsp.navigation.XiniFormatting;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Formats a text that the request carries and says why a part of it keeps its layout.
 *
 * <p>{@code textDocument/formatting} answers with edits only, so an editor cannot tell a file that has the right layout
 * from one with a syntax error, and it knows open documents only. This request takes any text, such as that of a closed
 * file, and the server keeps nothing of it.
 *
 * <p>The parameters are {@code {"textDocument": {"uri": string}, "text": string, "options": FormattingOptions,
 * "ranges"?: [Range]}}. With ranges, only the lines that they touch are formatted. The result is
 * {@code {"text"?: string, "reason"?: string}}: the new text when something changes, and the reason, as the end of a
 * sentence, when a selected part keeps its layout.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class FormatRequest {

    /**
     * Protocol method.
     */
    @NotNull
    static final String METHOD = "xini/format";

    /**
     * Codec of the parameters.
     */
    @NotNull
    static final JsonCodec<Params> PARAMS = new JsonCodec<>() {

        /**
         * Encodes the parameters.
         *
         * @param value the parameters
         * @return their object
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final Params value) {
            return JsonObject.builder()
                    .put("textDocument", value.textDocument(), LspTextDocumentIdentifier.CODEC)
                    .put("text", value.text())
                    .put("options", value.options(), LspFormattingOptions.CODEC)
                    .putIfNotNull("ranges", value.ranges(), JsonCodecs.listOf(LspRange.CODEC))
                    .build();
        }

        /**
         * Decodes the parameters.
         *
         * @param json the candidate
         * @return the parameters
         */
        @NotNull
        @Override
        public Params decode(@NotNull final JsonValue json) {
            final JsonObject object = JsonFields.requireObject(json);
            return new Params(
                    JsonFields.require(object, "textDocument", LspTextDocumentIdentifier.CODEC),
                    JsonFields.require(object, "text", JsonCodecs.STRING),
                    JsonFields.require(object, "options", LspFormattingOptions.CODEC),
                    JsonFields.find(object, "ranges", JsonCodecs.listOf(LspRange.CODEC)));
        }
    };

    /**
     * Codec of the result.
     */
    @NotNull
    static final JsonCodec<XiniFormatting.Outcome> ANSWER = new JsonCodec<>() {

        /**
         * Encodes a result.
         *
         * @param value the result
         * @return its object
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final XiniFormatting.Outcome value) {
            return JsonObject.builder()
                    .putIfNotNull("text", value.text(), JsonCodecs.STRING)
                    .putIfNotNull("reason", value.reason(), JsonCodecs.STRING)
                    .build();
        }

        /**
         * Decodes a result.
         *
         * @param json the candidate
         * @return the result
         */
        @NotNull
        @Override
        public XiniFormatting.Outcome decode(@NotNull final JsonValue json) {
            final JsonObject object = JsonFields.requireObject(json);
            return new XiniFormatting.Outcome(JsonFields.find(object, "text", JsonCodecs.STRING),
                    JsonFields.find(object, "reason", JsonCodecs.STRING));
        }
    };

    /**
     * Prevents construction of the namespace.
     *
     * @throws AssertionError always
     */
    private FormatRequest() {
        throw new AssertionError("no instances");
    }

    /**
     * Formats the text of a request.
     *
     * @param params the text with its address and options
     * @param context the context of the request
     * @return what came of it
     */
    @Blocking
    @NotNull
    static XiniFormatting.Outcome format(@NotNull final Params params, @NotNull final LspRequestContext context) {
        final String address = params.textDocument().uri();
        final FileId file = context.fileOf(address);
        if (file != null && Boolean.TRUE.equals(context.inFile(file, LibraryDocuments::isLibraryDocument))) {
            return new XiniFormatting.Outcome(null, "a text of the standard library keeps its layout");
        }
        final SourceText text = SourceText.of(address, params.text());
        return XiniFormatting.outcome(SourceUnit.standalone(text), params.ranges() == null ? null
                        : params.ranges().stream().map(range -> offsets(text.lines(), range)).toList(),
                params.options().tabSize(), params.options().insertSpaces(), context.cancellation());
    }

    /**
     * Returns the lines of a range. The characters in them do not matter, so no encoding of positions does either.
     *
     * @param lines lines of the text
     * @param range the range; a place behind the text counts as its last line
     * @return the part from the start of the first line to the end of the last one, without a last line of which the
     *         range has no character
     */
    @NotNull
    private static TextRange offsets(@NotNull final LineMap lines, @NotNull final LspRange range) {
        final int first = Math.min(range.start().line(), lines.lineCount() - 1);
        final int end = range.end().line() > range.start().line() && range.end().character() == 0
                ? range.end().line() - 1 : range.end().line();
        final int last = Math.max(first, Math.min(end, lines.lineCount() - 1));
        return new TextRange(lines.lineStart(first), lines.lineEnd(last));
    }

    /**
     * The parameters.
     *
     * @param textDocument address of the text, which need not be a document of the server
     * @param text the text
     * @param options indentation of the editor
     * @param ranges the selected parts, or {@code null} for the whole text
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Params(@NotNull LspTextDocumentIdentifier textDocument, @NotNull String text,
                  @NotNull LspFormattingOptions options, @Nullable List<LspRange> ranges) {

        /**
         * Copies the ranges.
         *
         * @throws NullPointerException if a parameter other than the ranges is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Params {
            Objects.requireNonNull(textDocument, "textDocument");
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(options, "options");
            ranges = ranges == null ? null : List.copyOf(ranges);
        }
    }
}
