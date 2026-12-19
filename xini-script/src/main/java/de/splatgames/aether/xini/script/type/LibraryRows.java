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
0 207 644 620 623 capability clock::now() -> offsetdatetime
0 650 1082 1060 1071 capability clock::unix_millis() -> long
@xini:env
0 207 774 745 748 capability env::get(name: string) -> string?
@xini:prelude/collections/list
0 368 642 634 638 type List
0 674 1103 1086 1089 method List.len() -> int
0 1113 1545 1522 1530 method List.is_empty() -> bool
0 1555 2311 2287 2290 method List.get(i: int) -> T?
0 2321 2787 2769 2774 method List.first() -> T?
0 2797 3261 3244 3248 method List.last() -> T?
0 3271 3948 3904 3912 method List.contains(x: T) -> bool where T: equal
0 3958 4668 4624 4632 method List.index_of(x: T) -> int? where T: equal
0 4678 5401 5366 5370 method List.find(p: (T) -> bool) -> T?
0 5411 6068 6032 6035 method List.any(p: (T) -> bool) -> bool
0 6078 6729 6693 6696 method List.all(p: (T) -> bool) -> bool
0 6739 7343 7301 7307 method List.filter(p: (T) -> bool) -> List<T>
0 7353 8005 7975 7979 method List.take(n: int) -> List<T>
0 8015 8698 8668 8672 method List.skip(n: int) -> List<T>
0 8708 9514 9469 9474 method List.slice(start: int, end: int) -> List<T>
0 9524 10149 10109 10115 method List.concat(other: List<T>) -> List<T>
0 10159 10640 10615 10622 method List.reverse() -> List<T>
0 10650 11429 11392 11398 method List.sorted() -> List<T> where T: ord
0 11439 12333 12279 12292 method List.sorted_by_key<U: ord>(f: (T) -> U) -> List<T>
0 12343 13128 13083 13086 method List.zip<U>(other: List<U>) -> List<(T, U)>
0 13138 13702 13668 13677 method List.enumerate() -> List<(int, T)>
0 13712 14322 14283 14286 method List.map<U>(f: (T) -> U) -> List<U>
0 14332 15049 14999 15007 method List.flat_map<U>(f: (T) -> List<U>) -> List<U>
0 15059 15810 15764 15768 method List.fold<U>(init: U, f: (U, T) -> U) -> U
0 15820 16431 16399 16402 method List.sum() -> T where T: numeric
0 16441 17085 17049 17056 method List.product() -> T where T: numeric
0 17095 17702 17673 17676 method List.min() -> T? where T: ord
0 17712 18319 18290 18293 method List.max() -> T? where T: ord
0 18329 18958 18908 18912 method List.join(sep: string) -> string where T: string
0 18968 19514 19493 19497 method mut List.push(x: T) -> ()
0 19524 20354 20323 20329 method mut List.insert(i: int, x: T) -> ()
0 20364 21097 21072 21078 method mut List.remove(i: int) -> ()
@xini:prelude/collections/map
0 75 694 684 687 type Map
0 731 1112 1095 1098 method Map.len() -> int
0 1122 1534 1511 1519 method Map.is_empty() -> bool
0 1544 2163 2141 2144 method Map.get(k: K) -> V?
0 2173 2666 2633 2645 method Map.contains_key(k: K) -> bool
0 2676 3139 3117 3121 method Map.keys() -> List<K>
0 3149 3622 3598 3604 method Map.values() -> List<V>
0 3632 4158 4128 4135 method Map.entries() -> List<(K, V)>
0 4168 4866 4823 4828 method Map.merge(other: Map<K, V>) -> Map<K, V>
0 4876 5508 5460 5470 method Map.map_values<U>(f: (V) -> U) -> Map<K, U>
0 5518 6114 6067 6073 method Map.filter(p: (K, V) -> bool) -> Map<K, V>
0 6124 6812 6783 6789 method mut Map.insert(k: K, v: V) -> ()
0 6822 7427 7404 7410 method mut Map.remove(k: K) -> ()
@xini:prelude/config/section
0 90 382 374 381 type Section
0 411 1042 1015 1019 method Section.keys() -> List<string>
0 1052 1556 1525 1533 method Section.sections() -> List<string>
0 1566 2334 2302 2305 method Section.has(path: string) -> bool
0 2344 3682 3648 3651 method Section.get(path: string) -> Value?
@xini:prelude/config/value
0 94 830 635 640 enum Value
0 94 830 651 655 variant Value.Bool
0 94 830 663 666 variant Value.Int
0 94 830 674 678 variant Value.UInt
0 94 830 685 690 variant Value.Float
0 94 830 700 704 variant Value.Char
0 94 830 712 716 variant Value.Text
0 94 830 726 734 variant Value.Duration
0 94 830 746 750 variant Value.Size
0 94 830 766 770 variant Value.List
0 94 830 785 788 variant Value.Map
0 94 830 810 815 variant Value.Other
@xini:prelude/core/any
1 71 830 826 829 type Any
1 886 1809 1783 1792 method Any.to_string() -> string
1 1819 2487 2461 2470 method Any.type_name() -> string
@xini:prelude/core/assertions
0 218 830 798 804 fn prelude.assert(cond: bool, msg: string) -> ()
0 836 1293 1266 1270 fn prelude.fail(msg: string) -> never
0 1299 1740 1724 1728 fn prelude.todo() -> never
0 1746 2233 2210 2221 fn prelude.unreachable() -> never
0 2239 2738 2717 2722 fn prelude.debug<T: data>(x: T) -> ()
@xini:prelude/core/boolean
0 65 322 314 321 type boolean
0 328 420 405 409 alias bool = boolean
@xini:prelude/core/comparison
0 408 1010 981 984 fn prelude.min<T: ord>(a: T, b: T) -> T
0 1016 1615 1586 1589 fn prelude.max<T: ord>(a: T, b: T) -> T
0 1621 2365 2326 2331 fn prelude.clamp<T: ord>(x: T, lo: T, hi: T) -> T
@xini:prelude/core/display
0 107 906 880 889 method displayable.to_string() -> string
@xini:prelude/core/never
0 87 476 470 475 type never
@xini:prelude/numeric/big
0 191 554 547 553 type bigint
0 560 1013 1005 1012 type decimal
@xini:prelude/numeric/conversion
0 217 925 902 904 method numeric.to<R: cast>() -> R
0 935 1438 1410 1416 method numeric.try_to<R: cast>() -> R?
0 1448 2037 2000 2013 method numeric.saturating_to<R: integer>() -> R
0 2047 2676 2643 2654 method numeric.rounding_to<R: float>() -> R
@xini:prelude/numeric/float
0 269 526 520 525 type float
0 532 826 819 825 type double
0 832 919 907 910 alias f32 = float
0 925 1014 1001 1004 alias f64 = double
0 1047 1441 1423 1426 method float.abs() -> Self
0 1451 1950 1929 1935 method float.signum() -> Self
0 1960 2380 2360 2365 method float.floor() -> Self
0 2390 2805 2786 2790 method float.ceil() -> Self
0 2815 3246 3226 3231 method float.round() -> Self
0 3256 3698 3673 3683 method float.round_even() -> Self
0 3708 4107 4087 4092 method float.trunc() -> Self
0 4117 4529 4510 4514 method float.sqrt() -> Self
0 4539 5109 5082 5085 method float.pow(e: Self) -> Self
0 5119 5556 5538 5541 method float.exp() -> Self
0 5566 6048 6031 6033 method float.ln() -> Self
0 6058 6548 6529 6533 method float.log2() -> Self
0 6558 7055 7035 7040 method float.log10() -> Self
0 7065 7484 7466 7469 method float.sin() -> Self
0 7494 7917 7899 7902 method float.cos() -> Self
0 7927 8352 8334 8337 method float.tan() -> Self
0 8362 8829 8810 8814 method float.asin() -> Self
0 8839 9303 9284 9288 method float.acos() -> Self
0 9313 9738 9719 9723 method float.atan() -> Self
0 9748 10362 10333 10338 method float.atan2(x: Self) -> Self
0 10372 10930 10909 10915 method float.is_nan() -> bool
0 10940 11398 11374 11383 method float.is_finite() -> bool
0 11408 11853 11827 11838 method float.is_infinite() -> bool
@xini:prelude/numeric/integer
0 154 447 444 446 type i8
0 453 754 750 753 type i16
0 760 1075 1071 1074 type int
0 1081 1423 1418 1422 type long
0 1429 1719 1716 1718 type u8
0 1725 2020 2016 2019 type u16
0 2026 2328 2324 2327 type u32
0 2334 2649 2645 2648 type u64
0 2655 2738 2728 2731 alias i32 = int
0 2744 2829 2818 2821 alias i64 = long
0 2864 3120 3110 3113 const integer: const MIN: Self
0 3130 3379 3369 3372 const integer: const MAX: Self
0 3389 3637 3627 3631 const integer: const BITS: u32
0 3647 4144 4126 4129 method integer.abs() -> Self
0 4154 4594 4573 4579 method integer.signum() -> Self
0 4604 5250 5222 5225 method integer.pow(exp: u32) -> Self
0 5260 5952 5915 5924 method integer.div_floor(other: Self) -> Self
0 5962 6632 6595 6604 method integer.rem_floor(other: Self) -> Self
0 6642 7155 7115 7126 method integer.checked_add(other: Self) -> Self?
0 7165 7694 7654 7665 method integer.checked_sub(other: Self) -> Self?
0 7704 8232 8192 8203 method integer.checked_mul(other: Self) -> Self?
0 8242 8820 8780 8791 method integer.checked_div(other: Self) -> Self?
0 8830 9362 9322 9333 method integer.checked_rem(other: Self) -> Self?
0 9372 9921 9894 9905 method integer.checked_neg() -> Self?
0 9931 10495 10458 10469 method integer.checked_pow(exp: u32) -> Self?
0 10505 11146 11111 11122 method integer.checked_shl(n: u32) -> Self?
0 11156 11793 11758 11769 method integer.checked_shr(n: u32) -> Self?
0 11803 12218 12194 12204 method integer.count_ones() -> u32
0 12228 12662 12637 12648 method integer.count_zeros() -> u32
0 12672 13204 13177 13190 method integer.leading_zeros() -> u32
0 13214 13748 13720 13734 method integer.trailing_zeros() -> u32
0 13758 14347 14313 14324 method integer.rotate_left(n: u32) -> Self
0 14357 14951 14916 14928 method integer.rotate_right(n: u32) -> Self
0 14961 15405 15380 15390 method integer.swap_bytes() -> Self
0 15415 16075 16031 16046 method integer.to_string_radix(radix: int) -> string
0 16085 16672 16637 16648 method integer.wrapping_to<R: integer>() -> R
@xini:prelude/outcome/option
0 77 549 522 528 enum Option
0 77 549 534 538 variant Option.Some
0 77 549 543 547 variant Option.None
0 576 995 973 980 method Option.is_some() -> bool
0 1005 1427 1405 1412 method Option.is_none() -> bool
0 1437 2052 2018 2021 method Option.map<U>(f: (T) -> U) -> U?
0 2062 2766 2726 2734 method Option.and_then<U>(f: (T) -> U?) -> U?
0 2776 3307 3280 3289 method Option.unwrap_or(d: T) -> T
0 3317 3920 3883 3888 method Option.ok_or<U>(e: U) -> Result<T, U>
0 3930 4511 4493 4499 method Option.unwrap() -> T
0 4521 5180 5149 5155 method Option.expect(msg: string) -> T
@xini:prelude/outcome/result
0 92 452 422 428 enum Result
0 92 452 437 439 variant Result.Ok
0 92 452 444 447 variant Result.Err
0 492 906 886 891 method Result.is_ok() -> bool
0 916 1329 1308 1314 method Result.is_err() -> bool
0 1339 1972 1928 1931 method Result.map<U>(f: (T) -> U) -> Result<U, E>
0 1982 2620 2572 2579 method Result.map_err<U>(f: (E) -> U) -> Result<T, U>
0 2630 3291 3231 3239 method Result.and_then<U>(f: (T) -> Result<U, E>) -> Result<U, E>
0 3301 3836 3809 3818 method Result.unwrap_or(d: T) -> T
0 3846 4303 4288 4290 method Result.ok() -> T?
0 4313 4955 4937 4943 method Result.unwrap() -> T
0 4965 5675 5644 5650 method Result.expect(msg: string) -> T
@xini:prelude/quantity/duration
0 66 600 591 599 type duration
0 630 892 881 885 const duration: const ZERO: Self
0 902 1187 1177 1180 const duration: const MIN: Self
0 1197 1463 1453 1456 const duration: const MAX: Self
0 1473 1886 1863 1871 method duration.as_nanos() -> long
0 1896 2368 2344 2353 method duration.as_millis() -> long
0 2378 2842 2817 2827 method duration.as_seconds() -> long
@xini:prelude/quantity/quantity
0 371 668 657 661 quantity quantity.ZERO
0 678 1019 1009 1012 quantity quantity.MIN
0 1029 1362 1352 1355 quantity quantity.MAX
0 1372 1839 1816 1821 quantity quantity.count
@xini:prelude/quantity/size
0 66 665 660 664 type size
0 691 936 925 929 const size: const ZERO: Self
0 946 1220 1210 1213 const size: const MIN: Self
0 1230 1506 1496 1499 const size: const MAX: Self
0 1516 1912 1889 1897 method size.as_bytes() -> long
@xini:prelude/temporal/date
0 71 552 547 551 type date
0 578 950 932 936 method date.year() -> int
0 960 1352 1333 1338 method date.month() -> int
0 1362 1772 1755 1758 method date.day() -> int
@xini:prelude/temporal/datetime
0 68 598 589 597 type datetime
0 628 1015 997 1001 method datetime.year() -> int
0 1025 1432 1413 1418 method datetime.month() -> int
0 1442 1867 1850 1853 method datetime.day() -> int
0 1877 2279 2261 2265 method datetime.hour() -> int
0 2289 2700 2680 2686 method datetime.minute() -> int
0 2710 3121 3101 3107 method datetime.second() -> int
0 3131 3618 3594 3604 method datetime.nanosecond() -> int
@xini:prelude/temporal/offsetdatetime
0 59 899 884 898 type offsetdatetime
0 935 1334 1316 1320 method offsetdatetime.year() -> int
0 1344 1763 1744 1749 method offsetdatetime.month() -> int
0 1773 2210 2193 2196 method offsetdatetime.day() -> int
0 2220 2634 2616 2620 method offsetdatetime.hour() -> int
0 2644 3067 3047 3053 method offsetdatetime.minute() -> int
0 3077 3500 3480 3486 method offsetdatetime.second() -> int
0 3510 4009 3985 3995 method offsetdatetime.nanosecond() -> int
0 4019 4507 4479 4493 method offsetdatetime.offset_seconds() -> int
@xini:prelude/temporal/period
0 84 646 639 645 type period
0 674 1125 1106 1111 method period.years() -> int
0 1135 1594 1574 1580 method period.months() -> int
0 1604 2051 2033 2037 method period.days() -> int
@xini:prelude/temporal/time
0 67 564 559 563 type time
0 590 977 959 963 method time.hour() -> int
0 987 1383 1363 1369 method time.minute() -> int
0 1393 1789 1769 1775 method time.second() -> int
0 1799 2271 2247 2257 method time.nanosecond() -> int
@xini:prelude/text/char
0 68 527 522 526 type char
0 553 1101 1073 1086 method char.is_alphabetic() -> bool
0 1111 1622 1599 1607 method char.is_digit() -> bool
0 1632 2171 2141 2156 method char.is_alphanumeric() -> bool
0 2181 2652 2624 2637 method char.is_whitespace() -> bool
0 2662 3131 3108 3116 method char.is_ascii() -> bool
0 3141 3708 3685 3693 method char.to_upper() -> char
0 3718 4129 4106 4114 method char.to_lower() -> char
0 4139 4570 4548 4550 method char.to<R: u32>() -> R
0 4580 5069 5042 5048 method char.try_to<R: u32>() -> R?
@xini:prelude/text/path
0 75 489 484 488 type path
@xini:prelude/text/string
0 55 358 351 357 type string
0 386 970 953 956 method string.len() -> int
0 980 1388 1365 1373 method string.is_empty() -> bool
0 1398 1978 1947 1954 method string.char_at(i: int) -> char?
0 1988 2476 2450 2455 method string.chars() -> List<char>
0 2486 3273 3225 3234 method string.substring(start: int, end: int) -> string
0 3283 3816 3782 3790 method string.contains(s: string) -> bool
0 3826 4383 4346 4357 method string.starts_with(s: string) -> bool
0 4393 4940 4905 4914 method string.ends_with(s: string) -> bool
0 4950 5584 5554 5558 method string.find(s: string) -> int?
0 5594 6571 6527 6539 method string.matches_glob(pattern: string) -> bool
0 6581 7385 7335 7342 method string.replace(from: string, to: string) -> string
0 7395 8032 8011 8015 method string.trim() -> string
0 8042 8589 8562 8572 method string.trim_start() -> string
0 8599 9138 9113 9121 method string.trim_end() -> string
0 9148 9740 9715 9723 method string.to_upper() -> string
0 9750 10270 10245 10253 method string.to_lower() -> string
0 10280 10831 10800 10806 method string.repeat(n: int) -> string
0 10841 11512 11466 11475 method string.pad_start(n: int, fill: char) -> string
0 11522 12184 12140 12147 method string.pad_end(n: int, fill: char) -> string
0 12194 13022 12981 12986 method string.split(sep: string) -> List<string>
0 13032 13712 13684 13689 method string.lines() -> List<string>
0 13722 14653 14607 14612 method string.parse<R: parsable>() -> Result<R, string>
@xini:prelude/text/uri
0 60 634 630 633 type uri
@xini:random
0 319 645 625 634 capability random::next_long() -> long
0 651 1106 1078 1086 capability random::next_int(bound: int) -> int
0 1112 1459 1435 1446 capability random::next_double() -> double
""";
    }

    // @formatter:on
}
