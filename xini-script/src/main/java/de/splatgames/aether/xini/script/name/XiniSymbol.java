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

package de.splatgames.aether.xini.script.name;

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.Symbol;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.condition.SymbolType;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents declarations and declaration descriptors used by XINI script analysis.
 *
 * <p>Names are stored in NFC and compared exactly. Item symbols identify one accepted declaration or a capability
 * descriptor, constants represent conditional symbols without retaining their values, and imports bind a local name to
 * a public target declaration. Capability descriptors are retained only in {@link ScriptItems#capabilities()} and must
 * never be entered into a name-resolution scope. XINI does not apply hygiene, so the inherited root syntax context is
 * used.
 *
 * <h2>Security</h2>
 * A constant records only its type and supplying layer. It never retains or renders the symbol value, including a host
 * value that the host masks.
 *
 * <h2>Thread safety</h2>
 * All permitted records are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ScriptScopes
 */
@ApiStatus.Experimental
public sealed interface XiniSymbol extends Symbol permits XiniSymbol.Item, XiniSymbol.Constant, XiniSymbol.Import {

    /**
     * Identifies one script item declaration or capability descriptor.
     *
     * @param name NFC declaration name
     * @param kind declaration kind; capability items are descriptors and must not be entered into a scope
     * @param file declaring file identity
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Item(@NotNull Name name, @NotNull ItemKind kind, @NotNull ResourceId file) implements XiniSymbol {

        /**
         * Validates the declaration identity.
         *
         * @throws NullPointerException if a component is {@code null}
         * @throws IllegalArgumentException if the name is not NFC
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Item {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(file, "file");
            requireNormalized(name);
        }

        /**
         * Returns the namespace selected by the item kind.
         *
         * @return declaration namespace
         */
        @NotNull
        @Override
        public XiniNamespace namespace() {
            return this.kind.namespace();
        }

        /**
         * Compares the declaration's normalized name, kind, and file identity.
         *
         * @param other candidate value
         * @return whether all components are equal
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof final Item that && this.name.equals(that.name)
                    && this.kind == that.kind && this.file.equals(that.file));
        }

        /**
         * Hashes structural components without using enum identity hashes.
         *
         * @return deterministic structural hash
         */
        @SuppressWarnings("EnumOrdinal")
        @Override
        public int hashCode() {
            int result = this.name.hashCode();
            result = 31 * result + this.kind.ordinal();
            return 31 * result + this.file.hashCode();
        }
    }

    /**
     * Represents a typed conditional symbol as a constant of the file scope.
     *
     * @param name NFC symbol name that follows the conditional-symbol grammar
     * @param type symbol value type
     * @param origin layer supplying the symbol
     * @param file file in whose scope the constant is visible
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Constant(@NotNull Name name, @NotNull SymbolType type, @NotNull XiniSymbols.Origin origin,
                    @NotNull ResourceId file) implements XiniSymbol {

        /**
         * Validates the value-free symbol description.
         *
         * @throws NullPointerException if a component is {@code null}
         * @throws IllegalArgumentException if the name is not NFC or is not a valid conditional-symbol name
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Constant {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(origin, "origin");
            Objects.requireNonNull(file, "file");
            requireNormalized(name);
            if (!XiniSymbols.isValidName(name.text())) {
                throw new IllegalArgumentException("name must follow the conditional-symbol grammar");
            }
        }

        /**
         * Returns the value namespace used by all conditional symbols.
         *
         * @return {@link XiniNamespace#VALUE}
         */
        @NotNull
        @Override
        public XiniNamespace namespace() {
            return XiniNamespace.VALUE;
        }

        /**
         * Compares the value-free symbol name, type, origin, and file identity.
         *
         * @param other candidate value
         * @return whether all components are equal
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof final Constant that && this.name.equals(that.name)
                    && this.type == that.type && this.origin == that.origin && this.file.equals(that.file));
        }

        /**
         * Hashes structural components without using enum identity hashes.
         *
         * @return deterministic structural hash
         */
        @SuppressWarnings("EnumOrdinal")
        @Override
        public int hashCode() {
            int result = this.name.hashCode();
            result = 31 * result + this.type.ordinal();
            result = 31 * result + this.origin.ordinal();
            return 31 * result + this.file.hashCode();
        }

        /**
         * Returns a bounded value-free symbol description.
         *
         * @return name, type keyword, and supplying layer without a symbol value
         */
        @NotNull
        @Override
        public String toString() {
            return "Constant[name=" + this.name + ", type=" + this.type.keyword() + ", origin=" + this.origin + ']';
        }
    }

    /**
     * Binds one local import name to an item declared by another visible file.
     *
     * @param name NFC local name, either the target name or a written alias
     * @param target imported target declaration
     * @param file importing file identity
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Import(@NotNull Name name, @NotNull Item target, @NotNull ResourceId file) implements XiniSymbol {

        /**
         * Validates the local import binding.
         *
         * @throws NullPointerException if a component is {@code null}
         * @throws IllegalArgumentException if the local name is not NFC
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Import {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(file, "file");
            requireNormalized(name);
        }

        /**
         * Returns the namespace of the imported target.
         *
         * @return target namespace
         */
        @NotNull
        @Override
        public XiniNamespace namespace() {
            return this.target.kind().namespace();
        }

        /**
         * Compares the local name, target declaration, and importing file identity.
         *
         * @param other candidate value
         * @return whether all components are equal
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof final Import that && this.name.equals(that.name)
                    && this.target.equals(that.target) && this.file.equals(that.file));
        }

        /**
         * Hashes structural components without using an enum identity hash indirectly.
         *
         * @return deterministic structural hash
         */
        @SuppressWarnings("EnumOrdinal")
        @Override
        public int hashCode() {
            int result = this.name.hashCode();
            result = 31 * result + this.target.hashCode();
            return 31 * result + this.file.hashCode();
        }
    }

    /**
     * Requires the text of a framework name to be NFC.
     *
     * @param name name to validate
     * @throws IllegalArgumentException if the name is not NFC
     */
    private static void requireNormalized(@NotNull final Name name) {
        if (!ScriptIdentifiers.isNormalized(name.text())) {
            throw new IllegalArgumentException("name must be NFC");
        }
    }
}
