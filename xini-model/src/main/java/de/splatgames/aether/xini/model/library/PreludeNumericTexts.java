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
final class PreludeNumericTexts {

    /**
     * Rejects instantiation.
     *
     * @throws AssertionError always
     */
    private PreludeNumericTexts() {
        throw new AssertionError("no instances");
    }

    // @formatter:off

    /**
     * Returns the text of {@code xini:prelude/numeric/big}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String bigText() {
        return """
#xini 1.1
#module xini.prelude
//! Numbers without a fixed size: [decimal] for fractions and [bigint] for whole numbers.
//!
//! Both carry a number from the file to the application without changing it. Scripts read, compare and print them. They
//! have no arithmetic and no conversions to other number types yet. To calculate, take [long] or [double].
//!
//! @author Erik Pförtner

script {
    /// A whole number of any size.
    ///
    /// Take it for a number that no [long] and no [u64] can hold, such as a key of a cipher or an identifier of 128
    /// bits. For everything smaller the sized types are the better choice, because scripts can calculate with them.
    ///
    /// A number is a `bigint` only where that is declared, as with `x: bigint`. Without the type a number above the
    /// largest [u64] or below the smallest [long] is read as text, with the warning `XINI1020`. The bases `0x`, `0o`
    /// and `0b` and the separator `_` work as at an [int]. A fraction or a suffix is the error `XINI1102`.
    ///
    /// Scripts can compare, sort and print a `bigint`, but not calculate with it: an operator such as `+` is the error
    /// `XINI2307`, and [numeric::to] does not know the type. A number that is small enough becomes an [int] by way of
    /// its text, with [string::parse]. A literal in a script reaches only to the largest `u64`; a larger number to
    /// compare with stands in a key of its own.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [license]
    /// serial: bigint = 123456789012345678901234567890
    /// limit: bigint = 200000000000000000000000000000
    /// text = ${ self.serial.to_string() } # "123456789012345678901234567890"
    /// valid = ${ self.serial > 0 && self.serial < self.limit } # true
    /// ```
    ///
    /// A host reads the value as a Java `BigInteger` with `getBigInt`. `getInt` and `getLong` read it while it fits,
    /// and fail with `XINI5002` otherwise.
    ///
    /// @see long
    /// @see u64
    /// @see decimal
    #[intrinsic]
    pub type bigint;

    /// A decimal number with any number of digits, which it keeps: `1.50` stays `1.50`.
    ///
    /// Take it for prices, rates and other amounts that must arrive in the application exactly as they are written. A
    /// [double] rounds them to a binary fraction; a `decimal` has no such error. Only an exponent of ten digits or more
    /// is refused, with `XINI1104`.
    ///
    /// A number is a `decimal` only where that is declared, as with `price: decimal = 1.50`; without the type it is a
    /// [double]. Whole numbers, exponents, `_` and a sign are fine: `3`, `1e3`, `1_000.50`. A number with a suffix,
    /// `NaN` and `Infinity` are the error `XINI1102`.
    ///
    /// Scripts can compare, sort and print a `decimal`, but not calculate with it: `+`, `-`, `*` and `/` are the error
    /// `XINI2307`, and [numeric::to] does not know the type. Calculate in the application, or, where rounding does no
    /// harm, read the text as a [double] with [string::parse].
    ///
    /// Comparisons look at the number alone, so `1.50` equals `1.5`. A literal beside a `decimal` becomes one too, as
    /// in `self.price >= 5`. [Any::to_string] keeps the zeros at the end and writes `1e3` as `1E+3`.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [shop]
    /// price: decimal = 19.90
    /// shipping_free_from: decimal = 50
    /// same = ${ self.price == 19.9 } # true
    /// free = ${ self.price >= self.shipping_free_from } # false
    /// label = ${ "\\{self.price} EUR" } # "19.90 EUR"
    /// highest = ${ max(self.price, 5) } # 19.90
    /// ```
    ///
    /// A host reads the value as a Java `BigDecimal` with `getDecimal`, with all its digits: `1.50` has the scale 2.
    /// `getDouble` gives the nearest `double`; `getFloat` and `getInt` fail with `XINI5001`. Java's `equals` tells
    /// `1.50` and `1.5` apart, so compare there with `compareTo`.
    ///
    /// @see double
    /// @see bigint
    /// @see max
    #[intrinsic]
    pub type decimal;
}
""";
    }

    /**
     * Returns the text of {@code xini:prelude/numeric/conversion}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String conversionText() {
        return """
#xini 1.1
#module xini.prelude
//! Conversions between number types.
//!
//! XINI never converts a number on its own. The target type is written at the call: `n.to<long>()`.
//!
//! Begin with [numeric::to], which gives the same number or stops the script. The others say what happens to a number
//! that does not fit: [numeric::try_to] gives [Option::None], [numeric::saturating_to] the nearest limit of an integer
//! type, [numeric::rounding_to] the nearest floating-point number, and [integer::wrapping_to] the low bits.
//!
//! They convert between the eight integer types, [float] and [double]. [bigint] and [decimal] take no part. A text
//! becomes a number with [string::parse].
//!
//! @author Erik Pförtner

script {
    impl<T: numeric> T {
        /// Converts to another number type, and traps when the number would change.
        ///
        /// A `u32` also converts to the [char] with that number in Unicode.
        ///
        /// A conversion to a type that holds every value of the old one, as from [int] to [long] or to [double], never
        /// traps. Between [float] and [double] infinite values and `NaN` stay what they are. `7.0` converts to an
        /// integer type; `7.9`, `NaN` and infinite values do not. For a fraction call [float::round] or [float::trunc]
        /// first.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// n: int = 80
        /// result = ${ self.n.to<u16>() } # 80
        /// ```
        ///
        /// @return the same number as a value of `R`
        /// @trap XINI3006 when `R` cannot hold the number exactly, or no character has the number
        /// @see numeric::try_to
        /// @see numeric::rounding_to
        #[intrinsic]
        fn to<R: cast>(self) -> R;

        /// Converts to another number type, or returns [Option::None] where [numeric::to] would trap.
        ///
        /// Use it for a number that comes from outside and may be anything. [Option::unwrap_or] gives the replacement.
        ///
        /// Cost: steps 1; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// n: int = 70000
        /// result = ${ self.n.try_to<u16>().is_none() } # true
        /// ```
        ///
        /// @return the same number as a value of `R`, or [Option::None]
        /// @see numeric::to
        #[intrinsic]
        fn try_to<R: cast>(self) -> R?;

        /// Converts to an integer type and stops at the smallest or largest value of that type.
        ///
        /// A fraction is dropped, and `NaN` becomes `0`.
        ///
        /// It never traps. `-5` becomes `0` in an unsigned type, `7.9` becomes `7` and `-7.9` becomes `-7`. An infinite
        /// value gives the largest or smallest value of `R`. A replaced number is not reported, so use [numeric::to]
        /// where a wrong size is a mistake.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// n: int = 70000
        /// result = ${ self.n.saturating_to<u16>() } # 65535
        /// ```
        ///
        /// @return the number without its fraction, limited to the range of `R`
        /// @see integer::wrapping_to
        #[intrinsic]
        fn saturating_to<R: integer>(self) -> R;

        /// Converts to a floating-point type and takes the nearest value that it has.
        ///
        /// Of two equally near values it takes the one whose last binary digit is `0`. A number that is too large for
        /// `R` becomes infinite.
        ///
        /// It never traps. Use it from [double] to [float], and for a [long] that is too large to be exact as a
        /// `double`. `NaN` stays `NaN`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// n: int = 3
        /// result = ${ self.n.rounding_to<double>() } # 3.0
        /// ```
        ///
        /// @return the nearest value of `R`
        /// @see numeric::to
        #[intrinsic]
        fn rounding_to<R: float>(self) -> R;
    }
}
""";
    }

    /**
     * Returns the text of {@code xini:prelude/numeric/float}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String floatText() {
        return """
#xini 1.1
#module xini.prelude
//! The two floating-point types and their methods.
//!
//! Begin with [double], which explains literals, exactness, `NaN` and rounding for both. [float] is the smaller type
//! for hosts that need it. [decimal] keeps every digit of an amount of money, but has no arithmetic.
//!
//! Nothing here traps. A calculation without an answer gives `NaN`, one that grows too large an infinite value. The
//! methods that round return `NaN` and infinite values as they are, and their result is still a floating-point number:
//! `x.round().to<int>()` makes a whole number of it. Every method returns a new value.
//!
//! Angles are in radians; `degrees * 3.141592653589793 / 180.0` converts from degrees.
//!
//! @author Erik Pförtner

script {
    /// A number with a fraction, in 32 bits: about 7 exact decimal digits and a range up to about `3.4E38`.
    ///
    /// Take it where the host or a file format works with 32 bits, as graphics and audio do. Everywhere else [double]
    /// is the better choice, because it is more exact and needs no suffix. [f32] is another name for this type.
    ///
    /// A number is a `float` where the key or variable is declared so, with the suffix `F` as in `1.5F`, or beside a
    /// `float` in a script, as in `speed * 2.0`. A decimal fraction is rounded to the nearest `float`. Whole numbers
    /// are exact up to 16,777,216. At a declared key `16777217` is the error `XINI1105` and a literal beyond the range
    /// `XINI1104`; in a script both are `XINI2303`.
    ///
    /// `float` and [double] do not mix in one operation. [numeric::to] makes a `double` of every `float`, and shows the
    /// digits that were lost before: `0.1F` becomes `0.10000000149011612`. The other direction traps with `XINI3006`
    /// when digits would be lost; [numeric::rounding_to] rounds them.
    ///
    /// Infinite values, `NaN`, `-0.0` and comparisons follow the rules of [double], and arithmetic never traps.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [camera]
    /// speed: float = 1.5
    /// zoom: double = 0.1
    /// twice = ${ self.speed * 2.0 } # 3.0F
    /// narrow = ${ self.zoom.rounding_to<float>() } # 0.1F
    /// wide = ${ self.speed.to<double>() * self.zoom } # 0.15000000000000002
    /// ```
    ///
    /// A host reads the value as a Java `float` with `getFloat`, or as a `double`. A key that is declared `double` is
    /// not read with `getFloat`.
    ///
    /// @see double
    /// @see numeric::rounding_to
    #[intrinsic]
    pub type float;

    /// A number with a fraction, in 64 bits: about 15 exact decimal digits and a range up to about `1.8E308`.
    ///
    /// It is the type for measured and calculated values such as factors, percentages and coordinates. [f64] is another
    /// name for it. A literal with a decimal point or an exponent has this type unless its place asks for [float] or
    /// [decimal]. For amounts that must keep every digit there is [decimal], which scripts can compare but not
    /// calculate with.
    ///
    /// `1.5`, `1_000.5`, `1e3` and `-2.5e-3` are numbers. A digit is needed on both sides of the point, so `.5` and
    /// `5.` are texts. `NaN`, `Infinity` and `-Infinity` are written like this; `nan` is a text, with the warning
    /// `XINI1024`. So is `1e400` at a key without a type, with `XINI1020`. A whole number fits where a `double` is
    /// declared. The suffix `D` fixes the type: `5D` is `5.0`, not five days, and earns the warning `XINI1023` where no
    /// type is declared.
    ///
    /// A `double` stores binary fractions (IEEE 754), and most decimal fractions are only close to one: `0.1 + 0.2` is
    /// `0.30000000000000004`. `==` therefore earns the warning `XINI2806`; check instead whether the difference is
    /// small. Whole numbers are exact up to 9,007,199,254,740,992.
    ///
    /// Arithmetic never traps:
    ///
    /// - A result that is too large becomes `Infinity` or `-Infinity`.
    /// - `1.0 / 0.0` is `Infinity`, and `0.0 / 0.0` and `7.5 % 0.0` are `NaN`.
    /// - `NaN` equals nothing, not even itself, and `<` and `>` with it are `false`. Ask with [float::is_nan].
    /// - `-0.0` equals `0.0`, but `1.0 / -0.0` is `-Infinity`.
    ///
    /// A sorted list has `-0.0` before `0.0` and `NaN` at the end. `%` takes the sign of the left side.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [shop]
    /// price: double = 19.99
    /// discount: double = 0.15
    /// raw = ${ self.price * (1.0 - self.discount) } # 16.9915
    /// rounded = ${ (self.price * (1.0 - self.discount) * 100.0).round() / 100.0 } # 16.99
    /// ```
    ///
    /// An [int] never mixes with a `double`; convert it with [numeric::to]. The way back drops nothing silently:
    /// `to<int>()` traps with `XINI3006` for `7.9`, so round first or use [numeric::saturating_to].
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [world]
    /// players: int = 7
    /// teams: int = 2
    /// average = ${ self.players.to<double>() / self.teams.to<double>() } # 3.5
    /// whole = ${ (3.5).round().to<int>() } # 4
    /// close = ${ (0.1 + 0.2 - 0.3).abs() < 0.000001 } # true
    /// ```
    ///
    /// As text a `double` has the shortest form that reads back as the same number, with an exponent from ten million
    /// on and below `0.001`: `1.0E7`, `9.9E-4`. A host reads it as a Java `double` with `getDouble`.
    ///
    /// @see float
    /// @see decimal
    /// @see float::round
    /// @see numeric::rounding_to
    #[intrinsic]
    pub type double;

    /// The width name of [float]; both names mean the same type.
    ///
    /// Messages and [Any::type_name] write [float].
    ///
    /// @see float
    pub type f32 = float;

    /// The width name of [double]; both names mean the same type.
    ///
    /// Messages and [Any::type_name] write [double].
    ///
    /// @see double
    pub type f64 = double;

    impl<T: float> T {
        /// Returns the value without its sign.
        ///
        /// `-0.0` gives `0.0`, minus infinity gives infinity, and `NaN` stays `NaN`. A literal needs parentheses:
        /// `-1.5.abs()` is `-(1.5.abs())`, so write `(-1.5).abs()`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: double = -1.5
        /// result = ${ self.x.abs() } # 1.5
        /// ```
        ///
        /// @return the absolute value
        #[intrinsic]
        fn abs(self) -> Self;

        /// Returns `-1.0` for a negative number and `1.0` for a positive one.
        ///
        /// Zero and `NaN` are returned as they are.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: double = -2.5
        /// result = ${ self.x.signum() } # -1.0
        /// ```
        ///
        /// @return the sign as a number
        #[intrinsic]
        fn signum(self) -> Self;

        /// Rounds down to a whole number.
        ///
        /// A negative number moves away from zero: `-1.5` gives `-2.0`. [float::trunc] drops the fraction instead.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: double = -1.5
        /// result = ${ self.x.floor() } # -2.0
        /// ```
        ///
        /// @return the largest whole number that is not greater
        /// @see float::ceil
        /// @see float::trunc
        #[intrinsic]
        fn floor(self) -> Self;

        /// Rounds up to a whole number.
        ///
        /// A negative number moves toward zero, so `-0.5` gives `-0.0`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: double = 1.2
        /// result = ${ self.x.ceil() } # 2.0
        /// ```
        ///
        /// @return the smallest whole number that is not smaller
        /// @see float::floor
        #[intrinsic]
        fn ceil(self) -> Self;

        /// Rounds to the nearest whole number; a half is rounded away from zero.
        ///
        /// `-2.5` gives `-3.0`. To keep two decimal places, multiply by `100.0`, round and divide by `100.0`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: double = 2.5
        /// result = ${ self.x.round() } # 3.0
        /// ```
        ///
        /// @return the rounded number
        /// @see float::round_even
        /// @see numeric::to
        #[intrinsic]
        fn round(self) -> Self;

        /// Rounds to the nearest whole number; a half is rounded to the even one.
        ///
        /// In a long sum of rounded values the halves then do not all push in one direction. Every other value is
        /// rounded as [float::round] does it.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: double = 2.5
        /// result = ${ self.x.round_even() } # 2.0
        /// ```
        ///
        /// @return the rounded number
        /// @see float::round
        #[intrinsic]
        fn round_even(self) -> Self;

        /// Drops the part after the decimal point.
        ///
        /// It rounds toward zero: like [float::floor] for a positive number and like [float::ceil] for a negative one.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: double = -1.7
        /// result = ${ self.x.trunc() } # -1.0
        /// ```
        ///
        /// @return the whole part
        /// @see numeric::saturating_to
        #[intrinsic]
        fn trunc(self) -> Self;

        /// Returns the square root. A negative number gives `NaN`.
        ///
        /// `-0.0` stays `-0.0`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: double = 9.0
        /// result = ${ self.x.sqrt() } # 3.0
        /// ```
        ///
        /// @return the square root
        /// @see float::pow
        #[intrinsic]
        fn sqrt(self) -> Self;

        /// Returns the value raised to the power `e`.
        ///
        /// A result that is too large is infinite, and a finite negative value with a fractional exponent gives `NaN`.
        ///
        /// The exponent `0.0` gives `1.0` for every value, even for `NaN`; an exponent `NaN` gives `NaN`. A negative
        /// exponent divides: `2.0.pow(-1.0)` is `0.5`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: double = 1.5
        /// result = ${ self.x.pow(2.0) } # 2.25
        /// ```
        ///
        /// @param e the exponent
        /// @return the power
        #[intrinsic]
        fn pow(self, e: Self) -> Self;

        /// Returns `e`, the base of the natural logarithm, raised to the power of the value.
        ///
        /// A [double] is infinite from about `709.8` on.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: double = 0.0
        /// result = ${ self.x.exp() } # 1.0
        /// ```
        ///
        /// @return the power of `e`
        /// @see float::ln
        #[intrinsic]
        fn exp(self) -> Self;

        /// Returns the natural logarithm.
        ///
        /// Zero gives minus infinity and a negative number gives `NaN`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: double = 1.0
        /// result = ${ self.x.ln() } # 0.0
        /// ```
        ///
        /// @return the logarithm to the base `e`
        /// @see float::exp
        #[intrinsic]
        fn ln(self) -> Self;

        /// Returns the logarithm to the base 2.
        ///
        /// Zero gives minus infinity and a negative number gives `NaN`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: double = 8.0
        /// result = ${ self.x.log2() } # 3.0
        /// ```
        ///
        /// @return the logarithm to the base 2
        #[intrinsic]
        fn log2(self) -> Self;

        /// Returns the logarithm to the base 10.
        ///
        /// Zero gives minus infinity and a negative number gives `NaN`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: double = 1000.0
        /// result = ${ self.x.log10() } # 3.0
        /// ```
        ///
        /// @return the logarithm to the base 10
        #[intrinsic]
        fn log10(self) -> Self;

        /// Returns the sine of an angle in radians. An infinite value gives `NaN`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: double = 0.0
        /// result = ${ self.x.sin() } # 0.0
        /// ```
        ///
        /// @return the sine
        #[intrinsic]
        fn sin(self) -> Self;

        /// Returns the cosine of an angle in radians. An infinite value gives `NaN`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: double = 0.0
        /// result = ${ self.x.cos() } # 1.0
        /// ```
        ///
        /// @return the cosine
        #[intrinsic]
        fn cos(self) -> Self;

        /// Returns the tangent of an angle in radians. An infinite value gives `NaN`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: double = 0.0
        /// result = ${ self.x.tan() } # 0.0
        /// ```
        ///
        /// @return the tangent
        #[intrinsic]
        fn tan(self) -> Self;

        /// Returns the angle in radians whose sine is the value. A value outside `-1.0` to `1.0` gives `NaN`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: double = 0.0
        /// result = ${ self.x.asin() } # 0.0
        /// ```
        ///
        /// @return the angle, from -π/2 to π/2
        #[intrinsic]
        fn asin(self) -> Self;

        /// Returns the angle in radians whose cosine is the value. A value outside `-1.0` to `1.0` gives `NaN`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: double = 1.0
        /// result = ${ self.x.acos() } # 0.0
        /// ```
        ///
        /// @return the angle, from 0 to π
        #[intrinsic]
        fn acos(self) -> Self;

        /// Returns the angle in radians whose tangent is the value.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: double = 0.0
        /// result = ${ self.x.atan() } # 0.0
        /// ```
        ///
        /// @return the angle, from -π/2 to π/2
        #[intrinsic]
        fn atan(self) -> Self;

        /// Returns the angle in radians of the point with the height `self` and the distance `x` to the right.
        ///
        /// Unlike [float::atan] it knows in which quarter the point lies.
        ///
        /// The point `0.0`, `0.0` gives `0.0`. Note the order: the height comes first.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// y: double = 0.0
        /// result = ${ self.y.atan2(1.0) } # 0.0
        /// ```
        ///
        /// @param x the coordinate to the right
        /// @return the angle, from -π to π
        /// @see float::atan
        #[intrinsic]
        fn atan2(self, x: Self) -> Self;

        /// Returns whether the value is `NaN`, the result of a calculation without an answer.
        ///
        /// `NaN` equals nothing, not even itself, so a comparison with `==` never finds it.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: double = -1.0
        /// result = ${ self.x.sqrt().is_nan() } # true
        /// ```
        ///
        /// @return `true` for `NaN`
        /// @see float::is_finite
        #[intrinsic]
        fn is_nan(self) -> bool;

        /// Returns whether the value is an ordinary number, neither `NaN` nor infinite.
        ///
        /// Ask this before a calculated value leaves the script, because one check finds `NaN` and both infinities.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: double = 1.5
        /// result = ${ self.x.is_finite() } # true
        /// ```
        ///
        /// @return `true` for an ordinary number
        /// @see float::is_nan
        /// @see float::is_infinite
        #[intrinsic]
        fn is_finite(self) -> bool;

        /// Returns whether the value is plus or minus infinity.
        ///
        /// `NaN` is not infinite.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// x: double = 1.0
        /// result = ${ (self.x / 0.0).is_infinite() } # true
        /// ```
        ///
        /// @return `true` for an infinite value
        #[intrinsic]
        fn is_infinite(self) -> bool;
    }
}
""";
    }

    /**
     * Returns the text of {@code xini:prelude/numeric/integer}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String integerText() {
        return """
#xini 1.1
#module xini.prelude
//! The eight integer types and their methods.
//!
//! Begin with [int], which explains literals, overflow and division for all of them, and take [long] for larger
//! numbers. [i8], [i16], [u8], [u16], [u32] and [u64] have a fixed width for ports, bytes and bit patterns. For whole
//! numbers without a limit there is [bigint], and for fractions [double] and [decimal].
//!
//! Arithmetic never mixes two of them; [numeric::to] converts from one to another. `+`, `-`, `*`, the prefix `-` and
//! the division of the smallest signed value by `-1` trap with `XINI3001` when the result does not fit the type. `/`
//! and `%` by `0` trap with `XINI3002`. `+%`, `-%` and `*%` wrap around, `+|`, `-|` and `*|` stop at the nearest limit,
//! and neither traps. The methods whose names begin with `checked_` return [Option::None] where an operator would trap.
//!
//! `&`, `|` and `^` work on the bits, and `!` turns every bit over. A shift by a negative number of places, or by at
//! least as many places as the type has bits, traps with `XINI3003`. It never traps for lost bits: they are dropped.
//! `>>` keeps the sign of a signed number.
//!
//! A method binds tighter than the sign before a literal: `-7.abs()` is `-(7.abs())`, so write `(-7).abs()`.
//!
//! @author Erik Pförtner

script {
    /// A whole number from -128 to 127, in 8 bits.
    ///
    /// Use it where a format or a device asks for one signed byte. For ordinary small numbers [int] is easier to work
    /// with.
    ///
    /// It is written, calculated with and compared like an [int]; nothing is converted on its own, `+`, `-` and `*`
    /// that leave the range trap with `XINI3001`, and `/` and `%` by `0` trap with `XINI3002`. A number without a
    /// declared type never gets this one. [numeric::to] converts to and from the other number types.
    ///
    /// A host reads the value with `getInt`, or as a Java `byte` in a record.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [sensor]
    /// offset: i8 = -100
    /// doubled = ${ self.offset.to<int>() * 2 } # -200
    /// limited = ${ self.offset *| 2 } # -128
    /// ```
    ///
    /// @see int
    /// @see integer::wrapping_to
    #[intrinsic]
    pub type i8;

    /// A whole number from -32,768 to 32,767, in 16 bits.
    ///
    /// Use it where a format or a device asks for two signed bytes, such as an audio sample. For ordinary numbers [int]
    /// is easier to work with.
    ///
    /// It is written, calculated with and compared like an [int]; nothing is converted on its own, `+`, `-` and `*`
    /// that leave the range trap with `XINI3001`, and `/` and `%` by `0` trap with `XINI3002`. A number without a
    /// declared type never gets this one. [numeric::to] converts to and from the other number types.
    ///
    /// A host reads the value with `getInt`, or as a Java `short` in a record.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [audio]
    /// sample: i16 = 20_000
    /// louder = ${ self.sample +| 20_000 } # 32767
    /// ```
    ///
    /// @see int
    /// @see integer::wrapping_to
    #[intrinsic]
    pub type i16;

    /// A whole number from -2,147,483,648 to 2,147,483,647, in 32 bits.
    ///
    /// It is the type for counts, ports and limits, and the one that a whole number gets when nothing else is declared.
    /// A number that may pass two billion, such as a count of bytes or milliseconds, needs [long].
    ///
    /// A number is written in decimal, or behind `0x`, `0o` or `0b` in the bases 16, 8 and 2. `_` may separate digits:
    /// `30_000`. A `-` may stand before it, and a `+` only in a value of the file, not in a script. A leading zero as
    /// in `007` makes the value a text.
    ///
    /// A literal takes the type that its place needs: in `self.size * 2` the `2` is a [long] when `size` is one.
    /// Without such a place it is an `int`, or a `long` when `int` is too small. One that does not fit is an error
    /// before anything runs, `XINI1104` at a declared key and `XINI2303` in a script.
    ///
    /// Values are never widened: `int` and [long] in one operation are the error `XINI2302`, until [numeric::to]
    /// converts one. When a result does not fit, the operator decides what happens:
    ///
    /// - `+`, `-`, `*` and the sign `-` before a value stop the script with `XINI3001`.
    /// - `+%`, `-%` and `*%` wrap around, so `int::MAX +% 1` is [integer::MIN].
    /// - `+|`, `-|` and `*|` stay at the nearest limit, [integer::MIN] or [integer::MAX].
    /// - [integer::checked_add] and the other `checked_` methods return [Option::None].
    ///
    /// `/` drops the fraction: `7 / 2` is `3` and `-7 / 2` is `-3`. `%` takes the sign of the left side, so `-7 % 3` is
    /// `-1`. [integer::div_floor] and [integer::rem_floor] round down. A division by `0` traps with `XINI3002`, and
    /// `int::MIN / -1` with `XINI3001`.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [server]
    /// players: int = 90
    /// per_world: int = 40
    /// full_worlds = ${ self.players / self.per_world } # 2
    /// left_over = ${ self.players % self.per_world } # 10
    /// ```
    ///
    /// The product of two `int` values is an `int`, so convert before a multiplication that needs a [long].
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [backup]
    /// interval: int = 90_000
    /// millis: long = ${ self.interval.to<long>() * 100_000 } # 9000000000
    /// capped = ${ self.interval *| 100_000 } # 2147483647
    /// ```
    ///
    /// [string::parse] reads a number from a text, and [Any::to_string] or `"\\{n}"` writes one. A host reads the value
    /// as a Java `int` with `getInt`.
    ///
    /// @see long
    /// @see integer::MAX
    /// @see numeric::to
    /// @see string::parse
    #[intrinsic]
    pub type int;

    /// A whole number from -9,223,372,036,854,775,808 to 9,223,372,036,854,775,807, in 64 bits.
    ///
    /// It is the type for what outgrows [int], such as identifiers, counts of bytes or milliseconds. [i64] is another
    /// name for it. For a time span or an amount of memory, [duration] and [size] keep the unit with the number.
    ///
    /// A whole number becomes a `long` in three ways: the key or variable is declared `long`, the literal ends in `L`
    /// as in `30L`, or the literal is too large for [int]. A lower-case `l` works too, with the warning `XINI1022`.
    /// With `L` the literal has a fixed type, so `n: int = 5L` is an error although `5` would fit.
    ///
    /// An [int] value does not become a `long` on its own, neither in `a + b` nor when it is assigned. Write
    /// `a.to<long>() + b`. Only a literal without a suffix adapts.
    ///
    /// Overflow, division and the other rules are those of [int]; `+`, `-` and `*` trap with `XINI3001` when the result
    /// does not fit, and `/` and `%` by `0` trap with `XINI3002`.
    ///
    /// Not every `long` has an exact [double]; beyond 9,007,199,254,740,992 some whole numbers are missing there.
    /// [numeric::to] then traps with `XINI3006`, and [numeric::rounding_to] takes the nearest one.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [shop]
    /// orders: int = 70_000
    /// first_id: long = 3_000_000_000
    /// last_id = ${ self.first_id + self.orders.to<long>() - 1 } # 3000069999
    /// next = ${ 41L + 1 } # 42L
    /// ```
    ///
    /// A host reads the value as a Java `long` with `getLong`. `getInt` reads it as well while the number fits an
    /// `int`, and fails with `XINI5002` otherwise.
    ///
    /// @see int
    /// @see bigint
    /// @see numeric::to
    #[intrinsic]
    pub type long;

    /// A whole number from 0 to 255, in 8 bits.
    ///
    /// Use it for a byte, a part of a colour or a set of eight flags. It has no negative values: `a - b` traps when `b`
    /// is larger, and a `-` before a value is the error `XINI2314`. `>>` moves zeros in from the left.
    ///
    /// It is written, calculated with and compared like an [int]; nothing is converted on its own, `+`, `-` and `*`
    /// that leave the range trap with `XINI3001`, and `/` and `%` by `0` trap with `XINI3002`. A number without a
    /// declared type never gets this one. [numeric::to] converts to and from the other number types.
    ///
    /// Java has no such type. A host reads the value with `getInt`; a Java `byte` holds it only up to 127.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [lamp]
    /// red: u8 = 200
    /// flags: u8 = 0b0000_0101
    /// brighter = ${ self.red +| 100 } # 255
    /// night_mode = ${ self.flags & 0b0000_0100 != 0 } # true
    /// ```
    ///
    /// @see int
    /// @see integer::wrapping_to
    #[intrinsic]
    pub type u8;

    /// A whole number from 0 to 65,535, in 16 bits.
    ///
    /// It is the range of a network port, so a key declared `u16` refuses a port that cannot exist. It has no negative
    /// values: `a - b` traps when `b` is larger, and a `-` before a value is the error `XINI2314`.
    ///
    /// It is written, calculated with and compared like an [int]; nothing is converted on its own, `+`, `-` and `*`
    /// that leave the range trap with `XINI3001`, and `/` and `%` by `0` trap with `XINI3002`. A number without a
    /// declared type never gets this one. [numeric::to] converts to and from the other number types.
    ///
    /// Java has no such type. A host reads the value with `getInt`, which holds every `u16`.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [server]
    /// port: u16 = 8080
    /// admin_port = ${ self.port + 1 } # 8081
    /// ```
    ///
    /// @see int
    /// @see integer::wrapping_to
    #[intrinsic]
    pub type u16;

    /// A whole number from 0 to 4,294,967,295, in 32 bits.
    ///
    /// Use it for bit patterns, checksums and colours of 32 bits. Methods that count bits return it, and it is the only
    /// integer type that converts to a [char]. It has no negative values: `a - b` traps when `b` is larger, and a `-`
    /// before a value is the error `XINI2314`.
    ///
    /// It is written, calculated with and compared like an [int]; nothing is converted on its own, `+`, `-` and `*`
    /// that leave the range trap with `XINI3001`, and `/` and `%` by `0` trap with `XINI3002`. A number without a
    /// declared type never gets this one. [numeric::to] converts to and from the other number types.
    ///
    /// Java has no such type. A host reads the value with `getLong`, which holds every `u32`; `getInt` fails with
    /// `XINI5002` beyond 2,147,483,647.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [theme]
    /// accent: u32 = 0xFF3366CC
    /// alpha = ${ self.accent >> 24 } # 255
    /// letter = ${ 65.to<u32>().to<char>() } # "A"
    /// ```
    ///
    /// @see int
    /// @see integer::wrapping_to
    #[intrinsic]
    pub type u32;

    /// A whole number from 0 to 18,446,744,073,709,551,615, in 64 bits.
    ///
    /// Use it for hashes and identifiers of 64 bits. A key without a declared type gets it when its number is too large
    /// for [long]; in a script such a literal needs a place that asks for `u64`. It has no negative values: `a - b`
    /// traps when `b` is larger, and a `-` before a value is the error `XINI2314`.
    ///
    /// It is written, calculated with and compared like an [int]; nothing is converted on its own, `+`, `-` and `*`
    /// that leave the range trap with `XINI3001`, and `/` and `%` by `0` trap with `XINI3002`. [numeric::to] converts
    /// to and from the other number types.
    ///
    /// Java has no such type. A host reads the value with `getBigInt`, which holds every `u64`; `getLong` fails with
    /// `XINI5002` beyond 9,223,372,036,854,775,807.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [world]
    /// seed: u64 = 18_446_744_073_709_551_615
    /// next_seed = ${ self.seed +% 1 } # 0
    /// text = ${ self.seed.to_string_radix(16) } # "ffffffffffffffff"
    /// ```
    ///
    /// @see int
    /// @see integer::wrapping_to
    #[intrinsic]
    pub type u64;

    /// The width name of [int]; both names mean the same type.
    ///
    /// Messages and [Any::type_name] write [int]. Take this name where the width matters to the reader, next to `u32`
    /// or `i16`.
    ///
    /// @see int
    pub type i32 = int;

    /// The width name of [long]; both names mean the same type.
    ///
    /// Messages and [Any::type_name] write [long]. Take this name where the width matters to the reader, next to `u64`
    /// or `i32`.
    ///
    /// @see long
    pub type i64 = long;

    impl<T: integer> T {
        /// The smallest value of the type.
        ///
        /// It is `0` for the unsigned types. For a signed type it lies one further from zero than [integer::MAX], so it
        /// has no absolute value and no negation in the type.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// result = ${ int::MIN } # -2147483648
        /// ```
        /// @see integer::MAX
        #[intrinsic]
        const MIN: Self;

        /// The largest value of the type.
        ///
        /// Use it as the start value of a search for the smallest number, or as a limit that is never reached. One more
        /// traps with `+` and becomes [integer::MIN] with `+%`.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// result = ${ u16::MAX } # 65535
        /// ```
        /// @see integer::MIN
        #[intrinsic]
        const MAX: Self;

        /// The number of bits of the type.
        ///
        /// A shift is possible by `0` to `BITS - 1` places.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// result = ${ u16::BITS } # 16
        /// ```
        #[intrinsic]
        const BITS: u32;

        /// Returns the value without its sign.
        ///
        /// An unsigned number is returned as it is. A literal needs parentheses: `-7.abs()` is `-(7.abs())`, so write
        /// `(-7).abs()`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// n: int = -7
        /// result = ${ self.n.abs() } # 7
        /// ```
        ///
        /// @return the absolute value
        /// @trap XINI3001 for the smallest value of a signed type, whose absolute value the type cannot hold
        #[intrinsic]
        fn abs(self) -> Self;

        /// Returns `-1` for a negative number, `0` for zero and `1` for a positive number.
        ///
        /// An unsigned type has only the results `0` and `1`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// n: int = -7
        /// result = ${ self.n.signum() } # -1
        /// ```
        ///
        /// @return the sign as a number
        #[intrinsic]
        fn signum(self) -> Self;

        /// Returns the value raised to the power `exp`.
        ///
        /// The exponent `0` gives `1`, also for the value `0`.
        ///
        /// A negative value gives a positive result for an even exponent and a negative one for an odd exponent. A
        /// negative exponent does not exist here; [float::pow] has it.
        ///
        /// Cost: steps 1 + bits of the exponent; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// n: int = 2
        /// result = ${ self.n.pow(10) } # 1024
        /// ```
        ///
        /// @param exp the exponent
        /// @return the power
        /// @trap XINI3001 when the result leaves the range of the type
        /// @see integer::checked_pow
        #[intrinsic]
        fn pow(self, exp: u32) -> Self;

        /// Divides and rounds down, toward the smaller number.
        ///
        /// The operator `/` rounds toward zero instead: `-7 / 2` is `-3`.
        ///
        /// Both ways differ only when one side is negative and the division leaves a remainder. Use this one to put
        /// numbers into groups of the same size below zero too, such as the coordinates of a map.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// n: int = -7
        /// result = ${ self.n.div_floor(2) } # -4
        /// ```
        ///
        /// @param other the divisor
        /// @return the quotient, rounded down
        /// @trap XINI3002 when `other` is `0`
        /// @trap XINI3001 for the smallest value of a signed type divided by `-1`
        /// @see integer::rem_floor
        /// @see integer::checked_div
        #[intrinsic]
        fn div_floor(self, other: Self) -> Self;

        /// Returns the remainder that belongs to [integer::div_floor]. It is `0` or has the sign of `other`.
        ///
        /// The operator `%` gives a remainder with the sign of the dividend instead: `-7 % 3` is `-1`.
        ///
        /// With a positive `other` the result always lies from `0` to `other - 1`, which suits a position in a ring or
        /// an hour of the day. The smallest value and `-1` give `0`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// n: int = -7
        /// result = ${ self.n.rem_floor(3) } # 2
        /// ```
        ///
        /// @param other the divisor
        /// @return the remainder
        /// @trap XINI3002 when `other` is `0`
        /// @see integer::div_floor
        /// @see integer::checked_rem
        #[intrinsic]
        fn rem_floor(self, other: Self) -> Self;

        /// Returns the sum, or [Option::None] when it leaves the range of the type.
        ///
        /// Use `+|` to stay at the limit instead, and `+%` to wrap around.
        ///
        /// Cost: steps 1; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// n: u8 = 250
        /// result = ${ self.n.checked_add(10).is_none() } # true
        /// ```
        ///
        /// @param other the number to add
        /// @return the sum, or [Option::None]
        #[intrinsic]
        fn checked_add(self, other: Self) -> Self?;

        /// Returns the difference, or [Option::None] when it leaves the range of the type.
        ///
        /// For an unsigned type this is the case whenever `other` is larger. Use `-|` to stop at `0` instead.
        ///
        /// Cost: steps 1; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// n: u8 = 3
        /// result = ${ self.n.checked_sub(5).is_none() } # true
        /// ```
        ///
        /// @param other the number to subtract
        /// @return the difference, or [Option::None]
        #[intrinsic]
        fn checked_sub(self, other: Self) -> Self?;

        /// Returns the product, or [Option::None] when it leaves the range of the type.
        ///
        /// Use `*|` to stay at the limit instead, and `*%` to wrap around.
        ///
        /// Cost: steps 1; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// n: u8 = 100
        /// result = ${ self.n.checked_mul(3).is_none() } # true
        /// ```
        ///
        /// @param other the number to multiply by
        /// @return the product, or [Option::None]
        #[intrinsic]
        fn checked_mul(self, other: Self) -> Self?;

        /// Returns the quotient, rounded toward zero, or [Option::None] when `other` is `0` or the quotient leaves the
        /// range of the type.
        ///
        /// The second case is only the smallest value of a signed type divided by `-1`.
        ///
        /// Cost: steps 1; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// n: int = 7
        /// result = ${ self.n.checked_div(0).unwrap_or(-1) } # -1
        /// ```
        ///
        /// @param other the divisor
        /// @return the quotient, or [Option::None]
        #[intrinsic]
        fn checked_div(self, other: Self) -> Self?;

        /// Returns the remainder, with the sign of the dividend, or [Option::None] when `other` is `0`.
        ///
        /// The smallest value of a signed type and `-1` give `0`, although their quotient does not fit.
        ///
        /// Cost: steps 1; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// n: int = 7
        /// result = ${ self.n.checked_rem(4).unwrap_or(-1) } # 3
        /// ```
        ///
        /// @param other the divisor
        /// @return the remainder, or [Option::None]
        #[intrinsic]
        fn checked_rem(self, other: Self) -> Self?;

        /// Returns the number with the other sign, or [Option::None] when the type cannot hold it.
        ///
        /// For an unsigned type only `0` has a result.
        ///
        /// For a signed type only the smallest value has none.
        ///
        /// Cost: steps 1; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// n: int = 7
        /// result = ${ self.n.checked_neg().unwrap_or(0) } # -7
        /// ```
        ///
        /// @return the negated number, or [Option::None]
        #[intrinsic]
        fn checked_neg(self) -> Self?;

        /// Returns the value raised to the power `exp`, or [Option::None] when the result leaves the range of the type.
        ///
        /// The exponent `0` gives `1`, also for the value `0`.
        ///
        /// Cost: steps 1 + bits of the exponent; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// n: int = 10
        /// result = ${ self.n.checked_pow(10).is_none() } # true
        /// ```
        ///
        /// @param exp the exponent
        /// @return the power, or [Option::None]
        /// @see integer::pow
        #[intrinsic]
        fn checked_pow(self, exp: u32) -> Self?;

        /// Returns the value with its bits moved `n` places to the left, or [Option::None] when `n` is not smaller
        /// than the number of bits.
        ///
        /// Bits that leave the type are lost.
        ///
        /// Cost: steps 1; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// n: int = 1
        /// result = ${ self.n.checked_shl(4).unwrap_or(0) } # 16
        /// ```
        ///
        /// Bits that leave the type are lost without a trap, so the result can have another sign:
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// n: int = 2000000000
        /// result = ${ self.n.checked_shl(3).unwrap_or(0) } # -1179869184
        /// ```
        ///
        /// @param n the number of places
        /// @return the moved value, or [Option::None]
        #[intrinsic]
        fn checked_shl(self, n: u32) -> Self?;

        /// Returns the value with its bits moved `n` places to the right, or [Option::None] when `n` is not smaller
        /// than the number of bits.
        ///
        /// A signed type keeps its sign.
        ///
        /// Bits that leave on the right are lost, so a positive number is halved and rounded down at each place. A
        /// negative number is rounded down too: `-7` moved by one place is `-4`. An unsigned type gets zeros from the
        /// left.
        ///
        /// Cost: steps 1; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// n: int = 16
        /// result = ${ self.n.checked_shr(2).unwrap_or(0) } # 4
        /// ```
        ///
        /// @param n the number of places
        /// @return the moved value, or [Option::None]
        #[intrinsic]
        fn checked_shr(self, n: u32) -> Self?;

        /// Returns how many bits are set.
        ///
        /// A negative number counts the bits of its two's complement, so `-1` has all bits set.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// flags: u8 = 0b0000_1100
        /// result = ${ self.flags.count_ones() } # 2
        /// ```
        ///
        /// @return the number of set bits
        #[intrinsic]
        fn count_ones(self) -> u32;

        /// Returns how many bits are not set.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// flags: u8 = 0b0000_1100
        /// result = ${ self.flags.count_zeros() } # 6
        /// ```
        ///
        /// @return the number of bits that are not set
        /// @see integer::count_ones
        #[intrinsic]
        fn count_zeros(self) -> u32;

        /// Returns how many bits above the highest set bit are not set.
        ///
        /// For `0` this is the number of bits of the type.
        ///
        /// A negative number has none.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// flags: u8 = 0b0000_1100
        /// result = ${ self.flags.leading_zeros() } # 4
        /// ```
        ///
        /// @return the number of leading zero bits
        #[intrinsic]
        fn leading_zeros(self) -> u32;

        /// Returns how many bits below the lowest set bit are not set.
        ///
        /// For `0` this is the number of bits of the type.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// flags: u8 = 0b0000_1100
        /// result = ${ self.flags.trailing_zeros() } # 2
        /// ```
        ///
        /// @return the number of trailing zero bits
        #[intrinsic]
        fn trailing_zeros(self) -> u32;

        /// Moves the bits `n` places to the left. Bits that leave on the left come back on the right.
        ///
        /// Any `n` is allowed; a full turn changes nothing.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// b: u8 = 0b1000_0001
        /// result = ${ self.b.rotate_left(1) } # 3
        /// ```
        ///
        /// @param n the number of places
        /// @return the rotated value
        /// @see integer::rotate_right
        #[intrinsic]
        fn rotate_left(self, n: u32) -> Self;

        /// Moves the bits `n` places to the right. Bits that leave on the right come back on the left.
        ///
        /// Any `n` is allowed; a full turn changes nothing.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// b: u8 = 0b0000_0011
        /// result = ${ self.b.rotate_right(1) } # 129
        /// ```
        ///
        /// @param n the number of places
        /// @return the rotated value
        /// @see integer::rotate_left
        #[intrinsic]
        fn rotate_right(self, n: u32) -> Self;

        /// Returns the value with its bytes in reverse order.
        ///
        /// It turns a number that was written with the lowest byte first into one with the highest byte first, and
        /// back. A type of one byte does not change.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// n: u16 = 0x1234
        /// result = ${ self.n.swap_bytes() == 0x3412 } # true
        /// ```
        ///
        /// @return the value with reversed bytes
        #[intrinsic]
        fn swap_bytes(self) -> Self;

        /// Writes the number in the number system with the base `radix`, with lower-case letters and no prefix.
        ///
        /// A negative number is a `-` and the digits of its absolute value, not its bits. For the bits convert to an
        /// unsigned type first, as in `n.wrapping_to<u32>()`. To read base 16 back, put `0x` in front:
        /// `("0x" + s).parse<int>()`. That works for numbers from `0` on.
        ///
        /// Cost: steps 1; allocation UTF-16 length of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// n: int = 255
        /// result = ${ self.n.to_string_radix(16) } # "ff"
        /// ```
        ///
        /// @param radix the base, from `2` to `36`
        /// @return the digits, with `-` for a negative number
        /// @trap XINI3009 when `radix` is not in `2` to `36`
        /// @see string::parse
        #[intrinsic]
        fn to_string_radix(self, radix: int) -> string;

        /// Converts to another integer type and keeps only the bits that fit.
        ///
        /// Use it for bit patterns. For a number [numeric::to] or [numeric::saturating_to] is the better choice.
        ///
        /// It never traps. A larger type gets copies of the sign, so `-1` becomes the largest value of any unsigned
        /// type.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// n: int = 300
        /// result = ${ self.n.wrapping_to<u8>() } # 44
        /// ```
        ///
        /// @return the low bits as a value of `R`
        /// @see numeric::to
        /// @see numeric::saturating_to
        #[intrinsic]
        fn wrapping_to<R: integer>(self) -> R;
    }
}
""";
    }

    // @formatter:on
}
