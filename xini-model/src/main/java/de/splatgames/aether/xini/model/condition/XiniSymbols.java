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

package de.splatgames.aether.xini.model.condition;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Holds immutable conditional symbols in file, host, and built-in lookup layers.
 *
 * <p>Lookup checks a file definition first, then a file removal, then the host layer, and finally the built-in layer.
 * Names are case-sensitive ASCII dotted identifiers. A file layer is replaced as one operation after conditional
 * evaluation; it never crosses an include boundary.
 *
 * <h2>Defining host symbols</h2>
 * A host starts from {@link #builder()}, defines only the values it grants to a load, and explicitly marks any symbol a
 * file may change. No environment variable is read by this API.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=hostSymbols :
 * final XiniSymbols symbols = XiniSymbols.builder()
 *         .define("PROFILE", "prod")
 *         .define("DEBUG")
 *         .overridable("DEBUG")
 *         .build();
 * return ((SymbolValue.Constant) symbols.find("PROFILE")).literal()
 *         + ":" + symbols.isOverridable("DEBUG");
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Symbol tables are immutable and thread-safe. Builders are mutable and confined to one thread. Lookup is logarithmic
 * in a layer's size; {@link #names()} is already sorted and requires no sorting at use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SymbolValue
 */
@ApiStatus.Experimental
public final class XiniSymbols {

    /**
     * Implementation version exposed by the language-version-1 built-in set.
     */
    static final String IMPLEMENTATION = "0.2.0";

    /**
     * Namespaces that a file cannot define or remove.
     */
    @NotNull
    private static final Set<String> RESERVED = Set.of("xini", "os", "java", "file", "env");

    /**
     * Definitions made by the file.
     */
    @NotNull
    private final Map<String, SymbolValue> file;
    /**
     * Names hidden by the file.
     */
    @NotNull
    private final Set<String> undefined;
    /**
     * Definitions granted by the host.
     */
    @NotNull
    private final Map<String, SymbolValue> host;
    /**
     * Host symbols that a file may change.
     */
    @NotNull
    private final Set<String> overridable;
    /**
     * Platform and language built-ins.
     */
    @NotNull
    private final Map<String, SymbolValue> builtIns;
    /**
     * Visible names in natural order.
     */
    @NotNull
    private final List<String> names;

    /**
     * Stores copied, naturally ordered layers.
     *
     * @param file file definitions
     * @param undefined file removals
     * @param host host definitions
     * @param overridable host override grants
     * @param builtIns built-in definitions
     */
    private XiniSymbols(@NotNull final Map<String, SymbolValue> file, @NotNull final Set<String> undefined,
                        @NotNull final Map<String, SymbolValue> host, @NotNull final Set<String> overridable,
                        @NotNull final Map<String, SymbolValue> builtIns) {
        this.file = immutableMap(file, "file");
        this.undefined = immutableNames(undefined, "undefined");
        this.host = immutableMap(host, "host");
        this.overridable = immutableNames(overridable, "overridable");
        this.builtIns = immutableMap(builtIns, "builtIns");
        final TreeSet<String> visible = new TreeSet<>(this.builtIns.keySet());
        visible.addAll(this.host.keySet());
        visible.removeAll(this.undefined);
        visible.addAll(this.file.keySet());
        this.names = List.copyOf(visible);
    }

    /**
     * Creates a host builder initialized with facts of the running platform.
     *
     * <p>The operating-system name, architecture, and Java feature version are captured exactly once by this call.
     *
     * @return a new builder without host-defined symbols
     */
    @NotNull
    @Contract(value = "-> new")
    public static Builder builder() {
        return new Builder().platform(System.getProperty("os.name", ""), System.getProperty("os.arch", ""),
                Runtime.version().feature());
    }

    /**
     * Returns a symbol table containing only built-ins of the running platform.
     *
     * <p>The platform facts are captured during this call. The result is structurally equal to
     * {@code builder().build()} made from the same captured facts.
     *
     * @return a new immutable platform table
     */
    @NotNull
    @Contract(value = "-> new")
    public static XiniSymbols platform() {
        return builder().build();
    }

    /**
     * Creates a symbol table containing only a pinned built-in platform.
     *
     * @param osName operating-system name used by {@code os.name} and family derivation
     * @param osArch architecture text used by {@code os.arch}
     * @param javaFeature positive Java feature version used by {@code java.version}
     * @return a new immutable platform table
     * @throws NullPointerException if a text argument is {@code null}
     * @throws IllegalArgumentException if a text argument contains an unpaired surrogate or {@code javaFeature} is
     *                                  below
     *                                  one
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static XiniSymbols of(@NotNull final String osName, @NotNull final String osArch,
                                 @Range(from = 1, to = Integer.MAX_VALUE) final int javaFeature) {
        return new Builder().platform(osName, osArch, javaFeature).build();
    }

    /**
     * Reports whether text is a complete language-version-1 symbol name.
     *
     * <p>A name is at most 255 UTF-16 units and consists of ASCII identifier parts separated by one dot. The complete
     * names {@code true}, {@code false}, and {@code defined} are excluded. Reserved namespaces remain valid names.
     *
     * @param name candidate text
     * @return whether the text is a valid symbol name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isValidName(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        if (name.isEmpty() || name.length() > 255 || name.equals("true") || name.equals("false")
                || name.equals("defined")) {
            return false;
        }
        boolean first = true;
        for (int index = 0; index < name.length(); index++) {
            final char current = name.charAt(index);
            if (current == '.') {
                if (first || index + 1 == name.length()) {
                    return false;
                }
                first = true;
                continue;
            }
            final boolean letter = (current >= 'A' && current <= 'Z')
                    || (current >= 'a' && current <= 'z');
            if (first) {
                if (!letter && current != '_') {
                    return false;
                }
                first = false;
            } else if (!letter && current != '_' && (current < '0' || current > '9')) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether a valid name starts in a namespace reserved from file directives.
     *
     * @param name valid or invalid candidate name
     * @return whether the first dotted part is {@code xini}, {@code os}, {@code java}, {@code file}, or {@code env}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isReservedForFiles(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        final int dot = name.indexOf('.');
        return RESERVED.contains(dot < 0 ? name : name.substring(0, dot));
    }

    /**
     * Finds the visible value after applying file definitions and removals.
     *
     * @param name valid symbol name to find
     * @return visible value, or {@code null} when undefined
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is invalid
     */
    @Nullable
    @Contract(pure = true)
    public SymbolValue find(@NotNull final String name) {
        requireName(name);
        final SymbolValue local = this.file.get(name);
        if (local != null) {
            return local;
        }
        if (this.undefined.contains(name)) {
            return null;
        }
        final SymbolValue supplied = this.host.get(name);
        return supplied == null ? this.builtIns.get(name) : supplied;
    }

    /**
     * Reports whether a name resolves to a visible value.
     *
     * @param name valid symbol name to inspect
     * @return whether {@link #find(String)} is non-null
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is invalid
     */
    @Contract(pure = true)
    public boolean isDefined(@NotNull final String name) {
        return this.find(name) != null;
    }

    /**
     * Returns the layer that supplies a visible symbol.
     *
     * @param name valid symbol name to inspect
     * @return supplying layer, or {@code null} when undefined
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is invalid
     */
    @Nullable
    @Contract(pure = true)
    public Origin originOf(@NotNull final String name) {
        requireName(name);
        if (this.file.containsKey(name)) {
            return Origin.FILE;
        }
        if (this.undefined.contains(name)) {
            return null;
        }
        if (this.host.containsKey(name)) {
            return Origin.HOST;
        }
        return this.builtIns.containsKey(name) ? Origin.BUILT_IN : null;
    }

    /**
     * Reports whether the host lets a file change a supplied or built-in symbol.
     *
     * <p>A file definition hides the grant and returns {@code false}. A file removal retains the grant so a later
     * definition in the same file can replace the host value.
     *
     * @param name valid symbol name to inspect
     * @return whether a host override grant applies
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is invalid
     */
    @Contract(pure = true)
    public boolean isOverridable(@NotNull final String name) {
        requireName(name);
        return !this.file.containsKey(name) && this.overridable.contains(name)
                && (this.host.containsKey(name) || this.builtIns.containsKey(name));
    }

    /**
     * Returns visible symbol names in natural string order.
     *
     * @return immutable sorted name list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<String> names() {
        return this.names;
    }

    /**
     * Returns the number of visible symbols.
     *
     * @return visible symbol count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int size() {
        return this.names.size();
    }

    /**
     * Replaces the complete file layer while retaining host and built-in layers.
     *
     * <p>Arguments are defensively copied. A name in both arguments remains defined. Cost is linear in the argument
     * sizes, with logarithmic insertion into naturally ordered copies.
     *
     * @param defined complete file definitions
     * @param undefined complete set of names removed by the file
     * @return a new immutable symbol table
     * @throws NullPointerException if an argument, name, or value is {@code null}
     * @throws IllegalArgumentException if a name is invalid
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public XiniSymbols withFileDefinitions(@NotNull final Map<String, SymbolValue> defined,
                                           @NotNull final Set<String> undefined) {
        return new XiniSymbols(Objects.requireNonNull(defined, "defined"),
                Objects.requireNonNull(undefined, "undefined"), this.host, this.overridable, this.builtIns);
    }

    /**
     * Replaces the minor language version that the built-in symbol {@code xini.minor} tells.
     *
     * <p>A table describes minor version 0 until a file names another one. All other symbols stay as they are, and a
     * host definition of {@code xini.minor} still hides the built-in one.
     *
     * @param minor minor version that the header of the file names
     * @return a table with that version, or this table if it already has it
     * @throws IllegalArgumentException if {@code minor} is negative
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract(pure = true)
    public XiniSymbols withMinor(@Range(from = 0, to = Integer.MAX_VALUE) final int minor) {
        if (minor < 0) {
            throw new IllegalArgumentException("minor must not be negative: " + minor);
        }
        final SymbolValue version = SymbolValue.ofLong(minor);
        if (version.equals(this.builtIns.get("xini.minor"))) {
            return this;
        }
        final Map<String, SymbolValue> replaced = new TreeMap<>(this.builtIns);
        replaced.put("xini.minor", version);
        return new XiniSymbols(this.file, this.undefined, this.host, this.overridable, replaced);
    }

    /**
     * Creates a mutable host-layer builder retaining this table's host grants and pinned platform.
     *
     * <p>File definitions and removals are intentionally omitted because builders describe host input.
     *
     * @return a new thread-confined builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public Builder toBuilder() {
        return new Builder(this.host, this.overridable, this.builtIns);
    }

    /**
     * Compares all three layers, file removals, and host override grants.
     *
     * @param other candidate value
     * @return structural equality
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final XiniSymbols that
                && this.file.equals(that.file) && this.undefined.equals(that.undefined)
                && this.host.equals(that.host) && this.overridable.equals(that.overridable)
                && this.builtIns.equals(that.builtIns));
    }

    /**
     * Hashes all layers, file removals, and host override grants.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        int result = this.file.hashCode();
        result = 31 * result + this.undefined.hashCode();
        result = 31 * result + this.host.hashCode();
        result = 31 * result + this.overridable.hashCode();
        return 31 * result + this.builtIns.hashCode();
    }

    /**
     * Returns layer counts without exposing names or values.
     *
     * @return bounded non-secret summary
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniSymbols[" + this.file.size() + " file, " + this.host.size() + " host, "
                + this.builtIns.size() + " built-in]";
    }

    /**
     * Copies and validates one symbol map in natural order.
     *
     * @param source source map
     * @param parameter parameter name for null failures
     * @return immutable naturally ordered map
     * @throws NullPointerException if {@code source} or an entry is {@code null}
     * @throws IllegalArgumentException if an entry key is not a valid symbol name
     */
    @NotNull
    private static Map<String, SymbolValue> immutableMap(@NotNull final Map<String, SymbolValue> source,
                                                         @NotNull final String parameter) {
        Objects.requireNonNull(source, parameter);
        final TreeMap<String, SymbolValue> result = new TreeMap<>();
        for (final Map.Entry<String, SymbolValue> entry : source.entrySet()) {
            final String name = requireName(Objects.requireNonNull(entry.getKey(), parameter + " key"));
            result.put(name, Objects.requireNonNull(entry.getValue(), parameter + " value"));
        }
        return Collections.unmodifiableMap(result);
    }

    /**
     * Copies and validates one name set in natural order.
     *
     * @param source source set
     * @param parameter parameter name for null failures
     * @return immutable naturally ordered set
     * @throws NullPointerException if {@code source} or an element is {@code null}
     * @throws IllegalArgumentException if an element is not a valid symbol name
     */
    @NotNull
    private static Set<String> immutableNames(@NotNull final Set<String> source,
                                              @NotNull final String parameter) {
        Objects.requireNonNull(source, parameter);
        final TreeSet<String> result = new TreeSet<>();
        for (final String name : source) {
            result.add(requireName(Objects.requireNonNull(name, parameter + " element")));
        }
        return Collections.unmodifiableSet(result);
    }

    /**
     * Validates one public symbol-name argument.
     *
     * @param name candidate name
     * @return the same valid name
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is invalid
     */
    @NotNull
    private static String requireName(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        if (!isValidName(name)) {
            throw new IllegalArgumentException("invalid symbol name");
        }
        return name;
    }

    /**
     * Builds the seven language-version-1 built-ins from pinned platform facts.
     *
     * @param osName operating-system name
     * @param osArch architecture text
     * @param javaFeature Java feature version
     * @return naturally ordered mutable map owned by the caller
     * @throws NullPointerException if {@code osName} or {@code osArch} is {@code null}
     * @throws IllegalArgumentException if text is malformed UTF-16 or {@code javaFeature} is less than 1
     */
    @NotNull
    private static Map<String, SymbolValue> builtIns(@NotNull final String osName, @NotNull final String osArch,
                                                     final int javaFeature) {
        validateText(osName, "osName");
        validateText(osArch, "osArch");
        if (javaFeature < 1) {
            throw new IllegalArgumentException("javaFeature must be at least 1: " + javaFeature);
        }
        final Map<String, SymbolValue> result = new TreeMap<>();
        result.put("java.version", SymbolValue.ofLong(javaFeature));
        result.put("os.arch", SymbolValue.ofString(osArch));
        result.put("os.family", SymbolValue.ofString(family(osName)));
        result.put("os.name", SymbolValue.ofString(osName));
        result.put("xini.impl", SymbolValue.ofString(IMPLEMENTATION));
        result.put("xini.minor", SymbolValue.ofLong(0));
        result.put("xini.version", SymbolValue.ofLong(1));
        return result;
    }

    /**
     * Rejects null and malformed host text with the public parameter name.
     *
     * @param value candidate text
     * @param parameter parameter name
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} is malformed UTF-16
     */
    private static void validateText(@NotNull final String value, @NotNull final String parameter) {
        Objects.requireNonNull(value, parameter);
        try {
            SymbolValue.ofString(value);
        } catch (final IllegalArgumentException malformed) {
            throw new IllegalArgumentException(parameter + " must be well-formed UTF-16", malformed);
        }
    }

    /**
     * Derives the stable operating-system family keyword.
     *
     * @param osName operating-system name
     * @return {@code windows}, {@code linux}, {@code macos}, {@code unix}, or {@code other}
     */
    @NotNull
    private static String family(@NotNull final String osName) {
        final String folded = osName.toLowerCase(Locale.ROOT);
        if (folded.startsWith("windows")) {
            return "windows";
        }
        if (folded.startsWith("linux")) {
            return "linux";
        }
        if (folded.startsWith("mac") || folded.startsWith("darwin")) {
            return "macos";
        }
        if (folded.contains("nix") || folded.contains("aix") || folded.contains("bsd")
                || folded.contains("sunos") || folded.contains("solaris") || folded.equals("hp-ux")) {
            return "unix";
        }
        return "other";
    }

    /**
     * Identifies the layer that supplies a visible symbol.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Origin {
        /**
         * Definition made by the current file.
         */
        FILE,
        /**
         * Definition supplied by the host.
         */
        HOST,
        /**
         * Language or platform built-in.
         */
        BUILT_IN
    }

    /**
     * Builds host definitions, override grants, and pinned platform facts.
     *
     * <p>A later definition of the same name replaces the earlier value. Reserved namespaces are accepted for host
     * definitions. Builders are mutable and confined to one thread; built tables are immutable and independent.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    @CheckReturnValue
    public static final class Builder {
        /**
         * Mutable host layer.
         */
        @NotNull
        private final Map<String, SymbolValue> host;
        /**
         * Mutable override-grant set.
         */
        @NotNull
        private final Set<String> overridable;
        /**
         * Mutable pinned built-in layer.
         */
        @NotNull
        private Map<String, SymbolValue> builtIns;

        /**
         * Creates an empty host builder without selecting platform facts.
         */
        private Builder() {
            this.host = new TreeMap<>();
            this.overridable = new TreeSet<>();
            this.builtIns = new TreeMap<>();
        }

        /**
         * Copies one immutable table's host configuration.
         *
         * @param host host symbols
         * @param overridable override grants
         * @param builtIns pinned built-ins
         */
        private Builder(@NotNull final Map<String, SymbolValue> host, @NotNull final Set<String> overridable,
                        @NotNull final Map<String, SymbolValue> builtIns) {
            this.host = new TreeMap<>(host);
            this.overridable = new TreeSet<>(overridable);
            this.builtIns = new TreeMap<>(builtIns);
        }

        /**
         * Defines a boolean symbol with value {@code true}.
         *
         * @param name valid symbol name
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         * @throws IllegalArgumentException if {@code name} is invalid
         */
        @NotNull
        public Builder define(@NotNull final String name) {
            return this.define(name, true);
        }

        /**
         * Defines or replaces a boolean symbol.
         *
         * @param name valid symbol name
         * @param value boolean payload
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         * @throws IllegalArgumentException if {@code name} is invalid
         */
        @NotNull
        public Builder define(@NotNull final String name, final boolean value) {
            return this.define(name, SymbolValue.ofBool(value));
        }

        /**
         * Defines a symbol as the one-character string of a {@code char}, so that a {@code char} never widens to an
         * integer symbol.
         *
         * @param name symbol name
         * @param value character
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         * @throws IllegalArgumentException if {@code name} is not a symbol name or {@code value} is an unpaired
         *                                  surrogate
         * @since 0.2.0
         */
        @NotNull
        public Builder define(@NotNull final String name, final char value) {
            return this.define(name, String.valueOf(value));
        }

        /**
         * Defines or replaces a signed integer symbol.
         *
         * @param name valid symbol name
         * @param value signed 64-bit payload
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         * @throws IllegalArgumentException if {@code name} is invalid
         */
        @NotNull
        public Builder define(@NotNull final String name, final long value) {
            return this.define(name, SymbolValue.ofLong(value));
        }

        /**
         * Defines or replaces a string symbol.
         *
         * @param name valid symbol name
         * @param value well-formed UTF-16 payload
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code name} is invalid or {@code value} contains an unpaired surrogate
         */
        @NotNull
        public Builder define(@NotNull final String name, @NotNull final String value) {
            return this.define(name, SymbolValue.ofString(value));
        }

        /**
         * Defines or replaces a typed symbol.
         *
         * @param name valid symbol name
         * @param value typed value
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code name} is invalid
         */
        @NotNull
        public Builder define(@NotNull final String name, @NotNull final SymbolValue value) {
            this.host.put(requireName(name), Objects.requireNonNull(value, "value"));
            return this;
        }

        /**
         * Lets a file define or remove one host or built-in name.
         *
         * <p>The mark may precede the corresponding host definition. It has no effect for an unrelated unknown name.
         *
         * @param name valid symbol name
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         * @throws IllegalArgumentException if {@code name} is invalid
         */
        @NotNull
        public Builder overridable(@NotNull final String name) {
            this.overridable.add(requireName(name));
            return this;
        }

        /**
         * Replaces all platform-dependent built-ins.
         *
         * @param osName operating-system name
         * @param osArch architecture text
         * @param javaFeature positive Java feature version
         * @return this builder
         * @throws NullPointerException if a text argument is {@code null}
         * @throws IllegalArgumentException if a text argument contains an unpaired surrogate or {@code javaFeature} is
         *                                  below one
         */
        @NotNull
        public Builder platform(@NotNull final String osName, @NotNull final String osArch,
                                @Range(from = 1, to = Integer.MAX_VALUE) final int javaFeature) {
            this.builtIns = builtIns(osName, osArch, javaFeature);
            return this;
        }

        /**
         * Builds an immutable table from copied host definitions and grants.
         *
         * @return a new immutable symbol table without file definitions
         */
        @NotNull
        @Contract(value = "-> new", pure = true)
        public XiniSymbols build() {
            return new XiniSymbols(Map.of(), Set.of(), this.host, this.overridable, this.builtIns);
        }
    }
}
