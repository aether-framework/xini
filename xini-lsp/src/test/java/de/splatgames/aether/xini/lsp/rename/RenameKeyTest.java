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

package de.splatgames.aether.xini.lsp.rename;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.rename.RenameRefusal;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import de.splatgames.aether.nodes.ide.rename.RenameTarget;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies which places a rename of a key, a section or a function of a section changes, and what stands in its way.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class RenameKeyTest {

    /**
     * The first lines of a file with scripts.
     */
    private static final String HEAD = "#xini 1\n#scripts allow\n";

    @ParameterizedTest(name = "{0}")
    @DisplayName("every place of a key or section changes and no other one")
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
            "[server]\\n^port = 1\\nport2 = ${ self.port + root.server.port }"
                    + "~ gate ~ [server]\\ngate = 1\\nport2 = ${ self.gate + root.server.gate }",
            "[server]\\nport = 1\\na = ${ self.^port }~ gate ~ [server]\\ngate = 1\\na = ${ self.gate }",
            "[^server]\\nport = 1\\n[server.tls]\\nport = 2\\n[other]\\n"
                    + "a = ${ root.server.port + root.server.tls.port }"
                    + "~ web ~ [web]\\nport = 1\\n[web.tls]\\nport = 2\\n[other]\\n"
                    + "a = ${ root.web.port + root.web.tls.port }",
            "[server]\\nport = 1\\n[server.^tls]\\nport = 2\\n[tls]\\nport = 3\\n"
                    + "a = ${ root.server.tls.port + self.port }"
                    + "~ ssl ~ [server]\\nport = 1\\n[server.ssl]\\nport = 2\\n[tls]\\nport = 3\\n"
                    + "a = ${ root.server.ssl.port + self.port }",
            "[^a.b]\\nx = 1\\n[a.c]\\ny = 2~ z ~ [z.b]\\nx = 1\\n[z.c]\\ny = 2",
            "[server]\\n^http.port = 1\\nhttp.host = h\\n[server.http]\\nx = 1"
                    + "~ web ~ [server]\\nweb.port = 1\\nweb.host = h\\n[server.web]\\nx = 1",
            "^level = INFO\\nlevel.sql = DEBUG\\nm = ${ root.level }"
                    + "~ log ~ log = INFO\\nlog.sql = DEBUG\\nm = ${ root.log }",
            "[a]\\n^port = 1\\n[b]\\nport = 2\\nc = ${ self.port }"
                    + "~ gate ~ [a]\\ngate = 1\\n[b]\\nport = 2\\nc = ${ self.port }",
            "[a]\\nport = 1\\n[a.b]\\nc = ${ super.^port }~ gate ~ [a]\\ngate = 1\\n[a.b]\\nc = ${ super.gate }",
            "^max-conn = 1\\na = ${ self.\"max-conn\" }~ match ~ match = 1\\na = ${ self.\"match\" }",
            "^max = 1\\na = ${ self.max }~ max-conn ~ max-conn = 1\\na = ${ self.\"max-conn\" }",
            "^\"b c\" = 1\\n\"b.c\" = 2\\na = ${ self.\"b c\" }~ bc ~ bc = 1\\n\"b.c\" = 2\\na = ${ self.bc }",
            "^bc = 1\\na = ${ self.bc }~ \"b c\" ~ \"b c\" = 1\\na = ${ self.\"b c\" }",
            "[\"x.y\".^z]\\nq = 1\\na = ${ root.\"x.y\".z.q }~ w ~ [\"x.y\".w]\\nq = 1\\na = ${ root.\"x.y\".w.q }",
            "^port = 1\\nm: Map<string, int> = { port = 2 }\\na = ${ self.m.get(\"port\") }\\nt = \"port\"\\n; port"
                    + "~ gate ~ gate = 1\\nm: Map<string, int> = { port = 2 }\\na = ${ self.m.get(\"port\") }\\n"
                    + "t = \"port\"\\n; port",
            "^port: int = 1\\ncheck high = self.port > 0\\nt = ${ \"p \\{self.port}\" }"
                    + "~ gate ~ gate: int = 1\\ncheck high = self.gate > 0\\nt = ${ \"p \\{self.gate}\" }",
            "[s]\\nsecret ^token = abc\\nsecret copy = ${ self.token }"
                    + "~ key ~ [s]\\nsecret key = abc\\nsecret copy = ${ self.key }",
            "[g]\\nfn ^reward(a: int) -> int = a\\nb = ${ self.reward(1) }\\nc = ${ root.g.reward(2) }"
                    + "~ prize ~ [g]\\nfn prize(a: int) -> int = a\\nb = ${ self.prize(1) }\\n"
                    + "c = ${ root.g.prize(2) }",
            "[g]\\nfn reward(a: int) -> int = a\\nfn twice(a: int) -> int = self.^reward(a) + self.reward(a)"
                    + "~ prize ~ [g]\\nfn prize(a: int) -> int = a\\n"
                    + "fn twice(a: int) -> int = self.prize(a) + self.prize(a)",
            "script { struct P { port: int } fn f(p: P) -> int = p.port; }\\n^port = 1\\nb = ${ self.port }"
                    + "~ gate ~ script { struct P { port: int } fn f(p: P) -> int = p.port; }\\ngate = 1\\n"
                    + "b = ${ self.gate }"})
    void changesEveryPlace(@NotNull final String before, @NotNull final String name, @NotNull final String after) {
        try (RenameFixture files = RenameFixture.script(before.replace("\\n", "\n") + "\n")) {
            assertThat(files.body(name)).isEqualTo(after.replace("\\n", "\n") + "\n");
        }
    }

    @Test
    @DisplayName("a key changes in every layer and in the scripts of every file")
    void changesEveryLayer() {
        try (RenameFixture files = RenameFixture.open(
                "b.xini", HEAD + "#module base\n[server]\n^port = 1\nurl = ${ self.port }\n",
                "a.xini", HEAD + "#include 'b.xini'\n[server]\noverride port = 2\nx = ${ base::server.port }\n",
                "c.xini", HEAD + "#include 'a.xini'\n[server]\noverride port = 3\n[y]\nz = ${ root.server.port }\n",
                "d.xini", HEAD + "[server]\nport = 4\n")) {
            assertThat(files.renamed("gate")).isEqualTo(Map.of(
                    "b.xini", HEAD + "#module base\n[server]\ngate = 1\nurl = ${ self.gate }\n",
                    "a.xini", HEAD + "#include 'b.xini'\n[server]\noverride gate = 2\nx = ${ base::server.gate }\n",
                    "c.xini", HEAD + "#include 'a.xini'\n[server]\noverride gate = 3\n[y]\nz = ${ root.server.gate }\n",
                    "d.xini", HEAD + "[server]\nport = 4\n"));
        }
    }

    @Test
    @DisplayName("a local key changes in its own file only")
    void changesALocalKey() {
        try (RenameFixture files = RenameFixture.open(
                "b.xini", HEAD + "local ^port = 1\nurl = ${ self.port }\n",
                "a.xini", HEAD + "#include 'b.xini'\nother = 1\n",
                "c.xini", HEAD + "local port = 2\n")) {
            assertThat(files.renamed("gate")).isEqualTo(Map.of(
                    "b.xini", HEAD + "local gate = 1\nurl = ${ self.gate }\n",
                    "a.xini", files.text("a.xini"), "c.xini", files.text("c.xini")));
        }
    }

    @Test
    @DisplayName("a file behind an include line that is not active is changed like every other one")
    void changesBehindAnInactiveInclude() {
        try (RenameFixture files = RenameFixture.open(
                "a.xini", HEAD + "#if PROD\n#include 'b.xini'\n#endif\n[server]\n^port = 1\n",
                "b.xini", HEAD + "[server]\nport = 2\n")) {
            assertThat(files.renamed("gate")).isEqualTo(Map.of(
                    "a.xini", HEAD + "#if PROD\n#include 'b.xini'\n#endif\n[server]\ngate = 1\n",
                    "b.xini", HEAD + "[server]\ngate = 2\n"));
        }
    }

    @Test
    @DisplayName("a file behind an inactive include line is found by its address, not by a path on this disk")
    void changesBehindAnInactiveIncludeByAddress() {
        try (RenameFixture files = RenameFixture.openIn("file://server/w/",
                "a.xini", HEAD + "#if PROD\n#include 'sub/../b.xini'\n#endif\n[server]\n^port = 1\n",
                "b.xini", HEAD + "[server]\nport = 2\n")) {
            assertThat(files.renamed("gate")).containsEntry("b.xini", HEAD + "[server]\ngate = 2\n");
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a place that cannot be changed refuses the rename and is named")
    @CsvSource(delimiter = '~', quoteCharacter = '|', value = {
            "^port = 1\\nmark = 2 ~ mark ~ `mark` exists already, so nothing was renamed. @ a.xini:32 mark",
            "[^a]\\nx = 1\\n[b]\\ny = 2 ~ b ~ `b` exists already, so nothing was renamed. @ a.xini:34 b",
            "^port = 1\\nfn f() -> int = 1 ~ f ~ `f` exists already, so nothing was renamed. @ a.xini:35 f",
            "^port = 1\\n#if PROD\\nport = 2\\n#endif"
                    + "~ gate ~ `port` also stands in this branch, which is not active, so nothing was renamed."
                    + " @ a.xini:41 port",
            "^port = 1\\n#if PROD\\ngate = 2\\n#endif"
                    + "~ gate ~ `gate` stands in this branch already, which is not active, so nothing was renamed."
                    + " @ a.xini:41 gate",
            "[^s]\\nport = 1\\n#if PROD\\n[s.t]\\nx = 2\\n#endif"
                    + "~ u ~ `s` also stands in this branch, which is not active, so nothing was renamed."
                    + " @ a.xini:46 s",
            "[s]\\n^port = 1\\na = ${ self.has(\"port\") }"
                    + "~ gate ~ This text names `port`, so nothing was renamed. @ a.xini:52 \"port\"",
            "[s]\\n^port = 1\\na = ${ root.has(\"s.port\") }"
                    + "~ gate ~ This text names `port`, so nothing was renamed. @ a.xini:52 \"s.port\"",
            "[s]\\n^port = 1\\na = ${ root.s.has(\"gate\") }"
                    + "~ gate ~ This text names `gate`, so nothing was renamed. @ a.xini:54 \"gate\"",
            "[g]\\nfn ^f() -> int = 1 ~ max-x ~ `max-x` cannot be the name of a function: use letters, digits and"
                    + " `_`, and do not start with a digit.",
            "^port = 1 ~ a.b ~ `a.b` is no single name: write it in quotes, as in `\"a.b\"`.",
            "^port = 1 ~ a b ~ `a b` is no single name: write it in quotes, as in `\"a b\"`.",
            "[g]\\nfn ^f() -> int = 1 ~ match ~ `match` cannot be the name of a function: it is a word of the"
                    + " language.",
            "^port = 1 ~ \"port\" ~ This is the name already."})
    void refuses(@NotNull final String before, @NotNull final String name, @NotNull final String reason) {
        try (RenameFixture files = RenameFixture.script(before.replace("\\n", "\n") + "\n")) {
            assertThat(files.refused(name)).isEqualTo(reason);
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a text for `has` or `get` refuses unless the receiver is proved to be no section")
    @CsvSource(delimiter = '~', quoteCharacter = '|', value = {
            "z = ${ let q = root.s; q.has(@\"port\"@) }",
            "z = ${ (if true { root.s } else { root.r }).has(@\"port\"@) }",
            "z = ${ [root.s, root.r].map(|x| x.has(@\"port\"@)).len() }",
            "z = ${ match root.s { q => q.get(@\"port\"@).is_some() } }",
            "z = ${ let q = root; q.has(@\"s.port\"@) }",
            "z = ${ let q = root.s; q.has(@\"p\\u{6f}rt\"@) }",
            "z = ${ let q = root.s; q.has(@'port'@) }",
            "z = ${ let q = root.s; q.has(if true { @\"port\"@ } else { \"x\" }) }",
            "fn pick() -> Section = root.s\\nz = ${ self.pick().has(@\"port\"@) }",
            "fn pick() -> Section = root.s\\n#ifdef P\\nz = ${ self.pick().has(@\"port\"@) }\\n#endif",
            "z = ${ root.has(\"s.\" + @\"port\"@) }",
            "z = ${ let q = root.s; q.has(@\"gate\"@) }",
            "script { fn h(x: Section) -> bool { x.has(@\"port\"@) } }",
            "script { struct B { q: Section } fn h(b: B) -> bool { b.q.has(@\"port\"@) } }",
            "script { const K: string = @\"port\"@; }\\nz = ${ root.s.has(K) }",
            "script { const K: string = @\"port\"@; const L: string = K; }\\nz = ${ let q = root.s; q.has(L) }",
            "script { const K: string = \"s.\" + @\"port\"@; }\\nz = ${ root.has(K) }",
            "#ifdef P\\nscript { fn h(m: Map<string, int>) -> bool { let m = root.s; m.has(@\"port\"@) } }\\n#endif",
            "#ifdef P\\nscript { fn h(m: Section) -> bool { m.has(@\"port\"@) } }\\n#endif",
            "#ifdef P\\nscript { fn h(m: Map<string, int>) -> bool { (|m| m.has(@\"port\"@))(root.s) } }\\n#endif",
            "#ifdef P\\nz = ${ let q = root.s; q.has(@\"port\"@) }\\n#endif",
            "#ifdef P\\nz = ${ let q = root; q.has(@\"s.port\"@) }\\n#endif",
            "#ifdef P\\nscript { const K: string = @\"port\"@; }\\nz = ${ root.s.has(K) }\\n#endif"})
    void refusesTextsForASection(@NotNull final String written) {
        final String[] parts = written.replace("\\n", "\n").split("@", -1);
        final String head = "[s]\nport = 1\n[r]\nx = 2\n[y]\n" + parts[0];
        try (RenameFixture files = RenameFixture.script(head.replace("[s]\nport", "[s]\n^port") + parts[1] + parts[2]
                + "\n")) {
            assertThat(files.refused("gate")).isEqualTo("This text names `" + (parts[1].contains("gate") ? "gate"
                    : "port") + "`, so nothing was renamed. @ a.xini:" + (HEAD.length() + head.length()) + ' '
                    + parts[1]);
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a text that cannot name the key does not refuse")
    @ValueSource(strings = {"script { fn h(m: Map<string, int>) -> int { m.get(\"port\") ?? 0 } }",
            "z = ${ let q = root.s; q.has(\"x.port\") }", "z = ${ let q = root.s; q.has(\"ports\") }",
            "#ifdef P\nscript { fn h(m: Map<string, int>) -> int { m.get(\"port\") ?? 0 } }\n#endif",
            "#ifdef P\nz = ${ let m: Map<string, int> = self.m; m.get(\"port\") ?? 0 }\n#endif",
            "#ifdef P\nz = ${ let f = |m: Map<string, int>| m.get(\"port\") ?? 0; f(self.m) }\n#endif",
            "z = ${ root.r.has(\"port\") }", "script { const K: string = \"port\"; }\nz = ${ root.r.has(K) }",
            "script { struct B { a: int } impl B { fn has(self, k: string) -> bool { k == \"x\" } }"
                    + " fn h(b: B) -> bool { b.has(\"port\") } }"})
    void renamesBesideOtherTexts(@NotNull final String body) {
        try (RenameFixture files = RenameFixture.script("[s]\n^port = 1\n[r]\nx = 2\n[y]\n" + body + "\n")) {
            assertThat(files.body("gate")).isEqualTo("[s]\ngate = 1\n[r]\nx = 2\n[y]\n" + body + "\n");
        }
    }

    @Test
    @DisplayName("a section in a variable refuses in a closed file as well")
    void refusesASectionInAVariableOfAnotherFile() {
        try (RenameFixture files = RenameFixture.open("b.xini", HEAD + "[^s]\na = 1\n",
                "a.xini", HEAD + "#include 'b.xini'\n[y]\nz = ${ let r = root; r.has(\"s.a\") }\n")) {
            assertThat(files.refused("t")).isEqualTo("This text names `s`, so nothing was renamed. @ a.xini:"
                    + (HEAD.length() + 49) + " \"s.a\"");
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a constant counts only where a script means it, not where another file has one of its name")
    @CsvSource(delimiter = '~', quoteCharacter = '|', value = {
            "script { const K: string = \"x\"; }\\nz = ${ root.s.has(K) } ~ false",
            "#ifdef P\\nscript { const K: string = \"x\"; }\\nz = ${ root.s.has(K) }\\n#endif ~ false",
            "script { use lib::K as L; const K: string = \"x\"; }\\nz = ${ root.s.has(K) && \"a\" != L } ~ false",
            "#ifdef P\\nscript { use other::K; }\\nz = ${ root.s.has(K) }\\n#endif ~ false",
            "script { use lib::K; }\\nz = ${ root.s.has(K) } ~ true",
            "script { use lib::K as L; const K: string = \"x\"; }\\nz = ${ root.s.has(L) } ~ true",
            "script { const K: string = \"x\"; }\\nz = ${ root.s.has(lib::K) } ~ true",
            "#ifdef P\\nscript { use lib::K; }\\nz = ${ root.s.has(K) }\\n#endif ~ true",
            "#ifdef P\\nscript { use lib::K as L; }\\nz = ${ root.s.has(L) }\\n#endif ~ true",
            "#ifdef P\\nscript { const K: string = \"x\"; }\\nz = ${ root.s.has(lib::K) }\\n#endif ~ true",
            "#ifdef P\\nscript { use lib::K; }\\n#else\\nscript { use other::K; }\\n#endif"
                    + "\\nz = ${ root.s.has(K) } ~ true",
            "#ifdef P\\nscript { use lib::K; }\\n#else\\nscript { const K: string = \"x\"; }\\n#endif"
                    + "\\nz = ${ root.s.has(K) } ~ true",
            "#ifdef P\\nscript { use lib::K as T; }\\n#else\\nscript { use other::K as T; }\\n#endif\\n"
                    + "z = ${ root.s.has(T) } ~ true",
            "#ifdef P\\nscript { use lib::K; }\\n#else\\nscript { use other::K; }\\n#endif\\n"
                    + "script { const Z: string = K; }\\nz = ${ root.s.has(Z) } ~ true"})
    void followsTheConstantThatIsMeant(@NotNull final String body, final boolean refused) {
        final String library = HEAD + "#module lib\nscript { pub const K: string = \"port\"; }\n";
        final String own = HEAD + "#include 'lib.xini'\n#include 'other.xini'\n[s]\nport = 1\n[y]\n"
                + body.replace("\\n", "\n") + "\n";
        try (RenameFixture files = RenameFixture.open("a.xini", own.replace("\nport", "\n^port"), "lib.xini", library,
                "other.xini", HEAD + "#module other\nscript { pub const K: string = \"x\"; }\n")) {
            if (refused) {
                assertThat(files.refused("gate")).isEqualTo("This text names `port`, so nothing was renamed. @ "
                        + "lib.xini:" + library.indexOf("\"port\"") + " \"port\"");
            } else {
                assertThat(files.renamed("gate").get("a.xini")).isEqualTo(own.replace("\nport", "\ngate"));
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a constant of a file that only another condition includes is followed as well")
    @ValueSource(strings = {"#ifdef P\n#include 'lib.xini'\n#endif\n[s]\n^port = 1\n[y]\n"
            + "#ifdef P\nz = ${ root.s.has(lib::K) }\n#endif\n",
            "#ifdef P\n#include 'lib.xini'\n#endif\n[s]\n^port = 1\n[y]\n"
                    + "#ifdef P\nscript { use lib::K as L; }\nz = ${ root.s.has(L) }\n#endif\n",
            "#ifdef P\n#include 'lib.xini'\n#else\n#include 'other.xini'\n#endif\n[s]\n^port = 1\n[y]\n"
                    + "z = ${ root.s.has(lib::K) }\n",
            "#ifdef P\n#include 'between.xini'\n#endif\n[s]\n^port = 1\n[y]\n"
                    + "#ifdef P\nz = ${ root.s.has(lib::K) }\n#endif\n",
            "#ifdef P\n#include 'lib.xini'\n#endif\n[s]\n^port = 1\n[y]\n"
                    + "#ifdef P\nz = ${ root.s.has(lib::L) }\n#endif\n"})
    void followsAConstantBehindAnInactiveInclude(@NotNull final String body) {
        final String library = HEAD
                + "#module lib\nscript { pub const K: string = \"port\"; pub const L: string = K; }\n";
        try (RenameFixture files = RenameFixture.open("a.xini", HEAD + body, "lib.xini", library, "other.xini", HEAD
                + "#module lib\nscript { pub const K: string = \"x\"; }\n", "between.xini", HEAD
                + "#ifdef Q\n#include 'lib.xini'\n#endif\n")) {
            assertThat(files.refused("gate")).isEqualTo("This text names `port`, so nothing was renamed. @ lib.xini:"
                    + library.indexOf("\"port\"") + " \"port\"");
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a constant refuses when its module cannot be found")
    @CsvSource(delimiter = '~', quoteCharacter = '|', value = {
            "z = ${ root.s.has(lib::K) } ~ K) }", "script { use lib::K as L; }\\nz = ${ root.s.has(L) } ~ L) }"})
    void refusesAConstantOfAMissingModule(@NotNull final String body, @NotNull final String place) {
        final String text = HEAD + "#ifdef P\n#include 'gone.xini'\n#endif\n[s]\nport = 1\n[y]\n#ifdef P\n"
                + body.replace("\\n", "\n") + "\n#endif\n";
        try (RenameFixture files = RenameFixture.open("a.xini", text.replace("\nport", "\n^port"))) {
            assertThat(files.refused("gate")).isEqualTo("The text behind `" + place.charAt(0) + "` is not known "
                    + "because no file with its module was found, so nothing was renamed. @"
                    + " a.xini:" + text.indexOf(place)
                    + ' ' + place.charAt(0));
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a constant behind an inactive include does not refuse when it names something else")
    @ValueSource(strings = {"z = ${ root.s.has(other::K) }", "z = ${ root.r.has(lib::K) }",
            "script { fn h(k: string) -> bool { root.s.has(k) } }", "z = ${ root.s.has(lib::name) }"})
    void renamesBesideAConstantBehindAnInactiveInclude(@NotNull final String body) {
        final String text = HEAD + "#ifdef P\n#include 'lib.xini'\n#include 'other.xini'\n#endif\n[s]\n"
                + "port = 1\n[r]\nx = 1\n[y]\n#ifdef P\n" + body + "\n#endif\n";
        try (RenameFixture files = RenameFixture.open("a.xini", text.replace("\nport", "\n^port"), "lib.xini",
                HEAD + "#module lib\nscript { pub const K: string = \"port\"; }\n", "other.xini", HEAD
                + "#module other\nscript { pub const K: string = \"x\"; }\n")) {
            assertThat(files.renamed("gate").get("a.xini")).isEqualTo(text.replace("\nport", "\ngate"));
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a value that is a section under another condition refuses")
    @ValueSource(strings = {
            "#ifdef P\nscript { type B = Section; }\n#else\nscript { struct B { a: int } impl B { "
                    + "fn has(self, k: string) -> bool { k == \"x\" } } }\n#endif\nscript { fn h(b:"
                    + " B) -> bool { b.has(@) } }",
            "#ifdef P\nscript { type B = Section; }\n#else\nscript { type B = Map<string, int>; }\n#endif\n"
                    + "script { fn h(b: B) -> int? { b.get(@) } }",
            "#ifdef P\nscript { fn g() -> Section { root.s } }\n#else\nscript { fn g() -> Map<string, int> { "
                    + "[\"x\": 1] } }\n#endif\nz = ${ let q = g(); q.get(@) ?? 0 }",
            "script { struct B { a: int } }\n#ifdef P\nscript { impl B { fn g(self) -> Section { root.s } } }\n"
                    + "#else\nscript { impl B { fn g(self) -> Map<string, int> { [\"x\": 1] } } }\n#endif\n"
                    + "z = ${ let q = B { a: 1 }.g(); q.get(@) ?? 0 }",
            "#ifdef P\nfn g() -> Section = root.s\n#else\nfn g() -> Map<string, int> = [\"x\": 1]\n#endif\n"
                    + "z = ${ let q = self.g(); q.get(@) ?? 0 }",
            "#ifdef P\nscript { type C = Section; }\n#else\nscript { type C = Map<string, int>; }\n#endif\n"
                    + "script { type B = C; fn h(b: B) -> int? { b.get(@) } }"})
    void refusesAValueThatCanBeASection(@NotNull final String body) {
        final String text = HEAD + "[s]\nport = 1\n[y]\n" + body + "\n";
        try (RenameFixture files = RenameFixture.open("a.xini", text.replace("\nport", "\n^port")
                .replace("@", "\"port\""))) {
            assertThat(files.refused("gate")).isEqualTo("This text names `port`, so nothing was renamed. @ a.xini:"
                    + text.indexOf('@') + " \"port\"");
        }
    }

    @Test
    @DisplayName("a function that is a section under another condition refuses under its imported name too")
    void refusesAnImportedFunctionThatCanGiveASection() {
        final String text = HEAD + "#ifdef P\n#include 'one.xini'\n#else\n#include 'two.xini'\n#endif\n[s]\n"
                + "port = 1\n[y]\nscript { use lib::g as h; }\nz = ${ let q = h(); q.get(\"port\") ?? 0 }\n";
        try (RenameFixture files = RenameFixture.open("a.xini", text.replace("\nport", "\n^port"), "one.xini", HEAD
                + "#module lib\nscript { pub fn g() -> Section { root } }\n", "two.xini", HEAD
                + "#module lib\nscript { pub fn g() -> Map<string, int> { [\"x\": 1] } }\n")) {
            assertThat(files.refused("gate")).isEqualTo("This text names `port`, so nothing was renamed. @ a.xini:"
                    + text.indexOf("\"port\"") + " \"port\"");
        }
    }

    @ParameterizedTest(name = "{0} else {1}")
    @DisplayName("files of one module for each environment do not refuse when none of their types is a section")
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
            "pub struct Health { a: int } ~ pub struct Health { a: int }",
            "pub struct Health { a: int } ~ pub struct Health { a: int, b: int }",
            "pub enum Health { Low, High } ~ pub enum Health { Low, High, Full }",
            "pub type Health = int; ~ pub type Health = long;",
            "pub struct Health { a: int } pub fn f() -> int { 1 }"
                    + " ~ pub struct Health { a: int } pub fn f() -> int { 2 }",
            "pub struct Health { a: Section } ~ pub struct Health { a: Section }"})
    void renamesBesideAModuleForEachEnvironment(@NotNull final String first, @NotNull final String second) {
        final String text = HEAD + "#ifdef P\n#include 'one.xini'\n#else\n#include 'two.xini'\n#endif\n"
                + "#ifdef P\nscript { use units::Health; }\n#else\nscript { use units::Health; }\n#endif\n[s]\n"
                + "port = 1\n[y]\nscript { fn g() -> Map<string, int> { [\"port\": 1] } }\n"
                + "z = ${ let q = g(); q.get(\"port\") ?? 0 }\n";
        try (RenameFixture files = RenameFixture.open("a.xini", text.replace("\nport", "\n^port"), "one.xini", HEAD
                + "#module units\nscript { " + first + " }\n", "two.xini", HEAD + "#module units\nscript { " + second
                + " }\n")) {
            assertThat(files.renamed("gate").get("a.xini")).isEqualTo(text.replace("\nport", "\ngate"));
        }
    }

    @ParameterizedTest(name = "own Map: {0}")
    @DisplayName("a parameter with a written map stays one beside a type that can be a section, unless Map is a type")
    @ValueSource(booleans = {false, true})
    void knowsAWrittenMap(final boolean own) {
        final String text = HEAD + "[s]\nport = 1\n[y]\n#ifdef P\nscript { type B = Section; }\n#else\n"
                + "script { type B = int; }\n#endif\n" + (own ? "#ifdef P\nscript { type Map = Section; }\n#endif\n"
                : "") + "script { fn h(m: Map<string, int>) -> int { m.get(\"port\") ?? 0 } }\n";
        try (RenameFixture files = RenameFixture.open("a.xini", text.replace("\nport", "\n^port"))) {
            if (own) {
                assertThat(files.refused("gate")).isEqualTo("This text names `port`, so nothing was renamed. @ a.xini:"
                        + text.indexOf("\"port\"") + " \"port\"");
            } else {
                assertThat(files.renamed("gate").get("a.xini")).isEqualTo(text.replace("\nport", "\ngate"));
            }
        }
    }

    @ParameterizedTest(name = "{0} else {1}")
    @DisplayName("a name behind a module refuses when it is a key in one file of the module and a constant in another")
    @CsvSource({"c,k", "k,c"})
    void refusesAKeyThatCanBeAConstant(@NotNull final String first, @NotNull final String second) {
        final String root = HEAD + "#ifdef P\n#include '" + first + ".xini'\n#else\n#include '" + second
                + ".xini'\n#endif\nz = ${ lib::port }\n";
        try (RenameFixture files = RenameFixture.open("k.xini", HEAD + "#module lib\n^port = 1\n", "c.xini",
                HEAD + "#module lib\nscript { pub const port: int = 2; }\n", "a.xini", root)) {
            assertThat(files.refused("gate")).isEqualTo("`port` also stands here, and it is not known what it names. "
                    + "@ a.xini:" + root.indexOf("port") + " port");
        }
    }

    @Test
    @DisplayName("the type of a local counts also beside a key of its name")
    void renamesBesideAKeyWithTheNameOfALocal() {
        final String body = "\n[y]\nm = {}\n#ifdef P\nz = ${ let m: Map<string, int> = self.m; m.get(\"port\") ?? 0 }"
                + "\n#endif\n";
        try (RenameFixture files = RenameFixture.script("[s]\n^port = 1" + body)) {
            assertThat(files.body("gate")).isEqualTo("[s]\ngate = 1" + body);
        }
    }

    @ParameterizedTest(name = "{0} at {1}")
    @DisplayName("a section of an INI file refuses when a separator makes it the renamed path or the new one")
    @CsvSource(delimiter = '~', quoteCharacter = '|', value = {
            "[server.http]\\nport = 9 ~ port ~ gate ~ port",
            "[server.http]\\nport = 9 ~ http ~ web ~ server.http",
            "[server.http]\\nport = 9 ~ server ~ web ~ server.http",
            "[server/http]\\nport = 9 ~ port ~ gate ~ port",
            "[server.http]\\ngate = 9 ~ port ~ gate ~ gate",
            "[server.web]\\nx = 9 ~ http ~ web ~ server.web"})
    void refusesIniSectionsWithASeparator(@NotNull final String ini, @NotNull final String at,
                                          @NotNull final String name, @NotNull final String place) {
        final String base = "[server.http]\nport = 8080\n";
        final String local = ini.replace("\\n", "\n") + "\n";
        try (RenameFixture files = RenameFixture.open("base.xini", HEAD + base.replace(at, '^' + at),
                "local.ini", local, "root.xini", HEAD + "#include 'base.xini'\n#include 'local.ini'\n")) {
            assertThat(files.refused(name)).startsWith('`' + (place.contains(name) ? name : at) + '`')
                    .endsWith(" @ local.ini:" + local.indexOf(place) + ' ' + place);
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a section of an INI file that no separator makes the renamed path does not refuse")
    @ValueSource(strings = {"[server.tls]\nport = 9", "[server.http]\nhost = h", "[serverxhttp]\nport = 9",
            "[server.http.]\nport = 9", "[server..http]\nport = 9", "[server http]\nport = 9"})
    void renamesBesideOtherIniSections(@NotNull final String ini) {
        try (RenameFixture files = RenameFixture.open("base.xini", HEAD + "[server.http]\n^port = 8080\n",
                "local.ini", ini + "\n", "root.xini", HEAD + "#include 'base.xini'\n#include 'local.ini'\n")) {
            assertThat(files.renamed("gate").get("base.xini")).isEqualTo(HEAD + "[server.http]\ngate = 8080\n");
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("other texts with the name stay, and the notice names the first one and their number")
    @CsvSource(delimiter = '~', quoteCharacter = '|', value = {
            "z = ${ root.s.keys().contains(\"port\") }"
                    + " ~ The text \"port\" in line 8 of `a.xini` stays as it is;"
                    + " check whether it means this name.",
            "z = ${ root.sections().contains(\"s\") } ~ ",
            "z = ${ let k = \"port\"; root.s.has(k) }\\nw = ${ \"port\" } ~ "
                    + "The text \"port\" in line 8 of `a.xini` and 1 more like it stay as they are;"
                    + " check whether they mean this name.",
            "z = ${ \"gate\" } ~ The text \"gate\" in line 8 of `a.xini` stays as it is;"
                    + " check whether it means this name.",
            "z = ${ root.s.\"port\" } ~ ",
            "z = port ~ "})
    void namesOtherTexts(@NotNull final String body, @Nullable final String texts) {
        try (RenameFixture files = RenameFixture.script("[s]\n^port = 1\n[r]\nx = 2\n[y]\n"
                + body.replace("\\n", "\n") + "\n")) {
            assertThat(files.rename("gate")).isInstanceOfSatisfying(RenameResult.Edits.class, edits ->
                    assertThat(edits.notice()).isEqualTo("Renamed in 1 file. Your application may read this key by "
                            + "its name; change it there too." + (texts == null ? "" : ' ' + texts)));
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a file that does not run its scripts is renamed in as any other")
    @ValueSource(strings = {"", "#scripts deny\n", "#scripts text\n", "#scripts allow\n"})
    void renamesWithoutScripts(@NotNull final String mode) {
        final String own = "#xini 1\n" + mode + "#module base\n[server]\n^port = 1\nurl = ${ self.port }\n"
                + "check high = self.port > 0\n";
        final String other = "#xini 1\n#include 'a.xini'\nz = ${ base::server.port }\n[server]\noverride port = 2\n";
        try (RenameFixture files = RenameFixture.open("a.xini", own, "b.xini", other)) {
            assertThat(files.renamed("gate")).containsExactlyInAnyOrderEntriesOf(Map.of(
                    "a.xini", own.replace("^", "").replace("port", "gate"), "b.xini", other.replace("port", "gate")));
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a place that cannot be told is named also where the file does not run its scripts")
    @ValueSource(strings = {"", "#scripts deny\n", "#scripts text\n"})
    void namesAnUnknownPlaceWithoutScripts(@NotNull final String mode) {
        for (final String body : List.of("url = ${ self.has(\"port\") }", "#ifdef P\nurl = ${ self.port }\n#endif")) {
            final String text = "#xini 1\n" + mode + "[server]\nport = 1\n" + body + "\n";
            try (RenameFixture files = RenameFixture.open("a.xini", text.replace("\nport", "\n^port"))) {
                assertThat(files.refused("gate")).as(body).contains(" @ a.xini:");
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a use at a syntax error changes too, or it is named and nothing changes")
    @ValueSource(strings = {"url = ${ self.port + }", "[server.port\nx = 1", "url = ${ self.port", "port.x 1",
            "url = ${ (self.port }", "url = ${ self port }", "url = ${ \"\\{self.port\" }", "[server.port.]\nx = 1",
            "fn f() -> int = self.port +", "check high self.port > 0", "#if\nport = 2\n#endif", "override port 2"})
    void neverLosesABrokenUse(@NotNull final String broken) {
        final String text = "[server]\nport = 1\n" + broken + "\n";
        try (RenameFixture files = RenameFixture.script(text.replace("port = 1", "^port = 1"))) {
            if (files.rename("gate") instanceof RenameResult.Edits) {
                assertThat(files.body("gate")).isEqualTo(text.replace("port", "gate"));
            } else {
                assertThat(files.refused("gate")).contains("port").contains(" @ a.xini:");
            }
        }
    }

    @Test
    @DisplayName("every step up to a parent section and every spelling of a name is followed")
    void followsParentsAndQuotes() {
        try (RenameFixture files = RenameFixture.script("[a]\n^port = 1\n[a.b.c]\nx = ${ super.super.port }\n"
                + "y = ${ root.a.\"port\" }\n[\"a\".port.z]\nw = 2\n")) {
            assertThat(files.body("gate")).isEqualTo("[a]\ngate = 1\n[a.b.c]\nx = ${ super.super.gate }\n"
                    + "y = ${ root.a.gate }\n[\"a\".gate.z]\nw = 2\n");
        }
    }

    @Test
    @DisplayName("the same name of another section in an inactive branch is not in the way")
    void passesAnotherSectionOfABranch() {
        try (RenameFixture files = RenameFixture.script("[a]\n^port = 1\n#if PROD\n[b]\nport = 2\n"
                + "x = ${ self.port + root.b.port }\n#endif\n")) {
            assertThat(files.body("gate")).isEqualTo("[a]\ngate = 1\n#if PROD\n[b]\nport = 2\n"
                    + "x = ${ self.port + root.b.port }\n#endif\n");
        }
    }

    @Test
    @DisplayName("a new name that another file has is refused with the place in that file")
    void refusesTheNameOfAnotherFile() {
        try (RenameFixture files = RenameFixture.open("b.xini", "#xini 1\n^port = 1\n",
                "a.xini", "#xini 1\n#include 'b.xini'\ngate = 2\n")) {
            assertThat(files.refused("gate")).isEqualTo(
                    "`gate` exists already, so nothing was renamed. @ a.xini:26 gate");
        }
    }

    @Test
    @DisplayName("a key that an INI file holds too is refused with the place in that file")
    void refusesAnIniFile() {
        try (RenameFixture files = RenameFixture.open("a.xini", "#xini 1\n#include 'b.ini'\n[s]\noverride ^port = 1\n",
                "b.ini", "[s]\nport = 2\n")) {
            assertThat(files.refused("gate")).isEqualTo(
                    "`port` also stands in this INI file, in which nothing is renamed. @ b.ini:4 port");
        }
        try (RenameFixture files = RenameFixture.open("b.ini", "[s]\n^port = 2\n")) {
            assertThat(files.prepare()).isInstanceOfSatisfying(RenameRefusal.class, refusal ->
                    assertThat(refusal.reason()).isEqualTo("This is an INI file, in which nothing is renamed."));
        }
    }

    @Test
    @DisplayName("a local key beside a key of the same path is refused with its place")
    void refusesALocalRival() {
        try (RenameFixture files = RenameFixture.open("a.xini", HEAD + "#include 'b.xini'\n^port = 1\n",
                "b.xini", HEAD + "local port = 2\nurl = ${ self.port }\n")) {
            assertThat(files.refused("gate")).isEqualTo("`port` is a key of this file alone and also a key that "
                    + "other files share, so nothing was renamed. @ b.xini:29 port");
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the segment under the caret is offered as it is written")
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
            "[a.^bc.d]\\nx = 1 ~ bc ~ 26", "[a.\"b ^c\"]\\nx = 1 ~ \"b c\" ~ 26", "[a]\\nx.y^ = 1 ~ y ~ 29",
            "[g]\\nfn f^() -> int = 1 ~ f ~ 30"})
    void preparesTheSegment(@NotNull final String before, @NotNull final String name, final int start) {
        try (RenameFixture files = RenameFixture.script(before.replace("\\n", "\n") + "\n")) {
            assertThat(files.prepare()).isInstanceOfSatisfying(RenameTarget.class, target -> {
                assertThat(target.placeholder()).isEqualTo(name);
                assertThat(target.range().start()).isEqualTo(start);
                assertThat(target.range().end()).isEqualTo(start + name.length());
            });
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("nothing is offered beside a segment")
    @ValueSource(strings = {"port = ^1\n", "port = 1\na = ${ se^lf.port }\n", "m: Map<string, int> = { po^rt: 2 }\n",
            "check hi^gh = true\n"})
    void offersNothing(@NotNull final String body) {
        try (RenameFixture files = RenameFixture.script(body)) {
            assertThat(files.prepare()).isNull();
        }
    }

    @Test
    @DisplayName("the notice names the number of files and the application")
    void tellsAboutTheApplication() {
        try (RenameFixture files = RenameFixture.script("^port = 1\n")) {
            assertThat(files.rename("gate")).isInstanceOfSatisfying(RenameResult.Edits.class, edits ->
                    assertThat(edits.notice()).isEqualTo("Renamed in 1 file. Your application may read this key by "
                            + "its name; change it there too."));
        }
    }

    @Test
    @DisplayName("a request can be cancelled at every step, and two answers are equal")
    void stopsWhenAsked() {
        try (RenameFixture files = RenameFixture.open("b.xini", HEAD + "[s]\n^port = 1\nx = ${ self.port }\n",
                "a.xini", HEAD + "#include 'b.xini'\n[s]\noverride port = 2\n")) {
            final RenameResult whole = files.rename("gate");
            final AtomicInteger polls = new AtomicInteger();
            files.rename("gate", () -> polls.incrementAndGet() < 0);
            final int total = polls.get();
            assertThat(total).isGreaterThan(20);
            for (int trip = 0; trip < total; trip += Math.max(1, total / 100)) {
                final int last = trip;
                final AtomicInteger seen = new AtomicInteger();
                assertThatThrownBy(() -> files.rename("gate", () -> seen.incrementAndGet() > last))
                        .as("cancelled after %d of %d", last, total).isInstanceOf(CancelledException.class);
            }
            assertThat(whole).isInstanceOf(RenameResult.Edits.class);
            assertThat(files.rename("gate")).isEqualTo(whole);
        }
    }
}
