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
final class PreludeTexts {

    /**
     * Rejects instantiation.
     *
     * @throws AssertionError always
     */
    private PreludeTexts() {
        throw new AssertionError("no instances");
    }

    // @formatter:off

    /**
     * Returns the text of {@code xini:prelude/module}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String moduleText() {
        return """
#xini 1.1
#module xini.prelude
#![stable(version = "1.0")]
//! Everything that a script has without a `use`.
//!
//! These types, functions and methods are there in every file whose scripts run. By theme:
//!
//! - Yes and no: [boolean], also written `bool`.
//! - Numbers: [int] and [long], [float] and [double], and the types of an exact width from [i8] to [u64]. [bigint] and
//!   [decimal] calculate without a limit and without rounding of tenths.
//! - Text: [string], [char], [path] and [uri].
//! - Several values: [List] and [Map].
//! - A value that may be missing or an action that may fail: [Option], also written `string?`, and [Result].
//! - Amounts with a unit: [duration], [size], and the types that a file declares itself with `unit`.
//! - The calendar and the clock: [date], [time], [datetime], [offsetdatetime] and [period].
//! - The configuration itself: [Section] for `self` and `root`, and [Value] for a key whose type is not known.
//! - Functions for all of them: [min], [max] and [clamp] compare values, [assert] and [fail] stop with a message,
//!   [debug] shows a value, and [todo] and [unreachable] mark places that are not finished or never reached.
//!
//! Begin with the type of the key that you want to calculate with; its page lists the operators and the methods.
//!
//! The current time, random numbers and environment variables are not among these. A file asks for them with `extern`,
//! and the host must grant them.
//!
//! Any call can also stop at a limit that the host sets for scripts: steps (`XINI3011`), call depth (`XINI3012`),
//! memory and length (`XINI3013`) or time (`XINI3015`). The single declarations do not repeat these. A declaration
//! marked `#[intrinsic]` has no body here, because XINI itself supplies it.
//!
//! ```xini
//! #xini 1
//! #scripts allow
//!
//! [server]
//! name: string = "Lobby"
//! players: int = 40
//! idle: duration = 90s
//! motd = ${ "\\{self.name.to_upper()}: \\{self.players} players" } # "LOBBY: 40 players"
//! threads = ${ clamp(self.players / 10, 2, 16) } # 4
//! timeout = ${ max(self.idle, 2min) } # 2min
//! ```
//!
//! @author Erik Pförtner
""";
    }

    // @formatter:on
}
