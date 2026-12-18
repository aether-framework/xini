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

import java.util.Objects;

/**
 * Describes one definition of a key that replaces the definition of an earlier file.
 *
 * <p>For each path, the definitions are taken in the rank order of their files. A definition in another file than the
 * previous definition gives one row from that previous one; a second definition in the same file gives none. Three
 * files that define one key therefore give two rows.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @param path the path of the key
 * @param overridden the file whose definition is replaced
 * @param overriddenLine one-based line of the replaced definition's key
 * @param overriding the file of the replacing definition
 * @param offset UTF-16 offset of the replacing definition's key in {@code overriding}
 * @param line one-based line of the replacing definition's key
 * @param column one-based column of the replacing definition's key, in code points
 * @param mode the effective script mode of {@code overriding}
 * @param script whether the replacing value is a script or a function
 * @param refused whether the model refuses the replacement
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AuditedFile
 */
@ApiStatus.Experimental
public record AuditedOverride(@NotNull XiniPath path,
                              @NotNull ResourceId overridden,
                              int overriddenLine,
                              @NotNull ResourceId overriding,
                              int offset,
                              int line,
                              int column,
                              @NotNull ScriptMode mode,
                              boolean script,
                              boolean refused) {

    /**
     * Validates the row.
     *
     * @throws NullPointerException if a reference component is {@code null}
     * @throws IllegalArgumentException if the offset is negative or a line or the column is below one
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AuditedOverride {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(overridden, "overridden");
        Objects.requireNonNull(overriding, "overriding");
        Objects.requireNonNull(mode, "mode");
        AuditRows.requirePosition(offset, line, column);
        if (overriddenLine < 1) {
            throw new IllegalArgumentException("overriddenLine counts from one: " + overriddenLine);
        }
    }

    /**
     * Compares the components.
     *
     * @param other the other object
     * @return {@code true} for an override row with equal components
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final AuditedOverride that && this.path.equals(that.path)
                && this.overridden.equals(that.overridden) && this.overriddenLine == that.overriddenLine
                && this.overriding.equals(that.overriding) && this.offset == that.offset && this.line == that.line
                && this.column == that.column && this.mode == that.mode && this.script == that.script
                && this.refused == that.refused;
    }

    /**
     * Hashes the components, the mode by its ordinal.
     *
     * @return a hash that is equal in every run for equal rows
     */
    @Override
    @SuppressWarnings("EnumOrdinal")
    public int hashCode() {
        int result = this.path.hashCode();
        result = 31 * result + this.overridden.hashCode();
        result = 31 * result + this.overriddenLine;
        result = 31 * result + this.overriding.hashCode();
        result = 31 * result + this.offset;
        result = 31 * result + this.line;
        result = 31 * result + this.column;
        result = 31 * result + this.mode.ordinal();
        result = 31 * result + Boolean.hashCode(this.script);
        return 31 * result + Boolean.hashCode(this.refused);
    }

    /**
     * Returns the path, the two files with their positions and the flags.
     *
     * @return a diagnostic description
     */
    @NotNull
    @Override
    public String toString() {
        return "AuditedOverride[" + this.path + ", " + this.overridden + ":" + this.overriddenLine + " -> "
                + this.overriding + "@" + this.line + ":" + this.column + ", mode=" + this.mode.keyword()
                + ", script=" + this.script + ", refused=" + this.refused + "]";
    }
}
