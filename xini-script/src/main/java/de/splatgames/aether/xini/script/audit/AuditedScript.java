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
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Describes one script site of a file: a computed value, a function, a check, an item or a script block.
 *
 * <p>A site in a section has its {@link #path()}; {@link #owner()} and {@link #name()} are {@code null}. An item of a
 * {@code script { }} block has no path: {@link #name()} is its name and {@link #owner()} the type of its
 * {@code impl} block, or {@code null} for a top-level item. Constants are not listed. The position is the start of
 * the key path or of the item.
 *
 * <p>The lists name what the body uses directly, distinct and sorted: the host functions it calls, the capabilities
 * ({@code clock}, {@code random}, {@code env:NAME}, and {@code write} for a {@code mut fn} that writes), the keys it
 * writes and the symbols it reads. What it reaches through other functions is summarised by {@link #effects()}. A site
 * of a file whose scripts are not analysed has empty lists and {@link Effects#NONE}; {@link #analysed()} says which
 * case applies. The body itself is never part of the row.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @param file the file of the site
 * @param kind what the site is
 * @param path the path of a site in a section, or {@code null} for an item
 * @param owner the type of the {@code impl} block of a method, or {@code null}
 * @param name the name of an item, or {@code null} for a site in a section
 * @param offset UTF-16 offset of the site's start in its file
 * @param line one-based line of the site's start
 * @param column one-based column of the site's start, in code points
 * @param mode the effective script mode of the file
 * @param analysed whether the body was checked
 * @param secret whether the site is a secret definition or reads a secret
 * @param hostFunctions names of the host functions that the body calls directly
 * @param capabilities capabilities that the body uses directly
 * @param writes paths of the keys that the body writes directly
 * @param symbols names of the symbols that the body reads
 * @param effects what the body does directly or through what it calls
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AuditedFile
 */
@ApiStatus.Experimental
public record AuditedScript(@NotNull ResourceId file,
                            @NotNull Kind kind,
                            @Nullable XiniPath path,
                            @Nullable String owner,
                            @Nullable String name,
                            int offset,
                            int line,
                            int column,
                            @NotNull ScriptMode mode,
                            boolean analysed,
                            boolean secret,
                            @NotNull @Unmodifiable List<String> hostFunctions,
                            @NotNull @Unmodifiable List<String> capabilities,
                            @NotNull @Unmodifiable List<XiniPath> writes,
                            @NotNull @Unmodifiable List<String> symbols,
                            @NotNull Effects effects) {

    /**
     * Validates the row and copies the lists.
     *
     * @throws NullPointerException if a component other than {@code path}, {@code owner} or {@code name} is
     *         {@code null}, or a list contains {@code null}
     * @throws IllegalArgumentException if the offset is negative or the line or the column is below one
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AuditedScript {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(effects, "effects");
        AuditRows.requirePosition(offset, line, column);
        hostFunctions = AuditRows.copy(hostFunctions, "hostFunctions");
        capabilities = AuditRows.copy(capabilities, "capabilities");
        writes = AuditRows.copy(writes, "writes");
        symbols = AuditRows.copy(symbols, "symbols");
    }

    /**
     * Compares the components.
     *
     * @param other the other object
     * @return {@code true} for a script row with equal components
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final AuditedScript that && this.file.equals(that.file) && this.kind == that.kind
                && Objects.equals(this.path, that.path) && Objects.equals(this.owner, that.owner)
                && Objects.equals(this.name, that.name) && this.offset == that.offset && this.line == that.line
                && this.column == that.column && this.mode == that.mode && this.analysed == that.analysed
                && this.secret == that.secret && this.hostFunctions.equals(that.hostFunctions)
                && this.capabilities.equals(that.capabilities) && this.writes.equals(that.writes)
                && this.symbols.equals(that.symbols) && this.effects.equals(that.effects);
    }

    /**
     * Hashes the components, the enumerations by their ordinal.
     *
     * @return a hash that is equal in every run for equal rows
     */
    @Override
    @SuppressWarnings("EnumOrdinal")
    public int hashCode() {
        int result = this.file.hashCode();
        result = 31 * result + this.kind.ordinal();
        result = 31 * result + Objects.hashCode(this.path);
        result = 31 * result + Objects.hashCode(this.owner);
        result = 31 * result + Objects.hashCode(this.name);
        result = 31 * result + this.offset;
        result = 31 * result + this.line;
        result = 31 * result + this.column;
        result = 31 * result + this.mode.ordinal();
        result = 31 * result + Boolean.hashCode(this.analysed);
        result = 31 * result + Boolean.hashCode(this.secret);
        result = 31 * result + this.hostFunctions.hashCode();
        result = 31 * result + this.capabilities.hashCode();
        result = 31 * result + this.writes.hashCode();
        result = 31 * result + this.symbols.hashCode();
        return 31 * result + this.effects.hashCode();
    }

    /**
     * Returns the names, the position and the flags of the site.
     *
     * @return a diagnostic description
     */
    @NotNull
    @Override
    public String toString() {
        return "AuditedScript[" + this.file + "@" + this.line + ":" + this.column + ", " + this.kind
                + (this.path == null ? "" : ", path=" + this.path)
                + (this.owner == null ? "" : ", owner=" + this.owner)
                + (this.name == null ? "" : ", name=" + this.name)
                + ", mode=" + this.mode.keyword() + ", analysed=" + this.analysed + ", secret=" + this.secret
                + ", hostFunctions=" + this.hostFunctions + ", capabilities=" + this.capabilities
                + ", writes=" + this.writes + ", symbols=" + this.symbols + ", " + this.effects + "]";
    }

    /**
     * Classifies a script site.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Kind {
        /**
         * A computed value {@code ${ ... }} of a key.
         */
        COMPUTED,
        /**
         * A function {@code fn} in a section.
         */
        FUNCTION,
        /**
         * A function {@code mut fn} in a section, which may change keys.
         */
        MUT_FUNCTION,
        /**
         * A check in a section.
         */
        CHECK,
        /**
         * A function item of a {@code script { }} block.
         */
        ITEM_FUNCTION,
        /**
         * A method of an {@code impl} block.
         */
        METHOD,
        /**
         * A {@code script { }} block of a file whose scripts are not analysed.
         */
        SCRIPT_BLOCK
    }

    /**
     * Summarises what a body does directly or through the functions it calls.
     *
     * @param readsSecret whether the body reads a secret
     * @param readsDynamically whether the body reads keys by a path computed at run time
     * @param usesHost whether the body calls a host function
     * @param isVolatile whether the result can differ between two runs on equal keys, through a capability or a
     *        volatile host function
     * @param writesOpen whether the body writes keys that are not known before it runs; the keys that a body writes
     *        by a name it spells are listed in {@link AuditedScript#writes()} instead, and this flag is {@code false}
     *        while the language cannot write a key by a path computed at run time
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public record Effects(boolean readsSecret,
                          boolean readsDynamically,
                          boolean usesHost,
                          boolean isVolatile,
                          boolean writesOpen) {

        /**
         * The effects of a body that does none of these things, and of a site that was not analysed.
         */
        @NotNull
        public static final Effects NONE = new Effects(false, false, false, false, false);

        /**
         * Returns the flags that are set.
         *
         * @return a diagnostic description
         */
        @NotNull
        @Override
        public String toString() {
            final StringBuilder text = new StringBuilder("Effects[");
            final int start = text.length();
            flag(text, start, this.readsSecret, "readsSecret");
            flag(text, start, this.readsDynamically, "readsDynamically");
            flag(text, start, this.usesHost, "usesHost");
            flag(text, start, this.isVolatile, "isVolatile");
            flag(text, start, this.writesOpen, "writesOpen");
            return text.append(']').toString();
        }

        /**
         * Appends the name of a flag that is set.
         *
         * @param text the text so far
         * @param start the length of the text before the first flag
         * @param set whether the flag is set
         * @param name the name of the flag
         */
        private static void flag(@NotNull final StringBuilder text, final int start, final boolean set,
                                 @NotNull final String name) {
            if (set) {
                text.append(text.length() == start ? "" : ", ").append(name);
            }
        }
    }
}
