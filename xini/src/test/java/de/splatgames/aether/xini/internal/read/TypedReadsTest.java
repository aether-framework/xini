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

package de.splatgames.aether.xini.internal.read;

import de.splatgames.aether.xini.diagnostic.XiniAccessCodes;
import de.splatgames.aether.xini.internal.session.LoadOutcome;
import de.splatgames.aether.xini.internal.session.LoadRoot;
import de.splatgames.aether.xini.internal.session.LoadSession;
import de.splatgames.aether.xini.internal.session.LoadSettings;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests non-throwing typed conversion outcomes and secret hygiene.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypedReadsTest {

    @Test
    void reportsCompositePositionsAndProducesImmutableOrderedResults() {
        final EntryRead template = template();
        final EntryRead list = withValue(template, XiniValue.of(List.of(XiniValue.of(1), XiniValue.of(2))));
        final LinkedHashMap<String, XiniValue> entries = new LinkedHashMap<>();
        entries.put("b", XiniValue.of(1));
        entries.put("a key", XiniValue.of(300));
        final EntryRead map = withValue(template, XiniValue.of(entries));
        final ReadOutcome<List<Boolean>> listOutcome = TypedReads.list(list, JavaTarget.BOOLEAN, false);
        final ReadOutcome<Map<String, Byte>> mapOutcome = TypedReads.map(
                map, requiredTarget(Byte.class), false);
        assertAll(
                () -> assertThat(listOutcome).isInstanceOfSatisfying(ReadOutcome.Fault.class,
                        fault -> assertThat(fault.at()).isEqualTo("[0]")),
                () -> assertThat(mapOutcome).isInstanceOfSatisfying(ReadOutcome.Fault.class,
                        fault -> assertAll(
                                () -> assertThat(fault.code()).isEqualTo(XiniAccessCodes.NOT_REPRESENTABLE),
                                () -> assertThat(fault.at()).isEqualTo("[\"a key\"]"))));
    }

    @Test
    void reportsCompositeTargetsAndKeepsSecretEnumAmbiguitiesValueFree() {
        final EntryRead template = template();
        final EntryRead scalar = withValue(template, XiniValue.of(5));
        final EntryRead emptyList = withValue(template, XiniValue.of(List.of()));
        final ReadOutcome<List<Integer>> list = TypedReads.list(scalar, JavaTarget.INT, false);
        final ReadOutcome<Map<String, Integer>> map = TypedReads.map(scalar, JavaTarget.INT, false);
        final ReadOutcome<Map<String, Integer>> mapOfList = TypedReads.map(emptyList, JavaTarget.INT, false);
        final ReadOutcome<Ambiguous> secretEnum = TypedReads.read(
                withValue(template, XiniValue.secret(XiniValue.of("Fast"))), requiredTarget(Ambiguous.class),
                TypedReads.Shape.SCALAR, true);
        assertAll(
                () -> assertThat(list).isInstanceOfSatisfying(ReadOutcome.Fault.class,
                        fault -> assertAll(
                                () -> assertThat(fault.expected()).isEqualTo("List<int>"),
                                () -> assertThat(fault.found()).isEqualTo("int"))),
                () -> assertThat(map).isInstanceOfSatisfying(ReadOutcome.Fault.class,
                        fault -> assertAll(
                                () -> assertThat(fault.expected()).isEqualTo("Map<string, int>"),
                                () -> assertThat(fault.found()).isEqualTo("int"))),
                () -> assertThat(mapOfList).isInstanceOfSatisfying(ReadOutcome.Fault.class,
                        fault -> assertAll(
                                () -> assertThat(fault.expected()).isEqualTo("Map<string, int>"),
                                () -> assertThat(fault.found()).isEqualTo("List<string>"))),
                () -> assertThat(secretEnum).isInstanceOfSatisfying(ReadOutcome.Fault.class,
                        fault -> assertThat(fault.detail()).doesNotContain("both match")));
    }

    @Test
    void reportsTheFailingElementTypeForDirectCompositeConversions() {
        final EntryRead template = template();
        final EntryRead list = withValue(template, XiniValue.of(List.of(XiniValue.of(1), XiniValue.of(2))));
        final LinkedHashMap<String, XiniValue> entries = new LinkedHashMap<>();
        entries.put("a", XiniValue.of("1"));
        final EntryRead map = withValue(template, XiniValue.of(entries));
        final ReadOutcome<List<Boolean>> listOutcome = TypedReads.list(list, JavaTarget.BOOLEAN, false);
        final ReadOutcome<Map<String, Integer>> mapOutcome = TypedReads.map(map, JavaTarget.INT, false);
        assertAll(
                () -> assertThat(listOutcome).isInstanceOfSatisfying(ReadOutcome.Fault.class,
                        fault -> assertAll(
                                () -> assertThat(fault.expected()).isEqualTo("boolean"),
                                () -> assertThat(fault.found()).isEqualTo("int"),
                                () -> assertThat(fault.at()).isEqualTo("[0]"))),
                () -> assertThat(mapOutcome).isInstanceOfSatisfying(ReadOutcome.Fault.class,
                        fault -> assertAll(
                                () -> assertThat(fault.expected()).isEqualTo("int"),
                                () -> assertThat(fault.found()).isEqualTo("string"),
                                () -> assertThat(fault.at()).isEqualTo("[\"a\"]"))));
    }

    @Test
    void offersCompositeLenientHelpOnlyWhenTheWholeValueConverts() {
        final EntryRead list = withValue(template(),
                XiniValue.of(List.of(XiniValue.of("fast"), XiniValue.of("bogus"))));
        final ReadOutcome<List<Mode>> outcome = TypedReads.list(list, requiredTarget(Mode.class), false);
        assertThat(outcome).isInstanceOfSatisfying(ReadOutcome.Fault.class,
                fault -> assertAll(
                        () -> assertThat(fault.code()).isEqualTo(XiniAccessCodes.ENUM_CONSTANT_UNKNOWN),
                        () -> assertThat(fault.at()).isEqualTo("[0]"),
                        () -> assertThat(fault.lenientReads()).isFalse()));
    }

    @Test
    void masksEnumAmbiguityDetailsForSecretCompositeValues() {
        final EntryRead secretList = withValue(template(),
                XiniValue.secret(XiniValue.of(List.of(XiniValue.of("Fast")))));
        final ReadOutcome<List<Ambiguous>> outcome = TypedReads.list(secretList, requiredTarget(Ambiguous.class), true);
        assertThat(outcome).isInstanceOfSatisfying(ReadOutcome.Fault.class,
                fault -> assertAll(
                        () -> assertThat(fault.at()).isEmpty(),
                        () -> assertThat(fault.detail()).doesNotContain("both match")));
    }

    @Test
    void revealsSecretsOnlyIntoSuccessfulTypedResults() {
        final String marker = "zQ7vK9mR2pL4";
        final EntryRead template = template();
        final EntryRead successful = withValue(template, XiniValue.secret(XiniValue.of(17)));
        final EntryRead scalar = withValue(template, XiniValue.of("8080"));
        final EntryRead secretScalar = withValue(template, XiniValue.secret(XiniValue.of("8080")));
        final EntryRead list = withValue(template, XiniValue.of(List.of(XiniValue.of("8080"))));
        final EntryRead secretList = withValue(template, XiniValue.secret(XiniValue.of(List.of(XiniValue.of("8080")))));
        final EntryRead secretMarkerList = withValue(template, XiniValue.secret(
                XiniValue.of(List.of(XiniValue.of(marker)))));
        final ReadOutcome<Integer> success = TypedReads.read(
                successful, JavaTarget.INT, TypedReads.Shape.SCALAR, false);
        final ReadOutcome<Integer> scalarFailure = TypedReads.read(
                scalar, JavaTarget.INT, TypedReads.Shape.SCALAR, false);
        final ReadOutcome<Integer> secretScalarFailure = TypedReads.read(
                secretScalar, JavaTarget.INT, TypedReads.Shape.SCALAR, false);
        final ReadOutcome<List<Integer>> listFailure = TypedReads.list(list, JavaTarget.INT, false);
        final ReadOutcome<List<Integer>> secretListFailure = TypedReads.list(secretList, JavaTarget.INT, false);
        final ReadOutcome<List<Integer>> secretMarkerFailure = TypedReads.list(
                secretMarkerList, JavaTarget.INT, false);
        assertAll(
                () -> assertThat(success).isEqualTo(new ReadOutcome.Value<>(17)),
                () -> assertThat(scalarFailure).isInstanceOfSatisfying(ReadOutcome.Fault.class,
                        fault -> assertThat(fault.lenientReads()).isTrue()),
                () -> assertThat(secretScalarFailure).isInstanceOfSatisfying(ReadOutcome.Fault.class,
                        fault -> assertThat(fault.lenientReads()).isFalse()),
                () -> assertThat(listFailure).isInstanceOfSatisfying(ReadOutcome.Fault.class,
                        fault -> assertAll(
                                () -> assertThat(fault.at()).isEqualTo("[0]"),
                                () -> assertThat(fault.lenientReads()).isTrue())),
                () -> assertThat(secretListFailure).isInstanceOfSatisfying(ReadOutcome.Fault.class,
                        fault -> assertAll(
                                () -> assertThat(fault.at()).isEmpty(),
                                () -> assertThat(fault.lenientReads()).isFalse())),
                () -> assertThat(secretMarkerFailure).isInstanceOfSatisfying(ReadOutcome.Fault.class,
                        fault -> assertThat(fault.toString()).doesNotContain(marker)));
    }

    @Test
    void distinguishesAstralAndMultiCharacterCharFailures() {
        final EntryRead template = template();
        final ReadOutcome<Character> astral = TypedReads.read(
                withValue(template, XiniValue.of("😀")), requiredTarget(Character.class),
                TypedReads.Shape.SCALAR, false);
        final ReadOutcome<Character> multiple = TypedReads.read(
                withValue(template, XiniValue.of("ab")), requiredTarget(Character.class),
                TypedReads.Shape.SCALAR, false);
        assertAll(
                () -> assertThat(astral).isInstanceOfSatisfying(ReadOutcome.Fault.class,
                        fault -> assertThat(fault.code()).isEqualTo(XiniAccessCodes.NOT_REPRESENTABLE)),
                () -> assertThat(multiple).isInstanceOfSatisfying(ReadOutcome.Fault.class,
                        fault -> assertThat(fault.code()).isEqualTo(XiniAccessCodes.TYPE_MISMATCH)));
    }

    /**
     * Loads one ordinary entry used only for its immutable metadata.
     * @return entry template
     */
    @NotNull
    private static EntryRead template() {
        final LoadOutcome outcome = LoadSession.load(LoadSettings.defaults(), LoadRoot.memory("template.xini",
                name -> "#xini 1\nk = value\n".getBytes(StandardCharsets.UTF_8), null));
        return SnapshotReads.read(outcome.state().snapshot(), XiniPath.parse("k"));
    }

    /**
     * Replaces a template's value without changing its metadata.
     * @param template entry template
     * @param value replacement value
     * @return located replacement value
     */
    @NotNull
    private static EntryRead withValue(@NotNull final EntryRead template, @NotNull final XiniValue value) {
        return EntryRead.value(java.util.Objects.requireNonNull(template.entry(), "entry"), value, false, false);
    }

    /**
     * Returns a required supported target.
     * @param type supported class
     * @param <T> target type
     * @return target table row
     */
    @NotNull
    private static <T> JavaTarget<T> requiredTarget(@NotNull final Class<T> type) {
        return java.util.Objects.requireNonNull(JavaTarget.of(type), "target");
    }

    /**
     * Supplies enum names that collide under lenient matching.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Ambiguous {
        /**
         * Supplies the uppercase spelling.
         */
        FAST,
        /**
         * Supplies the lowercase spelling.
         */
        fast
    }

    /**
     * Supplies names for whole-list lenient conversion checks.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Mode {
        /**
         * Supplies the fast mode.
         */
        FAST,
        /**
         * Supplies the read-only mode.
         */
        READ_ONLY
    }
}
