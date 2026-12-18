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

package de.splatgames.aether.xini.runtime.compile;

import de.splatgames.aether.nodes.runtime.frame.Frame;
import org.jetbrains.annotations.NotNull;

/**
 * What a call can enter: an item function or a closure.
 *
 * <p>A value of a function type is always a callee. Callees are immutable once compiled code can reach them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Invocation
 */
interface Callee {

    /**
     * Returns the code of the function.
     *
     * @return compiled body
     */
    @NotNull
    Unit unit();

    /**
     * Stores what the function brings along, besides its arguments, into the frame of one call.
     *
     * @param frame frame opened by {@link #unit()}
     */
    void bind(@NotNull final Frame frame);
}
