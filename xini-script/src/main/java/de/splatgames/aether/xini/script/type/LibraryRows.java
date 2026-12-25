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
0 832 1850 1826 1829 capability clock::now() -> offsetdatetime
0 1856 2632 2610 2621 capability clock::unix_millis() -> long
@xini:env
0 792 1751 1722 1725 capability env::get(name: string) -> string?
@xini:prelude/collections/list
0 798 3140 3132 3136 type List
0 3172 3601 3584 3587 method List.len() -> int
0 3611 4043 4020 4028 method List.is_empty() -> bool
0 4053 4888 4864 4867 method List.get(i: int) -> T?
0 4898 5364 5346 5351 method List.first() -> T?
0 5374 5838 5821 5825 method List.last() -> T?
0 5848 6525 6481 6489 method List.contains(x: T) -> bool where T: equal
0 6535 7305 7261 7269 method List.index_of(x: T) -> int? where T: equal
0 7315 8070 8035 8039 method List.find(p: (T) -> bool) -> T?
0 8080 8764 8728 8731 method List.any(p: (T) -> bool) -> bool
0 8774 9452 9416 9419 method List.all(p: (T) -> bool) -> bool
0 9462 10199 10157 10163 method List.filter(p: (T) -> bool) -> List<T>
0 10209 10890 10860 10864 method List.take(n: int) -> List<T>
0 10900 11612 11582 11586 method List.skip(n: int) -> List<T>
0 11622 12484 12439 12444 method List.slice(start: int, end: int) -> List<T>
0 12494 13147 13107 13113 method List.concat(other: List<T>) -> List<T>
0 13157 13638 13613 13620 method List.reverse() -> List<T>
0 13648 14427 14390 14396 method List.sorted() -> List<T> where T: ord
0 14437 15361 15307 15320 method List.sorted_by_key<U: ord>(f: (T) -> U) -> List<T>
0 15371 16156 16111 16114 method List.zip<U>(other: List<U>) -> List<(T, U)>
0 16166 16757 16723 16732 method List.enumerate() -> List<(int, T)>
0 16767 17509 17470 17473 method List.map<U>(f: (T) -> U) -> List<U>
0 17519 18386 18336 18344 method List.flat_map<U>(f: (T) -> List<U>) -> List<U>
0 18396 19174 19128 19132 method List.fold<U>(init: U, f: (U, T) -> U) -> U
0 19184 19854 19822 19825 method List.sum() -> T where T: numeric
0 19864 20563 20527 20534 method List.product() -> T where T: numeric
0 20573 21180 21151 21154 method List.min() -> T? where T: ord
0 21190 21797 21768 21771 method List.max() -> T? where T: ord
0 21807 22593 22543 22547 method List.join(sep: string) -> string where T: string
0 22603 23179 23158 23162 method mut List.push(x: T) -> ()
0 23189 24047 24016 24022 method mut List.insert(i: int, x: T) -> ()
0 24057 24790 24765 24771 method mut List.remove(i: int) -> ()
@xini:prelude/collections/map
0 630 3295 3285 3288 type Map
0 3332 3713 3696 3699 method Map.len() -> int
0 3723 4135 4112 4120 method Map.is_empty() -> bool
0 4145 4799 4777 4780 method Map.get(k: K) -> V?
0 4809 5412 5379 5391 method Map.contains_key(k: K) -> bool
0 5422 5944 5922 5926 method Map.keys() -> List<K>
0 5954 6484 6460 6466 method Map.values() -> List<V>
0 6494 7076 7046 7053 method Map.entries() -> List<(K, V)>
0 7086 7817 7774 7779 method Map.merge(other: Map<K, V>) -> Map<K, V>
0 7827 8486 8438 8448 method Map.map_values<U>(f: (V) -> U) -> Map<K, U>
0 8496 9122 9075 9081 method Map.filter(p: (K, V) -> bool) -> Map<K, V>
0 9132 9895 9866 9872 method mut Map.insert(k: K, v: V) -> ()
0 9905 10539 10516 10522 method mut Map.remove(k: K) -> ()
@xini:prelude/config/section
0 578 2880 2872 2879 type Section
0 2909 3693 3666 3670 method Section.keys() -> List<string>
0 3703 4548 4517 4525 method Section.sections() -> List<string>
0 4558 6029 5997 6000 method Section.has(path: string) -> bool
0 6039 8018 7984 7987 method Section.get(path: string) -> Value?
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
0 305 2343 2335 2342 type boolean
0 2349 2637 2622 2626 alias bool = boolean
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
0 754 1848 1825 1827 method numeric.to<R: cast>() -> R
0 1858 2522 2494 2500 method numeric.try_to<R: cast>() -> R?
0 2532 3455 3418 3431 method numeric.saturating_to<R: integer>() -> R
0 3465 4289 4256 4267 method numeric.rounding_to<R: float>() -> R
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
0 1319 2258 2255 2257 type i8
0 2264 3183 3179 3182 type i16
0 3189 5908 5904 5907 type int
0 5914 7756 7751 7755 type long
0 7762 8851 8848 8850 type u8
0 8857 9843 9839 9842 type u16
0 9849 11029 11025 11028 type u32
0 11035 12255 12251 12254 type u64
0 12261 12514 12504 12507 alias i32 = int
0 12520 12777 12766 12769 alias i64 = long
0 12812 13294 13284 13287 const integer: const MIN: Self
0 13304 13781 13771 13774 const integer: const MAX: Self
0 13791 14112 14102 14106 const integer: const BITS: u32
0 14122 14776 14758 14761 method integer.abs() -> Self
0 14786 15301 15280 15286 method integer.signum() -> Self
0 15311 16157 16129 16132 method integer.pow(exp: u32) -> Self
0 16167 17161 17124 17133 method integer.div_floor(other: Self) -> Self
0 17171 18117 18080 18089 method integer.rem_floor(other: Self) -> Self
0 18127 18728 18688 18699 method integer.checked_add(other: Self) -> Self?
0 18738 19390 19350 19361 method integer.checked_sub(other: Self) -> Self?
0 19400 20016 19976 19987 method integer.checked_mul(other: Self) -> Self?
0 20026 20705 20665 20676 method integer.checked_div(other: Self) -> Self?
0 20715 21364 21324 21335 method integer.checked_rem(other: Self) -> Self?
0 21374 21999 21972 21983 method integer.checked_neg() -> Self?
0 22009 22679 22642 22653 method integer.checked_pow(exp: u32) -> Self?
0 22689 23674 23639 23650 method integer.checked_shl(n: u32) -> Self?
0 23684 24586 24551 24562 method integer.checked_shr(n: u32) -> Self?
0 24596 25120 25096 25106 method integer.count_ones() -> u32
0 25130 25601 25576 25587 method integer.count_zeros() -> u32
0 25611 26195 26168 26181 method integer.leading_zeros() -> u32
0 26205 26739 26711 26725 method integer.trailing_zeros() -> u32
0 26749 27377 27343 27354 method integer.rotate_left(n: u32) -> Self
0 27387 28019 27984 27996 method integer.rotate_right(n: u32) -> Self
0 28029 28655 28630 28640 method integer.swap_bytes() -> Self
0 28665 29665 29621 29636 method integer.to_string_radix(radix: int) -> string
0 29675 30478 30443 30454 method integer.wrapping_to<R: integer>() -> R
@xini:prelude/outcome/option
0 504 3333 3306 3312 enum Option
0 504 3333 3318 3322 variant Option.Some
0 504 3333 3327 3331 variant Option.None
0 3360 3812 3790 3797 method Option.is_some() -> bool
0 3822 4277 4255 4262 method Option.is_none() -> bool
0 4287 4936 4902 4905 method Option.map<U>(f: (T) -> U) -> U?
0 4946 5679 5639 5647 method Option.and_then<U>(f: (T) -> U?) -> U?
0 5689 6273 6246 6255 method Option.unwrap_or(d: T) -> T
0 6283 6910 6873 6878 method Option.ok_or<U>(e: U) -> Result<T, U>
0 6920 7568 7550 7556 method Option.unwrap() -> T
0 7578 8269 8238 8244 method Option.expect(msg: string) -> T
@xini:prelude/outcome/result
0 479 2935 2905 2911 enum Result
0 479 2935 2920 2922 variant Result.Ok
0 479 2935 2927 2930 variant Result.Err
0 2975 3421 3401 3406 method Result.is_ok() -> bool
0 3431 3875 3854 3860 method Result.is_err() -> bool
0 3885 4585 4541 4544 method Result.map<U>(f: (T) -> U) -> Result<U, E>
0 4595 5262 5214 5221 method Result.map_err<U>(f: (E) -> U) -> Result<T, U>
0 5272 5962 5902 5910 method Result.and_then<U>(f: (T) -> Result<U, E>) -> Result<U, E>
0 5972 6560 6533 6542 method Result.unwrap_or(d: T) -> T
0 6570 7051 7036 7038 method Result.ok() -> T?
0 7061 7770 7752 7758 method Result.unwrap() -> T
0 7780 8522 8491 8497 method Result.expect(msg: string) -> T
@xini:prelude/quantity/duration
0 424 3101 3092 3100 type duration
0 3131 3393 3382 3386 const duration: const ZERO: Self
0 3403 3850 3840 3843 const duration: const MIN: Self
0 3860 4399 4389 4392 const duration: const MAX: Self
0 4409 4994 4971 4979 method duration.as_nanos() -> long
0 5004 5580 5556 5565 method duration.as_millis() -> long
0 5590 6304 6279 6289 method duration.as_seconds() -> long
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
0 400 2288 2283 2287 type char
0 2314 2901 2873 2886 method char.is_alphabetic() -> bool
0 2911 3461 3438 3446 method char.is_digit() -> bool
0 3471 4079 4049 4064 method char.is_alphanumeric() -> bool
0 4089 4560 4532 4545 method char.is_whitespace() -> bool
0 4570 5039 5016 5024 method char.is_ascii() -> bool
0 5049 5648 5625 5633 method char.to_upper() -> char
0 5658 6101 6078 6086 method char.to_lower() -> char
0 6111 6572 6550 6552 method char.to<R: u32>() -> R
0 6582 7097 7070 7076 method char.try_to<R: u32>() -> R?
@xini:prelude/text/path
0 335 1657 1652 1656 type path
@xini:prelude/text/string
0 698 3518 3511 3517 type string
0 3546 4168 4151 4154 method string.len() -> int
0 4178 4693 4670 4678 method string.is_empty() -> bool
0 4703 5404 5373 5380 method string.char_at(i: int) -> char?
0 5414 5935 5909 5914 method string.chars() -> List<char>
0 5945 6836 6788 6797 method string.substring(start: int, end: int) -> string
0 6846 7520 7486 7494 method string.contains(s: string) -> bool
0 7530 8122 8085 8096 method string.starts_with(s: string) -> bool
0 8132 8716 8681 8690 method string.ends_with(s: string) -> bool
0 8726 9394 9364 9368 method string.find(s: string) -> int?
0 9404 10381 10337 10349 method string.matches_glob(pattern: string) -> bool
0 10391 11319 11269 11276 method string.replace(from: string, to: string) -> string
0 11329 12036 12015 12019 method string.trim() -> string
0 12046 12593 12566 12576 method string.trim_start() -> string
0 12603 13142 13117 13125 method string.trim_end() -> string
0 13152 13778 13753 13761 method string.to_upper() -> string
0 13788 14342 14317 14325 method string.to_lower() -> string
0 14352 14903 14872 14878 method string.repeat(n: int) -> string
0 14913 15667 15621 15630 method string.pad_start(n: int, fill: char) -> string
0 15677 16424 16380 16387 method string.pad_end(n: int, fill: char) -> string
0 16434 17387 17346 17351 method string.split(sep: string) -> List<string>
0 17397 18108 18080 18085 method string.lines() -> List<string>
0 18118 19049 19003 19008 method string.parse<R: parsable>() -> Result<R, string>
@xini:prelude/text/uri
0 303 1543 1539 1542 type uri
@xini:random
0 1034 1531 1511 1520 capability random::next_long() -> long
0 1537 2388 2360 2368 capability random::next_int(bound: int) -> int
0 2394 2950 2926 2937 capability random::next_double() -> double
""";
    }

    // @formatter:on
}
