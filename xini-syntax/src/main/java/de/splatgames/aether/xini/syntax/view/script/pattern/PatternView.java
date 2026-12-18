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

package de.splatgames.aether.xini.syntax.view.script.pattern;

import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Represents the closed set of structured script pattern views.
 *
 * <p>Views inspect direct children and remain total over recovered syntax: a missing or erroneous component appears as
 * {@code null} or is absent from a returned list. Every implementation is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public sealed interface PatternView extends AstView
        permits WildcardPatternView, LiteralPatternView, RangePatternView, BindingPatternView, NamePatternView,
        TupleStructPatternView, StructPatternView, TuplePatternView, OrPatternView {

    /**
     * Describes every concrete script pattern in grammar declaration order.
     */
    @NotNull
    @SuppressWarnings("ClassInitializationDeadlock")
    ViewType<PatternView> TYPE = ViewType.union(
            ViewType.of(XiniKind.WILDCARD_PATTERN.kind(), WildcardPatternView::new),
            ViewType.of(XiniKind.LITERAL_PATTERN.kind(), LiteralPatternView::new),
            ViewType.of(XiniKind.RANGE_PATTERN.kind(), RangePatternView::new),
            ViewType.of(XiniKind.BINDING_PATTERN.kind(), BindingPatternView::new),
            ViewType.of(XiniKind.NAME_PATTERN.kind(), NamePatternView::new),
            ViewType.of(XiniKind.TUPLE_STRUCT_PATTERN.kind(), TupleStructPatternView::new),
            ViewType.of(XiniKind.STRUCT_PATTERN.kind(), StructPatternView::new),
            ViewType.of(XiniKind.TUPLE_PATTERN.kind(), TuplePatternView::new),
            ViewType.of(XiniKind.OR_PATTERN.kind(), OrPatternView::new));

    /**
     * Reports whether the wrapped pattern contains no recovery node.
     *
     * @return {@code true} when the complete subtree contains no error
     */
    @Contract(pure = true)
    default boolean isWellFormed() {
        return !this.syntax().containsError();
    }
}
