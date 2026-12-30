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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

/**
 * Verifies that no failing load of a broken file with a secret says how long a string literal is.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class LengthFreeStringTest {

    /**
     * Returns the files to break, each with a short and a long literal and a line end.
     *
     * @return the cases
     */
    @NotNull
    private static Stream<Arguments> cases() {
        return Stream.of(
            arguments(
                "a binding",
                List.of(
                "[a]\nsecret p: string = ${ let a = @; a }\n"),

                "\"hunter2\"",
                "\"hunter2hunter2hunter2\"",
                "\n"),
            arguments(
                "a report behind the line of a secret",
                List.of(
                "[a]\nsecret p: string = @ ; note\nq: int = \"z\"\n"),

                "\"hunter2\"",
                "\"hunter2hunter2hunter2\"",
                "\n"),
            arguments(
                "a binding over lines",
                List.of(
                "[a]\nsecret p: int = ${\n    let a = @; a.len()\n}\n"),

                "\"hunter2\"",
                "\"hunter2hunter2hunter2\"",
                "\n"),
            arguments(
                "a secret function",
                List.of("[a]\nsecret fn f() -> int { let a = @; a.len() }\np: int = 1\n"),

                "\"hunter2\"",
                "\"hunter2hunter2hunter2\"",
                "\n"),
            arguments(
                "a script block",
                List.of("script {\n    fn f() -> string { let a = @; a }\n}\n[a]\nsecret p: string = ${ f() "
                        + "}\n"),

                "\"hunter2\"",
                "\"hunter2hunter2hunter2\"",
                "\n"),
            arguments(
                "a warning of a successful load",
                List.of(
                "[a]\nsecret p: string = ${ let a = @; let u = 1; a }\n"),

                "\"hunter2\"",
                "\"hunter2hunter2hunter2\"",
                "\n"),
            arguments(
                "a call and a list",
                List.of(
                "[a]\nsecret p: string = ${ max(@, [@, \"b\"].len()) }\n"),

                "\"hunter2\"",
                "\"hunter2hunter2hunter2\"",
                "\n"),
            arguments(
                "an unknown modifier",
                List.of(
                "[a]\ngeheim p: string = ${ let a = @; a }\n"),

                "\"hunter2\"",
                "\"hunter2hunter2hunter2\"",
                "\n"),
            arguments(
                "a plain value",
                List.of(
                "[a]\nsecret p: string = @\nq: int = ${ 1 }\n"),

                "\"hunter2\"",
                "\"hunter2hunter2hunter2\"",
                "\n"),
            arguments(
                "an inactive branch of an included file",
                List.of(
                "#include \"b.xini\"\n[a]\nsecret p: string = \"q\"\n",
                "#ifdef NOPE\n[a]\noverride p = ${ let a = @; a }\n#endif\n"),

                "\"hunter2\"",
                "\"hunter2hunter2hunter2\"",
                "\n"),
            arguments(
                "a failure at run time",
                List.of(
                "[a]\nsecret p: int = ${ let a = @; a.len() / 0 }\n"),

                "\"hunter2\"",
                "\"hunter2hunter2hunter2\"",
                "\n"));
    }

    /**
     * Compares the broken files of one template.
     *
     * @param name what the template shows
     * @param files the root file and the files it includes
     * @param shortOne a literal
     * @param longOne a longer literal
     * @param lineEnd the line end
     */
    @ParameterizedTest(name = "{0}")
    @Timeout(value = 90, unit = TimeUnit.SECONDS)
    @MethodSource("cases")
    @DisplayName("the reports of a broken file do not depend on the length of a literal")
    void sameReports(@NotNull final String name, @NotNull final List<String> files, @NotNull final String shortOne,
                     @NotNull final String longOne, @NotNull final String lineEnd) {
        final int[] compared = new int[2];
        final List<String> differing = LengthFreeReports.differences(files, shortOne, longOne, lineEnd, compared);

        assertThat(differing.stream().limit(8)).as(
                "%s of %s broken files differ", differing.size(),
                compared[0])
                .isEmpty();
        assertThat(compared[0]).isGreaterThan(50);
        assertThat(compared[1]).isLessThanOrEqualTo(8);
    }
}
