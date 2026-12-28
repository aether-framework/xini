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

package de.splatgames.aether.xini.syntax.view.condition;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides typed access to a complete conditional group and its branches.
 *
 * <p>A consumer evaluates no part of a group for which {@link #isWellFormed()} returns {@code false}. Syntax accessors
 * nevertheless preserve recovered branches and an absent closer for formatting and editor tooling.
 *
 * <h2>Usage</h2>
 * Direct branch entries remain associated with the branch that contains them.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=readConditionalGroup :
 * final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(SourceText.of("app.xini",
 *         "[server]\n#if PROFILE == \"prod\"\nworkers = 32\n#else\nworkers = 2\n#endif\n")));
 * final SectionView server = new FileView(parse.tree().root()).sections().getFirst();
 * final ConditionalGroupView group = server.conditionalGroups().getFirst();
 * final List<String> keys = new ArrayList<>();
 * for (final ConditionalBranchView branch : group.branches()) {
 *     for (final EntryView entry : branch.entries()) {
 *         keys.add(branch.branchKind() + ":" + entry.keyPath().segments().getFirst().text());
 *     }
 * }
 * return String.join(" ", keys);   // IF:workers ELSE:workers
 * }
 * <!-- @formatter:on -->
 *
 * <p>The view is immutable and thread-safe.
 *
 * @param syntax wrapped {@code CONDITIONAL_GROUP} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ConditionalGroupView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<ConditionalGroupView> TYPE =
            ViewType.of(XiniKind.CONDITIONAL_GROUP.kind(), ConditionalGroupView::new);

    /**
     * Validates that the wrapped node is a conditional group without exposing source text.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} is not a {@code CONDITIONAL_GROUP} node
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ConditionalGroupView {
        syntax = ViewSupport.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.CONDITIONAL_GROUP),
                "CONDITIONAL_GROUP");
    }

    /**
     * Returns direct branch children in file order.
     *
     * @return a fresh unmodifiable list, including recovered branches
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<ConditionalBranchView> branches() {
        return this.children(ConditionalBranchView.TYPE);
    }

    /**
     * Returns the direct closing directive.
     *
     * @return endif directive, or {@code null} for an unclosed group
     */
    @Nullable
    @Contract(pure = true)
    public ConditionalDirectiveView endif() {
        final SyntaxNode node = this.syntax.child(XiniKind.ENDIF_DIRECTIVE.kind());
        return node == null ? null : ConditionalDirectiveView.TYPE.cast(node);
    }

    /**
     * Reports whether an endif directive closes this group.
     *
     * @return whether {@link #endif()} is present
     */
    @Contract(pure = true)
    public boolean isClosed() {
        return this.endif() != null;
    }

    /**
     * Validates branch order and every structural directive without evaluating conditions.
     *
     * @return whether the group is structurally safe to evaluate
     */
    @Contract(pure = true)
    public boolean isWellFormed() {
        final ConditionalDirectiveView end = this.endif();
        if (end == null || !end.isWellFormed() || end.form() != ConditionalDirectiveView.Form.ENDIF) {
            return false;
        }
        final List<ConditionalBranchView> branches = this.branches();
        if (branches.isEmpty() || branches.getFirst().branchKind() != ConditionalBranchView.Kind.IF) {
            return false;
        }
        boolean sawElse = false;
        for (int index = 0; index < branches.size(); index++) {
            final ConditionalBranchView branch = branches.get(index);
            final ConditionalDirectiveView directive = branch.directive();
            if (directive == null || !directive.isWellFormed()) {
                return false;
            }
            final ConditionalDirectiveView.Form form = directive.form();
            if (branch.branchKind() == ConditionalBranchView.Kind.IF && index != 0) {
                return false;
            }
            if (branch.branchKind() == ConditionalBranchView.Kind.IF
                    && form != ConditionalDirectiveView.Form.IF
                    && form != ConditionalDirectiveView.Form.IFDEF
                    && form != ConditionalDirectiveView.Form.IFNDEF) {
                return false;
            }
            if (branch.branchKind() == ConditionalBranchView.Kind.ELIF
                    && (sawElse || form != ConditionalDirectiveView.Form.ELIF
                    && form != ConditionalDirectiveView.Form.ELIFDEF
                    && form != ConditionalDirectiveView.Form.ELIFNDEF)) {
                return false;
            }
            if (branch.branchKind() == ConditionalBranchView.Kind.ELSE) {
                if (sawElse || form != ConditionalDirectiveView.Form.ELSE || index + 1 != branches.size()) {
                    return false;
                }
                sawElse = true;
            }
        }
        return true;
    }

    /**
     * Returns the kind and semantic range without source text.
     *
     * @return a bounded source-text-free description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return ViewSupport.describe("ConditionalGroupView", this.syntax);
    }
}
