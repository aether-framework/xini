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

package de.splatgames.aether.xini.isolation.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies isolation diagnostic declarations, allocation and explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniIsolationCodesTest {

    /**
     * Verifies the stable lock-file allocation.
     */
    @Test
    void matchesLockFile() {
        CodeSpaceVerifier.assertValid(XiniIsolationCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniIsolationCodes.codes"),
                new CodeRange(6_000, 6_008, "isolation"));
    }

    /**
     * Pins identifiers, severities, lint state and string forms.
     */
    @Test
    void declaresStableMetadata() {
        assertThat(XiniIsolationCodes.values()).extracting(XiniIsolationCodes::id)
                .containsExactly("XINI6000", "XINI6001", "XINI6002", "XINI6003", "XINI6004", "XINI6005",
                        "XINI6006", "XINI6007", "XINI6008");
        assertThat(XiniIsolationCodes.values()).extracting(XiniIsolationCodes::defaultSeverity)
                .containsOnly(Severity.ERROR);
        assertThat(XiniIsolationCodes.values()).allSatisfy(code -> {
            assertThat(code.lint()).isNull();
            assertThat(code.toString()).isEqualTo(code.id());
            assertThat(code.space().explanation(code)).startsWith("# " + code.id());
        });
    }

    /**
     * Renders every public template with fixed payload-free sample arguments.
     */
    @Test
    void rendersTemplates() {
        assertThat(XiniIsolationCodes.MALFORMED_MESSAGE.message(
                Arg.text("reason", "expected an array"), Arg.text("pointer", "/nodes/0")).toPlainString())
                .isEqualTo("the isolation message is malformed: expected an array at /nodes/0");
        assertThat(XiniIsolationCodes.VERSION_MISMATCH.message(
                Arg.text("reason", "the version is not supported")).toPlainString())
                .isEqualTo("the isolation message has an unsupported wire version: the version is not supported");
        assertThat(XiniIsolationCodes.VALUE_NOT_TRANSFERABLE.message(
                Arg.text("path", "a.b"), Arg.text("reason", "a script value cannot cross the isolation boundary"))
                .toPlainString()).isEqualTo("the value of a.b cannot cross the isolation boundary: "
                + "a script value cannot cross the isolation boundary");
        assertThat(XiniIsolationCodes.WORKER_LIMIT.message(Arg.text("limit", "wall time")).toPlainString())
                .isEqualTo("the script worker exceeded its wall time limit");
        assertThat(XiniIsolationCodes.ANSWER_REJECTED.message().toPlainString())
                .isEqualTo("the script worker's answer does not fit this configuration");
    }
}
