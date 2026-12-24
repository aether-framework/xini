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
//! Begin with [duration], the type of every timeout, interval and delay. Its page lists the units, the forms in a file
//! and in a script, and what a calculation gives.
//!
//! A length in days, months or years of the calendar is a [period]. A point in time is a [date], a [time], a [datetime]
//! or an [offsetdatetime].
//!
//! @author Erik Pförtner

script {
    /// A length of time that is always the same, such as `30s` or `1h30min`.
    ///
    /// It is counted in whole nanoseconds and can be negative. The units are `h`, `min`, `s`, `ms`, `us` and `ns`.
    /// There is no unit for a day: write `24h`, because `1d` is the number `1.0`. A file and a script write these
    /// forms, without blanks:
    ///
    /// - `30s`, a number and its unit. A number alone is no duration.
    /// - `1h30min`, several units from the largest to the smallest.
    /// - `1.5h`, with a fraction in the last part, if the result is a whole number of nanoseconds.
    /// - `-30s`, with one sign in front that holds for all parts.
    /// - `n.s`, only in a script: the whole number `n` counted in a unit.
    ///
    /// A script calculates with durations `a` and `b` and a `long` `n`:
    ///
    /// - `a + b`, `a - b`, `-a` and the remainder `a % b` are durations.
    /// - `a * n`, `n * a` and `a / n` are durations. A division drops what is smaller than a nanosecond.
    /// - `a / b` is a `long`: how many times `b` fits into `a`.
    ///
    /// An `int` from a key is first converted with `n.to<long>()`. There is no `a * 1.5`; write `a * 3 / 2`.
    ///
    /// Durations are compared by their length, so `90min` equals `1h30min`. The range is about 292 years in each
    /// direction. A value beyond it does not load, and a calculation that leaves it traps with `XINI3001`. Dividing by
    /// zero traps with `XINI3002`.
    ///
    /// As text, a duration has the largest unit that needs no fraction: `1h30min` becomes `90min`. [string::parse]
    /// reads one from text. For a length in days or months of the calendar take a [period].
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [server]
    /// timeout: duration = 1h30min
    /// retries: int = 3
    /// minutes = ${ self.timeout / 1min } # 90L
    /// per_try = ${ self.timeout / self.retries.to<long>() } # 30min
    /// text = ${ "closes after \\{self.timeout}" } # "closes after 90min"
    /// ```
    ///
    /// A number from another key becomes a duration through its unit:
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [backup]
    /// every_hours: int = 6
    /// interval = ${ self.every_hours.h } # 6h
    /// grace = ${ min(self.interval / 10, 30min) } # 30min
    /// ```
    ///
    /// A Java host reads a `java.time.Duration`, for example with `getDuration`.
    ///
    /// @see period
    /// @see size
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

        /// The smallest duration, `-9223372036854775808ns`, which is about minus 292 years.
        ///
        /// Its opposite is one nanosecond larger than [duration::MAX], so `-duration::MIN` traps with `XINI3001`.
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

        /// The largest duration, `9223372036854775807ns`, which is about 292 years.
        ///
        /// It can stand for "no limit" where a duration is needed. Adding to it traps with `XINI3001`; `+|` stays at
        /// the largest value instead.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// result = ${ duration::MAX > 1h } # true
        /// capped = ${ duration::MAX +| 1h == duration::MAX } # true
        /// ```
        #[intrinsic]
        const MAX: Self;

        /// Returns the length in nanoseconds. Nothing is lost, because a duration is counted in nanoseconds.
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
        /// @return the number of nanoseconds, negative for a negative duration
        /// @see duration::as_millis
        #[intrinsic]
        fn as_nanos(self) -> long;

        /// Returns the length in whole milliseconds. A remainder is dropped, so `-1500us` gives `-1` and `900us` gives
        /// `0`.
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
        /// @return the number of milliseconds, negative for a negative duration
        /// @see duration::as_nanos
        #[intrinsic]
        fn as_millis(self) -> long;

        /// Returns the length in whole seconds. A remainder is dropped, so `-1500ms` gives `-1` and `900ms` gives `0`.
        ///
        /// There is no such method for minutes and hours. Divide by the unit instead: `t / 1min`.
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
        /// minutes = ${ self.t / 1min } # 2L
        /// ```
        ///
        /// @return the number of seconds, negative for a negative duration
        /// @see duration::as_millis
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
