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
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies how script code names quantity types: its own, imported ones and qualified ones, under nominal identity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeCheckerQuantityNamesTest {
    /**
     * A public quantity type that is structurally equal to {@code Ticks} of the root files below.
     */
    private static final String BASE = "#xini 1\n#module app.base\npub unit Ticks: long { t = 1 }\n";
    /**
     * A file whose scripts are denied, with a public and a private quantity type.
     */
    private static final String LOW = "#xini 1\n#module app.low\n#scripts deny\n"
            + "pub unit Lives: int { life = 1 }\nunit Secret { sct = 1 }\n";
    /**
     * A file whose scripts are text, with a public quantity type.
     */
    private static final String TEXT = "#xini 1\n#module app.txt\n#scripts text\npub unit Px: u16 { px = 1 }\n";
    /**
     * Header of the root files, which include every declaring file.
     */
    private static final String ROOT = "#xini 1\n#module app.main\n#scripts allow\n#include 'base.xini'\n"
            + "#include 'low.xini'\n#include 'txt.xini'\n";

    /**
     * Checks function {@code f} of a root file next to the declaring files.
     *
     * @param root text of the root file after its header
     * @return the outcome
     */
    @NotNull
    private static CheckSupport.Outcome check(@NotNull final String root) {
        return CheckSupport.run(files(root), "root.xini", "f");
    }

    /**
     * Checks function {@code f} of a root file and describes what the checker reported, notes included.
     *
     * @param root text of the root file after its header
     * @return code, message, primary text and notes of every error
     */
    @NotNull
    private static List<String> checked(@NotNull final String root) {
        final CheckSupport.Prepared prepared = CheckSupport.prepare(files(root), "root.xini", "f",
                Budget.builder().build());
        CheckSupport.check(prepared);
        return prepared.diagnostics().snapshot().all().stream().filter(found -> found.severity() == Severity.ERROR)
                .map(found -> line(found, ROOT + root)).toList();
    }

    /**
     * Returns the files of a load.
     *
     * @param root text of the root file after its header
     * @return file names and texts
     */
    @NotNull
    private static Map<String, String> files(@NotNull final String root) {
        return Map.of("root.xini", ROOT + root, "base.xini", BASE, "low.xini", LOW, "txt.xini", TEXT);
    }

    /**
     * Describes the script diagnostics a query of the load accumulated, one per line.
     *
     * @param root text of the root file after its header
     * @param query the query, keyed by the load
     * @return code, message and notes of every diagnostic of a script code
     */
    @NotNull
    private static List<String> reported(@NotNull final String root, @NotNull final QueryDef<?, ?> query) {
        final ScriptLoads.Load load = ScriptLoads.files(files(root), "root.xini");
        final List<Diagnostic> diagnostics;
        if (query == XiniScriptQueries.SCRIPT_ITEMS) {
            final FileKey file = new FileKey(load.key(), load.key().root());
            load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file);
            diagnostics = load.evaluator().accumulated(XiniScriptQueries.SCRIPT_ITEMS, file, Accumulator.DIAGNOSTICS);
        } else {
            load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key());
            diagnostics = load.evaluator().accumulated(XiniScriptQueries.TYPE_TABLE, load.key(),
                    Accumulator.DIAGNOSTICS);
        }
        final String text = ROOT + root;
        return diagnostics.stream().filter(found -> found.code() != null && found.code().id().startsWith("XINI22"))
                .map(found -> line(found, text)).toList();
    }

    /**
     * Describes one diagnostic in one line.
     *
     * @param diagnostic the diagnostic
     * @param text the root file's text, which the labels point into
     * @return code, message, notes and labelled text
     */
    @NotNull
    private static String line(@NotNull final Diagnostic diagnostic, @NotNull final String text) {
        final StringBuilder line = new StringBuilder(Objects.requireNonNull(diagnostic.code(), "code").id())
                .append(' ').append(diagnostic.message().toPlainString())
                .append(" @ ").append(text, diagnostic.anchorSpan().start(), diagnostic.anchorSpan().end());
        diagnostic.notes().forEach(note -> line.append(" | ").append(note.message().toPlainString()));
        for (final Label label : diagnostic.labels()) {
            if (label.message() != null && !label.span().equals(diagnostic.anchorSpan())) {
                line.append(" | ").append(Objects.requireNonNull(label.message()).toPlainString()).append(" @ ")
                        .append(text, label.span().start(), label.span().end());
            }
        }
        return line.toString();
    }

    @Test
    @DisplayName("own-type-positions: an own quantity type is a type in every type position")
    void ownTypePositions() {
        final CheckSupport.Outcome outcome = check("""
                unit Ticks: long { t = 1 }
                script {
                  struct S { t: Ticks }
                  enum E { A(Ticks) }
                  type TA = Ticks;
                  fn f(p: Ticks, s: S, q: TA) -> Ticks {
                    let a: Ticks = p;
                    let l: List<Ticks> = [p];
                    let m: Map<string, Ticks> = ["k": p];
                    let o: Ticks? = Some(p);
                    let r = "1t".parse<Ticks>();
                    let w = s.t;
                    let v = E::A(q);
                    q
                  }
                }
                """);

        assertAll(
                () -> assertThat(outcome.errors()).isEmpty(),
                () -> assertThat(List.of(0, 1, 2, 3, 4, 5, 6)).extracting(index ->
                        CheckSupport.letValue(outcome, index).type().name()).containsExactly("Ticks", "List<Ticks>",
                        "Map<string, Ticks>", "Ticks?", "Result<Ticks, string>", "Ticks", "E"),
                () -> assertThat(CheckSupport.letValue(outcome, 0).type().origin())
                        .isEqualTo(ResourceId.parse("mem:/root.xini")),
                () -> assertThat(CheckSupport.tail(outcome).type().origin())
                        .isEqualTo(ResourceId.parse("mem:/root.xini")));
    }

    @Test
    @DisplayName("use-allow, use-deny, use-text, use-renamed, qualified-no-use: imported and qualified types")
    void importedAndQualified() {
        final CheckSupport.Outcome outcome = check("""
                script {
                  use app.base::Ticks;
                  use app.low::Lives as L;
                  use app.txt::Px;
                  fn f(t: Ticks, l: L, p: Px) -> int {
                    let a: app.base::Ticks = t;
                    let b: app.low::Lives = l;
                    let c: app.txt::Px = p;
                    0
                  }
                }
                """);

        assertAll(
                () -> assertThat(outcome.errors()).isEmpty(),
                () -> assertThat(CheckSupport.letValue(outcome, 0).type().origin())
                        .isEqualTo(ResourceId.parse("mem:/base.xini")),
                () -> assertThat(CheckSupport.letValue(outcome, 1).type().origin())
                        .isEqualTo(ResourceId.parse("mem:/low.xini")),
                () -> assertThat(CheckSupport.letValue(outcome, 2).type().origin())
                        .isEqualTo(ResourceId.parse("mem:/txt.xini")));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("private-qualified, module-not-visible: qualified quantity types that cannot be named")
    @CsvSource(delimiter = '~', textBlock = """
            private-qualified     ~ app.low::Secret  ~ XINI2204 `Secret` is private to `app.low` @ app.low::Secret?
            no-quantity-no-script ~ app.low::Nothing ~ XINI2204 `Nothing` is private to `app.low` @ app.low::Nothing? \
            | scripts are not enabled in `app.low`
            module-not-visible    ~ app.gone::Ticks  ~ XINI2513 cannot find a module named `app.gone` \
            @ app.gone::Ticks? | a module name comes from the `#module` line of an included file
            """)
    void qualifiedMistakes(@NotNull final String id, @NotNull final String type, @NotNull final String expected) {
        assertThat(checked("script { fn f() -> int { let x: " + type + "? = None; 0 } }\n"))
                .containsExactly(expected);
    }

    @Test
    @DisplayName("nominal-import: two quantity types of one shape and one name are two types")
    void nominalImport() {
        final CheckSupport.Outcome outcome = check("""
                unit Ticks: long { t = 1 }
                script {
                  use app.base::Ticks as BT;
                  fn f(a: BT) -> int {
                    let b: Ticks = a;
                    0
                  }
                }
                """);

        assertAll(
                () -> assertThat(outcome.errors()).containsExactly("XINI2301"),
                () -> assertThat(outcome.first("XINI2301").message())
                        .isEqualTo("expected `Ticks`, but this is `Ticks`"));
    }

    @Test
    @DisplayName("nominal-import: the mismatch names the files that declare the two types")
    void nominalNote() {
        assertThat(checked("""
                unit Ticks: long { t = 1 }
                script {
                  use app.base::Ticks as BT;
                  fn f(a: BT) -> int {
                    let b: Ticks = a;
                    0
                  }
                }
                """)).containsExactly("XINI2301 expected `Ticks`, but this is `Ticks` @ a"
                + " | the expected `Ticks` is declared in `root.xini`, the found `Ticks` in `base.xini`");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("clash-struct, clash-fn-allowed: a unit declaration and a type item of one name clash")
    @CsvSource(delimiter = '|', textBlock = """
            struct Ticks {}           | XINI2203 `Ticks` is defined more than once @ Ticks
            enum Ticks { A }          | XINI2203 `Ticks` is defined more than once @ Ticks
            type Ticks = int;         | XINI2203 `Ticks` is defined more than once @ Ticks
            fn Ticks() -> int = 1;    | @@
            const Ticks: int = 1;     | @@
            """)
    void clashes(@NotNull final String item, @NotNull final String expected) {
        final List<String> found = reported("unit Ticks: long { t = 1 }\nscript { " + item + " }\n",
                XiniScriptQueries.SCRIPT_ITEMS);

        if (expected.equals("@@")) {
            assertThat(found).isEmpty();
        } else {
            assertThat(found).containsExactly(expected + " | the unit declaration of `Ticks` is here @ Ticks");
        }
    }

    @Test
    @DisplayName("clash-struct: a poisoned unit declaration clashes too, and the quantity type wins")
    void poisonedClash() {
        final List<String> found = reported("unit Ticks { }\nscript { struct Ticks {} fn f(t: Ticks) -> int = 0; }\n",
                XiniScriptQueries.SCRIPT_ITEMS);

        assertThat(found).extracting(line -> line.substring(0, 8)).containsExactly("XINI2203");
    }

    @Test
    @DisplayName("pub-signature-private: a public signature that names a private quantity type")
    void publicSignature() {
        assertThat(reported("unit Lives { life = 1 }\nscript { pub fn f() -> Lives = f(); }\n",
                XiniScriptQueries.TYPE_TABLE)).containsExactly("XINI2204 `Lives` is private to `app.main` @ Lives"
                + " | a `pub` signature needs `pub` types; add `pub` to `Lives`");
    }

    @Test
    @DisplayName("impl-quantity: a quantity type has no impl block")
    void implQuantity() {
        assertThat(reported("unit Ticks { t = 1 }\nscript { impl Ticks { } }\n", XiniScriptQueries.TYPE_TABLE))
                .containsExactly("XINI2208 expected a struct or enum of this module, found quantity type `Ticks`"
                        + " @ Ticks");
    }

    @Test
    @DisplayName("use-renamed-annotation: a key annotation never resolves an imported name")
    void keyAnnotationIsData() {
        final ScriptLoads.Load load = ScriptLoads.files(files("""
                script { use app.base::Ticks as GT; }
                wait: GT = ${ 30sec }
                """), "root.xini");
        load.evaluator().get(XiniModelQueries.MODEL_CHECK, load.key());
        final List<String> codes = load.evaluator().accumulated(XiniModelQueries.MODEL_CHECK, load.key(),
                Accumulator.DIAGNOSTICS).stream().filter(found -> found.code() != null)
                .map(found -> found.code().id()).toList();

        assertThat(codes).contains("XINI1100");
    }
}
