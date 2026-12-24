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
//! Begin with [date], which has a year, a month and a day and nothing else. Scripts read it from a key, compare it and
//! read its parts; there is no literal for it in a script and no arithmetic.
//!
//! @author Erik Pförtner

script {
    /// A day of the calendar, without a time or a zone, such as `2026-12-19`.
    ///
    /// A file writes it without quotes, with four digits for the year and two each for the month and the day, from
    /// `0000-01-01` to `9999-12-31`. The day must exist: `2028-02-29` is a date, because 2028 is a leap year, and
    /// `2027-02-29` is an error.
    ///
    /// A script has no form of its own for a date; it reads one from a key. Beware of `${ 2026-12-19 }`: this is a
    /// subtraction and gives `1995`.
    ///
    /// A script can do the following with a date:
    ///
    /// - Compare two of them. The earlier day is the smaller one, also for [min], [max] and [List::sorted].
    /// - Read [date::year], [date::month] and [date::day] as numbers.
    /// - Turn it into text, which has the form of the file.
    ///
    /// There is no arithmetic with dates, not even the number of days between two of them, and no reading of a date
    /// from text. Do that in the host.
    ///
    /// Take a [datetime] when the time of the day matters, an [offsetdatetime] for one exact moment, and a [period] for
    /// a number of days or months. Two of these types are never compared with each other.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [sale]
    /// start: date = 2026-12-19
    /// end: date = 2027-01-06
    /// valid = ${ self.start <= self.end } # true
    /// title = ${ "Sale until \\{self.end}" } # "Sale until 2027-01-06"
    /// over_new_year = ${ self.end.year() > self.start.year() } # true
    /// ```
    ///
    /// A Java host reads a `java.time.LocalDate`, for example with `getDate`.
    ///
    /// @see datetime
    /// @see offsetdatetime
    /// @see period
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
        /// The last one depends on the month, and in February on the year.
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
//! Begin with [datetime]. It has no time zone, so it does not say which moment it is; an [offsetdatetime] does. Scripts
//! read it from a key, compare it and read its parts.
//!
//! @author Erik Pförtner

script {
    /// A day with a time, without a zone, such as `2026-12-19T08:30`.
    ///
    /// A file writes a [date], a `T` and a [time], without quotes and without blanks: `2026-12-19T08:30` or
    /// `2026-12-19T08:30:15.5`. Both parts must be there, and each follows the rules of its type. A value with `Z` or
    /// an offset at its end is an [offsetdatetime] and does not load as this type.
    ///
    /// It is what a calendar and a clock on the wall show, and it leaves open in which place. XINI never adds the zone
    /// of the machine: whoever uses the value decides which zone is meant. Take it for something that happens at the
    /// same wall time everywhere, such as an event of each server at its own midnight. For one moment for all, such as
    /// the end of a sale, take an [offsetdatetime]. This is also the type to compare with `clock::now()`; a `datetime`
    /// cannot be compared with it.
    ///
    /// A script has no form of its own for it; it reads one from a key, compares it and reads its parts. The earlier
    /// day and time is the smaller value. There is no arithmetic. As text, seconds that are zero are left out, and a
    /// fraction has three, six or nine digits: `08:30:15.5` becomes `08:30:15.500`.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [release]
    /// freeze: datetime = 2026-12-18T18:00:00
    /// start: datetime = 2026-12-19T08:30:00
    /// in_order = ${ self.freeze < self.start } # true
    /// text = ${ "frozen from \\{self.freeze}" } # "frozen from 2026-12-18T18:00"
    /// ```
    ///
    /// A Java host reads a `java.time.LocalDateTime`, for example with `getDateTime`.
    ///
    /// @see offsetdatetime
    /// @see date
    /// @see time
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
        /// It is `0` when the value has no fraction.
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
//! Moments, the same for the whole world.
//!
//! Begin with [offsetdatetime], which is a day and a time together with the distance to UTC. It is the type to take
//! when something happens at one exact moment, and the type that `clock::now()` returns. Its page explains the one
//! surprise, that `==` also compares the offsets.
//!
//! @author Erik Pförtner

script {
    /// A day with a time and its offset from UTC, and so one exact moment, such as `2026-12-19T08:30+01:00`.
    ///
    /// A file writes a [datetime] and then the offset, without quotes and without blanks. `Z` stands for UTC; any other
    /// offset has a sign, two digits for the hours and two for the minutes, up to `18:00`. `+01` and `+0100` are
    /// errors, and so is a value without an offset: XINI never adds the zone of the machine.
    ///
    /// The offset is a fixed distance, not a time zone. A value with `+01:00` does not move to `+02:00` in summer.
    ///
    /// Values are ordered by their moment, whatever the offsets. Two values are equal only when their offsets are equal
    /// too: `09:30+01:00` and `08:30Z` of one day are the same moment, but `==` gives `false`, and the value with the
    /// later local time is the greater. To ask whether two moments are the same, `==` is therefore the wrong test when
    /// the offsets can differ.
    ///
    /// A script has no form of its own for a moment. It reads one from a key or gets the current one from
    /// `clock::now()`, compares it and reads its parts. The parts are those that are written, not those in UTC. There
    /// is no arithmetic. As text the value keeps its offset, and seconds that are zero are left out. A fraction has
    /// three, six or nine digits in the text, so `08:30:15.5` becomes `08:30:15.500`.
    ///
    /// Take a [datetime] for a wall time that each place reads on its own clock, and a [date] when the time does not
    /// matter.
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
    ///
    /// A sale that starts everywhere at once, and a look at equality:
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [sale]
    /// start: offsetdatetime = 2026-12-19T09:30+01:00
    /// start_utc: offsetdatetime = 2026-12-19T08:30Z
    /// order: offsetdatetime = 2026-12-19T08:45Z
    /// in_sale = ${ self.order >= self.start } # true
    /// equal = ${ self.start == self.start_utc } # false
    /// hour = ${ self.start.hour() } # 9
    /// ```
    ///
    /// A Java host reads a `java.time.OffsetDateTime`, for example with `getOffsetDateTime`.
    ///
    /// @see datetime
    /// @see date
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
        /// It is `0` when the value has no fraction.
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

        /// Returns the offset from UTC in seconds, from `-64800` to `64800`.
        ///
        /// It is positive east of Greenwich, negative west of it, and `0` for `Z`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: offsetdatetime = 2026-12-19T08:30:15.5+01:00
        /// west: offsetdatetime = 2026-12-19T08:30-03:30
        /// result = ${ self.x.offset_seconds() } # 3600
        /// negative = ${ self.west.offset_seconds() } # -12600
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
//! Begin with [period]. Such a length depends on the calendar, since a month has 28 to 31 days. So periods have no
//! order, and no part is converted to another. A [duration] is a length of time that is always the same.
//!
//! @author Erik Pförtner

script {
    /// A length in years, months and days of the calendar, such as `P1Y6M` or `P10D`.
    ///
    /// A file writes a `P` and then the parts, always in the order `Y`, `M`, `W`, `D` and each at most once: `P1Y6M`,
    /// `P2W3D`, `P30D`. Weeks count as 7 days each, so `P2W` becomes `P14D`. A `-` in front, as in `-P1M`, makes all
    /// parts negative; a `+` is allowed and changes nothing. Fractions and hours are not possible: `P1.5Y` and `PT1H`
    /// are errors. Years, months and days each go up to `2147483647`; weeks count into the days.
    ///
    /// A script has no form of its own for a period and does not calculate with it. It reads [period::years],
    /// [period::months] and [period::days], and calculates with these numbers.
    ///
    /// A period has no order, because a month has no fixed length: `P1M` is 28 days in one February and 31 in January.
    /// So `<`, [min] and [List::sorted] are errors. Two periods are equal when all three parts are, so `P14D` equals
    /// `P2W`, but `P12M` and `P1Y` differ.
    ///
    /// Which day a period leads to is decided by whoever adds it to a date, and in a script nothing does. In Java, one
    /// month after January 31 is the last day of February.
    ///
    /// Take a period for what people count on a calendar: a subscription of a month, a warranty of two years. Take a
    /// [duration] for what a clock measures: `24h` is always the same, while a day of the calendar has 23 or 25 hours
    /// when summer time begins or ends.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [archive]
    /// keep: period = P1Y6M
    /// remind: period = P2W
    /// months = ${ self.keep.years() * 12 + self.keep.months() } # 18
    /// days = ${ self.remind.days() } # 14
    /// text = ${ "Reminder after \\{self.remind}" } # "Reminder after P14D"
    /// ```
    ///
    /// A Java host reads a `java.time.Period` with `get(path, Period.class)`.
    ///
    /// @see duration
    /// @see date
    #[intrinsic]
    pub type period;

    impl period {
        /// Returns the years of the period.
        ///
        /// Months are not turned into years, so `P14M` gives `0`.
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

        /// Returns the months of the period.
        ///
        /// Months are not turned into years and days not into months.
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

        /// Returns the days of the period, with 7 for each week.
        ///
        /// Days are not turned into months.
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
//! Begin with [time], which has an hour, a minute, a second and a fraction of a second. Scripts read it from a key,
//! compare it and read its parts; there is no literal for it in a script and no arithmetic.
//!
//! @author Erik Pförtner

script {
    /// A time of the day, without a day or a zone, such as `08:30`.
    ///
    /// A file writes it without quotes, in the 24-hour form and always with two digits: `08:30`, `08:30:15` or
    /// `08:30:15.5`, with one to nine digits after the point. It goes from `00:00` to `23:59:59.999999999`. `8:30`,
    /// `24:00` and `23:59:60` are errors.
    ///
    /// A script has no form of its own for a time; it reads one from a key, compares it and reads its parts. The
    /// earlier time of the day is the smaller one. `08:30` and `08:30:00` are equal, and both become the text `08:30`.
    /// A fraction has three, six or nine digits in the text, so `08:30:15.5` becomes `08:30:15.500`.
    ///
    /// A time belongs to no day, so a range over midnight needs care: `06:00` is less than `22:00`. The example shows
    /// the test for it.
    ///
    /// There is no arithmetic with times. A [duration] since midnight is made from the parts, as `quiet_from` shows,
    /// and can be calculated with. A time says when, a duration how long: a daily restart at `04:00` is a time, a
    /// restart every `4h` is a duration.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [server]
    /// now: time = 23:15
    /// night_start: time = 22:00
    /// night_end: time = 06:00
    /// quiet = ${ self.now >= self.night_start || self.now < self.night_end } # true
    /// quiet_from = ${ self.night_start.hour().h + self.night_start.minute().min } # 22h
    /// ```
    ///
    /// A Java host reads a `java.time.LocalTime`, for example with `getTime`.
    ///
    /// @see datetime
    /// @see duration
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
        /// It is `0` when the time is written without seconds.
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
        /// @see time::nanosecond
        #[intrinsic]
        fn second(self) -> int;

        /// Returns the part of the second in nanoseconds, from `0` to `999999999`.
        ///
        /// It is `0` when the time has no fraction.
        ///
        /// Divide it by `1_000_000` for milliseconds.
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
        /// millis = ${ self.x.nanosecond() / 1_000_000 } # 500
        /// ```
        ///
        /// @return the part of the second in nanoseconds
        /// @see time::second
        #[intrinsic]
        fn nanosecond(self) -> int;
    }
}
""";
    }

    // @formatter:on
}
