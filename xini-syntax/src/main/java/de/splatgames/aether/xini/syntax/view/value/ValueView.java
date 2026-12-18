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

package de.splatgames.aether.xini.syntax.view.value;

import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import org.jetbrains.annotations.NotNull;

/**
 * Represents the closed set of parsed value forms.
 *
 * <p>INI level has one plain form. XINI level adds quoted strings, lists, maps and computed values. The descriptor is a
 * union so callers can cast a syntax node without knowing its concrete value record. Implementations are immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public sealed interface ValueView extends AstView
        permits PlainValueView, StringValueView, ListValueView, MapValueView, ComputedValueView {

    /**
     * Describes every concrete value form in declaration order.
     */
    @NotNull
    ViewType<ValueView> TYPE = ViewType.union(
            PlainValueView.TYPE, StringValueView.TYPE, ListValueView.TYPE, MapValueView.TYPE, ComputedValueView.TYPE);
}
