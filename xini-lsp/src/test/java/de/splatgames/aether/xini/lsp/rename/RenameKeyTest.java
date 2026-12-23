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

    @Test
    @DisplayName("a script that the file does not permit is named when it holds the old name")
    void namesADeniedScript() {
        for (final String head : List.of("#xini 1\n", "#xini 1\n#scripts deny\n")) {
            try (RenameFixture files = RenameFixture.open("a.xini",
                    head + "[server]\n^port = 1\nurl = ${ self.port }\n")) {
                assertThat(files.refused("gate")).startsWith("`port` also stands here, and it is not known what it "
                        + "names. @ a.xini:");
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
