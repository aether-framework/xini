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

package de.splatgames.aether.xini.model.library;

import org.jetbrains.annotations.NotNull;

/**
 * Carries library texts of the module {@code random}. Generated from {@code xini-model/src/main/stdlib}, never edited.
 *
 * <p>Each text is returned by a method and not held in a constant: the compiler would copy a constant
 * into every class that names it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class RandomTexts {

    /**
     * Rejects instantiation.
     *
     * @throws AssertionError always
     */
    private RandomTexts() {
        throw new AssertionError("no instances");
    }

    // @formatter:off

    /**
     * Returns the text of {@code xini:random}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String randomText() {
        return """
#xini 1.1
#module xini.random
#![stable(version = "1.0")]
//! Random numbers.
//!
//! A file asks for them with `extern random;`, and the host must grant it. The host chooses a seed, and every
//! load of the file with the same seed starts the same numbers again. Do not create passwords or keys with it.
//!
//! @author Erik Pförtner

script {
    /// Returns a random `long` from the whole range of the type.
    ///
    /// ```
    /// #xini 1
    /// #scripts allow
    ///
    /// script { extern random; }
    ///
    /// [demo]
    /// id = ${ random::next_long() }
    /// ```
    ///
    /// @return the random number
    #[intrinsic]
    pub fn next_long() -> long;

    /// Returns a random `int` from `0` up to, but not including, `bound`.
    ///
    /// ```
    /// #xini 1
    /// #scripts allow
    ///
    /// script { extern random; }
    ///
    /// [demo]
    /// dice = ${ random::next_int(6) + 1 }
    /// ```
    ///
    /// @param bound the number that is never reached
    /// @return the random number
    /// @trap XINI3009 when `bound` is not positive
    #[intrinsic]
    pub fn next_int(bound: int) -> int;

    /// Returns a random `double` from `0.0` up to, but not including, `1.0`.
    ///
    /// ```
    /// #xini 1
    /// #scripts allow
    ///
    /// script { extern random; }
    ///
    /// [demo]
    /// share = ${ random::next_double() }
    /// ```
    ///
    /// @return the random number
    #[intrinsic]
    pub fn next_double() -> double;
}
""";
    }

    // @formatter:on
}
