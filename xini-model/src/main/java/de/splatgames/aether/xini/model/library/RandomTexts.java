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
     * Returns the text of {@code xini:random/module}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String moduleText() {
        return """
#xini 1.1
#module xini.random
#![stable(version = "1.0")]
//! Random numbers.
//!
//! Begin with [next_int] for a whole number below a bound, or with [next_double] for a share between 0 and 1.
//!
//! Random numbers are a capability: a script has them only when the file asks and the host agrees. The file writes
//! `extern random;` in a `script` block, and without this line a use is the error `XINI2619`. The host grants them with
//! `ScriptPolicy.allow().random(seed)`. When the scripts of a file may run but random numbers are not granted, the file
//! does not load and reports `XINI2613`.
//!
//! The host chooses the seed, and every load of the file with the same seed starts the same numbers again. This makes a
//! test repeatable. For other numbers in each load the host passes another seed. Within one load the numbers go on, so
//! do not expect the same value from two reads of a computed key.
//!
//! The numbers can be predicted. Do not create passwords or keys with them.
//!
//! @author Erik Pförtner
""";
    }

    /**
     * Returns the text of {@code xini:random/numbers}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String numbersText() {
        return """
#xini 1.1
#module xini.random
//! Random whole numbers, and random shares between 0 and 1.
//!
//! @author Erik Pförtner

script {
    /// Returns a random `long` from the whole range of the type, so half of the numbers are negative.
    ///
    /// For a number in a range take [next_int]; the remainder `%` of a negative number is negative.
    ///
    /// ```
    /// #xini 1
    /// #scripts allow
    ///
    /// script { extern random; }
    ///
    /// [world]
    /// seed = ${ random::next_long() }
    /// ```
    ///
    /// @return the random number
    /// @see next_int
    #[intrinsic]
    pub fn next_long() -> long;

    /// Returns a random `int` from `0` up to, but not including, `bound`.
    ///
    /// Each of these numbers is equally likely.
    ///
    /// For a range that begins elsewhere add its first number: `random::next_int(6) + 1` is a dice, from 1 to 6. A list
    /// gives one of its entries with the length as the bound.
    ///
    /// ```
    /// #xini 1
    /// #scripts allow
    ///
    /// script { extern random; }
    ///
    /// [lobby]
    /// maps: List<string> = ["ice", "forest", "castle"]
    /// map = ${ self.maps[random::next_int(self.maps.len())] }
    /// dice = ${ random::next_int(6) + 1 }
    /// ```
    ///
    /// @param bound the number that is never reached
    /// @return the random number
    /// @trap XINI3009 when `bound` is not positive
    /// @see next_double
    #[intrinsic]
    pub fn next_int(bound: int) -> int;

    /// Returns a random `double` from `0.0` up to, but not including, `1.0`.
    ///
    /// Compare it with a share to let something happen that often: the result is less than `0.25` in about one of four
    /// calls.
    ///
    /// ```
    /// #xini 1
    /// #scripts allow
    ///
    /// script { extern random; }
    ///
    /// [chest]
    /// chance: double = 0.25
    /// rare = ${ random::next_double() < self.chance }
    /// ```
    ///
    /// @return the random number
    /// @see next_int
    #[intrinsic]
    pub fn next_double() -> double;
}
""";
    }

    // @formatter:on
}
