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
//! `T?` is the type of such a value: `Some` holds one, `None` does not. [Option::unwrap] and [Option::expect] trap
//! with `XINI3007` when the value is missing. [Option::unwrap_or] and `match` handle both cases.
//!
//! @author Erik Pförtner

script {
    /// A value that may be missing, written `T?`: `Some(x)` holds one, `None` does not.
    ///
    /// There is no type name `Option` in a file; this declaration exists so that `Some` and `None` have a place.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// ports: List<int> = [80]
    /// port = ${ match self.ports.first() { Some(p) => p, None => 0 } } # 80
    /// ```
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
        /// @return `true` for `Some`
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
        /// @return `true` for `None`
        #[intrinsic]
        fn is_none(self) -> bool;

        /// Calls `f` with the value and returns the result as an optional. `None` stays `None`, and `f` is not called.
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
        /// @return the new value, or `None`
        #[intrinsic]
        fn map<U>(self, f: fn(T) -> U) -> U?;

        /// Calls `f` with the value, where `f` may find nothing itself. `None` stays `None`, and `f` is not called.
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
        /// @return the result of `f`, or `None`
        #[intrinsic]
        fn and_then<U>(self, f: fn(T) -> U?) -> U?;

        /// Returns the value, or `d` when it is missing.
        ///
        /// `d` is computed in every case.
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

        /// Returns the value as `Ok`, or `Err(e)` when it is missing.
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
        /// @return `Ok` with the value, or `Err(e)`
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
//! `Ok` holds the value, `Err` says what went wrong; [string::parse] returns one. [Result::unwrap] and
//! [Result::expect] trap with `XINI3007` on an `Err`. [Result::unwrap_or] and `match` handle both cases.
//!
//! @author Erik Pförtner

script {
    /// The outcome of an operation that can fail: `Ok(x)` holds the result, `Err(e)` says what went wrong.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// port = ${ let r: Result<int, string> = Ok(80); match r { Ok(p) => p, Err(_) => 0 } } # 80
    /// ```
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
        /// @return `true` for `Ok`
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
        /// @return `true` for `Err`
        #[intrinsic]
        fn is_err(self) -> bool;

        /// Calls `f` with the result and returns the new one as `Ok`. An `Err` stays as it is, and `f` is not called.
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
        /// @return `Ok` with the new result, or the error
        #[intrinsic]
        fn map<U>(self, f: fn(T) -> U) -> Result<U, E>;

        /// Calls `f` with the error and returns the new one as `Err`. An `Ok` stays as it is, and `f` is not called.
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
        /// @return the result, or `Err` with the new error
        #[intrinsic]
        fn map_err<U>(self, f: fn(E) -> U) -> Result<T, U>;

        /// Calls `f` with the result, where `f` may fail itself. An `Err` stays as it is, and `f` is not called.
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
        #[intrinsic]
        fn and_then<U>(self, f: fn(T) -> Result<U, E>) -> Result<U, E>;

        /// Returns the result, or `d` when the operation failed.
        ///
        /// `d` is computed in every case.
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
        /// @return `Some` with the result, or `None`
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
        #[intrinsic]
        fn expect(self, msg: string) -> T;
    }
}
""";
    }

    // @formatter:on
}
