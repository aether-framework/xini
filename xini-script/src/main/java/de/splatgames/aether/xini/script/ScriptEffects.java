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
import de.splatgames.aether.xini.script.name.KeyDefinition;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Tells what the scripts of a load may do, and which of them say {@code secret} themselves.
 *
 * <p>Every script of a file that runs scripts is described: computed values, section functions and checks, also a
 * definition that a later file overrides, and every function and method of a {@code script} block. A script that is not
 * known has no effect.
 *
 * <p>Instances are immutable and thread-safe. Two are equal when they give the same answers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniScriptQueries#SCRIPT_EFFECTS
 * @see EffectSet
 */
@ApiStatus.Experimental
public final class ScriptEffects {

    /**
     * Effects of the section scripts that have any, by definition.
     */
    @NotNull private final Map<KeyDefinition, EffectSet> keys;
    /**
     * Effects of the items that have any.
     */
    @NotNull private final Map<ItemRef, EffectSet> items;
    /**
     * Section scripts whose own file says {@code secret}.
     */
    @NotNull private final Set<KeyDefinition> declared;
    /**
     * Direct writes of the section scripts that have any, in the order of the text.
     */
    @NotNull private final Map<KeyDefinition, List<XiniPath>> writes;
    /**
     * Direct calls of a {@code mut fn} by the section scripts that make any, in the order of the text.
     */
    @NotNull private final Map<KeyDefinition, List<KeyDefinition>> writingCalls;

    /**
     * Copies the answers and drops those without an effect.
     *
     * @param keys effects of section scripts
     * @param items effects of items
     * @param declared section scripts that say {@code secret}
     * @param writes direct writes of section scripts
     * @param writingCalls direct calls of a {@code mut fn} by section scripts
     */
    private ScriptEffects(@NotNull final Map<KeyDefinition, EffectSet> keys,
                          @NotNull final Map<ItemRef, EffectSet> items, @NotNull final Set<KeyDefinition> declared,
                          @NotNull final Map<KeyDefinition, List<XiniPath>> writes,
                          @NotNull final Map<KeyDefinition, List<KeyDefinition>> writingCalls) {
        this.keys = HashMap.newHashMap(keys.size());
        keys.forEach((key, effects) -> {
            if (!effects.equals(EffectSet.NONE)) {
                this.keys.put(Objects.requireNonNull(key, "key"), effects);
            }
        });
        this.items = HashMap.newHashMap(items.size());
        items.forEach((item, effects) -> {
            if (!effects.equals(EffectSet.NONE)) {
                this.items.put(Objects.requireNonNull(item, "item"), effects);
            }
        });
        this.declared = new HashSet<>(declared);
        this.writes = HashMap.newHashMap(writes.size());
        writes.forEach((key, paths) -> {
            if (!paths.isEmpty()) {
                this.writes.put(Objects.requireNonNull(key, "key"), List.copyOf(paths));
            }
        });
        this.writingCalls = HashMap.newHashMap(writingCalls.size());
        writingCalls.forEach((key, callees) -> {
            if (!callees.isEmpty()) {
                this.writingCalls.put(Objects.requireNonNull(key, "key"), List.copyOf(callees));
            }
        });
    }

    /**
     * Creates the result of the analysis.
     *
     * <p>This factory is public only for the query implementation. Callers obtain an instance from
     * {@link XiniScriptQueries#SCRIPT_EFFECTS}.
     *
     * @param keys effects of section scripts by definition
     * @param items effects of items
     * @param declared section scripts whose own file says {@code secret}
     * @return an immutable copy
     * @throws NullPointerException if an argument, a key or a value is {@code null}
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @NotNull
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public static ScriptEffects create(@NotNull final Map<KeyDefinition, EffectSet> keys,
                                       @NotNull final Map<ItemRef, EffectSet> items,
                                       @NotNull final Set<KeyDefinition> declared) {
        return create(keys, items, declared, Map.of(), Map.of());
    }

    /**
     * Creates the result of the analysis, with the direct writes and calls of a {@code mut fn}.
     *
     * <p>This factory is public only for the query implementation. Callers obtain an instance from
     * {@link XiniScriptQueries#SCRIPT_EFFECTS}.
     *
     * @param keys effects of section scripts by definition
     * @param items effects of items
     * @param declared section scripts whose own file says {@code secret}
     * @param writes the keys each section script writes itself, in the order of the text
     * @param writingCalls the {@code mut fn} each section script calls itself, in the order of the text
     * @return an immutable copy
     * @throws NullPointerException if an argument, a key, a value or an element is {@code null}
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @NotNull
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public static ScriptEffects create(@NotNull final Map<KeyDefinition, EffectSet> keys,
                                       @NotNull final Map<ItemRef, EffectSet> items,
                                       @NotNull final Set<KeyDefinition> declared,
                                       @NotNull final Map<KeyDefinition, List<XiniPath>> writes,
                                       @NotNull final Map<KeyDefinition, List<KeyDefinition>> writingCalls) {
        return new ScriptEffects(Objects.requireNonNull(keys, "keys"), Objects.requireNonNull(items, "items"),
                Objects.requireNonNull(declared, "declared"), Objects.requireNonNull(writes, "writes"),
                Objects.requireNonNull(writingCalls, "writingCalls"));
    }

    /**
     * Returns the effects of a computed value, section function or check.
     *
     * @param definition the file and the path of the script
     * @return its effects; {@link EffectSet#NONE} for a script that is not known
     * @throws NullPointerException if {@code definition} is {@code null}
     */
    @NotNull
    public EffectSet of(@NotNull final KeyDefinition definition) {
        return this.keys.getOrDefault(Objects.requireNonNull(definition, "definition"), EffectSet.NONE);
    }

    /**
     * Returns the effects of a function or method of a {@code script} block.
     *
     * @param item the item
     * @return its effects; {@link EffectSet#NONE} for an item that is not known
     * @throws NullPointerException if {@code item} is {@code null}
     */
    @NotNull
    public EffectSet of(@NotNull final ItemRef item) {
        return this.items.getOrDefault(Objects.requireNonNull(item, "item"), EffectSet.NONE);
    }

    /**
     * Reports whether a section script says {@code secret} in its own file.
     *
     * <p>The word counts on the definition itself and on a section header of the same file around it. A mark that
     * another file writes on the same path makes the value secret, but does not count here.
     *
     * @param definition the file and the path of the script
     * @return whether the own file marks it; {@code false} for a script that is not known
     * @throws NullPointerException if {@code definition} is {@code null}
     */
    public boolean declaresSecret(@NotNull final KeyDefinition definition) {
        return this.declared.contains(Objects.requireNonNull(definition, "definition"));
    }

    /**
     * Returns the keys a section script writes itself.
     *
     * <p>Each write of the body is listed once, in the order of the text, so a key written twice is listed twice.
     * What a called {@code mut fn} writes is not listed; {@link #writingCalls(KeyDefinition)} names those functions.
     *
     * @param definition the file and the path of the script
     * @return the written keys; empty for a script that writes none or is not known
     * @throws NullPointerException if {@code definition} is {@code null}
     */
    @NotNull
    public @Unmodifiable List<XiniPath> writes(@NotNull final KeyDefinition definition) {
        return this.writes.getOrDefault(Objects.requireNonNull(definition, "definition"), List.of());
    }

    /**
     * Returns the {@code mut fn} that a section script calls itself.
     *
     * <p>Each call of the body is listed once, in the order of the text, as the definition that supplies the function
     * in the whole load; a recursive call is listed like any other. Calls of a section function that is not a
     * {@code mut fn} are left out, and so is what the called functions call.
     *
     * @param definition the file and the path of the script
     * @return the called {@code mut fn}; empty for a script that calls none or is not known
     * @throws NullPointerException if {@code definition} is {@code null}
     */
    @NotNull
    public @Unmodifiable List<KeyDefinition> writingCalls(@NotNull final KeyDefinition definition) {
        return this.writingCalls.getOrDefault(Objects.requireNonNull(definition, "definition"), List.of());
    }

    /**
     * Compares the answers.
     *
     * @param other value to compare
     * @return whether both give the same answers
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ScriptEffects that && this.keys.equals(that.keys)
                && this.items.equals(that.items) && this.declared.equals(that.declared)
                && this.writes.equals(that.writes) && this.writingCalls.equals(that.writingCalls));
    }

    /**
     * Returns a structural hash.
     *
     * @return hash of the answers
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.keys, this.items, this.declared, this.writes, this.writingCalls);
    }

    /**
     * Describes the size of the answers without a path or a name.
     *
     * @return bounded description
     */
    @NotNull
    @Override
    public String toString() {
        return "ScriptEffects[" + this.keys.size() + " scripts and " + this.items.size() + " items with effects, "
                + this.declared.size() + " say secret]";
    }
}
