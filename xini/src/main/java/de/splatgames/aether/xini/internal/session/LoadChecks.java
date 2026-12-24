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
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.xini.internal.failure.Bounded;
import de.splatgames.aether.xini.internal.script.ExecutorUnavailableException;
import de.splatgames.aether.xini.internal.script.ScriptHost;
import de.splatgames.aether.xini.internal.script.RuntimeMarks;
import de.splatgames.aether.xini.internal.script.ScriptState;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.load.LoadScripts;
import de.splatgames.aether.xini.script.ScriptForms;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Runs the checks of one load and keeps the script state they ran against.
 *
 * <p>Every check of a file whose scripts run is run once, in include order and then in file order, after the type
 * checks and the constants succeeded; every failure is reported. The constants and the checks share one budget of
 * {@code max(}{@value #LOAD_STEPS}{@code , maxSteps)} steps. Each check runs under its own step limit, or under what is
 * left of the budget if that is less; a check that exceeds a limit the budget cut gets a note that the budget is used
 * up, and no further check runs.
 *
 * <p>The state the checks ran against is the state the load publishes, so the keys they forced stay settled, and it
 * records what each check read, so a later change re-runs only the checks it can affect.
 *
 * <p>Instances serve one load on one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LoadChecks {

    /**
     * Length after which the note of the unrun checks names no more of them.
     */
    private static final int NOT_RUN_LIMIT = 400;

    /**
     * Least number of steps the constants and checks of one load share.
     */
    static final long LOAD_STEPS = 10_000_000L;

    /**
     * Limits of one evaluation.
     */
    @NotNull
    private final ScriptLimits limits;

    /**
     * Policy and executor factory of the host.
     */
    @NotNull
    private final ScriptHost host;

    /**
     * State the checks ran against, or {@code null} before they ran.
     */
    @Nullable
    private ScriptState state;

    /**
     * Creates the checks of one load.
     *
     * @param limits limits of one evaluation
     * @param host policy and executor factory of the host
     * @throws NullPointerException if an argument is {@code null}
     */
    LoadChecks(@NotNull final ScriptLimits limits, @NotNull final ScriptHost host) {
        this.limits = Objects.requireNonNull(limits, "limits");
        this.host = Objects.requireNonNull(host, "host");
    }

    /**
     * Starts the scripts of a load whose type checks and constants succeeded and runs its checks.
     *
     * @param scripts the prepared scripts of the load
     * @param evaluator evaluator of the load
     * @param key load identity
     * @param snapshot complete snapshot of the load
     * @param cancellation cooperative cancellation token, observed before every check
     * @return the diagnostics of the failed checks, in the order they ran
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws ExecutorUnavailableException if the executor factory of the host fails
     */
    @NotNull
    List<Diagnostic> run(@NotNull final LoadScripts scripts, @NotNull final QueryEvaluator evaluator,
                         @NotNull final LoadKey key, @NotNull final XiniResolvedSnapshot snapshot,
                         @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(cancellation, "cancellation");
        final ScriptState started = ScriptState.start(scripts, evaluator,
                scripts.view(evaluator, snapshot, LoadRuntime::writable),
                this.limits, this.host);
        this.state = started;
        if (!started.runsScripts()) {
            return List.of();
        }
        final ScriptForms forms = evaluator.get(XiniScriptQueries.SCRIPT_FORMS, key);
        final long maxSteps = this.limits.maxSteps();
        final long budget = Math.max(LOAD_STEPS, maxSteps);
        long remaining = budget - scripts.constantSteps();
        final List<Diagnostic> failures = new ArrayList<>();
        final List<ScriptForms.Form> running = forms.checks();
        final Map<XiniPath, ScriptState.CheckRecord> records = new HashMap<>();
        for (int index = 0; index < running.size(); index++) {
            final ScriptForms.Form form = running.get(index);
            cancellation.checkCancelled();
            final XiniPath path = form.definition().path();
            if (!form.equals(forms.winner(path))) {
                continue;
            }
            if (remaining <= 0) {
                failures.add(unrun(located(evaluator, form, usedUp(path, budget)), running, index + 1));
                break;
            }
            final boolean capped = remaining < maxSteps;
            final ScriptState.CheckRun run = started.check(path, capped ? this.limits.withMaxSteps(remaining)
                    : this.limits);
            remaining -= run.steps();
            records.put(path, run.record());
            final ScriptFailure failure = run.failure();
            if (failure == null) {
                continue;
            }
            final Diagnostic diagnostic = located(evaluator, form, failure.diagnostic());
            if (capped && XiniRuntimeCodes.STEP_LIMIT.equals(failure.code())) {
                failures.add(unrun(diagnostic.withNote(Note.note(note(budget))), running, index + 1));
                break;
            }
            failures.add(diagnostic);
        }
        this.state = started.withChecks(records);
        return List.copyOf(failures);
    }

    /**
     * Returns the state the checks ran against.
     *
     * @return the started state, or {@code null} if {@link #run} was not called
     */
    @Nullable
    ScriptState state() {
        return this.state;
    }

    /**
     * Places a diagnostic without a location at the body of its check, as a limit that stopped the check leaves it.
     *
     * @param evaluator evaluator of the load
     * @param form the check
     * @param diagnostic the diagnostic of its failure
     * @return the diagnostic, with the body of the check as its primary label if it had no location
     */
    @NotNull
    public static Diagnostic located(@NotNull final QueryEvaluator evaluator, @NotNull final ScriptForms.Form form,
                                      @NotNull final Diagnostic diagnostic) {
        final Diagnostic placed = diagnostic.anchorSpan() != null ? diagnostic : diagnostic.withLabel(Label.primary(
                evaluator.get(XiniScriptQueries.CHECKED_KEY, form.definition()).body().body().span()));
        return RuntimeMarks.narrowed(evaluator, form.definition().file().load(), placed);
    }

    /**
     * Adds the note that names the checks which the spent budget kept from running.
     *
     * @param diagnostic the failure that ended the run
     * @param checks the running checks in order
     * @param from index of the first check that did not run
     * @return the diagnostic, with a note naming the unrun checks, or unchanged if every check ran
     */
    @NotNull
    private static Diagnostic unrun(@NotNull final Diagnostic diagnostic, @NotNull final List<ScriptForms.Form> checks,
                                    final int from) {
        if (from >= checks.size()) {
            return diagnostic;
        }
        final StringBuilder names = new StringBuilder("not run, the budget is spent: ");
        for (int index = from; index < checks.size(); index++) {
            if (index > from) {
                names.append(", ");
            }
            if (names.length() > NOT_RUN_LIMIT) {
                names.append("... and ").append(checks.size() - index).append(" more");
                break;
            }
            names.append(Bounded.head(checks.get(index).definition().path().toString()));
        }
        return diagnostic.withNote(Note.note(names.toString()));
    }

    /**
     * Builds the failure of a check for which nothing is left of the budget.
     *
     * @param check path of the check
     * @param budget the budget of the load
     * @return a step-limit error naming the check, with the note about the budget
     */
    @NotNull
    private static Diagnostic usedUp(@NotNull final XiniPath check, final long budget) {
        final XiniRuntimeCodes code = XiniRuntimeCodes.STEP_LIMIT;
        return Diagnostic.builder(code, code.message(Arg.number("limit", 0L), Arg.code("path", check.toString())))
                .build().withNote(Note.note(note(budget)));
    }

    /**
     * Returns the note of a check that ran out of the budget.
     *
     * @param budget the budget of the load
     * @return the note
     */
    @NotNull
    private static String note(final long budget) {
        return "the load budget of " + budget + " steps for constants and checks is used up";
    }
}
