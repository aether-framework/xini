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

package de.splatgames.aether.xini.lsp.completion;

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.lsp.analysis.XiniEditorLoad;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.condition.ConditionResult;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * A caret in a document that the load of the request has read.
 *
 * <p>Offsets of the document are offsets of {@code document}: the load read the same text.
 *
 * @param context the context of the request
 * @param load the open load
 * @param document the document as the load read it
 * @param file the key of the document in the load
 * @param active the lines of the document that are in force
 * @param offset the caret
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
record LoadedCaret(@NotNull FeatureContext context, @NotNull XiniEditorLoad load, @NotNull XiniDocument document,
                   @NotNull FileKey file, @NotNull ActiveItems active, int offset) {

    /**
     * Rejects a missing component.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    LoadedCaret {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(load, "load");
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(active, "active");
    }

    /**
     * Places the caret of a request in its load.
     *
     * @param context the context of the request
     * @param load the load, which stays open while the result is in use
     * @param offset the caret
     * @return the caret, or {@code null} when the load has not read the document as it is or when the caret stands in a
     *         branch that is not taken
     */
    @Nullable
    static LoadedCaret of(@NotNull final FeatureContext context, @NotNull final XiniEditorLoad load,
                          final int offset) {
        final ResourceId resource = load.document();
        if (!load.isLoaded() || resource == null) {
            return null;
        }
        final XiniDocument document = load.graph().find(resource);
        if (document == null || document.text().length() != context.unit().length()) {
            return null;
        }
        final FileKey file = new FileKey(load.key(), resource);
        final ActiveItems active = load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, file);
        final int line = document.unit().text().lines().lineOf(offset);
        final LoadedCaret caret = new LoadedCaret(context, load, document, file, active, offset);
        return caret.isInForce(document.unit().text().lines().lineStart(line)) ? caret : null;
    }

    /**
     * Reports whether an offset stands in no branch that the file's conditions leave out.
     *
     * <p>The branches of a group that cannot be decided count as in force: while it is written, a group has no
     * {@code #endif} and its condition no end.
     *
     * @param at an offset of the document
     * @return whether no decided condition leaves the offset out
     */
    boolean isInForce(final int at) {
        int branch = this.active.isActive(at) ? -1 : this.active.branchAt(at);
        while (branch >= 0) {
            final ConditionResult result = this.active.conditions().get(branch);
            if (result.outcome() == ConditionResult.Outcome.NOT_TAKEN) {
                return false;
            }
            branch = result.parent();
        }
        return true;
    }

    /**
     * Asks a query about the document of the caret.
     *
     * @param <T> the type of the answer
     * @param query the query
     * @return its answer
     */
    @NotNull
    <T> T own(@NotNull final QueryDef<FileKey, T> query) {
        return this.load.evaluator().get(query, this.file);
    }

    /**
     * Asks a query about a file of the load.
     *
     * @param <T> the type of the answer
     * @param query the query
     * @param resource the file
     * @return its answer
     */
    @NotNull
    <T> T of(@NotNull final QueryDef<FileKey, T> query, @NotNull final ResourceId resource) {
        return this.load.evaluator().get(query, new FileKey(this.load.key(), resource));
    }
}
