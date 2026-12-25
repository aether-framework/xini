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
final class PreludeCoreTexts {

    /**
     * Rejects instantiation.
     *
     * @throws AssertionError always
     */
    private PreludeCoreTexts() {
        throw new AssertionError("no instances");
    }

    // @formatter:off

    /**
     * Returns the text of {@code xini:prelude/core/any}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String anyText() {
        return """
#xini 1.1
#module xini.prelude
//! What all types share.
//!
//! Begin with [Any]. Its methods can be called on every value in a file that begins with `#xini 1.1`: one writes the
//! value as text, the other names its type. A type that has a method of the same name uses its own. `Any` itself is no
//! type that a key or a variable can have.
//!
//! @author Erik Pförtner

script {
    /// What every value has, whatever its type.
    ///
    /// Its two methods, [Any::to_string] and [Any::type_name], can be called on numbers and texts as well as on lists,
    /// maps, structs and enums. They are meant for messages and for finding a mistake. They need a file that begins
    /// with `#xini 1.1`.
    ///
    /// A method is looked up at the type of the value first and here last, so a type that has its own `to_string` keeps
    /// it.
    ///
    /// `Any` is not the common type that `Object` is in Java. A key, a variable or a parameter cannot be declared with
    /// it, and nothing is converted to it. For a value whose type is known only at run time there is [Value].
    ///
    /// There is no `equals`, because `==` compares values by their content, and no `hashCode`, because a map needs no
    /// help from its keys. Values never change, so there is nothing to clone.
    ///
    /// ```xini
    /// #xini 1.1
    /// #scripts allow
    ///
    /// [server]
    /// ports: List<int> = [80, 443]
    /// text = ${ self.ports.to_string() } # "[80, 443]"
    /// line = ${ "listening on \\{self.ports.to_string()}" } # "listening on [80, 443]"
    /// kind = ${ self.ports.type_name() } # "List<int>"
    /// ```
    ///
    /// @see Value
    /// @see string
    #[stable(version = "1.1")]
    #[intrinsic]
    pub type Any;

    #[stable(version = "1.1")]
    impl Any {
        /// Returns the value as text.
        ///
        /// Numbers, texts and the other types with a text form give that form. Every other value is written with its
        /// structure, such as `[80, 443]` for a list and `Point { x: 1, y: 2 }` for a struct. The parts of such a value
        /// show their structure too, so a `to_string` that a script declares for the type of a part is not called. The
        /// text is meant for people and is not promised to be valid XINI.
        ///
        /// A string template takes only values with a text form of their own. For a list or a map, call this method
        /// inside it: `"\\{hosts.to_string()}"`. A struct is refused there even when it declares a `to_string`; call \
it.
        /// An optional value shows whether it is there, as `Some(5)` or [Option::None].
        ///
        /// Cost: steps 1 + values walked; allocation UTF-16 length of the result.
        ///
        /// ```xini
        /// #xini 1.1
        /// #scripts allow
        ///
        /// [demo]
        /// hosts: List<string> = ["a", "b"]
        /// text = ${ self.hosts.to_string() } # "[\\"a\\", \\"b\\"]"
        /// ```
        ///
        /// @return the text of the value
        #[intrinsic]
        fn to_string(self) -> string;

        /// Returns the name of the type of the value, such as [int] or `List<string>`.
        ///
        /// A type that a file with `#module shop` declares is written with the module, such as `shop::Euro`.
        /// Diagnostics leave the module out.
        ///
        /// It is the type that the script knows, so an empty list has a full name too. [bool] is written as [boolean],
        /// `f64` as [double] and an `Option<int>` as `int?`.
        ///
        /// Cost: steps 1; allocation UTF-16 length of the result.
        ///
        /// ```xini
        /// #xini 1.1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [80, 443]
        /// kind = ${ self.ports.type_name() } # "List<int>"
        /// ```
        ///
        /// @return the name of the type
        #[intrinsic]
        fn type_name(self) -> string;
    }
}
""";
    }

    /**
     * Returns the text of {@code xini:prelude/core/assertions}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String assertionsText() {
        return """
#xini 1.1
#module xini.prelude
//! Stopping a script on purpose, and marking a value to look at.
//!
//! Begin with [assert()] for a condition that has to hold, and with [fail()] where a branch must not be reached with
//! the values of the file. [todo()] and [unreachable()] are marks for the author of the script.
//!
//! Each of them stops with the error `XINI3009`. A script cannot catch it: the computed key has no value, and the host
//! gets the message when it reads the key. So write for the person who edits the file, and name the key and the value
//! that is allowed. For a missing value that has a replacement, use [Option] instead of an error.
//!
//! [fail()], [todo()] and [unreachable()] never return, so they may stand where any type is expected; see [never].
//!
//! @author Erik Pförtner

script {
    /// Does nothing when `cond` is `true` and stops the evaluation with `msg` otherwise.
    ///
    /// `msg` is computed in every case.
    ///
    /// A text such as `"workers is \\{self.workers}, at least 1 is needed"` puts the value into the message. An
    /// assertion is always checked; no setting turns it off.
    ///
    /// Cost: steps 1; allocation 0.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// workers: int = 4
    /// used = ${ assert(self.workers > 0, "at least one worker"); self.workers } # 4
    /// ```
    ///
    /// @param cond what has to hold
    /// @param msg the message when it does not
    /// @trap XINI3009 with the message `msg`, when `cond` is `false`
    /// @see fail
    #[intrinsic]
    pub fn assert(cond: bool, msg: string);

    /// Stops the evaluation with `msg`.
    ///
    /// It stands in the branch that has no answer, as in the last arm of a `match`. A key without a declared type whose
    /// whole script is a call of `fail` is the error `XINI2308`, because the key would have no type. With a type, as in
    /// `a: int = ${ fail("no") }`, the file loads and the error comes when the key is read.
    ///
    /// Cost: steps 1; allocation 0.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// mode: string = "fast"
    /// workers = ${ if self.mode == "fast" { 8 } else { fail("unknown mode") } } # 8
    /// ```
    ///
    /// @param msg the message of the error
    /// @trap XINI3009 always, with the message `msg`
    /// @see assert
    /// @see never
    #[intrinsic]
    pub fn fail(msg: string) -> never;

    /// Marks code that is not written yet. Stops the evaluation when it is reached.
    ///
    /// It can be the whole script of a key with a declared type, as in `workers: int = ${ todo() }`. The file loads and
    /// works, and the error comes when such a key is read.
    ///
    /// Cost: steps 1; allocation 0.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// scaling: bool = false
    /// workers = ${ if self.scaling { todo() } else { 4 } } # 4
    /// ```
    ///
    /// @trap XINI3009 always, with the message "not yet implemented"
    /// @see unreachable
    #[intrinsic]
    pub fn todo() -> never;

    /// Marks code that can never run. Stops the evaluation when it runs after all.
    ///
    /// Use it where the values make a branch impossible but the compiler cannot see it. In the example
    /// [integer::rem_floor] gives only `0` or `1`, while `%` would give `-1` for a negative number. For a value that a
    /// wrong file can cause, use [fail()] with a message that helps.
    ///
    /// Cost: steps 1; allocation 0.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// workers: int = 5
    /// parity = ${ match self.workers.rem_floor(2) { 0 => "even", 1 => "odd", _ => unreachable() } } # "odd"
    /// ```
    ///
    /// @trap XINI3009 always, with the message "unreachable code was reached"
    /// @see fail
    #[intrinsic]
    pub fn unreachable() -> never;

    /// Computes `x` and drops it. No host can show the value yet, so the call prints nothing.
    ///
    /// A trap while `x` is computed stops the script as everywhere else.
    ///
    /// Cost: steps 1; allocation 0.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// workers: int = 4
    /// twice = ${ debug(self.workers); self.workers * 2 } # 8
    /// ```
    ///
    /// @param x the value to look at
    #[intrinsic]
    pub fn debug<T: data>(x: T);
}
""";
    }

    /**
     * Returns the text of {@code xini:prelude/core/boolean}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String booleanText() {
        return """
#xini 1.1
#module xini.prelude
//! The truth type.
//!
//! Begin with [boolean], or [bool] for short. Conditions of `if` and `while` and the operators `&&`, `||` and `!` work
//! on it. No other type stands in for it: a number or a text is never true or false.
//!
//! @author Erik Pförtner

script {
    /// A truth value, `true` or `false`.
    ///
    /// Most files write its short name [bool], and messages and [Any::type_name] say `bool` as well.
    ///
    /// Only `true` and `false` in lower case are truth values. `yes`, `no`, `on`, `off`, `1` and `True` are not, and at
    /// a key that is declared `bool` they are the error `XINI1102`. Without a declared type `yes` is a text, which no
    /// condition accepts.
    ///
    /// In a script a condition must be a `bool`: nothing counts as true on its own, neither a number nor a text.
    /// Compare instead, as in `count != 0` or `!name.is_empty()`. Comparisons with `==`, `!=`, `<` and `>` give a
    /// `bool`.
    ///
    /// - `a && b` is true when both are. When `a` is `false`, `b` is not computed.
    /// - `a || b` is true when one of them is. When `a` is `true`, `b` is not computed.
    /// - `!a` is the opposite. `a != b` is true when exactly one of them is.
    ///
    /// `&&` binds tighter than `||`. `&`, `|` and `^` are for the bits of integers and not defined here.
    ///
    /// A `bool` has no order, so [min()] and a sorted list refuse it, and [numeric::to] does not make a number of it:
    /// write `if on { 1 } else { 0 }`. [string::parse] reads `true` and `false` from a text, and [Any::to_string]
    /// writes them.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [server]
    /// tls: bool = true
    /// certificate: string = ""
    /// port = ${ if self.tls { 443 } else { 80 } } # 443
    /// ready = ${ !self.tls || !self.certificate.is_empty() } # false
    /// ```
    ///
    /// A key that may be left out is declared `bool?`; then a script sees the difference between `false` and no answer.
    ///
    /// A host reads the value as a Java `boolean` with `getBoolean`. It fails with `XINI5001` on `yes`. The lenient
    /// view takes `yes`, `no`, `on`, `off`, `1` and `0` as well, and `True` in any case of letters.
    ///
    /// @see string::parse
    /// @see Option
    #[intrinsic]
    pub type boolean;

    /// The short name of [boolean]; both names mean the same type.
    ///
    /// It is the usual spelling: `tls: bool = true`. The page of [boolean] says what is true, how `&&`, `||` and `!`
    /// work and what is no truth value.
    ///
    /// @see boolean
    pub type bool = boolean;
}
""";
    }

    /**
     * Returns the text of {@code xini:prelude/core/comparison}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String comparisonText() {
        return """
#xini 1.1
#module xini.prelude
//! Comparing values: [min()], [max()] and [clamp()].
//!
//! Begin with [clamp()] to keep a setting inside its limits, and with [max()] or [min()] when there is only one limit.
//! For the values of a list there are [List::min] and [List::max].
//!
//! The arguments of a call have one common type with an order: numbers, texts, characters, durations, sizes, quantity
//! types, dates and times. [bool], [path], [uri], [period], lists, maps and optional values have no order, which is the
//! error `XINI2301`. An [int] beside a [long] is this error too; a literal takes the type of the other arguments.
//!
//! Texts are compared character by character by their Unicode numbers, not as in a dictionary. `"B"` is smaller than
//! `"a"`, `"é"` larger than `"z"`, and `"file10"` smaller than `"file9"`.
//!
//! @author Erik Pförtner

script {
    /// Returns the smaller of `a` and `b`, or `a` when they are equal.
    ///
    /// On floats a `NaN` argument gives `NaN`, and `-0.0` counts as smaller than `0.0`.
    ///
    /// It sets an upper limit, as in `min(wanted, 8)`. There are always two arguments; three values take a second call,
    /// `min(a, min(b, c))`.
    ///
    /// Cost: steps 1 + elements or UTF-16 units walked; allocation 0.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// workers: int = 12
    /// used = ${ min(self.workers, 8) } # 8
    /// ```
    ///
    /// @param a the first value
    /// @param b the second value
    /// @return the smaller value
    /// @see List::min
    /// @see max
    /// @see clamp
    #[intrinsic]
    pub fn min<T: ord>(a: T, b: T) -> T;

    /// Returns the larger of `a` and `b`, or `a` when they are equal.
    ///
    /// On floats a `NaN` argument gives `NaN`, and `-0.0` counts as smaller than `0.0`.
    ///
    /// It sets a lower limit, as in `max(wanted, 2)`. Values with a unit are compared by what they mean, so `1min` is
    /// larger than `5s`.
    ///
    /// Cost: steps 1 + elements or UTF-16 units walked; allocation 0.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// workers: int = 1
    /// used = ${ max(self.workers, 2) } # 2
    /// ```
    ///
    /// @param a the first value
    /// @param b the second value
    /// @return the larger value
    /// @see List::max
    /// @see min
    /// @see clamp
    #[intrinsic]
    pub fn max<T: ord>(a: T, b: T) -> T;

    /// Returns `x` limited to the range from `lo` to `hi`, both included.
    ///
    /// On floats a `NaN` argument gives `NaN`, and `-0.0` counts as smaller than `0.0`.
    ///
    /// The limits come after the value, the smaller one first. They may be equal, as `0.0` and `-0.0` are here, and
    /// then the result is that limit. To limit one side only, use [max()] or [min()].
    ///
    /// Cost: steps 1 + elements or UTF-16 units walked; allocation 0.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// workers: int = 80
    /// used = ${ clamp(self.workers, 2, 64) } # 64
    /// ```
    ///
    /// @param x the value to limit
    /// @param lo the smallest result
    /// @param hi the largest result
    /// @return `lo` when `x` is smaller, `hi` when `x` is larger, otherwise `x`
    /// @trap XINI3009 when `lo` is greater than `hi`
    /// @see min
    /// @see max
    #[intrinsic]
    pub fn clamp<T: ord>(x: T, lo: T, hi: T) -> T;
}
""";
    }

    /**
     * Returns the text of {@code xini:prelude/core/display}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String displayText() {
        return """
#xini 1.1
#module xini.prelude
//! The text form of values.
//!
//! It is the form that a string template writes for `\\{...}`, so `"port \\{self.port}"` needs no call of
//! [Any::to_string]. Call it where a text is expected and the value stands alone.
//!
//! Lists, maps, structs and enums have no text form of their own. The methods of [Any] write every value, in a file
//! that begins with `#xini 1.1`.
//!
//! @author Erik Pförtner

script {
    impl<T: displayable> T {
        /// Returns the value as text, in the form that a string template writes.
        ///
        /// Every type with a text form has this method: numbers, [bool], texts, characters, paths, addresses,
        /// durations, sizes, quantity types, periods and the date and time types.
        ///
        /// The text can differ from the one in the file: `1h30min` gives `"90min"`.
        ///
        /// It is one fixed form without regard to language or country: the decimal point is a point, and digits are not
        /// grouped. A [double] always shows a fraction or an exponent, as in `3.0` and `1.0E7`. [string::parse] goes
        /// the other way for the types that it knows.
        ///
        /// Cost: steps 1; allocation UTF-16 length of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// port: int = 8080
        /// label = ${ "port " + self.port.to_string() } # "port 8080"
        /// ```
        ///
        /// @return the text form of the value
        /// @see string::parse
        #[intrinsic]
        fn to_string(self) -> string;
    }
}
""";
    }

    /**
     * Returns the text of {@code xini:prelude/core/never}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String neverText() {
        return """
#xini 1.1
#module xini.prelude
//! The type of code that does not go on.
//!
//! No value has the type [never], and a script rarely writes it. It explains why [fail()], [todo()] and [unreachable()]
//! fit in any place.
//!
//! @author Erik Pförtner

script {
    /// The type of code that does not go on, so it has no value.
    ///
    /// [fail()], [todo()] and [unreachable()] return it, and `return`, `break` and `continue` have it too. Such code
    /// may stand where any other type is expected. In `if ok { 1 } else { fail("no") }` the second branch gives
    /// nothing, so the whole expression is an [int].
    ///
    /// The one useful place to write `never` is the return type of a function that always stops, such as one that
    /// builds the message for [fail()]. A key cannot have this type, so a key without a declared type whose whole
    /// script is a call of [fail()] is the error `XINI2308`.
    ///
    /// A function that returns normally but has nothing to give returns `()`, not `never`.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [pool]
    /// workers: int = 4
    /// used = ${ if self.workers > 0 { self.workers } else { fail("no worker") } } # 4
    /// ```
    ///
    /// @see fail
    /// @see todo
    /// @see unreachable
    #[intrinsic]
    pub type never;
}
""";
    }

    // @formatter:on
}
