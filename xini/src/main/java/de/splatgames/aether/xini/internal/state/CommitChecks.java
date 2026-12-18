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
package de.splatgames.aether.xini.internal.state;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.xini.diagnostic.XiniCommitCodes;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.script.ScriptState;
import de.splatgames.aether.xini.internal.session.LoadChecks;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.script.ScriptEffects;
import de.splatgames.aether.xini.script.ScriptForms;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Runs the checks a change of a configuration can affect, before the change is published.
 *
 * <p>Each check that ran records the paths it read and whether its run was volatile. A change re-runs a check if the
 * check has no record, if it is volatile - it calls a volatile function or its last run read a volatile key - or if it
 * read a path the change reaches: a changed key, a section
 * whose members changed, or a computed key that reads such a path, directly or through another computed key. The
 * other checks keep their verdict, which the unchanged values they read still give. Under an executor that does not
 * report every read ({@link de.splatgames.aether.xini.runtime.ScriptExecutor#reportsReads()}) nobody can tell which
 * checks a change reaches, and every check runs again. Every affected check runs, in the
 * order of the files, against the state after the change, so the keys they force are settled in the cells that state
 * publishes. A load whose scripts do not run has no check to run and asks no script query.
 *
 * <p>Instances are not made; the one method is free of state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class CommitChecks {

    /**
     * No instances.
     */
    private CommitChecks() {
    }

    /**
     * Runs the checks a change affects.
     *
     * @param before the published state the change starts from
     * @param after the state the change would publish, of the same snapshot
     * @return the state to publish, with the check records of the runs, or the refusal if a check failed
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the calling thread evaluates this configuration already
     */
    @NotNull
    public static Verdict run(@NotNull final PublishedState before, @NotNull final PublishedState after) {
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(after, "after");
        final ScriptState scripts = after.scripts();
        if (!scripts.runsChecks() || after == before) {
            return new Verdict(after, null, List.of(), Set.of(), false);
        }
        final Set<XiniPath> changed = after.changesSince(before);
        if (changed.isEmpty()) {
            return new Verdict(after, null, List.of(), Set.of(), false);
        }
        final Set<XiniPath> reach = new HashSet<>(changed);
        reach.addAll(before.scripts().readersOf(changed));
        final ScriptForms forms = after.evaluator().get(XiniScriptQueries.SCRIPT_FORMS, after.snapshot().load());
        final ScriptEffects effects = after.evaluator().get(XiniScriptQueries.SCRIPT_EFFECTS, after.snapshot().load());
        final Map<XiniPath, ScriptState.CheckRecord> records = new HashMap<>();
        final List<Diagnostic> failures = new ArrayList<>();
        final List<XiniPath> failed = new ArrayList<>();
        final Set<XiniPath> failedReads = new HashSet<>();
        final boolean known = scripts.reportsReads();
        boolean ran = false;
        boolean undecided = false;
        for (final ScriptForms.Form form : forms.checks()) {
            final XiniPath path = form.definition().path();
            final ScriptState.CheckRecord record = scripts.checkRecord(path);
            if (known && record != null && !affected(record, reach) && !effects.of(form.definition()).isVolatile()) {
                records.put(path, record);
                continue;
            }
            ran = true;
            final ScriptState.CheckRun run = scripts.check(path);
            records.put(path, run.record());
            final ScriptFailure failure = run.failure();
            if (failure != null) {
                failures.add(LoadChecks.located(after.evaluator(), form, failure.diagnostic()));
                failed.add(path);
                undecided |= isUndecided(failure.kind());
                failedReads.addAll(run.record().reads());
            }
        }
        if (!failures.isEmpty()) {
            final List<Diagnostic> diagnostics = new ArrayList<>(failures.size() + 1);
            diagnostics.add(Diagnostic.builder(XiniCommitCodes.CHECK_FAILED,
                    XiniCommitCodes.CHECK_FAILED.message(Arg.number("count", failed.size()))).build());
            diagnostics.addAll(failures);
            return new Verdict(null, Failure.of(DiagnosticList.of(diagnostics), before.plan()), failed, failedReads,
                    undecided);
        }
        return new Verdict(ran ? after.withScripts(scripts.withChecks(records)) : after, null, List.of(), Set.of(),
                false);
    }

    /**
     * Reports whether a change reaches a check.
     *
     * @param record what the check read when it last ran
     * @param reach changed paths and the computed keys that read them
     * @return {@code true} if the last run was volatile or read a reached path
     */
    private static boolean affected(@NotNull final ScriptState.CheckRecord record,
                                    @NotNull final Set<XiniPath> reach) {
        return record.volatileRun() || !Collections.disjoint(record.reads(), reach);
    }

    /**
     * Reports whether a check ended for a reason that says nothing about the configuration.
     *
     * @param kind why the check failed
     * @return {@code true} if it ran out of time or its executor failed, so another run may answer
     */
    private static boolean isUndecided(@NotNull final ScriptFailure.Kind kind) {
        return kind == ScriptFailure.Kind.DEADLINE || kind == ScriptFailure.Kind.UNRESPONSIVE
                || kind == ScriptFailure.Kind.EXECUTOR;
    }

    /**
     * Outcome of the checks of one change.
     *
     * @param state the state to publish, or {@code null} if the change is refused
     * @param failure {@code XINI4010} followed by the failure of each failed check, or {@code null} if every check
     *                passed
     * @param failed paths of the failed checks, in the order of the files
     * @param failedReads every path a failed check read in the run that failed
     * @param undecided whether a failed check gave no verdict, because it ran out of time or its executor failed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Verdict(@Nullable PublishedState state, @Nullable Failure failure,
                          @NotNull @Unmodifiable List<XiniPath> failed,
                          @NotNull @Unmodifiable Set<XiniPath> failedReads, boolean undecided) {

        /**
         * Copies the failed paths and their reads.
         *
         * @throws NullPointerException if a collection is {@code null} or holds {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Verdict {
            failed = List.copyOf(failed);
            failedReads = Set.copyOf(failedReads);
        }
    }
}
