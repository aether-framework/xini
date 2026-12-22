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

package de.splatgames.aether.xini;

import de.splatgames.aether.xini.exception.XiniExportException;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.store.export.XiniExport;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that a flattened export with computed keys as source either loads again to the same values or is refused.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class SourceExportItemsTest {

    /**
     * Header of every fixture.
     */
    private static final String HEAD = "#xini 1\n#scripts allow\n";

    /**
     * Exports the computed keys as source.
     */
    private static final XiniExport SOURCE = XiniExport.flatXini().withComputed(XiniExport.Computed.SOURCE);

    /**
     * Loads a root file with an optional included file.
     *
     * @param root root file text
     * @param files the included files by name
     * @return loaded configuration
     */
    @NotNull
    private static XiniConfig load(@NotNull final String root, @NotNull final Map<String, String> files) {
        return Xini.loader().scripts(ScriptMode.ALLOW).files(XiniMemoryFiles.of(files))
                .load(XiniSource.text("root.xini", root));
    }

    @Test
    @DisplayName("keys with built-in calls, other keys and an included file load again to the same values")
    void roundTripsKeysThatNameNoItem() {
        final XiniConfig config = load(HEAD + "#include 'base.xini'\n[app]\na: int = 2\n"
                        + "b: int = ${ self.a * 3 }\nc: string = ${ \"x\" + \"y\" }\nd: int = ${ root.base.n + 1 }\n",
                Map.of("base.xini", HEAD + "[base]\nn: int = ${ 20 + 1 }\n"));

        final String text = config.snapshot().export(SOURCE);
        final XiniConfig again = Xini.loader().scripts(ScriptMode.ALLOW).load(XiniSource.text("flat.xini", text));

        assertAll(
                () -> assertThat(again.getInt("app.a")).isEqualTo(2),
                () -> assertThat(again.getInt("app.b")).isEqualTo(config.getInt("app.b")).isEqualTo(6),
                () -> assertThat(again.getString("app.c")).isEqualTo(config.getString("app.c")),
                () -> assertThat(again.getInt("app.d")).isEqualTo(config.getInt("app.d")).isEqualTo(22),
                () -> assertThat(again.getInt("base.n")).isEqualTo(21));
    }

    @Test
    @DisplayName("beside an own clamp the path to the one of the library is written, an own name and an alias are not")
    void writesTheLibraryPathOnly() {
        final String head = "#xini 1.1\n#scripts allow\nscript {\n  use xini.prelude::max as larger;\n"
                + "  fn clamp(n: int) -> int = n;\n}\n";
        final XiniConfig path = load(head + "k: int = ${ xini.prelude::clamp(12, 1, 8) }\n", Map.of());
        final XiniConfig own = load(head + "k: int = ${ clamp(12) }\n", Map.of());
        final XiniConfig alias = load(head + "k: int = ${ larger(12, 1) }\n", Map.of());

        final String text = path.snapshot().export(SOURCE);
        final XiniConfig again = Xini.loader().scripts(ScriptMode.ALLOW).load(XiniSource.text("flat.xini", text));

        assertAll(
                () -> assertThat(text).startsWith("#xini 1.1\n").contains("${ xini.prelude::clamp(12, 1, 8) }"),
                () -> assertThat(again.getInt("k")).isEqualTo(8),
                () -> assertThat(catchThrowableOfType(XiniExportException.class,
                        () -> own.snapshot().export(SOURCE)).render()).contains("XINI4106")
                        .contains("function `clamp`"),
                () -> assertThat(catchThrowableOfType(XiniExportException.class,
                        () -> alias.snapshot().export(SOURCE)).render()).contains("XINI4106")
                        .contains("alias `larger`"));
    }

    @Test
    @DisplayName("a key that calls a function, directly or through another one, is refused with XINI4106")
    void refusesAKeyThatCallsAFunction() {
        final String items = "script {\n  fn double(x: int) -> int = x * 2;\n"
                + "  fn quad(x: int) -> int = double(double(x));\n}\n";
        final XiniConfig direct = load(HEAD + items + "[app]\nk: int = ${ double(2) }\n", Map.of());
        final XiniConfig through = load(HEAD + items + "[app]\nk: int = ${ quad(2) }\n", Map.of());

        final XiniExportException first = catchThrowableOfType(XiniExportException.class,
                () -> direct.snapshot().export(SOURCE));
        final XiniExportException second = catchThrowableOfType(XiniExportException.class,
                () -> through.snapshot().export(SOURCE));

        assertAll(
                () -> assertThat(first.code()).isEqualTo("XINI4106"),
                () -> assertThat(first.render()).contains("`app.k`").contains("function `double`")
                        .contains("Computed.EVALUATE"),
                () -> assertThat(second.code()).isEqualTo("XINI4106"),
                () -> assertThat(second.render()).contains("function `quad`"),
                () -> assertThat(direct.snapshot().export(XiniExport.flatXini())).contains("k: int = 4"));
    }

    @Test
    @DisplayName("a key that names a constant, an enumeration or a structure is refused, and so is one in an include")
    void refusesConstantsTypesAndIncludedItems() {
        final XiniConfig constant = load(HEAD + "script {\n  const A: int = 2;\n}\nk: int = ${ A + 1 }\n", Map.of());
        final XiniConfig variant = load(HEAD + "script {\n  enum Mode { Fast, Slow }\n}\n"
                + "k: int = ${ match Mode::Fast { Mode::Fast => 1, Mode::Slow => 2 } }\n", Map.of());
        final XiniConfig included = load(HEAD + "#include 'lib.xini'\nk: int = ${ 1 }\n",
                Map.of("lib.xini", HEAD + "script {\n  const A: int = 2;\n}\nj: int = ${ A }\n"));

        assertAll(
                () -> assertThat(catchThrowableOfType(XiniExportException.class,
                        () -> constant.snapshot().export(SOURCE)).render()).contains("XINI4106")
                        .contains("constant `A`"),
                () -> assertThat(catchThrowableOfType(XiniExportException.class,
                        () -> variant.snapshot().export(SOURCE)).render()).contains("XINI4106")
                        .contains("enum `Mode`"),
                () -> assertThat(catchThrowableOfType(XiniExportException.class,
                        () -> included.snapshot().export(SOURCE)).render()).contains("`j`")
                        .contains("constant `A`"));
    }

    @Test
    @DisplayName("a script that reads xini.minor is refused when the written header tells another minor")
    void refusesMinorThatTheHeaderChanges() {
        final String script = "a: int = ${ if xini.minor == 1 { 1 } else { 0 } }\n";
        final XiniConfig older = load(HEAD + "#include 'j.xini'\n" + script,
                Map.of("j.xini", "#xini 1.1\n#scripts allow\n#module j\nj = ${ [1].to_string() }\n"));
        final XiniConfig same = load("#xini 1.1\n#scripts allow\n#include 'j.xini'\n" + script,
                Map.of("j.xini", "#xini 1.1\n#scripts allow\n#module j\nj = ${ [1].to_string() }\n"));

        assertAll(
                () -> assertThat(older.getInt("a")).isZero(),
                () -> assertThat(refusal(older)).contains("`a`").contains("xini.minor"),
                () -> assertThat(Xini.loader().scripts(ScriptMode.ALLOW)
                        .load(XiniSource.text("flat.xini", same.snapshot().export(SOURCE))).getInt("a"))
                        .isEqualTo(1));
    }

    /**
     * Exports as source and returns the refusal.
     *
     * @param config the configuration
     * @return the rendered refusal
     */
    @NotNull
    private static String refusal(@NotNull final XiniConfig config) {
        final XiniExportException refused = catchThrowableOfType(XiniExportException.class,
                () -> config.snapshot().export(SOURCE));
        assertThat(refused).as("the export is refused").isNotNull();
        assertThat(refused.code()).isEqualTo("XINI4106");
        return refused.render();
    }

    @Test
    @DisplayName("a type that only an annotation names refuses the key")
    void refusesATypeNamedOnlyInAnAnnotation() {
        final String items = "script {\n  struct P { a: int }\n}\n";
        final XiniConfig let = load(HEAD + items + "k: int = ${ let xs: P? = None; 1 }\n", Map.of());
        final XiniConfig closure = load(HEAD + items + "k: int = ${ (|p: P| 1)(P { a: 1 }) }\n", Map.of());

        assertAll(
                () -> assertThat(refusal(let)).contains("struct `P`"),
                () -> assertThat(refusal(closure)).contains("struct `P`"));
    }

    @Test
    @DisplayName("a unit type that only scripts name is written, and one that comes back under another name refuses")
    void carriesAUnitTypeOnlyScriptsName() {
        final XiniConfig only = load(HEAD + "unit Ticks { t = 1, sec = 20t }\nk = ${ 2sec }\n", Map.of());
        final String text = only.snapshot().export(SOURCE);
        final XiniConfig again = Xini.loader().scripts(ScriptMode.ALLOW).load(XiniSource.text("flat.xini", text));

        final XiniConfig clash = load(HEAD + "#include 'lib.xini'\nunit Ticks { t = 1, sec = 20t }\n"
                        + "x: Ticks = 1t\n",
                Map.of("lib.xini", HEAD + "#module app.lib\nunit Ticks { t = 1, far = 3t }\nk = ${ 2far }\n"));

        assertAll(
                () -> assertThat(text).contains("unit Ticks"),
                () -> assertThat(again.entry("k").value()).isEqualTo(only.entry("k").value()),
                () -> assertThat(refusal(clash)).contains("unit type Ticks").contains("another name"));
    }

    @Test
    @DisplayName("a key whose own declared unit type would be renamed refuses")
    void refusesAKeyWhoseTypeIsRenamed() {
        final XiniConfig config = load(HEAD + "#include 'base.xini'\nunit Ticks { t = 1, sec = 20t }\n"
                        + "x: Ticks = 1t\nk: app.base::Ticks = ${ self.y }\ny: app.base::Ticks = 1t\n",
                Map.of("base.xini", HEAD + "#module app.base\npub unit Ticks { t = 1, far = 3t }\n"));

        assertThat(refusal(config)).contains("`k`").contains("Ticks").contains("another name");
    }

    @Test
    @DisplayName("a local key, a section function and a preprocessor symbol refuse the key that uses them")
    void refusesWhatOnlyOneFileSees() {
        final XiniConfig local = load(HEAD + "[l]\nlocal hidden: int = 1\nx: int = ${ self.hidden + 1 }\n", Map.of());
        final XiniConfig shadowed = load(HEAD + "#include 'lib.xini'\n[a]\nn: int = 5\n",
                Map.of("lib.xini", HEAD + "[a]\nlocal n: int = 1\nv: int = ${ self.n }\n"));
        final XiniConfig function = load(HEAD + "[l]\nx: int = ${ self.bump() }\nfn bump() -> int = 10\n",
                Map.of());
        final XiniConfig symbol = load(HEAD + "#define LIMIT 5\nk: int = ${ LIMIT * 2 }\n", Map.of());

        assertAll(
                () -> assertThat(refusal(local)).contains("`l.hidden`").contains("one file only"),
                () -> assertThat(refusal(shadowed)).contains("`a.v`"),
                () -> assertThat(refusal(function)).contains("`l.x`"),
                () -> assertThat(refusal(symbol)).contains("preprocessor symbol `LIMIT`"));
    }

    @Test
    @DisplayName("an alias of a use declaration and a module-qualified type refuse the key")
    void refusesAliasesAndQualifiedNames() {
        final String lib = HEAD + "#module app.base\npub unit Ticks { t = 1, sec = 20t }\n";
        final XiniConfig alias = load(HEAD + "#include 'base.xini'\nscript {\n  use app.base::Ticks as T;\n}\n"
                + "k = ${ T::sec(2) }\n", Map.of("base.xini", lib));
        final XiniConfig qualified = load(HEAD + "#include 'base.xini'\n"
                + "k = ${ app.base::Ticks::sec(2) }\n", Map.of("base.xini", lib));

        assertAll(
                () -> assertThat(refusal(alias)).contains("alias `T`"),
                () -> assertThat(refusal(qualified)).contains("module-qualified name"));
    }

    @Test
    @DisplayName("scripts that no file runs are written under #scripts text and stay text")
    void writesTextScriptsAsText() {
        final XiniConfig config = load("#xini 1\n#scripts text\nk = ${ 1 }\n", Map.of());

        final String text = config.snapshot().export(SOURCE);
        final XiniConfig again = Xini.loader().scripts(ScriptMode.ALLOW).load(XiniSource.text("flat.xini", text));

        assertAll(
                () -> assertThat(text).contains("#scripts text").doesNotContain("#scripts allow"),
                () -> assertThat(((XiniValue.Script) again.entry("k").fileValue()).script().source())
                        .isEqualTo(((XiniValue.Script) config.entry("k").fileValue()).script().source()),
                () -> assertThat(catchThrowableOfType(XiniScriptDeniedException.class, () -> again.getString("k")))
                        .as("the text still does not run").isNotNull());
    }

    @Test
    @DisplayName("a script that a file shows as text next to scripts that run refuses, so no text starts to run")
    void refusesMixedScriptModes() {
        final XiniConfig config = load(HEAD + "#include 'text.xini'\nv = ${ 1 }\n",
                Map.of("text.xini", "#xini 1\n#module app.text\n#scripts text\nk = ${ 2 }\n"));

        assertThat(refusal(config)).contains("`k`").contains("as text");
    }

    @Test
    @DisplayName("the refusal of a secret key names the key and nothing of its script")
    void namesOnlyTheKeyOfASecret() {
        final XiniConfig config = load(HEAD + "script {\n  fn hidden_name(x: int) -> int = x;\n}\n"
                + "secret k: int = ${ hidden_name(1) }\n", Map.of());
        final XiniExportException refused = catchThrowableOfType(XiniExportException.class,
                () -> config.snapshot().export(SOURCE.withSecrets(XiniExport.Secrets.REVEAL)));

        assertThat(refused.render()).contains("`k`").doesNotContain("hidden_name");
    }

    @Test
    @DisplayName("a call of the clock, the random source or the environment refuses the key")
    void refusesCapabilityCalls() {
        final ScriptPolicy policy = ScriptPolicy.allow()
                .clock(Clock.fixed(Instant.ofEpochMilli(5L), ZoneOffset.UTC)).random(3L)
                .environment(Map.of("HOME", "/home/x")).build();
        final XiniConfig clock = Xini.loader().scripts(policy).load(XiniSource.text("root.xini",
                HEAD + "script {\n  extern clock;\n}\nk: long = ${ clock::unix_millis() }\n"));
        final XiniConfig random = Xini.loader().scripts(policy).load(XiniSource.text("root.xini",
                HEAD + "script {\n  extern random;\n}\nk: int = ${ random::next_int(5) }\n"));
        final XiniConfig env = Xini.loader().scripts(policy).load(XiniSource.text("root.xini",
                HEAD + "script {\n  extern env(\"HOME\");\n}\nk: string = ${ env::get(\"HOME\") ?? \"none\" }\n"));

        assertAll(
                () -> assertThat(refusal(clock)).contains("`k`").contains("clock::unix_millis"),
                () -> assertThat(refusal(random)).contains("`k`").contains("random::next_int"),
                () -> assertThat(refusal(env)).contains("`k`").contains("env::get"));
    }

    @Test
    @DisplayName("a unit that scripts write without its type refuses when the file holds a second type with it")
    void refusesAnAmbiguousUnitSuffix() {
        final String root = HEAD + "#include 'l.xini'\nunit Beats { b = 1, sec = 4b }\nx: Beats = 1b\n";
        final XiniConfig ambiguous = load(root, Map.of("l.xini",
                HEAD + "unit Ticks { t = 1, sec = 20t }\nk = ${ 2sec }\n"));
        final XiniConfig typed = load(root, Map.of("l.xini",
                HEAD + "unit Ticks { t = 1, sec = 20t }\nk: Ticks = ${ 2sec }\n"));
        final String text = typed.snapshot().export(SOURCE);
        final XiniConfig again = Xini.loader().scripts(ScriptMode.ALLOW).load(XiniSource.text("flat.xini", text));

        assertAll(
                () -> assertThat(refusal(ambiguous)).contains("`k`").contains("unit `sec`"),
                () -> assertThat(again.entry("k").value()).isEqualTo(typed.entry("k").value()));
    }

    @Test
    @DisplayName("computed keys of a 1.0 and a 1.1 file that call the library load again from one exported file")
    void roundTripsLibraryCallsOfBothVersions() {
        final XiniConfig config = load(HEAD + "#include 'new.xini'\n[old]\na: int = ${ clamp(12, 1, 8) }\n"
                        + "b: int = ${ match Some(3) { Some(n) => max(n, 2), None => 0 } }\n",
                Map.of("new.xini", "#xini 1.1\n#scripts allow\nscript {\n  fn min(a: int) -> int = a;\n}\n[new]\n"
                        + "a: int = ${ xini.prelude::clamp(12, 1, 7) }\nb: int = ${ max(4, 2) }\n"
                        + "c: int = ${ xini.prelude::min(4, 2) }\n"));

        final String text = config.snapshot().export(SOURCE);
        final XiniConfig again = Xini.loader().scripts(ScriptMode.ALLOW).load(XiniSource.text("flat.xini", text));

        assertAll(
                () -> assertThat(text).startsWith("#xini 1.1\n"),
                () -> assertThat(again.getInt("old.a")).isEqualTo(8),
                () -> assertThat(again.getInt("old.b")).isEqualTo(3),
                () -> assertThat(again.getInt("new.a")).isEqualTo(7),
                () -> assertThat(again.getInt("new.b")).isEqualTo(4),
                () -> assertThat(again.getInt("new.c")).isEqualTo(2));
    }

    /**
     * The module that declares a unit type named like a built-in type.
     */
    private static final Map<String, String> LIST_MODULE = Map.of("m.xini",
            "#xini 1.1\n#module m\npub unit List: long { n = 1 }\n");

    @Test
    @DisplayName("a script with the built-in List is refused when the written file declares a unit List too")
    void refusesTheBuiltInTypeBesideAUnitTypeOfTheSameName() {
        final String head = "#xini 1.1\n#scripts allow\n#include 'm.xini'\n[t]\nq: m::List = 4n\n";
        final XiniConfig config = load(head + "k: int = ${ let xs: List<int> = [1, 2]; "
                + "if self.q == 4n { xs.len() } else { 0 } }\n", LIST_MODULE);

        assertThat(refusal(config)).contains("List");
    }

    @Test
    @DisplayName("a word List in a string, a comment, a key name or a path with blanks does not refuse the key")
    void doesNotRefuseTheWordWhereItIsNoType() {
        final String head = "#xini 1.1\n#scripts allow\n#include 'm.xini'\n[t]\nq: m::List = 4n\nList: int = 1\n";
        final XiniConfig config = load(head + "k: int = ${ let s = \"List\"; /* List */ self.List + s.len() }\n"
                + "p: int = ${ let xs: xini.prelude :: List<int> = [1]; xs.len() }\n", LIST_MODULE);

        final String text = config.snapshot().export(SOURCE);
        final XiniConfig again = Xini.loader().scripts(ScriptMode.ALLOW).load(XiniSource.text("flat.xini", text));

        assertAll(
                () -> assertThat(again.getInt("t.k")).isEqualTo(config.getInt("t.k")),
                () -> assertThat(again.getInt("t.p")).isEqualTo(1));
    }

    @Test
    @DisplayName("the same refusal holds when the root file is a file of version 1.0")
    void refusesTheBuiltInTypeInAVersion10Root() {
        final String head = "#xini 1\n#scripts allow\n#include 'm.xini'\n[t]\nq: m::List = 4n\n";
        final XiniConfig config = load(head + "k: int = ${ let xs: List<int> = [1, 2]; "
                + "if self.q == 4n { xs.len() } else { 0 } }\n", LIST_MODULE);

        assertThat(refusal(config)).contains("List");
    }
}
