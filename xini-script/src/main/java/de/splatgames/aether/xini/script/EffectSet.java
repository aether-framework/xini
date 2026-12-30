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

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.script.internal.access.ScriptAccess;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

    static {
        ScriptAccess.register(new Calls());
    }

    /**
     * The effects of a script that does none of these things, and of a script that is not known.
     */
    @NotNull
    public static final EffectSet NONE = new EffectSet(false, false, false, false, false);

    /**
     * Gives the script implementation the factories of the package {@code script} that the public API does not show.
     *
     * <p>It lives here because reading {@link #NONE} initializes this type, which is how {@link ScriptAccess} makes
     * sure of the registration without a reflection API.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @SuppressWarnings("removal") // the factories leave the public API in 1.0, not this code
    private static final class Calls implements ScriptAccess.Calls {

        /**
         * Creates the implementation that {@link ScriptAccess} holds.
         */
        Calls() {
        }

        /**
         * Creates the dependency graph of the script keys.
         *
         * @param definitions key definitions in node order
         * @param values nodes whose definition has a value
         * @param edges outgoing edges per node
         * @param cyclic nodes on a cycle
         * @return new immutable dependencies
         * @throws IllegalArgumentException if the number of definitions differs from the number of nodes in {@code
         *         edges}
         * @throws NullPointerException if an argument is {@code null}
         */
        @Override
        @NotNull
        public KeyDependencies dependencies(@NotNull final List<KeyDefinition> definitions,
                @NotNull final BitSet values, @NotNull final int[][] edges, @NotNull final BitSet cyclic) {
            return KeyDependencies.create(definitions, values, edges, cyclic);
        }

        /**
         * Creates the effects of the script keys and items.
         *
         * @param keys effects per key
         * @param items effects per item
         * @param declared keys declared {@code secret}
         * @param writes paths each key writes
         * @param writingCalls keys whose calls write
         * @return new immutable effects
         * @throws NullPointerException if an argument, a key, a value or an element is {@code null}
         */
        @Override
        @NotNull
        public ScriptEffects effects(@NotNull final Map<KeyDefinition, EffectSet> keys,
                @NotNull final Map<ItemRef, EffectSet> items, @NotNull final Set<KeyDefinition> declared,
                @NotNull final Map<KeyDefinition, List<XiniPath>> writes,
                @NotNull final Map<KeyDefinition, List<KeyDefinition>> writingCalls) {
            return ScriptEffects.create(keys, items, declared, writes, writingCalls);
        }

        /**
         * Creates the forms of the script keys.
         *
         * @param forms forms in source order
         * @param winners the deciding form per path
         * @param readers readers per path
         * @return new immutable forms
         * @throws NullPointerException if an argument, a key or a value is {@code null}
         */
        @Override
        @NotNull
        public ScriptForms forms(@NotNull final List<ScriptForms.Form> forms,
                @NotNull final Map<XiniPath, ScriptForms.Form> winners,
                @NotNull final Map<XiniPath, List<ScriptForms.Reader>> readers) {
            return ScriptForms.create(forms, winners, readers);
        }
    }
}
