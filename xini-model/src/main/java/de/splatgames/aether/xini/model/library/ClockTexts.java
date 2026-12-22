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
     * Returns the text of {@code xini:clock}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String clockText() {
        return """
#xini 1.1
#module xini.clock
#![stable(version = "1.0")]
//! The current time.
//!
//! A file asks for it with `extern clock;`, and the host must grant it. Two calls can give different values.
//!
//! @author Erik Pförtner

script {
    /// Returns the current date and time in UTC. The offset is always `0`.
    ///
    /// ```
    /// #xini 1
    /// #scripts allow
    ///
    /// script { extern clock; }
    ///
    /// [demo]
    /// year = ${ clock::now().year() }
    /// ```
    ///
    /// @return the current date and time in UTC
    /// @trap XINI3018 when the clock of the host fails
    /// @see unix_millis
    #[intrinsic]
    pub fn now() -> offsetdatetime;

    /// Returns the milliseconds since 1970-01-01 00:00 UTC.
    ///
    /// ```
    /// #xini 1
    /// #scripts allow
    ///
    /// script { extern clock; }
    ///
    /// [demo]
    /// started = ${ clock::unix_millis() }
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
