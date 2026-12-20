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
final class PreludeTemporalTexts {

    /**
     * Rejects instantiation.
     *
     * @throws AssertionError always
     */
    private PreludeTemporalTexts() {
        throw new AssertionError("no instances");
    }

    // @formatter:off

    /**
     * Returns the text of {@code xini:prelude/temporal/date}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String dateText() {
        return """
#xini 1.1
#module xini.prelude
//! Days of the calendar.
//!
//! A date has no time and no time zone. Scripts read it from a key, compare it and read its parts; there is no literal
//! for it in a script and no arithmetic.
//!
//! @author Erik Pförtner

script {
    /// A day of the calendar, without a time or a zone. It is written without quotes as year, month and day, from
    /// `0000-01-01` to `9999-12-31`.
    ///
    /// A script has no form of its own for a date; it reads one from a key.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// start: date = 2026-12-19
    /// end: date = 2027-01-06
    /// valid = ${ self.start < self.end } # true
    /// ```
    #[intrinsic]
    pub type date;

    impl date {
        /// Returns the year.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: date = 2026-12-19
        /// result = ${ self.x.year() } # 2026
        /// ```
        ///
        /// @return the year
        #[intrinsic]
        fn year(self) -> int;

        /// Returns the month, from `1` to `12`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: date = 2026-12-19
        /// result = ${ self.x.month() } # 12
        /// ```
        ///
        /// @return the month
        #[intrinsic]
        fn month(self) -> int;

        /// Returns the day of the month, from `1` to `31`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: date = 2026-12-19
        /// result = ${ self.x.day() } # 19
        /// ```
        ///
        /// @return the day of the month
        #[intrinsic]
        fn day(self) -> int;
    }
}
""";
    }

    /**
     * Returns the text of {@code xini:prelude/temporal/datetime}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String datetimeText() {
        return """
#xini 1.1
#module xini.prelude
//! A day with a time.
//!
//! It has no time zone, so it does not say which moment it is; an `offsetdatetime` does. Scripts read it from a key,
//! compare it and read its parts.
//!
//! @author Erik Pförtner

script {
    /// A day with a time, without a zone. It is written without quotes and with a `T` between the two, such as
    /// `2026-12-19T08:30` or `2026-12-19T08:30:15.5`.
    ///
    /// A script has no form of its own for it; it reads one from a key.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// freeze: datetime = 2026-12-18T18:00:00
    /// release: datetime = 2026-12-19T08:30:00
    /// late = ${ self.release > self.freeze } # true
    /// ```
    #[intrinsic]
    pub type datetime;

    impl datetime {
        /// Returns the year.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: datetime = 2026-12-19T08:30:15.5
        /// result = ${ self.x.year() } # 2026
        /// ```
        ///
        /// @return the year
        #[intrinsic]
        fn year(self) -> int;

        /// Returns the month, from `1` to `12`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: datetime = 2026-12-19T08:30:15.5
        /// result = ${ self.x.month() } # 12
        /// ```
        ///
        /// @return the month
        #[intrinsic]
        fn month(self) -> int;

        /// Returns the day of the month, from `1` to `31`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: datetime = 2026-12-19T08:30:15.5
        /// result = ${ self.x.day() } # 19
        /// ```
        ///
        /// @return the day of the month
        #[intrinsic]
        fn day(self) -> int;

        /// Returns the hour, from `0` to `23`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: datetime = 2026-12-19T08:30:15.5
        /// result = ${ self.x.hour() } # 8
        /// ```
        ///
        /// @return the hour
        #[intrinsic]
        fn hour(self) -> int;

        /// Returns the minute, from `0` to `59`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: datetime = 2026-12-19T08:30:15.5
        /// result = ${ self.x.minute() } # 30
        /// ```
        ///
        /// @return the minute
        #[intrinsic]
        fn minute(self) -> int;

        /// Returns the second, from `0` to `59`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: datetime = 2026-12-19T08:30:15.5
        /// result = ${ self.x.second() } # 15
        /// ```
        ///
        /// @return the second
        #[intrinsic]
        fn second(self) -> int;

        /// Returns the part of the second in nanoseconds, from `0` to `999999999`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: datetime = 2026-12-19T08:30:15.5
        /// result = ${ self.x.nanosecond() } # 500000000
        /// ```
        ///
        /// @return the part of the second in nanoseconds
        #[intrinsic]
        fn nanosecond(self) -> int;
    }
}
""";
    }

    /**
     * Returns the text of {@code xini:prelude/temporal/offsetdatetime}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String offsetdatetimeText() {
        return """
#xini 1.1
#module xini.prelude
//! A moment.
//!
//! It is a day and a time with the distance to UTC, and `clock::now()` returns one. The earlier moment is the
//! smaller value, whatever the offsets. Two values of one moment with different offsets are not equal, and the one with
//! the later local date and time is the greater.
//!
//! @author Erik Pförtner

script {
    /// A day with a time and its offset from UTC, and so a moment on the time line. It is written without quotes, with
    /// `Z` for UTC or an offset of hours and minutes: `2026-12-19T08:30:00Z`, `2026-12-19T08:30:00+01:00`.
    ///
    /// Values are ordered by their moment, and at the same moment by the date and time as written. Two values are equal
    /// only when their offsets are equal too. `09:30+01:00` and `08:30Z` of one day are the same moment, but `==`
    /// gives `false`, and `09:30+01:00` is the greater of the two.
    ///
    /// The parts are read as written, at the offset of the value, and not converted to UTC.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// berlin: offsetdatetime = 2026-12-19T08:30:00+01:00
    /// london: offsetdatetime = 2026-12-19T08:30:00Z
    /// earlier = ${ self.berlin < self.london } # true
    /// ```
    #[intrinsic]
    pub type offsetdatetime;

    impl offsetdatetime {
        /// Returns the year.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: offsetdatetime = 2026-12-19T08:30:15.5+01:00
        /// result = ${ self.x.year() } # 2026
        /// ```
        ///
        /// @return the year
        #[intrinsic]
        fn year(self) -> int;

        /// Returns the month, from `1` to `12`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: offsetdatetime = 2026-12-19T08:30:15.5+01:00
        /// result = ${ self.x.month() } # 12
        /// ```
        ///
        /// @return the month
        #[intrinsic]
        fn month(self) -> int;

        /// Returns the day of the month, from `1` to `31`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: offsetdatetime = 2026-12-19T08:30:15.5+01:00
        /// result = ${ self.x.day() } # 19
        /// ```
        ///
        /// @return the day of the month
        #[intrinsic]
        fn day(self) -> int;

        /// Returns the hour, from `0` to `23`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: offsetdatetime = 2026-12-19T08:30:15.5+01:00
        /// result = ${ self.x.hour() } # 8
        /// ```
        ///
        /// @return the hour
        #[intrinsic]
        fn hour(self) -> int;

        /// Returns the minute, from `0` to `59`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: offsetdatetime = 2026-12-19T08:30:15.5+01:00
        /// result = ${ self.x.minute() } # 30
        /// ```
        ///
        /// @return the minute
        #[intrinsic]
        fn minute(self) -> int;

        /// Returns the second, from `0` to `59`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: offsetdatetime = 2026-12-19T08:30:15.5+01:00
        /// result = ${ self.x.second() } # 15
        /// ```
        ///
        /// @return the second
        #[intrinsic]
        fn second(self) -> int;

        /// Returns the part of the second in nanoseconds, from `0` to `999999999`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: offsetdatetime = 2026-12-19T08:30:15.5+01:00
        /// result = ${ self.x.nanosecond() } # 500000000
        /// ```
        ///
        /// @return the part of the second in nanoseconds
        #[intrinsic]
        fn nanosecond(self) -> int;

        /// Returns the offset from UTC in seconds. It is negative west of Greenwich.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: offsetdatetime = 2026-12-19T08:30:15.5+01:00
        /// result = ${ self.x.offset_seconds() } # 3600
        /// ```
        ///
        /// @return the offset in seconds
        #[intrinsic]
        fn offset_seconds(self) -> int;
    }
}
""";
    }

    /**
     * Returns the text of {@code xini:prelude/temporal/period}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String periodText() {
        return """
#xini 1.1
#module xini.prelude
//! Lengths in days, months and years.
//!
//! Such a length depends on the calendar, since a month has 28 to 31 days. So periods have no order, and no part is
//! converted to another. A `duration` is a length of time that is always the same.
//!
//! @author Erik Pförtner

script {
    /// A length in years, months and days, such as `P1Y6M` or `P10D`. A `-` in front, as in `-P1M`, makes all parts
    /// negative. Weeks, as in `P2W`, count as 7 days each.
    ///
    /// It has no order, because a month has no fixed length. Two periods are equal when all three parts are, so `P12M`
    /// and `P1Y` differ.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// keep: period = P1Y6M
    /// months = ${ self.keep.years() * 12 + self.keep.months() } # 18
    /// ```
    #[intrinsic]
    pub type period;

    impl period {
        /// Returns the years of the period. Months are not turned into years, so `P14M` gives `0`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: period = P1Y2M3D
        /// result = ${ self.x.years() } # 1
        /// ```
        ///
        /// @return the number of years
        #[intrinsic]
        fn years(self) -> int;

        /// Returns the months of the period. Months are not turned into years and days not into months.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: period = P1Y2M3D
        /// result = ${ self.x.months() } # 2
        /// ```
        ///
        /// @return the number of months
        #[intrinsic]
        fn months(self) -> int;

        /// Returns the days of the period, with 7 for each week. Days are not turned into months.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: period = P1Y2M3D
        /// result = ${ self.x.days() } # 3
        /// ```
        ///
        /// @return the number of days
        #[intrinsic]
        fn days(self) -> int;
    }
}
""";
    }

    /**
     * Returns the text of {@code xini:prelude/temporal/time}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String timeText() {
        return """
#xini 1.1
#module xini.prelude
//! Times of the day.
//!
//! A time has no day and no time zone. Scripts read it from a key, compare it and read its parts; there is no literal
//! for it in a script and no arithmetic.
//!
//! @author Erik Pförtner

script {
    /// A time of the day, without a day or a zone. It is written without quotes, such as `08:30`, `08:30:15` or
    /// `08:30:15.5`, with at most nine digits after the point.
    ///
    /// A script has no form of its own for a time; it reads one from a key.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// open: time = 08:30
    /// close: time = 17:00
    /// valid = ${ self.open < self.close } # true
    /// ```
    #[intrinsic]
    pub type time;

    impl time {
        /// Returns the hour, from `0` to `23`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: time = 08:30:15.5
        /// result = ${ self.x.hour() } # 8
        /// ```
        ///
        /// @return the hour
        #[intrinsic]
        fn hour(self) -> int;

        /// Returns the minute, from `0` to `59`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: time = 08:30:15.5
        /// result = ${ self.x.minute() } # 30
        /// ```
        ///
        /// @return the minute
        #[intrinsic]
        fn minute(self) -> int;

        /// Returns the second, from `0` to `59`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: time = 08:30:15.5
        /// result = ${ self.x.second() } # 15
        /// ```
        ///
        /// @return the second
        #[intrinsic]
        fn second(self) -> int;

        /// Returns the part of the second in nanoseconds, from `0` to `999999999`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: time = 08:30:15.5
        /// result = ${ self.x.nanosecond() } # 500000000
        /// ```
        ///
        /// @return the part of the second in nanoseconds
        #[intrinsic]
        fn nanosecond(self) -> int;
    }
}
""";
    }

    // @formatter:on
}
