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

package de.splatgames.aether.xini.syntax.view.script.statement;

import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Represents the closed set of structured script statement views.
 *
 * <p>Statements inspect direct syntax children and remain total over parser recovery. Implementations are immutable and
 * thread-safe, and their descriptions contain no source text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public sealed interface StmtView extends AstView permits LetStmtView, AssignStmtView, ExprStmtView, EmptyStmtView {

    /**
     * Describes every concrete statement in grammar order.
     */
    @NotNull
    @SuppressWarnings("ClassInitializationDeadlock")
    ViewType<StmtView> TYPE = ViewType.union(
            ViewType.of(XiniKind.LET_STMT.kind(), LetStmtView::new),
            ViewType.of(XiniKind.ASSIGN_STMT.kind(), AssignStmtView::new),
            ViewType.of(XiniKind.EXPR_STMT.kind(), ExprStmtView::new),
            ViewType.of(XiniKind.EMPTY_STMT.kind(), EmptyStmtView::new));

    /**
     * Reports whether the complete statement contains no recovery node.
     *
     * @return {@code true} when the subtree is free of errors
     */
    @Contract(pure = true)
    default boolean isWellFormed() {
        return !this.syntax().containsError();
    }
}
