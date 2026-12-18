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

package de.splatgames.aether.xini.script.internal;

import de.splatgames.aether.xini.script.internal.key.KeyLoads;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the modifiers on script keys and script items against one table: the codes of the model and the codes of
 * the scripts together.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(120)
class ModifierTableTest {

    /**
     * Modifier codes of the model.
     */
    private static final Set<String> MODEL = Set.of("XINI1302", "XINI1303", "XINI1304", "XINI1311", "XINI1316",
            "XINI1319");
    /**
     * Every modifier, spelled so that it is well formed.
     */
    private static final List<String> MODIFIERS = List.of("read-only", "volatile", "secret", "final", "open",
            "override", "deprecated(\"m\")", "required", "local");
    /**
     * Literal codes of the pairs that exclude each other.
     */
    private static final Map<String, String> EXCLUSIVE = Map.of(
            "open final", "XINI1303",
            "final local", "XINI1316",
            "open local", "XINI1316",
            "override local", "XINI1316");
    /**
     * The modifiers that a function rejects.
     */
    private static final Set<String> REJECTED = Set.of("volatile", "required");

    /**
     * Loads one declaration and lists its codes.
     *
     * @param modifiers the modifiers
     * @param form the declaration, {@code %s} for the modifiers
     * @return model codes, then script codes, separated by a bar
     */
    @NotNull
    private static String codes(@NotNull final String modifiers, @NotNull final String form) {
        final KeyLoads loads = KeyLoads.script(form.replace("%s", modifiers) + "\n");
        final List<String> model = loads.modelCodes().stream().filter(MODEL::contains).toList();
        final List<String> script = loads.checked().stream().map(line -> line.substring(0, 8))
                .filter(code -> !code.equals("XINI2610")).toList();
        return String.join(" ", model) + "|" + String.join(" ", script);
    }

    @ParameterizedTest(name = "{0} {1}")
    @DisplayName("each modifier alone on each form of script gives the codes of the table")
    @CsvSource(delimiter = '~', quoteCharacter = '^', textBlock = """
            read-only        ~ computed ~ |
            read-only        ~ fn       ~ |
            read-only        ~ mut fn   ~ |
            read-only        ~ check    ~ XINI1304|
            read-only        ~ script   ~ XINI1304|
            volatile         ~ computed ~ |
            volatile         ~ fn       ~ XINI1304|
            volatile         ~ mut fn   ~ XINI1304|
            volatile         ~ check    ~ XINI1304|
            volatile         ~ script   ~ XINI1304|
            secret           ~ computed ~ |
            secret           ~ fn       ~ |
            secret           ~ mut fn   ~ |
            secret           ~ check    ~ XINI1304|
            secret           ~ script   ~ XINI1304|
            final            ~ computed ~ |XINI2808
            final            ~ fn       ~ |XINI2808
            final            ~ mut fn   ~ |XINI2808
            final            ~ check    ~ XINI1304|
            final            ~ script   ~ XINI1304|
            open             ~ computed ~ |
            open             ~ fn       ~ |
            open             ~ mut fn   ~ |
            open             ~ check    ~ XINI1304|
            open             ~ script   ~ XINI1304|
            override         ~ computed ~ |
            override         ~ fn       ~ |
            override         ~ mut fn   ~ |
            override         ~ check    ~ XINI1304|
            override         ~ script   ~ XINI1304|
            ^deprecated("m")^ ~ computed ~ |
            ^deprecated("m")^ ~ fn       ~ |
            ^deprecated("m")^ ~ mut fn   ~ |
            ^deprecated("m")^ ~ check    ~ XINI1304|
            ^deprecated("m")^ ~ script   ~ XINI1304|
            required         ~ computed ~ XINI1304|
            required         ~ fn       ~ XINI1304|
            required         ~ mut fn   ~ XINI1304|
            required         ~ check    ~ XINI1304|
            required         ~ script   ~ XINI1304|
            local            ~ computed ~ |
            local            ~ fn       ~ |
            local            ~ mut fn   ~ |
            local            ~ check    ~ XINI1304|
            local            ~ script   ~ XINI1304|
            """)
    void alone(@NotNull final String modifier, @NotNull final String form, @NotNull final String expected) {
        assertThat(codes(modifier, form(form))).isEqualTo(expected);
    }

    /**
     * Spells one form.
     *
     * @param form name of the form
     * @return the declaration with {@code %s} for the modifiers
     */
    @NotNull
    private static String form(@NotNull final String form) {
        return switch (form) {
            case "computed" -> "%s v = ${ 1 }";
            case "fn" -> "%s fn f() -> int = 1";
            case "mut fn" -> "%s mut fn f() { }";
            case "check" -> "%s check ok = true";
            case "script" -> "%s script { }";
            default -> throw new IllegalArgumentException(form);
        };
    }

    @Test
    @DisplayName("every pair on a function and a writing function gives the codes of the table")
    void pairsOnFunctions() {
        final List<Runnable> checks = new ArrayList<>();
        for (int first = 0; first < MODIFIERS.size(); first++) {
            for (int second = first + 1; second < MODIFIERS.size(); second++) {
                final String left = MODIFIERS.get(first);
                final String right = MODIFIERS.get(second);
                final List<String> model = new ArrayList<>();
                for (final String modifier : List.of(left, right)) {
                    if (REJECTED.contains(modifier)) {
                        model.add("XINI1304");
                    }
                }
                final String pair = pair(left, right);
                if (model.isEmpty() && pair != null) {
                    model.add(pair);
                }
                final String script = left.equals("final") || right.equals("final") ? "XINI2808" : "";
                final String expected = String.join(" ", model) + "|" + script;
                for (final String form : List.of("fn", "mut fn")) {
                    checks.add(() -> assertThat(codes(left + " " + right, form(form))).as(left + " " + right + " "
                            + form).isEqualTo(expected));
                    checks.add(() -> assertThat(codes(right + " " + left, form(form))).as(right + " " + left + " "
                            + form).isEqualTo(expected));
                }
            }
        }
        assertAll(checks.stream().map(check -> (org.junit.jupiter.api.function.Executable) check::run));
    }

    /**
     * Finds the code of a pair that excludes itself.
     *
     * @param left one modifier
     * @param right the other one
     * @return the code, or {@code null}
     */
    @Nullable
    private static String pair(@NotNull final String left, @NotNull final String right) {
        final String found = EXCLUSIVE.get(left + " " + right);
        return found != null ? found : EXCLUSIVE.get(right + " " + left);
    }

    @Test
    @DisplayName("the table covers every modifier")
    void coversEveryModifier() {
        assertThat(MODIFIERS).hasSize(Arrays.stream(de.splatgames.aether.xini.model.modifier.XiniModifier.values())
                .toList().size());
    }
}
