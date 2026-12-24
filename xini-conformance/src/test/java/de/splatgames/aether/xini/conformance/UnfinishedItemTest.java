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

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that each unfinished item of a script gives one error where it is unfinished, and none elsewhere.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("unfinished items of a script")
final class UnfinishedItemTest {

    /**
     * Complete method that the cases cut short.
     */
    private static final String METHOD = "fn respawn_full(test : long) -> long { test }";

    /**
     * Last bracket of the script and the section behind it.
     */
    private static final String END = "    }\n}\n\n[game]";

    /**
     * Loads the file as it is.
     *
     * @throws IOException if a resource cannot be read
     */
    @Test
    @DisplayName("the complete file loads")
    void completeFile() throws IOException {
        assertThat(errors(read("difficulty.xini"))).isEmpty();
    }

    /**
     * Leaves out the body of a method, alone and together with other mistakes.
     *
     * @throws IOException if a resource cannot be read
     */
    @Test
    @DisplayName("a method without a body is marked behind its parameters")
    void methodWithoutBody() throws IOException {
        final String text = read("difficulty.xini").replace(METHOD, "fn respawn_full(test : long) ");

        assertThat(errors(text)).containsExactly(
                "error[XINI2100]: expected a block or `=`, found the end of the line (mem:/main.xini:34:36)");
        assertThat(errors(text.replace(END, "    }\n\n[game]"))).containsExactly(
                "error[XINI2001]: the script that starts here is not closed (mem:/main.xini:6:1)",
                "error[XINI2100]: expected a block or `=`, found the end of the line (mem:/main.xini:34:36)");
        assertThat(errors(text.replace("1hb;", "1hb"))).containsExactly(
                "error[XINI2100]: expected `;`, found the end of the line (mem:/main.xini:17:25)",
                "error[XINI2100]: expected a block or `=`, found the end of the line (mem:/main.xini:34:36)");
    }

    /**
     * Leaves out the closing bracket of a method.
     *
     * @throws IOException if a resource cannot be read
     */
    @Test
    @DisplayName("a method that only opens its body ends before the next one")
    void methodWithOpenBody() throws IOException {
        final String text = read("difficulty.xini").replace(METHOD, "fn respawn_full(test : long) {");

        assertThat(errors(text)).containsExactly(
                "error[XINI2100]: expected `}`, found the end of the line (mem:/main.xini:34:38)");
    }

    /**
     * Puts a function without a body behind thousands of damaged expressions, all in a branch that is left out.
     *
     * @throws IOException if a resource cannot be read
     */
    @Test
    @Timeout(60)
    @DisplayName("an error that counts is reported behind any number of warnings")
    void errorBehindManyWarnings() throws IOException {
        final String text = "#xini 1\n#scripts allow\n#if 1 == 2\n" + "v = ${ a\n  b c }\n".repeat(2_100)
                + "fn a() -> int\n#endif\nk = ${ 41 + 1 }\n";

        assertThat(errors(text)).singleElement().asString().startsWith("error[XINI2100]")
                .endsWith("(mem:/main.xini:4204:13)");
    }

    /**
     * Loads a text with scripts allowed, beside the file with its units.
     *
     * @param text whole file
     * @return rendered errors in report order
     * @throws IOException if a resource cannot be read
     */
    @NotNull
    private static List<String> errors(@NotNull final String text) throws IOException {
        final XiniLoadResult result = Xini.loader().scripts(ScriptPolicy.allow().build()).build()
                .tryLoad(XiniSource.memory(XiniMemoryFiles.create().put("main.xini", text)
                        .put("units.xini", read("units.xini")), "main.xini"));
        return result.diagnostics().stream().map(Object::toString).filter(line -> line.startsWith("error")).toList();
    }

    /**
     * Reads a resource of this test.
     *
     * @param name name of the file
     * @return its text
     * @throws IOException if the file is missing or cannot be read
     */
    @NotNull
    private static String read(@NotNull final String name) throws IOException {
        try (InputStream in = UnfinishedItemTest.class.getResourceAsStream("/brackets/" + name)) {
            if (in == null) {
                throw new IOException("missing resource " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }
}
