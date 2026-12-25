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
final class PreludeOutcomeTexts {

    /**
     * Rejects instantiation.
     *
     * @throws AssertionError always
     */
    private PreludeOutcomeTexts() {
        throw new AssertionError("no instances");
    }

    // @formatter:off

    /**
     * Returns the text of {@code xini:prelude/outcome/option}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String optionText() {
        return """
#xini 1.1
#module xini.prelude
//! Values that may be missing.
//!
//! `T?` is the type of such a value: [Option::Some] holds one, [Option::None] does not. [Option::unwrap] and
//! [Option::expect] trap with `XINI3007` when the value is missing. [Option::unwrap_or], `??` and `match` handle both
//! cases.
//!
//! [Option::map] and [Option::and_then] go on with a value that is there and pass [Option::None] through.
//! [Option::ok_or] turns the optional into a [Result] with a reason.
//!
//! @author Erik Pförtner

script {
    /// A value that may be missing, written `T?`: `Some(x)` holds one, [Option::None] does not.
    ///
    /// XINI has no `null`. A value that may be missing says so in its type, and `int?` does not fit where an [int] is
    /// expected. So the check of a script finds the place where a missing value was forgotten, before anything runs.
    ///
    /// `T?` is the only way to write the type; `Option<T>` is not accepted in a file or in a script.
    ///
    /// In a file `port: int? = 80` has a value. `port: int?` has none. Leave out the `=` as well: `port: int? =` is
    /// an error, and for a `string?` it is the empty text. The word [Option::None] belongs to scripts: in a file it is
    /// an error for an `int?` and an ordinary text for a `string?`.
    ///
    /// A script does not wrap a value by itself: write `Some(5)`. Methods such as [List::first], [Map::get] and
    /// [string::find] return an optional.
    ///
    /// There are several ways to get at the value:
    ///
    /// - `o ?? 10` gives a default, which is computed only when the value is missing.
    /// - `o.unwrap_or(10)` does the same, but always computes the default.
    /// - `if let Some(p) = o { }` runs its block only for a value.
    /// - `match o { Some(p) => p, None => 0 }` handles both cases, and forgetting [Option::None] is an error.
    /// - `o?` takes the value, or ends the function with [Option::None]. The function must return an optional itself.
    /// - `o.unwrap()` traps with `XINI3007` when the value is missing.
    ///
    /// `==` compares two optionals: [Option::None] equals `None`, and `Some(1)` equals `Some(1)`. There is no `<`. An
    /// optional of an optional is written `(int?)?`, in scripts only.
    ///
    /// Take a [Result] when the reader must learn why there is no value.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [server]
    /// ports: List<int> = []
    /// port = ${ self.ports.first() ?? 8080 } # 8080
    /// text = ${ match self.ports.first() { Some(p) => p.to_string(), None => "default" } } # "default"
    /// ```
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [shop]
    /// prices: Map<string, int> = { tea = 4, cup = 9 }
    /// fn total(a: string, b: string) -> int? { Some(self.prices.get(a)? + self.prices.get(b)?) }
    /// gift = ${ self.total("tea", "cup") ?? 0 } # 13
    /// lost = ${ self.total("tea", "pot") ?? 0 } # 0
    /// ```
    ///
    /// The host reads the value as its own type. When it is missing, `getInt("server.port")` throws a
    /// `XiniMissingKeyException`, `getInt("server.port", 8080)` returns the default and `findInt("server.port")`
    /// returns `null`. A component of a record may be a `java.util.Optional`.
    ///
    /// @see Result
    /// @see Map::get
    #[intrinsic]
    pub enum Option<T> { Some(T), None }

    impl<T> T? {
        /// Returns whether there is a value.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [80]
        /// result = ${ self.ports.first().is_some() } # true
        /// ```
        ///
        /// @return `true` for [Option::Some]
        /// @see Option::is_none
        #[intrinsic]
        fn is_some(self) -> bool;

        /// Returns whether the value is missing.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [80]
        /// result = ${ self.ports.get(5).is_none() } # true
        /// ```
        ///
        /// @return `true` for [Option::None]
        /// @see Option::is_some
        #[intrinsic]
        fn is_none(self) -> bool;

        /// Calls `f` with the value and returns the result as an optional. [Option::None] stays `None`, and `f` is not
        /// called.
        ///
        /// Cost: steps 1 + function call; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [80]
        /// result = ${ self.ports.first().map(|p| p + 8000).unwrap_or(0) } # 8080
        /// ```
        ///
        /// @param f gives the new value for the old one
        /// @return the new value, or [Option::None]
        /// @see Option::and_then
        #[intrinsic]
        fn map<U>(self, f: fn(T) -> U) -> U?;

        /// Calls `f` with the value, where `f` may find nothing itself. [Option::None] stays `None`, and `f` is not
        /// called.
        ///
        /// Use [Option::map] when `f` always has a result.
        ///
        /// Cost: steps 1 + function call; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [1, 80]
        /// result = ${ self.ports.first().and_then(|i| self.ports.get(i)).unwrap_or(0) } # 80
        /// ```
        ///
        /// @param f gives an optional value for the old one
        /// @return the result of `f`, or [Option::None]
        /// @see Option::map
        #[intrinsic]
        fn and_then<U>(self, f: fn(T) -> U?) -> U?;

        /// Returns the value, or `d` when it is missing.
        ///
        /// `d` is computed in every case. Write `o ?? d` to compute it only when it is needed.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = []
        /// result = ${ self.ports.first().unwrap_or(8080) } # 8080
        /// ```
        ///
        /// @param d the replacement
        /// @return the value or `d`
        #[intrinsic]
        fn unwrap_or(self, d: T) -> T;

        /// Returns the value as [Result::Ok], or `Err(e)` when it is missing.
        ///
        /// `e` is computed in every case.
        ///
        /// Cost: steps 1; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = []
        /// result = ${ self.ports.first().ok_or("no port").is_err() } # true
        /// ```
        ///
        /// @param e the error for a missing value
        /// @return [Result::Ok] with the value, or `Err(e)`
        /// @see Result
        #[intrinsic]
        fn ok_or<U>(self, e: U) -> Result<T, U>;

        /// Returns the value and stops the evaluation when it is missing.
        ///
        /// Prefer [Option::unwrap_or] or `match` when a missing value can happen.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [80]
        /// result = ${ self.ports.first().unwrap() } # 80
        /// ```
        ///
        /// @return the value
        /// @trap XINI3007 when the value is missing
        /// @see Option::unwrap_or
        /// @see Option::expect
        #[intrinsic]
        fn unwrap(self) -> T;

        /// Returns the value and stops the evaluation with `msg` when it is missing.
        ///
        /// `msg` is computed in every case.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [80]
        /// result = ${ self.ports.first().expect("at least one port") } # 80
        /// ```
        ///
        /// @param msg says what was expected
        /// @return the value
        /// @trap XINI3007 with `msg` in the message, when the value is missing
        /// @see Option::unwrap
        #[intrinsic]
        fn expect(self, msg: string) -> T;
    }
}
""";
    }

    /**
     * Returns the text of {@code xini:prelude/outcome/result}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String resultText() {
        return """
#xini 1.1
#module xini.prelude
//! The outcome of an operation that can fail.
//!
//! [Result::Ok] holds the value, [Result::Err] says what went wrong; [string::parse] returns one. [Result::unwrap] and
//! [Result::expect] trap with `XINI3007` on an `Err`. [Result::unwrap_or], `??` and `match` handle both cases.
//!
//! [Result::map] and [Result::and_then] go on after a success, [Result::map_err] rewrites the error, and [Result::ok]
//! drops it.
//!
//! @author Erik Pförtner

script {
    /// The outcome of an operation that can fail: `Ok(x)` holds the result, `Err(e)` says what went wrong.
    ///
    /// `T` is the type of the result and `E` the type of the error. The error is often a text for the reader. An enum
    /// of your own suits better when the caller treats each error in its own way.
    ///
    /// A result exists only inside a script. A key cannot have this type, so a script takes the value out before it
    /// gives it to a key.
    ///
    /// `Ok(1)` alone does not say what an error would be. Write the type once, as the return type of a function or in
    /// `let r: Result<int, string> = Ok(1)`.
    ///
    /// There are several ways to go on with a result:
    ///
    /// - `r?` takes the value, or ends the function with the error. The function must return a `Result` itself.
    /// - `match r { Ok(n) => n, Err(_) => 0 }` handles both cases, and forgetting one is an error.
    /// - `if let Ok(n) = r { }` runs its block only after a success.
    /// - `r ?? 0` gives a default and drops the error.
    /// - `r.unwrap()` traps with `XINI3007` after a failure.
    ///
    /// Choose between a result and [fail()] by asking who can deal with the problem. [fail()] stops the evaluation,
    /// and nothing in the file can catch it. That is right when the configuration makes no sense without the value. A
    /// result leaves the decision to the caller, who may take a default. When the reason does not matter, an optional
    /// is enough; see [Option].
    ///
    /// Two results are equal when both are [Result::Ok] or both are [Result::Err] and their contents are equal.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [server]
    /// raw: string = "80a"
    /// fn check(s: string) -> Result<int, string> {
    ///     let n = s.parse<int>()?;
    ///     if n > 0 { Ok(n) } else { Err("the port must be above 0") }
    /// }
    /// port = ${ self.check(self.raw) ?? 8080 } # 8080
    /// note = ${ match self.check(self.raw) { Ok(_) => "fine", Err(e) => e } } # "'80a' is not an int"
    /// low = ${ match self.check("0") { Ok(_) => "fine", Err(e) => e } } # "the port must be above 0"
    /// ```
    ///
    /// The host never sees a result. It reads the value of the key, or gets a `XiniScriptFailedException` when the
    /// script stopped.
    ///
    /// @see Option
    /// @see fail
    /// @see string::parse
    #[intrinsic]
    pub enum Result<T, E> { Ok(T), Err(E) }

    impl<T, E> Result<T, E> {
        /// Returns whether the operation succeeded.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "80"
        /// result = ${ self.s.parse<int>().is_ok() } # true
        /// ```
        ///
        /// @return `true` for [Result::Ok]
        /// @see Result::is_err
        #[intrinsic]
        fn is_ok(self) -> bool;

        /// Returns whether the operation failed.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "x"
        /// result = ${ self.s.parse<int>().is_err() } # true
        /// ```
        ///
        /// @return `true` for [Result::Err]
        /// @see Result::is_ok
        #[intrinsic]
        fn is_err(self) -> bool;

        /// Calls `f` with the result and returns the new one as [Result::Ok]. An [Result::Err] stays as it is, and `f`
        /// is not called.
        ///
        /// Cost: steps 1 + function call; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "80"
        /// result = ${ self.s.parse<int>().map(|p| p + 8000).unwrap_or(0) } # 8080
        /// ```
        ///
        /// @param f gives the new result for the old one
        /// @return [Result::Ok] with the new result, or the error
        /// @see Result::map_err
        /// @see Result::and_then
        #[intrinsic]
        fn map<U>(self, f: fn(T) -> U) -> Result<U, E>;

        /// Calls `f` with the error and returns the new one as [Result::Err]. An [Result::Ok] stays as it is, and `f`
        /// is not called.
        ///
        /// Cost: steps 1 + function call; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "x"
        /// result = ${ self.s.parse<int>().map_err(|e| e.len() > 0).is_err() } # true
        /// ```
        ///
        /// @param f gives the new error for the old one
        /// @return the result, or [Result::Err] with the new error
        /// @see Result::map
        #[intrinsic]
        fn map_err<U>(self, f: fn(E) -> U) -> Result<T, U>;

        /// Calls `f` with the result, where `f` may fail itself. An [Result::Err] stays as it is, and `f` is not
        /// called.
        ///
        /// Cost: steps 1 + function call; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "80"
        /// result = ${ self.s.parse<int>().and_then(|p| if p > 0 { Ok(p) } else { Err("not a port") }).is_ok() } # true
        /// ```
        ///
        /// @param f continues with the result
        /// @return the outcome of `f`, or the first error
        /// @see Result::map
        #[intrinsic]
        fn and_then<U>(self, f: fn(T) -> Result<U, E>) -> Result<U, E>;

        /// Returns the result, or `d` when the operation failed.
        ///
        /// `d` is computed in every case. Write `r ?? d` to compute it only when it is needed.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "x"
        /// result = ${ self.s.parse<int>().unwrap_or(8080) } # 8080
        /// ```
        ///
        /// @param d the replacement
        /// @return the result or `d`
        #[intrinsic]
        fn unwrap_or(self, d: T) -> T;

        /// Returns the result as an optional and drops the error.
        ///
        /// Cost: steps 1; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "80"
        /// result = ${ self.s.parse<int>().ok().is_some() } # true
        /// ```
        ///
        /// @return [Option::Some] with the result, or [Option::None]
        /// @see Option
        #[intrinsic]
        fn ok(self) -> T?;

        /// Returns the result and stops the evaluation when the operation failed.
        ///
        /// The message of the trap does not contain the error. Prefer [Result::unwrap_or] or `match` when a failure can
        /// happen.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "80"
        /// result = ${ self.s.parse<int>().unwrap() } # 80
        /// ```
        ///
        /// @return the result
        /// @trap XINI3007 when the operation failed
        /// @see Result::unwrap_or
        /// @see Result::expect
        #[intrinsic]
        fn unwrap(self) -> T;

        /// Returns the result and stops the evaluation with `msg` when the operation failed.
        ///
        /// `msg` is computed in every case. The message of the trap does not contain the error.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "80"
        /// result = ${ self.s.parse<int>().expect("a port number") } # 80
        /// ```
        ///
        /// @param msg says what was expected
        /// @return the result
        /// @trap XINI3007 with `msg` in the message, when the operation failed
        /// @see Result::unwrap
        #[intrinsic]
        fn expect(self, msg: string) -> T;
    }
}
""";
    }

    // @formatter:on
}
