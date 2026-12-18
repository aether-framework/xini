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

package de.splatgames.aether.xini.conformance;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests the shared-literal snapshot that compares the value classifier with the script checker.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SharedLiteralsTest {

    @Test
    @DisplayName("an integer prints the kind, type and value of both layers")
    void integerLine() {
        assertThat(SharedLiterals.snapshot("42\n"))
                .isEqualTo("42 | integer int 42 | INT_LITERAL int 42\n");
    }

    @Test
    @DisplayName("each line is one literal and blank lines are skipped")
    void severalLines() {
        assertThat(SharedLiterals.snapshot("true\n\n3000000000\n"))
                .isEqualTo("true | boolean boolean true | TRUE boolean true\n"
                        + "3000000000 | integer long 3000000000 | INT_LITERAL long 3000000000\n");
    }

    @Test
    @DisplayName("a warning code of the suffix spelling is printed on both sides")
    void warningCodes() {
        assertThat(SharedLiterals.snapshot("30d\n"))
                .isEqualTo("30d | float double 30.0 XINI1023 | FLOAT_LITERAL double 30.0 XINI1023\n");
    }

    @Test
    @DisplayName("a width suffix is text for the value classifier and an error in a script")
    void widthSuffixRejectedByBoth() {
        assertThat(SharedLiterals.snapshot("255u8\n"))
                .isEqualTo("255u8 | text string \"255u8\" | INT_LITERAL error XINI2010\n");
        assertThat(SharedLiterals.hasErrors("255u8\n")).isTrue();
        assertThat(SharedLiterals.hasErrors("42\n")).isFalse();
    }

    @Test
    @DisplayName("a string prints its content on both sides")
    void stringContent() {
        assertThat(SharedLiterals.snapshot("\"a b\"\n"))
                .isEqualTo("\"a b\" | string string \"a b\" | STRING string \"a b\"\n");
    }

    @Test
    @DisplayName("a literal the value classifier accepts and the script rejects fails the snapshot")
    void disagreementFails() {
        assertThatThrownBy(() -> SharedLiterals.snapshot("+5\n"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("+5");
    }
}
