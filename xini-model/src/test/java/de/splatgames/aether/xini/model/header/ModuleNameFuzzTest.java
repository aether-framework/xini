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

package de.splatgames.aether.xini.model.header;

import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes module-name validation against an independent bounded grammar oracle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ModuleNameFuzzTest {

    @FuzzTest
    @DisplayName("validation agrees with the bounded dotted-name grammar")
    void validatesLikeTheGrammar(@NotNull final byte[] input) {
        final String text = new String(input, StandardCharsets.UTF_8);
        final ModuleName.Violation violation = ModuleName.check(text);
        final boolean expected = referenceAccepts(text);
        assertThat(violation == null).isEqualTo(expected);
        if (expected) {
            assertThat(ModuleName.of(text).text()).isEqualTo(text);
        }
    }

    /**
     * Applies the published regular grammar and reserved first-part rule independently.
     *
     * @param text fuzzed candidate
     * @return whether the candidate is valid
     */
    private static boolean referenceAccepts(@NotNull final String text) {
        if (text.isEmpty() || text.length() > ModuleName.MAX_LENGTH) {
            return false;
        }
        int parts = 1;
        boolean atPartStart = true;
        for (int index = 0; index < text.length(); index++) {
            final char unit = text.charAt(index);
            if (unit == '.') {
                if (atPartStart || parts == ModuleName.MAX_PARTS) {
                    return false;
                }
                parts++;
                atPartStart = true;
                continue;
            }
            final boolean letter = (unit >= 'A' && unit <= 'Z') || (unit >= 'a' && unit <= 'z');
            final boolean digit = unit >= '0' && unit <= '9';
            if ((atPartStart && !letter && unit != '_')
                    || (!atPartStart && !letter && !digit && unit != '_')) {
                return false;
            }
            atPartStart = false;
        }
        if (atPartStart) {
            return false;
        }
        final int end = text.indexOf('.');
        final String first = end < 0 ? text : text.substring(0, end);
        return !foldAscii(first).equals("xini");
    }

    /**
     * Folds ASCII upper-case units without Unicode or locale behavior.
     *
     * @param text text to fold
     * @return hand-folded spelling
     */
    @NotNull
    private static String foldAscii(@NotNull final String text) {
        final char[] units = text.toCharArray();
        for (int index = 0; index < units.length; index++) {
            if (units[index] >= 'A' && units[index] <= 'Z') {
                units[index] = (char) (units[index] + ('a' - 'A'));
            }
        }
        return new String(units);
    }
}
