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
//! Numbers without a fixed size. Scripts read, compare and print them. They have no arithmetic and no conversions to
//! other number types yet.
//!
//! @author Erik Pförtner

script {
    /// A whole number of any size. A number has this type only where it is declared, as with `x: bigint`.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// x: bigint = 123456789012345678901234567890
    /// text = ${ self.x.to_string() } # "123456789012345678901234567890"
    /// ```
    #[intrinsic]
    pub type bigint;

    /// A decimal number of any size that keeps its digits: `1.50` stays `1.50`. A number has this type only where it is
    /// declared, as with `x: decimal`.
    ///
    /// Comparisons look at the number alone, so `1.50` equals `1.5`.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// price: decimal = 1.50
    /// text = ${ self.price.to_string() } # "1.50"
    /// ```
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
//! @author Erik Pförtner

script {
    impl<T: numeric> T {
        /// Converts to another number type, and traps when the number would change.
        ///
        /// A `u32` also converts to the `char` with that number in Unicode.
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

        /// Converts to another number type, or returns `None` where [numeric::to] would trap.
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
        /// @return the same number as a value of `R`, or `None`
        #[intrinsic]
        fn try_to<R: cast>(self) -> R?;

        /// Converts to an integer type and stops at the smallest or largest value of that type.
        ///
        /// A fraction is dropped, and `NaN` becomes `0`.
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
        #[intrinsic]
        fn saturating_to<R: integer>(self) -> R;

        /// Converts to a floating-point type and takes the nearest value that it has.
        ///
        /// Of two equally near values it takes the one whose last binary digit is `0`. A number that is too large for
        /// `R` becomes infinite.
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
//! The two floating-point types.
//!
//! Nothing here traps. A calculation without an answer gives `NaN`, one that grows too large an infinite value. The
//! methods that round return `NaN` and infinite values as they are.
//!
//! @author Erik Pförtner

script {
    /// A 32-bit floating-point number (IEEE 754 binary32).
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// x: float = 1.5
    /// twice = ${ self.x + self.x } # 3.0F
    /// ```
    #[intrinsic]
    pub type float;

    /// A 64-bit floating-point number (IEEE 754 binary64). A literal such as `1.5` has this type.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// x: double = 1.5
    /// twice = ${ self.x * 2.0 } # 3.0
    /// ```
    #[intrinsic]
    pub type double;

    /// The width name of `float`; both names mean the same type.
    pub type f32 = float;

    /// The width name of `double`; both names mean the same type.
    pub type f64 = double;

    impl<T: float> T {
        /// Returns the value without its sign.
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
        #[intrinsic]
        fn floor(self) -> Self;

        /// Rounds up to a whole number.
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
        #[intrinsic]
        fn ceil(self) -> Self;

        /// Rounds to the nearest whole number; a half is rounded away from zero.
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
        #[intrinsic]
        fn round(self) -> Self;

        /// Rounds to the nearest whole number; a half is rounded to the even one.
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
        #[intrinsic]
        fn round_even(self) -> Self;

        /// Drops the part after the decimal point.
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
        #[intrinsic]
        fn trunc(self) -> Self;

        /// Returns the square root. A negative number gives `NaN`.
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
        #[intrinsic]
        fn sqrt(self) -> Self;

        /// Returns the value raised to the power `e`.
        ///
        /// A result that is too large is infinite, and a finite negative value with a fractional exponent gives `NaN`.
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
        #[intrinsic]
        fn is_nan(self) -> bool;

        /// Returns whether the value is an ordinary number, neither `NaN` nor infinite.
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
        #[intrinsic]
        fn is_finite(self) -> bool;

        /// Returns whether the value is plus or minus infinity.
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
//! The eight integer types.
//!
//! Arithmetic never mixes two of them; [numeric::to] converts from one to another. `+`, `-`, `*`, the prefix `-` and
//! the division of the smallest signed value by `-1` trap with `XINI3001` when the result does not fit the type.
//! `/` and `%` by `0` trap with `XINI3002`. A shift by a negative number of places, or by at least as many places as \
the
//! type has bits, traps with `XINI3003`. `+%`, `-%` and `*%` wrap around, `+|`, `-|` and `*|` stop at the nearest \
limit, and
//! neither traps. A shift never traps for lost bits: they are dropped. The methods whose names begin with `checked_`
//! return `None` where an operator would trap.
//!
//! @author Erik Pförtner

script {
    /// A whole number from -128 to 127.
    ///
    /// `+`, `-` and `*` that leave the range trap with `XINI3001`.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// x: i8 = 7
    /// next = ${ self.x + 1 } # 8
    /// ```
    #[intrinsic]
    pub type i8;

    /// A whole number from -32,768 to 32,767.
    ///
    /// `+`, `-` and `*` that leave the range trap with `XINI3001`.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// x: i16 = 7
    /// next = ${ self.x + 1 } # 8
    /// ```
    #[intrinsic]
    pub type i16;

    /// A whole number from -2,147,483,648 to 2,147,483,647.
    ///
    /// `+`, `-` and `*` that leave the range trap with `XINI3001`.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// x: int = 7
    /// next = ${ self.x + 1 } # 8
    /// ```
    #[intrinsic]
    pub type int;

    /// A whole number from -9,223,372,036,854,775,808 to 9,223,372,036,854,775,807.
    ///
    /// `+`, `-` and `*` that leave the range trap with `XINI3001`.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// x: long = 7
    /// next = ${ self.x + 1 } # 8L
    /// ```
    #[intrinsic]
    pub type long;

    /// A whole number from 0 to 255.
    ///
    /// `+`, `-` and `*` that leave the range trap with `XINI3001`.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// x: u8 = 7
    /// next = ${ self.x + 1 } # 8
    /// ```
    #[intrinsic]
    pub type u8;

    /// A whole number from 0 to 65,535.
    ///
    /// `+`, `-` and `*` that leave the range trap with `XINI3001`.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// x: u16 = 7
    /// next = ${ self.x + 1 } # 8
    /// ```
    #[intrinsic]
    pub type u16;

    /// A whole number from 0 to 4,294,967,295.
    ///
    /// `+`, `-` and `*` that leave the range trap with `XINI3001`.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// x: u32 = 7
    /// next = ${ self.x + 1 } # 8
    /// ```
    #[intrinsic]
    pub type u32;

    /// A whole number from 0 to 18,446,744,073,709,551,615.
    ///
    /// `+`, `-` and `*` that leave the range trap with `XINI3001`.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// x: u64 = 7
    /// next = ${ self.x + 1 } # 8
    /// ```
    #[intrinsic]
    pub type u64;

    /// The width name of `int`; both names mean the same type.
    pub type i32 = int;

    /// The width name of `long`; both names mean the same type.
    pub type i64 = long;

    impl<T: integer> T {
        /// The smallest value of the type.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// result = ${ int::MIN } # -2147483648
        /// ```
        #[intrinsic]
        const MIN: Self;

        /// The largest value of the type.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// result = ${ u16::MAX } # 65535
        /// ```
        #[intrinsic]
        const MAX: Self;

        /// The number of bits of the type.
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
        #[intrinsic]
        fn div_floor(self, other: Self) -> Self;

        /// Returns the remainder that belongs to [integer::div_floor]. It is `0` or has the sign of `other`.
        ///
        /// The operator `%` gives a remainder with the sign of the dividend instead: `-7 % 3` is `-1`.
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
        #[intrinsic]
        fn rem_floor(self, other: Self) -> Self;

        /// Returns the sum, or `None` when it leaves the range of the type.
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
        /// @return the sum, or `None`
        #[intrinsic]
        fn checked_add(self, other: Self) -> Self?;

        /// Returns the difference, or `None` when it leaves the range of the type.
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
        /// @return the difference, or `None`
        #[intrinsic]
        fn checked_sub(self, other: Self) -> Self?;

        /// Returns the product, or `None` when it leaves the range of the type.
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
        /// @return the product, or `None`
        #[intrinsic]
        fn checked_mul(self, other: Self) -> Self?;

        /// Returns the quotient, rounded toward zero, or `None` when `other` is `0` or the quotient leaves the range
        /// of the type.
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
        /// @return the quotient, or `None`
        #[intrinsic]
        fn checked_div(self, other: Self) -> Self?;

        /// Returns the remainder, with the sign of the dividend, or `None` when `other` is `0`.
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
        /// @return the remainder, or `None`
        #[intrinsic]
        fn checked_rem(self, other: Self) -> Self?;

        /// Returns the number with the other sign, or `None` when the type cannot hold it.
        ///
        /// For an unsigned type only `0` has a result.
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
        /// @return the negated number, or `None`
        #[intrinsic]
        fn checked_neg(self) -> Self?;

        /// Returns the value raised to the power `exp`, or `None` when the result leaves the range of the type.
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
        /// @return the power, or `None`
        #[intrinsic]
        fn checked_pow(self, exp: u32) -> Self?;

        /// Returns the value with its bits moved `n` places to the left, or `None` when `n` is not smaller than the
        /// number of bits.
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
        /// @return the moved value, or `None`
        #[intrinsic]
        fn checked_shl(self, n: u32) -> Self?;

        /// Returns the value with its bits moved `n` places to the right, or `None` when `n` is not smaller than the
        /// number of bits.
        ///
        /// A signed type keeps its sign.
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
        /// @return the moved value, or `None`
        #[intrinsic]
        fn checked_shr(self, n: u32) -> Self?;

        /// Returns how many bits are set.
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
        #[intrinsic]
        fn count_zeros(self) -> u32;

        /// Returns how many bits above the highest set bit are not set.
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
        #[intrinsic]
        fn rotate_right(self, n: u32) -> Self;

        /// Returns the value with its bytes in reverse order.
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
        #[intrinsic]
        fn to_string_radix(self, radix: int) -> string;

        /// Converts to another integer type and keeps only the bits that fit.
        ///
        /// Use it for bit patterns. For a number [numeric::to] or [numeric::saturating_to] is the better choice.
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
        #[intrinsic]
        fn wrapping_to<R: integer>(self) -> R;
    }
}
""";
    }

    // @formatter:on
}
