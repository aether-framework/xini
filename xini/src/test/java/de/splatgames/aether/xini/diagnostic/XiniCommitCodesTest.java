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

package de.splatgames.aether.xini.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the commit declarations, their lock file and their explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniCommitCodesTest {

    @Test
    @DisplayName("commit declarations match their lock file and explanation requirements")
    void matchesLockFileAndExplanations() {
        CodeSpaceVerifier.assertValid(XiniCommitCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniCommitCodes.codes"),
                new CodeRange(4_010, 4_011, "commit"));
    }

    @Test
    @DisplayName("the static reader code is stable and explained")
    void declarationIsStable() {
        assertAll(
                () -> assertThat(XiniCommitCodes.STATIC_READER.id()).isEqualTo("XINI4011"),
                () -> assertThat(XiniCommitCodes.STATIC_READER.defaultSeverity()).isEqualTo(Severity.ERROR),
                () -> assertThat(XiniCommitCodes.STATIC_READER.message(Arg.path("path", "s.a"),
                        Arg.path("reader", "s.b")).toPlainString())
                        .isEqualTo("s.a cannot be removed: s.b reads it through a static path"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniCommitCodes.STATIC_READER))
                        .startsWith("# XINI4011"));
    }

    @Test
    @DisplayName("the failed check code is stable and explained")
    void checkFailedIsStable() {
        assertAll(
                () -> assertThat(XiniCommitCodes.CHECK_FAILED.id()).isEqualTo("XINI4010"),
                () -> assertThat(XiniCommitCodes.CHECK_FAILED.defaultSeverity()).isEqualTo(Severity.ERROR),
                () -> assertThat(XiniCommitCodes.CHECK_FAILED.message(Arg.number("count", 2L)).toPlainString())
                        .isEqualTo("the change was rolled back: 2 check(s) fail"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniCommitCodes.CHECK_FAILED))
                        .startsWith("# XINI4010"));
    }
}
