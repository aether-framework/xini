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

package de.splatgames.aether.xini.script.check;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Verifies how quantity types are named, imported and told apart when two of them spell alike.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QuantityNamingTest {
    /**
     * A module with public quantity types.
     */
    private static final String BASE = "#xini 1\n#module app.base\npub unit Ticks: long { t = 1, sec = 20t }\n"
            + "pub unit Beats: i16 { beat = 1 }\n";
    /**
     * Header of the root file.
     */
    private static final String HEAD = "#xini 1\n#module app.main\n#scripts allow\n#include 'base.xini'\n";

    /**
     * Checks function {@code f} of a root file.
     *
     * @param declarations the declarations between the header and the script block
     * @param script the script block
     * @return the described errors, notes of every kind included
     */
    @NotNull
    private static List<String> described(@NotNull final String declarations, @NotNull final String script) {
        final String text = HEAD + declarations + script;
        final CheckSupport.Prepared prepared = CheckSupport.prepare(Map.of("root.xini", text, "base.xini", BASE),
                "root.xini", "f", Budget.builder().build());
        TypeChecker.create(prepared.environment()).checkFunction(prepared.item(), prepared.declaration());
        return prepared.diagnostics().snapshot().all().stream().filter(found -> found.severity() != Severity.WARNING)
                .map(found -> line(found, text)).toList();
    }

    /**
     * Describes one diagnostic in one line with all its notes.
     *
     * @param diagnostic the diagnostic
     * @param text the text of the root file
     * @return code, message, anchored text and notes
     */
    @NotNull
    private static String line(@NotNull final Diagnostic diagnostic, @NotNull final String text) {
        final StringBuilder line = new StringBuilder(diagnostic.code() == null ? "BUG"
                : Objects.requireNonNull(diagnostic.code()).id())
                .append(' ').append(diagnostic.message().toPlainString())
                .append(" @ ").append(text, diagnostic.anchorSpan().start(), diagnostic.anchorSpan().end());
        diagnostic.notes().forEach(note -> line.append(note.kind() == NoteKind.HELP ? " | help: " : " | note: ")
                .append(note.message().toPlainString()));
        return line.toString();
    }

    /**
     * Wraps a body into a function {@code f}.
     *
     * @param uses the {@code use} lines
     * @param body the statements and tail
     * @return the script block
     */
    @NotNull
    private static String script(@NotNull final String uses, @NotNull final String body) {
        return "script {\n" + uses + "\nfn f() -> int {\n" + body + "\n}\n}\n";
    }

    @Test
    @DisplayName("ctor-alias: an imported name and an alias of a quantity type construct its units")
    void importedConstructor() {
        final List<String> found = described("", script("use app.base::Ticks;\nuse app.base::Beats as BT;",
                "let a: Ticks = Ticks::sec(2);\nlet b: BT = BT::beat(1);\nlet c = BT::sec(1);\n0"));

        assertThat(found).containsExactly("XINI2211 no unit `sec` in `Beats` @ sec");
    }

    @Test
    @DisplayName("two-files: an operator on two types of one name names both declaring files")
    void mixNamesFiles() {
        final List<String> found = described("unit Ticks: long { t = 1 }\n", script("use app.base::Ticks as BT;",
                "let a: Ticks = 40t;\nlet bt: BT = 5t;\nlet d = a + bt;\nlet c = a == bt;\n0"));

        assertThat(found).hasSize(2).allSatisfy(each -> assertThat(each).contains("note: ").contains("root.xini")
                .contains("base.xini"));
    }

    @Test
    @DisplayName("ambiguous-unit: two types of one name name their files and a spelling that resolves")
    void ambiguousSameName() {
        final List<String> found = described("unit Ticks: long { t = 1, sec = 20t }\n",
                script("use app.base::Ticks as BT;", "let a = 3sec;\n0"));

        assertThat(found).hasSize(1).first().asString().startsWith("XINI2212").contains("root.xini")
                .contains("base.xini").contains("`Ticks::sec(...)`, `BT::sec(...)` or annotate");
    }

    @Test
    @DisplayName("ambiguous-unit: an import without rename beside an own type of that name")
    void importCollides() {
        final List<String> found = described("unit Ticks: long { t = 1, sec = 20t }\n",
                script("use app.base::Ticks;", "let a = 3sec;\n0"));

        assertThat(found).isEmpty();
    }

    @Test
    @DisplayName("literal-expected: a literal under an optional expected type is typed by the inner type")
    void optionalExpected() {
        final CheckSupport.Outcome outcome = CheckSupport.run(Map.of("root.xini", HEAD
                + "unit Frames: long { fr = 1, sec = 24fr }\nunit Ticks: long { t = 1, sec = 20t }\n"
                + script("use app.base::Beats;", "let p: Ticks? = 5sec;\nlet q: Frames? = Some(5sec);\n0"),
                "base.xini", BASE), "root.xini", "f");

        assertThat(outcome.errors()).containsExactly("XINI2301");
    }

    @Test
    @DisplayName("literal-unknown-mixed: the headline says that no quantity type declares both units")
    void mixedWording() {
        final List<String> found = described("unit Px: u16 { px = 1 }\nunit Ticks: long { t = 1, minute = 60t }\n",
                script("", "let a = 1minute5px;\n0"));

        assertThat(found).hasSize(1).first().asString().startsWith("XINI2211 no quantity type that declares "
                + "both `minute` and `px` in scope");
    }

    @Test
    @DisplayName("literal-expected: the expected type reaches every operand of a chain")
    void chain() {
        final List<String> found = described("unit Ticks: long { t = 1, sec = 20t }\n"
                        + "unit Frames: long { fr = 1, sec = 24fr }\n",
                script("", "let x: Ticks = 3sec + 3sec + 3sec;\nlet y: Frames = 3sec - 1sec * 2 + 1sec;\n0"));

        assertThat(found).isEmpty();
    }

    @Test
    @DisplayName("quantitiesInScope: the list is computed once for every key of a file with many imports")
    void sharedList() {
        final StringBuilder base = new StringBuilder("#xini 1\n#module app.base\n");
        final StringBuilder uses = new StringBuilder();
        for (int index = 0; index < 300; index++) {
            final String name = "Kind" + (char) ('a' + index / 26) + (char) ('a' + index % 26);
            base.append("pub unit ").append(name).append(": long { u").append(name).append(" = 1 }\n");
            uses.append("use app.base::").append(name).append(";\n");
        }
        final CheckSupport.Prepared prepared = CheckSupport.prepare(Map.of("root.xini", HEAD
                + script(uses.toString(), "0"), "base.xini", base.toString()), "root.xini", "f",
                Budget.builder().build());
        final List<CheckType> first = prepared.environment().quantitiesInScope();

        final long perKeySmall = perKey(prepared.environment(), 1_250);
        final long perKeyLarge = perKey(prepared.environment(), 10_000);

        assertAll(() -> assertThat(first).hasSize(300),
                () -> assertThat(prepared.environment().masked().quantitiesInScope()).isSameAs(first),
                () -> assertThat(prepared.environment().withConfiguration(ConfigurationFacts.NONE)
                        .quantitiesInScope()).isSameAs(first),
                () -> assertThat(perKeyLarge).isLessThanOrEqualTo(Math.max(perKeySmall, 200L) * 4));
    }

    /**
     * Measures what asking for the quantity types costs per key of a file.
     *
     * @param environment the environment of the file
     * @param keys the number of keys
     * @return nanoseconds per key
     */
    private static long perKey(@NotNull final CheckEnvironment environment, final int keys) {
        final long start = System.nanoTime();
        assertTimeoutPreemptively(Duration.ofSeconds(60), () -> {
            for (int index = 0; index < keys; index++) {
                environment.withConfiguration(ConfigurationFacts.NONE).quantitiesInScope();
            }
        });
        return (System.nanoTime() - start) / keys;
    }

    @Test
    @DisplayName("import: a unit and a type written in decomposed form are found by the imported name")
    void decomposedImport() {
        final String name = "Cafe\u0301";
        final String unit = "pe\u0301ta";
        final CheckSupport.Outcome outcome = CheckSupport.run(Map.of("root.xini", HEAD
                + script("use app.base::" + name + ";", "let a: " + name + " = 5" + unit + ";\nlet b = 2" + unit
                + ";\n0"), "base.xini", BASE + "pub unit " + name + ": long { " + unit + " = 1 }\n"),
                "root.xini", "f");

        assertThat(outcome.errors()).isEmpty();
    }
}
