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

package de.splatgames.aether.xini.script;

import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.model.load.XiniDocument;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Provides the structured script syntax associated with one loaded XINI document.
 *
 * <p>A loaded document may retain an opaque script body for lossless model operations. Script queries use this value to
 * expose a structured tree without replacing the document's own tree. A missing tree means the file is not eligible for
 * script analysis.
 *
 * <h2>Equality</h2>
 * Two instances are equal when their documents are equal and both either have or lack a structured tree. The tree is a
 * pure parse result and is deliberately excluded from structural equality.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe when the supplied document and tree are used according to their contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class ScriptSyntax {
    /**
     * Loaded document.
     */
    @NotNull private final XiniDocument document;
    /**
     * Structured syntax, or {@code null} when analysis is unavailable.
     */
    @Nullable private final SyntaxTree tree;

    /**
     * Stores one document and its optional structured tree.
     *
     * @param document loaded document
     * @param tree structured tree, or {@code null}
     * @throws NullPointerException if {@code document} is {@code null}
     */
    private ScriptSyntax(@NotNull final XiniDocument document, @Nullable final SyntaxTree tree) {
        this.document = Objects.requireNonNull(document, "document");
        this.tree = tree;
    }

    /**
     * Creates an unavailable script-syntax result for a document.
     *
     * @param document loaded document
     * @return result without a structured tree
     * @throws NullPointerException if {@code document} is {@code null}
     */
    @NotNull
    public static ScriptSyntax absent(@NotNull final XiniDocument document) {
        return new ScriptSyntax(document, null);
    }

    /**
     * Creates an available script-syntax result.
     *
     * @param document loaded document
     * @param tree structured script tree belonging to the document's source unit
     * @return result with the supplied tree
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ScriptSyntax of(@NotNull final XiniDocument document, @NotNull final SyntaxTree tree) {
        return new ScriptSyntax(document, Objects.requireNonNull(tree, "tree"));
    }

    /**
     * Returns the loaded document.
     *
     * @return loaded document
     */
    @NotNull
    public XiniDocument document() {
        return this.document;
    }

    /**
     * Returns the structured script tree when the file is eligible for analysis.
     *
     * @return structured tree, or {@code null} when script analysis is unavailable
     */
    @Nullable
    public SyntaxTree tree() {
        return this.tree;
    }

    /**
     * Reports whether the structured tree differs from the tree retained by the document.
     *
     * @return {@code true} when a separate structured parse is present
     */
    public boolean isReparsed() {
        return this.tree != null && this.tree != this.document.syntax();
    }

    /**
     * Compares the document and structured-tree presence.
     *
     * @param other candidate value
     * @return whether the values are structurally equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ScriptSyntax that
                && this.document.equals(that.document) && (this.tree == null) == (that.tree == null));
    }

    /**
     * Returns a hash consistent with structural equality.
     *
     * @return deterministic hash of the document and tree presence
     */
    @Override
    public int hashCode() {
        return 31 * this.document.hashCode() + (this.tree == null ? 0 : 1);
    }

    /**
     * Returns a bounded description without rendering source text.
     *
     * @return document identity and availability state
     */
    @NotNull
    @Override
    public String toString() {
        return "ScriptSyntax[document=" + this.document.unit().resource() + ", available=" + (this.tree != null)
                + ", reparsed=" + this.isReparsed() + ']';
    }
}
