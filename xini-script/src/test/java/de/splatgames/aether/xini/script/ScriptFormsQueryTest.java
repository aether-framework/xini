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

package de.splatgames.aether.xini.script;

import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests the forms, winners, texts and static readers that {@link XiniScriptQueries#SCRIPT_FORMS} lists.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptFormsQueryTest {

    /**
     * Header of a file that runs scripts.
     */
    private static final String ALLOW = "#xini 1\n#scripts allow\n";
    /**
     * Body with every shape of script and two values that are not scripts.
     */
    private static final String SHAPES = """
            #define MAX 64
            x = ${ 1 }
            d = 2
            s = ${MAX}
            fn f() -> int = 1
            mut fn m() { }
            check c = root.d > 0
            """;

    @Test
    @DisplayName("every computed value, function, mutating function and check is a form in text order")
    void listsShapes() {
        final ScriptForms forms = forms(ALLOW + SHAPES, ScriptMode.ALLOW);

        assertAll(
                () -> assertThat(forms.forms()).extracting(form -> form.definition().path().toString())
                        .containsExactly("x", "f", "m", "c"),
                () -> assertThat(forms.forms()).extracting(ScriptForms.Form::kind).containsExactly(
                        ScriptForms.Kind.COMPUTED, ScriptForms.Kind.FUNCTION, ScriptForms.Kind.MUT_FUNCTION,
                        ScriptForms.Kind.CHECK),
                () -> assertThat(forms.forms()).allMatch(ScriptForms.Form::runs),
                () -> assertThat(forms.winner(XiniPath.parse("d"))).isNull(),
                () -> assertThat(forms.winner(XiniPath.parse("s"))).isNull(),
                () -> assertThat(forms.winner(XiniPath.parse("absent"))).isNull(),
                () -> assertThat(forms.checks()).extracting(form -> form.definition().path().toString())
                        .containsExactly("c"));
    }

    @Test
    @DisplayName("a computed value keeps the text between its braces and a function the text from its keyword")
    void keepsTexts() {
        final ScriptForms forms = forms(ALLOW + SHAPES, ScriptMode.ALLOW);

        final ScriptText computed = text(forms, "x");
        final ScriptText function = text(forms, "f");
        final ScriptText mutating = text(forms, "m");
        final ScriptText check = text(forms, "c");
        assertAll(
                () -> assertThat(computed.source()).isEqualTo(" 1 "),
                () -> assertThat(computed.line()).isEqualTo(4),
                () -> assertThat(computed.column()).isEqualTo(7),
                () -> assertThat(function.source()).isEqualTo("fn f() -> int = 1"),
                () -> assertThat(function.line()).isEqualTo(7),
                () -> assertThat(function.column()).isEqualTo(1),
                () -> assertThat(mutating.source()).isEqualTo("mut fn m() { }"),
                () -> assertThat(check.source()).isEqualTo("check c = root.d > 0"));
    }

    @Test
    @DisplayName("a file that keeps scripts lists forms with text that do not run; a denying file keeps no text")
    void modes() {
        final ScriptForms text = forms("#xini 1\n#scripts text\n" + SHAPES, ScriptMode.ALLOW);
        final ScriptForms deny = forms("#xini 1\n#scripts deny\n" + SHAPES, ScriptMode.ALLOW);

        assertAll(
                () -> assertThat(text.forms()).hasSize(4).noneMatch(ScriptForms.Form::runs),
                () -> assertThat(text.checks()).isEmpty(),
                () -> assertThat(text(text, "f").source()).isEqualTo("fn f() -> int = 1"),
                () -> assertThat(deny.forms()).hasSize(4).noneMatch(ScriptForms.Form::runs)
                        .allMatch(form -> form.text() == null),
                () -> assertThat(Objects.requireNonNull(deny.winner(XiniPath.parse("c")), "c").kind())
                        .isEqualTo(ScriptForms.Kind.CHECK));
    }

    @Test
    @DisplayName("the static readers of a key are the forms and items that name it, not a lookup by name")
    void staticReaders() {
        final Map<String, String> files = new LinkedHashMap<>();
        files.put("root.xini", """
                #xini 1
                #include 'base.xini'
                #scripts allow
                script { fn g() -> int = root.a; }
                r = ${ root.a }
                q = ${ base::a }
                n = ${ 1 }
                l = ${ root.get("a") == None }
                [s]
                t = ${ self.a }
                a = 1
                """);
        files.put("base.xini", "#xini 1\n#module base\n#scripts allow\na = 1\n");
        final ScriptLoads.Load load = ScriptLoads.files(files, "root.xini");
        final ScriptForms forms = load.evaluator().get(XiniScriptQueries.SCRIPT_FORMS, load.key());

        assertAll(
                () -> assertThat(forms.staticReaders(XiniPath.parse("a"))).extracting(ScriptForms.Reader::name)
                        .containsExactlyInAnyOrder("r", "q", "g"),
                () -> assertThat(forms.staticReaders(XiniPath.parse("s.a"))).extracting(ScriptForms.Reader::name)
                        .containsExactly("s.t"),
                () -> assertThat(forms.staticReaders(XiniPath.parse("n"))).isEmpty());
    }

    @Test
    @DisplayName("a data definition that wins over a function leaves the path without a winning form")
    void dataWins() {
        final Map<String, String> files = new LinkedHashMap<>();
        files.put("root.xini", "#xini 1\n#include 'base.xini'\n#scripts allow\noverride f = 1\n");
        files.put("base.xini", "#xini 1\n#scripts allow\nfn f() -> int = 1\n");
        final ScriptLoads.Load load = ScriptLoads.files(files, "root.xini");
        final ScriptForms forms = load.evaluator().get(XiniScriptQueries.SCRIPT_FORMS, load.key());

        assertThat(forms.forms()).extracting(ScriptForms.Form::kind).containsExactly(ScriptForms.Kind.FUNCTION);
        assertThat(forms.winner(XiniPath.parse("f"))).isNull();
    }

    @Test
    @DisplayName("a reader is a form or an item, never both and never neither")
    void readerShape() {
        assertThatIllegalArgumentException().isThrownBy(() -> new ScriptForms.Reader(null, null));
    }

    /**
     * Loads one root file under a host ceiling and returns its forms.
     *
     * @param text the file text
     * @param ceiling the host ceiling
     * @return the forms of the load
     */
    @NotNull
    private static ScriptForms forms(@NotNull final String text, @NotNull final ScriptMode ceiling) {
        final ScriptLoads.Load load = ScriptLoads.load("root.xini", text, ScriptCeiling.of(ceiling));
        return load.evaluator().get(XiniScriptQueries.SCRIPT_FORMS, load.key());
    }

    /**
     * Returns the text of the winning form of a path.
     *
     * @param forms the forms
     * @param path the dotted path
     * @return the text
     */
    @NotNull
    private static ScriptText text(@NotNull final ScriptForms forms, @NotNull final String path) {
        final ScriptForms.Form form = Objects.requireNonNull(forms.winner(XiniPath.parse(path)), path);
        return Objects.requireNonNull(form.text(), "text");
    }
}
