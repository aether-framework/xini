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

package de.splatgames.aether.xini.syntax.view.script.declaration;

import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Represents the closed set of declarations accepted by a script item block.
 *
 * <p>Item views expose syntax only and do not resolve names, check types or evaluate initializers. Implementations are
 * immutable, thread-safe and total over recovery.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public sealed interface ScriptItemView extends AstView
        permits FnDeclView, StructDeclView, EnumDeclView, ConstDeclView, TypeAliasDeclView, ImplDeclView, UseDeclView,
        ExternFnDeclView, ExternCapabilityDeclView {

    /**
     * Describes every concrete script item in grammar order.
     */
    @NotNull
    @SuppressWarnings("ClassInitializationDeadlock")
    ViewType<ScriptItemView> TYPE = ViewType.union(
            ViewType.of(XiniKind.FN_DECL.kind(), FnDeclView::new),
            ViewType.of(XiniKind.STRUCT_DECL.kind(), StructDeclView::new),
            ViewType.of(XiniKind.ENUM_DECL.kind(), EnumDeclView::new),
            ViewType.of(XiniKind.CONST_DECL.kind(), ConstDeclView::new),
            ViewType.of(XiniKind.TYPE_ALIAS_DECL.kind(), TypeAliasDeclView::new),
            ViewType.of(XiniKind.IMPL_DECL.kind(), ImplDeclView::new),
            ViewType.of(XiniKind.USE_DECL.kind(), UseDeclView::new),
            ViewType.of(XiniKind.EXTERN_FN_DECL.kind(), ExternFnDeclView::new),
            ViewType.of(XiniKind.EXTERN_CAPABILITY_DECL.kind(), ExternCapabilityDeclView::new));

    /**
     * Returns direct attributes in document order.
     *
     * @return a fresh unmodifiable attribute list
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    @Unmodifiable List<AttributeView> attributes();

    /**
     * Reports whether the complete declaration contains no recovery node.
     *
     * @return {@code true} when the subtree is free of errors
     */
    @Contract(pure = true)
    default boolean isWellFormed() {
        return !this.syntax().containsError();
    }
}
