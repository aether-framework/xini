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

package de.splatgames.aether.xini.script.internal.item;

import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.script.CaretKey;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.check.CaretTypes;
import de.splatgames.aether.xini.script.internal.key.KeyLoads;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Asks at every token of some script files, with the rest of its line cut off, as while it is being typed.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(120)
class CaretSweepTest {

    /**
     * Cases of the conformance suite, chosen for the forms that they hold.
     */
    @NotNull private static final List<String> FILES = List.of("access/files/module-paths",
            "any/files/named-module", "evaluation/files/dynamic-read", "files/run-host", "host/files/echo-values",
            "items/files/capabilities-granted", "match/files/witnesses", "modes/files/forms-allow",
            "overrides/files/o8-fn-open-target-other-file", "quantity/types/files/nominal-import",
            "secrets/files/secret-host-call", "writes/files/invalidation-none-after-rollback");

    @Test
    @DisplayName("no caret at a cut line throws")
    void cutLines() throws IOException {
        int asked = 0;
        int answered = 0;
        for (final String name : FILES) {
            final Path file = Path.of("../xini-conformance/src/test/resources/conformance/script", name);
            final String text = Files.readString(file.resolve(Files.exists(file.resolve("input.xini"))
                    ? "input.xini" : "shop.xini"));
            for (final int caret : ends(text)) {
                int line = text.indexOf('\n', caret);
                line = line < 0 ? text.length() : line;
                final KeyLoads loads = KeyLoads.files("root.xini", text.substring(0, caret) + text.substring(line));
                final CaretKey key = new CaretKey(loads.file("root.xini"), caret);
                try {
                    final CaretTypes types = loads.load().evaluator().get(XiniScriptQueries.CARET_TYPES, key);
                    answered += types.equals(CaretTypes.NONE) ? 0 : 1;
                } catch (final RuntimeException failed) {
                    throw new AssertionError(name + " at " + caret + ":\n" + text.substring(0, caret), failed);
                }
                asked++;
            }
        }
        assertThat(answered).as("answers of %d carets", asked).isGreaterThan(200);
    }

    /**
     * Finds where the tokens of a file end.
     *
     * @param text text of the file
     * @return the offsets behind all tokens that are not blank
     */
    @NotNull
    private static List<Integer> ends(@NotNull final String text) {
        final KeyLoads loads = KeyLoads.files("root.xini", text);
        final List<Integer> ends = new ArrayList<>();
        for (final SyntaxToken token : loads.load().evaluator()
                .get(XiniScriptQueries.SCRIPT_SYNTAX, loads.file("root.xini")).tree().root().descendantTokens()) {
            if (!token.text().isBlank()) {
                ends.add(token.range().end());
            }
        }
        return ends;
    }
}
