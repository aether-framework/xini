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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Tells what running one script may do, through every function, method and section function that it calls.
 *
 * <p>The answers come from the text: a call in a branch that never runs counts. A function counts as called where it is
 * named, also when it is passed on as a value. The value of a key that a script reads does not count; only a call
 * does.
 *
 * <ul>
 *     <li>{@code readsSecret}: the script reads a {@code secret} key by a static path, itself or in a callee.</li>
 *     <li>{@code readsDynamically}: the script looks up a key by name at run time, with {@code Section.get}.</li>
 *     <li>{@code usesHost}: the script calls a host function or uses a capability.</li>
 *     <li>{@code isVolatile}: a call may give another result each time, so the result cannot be kept.</li>
 *     <li>{@code writesOpen}: the script writes a key that is not {@code secret}, itself or through a {@code mut fn}
 *     that is not {@code secret} either.</li>
 * </ul>
 *
 * <p>Values are immutable and thread-safe.
 *
 * @param readsSecret whether a {@code secret} key is read
 * @param readsDynamically whether a key is looked up by name at run time
 * @param usesHost whether a host function or a capability is used
 * @param isVolatile whether a call may give another result each time
 * @param writesOpen whether a key that is not {@code secret} is written
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ScriptEffects
 */
@ApiStatus.Experimental
public record EffectSet(boolean readsSecret, boolean readsDynamically, boolean usesHost, boolean isVolatile,
                        boolean writesOpen) {

    /**
     * The effects of a script that does none of these things, and of a script that is not known.
     */
    @NotNull
    public static final EffectSet NONE = new EffectSet(false, false, false, false, false);
}
