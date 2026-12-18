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
package de.splatgames.aether.xini.internal.script;

import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.eval.ExecutorSetup;
import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import de.splatgames.aether.xini.runtime.eval.ScriptProgram;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.runtime.host.XiniCapabilities;
import de.splatgames.aether.xini.script.type.HostGrants;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Holds what a host grants the scripts of its loads: the policy and the factory of their executor.
 *
 * <p>The ceiling of the policy is the fallback that directory and module grants can lower; its grants and the factory
 * apply to every file of a load. A mode given without a policy is the shared policy of that ceiling without grants, so
 * two loaders configured alike stay equal.
 *
 * <p>A factory that names a policy of its own decides the policy: {@link #adopt()} takes it over when the host stated
 * none, and requires a stated policy to grant the same.
 *
 * <p>Policies and factories have no equality of their own, so two values are equal when they hold the same policy, the
 * same factory and agree on whether the policy was stated. The hash code and {@link #toString()} use only the ceiling,
 * the counts of the policy and whether the factory is the default; neither names a function, a variable or a value.
 *
 * @param policy policy of the host
 * @param factory factory of the executor of every load
 * @param stated whether the host gave a policy or a mode itself, rather than leaving the default or adopting one
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ScriptHost(@NotNull ScriptPolicy policy, @NotNull ScriptExecutorFactory factory, boolean stated) {

    /**
     * The policy of the mode {@link ScriptMode#ALLOW} without grants, shared so that equal settings stay equal.
     */
    @NotNull
    private static final ScriptPolicy ALLOW = ScriptPolicy.allow().build();

    /**
     * The settings of a host that says nothing: scripts are denied and run in the process.
     */
    @NotNull
    public static final ScriptHost DEFAULT = new ScriptHost(ScriptPolicy.deny(), ScriptExecutorFactory.inProcess(),
            false);

    /**
     * Requires both components.
     *
     * @throws NullPointerException if an argument is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ScriptHost {
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(factory, "factory");
    }

    /**
     * Returns a copy whose policy is the one of a mode without grants.
     *
     * @param mode ceiling of the policy
     * @return a new value with the same factory
     * @throws NullPointerException if {@code mode} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ScriptHost withMode(@NotNull final ScriptMode mode) {
        return new ScriptHost(switch (Objects.requireNonNull(mode, "mode")) {
            case DENY -> ScriptPolicy.deny();
            case TEXT -> ScriptPolicy.text();
            case ALLOW -> ALLOW;
        }, this.factory, true);
    }

    /**
     * Returns a copy with another policy.
     *
     * @param replacement policy of the host
     * @return a new value with the same factory
     * @throws NullPointerException if {@code replacement} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ScriptHost withPolicy(@NotNull final ScriptPolicy replacement) {
        return new ScriptHost(Objects.requireNonNull(replacement, "policy"), this.factory, true);
    }

    /**
     * Returns a copy with another executor factory.
     *
     * @param replacement factory of the executor of every load
     * @return a new value with the same policy
     * @throws NullPointerException if {@code replacement} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ScriptHost withFactory(@NotNull final ScriptExecutorFactory replacement) {
        return new ScriptHost(this.policy, Objects.requireNonNull(replacement, "factory"), this.stated);
    }

    /**
     * Returns the value whose policy is the one the factory decides, if it decides one.
     *
     * <p>Without a policy of the factory, or with the factory's policy already in place, this value is returned. When
     * the host stated no policy, the factory's policy replaces the default. When it stated one, both must have the same
     * ceiling and the same grants - functions with their signatures, clock, random, variables and writes - and the
     * factory's policy replaces the stated one, since it is the one the executors run with.
     *
     * @return this value, or a new value holding the factory's policy
     * @throws IllegalStateException if the stated policy differs from the factory's; the message names the ceilings,
     *                               the function and variable names and the grants that differ, never a value
     */
    @NotNull
    public ScriptHost adopt() {
        final ScriptPolicy decided = this.factory.policy();
        if (decided == null || decided == this.policy) {
            return this;
        }
        if (this.stated) {
            final List<String> differences = differences(this.policy, decided);
            if (!differences.isEmpty()) {
                throw new IllegalStateException("the loader's script policy differs from the executor's: "
                        + String.join("; ", differences));
            }
        }
        return new ScriptHost(decided, this.factory, this.stated);
    }

    /**
     * Lists what one policy grants and the other does not, by name only.
     *
     * @param loader policy stated to the loader
     * @param executor policy of the executor factory
     * @return the differences in a fixed order; empty if both grant the same
     */
    @NotNull
    private static List<String> differences(@NotNull final ScriptPolicy loader, @NotNull final ScriptPolicy executor) {
        final List<String> differences = new ArrayList<>();
        if (loader.ceiling() != executor.ceiling()) {
            differences.add("ceiling " + loader.ceiling().keyword() + " in the loader, "
                    + executor.ceiling().keyword() + " in the executor");
        }
        final HostGrants left = XiniCapabilities.grants(loader);
        final HostGrants right = XiniCapabilities.grants(executor);
        final Set<String> names = new TreeSet<>();
        left.functions().all().forEach(signature -> names.add(signature.name()));
        right.functions().all().forEach(signature -> names.add(signature.name()));
        for (final String name : names) {
            final HostSignature mine = left.functions().find(name);
            final HostSignature theirs = right.functions().find(name);
            if (theirs == null) {
                differences.add("function " + name + " only in the loader");
            } else if (mine == null) {
                differences.add("function " + name + " only in the executor");
            } else if (!mine.equals(theirs)) {
                differences.add("function " + name + " has another signature");
            }
        }
        if (left.grantsClock() != right.grantsClock()) {
            differences.add("clock " + (left.grantsClock() ? "only in the loader" : "only in the executor"));
        }
        if (left.grantsRandom() != right.grantsRandom()) {
            differences.add("random " + (left.grantsRandom() ? "only in the loader" : "only in the executor"));
        }
        final Set<String> variables = new TreeSet<>(left.variables());
        variables.addAll(right.variables());
        for (final String variable : variables) {
            if (!right.variables().contains(variable)) {
                differences.add("variable " + variable + " only in the loader");
            } else if (!left.variables().contains(variable)) {
                differences.add("variable " + variable + " only in the executor");
            }
        }
        if (differences.isEmpty() && !left.equals(right)) {
            differences.add("the write grants differ");
        }
        return differences;
    }

    /**
     * Returns the fallback ceiling of the host.
     *
     * @return the ceiling of the policy
     */
    @NotNull
    @Contract(pure = true)
    public ScriptMode ceiling() {
        return this.policy.ceiling();
    }

    /**
     * Returns the static grants against which the declarations of the files of a load are checked.
     *
     * @return the grants of the policy; {@link HostGrants#NONE} for a policy without grants
     */
    @NotNull
    public HostGrants grants() {
        return XiniCapabilities.grants(this.policy);
    }

    /**
     * Makes the executor of one load with the factory of the host.
     *
     * <p>The executor belongs to the owner of the factory; the caller uses it and never closes it unless the factory
     * is the default.
     *
     * @param program compiled scripts of the load
     * @return the executor the factory made
     * @throws NullPointerException if {@code program} is {@code null}
     * @throws IllegalStateException if the factory returned {@code null}
     * @throws RuntimeException whatever the factory throws, unchanged
     */
    @NotNull
    public ScriptExecutor open(@NotNull final ScriptProgram program) {
        final ExecutorSetup setup = ExecutorSetup.of(Objects.requireNonNull(program, "program"), this.policy);
        final ScriptExecutor executor = this.factory.create(setup);
        if (executor == null) {
            throw new IllegalStateException("the executor factory returned no executor");
        }
        return executor;
    }

    /**
     * Compares the policy and the factory by identity, since neither has an equality of its own, and the stated flag.
     *
     * @param other compared value
     * @return {@code true} for the same policy, the same factory and the same stated flag
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    @SuppressWarnings("ReferenceEquality")
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ScriptHost that && this.policy == that.policy
                && this.factory == that.factory && this.stated == that.stated);
    }

    /**
     * Hashes the ceiling and whether the factory is the default, without identity hashes.
     *
     * @return deterministic hash consistent with {@link #equals(Object)}
     */
    @Override
    public int hashCode() {
        return 31 * this.policy.ceiling().keyword().hashCode()
                + Boolean.hashCode(this.factory == ScriptExecutorFactory.inProcess());
    }

    /**
     * Names the ceiling, the counts of a policy with grants and a custom factory; never a name or a value.
     *
     * @return for example {@code DENY} or {@code ScriptPolicy[ALLOW, 1 functions, 0 variables], executor=custom}
     */
    @NotNull
    @Override
    public String toString() {
        final boolean plain = this.policy == ScriptPolicy.deny() || this.policy == ScriptPolicy.text()
                || this.policy == ALLOW;
        return (plain ? this.policy.ceiling().name() : this.policy.toString())
                + (this.factory == ScriptExecutorFactory.inProcess() ? "" : ", executor=custom");
    }
}
