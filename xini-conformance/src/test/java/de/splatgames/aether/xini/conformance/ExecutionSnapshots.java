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
package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.ScriptStats;
import de.splatgames.aether.xini.runtime.eval.EvaluationLog;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;

/**
 * Renders the execution snapshots of a script case: {@code results}, {@code counts} and {@code memo}.
 *
 * <p>Every snapshot prints a secret outcome as {@code ***} as a whole: neither its value, its trap key chain nor its
 * counters appear, since each of them is a view of the secret. Counters never include the elapsed time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExecutionSnapshots {

    /**
     * Snapshot kind of the values and traps of every computed key.
     */
    static final String RESULTS = "results";

    /**
     * Snapshot kind of the counters of every computed key.
     */
    static final String COUNTS = "counts";

    /**
     * Snapshot kind of the evaluations and memo hits along a sequence of steps.
     */
    static final String MEMO = "memo";

    /**
     * Code of a check that yields {@code false} or an error.
     */
    private static final String CHECK_FAILED = "XINI3022";

    /**
     * Prevents instances of the utility.
     */
    private ExecutionSnapshots() {
    }

    /**
     * Computes one execution kind of a corpus case: the text is the only file, loaded with the corpus host.
     *
     * @param kind {@value #RESULTS}, {@value #COUNTS} or {@value #MEMO}
     * @param input complete file text
     * @return snapshot text of the first registered tier, on the tiers {@link IsolatedTiers#tiersOfLine} names
     * @throws AssertionError if the load has errors or two tiers differ
     */
    @NotNull
    static String single(@NotNull final String kind, @NotNull final String input) {
        final List<ExecutionTier> tiers = IsolatedTiers.tiersOfLine(kind, input);
        final String text = execution(kind, Map.of(ScriptLoad.CORPUS_FILE, input.getBytes(StandardCharsets.UTF_8)),
                ScriptLoad.CORPUS_FILE, XiniProfile.INI_1, ScriptLoad.CORPUS_HOST, tiers);
        if (tiers.size() > 1) {
            IsolatedTiers.agreed(kind, input);
        }
        return text;
    }

    /**
     * Computes one execution kind of a directory case with its files, root, profile and host.
     *
     * @param subject case and parsed manifest
     * @param kind {@value #RESULTS}, {@value #COUNTS} or {@value #MEMO}
     * @return snapshot text of the first registered tier; a case listed in {@link IsolatedTiers#EXCLUSIONS} runs on
     *         the first tier only
     * @throws AssertionError if the load has errors or two tiers differ
     */
    @NotNull
    static String ofCase(@NotNull final ConformanceCase subject, @NotNull final String kind) {
        return ofCase(subject, kind, IsolatedTiers.tiersOfCase(subject.name()));
    }

    /**
     * Computes one execution kind of a directory case on the given tiers.
     *
     * @param subject case and parsed manifest
     * @param kind {@value #RESULTS}, {@value #COUNTS} or {@value #MEMO}
     * @param tiers tiers to compare, the first one giving the text
     * @return snapshot text of the first tier
     * @throws AssertionError if the load has errors or two tiers differ
     */
    @NotNull
    static String ofCase(@NotNull final ConformanceCase subject, @NotNull final String kind,
                         @NotNull final List<ExecutionTier> tiers) {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        for (final String file : subject.files()) {
            files.put(file, subject.bytes(file));
        }
        return execution(kind, files, subject.manifest().root(), subject.manifest().profile(),
                subject.manifest().host(), tiers);
    }

    /**
     * Computes one execution kind once per tier, each on a load of its own, and requires every tier to agree.
     *
     * <p>A load whose model or script check reports an error runs nothing, so it has no execution snapshot. The
     * {@value #MEMO} kind follows the host's {@code sequence}, or reads every computed key twice when it is empty.
     *
     * @param kind {@value #RESULTS}, {@value #COUNTS} or {@value #MEMO}
     * @param files UTF-8 file bytes keyed by relative name
     * @param root name of the root file
     * @param profile INI loader profile
     * @param host host of the case
     * @param tiers tiers to compare, the first one giving the text
     * @return snapshot text of the first tier
     * @throws AssertionError if the load has errors or two tiers differ
     * @throws IllegalArgumentException if the kind is no execution kind or {@code tiers} is empty
     */
    @NotNull
    static String execution(@NotNull final String kind, @NotNull final Map<String, byte[]> files,
                            @NotNull final String root, @NotNull final XiniProfile profile,
                            @NotNull final CaseHost host, @NotNull final List<ExecutionTier> tiers) {
        if (!kind.equals(RESULTS) && !kind.equals(COUNTS) && !kind.equals(MEMO)) {
            throw new IllegalArgumentException("not an execution kind: " + kind);
        }
        if (tiers.isEmpty()) {
            throw new IllegalArgumentException("no execution tier");
        }
        if (ScriptSnapshots.hasErrors(ScriptLoad.of(files, root, profile, host))) {
            throw new AssertionError("execution kind on a load with errors");
        }
        Rendered first = null;
        ExecutionTier firstTier = null;
        for (final ExecutionTier tier : tiers) {
            final Rendered text;
            try (ScriptRun run = ScriptRun.of(files, root, profile, host, tier)) {
                text = switch (kind) {
                    case RESULTS -> Rendered.of(results(run));
                    case COUNTS -> Rendered.of(counts(run));
                    default -> memoRendered(run, host.sequence().isEmpty() ? defaultSteps(run) : host.sequence(),
                            files);
                };
            }
            if (first == null) {
                first = text;
                firstTier = tier;
                continue;
            }
            final boolean counted = firstTier.hostCells() && tier.hostCells();
            final String expected = counted ? first.full() : first.outcomes();
            final String actual = counted ? text.full() : text.outcomes();
            if (!expected.equals(actual)) {
                throw new AssertionError("tiers " + firstTier.name() + " and " + tier.name() + " differ in " + kind
                        + ":\n" + firstTier.name() + ":\n" + expected + tier.name() + ":\n" + actual);
            }
        }
        return first.full();
    }

    /**
     * Lists constant failures, then the outcome of every computed key read on one set of cells, then the keys whose
     * scripts do not run, then every check that runs as {@code check path pass} or {@code check path fail CODE}, then
     * the outcome of every call of the host as {@code call f(args)} on the same cells.
     *
     * <p>A call the program refuses, since it has no function at that path or the arguments do not fit, reads
     * {@code call f(args) - refused}.
     *
     * @param run state of the load
     * @return snapshot text, one line per entry
     */
    @NotNull
    static String results(@NotNull final ScriptRun run) {
        Objects.requireNonNull(run, "run");
        final StringBuilder text = new StringBuilder();
        for (final Diagnostic failure : run.constantFailures()) {
            text.append("const ! ").append(ScriptSnapshots.codeOf(failure)).append(' ')
                    .append(run.position(failure)).append('\n');
        }
        for (final XiniPath key : run.computedKeys()) {
            text.append(line(key.toString(), run.read(key))).append('\n');
        }
        for (final XiniPath key : run.denied()) {
            text.append(key).append(" - not run\n");
        }
        for (final XiniPath check : run.checks()) {
            text.append(checkLine(check, run.check(check))).append('\n');
        }
        for (final HostCallSpec call : run.host().calls()) {
            final ScriptOutcome outcome;
            try {
                outcome = run.call(call.function(), call.arguments());
            } catch (final IllegalArgumentException refused) {
                text.append("call ").append(call.text()).append(" - refused\n");
                continue;
            }
            text.append(line("call " + call.text(), outcome)).append('\n');
        }
        return text.toString();
    }

    /**
     * Renders the outcome of one check as {@code check path pass} or {@code check path fail CODE}.
     *
     * <p>A check passes when it yields {@code true}, {@code Ok(())} or nothing. A {@code false} or an {@code Err}
     * that reaches the snapshot fails with {@code XINI3022}, the code of a failed check; a trap fails with its own
     * code. The message of a failure is never shown, since it may carry a secret value.
     *
     * @param check path of the check
     * @param outcome its outcome
     * @return one line without a line end
     */
    @NotNull
    static String checkLine(@NotNull final XiniPath check, @NotNull final ScriptOutcome outcome) {
        final String subject = "check " + check;
        return switch (outcome) {
            case ScriptOutcome.Trapped trapped -> subject + " fail " + trapped.failure().code().id();
            case ScriptOutcome.Value value -> value.value() instanceof final XiniValue.Bool bool && !bool.value()
                    ? subject + " fail " + CHECK_FAILED : subject + " pass";
            case ScriptOutcome.Nothing nothing -> subject + " pass";
            case ScriptOutcome.ReturnedError error -> subject + " fail " + CHECK_FAILED;
        };
    }

    /**
     * Lists the counters of every computed key, each read on new empty cells.
     *
     * @param run state of the load
     * @return snapshot text, one line per computed key
     */
    @NotNull
    static String counts(@NotNull final ScriptRun run) {
        Objects.requireNonNull(run, "run");
        final StringBuilder text = new StringBuilder();
        for (final XiniPath key : run.computedKeys()) {
            final ScriptOutcome outcome = run.fresh(key);
            text.append(key);
            if (outcome.isSecret()) {
                text.append(' ').append(XiniValue.MASK);
            } else {
                final ScriptStats stats = outcome.stats();
                text.append(" steps=").append(stats.steps()).append(" depth=").append(stats.maxCallDepth())
                        .append(" units=").append(stats.allocationUnits()).append(" output=")
                        .append(stats.outputChars());
            }
            text.append('\n');
        }
        return text.toString();
    }

    /**
     * Runs a sequence of steps and lists, after each, its result and the evaluations and hits of the cells.
     *
     * @param first first state of the load
     * @param steps steps in order
     * @param caseFiles files of the case by name, the source of every replacement
     * @return snapshot text
     * @throws IllegalArgumentException if a replacement names a file the case does not have
     */
    @NotNull
    static String memo(@NotNull final ScriptRun first, @NotNull final List<MemoStep> steps,
                       @NotNull final Map<String, byte[]> caseFiles) {
        return memoRendered(first, steps, caseFiles).full();
    }

    /**
     * Runs a sequence of steps and renders it twice: with the counters of the cells after each step, and with the
     * steps and their results alone.
     *
     * @param first first state of the load
     * @param steps steps in order
     * @param caseFiles files of the case by name, the source of every replacement
     * @return both texts
     * @throws IllegalArgumentException if a replacement names a file the case does not have
     */
    @NotNull
    private static Rendered memoRendered(@NotNull final ScriptRun first, @NotNull final List<MemoStep> steps,
                                         @NotNull final Map<String, byte[]> caseFiles) {
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(steps, "steps");
        Objects.requireNonNull(caseFiles, "caseFiles");
        final StringBuilder text = new StringBuilder("evaluations total=").append(first.log().total()).append('\n');
        final StringBuilder outcomes = new StringBuilder();
        final List<ScriptRun> opened = new ArrayList<>();
        ScriptRun run = first;
        try {
            for (final MemoStep step : steps) {
                text.append(step.text()).append('\n');
                outcomes.append(step.text()).append('\n');
                switch (step) {
                    case MemoStep.Read read -> {
                        final String line = line(read.key().toString(), run.read(read.key()));
                        text.append(line).append('\n');
                        outcomes.append(line).append('\n');
                    }
                    case MemoStep.Next next -> {
                        final Map<String, byte[]> replaced = new LinkedHashMap<>();
                        for (final Map.Entry<String, String> entry : next.replace().entrySet()) {
                            final byte[] bytes = caseFiles.get(entry.getValue());
                            if (bytes == null) {
                                throw new IllegalArgumentException("replace names an unknown case file '"
                                        + entry.getValue() + "'");
                            }
                            replaced.put(entry.getKey(), bytes);
                        }
                        run = run.next(replaced);
                        opened.add(run);
                    }
                }
                text.append(counters(run)).append('\n');
            }
        } finally {
            for (final ScriptRun state : opened) {
                state.close();
            }
        }
        return new Rendered(text.toString(), outcomes.toString());
    }

    /**
     * Returns the default steps of a corpus case: every computed key read, then every key read again.
     *
     * @param run state of the load
     * @return the steps
     */
    @NotNull
    static List<MemoStep> defaultSteps(@NotNull final ScriptRun run) {
        final List<MemoStep> steps = new ArrayList<>();
        for (int round = 0; round < 2; round++) {
            for (final XiniPath key : run.computedKeys()) {
                steps.add(new MemoStep.Read(key));
            }
        }
        return List.copyOf(steps);
    }

    /**
     * Renders the non-zero evaluations and hits of the computed keys of a state, sorted by path.
     *
     * @param run state of the load
     * @return two lines without the final line break
     */
    @NotNull
    private static String counters(@NotNull final ScriptRun run) {
        final EvaluationLog log = run.log();
        final TreeSet<String> sorted = new TreeSet<>();
        final HashMap<String, XiniPath> byText = new HashMap<>();
        for (final XiniPath key : run.computedKeys()) {
            sorted.add(key.toString());
            byText.put(key.toString(), key);
        }
        final StringBuilder evaluations = new StringBuilder("evaluations");
        final StringBuilder hits = new StringBuilder("hits");
        for (final String key : sorted) {
            final XiniPath path = byText.get(key);
            final long evaluated = log.evaluations(path);
            if (evaluated != 0L) {
                evaluations.append(' ').append(key).append('=').append(evaluated);
            }
            final long hit = log.hits(path);
            if (hit != 0L) {
                hits.append(' ').append(key).append('=').append(hit);
            }
        }
        return evaluations + "\n" + hits;
    }

    /**
     * Renders one outcome in the form of the {@code results} snapshot.
     *
     * @param subject path or call text that opens the line
     * @param outcome outcome to render
     * @return the line without its line break
     */
    @NotNull
    static String line(@NotNull final String subject, @NotNull final ScriptOutcome outcome) {
        if (outcome instanceof final ScriptOutcome.Trapped trapped) {
            final ScriptFailure failure = trapped.failure();
            final StringBuilder text = new StringBuilder(subject).append(" ! ").append(failure.code().id());
            if (outcome.isSecret()) {
                return text.append(' ').append(XiniValue.MASK).toString();
            }
            text.append(" [");
            String separator = "";
            for (final XiniPath key : failure.keyChain()) {
                text.append(separator).append(key);
                separator = " > ";
            }
            return text.append(']').toString();
        }
        if (outcome.isSecret()) {
            return subject + " = " + XiniValue.MASK;
        }
        return switch (outcome) {
            case ScriptOutcome.Value value -> subject + " = " + value(value.value());
            case ScriptOutcome.Nothing nothing -> subject + " = none";
            case ScriptOutcome.ReturnedError error -> subject + " = Err " + value(error.error());
            case ScriptOutcome.Trapped trapped -> throw new AssertionError("handled above");
        };
    }

    /**
     * Renders a value as its type and its escaped text.
     *
     * @param value value
     * @return {@code <type> <escaped text>}
     */
    @NotNull
    private static String value(@NotNull final XiniValue value) {
        return value.type() + " " + escape(value.text());
    }

    /**
     * Escapes a backslash and every control character, so a value stays on one line.
     *
     * @param text text to escape
     * @return the escaped text
     */
    @NotNull
    static String escape(@NotNull final String text) {
        final StringBuilder result = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            switch (character) {
                case '\\' -> result.append("\\\\");
                case '\n' -> result.append("\\n");
                case '\r' -> result.append("\\r");
                case '\t' -> result.append("\\t");
                default -> {
                    if (Character.isISOControl(character)) {
                        result.append(String.format(Locale.ROOT, "\\u{%X}", (int) character));
                    } else {
                        result.append(character);
                    }
                }
            }
        }
        return result.toString();
    }

    /**
     * One execution snapshot in two forms: the full text, and the part that does not depend on where the scripts run.
     *
     * <p>Only the {@value #MEMO} kind has a difference: its counter lines count the evaluations and memo hits on the
     * cells of the harness, which a tier whose scripts run elsewhere does not touch.
     *
     * @param full complete snapshot text
     * @param outcomes the text without counter lines
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Rendered(@NotNull String full, @NotNull String outcomes) {

        /**
         * Wraps a snapshot that has no counter lines.
         *
         * @param text snapshot text
         * @return both forms equal to the text
         */
        @NotNull
        static Rendered of(@NotNull final String text) {
            return new Rendered(text, text);
        }
    }
}
