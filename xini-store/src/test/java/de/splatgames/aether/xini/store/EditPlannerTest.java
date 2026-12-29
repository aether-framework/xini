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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.plan.CommentPolicy;
import de.splatgames.aether.xini.store.plan.InsertionPoint;
import de.splatgames.aether.xini.store.plan.WriteTarget;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies edit planning order, targets, coalescing, policy legality, and diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EditPlannerTest {

    /**
     * Verifies ordinary and computed set operations.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class SetOperations {

        @Test
        @DisplayName("typed updates accept exact numeric conversion and reject another kind")
        void plansTypedUpdateAndRejectsMismatch() {
            final State state = load(Map.of("app.xini", "#xini 1\nport: int = 8080\n"), "app.xini");
            final PlanResult planned = state.planner().planSet(XiniPath.of("port"), XiniValue.of(5L),
                    ChangeLog.empty());
            final PlanResult refused = state.planner().planSet(XiniPath.of("port"), XiniValue.of("wrong"),
                    ChangeLog.empty());

            assertAll(
                    () -> assertThat(planned.diagnostics()).isEmpty(),
                    () -> assertThat(planned.outcome()).isEqualTo(PlanResult.Outcome.PLANNED),
                    () -> assertThat(planned.change().spelling()).isEqualTo("5"),
                    () -> assertThat(planned.change().targets().getFirst().line()).isEqualTo(2),
                    () -> assertThat(planned.writability()).isEqualTo(XiniWritability.WRITABLE),
                    () -> assertThat(refused.outcome()).isEqualTo(PlanResult.Outcome.REFUSED),
                    () -> assertThat(code(refused)).isEqualTo("XINI4001"),
                    () -> assertThat(Objects.requireNonNull(refused.diagnostics().getFirst().anchor()).span().start())
                            .isEqualTo(20),
                    () -> assertThat(refused.writability()).isEqualTo(XiniWritability.WRITABLE));
        }

        @Test
        @DisplayName("an unannotated XINI literal supplies the key type for exact conversion")
        void infersTypeFromWinnerLiteral() {
            final State state = load(Map.of("app.xini", "#xini 1\nk = 3\n"), "app.xini");
            final PlanResult numeric = state.planner().planSet(XiniPath.of("k"), XiniValue.of(5L),
                    ChangeLog.empty());
            final PlanResult wrongKind = state.planner().planSet(XiniPath.of("k"), XiniValue.of("x"),
                    ChangeLog.empty());

            assertAll(
                    () -> assertThat(numeric.outcome()).isEqualTo(PlanResult.Outcome.PLANNED),
                    () -> assertThat(numeric.change().spelling()).isEqualTo("5"),
                    () -> assertThat(code(wrongKind)).isEqualTo("XINI4001"));
        }

        @Test
        @DisplayName("text keys reject values from other XINI kinds")
        void rejectsNonTextUpdatesToTextKeys() {
            final State state = load(Map.of("app.xini", "#xini 1\ntext: string = \"value\"\n"), "app.xini");
            final PlanResult bool = state.planner().planSet(XiniPath.of("text"), XiniValue.of(true), ChangeLog.empty());
            final PlanResult list = state.planner().planSet(XiniPath.of("text"),
                    XiniValue.of(List.of(XiniValue.of(1), XiniValue.of(2))), ChangeLog.empty());
            final PlanResult duration = state.planner().planSet(XiniPath.of("text"),
                    XiniValue.of(Duration.ofSeconds(5)), ChangeLog.empty());

            assertAll(
                    () -> assertThat(code(bool)).isEqualTo("XINI4001"),
                    () -> assertThat(code(list)).isEqualTo("XINI4001"),
                    () -> assertThat(code(duration)).isEqualTo("XINI4001"));
        }

        @Test
        @DisplayName("read-only precedes type and volatile precedes computed and source checks")
        void followsSetPrecedence() {
            final State state = load(Map.of("app.xini", """
                    #xini 1
                    read-only typed: int = 1
                    volatile computed = ${ 1 + 2 }
                    """), "app.xini");
            final PlanResult readOnly = state.planner().planSet(XiniPath.of("typed"), XiniValue.of("wrong"),
                    ChangeLog.empty());
            final PlanResult volatileValue = state.planner().planSet(XiniPath.of("computed"), XiniValue.of(3),
                    ChangeLog.empty());

            assertAll(
                    () -> assertThat(code(readOnly)).isEqualTo("XINI4000"),
                    () -> assertThat(Objects.requireNonNull(readOnly.diagnostics().getFirst().anchor()).span().start())
                            .isEqualTo(18),
                    () -> assertThat(readOnly.writability()).isEqualTo(XiniWritability.READ_ONLY),
                    () -> assertThat(volatileValue.outcome()).isEqualTo(PlanResult.Outcome.VOLATILE),
                    () -> assertThat(volatileValue.change()).isNull(),
                    () -> assertThat(volatileValue.writability()).isEqualTo(XiniWritability.VOLATILE_ONLY));
        }

        @Test
        @DisplayName("read-only section modifiers protect descendant updates")
        void rejectsUpdateBelowReadOnlySection() {
            final State state = load(Map.of("app.xini", """
                    #xini 1
                    read-only [ro]
                    [ro.sub]
                    z = 1
                    """), "app.xini");
            final PlanResult result = state.planner().planSet(XiniPath.of("ro", "sub", "z"), XiniValue.of(2),
                    ChangeLog.empty());

            assertAll(
                    () -> assertThat(code(result)).isEqualTo("XINI4000"),
                    () -> assertThat(result.writability()).isEqualTo(XiniWritability.READ_ONLY));
        }

        @Test
        @DisplayName("computed values require replaceScript while symbol references remain settable")
        void distinguishesComputedAndSymbolValues() {
            final State state = load(Map.of("app.xini", """
                    #xini 1
                    #define PORT 7
                    symbol = ${PORT}
                    expression = ${ 1 + 2 }
                    """), "app.xini");
            final PlanResult unchanged = state.planner().planSet(XiniPath.of("symbol"), XiniValue.of(7),
                    ChangeLog.empty());
            final PlanResult symbol = state.planner().planSet(XiniPath.of("symbol"), XiniValue.of(8),
                    ChangeLog.empty());
            final PlanResult expression = state.planner().planSet(XiniPath.of("expression"), XiniValue.of(3),
                    ChangeLog.empty());

            assertAll(
                    () -> assertThat(unchanged.outcome()).isEqualTo(PlanResult.Outcome.UNCHANGED),
                    () -> assertThat(symbol.outcome()).isEqualTo(PlanResult.Outcome.PLANNED),
                    () -> assertThat(symbol.change().spelling()).isEqualTo("8"),
                    () -> assertThat(code(expression)).isEqualTo("XINI4002"),
                    () -> assertThat(expression.diagnostics()).hasSize(1));
        }

        @Test
        @DisplayName("a winner in a taken conditional branch is targeted and noted")
        void targetsTakenConditionalWinner() {
            final State state = load(Map.of("app.xini", """
                    #xini 1
                    #if defined(FLAG)
                    key = 1
                    #else
                    key = 2
                    #endif
                    """), "app.xini");
            final PlanResult result = state.planner().planSet(XiniPath.of("key"), XiniValue.of(3),
                    ChangeLog.empty());

            assertAll(
                    () -> assertThat(result.change().targets()).hasSize(1),
                    () -> assertThat(result.change().targets().getFirst().line()).isEqualTo(5),
                    () -> assertThat(result.change().targets().getFirst().isConditional()).isTrue(),
                    () -> assertThat(result.diagnostics()).extracting(EditPlannerTest::code)
                            .containsExactly("XINI4040"));
        }

        @Test
        @DisplayName("set coalesces unchanged pending and loaded values")
        void coalescesAgainstPendingAndLoadedValues() {
            final State state = load(Map.of("app.xini", "#xini 1\nk = 1\n"), "app.xini");
            final PlanResult two = state.planner().planSet(XiniPath.of("k"), XiniValue.of(2), ChangeLog.empty());
            final ChangeLog firstLog = two.applyTo(ChangeLog.empty());
            final PlanResult same = state.planner().planSet(XiniPath.of("k"), XiniValue.of(2), firstLog);
            final PlanResult three = state.planner().planSet(XiniPath.of("k"), XiniValue.of(3), firstLog);
            final ChangeLog secondLog = three.applyTo(firstLog);
            final PlanResult loaded = state.planner().planSet(XiniPath.of("k"), XiniValue.of(1), secondLog);

            assertAll(
                    () -> assertThat(same.outcome()).isEqualTo(PlanResult.Outcome.UNCHANGED),
                    () -> assertThat(three.applyTo(firstLog).paths()).containsExactly(XiniPath.of("k")),
                    () -> assertThat(loaded.outcome()).isEqualTo(PlanResult.Outcome.REVERTED),
                    () -> assertThat(loaded.applyTo(secondLog).size()).isZero());
        }

        @Test
        @DisplayName("set replaces a pending script replacement with an updated literal")
        void replacesPendingScriptReplacement() {
            final State state = load(Map.of("app.xini", "#xini 1\nexpression: int = ${ 1 + 2 }\n"), "app.xini");
            final PlanResult replacement = state.planner().planReplaceScript(XiniPath.of("expression"),
                    XiniValue.of(3), ChangeLog.empty());
            final PlanResult set = state.planner().planSet(XiniPath.of("expression"), XiniValue.of(5),
                    replacement.applyTo(ChangeLog.empty()));

            assertAll(
                    () -> assertThat(replacement.outcome()).isEqualTo(PlanResult.Outcome.PLANNED),
                    () -> assertThat(set.outcome()).isEqualTo(PlanResult.Outcome.PLANNED),
                    () -> assertThat(set.change().kind()).isEqualTo(XiniWriteRequest.Kind.UPDATE),
                    () -> assertThat(set.change().spelling()).isEqualTo("5"));
        }

        @Test
        @DisplayName("the highest-precedence and last same-file declarations are the only update targets")
        void targetsResolvedWinner() {
            final Map<String, String> files = new LinkedHashMap<>();
            files.put("base.xini", "#xini 1\n[server]\nport = 1\n");
            files.put("app.xini", "#xini 1\n#include 'base.xini'\n[server]\nport = 2\nport = 3\n");
            final State state = load(files, "app.xini");
            final PlanResult result = state.planner().planSet(XiniPath.of("server", "port"),
                    XiniValue.of(4), ChangeLog.empty());
            final WriteTarget target = result.change().targets().getFirst();

            assertAll(
                    () -> assertThat(target.file()).isEqualTo(state.planner().files().getFirst().resource()),
                    () -> assertThat(target.line()).isEqualTo(5),
                    () -> assertThat(result.change().targets()).hasSize(1));
        }

        @Test
        @DisplayName("an explicit insertion file is ignored for a path that already exists")
        void ignoresIntoForExistingPath() {
            final Map<String, String> files = new LinkedHashMap<>();
            files.put("base.xini", "#xini 1\nbase = 1\n");
            files.put("app.xini", "#xini 1\n#include 'base.xini'\nkey = 1\n");
            final State state = load(files, "app.xini");
            final PlanResult result = state.planner().planSet(XiniPath.of("key"), XiniValue.of(2),
                    ChangeLog.empty(), state.planner().files().getLast(),
                    de.splatgames.aether.nodes.control.Cancellation.NONE);

            assertThat(result.change().targets().getFirst().file())
                    .isEqualTo(state.planner().files().getFirst().resource());
        }

        @Test
        @DisplayName("nested list and map values reject elements of another XINI kind")
        void rejectsNestedCompositeElementKindMismatches() {
            final State state = load(Map.of("app.xini", """
                    #xini 1
                    declared: List<string> = ["a"]
                    inferred = ["a"]
                    mapping: Map<string, string> = {a = "a"}
                    """), "app.xini");
            final PlanResult declaredList = state.planner().planSet(XiniPath.of("declared"),
                    XiniValue.of(List.of(XiniValue.of(1))), ChangeLog.empty());
            final PlanResult inferredList = state.planner().planSet(XiniPath.of("inferred"),
                    XiniValue.of(List.of(XiniValue.of(1))), ChangeLog.empty());
            final PlanResult map = state.planner().planSet(XiniPath.of("mapping"),
                    XiniValue.of(Map.of("a", XiniValue.of(Duration.ofSeconds(3)))), ChangeLog.empty());

            assertAll(
                    () -> assertThat(code(declaredList)).isEqualTo("XINI4001"),
                    () -> assertThat(code(inferredList)).isEqualTo("XINI4001"),
                    () -> assertThat(code(map)).isEqualTo("XINI4001"));
        }

        @Test
        @DisplayName("INI numeric writes use unsuffixed text and identical text is unchanged")
        void rendersIniNumbersAsPlainTextAndCoalescesIdenticalText() {
            final State state = load(Map.of("app.ini", "k = 8080\nf = 5\n"), "app.ini");
            final PlanResult integer = state.planner().planSet(XiniPath.of("k"), XiniValue.of(5L),
                    ChangeLog.empty());
            final PlanResult real = state.planner().planSet(XiniPath.of("f"), XiniValue.of(1.5F),
                    ChangeLog.empty());
            final PlanResult inserted = state.planner().planSet(XiniPath.of("n"), XiniValue.of(5L),
                    ChangeLog.empty());
            final PlanResult unchanged = state.planner().planSet(XiniPath.of("k"), XiniValue.of(8080),
                    ChangeLog.empty());

            assertAll(
                    () -> assertThat(integer.change().spelling()).isEqualTo("5"),
                    () -> assertThat(real.change().spelling()).isEqualTo("1.5"),
                    () -> assertThat(inserted.change().spelling()).isEqualTo("n = 5"),
                    () -> assertThat(unchanged.outcome()).isEqualTo(PlanResult.Outcome.UNCHANGED),
                    () -> assertThat(unchanged.change()).isNull());
        }
    }

    /**
     * Verifies absent-path placement and source selection.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class InsertOperations {

        @Test
        @DisplayName("an existing section receives a styled after-item insertion")
        void insertsIntoExistingSection() {
            final State state = load(Map.of("app.xini", "#xini 1\n[server]\nport: 8080\n"), "app.xini");
            final PlanResult result = state.planner().planSet(XiniPath.of("server", "host"),
                    XiniValue.of("local"), ChangeLog.empty());
            final WriteTarget target = result.change().targets().getFirst();

            assertAll(
                    () -> assertThat(result.outcome()).isEqualTo(PlanResult.Outcome.PLANNED),
                    () -> assertThat(result.change().kind()).isEqualTo(XiniWriteRequest.Kind.INSERT),
                    () -> assertThat(result.change().spelling()).isEqualTo("host = \"local\""),
                    () -> assertThat(target.kind()).isEqualTo(WriteTarget.Kind.INSERTION),
                    () -> assertThat(target.insertion().kind()).isEqualTo(InsertionPoint.Kind.AFTER_ITEM),
                    () -> assertThat(target.insertion().lineEnding()).isEqualTo("\n"));
        }

        @Test
        @DisplayName("a section available only in an active conditional is used and noted")
        void insertsIntoActiveConditionalSection() {
            final State state = load(Map.of("app.xini", """
                    #xini 1
                    #define FLAG 1
                    #if defined(FLAG)
                    [server]
                    port = 8080
                    #endif
                    """), "app.xini");
            final PlanResult result = state.planner().planSet(XiniPath.of("server", "host"),
                    XiniValue.of("local"), ChangeLog.empty());
            final InsertionPoint point = result.change().targets().getFirst().insertion();

            assertAll(
                    () -> assertThat(point.kind()).isEqualTo(InsertionPoint.Kind.AFTER_ITEM),
                    () -> assertThat(point.isConditional()).isTrue(),
                    () -> assertThat(result.diagnostics()).extracting(EditPlannerTest::code)
                            .containsExactly("XINI4040"));
        }

        @Test
        @DisplayName("new keys in one missing section share an insertion point")
        void sharesNewSectionPoint() {
            final State state = load(Map.of("app.xini", "#xini 1\ntop = 1\n"), "app.xini");
            final PlanResult first = state.planner().planSet(XiniPath.of("new", "a"),
                    XiniValue.of(1), ChangeLog.empty());
            final PlanResult second = state.planner().planSet(XiniPath.of("new", "b"),
                    XiniValue.of(2), first.applyTo(ChangeLog.empty()));
            final InsertionPoint firstPoint = first.change().targets().getFirst().insertion();
            final InsertionPoint secondPoint = second.change().targets().getFirst().insertion();

            assertAll(
                    () -> assertThat(firstPoint.kind()).isEqualTo(InsertionPoint.Kind.NEW_SECTION),
                    () -> assertThat(firstPoint.header()).isEqualTo("[new]"),
                    () -> assertThat(firstPoint).isEqualTo(secondPoint),
                    () -> assertThat(firstPoint.offset()).isEqualTo(
                            state.planner().files().getFirst().text().length()));
        }

        @Test
        @DisplayName("read-only section modifiers apply to descendant insertions")
        void inheritsReadOnlySectionModifier() {
            final State state = load(Map.of("app.xini", "#xini 1\nread-only [ro]\nvalue = 1\n"), "app.xini");
            final PlanResult direct = state.planner().planSet(XiniPath.of("ro", "new"),
                    XiniValue.of(2), ChangeLog.empty());
            final PlanResult descendant = state.planner().planSet(XiniPath.of("ro", "sub", "new"),
                    XiniValue.of(2), ChangeLog.empty());

            assertAll(
                    () -> assertThat(code(direct)).isEqualTo("XINI4000"),
                    () -> assertThat(code(descendant)).isEqualTo("XINI4000"));
        }

        @Test
        @DisplayName("INI insertion rejects values and paths it cannot represent")
        void rejectsUnrepresentableIniInsertions() {
            final State state = load(Map.of("app.ini", "name=value\n"), "app.ini");
            final PlanResult list = state.planner().planSet(XiniPath.of("items"),
                    XiniValue.of(List.of(XiniValue.of(1))), ChangeLog.empty());
            final PlanResult nested = state.planner().planSet(XiniPath.of("a", "b", "key"),
                    XiniValue.of("value"), ChangeLog.empty());

            final PlanResult multiline = state.planner().planSet(XiniPath.of("multiline"),
                    XiniValue.of("a\nb"), ChangeLog.empty());

            assertAll(
                    () -> assertThat(code(list)).isEqualTo("XINI4005"),
                    () -> assertThat(code(nested)).isEqualTo("XINI4005"),
                    () -> assertThat(code(multiline)).isEqualTo("XINI4005"));
        }

        @Test
        @DisplayName("section insertion chooses the highest writable defining file then falls back to root")
        void selectsHighestWritableSectionFile() {
            final Map<String, String> files = new LinkedHashMap<>();
            files.put("a.xini", "#xini 1\n[shared]\na = 1\n");
            files.put("b.xini", "#xini 1\n[shared]\nb = 2\n");
            files.put("app.xini", "#xini 1\n#include 'a.xini'\n#include 'b.xini'\n");
            final State state = load(files, "app.xini");
            final de.splatgames.aether.xini.model.source.XiniFileImage root = state.planner().files().getFirst();
            final de.splatgames.aether.xini.model.source.XiniFileImage highest = state.planner().files().stream()
                    .filter(file -> file.resource().toString().endsWith("b.xini")).findFirst().orElseThrow();
            final de.splatgames.aether.xini.model.source.XiniFileImage lower = state.planner().files().stream()
                    .filter(file -> file.resource().toString().endsWith("a.xini")).findFirst().orElseThrow();
            final EditPlanner oneReadOnly = EditPlanner.builder(state.evaluator(), state.load())
                    .readOnly(List.of(highest.resource())).build();
            final EditPlanner bothReadOnly = EditPlanner.builder(state.evaluator(), state.load())
                    .readOnly(List.of(highest.resource(), lower.resource())).build();
            final XiniPath path = XiniPath.of("shared", "newKey");

            assertAll(
                    () -> assertThat(state.planner().planSet(path, XiniValue.of(3), ChangeLog.empty())
                            .change().targets().getFirst().file()).isEqualTo(highest.resource()),
                    () -> assertThat(oneReadOnly.planSet(path, XiniValue.of(3), ChangeLog.empty())
                            .change().targets().getFirst().file()).isEqualTo(lower.resource()),
                    () -> assertThat(bothReadOnly.planSet(path, XiniValue.of(3), ChangeLog.empty())
                            .change().targets().getFirst().file()).isEqualTo(root.resource()),
                    () -> assertThat(bothReadOnly.planSet(path, XiniValue.of(3), ChangeLog.empty())
                            .change().targets().getFirst().insertion().kind())
                            .isEqualTo(InsertionPoint.Kind.NEW_SECTION));
        }

        @Test
        @DisplayName("root and CRLF insertions retain body and line-ending placement")
        void retainsRootAndLineEndingPlacement() {
            final State rootState = load(Map.of("app.xini", "#xini 1\n; license\n[section]\nk = 1\n"),
                    "app.xini");
            final PlanResult root = rootState.planner().planSet(XiniPath.of("top"), XiniValue.of(1),
                    ChangeLog.empty());
            final State crlfState = load(Map.of("app.xini", "#xini 1\r\n[section]\r\nk = 1\r\n"),
                    "app.xini");
            final PlanResult crlf = crlfState.planner().planSet(XiniPath.of("section", "next"),
                    XiniValue.of(2), ChangeLog.empty());

            assertAll(
                    () -> assertThat(root.change().targets().getFirst().insertion().kind())
                            .isEqualTo(InsertionPoint.Kind.START_OF_BODY),
                    () -> assertThat(crlf.change().targets().getFirst().insertion().lineEnding()).isEqualTo("\r\n"));
        }

        @Test
        @DisplayName("charset refusal names only the charset for ordinary and secret keys")
        void refusesUnencodableValuesWithoutCharacters() {
            final State state = loadEncoded("#xini 1\nplain = \"x\"\nsecret hidden = \"x\"\n",
                    Charset.forName("windows-1252"));
            final PlanResult plain = state.planner().planSet(XiniPath.of("plain"), XiniValue.of("中"),
                    ChangeLog.empty());
            final PlanResult secret = state.planner().planSet(XiniPath.of("hidden"), XiniValue.of("中"),
                    ChangeLog.empty());

            assertAll(
                    () -> assertThat(code(plain)).isEqualTo("XINI4006"),
                    () -> assertThat(code(secret)).isEqualTo("XINI4006"),
                    () -> assertThat(plain.diagnostics().toString()).containsIgnoringCase("windows-1252")
                            .doesNotContain("中"),
                    () -> assertThat(secret.diagnostics().toString()).containsIgnoringCase("windows-1252")
                            .doesNotContain("中"));
        }

        @Test
        @DisplayName("quantity insertion requires a name visible from the target")
        void resolvesQuantityAnnotations() {
            final State local = load(Map.of("app.xini", """
                    #xini 1
                    unit Ticks: long { t = 1, sec = 20t }
                    """), "app.xini");
            final ResourceId localResource = local.planner().files().getFirst().resource();
            final QuantityTypes localTypes = local.evaluator().get(XiniModelQueries.QUANTITY_TYPES,
                    new FileKey(local.load(), localResource));
            final XiniType ticks = localTypes.find("Ticks").type();
            final XiniValue quantity = XiniValue.of(XiniQuantity.of(ticks, 90, "sec"));
            final PlanResult named = local.planner().planSet(XiniPath.of("counter"), quantity, ChangeLog.empty());

            final Map<String, String> files = new LinkedHashMap<>();
            files.put("base.xini", "#xini 1\nunit Ticks: long { t = 1, sec = 20t }\n");
            files.put("app.xini", "#xini 1\n#include 'base.xini'\n");
            final State included = load(files, "app.xini");
            final de.splatgames.aether.xini.model.source.XiniFileImage base = included.planner().files().getLast();
            final QuantityTypes includedTypes = included.evaluator().get(XiniModelQueries.QUANTITY_TYPES,
                    new FileKey(included.load(), base.resource()));
            final XiniValue includedQuantity = XiniValue.of(XiniQuantity.of(
                    includedTypes.find("Ticks").type(), 90, "sec"));
            final PlanResult unnamed = included.planner().planSet(XiniPath.of("counter"), includedQuantity,
                    ChangeLog.empty(), included.planner().files().getFirst(),
                    de.splatgames.aether.nodes.control.Cancellation.NONE);

            final Map<String, String> publicFiles = new LinkedHashMap<>();
            publicFiles.put("base.xini", """
                    #xini 1
                    #module app.game
                    pub unit Ticks: long { t = 1, sec = 20t }
                    """);
            publicFiles.put("app.xini", "#xini 1\n#include 'base.xini'\n");
            final State publicIncluded = load(publicFiles, "app.xini");
            final de.splatgames.aether.xini.model.source.XiniFileImage publicBase =
                    publicIncluded.planner().files().getLast();
            final QuantityTypes publicTypes = publicIncluded.evaluator().get(XiniModelQueries.QUANTITY_TYPES,
                    new FileKey(publicIncluded.load(), publicBase.resource()));
            final XiniValue publicQuantity = XiniValue.of(XiniQuantity.of(
                    publicTypes.find("Ticks").type(), 90, "sec"));
            final PlanResult qualified = publicIncluded.planner().planSet(XiniPath.of("counter"), publicQuantity,
                    ChangeLog.empty(), publicIncluded.planner().files().getFirst(),
                    de.splatgames.aether.nodes.control.Cancellation.NONE);

            assertAll(
                    () -> assertThat(named.change().spelling()).isEqualTo("counter: Ticks = 90sec"),
                    () -> assertThat(qualified.change().spelling())
                            .isEqualTo("counter: app.game::Ticks = 90sec"),
                    () -> assertThat(code(unnamed)).isEqualTo("XINI4012"));
        }

        @Test
        @DisplayName("a type of a part of a module is qualified from outside and bare in another part")
        void namesTypesOfModuleParts() {
            final Map<String, String> files = new LinkedHashMap<>();
            files.put("shop/money.xini", "#xini 1\n#module shop\npub unit Money { cent = 1, eur = 100cent }\n");
            files.put("shop/stock.xini", "#xini 1\n#module shop\n[stock]\n");
            files.put("shop/module.xini", "#xini 1\n#module shop\n#include 'money.xini'\n#include 'stock.xini'\n");
            files.put("app.xini", "#xini 1\n#include 'shop/module.xini'\n");
            final State state = load(files, "app.xini");
            final de.splatgames.aether.xini.model.source.XiniFileImage money = state.planner().files().stream()
                    .filter(file -> file.resource().displayName().equals("money.xini")).findFirst().orElseThrow();
            final de.splatgames.aether.xini.model.source.XiniFileImage stock = state.planner().files().stream()
                    .filter(file -> file.resource().displayName().equals("stock.xini")).findFirst().orElseThrow();
            final XiniType type = state.evaluator().get(XiniModelQueries.QUANTITY_TYPES,
                    new FileKey(state.load(), money.resource())).find("Money").type();
            final XiniValue price = XiniValue.of(XiniQuantity.of(type, 3, "eur"));
            final PlanResult outside = state.planner().planSet(XiniPath.of("price"), price, ChangeLog.empty(),
                    state.planner().files().getFirst(), de.splatgames.aether.nodes.control.Cancellation.NONE);
            final PlanResult inside = state.planner().planSet(XiniPath.of("stock", "price"), price,
                    ChangeLog.empty(), stock, de.splatgames.aether.nodes.control.Cancellation.NONE);

            assertAll(
                    () -> assertThat(outside.change().spelling()).isEqualTo("price: shop::Money = 3eur"),
                    () -> assertThat(inside.change().spelling()).isEqualTo("price: Money = 3eur"));
        }

        @Test
        @DisplayName("a section-header fallback uses the containing section anchor")
        void anchorsHeaderFallbackAtContainingSection() {
            final String text = "#xini 1\n[s]\n; note\n\n[t]\n";
            final State state = load(Map.of("app.xini", text), "app.xini");
            final PlanResult result = state.planner().planSet(XiniPath.of("s", "k"), XiniValue.of(1),
                    ChangeLog.empty());
            final InsertionPoint point = Objects.requireNonNull(Objects.requireNonNull(result.change(),
                    "planned change").targets().getFirst().insertion(), "insertion point");
            final de.splatgames.aether.xini.model.load.XiniSourceGraph graph = state.evaluator().get(
                    XiniModelQueries.SOURCE_GRAPH, state.load());
            final de.splatgames.aether.nodes.syntax.SyntaxNode anchor = Objects.requireNonNull(
                    de.splatgames.aether.xini.store.internal.XiniAnchors.map(graph.documents().getFirst().syntax())
                            .resolve(Objects.requireNonNull(point.after(), "after anchor")), "section anchor");

            assertAll(
                    () -> assertThat(point.kind()).isEqualTo(InsertionPoint.Kind.AFTER_ITEM),
                    () -> assertThat(point.offset()).isEqualTo(text.indexOf("; note")),
                    () -> assertThat(de.splatgames.aether.xini.syntax.kind.XiniKind.of(anchor.kind()))
                            .isEqualTo(de.splatgames.aether.xini.syntax.kind.XiniKind.SECTION));
        }
    }

    /**
     * Verifies removals and computed-value replacement.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class RemoveAndReplaceOperations {

        @Test
        @DisplayName("absent removal reverts a pending insertion and otherwise remains unchanged")
        void coalescesAbsentRemoval() {
            final State state = load(Map.of("app.xini", "#xini 1\n"), "app.xini");
            final XiniPath path = XiniPath.of("new");
            final PlanResult inserted = state.planner().planSet(path, XiniValue.of(1), ChangeLog.empty());
            final PlanResult reverted = state.planner().planRemove(path, CommentPolicy.ATTACHED,
                    inserted.applyTo(ChangeLog.empty()));
            final PlanResult unchanged = state.planner().planRemove(XiniPath.of("other"), CommentPolicy.ATTACHED,
                    ChangeLog.empty());

            assertAll(
                    () -> assertThat(reverted.outcome()).isEqualTo(PlanResult.Outcome.REVERTED),
                    () -> assertThat(unchanged.outcome()).isEqualTo(PlanResult.Outcome.UNCHANGED));
        }

        @Test
        @DisplayName("required keys cannot be removed")
        void rejectsRequiredRemoval() {
            final State state = load(Map.of("app.xini", "#xini 1\nrequired key = 1\n"), "app.xini");
            final PlanResult result = state.planner().planRemove(XiniPath.of("key"), CommentPolicy.ATTACHED,
                    ChangeLog.empty());

            assertAll(
                    () -> assertThat(code(result)).isEqualTo("XINI4007"),
                    () -> assertThat(result.writability()).isEqualTo(XiniWritability.WRITABLE));
        }

        @Test
        @DisplayName("section required does not make descendant entries required")
        void sectionRequiredDoesNotBlockEntryRemoval() {
            final State state = load(Map.of("app.xini", "#xini 1\nrequired [s]\nkey = 1\n"), "app.xini");
            final PlanResult result = state.planner().planRemove(XiniPath.of("s", "key"), CommentPolicy.ATTACHED,
                    ChangeLog.empty());

            assertThat(result.outcome()).isEqualTo(PlanResult.Outcome.PLANNED);
        }

        @Test
        @DisplayName("replaceScript accepts only a computed non-symbol winner")
        void replacesOnlyComputedExpression() {
            final State state = load(Map.of("app.xini", """
                    #xini 1
                    #define PORT 7
                    plain = 1
                    symbol = ${PORT}
                    expression = ${ 1 + 2 }
                    """), "app.xini");
            final PlanResult replacement = state.planner().planReplaceScript(XiniPath.of("expression"),
                    XiniValue.of(3), ChangeLog.empty());

            assertAll(
                    () -> assertThat(replacement.outcome()).isEqualTo(PlanResult.Outcome.PLANNED),
                    () -> assertThat(replacement.change().kind()).isEqualTo(XiniWriteRequest.Kind.REPLACE_SCRIPT),
                    () -> assertThat(replacement.change().spelling()).isEqualTo("3"),
                    () -> assertThatIllegalArgumentException().isThrownBy(() -> state.planner().planReplaceScript(
                            XiniPath.of("plain"), XiniValue.of(2), ChangeLog.empty())),
                    () -> assertThatIllegalArgumentException().isThrownBy(() -> state.planner().planReplaceScript(
                            XiniPath.of("symbol"), XiniValue.of(8), ChangeLog.empty())));
        }

        @Test
        @DisplayName("replaceScript renders an exactly converted declared value")
        void convertsDeclaredScriptReplacement() {
            final State state = load(Map.of("app.xini", "#xini 1\nexpression: int = ${ 1 + 2 }\n"),
                    "app.xini");
            final PlanResult replacement = state.planner().planReplaceScript(XiniPath.of("expression"),
                    XiniValue.of(5L), ChangeLog.empty());

            assertAll(
                    () -> assertThat(replacement.outcome()).isEqualTo(PlanResult.Outcome.PLANNED),
                    () -> assertThat(replacement.change().spelling()).isEqualTo("5"),
                    () -> assertThat(replacement.change().value()).isEqualTo(XiniValue.of(5)));
        }

        @Test
        @DisplayName("removal targets every active definition in descending precedence")
        void removesEveryActiveDefinition() {
            final Map<String, String> files = new LinkedHashMap<>();
            files.put("base.xini", "#xini 1\nkey = 1\n");
            files.put("app.xini", "#xini 1\n#include 'base.xini'\nkey = 2\n");
            final State state = load(files, "app.xini");
            final PlanResult result = state.planner().planRemove(XiniPath.of("key"), CommentPolicy.ATTACHED,
                    ChangeLog.empty());

            assertAll(
                    () -> assertThat(result.change().targets()).hasSize(2),
                    () -> assertThat(result.change().targets()).extracting(WriteTarget::file)
                            .containsExactly(state.planner().files().getFirst().resource(),
                                    state.planner().files().getLast().resource()));
        }

        @Test
        @DisplayName("active conditional removal notes its target and inactive sibling")
        void recordsConditionalAndInactiveNotes() {
            final State state = load(Map.of("app.xini", """
                    #xini 1
                    #if defined(FLAG)
                    key = 1
                    #else
                    key = 2
                    #endif
                    """), "app.xini");
            final PlanResult result = state.planner().planRemove(XiniPath.of("key"), CommentPolicy.ATTACHED,
                    ChangeLog.empty());

            assertAll(
                    () -> assertThat(result.change().targets()).hasSize(1),
                    () -> assertThat(result.change().targets().getFirst().isConditional()).isTrue(),
                    () -> assertThat(result.diagnostics()).extracting(EditPlannerTest::code)
                            .containsExactly("XINI4043", "XINI4040"));
        }

        @Test
        @DisplayName("removal notes an inactive definition in a file without an active occurrence")
        void recordsInactiveNoteFromEveryGraphFile() {
            final Map<String, String> files = new LinkedHashMap<>();
            files.put("base.xini", """
                    #xini 1
                    #if defined(FLAG)
                    key = 1
                    #endif
                    """);
            files.put("app.xini", "#xini 1\n#include 'base.xini'\nkey = 2\n");
            final State state = load(files, "app.xini");
            final PlanResult result = state.planner().planRemove(XiniPath.of("key"), CommentPolicy.ATTACHED,
                    ChangeLog.empty());

            assertAll(
                    () -> assertThat(result.change().targets()).hasSize(1),
                    () -> assertThat(result.diagnostics()).extracting(EditPlannerTest::code)
                            .containsExactly("XINI4043"));
        }
    }

    /**
     * Verifies policy validation and source classifications.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class PolicyAndWritability {

        @Test
        @DisplayName("memory roots are writable unless the host marks them read-only")
        void classifiesMemoryRoots() {
            final State writable = load(Map.of("app.xini", "#xini 1\nk = 1\n"), "app.xini");
            final ResourceId resource = writable.planner().files().getFirst().resource();
            final EditPlanner readOnly = EditPlanner.builder(writable.evaluator(), writable.load())
                    .readOnly(List.of(resource)).build();

            assertAll(
                    () -> assertThat(writable.planner().writability(XiniPath.of("k")))
                            .isEqualTo(XiniWritability.WRITABLE),
                    () -> assertThat(readOnly.writability(XiniPath.of("k")))
                            .isEqualTo(XiniWritability.SOURCE_NOT_WRITABLE),
                    () -> assertThat(code(readOnly.planSet(XiniPath.of("k"), XiniValue.of(2), ChangeLog.empty())))
                            .isEqualTo("XINI4003"));
        }

        @Test
        @DisplayName("a refusal of a read-only file names the key, gives the reason as prose and the file in a note")
        void notWritableNamesTheKeyAndTheFileInANote() {
            final String marker = "Q7vK9mR2pL4x";
            final State state = load(Map.of("app.xini", "#xini 1\nsecret token = \"" + marker + "\"\n"), "app.xini");
            final ResourceId resource = state.planner().files().getFirst().resource();
            final EditPlanner readOnly = EditPlanner.builder(state.evaluator(), state.load())
                    .readOnly(List.of(resource)).build();

            final Diagnostic existing = readOnly.planSet(XiniPath.of("token"), XiniValue.of("other"),
                    ChangeLog.empty()).diagnostics().getFirst();
            final Diagnostic inserted = readOnly.planSet(XiniPath.of("fresh"), XiniValue.of(1),
                    ChangeLog.empty()).diagnostics().getFirst();
            final String note = "the change would be written to `" + resource + "`";

            assertAll(
                    () -> assertThat(code(existing)).isEqualTo("XINI4003"),
                    () -> assertThat(existing.message().toPlainString())
                            .isEqualTo("`token` cannot be written: the file or its directory is not writable"),
                    () -> assertThat(existing.anchorSpan()).isNotNull(),
                    () -> assertThat(existing.notes()).extracting(item -> item.message().toPlainString())
                            .containsExactly(note),
                    () -> assertThat(code(inserted)).isEqualTo("XINI4003"),
                    () -> assertThat(inserted.message().toPlainString())
                            .isEqualTo("`fresh` cannot be written: the file or its directory is not writable"),
                    () -> assertThat(inserted.notes()).extracting(item -> item.message().toPlainString())
                            .containsExactly(note),
                    () -> assertThat(existing.toString() + inserted).doesNotContain(marker));
        }

        @Test
        @DisplayName("class-path sources are resource-only, after volatile and equality checks")
        void classifiesClassPathResourcesWithPrecedence() {
            final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8,
                    LoadLimits.defaults().maxFileBytes());
            final ResourceResolver resolver = XiniResolvers.classpath(EditPlannerFuzzTest.class, decoder);
            final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
            final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve(
                    "EditPlannerFuzzTestInputs/planArbitraryChanges/basic", null);
            final LoadKey load = LoadKey.of(found.resource());
            final QueryEvaluator evaluator = QueryEvaluator.builder()
                    .input(XiniModelQueries.LOAD_OPTIONS, load, XiniLoadOptions.of(resources))
                    .build();
            final EditPlanner planner = EditPlanner.builder(evaluator, load).build();
            final PlanResult volatileValue = planner.planSet(XiniPath.of("key"), XiniValue.of(2),
                    ChangeLog.empty());
            final PlanResult unchanged = planner.planSet(XiniPath.of("plain"), XiniValue.of(1),
                    ChangeLog.empty());

            assertAll(
                    () -> assertThat(planner.writability(XiniPath.of("other")))
                            .isEqualTo(XiniWritability.SOURCE_IS_RESOURCE),
                    () -> assertThat(volatileValue.outcome()).isEqualTo(PlanResult.Outcome.VOLATILE),
                    () -> assertThat(unchanged.outcome()).isEqualTo(PlanResult.Outcome.UNCHANGED));
        }

        @Test
        @DisplayName("volatile keys in class-path includes remain in-memory changes")
        void acceptsVolatileClassPathIncludedKey() {
            final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8,
                    LoadLimits.defaults().maxFileBytes());
            final ResourceResolver resolver = XiniResolvers.classpath(EditPlannerFuzzTest.class, decoder);
            final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
            final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve(
                    "EditPlannerFuzzTestInputs/planArbitraryChanges/classpath-include", null);
            final LoadKey load = LoadKey.of(found.resource());
            final QueryEvaluator evaluator = QueryEvaluator.builder()
                    .input(XiniModelQueries.LOAD_OPTIONS, load, XiniLoadOptions.of(resources))
                    .build();
            final EditPlanner planner = EditPlanner.builder(evaluator, load).build();
            final PlanResult result = planner.planSet(XiniPath.of("key"), XiniValue.of(2), ChangeLog.empty());

            assertAll(
                    () -> assertThat(result.outcome()).isEqualTo(PlanResult.Outcome.VOLATILE),
                    () -> assertThat(result.writability()).isEqualTo(XiniWritability.VOLATILE_ONLY),
                    () -> assertThat(result.change()).isNull());
        }

        @Test
        @DisplayName("policy exceptions propagate and null decisions are host bugs")
        void propagatesPolicyBugs() {
            final State state = load(Map.of("app.xini", "#xini 1\nk = 1\n"), "app.xini");
            final RuntimeException failure = new RuntimeException("policy failed");
            final EditPlanner throwing = EditPlanner.builder(state.evaluator(), state.load())
                    .policy(request -> {
                        throw failure;
                    }).build();
            final EditPlanner nullReturning = EditPlanner.builder(state.evaluator(), state.load())
                    .policy(request -> null).build();

            assertAll(
                    () -> assertThatThrownBy(() -> throwing.planSet(XiniPath.of("k"), XiniValue.of(2),
                            ChangeLog.empty())).isSameAs(failure),
                    () -> assertThatNullPointerException().isThrownBy(() -> nullReturning.planSet(
                            XiniPath.of("k"), XiniValue.of(2), ChangeLog.empty()))
                            .withMessage("policy returned null"));
        }

        @Test
        @DisplayName("targets outside the graph and lower-precedence overrides are distinguished")
        void validatesRedirectTargets() {
            final Map<String, String> files = new LinkedHashMap<>();
            files.put("base.xini", "#xini 1\nbase = 1\n");
            files.put("app.xini", "#xini 1\n#include 'base.xini'\nroot = 1\n");
            final State state = load(files, "app.xini");
            final EditPlanner outside = EditPlanner.builder(state.evaluator(), state.load())
                    .policy(request -> XiniWriteDecision.writeTo(image("mem:/outside.xini"))).build();
            final EditPlanner lower = EditPlanner.builder(state.evaluator(), state.load())
                    .policy(request -> XiniWriteDecision.writeTo(
                            state.planner().files().getLast())).build();

            assertAll(
                    () -> assertThat(code(outside.planSet(XiniPath.of("root"), XiniValue.of(2), ChangeLog.empty())))
                            .isEqualTo("XINI4008"),
                    () -> assertThat(code(lower.planSet(XiniPath.of("root"), XiniValue.of(2), ChangeLog.empty())))
                            .isEqualTo("XINI4004"));
        }

        @Test
        @DisplayName("a policy target equal to the defining file proceeds normally")
        void acceptsDefiningFilePolicyTarget() {
            final State state = load(Map.of("app.xini", "#xini 1\nkey = 1\n"), "app.xini");
            final EditPlanner planner = EditPlanner.builder(state.evaluator(), state.load())
                    .policy(request -> XiniWriteDecision.writeTo(
                            Objects.requireNonNull(request.definingFile(), "defining file")))
                    .build();
            final PlanResult result = planner.planSet(XiniPath.of("key"), XiniValue.of(2), ChangeLog.empty());

            assertAll(
                    () -> assertThat(result.outcome()).isEqualTo(PlanResult.Outcome.PLANNED),
                    () -> assertThat(result.change().targets().getFirst().kind())
                            .isEqualTo(WriteTarget.Kind.DEFINITION),
                    () -> assertThat(result.change().targets().getFirst().file())
                            .isEqualTo(planner.files().getFirst().resource()));
        }

        @Test
        @DisplayName("root override redirects an update from a read-only include")
        void redirectsReadOnlyIncludedDefinitionToRoot() {
            final Map<String, String> files = new LinkedHashMap<>();
            files.put("shared.xini", "#xini 1\n[shared]\nkey = 1\n");
            files.put("app.xini", "#xini 1\n#include 'shared.xini'\n");
            final State state = load(files, "app.xini");
            final EditPlanner planner = EditPlanner.builder(state.evaluator(), state.load())
                    .readOnly(List.of(state.planner().files().getLast().resource()))
                    .policy(XiniWritePolicy.rootOverride())
                    .build();
            final PlanResult result = planner.planSet(XiniPath.of("shared", "key"), XiniValue.of(2),
                    ChangeLog.empty());

            assertAll(
                    () -> assertThat(planner.writability(XiniPath.of("shared", "key")))
                            .isEqualTo(XiniWritability.WRITABLE),
                    () -> assertThat(result.outcome()).isEqualTo(PlanResult.Outcome.PLANNED),
                    () -> assertThat(result.change().targets().getFirst().kind()).isEqualTo(WriteTarget.Kind.INSERTION),
                    () -> assertThat(result.change().targets().getFirst().file())
                            .isEqualTo(planner.files().getFirst().resource()));
        }

        @Test
        @DisplayName("non-reproducible memory images cannot be planned for writing")
        void refusesNonReproducibleMemoryImage() {
            final State state = loadBytes(Map.of("app.xini", HexFormat.of().parseHex("6b3d87900d0a")),
                    Charset.forName("windows-31j"), "app.xini");
            final PlanResult result = state.planner().planSet(XiniPath.of("k"), XiniValue.of("changed"),
                    ChangeLog.empty());

            assertAll(
                    () -> assertThat(state.planner().files().getFirst().isReproducible()).isFalse(),
                    () -> assertThat(state.planner().writability(XiniPath.of("k")))
                            .isEqualTo(XiniWritability.SOURCE_NOT_REPRODUCIBLE),
                    () -> assertThat(code(result)).isEqualTo("XINI4003"));
        }

        @Test
        @DisplayName("script items supplied by the caller are never data targets")
        void rejectsCallerNamedScriptItems() {
            final State state = load(Map.of("app.xini", "#xini 1\nvalue = 1\n"), "app.xini");
            final EditPlanner planner = EditPlanner.builder(state.evaluator(), state.load())
                    .scriptItems(List.of(XiniPath.of("function"))).build();
            final PlanResult set = planner.planSet(XiniPath.of("function"), XiniValue.of(1), ChangeLog.empty());
            final PlanResult remove = planner.planRemove(XiniPath.of("function"), CommentPolicy.ATTACHED,
                    ChangeLog.empty());

            assertAll(
                    () -> assertThat(code(set)).isEqualTo("XINI4002"),
                    () -> assertThat(code(remove)).isEqualTo("XINI4002"),
                    () -> assertThat(planner.writability(XiniPath.of("function")))
                            .isEqualTo(XiniWritability.COMPUTED));
        }

        @Test
        @DisplayName("a redirected typed update renders the exactly converted value")
        void convertsRedirectedUpdate() {
            final Map<String, String> files = new LinkedHashMap<>();
            files.put("base.xini", "#xini 1\nkey: int = 1\n");
            files.put("app.xini", "#xini 1\n#include 'base.xini'\n");
            final State state = load(files, "app.xini");
            final EditPlanner planner = EditPlanner.builder(state.evaluator(), state.load())
                    .policy(XiniWritePolicy.rootOverride()).build();
            final PlanResult result = planner.planSet(XiniPath.of("key"), XiniValue.of(5L), ChangeLog.empty());

            assertAll(
                    () -> assertThat(result.outcome()).isEqualTo(PlanResult.Outcome.PLANNED),
                    () -> assertThat(result.change().kind()).isEqualTo(XiniWriteRequest.Kind.UPDATE),
                    () -> assertThat(result.change().spelling()).isEqualTo("key = 5"),
                    () -> assertThat(result.change().value()).isEqualTo(XiniValue.of(5)),
                    () -> assertThat(result.change().targets().getFirst().file())
                            .isEqualTo(planner.files().getFirst().resource()));
        }

        @Test
        @DisplayName("redirects cannot override final or secret include definitions")
        void rejectsProtectedRedirects() {
            final Map<String, String> files = new LinkedHashMap<>();
            files.put("base.xini", "#xini 1\nfinal fixed = 1\nsecret hidden = \"x\"\n");
            files.put("app.xini", "#xini 1\n#include 'base.xini'\n");
            final State state = load(files, "app.xini");
            final EditPlanner planner = EditPlanner.builder(state.evaluator(), state.load())
                    .policy(XiniWritePolicy.rootOverride()).build();

            assertAll(
                    () -> assertThat(code(planner.planSet(XiniPath.of("fixed"), XiniValue.of(2),
                            ChangeLog.empty()))).isEqualTo("XINI4004"),
                    () -> assertThat(code(planner.planSet(XiniPath.of("hidden"), XiniValue.of("y"),
                            ChangeLog.empty()))).isEqualTo("XINI4004"));
        }

        @Test
        @DisplayName("an open computed include key can redirect a script replacement")
        void redirectsOpenComputedScriptReplacement() {
            final Map<String, String> files = new LinkedHashMap<>();
            files.put("base.xini", "#xini 1\nopen('app.xini') expression = ${ 1 + 2 }\n");
            files.put("app.xini", "#xini 1\n#include 'base.xini'\n");
            final State state = load(files, "app.xini");
            final EditPlanner planner = EditPlanner.builder(state.evaluator(), state.load())
                    .policy(XiniWritePolicy.rootOverride())
                    .build();
            final PlanResult result = planner.planReplaceScript(XiniPath.of("expression"), XiniValue.of(5),
                    ChangeLog.empty());

            assertAll(
                    () -> assertThat(result.outcome()).isEqualTo(PlanResult.Outcome.PLANNED),
                    () -> assertThat(result.change().kind()).isEqualTo(XiniWriteRequest.Kind.REPLACE_SCRIPT),
                    () -> assertThat(result.change().spelling()).isEqualTo("override expression = 5"),
                    () -> assertThat(result.change().targets().getFirst().kind()).isEqualTo(WriteTarget.Kind.INSERTION),
                    () -> assertThat(result.change().targets().getFirst().file())
                            .isEqualTo(planner.files().getFirst().resource()));
        }

        @Test
        @DisplayName("root-only updates a root winner but refuses removal when an include also defines it")
        void appliesRootOnlyToAllDefiningFiles() {
            final Map<String, String> files = new LinkedHashMap<>();
            files.put("base.xini", "#xini 1\nkey = 1\n");
            files.put("app.xini", "#xini 1\n#include 'base.xini'\nkey = 2\n");
            final State state = load(files, "app.xini");
            final EditPlanner planner = EditPlanner.builder(state.evaluator(), state.load())
                    .policy(XiniWritePolicy.rootOnly()).build();
            final PlanResult update = planner.planSet(XiniPath.of("key"), XiniValue.of(3), ChangeLog.empty());
            final PlanResult remove = planner.planRemove(XiniPath.of("key"), CommentPolicy.ATTACHED,
                    ChangeLog.empty());

            assertAll(
                    () -> assertThat(update.outcome()).isEqualTo(PlanResult.Outcome.PLANNED),
                    () -> assertThat(code(remove)).isEqualTo("XINI4004"));
        }

        @Test
        @DisplayName("restricted open blocks a redirected data override outside its target list")
        void refusesRedirectedDataOutsideRestrictedOpenTarget() {
            final Map<String, String> files = new LinkedHashMap<>();
            files.put("base.xini", "#xini 1\nopen('other.xini') key = 1\n");
            files.put("app.xini", "#xini 1\n#include 'base.xini'\n");
            final State state = load(files, "app.xini");
            final EditPlanner planner = EditPlanner.builder(state.evaluator(), state.load())
                    .policy(XiniWritePolicy.rootOverride()).build();
            final PlanResult result = planner.planSet(XiniPath.of("key"), XiniValue.of(5), ChangeLog.empty());

            assertAll(
                    () -> assertThat(result.outcome()).isEqualTo(PlanResult.Outcome.REFUSED),
                    () -> assertThat(code(result)).isEqualTo("XINI4004"));
        }

        @Test
        @DisplayName("open for a module permits its listed files, and nobody while a stranger has its name")
        void openForAModulePermitsItsFiles() {
            final Map<String, String> files = new LinkedHashMap<>();
            files.put("base.xini", "#xini 1\nopen(shop) expression = ${ 1 + 2 }\n");
            files.put("shop/prices.xini", "#xini 1\n#module shop\n#include '../base.xini'\n");
            files.put("shop/module.xini", "#xini 1\n#module shop\n#include 'prices.xini'\n");
            files.put("app.xini", "#xini 1\n#include 'shop/module.xini'\n");
            final PlanResult listed = replaceInPrices(files);
            files.put("shop/stranger.xini", "#xini 1\n#module shop\n");
            files.put("app.xini", "#xini 1\n#include 'shop/module.xini'\n#include 'shop/stranger.xini'\n");
            final PlanResult withStranger = replaceInPrices(files);

            assertAll(
                    () -> assertThat(listed.outcome()).isEqualTo(PlanResult.Outcome.PLANNED),
                    () -> assertThat(listed.change().spelling()).isEqualTo("override expression = 5"),
                    () -> assertThat(withStranger.outcome()).isEqualTo(PlanResult.Outcome.REFUSED),
                    () -> assertThat(code(withStranger)).isEqualTo("XINI4004"));
        }

        /**
         * Replaces the script of {@code expression} by a value that the host wants in {@code prices.xini}.
         *
         * @param files resource texts
         * @return planned or refused change
         */
        @NotNull
        private PlanResult replaceInPrices(@NotNull final Map<String, String> files) {
            final State state = load(files, "app.xini");
            return EditPlanner.builder(state.evaluator(), state.load())
                    .policy(request -> XiniWriteDecision.writeTo(request.files().stream()
                            .filter(file -> file.resource().displayName().equals("prices.xini"))
                            .findFirst().orElseThrow()))
                    .build().planReplaceScript(XiniPath.of("expression"), XiniValue.of(5), ChangeLog.empty());
        }

        @Test
        @DisplayName("a higher-ranked target cannot add a key below a final section")
        void refusesInsertionAboveFinalSection() {
            final Map<String, String> files = new LinkedHashMap<>();
            files.put("base.xini", "#xini 1\nfinal [s]\nx = 1\n");
            files.put("app.xini", "#xini 1\n#include 'base.xini'\n");
            final State state = load(files, "app.xini");
            final EditPlanner redirected = EditPlanner.builder(state.evaluator(), state.load())
                    .policy(XiniWritePolicy.rootOverride()).build();
            final EditPlanner fallback = EditPlanner.builder(state.evaluator(), state.load())
                    .readOnly(List.of(state.planner().files().getLast().resource())).build();
            final PlanResult policyResult = redirected.planSet(XiniPath.of("s", "y"), XiniValue.of(5),
                    ChangeLog.empty());
            final PlanResult fallbackResult = fallback.planSet(XiniPath.of("s", "y"), XiniValue.of(5),
                    ChangeLog.empty());

            assertAll(
                    () -> assertThat(policyResult.outcome()).isEqualTo(PlanResult.Outcome.REFUSED),
                    () -> assertThat(code(policyResult)).isEqualTo("XINI4004"),
                    () -> assertThat(fallbackResult.outcome()).isEqualTo(PlanResult.Outcome.REFUSED),
                    () -> assertThat(code(fallbackResult)).isEqualTo("XINI4004"));
        }

        @Test
        @DisplayName("a policy target uses the graph image style rather than a supplied image style")
        void resolvesPolicyTargetToLoadedImage() {
            final State state = load(Map.of("app.xini", "#xini 1\r\nexisting = 1\r\n"), "app.xini");
            final de.splatgames.aether.xini.model.source.XiniFileImage actual = state.planner().files().getFirst();
            final de.splatgames.aether.xini.model.source.XiniFileImage supplied = image(actual.resource(),
                    "#xini 1\nexisting = 1\n");
            final EditPlanner planner = EditPlanner.builder(state.evaluator(), state.load())
                    .policy(request -> XiniWriteDecision.writeTo(supplied)).build();
            final PlanResult redirected = planner.planSet(XiniPath.of("inserted"), XiniValue.of(2),
                    ChangeLog.empty());
            final PlanResult explicit = state.planner().planSet(XiniPath.of("alsoInserted"), XiniValue.of(3),
                    ChangeLog.empty(), supplied, de.splatgames.aether.nodes.control.Cancellation.NONE);

            assertAll(
                    () -> assertThat(redirected.change().targets().getFirst().insertion().lineEnding())
                            .isEqualTo("\r\n"),
                    () -> assertThat(explicit.change().targets().getFirst().insertion().lineEnding())
                            .isEqualTo("\r\n"));
        }
    }

    @Test
    @DisplayName("a planned replacement remains valid at the change-log limit")
    void plansReplacementAtChangeLogLimit() {
        final State state = load(Map.of("app.xini", "#xini 1\nkey = 1\n"), "app.xini");
        final ResourceId resource = state.planner().files().getFirst().resource();
        final InsertionPoint point = InsertionPoint.of(resource, XiniPath.root(), InsertionPoint.Kind.START_OF_BODY,
                null, 0, false, null, 0, "\n");
        final ChangeLog.Builder builder = ChangeLog.empty().toBuilder();
        builder.record(pendingInsertion("key", 7, point));
        for (int index = 1; index < ChangeLog.MAX_SIZE; index++) {
            builder.record(pendingInsertion("full" + index, index, point));
        }
        final ChangeLog full = builder.build();
        final PlanResult result = state.planner().planSet(XiniPath.of("key"), XiniValue.of(2), full);
        final ChangeLog updated = result.applyTo(full);

        assertAll(
                () -> assertThat(result.outcome()).isEqualTo(PlanResult.Outcome.PLANNED),
                () -> assertThat(updated.size()).isEqualTo(ChangeLog.MAX_SIZE),
                () -> assertThat(Objects.requireNonNull(updated.find(XiniPath.of("key")), "key change").value())
                        .isEqualTo(XiniValue.of(2)));
    }

    @Test
    @DisplayName("cancellation during lazy anchor construction leaves the planner usable")
    void recoversAfterLazyIndexCancellation() {
        final State state = load(Map.of("app.xini", largeSource(2_048)), "app.xini");
        final AtomicInteger checks = new AtomicInteger();

        assertThatThrownBy(() -> state.planner().planSet(XiniPath.of("k2047"), XiniValue.of(9), ChangeLog.empty(),
                null, () -> checks.incrementAndGet() > 12))
                .isInstanceOf(de.splatgames.aether.nodes.control.CancelledException.class);
        final PlanResult completed = state.planner().planSet(XiniPath.of("k2047"), XiniValue.of(9),
                ChangeLog.empty());

        assertAll(
                () -> assertThat(checks.get()).isGreaterThan(12),
                () -> assertThat(completed.outcome()).isEqualTo(PlanResult.Outcome.PLANNED),
                () -> assertThat(completed.change().targets()).hasSize(1));
    }

    @Test
    @DisplayName("root paths are API misuse and cancellation is checked at entry")
    void validatesPathAndCancellation() {
        final State state = load(Map.of("app.xini", "#xini 1\nk = 1\n"), "app.xini");

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> state.planner().planSet(
                        XiniPath.root(), XiniValue.of(1), ChangeLog.empty())),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> state.planner().planRemove(
                        XiniPath.root(), CommentPolicy.ATTACHED, ChangeLog.empty())),
                () -> assertThatThrownBy(() -> state.planner().planSet(XiniPath.of("k"), XiniValue.of(2),
                        ChangeLog.empty(), null, () -> true))
                        .isInstanceOf(de.splatgames.aether.nodes.control.CancelledException.class));
    }

    /**
     * Verifies that quantities, and lists and maps of them, are saved as literals of the same type and count.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class QuantityWrites {

        /**
         * Declaration used by most fixtures: 20 ticks are a second, 1,200 a minute.
         */
        @NotNull
        private static final String TICKS = "unit Ticks: long { t = 1, sec = 20t, minute = 60sec }\n";

        @Test
        @DisplayName("keys before, at and after a composite of quantities each edit their own value")
        void updatesKeysBesideQuantityComposites() {
            final String head = "#xini 1\n" + TICKS + "z = 7\n";
            final String source = head + "w: List<Ticks> = [20t]\na = 1\n"
                    + "m: Map<string, Ticks> = {x = 20t}\nb = 2 # end\n";
            final SaveCorpus.State state = saveState(Map.of("app.xini", source));
            final XiniType ticks = type(state, 0, "Ticks");
            final XiniValue list = XiniValue.of(List.of(quantity(ticks, 20), quantity(ticks, 45)));
            final XiniValue map = XiniValue.of(Map.of("x", quantity(ticks, 1_200)));

            assertAll(
                    () -> assertThat(saved(state, set(state, "z", XiniValue.of(8)), 0))
                            .isEqualTo(source.replace("z = 7", "z = 8")),
                    () -> assertThat(saved(state, set(state, "w", list), 0))
                            .isEqualTo(source.replace("[20t]", "[20t, 45t]")),
                    () -> assertThat(saved(state, set(state, "a", XiniValue.of(5)), 0))
                            .isEqualTo(source.replace("a = 1", "a = 5")),
                    () -> assertThat(saved(state, set(state, "m", map), 0))
                            .isEqualTo(source.replace("{x = 20t}", "{ x = 1200t }")),
                    () -> assertThat(saved(state, set(state, "b", XiniValue.of(3)), 0))
                            .isEqualTo(source.replace("b = 2", "b = 3")));
        }

        @Test
        @DisplayName("an override written to another file keeps the type of the path and repeats no annotation")
        void redirectsQuantityWithoutAnnotation() {
            final Map<String, String> targets = new LinkedHashMap<>();
            targets.put("", "");
            targets.put("own equal type", "a = 1\nunit Ticks: long { t = 1, sec = 20t, minute = 60sec }\n");
            targets.put("own other type", "a = 1\nunit Ticks: long { t = 1, sec = 7t }\n");
            for (final String visibility : List.of("", "pub ")) {
                for (final Map.Entry<String, String> target : targets.entrySet()) {
                    final Map<String, String> files = new LinkedHashMap<>();
                    files.put("base.xini", "#xini 1\n#module app.game\n" + visibility + TICKS
                            + "k: Ticks = 60t\nw: List<Ticks> = [20t]\n");
                    files.put("app.xini", "#xini 1\n#include 'base.xini'\n" + target.getValue());
                    final SaveCorpus.State state = saveState(files);
                    final XiniType ticks = type(state, 1, "Ticks");
                    final EditPlanner planner = EditPlanner.builder(state.evaluator(), state.load())
                            .readOnly(List.of(state.planner().files().getLast().resource()))
                            .policy(XiniWritePolicy.rootOverride())
                            .build();
                    final PlanResult scalar = planner.planSet(XiniPath.of("k"), quantity(ticks, 80),
                            ChangeLog.empty());
                    final PlanResult list = planner.planSet(XiniPath.of("w"),
                            XiniValue.of(List.of(quantity(ticks, 20), quantity(ticks, 45))), ChangeLog.empty());

                    final String before = "#xini 1\n#include 'base.xini'\n"
                            + (target.getValue().isEmpty() ? "" : "a = 1\n");
                    final String after = files.get("app.xini").substring(before.length());

                    assertAll(visibility + target.getKey(),
                            () -> assertThat(saved(state, scalar, 0)).isEqualTo(before + "k = 4sec\n" + after),
                            () -> assertThat(saved(state, list, 0)).isEqualTo(before + "w = [1sec, 45t]\n" + after));
                }
            }
        }

        @Test
        @DisplayName("a new key names the list of the language by its path where the file has its own List")
        void annotatesByPathBesideAnOwnList() {
            final String units = "unit List: long { li = 1 }\n" + TICKS;
            final String source = "#xini 1.1\n" + units + "a = 1\n";
            final String struct = "#xini 1.1\n" + TICKS + "script { struct Map { a: int } }\na = 1\n";
            final SaveCorpus.State own = saveState(Map.of("app.xini", source));
            final SaveCorpus.State script = saveState(Map.of("app.xini", struct));
            final XiniValue list = XiniValue.of(List.of(quantity(type(own, 0, "Ticks"), 20)));
            final XiniValue lists = XiniValue.of(List.of(quantity(type(own, 0, "List"), 3)));
            final XiniValue map = XiniValue.of(Map.of("x", quantity(type(script, 0, "Ticks"), 20)));

            assertAll(
                    () -> assertThat(saved(own, set(own, "k", list), 0))
                            .isEqualTo(source + "k: xini.prelude::List<Ticks> = [1sec]\n"),
                    () -> assertThat(saved(own, set(own, "k", lists), 0))
                            .isEqualTo(source + "k: xini.prelude::List<List> = [3li]\n"),
                    () -> assertThat(saved(script, set(script, "k", map), 0))
                            .isEqualTo(struct + "k: xini.prelude::Map<string, Ticks> = { x = 1sec }\n"));
        }

        @Test
        @DisplayName("a new key with a list or map of quantities is annotated with the name its file can use")
        void annotatesQuantityComposites() {
            final String source = "#xini 1\n" + TICKS + "a = 1\n";
            final SaveCorpus.State own = saveState(Map.of("app.xini", source));
            final XiniType ticks = type(own, 0, "Ticks");
            final XiniValue list = XiniValue.of(List.of(quantity(ticks, 20), quantity(ticks, 45)));
            final XiniValue map = XiniValue.of(Map.of("x", quantity(ticks, 1_200)));
            final XiniValue lists = XiniValue.of(Map.of("x", list));

            final String module = "#xini 1\n#module app.game\n";
            final SaveCorpus.State included = saveState(including(module + "pub " + TICKS, ""));
            final SaveCorpus.State shadowed = saveState(including(
                    "#xini 1\n#module m.b\npub " + TICKS, "unit Ticks: long { t = 1, sec = 7t }\na = 1\n"));
            final SaveCorpus.State hidden = saveState(including(module + TICKS, ""));
            final SaveCorpus.State inactive = saveState(including(
                    module + "#if defined(FLAG)\npub " + TICKS + "#endif\n", ""));

            assertAll(
                    () -> assertThat(saved(own, set(own, "k", list), 0))
                            .isEqualTo(source + "k: List<Ticks> = [1sec, 45t]\n"),
                    () -> assertThat(saved(own, set(own, "k", map), 0))
                            .isEqualTo(source + "k: Map<string, Ticks> = { x = 1minute }\n"),
                    () -> assertThat(saved(own, set(own, "k", lists), 0))
                            .isEqualTo(source + "k: Map<string, List<Ticks>> = { x = [1sec, 45t] }\n"),
                    () -> assertThat(saved(own, set(own, "k", XiniValue.of(List.of())), 0))
                            .isEqualTo(source + "k = []\n"),
                    () -> assertThat(saved(included, set(included, "k", list), 0))
                            .isEqualTo("#xini 1\n#include 'base.xini'\nk: List<app.game::Ticks> = [1sec, 45t]\n"),
                    () -> assertThat(saved(shadowed, set(shadowed, "k", list), 0))
                            .endsWith("}\na = 1\nk: List<m.b::Ticks> = [1sec, 45t]\n"),
                    () -> assertThat(code(set(hidden, "k", list))).isEqualTo("XINI4012"),
                    () -> assertThat(set(hidden, "k", list).diagnostics().getFirst().message().toPlainString())
                            .contains("Ticks"),
                    () -> assertThat(code(set(inactive, "k", list))).isEqualTo("XINI4012"));
        }

        @Test
        @DisplayName("an INI-level override of a typed path is edited as a literal of that type")
        void updatesIniOverridesOfTypedPaths() {
            final Map<String, String> files = new LinkedHashMap<>();
            files.put("base.xini", "#xini 1\n" + TICKS + "k: Ticks = 1t\nc: Ticks = 1t\nq: Ticks = 1t\nn: int = 1\n"
                    + "g: Ticks = 1t\n");
            files.put("local.ini", "k = 60t\nc = 1minute30sec\nq = \"60t\"\nn = 60\ng = 1_000t\n");
            files.put("app.xini", "#xini 1\n#include 'base.xini'\n#include 'local.ini'\n");
            final SaveCorpus.State state = saveState(files);
            final int ini = fileRank(state, "local.ini");
            final XiniType ticks = type(state, fileRank(state, "base.xini"), "Ticks");
            final String source = files.get("local.ini");

            assertAll(
                    () -> assertThat(saved(state, set(state, "k", quantity(ticks, 80)), ini))
                            .isEqualTo(source.replace("k = 60t", "k = 80t")),
                    () -> assertThat(saved(state, set(state, "c", quantity(ticks, 40)), ini))
                            .isEqualTo(source.replace("1minute30sec", "2sec")),
                    () -> assertThat(saved(state, set(state, "q", quantity(ticks, 80)), ini))
                            .isEqualTo(source.replace("\"60t\"", "80t")),
                    () -> assertThat(saved(state, set(state, "g", quantity(ticks, 2_000)), ini))
                            .isEqualTo(source.replace("1_000t", "2_000t")),
                    () -> assertThat(saved(state, set(state, "n", XiniValue.of(61)), ini))
                            .isEqualTo(source.replace("n = 60", "n = 61")),
                    () -> assertThat(set(state, "c", quantity(ticks, 1_800)).outcome())
                            .isEqualTo(PlanResult.Outcome.UNCHANGED),
                    () -> assertThat(set(state, "n", XiniValue.of(60)).outcome())
                            .isEqualTo(PlanResult.Outcome.UNCHANGED));
        }

        @Test
        @DisplayName("a new quantity key cannot be added to an INI-level file")
        void refusesNewQuantityKeyInIniFile() {
            final SaveCorpus.State state = saveState(Map.of("app.ini", "a = 1\n"), "app.ini");
            final XiniValue ticks = quantity(XiniType.quantity("Ticks", XiniType.LONG,
                    List.of(XiniUnit.of("t", 1))), 5);

            assertAll(
                    () -> assertThat(set(state, "k", ticks).outcome()).isEqualTo(PlanResult.Outcome.REFUSED),
                    () -> assertThat(code(set(state, "k", ticks))).isEqualTo("XINI4005"),
                    () -> assertThat(code(set(state, "k", XiniValue.of(List.of(ticks))))).isEqualTo("XINI4005"));
        }

        @Test
        @DisplayName("a value of another type is refused with a hint how to build the right one")
        void explainsWrongKinds() {
            final SaveCorpus.State state = saveState(Map.of("app.xini", "#xini 1\n" + TICKS + "k: Ticks = 60t\n"));
            final XiniType hits = XiniType.quantity("Hits", XiniType.LONG, List.of(XiniUnit.of("t", 1)));
            final XiniType namesake = XiniType.quantity("Ticks", XiniType.LONG, List.of(XiniUnit.of("t", 1)));

            for (final XiniValue wrong : List.of(XiniValue.of(80), XiniValue.of("80t"),
                    XiniValue.of(Duration.ofSeconds(4)), quantity(hits, 80), quantity(namesake, 80))) {
                final PlanResult result = set(state, "k", wrong);
                assertAll(wrong.type().toString(),
                        () -> assertThat(result.outcome()).isEqualTo(PlanResult.Outcome.REFUSED),
                        () -> assertThat(code(result)).isEqualTo("XINI4001"),
                        () -> assertThat(result.diagnostics().getFirst().notes())
                                .extracting(note -> note.message().toPlainString())
                                .containsExactly("pass a `XiniQuantity` of `Ticks`, for example "
                                        + "`getQuantity(path).withCount(n)`"));
            }
        }

        @Test
        @DisplayName("a malformed old literal is replaced by the canonical spelling")
        void replacesMalformedLiterals() {
            for (final String old : List.of("5hp", "60", "\"60t\"", "soon")) {
                final String source = "#xini 1\n" + TICKS + "k: Ticks = " + old + "\n";
                final SaveCorpus.State state = saveState(Map.of("app.xini", source));
                final PlanResult result = set(state, "k", quantity(type(state, 0, "Ticks"), 80));

                assertAll(old,
                        () -> assertThat(result.outcome()).isEqualTo(PlanResult.Outcome.PLANNED),
                        () -> assertThat(result.change().spelling()).isEqualTo("4sec"));
            }
        }

        @Test
        @DisplayName("a malformed list or map is replaced in place, with its modifiers, and never defined twice")
        void replacesMalformedComposites() {
            final List<String> lines = List.of("p: List<Ticks> = [5hp]", "p: List<Ticks> = [5t, 5hp]",
                    "final p: List<Ticks> = [5hp]", "required p: List<Ticks> = [5hp]", "p: List<Ticks>? = [5hp]",
                    "p: Map<string, Ticks> = {a = 5hp}", "p: Ticks = [5t]", "p: List<int> = [5hp]",
                    "p: Map<string, int> = {a = 5hp}", "p = [5hp]");
            for (final String line : lines) {
                final String source = "#xini 1\n" + TICKS + "first = 0\n" + line + "\nlast = 1\n";
                final SaveCorpus.State state = saveState(Map.of("app.xini", source));
                final XiniValue element = line.contains("Ticks") ? quantity(type(state, 0, "Ticks"), 20)
                        : XiniValue.of(20);
                final XiniValue value = line.contains("Map") ? XiniValue.of(Map.of("a", element))
                        : line.contains(": Ticks") ? element : XiniValue.of(List.of(element));
                final String literal = line.contains("Ticks") ? "1sec" : "20";
                final String spelled = line.contains("Map") ? "{ a = " + literal + " }"
                        : line.contains(": Ticks") ? literal : "[" + literal + "]";
                final PlanResult result = set(state, "p", value);

                assertAll(line,
                        () -> assertThat(state.planner().writability(XiniPath.of("p")))
                                .isEqualTo(XiniWritability.WRITABLE),
                        () -> assertThat(result.change().kind()).isEqualTo(XiniWriteRequest.Kind.UPDATE),
                        () -> assertThat(saved(state, result, 0)).isEqualTo(source.replace(line,
                                line.substring(0, line.indexOf(" = ") + 3) + spelled)));
            }
        }

        @Test
        @DisplayName("read-only and volatile on a malformed list count as on a healthy one")
        void keepsModifiersOfMalformedComposites() {
            final String declarations = "read-only r: List<Ticks> = [5hp]\nvolatile v: List<Ticks> = [5hp]\n"
                    + "deprecated(\"use n\") d: List<Ticks> = [5hp]\n";
            final SaveCorpus.State state = saveState(Map.of("app.xini", "#xini 1\n" + TICKS + declarations
                    + "read-only [s]\nk: List<Ticks> = [5hp]\n"));
            final XiniValue value = XiniValue.of(List.of(quantity(type(state, 0, "Ticks"), 20)));
            final EditPlanner planner = state.planner();

            assertAll(
                    () -> assertThat(code(set(state, "r", value))).isEqualTo("XINI4000"),
                    () -> assertThat(planner.writability(XiniPath.of("r"))).isEqualTo(XiniWritability.READ_ONLY),
                    () -> assertThat(code(planner.planRemove(XiniPath.of("r"), CommentPolicy.ATTACHED,
                            ChangeLog.empty()))).isEqualTo("XINI4000"),
                    () -> assertThat(set(state, "v", value).outcome()).isEqualTo(PlanResult.Outcome.VOLATILE),
                    () -> assertThat(planner.writability(XiniPath.of("v")))
                            .isEqualTo(XiniWritability.VOLATILE_ONLY),
                    () -> assertThat(code(set(state, "d", value))).isEqualTo("XINI4009"),
                    () -> assertThat(code(planner.planSet(XiniPath.of("s", "k"), value, ChangeLog.empty())))
                            .isEqualTo("XINI4000"),
                    () -> assertThat(code(set(state, "d", XiniValue.of(List.of(XiniValue.of(20))))))
                            .isEqualTo("XINI4001"));
        }

        @Test
        @DisplayName("a malformed list is removed with its line, unless the key is required")
        void removesMalformedComposites() {
            final String source = "#xini 1\n" + TICKS + "p: List<Ticks> = [5hp]\nrequired q: List<Ticks> = [5hp]\n";
            final SaveCorpus.State state = saveState(Map.of("app.xini", source));

            assertAll(
                    () -> assertThat(saved(state, state.planner().planRemove(XiniPath.of("p"),
                            CommentPolicy.ATTACHED, ChangeLog.empty()), 0))
                            .isEqualTo(source.replace("p: List<Ticks> = [5hp]\n", "")),
                    () -> assertThat(code(state.planner().planRemove(XiniPath.of("q"), CommentPolicy.ATTACHED,
                            ChangeLog.empty()))).isEqualTo("XINI4007"));
        }

        @Test
        @DisplayName("a malformed override is replaced where it stands, not in the file it overrides")
        void replacesMalformedOverrides() {
            final Map<String, String> files = including("#xini 1\npub " + TICKS + "z = 1\np: List<Ticks> = [5t]\n"
                    + "final f: List<Ticks> = [5t]\nb: List<Ticks> = [5hp]\n",
                    "a = 1\np = [5hp]\nf = [5hp]\nsecret m = [5hp]\n");
            final SaveCorpus.State state = saveState(files);
            final int base = fileRank(state, "base.xini");
            final XiniValue value = XiniValue.of(List.of(quantity(type(state, base, "Ticks"), 20)));

            assertAll(
                    () -> assertThat(saved(state, set(state, "p", value), 0))
                            .isEqualTo(files.get("app.xini").replace("\np = [5hp]", "\np = [1sec]")),
                    () -> assertThat(saved(state, set(state, "f", value), base))
                            .isEqualTo(files.get("base.xini").replace("f: List<Ticks> = [5t]",
                                    "f: List<Ticks> = [20t]")),
                    () -> assertThat(saved(state, set(state, "b", value), base))
                            .isEqualTo(files.get("base.xini").replace("[5hp]", "[1sec]")),
                    () -> assertThat(saved(state, state.planner().planRemove(XiniPath.of("p"),
                            CommentPolicy.ATTACHED, ChangeLog.empty()), 0))
                            .isEqualTo(files.get("app.xini").replace("\np = [5hp]", "")));
        }

        @Test
        @DisplayName("a file that already defines a key without effect never gets a second definition")
        void refusesSecondDefinition() {
            final SaveCorpus.State state = saveState(Map.of("app.xini", "#xini 1\n" + TICKS
                    + "local a = 1\nlocal c: List<Ticks> = [5hp]\n"));

            for (final String key : List.of("a", "c")) {
                assertAll(key,
                        () -> assertThat(code(set(state, key, XiniValue.of(2)))).isEqualTo("XINI4004"),
                        () -> assertThat(state.planner().writability(XiniPath.of(key)))
                                .isEqualTo(XiniWritability.REFUSED_BY_POLICY));
            }
            final SaveCorpus.State layered = saveState(including("#xini 1\nb = 1\n", "local b = 1\n"));
            final EditPlanner redirecting = EditPlanner.builder(layered.evaluator(), layered.load())
                    .policy(request -> XiniWriteDecision.writeTo(layered.planner().files().getFirst()))
                    .fileStore(layered.store()).build();
            assertAll(
                    () -> assertThat(code(redirecting.planSet(XiniPath.of("b"), XiniValue.of(2),
                            ChangeLog.empty()))).isEqualTo("XINI4004"),
                    () -> assertThat(redirecting.writability(XiniPath.of("b")))
                            .isEqualTo(XiniWritability.REFUSED_BY_POLICY));
        }

        @Test
        @DisplayName("a quantity for a key without a type names the missing annotation")
        void explainsMissingAnnotation() {
            final SaveCorpus.State state = saveState(Map.of("app.xini", "#xini 1\n" + TICKS
                    + "s = ${ 1 }\nw = [5hp]\n"));
            final XiniValue ticks = quantity(type(state, 0, "Ticks"), 20);
            final XiniValue list = XiniValue.of(List.of(ticks));
            final Map<String, PlanResult> results = new LinkedHashMap<>();
            results.put("s: Ticks = ...", state.planner().planReplaceScript(XiniPath.of("s"), ticks,
                    ChangeLog.empty()));
            results.put("s: List<Ticks> = ...", state.planner().planReplaceScript(XiniPath.of("s"), list,
                    ChangeLog.empty()));
            results.put("w: List<Ticks> = ...", set(state, "w", list));

            results.forEach((line, result) -> assertAll(line,
                    () -> assertThat(code(result)).isEqualTo("XINI4001"),
                    () -> assertThat(result.diagnostics().getFirst().message().toPlainString())
                            .contains("no declared type").contains("Ticks"),
                    () -> assertThat(result.diagnostics().getFirst().notes())
                            .extracting(note -> note.message().toPlainString())
                            .containsExactly("declare the type of the key in the file first: `" + line + "`")));
        }

        @Test
        @DisplayName("repeating a quantity changes nothing and the loaded one reverts the change")
        void coalescesRepeatedQuantities() {
            final SaveCorpus.State state = saveState(Map.of("app.xini", "#xini 1\n" + TICKS + "k: Ticks = 60t\n"));
            final XiniType ticks = type(state, 0, "Ticks");
            final XiniPath key = XiniPath.of("k");
            final XiniPath added = XiniPath.of("added");
            final XiniValue list = XiniValue.of(List.of(quantity(ticks, 20)));
            final ChangeLog updated = state.planner().planSet(key, quantity(ticks, 80), ChangeLog.empty())
                    .applyTo(ChangeLog.empty());
            final ChangeLog inserted = state.planner().planSet(added, list, updated).applyTo(updated);

            assertAll(
                    () -> assertThat(inserted.size()).isEqualTo(2),
                    () -> assertThat(state.planner().planSet(key, quantity(ticks, 80), inserted).outcome())
                            .isEqualTo(PlanResult.Outcome.UNCHANGED),
                    () -> assertThat(state.planner().planSet(key, quantity(ticks, 60), inserted).outcome())
                            .isEqualTo(PlanResult.Outcome.REVERTED),
                    () -> assertThat(state.planner().planSet(added, list, inserted).outcome())
                            .isEqualTo(PlanResult.Outcome.UNCHANGED));
        }

        @Test
        @DisplayName("optional types, references and script values keep their annotation")
        void keepsAnnotationOfOtherValues() {
            final String source = "#xini 1\n#define N 60\n" + TICKS + "o: Ticks? = 60t\nr: Ticks = ${N}\n"
                    + "s: Ticks = ${ 1 }\n";
            final SaveCorpus.State state = saveState(Map.of("app.xini", source));
            final XiniType ticks = type(state, 0, "Ticks");
            final PlanResult script = state.planner().planReplaceScript(XiniPath.of("s"), quantity(ticks, 80),
                    ChangeLog.empty());

            assertAll(
                    () -> assertThat(saved(state, set(state, "o", quantity(ticks, 80)), 0))
                            .isEqualTo(source.replace("60t", "80t")),
                    () -> assertThat(saved(state, set(state, "r", quantity(ticks, 80)), 0))
                            .isEqualTo(source.replace("${N}", "4sec")),
                    () -> assertThat(saved(state, script, 0)).isEqualTo(source.replace("${ 1 }", "4sec")));
        }

        @Test
        @DisplayName("a list nested 64 deep over a quantity type is planned")
        void plansDeeplyNestedQuantities() {
            final SaveCorpus.State state = saveState(Map.of("app.xini", "#xini 1\n" + TICKS));
            XiniValue value = quantity(type(state, 0, "Ticks"), 80);
            for (int level = 0; level < 64; level++) {
                value = XiniValue.of(List.of(value));
            }

            final PlanResult result = set(state, "k", value);

            assertThat(result.outcome()).as("%s", result.diagnostics()).isEqualTo(PlanResult.Outcome.PLANNED);
            assertThat(result.change().spelling()).isEqualTo("k: " + "List<".repeat(64) + "Ticks" + ">".repeat(64)
                    + " = " + "[".repeat(64) + "4sec" + "]".repeat(64));
        }

        /**
         * Creates a root that includes one other file.
         *
         * @param base complete text of the included file
         * @param rest text of the root after its include
         * @return source texts by file name
         */
        @NotNull
        private static Map<String, String> including(@NotNull final String base, @NotNull final String rest) {
            final Map<String, String> files = new LinkedHashMap<>();
            files.put("base.xini", base);
            files.put("app.xini", "#xini 1\n#include 'base.xini'\n" + rest);
            return files;
        }

        /**
         * Finds the position of a loaded file by its name.
         *
         * @param state loaded state
         * @param name file name
         * @return index in the planner's file list
         */
        private static int fileRank(@NotNull final SaveCorpus.State state, @NotNull final String name) {
            final List<de.splatgames.aether.xini.model.source.XiniFileImage> files = state.planner().files();
            for (int index = 0; index < files.size(); index++) {
                if (files.get(index).resource().canonical().endsWith(name)) {
                    return index;
                }
            }
            throw new AssertionError("file not loaded: " + name);
        }

        /**
         * Loads source texts by file name, with {@code app.xini} as the root.
         *
         * @param files source texts by file name
         * @return loaded state with an in-memory store
         */
        @NotNull
        private static SaveCorpus.State saveState(@NotNull final Map<String, String> files) {
            return saveState(files, "app.xini");
        }

        /**
         * Loads source texts by file name.
         *
         * @param files source texts by file name
         * @param root root file name
         * @return loaded state with an in-memory store
         */
        @NotNull
        private static SaveCorpus.State saveState(@NotNull final Map<String, String> files,
                                                  @NotNull final String root) {
            final Map<String, byte[]> bytes = new LinkedHashMap<>();
            files.forEach((name, text) -> bytes.put(name, text.getBytes(StandardCharsets.UTF_8)));
            return SaveCorpus.load(bytes, root);
        }

        /**
         * Reads one declared quantity type.
         *
         * @param state loaded state
         * @param rank index of the declaring file, the root being zero
         * @param name declared type name
         * @return quantity type
         */
        @NotNull
        private static XiniType type(@NotNull final SaveCorpus.State state, final int rank,
                                     @NotNull final String name) {
            return Objects.requireNonNull(state.evaluator().get(XiniModelQueries.QUANTITY_TYPES,
                    new FileKey(state.load(), state.planner().files().get(rank).resource())).find(name), name).type();
        }

        /**
         * Creates a quantity value.
         *
         * @param type quantity type
         * @param count count in base units
         * @return model value
         */
        @NotNull
        private static XiniValue quantity(@NotNull final XiniType type, final long count) {
            return XiniValue.of(XiniQuantity.of(type, count));
        }

        /**
         * Plans one root-level set against an empty log with the default policy.
         *
         * @param state loaded state
         * @param key root key name
         * @param value requested value
         * @return plan result
         */
        @NotNull
        private static PlanResult set(@NotNull final SaveCorpus.State state, @NotNull final String key,
                                      @NotNull final XiniValue value) {
            return state.planner().planSet(XiniPath.of(key), value, ChangeLog.empty());
        }

        /**
         * Runs a planned change through the save checks, which load the result again, and returns one file's new text.
         *
         * @param state loaded state
         * @param result planned change
         * @param rank index of the changed file, the root being zero
         * @return text of the file after the save
         */
        @NotNull
        private static String saved(@NotNull final SaveCorpus.State state, @NotNull final PlanResult result,
                                    final int rank) {
            assertThat(result.outcome()).as("%s", result.diagnostics()).isEqualTo(PlanResult.Outcome.PLANNED);
            final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(),
                    result.applyTo(ChangeLog.empty()));
            assertThat(plan.hasErrors()).as("%s", plan.diagnostics()).isFalse();
            final ResourceId resource = state.planner().files().get(rank).resource();
            return plan.files().stream().filter(file -> file.resource().equals(resource)).findFirst().orElseThrow()
                    .after().text().asString();
        }
    }

    /**
     * Verifies writes to INI files whose profile treats several spellings as one name.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class ProfileNames {

        @Test
        @DisplayName("windows refuses a second spelling of a key or section and plans a new name")
        void windowsRefusesSecondSpelling() {
            final SaveCorpus.State state = profileState("[Net]\nPort=1\n", XiniProfile.WINDOWS);

            assertAll(
                    () -> assertRefused(state, "Net.PORT"),
                    () -> assertRefused(state, "net.Host"),
                    () -> assertThat(savedAfterSet(state, "Net.Host")).isEqualTo("[Net]\nPort=1\nHost=2\n"));
        }

        @Test
        @DisplayName("configparser refuses a key that would read in lower case")
        void configparserRefusesUpperCase() {
            final SaveCorpus.State state = profileState("[Net]\nPORT=1\n", XiniProfile.CONFIGPARSER);

            assertAll(
                    () -> assertRefused(state, "Net.HOST"),
                    () -> assertThat(savedAfterSet(state, "Net.host")).isEqualTo("[Net]\nPORT=1\nhost=2\n"),
                    () -> assertThat(savedAfterSet(state, "Net.port")).isEqualTo("[Net]\nPORT=2\n"));
        }

        @Test
        @DisplayName("windows refuses a second new spelling of a pending key or section")
        void windowsRefusesTwoNewSpellings() {
            final SaveCorpus.State state = profileState("[Net]\nPort=1\n", XiniProfile.WINDOWS);
            final ChangeLog key = state.planner().planSet(XiniPath.parse("Net.Host"), XiniValue.of("a"),
                    ChangeLog.empty()).applyTo(ChangeLog.empty());
            final ChangeLog section = state.planner().planSet(XiniPath.parse("Db.user"), XiniValue.of("a"),
                    ChangeLog.empty()).applyTo(ChangeLog.empty());

            assertAll(
                    () -> assertRefused(state, "Net.HOST", key),
                    () -> assertRefused(state, "DB.name", section),
                    () -> assertRefused(state, "DB.user", section),
                    () -> assertPlannedAndSaved(state, "Net.Name", key),
                    () -> assertPlannedAndSaved(state, "Net.Host", key),
                    () -> assertPlannedAndSaved(state, "Db.name", section),
                    () -> assertPlannedAndSaved(state, "Dc.USER", section));
        }

        @Test
        @DisplayName("configparser refuses a key before the first section")
        void configparserRefusesRootKey() {
            assertAll(
                    () -> assertRefused(profileState("[s]\na=1\n", XiniProfile.CONFIGPARSER), "k"),
                    () -> assertRefused(profileState("", XiniProfile.CONFIGPARSER), "k"),
                    () -> assertThat(savedAfterSet(profileState("", XiniProfile.CONFIGPARSER), "s.k"))
                            .isEqualTo("[s]\nk = 2\n"));
        }

        @Test
        @DisplayName("windows takes a root key only below the first header without a name")
        void windowsPlacesRootKey() {
            assertAll(
                    () -> assertRefused(profileState("[s]\na=1\n", XiniProfile.WINDOWS), "k"),
                    () -> assertRefused(profileState("k=1\n[s]\na=1\n", XiniProfile.WINDOWS), "k"),
                    () -> assertRefused(profileState("", XiniProfile.WINDOWS), "k"),
                    () -> assertThat(savedAfterSet(profileState("", XiniProfile.WINDOWS), "s.k"))
                            .isEqualTo("[s]\nk = 2\n"),
                    () -> assertThat(savedAfterSet(profileState("[]", XiniProfile.WINDOWS), "k"))
                            .startsWith("[]\nk").endsWith("2"),
                    () -> assertThat(savedAfterSet(
                            profileState("k=1\n[s]\na=1\n[]\nb=1\n[ ]\nk=3\n", XiniProfile.WINDOWS), "k"))
                            .isEqualTo("k=1\n[s]\na=1\n[]\nb=1\nk=2\n[ ]\nk=3\n"));
        }

        @ParameterizedTest
        @CsvSource({
                "S.a, 'lead=0\n[S] note\na=2\n[T]\nt\nt=5\n[s]\na=3\nb=4\n'",
                "S.b, 'lead=0\n[S] note\na=1\nb=2\n[T]\nt\nt=5\n[s]\na=3\nb=4\n'",
                "T.t, 'lead=0\n[S] note\na=1\n[T]\nt\nt=2\n[s]\na=3\nb=4\n'"
        })
        @DisplayName("a windows save changes the entry that counts and no other byte")
        void windowsSavesTheEntryThatCounts(@NotNull final String path, @NotNull final String expected) {
            final String text = "lead=0\n[S] note\na=1\n[T]\nt\nt=5\n[s]\na=3\nb=4\n";
            final String saved = savedAfterSet(profileState(text, XiniProfile.WINDOWS), path);
            final SaveCorpus.State after = profileState(saved, XiniProfile.WINDOWS);

            assertAll(
                    () -> assertThat(saved).isEqualTo(expected),
                    () -> assertThat(valueOf(after, "S.a")).isEqualTo("S.a".equals(path) ? "2" : "1"),
                    () -> assertThat(valueOf(after, "S.b")).isEqualTo("S.b".equals(path) ? "2" : "absent"),
                    () -> assertThat(valueOf(after, "T.t")).isEqualTo("T.t".equals(path) ? "2" : "5"),
                    () -> assertThat(valueOf(after, "lead")).isEqualTo("absent"));
        }

        @ParameterizedTest
        @EnumSource(XiniProfile.class)
        @DisplayName("a file that is one header without a line ending takes a key below that header")
        void addsToLoneHeader(@NotNull final XiniProfile profile) {
            assertThat(savedAfterSet(profileState("[s]", profile), "s.k")).startsWith("[s]\nk").endsWith("2")
                    .containsOnlyOnce("[");
        }

        @ParameterizedTest
        @CsvSource({"INI_1, ''", "WINDOWS, '[]\n'"})
        @DisplayName("a file that ends in an entry without a line ending can be changed and emptied")
        void editsLoneEntry(@NotNull final XiniProfile profile, @NotNull final String header) {
            final SaveCorpus.State state = profileState(header + "k=1", profile);
            final PlanResult removal = state.planner().planRemove(XiniPath.of("k"), CommentPolicy.ATTACHED,
                    ChangeLog.empty());

            assertAll(
                    () -> assertThat(savedAfterSet(state, "k")).isEqualTo(header + "k=2"),
                    () -> assertThat(QuantityWrites.saved(state, removal, 0)).isEqualTo(header));
        }

        @Test
        @DisplayName("a new key that spells a secret name differently is planned as a secret")
        void newSpellingOfSecretIsSecret() {
            final String secrets = "#xini 1\n#include 'net.ini'\nsecret [Vault]\n[Net]\nsecret password = old\n";
            final String ini = "[NET]\nhost=a\n[VAULT]\n";

            assertAll(
                    () -> assertThat(isPlannedSecret(secrets, ini, XiniProfile.WINDOWS, "NET.PassWord")).isTrue(),
                    () -> assertThat(isPlannedSecret(secrets, ini, XiniProfile.WINDOWS, "VAULT.token")).isTrue(),
                    () -> assertThat(isPlannedSecret(secrets, ini, XiniProfile.WINDOWS, "NET.port")).isFalse(),
                    () -> assertThat(isPlannedSecret(secrets, ini, XiniProfile.CONFIGPARSER, "NET.password"))
                            .isFalse(),
                    () -> assertThat(isPlannedSecret(secrets, ini, XiniProfile.INI_1, "NET.PassWord")).isFalse());
        }

        @Test
        @DisplayName("the secrecy of a path follows the names of the profile in every file of the load")
        void secrecyFollowsProfileNames() {
            final Map<String, byte[]> files = Map.of("app.xini", ("#xini 1\n#include 'net.ini'\nsecret [Vault]\n"
                            + "[Net]\nsecret password = old\nsecret broken: List<int> = [5hp]\nport = 1\n")
                            .getBytes(StandardCharsets.UTF_8),
                    "net.ini", "[NET]\nhost=a\n".getBytes(StandardCharsets.UTF_8));
            final EditPlanner windows = SaveCorpus.load(files, "app.xini", XiniProfile.WINDOWS).planner();
            final EditPlanner configparser = SaveCorpus.load(files, "app.xini", XiniProfile.CONFIGPARSER).planner();
            final EditPlanner exact = SaveCorpus.load(files, "app.xini", XiniProfile.INI_1).planner();
            final EditPlanner xini = SaveCorpus.load(Map.of("app.xini",
                    "#xini 1\nsecret [Vault]\n".getBytes(StandardCharsets.UTF_8)), "app.xini",
                    XiniProfile.WINDOWS).planner();

            assertAll(
                    () -> assertThat(Stream.of("Net.password", "NET.PassWord", "Net.broken",
                            "NET.BROKEN", "VAULT.new", "vault.a.b"))
                            .allMatch(path -> windows.isSecret(XiniPath.parse(path))),
                    () -> assertThat(Stream.of("Net.port", "NET.host", "Vault", "password"))
                            .noneMatch(path -> windows.isSecret(XiniPath.parse(path))),
                    () -> assertThat(Stream.of("Net.PASSWORD", "Vault.new"))
                            .allMatch(path -> configparser.isSecret(XiniPath.parse(path))),
                    () -> assertThat(configparser.isSecret(XiniPath.parse("NET.password"))).isFalse(),
                    () -> assertThat(exact.isSecret(XiniPath.parse("Net.password"))).isTrue(),
                    () -> assertThat(exact.isSecret(XiniPath.parse("Net.PassWord"))).isFalse(),
                    () -> assertThat(xini.isSecret(XiniPath.parse("Vault.k"))).isTrue(),
                    () -> assertThat(xini.isSecret(XiniPath.parse("VAULT.k"))).isFalse(),
                    () -> assertThatIllegalArgumentException().isThrownBy(() -> xini.isSecret(XiniPath.root())));
        }

        /**
         * Plans a new key in an INI file beside an XINI file and reports whether the change is secret.
         *
         * @param root text of the including XINI file
         * @param ini text of the included INI file
         * @param profile INI profile
         * @param path new key path
         * @return whether the planned change is secret
         */
        private static boolean isPlannedSecret(@NotNull final String root, @NotNull final String ini,
                                               @NotNull final XiniProfile profile, @NotNull final String path) {
            final SaveCorpus.State state = SaveCorpus.load(Map.of("app.xini", root.getBytes(StandardCharsets.UTF_8),
                    "net.ini", ini.getBytes(StandardCharsets.UTF_8)), "app.xini", profile);
            final PlanResult result = state.planner().planSet(XiniPath.parse(path), XiniValue.of("hunter2"),
                    ChangeLog.empty());
            assertThat(result.outcome()).as("%s", result.diagnostics()).isEqualTo(PlanResult.Outcome.PLANNED);
            final PendingChange change = Objects.requireNonNull(
                    result.applyTo(ChangeLog.empty()).find(XiniPath.parse(path)), path);
            assertThat(change.targets().getFirst().file().canonical()).endsWith("net.ini");
            return change.isSecret();
        }

        /**
         * Loads one INI file under a profile.
         *
         * @param text complete source text
         * @param profile INI profile
         * @return loaded save state
         */
        @NotNull
        private static SaveCorpus.State profileState(@NotNull final String text, @NotNull final XiniProfile profile) {
            return SaveCorpus.load(Map.of("app.ini", text.getBytes(StandardCharsets.UTF_8)), "app.ini", profile);
        }

        /**
         * Returns the text of one value the model reads.
         *
         * @param state loaded save state
         * @param path key path
         * @return value text, or {@code absent} when the model has no such key
         */
        @NotNull
        private static String valueOf(@NotNull final SaveCorpus.State state, @NotNull final String path) {
            final ResolvedEntry entry = state.evaluator().get(XiniModelQueries.SNAPSHOT, state.load())
                    .find(XiniPath.parse(path));
            return entry == null ? "absent" : String.valueOf(entry.value().toJava());
        }

        /**
         * Checks that setting a key is refused because its line would read differently.
         *
         * @param state loaded save state
         * @param path requested key path
         */
        private static void assertRefused(@NotNull final SaveCorpus.State state, @NotNull final String path) {
            assertRefused(state, path, ChangeLog.empty());
        }

        /**
         * Checks that setting a key beside pending changes is refused because its line would read differently.
         *
         * @param state loaded save state
         * @param path requested key path
         * @param log pending changes
         */
        private static void assertRefused(@NotNull final SaveCorpus.State state, @NotNull final String path,
                                          @NotNull final ChangeLog log) {
            final PlanResult result = state.planner().planSet(XiniPath.parse(path), XiniValue.of("2"), log);
            assertThat(result.outcome()).as(path).isEqualTo(PlanResult.Outcome.REFUSED);
            assertThat(result.diagnostics().getFirst().message().toPlainString()).as(path)
                    .contains("the generated entry would read differently");
        }

        /**
         * Checks that a key can be set beside pending changes and that the result can be saved.
         *
         * @param state loaded save state
         * @param path requested key path
         * @param log pending changes
         */
        private static void assertPlannedAndSaved(@NotNull final SaveCorpus.State state, @NotNull final String path,
                                                  @NotNull final ChangeLog log) {
            final PlanResult result = state.planner().planSet(XiniPath.parse(path), XiniValue.of("2"), log);
            assertThat(result.outcome()).as(path).isEqualTo(PlanResult.Outcome.PLANNED);
            assertThat(state.xiniStore().plan(state.evaluator(), state.load(), result.applyTo(log)).hasErrors())
                    .as(path).isFalse();
        }

        /**
         * Sets one key to the text {@code 2} and returns the file's checked new text.
         *
         * @param state loaded save state
         * @param path requested key path
         * @return new source text
         */
        @NotNull
        private static String savedAfterSet(@NotNull final SaveCorpus.State state, @NotNull final String path) {
            final PlanResult result = state.planner().planSet(XiniPath.parse(path), XiniValue.of("2"),
                    ChangeLog.empty());
            return QuantityWrites.saved(state, result, 0);
        }
    }

    /**
     * Creates enough entries for a cancellable lazy anchor-map build.
     *
     * @param entries number of root entries
     * @return complete XINI source text
     */
    @NotNull
    private static String largeSource(final int entries) {
        final StringBuilder text = new StringBuilder(entries * 12);
        text.append("#xini 1\n");
        for (int index = 0; index < entries; index++) {
            text.append("k").append(index).append(" = ").append(index).append('\n');
        }
        return text.toString();
    }

    /**
     * Creates a synthetic pending insertion for a bounded planner-log test.
     *
     * @param name one-segment path name
     * @param value planned integer value
     * @param point shared insertion point
     * @return immutable pending insertion
     */
    @NotNull
    private static PendingChange pendingInsertion(@NotNull final String name, final int value,
                                                  @NotNull final InsertionPoint point) {
        return new PendingChange(XiniWriteRequest.Kind.INSERT, XiniPath.of(name), XiniValue.of(value),
                List.of(WriteTarget.insertion(point)), name + " = " + value, null, List.of(), false);
    }

    /**
     * Returns the stable code id of a result's first diagnostic.
     *
     * @param result result with at least one coded diagnostic
     * @return diagnostic code id
     */
    @NotNull
    private static String code(@NotNull final PlanResult result) {
        return code(result.diagnostics().getFirst());
    }

    /**
     * Returns one diagnostic's stable code id.
     *
     * @param diagnostic coded diagnostic
     * @return diagnostic code id
     */
    @NotNull
    private static String code(@NotNull final Diagnostic diagnostic) {
        return diagnostic.code().id();
    }

    /**
     * Loads memory files and builds a default planner.
     *
     * @param files file names to complete source text
     * @param root root file name
     * @return evaluator, load key, and planner
     */
    @NotNull
    private static State load(@NotNull final Map<String, String> files, @NotNull final String root) {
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
        return new State(evaluator, load, EditPlanner.builder(evaluator, load).build());
    }

    /**
     * Loads raw memory-file bytes through a selected charset.
     *
     * @param files file names to source bytes
     * @param charset source charset
     * @param root root file name
     * @return evaluator, load key, and planner
     */
    @NotNull
    private static State loadBytes(@NotNull final Map<String, byte[]> files, @NotNull final Charset charset,
                                   @NotNull final String root) {
        final SourceLoader decoder = XiniResolvers.decoder(charset, LoadLimits.defaults().maxFileBytes());
        final ResourceResolver resolver = XiniResolvers.memory(files, decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve(root, null);
        final LoadKey load = LoadKey.of(found.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, load, XiniLoadOptions.of(resources))
                .build();
        return new State(evaluator, load, EditPlanner.builder(evaluator, load).build());
    }

    /**
     * Loads one memory file through a selected charset.
     *
     * @param text complete source text representable by {@code charset}
     * @param charset source charset
     * @return evaluator, load key, and planner
     */
    @NotNull
    private static State loadEncoded(@NotNull final String text, @NotNull final Charset charset) {
        final SourceLoader decoder = XiniResolvers.decoder(charset, LoadLimits.defaults().maxFileBytes());
        final ResourceResolver resolver = XiniResolvers.memory(
                Map.of("app.xini", text.getBytes(charset)), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("app.xini", null);
        final LoadKey load = LoadKey.of(found.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, load, XiniLoadOptions.of(resources))
                .build();
        return new State(evaluator, load, EditPlanner.builder(evaluator, load).build());
    }

    /**
     * Creates an outside memory image used only as a policy target.
     *
     * @param resource canonical resource spelling
     * @return immutable memory image
     */
    @NotNull
    private static de.splatgames.aether.xini.model.source.XiniFileImage image(
            @NotNull final String resource) {
        return image(ResourceId.parse(resource), "");
    }

    /**
     * Creates a synthetic memory image with a loaded resource identity.
     *
     * @param resource canonical resource identity
     * @param content complete source text
     * @return immutable memory image
     */
    @NotNull
    private static de.splatgames.aether.xini.model.source.XiniFileImage image(
            @NotNull final ResourceId resource, @NotNull final String content) {
        final de.splatgames.aether.nodes.source.text.SourceText text =
                de.splatgames.aether.nodes.source.text.SourceText.of(resource.toString(), content);
        return de.splatgames.aether.xini.model.source.XiniFileImage.ofText(resource,
                de.splatgames.aether.xini.model.source.OriginKind.MEMORY,
                new de.splatgames.aether.nodes.source.load.LoadResult.Loaded(
                        text, StandardCharsets.UTF_8, false));
    }

    /**
     * Retains one test load and its default planner.
     *
     * @param evaluator configured evaluator
     * @param load load key
     * @param planner default planner
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record State(@NotNull QueryEvaluator evaluator, @NotNull LoadKey load, @NotNull EditPlanner planner) {
    }
}
