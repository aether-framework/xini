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
package de.splatgames.aether.xini.model;

import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the literal modifier compatibility and declaration-form matrices through model diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModifierMatrixTest {

    /**
     * The nine exclusive unordered pairs and their expected codes.
     */
    @NotNull
    private static final Map<String, String> EXCLUSIVE = Map.ofEntries(
            Map.entry("read-only|volatile", "XINI1302"),
            Map.entry("final|open", "XINI1303"),
            Map.entry("final|required", "XINI1316"),
            Map.entry("final|local", "XINI1316"),
            Map.entry("local|open", "XINI1316"),
            Map.entry("override|required", "XINI1316"),
            Map.entry("local|override", "XINI1316"),
            Map.entry("deprecated|required", "XINI1316"),
            Map.entry("local|required", "XINI1316"));

    /**
     * Literal function-form applicability expectations in modifier declaration order.
     */
    @NotNull
    private static final Map<XiniModifier, List<String>> FUNCTION_CODES = Map.of(
            XiniModifier.READ_ONLY, List.of(),
            XiniModifier.VOLATILE, List.of("XINI1304"),
            XiniModifier.SECRET, List.of(),
            XiniModifier.FINAL, List.of(),
            XiniModifier.OPEN, List.of(),
            XiniModifier.OVERRIDE, List.of(),
            XiniModifier.DEPRECATED, List.of(),
            XiniModifier.REQUIRED, List.of("XINI1304"),
            XiniModifier.LOCAL, List.of());

    @Test
    @DisplayName("all 36 unordered pairs match the literal compatibility table in both orders")
    void checksEveryPairInBothOrders() {
        final XiniModifier[] modifiers = XiniModifier.values();
        for (int first = 0; first < modifiers.length; first++) {
            for (int second = first + 1; second < modifiers.length; second++) {
                final XiniModifier left = modifiers[first];
                final XiniModifier right = modifiers[second];
                final String expected = EXCLUSIVE.get(pairKey(left, right));
                assertAll(
                        () -> assertThat(codes(pairInput(left, right))).as(left + " then " + right)
                                .containsExactlyElementsOf(expected == null ? List.of() : List.of(expected)),
                        () -> assertThat(codes(pairInput(right, left))).as(right + " then " + left)
                                .containsExactlyElementsOf(expected == null ? List.of() : List.of(expected)));
            }
        }
    }

    @Test
    @DisplayName("all 63 modifier and declaration-form cells match the literal applicability table")
    void checksEveryDeclarationForm() {
        for (final XiniModifier modifier : XiniModifier.values()) {
            final String spelling = spelling(modifier);
            assertAll(
                    () -> assertThat(codes(spelling + (modifier == XiniModifier.REQUIRED
                            ? " k: int\n" : " k: int = 1\n"))).as(modifier + " data").isEmpty(),
                    () -> assertThat(codes(spelling + " k: int = ${ 1 }\n")).as(modifier + " computed")
                            .containsExactlyElementsOf(modifier == XiniModifier.REQUIRED
                                    ? List.of("XINI1304") : List.of()),
                    () -> assertThat(codes(spelling + " fn f() = 1\n")).as(modifier + " fn")
                            .containsExactlyElementsOf(FUNCTION_CODES.get(modifier)),
                    () -> assertThat(codes(spelling + " mut fn f() { }\n")).as(modifier + " mut fn")
                            .containsExactlyElementsOf(FUNCTION_CODES.get(modifier)),
                    () -> assertThat(codes(spelling + " check ok = true\n")).as(modifier + " check")
                            .containsExactly("XINI1304"),
                    () -> assertThat(codes(spelling + " script {\n}\n")).as(modifier + " script")
                            .containsExactly("XINI1304"),
                    () -> assertThat(codes(spelling + " [s]\n")).as(modifier + " section").isEmpty());
        }
    }

    @Test
    @DisplayName("all 36 unordered pairs on a function and a writing function report the pair or the rejected words")
    void checksEveryPairOnFunctions() {
        final XiniModifier[] modifiers = XiniModifier.values();
        for (int first = 0; first < modifiers.length; first++) {
            for (int second = first + 1; second < modifiers.length; second++) {
                final XiniModifier left = modifiers[first];
                final XiniModifier right = modifiers[second];
                final List<String> expected = new ArrayList<>(FUNCTION_CODES.get(left));
                expected.addAll(FUNCTION_CODES.get(right));
                if (expected.isEmpty() && EXCLUSIVE.containsKey(pairKey(left, right))) {
                    expected.add(EXCLUSIVE.get(pairKey(left, right)));
                }
                final String pair = spelling(left) + ' ' + spelling(right);
                final String reversed = spelling(right) + ' ' + spelling(left);
                assertAll(
                        () -> assertThat(codes(pair + " fn f() = 1\n")).as(pair + " fn")
                                .containsExactlyElementsOf(expected),
                        () -> assertThat(codes(reversed + " fn f() = 1\n")).as(reversed + " fn")
                                .containsExactlyElementsOf(expected),
                        () -> assertThat(codes(pair + " mut fn f() { }\n")).as(pair + " mut fn")
                                .containsExactlyElementsOf(expected));
            }
        }
    }

    /**
     * Builds one pair input without introducing unrelated required errors.
     *
     * @param first first modifier
     * @param second second modifier
     * @return complete source after the marker
     */
    @NotNull
    private static String pairInput(@NotNull final XiniModifier first, @NotNull final XiniModifier second) {
        final String suffix = first == XiniModifier.REQUIRED || second == XiniModifier.REQUIRED
                ? " k: int\n" : " k: int = 1\n";
        return spelling(first) + ' ' + spelling(second) + suffix;
    }

    /**
     * Returns a canonical unordered pair key.
     *
     * @param first first member
     * @param second second member
     * @return key ordered lexically
     */
    @NotNull
    private static String pairKey(@NotNull final XiniModifier first, @NotNull final XiniModifier second) {
        final String left = first.keyword();
        final String right = second.keyword();
        return left.compareTo(right) <= 0 ? left + '|' + right : right + '|' + left;
    }

    /**
     * Returns valid standalone spelling for one modifier.
     *
     * @param modifier modifier to spell
     * @return source spelling
     */
    @NotNull
    private static String spelling(@NotNull final XiniModifier modifier) {
        return modifier == XiniModifier.DEPRECATED ? "deprecated(\"m\")" : modifier.keyword();
    }

    /**
     * Loads one source and returns only modifier-model codes.
     *
     * @param body source behind the XINI marker
     * @return modifier codes in report order
     */
    @NotNull
    private static List<String> codes(@NotNull final String body) {
        final ModelLoads.Load load = ModelLoads.load("matrix.xini", "#xini 1\n" + body);
        return load.evaluator().accumulated(
                        XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS).stream()
                .map(diagnostic -> diagnostic.code().id())
                .filter(code -> code.equals("XINI1302") || code.equals("XINI1303")
                        || code.equals("XINI1304") || code.equals("XINI1311")
                        || code.equals("XINI1316") || code.equals("XINI1319"))
                .toList();
    }
}
