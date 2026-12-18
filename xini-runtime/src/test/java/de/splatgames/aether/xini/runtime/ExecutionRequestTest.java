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

package de.splatgames.aether.xini.runtime;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.AbstractMap;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded immutable executor requests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExecutionRequestTest {

    @Test
    @DisplayName("factories retain operation-specific work and shared defaults")
    void createsOperationKinds() {
        final XiniPath first = XiniPath.of("b");
        final XiniPath second = XiniPath.of("a");
        final ExecutionRequest evaluate = ExecutionRequest.evaluate(List.of(first, second));
        final ExecutionRequest check = ExecutionRequest.check(List.of(XiniPath.of("checks", "valid")));
        final ExecutionRequest call = ExecutionRequest.call(
                XiniPath.of("deploy"), List.of(XiniValue.of(7), XiniValue.of("prod")));

        assertAll(
                () -> assertThat(evaluate.kind()).isSameAs(ExecutionRequest.Kind.EVALUATE),
                () -> assertThat(evaluate.targets()).containsExactly(first, second),
                () -> assertThat(evaluate.arguments()).isEmpty(),
                () -> assertThat(evaluate.limits()).isSameAs(ScriptLimits.defaults()),
                () -> assertThat(evaluate.overlay()).isEmpty(),
                () -> assertThat(evaluate.cancellation()).isSameAs(Cancellation.NONE),
                () -> assertThat(check.kind()).isSameAs(ExecutionRequest.Kind.CHECK),
                () -> assertThat(call.kind()).isSameAs(ExecutionRequest.Kind.CALL),
                () -> assertThat(call.targets()).containsExactly(XiniPath.of("deploy")),
                () -> assertThat(call.arguments()).containsExactly(XiniValue.of(7), XiniValue.of("prod")));
    }

    @Test
    @DisplayName("targets are nonempty bounded distinct non-root paths")
    void validatesTargets() {
        final XiniPath a = XiniPath.of("a");

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ExecutionRequest.evaluate(List.of()))
                        .withMessage("targets must contain between 1 and 1000000 paths: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ExecutionRequest.evaluate(List.of(a, a)))
                        .withMessage("duplicate target: a"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ExecutionRequest.evaluate(XiniPath.root()))
                        .withMessage("target must not be the root path"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ExecutionRequest.evaluate(
                        Collections.nCopies(1_000_001, a)))
                        .withMessage("targets must contain between 1 and 1000000 paths: 1000001"),
                () -> assertThatNullPointerException().isThrownBy(() -> ExecutionRequest.evaluate(
                        java.util.Arrays.asList(a, null)))
                        .withMessage("targets[1]"),
                () -> assertThatNullPointerException().isThrownBy(() -> ExecutionRequest.evaluate(
                        (List<XiniPath>) null)).withMessage("targets"));
    }

    @Test
    @DisplayName("call arguments are bounded revealed evaluated values")
    void validatesArguments() {
        final XiniPath function = XiniPath.of("f");
        final XiniValue value = XiniValue.of("payload");
        final XiniValue secret = XiniValue.secret(value);
        final XiniValue script = new XiniValue.Script(ScriptText.of(" 1 ", "app.xini", 1, 3));

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ExecutionRequest.call(
                        function, Collections.nCopies(65_537, value)))
                        .withMessage("arguments must contain at most 65536 values: 65537"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ExecutionRequest.call(
                        function, List.of(secret)))
                        .withMessage("arguments must contain revealed values"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ExecutionRequest.call(
                        function, List.of(script)))
                        .withMessage("arguments must not contain unevaluated script source"),
                () -> assertThatNullPointerException().isThrownBy(() -> ExecutionRequest.call(function, null))
                        .withMessage("arguments"),
                () -> assertThatNullPointerException().isThrownBy(() -> ExecutionRequest.call(null, List.of()))
                        .withMessage("function"));
    }

    @Test
    @DisplayName("overlay is bounded immutable and iterates in ascending path order")
    void normalizesOverlay() {
        final XiniPath a = XiniPath.of("a");
        final XiniPath b = XiniPath.of("b");
        final XiniValue script = new XiniValue.Script(ScriptText.of(" 1 ", "app.xini", 1, 3));
        final Map<XiniPath, XiniValue> input = new java.util.LinkedHashMap<>();
        input.put(b, script);
        input.put(a, XiniValue.of(1));
        final ExecutionRequest changed = ExecutionRequest.evaluate(a).withOverlay(input);
        input.clear();

        assertAll(
                () -> assertThat(changed.overlay().keySet()).containsExactly(a, b),
                () -> assertThat(changed.overlay().get(b)).isSameAs(script),
                () -> assertThatThrownBy(() -> changed.overlay().put(a, XiniValue.of(2)))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> changed.withOverlay(
                        Map.of(a, XiniValue.secret(XiniValue.of("secret")))))
                        .withMessage("overlay must contain revealed values"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> changed.withOverlay(
                        new OversizedMap()))
                        .withMessage("overlay must contain at most 1000000 entries: 1000001"),
                () -> assertThatNullPointerException().isThrownBy(() -> changed.withOverlay(null))
                        .withMessage("overlay"));
    }

    @Test
    @DisplayName("overlay rejects the root path")
    void rejectsRootOverlayPath() {
        final ExecutionRequest request = ExecutionRequest.evaluate(XiniPath.of("a"));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> request.withOverlay(Map.of(XiniPath.root(), XiniValue.of(1))))
                .withMessage("overlay key must not be the root path");
    }

    @Test
    @DisplayName("overlay rejects null keys and values")
    void rejectsNullOverlayEntries() {
        final ExecutionRequest request = ExecutionRequest.evaluate(XiniPath.of("a"));
        final Map<XiniPath, XiniValue> nullKey = new HashMap<>();
        nullKey.put(null, XiniValue.of(1));
        final Map<XiniPath, XiniValue> nullValue = new HashMap<>();
        nullValue.put(XiniPath.of("a"), null);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> request.withOverlay(nullKey))
                        .withMessage("overlay key"),
                () -> assertThatNullPointerException().isThrownBy(() -> request.withOverlay(nullValue))
                        .withMessage("overlay[a]"));
    }

    @Test
    @DisplayName("with methods return independent request copies")
    void copiesOptionalInputs() {
        final ExecutionRequest original = ExecutionRequest.evaluate(XiniPath.of("a"));
        final ScriptLimits limits = ScriptLimits.strict().withDeadline(Duration.ofSeconds(2L));
        final Cancellation cancellation = () -> false;
        final ExecutionRequest changed = original.withLimits(limits)
                .withOverlay(Map.of(XiniPath.of("b"), XiniValue.of(2)))
                .withCancellation(cancellation);

        assertAll(
                () -> assertThat(changed.limits()).isSameAs(limits),
                () -> assertThat(changed.overlay()).containsEntry(XiniPath.of("b"), XiniValue.of(2)),
                () -> assertThat(changed.cancellation()).isSameAs(cancellation),
                () -> assertThat(original.limits()).isSameAs(ScriptLimits.defaults()),
                () -> assertThat(original.overlay()).isEmpty(),
                () -> assertThat(original.cancellation()).isSameAs(Cancellation.NONE),
                () -> assertThatNullPointerException().isThrownBy(() -> original.withLimits(null))
                        .withMessage("limits"),
                () -> assertThatNullPointerException().isThrownBy(() -> original.withCancellation(null))
                        .withMessage("cancellation"));
    }

    @Test
    @DisplayName("equality uses cancellation identity while hash remains deterministic")
    void hasSpecifiedValueSemantics() {
        final Cancellation firstToken = () -> false;
        final Cancellation secondToken = () -> false;
        final ExecutionRequest baseline = ExecutionRequest.evaluate(XiniPath.of("a"))
                .withCancellation(firstToken);
        final ExecutionRequest equal = ExecutionRequest.evaluate(XiniPath.of("a"))
                .withCancellation(firstToken);
        final ExecutionRequest otherToken = ExecutionRequest.evaluate(XiniPath.of("a"))
                .withCancellation(secondToken);
        final ExecutionRequest otherTarget = ExecutionRequest.evaluate(XiniPath.of("b"))
                .withCancellation(firstToken);

        assertAll(
                () -> assertThat(baseline).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(baseline).isNotEqualTo(otherToken),
                () -> assertThat(baseline.hashCode()).isEqualTo(otherToken.hashCode()),
                () -> assertThat(baseline.hashCode()).isNotEqualTo(otherTarget.hashCode()),
                () -> assertThat(baseline).isNotEqualTo(null));
    }

    @Test
    @DisplayName("string form reports bounded work counts without values")
    void hasPayloadFreeStringForm() {
        final String marker = "s3cr3t";
        final ExecutionRequest request = ExecutionRequest.evaluate(List.of(
                        XiniPath.of("a", "b"), XiniPath.of("c"), XiniPath.of("d")))
                .withOverlay(Map.of(XiniPath.of("replacement"), XiniValue.of(marker)));

        assertThat(request).hasToString(
                        "ExecutionRequest[EVALUATE, targets=3, first=a.b, arguments=0, overlay=1]")
                .asString().doesNotContain(marker);
    }

    /**
     * Reports an oversized map without allocating script-controlled entries.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class OversizedMap extends AbstractMap<XiniPath, XiniValue> {

        /**
         * Returns no entries because size rejection must happen before iteration.
         *
         * @return the shared empty entry set
         */
        @NotNull
        @Override
        public Set<Entry<XiniPath, XiniValue>> entrySet() {
            return Set.of();
        }

        /**
         * Reports one entry beyond the public overlay cap.
         *
         * @return {@code 1_000_001}
         */
        @Override
        public int size() {
            return 1_000_001;
        }
    }
}
