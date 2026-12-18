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

package de.splatgames.aether.xini.script.internal.key;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.IntBinaryOperator;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes the scripts of a load with generated keys and paths.
 *
 * <p>The oracles: nothing throws, no report is an internal bug, a path error in a well-formed script has no second
 * report about an unknown type behind it, and the order of the questions changes neither the types nor the reports.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public class ConfigurationFuzzTest {
    private static final List<String> SEGMENTS = List.of("a", "b", "c", "get", "\"a\"", "\"x.y\"", "gone");
    private static final List<String> ANCHORS = List.of("self", "super", "root", "base", "base::root", "self.super");
    private static final List<String> VALUES = List.of("1", "\"t\"", "[1, 2]", "true", "1.5", "text", "");
    private static final List<String> TYPES = List.of("", ": int", ": string", ": List<int?>", ": int?", ": Value");
    private static final List<String> FORMS = List.of("%s", "%s + 1", "{ let s = %s; s }", "\"a\\{%s}\"", "%s.len()",
            "%s.get(\"a\")", "%s(1)", "match %s { 1 => 2, _ => 3 }", "g(%s)", "[%s].map(|v| v)", "(%s).a",
            "match root.get(\"a\") { Some(Value::Int(v)) => v, _ => %s }", "if %s { 1 } else { 2 }");

    /**
     * Writes a path.
     *
     * @param pick chooses a number between two others, both included
     * @return the path
     */
    @NotNull
    private static String path(@NotNull final IntBinaryOperator pick) {
        final StringBuilder text = new StringBuilder(ANCHORS.get(pick.applyAsInt(0, ANCHORS.size() - 1)));
        final int length = pick.applyAsInt(0, 3);
        for (int index = 0; index < length; index++) {
            text.append(index == 0 && text.toString().equals("base") ? "::" : ".")
                    .append(SEGMENTS.get(pick.applyAsInt(0, SEGMENTS.size() - 1)));
        }
        return text.toString();
    }

    /**
     * Writes the sections of a file.
     *
     * @param pick chooses a number between two others, both included
     * @return the text below the header
     */
    @NotNull
    public static String body(@NotNull final IntBinaryOperator pick) {
        final StringBuilder text = new StringBuilder();
        final int lines = pick.applyAsInt(1, 8);
        for (int index = 0; index < lines; index++) {
            final String name = SEGMENTS.get(pick.applyAsInt(0, 4));
            final String script = FORMS.get(pick.applyAsInt(0, FORMS.size() - 1)).replace("%s", path(pick));
            switch (pick.applyAsInt(0, 6)) {
                case 0 -> text.append("[").append(name).append("]\n");
                case 1 -> text.append(name).append(" = ").append(VALUES.get(pick.applyAsInt(0, VALUES.size() - 1)))
                        .append('\n');
                case 2 -> text.append("fn ").append(name.replace("\"", "")).append("(p: int) -> int = ")
                        .append(script).append('\n');
                case 3 -> text.append("check ").append(name.replace("\"", "")).append(" = ").append(script)
                        .append('\n');
                case 4 -> text.append("mut fn ").append(name.replace("\"", "")).append("() { ").append(path(pick))
                        .append(pick.applyAsInt(0, 1) == 0 ? " = " : " += ").append(script).append("; }\n");
                default -> text.append(pick.applyAsInt(0, 5) == 0 ? "local secret " : "").append(name)
                        .append(TYPES.get(pick.applyAsInt(0, TYPES.size() - 1))).append(" = ${ ").append(script)
                        .append(" }\n");
            }
        }
        return text.toString();
    }

    /**
     * Checks one generated load.
     *
     * @param pick chooses a number between two others, both included
     */
    private static void checkGenerated(@NotNull final IntBinaryOperator pick) {
        final String root = "#xini 1\n#include 'base.xini'\n#scripts allow\nscript {\n const K: int = "
                + (pick.applyAsInt(0, 5) == 0 ? path(pick) : "1") + ";\n fn g(p: int) -> int = "
                + (pick.applyAsInt(0, 2) == 0 ? path(pick) : "p + K") + ";\n}\n" + body(pick);
        final String base = "#xini 1\n#module base\n#scripts allow\n" + body(pick);
        final KeyLoads graphFirst = KeyLoads.files("root.xini", root, "base.xini", base);
        final KeyLoads keysFirst = KeyLoads.files("root.xini", root, "base.xini", base);
        final List<String> problems = graphFirst.problems();
        final List<KeyDefinition> definitions = new ArrayList<>();
        for (final KeyTable.FileKeys file : keysFirst.table().files()) {
            for (final KeyTable.Item item : file.items()) {
                definitions.add(new KeyDefinition(new FileKey(keysFirst.load().key(), file.file()), item.path()));
            }
        }
        for (final KeyDefinition definition : definitions.reversed()) {
            assertThat(keysFirst.load().evaluator().get(XiniScriptQueries.KEY_FACTS, definition)).as(root + base)
                    .isEqualTo(graphFirst.load().evaluator().get(XiniScriptQueries.KEY_FACTS, definition));
        }

        assertThat(keysFirst.problems()).as(root + base).isEqualTo(problems);
        assertThat(graphFirst.reportedBug()).as(root + base).isFalse();
        if (problems.stream().anyMatch(line -> line.startsWith("XINI250"))
                && problems.stream().noneMatch(line -> line.startsWith("XINI21"))) {
            assertThat(problems).as(root + base).noneMatch(line -> line.startsWith("XINI2304"));
        }
    }

    @Test
    @Timeout(120)
    @DisplayName("2,000 generated loads keep the oracles")
    void seeded() {
        final Random random = new Random(20_261_214L);
        for (int index = 0; index < 2_000; index++) {
            checkGenerated((low, high) -> random.nextInt(low, high + 1));
        }
    }

    @FuzzTest(maxDuration = "10s")
    void checksGeneratedLoads(@NotNull final FuzzedDataProvider data) {
        checkGenerated(data::consumeInt);
    }
}
