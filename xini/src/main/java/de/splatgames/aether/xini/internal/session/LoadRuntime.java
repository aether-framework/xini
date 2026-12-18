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
package de.splatgames.aether.xini.internal.session;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.internal.read.KeyIndex;
import de.splatgames.aether.xini.internal.read.OverrideLeniency;
import de.splatgames.aether.xini.internal.script.ExecutorUnavailableException;
import de.splatgames.aether.xini.internal.script.ScriptState;
import de.splatgames.aether.xini.internal.state.LiveLayer;
import de.splatgames.aether.xini.internal.state.LiveReads;
import de.splatgames.aether.xini.internal.state.LiveView;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.runtime.eval.ConfigurationView;
import de.splatgames.aether.xini.runtime.load.LoadScripts;
import de.splatgames.aether.xini.runtime.load.XiniRuntimeQueries;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Connects a load to the script runtime: the scripts input, the constants and checks, and the state of the scripts.
 *
 * <p>The load itself and the audit share {@link LoadSession#prepare}, and the audit never reaches the runtime. Every
 * use of a runtime type on the load path is therefore kept here, so {@link LoadSession} names none.
 *
 * <h2>Thread safety</h2>
 * Stateless; each call works on the evaluator of one load.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LoadRuntime {

    /**
     * Prevents instances.
     *
     * @throws AssertionError always
     */
    private LoadRuntime() {
        throw new AssertionError("no instances");
    }

    /**
     * Adds the scripts of a load and the grants of its host to the inputs of its evaluator.
     *
     * <p>Every evaluator of a load gets both, the one of the load itself and the ones that read saved files again, so
     * a state after a save checks its {@code extern} declarations against the same grants as the load did.
     *
     * @param builder builder of the evaluator of the load
     * @param key load identity
     * @param settings loader settings, whose script limits bound the evaluations and whose policy names the grants
     * @return {@code builder}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static QueryEvaluator.Builder withScripts(@NotNull final QueryEvaluator.Builder builder,
                                              @NotNull final LoadKey key, @NotNull final LoadSettings settings) {
        return builder.input(XiniRuntimeQueries.SCRIPTS, key, LoadScripts.create(key, settings.scriptLimits()))
                .input(XiniScriptQueries.HOST_GRANTS, key, settings.scriptHost().grants());
    }

    /**
     * Gives the model the types that the scripts of a load declare.
     *
     * <p>The model reads the declared types of a file from an input, and the types come from the script analysis of
     * the same load, so they cannot be inputs of the evaluator that computes them. The method asks a first evaluator,
     * built by the supplier, for the type table and returns a second evaluator, built by the supplier again, that
     * carries one resolver per file. A load without a declared type keeps the first evaluator.
     *
     * @param fresh supplier of a new builder with every input of the load
     * @param key load identity
     * @param more further loads of the same evaluator, such as the analysis load of an audit
     * @return the evaluator whose model knows the declared types
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static QueryEvaluator withDeclaredTypes(@NotNull final Supplier<QueryEvaluator.Builder> fresh,
                                            @NotNull final LoadKey key, @NotNull final LoadKey... more) {
        final QueryEvaluator first = fresh.get().build();
        final List<LoadKey> keys = new ArrayList<>();
        keys.add(key);
        keys.addAll(List.of(more));
        final QueryEvaluator.Builder second = fresh.get();
        boolean any = false;
        for (final LoadKey each : keys) {
            final TypeTable table = first.get(XiniScriptQueries.TYPE_TABLE, each);
            for (final XiniDocument document : first.get(XiniModelQueries.SOURCE_GRAPH, each).documents()) {
                final ResourceId file = document.image().resource();
                final TypeResolver resolver = table.resolver(file);
                if (resolver != TypeResolver.NONE) {
                    second.input(XiniModelQueries.TYPE_RESOLVER, new FileKey(each, file), resolver);
                    any = true;
                }
            }
        }
        return any ? second.build() : first;
    }

    /**
     * Evaluates the constants of a load, and runs its checks when no constant failed.
     *
     * <p>An evaluator without scripts, as the one that checks files before a save, adds nothing.
     *
     * @param lowered diagnostics of the load so far, after the lenient overrides; the findings are appended
     * @param evaluator evaluator of the load
     * @param key load identity
     * @param settings loader settings
     * @param snapshot complete snapshot of the load
     * @param cancellation cooperative cancellation token
     * @param checks the checks to run, or {@code null} to run none
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    static void constantsAndChecks(@NotNull final List<Diagnostic> lowered, @NotNull final QueryEvaluator evaluator,
                                   @NotNull final LoadKey key, @NotNull final LoadSettings settings,
                                   @NotNull final XiniResolvedSnapshot snapshot,
                                   @NotNull final Cancellation cancellation, @Nullable final LoadChecks checks) {
        final LoadScripts scripts = evaluator.inputOrNull(XiniRuntimeQueries.SCRIPTS, key);
        if (scripts == null) {
            return;
        }
        scripts.prepare(evaluator, diagnostic -> OverrideLeniency.blocks(diagnostic, settings.lenientOverrides()));
        lowered.addAll(scripts.constantFailures());
        if (checks != null && !DiagnosticList.of(lowered).hasErrors()) {
            lowered.addAll(checks.run(scripts, evaluator, key, snapshot, cancellation));
        }
    }

    /**
     * Starts the scripts of a load without errors.
     *
     * <p>An evaluator that carries no scripts, as the one that checks files before a save, gives a state without
     * scripts, and so does a load none of whose files runs scripts; that question is asked only when scripts exist.
     * The scripts see the live changes the settings carry, from the first program the executor gets.
     *
     * @param evaluator evaluator of the load
     * @param key load identity
     * @param snapshot complete snapshot of the load
     * @param changes live changes the state starts with, the empty layer for none
     * @param settings loader settings, whose script limits bound the evaluations a getter starts
     * @param runs answers whether a file of the load runs scripts
     * @return the started scripts, or {@link ScriptState#NONE} when none run
     * @throws ExecutorUnavailableException if the executor factory of the host fails
     */
    @NotNull
    static ScriptState scriptState(@NotNull final QueryEvaluator evaluator, @NotNull final LoadKey key,
                                   @NotNull final XiniResolvedSnapshot snapshot, @NotNull final LiveLayer changes,
                                   @NotNull final LoadSettings settings, @NotNull final BooleanSupplier runs) {
        final LoadScripts scripts = evaluator.inputOrNull(XiniRuntimeQueries.SCRIPTS, key);
        if (scripts == null || !runs.getAsBoolean()) {
            return ScriptState.NONE;
        }
        final ConfigurationView base = scripts.view(evaluator, snapshot, LoadRuntime::writable);
        if (changes.isEmpty()) {
            return ScriptState.start(scripts, evaluator, base, settings.scriptLimits(), settings.scriptHost());
        }
        final KeyIndex index = KeyIndex.of(snapshot);
        return ScriptState.start(scripts, evaluator, base,
                new LiveView(base, new LiveReads(snapshot, changes, evaluator, () -> index), changes),
                settings.scriptLimits(), settings.scriptHost());
    }

    /**
     * Carries the scripts of a state over to the evaluator of the files it just saved.
     *
     * <p>A save changes no data value, so the settled cells stay, as {@link ScriptState#carry} describes, and the other
     * keys evaluate on the saved files. A state without scripts stays without them.
     *
     * @param previous scripts of the state that was saved
     * @param evaluator evaluator of the saved files
     * @param key load identity
     * @param snapshot complete snapshot of the saved files
     * @param settings loader settings, whose script limits bound the evaluations a getter starts
     * @param error first error of the saved files, or {@code null}; when the saved scripts do not load, a state that
     * reports it on every computed read replaces the carried one
     * @return the carried scripts, or {@link ScriptState#NONE} when none run or the evaluator carries no scripts
     */
    @NotNull
    static ScriptState carried(@NotNull final ScriptState previous, @NotNull final QueryEvaluator evaluator,
                               @NotNull final LoadKey key, @NotNull final XiniResolvedSnapshot snapshot,
                               @NotNull final LoadSettings settings, @Nullable final Diagnostic error) {
        final LoadScripts scripts = evaluator.inputOrNull(XiniRuntimeQueries.SCRIPTS, key);
        if (scripts == null || !previous.runsScripts()) {
            return ScriptState.NONE;
        }
        final ScriptState carried = previous.carry(scripts, evaluator,
                scripts.view(evaluator, snapshot, LoadRuntime::writable), settings.scriptLimits(),
                settings.scriptHost());
        if (carried.runsScripts() || error == null) {
            return carried;
        }
        return ScriptState.broken(error, settings.scriptLimits());
    }

    /**
     * Answers whether a mutating call may write a key of a file.
     *
     * <p>Every file may: whether the file can be written is decided when the call's writes are committed, by the
     * planner of the live configuration that knows the file store, and a refusal there ends the call as a refused
     * write. A view built at load time cannot know that store.
     *
     * @param file the file of the key's winning definition
     * @return {@code true}
     */
    static boolean writable(@NotNull final ResourceId file) {
        return true;
    }
}
