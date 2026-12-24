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
@xini:clock
0 832 1869 1845 1848 capability clock::now() -> offsetdatetime
0 1875 2651 2629 2640 capability clock::unix_millis() -> long
@xini:env
0 792 1751 1722 1725 capability env::get(name: string) -> string?
@xini:prelude/collections/list
0 510 784 776 780 type List
0 816 1245 1228 1231 method List.len() -> int
0 1255 1687 1664 1672 method List.is_empty() -> bool
0 1697 2453 2429 2432 method List.get(i: int) -> T?
0 2463 2929 2911 2916 method List.first() -> T?
0 2939 3403 3386 3390 method List.last() -> T?
0 3413 4090 4046 4054 method List.contains(x: T) -> bool where T: equal
0 4100 4810 4766 4774 method List.index_of(x: T) -> int? where T: equal
0 4820 5543 5508 5512 method List.find(p: (T) -> bool) -> T?
0 5553 6210 6174 6177 method List.any(p: (T) -> bool) -> bool
0 6220 6871 6835 6838 method List.all(p: (T) -> bool) -> bool
0 6881 7485 7443 7449 method List.filter(p: (T) -> bool) -> List<T>
0 7495 8147 8117 8121 method List.take(n: int) -> List<T>
0 8157 8840 8810 8814 method List.skip(n: int) -> List<T>
0 8850 9656 9611 9616 method List.slice(start: int, end: int) -> List<T>
0 9666 10291 10251 10257 method List.concat(other: List<T>) -> List<T>
0 10301 10782 10757 10764 method List.reverse() -> List<T>
0 10792 11571 11534 11540 method List.sorted() -> List<T> where T: ord
0 11581 12475 12421 12434 method List.sorted_by_key<U: ord>(f: (T) -> U) -> List<T>
0 12485 13270 13225 13228 method List.zip<U>(other: List<U>) -> List<(T, U)>
0 13280 13844 13810 13819 method List.enumerate() -> List<(int, T)>
0 13854 14464 14425 14428 method List.map<U>(f: (T) -> U) -> List<U>
0 14474 15191 15141 15149 method List.flat_map<U>(f: (T) -> List<U>) -> List<U>
0 15201 15952 15906 15910 method List.fold<U>(init: U, f: (U, T) -> U) -> U
0 15962 16573 16541 16544 method List.sum() -> T where T: numeric
0 16583 17227 17191 17198 method List.product() -> T where T: numeric
0 17237 17844 17815 17818 method List.min() -> T? where T: ord
0 17854 18461 18432 18435 method List.max() -> T? where T: ord
0 18471 19100 19050 19054 method List.join(sep: string) -> string where T: string
0 19110 19656 19635 19639 method mut List.push(x: T) -> ()
0 19666 20496 20465 20471 method mut List.insert(i: int, x: T) -> ()
0 20506 21239 21214 21220 method mut List.remove(i: int) -> ()
@xini:prelude/collections/map
0 354 973 963 966 type Map
0 1010 1391 1374 1377 method Map.len() -> int
0 1401 1813 1790 1798 method Map.is_empty() -> bool
0 1823 2442 2420 2423 method Map.get(k: K) -> V?
0 2452 2945 2912 2924 method Map.contains_key(k: K) -> bool
0 2955 3418 3396 3400 method Map.keys() -> List<K>
0 3428 3901 3877 3883 method Map.values() -> List<V>
0 3911 4437 4407 4414 method Map.entries() -> List<(K, V)>
0 4447 5145 5102 5107 method Map.merge(other: Map<K, V>) -> Map<K, V>
0 5155 5787 5739 5749 method Map.map_values<U>(f: (V) -> U) -> Map<K, U>
0 5797 6393 6346 6352 method Map.filter(p: (K, V) -> bool) -> Map<K, V>
0 6403 7091 7062 7068 method mut Map.insert(k: K, v: V) -> ()
0 7101 7706 7683 7689 method mut Map.remove(k: K) -> ()
@xini:prelude/config/section
0 578 2880 2872 2879 type Section
0 2909 3693 3666 3670 method Section.keys() -> List<string>
0 3703 4548 4517 4525 method Section.sections() -> List<string>
0 4558 5619 5587 5590 method Section.has(path: string) -> bool
0 5629 7441 7407 7410 method Section.get(path: string) -> Value?
@xini:prelude/config/value
0 410 3273 3078 3083 enum Value
0 410 3273 3094 3098 variant Value.Bool
0 410 3273 3106 3109 variant Value.Int
0 410 3273 3117 3121 variant Value.UInt
0 410 3273 3128 3133 variant Value.Float
0 410 3273 3143 3147 variant Value.Char
0 410 3273 3155 3159 variant Value.Text
0 410 3273 3169 3177 variant Value.Duration
0 410 3273 3189 3193 variant Value.Size
0 410 3273 3209 3213 variant Value.List
0 410 3273 3228 3231 variant Value.Map
0 410 3273 3253 3258 variant Value.Other
@xini:prelude/core/any
1 314 1073 1069 1072 type Any
1 1129 2052 2026 2035 method Any.to_string() -> string
1 2062 2730 2704 2713 method Any.type_name() -> string
@xini:prelude/core/assertions
0 248 860 828 834 fn prelude.assert(cond: bool, msg: string) -> ()
0 866 1323 1296 1300 fn prelude.fail(msg: string) -> never
0 1329 1770 1754 1758 fn prelude.todo() -> never
0 1776 2263 2240 2251 fn prelude.unreachable() -> never
0 2269 2768 2747 2752 fn prelude.debug<T: data>(x: T) -> ()
@xini:prelude/core/boolean
0 262 519 511 518 type boolean
0 525 617 602 606 alias bool = boolean
@xini:prelude/core/comparison
0 438 1040 1011 1014 fn prelude.min<T: ord>(a: T, b: T) -> T
0 1046 1645 1616 1619 fn prelude.max<T: ord>(a: T, b: T) -> T
0 1651 2395 2356 2361 fn prelude.clamp<T: ord>(x: T, lo: T, hi: T) -> T
@xini:prelude/core/display
0 330 1129 1103 1112 method displayable.to_string() -> string
@xini:prelude/core/never
0 257 646 640 645 type never
@xini:prelude/numeric/big
0 221 584 577 583 type bigint
0 590 1043 1035 1042 type decimal
@xini:prelude/numeric/conversion
0 247 955 932 934 method numeric.to<R: cast>() -> R
0 965 1468 1440 1446 method numeric.try_to<R: cast>() -> R?
0 1478 2067 2030 2043 method numeric.saturating_to<R: integer>() -> R
0 2077 2706 2673 2684 method numeric.rounding_to<R: float>() -> R
@xini:prelude/numeric/float
0 299 556 550 555 type float
0 562 856 849 855 type double
0 862 949 937 940 alias f32 = float
0 955 1044 1031 1034 alias f64 = double
0 1077 1471 1453 1456 method float.abs() -> Self
0 1481 1980 1959 1965 method float.signum() -> Self
0 1990 2410 2390 2395 method float.floor() -> Self
0 2420 2835 2816 2820 method float.ceil() -> Self
0 2845 3276 3256 3261 method float.round() -> Self
0 3286 3728 3703 3713 method float.round_even() -> Self
0 3738 4137 4117 4122 method float.trunc() -> Self
0 4147 4559 4540 4544 method float.sqrt() -> Self
0 4569 5139 5112 5115 method float.pow(e: Self) -> Self
0 5149 5586 5568 5571 method float.exp() -> Self
0 5596 6078 6061 6063 method float.ln() -> Self
0 6088 6578 6559 6563 method float.log2() -> Self
0 6588 7085 7065 7070 method float.log10() -> Self
0 7095 7514 7496 7499 method float.sin() -> Self
0 7524 7947 7929 7932 method float.cos() -> Self
0 7957 8382 8364 8367 method float.tan() -> Self
0 8392 8859 8840 8844 method float.asin() -> Self
0 8869 9333 9314 9318 method float.acos() -> Self
0 9343 9768 9749 9753 method float.atan() -> Self
0 9778 10392 10363 10368 method float.atan2(x: Self) -> Self
0 10402 10960 10939 10945 method float.is_nan() -> bool
0 10970 11428 11404 11413 method float.is_finite() -> bool
0 11438 11883 11857 11868 method float.is_infinite() -> bool
@xini:prelude/numeric/integer
0 754 1051 1048 1050 type i8
0 1057 1362 1358 1361 type i16
0 1368 1687 1683 1686 type int
0 1693 2039 2034 2038 type long
0 2045 2339 2336 2338 type u8
0 2345 2644 2640 2643 type u16
0 2650 2956 2952 2955 type u32
0 2962 3281 3277 3280 type u64
0 3287 3370 3360 3363 alias i32 = int
0 3376 3461 3450 3453 alias i64 = long
0 3496 3752 3742 3745 const integer: const MIN: Self
0 3762 4011 4001 4004 const integer: const MAX: Self
0 4021 4269 4259 4263 const integer: const BITS: u32
0 4279 4776 4758 4761 method integer.abs() -> Self
0 4786 5226 5205 5211 method integer.signum() -> Self
0 5236 5882 5854 5857 method integer.pow(exp: u32) -> Self
0 5892 6584 6547 6556 method integer.div_floor(other: Self) -> Self
0 6594 7264 7227 7236 method integer.rem_floor(other: Self) -> Self
0 7274 7787 7747 7758 method integer.checked_add(other: Self) -> Self?
0 7797 8326 8286 8297 method integer.checked_sub(other: Self) -> Self?
0 8336 8864 8824 8835 method integer.checked_mul(other: Self) -> Self?
0 8874 9452 9412 9423 method integer.checked_div(other: Self) -> Self?
0 9462 9994 9954 9965 method integer.checked_rem(other: Self) -> Self?
0 10004 10553 10526 10537 method integer.checked_neg() -> Self?
0 10563 11127 11090 11101 method integer.checked_pow(exp: u32) -> Self?
0 11137 12122 12087 12098 method integer.checked_shl(n: u32) -> Self?
0 12132 12769 12734 12745 method integer.checked_shr(n: u32) -> Self?
0 12779 13194 13170 13180 method integer.count_ones() -> u32
0 13204 13638 13613 13624 method integer.count_zeros() -> u32
0 13648 14180 14153 14166 method integer.leading_zeros() -> u32
0 14190 14724 14696 14710 method integer.trailing_zeros() -> u32
0 14734 15323 15289 15300 method integer.rotate_left(n: u32) -> Self
0 15333 15927 15892 15904 method integer.rotate_right(n: u32) -> Self
0 15937 16381 16356 16366 method integer.swap_bytes() -> Self
0 16391 17051 17007 17022 method integer.to_string_radix(radix: int) -> string
0 17061 17648 17613 17624 method integer.wrapping_to<R: integer>() -> R
@xini:prelude/outcome/option
0 325 797 770 776 enum Option
0 325 797 782 786 variant Option.Some
0 325 797 791 795 variant Option.None
0 824 1243 1221 1228 method Option.is_some() -> bool
0 1253 1675 1653 1660 method Option.is_none() -> bool
0 1685 2300 2266 2269 method Option.map<U>(f: (T) -> U) -> U?
0 2310 3014 2974 2982 method Option.and_then<U>(f: (T) -> U?) -> U?
0 3024 3555 3528 3537 method Option.unwrap_or(d: T) -> T
0 3565 4168 4131 4136 method Option.ok_or<U>(e: U) -> Result<T, U>
0 4178 4759 4741 4747 method Option.unwrap() -> T
0 4769 5428 5397 5403 method Option.expect(msg: string) -> T
@xini:prelude/outcome/result
0 336 696 666 672 enum Result
0 336 696 681 683 variant Result.Ok
0 336 696 688 691 variant Result.Err
0 736 1150 1130 1135 method Result.is_ok() -> bool
0 1160 1573 1552 1558 method Result.is_err() -> bool
0 1583 2216 2172 2175 method Result.map<U>(f: (T) -> U) -> Result<U, E>
0 2226 2864 2816 2823 method Result.map_err<U>(f: (E) -> U) -> Result<T, U>
0 2874 3535 3475 3483 method Result.and_then<U>(f: (T) -> Result<U, E>) -> Result<U, E>
0 3545 4080 4053 4062 method Result.unwrap_or(d: T) -> T
0 4090 4547 4532 4534 method Result.ok() -> T?
0 4557 5199 5181 5187 method Result.unwrap() -> T
0 5209 5919 5888 5894 method Result.expect(msg: string) -> T
@xini:prelude/quantity/duration
0 424 2950 2941 2949 type duration
0 2980 3242 3231 3235 const duration: const ZERO: Self
0 3252 3699 3689 3692 const duration: const MIN: Self
0 3709 4248 4238 4241 const duration: const MAX: Self
0 4258 4805 4782 4790 method duration.as_nanos() -> long
0 4815 5391 5367 5376 method duration.as_millis() -> long
0 5401 6115 6090 6100 method duration.as_seconds() -> long
@xini:prelude/quantity/quantity
0 1600 1897 1886 1890 quantity quantity.ZERO
0 1907 2401 2391 2394 quantity quantity.MIN
0 2411 2868 2858 2861 quantity quantity.MAX
0 2878 3547 3524 3529 quantity quantity.count
@xini:prelude/quantity/size
0 259 2788 2783 2787 type size
0 2814 3059 3048 3052 const size: const ZERO: Self
0 3069 3343 3333 3336 const size: const MIN: Self
0 3353 3888 3878 3881 const size: const MAX: Self
0 3898 4505 4482 4490 method size.as_bytes() -> long
@xini:prelude/temporal/date
0 303 2063 2058 2062 type date
0 2089 2461 2443 2447 method date.year() -> int
0 2471 2863 2844 2849 method date.month() -> int
0 2873 3359 3342 3345 method date.day() -> int
@xini:prelude/temporal/datetime
0 278 2003 1994 2002 type datetime
0 2033 2420 2402 2406 method datetime.year() -> int
0 2430 2837 2818 2823 method datetime.month() -> int
0 2847 3272 3255 3258 method datetime.day() -> int
0 3282 3684 3666 3670 method datetime.hour() -> int
0 3694 4105 4085 4091 method datetime.minute() -> int
0 4115 4526 4506 4512 method datetime.second() -> int
0 4536 5077 5053 5063 method datetime.nanosecond() -> int
@xini:prelude/temporal/offsetdatetime
0 397 2795 2780 2794 type offsetdatetime
0 2831 3230 3212 3216 method offsetdatetime.year() -> int
0 3240 3659 3640 3645 method offsetdatetime.month() -> int
0 3669 4106 4089 4092 method offsetdatetime.day() -> int
0 4116 4530 4512 4516 method offsetdatetime.hour() -> int
0 4540 4963 4943 4949 method offsetdatetime.minute() -> int
0 4973 5396 5376 5382 method offsetdatetime.second() -> int
0 5406 5959 5935 5945 method offsetdatetime.nanosecond() -> int
0 5969 6667 6639 6653 method offsetdatetime.offset_seconds() -> int
@xini:prelude/temporal/period
0 340 2289 2282 2288 type period
0 2317 2768 2749 2754 method period.years() -> int
0 2778 3237 3217 3223 method period.months() -> int
0 3247 3694 3676 3680 method period.days() -> int
@xini:prelude/temporal/time
0 311 1875 1870 1874 type time
0 1901 2288 2270 2274 method time.hour() -> int
0 2298 2694 2674 2680 method time.minute() -> int
0 2704 3186 3166 3172 method time.second() -> int
0 3196 3882 3858 3868 method time.nanosecond() -> int
@xini:prelude/text/char
0 233 692 687 691 type char
0 718 1266 1238 1251 method char.is_alphabetic() -> bool
0 1276 1787 1764 1772 method char.is_digit() -> bool
0 1797 2336 2306 2321 method char.is_alphanumeric() -> bool
0 2346 2817 2789 2802 method char.is_whitespace() -> bool
0 2827 3296 3273 3281 method char.is_ascii() -> bool
0 3306 3873 3850 3858 method char.to_upper() -> char
0 3883 4294 4271 4279 method char.to_lower() -> char
0 4304 4735 4713 4715 method char.to<R: u32>() -> R
0 4745 5234 5207 5213 method char.try_to<R: u32>() -> R?
@xini:prelude/text/path
0 247 661 656 660 type path
@xini:prelude/text/string
0 364 667 660 666 type string
0 695 1279 1262 1265 method string.len() -> int
0 1289 1697 1674 1682 method string.is_empty() -> bool
0 1707 2287 2256 2263 method string.char_at(i: int) -> char?
0 2297 2785 2759 2764 method string.chars() -> List<char>
0 2795 3582 3534 3543 method string.substring(start: int, end: int) -> string
0 3592 4125 4091 4099 method string.contains(s: string) -> bool
0 4135 4692 4655 4666 method string.starts_with(s: string) -> bool
0 4702 5249 5214 5223 method string.ends_with(s: string) -> bool
0 5259 5893 5863 5867 method string.find(s: string) -> int?
0 5903 6880 6836 6848 method string.matches_glob(pattern: string) -> bool
0 6890 7694 7644 7651 method string.replace(from: string, to: string) -> string
0 7704 8341 8320 8324 method string.trim() -> string
0 8351 8898 8871 8881 method string.trim_start() -> string
0 8908 9447 9422 9430 method string.trim_end() -> string
0 9457 10049 10024 10032 method string.to_upper() -> string
0 10059 10579 10554 10562 method string.to_lower() -> string
0 10589 11140 11109 11115 method string.repeat(n: int) -> string
0 11150 11821 11775 11784 method string.pad_start(n: int, fill: char) -> string
0 11831 12493 12449 12456 method string.pad_end(n: int, fill: char) -> string
0 12503 13331 13290 13295 method string.split(sep: string) -> List<string>
0 13341 14021 13993 13998 method string.lines() -> List<string>
0 14031 14962 14916 14921 method string.parse<R: parsable>() -> Result<R, string>
@xini:prelude/text/uri
0 206 780 776 779 type uri
@xini:random
0 1034 1531 1511 1520 capability random::next_long() -> long
0 1537 2372 2344 2352 capability random::next_int(bound: int) -> int
0 2378 2934 2910 2921 capability random::next_double() -> double
""";
    }

    // @formatter:on
}
