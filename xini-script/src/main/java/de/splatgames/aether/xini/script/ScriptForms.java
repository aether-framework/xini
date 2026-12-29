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

package de.splatgames.aether.xini.script;

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Lists the scripts that the sections of a load hold: computed values, functions, mutating functions and checks.
 *
 * <p>Every file of the load contributes, whatever its script mode, so that a host can ask which keys are scripts
 * without running one. A {@code ${NAME}} symbol reference is data, never a form. A form {@linkplain Form#runs() runs}
 * only when the effective script mode of its file is {@code allow}; it keeps its source only when the mode retains
 * script text.
 *
 * <p>Lists are in the include order of the files and, within a file, in the order of its text.
 *
 * <h2>Static readers</h2>
 * {@link #staticReaders(XiniPath)} names the running forms and the {@code script} block items whose text names a key:
 * {@code self.a}, {@code root.a} and {@code m::a} count, a key looked up by name at run time does not.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Two are equal when they hold equal forms and readers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniScriptQueries#SCRIPT_FORMS
 */
@ApiStatus.Experimental
public final class ScriptForms {

    /**
     * Forms in include order, then file order.
     */
    @NotNull
    @Unmodifiable
    private final List<Form> forms;
    /**
     * Running forms only, in the same order.
     */
    @NotNull
    @Unmodifiable
    private final List<Form> checks;
    /**
     * Winning published form of each path.
     */
    @NotNull
    private final Map<XiniPath, Form> winners;
    /**
     * Static readers of each read path.
     */
    @NotNull
    private final Map<XiniPath, List<Reader>> readers;

    /**
     * Copies the lists and indexes them.
     *
     * @param forms forms in include order, then file order
     * @param winners winning published form of each path
     * @param readers static readers of each read path
     */
    private ScriptForms(@NotNull final List<Form> forms, @NotNull final Map<XiniPath, Form> winners,
                        @NotNull final Map<XiniPath, List<Reader>> readers) {
        this.forms = List.copyOf(forms);
        final List<Form> running = new ArrayList<>();
        for (final Form form : this.forms) {
            if (form.kind() == Kind.CHECK && form.runs()) {
                running.add(form);
            }
        }
        this.checks = List.copyOf(running);
        this.winners = Map.copyOf(winners);
        final Map<XiniPath, List<Reader>> copied = HashMap.newHashMap(readers.size());
        readers.forEach((path, list) -> copied.put(path, List.copyOf(list)));
        this.readers = Map.copyOf(copied);
    }

    /**
     * Creates the result of the query.
     *
     * <p>This factory is public only for the query implementation. Callers obtain an instance from
     * {@link XiniScriptQueries#SCRIPT_FORMS}.
     *
     * @param forms every form in include order, then file order
     * @param winners the form that wins each path in the whole load; a path that data wins is absent
     * @param readers the static readers of each path in include order, then file order
     * @return an immutable copy
     * @throws NullPointerException if an argument, a key or a value is {@code null}
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @NotNull
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public static ScriptForms create(@NotNull final List<Form> forms, @NotNull final Map<XiniPath, Form> winners,
                                     @NotNull final Map<XiniPath, List<Reader>> readers) {
        Objects.requireNonNull(forms, "forms");
        Objects.requireNonNull(winners, "winners");
        Objects.requireNonNull(readers, "readers");
        return new ScriptForms(forms, winners, readers);
    }

    /**
     * Lists every form of the load.
     *
     * @return the forms of every file, in include order and then in file order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Form> forms() {
        return this.forms;
    }

    /**
     * Lists the checks that run.
     *
     * @return the {@link Kind#CHECK} forms whose file runs scripts, in the order of {@link #forms()}
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Form> checks() {
        return this.checks;
    }

    /**
     * Returns the form that defines a path in the whole load.
     *
     * <p>A {@code local} definition never wins for the load. A path whose winning definition is data, a symbol
     * reference or absent has no form.
     *
     * @param path absolute key path
     * @return the winning form, or {@code null} when the path is not a script
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public Form winner(@NotNull final XiniPath path) {
        return this.winners.get(Objects.requireNonNull(path, "path"));
    }

    /**
     * Lists the scripts whose text names a key.
     *
     * <p>Only running forms and the items of {@code script} blocks of running files are readers. A path that a script
     * looks up through a section value at run time is not named.
     *
     * @param path absolute key path
     * @return the readers in include order, then file order; empty when nothing names the path
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Reader> staticReaders(@NotNull final XiniPath path) {
        return this.readers.getOrDefault(Objects.requireNonNull(path, "path"), List.of());
    }

    /**
     * Compares the forms and readers.
     *
     * @param other the object to compare
     * @return whether both results answer every question alike
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ScriptForms that && this.forms.equals(that.forms)
                && this.winners.equals(that.winners) && this.readers.equals(that.readers));
    }

    /**
     * Hashes the forms and readers.
     *
     * @return a hash consistent with {@link #equals(Object)}
     */
    @Override
    public int hashCode() {
        return 31 * this.forms.hashCode() + this.readers.hashCode();
    }

    /**
     * Describes the size without script source.
     *
     * @return a bounded description
     */
    @NotNull
    @Override
    public String toString() {
        return "ScriptForms[forms=" + this.forms.size() + ", checks=" + this.checks.size() + "]";
    }

    /**
     * Names the shape of a script in a section.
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
         * A value written as {@code ${ expression }} that is not a symbol reference.
         */
        COMPUTED,
        /**
         * A function declared with {@code fn}.
         */
        FUNCTION,
        /**
         * A function declared with {@code mut fn}.
         */
        MUT_FUNCTION,
        /**
         * A check declared with {@code check}.
         */
        CHECK
    }

    /**
     * Describes one script in one file.
     *
     * <p>The text of a computed value lies between the opening and the closing brace of {@code ${ }}; the text of a
     * function or check reaches from its keyword to the end of its body. Positions are one-based and count code
     * points.
     *
     * @param definition the file and absolute path that define the script
     * @param kind the shape of the script
     * @param runs whether the effective script mode of the file is {@code allow}
     * @param text the source, or {@code null} when the file keeps no script text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public record Form(@NotNull KeyDefinition definition, @NotNull Kind kind, boolean runs,
                       @Nullable ScriptText text) {

        /**
         * Rejects missing components.
         *
         * @throws NullPointerException if {@code definition} or {@code kind} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Form {
            Objects.requireNonNull(definition, "definition");
            Objects.requireNonNull(kind, "kind");
        }

        /**
         * Describes the form without its source.
         *
         * @return a bounded description
         */
        @NotNull
        @Override
        public String toString() {
            return "Form[" + this.definition + ", " + this.kind + ", runs=" + this.runs + "]";
        }
    }

    /**
     * Names a script that reads a key through a static path.
     *
     * <p>Exactly one component is set: the definition of a form in a section, or the item of a {@code script} block.
     *
     * @param definition the form that reads, or {@code null} for an item
     * @param item the function, method or constant that reads, or {@code null} for a form
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public record Reader(@Nullable KeyDefinition definition, @Nullable ItemRef item) {

        /**
         * Requires exactly one component.
         *
         * @throws IllegalArgumentException if both components or neither are set
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Reader {
            if ((definition == null) == (item == null)) {
                throw new IllegalArgumentException("a reader is a form or an item");
            }
        }

        /**
         * Returns the name of the reader as a diagnostic shows it.
         *
         * @return the dotted path of a form, the name of a function or constant, or {@code Type::name} for a method
         */
        @NotNull
        @Contract(pure = true)
        public String name() {
            if (this.definition != null) {
                return this.definition.path().toString();
            }
            final ItemRef found = Objects.requireNonNull(this.item, "item");
            return found.owner() == null ? found.name() : found.owner() + "::" + found.name();
        }
    }
}
