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

/**
 * Verifies the public include-path check entry point.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniResolversIncludePathTest {

    @Test
    @DisplayName("the public check delegates normalization and rejection")
    void delegatesToThePathScanner() {
        assertThat(XiniResolvers.checkIncludePath("C:\\conf\\base.xini")).isEqualTo(
                new IncludePathCheck.Accepted("C:\\conf\\base.xini", "c:/conf/base.xini",
                        IncludePathCheck.Form.DRIVE, true));
        assertThat(XiniResolvers.checkIncludePath("*.xini")).isEqualTo(
                new IncludePathCheck.Rejected("*.xini", IncludePathCheck.Rule.GLOB, "glob includes are reserved"));
    }

    @Test
    @DisplayName("the public check rejects null")
    void rejectsNull() {
        assertThatNullPointerException().isThrownBy(() -> XiniResolvers.checkIncludePath(null)).withMessage("written");
    }
}
