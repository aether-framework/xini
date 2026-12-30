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

import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the model and the script check agree on the types that a file declares.
 *
 * <p>The model reads the names itself, because a key means the same where no script runs. Each row gives the script
 * blocks of a file and whether they declare a type {@code List}; the answer is compared with the items that the
 * script check collects and with the meaning of {@code List<int>} in both permission modes.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class TypeNamesAgreeTest {

    @ParameterizedTest
    @DisplayName("a declaration counts for the keys exactly when the script check accepts it")
    @CsvSource(delimiter = '|', value = {
            "true  | script { struct List { n: int } }",
            "true  | script { pub struct List { n: int } }",
            "true  | script { enum List { A } }",
            "true  | script { type List = int; }",
            "true  | [s]~script { struct List { n: int } }",
            "true  | script { struct Own { n: int } }~script { struct List { n: int } }",
            "true  | script { struct List { n: int } enum List { A } }",
            "true  | script { struct List { n: nowhere } }",
            "true  | #if false~#else~script { struct List { n: int } }~#endif",
            "false | #if false~script { struct List { n: int } }~#endif",
            "false | script { fn List() -> int = 1; }",
            "false | script { const List: int = 1; }",
            "false | script { struct Own { n: int } }",
            "false | script { }",
            "false | # script { struct List { n: int } }"})
    void declarationsAgree(final boolean declared, @NotNull final String blocks) {
        final String rest = blocks.replace('~', '\n') + "\n[t]\na: List<int> = [1]\n";
        final ScriptLoad load = ScriptLoad.single("#xini 1.1\n#scripts allow\n" + rest);
        final FileKey file = new FileKey(load.key(), load.graph().documents().getFirst().image().resource());

        assertThat(load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file)
                .find("List", XiniNamespace.TYPE) != null).as("script check").isEqualTo(declared);
        assertThat(refusesArguments(load)).as("allow").isEqualTo(declared);
        assertThat(refusesArguments(ScriptLoad.single("#xini 1.1\n#scripts deny\n" + rest)))
                .as("deny").isEqualTo(declared);
    }

    /**
     * Returns whether {@code List<int>} means a type that takes no arguments.
     *
     * @param load completed load
     * @return whether the arguments were refused
     */
    private static boolean refusesArguments(@NotNull final ScriptLoad load) {
        return load.diagnostics().stream().anyMatch(found -> found.code().id().equals("XINI1101"));
    }
}
