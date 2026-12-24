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
0 448 740 732 739 type Section
0 769 1400 1373 1377 method Section.keys() -> List<string>
0 1410 1914 1883 1891 method Section.sections() -> List<string>
0 1924 2692 2660 2663 method Section.has(path: string) -> bool
0 2702 4040 4006 4009 method Section.get(path: string) -> Value?
@xini:prelude/config/value
0 410 1162 967 972 enum Value
0 410 1162 983 987 variant Value.Bool
0 410 1162 995 998 variant Value.Int
0 410 1162 1006 1010 variant Value.UInt
0 410 1162 1017 1022 variant Value.Float
0 410 1162 1032 1036 variant Value.Char
0 410 1162 1044 1048 variant Value.Text
0 410 1162 1058 1066 variant Value.Duration
0 410 1162 1078 1082 variant Value.Size
0 410 1162 1098 1102 variant Value.List
0 410 1162 1117 1120 variant Value.Map
0 410 1162 1142 1147 variant Value.Other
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
0 375 1324 1309 1323 type offsetdatetime
0 1360 1759 1741 1745 method offsetdatetime.year() -> int
0 1769 2188 2169 2174 method offsetdatetime.month() -> int
0 2198 2635 2618 2621 method offsetdatetime.day() -> int
0 2645 3059 3041 3045 method offsetdatetime.hour() -> int
0 3069 3492 3472 3478 method offsetdatetime.minute() -> int
0 3502 3925 3905 3911 method offsetdatetime.second() -> int
0 3935 4434 4410 4420 method offsetdatetime.nanosecond() -> int
0 4444 4932 4904 4918 method offsetdatetime.offset_seconds() -> int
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
@xini:random
0 349 675 655 664 capability random::next_long() -> long
0 681 1136 1108 1116 capability random::next_int(bound: int) -> int
0 1142 1489 1465 1476 capability random::next_double() -> double
""";
    }

    // @formatter:on
}
