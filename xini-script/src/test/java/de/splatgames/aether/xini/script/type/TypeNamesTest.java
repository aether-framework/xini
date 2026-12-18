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
package de.splatgames.aether.xini.script.type;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies exact help for familiar non-type names.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeNamesTest {

    @Test
    @DisplayName("known non-types have literal case-sensitive hints")
    void returnsHints() {
        assertThat(TypeNames.hint("byte")).isEqualTo("`i8` is the signed 8-bit type, `u8` the unsigned one");
        assertThat(TypeNames.hint("short")).isEqualTo("`i16` is the signed 16-bit type, `u16` the unsigned one");
        assertThat(TypeNames.hint("String")).isEqualTo("the text type is `string`");
        assertThat(TypeNames.hint("str")).isEqualTo("the text type is `string`");
        assertThat(TypeNames.hint("Integer")).isEqualTo("`int` is the signed 32-bit type");
        assertThat(TypeNames.hint("Boolean")).isEqualTo("the truth type is `boolean`");
        assertThat(TypeNames.hint("uint")).isEqualTo("`u32` is the unsigned 32-bit type");
        assertThat(TypeNames.hint("usize"))
                .isEqualTo("`u64` is the unsigned 64-bit type; a list index is an `int`");
        assertThat(TypeNames.hint("int")).isNull();
        assertThat(TypeNames.hint("Byte")).isNull();
    }

    @Test
    @DisplayName("null names are rejected")
    void rejectsNull() {
        assertThatNullPointerException().isThrownBy(() -> TypeNames.hint(null)).withMessage("name");
    }
}
