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
0 798 3140 3132 3136 type List
0 3172 3601 3584 3587 method List.len() -> int
0 3611 4043 4020 4028 method List.is_empty() -> bool
0 4053 4859 4835 4838 method List.get(i: int) -> T?
0 4869 5335 5317 5322 method List.first() -> T?
0 5345 5809 5792 5796 method List.last() -> T?
0 5819 6496 6452 6460 method List.contains(x: T) -> bool where T: equal
0 6506 7216 7172 7180 method List.index_of(x: T) -> int? where T: equal
0 7226 7949 7914 7918 method List.find(p: (T) -> bool) -> T?
0 7959 8616 8580 8583 method List.any(p: (T) -> bool) -> bool
0 8626 9277 9241 9244 method List.all(p: (T) -> bool) -> bool
0 9287 9996 9954 9960 method List.filter(p: (T) -> bool) -> List<T>
0 10006 10658 10628 10632 method List.take(n: int) -> List<T>
0 10668 11351 11321 11325 method List.skip(n: int) -> List<T>
0 11361 12167 12122 12127 method List.slice(start: int, end: int) -> List<T>
0 12177 12802 12762 12768 method List.concat(other: List<T>) -> List<T>
0 12812 13293 13268 13275 method List.reverse() -> List<T>
0 13303 14082 14045 14051 method List.sorted() -> List<T> where T: ord
0 14092 14986 14932 14945 method List.sorted_by_key<U: ord>(f: (T) -> U) -> List<T>
0 14996 15781 15736 15739 method List.zip<U>(other: List<U>) -> List<(T, U)>
0 15791 16355 16321 16330 method List.enumerate() -> List<(int, T)>
0 16365 17075 17036 17039 method List.map<U>(f: (T) -> U) -> List<U>
0 17085 17925 17875 17883 method List.flat_map<U>(f: (T) -> List<U>) -> List<U>
0 17935 18686 18640 18644 method List.fold<U>(init: U, f: (U, T) -> U) -> U
0 18696 19307 19275 19278 method List.sum() -> T where T: numeric
0 19317 19961 19925 19932 method List.product() -> T where T: numeric
0 19971 20578 20549 20552 method List.min() -> T? where T: ord
0 20588 21195 21166 21169 method List.max() -> T? where T: ord
0 21205 21960 21910 21914 method List.join(sep: string) -> string where T: string
0 21970 22516 22495 22499 method mut List.push(x: T) -> ()
0 22526 23356 23325 23331 method mut List.insert(i: int, x: T) -> ()
0 23366 24099 24074 24080 method mut List.remove(i: int) -> ()
@xini:prelude/collections/map
0 630 3295 3285 3288 type Map
0 3332 3713 3696 3699 method Map.len() -> int
0 3723 4135 4112 4120 method Map.is_empty() -> bool
0 4145 4764 4742 4745 method Map.get(k: K) -> V?
0 4774 5377 5344 5356 method Map.contains_key(k: K) -> bool
0 5387 5850 5828 5832 method Map.keys() -> List<K>
0 5860 6333 6309 6315 method Map.values() -> List<V>
0 6343 6869 6839 6846 method Map.entries() -> List<(K, V)>
0 6879 7610 7567 7572 method Map.merge(other: Map<K, V>) -> Map<K, V>
0 7620 8252 8204 8214 method Map.map_values<U>(f: (V) -> U) -> Map<K, U>
0 8262 8858 8811 8817 method Map.filter(p: (K, V) -> bool) -> Map<K, V>
0 8868 9602 9573 9579 method mut Map.insert(k: K, v: V) -> ()
0 9612 10217 10194 10200 method mut Map.remove(k: K) -> ()
@xini:prelude/config/section
0 578 2880 2872 2879 type Section
0 2909 3693 3666 3670 method Section.keys() -> List<string>
0 3703 4548 4517 4525 method Section.sections() -> List<string>
0 4558 6029 5997 6000 method Section.has(path: string) -> bool
0 6039 7988 7954 7957 method Section.get(path: string) -> Value?
@xini:prelude/config/value
0 410 3353 3158 3163 enum Value
0 410 3353 3174 3178 variant Value.Bool
0 410 3353 3186 3189 variant Value.Int
0 410 3353 3197 3201 variant Value.UInt
0 410 3353 3208 3213 variant Value.Float
0 410 3353 3223 3227 variant Value.Char
0 410 3353 3235 3239 variant Value.Text
0 410 3353 3249 3257 variant Value.Duration
0 410 3353 3269 3273 variant Value.Size
0 410 3353 3289 3293 variant Value.List
0 410 3353 3308 3311 variant Value.Map
0 410 3353 3333 3338 variant Value.Other
@xini:prelude/core/any
1 387 1732 1728 1731 type Any
1 1788 3042 3016 3025 method Any.to_string() -> string
1 3052 3914 3888 3897 method Any.type_name() -> string
@xini:prelude/core/assertions
0 822 1634 1602 1608 fn prelude.assert(cond: bool, msg: string) -> ()
0 1640 2479 2452 2456 fn prelude.fail(msg: string) -> never
0 2485 3140 3124 3128 fn prelude.todo() -> never
0 3146 3962 3939 3950 fn prelude.unreachable() -> never
0 3968 4467 4446 4451 fn prelude.debug<T: data>(x: T) -> ()
@xini:prelude/core/boolean
0 305 2333 2325 2332 type boolean
0 2339 2627 2612 2616 alias bool = boolean
@xini:prelude/core/comparison
0 877 1673 1644 1647 fn prelude.min<T: ord>(a: T, b: T) -> T
0 1679 2467 2438 2441 fn prelude.max<T: ord>(a: T, b: T) -> T
0 2473 3463 3424 3429 fn prelude.clamp<T: ord>(x: T, lo: T, hi: T) -> T
@xini:prelude/core/display
0 479 1615 1589 1598 method displayable.to_string() -> string
@xini:prelude/core/never
0 264 1335 1329 1334 type never
@xini:prelude/numeric/big
0 398 2069 2062 2068 type bigint
0 2075 4078 4070 4077 type decimal
@xini:prelude/numeric/conversion
0 754 1848 1825 1827 method numeric.to<R: cast>() -> R
0 1858 2514 2486 2492 method numeric.try_to<R: cast>() -> R?
0 2524 3447 3410 3423 method numeric.saturating_to<R: integer>() -> R
0 3457 4281 4248 4259 method numeric.rounding_to<R: float>() -> R
@xini:prelude/numeric/float
0 772 2569 2563 2568 type float
0 2575 5622 5615 5621 type double
0 5628 5798 5786 5789 alias f32 = float
0 5804 5978 5965 5968 alias f64 = double
0 6011 6601 6583 6586 method float.abs() -> Self
0 6611 7110 7089 7095 method float.signum() -> Self
0 7120 7727 7707 7712 method float.floor() -> Self
0 7737 8267 8248 8252 method float.ceil() -> Self
0 8277 8895 8875 8880 method float.round() -> Self
0 8905 9551 9526 9536 method float.round_even() -> Self
0 9561 10132 10112 10117 method float.trunc() -> Self
0 10142 10627 10608 10612 method float.sqrt() -> Self
0 10637 11393 11366 11369 method float.pow(e: Self) -> Self
0 11403 11937 11919 11922 method float.exp() -> Self
0 11947 12457 12440 12442 method float.ln() -> Self
0 12467 12957 12938 12942 method float.log2() -> Self
0 12967 13464 13444 13449 method float.log10() -> Self
0 13474 13893 13875 13878 method float.sin() -> Self
0 13903 14326 14308 14311 method float.cos() -> Self
0 14336 14761 14743 14746 method float.tan() -> Self
0 14771 15238 15219 15223 method float.asin() -> Self
0 15248 15712 15693 15697 method float.acos() -> Self
0 15722 16147 16128 16132 method float.atan() -> Self
0 16157 16900 16871 16876 method float.atan2(x: Self) -> Self
0 16910 17502 17481 17487 method float.is_nan() -> bool
0 17512 18166 18142 18151 method float.is_finite() -> bool
0 18176 18668 18642 18653 method float.is_infinite() -> bool
@xini:prelude/numeric/integer
0 1319 2258 2255 2257 type i8
0 2264 3183 3179 3182 type i16
0 3189 5891 5887 5890 type int
0 5897 7739 7734 7738 type long
0 7745 8834 8831 8833 type u8
0 8840 9826 9822 9825 type u16
0 9832 11012 11008 11011 type u32
0 11018 12238 12234 12237 type u64
0 12244 12492 12482 12485 alias i32 = int
0 12498 12750 12739 12742 alias i64 = long
0 12785 13267 13257 13260 const integer: const MIN: Self
0 13277 13754 13744 13747 const integer: const MAX: Self
0 13764 14085 14075 14079 const integer: const BITS: u32
0 14095 14749 14731 14734 method integer.abs() -> Self
0 14759 15274 15253 15259 method integer.signum() -> Self
0 15284 16130 16102 16105 method integer.pow(exp: u32) -> Self
0 16140 17134 17097 17106 method integer.div_floor(other: Self) -> Self
0 17144 18090 18053 18062 method integer.rem_floor(other: Self) -> Self
0 18100 18701 18661 18672 method integer.checked_add(other: Self) -> Self?
0 18711 19363 19323 19334 method integer.checked_sub(other: Self) -> Self?
0 19373 19989 19949 19960 method integer.checked_mul(other: Self) -> Self?
0 19999 20678 20638 20649 method integer.checked_div(other: Self) -> Self?
0 20688 21337 21297 21308 method integer.checked_rem(other: Self) -> Self?
0 21347 21972 21945 21956 method integer.checked_neg() -> Self?
0 21982 22652 22615 22626 method integer.checked_pow(exp: u32) -> Self?
0 22662 23647 23612 23623 method integer.checked_shl(n: u32) -> Self?
0 23657 24559 24524 24535 method integer.checked_shr(n: u32) -> Self?
0 24569 25093 25069 25079 method integer.count_ones() -> u32
0 25103 25574 25549 25560 method integer.count_zeros() -> u32
0 25584 26168 26141 26154 method integer.leading_zeros() -> u32
0 26178 26712 26684 26698 method integer.trailing_zeros() -> u32
0 26722 27350 27316 27327 method integer.rotate_left(n: u32) -> Self
0 27360 27992 27957 27969 method integer.rotate_right(n: u32) -> Self
0 28002 28628 28603 28613 method integer.swap_bytes() -> Self
0 28638 29638 29594 29609 method integer.to_string_radix(radix: int) -> string
0 29648 30451 30416 30427 method integer.wrapping_to<R: integer>() -> R
@xini:prelude/outcome/option
0 504 3333 3306 3312 enum Option
0 504 3333 3318 3322 variant Option.Some
0 504 3333 3327 3331 variant Option.None
0 3360 3779 3757 3764 method Option.is_some() -> bool
0 3789 4211 4189 4196 method Option.is_none() -> bool
0 4221 4836 4802 4805 method Option.map<U>(f: (T) -> U) -> U?
0 4846 5550 5510 5518 method Option.and_then<U>(f: (T) -> U?) -> U?
0 5560 6144 6117 6126 method Option.unwrap_or(d: T) -> T
0 6154 6757 6720 6725 method Option.ok_or<U>(e: U) -> Result<T, U>
0 6767 7348 7330 7336 method Option.unwrap() -> T
0 7358 8017 7986 7992 method Option.expect(msg: string) -> T
@xini:prelude/outcome/result
0 479 2935 2905 2911 enum Result
0 479 2935 2920 2922 variant Result.Ok
0 479 2935 2927 2930 variant Result.Err
0 2975 3389 3369 3374 method Result.is_ok() -> bool
0 3399 3812 3791 3797 method Result.is_err() -> bool
0 3822 4455 4411 4414 method Result.map<U>(f: (T) -> U) -> Result<U, E>
0 4465 5103 5055 5062 method Result.map_err<U>(f: (E) -> U) -> Result<T, U>
0 5113 5774 5714 5722 method Result.and_then<U>(f: (T) -> Result<U, E>) -> Result<U, E>
0 5784 6372 6345 6354 method Result.unwrap_or(d: T) -> T
0 6382 6839 6824 6826 method Result.ok() -> T?
0 6849 7491 7473 7479 method Result.unwrap() -> T
0 7501 8211 8180 8186 method Result.expect(msg: string) -> T
@xini:prelude/quantity/duration
0 424 3101 3092 3100 type duration
0 3131 3393 3382 3386 const duration: const ZERO: Self
0 3403 3850 3840 3843 const duration: const MIN: Self
0 3860 4399 4389 4392 const duration: const MAX: Self
0 4409 4956 4933 4941 method duration.as_nanos() -> long
0 4966 5542 5518 5527 method duration.as_millis() -> long
0 5552 6266 6241 6251 method duration.as_seconds() -> long
@xini:prelude/quantity/quantity
0 1684 1981 1970 1974 quantity quantity.ZERO
0 1991 2497 2487 2490 quantity quantity.MIN
0 2507 2988 2978 2981 quantity quantity.MAX
0 2998 3667 3644 3649 quantity quantity.count
@xini:prelude/quantity/size
0 259 2904 2899 2903 type size
0 2930 3175 3164 3168 const size: const ZERO: Self
0 3185 3459 3449 3452 const size: const MIN: Self
0 3469 4004 3994 3997 const size: const MAX: Self
0 4014 4621 4598 4606 method size.as_bytes() -> long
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
0 400 2285 2280 2284 type char
0 2311 2859 2831 2844 method char.is_alphabetic() -> bool
0 2869 3380 3357 3365 method char.is_digit() -> bool
0 3390 3929 3899 3914 method char.is_alphanumeric() -> bool
0 3939 4410 4382 4395 method char.is_whitespace() -> bool
0 4420 4889 4866 4874 method char.is_ascii() -> bool
0 4899 5466 5443 5451 method char.to_upper() -> char
0 5476 5887 5864 5872 method char.to_lower() -> char
0 5897 6328 6306 6308 method char.to<R: u32>() -> R
0 6338 6827 6800 6806 method char.try_to<R: u32>() -> R?
@xini:prelude/text/path
0 335 1654 1649 1653 type path
@xini:prelude/text/string
0 698 3515 3508 3514 type string
0 3543 4165 4148 4151 method string.len() -> int
0 4175 4690 4667 4675 method string.is_empty() -> bool
0 4700 5370 5339 5346 method string.char_at(i: int) -> char?
0 5380 5868 5842 5847 method string.chars() -> List<char>
0 5878 6769 6721 6730 method string.substring(start: int, end: int) -> string
0 6779 7423 7389 7397 method string.contains(s: string) -> bool
0 7433 7990 7953 7964 method string.starts_with(s: string) -> bool
0 8000 8547 8512 8521 method string.ends_with(s: string) -> bool
0 8557 9191 9161 9165 method string.find(s: string) -> int?
0 9201 10178 10134 10146 method string.matches_glob(pattern: string) -> bool
0 10188 11086 11036 11043 method string.replace(from: string, to: string) -> string
0 11096 11733 11712 11716 method string.trim() -> string
0 11743 12290 12263 12273 method string.trim_start() -> string
0 12300 12839 12814 12822 method string.trim_end() -> string
0 12849 13441 13416 13424 method string.to_upper() -> string
0 13451 13971 13946 13954 method string.to_lower() -> string
0 13981 14532 14501 14507 method string.repeat(n: int) -> string
0 14542 15263 15217 15226 method string.pad_start(n: int, fill: char) -> string
0 15273 15985 15941 15948 method string.pad_end(n: int, fill: char) -> string
0 15995 16948 16907 16912 method string.split(sep: string) -> List<string>
0 16958 17638 17610 17615 method string.lines() -> List<string>
0 17648 18579 18533 18538 method string.parse<R: parsable>() -> Result<R, string>
@xini:prelude/text/uri
0 303 1540 1536 1539 type uri
@xini:random/numbers
0 135 632 612 621 capability random::next_long() -> long
0 638 1489 1461 1469 capability random::next_int(bound: int) -> int
0 1495 2051 2027 2038 capability random::next_double() -> double
""";
    }

    // @formatter:on
}
