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

package de.splatgames.aether.xini.syntax.view.script.type;

import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Represents the closed set of script type views.
 *
 * <p>Types are syntax projections only; they do not resolve names or establish semantic type identity. Implementations
 * are immutable, thread-safe and total over recovered syntax.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public sealed interface TypeView extends AstView permits NamedTypeView, TupleTypeView, ParenTypeView, FunctionTypeView {

    /**
     * Describes every concrete script type in grammar order.
     */
    @NotNull
    @SuppressWarnings("ClassInitializationDeadlock")
    ViewType<TypeView> TYPE = ViewType.union(
            ViewType.of(XiniKind.TYPE_REFERENCE.kind(), NamedTypeView::new),
            ViewType.of(XiniKind.TUPLE_TYPE.kind(), TupleTypeView::new),
            ViewType.of(XiniKind.PAREN_TYPE.kind(), ParenTypeView::new),
            ViewType.of(XiniKind.FUNCTION_TYPE.kind(), FunctionTypeView::new));

    /**
     * Returns the number of direct optional markers applied to this type.
     *
     * @return non-negative direct question-mark count
     */
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    int optionalMarks();

    /**
     * Reports whether the complete type contains no recovery node.
     *
     * @return {@code true} when the subtree is free of errors
     */
    @Contract(pure = true)
    default boolean isWellFormed() {
        return !this.syntax().containsError();
    }
}
