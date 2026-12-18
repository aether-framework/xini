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

import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the ceilings, grants and builder rules of a script policy.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptPolicyTest {

    /**
     * A signature without parameters used where any registration will do.
     */
    private static final HostSignature ANSWER = HostSignature.of("answer", FunctionResultType.of(XiniType.INT));

    /**
     * A host function that never needs to run in these tests.
     */
    private static final HostFunction NOTHING = call -> HostResult.none();

    @Test
    @DisplayName("deny and text are shared policies that grant nothing")
    void denyAndTextGrantNothing() {
        assertAll(
                () -> assertThat(ScriptPolicy.deny()).isSameAs(ScriptPolicy.deny()),
                () -> assertThat(ScriptPolicy.text()).isSameAs(ScriptPolicy.text()),
                () -> assertThat(ScriptPolicy.deny().ceiling()).isEqualTo(ScriptMode.DENY),
                () -> assertThat(ScriptPolicy.text().ceiling()).isEqualTo(ScriptMode.TEXT),
                () -> assertThat(ScriptPolicy.deny().functions()).isSameAs(HostBindings.EMPTY),
                () -> assertThat(ScriptPolicy.text().functions()).isSameAs(HostBindings.EMPTY),
                () -> assertThat(ScriptPolicy.deny().isCallerThread()).isFalse(),
                () -> assertThat(ScriptPolicy.deny().toString())
                        .isEqualTo("ScriptPolicy[DENY, 0 functions, 0 variables]"),
                () -> assertThat(ScriptPolicy.text().toString())
                        .isEqualTo("ScriptPolicy[TEXT, 0 functions, 0 variables]"));
    }

    @Test
    @DisplayName("allow without grants has ceiling ALLOW and grants nothing")
    void allowGrantsNothing() {
        final ScriptPolicy policy = ScriptPolicy.allow().build();

        assertAll(
                () -> assertThat(policy.ceiling()).isEqualTo(ScriptMode.ALLOW),
                () -> assertThat(policy.functions()).isSameAs(HostBindings.EMPTY),
                () -> assertThat(policy.isCallerThread()).isFalse(),
                () -> assertThat(policy.toString()).isEqualTo("ScriptPolicy[ALLOW, 0 functions, 0 variables]"));
    }

    @Test
    @DisplayName("every grant shows in toString as a count or a word")
    void toStringNamesGrants() {
        final ScriptPolicy policy = ScriptPolicy.allow()
                .function(ANSWER, NOTHING)
                .clock(Clock.fixed(Instant.EPOCH, ZoneOffset.UTC))
                .random(7L)
                .environment(Map.of("A", "marker-a", "B", "marker-b"))
                .callerThread()
                .build();

        assertAll(
                () -> assertThat(policy.toString())
                        .isEqualTo("ScriptPolicy[ALLOW, 1 functions, clock, random, 2 variables, caller thread]"),
                () -> assertThat(policy.isCallerThread()).isTrue());
    }

    @Test
    @DisplayName("a name registered twice is rejected")
    void rejectsDuplicateFunction() {
        final ScriptPolicy.Builder builder = ScriptPolicy.allow().function(ANSWER, NOTHING);
        final HostSignature other = HostSignature.of("answer", FunctionResultType.unit(), XiniType.STRING);

        assertThatIllegalArgumentException().isThrownBy(() -> builder.function(other, NOTHING))
                .withMessage("host function answer is registered twice");
    }

    @Test
    @DisplayName("variable names that are empty or hold '=' or NUL are rejected")
    void rejectsBadVariableNames() {
        final ScriptPolicy.Builder builder = ScriptPolicy.allow();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder.environment(Set.of("")))
                        .withMessage("the name of a variable must not be empty and must not contain '=' or NUL"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder.environment(Set.of("A=B"))),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder.environment(Set.of("A\0"))),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.environment(Map.of("A=B", "x"))));
    }

    @Test
    @DisplayName("null arguments are rejected")
    void rejectsNull() {
        final ScriptPolicy.Builder builder = ScriptPolicy.allow();
        final Map<String, String> nullValue = new HashMap<>();
        nullValue.put("A", null);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> builder.function(null, NOTHING))
                        .withMessage("signature"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.function(ANSWER, null))
                        .withMessage("function"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.clock(null)).withMessage("clock"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.environment((Set<String>) null))
                        .withMessage("names"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.environment((Map<String, String>) null)).withMessage("variables"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.environment(nullValue))
                        .withMessage("value of a variable"));
    }

    @Test
    @DisplayName("toBuilder keeps every grant and the ceiling")
    void toBuilderKeepsGrants() {
        final ScriptPolicy policy = ScriptPolicy.allow().function(ANSWER, NOTHING).random(3L)
                .environment(Map.of("A", "1")).build();

        final ScriptPolicy copy = policy.toBuilder().clock(Clock.systemUTC()).build();

        assertAll(
                () -> assertThat(copy).isNotSameAs(policy),
                () -> assertThat(copy).isNotEqualTo(policy),
                () -> assertThat(copy.functions().find("answer").function()).isSameAs(NOTHING),
                () -> assertThat(copy.toString())
                        .isEqualTo("ScriptPolicy[ALLOW, 1 functions, clock, random, 1 variables]"),
                () -> assertThat(ScriptPolicy.deny().toBuilder().build().ceiling()).isEqualTo(ScriptMode.DENY));
    }

    @Test
    @DisplayName("a builder reused after build does not change the built policy")
    void builtPolicyIsIndependent() {
        final ScriptPolicy.Builder builder = ScriptPolicy.allow();
        final ScriptPolicy first = builder.build();

        builder.function(ANSWER, NOTHING).random(1L);

        assertAll(
                () -> assertThat(first.functions()).isSameAs(HostBindings.EMPTY),
                () -> assertThat(first.toString()).isEqualTo("ScriptPolicy[ALLOW, 0 functions, 0 variables]"));
    }

    @Test
    @DisplayName("a policy below ALLOW refuses every grant of a builder made from it")
    void refusesGrantsBelowAllow() {
        for (final ScriptPolicy policy : java.util.List.of(ScriptPolicy.deny(), ScriptPolicy.text())) {
            assertAll(policy.ceiling().name(),
                    () -> assertThatIllegalStateException().isThrownBy(() -> policy.toBuilder()
                            .function(ANSWER, NOTHING)),
                    () -> assertThatIllegalStateException().isThrownBy(() -> policy.toBuilder()
                            .clock(Clock.systemUTC())),
                    () -> assertThatIllegalStateException().isThrownBy(() -> policy.toBuilder().random(1L)),
                    () -> assertThatIllegalStateException().isThrownBy(() -> policy.toBuilder()
                            .environment(Set.of("A"))),
                    () -> assertThatIllegalStateException().isThrownBy(() -> policy.toBuilder()
                            .environment(Map.of("A", "1"))),
                    () -> assertThatIllegalStateException().isThrownBy(() -> policy.toBuilder().allowWrites()),
                    () -> assertThatIllegalStateException().isThrownBy(() -> policy.toBuilder()
                            .allowWritesBelow("a")),
                    () -> assertThat(policy.toBuilder().callerThread().build().grantsAnything()).isFalse());
        }
    }

    @Test
    @DisplayName("allowWrites covers every key, a prefix covers itself and longer paths by whole segments")
    void writeGrantsCover() {
        final KeyWrites all = XiniCapabilities.forLoad(ScriptPolicy.allow().allowWrites().build())
                .require(KeyWrites.class);
        final KeyWrites below = XiniCapabilities.forLoad(ScriptPolicy.allow().allowWritesBelow("a").build())
                .require(KeyWrites.class);

        assertAll(
                () -> assertThat(all.covers(XiniPath.parse("a"))).isTrue(),
                () -> assertThat(all.covers(XiniPath.parse("x.y.z"))).isTrue(),
                () -> assertThat(below.covers(XiniPath.parse("a"))).isTrue(),
                () -> assertThat(below.covers(XiniPath.parse("a.b"))).isTrue(),
                () -> assertThat(below.covers(XiniPath.parse("ab"))).isFalse(),
                () -> assertThat(below.covers(XiniPath.parse("b"))).isFalse(),
                () -> assertThatNullPointerException().isThrownBy(() -> below.covers(null)).withMessage("key"));
    }

    @Test
    @DisplayName("write grants are a union: allowWrites wins in either order, prefixes accumulate and collapse")
    void writeGrantsAreUnion() {
        final ScriptPolicy prefixFirst = ScriptPolicy.allow().allowWritesBelow("a").allowWrites().build();
        final ScriptPolicy allFirst = ScriptPolicy.allow().allowWrites().allowWritesBelow("a").build();
        final ScriptPolicy prefixes = ScriptPolicy.allow().allowWritesBelow("a").allowWritesBelow("b.c")
                .allowWritesBelow("a").build();
        final KeyWrites both = XiniCapabilities.forLoad(prefixes).require(KeyWrites.class);

        assertAll(
                () -> assertThat(XiniCapabilities.forLoad(prefixFirst).require(KeyWrites.class)
                        .covers(XiniPath.parse("b"))).isTrue(),
                () -> assertThat(XiniCapabilities.forLoad(allFirst).require(KeyWrites.class)
                        .covers(XiniPath.parse("b"))).isTrue(),
                () -> assertThat(prefixFirst.toString())
                        .isEqualTo("ScriptPolicy[ALLOW, 0 functions, 0 variables, writes]"),
                () -> assertThat(allFirst.toString())
                        .isEqualTo("ScriptPolicy[ALLOW, 0 functions, 0 variables, writes]"),
                () -> assertThat(both.covers(XiniPath.parse("a.x"))).isTrue(),
                () -> assertThat(both.covers(XiniPath.parse("b.c.d"))).isTrue(),
                () -> assertThat(both.covers(XiniPath.parse("b"))).isFalse(),
                () -> assertThat(prefixes.toString())
                        .isEqualTo("ScriptPolicy[ALLOW, 0 functions, 0 variables, writes below 2 prefixes]"));
    }

    @Test
    @DisplayName("a write prefix that is empty, the root or malformed is rejected")
    void rejectsBadWritePrefixes() {
        final ScriptPolicy.Builder builder = ScriptPolicy.allow();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder.allowWritesBelow("")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder.allowWritesBelow("a..b")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder.allowWritesBelow(".")),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.allowWritesBelow(null))
                        .withMessage("pathPrefix"),
                () -> assertThat(builder.build().toString())
                        .isEqualTo("ScriptPolicy[ALLOW, 0 functions, 0 variables]"));
    }

    @Test
    @DisplayName("no policy without a write grant holds the write capability")
    void noWritesWithoutGrant() {
        assertAll(
                () -> assertThat(XiniCapabilities.forLoad(ScriptPolicy.deny()).has(KeyWrites.class)).isFalse(),
                () -> assertThat(XiniCapabilities.forLoad(ScriptPolicy.text()).has(KeyWrites.class)).isFalse(),
                () -> assertThat(XiniCapabilities.forLoad(ScriptPolicy.allow().build()).has(KeyWrites.class))
                        .isFalse(),
                () -> assertThat(XiniCapabilities.forLoad(ScriptPolicy.allow().random(1L).build())
                        .has(KeyWrites.class)).isFalse());
    }

    @Test
    @DisplayName("toString never shows a write prefix, and toBuilder keeps the write grants")
    void writePrefixesStayHidden() {
        final ScriptPolicy policy = ScriptPolicy.allow().allowWritesBelow("marker.prefix").build();
        final ScriptPolicy copy = policy.toBuilder().build();

        assertAll(
                () -> assertThat(policy.toString()).doesNotContainIgnoringCase("marker"),
                () -> assertThat(XiniCapabilities.forLoad(policy).toString()).doesNotContainIgnoringCase("marker"),
                () -> assertThat(XiniCapabilities.forLoad(policy).require(KeyWrites.class).toString())
                        .doesNotContainIgnoringCase("marker"),
                () -> assertThat(XiniCapabilities.forLoad(copy).require(KeyWrites.class)
                        .covers(XiniPath.parse("marker.prefix.k"))).isTrue(),
                () -> assertThat(XiniCapabilities.forLoad(copy).require(KeyWrites.class)
                        .covers(XiniPath.parse("marker"))).isFalse(),
                () -> assertThat(XiniCapabilities.forLoad(ScriptPolicy.allow().allowWrites().build().toBuilder()
                        .build()).require(KeyWrites.class).covers(XiniPath.parse("z"))).isTrue());
    }
}
