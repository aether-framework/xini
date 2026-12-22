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
 * Carries library texts of the module {@code prelude}. Generated from {@code xini-model/src/main/stdlib}, never edited.
 *
 * <p>Each text is returned by a method and not held in a constant: the compiler would copy a constant
 * into every class that names it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class PreludeQuantityTexts {

    /**
     * Rejects instantiation.
     *
     * @throws AssertionError always
     */
    private PreludeQuantityTexts() {
        throw new AssertionError("no instances");
    }

    // @formatter:off

    /**
     * Returns the text of {@code xini:prelude/quantity/duration}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String durationText() {
        return """
#xini 1.1
#module xini.prelude
//! Lengths of time.
//!
//! A duration is written with its unit, such as `1h30min` in a value or `30.s` in a script. It has a fixed length;
//! days, months and years of the calendar are a `period`. A calculation that leaves the range traps with `XINI3001`.
//!
//! @author Erik Pförtner

script {
    /// A length of time, counted in nanoseconds in a signed 64-bit number. It can be negative.
    ///
    /// Its units are `h`, `min`, `s`, `ms`, `us` and `ns`. A file writes `30s`, `1.5h` or `1h30min`; a script can also
    /// write `n.s` for a whole number `n`. Arithmetic that leaves the range traps with `XINI3001`.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// timeout: duration = 30s
    /// twice = ${ self.timeout * 2 } # 1min
    /// ```
    #[intrinsic]
    pub type duration;

    impl duration {
        /// The duration without length.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// result = ${ duration::ZERO.as_nanos() } # 0L
        /// ```
        #[intrinsic]
        const ZERO: Self;

        /// The smallest duration, about minus 292 years.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// result = ${ duration::MIN < duration::ZERO } # true
        /// ```
        #[intrinsic]
        const MIN: Self;

        /// The largest duration, about 292 years.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// result = ${ duration::MAX > 1h } # true
        /// ```
        #[intrinsic]
        const MAX: Self;

        /// Returns the length in nanoseconds.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// t: duration = 2us
        /// result = ${ self.t.as_nanos() } # 2000L
        /// ```
        ///
        /// @return the number of nanoseconds
        #[intrinsic]
        fn as_nanos(self) -> long;

        /// Returns the length in whole milliseconds. A remainder is dropped, so `-1500us` gives `-1`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// t: duration = 1500us
        /// result = ${ self.t.as_millis() } # 1L
        /// ```
        ///
        /// @return the number of milliseconds
        #[intrinsic]
        fn as_millis(self) -> long;

        /// Returns the length in whole seconds. A remainder is dropped, so `-1500ms` gives `-1`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// t: duration = 2min
        /// result = ${ self.t.as_seconds() } # 120L
        /// ```
        ///
        /// @return the number of seconds
        #[intrinsic]
        fn as_seconds(self) -> long;
    }
}
""";
    }

    /**
     * Returns the text of {@code xini:prelude/quantity/quantity}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String quantityText() {
        return """
#xini 1.1
#module xini.prelude
//! What every quantity type has, whatever its units.
//!
//! A quantity type is declared with `unit`, such as `unit Ticks { t = 1, sec = 20t }`. The unit with the factor `1` is
//! the base unit. The base type is `long` unless the declaration names another, as `unit Ticks: int { t = 1 }` does.
//!
//! @author Erik Pförtner

script {
    impl<Q: quantity> Q {
        /// The value without amount.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        /// unit Ticks { t = 1, sec = 20t }
        ///
        /// [demo]
        /// result = ${ Ticks::ZERO.count() } # 0L
        /// ```
        #[intrinsic]
        const ZERO: Self;

        /// The smallest value of the type, which is that of its base type.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        /// unit Ticks { t = 1, sec = 20t }
        ///
        /// [demo]
        /// result = ${ Ticks::MIN < Ticks::ZERO } # true
        /// ```
        #[intrinsic]
        const MIN: Self;

        /// The largest value of the type, which is that of its base type.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        /// unit Ticks { t = 1, sec = 20t }
        ///
        /// [demo]
        /// result = ${ Ticks::MAX > 1sec } # true
        /// ```
        #[intrinsic]
        const MAX: Self;

        /// Returns the amount as a plain number, counted in the base unit.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        /// unit Ticks { t = 1, sec = 20t }
        ///
        /// [demo]
        /// delay: Ticks = 2sec
        /// result = ${ self.delay.count() } # 40L
        /// ```
        ///
        /// @return the number of base units, in the base type of the quantity
        #[intrinsic]
        fn count(self) -> Q::Base;
    }
}
""";
    }

    /**
     * Returns the text of {@code xini:prelude/quantity/size}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String sizeText() {
        return """
#xini 1.1
#module xini.prelude
//! Amounts of data.
//!
//! A size is written with its unit, such as `10MiB` in a value or `10.MiB` in a script, and it is never negative. A
//! calculation that leaves the range traps with `XINI3001`.
//!
//! @author Erik Pförtner

script {
    /// An amount of data, counted in bytes. It is never negative.
    ///
    /// Its units are `B`, then `KB`, `MB`, `GB`, `TB` and `PB` in steps of 1000, and `KiB`, `MiB`, `GiB`, `TiB` and
    /// `PiB` in steps of 1024. A file writes `8MiB` or `1.5KiB`; a script can also write `n.MiB` for a whole number
    /// `n`. Arithmetic that leaves the range traps with `XINI3001`, such as `1B - 2B`.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// buffer: size = 8MiB
    /// twice = ${ self.buffer * 2 } # 16MiB
    /// ```
    #[intrinsic]
    pub type size;

    impl size {
        /// No data at all.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// result = ${ size::ZERO.as_bytes() } # 0L
        /// ```
        #[intrinsic]
        const ZERO: Self;

        /// The smallest size, which is [size::ZERO].
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// result = ${ size::MIN == size::ZERO } # true
        /// ```
        #[intrinsic]
        const MIN: Self;

        /// The largest size, 9,223,372,036,854,775,807 bytes.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// result = ${ size::MAX > 1GiB } # true
        /// ```
        #[intrinsic]
        const MAX: Self;

        /// Returns the size in bytes.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// b: size = 4KiB
        /// result = ${ self.b.as_bytes() } # 4096L
        /// ```
        ///
        /// @return the number of bytes
        #[intrinsic]
        fn as_bytes(self) -> long;
    }
}
""";
    }

    // @formatter:on
}
