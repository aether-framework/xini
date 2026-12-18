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

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that public save previews, summaries and diagnostics never expose secret values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniStoreSecretTest {

    /**
     * Secret marker searched across every public representation.
     */
    private static final String SECRET = "S3CR3T-MARKER-0123456789";

    @Test
    @DisplayName("a secret update masks its public edit while writing the value")
    void masksSecretUpdate() {
        final String old = "OLD-S3CR3T-MARKER-9876543210";
        final SaveCorpus.State state = SaveCorpus.load(("#xini 1\nsecret password = \"" + old + "\"\n")
                .getBytes(StandardCharsets.UTF_8));
        final ChangeLog log = state.planner().planSet(XiniPath.of("password"), XiniValue.of(SECRET),
                ChangeLog.empty()).applyTo(ChangeLog.empty());

        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(), log);
        final SaveResult result = state.xiniStore().save(plan, XiniSaveOptions.defaults());
        final SavePlan.Edit edit = plan.root().edits().getFirst();
        final Path path = state.path(plan.root().resource());
        final List<String> representations = representations(plan, result);

        assertAll(
                () -> assertThat(edit.isMasked()).isTrue(),
                () -> assertThat(edit.replacement()).isEqualTo("***"),
                () -> assertThat(representations).allSatisfy(value -> assertThat(value)
                        .doesNotContain(SECRET, old)),
                () -> assertThat(new String(state.store().bytes(path), StandardCharsets.UTF_8)).contains(SECRET));
    }

    @Test
    @DisplayName("the first value of a secret declaration is masked in its public edit")
    void masksValueOfDelimiterLessDeclaration() {
        final SaveCorpus.State state = SaveCorpus.load(
                "#xini 1\nsecret k: string?\n".getBytes(StandardCharsets.UTF_8));
        final ChangeLog log = state.planner().planSet(XiniPath.of("k"), XiniValue.of(SECRET),
                ChangeLog.empty()).applyTo(ChangeLog.empty());

        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(), log);
        final SaveResult result = state.xiniStore().save(plan, XiniSaveOptions.defaults());

        assertAll(
                () -> assertThat(result.isSuccess()).isTrue(),
                () -> assertThat(plan.root().edits()).extracting(SavePlan.Edit::replacement).containsExactly("***"),
                () -> assertThat(representations(plan, result)).allSatisfy(value -> assertThat(value)
                        .doesNotContain(SECRET)),
                () -> assertThat(new String(state.store().bytes(state.path(plan.root().resource())),
                        StandardCharsets.UTF_8))
                        .isEqualTo("#xini 1\nsecret k: string? = \"" + SECRET + "\"\n"));
    }

    @Test
    @DisplayName("neither the count nor the literal of a secret quantity is visible")
    void masksSecretQuantity() {
        final SaveCorpus.State state = SaveCorpus.load(("#xini 1\nunit Ticks: long { t = 1, sec = 20t }\n"
                + "secret k: Ticks = 4561237t\n").getBytes(StandardCharsets.UTF_8));
        final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20)));
        final PlanResult planned = state.planner().planSet(XiniPath.of("k"),
                XiniValue.of(XiniQuantity.of(ticks, 7_891_234)), ChangeLog.empty());
        final PlanResult refused = state.planner().planSet(XiniPath.of("k"), XiniValue.of(7_891_234),
                ChangeLog.empty());
        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(),
                planned.applyTo(ChangeLog.empty()));
        final SaveResult result = state.xiniStore().save(plan, XiniSaveOptions.defaults());
        final List<String> representations = representations(plan, result);
        representations.add(planned.toString());
        representations.add(refused.toString());
        for (final de.splatgames.aether.nodes.diagnostic.Diagnostic diagnostic : refused.diagnostics()) {
            representations.add(diagnostic.toString());
            representations.add(diagnostic.message().toPlainString());
            diagnostic.notes().forEach(note -> representations.add(note.message().toPlainString()));
        }

        assertAll(
                () -> assertThat(plan.root().edits().getFirst().replacement()).isEqualTo("***"),
                () -> assertThat(refused.outcome()).isEqualTo(PlanResult.Outcome.REFUSED),
                () -> assertThat(refused.diagnostics().getFirst().notes()).hasSize(1),
                () -> assertThat(representations).allSatisfy(value -> assertThat(value)
                        .doesNotContain("4561237", "7891234", "7_891_234")),
                () -> assertThat(new String(state.store().bytes(state.path(plan.root().resource())),
                        StandardCharsets.UTF_8)).endsWith("secret k: Ticks = 7891234t\n"));
    }

    @Test
    @DisplayName("a secret key with a malformed list stays secret when the list is replaced")
    void masksMalformedSecretComposite() {
        final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20)));
        final XiniValue quantities = XiniValue.of(List.of(XiniValue.of(XiniQuantity.of(ticks, 4_561_237))));
        final XiniValue numbers = XiniValue.of(List.of(XiniValue.of(4_561_237)));
        final java.util.Map<String, XiniValue> cases = java.util.Map.of("secret p: List<Ticks> = [5hp]\n", quantities,
                "secret p: List<int> = [5hp]\n", numbers, "secret p = [5hp]\n", numbers,
                "secret [s]\np: List<Ticks> = [5hp]\n", quantities);
        cases.forEach((line, value) -> {
            final SaveCorpus.State state = SaveCorpus.load(("#xini 1\nunit Ticks: long { t = 1, sec = 20t }\n"
                    + line).getBytes(StandardCharsets.UTF_8));
            final XiniPath path = line.contains("[s]") ? XiniPath.of("s", "p") : XiniPath.of("p");
            final PlanResult planned = state.planner().planSet(path, value, ChangeLog.empty());
            final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(),
                    planned.applyTo(ChangeLog.empty()));
            final SaveResult result = state.xiniStore().save(plan, XiniSaveOptions.defaults());
            final List<String> representations = representations(plan, result);
            representations.add(planned.toString());

            assertAll(line,
                    () -> assertThat(planned.change().isSecret()).isTrue(),
                    () -> assertThat(plan.root().edits()).extracting(SavePlan.Edit::replacement)
                            .containsExactly("***"),
                    () -> assertThat(representations).allSatisfy(text -> assertThat(text)
                            .doesNotContain("4561237")),
                    () -> assertThat(new String(state.store().bytes(state.path(plan.root().resource())),
                            StandardCharsets.UTF_8)).contains(line.substring(0, line.indexOf(" = ") + 3) + "[4561237"));
        });
    }

    @Test
    @DisplayName("a secret insertion masks the complete inserted line")
    void masksSecretInsertion() {
        final SaveCorpus.State state = SaveCorpus.load("#xini 1\nsecret [auth]\n".getBytes(StandardCharsets.UTF_8));
        final ChangeLog log = state.planner().planSet(XiniPath.of("auth", "token"), XiniValue.of(SECRET),
                ChangeLog.empty()).applyTo(ChangeLog.empty());

        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(), log);
        final SavePlan.Edit edit = plan.root().edits().getFirst();

        assertAll(
                () -> assertThat(edit.isMasked()).isTrue(),
                () -> assertThat(edit.replacement()).isEqualTo("***"),
                () -> assertThat(List.of(plan, plan.root(), edit).toString()).doesNotContain(SECRET));
    }

    @Test
    @DisplayName("the preview masks a new key whose profile gives it the name of a secret")
    void masksOtherSpellingOfSecret() {
        for (final String path : List.of("NET.PassWord", "VAULT.tok")) {
            final SaveCorpus.State state = SaveCorpus.load(Map.of("app.xini", ("#xini 1\n#include 'net.ini'\n"
                            + "secret [Vault]\n[Net]\nsecret password = old\n").getBytes(StandardCharsets.UTF_8),
                    "net.ini", "[NET]\nhost=a\n[VAULT]\n".getBytes(StandardCharsets.UTF_8)), "app.xini",
                    XiniProfile.WINDOWS);
            final PlanResult planned = state.planner().planSet(XiniPath.parse(path), XiniValue.of(SECRET),
                    ChangeLog.empty());

            final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(),
                    planned.applyTo(ChangeLog.empty()));
            final List<SavePlan.Edit> edits = plan.files().stream().flatMap(file -> file.edits().stream()).toList();
            final List<String> representations = representations(plan,
                    state.xiniStore().save(plan, XiniSaveOptions.defaults()));
            representations.add(planned.toString());

            assertAll(path,
                    () -> assertThat(plan.hasErrors()).isFalse(),
                    () -> assertThat(edits).singleElement().satisfies(edit -> {
                        assertThat(edit.isMasked()).isTrue();
                        assertThat(edit.replacement()).isEqualTo("***");
                    }),
                    () -> assertThat(representations).allSatisfy(text -> assertThat(text).doesNotContain(SECRET)));
        }
    }

    @Test
    @DisplayName("a secret new section before an EOF character remains masked")
    void masksSecretNewSectionBeforeEofCharacter() {
        final SaveCorpus.State state = SaveCorpus.load(("#xini 1\n[s]\nk = 1\n" + '\u001a')
                .getBytes(StandardCharsets.UTF_8));
        final ChangeLog log = state.planner().planSet(XiniPath.of("auth", "token"),
                XiniValue.secret(XiniValue.of(SECRET)), ChangeLog.empty()).applyTo(ChangeLog.empty());

        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(), log);
        final SavePlan.Edit edit = plan.root().edits().getFirst();

        assertAll(
                () -> assertThat(edit.isMasked()).isTrue(),
                () -> assertThat(edit.replacement()).isEqualTo("***"),
                () -> assertThat(List.of(plan, plan.root(), edit).toString()).doesNotContain(SECRET));
    }

    @Test
    @DisplayName("many secret updates retain one masked preview per update")
    void masksManySecretUpdates() {
        final StringBuilder source = new StringBuilder("#xini 1\n");
        for (int index = 0; index < 256; index++) {
            source.append("secret key").append(index).append(" = old\n");
        }
        final SaveCorpus.State state = SaveCorpus.load(source.toString().getBytes(StandardCharsets.UTF_8));
        ChangeLog log = ChangeLog.empty();
        for (int index = 0; index < 256; index++) {
            final PlanResult operation = state.planner().planSet(XiniPath.of("key" + index),
                    XiniValue.secret(XiniValue.of(SECRET + index)), log);
            assertThat(operation.outcome()).isEqualTo(PlanResult.Outcome.PLANNED);
            log = operation.applyTo(log);
        }

        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(), log);

        assertThat(plan.root().edits()).hasSize(256).allSatisfy(edit -> {
            assertThat(edit.isMasked()).isTrue();
            assertThat(edit.replacement()).isEqualTo("***");
        });
    }

    /**
     * Collects every public string representation and diagnostic message of a save.
     *
     * @param plan save plan
     * @param result save result
     * @return observable strings
     */
    @NotNull
    private static List<String> representations(@NotNull final SavePlan plan,
                                                @NotNull final SaveResult result) {
        final List<String> values = new ArrayList<>();
        values.add(plan.toString());
        values.add(plan.root().toString());
        values.add(plan.root().edits().toString());
        values.add(result.toString());
        values.add(result.files().toString());
        for (final de.splatgames.aether.nodes.diagnostic.Diagnostic diagnostic : result.diagnostics()) {
            values.add(diagnostic.toString());
            values.add(diagnostic.message().toPlainString());
        }
        return values;
    }
}
