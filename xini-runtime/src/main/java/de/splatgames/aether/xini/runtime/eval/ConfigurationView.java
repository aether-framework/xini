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

package de.splatgames.aether.xini.runtime.eval;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.type.KeyFacts;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Data of one published state of a configuration, as the memo cells of that state read it.
 *
 * <p>The facade or a snapshot supplies the view; {@link ComputedCells} answers every read of a run from it. A view
 * never changes: a change of the configuration publishes a new state with a new view, and
 * {@link ComputedCells#derive(ConfigurationView, java.util.Collection)} carries the cells over that the change does not
 * reach. A run therefore sees one consistent state from its first read to its last, whatever happens to the
 * configuration meanwhile.
 *
 * <h2>Contract</h2>
 * Paths are absolute. A key is a path with an entry; a section is a path {@link #isSection(XiniPath)} accepts; a path
 * may be both. The lists of {@link #keys(XiniPath)} and {@link #sections(XiniPath)} hold the last segments of the
 * members in file order, without function keys and checks.
 *
 * <h2>Thread safety</h2>
 * Implementations are immutable or safe for concurrent reads: the threads of several runs read one view at once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ComputedCells
 */
@ApiStatus.Experimental
public interface ConfigurationView {

    /**
     * Returns the winning definition of a key.
     *
     * @param path absolute path
     * @return the entry of the definition that wins in the whole load, or {@code null} if no key has this path
     */
    @Nullable
    Entry entry(@NotNull final XiniPath path);

    /**
     * Returns one file's definition of a key, as a read through {@code m::} sees it.
     *
     * @param path absolute path
     * @param definingFile file whose definition is asked for
     * @return the entry of that file's definition, also where another file overrides it, or {@code null} if the file
     *         defines no key with this path
     */
    @Nullable
    Entry entry(@NotNull final XiniPath path, @NotNull final ResourceId definingFile);

    /**
     * Returns the names of the keys of a section.
     *
     * @param section absolute path of a section
     * @return last segments in file order, without function keys and checks; empty if the path is no section
     */
    @NotNull
    @Unmodifiable
    List<String> keys(@NotNull final XiniPath section);

    /**
     * Returns the names of the sections directly below a section.
     *
     * @param section absolute path of a section
     * @return last segments in file order; empty if the path is no section
     */
    @NotNull
    @Unmodifiable
    List<String> sections(@NotNull final XiniPath section);

    /**
     * Reports whether a path names a section.
     *
     * @param path absolute path
     * @return {@code true} if a section has this path
     */
    boolean isSection(@NotNull final XiniPath path);

    /**
     * Reports whether a mutating function call may write a key.
     *
     * <p>A {@code volatile} key accepts a write; any other key accepts one only when the file that defines its winning
     * definition can be written. A path that names no key accepts none. The host answers this; a view that cannot tell
     * refuses every key that is not volatile.
     *
     * @param key absolute key
     * @return {@code true} if a write of the key may be committed
     */
    boolean acceptsWrite(@NotNull final XiniPath key);

    /**
     * One definition of a key as the cells need it.
     *
     * <p>The value of a key declared {@code secret} is masked: a reader outside the script runtime sees a
     * {@link XiniValue.Secret}, whatever the supplier passed, and the clear value stays with the memo cells of the
     * runtime. The value is never a {@link XiniValue.Script}. A computed key has no value here, its cell supplies it;
     * a key whose value is absent has none either.
     *
     * @param path absolute path of the key
     * @param file file of the definition
     * @param form what the definition is: data, a computed value or a function
     * @param secret whether the key is declared {@code secret}
     * @param scriptsRun whether scripts of the defining file run
     * @param value value of a data key, masked when the key is secret, or {@code null} for a computed key and for an
     *              absent value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Entry(@NotNull XiniPath path, @NotNull ResourceId file, @NotNull KeyFacts.Form form, boolean secret,
                 boolean scriptsRun, @Nullable XiniValue value) {

        /**
         * Validates the entry.
         *
         * @throws NullPointerException if {@code path}, {@code file} or {@code form} is {@code null}
         * @throws IllegalArgumentException if the value is a script or the path is the root
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Entry {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(file, "file");
            Objects.requireNonNull(form, "form");
            if (path.isRoot()) {
                throw new IllegalArgumentException("a key is never the root");
            }
            if (value instanceof XiniValue.Script) {
                throw new IllegalArgumentException("the value of an entry is data: " + value.kind());
            }
            if (value instanceof XiniValue.Secret) {
                secret = true;
            } else if (secret && value != null) {
                value = XiniValue.secret(value);
            }
        }

        /**
         * Returns the clear value for the cells of the script runtime.
         *
         * @return the unmasked value, or {@code null} if the entry has none
         */
        @Nullable
        XiniValue payload() {
            return SecretPayloads.unmask(this.value);
        }

        /**
         * Reports whether the entry is a computed value whose cell supplies its value.
         *
         * @return {@code true} for {@link KeyFacts.Form#COMPUTED}
         */
        public boolean isComputed() {
            return this.form == KeyFacts.Form.COMPUTED;
        }

        /**
         * Describes the entry without its value, which may be secret.
         *
         * @return path, file, form and flags
         */
        @NotNull
        @Override
        public String toString() {
            return "Entry[" + this.path + ", " + this.file + ", " + this.form + ", secret=" + this.secret
                    + ", scriptsRun=" + this.scriptsRun + ']';
        }
    }
}
