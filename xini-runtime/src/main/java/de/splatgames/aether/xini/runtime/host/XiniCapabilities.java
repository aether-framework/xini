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

package de.splatgames.aether.xini.runtime.host;

import de.splatgames.aether.nodes.runtime.capability.Capability;
import de.splatgames.aether.nodes.runtime.capability.CapabilitySet;
import de.splatgames.aether.nodes.runtime.capability.GuestClock;
import de.splatgames.aether.nodes.runtime.capability.GuestEnvironment;
import de.splatgames.aether.nodes.runtime.capability.GuestRandom;
import de.splatgames.aether.xini.script.type.HostGrants;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Clock;
import java.util.List;
import java.util.Objects;

/**
 * Turns a {@link ScriptPolicy} into what a load checks and what a run holds.
 *
 * <p>{@link #grants(ScriptPolicy)} gives the static grants that the declarations of a file are checked against
 * when it loads: the signatures of the registered functions, whether clock and random numbers are granted, and the
 * names of the granted variables and which keys a {@code mut fn} may write. {@link #forLoad(ScriptPolicy)} gives
 * the capability set the scripts of one load run with. Both answer from the same policy, so a declaration that loads
 * finds its capability at run time.
 *
 * <p>The kinds are closed: a run holds at most the five interfaces of {@link #kinds()}, and only those the policy
 * grants. A policy is the only source of capabilities; no other kind reaches a script.
 *
 * <h2>Thread safety</h2>
 * The methods are stateless and thread-safe. The capability sets they return are immutable and may be shared by
 * every thread that runs scripts of the load.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ScriptPolicy
 */
@ApiStatus.Experimental
public final class XiniCapabilities {

    /**
     * The closed capability kinds, in the order of {@link #kinds()}.
     */
    @NotNull
    private static final @Unmodifiable List<Class<? extends Capability>> KINDS =
            List.of(HostBindings.class, GuestClock.class, GuestRandom.class, GuestEnvironment.class, KeyWrites.class);

    /**
     * Prevents construction of the static entry points.
     *
     * @throws AssertionError always
     */
    private XiniCapabilities() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the capability kinds a script run can hold.
     *
     * @return {@link HostBindings}, {@link GuestClock}, {@link GuestRandom}, {@link GuestEnvironment} and
     *     {@link KeyWrites}, in this order
     */
    @NotNull
    @Contract(pure = true)
    public static @Unmodifiable List<Class<? extends Capability>> kinds() {
        return KINDS;
    }

    /**
     * Returns the static grants of a policy, against which the declarations of a file are checked at load.
     *
     * @param policy the policy
     * @return the signatures of the registered functions, the clock and random flags, the names of all granted
     *     variables and the write grants; {@link HostGrants#NONE} for a policy without grants
     * @throws NullPointerException if {@code policy} is {@code null}
     */
    @NotNull
    public static HostGrants grants(@NotNull final ScriptPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        if (!policy.grantsAnything()) {
            return HostGrants.NONE;
        }
        HostGrants grants = HostGrants.NONE.withFunctions(policy.functions().signatures());
        if (policy.clockOrNull() != null) {
            grants = grants.withClock();
        }
        if (policy.grantsRandom()) {
            grants = grants.withRandom();
        }
        return withWrites(grants.withVariables(policy.variables()), policy);
    }

    /**
     * Adds the write grants of a policy to static grants.
     *
     * @param grants the grants to extend
     * @param policy the policy
     * @return the grants with every key writable, with the prefixes of the policy, or unchanged
     */
    @NotNull
    private static HostGrants withWrites(@NotNull final HostGrants grants, @NotNull final ScriptPolicy policy) {
        if (policy.grantsAllWrites()) {
            return grants.withWrites();
        }
        return policy.writePrefixes().isEmpty() ? grants : grants.withWritesBelow(policy.writePrefixes());
    }

    /**
     * Returns the capabilities the scripts of one load run with.
     *
     * <p>The set holds exactly the granted kinds: {@link HostBindings} when a function is registered,
     * {@link GuestClock} reading the instant of the granted clock, {@link GuestRandom} as a new stream at the seed
     * that every thread of the load shares, and {@link GuestEnvironment} answering the granted names only, with the
     * values the policy read when it was built, and {@link KeyWrites} covering the granted keys exactly when the policy
     * grants a write. Each call starts a new random stream, so every load draws the same
     * numbers from the same seed.
     *
     * @param policy the policy
     * @return the capabilities; {@link CapabilitySet#none()} for a policy without grants
     * @throws NullPointerException if {@code policy} is {@code null}
     */
    @NotNull
    public static CapabilitySet forLoad(@NotNull final ScriptPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        if (!policy.grantsAnything()) {
            return CapabilitySet.none();
        }
        final CapabilitySet.Builder builder = CapabilitySet.builder();
        if (!policy.functions().signatures().isEmpty()) {
            builder.grant(HostBindings.class, policy.functions());
        }
        final Clock clock = policy.clockOrNull();
        if (clock != null) {
            builder.grant(GuestClock.class, clock::instant);
        }
        if (policy.grantsRandom()) {
            builder.grant(GuestRandom.class, new LockedRandom(policy.seed()));
        }
        if (!policy.variables().isEmpty()) {
            builder.grant(GuestEnvironment.class, GuestEnvironment.of(policy.values()));
        }
        if (policy.grantsWrites()) {
            builder.grant(KeyWrites.class, new WriteGrant(withWrites(HostGrants.NONE, policy)));
        }
        return builder.build();
    }
}
