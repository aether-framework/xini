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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Lists every built-in function, method and constant of the script language with its types.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=builtinSignatureLookup :
 * final BuiltinSignatures builtins = BuiltinSignatures.standard();
 * final CheckType names = CheckType.listOf(CheckType.STRING);
 * final BuiltinSignature first = builtins.member(names, "first");
 * final CheckType result = first.result().instantiate(first.receiver().bind(names));
 * return List.of(first.id(), first.text(), result.name());
 * }
 * <!-- @formatter:on -->
 *
 * <p>The table is the one place that says what is built in. The checker types calls with it, the run time implements
 * its ids, and editors and documentation show its {@linkplain BuiltinSignature#text() written forms}. The constructors
 * {@code Some}, {@code None}, {@code Ok} and {@code Err} are part of the language and have no signature here; only
 * {@link #preludeNames()} names them.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BuiltinSignature
 */
@ApiStatus.Experimental
public final class BuiltinSignatures {

    /**
     * The free functions.
     */
    @NotNull private static final String PRELUDE = """
            prelude.min | max<T: ord>(a: T, b: T) -> T
            prelude.clamp<T: ord>(x: T, lo: T, hi: T) -> T
            prelude.fail(msg: string) -> never
            prelude.todo | unreachable() -> never
            prelude.assert(cond: bool, msg: string) -> ()
            prelude.debug<T: data>(x: T) -> ()
            """;
    /**
     * Numbers and the methods shared by all types with a text form.
     */
    @NotNull private static final String NUMBERS = """
            integer: const MIN | MAX: Self
            integer: const BITS: u32
            integer.abs | signum | swap_bytes() -> Self
            integer.pow(exp: u32) -> Self
            integer.div_floor | rem_floor(other: Self) -> Self
            integer.checked_add | checked_sub | checked_mul | checked_div | checked_rem(other: Self) -> Self?
            integer.checked_neg() -> Self?
            integer.checked_shl | checked_shr(n: u32) -> Self?
            integer.checked_pow(exp: u32) -> Self?
            integer.count_ones | count_zeros | leading_zeros | trailing_zeros() -> u32
            integer.rotate_left | rotate_right(n: u32) -> Self
            integer.to_string_radix(radix: int) -> string
            integer.wrapping_to<R: integer>() -> R
            float.abs | signum | floor | ceil | round | round_even | trunc | sqrt() -> Self
            float.exp | ln | log2 | log10 | sin | cos | tan | asin | acos | atan() -> Self
            float.pow(e: Self) -> Self
            float.atan2(x: Self) -> Self
            float.is_nan | is_finite | is_infinite() -> bool
            numeric.to<R: cast>() -> R
            numeric.try_to<R: cast>() -> R?
            numeric.saturating_to<R: integer>() -> R
            numeric.rounding_to<R: float>() -> R
            displayable.to_string() -> string
            """;
    /**
     * Characters and strings.
     */
    @NotNull private static final String TEXT = """
            char.is_alphabetic | is_digit | is_alphanumeric | is_whitespace | is_ascii() -> bool
            char.to_upper | to_lower() -> char
            char.to<R: u32>() -> R
            char.try_to<R: u32>() -> R?
            string.len() -> int
            string.is_empty() -> bool
            string.chars() -> List<char>
            string.char_at(i: int) -> char?
            string.substring(start: int, end: int) -> string
            string.contains | starts_with | ends_with(s: string) -> bool
            string.find(s: string) -> int?
            string.matches_glob(pattern: string) -> bool
            string.replace(from: string, to: string) -> string
            string.trim | trim_start | trim_end | to_upper | to_lower() -> string
            string.repeat(n: int) -> string
            string.pad_start | pad_end(n: int, fill: char) -> string
            string.split(sep: string) -> List<string>
            string.lines() -> List<string>
            string.parse<R: parsable>() -> Result<R, string>
            """;
    /**
     * Lists and maps.
     */
    @NotNull private static final String COLLECTIONS = """
            List.len() -> int
            List.is_empty() -> bool
            List.get(i: int) -> T?
            List.first | last() -> T?
            List.contains(x: T) -> bool where T: equal
            List.index_of(x: T) -> int? where T: equal
            mut List.push(x: T) -> ()
            mut List.insert(i: int, x: T) -> ()
            mut List.remove(i: int) -> ()
            List.concat(other: List<T>) -> List<T>
            List.slice(start: int, end: int) -> List<T>
            List.reverse() -> List<T>
            List.take | skip(n: int) -> List<T>
            List.map<U>(f: (T) -> U) -> List<U>
            List.flat_map<U>(f: (T) -> List<U>) -> List<U>
            List.filter(p: (T) -> bool) -> List<T>
            List.fold<U>(init: U, f: (U, T) -> U) -> U
            List.any | all(p: (T) -> bool) -> bool
            List.find(p: (T) -> bool) -> T?
            List.zip<U>(other: List<U>) -> List<(T, U)>
            List.enumerate() -> List<(int, T)>
            List.sum | product() -> T where T: numeric
            List.min | max() -> T? where T: ord
            List.sorted() -> List<T> where T: ord
            List.sorted_by_key<U: ord>(f: (T) -> U) -> List<T>
            List.join(sep: string) -> string where T: string
            Map.len() -> int
            Map.is_empty() -> bool
            Map.get(k: K) -> V?
            Map.contains_key(k: K) -> bool
            Map.keys() -> List<K>
            Map.values() -> List<V>
            Map.entries() -> List<(K, V)>
            mut Map.insert(k: K, v: V) -> ()
            mut Map.remove(k: K) -> ()
            Map.merge(other: Map<K, V>) -> Map<K, V>
            Map.map_values<U>(f: (V) -> U) -> Map<K, U>
            Map.filter(p: (K, V) -> bool) -> Map<K, V>
            """;
    /**
     * Optional values and results.
     */
    @NotNull private static final String OUTCOMES = """
            Option.is_some | is_none() -> bool
            Option.map<U>(f: (T) -> U) -> U?
            Option.and_then<U>(f: (T) -> U?) -> U?
            Option.unwrap_or(d: T) -> T
            Option.ok_or<U>(e: U) -> Result<T, U>
            Option.unwrap() -> T
            Option.expect(msg: string) -> T
            Result.is_ok | is_err() -> bool
            Result.map<U>(f: (T) -> U) -> Result<U, E>
            Result.map_err<U>(f: (E) -> U) -> Result<T, U>
            Result.and_then<U>(f: (T) -> Result<U, E>) -> Result<U, E>
            Result.unwrap_or(d: T) -> T
            Result.ok() -> T?
            Result.unwrap() -> T
            Result.expect(msg: string) -> T
            """;
    /**
     * Types with units, points in time and sections.
     */
    @NotNull private static final String CONFIGURATION = """
            duration: const ZERO | MIN | MAX: Self
            duration.as_nanos | as_millis | as_seconds() -> long
            size: const ZERO | MIN | MAX: Self
            size.as_bytes() -> long
            date.year | month | day() -> int
            time.hour | minute | second | nanosecond() -> int
            datetime.year | month | day | hour | minute | second | nanosecond() -> int
            offsetdatetime.year | month | day | hour | minute | second | nanosecond | offset_seconds() -> int
            period.years | months | days() -> int
            Section.keys | sections() -> List<string>
            Section.has(path: string) -> bool
            Section.get(path: string) -> Value?
            """;
    /**
     * Constructors that every script can name besides the free functions.
     */
    @NotNull private static final @Unmodifiable List<String> CONSTRUCTORS = List.of("Some", "None", "Ok", "Err");
    /**
     * The signatures of this release.
     */
    @NotNull private static final BuiltinSignatures STANDARD = parse(String.join("", PRELUDE, NUMBERS, TEXT,
            COLLECTIONS, OUTCOMES, CONFIGURATION));

    /**
     * Signatures sorted by id.
     */
    @NotNull private final @Unmodifiable List<BuiltinSignature> all;
    /**
     * Signatures by id.
     */
    @NotNull private final @Unmodifiable Map<String, BuiltinSignature> byId;
    /**
     * Methods and free functions by receiver and name.
     */
    @NotNull private final Map<BuiltinSignature.Receiver, Map<String, BuiltinSignature>> callables;
    /**
     * Constants by receiver and name.
     */
    @NotNull private final Map<BuiltinSignature.Receiver, Map<String, BuiltinSignature>> constants;
    /**
     * Sorted names of the prelude.
     */
    @NotNull private final @Unmodifiable Set<String> preludeNames;

    /**
     * Indexes the signatures.
     *
     * @param signatures signatures in any order
     * @throws IllegalStateException if two of them have the same id
     */
    private BuiltinSignatures(@NotNull final List<BuiltinSignature> signatures) {
        final List<BuiltinSignature> sorted = new ArrayList<>(signatures);
        sorted.sort(Comparator.comparing(BuiltinSignature::id));
        this.all = List.copyOf(sorted);
        this.byId = new HashMap<>();
        this.callables = new EnumMap<>(BuiltinSignature.Receiver.class);
        this.constants = new EnumMap<>(BuiltinSignature.Receiver.class);
        final Set<String> names = new TreeSet<>(CONSTRUCTORS);
        for (final BuiltinSignature signature : this.all) {
            if (this.byId.put(signature.id(), signature) != null) {
                throw new IllegalStateException("two built-ins have the id " + signature.id());
            }
            (signature.form() == BuiltinSignature.Form.CONSTANT ? this.constants : this.callables)
                    .computeIfAbsent(signature.receiver(), receiver -> new HashMap<>())
                    .put(signature.name(), signature);
            if (signature.form() == BuiltinSignature.Form.FUNCTION) {
                names.add(signature.name());
            }
        }
        this.preludeNames = Collections.unmodifiableSet(names);
    }

    /**
     * Returns the signatures of this release.
     *
     * @return the one immutable table
     */
    @NotNull
    public static BuiltinSignatures standard() {
        return STANDARD;
    }

    /**
     * Reads a table from its written rows.
     *
     * @param rows one row per line, see {@link SignatureParser}
     * @return the table
     * @throws IllegalStateException if a row is malformed or an id occurs twice
     */
    @NotNull
    static BuiltinSignatures parse(@NotNull final String rows) {
        final List<BuiltinSignature> signatures = new ArrayList<>();
        for (final String row : rows.lines().toList()) {
            signatures.addAll(SignatureParser.parse(row));
        }
        return new BuiltinSignatures(signatures);
    }

    /**
     * Returns all signatures.
     *
     * @return the immutable list, sorted by id in the order of {@link String#compareTo(String)}
     */
    @NotNull
    public @Unmodifiable List<BuiltinSignature> all() {
        return this.all;
    }

    /**
     * Finds a signature by its id.
     *
     * @param id the id, such as {@code List.push}
     * @return the signature, or {@code null} when there is none
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @Nullable
    public BuiltinSignature find(@NotNull final String id) {
        return this.byId.get(Objects.requireNonNull(id, "id"));
    }

    /**
     * Finds a built-in method of a type.
     *
     * @param receiver the resolved type of the value the method is called on
     * @param name the method name
     * @return the method, or {@code null} when the type has none of this name; always {@code null} for a type
     *         variable, {@code never} and the error type
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public BuiltinSignature member(@NotNull final CheckType receiver, @NotNull final String name) {
        return lookUp(this.callables, Objects.requireNonNull(receiver, "receiver"),
                Objects.requireNonNull(name, "name"));
    }

    /**
     * Finds a built-in constant of a type.
     *
     * @param type the type before the {@code ::}
     * @param name the constant name
     * @return the constant, or {@code null} when the type has none of this name
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public BuiltinSignature constant(@NotNull final CheckType type, @NotNull final String name) {
        return lookUp(this.constants, Objects.requireNonNull(type, "type"), Objects.requireNonNull(name, "name"));
    }

    /**
     * Finds a free function.
     *
     * @param name the function name
     * @return the function, or {@code null} when there is none of this name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    public BuiltinSignature function(@NotNull final String name) {
        return this.callables.getOrDefault(BuiltinSignature.Receiver.PRELUDE, Map.of())
                .get(Objects.requireNonNull(name, "name"));
    }

    /**
     * Returns the names every script can use without declaring them.
     *
     * @return the immutable, sorted names of the free functions and of {@code Some}, {@code None}, {@code Ok} and
     *         {@code Err}
     */
    @NotNull
    public @Unmodifiable Set<String> preludeNames() {
        return this.preludeNames;
    }

    /**
     * Finds a name at the receivers that accept a type.
     *
     * @param index signatures by receiver and name
     * @param type the type
     * @param name the name
     * @return the signature, or {@code null}
     */
    @Nullable
    private static BuiltinSignature lookUp(
            @NotNull final Map<BuiltinSignature.Receiver, Map<String, BuiltinSignature>> index,
            @NotNull final CheckType type, @NotNull final String name) {
        for (final Map.Entry<BuiltinSignature.Receiver, Map<String, BuiltinSignature>> entry : index.entrySet()) {
            final BuiltinSignature signature = entry.getValue().get(name);
            if (signature != null && entry.getKey().accepts(type)) {
                return signature;
            }
        }
        return null;
    }
}
