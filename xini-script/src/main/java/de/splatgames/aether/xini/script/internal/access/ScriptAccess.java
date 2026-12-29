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
package de.splatgames.aether.xini.script.internal.access;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.script.EffectSet;
import de.splatgames.aether.xini.script.ItemRef;
import de.splatgames.aether.xini.script.KeyDependencies;
import de.splatgames.aether.xini.script.ScriptEffects;
import de.splatgames.aether.xini.script.ScriptForms;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import org.jetbrains.annotations.NotNull;

import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Gives the script implementation the factories of the analysis results, which the public API does not show.
 *
 * <p>The root package keeps the factories of its analysis results to itself. It registers its own implementation of
 * {@link Calls} when {@link EffectSet} is initialized, which the first call here makes sure of by reading
 * {@link EffectSet#NONE}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class ScriptAccess {

    /**
     * Implementation registered by the public package, or {@code null} before its first use.
     */
    private static volatile Calls calls;

    /**
     * Prevents construction.
     *
     * @throws AssertionError always
     */
    private ScriptAccess() {
        throw new AssertionError("no instances");
    }

    /**
     * Accepts the implementation of the public package.
     *
     * <p>Only an implementation from the package of {@link EffectSet} is accepted, and only once. EffectSet registers
     * it while it is initialized; an implementation from another package is refused and changes nothing, so it can
     * neither replace the implementation nor keep EffectSet from initializing.
     *
     * <p>The check tells packages apart by name, which is all the class path offers: a class that another jar declares
     * in the same package passes it. It keeps a mistaken caller out and is no defence against code that shares the
     * class path.
     *
     * @param implementation implementation inside the public package
     * @throws NullPointerException if {@code implementation} is {@code null}
     * @throws IllegalArgumentException if {@code implementation} lies in another package
     * @throws IllegalStateException if an implementation is registered already
     */
    public static synchronized void register(@NotNull final Calls implementation) {
        if (!Objects.requireNonNull(implementation, "implementation").getClass().getPackageName()
                .equals(EffectSet.class.getPackageName())) {
            throw new IllegalArgumentException("only EffectSet registers this access");
        }
        if (ScriptAccess.calls != null) {
            throw new IllegalStateException("access is registered already");
        }
        ScriptAccess.calls = implementation;
    }

    /**
     * Returns the registered implementation, after initializing the public package if necessary.
     *
     * @return registered implementation
     */
    @NotNull
    private static Calls calls() {
        final Calls registered = ScriptAccess.calls;
        if (registered != null) {
            return registered;
        }
        // Reading the constant initializes EffectSet, which registers the implementation. The module reaches no
        // reflection API, so java.lang.invoke cannot do it.
        Objects.requireNonNull(EffectSet.NONE, "NONE");
        return Objects.requireNonNull(ScriptAccess.calls, "EffectSet registers no implementation");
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
    @NotNull
    public static KeyDependencies dependencies(@NotNull final List<KeyDefinition> definitions,
            @NotNull final BitSet values, @NotNull final int[][] edges, @NotNull final BitSet cyclic) {
        return calls().dependencies(definitions, values, edges, cyclic);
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
    @NotNull
    public static ScriptEffects effects(@NotNull final Map<KeyDefinition, EffectSet> keys,
            @NotNull final Map<ItemRef, EffectSet> items, @NotNull final Set<KeyDefinition> declared,
            @NotNull final Map<KeyDefinition, List<XiniPath>> writes,
            @NotNull final Map<KeyDefinition, List<KeyDefinition>> writingCalls) {
        return calls().effects(keys, items, declared, writes, writingCalls);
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
    @NotNull
    public static ScriptForms forms(@NotNull final List<ScriptForms.Form> forms,
            @NotNull final Map<XiniPath, ScriptForms.Form> winners,
            @NotNull final Map<XiniPath, List<ScriptForms.Reader>> readers) {
        return calls().forms(forms, winners, readers);
    }

    /**
     * Members of the public package that the bridge reaches.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public interface Calls {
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
        @NotNull
        KeyDependencies dependencies(@NotNull final List<KeyDefinition> definitions, @NotNull final BitSet values,
                @NotNull final int[][] edges, @NotNull final BitSet cyclic);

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
        @NotNull
        ScriptEffects effects(@NotNull final Map<KeyDefinition, EffectSet> keys,
                @NotNull final Map<ItemRef, EffectSet> items, @NotNull final Set<KeyDefinition> declared,
                @NotNull final Map<KeyDefinition, List<XiniPath>> writes,
                @NotNull final Map<KeyDefinition, List<KeyDefinition>> writingCalls);

        /**
         * Creates the forms of the script keys.
         *
         * @param forms forms in source order
         * @param winners the deciding form per path
         * @param readers readers per path
         * @return new immutable forms
         * @throws NullPointerException if an argument, a key or a value is {@code null}
         */
        @NotNull
        ScriptForms forms(@NotNull final List<ScriptForms.Form> forms,
                @NotNull final Map<XiniPath, ScriptForms.Form> winners,
                @NotNull final Map<XiniPath, List<ScriptForms.Reader>> readers);
    }
}
