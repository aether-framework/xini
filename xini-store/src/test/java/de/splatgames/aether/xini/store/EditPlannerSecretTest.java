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
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that planning metadata, diagnostics, and summaries never expose secret payloads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EditPlannerSecretTest {

    /**
     * Secret text supplied by the caller and forbidden from observable metadata.
     */
    private static final String NEW_SECRET = "caller-secret-9fb46";
    /**
     * Secret text already present in source and forbidden from observable summaries.
     */
    private static final String OLD_SECRET = "stored-secret-28d7c";

    @Test
    @DisplayName("secret updates remain masked outside explicit value and spelling accessors")
    void masksSecretUpdateMetadata() {
        final PlannerLoad load = load("""
                #xini 1
                secret password = "%s"
                """.formatted(OLD_SECRET));
        final AtomicReference<XiniWriteRequest> seen = new AtomicReference<>();
        final EditPlanner planner = EditPlanner.builder(load.evaluator(), load.key())
                .policy(request -> {
                    seen.set(request);
                    return XiniWriteDecision.proceed();
                }).build();
        final PlanResult result = planner.planSet(XiniPath.of("password"), XiniValue.of(NEW_SECRET),
                ChangeLog.empty());
        final ChangeLog log = result.applyTo(ChangeLog.empty());
        final String observable = List.of(seen.get(), result, result.change(), log,
                result.diagnostics()).toString();

        assertAll(
                () -> assertThat(result.outcome()).isEqualTo(PlanResult.Outcome.PLANNED),
                () -> assertThat(result.change().isSecret()).isTrue(),
                () -> assertThat(result.change().value()).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(result.change().spelling()).contains(NEW_SECRET),
                () -> assertThat(observable).doesNotContain(NEW_SECRET, OLD_SECRET),
                () -> assertThat(seen.get().modifiers()).contains(XiniModifier.SECRET));
    }

    @Test
    @DisplayName("secret removal carries no source value through planning metadata")
    void masksSecretRemovalMetadata() {
        final PlannerLoad load = load("""
                #xini 1
                secret password = "%s"
                """.formatted(OLD_SECRET));
        final AtomicReference<XiniWriteRequest> seen = new AtomicReference<>();
        final EditPlanner planner = EditPlanner.builder(load.evaluator(), load.key())
                .policy(request -> {
                    seen.set(request);
                    return XiniWriteDecision.proceed();
                }).build();
        final PlanResult result = planner.planRemove(XiniPath.of("password"),
                de.splatgames.aether.xini.store.plan.CommentPolicy.ATTACHED, ChangeLog.empty());
        final ChangeLog log = result.applyTo(ChangeLog.empty());
        final String observable = List.of(seen.get(), result, result.change(), log,
                result.diagnostics()).toString();

        assertAll(
                () -> assertThat(result.outcome()).isEqualTo(PlanResult.Outcome.PLANNED),
                () -> assertThat(result.change().isSecret()).isTrue(),
                () -> assertThat(result.change().value()).isNull(),
                () -> assertThat(result.change().spelling()).isNull(),
                () -> assertThat(observable).doesNotContain(OLD_SECRET),
                () -> assertThat(seen.get().modifiers()).contains(XiniModifier.SECRET));
    }

    @Test
    @DisplayName("inherited and caller-masked secrets produce value-free refusals and summaries")
    void masksInheritedAndCallerSecrets() {
        final PlannerLoad load = load("""
                #xini 1
                secret [db]
                token = "%s"
                typed: int = 1
                plain = "visible"
                """.formatted(OLD_SECRET));
        final EditPlanner planner = EditPlanner.builder(load.evaluator(), load.key()).build();
        final PlanResult inherited = planner.planSet(XiniPath.of("db", "token"), XiniValue.of(NEW_SECRET),
                ChangeLog.empty());
        final PlanResult inserted = planner.planSet(XiniPath.of("db", "newToken"), XiniValue.of(NEW_SECRET),
                ChangeLog.empty());
        final PlanResult mismatch = planner.planSet(XiniPath.of("db", "typed"),
                XiniValue.secret(XiniValue.of(NEW_SECRET)), ChangeLog.empty());
        final PlanResult explicit = planner.planSet(XiniPath.of("db", "plain"),
                XiniValue.secret(XiniValue.of(NEW_SECRET)), ChangeLog.empty());
        final String observable = List.of(inherited, inherited.change(), inserted, inserted.change(), mismatch,
                mismatch.diagnostics(), explicit, explicit.change()).toString();

        assertAll(
                () -> assertThat(inherited.change().isSecret()).isTrue(),
                () -> assertThat(inserted.change().isSecret()).isTrue(),
                () -> assertThat(mismatch.outcome()).isEqualTo(PlanResult.Outcome.REFUSED),
                () -> assertThat(mismatch.diagnostics().getFirst().code().id()).isEqualTo("XINI4001"),
                () -> assertThat(explicit.change().isSecret()).isTrue(),
                () -> assertThat(observable).doesNotContain(NEW_SECRET, OLD_SECRET));
    }

    /**
     * Loads one memory document for a secret-planning test.
     *
     * @param text complete XINI text
     * @return evaluator and load key
     */
    @NotNull
    private static PlannerLoad load(@NotNull final String text) {
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8,
                LoadLimits.defaults().maxFileBytes());
        final ResourceResolver resolver = XiniResolvers.memory(
                Map.of("app.xini", text.getBytes(StandardCharsets.UTF_8)), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("app.xini", null);
        final LoadKey key = LoadKey.of(found.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, XiniLoadOptions.of(resources))
                .build();
        return new PlannerLoad(evaluator, key);
    }

    /**
     * Holds one configured model load.
     *
     * @param evaluator query evaluator
     * @param key load key
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record PlannerLoad(@NotNull QueryEvaluator evaluator, @NotNull LoadKey key) {
    }
}
