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

package de.splatgames.aether.xini.store.export;

import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.entry.ScriptReference;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Supplies the values an export cannot read from the resolved snapshot: the in-memory value of a volatile key and the
 * evaluated value of a computed key.
 *
 * <p>The store evaluates no script and holds no live values, so a caller that has them passes them through this
 * interface. {@link #NONE} supplies nothing: volatile keys then contribute their file value, and a computed key that is
 * to be evaluated makes the export fail with {@code XINI4101}.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>{@link #current(ResolvedEntry)} is called only under
 *       {@link XiniExport.VolatileValues#CURRENT}, for entries that carry the {@code volatile} modifier and are not
 *       computed. {@code null} means that the supplier has no value, and the file value is written.</li>
 *   <li>{@link #evaluate(ResolvedEntry)} is called only under {@link XiniExport.Computed#EVALUATE}, for computed
 *       entries that are not masked and whose file runs under script mode {@code allow}. The result must be a data
 *       value; {@code null} or a script value makes the export fail with {@code XINI4101}.</li>
 *   <li>A returned secret carrier is unwrapped. Whether a value is masked is decided by the entry, never by the
 *       carrier that is returned.</li>
 *   <li>An exception thrown by an implementation propagates unchanged through the export.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * An export calls its supplier from the calling thread only. {@link #NONE} is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniExporter
 */
@ApiStatus.Experimental
@ApiStatus.OverrideOnly
public interface ExportValues {

    /**
     * A supplier that supplies nothing.
     */
    @NotNull
    ExportValues NONE = new ExportValues() {
        @Override
        @SuppressWarnings("RequireJavadocPresent")
        public @Nullable XiniValue current(@NotNull final ResolvedEntry entry) {
            Objects.requireNonNull(entry, "entry");
            return null;
        }

        @Override
        @SuppressWarnings("RequireJavadocPresent")
        public @Nullable XiniValue evaluate(@NotNull final ResolvedEntry entry) {
            Objects.requireNonNull(entry, "entry");
            return null;
        }

        @NotNull
        @Override
        @SuppressWarnings("RequireJavadocPresent")
        public String toString() {
            return "ExportValues.NONE";
        }
    };

    /**
     * Returns the in-memory value of a volatile key.
     *
     * <p>The default returns {@code null}.
     *
     * @param entry the volatile entry
     * @return the current value, or {@code null} when the supplier has none
     * @throws NullPointerException if {@code entry} is {@code null}
     */
    @Nullable
    default XiniValue current(@NotNull final ResolvedEntry entry) {
        Objects.requireNonNull(entry, "entry");
        return null;
    }

    /**
     * Returns the evaluated value of a computed key.
     *
     * <p>The default returns {@code null}.
     *
     * @param entry the computed entry
     * @return the evaluated data value, or {@code null} when the supplier has none
     * @throws NullPointerException if {@code entry} is {@code null}
     */
    @Nullable
    default XiniValue evaluate(@NotNull final ResolvedEntry entry) {
        Objects.requireNonNull(entry, "entry");
        return null;
    }

    /**
     * Reports whether a file of the load writes {@code secret}, before a key, a function, a field or anywhere else.
     *
     * <p>Scripts of a file under script mode {@code text} are not analysed, so under
     * {@link XiniExport.Computed#SOURCE} such a script is treated as secret once the load declares anything secret,
     * and {@link XiniExport.Secrets} decides what is written for it. A {@code secret} key of the snapshot is seen by
     * the export itself; the answer covers declarations that the snapshot does not show, such as a secret
     * function. The default returns {@code false}.
     *
     * @return whether the load writes {@code secret}
     * @since 0.2.0
     */
    default boolean writesSecret() {
        return false;
    }

    /**
     * Names what the script of a computed key takes from files.
     *
     * <p>Under {@link XiniExport.Computed#SOURCE} a key is written as its script text, and the flattened file holds
     * only the keys and the unit types that the export writes. The export therefore asks what the script names, and
     * writes the key only if every reference is something the flattened file supplies again: a key that the export
     * writes in the same definition, or a unit type that it writes under the same name. A reference of another kind
     * refuses the export with {@code XINI4106}.
     *
     * <p>The default does not know and answers with one {@link ScriptReference.Unsupported}: no answer is never taken
     * for a script that needs nothing. A supplier whose scripts do not run answers with an empty list.
     *
     * @param entry the computed entry
     * @return the references in the order of their first mention, or an empty list when nothing needs resolving
     * @throws NullPointerException if {@code entry} is {@code null}
     */
    @NotNull
    default List<ScriptReference> scriptReferences(@NotNull final ResolvedEntry entry) {
        Objects.requireNonNull(entry, "entry");
        return List.of(new ScriptReference.Unsupported("a script whose needs the supplier of the values does not say"));
    }
}
