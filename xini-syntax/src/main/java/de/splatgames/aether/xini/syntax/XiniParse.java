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

package de.splatgames.aether.xini.syntax;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Holds the lossless tree and diagnostics produced by one XINI parse.
 *
 * <p>The tree root has kind {@code FILE}, and its complete text equals the source unit's decoded text even after
 * recovery or a reporting-policy frontend abort. Diagnostics include lexer, parser and marker-comment diagnostics in
 * location order and are not capped. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class XiniParse {

    /**
     * Language instance that performed the parse.
     */
    @NotNull
    private final XiniLanguage language;
    /**
     * Caller-owned source unit represented by the tree.
     */
    @NotNull
    private final SourceUnit unit;
    /**
     * Lossless immutable syntax tree.
     */
    @NotNull
    private final SyntaxTree tree;
    /**
     * Finished diagnostics sorted by location.
     */
    @NotNull
    private final DiagnosticList diagnostics;
    /**
     * XINI-owned classification of the completed input.
     */
    @NotNull
    private final InputStatus status;

    /**
     * Stores one completed parse after validating all components.
     *
     * @param language language that parsed the source
     * @param unit parsed source unit
     * @param tree lossless syntax tree
     * @param diagnostics finished sorted diagnostics
     * @param status XINI-owned input classification
     * @throws NullPointerException if an argument is {@code null}
     */
    XiniParse(@NotNull final XiniLanguage language,
              @NotNull final SourceUnit unit,
              @NotNull final SyntaxTree tree,
              @NotNull final DiagnosticList diagnostics,
              @NotNull final InputStatus status) {
        this.language = Objects.requireNonNull(language, "language");
        this.unit = Objects.requireNonNull(unit, "unit");
        this.tree = Objects.requireNonNull(tree, "tree");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.status = Objects.requireNonNull(status, "status");
    }

    /**
     * Returns the immutable language instance that performed the parse.
     *
     * @return the parsing language
     */
    @NotNull
    @Contract(pure = true)
    public XiniLanguage language() {
        return this.language;
    }

    /**
     * Returns the source unit represented by the tree.
     *
     * @return the exact caller-owned unit
     */
    @NotNull
    @Contract(pure = true)
    public SourceUnit unit() {
        return this.unit;
    }

    /**
     * Returns the lossless syntax tree rooted at {@code FILE}.
     *
     * @return the immutable tree
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxTree tree() {
        return this.tree;
    }

    /**
     * Returns all lexer, parser and marker-comment diagnostics sorted by location.
     *
     * @return the immutable finished diagnostic list
     */
    @NotNull
    @Contract(pure = true)
    public DiagnosticList diagnostics() {
        return this.diagnostics;
    }

    /**
     * Returns XINI's classification of the completed input.
     *
     * <p>{@link InputStatus#COMPLETE COMPLETE} means that the input has no error and contains at least one significant
     * token. {@link InputStatus#EMPTY EMPTY} means that only trivia is present.
     * {@link InputStatus#INCOMPLETE INCOMPLETE} means that no limit was reached and every error describes a
     * construct left open at the end, so appending text can complete it. {@link InputStatus#INVALID INVALID} means that
     * the input has another error or exceeded a limit.
     * Warnings do not affect the status.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=parseStatus :
     *         final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(
     *                 SourceText.of("fragment.xini", "items = [1,\n")));
     *         return switch (parse.status()) {
     *             case COMPLETE -> "ready";
     *             case EMPTY -> "empty";
     *             case INCOMPLETE -> "continue";
     *             case INVALID -> "reject";
     *         };
     * }
     * <!-- @formatter:on -->
     *
     * @return the XINI-owned input status
     */
    @NotNull
    @Contract(pure = true)
    public InputStatus status() {
        return this.status;
    }

    /**
     * Reports whether any diagnostic has effective error severity.
     *
     * @return {@code true} when the diagnostic list contains an error
     */
    @Contract(pure = true)
    public boolean hasErrors() {
        return this.diagnostics.hasErrors();
    }

    /**
     * Returns source metadata and diagnostic counts without source or message text.
     *
     * @return a bounded parse summary safe for logs and diagnostics
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        final String variant = this.language.level() == XiniLevel.XINI
                ? "xini" : this.language.options().profile().id();
        return "XiniParse[xini " + variant + ", unit=" + this.unit.name()
                + ", length=" + this.unit.text().length() + ", diagnostics=" + this.diagnostics.size()
                + ", errors=" + this.hasErrors() + ", status=" + this.status.name() + ']';
    }
}
