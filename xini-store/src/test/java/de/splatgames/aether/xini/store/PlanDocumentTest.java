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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.load.XiniDocument;
import org.jetbrains.annotations.NotNull;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.source.OriginKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies plans that replace the text of one whole file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class PlanDocumentTest {

    @Test
    @DisplayName("the new text is planned against the image of the document and saved")
    void plansAndSaves() {
        final SaveCorpus.State state = state("#xini 1\nk = 1\n");
        final XiniStore store = state.xiniStore();

        final SavePlan plan = store.planDocument(state.evaluator(), state.load(),
                document(state, "#xini 1\n; c\nk = 2\n"), Cancellation.NONE);
        final SaveResult result = store.save(plan, XiniSaveOptions.defaults());

        assertAll(
                () -> assertThat(plan.hasErrors()).isFalse(),
                () -> assertThat(plan.files()).hasSize(1),
                () -> assertThat(plan.root()).isSameAs(plan.files().getFirst()),
                () -> assertThat(plan.root().edits()).isEmpty(),
                () -> assertThat(plan.root().after().text().asString()).isEqualTo("#xini 1\n; c\nk = 2\n"),
                () -> assertThat(result.isSuccess()).isTrue(),
                () -> assertThat(state.store().bytes(state.path(plan.root().resource()))).containsExactly(
                        "#xini 1\n; c\nk = 2\n".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("a module of the standard library is refused as part of XINI")
    void refusesALibraryModule() {
        final ResourceResolver resolver = XiniResolvers.memory(Map.of("app.xini",
                "#xini 1.1\n#include 'xini:units'\n".getBytes(StandardCharsets.UTF_8)),
                XiniResolvers.decoder(StandardCharsets.UTF_8, LoadLimits.MAX_FILE_BYTES_CEILING));
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final LoadKey load = LoadKey.of(((ResourceLookup.Found) resources.resolve("app.xini", null)).resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, load, XiniLoadOptions.of(resources))
                .build();
        final XiniDocument module = evaluator.get(XiniModelQueries.SOURCE_GRAPH, load)
                .documents().stream()
                .filter(document -> Objects.requireNonNull(document.image()).origin() == OriginKind.LIBRARY)
                .findFirst().orElseThrow();

        final SavePlan plan = XiniStore.builder().paths(resource -> Path.of("units.xini")).build()
                .planDocument(evaluator, load,
                module.withText(module.text() + "; c\n", Cancellation.NONE), Cancellation.NONE);

        assertThat(plan.hasErrors()).isTrue();
        assertThat(plan.diagnostics()).anySatisfy(diagnostic -> assertThat(diagnostic.toString())
                .contains("standard library"));
    }

    @Test
    @DisplayName("an unchanged text gives an empty plan")
    void plansNothingForTheSameText() {
        final SaveCorpus.State state = state("#xini 1\nk = 1\n");

        final SavePlan plan = state.xiniStore().planDocument(state.evaluator(), state.load(),
                document(state, "#xini 1\nk = 1\n"), Cancellation.NONE);

        assertThat(plan.isEmpty()).isTrue();
        assertThat(plan.root().isChanged()).isFalse();
    }

    @Test
    @DisplayName("a lone surrogate, a file without a path and a text over the size limit are errors of the plan")
    void reportsWhatCannotBeWritten() {
        final SaveCorpus.State state = state("#xini 1\nk = 1\n");
        final XiniStore nowhere = XiniStore.builder().paths(resource -> null).build();

        final SavePlan surrogate = state.xiniStore().planDocument(state.evaluator(), state.load(),
                document(state, "#xini 1\nk = '\ud800'\n"), Cancellation.NONE);
        final SavePlan pathless = nowhere.planDocument(state.evaluator(), state.load(),
                document(state, "#xini 1\nk = 2\n"), Cancellation.NONE);

        assertAll(
                () -> assertThat(surrogate.hasErrors()).isTrue(),
                () -> assertThat(surrogate.files().getFirst().after()).isNull(),
                () -> assertThat(surrogate.diagnostics()).hasSize(1),
                () -> assertThat(pathless.hasErrors()).isTrue(),
                () -> assertThat(pathless.diagnostics()).hasSize(1));
    }

    @Test
    @DisplayName("a document without an image or of another load is refused")
    void refusesForeignDocuments() {
        final SaveCorpus.State state = state("#xini 1\nk = 1\n");
        final SaveCorpus.State other = SaveCorpus.load(
                Map.of("other.xini", "#xini 1\n".getBytes(StandardCharsets.UTF_8)), "other.xini");
        final XiniStore store = state.xiniStore();

        assertAll(
                () -> assertThatThrownBy(() -> store.planDocument(state.evaluator(), state.load(),
                        XiniDocument.parse("app.xini", "k = 1\n"), Cancellation.NONE))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> store.planDocument(state.evaluator(), state.load(),
                        document(other, "k = 1\n"), Cancellation.NONE))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> store.planDocument(state.evaluator(), state.load(), null,
                        Cancellation.NONE)).isInstanceOf(NullPointerException.class).hasMessage("document"));
    }

    /**
     * Loads one root file.
     *
     * @param text content
     * @return loaded state
     */
    @NotNull
    private static SaveCorpus.State state(@NotNull final String text) {
        return SaveCorpus.load(text.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Replaces the text of the root document.
     *
     * @param state loaded state
     * @param text new text
     * @return changed document
     */
    @NotNull
    private static XiniDocument document(@NotNull final SaveCorpus.State state, @NotNull final String text) {
        return state.evaluator().get(XiniModelQueries.SOURCE_GRAPH, state.load()).root()
                .withText(text, Cancellation.NONE);
    }
}
