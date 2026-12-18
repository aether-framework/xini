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

package de.splatgames.aether.xini.runtime.backend;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.value.SectionLookup;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides one top-level evaluation with its authority-scoped configuration view.
 *
 * <p>A read consults the request overlay before the resolved configuration and evaluates a computed key inline through
 * the same execution context. Reading a data key charges nothing. Reading a computed key charges one step before
 * anything else is checked, whether its value is already known or not; only when the key's body has to run does it
 * enter one call level, for as long as the body runs. Every read records the path in the dynamic read set and returns
 * the real unmasked value. An absent key and an optional {@code None} both return {@code null}; a returned value is
 * never a {@link XiniValue.Secret} or {@link XiniValue.Script} wrapper.
 *
 * <p>A dependency cycle, denied computed script or illegal read of a secret key raises
 * {@link de.splatgames.aether.xini.runtime.diagnostic.XiniTrap}. Framework evaluation aborts propagate unchanged. Each
 * environment belongs to one top-level evaluation and is confined to its evaluating thread; a body it evaluates for a
 * read receives the same environment, so that {@link #levels()} counts the bodies of all active reads together.
 * Implementations are supplied by the runtime and cannot be implemented by applications.
 *
 * <p>The environment is also the {@link SectionLookup} of the run: a {@code Section} value a script makes holds it, and
 * {@code Section.get} reads through {@link #get} with the same charge, traps and record as a static read. An
 * environment that cannot look up sections, such as the one of a constant, keeps the defaults, which refuse.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface ScriptEnvironment extends SectionLookup {

    /**
     * Reads one path from the state this run evaluates against, as the winning definition supplies it.
     *
     * <p>The same as {@link #read(ExecutionContext, XiniPath, ResourceId)} without a defining file.
     *
     * @param context active evaluation context used for charging, nesting and cancellation
     * @param path path to record and read
     * @return the real unmasked value, or {@code null} when the path has no value
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.xini.runtime.diagnostic.XiniTrap if the dependency cycles, script execution is
     *         denied or a non-secret body reads a secret key
     */
    @Nullable
    default XiniValue read(@NotNull final ExecutionContext context, @NotNull final XiniPath path) {
        return this.read(context, path, null);
    }

    /**
     * Reads one path from the state this run evaluates against.
     *
     * <p>Without a defining file the definition that wins in the whole load supplies the value. With one, as for a
     * read through {@code m::}, the definition of that file does, even where another file overrides it.
     *
     * @param context active evaluation context used for charging, nesting and cancellation
     * @param path path to record and read
     * @param definingFile file whose definition is read, or {@code null} for the winning definition
     * @return the real unmasked value, or {@code null} when the path has no value
     * @throws NullPointerException if {@code context} or {@code path} is {@code null}
     * @throws de.splatgames.aether.xini.runtime.diagnostic.XiniTrap if the dependency cycles, script execution is
     *         denied or a non-secret body reads a secret key
     */
    @Nullable
    XiniValue read(@NotNull final ExecutionContext context, @NotNull final XiniPath path,
                   @Nullable final ResourceId definingFile);

    /**
     * Returns the counter of the nested expressions and statements active in this top-level evaluation.
     *
     * <p>Every call returns the same counter, and every body evaluated for this evaluation, a body evaluated for a read
     * included, counts its levels on it.
     *
     * @return the counter of this evaluation
     */
    @NotNull
    ActiveLevels levels();

    /**
     * Refuses to list the keys of a section; an environment that looks up sections overrides it.
     *
     * @param context active evaluation context
     * @param section absolute path of the section
     * @return never
     * @throws UnsupportedOperationException always
     */
    @NotNull
    @Unmodifiable
    @Override
    default List<String> keys(@NotNull final ExecutionContext context, @NotNull final XiniPath section) {
        throw refused();
    }

    /**
     * Refuses to list the sub-sections of a section; an environment that looks up sections overrides it.
     *
     * @param context active evaluation context
     * @param section absolute path of the section
     * @return never
     * @throws UnsupportedOperationException always
     */
    @NotNull
    @Unmodifiable
    @Override
    default List<String> sections(@NotNull final ExecutionContext context, @NotNull final XiniPath section) {
        throw refused();
    }

    /**
     * Refuses to look up a key by name; an environment that looks up sections overrides it.
     *
     * @param context active evaluation context
     * @param path absolute path
     * @return never
     * @throws UnsupportedOperationException always
     */
    @Override
    default boolean has(@NotNull final ExecutionContext context, @NotNull final XiniPath path) {
        throw refused();
    }

    /**
     * Refuses to read a key by name; an environment that looks up sections overrides it.
     *
     * @param context active evaluation context
     * @param path absolute path
     * @return never
     * @throws UnsupportedOperationException always
     */
    @Nullable
    @Override
    default XiniValue get(@NotNull final ExecutionContext context, @NotNull final XiniPath path) {
        throw refused();
    }

    /**
     * Records a write of one key for the call this environment serves.
     *
     * <p>Only the environment of a mutating function call keeps a write log; its own later reads see the written
     * value, and the executor hands the log to the host only when the outermost call ended with a value that is not an
     * error. Every other environment refuses, which is a wiring defect and not an outcome of the script.
     *
     * @param context active evaluation context
     * @param key absolute key to write
     * @param value converted model value, without a secret or script wrapper, or {@code null} to leave an optional key
     *         absent
     * @throws IllegalStateException always, unless the environment keeps a write log
     */
    default void write(@NotNull final ExecutionContext context, @NotNull final XiniPath key,
                       @Nullable final XiniValue value) {
        throw new IllegalStateException("this run cannot write keys");
    }

    /**
     * Returns this run's maximum string, list or map length.
     *
     * <p>Compiled code charges and validates a prospective length before constructing the value.
     *
     * @return the positive finite cap from the run limits
     */
    @Range(from = 1, to = 2_147_483_639L)
    int maxLength();

    /**
     * Creates the refusal of an environment that does not look up sections.
     *
     * @return the exception to throw
     */
    @NotNull
    private static UnsupportedOperationException refused() {
        return new UnsupportedOperationException("this environment does not look up sections");
    }
}
