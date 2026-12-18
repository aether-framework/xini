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

package de.splatgames.aether.xini.isolation.wire;

import de.splatgames.aether.nodes.process.isolation.IsolationProtocol;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies trapped failure metadata bounds and redaction invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WireFailureTest {

    /**
     * Copies a bounded key chain and accepts both code namespaces.
     */
    @Test
    void copiesValidFailureMetadata() {
        final List<XiniPath> chain = new ArrayList<>(List.of(XiniPath.parse("a")));
        final WireFailure failure = new WireFailure("XINI3002", ScriptFailure.Kind.TRAP, 0, chain, null, false);
        chain.clear();

        assertThat(failure.keyChain()).containsExactly(XiniPath.parse("a"));
        assertThat(new WireFailure("AN0001", ScriptFailure.Kind.EXECUTOR, 0, List.of(), null, false).code())
                .isEqualTo("AN0001");
    }

    /**
     * Hashes the failure kind by name and distinguishes diagnostic entries.
     */
    @Test
    void hashesKindByNameAndFailuresApart() {
        final WireFailure first = new WireFailure("XINI3002", ScriptFailure.Kind.TRAP, 0, List.of(), null, false);
        final WireFailure second = new WireFailure("XINI3002", ScriptFailure.Kind.TRAP, 1, List.of(), null, false);
        final int expected = Objects.hash(first.code(), first.kind().name(), first.diagnostic(), first.keyChain(),
                first.error(), first.redacted());

        assertThat(first.hashCode()).isEqualTo(expected).isNotEqualTo(second.hashCode());
    }

    /**
     * Rejects malformed codes and out-of-range diagnostic indices.
     */
    @Test
    void rejectsCodeAndDiagnosticViolations() {
        assertThatIllegalArgumentException().isThrownBy(
                () -> new WireFailure("XINI3", ScriptFailure.Kind.TRAP, 0, List.of(), null, false));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new WireFailure("XINI3A02", ScriptFailure.Kind.TRAP, 0, List.of(), null, false));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new WireFailure("XINI3002", ScriptFailure.Kind.TRAP, -1, List.of(), null, false));
        assertThatIllegalArgumentException().isThrownBy(() -> new WireFailure("XINI3002",
                ScriptFailure.Kind.TRAP, IsolationProtocol.MAX_DIAGNOSTICS, List.of(), null, false));
    }

    /**
     * Rejects oversized chains and revealed errors on redacted failures.
     */
    @Test
    void enforcesRedactionAndChainBounds() {
        final List<XiniPath> chain = new ArrayList<>();
        for (int index = 0; index < 1_025; index++) {
            chain.add(XiniPath.of("k" + index));
        }
        final WireValue revealed = WireValue.encode(XiniValue.of("S3CR3T"), QuantityCatalog.empty());
        final WireValue secret = WireValue.encode(XiniValue.secret(XiniValue.of("S3CR3T")),
                QuantityCatalog.empty());

        assertThatIllegalArgumentException().isThrownBy(
                () -> new WireFailure("XINI3002", ScriptFailure.Kind.TRAP, 0, chain, null, false));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new WireFailure("XINI3002", ScriptFailure.Kind.TRAP, 0, List.of(), revealed, true));
        assertThat(new WireFailure("XINI3002", ScriptFailure.Kind.TRAP, 0, List.of(), secret, true).error())
                .isSameAs(secret);
        assertThatNullPointerException().isThrownBy(
                () -> new WireFailure(null, ScriptFailure.Kind.TRAP, 0, List.of(), null, false));
    }
}
