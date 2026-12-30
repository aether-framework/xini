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

import de.splatgames.aether.xini.model.type.XiniType;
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
import java.util.TreeMap;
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
 * {@link #preludeNames()} and {@link #constructorDeclaration(String)} know them.
 *
 * <p>The standard library declares every entry in one of its files, and a {@link BuiltinDeclaration} says where. A
 * declaration belongs to the {@linkplain BuiltinSignature#minor() minor version} of the language that introduced it.
 * Lookups with a {@code minor} skip what is newer; {@link #all()}, {@link #find(String)} and the lookups of constants
 * give every version.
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
     * The signatures of this release.
     */
    @NotNull private static final BuiltinSignatures STANDARD = new BuiltinSignatures(BuiltinRows.all());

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
     * Declarations of the types, aliases and enums by written name.
     *
     * @since 0.2.0
     */
    @NotNull private final Map<String, BuiltinDeclaration> types = new HashMap<>();
    /**
     * Declarations of the enum variants by their name without the enum.
     *
     * @since 0.2.0
     */
    @NotNull private final Map<String, BuiltinDeclaration> constructors = new HashMap<>();
    /**
     * Declarations of what every quantity type has, by name.
     *
     * @since 0.2.0
     */
    @NotNull private final Map<String, BuiltinDeclaration> quantityMembers = new HashMap<>();
    /**
     * Sorted names of the prelude.
     */
    @NotNull private final @Unmodifiable Set<String> preludeNames;

    /**
     * Reads and indexes the declarations.
     *
     * @param rows declarations in any order
     * @throws IllegalStateException if a row is malformed, or if two declarations have the same id or name
     */
    BuiltinSignatures(@NotNull final List<BuiltinRow> rows) {
        final List<BuiltinSignature> sorted = new ArrayList<>();
        final Set<String> names = new TreeSet<>();
        for (final BuiltinRow row : rows) {
            switch (row.kind()) {
                case FUNCTION, METHOD, CONSTANT -> sorted.add(SignatureParser.parse(row));
                case TYPE, ALIAS, ENUM, NON_EXHAUSTIVE_ENUM -> declare(this.types, row);
                case VARIANT -> {
                    declare(this.constructors, row);
                    if (row.text().startsWith("Option.") || row.text().startsWith("Result.")) {
                        names.add(row.name());
                    }
                }
                case QUANTITY -> declare(this.quantityMembers, row);
                case CAPABILITY -> {
                    // A capability function is found by its module, not here.
                }
            }
        }
        sorted.sort(Comparator.comparing(BuiltinSignature::id));
        this.all = List.copyOf(sorted);
        this.byId = new HashMap<>();
        this.callables = new EnumMap<>(BuiltinSignature.Receiver.class);
        this.constants = new EnumMap<>(BuiltinSignature.Receiver.class);
        for (final BuiltinSignature signature : this.all) {
            if (this.byId.put(signature.id(), signature) != null) {
                throw new IllegalStateException("two built-ins have the id " + signature.id());
            }
            (signature.form() == BuiltinSignature.Form.CONSTANT ? this.constants : this.callables)
                    .computeIfAbsent(signature.receiver(), receiver -> new HashMap<>())
                    .put(signature.name(), signature);
            if (signature.form() == BuiltinSignature.Form.FUNCTION && signature.minor() == 0) {
                names.add(signature.name());
            }
        }
        this.preludeNames = Collections.unmodifiableSet(names);
    }

    /**
     * Adds the place of a declaration under its name.
     *
     * @param index index of the kind
     * @param row the declaration
     * @throws IllegalStateException if the index has the name already
     * @since 0.2.0
     */
    private static void declare(@NotNull final Map<String, BuiltinDeclaration> index, @NotNull final BuiltinRow row) {
        if (index.put(row.name(), row.declaration()) != null) {
            throw new IllegalStateException("two declarations have the name " + row.name());
        }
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
     * Returns all signatures, whatever version introduced them.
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
     * Finds a built-in method of a type in version 1.0 of the language.
     *
     * @param receiver the resolved type of the value the method is called on
     * @param name the method name
     * @return the method, or {@code null} when the type has none of this name; always {@code null} for a type
     *         variable, {@code never} and the error type
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public BuiltinSignature member(@NotNull final CheckType receiver, @NotNull final String name) {
        return this.member(receiver, name, 0);
    }

    /**
     * Finds a built-in method of a type.
     *
     * <p>A method of {@link BuiltinSignature.Receiver#ANY} is found only when no nearer receiver has the name.
     *
     * @param receiver the resolved type of the value the method is called on
     * @param name the method name
     * @param minor minor version of the language that the file uses
     * @return the method, or {@code null} when the type has none of this name up to that version; always {@code null}
     *         for a type variable, {@code never} and the error type
     * @throws NullPointerException if a reference is {@code null}
     * @throws IllegalArgumentException if {@code minor} is negative
     * @since 0.2.0
     */
    @Nullable
    public BuiltinSignature member(@NotNull final CheckType receiver, @NotNull final String name, final int minor) {
        return lookUp(this.callables, Objects.requireNonNull(receiver, "receiver"),
                Objects.requireNonNull(name, "name"), requireMinor(minor));
    }

    /**
     * Returns the built-in methods of a type.
     *
     * @param receiver the resolved type of the value
     * @param minor minor version of the language that the file uses
     * @return the immutable methods up to that version, sorted by name; of two methods with one name the one that a
     *         call finds
     * @throws NullPointerException if {@code receiver} is {@code null}
     * @throws IllegalArgumentException if {@code minor} is negative
     * @since 0.2.0
     */
    @NotNull
    public @Unmodifiable List<BuiltinSignature> members(@NotNull final CheckType receiver, final int minor) {
        return collect(this.callables, Objects.requireNonNull(receiver, "receiver"), requireMinor(minor));
    }

    /**
     * Returns the built-in constants of a type.
     *
     * @param type the type before the {@code ::}
     * @return the immutable constants of every version, sorted by name
     * @throws NullPointerException if {@code type} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    public @Unmodifiable List<BuiltinSignature> constants(@NotNull final CheckType type) {
        return collect(this.constants, Objects.requireNonNull(type, "type"), Integer.MAX_VALUE);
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
        return lookUp(this.constants, Objects.requireNonNull(type, "type"), Objects.requireNonNull(name, "name"),
                Integer.MAX_VALUE);
    }

    /**
     * Finds a free function of the first minor version, as {@link #member(CheckType, String)} does for methods.
     *
     * @param name the function name
     * @return the function, or {@code null} when there is none of this name in minor version 0
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    public BuiltinSignature function(@NotNull final String name) {
        return this.function(name, 0);
    }

    /**
     * Finds a free function up to a minor version.
     *
     * @param name the function name
     * @param minor minor version of the language that the file uses
     * @return the function, or {@code null} when there is none of this name up to that version
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code minor} is negative
     * @since 0.2.0
     */
    @Nullable
    public BuiltinSignature function(@NotNull final String name, final int minor) {
        requireMinor(minor);
        final BuiltinSignature signature = this.callables.getOrDefault(BuiltinSignature.Receiver.PRELUDE, Map.of())
                .get(Objects.requireNonNull(name, "name"));
        return signature != null && signature.minor() <= minor ? signature : null;
    }

    /**
     * Returns the free functions.
     *
     * @param minor minor version of the language that the file uses
     * @return the immutable functions up to that version, sorted by name
     * @throws IllegalArgumentException if {@code minor} is negative
     * @since 0.2.0
     */
    @NotNull
    public @Unmodifiable List<BuiltinSignature> functions(final int minor) {
        requireMinor(minor);
        return this.callables.getOrDefault(BuiltinSignature.Receiver.PRELUDE, Map.of()).values().stream()
                .filter(signature -> signature.minor() <= minor)
                .sorted(Comparator.comparing(BuiltinSignature::name)).toList();
    }

    /**
     * Finds the declaration of a type by the name a script writes.
     *
     * <p>The answer says nothing about whether a file may write the name: {@code Option} and {@code Any} are declared
     * too. {@link CheckType#isBuiltInName(String)} decides that.
     *
     * @param writtenName the name; an alias such as {@code i32} gives the declaration of the alias
     * @return the declaration, or {@code null} when the library declares no type of this name
     * @throws NullPointerException if {@code writtenName} is {@code null}
     * @since 0.2.0
     */
    @Nullable
    public BuiltinDeclaration typeDeclaration(@NotNull final String writtenName) {
        return this.types.get(Objects.requireNonNull(writtenName, "writtenName"));
    }

    /**
     * Finds the declaration of a type.
     *
     * @param type the type; its arguments do not matter
     * @return the declaration, that of {@code Option} for {@code T?}, or {@code null} for a type that the library does
     *         not declare, such as a tuple, a function, or a type that a file declares under any name
     * @throws NullPointerException if {@code type} is {@code null}
     * @since 0.2.0
     */
    @Nullable
    public BuiltinDeclaration declarationOf(@NotNull final CheckType type) {
        final String name = switch (Objects.requireNonNull(type, "type").form()) {
            case LIST -> "List";
            case MAP -> "Map";
            case RESULT -> "Result";
            case OPTIONAL -> "Option";
            case SECTION -> "Section";
            case VALUE -> "Value";
            case NEVER -> "never";
            case ATOM -> type.declaration() == null && type.origin() == null
                    && type.atom().equals(XiniType.builtIn(type.atom().name())) ? type.atom().name() : null;
            case ERROR, VARIABLE, UNIT, TUPLE, FUNCTION -> null;
        };
        return name == null ? null : this.types.get(name);
    }

    /**
     * Finds the declaration of a constructor.
     *
     * @param name the name without its enum: {@code Some}, {@code None}, {@code Ok}, {@code Err}, or a variant of
     *        {@code Value} such as {@code Int}
     * @return the declaration, whose range is that of the enum, or {@code null} when no enum of the library has the
     *         variant
     * @throws NullPointerException if {@code name} is {@code null}
     * @since 0.2.0
     */
    @Nullable
    public BuiltinDeclaration constructorDeclaration(@NotNull final String name) {
        return this.constructors.get(Objects.requireNonNull(name, "name"));
    }

    /**
     * Finds the declaration of a member that every quantity type has.
     *
     * <p>These members have no signature here, because their types depend on the quantity type.
     *
     * @param name {@code count}, {@code ZERO}, {@code MIN} or {@code MAX}
     * @return the declaration, or {@code null} for another name
     * @throws NullPointerException if {@code name} is {@code null}
     * @since 0.2.0
     */
    @Nullable
    public BuiltinDeclaration quantityMember(@NotNull final String name) {
        return this.quantityMembers.get(Objects.requireNonNull(name, "name"));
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
     * @param minor newest minor version that counts
     * @return the signature, or {@code null}
     */
    @Nullable
    private static BuiltinSignature lookUp(
            @NotNull final Map<BuiltinSignature.Receiver, Map<String, BuiltinSignature>> index,
            @NotNull final CheckType type, @NotNull final String name, final int minor) {
        for (final Map.Entry<BuiltinSignature.Receiver, Map<String, BuiltinSignature>> entry : index.entrySet()) {
            final BuiltinSignature signature = entry.getValue().get(name);
            if (signature != null && signature.minor() <= minor && entry.getKey().accepts(type)) {
                return signature;
            }
        }
        return null;
    }

    /**
     * Collects everything at the receivers that accept a type.
     *
     * @param index signatures by receiver and name
     * @param type the type
     * @param minor newest minor version that counts
     * @return the signatures by name; of two with one name that of the nearer receiver
     * @since 0.2.0
     */
    @NotNull
    private static @Unmodifiable List<BuiltinSignature> collect(
            @NotNull final Map<BuiltinSignature.Receiver, Map<String, BuiltinSignature>> index,
            @NotNull final CheckType type, final int minor) {
        final Map<String, BuiltinSignature> found = new TreeMap<>();
        for (final Map.Entry<BuiltinSignature.Receiver, Map<String, BuiltinSignature>> entry : index.entrySet()) {
            if (entry.getKey().accepts(type)) {
                for (final BuiltinSignature signature : entry.getValue().values()) {
                    if (signature.minor() <= minor) {
                        found.putIfAbsent(signature.name(), signature);
                    }
                }
            }
        }
        return List.copyOf(found.values());
    }

    /**
     * Checks a minor version.
     *
     * @param minor the version
     * @return the version
     * @throws IllegalArgumentException if it is negative
     * @since 0.2.0
     */
    private static int requireMinor(final int minor) {
        if (minor < 0) {
            throw new IllegalArgumentException("minor must not be negative: " + minor);
        }
        return minor;
    }
}
