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
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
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
 * @param branch index in {@code active} of the branch the caret belongs to, or {@code -1}; also the one whose body
 *               ends in front of the caret's line when only the directive that closes it follows
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
record LoadedCaret(@NotNull FeatureContext context, @NotNull XiniEditorLoad load, @NotNull XiniDocument document,
                   @NotNull FileKey file, @NotNull ActiveItems active, int offset, int branch) {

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
        final int start = document.unit().text().lines().lineStart(line);
        final int behind = behindBranch(context, document, active, line);
        final LoadedCaret caret = new LoadedCaret(context, load, document, file, active, offset,
                behind < 0 ? active.branchAt(start) : behind);
        return caret.isInForce(start) && caret.isTaken(caret.branch()) ? caret : null;
    }

    /**
     * Finds the branch that a line belongs to although it stands behind the branch's body: the body ends before the
     * blank lines and comments in front of the directive that closes it.
     *
     * @param context the request
     * @param document the document of the caret
     * @param active the conditions of the document
     * @param line the line of the caret
     * @return the index of that branch in the conditions, or {@code -1} when the line stands behind no body so
     */
    private static int behindBranch(@NotNull final FeatureContext context, @NotNull final XiniDocument document,
                                    @NotNull final ActiveItems active, final int line) {
        final LineMap lines = document.unit().text().lines();
        final int start = lines.lineStart(line);
        final int next = line + 1 < lines.lineCount() ? lines.lineStart(line + 1) : document.text().length();
        int last = -1;
        for (int index = 0; index < active.conditions().size(); index++) {
            final int end = active.conditions().get(index).body().end();
            if (end <= start && (last < 0 || end >= active.conditions().get(last).body().end())) {
                last = index;
            }
        }
        if (last < 0) {
            return -1;
        }
        final int end = active.conditions().get(last).body().end();
        for (SyntaxToken token = context.syntax().tree().root().firstToken(); token != null;
                token = token.nextToken()) {
            context.cancellation().checkCancelled();
            if (token.range().start() >= end && !token.kind().isTrivia() && !token.kind().isComment()
                    && !token.kind().isDocComment()) {
                return token.range().start() < next ? -1 : last;
            }
        }
        return -1;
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
        return this.isTaken(this.active.isActive(at) ? -1 : this.active.branchAt(at));
    }

    /**
     * Reports whether a branch and every branch around it are in force.
     *
     * @param branch index of the branch in the file's conditions, or -1 for none
     * @return whether none of them is decided as not taken
     */
    private boolean isTaken(int branch) {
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
