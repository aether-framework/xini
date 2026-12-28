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

package de.splatgames.aether.xini.syntax.view.directive;

import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;

/**
 * Holds the directive union away from the interface initialization path.
 *
 * <p>The directive interface has default accessors, so record initialization initializes the interface first. Keeping
 * the record constructor references here prevents that initialization from reading a record's static descriptor.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DirectiveViewTypes {

    /**
     * Describes the disjoint union of all directive node views.
     */
    @NotNull
    static final ViewType<DirectiveView> TYPE = ViewType.union(
            ViewType.of(XiniKind.XINI_DIRECTIVE.kind(), XiniDirectiveView::new),
            ViewType.of(XiniKind.MODULE_DIRECTIVE.kind(), ModuleDirectiveView::new),
            ViewType.of(XiniKind.INCLUDE_DIRECTIVE.kind(), IncludeDirectiveView::new),
            ViewType.of(XiniKind.SCRIPTS_DIRECTIVE.kind(), ScriptsDirectiveView::new),
            ViewType.of(XiniKind.FEATURE_DIRECTIVE.kind(), FeatureDirectiveView::new),
            ViewType.of(XiniKind.DEFINE_DIRECTIVE.kind(), DefineDirectiveView::new),
            ViewType.of(XiniKind.UNDEF_DIRECTIVE.kind(), UndefDirectiveView::new),
            ViewType.of(XiniKind.KINDS.setOf(XiniKind.ERROR_DIRECTIVE,
                    XiniKind.WARNING_DIRECTIVE), MessageDirectiveView::new),
            ViewType.of(XiniKind.KINDS.setOf(XiniKind.REGION_DIRECTIVE,
                    XiniKind.ENDREGION_DIRECTIVE), RegionDirectiveView::new),
            ViewType.of(XiniKind.RESERVED_DIRECTIVE.kind(), ReservedDirectiveView::new));

    /**
     * Prevents instantiation of the descriptor holder.
     */
    private DirectiveViewTypes() {
    }
}
