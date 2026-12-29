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

package de.splatgames.aether.xini.model.load;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.load.internal.KnownDocumentsAccess;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.syntax.XiniParse;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Keeps the parsed documents of the last source graph of a load, so that the next graph parses only what changed.
 *
 * <p>An incremental host seeds one instance per load with
 * {@link de.splatgames.aether.xini.model.query.XiniModelQueries#KNOWN_DOCUMENTS}. The instance changes nothing about
 * the results: a document is used again only for the same file content, source unit id and parsing choices, and it then
 * equals the one that a parse would give.
 *
 * <h2>Thread safety</h2>
 * Thread-safe. The documents are replaced as a whole.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public final class KnownDocuments {

    static {
        KnownDocumentsAccess.register(new Calls());
    }

    /**
     * The documents of the last graph by their file.
     */
    @NotNull
    private volatile Map<ResourceId, XiniDocument> documents = Map.of();

    /**
     * Gives the parse of a text that the host has at hand.
     */
    @NotNull
    private final Function<? super SourceText, @Nullable XiniParse> parses;

    /**
     * Creates an empty collection.
     *
     * @param parses gives the parse of a text that the host has at hand
     */
    private KnownDocuments(@NotNull final Function<? super SourceText, @Nullable XiniParse> parses) {
        this.parses = parses;
    }

    /**
     * Creates a collection without documents.
     *
     * @return a new collection for one load
     */
    @NotNull
    public static KnownDocuments create() {
        return create(ignored -> null);
    }

    /**
     * Creates a collection without documents for a host that also parses files itself.
     *
     * <p>A parse that the host gives is used only when it has the text, the level and the grammar of the file.
     *
     * @param parses gives the parse of a text, or {@code null} when the host has none; it may be called by any thread
     * @return a new collection for one load
     * @throws NullPointerException if {@code parses} is {@code null}
     */
    @NotNull
    public static KnownDocuments create(@NotNull final Function<? super SourceText, @Nullable XiniParse> parses) {
        return new KnownDocuments(Objects.requireNonNull(parses, "parses"));
    }

    /**
     * Finds the document that a parse would give.
     *
     * @param image content of the file
     * @param unit source unit of the file in the new graph
     * @param options options that the file would be parsed with
     * @return the document with {@code unit} as its unit, or {@code null} when the file has to be parsed
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    XiniDocument find(@NotNull final XiniFileImage image, @NotNull final SourceUnit unit,
                             @NotNull final XiniLoadOptions options) {
        Objects.requireNonNull(image, "image");
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(options, "options");
        final XiniDocument known = this.documents.get(image.resource());
        if (known != null && known.isParseOf(image, unit, options)) {
            return known.rebased(unit);
        }
        final XiniParse parse = this.parses.apply(image.text());
        return parse == null ? null : XiniDocument.ofParse(image, unit, options, parse);
    }

    /**
     * Keeps the documents of a finished graph and drops all others.
     *
     * @param next loaded documents of the graph
     * @throws NullPointerException if {@code next} or an element is {@code null}
     */
    void replace(@NotNull final List<XiniDocument> next) {
        final Map<ResourceId, XiniDocument> replaced = HashMap.newHashMap(Objects.requireNonNull(next, "next").size());
        for (final XiniDocument document : next) {
            final XiniFileImage image = Objects.requireNonNull(document, "document").image();
            if (image != null) {
                replaced.put(image.resource(), document);
            }
        }
        this.documents = replaced;
    }

    /**
     * Returns the number of documents without naming them.
     *
     * @return a bounded summary
     */
    @NotNull
    @Override
    public String toString() {
        return "KnownDocuments[" + this.documents.size() + "]";
    }

    /**
     * Gives the load implementation the lookup and the replacement of known documents.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Calls implements KnownDocumentsAccess.Calls {

        /**
         * Creates the implementation that {@link KnownDocumentsAccess} holds.
         */
        Calls() {
        }

        /**
         * Finds the document that a parse would give.
         *
         * @param known documents of the previous load
         * @param image content of the file
         * @param unit source unit of the file in the new graph
         * @param options options that the file would be parsed with
         * @return the document with {@code unit} as its unit, or {@code null} when the file has to be parsed
         * @throws NullPointerException if an argument is {@code null}
         */
        @Override
        @Nullable
        public XiniDocument find(@NotNull final KnownDocuments known, @NotNull final XiniFileImage image,
                @NotNull final SourceUnit unit, @NotNull final XiniLoadOptions options) {
            return known.find(image, unit, options);
        }

        /**
         * Keeps the documents of a finished graph and drops all others.
         *
         * @param known documents to update
         * @param next loaded documents of the graph
         * @throws NullPointerException if {@code next} or an element is {@code null}
         */
        @Override
        public void replace(@NotNull final KnownDocuments known, @NotNull final List<XiniDocument> next) {
            known.replace(next);
        }
    }
}
