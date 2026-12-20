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
0 237 674 650 653 capability clock::now() -> offsetdatetime
0 680 1112 1090 1101 capability clock::unix_millis() -> long
@xini:env
0 237 804 775 778 capability env::get(name: string) -> string?
@xini:prelude/collections/list
0 398 672 664 668 type List
0 704 1133 1116 1119 method List.len() -> int
0 1143 1575 1552 1560 method List.is_empty() -> bool
0 1585 2341 2317 2320 method List.get(i: int) -> T?
0 2351 2817 2799 2804 method List.first() -> T?
0 2827 3291 3274 3278 method List.last() -> T?
0 3301 3978 3934 3942 method List.contains(x: T) -> bool where T: equal
0 3988 4698 4654 4662 method List.index_of(x: T) -> int? where T: equal
0 4708 5431 5396 5400 method List.find(p: (T) -> bool) -> T?
0 5441 6098 6062 6065 method List.any(p: (T) -> bool) -> bool
0 6108 6759 6723 6726 method List.all(p: (T) -> bool) -> bool
0 6769 7373 7331 7337 method List.filter(p: (T) -> bool) -> List<T>
0 7383 8035 8005 8009 method List.take(n: int) -> List<T>
0 8045 8728 8698 8702 method List.skip(n: int) -> List<T>
0 8738 9544 9499 9504 method List.slice(start: int, end: int) -> List<T>
0 9554 10179 10139 10145 method List.concat(other: List<T>) -> List<T>
0 10189 10670 10645 10652 method List.reverse() -> List<T>
0 10680 11459 11422 11428 method List.sorted() -> List<T> where T: ord
0 11469 12363 12309 12322 method List.sorted_by_key<U: ord>(f: (T) -> U) -> List<T>
0 12373 13158 13113 13116 method List.zip<U>(other: List<U>) -> List<(T, U)>
0 13168 13732 13698 13707 method List.enumerate() -> List<(int, T)>
0 13742 14352 14313 14316 method List.map<U>(f: (T) -> U) -> List<U>
0 14362 15079 15029 15037 method List.flat_map<U>(f: (T) -> List<U>) -> List<U>
0 15089 15840 15794 15798 method List.fold<U>(init: U, f: (U, T) -> U) -> U
0 15850 16461 16429 16432 method List.sum() -> T where T: numeric
0 16471 17115 17079 17086 method List.product() -> T where T: numeric
0 17125 17732 17703 17706 method List.min() -> T? where T: ord
0 17742 18349 18320 18323 method List.max() -> T? where T: ord
0 18359 18988 18938 18942 method List.join(sep: string) -> string where T: string
0 18998 19544 19523 19527 method mut List.push(x: T) -> ()
0 19554 20384 20353 20359 method mut List.insert(i: int, x: T) -> ()
0 20394 21127 21102 21108 method mut List.remove(i: int) -> ()
@xini:prelude/collections/map
0 263 882 872 875 type Map
0 919 1300 1283 1286 method Map.len() -> int
0 1310 1722 1699 1707 method Map.is_empty() -> bool
0 1732 2351 2329 2332 method Map.get(k: K) -> V?
0 2361 2854 2821 2833 method Map.contains_key(k: K) -> bool
0 2864 3327 3305 3309 method Map.keys() -> List<K>
0 3337 3810 3786 3792 method Map.values() -> List<V>
0 3820 4346 4316 4323 method Map.entries() -> List<(K, V)>
0 4356 5054 5011 5016 method Map.merge(other: Map<K, V>) -> Map<K, V>
0 5064 5696 5648 5658 method Map.map_values<U>(f: (V) -> U) -> Map<K, U>
0 5706 6302 6255 6261 method Map.filter(p: (K, V) -> bool) -> Map<K, V>
0 6312 7000 6971 6977 method mut Map.insert(k: K, v: V) -> ()
0 7010 7615 7592 7598 method mut Map.remove(k: K) -> ()
@xini:prelude/config/section
0 399 691 683 690 type Section
0 720 1351 1324 1328 method Section.keys() -> List<string>
0 1361 1865 1834 1842 method Section.sections() -> List<string>
0 1875 2643 2611 2614 method Section.has(path: string) -> bool
0 2653 3991 3957 3960 method Section.get(path: string) -> Value?
@xini:prelude/config/value
0 365 1101 906 911 enum Value
0 365 1101 922 926 variant Value.Bool
0 365 1101 934 937 variant Value.Int
0 365 1101 945 949 variant Value.UInt
0 365 1101 956 961 variant Value.Float
0 365 1101 971 975 variant Value.Char
0 365 1101 983 987 variant Value.Text
0 365 1101 997 1005 variant Value.Duration
0 365 1101 1017 1021 variant Value.Size
0 365 1101 1037 1041 variant Value.List
0 365 1101 1056 1059 variant Value.Map
0 365 1101 1081 1086 variant Value.Other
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
0 334 627 624 626 type i8
0 633 934 930 933 type i16
0 940 1255 1251 1254 type int
0 1261 1603 1598 1602 type long
0 1609 1899 1896 1898 type u8
0 1905 2200 2196 2199 type u16
0 2206 2508 2504 2507 type u32
0 2514 2829 2825 2828 type u64
0 2835 2918 2908 2911 alias i32 = int
0 2924 3009 2998 3001 alias i64 = long
0 3044 3300 3290 3293 const integer: const MIN: Self
0 3310 3559 3549 3552 const integer: const MAX: Self
0 3569 3817 3807 3811 const integer: const BITS: u32
0 3827 4324 4306 4309 method integer.abs() -> Self
0 4334 4774 4753 4759 method integer.signum() -> Self
0 4784 5430 5402 5405 method integer.pow(exp: u32) -> Self
0 5440 6132 6095 6104 method integer.div_floor(other: Self) -> Self
0 6142 6812 6775 6784 method integer.rem_floor(other: Self) -> Self
0 6822 7335 7295 7306 method integer.checked_add(other: Self) -> Self?
0 7345 7874 7834 7845 method integer.checked_sub(other: Self) -> Self?
0 7884 8412 8372 8383 method integer.checked_mul(other: Self) -> Self?
0 8422 9000 8960 8971 method integer.checked_div(other: Self) -> Self?
0 9010 9542 9502 9513 method integer.checked_rem(other: Self) -> Self?
0 9552 10101 10074 10085 method integer.checked_neg() -> Self?
0 10111 10675 10638 10649 method integer.checked_pow(exp: u32) -> Self?
0 10685 11326 11291 11302 method integer.checked_shl(n: u32) -> Self?
0 11336 11973 11938 11949 method integer.checked_shr(n: u32) -> Self?
0 11983 12398 12374 12384 method integer.count_ones() -> u32
0 12408 12842 12817 12828 method integer.count_zeros() -> u32
0 12852 13384 13357 13370 method integer.leading_zeros() -> u32
0 13394 13928 13900 13914 method integer.trailing_zeros() -> u32
0 13938 14527 14493 14504 method integer.rotate_left(n: u32) -> Self
0 14537 15131 15096 15108 method integer.rotate_right(n: u32) -> Self
0 15141 15585 15560 15570 method integer.swap_bytes() -> Self
0 15595 16255 16211 16226 method integer.to_string_radix(radix: int) -> string
0 16265 16852 16817 16828 method integer.wrapping_to<R: integer>() -> R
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
0 334 868 859 867 type duration
0 898 1160 1149 1153 const duration: const ZERO: Self
0 1170 1455 1445 1448 const duration: const MIN: Self
0 1465 1731 1721 1724 const duration: const MAX: Self
0 1741 2154 2131 2139 method duration.as_nanos() -> long
0 2164 2636 2612 2621 method duration.as_millis() -> long
0 2646 3110 3085 3095 method duration.as_seconds() -> long
@xini:prelude/quantity/quantity
0 401 698 687 691 quantity quantity.ZERO
0 708 1049 1039 1042 quantity quantity.MIN
0 1059 1392 1382 1385 quantity quantity.MAX
0 1402 1869 1846 1851 quantity quantity.count
@xini:prelude/quantity/size
0 278 877 872 876 type size
0 903 1148 1137 1141 const size: const ZERO: Self
0 1158 1432 1422 1425 const size: const MIN: Self
0 1442 1718 1708 1711 const size: const MAX: Self
0 1728 2124 2101 2109 method size.as_bytes() -> long
@xini:prelude/temporal/date
0 267 748 743 747 type date
0 774 1146 1128 1132 method date.year() -> int
0 1156 1548 1529 1534 method date.month() -> int
0 1558 1968 1951 1954 method date.day() -> int
@xini:prelude/temporal/datetime
0 255 785 776 784 type datetime
0 815 1202 1184 1188 method datetime.year() -> int
0 1212 1619 1600 1605 method datetime.month() -> int
0 1629 2054 2037 2040 method datetime.day() -> int
0 2064 2466 2448 2452 method datetime.hour() -> int
0 2476 2887 2867 2873 method datetime.minute() -> int
0 2897 3308 3288 3294 method datetime.second() -> int
0 3318 3805 3781 3791 method datetime.nanosecond() -> int
@xini:prelude/temporal/offsetdatetime
0 293 1133 1118 1132 type offsetdatetime
0 1169 1568 1550 1554 method offsetdatetime.year() -> int
0 1578 1997 1978 1983 method offsetdatetime.month() -> int
0 2007 2444 2427 2430 method offsetdatetime.day() -> int
0 2454 2868 2850 2854 method offsetdatetime.hour() -> int
0 2878 3301 3281 3287 method offsetdatetime.minute() -> int
0 3311 3734 3714 3720 method offsetdatetime.second() -> int
0 3744 4243 4219 4229 method offsetdatetime.nanosecond() -> int
0 4253 4741 4713 4727 method offsetdatetime.offset_seconds() -> int
@xini:prelude/temporal/period
0 319 881 874 880 type period
0 909 1360 1341 1346 method period.years() -> int
0 1370 1829 1809 1815 method period.months() -> int
0 1839 2286 2268 2272 method period.days() -> int
@xini:prelude/temporal/time
0 262 759 754 758 type time
0 785 1172 1154 1158 method time.hour() -> int
0 1182 1578 1558 1564 method time.minute() -> int
0 1588 1984 1964 1970 method time.second() -> int
0 1994 2466 2442 2452 method time.nanosecond() -> int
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
0 349 675 655 664 capability random::next_long() -> long
0 681 1136 1108 1116 capability random::next_int(bound: int) -> int
0 1142 1489 1465 1476 capability random::next_double() -> double
""";
    }

    // @formatter:on
}
