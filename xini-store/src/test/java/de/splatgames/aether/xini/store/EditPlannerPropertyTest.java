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

package de.splatgames.aether.xini.store;

import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.plan.CommentPolicy;
import de.splatgames.aether.xini.store.plan.InsertionPoint;
import de.splatgames.aether.xini.store.plan.WriteTarget;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks randomized planner/coalescer sequences against an ordered reference map.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EditPlannerPropertyTest {

    /**
     * Fixed operation count that remains well below the change-log bound.
     */
    private static final int OPERATIONS = 2_000;
    /**
     * Number of deterministic randomized multi-file loads.
     */
    private static final int LOAD_CASES = 500;

    @Test
    @DisplayName("random set and remove outcomes agree with an ordered reference model")
    void agreesWithOrderedReferenceModel() {
        final EditPlanner planner = planner();
        final Random random = new Random(0x5A17E3D1L);
        final Map<XiniPath, ExpectedChange> reference = new LinkedHashMap<>();
        ChangeLog actual = ChangeLog.empty();
        for (int index = 0; index < OPERATIONS; index++) {
            final XiniPath path = XiniPath.of("k" + random.nextInt(12));
            final PlanResult result;
            final PlanResult.Outcome expected;
            if (random.nextBoolean()) {
                final int value = random.nextInt(8);
                result = planner.planSet(path, XiniValue.of(value), actual);
                expected = expectedSet(path, value, reference);
            } else {
                final CommentPolicy comments = switch (random.nextInt(3)) {
                    case 0 -> CommentPolicy.ATTACHED;
                    case 1 -> CommentPolicy.SAME_LINE;
                    default -> CommentPolicy.NONE;
                };
                result = planner.planRemove(path, comments, actual);
                expected = expectedRemove(path, reference);
            }
            assertThat(result.outcome()).as("outcome after operation %s", index).isEqualTo(expected);
            actual = result.applyTo(actual);
            assertReference(actual, reference, index);
            if (index % 31 == 0) {
                final int key = random.nextInt(6);
                final XiniPath restoredPath = XiniPath.of("k" + key);
                final PlanResult restored = planner.planSet(restoredPath, XiniValue.of(key), actual);
                final PlanResult.Outcome restoredExpected = expectedSet(restoredPath, key, reference);

                assertThat(restored.outcome()).as("restore outcome after operation %s", index)
                        .isEqualTo(restoredExpected);
                actual = restored.applyTo(actual);
                assertReference(actual, reference, index);
            }
        }
    }

    @Test
    @DisplayName("random multi-file plans target only active definitions and safe insertion points")
    void targetsOnlyActiveSourceLocations() {
        final Random random = new Random(0x1973A11CL);
        for (int caseIndex = 0; caseIndex < LOAD_CASES; caseIndex++) {
            final int first = random.nextInt(1_000);
            final int second = random.nextInt(1_000);
            final int root = random.nextInt(1_000);
            final int shape = random.nextInt(4);
            final Map<String, String> files = new LinkedHashMap<>();
            files.put("a.xini", "#xini 1\n[shared]\na = " + first + "\n");
            files.put("b.xini", "#xini 1\n[shared]\nb = " + second + "\n");
            final String includes = random.nextBoolean()
                    ? "#include 'a.xini'\n#include 'b.xini'\n"
                    : "#include 'b.xini'\n#include 'a.xini'\n";
            final String rootBody = switch (shape) {
                case 0 -> "top = " + root + "\n[shared]\nroot = " + root + "\n"
                        + "#if defined(FLAG)\nconditional = 1\n#else\nconditional = 2\n#endif\n";
                case 1 -> "[shared]\n#if defined(FLAG)\nroot = " + root
                        + "\n#else\nroot = " + (root + 1) + "\n#endif\ntop = " + root + "\n";
                case 2 -> "[other]\ntop = " + root + "\n[shared]\nroot = " + root
                        + "\n[extra]\nvalue = " + (root + 2) + "\n";
                default -> "#if defined(FLAG)\n[shared]\nroot = " + root
                        + "\n#else\n[shared]\nroot = " + (root + 1) + "\n#endif\ntop = " + root + "\n";
            };
            files.put("app.xini", "#xini 1\n" + includes + rootBody);
            final Fixture fixture = fixture(files, "app.xini");
            ChangeLog log = ChangeLog.empty();
            final List<XiniPath> paths = List.of(
                    XiniPath.of("top"), XiniPath.of("shared", "a"), XiniPath.of("shared", "b"),
                    XiniPath.of("shared", "root"), XiniPath.of("shared", "conditional"),
                    XiniPath.of("shared", "new"));
            for (int operation = 0; operation < 6; operation++) {
                final XiniPath path = paths.get(random.nextInt(paths.size()));
                final PlanResult result = random.nextBoolean()
                        ? fixture.planner().planSet(path, XiniValue.of(random.nextInt(1_000)), log)
                        : fixture.planner().planRemove(path, CommentPolicy.ATTACHED, log);
                assertActiveTargets(fixture, result, caseIndex, operation);
                log = result.applyTo(log);
            }

            final XiniPath revertPath = XiniPath.of("shared", "a");
            final ResolvedEntry loaded = fixture.evaluator().get(XiniModelQueries.SNAPSHOT, fixture.load())
                    .find(revertPath);
            final XiniValue loadedValue = Objects.requireNonNull(
                    Objects.requireNonNull(loaded, "loaded entry").value(), "loaded value");
            final PlanResult changed = fixture.planner().planSet(revertPath, XiniValue.of(first + 1_000),
                    ChangeLog.empty());
            final ChangeLog changedLog = changed.applyTo(ChangeLog.empty());
            final PlanResult reverted = fixture.planner().planSet(revertPath, loadedValue, changedLog);
            assertThat(reverted.outcome()).as("revert outcome for case %s", caseIndex)
                    .isEqualTo(PlanResult.Outcome.REVERTED);
            assertThat(reverted.applyTo(changedLog).contains(revertPath))
                    .as("reverted path for case %s", caseIndex).isFalse();
        }
    }

    @Test
    @DisplayName("conditional section insertion stays inside the selected active branch")
    void insertsInsideActiveConditionalSection() {
        final String text = """
                #xini 1
                #if defined(FLAG)
                [shared]
                ignored = 1
                #else
                [shared]
                kept = 2
                #endif
                """;
        final Fixture fixture = fixture(Map.of("app.xini", text), "app.xini");
        final PlanResult result = fixture.planner().planSet(XiniPath.of("shared", "added"), XiniValue.of(3),
                ChangeLog.empty());
        final InsertionPoint point = Objects.requireNonNull(
                Objects.requireNonNull(result.change(), "planned change").targets().getFirst().insertion(),
                "insertion point");

        assertThat(point.kind()).isEqualTo(InsertionPoint.Kind.AFTER_ITEM);
        assertThat(point.isConditional()).isTrue();
        assertThat(point.offset()).isEqualTo(text.indexOf("#endif"));
    }

    /**
     * Computes the independent coalescing outcome of a set against six loaded integer keys.
     *
     * @param path changed path
     * @param value requested integer value
     * @param reference independent pending-state model
     * @return expected planner outcome
     */
    @NotNull
    private static PlanResult.Outcome expectedSet(@NotNull final XiniPath path, final int value,
                                                  @NotNull final Map<XiniPath, ExpectedChange> reference) {
        final int loadedValue = keyNumber(path);
        final boolean loaded = loadedValue < 6;
        final ExpectedChange pending = reference.get(path);
        if (loaded && value == loadedValue) {
            if (pending == null) {
                return PlanResult.Outcome.UNCHANGED;
            }
            reference.remove(path);
            return PlanResult.Outcome.REVERTED;
        }
        if (pending != null && pending.kind() != ExpectedKind.REMOVE && pending.value() == value) {
            return PlanResult.Outcome.UNCHANGED;
        }
        reference.put(path, new ExpectedChange(loaded ? ExpectedKind.UPDATE : ExpectedKind.INSERT, value));
        return PlanResult.Outcome.PLANNED;
    }

    /**
     * Computes the independent coalescing outcome of a removal against six loaded integer keys.
     *
     * @param path removed path
     * @param reference independent pending-state model
     * @return expected planner outcome
     */
    @NotNull
    private static PlanResult.Outcome expectedRemove(@NotNull final XiniPath path,
                                                     @NotNull final Map<XiniPath, ExpectedChange> reference) {
        if (keyNumber(path) < 6) {
            reference.put(path, new ExpectedChange(ExpectedKind.REMOVE, 0));
            return PlanResult.Outcome.PLANNED;
        }
        if (reference.remove(path) != null) {
            return PlanResult.Outcome.REVERTED;
        }
        return PlanResult.Outcome.UNCHANGED;
    }

    /**
     * Checks the planner log against the independent ordered model.
     *
     * @param actual planner-produced change log
     * @param reference independent pending-state model
     * @param operation zero-based operation index
     */
    private static void assertReference(@NotNull final ChangeLog actual,
                                        @NotNull final Map<XiniPath, ExpectedChange> reference,
                                        final int operation) {
        assertThat(actual.paths()).as("paths after operation %s", operation)
                .containsExactlyElementsOf(reference.keySet());
        assertThat(actual.size()).as("size after operation %s", operation).isLessThanOrEqualTo(12);
        for (final Map.Entry<XiniPath, ExpectedChange> entry : reference.entrySet()) {
            final PendingChange actualChange = Objects.requireNonNull(actual.find(entry.getKey()), "pending change");
            final ExpectedChange expectedChange = entry.getValue();
            assertThat(actualChange.kind().name()).as("kind for %s after operation %s", entry.getKey(), operation)
                    .isEqualTo(expectedChange.kind().name());
            if (expectedChange.kind() != ExpectedKind.REMOVE) {
                assertThat(actualChange.value()).as("value for %s after operation %s", entry.getKey(), operation)
                        .isEqualTo(XiniValue.of(expectedChange.value()));
            }
        }
    }

    /**
     * Returns the numeric suffix of a generated root key.
     *
     * @param path generated one-segment path
     * @return nonnegative key number
     */
    private static int keyNumber(@NotNull final XiniPath path) {
        return Integer.parseInt(path.last().substring(1));
    }

    /**
     * Distinguishes pending changes in the independent reference model.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum ExpectedKind {
        /**
         * Replaces an existing key.
         */
        UPDATE,
        /**
         * Adds an absent key.
         */
        INSERT,
        /**
         * Removes an existing key.
         */
        REMOVE
    }

    /**
     * Holds one independent pending-state transition.
     *
     * @param kind pending transition kind
     * @param value requested integer, ignored by removals
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ExpectedChange(@NotNull ExpectedKind kind, int value) {
    }

    /**
     * Builds a planner over six loaded keys and six absent keys.
     *
     * @return configured planner
     */
    @NotNull
    private static EditPlanner planner() {
        final List<String> lines = new ArrayList<>();
        lines.add("#xini 1");
        for (int index = 0; index < 6; index++) {
            lines.add("k" + index + " = " + index);
        }
        final String text = String.join("\n", lines) + '\n';
        return fixture(Map.of("app.xini", text), "app.xini").planner();
    }

    /**
     * Asserts that every planned target belongs to active source text.
     *
     * @param fixture owning model load
     * @param result planning result
     * @param caseIndex randomized case index
     * @param operation operation index in the case
     */
    private static void assertActiveTargets(@NotNull final Fixture fixture, @NotNull final PlanResult result,
                                            final int caseIndex, final int operation) {
        if (result.outcome() != PlanResult.Outcome.PLANNED) {
            return;
        }
        final PendingChange change = Objects.requireNonNull(result.change(), "planned change");
        for (final WriteTarget target : change.targets()) {
            final ResourceId resource = target.file();
            final FileKey file = new FileKey(fixture.load(), resource);
            final ActiveItems active = fixture.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, file);
            if (target.kind() == WriteTarget.Kind.DEFINITION) {
                final FileEntries entries = fixture.evaluator().get(XiniModelQueries.FILE_ENTRIES, file);
                final boolean matching = entries.declarations().stream().anyMatch(declaration ->
                        declaration.path().equals(change.path()) && declaration.line() == target.line()
                                && active.isActive(declaration.span().start()));
                assertThat(matching).as("active definition in case %s operation %s", caseIndex, operation)
                        .isTrue();
            } else {
                final InsertionPoint point = Objects.requireNonNull(target.insertion(), "insertion point");
                assertThat(active.isActive(point.offset()))
                        .as("active insertion in case %s operation %s", caseIndex, operation).isTrue();
            }
        }
    }

    /**
     * Loads a bounded set of memory files and builds one planner.
     *
     * @param files file names to complete source text
     * @param root root file name
     * @return configured evaluator, load key, and planner
     */
    @NotNull
    private static Fixture fixture(@NotNull final Map<String, String> files, @NotNull final String root) {
        final Map<String, byte[]> bytes = new LinkedHashMap<>();
        for (final Map.Entry<String, String> entry : files.entrySet()) {
            bytes.put(entry.getKey(), entry.getValue().getBytes(StandardCharsets.UTF_8));
        }
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8,
                LoadLimits.defaults().maxFileBytes());
        final ResourceResolver resolver = XiniResolvers.memory(bytes, decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve(root, null);
        final LoadKey load = LoadKey.of(found.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, load, XiniLoadOptions.of(resources))
                .build();
        return new Fixture(evaluator, load, EditPlanner.builder(evaluator, load).build());
    }

    /**
     * Retains one multi-file model load and planner.
     *
     * @param evaluator configured evaluator
     * @param load load query key
     * @param planner planner over the load
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Fixture(@NotNull QueryEvaluator evaluator, @NotNull LoadKey load,
                           @NotNull EditPlanner planner) {
    }
}
