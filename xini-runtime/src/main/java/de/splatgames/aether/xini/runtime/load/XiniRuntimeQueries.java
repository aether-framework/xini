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

package de.splatgames.aether.xini.runtime.load;

import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Queries of the script runtime.
 *
 * <p>An evaluator that answers {@link #COMPILED_KEY} carries one {@link LoadScripts} per load as the input
 * {@link #SCRIPTS}. The compiled script of a definition is computed once per evaluator, whichever program, run or
 * thread asks first, and every later demand returns the same instance.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LoadScripts
 */
@ApiStatus.Experimental
public final class XiniRuntimeQueries {

    /**
     * Scripts of one load: the backend that compiles its keys and the constants it evaluated.
     *
     * <p>The facade supplies a fresh instance with every evaluator, so a compilation never outlives the state it was
     * made for.
     */
    @NotNull
    public static final InputDef<LoadKey, LoadScripts> SCRIPTS = InputDef.of("xini.runtime.scripts");

    /**
     * Compiled script of one computed value or check, for one file's definition.
     *
     * <p>The query depends on {@code XiniScriptQueries.CHECKED_KEY}, {@code KEY_FACTS} and {@code SCRIPT_EFFECTS} of
     * the definition, and on the checked bodies of the functions and methods the script calls the first time one of
     * them is compiled. Two results are equal only when they are the same instance, and a recomputed result is never
     * treated as unchanged. The compile source never demands this query, so a script that calls itself through a
     * function compiles once.
     */
    @NotNull
    public static final QueryDef<KeyDefinition, CompiledScript> COMPILED_KEY =
            QueryDef.<KeyDefinition, CompiledScript>builder("xini.runtime.compiledKey",
                            (context, definition) -> context.input(SCRIPTS, definition.file().load())
                                    .compile(context, definition))
                    .equivalence((previous, next) -> previous == next)
                    .noBackdate()
                    .build();

    /**
     * Prevents construction of the query container.
     */
    private XiniRuntimeQueries() {
        throw new AssertionError("no instances");
    }
}
