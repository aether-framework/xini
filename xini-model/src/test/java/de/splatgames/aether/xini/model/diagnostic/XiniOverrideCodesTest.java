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

package de.splatgames.aether.xini.model.diagnostic;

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
 * Verifies override diagnostic declarations, rendering, and explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniOverrideCodesTest {

    @Test
    @DisplayName("override codes match their disjoint lock ranges and explanations")
    void matchesLockFileAndExplanations() {
        CodeSpaceVerifier.assertValid(XiniOverrideCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniOverrideCodes.codes"),
                new CodeRange(1600, 1606, "override permissions and grants"),
                new CodeRange(1611, 1611, "sibling override"),
                new CodeRange(1613, 1613, "local hiding"));
    }

    @Test
    @DisplayName("override declarations preserve identifier and severity order")
    void declaresCodesInOrder() {
        assertAll(
                () -> assertThat(XiniOverrideCodes.values()).extracting(XiniOverrideCodes::id).containsExactly(
                        "XINI1600", "XINI1601", "XINI1602", "XINI1603", "XINI1604", "XINI1605",
                        "XINI1606", "XINI1611", "XINI1613"),
                () -> assertThat(XiniOverrideCodes.GRANT_NOT_FOUND.spec().defaultSeverity())
                        .isEqualTo(Severity.WARNING),
                () -> assertThat(XiniOverrideCodes.SIBLING_OVERRIDE.spec().defaultSeverity())
                        .isEqualTo(Severity.WARNING),
                () -> assertThat(XiniOverrideCodes.values()).allMatch(code -> code.lint() == null));
    }

    @Test
    @DisplayName("override templates render typed metadata exactly")
    void rendersTemplates() {
        assertAll(
                () -> assertThat(XiniOverrideCodes.NOT_OPEN.message(
                        Arg.code("path", "server.port")).toPlainString())
                        .isEqualTo("`server.port` is not open for overriding"),
                () -> assertThat(XiniOverrideCodes.OVERRIDES_NOTHING.message(
                        Arg.code("path", "server.port")).toPlainString())
                        .isEqualTo("`override` on `server.port` overrides nothing"),
                () -> assertThat(XiniOverrideCodes.OVERRIDE_REQUIRED.message().toPlainString())
                        .isEqualTo("overriding a script key needs `override`"),
                () -> assertThat(XiniOverrideCodes.NOT_PERMITTED.message(
                        Arg.path("file", "prod.xini"), Arg.code("path", "server.port")).toPlainString())
                        .isEqualTo("prod.xini may not override `server.port`"),
                () -> assertThat(XiniOverrideCodes.SECTION_FINAL.message(
                        Arg.code("section", "server"), Arg.code("path", "server.port")).toPlainString())
                        .isEqualTo("section `server` is final; `server.port` cannot be defined here"),
                () -> assertThat(XiniOverrideCodes.GRANT_NOT_FOUND.message(
                        Arg.path("path", "prod.xini")).toPlainString())
                        .isEqualTo("`open` names prod.xini, which does not exist"),
                () -> assertThat(XiniOverrideCodes.REQUIRED_ALREADY_DEFINED.message(
                        Arg.code("path", "server.port"), Arg.path("file", "base.xini")).toPlainString())
                        .isEqualTo("`server.port` is required here but already defined in base.xini"),
                () -> assertThat(XiniOverrideCodes.SIBLING_OVERRIDE.message(
                        Arg.path("file", "prod.xini"), Arg.path("other", "base.xini")).toPlainString())
                        .isEqualTo("prod.xini overrides a definition of base.xini, which it does not include"),
                () -> assertThat(XiniOverrideCodes.LOCAL_HIDES_KEY.message(
                        Arg.code("path", "server.port"), Arg.path("file", "base.xini")).toPlainString())
                        .isEqualTo("local key `server.port` would hide a key of base.xini"));
    }

    @Test
    @DisplayName("every override explanation starts with its identifier")
    void explanationsArePresent() {
        for (final XiniOverrideCodes code : XiniOverrideCodes.values()) {
            assertThat(XiniCodeSpace.SPACE.explanation(code)).startsWith("# " + code.id()).contains("```text\n");
        }
    }
}
