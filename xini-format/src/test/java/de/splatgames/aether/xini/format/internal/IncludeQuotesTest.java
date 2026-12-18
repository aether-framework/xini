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

package de.splatgames.aether.xini.format.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies syntax-only include-path quote conversion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IncludeQuotesTest {

    @Test
    @DisplayName("plain double-quoted tokens become raw single-quoted tokens")
    void requotesEligibleText() {
        assertThat(IncludeQuotes.canRequote("\"a.xini\"")).isTrue();
        assertThat(IncludeQuotes.canRequote("\"\"")).isTrue();
        assertThat(IncludeQuotes.requote("\"a.xini\"")).isEqualTo("'a.xini'");
    }

    @Test
    @DisplayName("escapes apostrophes incomplete strings and other forms stay ineligible")
    void rejectsUnsafeText() {
        assertThat(IncludeQuotes.canRequote("\"c\\\\d.xini\"")).isFalse();
        assertThat(IncludeQuotes.canRequote("\"it's\"")).isFalse();
        assertThat(IncludeQuotes.canRequote("'raw'")).isFalse();
        assertThat(IncludeQuotes.canRequote("\"unfinished")).isFalse();
        assertThat(IncludeQuotes.canRequote("")).isFalse();
        assertThatIllegalArgumentException().isThrownBy(() -> IncludeQuotes.requote("\"it's\""));
    }

    @Test
    @DisplayName("quote operations reject null")
    void rejectsNulls() {
        assertThatNullPointerException().isThrownBy(() -> IncludeQuotes.canRequote(null));
        assertThatNullPointerException().isThrownBy(() -> IncludeQuotes.requote(null));
    }
}
