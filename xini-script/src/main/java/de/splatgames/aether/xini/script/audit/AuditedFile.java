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

package de.splatgames.aether.xini.script.audit;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.source.ContentHash;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Describes one file of a load: its script modes, its content hash, what it declares, which symbols it reads and
 * which of its keys are secret.
 *
 * <h2>Script modes</h2>
 * {@link #requested()} is the mode that the file's {@code #scripts} directive asks for, or the default when
 * {@link #requestWritten()} is {@code false}; {@link #grant()} is what the host grants the file, and
 * {@link #effective()} the stricter of the two, which decides whether the file's scripts are checked and run.
 *
 * <h2>Content hash</h2>
 * {@link #contentHash()} is the SHA-256 hash of the bytes that the resolver returned for the file, byte-order mark and
 * line endings included, before they were decoded. Two files with equal text in different encodings therefore have
 * different hashes. When the host supplied decoded text instead of bytes, {@link #rawBytes()} is {@code false} and the
 * hash is that of the text encoded again in its charset. The hash covers every file, including files with secret keys:
 * whoever knows the rest of such a file can test guesses of a short secret against it.
 *
 * <h2>Symbols and secrets</h2>
 * {@link #symbols()} lists every symbol that the file reads in a condition of any branch, in a symbol reference
 * {@code ${NAME}} or in a script, sorted by name; a symbol read only in a branch that is not taken is listed too,
 * because the file depends on it. A symbol that a secret key of any file of the load references is masked: its value
 * is {@code null} in every row. {@link #secrets()} lists the paths of the file's own definitions that are secret, by
 * their own marker or by a {@code secret} section header of any file, sorted.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @param resource the canonical identity of the file
 * @param rank the position of the file in the load; the root has the highest rank
 * @param level the language level that the file was read with
 * @param module the module name that the file declares, or {@code null}
 * @param requested the script mode that the file requests
 * @param requestWritten whether the file writes a {@code #scripts} directive
 * @param grant the script mode that the host grants the file
 * @param effective the script mode that applies to the file
 * @param contentHash the hash of the file's bytes, or {@code null} for a file without an image
 * @param rawBytes whether the hash was taken over the bytes as read
 * @param externs the host functions that the file declares, in file order
 * @param capabilities the capabilities that the file declares, sorted
 * @param symbols the symbols that the file reads, sorted by name
 * @param symbolReferences the keys whose value is one symbol reference, in file order
 * @param secrets the paths of the file's secret definitions, sorted
 * @param scripts the script sites of the file, in file order
 * @param truncated whether a load limit cut the keys of the file
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniAuditReport
 */
@ApiStatus.Experimental
public record AuditedFile(@NotNull ResourceId resource,
                          int rank,
                          @NotNull XiniLevel level,
                          @Nullable ModuleName module,
                          @NotNull ScriptMode requested,
                          boolean requestWritten,
                          @NotNull ScriptMode grant,
                          @NotNull ScriptMode effective,
                          @Nullable ContentHash contentHash,
                          boolean rawBytes,
                          @NotNull @Unmodifiable List<Extern> externs,
                          @NotNull @Unmodifiable List<String> capabilities,
                          @NotNull @Unmodifiable List<Symbol> symbols,
                          @NotNull @Unmodifiable List<SymbolReference> symbolReferences,
                          @NotNull @Unmodifiable List<XiniPath> secrets,
                          @NotNull @Unmodifiable List<AuditedScript> scripts,
                          boolean truncated) {

    /**
     * Validates the row and copies the lists.
     *
     * @throws NullPointerException if a component other than {@code module} or {@code contentHash} is {@code null},
     *         or a list contains {@code null}
     * @throws IllegalArgumentException if {@code rank} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AuditedFile {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(requested, "requested");
        Objects.requireNonNull(grant, "grant");
        Objects.requireNonNull(effective, "effective");
        if (rank < 0) {
            throw new IllegalArgumentException("rank must not be negative: " + rank);
        }
        externs = AuditRows.copy(externs, "externs");
        capabilities = AuditRows.copy(capabilities, "capabilities");
        symbols = AuditRows.copy(symbols, "symbols");
        symbolReferences = AuditRows.copy(symbolReferences, "symbolReferences");
        secrets = AuditRows.copy(secrets, "secrets");
        scripts = AuditRows.copy(scripts, "scripts");
    }

    /**
     * Compares the components.
     *
     * @param other the other object
     * @return {@code true} for a file row with equal components
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final AuditedFile that && this.resource.equals(that.resource)
                && this.rank == that.rank && this.level == that.level && Objects.equals(this.module, that.module)
                && this.requested == that.requested && this.requestWritten == that.requestWritten
                && this.grant == that.grant && this.effective == that.effective
                && Objects.equals(this.contentHash, that.contentHash) && this.rawBytes == that.rawBytes
                && this.externs.equals(that.externs) && this.capabilities.equals(that.capabilities)
                && this.symbols.equals(that.symbols) && this.symbolReferences.equals(that.symbolReferences)
                && this.secrets.equals(that.secrets) && this.scripts.equals(that.scripts)
                && this.truncated == that.truncated;
    }

    /**
     * Hashes the components, the enumerations by their ordinal.
     *
     * @return a hash that is equal in every run for equal rows
     */
    @Override
    @SuppressWarnings("EnumOrdinal")
    public int hashCode() {
        int result = this.resource.hashCode();
        result = 31 * result + this.rank;
        result = 31 * result + this.level.ordinal();
        result = 31 * result + Objects.hashCode(this.module);
        result = 31 * result + this.requested.ordinal();
        result = 31 * result + Boolean.hashCode(this.requestWritten);
        result = 31 * result + this.grant.ordinal();
        result = 31 * result + this.effective.ordinal();
        result = 31 * result + Objects.hashCode(this.contentHash);
        result = 31 * result + Boolean.hashCode(this.rawBytes);
        result = 31 * result + this.externs.hashCode();
        result = 31 * result + this.capabilities.hashCode();
        result = 31 * result + this.symbols.hashCode();
        result = 31 * result + this.symbolReferences.hashCode();
        result = 31 * result + this.secrets.hashCode();
        result = 31 * result + this.scripts.hashCode();
        return 31 * result + Boolean.hashCode(this.truncated);
    }

    /**
     * Returns the identity, the modes, the hash and the sizes of the lists.
     *
     * @return a diagnostic description that holds no value
     */
    @NotNull
    @Override
    public String toString() {
        return "AuditedFile[" + this.resource + ", rank=" + this.rank + ", level=" + this.level
                + (this.module == null ? "" : ", module=" + this.module) + ", requested="
                + this.requested.keyword() + (this.requestWritten ? "" : " (default)") + ", grant="
                + this.grant.keyword() + ", effective=" + this.effective.keyword() + ", hash="
                + (this.contentHash == null ? "none" : this.contentHash.hex()) + (this.rawBytes ? "" : " (text)")
                + ", externs=" + this.externs.size() + ", capabilities=" + this.capabilities
                + ", symbols=" + this.symbols.size() + ", symbolReferences=" + this.symbolReferences.size()
                + ", secrets=" + this.secrets + ", scripts=" + this.scripts.size()
                + (this.truncated ? ", truncated" : "") + "]";
    }

    /**
     * Describes one host function that a file declares with {@code extern fn}.
     *
     * @param name the name of the function
     * @param offset UTF-16 offset of the declaration in its file
     * @param line one-based line of the declaration
     * @param column one-based column of the declaration, in code points
     * @param declared the signature that the file declares
     * @param isVolatile whether the declaration is marked {@code @volatile}
     * @param bound whether the host grants a function of this signature
     * @param used whether a script of the file calls the function
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public record Extern(@NotNull String name,
                         int offset,
                         int line,
                         int column,
                         @NotNull FunctionSignature declared,
                         boolean isVolatile,
                         boolean bound,
                         boolean used) {

        /**
         * Validates the row.
         *
         * @throws NullPointerException if {@code name} or {@code declared} is {@code null}
         * @throws IllegalArgumentException if the offset is negative or the line or the column is below one
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Extern {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(declared, "declared");
            AuditRows.requirePosition(offset, line, column);
        }

        /**
         * Returns the name, the position, the signature and the flags.
         *
         * @return a diagnostic description
         */
        @NotNull
        @Override
        public String toString() {
            return "Extern[" + this.name + "@" + this.line + ":" + this.column + ", " + this.declared
                    + ", volatile=" + this.isVolatile + ", bound=" + this.bound + ", used=" + this.used + "]";
        }
    }

    /**
     * Describes one symbol that a file reads, with its value as the file sees it.
     *
     * <p>{@link #value()} is {@code null} when the symbol is undefined for the file or {@link #masked()}. A host
     * symbol's value is part of the row unless it is masked; {@link #toString()} never shows a value.
     *
     * @param name the name of the symbol
     * @param origin the layer that defines the symbol for the file, or {@code null} when it is undefined
     * @param defined whether the symbol is defined for the file
     * @param value the value as the file sees it, or {@code null}
     * @param masked whether a secret key of the load references the symbol
     * @param condition whether a condition of the file reads the symbol
     * @param reference whether a symbol reference {@code ${NAME}} of the file names the symbol
     * @param script whether a script of the file reads the symbol
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public record Symbol(@NotNull String name,
                         XiniSymbols.@Nullable Origin origin,
                         boolean defined,
                         @Nullable SymbolValue value,
                         boolean masked,
                         boolean condition,
                         boolean reference,
                         boolean script) {

        /**
         * Validates the row.
         *
         * @throws NullPointerException if {@code name} is {@code null}
         * @throws IllegalArgumentException if a value is given for a masked or undefined symbol, or an origin for an
         *         undefined one
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Symbol {
            Objects.requireNonNull(name, "name");
            if (value != null && (masked || !defined)) {
                throw new IllegalArgumentException("a masked or undefined symbol has no value");
            }
            if (origin != null && !defined) {
                throw new IllegalArgumentException("an undefined symbol has no origin");
            }
        }

        /**
         * Compares the components.
         *
         * @param other the other object
         * @return {@code true} for a symbol row with equal components
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other instanceof final Symbol that && this.name.equals(that.name) && this.origin == that.origin
                    && this.defined == that.defined && Objects.equals(this.value, that.value)
                    && this.masked == that.masked && this.condition == that.condition
                    && this.reference == that.reference && this.script == that.script;
        }

        /**
         * Hashes the components, the origin by its ordinal.
         *
         * @return a hash that is equal in every run for equal rows
         */
        @Override
        @SuppressWarnings("EnumOrdinal")
        public int hashCode() {
            int result = this.name.hashCode();
            result = 31 * result + (this.origin == null ? -1 : this.origin.ordinal());
            result = 31 * result + Boolean.hashCode(this.defined);
            result = 31 * result + Objects.hashCode(this.value);
            result = 31 * result + Boolean.hashCode(this.masked);
            result = 31 * result + Boolean.hashCode(this.condition);
            result = 31 * result + Boolean.hashCode(this.reference);
            return 31 * result + Boolean.hashCode(this.script);
        }

        /**
         * Returns the name, the origin and the flags, never the value.
         *
         * @return a diagnostic description
         */
        @NotNull
        @Override
        public String toString() {
            return "Symbol[" + this.name + ", origin=" + this.origin + ", defined=" + this.defined
                    + ", masked=" + this.masked + ", condition=" + this.condition + ", reference=" + this.reference
                    + ", script=" + this.script + "]";
        }
    }

    /**
     * Describes one key whose value is a single symbol reference {@code ${NAME}}, which is no script.
     *
     * @param path the path of the key
     * @param symbol the name of the symbol
     * @param offset UTF-16 offset of the key path in its file
     * @param line one-based line of the key path
     * @param column one-based column of the key path, in code points
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public record SymbolReference(@NotNull XiniPath path,
                                  @NotNull String symbol,
                                  int offset,
                                  int line,
                                  int column) {

        /**
         * Validates the row.
         *
         * @throws NullPointerException if {@code path} or {@code symbol} is {@code null}
         * @throws IllegalArgumentException if the offset is negative or the line or the column is below one
         */
        @SuppressWarnings("RequireJavadocComplete")
        public SymbolReference {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(symbol, "symbol");
            AuditRows.requirePosition(offset, line, column);
        }
    }
}
