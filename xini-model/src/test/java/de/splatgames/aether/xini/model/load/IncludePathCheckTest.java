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

package de.splatgames.aether.xini.model.load;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies include-path check values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncludePathCheckTest {

    @Test
    @DisplayName("accepted values classify absolute and portable forms")
    void acceptedValuesClassifyForms() {
        assertAll(
                () -> assertThat(new IncludePathCheck.Accepted("a", "a", IncludePathCheck.Form.RELATIVE, false)
                        .isPortable()).isTrue(),
                () -> assertThat(new IncludePathCheck.Accepted("a\\b", "a/b", IncludePathCheck.Form.RELATIVE, true)
                        .isPortable()).isFalse(),
                () -> assertThat(new IncludePathCheck.Accepted("a", "a", IncludePathCheck.Form.RELATIVE, false)
                        .isAbsolute()).isFalse(),
                () -> assertThat(new IncludePathCheck.Accepted("/a", "/a", IncludePathCheck.Form.ROOTED, false)
                        .isAbsolute()).isTrue(),
                () -> assertThat(new IncludePathCheck.Accepted("\\a", "/a", IncludePathCheck.Form.ROOTED, true)
                        .isPortable()).isFalse(),
                () -> assertThat(new IncludePathCheck.Accepted("c:/a", "c:/a", IncludePathCheck.Form.DRIVE, false)
                        .isAbsolute()).isTrue());
    }

    @Test
    @DisplayName("accepted requests retain the dots required for fixed-point normal forms")
    void acceptedRequestsRetainFixedPointDots() {
        assertAll(
                () -> assertThat(XiniResolvers.checkIncludePath("a/../~")).isEqualTo(
                        new IncludePathCheck.Accepted("a/../~", "./~", IncludePathCheck.Form.RELATIVE, false)),
                () -> assertThat(XiniResolvers.checkIncludePath("./~x.xini")).isEqualTo(
                        new IncludePathCheck.Accepted("./~x.xini", "./~x.xini", IncludePathCheck.Form.RELATIVE,
                                false)),
                () -> assertThat(XiniResolvers.checkIncludePath("a/..")).isEqualTo(
                        new IncludePathCheck.Accepted("a/..", ".", IncludePathCheck.Form.RELATIVE, false)),
                () -> assertThat(XiniResolvers.checkIncludePath("/a/..")).isEqualTo(
                        new IncludePathCheck.Accepted("/a/..", "/.", IncludePathCheck.Form.ROOTED, false)),
                () -> assertThat(XiniResolvers.checkIncludePath("C:/.")).isEqualTo(
                        new IncludePathCheck.Accepted("C:/.", "c:/.", IncludePathCheck.Form.DRIVE, false)));
    }

    @Test
    @DisplayName("too-long checks retain the complete supplied spelling")
    void tooLongChecksRetainCompleteWrittenText() {
        final String written = "x".repeat(1_000_000);
        assertThat(XiniResolvers.checkIncludePath(written)).isEqualTo(
                new IncludePathCheck.Rejected(written, IncludePathCheck.Rule.TOO_LONG, "include path too long"));
    }

    @Test
    @DisplayName("records reject every null reference component")
    void recordsRejectNullComponents() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() ->
                        new IncludePathCheck.Accepted(null, "a", IncludePathCheck.Form.RELATIVE, false)),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        new IncludePathCheck.Accepted("a", null, IncludePathCheck.Form.RELATIVE, false)),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        new IncludePathCheck.Accepted("a", "a", null, false)),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        new IncludePathCheck.Rejected(null, IncludePathCheck.Rule.EMPTY, "r")),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        new IncludePathCheck.Rejected("a", null, "r")),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        new IncludePathCheck.Rejected("a", IncludePathCheck.Rule.EMPTY, null)));
    }

    @Test
    @DisplayName("equality and deterministic hashes include every component")
    void equalityAndHashesIncludeEveryComponent() {
        final IncludePathCheck.Accepted accepted =
                new IncludePathCheck.Accepted("a", "a", IncludePathCheck.Form.RELATIVE, false);
        final IncludePathCheck.Rejected rejected =
                new IncludePathCheck.Rejected("a", IncludePathCheck.Rule.EMPTY, "r");
        assertAll(
                () -> assertThat(accepted).isEqualTo(
                        new IncludePathCheck.Accepted("a", "a", IncludePathCheck.Form.RELATIVE, false)),
                () -> assertThat(accepted).isNotEqualTo(
                        new IncludePathCheck.Accepted("a", "a", IncludePathCheck.Form.ROOTED, false)),
                () -> assertThat(accepted).isNotEqualTo(
                        new IncludePathCheck.Accepted("a", "a", IncludePathCheck.Form.RELATIVE, true)),
                () -> assertThat(accepted.hashCode()).isEqualTo(2_984_181),
                () -> assertThat(rejected.hashCode()).isEqualTo(93_331),
                () -> assertThat(new IncludePathCheck.Accepted(
                        "a", "b", IncludePathCheck.Form.RELATIVE, false).hashCode()).isNotEqualTo(accepted.hashCode()),
                () -> assertThat(new IncludePathCheck.Rejected(
                        "a", IncludePathCheck.Rule.TOO_LONG, "r").hashCode()).isNotEqualTo(rejected.hashCode()));
    }
}
