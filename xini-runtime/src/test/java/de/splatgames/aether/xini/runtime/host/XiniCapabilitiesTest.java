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
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostGrants;
import de.splatgames.aether.xini.script.type.HostSignature;
import de.splatgames.aether.xini.script.type.HostSignatures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies how a script policy becomes the static grants of a load and the capabilities of a run.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniCapabilitiesTest {

    /**
     * A signature without parameters used where any registration will do.
     */
    private static final HostSignature ANSWER = HostSignature.of("answer", FunctionResultType.of(XiniType.INT));

    /**
     * A host function that never needs to run in these tests.
     */
    private static final HostFunction NOTHING = call -> HostResult.none();

    /**
     * A clock that stands at one instant.
     */
    private static final Clock FIXED = Clock.fixed(Instant.parse("2026-12-16T10:15:30Z"), ZoneOffset.UTC);

    /**
     * The name of a variable no machine that runs the tests defines.
     */
    private static final String ABSENT = "XINI_TEST_VARIABLE_THAT_IS_NEVER_SET";

    @Test
    @DisplayName("the closed kinds are host functions, clock, random, environment and key writes")
    void kindsAreClosed() {
        assertThat(XiniCapabilities.kinds()).containsExactly(
                HostBindings.class, GuestClock.class, GuestRandom.class, GuestEnvironment.class, KeyWrites.class);
    }

    @Test
    @DisplayName("a policy without grants yields no capabilities and no grants")
    void noGrantsNoCapabilities() {
        assertAll(
                () -> assertThat(XiniCapabilities.forLoad(ScriptPolicy.deny())).isSameAs(CapabilitySet.none()),
                () -> assertThat(XiniCapabilities.forLoad(ScriptPolicy.text())).isSameAs(CapabilitySet.none()),
                () -> assertThat(XiniCapabilities.forLoad(ScriptPolicy.allow().build()))
                        .isSameAs(CapabilitySet.none()),
                () -> assertThat(XiniCapabilities.grants(ScriptPolicy.deny())).isEqualTo(HostGrants.NONE),
                () -> assertThat(XiniCapabilities.grants(ScriptPolicy.allow().build())).isEqualTo(HostGrants.NONE));
    }

    @Test
    @DisplayName("every combination of grants yields exactly the granted kinds and the matching static grants")
    void everyCombination() {
        for (int mask = 0; mask < 48; mask++) {
            final ScriptPolicy.Builder builder = ScriptPolicy.allow();
            final List<Class<? extends Capability>> expected = new ArrayList<>();
            HostGrants grants = HostGrants.NONE;
            if ((mask & 1) != 0) {
                builder.function(ANSWER, NOTHING);
                expected.add(HostBindings.class);
                grants = grants.withFunctions(HostSignatures.of(List.of(ANSWER)));
            }
            if ((mask & 2) != 0) {
                builder.clock(FIXED);
                expected.add(GuestClock.class);
                grants = grants.withClock();
            }
            if ((mask & 4) != 0) {
                builder.random(11L);
                expected.add(GuestRandom.class);
                grants = grants.withRandom();
            }
            if ((mask & 8) != 0) {
                builder.environment(Map.of("A", "1")).environment(Set.of(ABSENT));
                expected.add(GuestEnvironment.class);
                grants = grants.withVariables(List.of("A", ABSENT));
            }
            if ((mask & 48) == 16) {
                builder.allowWrites();
                expected.add(KeyWrites.class);
                grants = grants.withWrites();
            } else if ((mask & 48) == 32) {
                builder.allowWritesBelow("b.c").allowWritesBelow("a");
                expected.add(KeyWrites.class);
                grants = grants.withWritesBelow(List.of(XiniPath.parse("a"), XiniPath.parse("b.c")));
            }
            final ScriptPolicy policy = builder.build();
            final CapabilitySet capabilities = XiniCapabilities.forLoad(policy);
            final int combination = mask;
            final HostGrants expectedGrants = grants;

            assertAll("combination " + combination,
                    () -> assertThat(XiniCapabilities.kinds()).containsAll(capabilities.types()),
                    () -> assertThat(capabilities.types()).containsExactlyInAnyOrderElementsOf(expected),
                    () -> assertThat(XiniCapabilities.grants(policy)).isEqualTo(expectedGrants));
        }
    }

    @Test
    @DisplayName("the granted capabilities answer from the policy")
    void capabilitiesAnswerFromPolicy() {
        final ScriptPolicy policy = ScriptPolicy.allow().function(ANSWER, NOTHING).clock(FIXED)
                .environment(Map.of("A", "1")).build();
        final CapabilitySet capabilities = XiniCapabilities.forLoad(policy);

        assertAll(
                () -> assertThat(capabilities.require(HostBindings.class)).isSameAs(policy.functions()),
                () -> assertThat(capabilities.require(GuestClock.class).now())
                        .isEqualTo(Instant.parse("2026-12-16T10:15:30Z")),
                () -> assertThat(capabilities.require(GuestEnvironment.class).variable("A")).isEqualTo("1"));
    }

    @Test
    @DisplayName("the environment answers the granted names only, also against the process")
    void environmentAnswersGrantedNamesOnly() {
        final ScriptPolicy policy = ScriptPolicy.allow().environment(Set.of("A")).build();
        final GuestEnvironment environment = XiniCapabilities.forLoad(policy).require(GuestEnvironment.class);

        assertAll(
                () -> assertThat(System.getenv("PATH")).isNotNull(),
                () -> assertThat(environment.variable("PATH")).isNull(),
                () -> assertThat(environment.variable("HOME")).isNull(),
                () -> assertThat(XiniCapabilities.grants(policy).variables()).containsExactly("A"));
    }

    @Test
    @DisplayName("names read from the process take the value present at build")
    void environmentReadsProcessAtBuild() {
        final ScriptPolicy policy = ScriptPolicy.allow().environment(Set.of("PATH", ABSENT)).build();
        final GuestEnvironment first = XiniCapabilities.forLoad(policy).require(GuestEnvironment.class);
        final GuestEnvironment second = XiniCapabilities.forLoad(policy).require(GuestEnvironment.class);

        assertAll(
                () -> assertThat(first.variable("PATH")).isEqualTo(System.getenv("PATH")),
                () -> assertThat(second.variable("PATH")).isEqualTo(first.variable("PATH")),
                () -> assertThat(first.variable(ABSENT)).isNull(),
                () -> assertThat(XiniCapabilities.grants(policy).variables()).containsExactly("PATH", ABSENT));
    }

    @Test
    @DisplayName("a later environment call for a name replaces the earlier one")
    void laterEnvironmentCallReplaces() {
        final ScriptPolicy replacedByValue = ScriptPolicy.allow().environment(Set.of("PATH"))
                .environment(Map.of("PATH", "given")).build();
        final ScriptPolicy replacedByProcess = ScriptPolicy.allow().environment(Map.of(ABSENT, "given"))
                .environment(Set.of(ABSENT)).build();

        assertAll(
                () -> assertThat(XiniCapabilities.forLoad(replacedByValue).require(GuestEnvironment.class)
                        .variable("PATH")).isEqualTo("given"),
                () -> assertThat(XiniCapabilities.forLoad(replacedByProcess).require(GuestEnvironment.class)
                        .variable(ABSENT)).isNull(),
                () -> assertThat(XiniCapabilities.grants(replacedByProcess).variables()).containsExactly(ABSENT));
    }

    @Test
    @DisplayName("each load starts a new random stream at the seed")
    void eachLoadStartsAtSeed() {
        final ScriptPolicy policy = ScriptPolicy.allow().random(42L).build();
        final GuestRandom first = XiniCapabilities.forLoad(policy).require(GuestRandom.class);
        final GuestRandom second = XiniCapabilities.forLoad(policy).require(GuestRandom.class);
        final GuestRandom direct = GuestRandom.seeded(42L);

        final long expected = direct.nextLong();
        final int expectedInt = direct.nextInt(1_000);
        final double expectedDouble = direct.nextDouble();

        assertAll(
                () -> assertThat(first.nextLong()).isEqualTo(expected),
                () -> assertThat(second.nextLong()).isEqualTo(expected),
                () -> assertThat(first.nextInt(1_000)).isEqualTo(expectedInt),
                () -> assertThat(first.nextDouble()).isEqualTo(expectedDouble));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("one random stream serves eight threads at once without failure")
    void randomIsThreadSafe() throws InterruptedException {
        final GuestRandom random = XiniCapabilities.forLoad(ScriptPolicy.allow().random(5L).build())
                .require(GuestRandom.class);
        final int threads = 8;
        final int draws = 10_000;
        final CountDownLatch start = new CountDownLatch(1);
        final AtomicInteger produced = new AtomicInteger();
        final ConcurrentLinkedQueue<Throwable> failures = new ConcurrentLinkedQueue<>();
        final List<Thread> workers = new ArrayList<>();
        for (int index = 0; index < threads; index++) {
            final Thread worker = new Thread(() -> {
                try {
                    if (!start.await(60, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("the start signal never came");
                    }
                    for (int draw = 0; draw < draws; draw++) {
                        final int value = random.nextInt(100);
                        if (value < 0 || value >= 100) {
                            throw new IllegalStateException("draw out of range: " + value);
                        }
                        produced.incrementAndGet();
                    }
                } catch (final InterruptedException | RuntimeException failure) {
                    failures.add(failure);
                }
            });
            worker.start();
            workers.add(worker);
        }

        start.countDown();
        for (final Thread worker : workers) {
            worker.join(TimeUnit.SECONDS.toMillis(20));
        }

        assertAll(
                () -> assertThat(workers).noneMatch(Thread::isAlive),
                () -> assertThat(failures).isEmpty(),
                () -> assertThat(produced.get()).isEqualTo(80_000));
    }

    @Test
    @DisplayName("null policies are rejected")
    void rejectsNull() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> XiniCapabilities.grants(null))
                        .withMessage("policy"),
                () -> assertThatNullPointerException().isThrownBy(() -> XiniCapabilities.forLoad(null))
                        .withMessage("policy"));
    }

    @Test
    @DisplayName("no toString of a policy or its capabilities shows a name, value or argument")
    void toStringsHideValues() {
        final HostSignature named = HostSignature.of("markerFunction", FunctionResultType.unit(), XiniType.STRING);
        final ScriptPolicy policy = ScriptPolicy.allow().function(named, NOTHING).clock(FIXED).random(1L)
                .environment(Map.of("NAME", "marker-value")).build();
        final CapabilitySet capabilities = XiniCapabilities.forLoad(policy);

        assertAll(
                () -> assertThat(policy.toString()).doesNotContainIgnoringCase("marker"),
                () -> assertThat(policy.functions().toString()).doesNotContainIgnoringCase("marker"),
                () -> assertThat(capabilities.toString()).doesNotContainIgnoringCase("marker"),
                () -> assertThat(capabilities.require(GuestEnvironment.class).toString())
                        .doesNotContainIgnoringCase("marker"),
                () -> assertThat(capabilities.require(GuestRandom.class).toString())
                        .doesNotContainIgnoringCase("marker"),
                () -> assertThat(XiniCapabilities.grants(policy).toString()).doesNotContainIgnoringCase("marker"));
    }
}
