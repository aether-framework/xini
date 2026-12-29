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

package de.splatgames.aether.xini.script.type;

import org.jetbrains.annotations.NotNull;

/**
 * Carries one row for every declaration of the standard library.
 * Generated from {@code xini-model/src/main/stdlib}, never edited.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class LibraryRows {

    /**
     * Rejects instantiation.
     *
     * @throws AssertionError always
     */
    private LibraryRows() {
        throw new AssertionError("no instances");
    }

    // @formatter:off

    /**
     * Returns the rows.
     *
     * <p>A line {@code @source} names the library file of the rows below it. A row is the minor version,
     * the start and the end of the declaration, the start and the end of its name, the kind and the
     * declaration itself. A method returns the text because the compiler would copy a constant into every
     * class that names it.
     *
     * @return the rows, with lines that end in U+000A
     */
    @NotNull
    static String text() {
        return """
@xini:clock/time
0 144 1162 1138 1141 capability clock::now() -> offsetdatetime
0 1168 1944 1922 1933 capability clock::unix_millis() -> long
@xini:env/variables
0 120 1079 1050 1053 capability env::get(name: string) -> string?
@xini:prelude/collections/list
0 806 3156 3148 3152 type List
0 3188 3617 3600 3603 method List.len() -> int
0 3627 4059 4036 4044 method List.is_empty() -> bool
0 4069 4928 4904 4907 method List.get(i: int) -> T?
0 4938 5420 5402 5407 method List.first() -> T?
0 5430 5910 5893 5897 method List.last() -> T?
0 5920 6597 6553 6561 method List.contains(x: T) -> bool where T: equal
0 6607 7393 7349 7357 method List.index_of(x: T) -> int? where T: equal
0 7403 8174 8139 8143 method List.find(p: (T) -> bool) -> T?
0 8184 8868 8832 8835 method List.any(p: (T) -> bool) -> bool
0 8878 9556 9520 9523 method List.all(p: (T) -> bool) -> bool
0 9566 10303 10261 10267 method List.filter(p: (T) -> bool) -> List<T>
0 10313 10994 10964 10968 method List.take(n: int) -> List<T>
0 11004 11716 11686 11690 method List.skip(n: int) -> List<T>
0 11726 12588 12543 12548 method List.slice(start: int, end: int) -> List<T>
0 12598 13251 13211 13217 method List.concat(other: List<T>) -> List<T>
0 13261 13742 13717 13724 method List.reverse() -> List<T>
0 13752 14531 14494 14500 method List.sorted() -> List<T> where T: ord
0 14541 15465 15411 15424 method List.sorted_by_key<U: ord>(f: (T) -> U) -> List<T>
0 15475 16260 16215 16218 method List.zip<U>(other: List<U>) -> List<(T, U)>
0 16270 16861 16827 16836 method List.enumerate() -> List<(int, T)>
0 16871 17613 17574 17577 method List.map<U>(f: (T) -> U) -> List<U>
0 17623 18490 18440 18448 method List.flat_map<U>(f: (T) -> List<U>) -> List<U>
0 18500 19278 19232 19236 method List.fold<U>(init: U, f: (U, T) -> U) -> U
0 19288 19958 19926 19929 method List.sum() -> T where T: numeric
0 19968 20667 20631 20638 method List.product() -> T where T: numeric
0 20677 21300 21271 21274 method List.min() -> T? where T: ord
0 21310 21933 21904 21907 method List.max() -> T? where T: ord
0 21943 22729 22679 22683 method List.join(sep: string) -> string where T: string
0 22739 23315 23294 23298 method mut List.push(x: T) -> ()
0 23325 24183 24152 24158 method mut List.insert(i: int, x: T) -> ()
0 24193 24926 24901 24907 method mut List.remove(i: int) -> ()
@xini:prelude/collections/map
0 638 3311 3301 3304 type Map
0 3348 3729 3712 3715 method Map.len() -> int
0 3739 4151 4128 4136 method Map.is_empty() -> bool
0 4161 4839 4817 4820 method Map.get(k: K) -> V?
0 4849 5452 5419 5431 method Map.contains_key(k: K) -> bool
0 5462 5984 5962 5966 method Map.keys() -> List<K>
0 5994 6524 6500 6506 method Map.values() -> List<V>
0 6534 7116 7086 7093 method Map.entries() -> List<(K, V)>
0 7126 7857 7814 7819 method Map.merge(other: Map<K, V>) -> Map<K, V>
0 7867 8526 8478 8488 method Map.map_values<U>(f: (V) -> U) -> Map<K, U>
0 8536 9162 9115 9121 method Map.filter(p: (K, V) -> bool) -> Map<K, V>
0 9172 9935 9906 9912 method mut Map.insert(k: K, v: V) -> ()
0 9945 10579 10556 10562 method mut Map.remove(k: K) -> ()
@xini:prelude/config/section
0 594 2912 2904 2911 type Section
0 2941 3725 3698 3702 method Section.keys() -> List<string>
0 3735 4580 4549 4557 method Section.sections() -> List<string>
0 4590 6061 6029 6032 method Section.has(path: string) -> bool
0 6071 8086 8052 8055 method Section.get(path: string) -> Value?
@xini:prelude/config/value
0 426 3877 3682 3687 non_exhaustive_enum Value
0 426 3877 3698 3702 variant Value.Bool
0 426 3877 3710 3713 variant Value.Int
0 426 3877 3721 3725 variant Value.UInt
0 426 3877 3732 3737 variant Value.Float
0 426 3877 3747 3751 variant Value.Char
0 426 3877 3759 3763 variant Value.Text
0 426 3877 3773 3781 variant Value.Duration
0 426 3877 3793 3797 variant Value.Size
0 426 3877 3813 3817 variant Value.List
0 426 3877 3832 3835 variant Value.Map
0 426 3877 3857 3862 variant Value.Other
@xini:prelude/core/any
1 387 1742 1738 1741 type Any
1 1798 3060 3034 3043 method Any.to_string() -> string
1 3070 3932 3906 3915 method Any.type_name() -> string
@xini:prelude/core/assertions
0 822 1634 1602 1608 fn prelude.assert(cond: bool, msg: string) -> ()
0 1640 2479 2452 2456 fn prelude.fail(msg: string) -> never
0 2485 3140 3124 3128 fn prelude.todo() -> never
0 3146 3962 3939 3950 fn prelude.unreachable() -> never
0 3968 4467 4446 4451 fn prelude.debug<T: data>(x: T) -> ()
@xini:prelude/core/boolean
0 305 2352 2344 2351 type boolean
0 2358 2646 2631 2635 alias bool = boolean
@xini:prelude/core/comparison
0 877 1673 1644 1647 fn prelude.min<T: ord>(a: T, b: T) -> T
0 1679 2467 2438 2441 fn prelude.max<T: ord>(a: T, b: T) -> T
0 2473 3463 3424 3429 fn prelude.clamp<T: ord>(x: T, lo: T, hi: T) -> T
@xini:prelude/core/display
0 484 1620 1594 1603 method displayable.to_string() -> string
@xini:prelude/core/never
0 264 1335 1329 1334 type never
@xini:prelude/numeric/big
0 398 2069 2062 2068 type bigint
0 2075 4083 4075 4082 type decimal
@xini:prelude/numeric/conversion
0 762 1856 1833 1835 method numeric.to<R: cast>() -> R
0 1866 2546 2518 2524 method numeric.try_to<R: cast>() -> R?
0 2556 3479 3442 3455 method numeric.saturating_to<R: integer>() -> R
0 3489 4313 4280 4291 method numeric.rounding_to<R: float>() -> R
@xini:prelude/numeric/float
0 772 2569 2563 2568 type float
0 2575 5622 5615 5621 type double
0 5628 5803 5791 5794 alias f32 = float
0 5809 5988 5975 5978 alias f64 = double
0 6021 6611 6593 6596 method float.abs() -> Self
0 6621 7120 7099 7105 method float.signum() -> Self
0 7130 7737 7717 7722 method float.floor() -> Self
0 7747 8277 8258 8262 method float.ceil() -> Self
0 8287 8905 8885 8890 method float.round() -> Self
0 8915 9561 9536 9546 method float.round_even() -> Self
0 9571 10142 10122 10127 method float.trunc() -> Self
0 10152 10637 10618 10622 method float.sqrt() -> Self
0 10647 11403 11376 11379 method float.pow(e: Self) -> Self
0 11413 11947 11929 11932 method float.exp() -> Self
0 11957 12467 12450 12452 method float.ln() -> Self
0 12477 12967 12948 12952 method float.log2() -> Self
0 12977 13474 13454 13459 method float.log10() -> Self
0 13484 13903 13885 13888 method float.sin() -> Self
0 13913 14336 14318 14321 method float.cos() -> Self
0 14346 14771 14753 14756 method float.tan() -> Self
0 14781 15248 15229 15233 method float.asin() -> Self
0 15258 15722 15703 15707 method float.acos() -> Self
0 15732 16157 16138 16142 method float.atan() -> Self
0 16167 16910 16881 16886 method float.atan2(x: Self) -> Self
0 16920 17512 17491 17497 method float.is_nan() -> bool
0 17522 18176 18152 18161 method float.is_finite() -> bool
0 18186 18678 18652 18663 method float.is_infinite() -> bool
@xini:prelude/numeric/integer
0 1327 2266 2263 2265 type i8
0 2272 3191 3187 3190 type i16
0 3197 5924 5920 5923 type int
0 5930 7772 7767 7771 type long
0 7778 8867 8864 8866 type u8
0 8873 9859 9855 9858 type u16
0 9865 11045 11041 11044 type u32
0 11051 12271 12267 12270 type u64
0 12277 12530 12520 12523 alias i32 = int
0 12536 12793 12782 12785 alias i64 = long
0 12828 13310 13300 13303 const integer: const MIN: Self
0 13320 13797 13787 13790 const integer: const MAX: Self
0 13807 14128 14118 14122 const integer: const BITS: u32
0 14138 14792 14774 14777 method integer.abs() -> Self
0 14802 15317 15296 15302 method integer.signum() -> Self
0 15327 16173 16145 16148 method integer.pow(exp: u32) -> Self
0 16183 17177 17140 17149 method integer.div_floor(other: Self) -> Self
0 17187 18133 18096 18105 method integer.rem_floor(other: Self) -> Self
0 18143 18760 18720 18731 method integer.checked_add(other: Self) -> Self?
0 18770 19438 19398 19409 method integer.checked_sub(other: Self) -> Self?
0 19448 20080 20040 20051 method integer.checked_mul(other: Self) -> Self?
0 20090 20785 20745 20756 method integer.checked_div(other: Self) -> Self?
0 20795 21460 21420 21431 method integer.checked_rem(other: Self) -> Self?
0 21470 22111 22084 22095 method integer.checked_neg() -> Self?
0 22121 22807 22770 22781 method integer.checked_pow(exp: u32) -> Self?
0 22817 23818 23783 23794 method integer.checked_shl(n: u32) -> Self?
0 23828 24746 24711 24722 method integer.checked_shr(n: u32) -> Self?
0 24756 25280 25256 25266 method integer.count_ones() -> u32
0 25290 25761 25736 25747 method integer.count_zeros() -> u32
0 25771 26355 26328 26341 method integer.leading_zeros() -> u32
0 26365 26899 26871 26885 method integer.trailing_zeros() -> u32
0 26909 27537 27503 27514 method integer.rotate_left(n: u32) -> Self
0 27547 28179 28144 28156 method integer.rotate_right(n: u32) -> Self
0 28189 28815 28790 28800 method integer.swap_bytes() -> Self
0 28825 29825 29781 29796 method integer.to_string_radix(radix: int) -> string
0 29835 30638 30603 30614 method integer.wrapping_to<R: integer>() -> R
@xini:prelude/outcome/option
0 532 3401 3374 3380 enum Option
0 532 3401 3386 3390 variant Option.Some
0 532 3401 3395 3399 variant Option.None
0 3428 3888 3866 3873 method Option.is_some() -> bool
0 3898 4361 4339 4346 method Option.is_none() -> bool
0 4371 5048 5014 5017 method Option.map<U>(f: (T) -> U) -> U?
0 5058 5819 5779 5787 method Option.and_then<U>(f: (T) -> U?) -> U?
0 5829 6413 6386 6395 method Option.unwrap_or(d: T) -> T
0 6423 7066 7029 7034 method Option.ok_or<U>(e: U) -> Result<T, U>
0 7076 7724 7706 7712 method Option.unwrap() -> T
0 7734 8425 8394 8400 method Option.expect(msg: string) -> T
@xini:prelude/outcome/result
0 495 2967 2937 2943 enum Result
0 495 2967 2952 2954 variant Result.Ok
0 495 2967 2959 2962 variant Result.Err
0 3007 3461 3441 3446 method Result.is_ok() -> bool
0 3471 3923 3902 3908 method Result.is_err() -> bool
0 3933 4669 4625 4628 method Result.map<U>(f: (T) -> U) -> Result<U, E>
0 4679 5382 5334 5341 method Result.map_err<U>(f: (E) -> U) -> Result<T, U>
0 5392 6102 6042 6050 method Result.and_then<U>(f: (T) -> Result<U, E>) -> Result<U, E>
0 6112 6700 6673 6682 method Result.unwrap_or(d: T) -> T
0 6710 7207 7192 7194 method Result.ok() -> T?
0 7217 7926 7908 7914 method Result.unwrap() -> T
0 7936 8678 8647 8653 method Result.expect(msg: string) -> T
@xini:prelude/quantity/duration
0 424 3110 3101 3109 type duration
0 3140 3402 3391 3395 const duration: const ZERO: Self
0 3412 3859 3849 3852 const duration: const MIN: Self
0 3869 4408 4398 4401 const duration: const MAX: Self
0 4418 5003 4980 4988 method duration.as_nanos() -> long
0 5013 5589 5565 5574 method duration.as_millis() -> long
0 5599 6313 6288 6298 method duration.as_seconds() -> long
@xini:prelude/quantity/quantity
0 1684 1981 1970 1974 quantity quantity.ZERO
0 1991 2497 2487 2490 quantity quantity.MIN
0 2507 2988 2978 2981 quantity quantity.MAX
0 2998 3667 3644 3649 quantity quantity.count
@xini:prelude/quantity/size
0 259 3030 3025 3029 type size
0 3056 3301 3290 3294 const size: const ZERO: Self
0 3311 3585 3575 3578 const size: const MIN: Self
0 3595 4130 4120 4123 const size: const MAX: Self
0 4140 4747 4724 4732 method size.as_bytes() -> long
@xini:prelude/temporal/date
0 303 2063 2058 2062 type date
0 2089 2461 2443 2447 method date.year() -> int
0 2471 2863 2844 2849 method date.month() -> int
0 2873 3371 3354 3357 method date.day() -> int
@xini:prelude/temporal/datetime
0 278 2054 2045 2053 type datetime
0 2084 2471 2453 2457 method datetime.year() -> int
0 2481 2888 2869 2874 method datetime.month() -> int
0 2898 3323 3306 3309 method datetime.day() -> int
0 3333 3735 3717 3721 method datetime.hour() -> int
0 3745 4156 4136 4142 method datetime.minute() -> int
0 4166 4577 4557 4563 method datetime.second() -> int
0 4587 5140 5116 5126 method datetime.nanosecond() -> int
@xini:prelude/temporal/offsetdatetime
0 406 2906 2891 2905 type offsetdatetime
0 2942 3341 3323 3327 method offsetdatetime.year() -> int
0 3351 3770 3751 3756 method offsetdatetime.month() -> int
0 3780 4217 4200 4203 method offsetdatetime.day() -> int
0 4227 4641 4623 4627 method offsetdatetime.hour() -> int
0 4651 5074 5054 5060 method offsetdatetime.minute() -> int
0 5084 5507 5487 5493 method offsetdatetime.second() -> int
0 5517 6082 6058 6068 method offsetdatetime.nanosecond() -> int
0 6092 6790 6762 6776 method offsetdatetime.offset_seconds() -> int
@xini:prelude/temporal/period
0 340 2370 2363 2369 type period
0 2398 2873 2854 2859 method period.years() -> int
0 2883 3366 3346 3352 method period.months() -> int
0 3376 3847 3829 3833 method period.days() -> int
@xini:prelude/temporal/time
0 311 1977 1972 1976 type time
0 2003 2390 2372 2376 method time.hour() -> int
0 2400 2796 2776 2782 method time.minute() -> int
0 2806 3312 3292 3298 method time.second() -> int
0 3322 4020 3996 4006 method time.nanosecond() -> int
@xini:prelude/text/char
0 400 2288 2283 2287 type char
0 2314 2901 2873 2886 method char.is_alphabetic() -> bool
0 2911 3461 3438 3446 method char.is_digit() -> bool
0 3471 4079 4049 4064 method char.is_alphanumeric() -> bool
0 4089 4560 4532 4545 method char.is_whitespace() -> bool
0 4570 5039 5016 5024 method char.is_ascii() -> bool
0 5049 5648 5625 5633 method char.to_upper() -> char
0 5658 6101 6078 6086 method char.to_lower() -> char
0 6111 6572 6550 6552 method char.to<R: u32>() -> R
0 6582 7105 7078 7084 method char.try_to<R: u32>() -> R?
@xini:prelude/text/path
0 335 1657 1652 1656 type path
@xini:prelude/text/string
0 706 3526 3519 3525 type string
0 3554 4176 4159 4162 method string.len() -> int
0 4186 4701 4678 4686 method string.is_empty() -> bool
0 4711 5436 5405 5412 method string.char_at(i: int) -> char?
0 5446 5967 5941 5946 method string.chars() -> List<char>
0 5977 6868 6820 6829 method string.substring(start: int, end: int) -> string
0 6878 7552 7518 7526 method string.contains(s: string) -> bool
0 7562 8154 8117 8128 method string.starts_with(s: string) -> bool
0 8164 8748 8713 8722 method string.ends_with(s: string) -> bool
0 8758 9442 9412 9416 method string.find(s: string) -> int?
0 9452 10429 10385 10397 method string.matches_glob(pattern: string) -> bool
0 10439 11367 11317 11324 method string.replace(from: string, to: string) -> string
0 11377 12084 12063 12067 method string.trim() -> string
0 12094 12641 12614 12624 method string.trim_start() -> string
0 12651 13190 13165 13173 method string.trim_end() -> string
0 13200 13826 13801 13809 method string.to_upper() -> string
0 13836 14390 14365 14373 method string.to_lower() -> string
0 14400 14951 14920 14926 method string.repeat(n: int) -> string
0 14961 15715 15669 15678 method string.pad_start(n: int, fill: char) -> string
0 15725 16472 16428 16435 method string.pad_end(n: int, fill: char) -> string
0 16482 17435 17394 17399 method string.split(sep: string) -> List<string>
0 17445 18156 18128 18133 method string.lines() -> List<string>
0 18166 19121 19075 19080 method string.parse<R: parsable>() -> Result<R, string>
@xini:prelude/text/uri
0 303 1543 1539 1542 type uri
@xini:random/numbers
0 135 632 612 621 capability random::next_long() -> long
0 638 1489 1461 1469 capability random::next_int(bound: int) -> int
0 1495 2051 2027 2038 capability random::next_double() -> double
""";
    }

    // @formatter:on
}
