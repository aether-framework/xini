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
 * Carries library texts of the module {@code clock}. Generated from {@code xini-model/src/main/stdlib}, never edited.
 *
 * <p>Each text is returned by a method and not held in a constant: the compiler would copy a constant
 * into every class that names it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ClockTexts {

    /**
     * Rejects instantiation.
     *
     * @throws AssertionError always
     */
    private ClockTexts() {
        throw new AssertionError("no instances");
    }

    // @formatter:off

    /**
     * Returns the text of {@code xini:clock/module}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String moduleText() {
        return """
#xini 1.1
#module xini.clock
#![stable(version = "1.0")]
//! The current time.
//!
//! Begin with [now], which gives a moment with its parts, or with [unix_millis] for a plain number.
//!
//! The clock is a capability: a script has it only when the file asks and the host agrees. The file writes
//! `extern clock;` in a `script` block, and without this line a use is the error `XINI2619`. The host grants it with
//! `ScriptPolicy.allow().clock(Clock.systemUTC())`. When the scripts of a file may run but the clock is not granted,
//! the file does not load and reports `XINI2613`.
//!
//! The host may also pass a clock that stands still, for example in a test. A key that is computed from the clock is
//! not fixed when the file loads, so do not expect the same value from two reads.
//!
//! @author Erik Pförtner
""";
    }

    /**
     * Returns the text of {@code xini:clock/time}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String timeText() {
        return """
#xini 1.1
#module xini.clock
//! The current time, as a moment with its parts or as a plain number.
//!
//! @author Erik Pförtner

script {
    /// Returns the current date and time in UTC. The offset is always `0`.
    ///
    /// This is so even when the clock of the host has another zone. The hour is therefore not the hour on the wall in
    /// most places, and a script cannot find out the local zone.
    ///
    /// Two calls can give different values. A script that needs one moment several times keeps it in a variable.
    /// Compare the result with a key of the type `offsetdatetime`; a `datetime` or a `date` does not mix with it.
    ///
    /// ```
    /// #xini 1
    /// #scripts allow
    ///
    /// script { extern clock; }
    ///
    /// [sale]
    /// start: offsetdatetime = 2026-12-19T09:00+01:00
    /// end: offsetdatetime = 2027-01-06T00:00+01:00
    /// running = ${ let now = clock::now(); now >= self.start && now < self.end }
    /// ```
    ///
    /// @return the current date and time in UTC
    /// @trap XINI3018 when the clock of the host fails
    /// @see unix_millis
    #[intrinsic]
    pub fn now() -> offsetdatetime;

    /// Returns the milliseconds since 1970-01-01 00:00 UTC, from the clock that the host grants.
    ///
    /// This is the form in which many programs and databases store a moment, and the only one with which a script can
    /// calculate: the difference of two values is a number of milliseconds, and `n.ms` makes a duration of it.
    ///
    /// ```
    /// #xini 1
    /// #scripts allow
    ///
    /// script { extern clock; }
    ///
    /// [season]
    /// started: long = 1_797_667_200_000
    /// running_for = ${ (clock::unix_millis() - self.started).ms }
    /// ```
    ///
    /// @return the number of milliseconds, negative before 1970
    /// @trap XINI3018 when the clock of the host fails
    /// @see now
    #[intrinsic]
    pub fn unix_millis() -> long;
}
""";
    }

    // @formatter:on
}
