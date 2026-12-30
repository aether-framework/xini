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

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspWorkspaceFolder;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.lsp.XiniServer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * Verifies through the protocol that a rename reaches open and closed files, and what an editor is told.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class RenameScopeTest {

    /**
     * The file that declares the renamed names.
     */
    private static final String BASE = "#xini 1\n#scripts allow\n#module base\nscript { pub fn spawn() -> int = 1; }\n"
            + "pub unit Ticks { t = 1, sec = 20t }\n";

    /**
     * The start of a file that includes the other one.
     */
    private static final String HEAD = "#xini 1\n#scripts allow\n#include 'base.xini'\n";

    /**
     * The workspace.
     */
    @TempDir
    private Path folder;

    @Test
    @DisplayName("more including files than one rename reads refuse with their number and the limit")
    void refusesTooManyFiles() throws IOException {
        final String base = "#xini 1\nport = 1\n";
        this.write("base.xini", base);
        for (int file = 0; file < 300; file++) {
            this.write("f" + file + ".xini", "#xini 1\n#include 'base.xini'\n");
        }
        try (LspTestClient client = this.start()) {
            client.open(this.uri("base.xini"), "xini", base);

            assertThat(this.refused(client, "base.xini", base, "port", "gate")).startsWith("At least 301 files can "
                    + "use this name, and one rename reads at most 256, so nothing was renamed.");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("the module name of a path renames the same places as the `#module` line of the module")
    void modulePathRenamesLikeTheModuleLine() throws IOException {
        final String door = "#xini 1.1\n#module geo\n#include 'shapes.xini'\n#include 'sizes.xini'\n";
        final String shapes = "#xini 1.1\n#module geo\n#scripts allow\nscript { pub fn helper() -> int = 1; }\n"
                + "pub unit Ticks { t = 1, sec = 20t }\n";
        final String sizes = "#xini 1.1\n#module geo\n[area]\nsize = 4\n";
        final String app = "#xini 1.1\n#scripts allow\n#include 'geo/module.xini'\n"
                + "script { use geo::helper; fn g() -> int = helper(); }\n[a]\nd = ${ geo::helper() }\n"
                + "t: geo::Ticks = 3t\nr = ${ geo::area.size }\n";
        final String stranger = "#xini 1.1\n#module geo\n";
        this.write("geo/module.xini", door);
        this.write("geo/shapes.xini", shapes);
        this.write("geo/sizes.xini", sizes);
        this.write("app.xini", app);
        this.write("geo/stranger.xini", stranger);
        final Map<String, String> expected = Map.of(
                "geo/module.xini", "#xini 1.1\n#module map\n#include 'shapes.xini'\n#include 'sizes.xini'\n",
                "geo/shapes.xini", "#xini 1.1\n#module map\n#scripts allow\nscript { pub fn helper() -> int = 1; }\n"
                        + "pub unit Ticks { t = 1, sec = 20t }\n",
                "geo/sizes.xini", "#xini 1.1\n#module map\n[area]\nsize = 4\n",
                "app.xini", "#xini 1.1\n#scripts allow\n#include 'geo/module.xini'\n"
                        + "script { use map::helper; fn g() -> int = helper(); }\n[a]\nd = ${ map::helper() }\n"
                        + "t: map::Ticks = 3t\nr = ${ map::area.size }\n");
        try (LspTestClient client = this.start()) {
            client.open(this.uri("app.xini"), "xini", app);
            client.open(this.uri("geo/shapes.xini"), "xini", shapes);

            assertThat(this.renamed(client, "app.xini", app, "geo::area", "map")).isEqualTo(expected);
            assertThat(this.renamed(client, "geo/shapes.xini", shapes, "geo", "map")).isEqualTo(expected);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a closed file that includes the open one changes with it")
    void changesClosedFiles() throws IOException {
        this.write("base.xini", BASE);
        this.write("conf/top.xini", HEAD.replace("base", "../base") + "a = ${ base::spawn() }\n");
        this.write("other.xini", "#xini 1\n#scripts allow\nscript { fn spawn() -> int = 2; }\nb = ${ spawn() }\n");
        try (LspTestClient client = this.start()) {
            client.open(this.uri("base.xini"), "xini", BASE);

            assertThat(this.renamed(client, "base.xini", BASE, "spawn", "born")).containsOnlyKeys("base.xini",
                    "conf/top.xini").containsEntry("base.xini", BASE.replace("spawn", "born"))
                    .containsEntry("conf/top.xini", "#xini 1\n#scripts allow\n#include '../base.xini'\n"
                            + "a = ${ base::born() }\n");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a name that an including file reads changes in the closed file that declares it")
    void changesTheClosedDeclaration() throws IOException {
        final String top = HEAD + "a = ${ base::spawn() }\n";
        this.write("base.xini", BASE);
        this.write("top.xini", top);
        this.write("second.xini", HEAD + "b = ${ base::spawn() }\n");
        try (LspTestClient client = this.start()) {
            client.open(this.uri("top.xini"), "xini", top);

            assertThat(this.renamed(client, "top.xini", top, "spawn", "born")).isEqualTo(Map.of(
                    "base.xini", BASE.replace("spawn", "born"),
                    "second.xini", HEAD + "b = ${ base::born() }\n",
                    "top.xini", HEAD + "a = ${ base::born() }\n"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a byte order mark, every line end and wide characters keep their places, and the way back too")
    void keepsEveryByte() throws IOException {
        final String mark = "\uFEFF";
        final String base = BASE.replace("\n", "\r\n");
        final String top = HEAD.replace("\n", "\r\n") + "s = \"\uD83D\uDE00\" # \uD83D\uDE00\r\n"
                + "a = ${ \"\uD83D\uDE00\".len() + base::spawn() }\r\nb: base::Ticks = 5sec\r\n";
        this.write("base.xini", mark + base);
        this.write("top.xini", mark + top);
        final Map<String, String> there;
        try (LspTestClient client = this.start()) {
            client.open(this.uri("base.xini"), "xini", base);
            there = this.renamed(client, "base.xini", base, "spawn", "b\u00F6rn");
            assertThat(there.get("top.xini")).isEqualTo(mark + top.replace("spawn", "b\u00F6rn"));
            assertThat(this.renamed(client, "base.xini", base, "sec", "round").get("top.xini"))
                    .isEqualTo(mark + top.replace("5sec", "5round"));
            assertThat(client.shutdownAndExit()).isZero();
        }
        this.write("base.xini", mark + there.get("base.xini"));
        this.write("top.xini", there.get("top.xini"));
        try (LspTestClient client = this.start()) {
            client.open(this.uri("base.xini"), "xini", there.get("base.xini"));
            assertThat(this.renamed(client, "base.xini", there.get("base.xini"), "b\u00F6rn", "spawn"))
                    .isEqualTo(Map.of("base.xini", base, "top.xini", mark + top));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a key changes in every closed file, whatever its bytes, and the way back too")
    void changesAKeyInClosedFiles() throws IOException {
        final String mark = "\uFEFF";
        final String base = "#xini 1\r\n#scripts allow\r\n[server]\r\nport: int = 1\r\n";
        final String top = HEAD.replace("\n", "\r\n") + "s = \"\uD83D\uDE00 port\" # \uD83D\uDE00\r\n"
                + "a = ${ \"\uD83D\uDE00\".len() + root.server.port }\r\n[server]\r\noverride port = 2\r\n";
        final String third = "#xini 1\n#include 'top.xini'\n[server]\noverride port = 3\n";
        this.write("base.xini", mark + base);
        this.write("top.xini", mark + top);
        this.write("third.xini", third);
        this.write("alone.xini", "#xini 1\n[server]\nport = 4\n");
        final Map<String, String> there = Map.of("base.xini", base.replace("port", "b\u00F6rse"),
                "top.xini", mark + top.replace("server.port", "server.b\u00F6rse")
                        .replace("override port", "override b\u00F6rse"),
                "third.xini", third.replace("port", "b\u00F6rse"));
        try (LspTestClient client = this.start()) {
            client.open(this.uri("base.xini"), "xini", base);
            assertThat(this.renamed(client, "base.xini", base, "port", "b\u00F6rse")).isEqualTo(there);
            assertThat(client.shutdownAndExit()).isZero();
        }
        for (final Map.Entry<String, String> file : there.entrySet()) {
            this.write(file.getKey(), file.getValue());
        }
        try (LspTestClient client = this.start()) {
            client.open(this.uri("base.xini"), "xini", there.get("base.xini"));
            assertThat(this.renamed(client, "base.xini", there.get("base.xini"), "b\u00F6rse", "port"))
                    .isEqualTo(Map.of("base.xini", base, "top.xini", mark + top, "third.xini", third));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a key of a closed file that has the new name, or stands in an INI file, is named")
    void refusesAKeyOfAClosedFile() throws IOException {
        final String base = "#xini 1\n[server]\nport = 1\n";
        this.write("base.xini", base);
        this.write("top.xini", "#xini 1\n#include 'base.xini'\n[server]\ngate = 2\n");
        try (LspTestClient client = this.start()) {
            client.open(this.uri("base.xini"), "xini", base);
            assertThat(this.refused(client, "base.xini", base, "port", "gate"))
                    .startsWith("`gate` exists already, so nothing was renamed.").contains("top.xini", "4:1");
            assertThat(client.shutdownAndExit()).isZero();
        }
        final String top = "#xini 1\n#include 'old.ini'\n[server]\noverride port = 2\n";
        this.write("top.xini", top);
        this.write("old.ini", "[server]\nport = 3\n");
        try (LspTestClient client = this.start()) {
            client.open(this.uri("top.xini"), "xini", top);
            assertThat(this.refused(client, "top.xini", top, "port", "gate"))
                    .startsWith("`port` also stands in this INI file, in which nothing is renamed.")
                    .contains("old.ini", "2:1");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a place in a closed file that is in the way is named with its line and column")
    void namesAClosedPlace() throws IOException {
        this.write("base.xini", BASE);
        this.write("top.xini", HEAD + "#if false\na = ${ base::spawn() }\n#endif\n");
        try (LspTestClient client = this.start()) {
            client.open(this.uri("base.xini"), "xini", BASE);

            final RpcResponse answer = this.rename(client, "base.xini", BASE, "spawn", "born");
            assertThat(Objects.requireNonNull(answer.error()).message()).isEqualTo("`spawn` also stands in this "
                    + "branch, which is not active, so its meaning is not known. (top.xini:5:14)");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a file that is too large to be searched may use the name, so nothing changes")
    void refusesAnIncompleteSearch() throws IOException {
        this.write("base.xini", BASE);
        this.write("huge.xini", HEAD + "a = ${ base::spawn() }\n; " + "x".repeat(1_048_576));
        try (LspTestClient client = this.start()) {
            client.open(this.uri("base.xini"), "xini", BASE);

            final RpcResponse answer = this.rename(client, "base.xini", BASE, "spawn", "born");
            assertThat(Objects.requireNonNull(answer.error()).message()).isEqualTo("`"
                    + this.folder.resolve("huge.xini") + "` may use this name and cannot be read, so nothing was "
                    + "renamed.");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("an open file that is too long to be read is named by its path")
    void namesAnOpenFileByItsPath() throws IOException {
        final String huge = HEAD + "; " + "x".repeat(17_000_000);
        this.write("base.xini", BASE);
        try (LspTestClient client = this.start()) {
            client.open(this.uri("base.xini"), "xini", BASE);
            client.open(this.uri("huge.xini"), "xini", huge);

            assertThat(this.refused(client, "base.xini", BASE, "spawn", "born")).startsWith("`"
                    + this.folder.resolve("huge.xini") + "` may use this name and cannot be read");
            assertThat(JsonFields.require(JsonFields.requireObject(client.request("xini/uses",
                    this.caret("base.xini", BASE, BASE.indexOf("spawn")).build())), "reason", JsonCodecs.STRING))
                    .startsWith("`" + this.folder.resolve("huge.xini") + "` may use this name and cannot be read");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a file in another encoding cannot be loaded, so it is in nobody's way")
    void ignoresAFileThatIsNoText() throws IOException {
        this.write("base.xini", BASE);
        Files.write(this.folder.resolve("old.ini"), "s = \u00E4\n".getBytes(StandardCharsets.ISO_8859_1));
        try (LspTestClient client = this.start()) {
            client.open(this.uri("base.xini"), "xini", BASE);

            assertThat(this.renamed(client, "base.xini", BASE, "spawn", "born")).containsOnlyKeys("base.xini");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a file that a condition may include refuses at its include line, from whichever file is asked")
    void refusesAnInactiveInclude() throws IOException {
        final String first = "#xini 1\n#scripts allow\n#module base\nscript { pub fn f() -> int = 1; }\n";
        final String second = first.replace("= 1", "= 2");
        this.write("a.xini", first);
        this.write("a2.xini", second);
        this.write("e.xini", "#xini 1\n#scripts allow\n#ifdef PROD\n#include 'a.xini'\n#else\n#include 'a2.xini'\n"
                + "#endif\nk = ${ base::f() }\n");
        try (LspTestClient client = this.start()) {
            client.open(this.uri("a.xini"), "xini", first);
            client.open(this.uri("a2.xini"), "xini", second);

            for (final String file : List.of("a.xini", "a2.xini")) {
                final RpcResponse answer = this.rename(client, file, file.equals("a.xini") ? first : second, "f()",
                        "life");
                assertThat(answer.error()).as(file).isNotNull();
                assertThat(Objects.requireNonNull(answer.error()).message()).as(file).isEqualTo("`f` also stands in "
                        + "the file that is included here, and this branch is not active, so its meaning is not known. "
                        + "(e.xini:4:10)");
            }
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a file that uses the name and is included beside its declaration only under a condition refuses")
    void refusesAnInactiveReader() throws IOException {
        this.write("base.xini", BASE);
        this.write("prod.xini", "#xini 1\n#scripts allow\n#include 'more.xini'\n");
        this.write("more.xini", "#xini 1\n#scripts allow\na = ${ base::spawn() }\n");
        this.write("free.xini", "#xini 1\n#scripts allow\n; spawn\nspawn = spawn\n");
        this.write("top.xini", HEAD + "#ifdef FREE\n#include 'free.xini'\n#endif\n");
        try (LspTestClient client = this.start()) {
            client.open(this.uri("base.xini"), "xini", BASE);
            assertThat(this.renamed(client, "base.xini", BASE, "spawn", "born")).containsOnlyKeys("base.xini");
            assertThat(client.shutdownAndExit()).isZero();
        }

        this.write("top.xini", HEAD + "#if PROD\n#include 'prod.xini'\n#endif\n");
        try (LspTestClient client = this.start()) {
            client.open(this.uri("base.xini"), "xini", BASE);
            final RpcResponse answer = this.rename(client, "base.xini", BASE, "spawn", "born");
            assertThat(answer.error()).isNotNull();
            assertThat(Objects.requireNonNull(answer.error()).message()).endsWith("(top.xini:5:10)");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a new name that a condition makes a symbol is refused in every file that would share it")
    void refusesASymbolOfAnInactiveBranch() throws IOException {
        final String start = "#xini 1\n#scripts allow\n#ifdef PROD\n#define life 3\n#endif\n";
        final String own = start + "script { const x: int = 1; }\nk = ${ x }\n";
        final String unit = start + "unit Span { s = 1 }\nk: Span = 2s\n";
        final String apart = start + "#include 'base.xini'\nk = ${ base::spawn() }\n";
        this.write("own.xini", own);
        this.write("unit.xini", unit);
        this.write("base.xini", BASE);
        this.write("apart.xini", apart);
        try (LspTestClient client = this.start()) {
            client.open(this.uri("own.xini"), "xini", own);
            client.open(this.uri("unit.xini"), "xini", unit);
            client.open(this.uri("base.xini"), "xini", BASE);
            final String reason = "`life` is a symbol in this branch, and nothing else in the file can have its name, "
                    + "so nothing was renamed.";

            assertThat(this.refused(client, "own.xini", own, "x: int", "life")).startsWith(reason);
            assertThat(this.refused(client, "unit.xini", unit, "Span", "life")).startsWith(reason);
            // behind its module the name stands apart from the symbol
            assertThat(this.renamed(client, "base.xini", BASE, "spawn", "life")).containsOnlyKeys("apart.xini",
                    "base.xini");
            assertThat(client.shutdownAndExit()).isZero();
        }

        this.write("apart.xini", start + "#include 'base.xini'\nscript { use base::spawn; }\nk = ${ spawn() }\n");
        try (LspTestClient client = this.start()) {
            client.open(this.uri("base.xini"), "xini", BASE);
            assertThat(this.refused(client, "base.xini", BASE, "spawn", "life")).startsWith("`life` is a symbol")
                    .endsWith("(apart.xini:4:9)");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    @DisplayName("a closed data file, a closed folder, a link outside and backups are in nobody's way")
    void ignoresWhatNobodyIncludes(@NotNull @TempDir final Path outside) throws IOException {
        this.write("base.xini", BASE);
        this.write("top.xini", HEAD + "a = ${ base::spawn() }\n");
        this.write("players.dat", "spawn");
        this.write("data/world.dat", "spawn");
        Files.writeString(outside.resolve("far.xini"), HEAD);
        Files.createSymbolicLink(this.folder.resolve("shared"), outside);
        for (final String end : List.of(".bak", ".orig", ".rej", ".tmp", ".swp", "~", ".BAK")) {
            this.write("top.xini" + end, HEAD + "a = ${ base::spawn() }\n");
        }
        final Set<PosixFilePermission> before = Files.getPosixFilePermissions(this.folder.resolve("data"));
        Files.setPosixFilePermissions(this.folder.resolve("players.dat"), Set.of());
        Files.setPosixFilePermissions(this.folder.resolve("data"), Set.of());
        try (LspTestClient client = this.start()) {
            assumeFalse(Files.isReadable(this.folder.resolve("players.dat")), "this user may read every file");
            client.open(this.uri("base.xini"), "xini", BASE);
            assertThat(this.renamed(client, "base.xini", BASE, "spawn", "born")).isEqualTo(Map.of(
                    "base.xini", BASE.replace("spawn", "born"), "top.xini", HEAD + "a = ${ base::born() }\n"));

            this.write("user.xini", "#xini 1\n#include 'players.dat'\n");
            assertThat(this.refused(client, "base.xini", BASE, "spawn", "born")).startsWith("`"
                    + this.folder.resolve("players.dat") + "` may use this name and cannot be read");

            this.write("user.xini", "#xini 1\n#include 'data/world.dat'\n");
            assertThat(this.refused(client, "base.xini", BASE, "spawn", "born")).startsWith("`"
                    + this.folder.resolve("data") + "` may use this name and cannot be read");

            this.write("user.xini", "#xini 1\n#include 'top.xini.bak'\n");
            assertThat(this.refused(client, "base.xini", BASE, "spawn", "born")).startsWith("`"
                    + this.folder.resolve("top.xini.bak") + "` may use this name and cannot be read");

            this.write("user.xini", "#xini 1\n");
            this.write("closed.xini", HEAD);
            Files.setPosixFilePermissions(this.folder.resolve("closed.xini"), Set.of());
            assertThat(this.refused(client, "base.xini", BASE, "spawn", "born")).startsWith("`"
                    + this.folder.resolve("closed.xini") + "` may use this name and cannot be read");
            assertThat(client.shutdownAndExit()).isZero();
        } finally {
            Files.setPosixFilePermissions(this.folder.resolve("data"), before);
        }
    }

    @Test
    @DisplayName("a file that a condition includes can be renamed when the name means nothing else on the other side")
    void changesBehindAnInactiveInclude() throws IOException {
        final String prod = "#xini 1\n#scripts allow\n#module prod\nscript {\n    pub fn limit(total: int) -> int "
                + "= total;\n    fn twice() -> int = limit(2);\n}\n[prod]\nmost = ${ limit(3) }\n";
        final String own = "#xini 1\n#scripts allow\n#include 'prod.xini'\nk = ${ prod::limit(4) }\n";
        final String server = "#xini 1\n#scripts allow\n#define ENV \"test\"\n#include 'a.xini'\n"
                + "#if ENV == \"prod\"\n#include 'prod.xini'\n#endif\nport = 1\n";
        final String first = "#xini 1\n#scripts allow\n#module a\nscript { fn total() -> int = 1; "
                + "pub fn sum() -> int = total(); }\n";
        this.write("prod.xini", prod);
        this.write("own.xini", own);
        this.write("server.xini", server);
        this.write("a.xini", first);
        try (LspTestClient client = this.start()) {
            client.open(this.uri("prod.xini"), "xini", prod);
            client.open(this.uri("a.xini"), "xini", first);

            assertThat(this.renamed(client, "prod.xini", prod, "limit", "most")).isEqualTo(Map.of(
                    "prod.xini", prod.replace("limit", "most"), "own.xini", own.replace("limit", "most")));
            assertThat(this.renamed(client, "prod.xini", prod, "twice", "double")).isEqualTo(Map.of(
                    "prod.xini", prod.replace("twice", "double")));
            assertThat(this.renamed(client, "a.xini", first, "total", "all")).isEqualTo(Map.of(
                    "a.xini", first.replace("total", "all")));
            assertThat(this.renamed(client, "a.xini", first, "sum", "all")).isEqualTo(Map.of(
                    "a.xini", first.replace("sum", "all")));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a use without a known meaning behind an inactive include refuses, as a value and as an import too")
    void refusesUnknownUsesBehindAnInactiveInclude() throws IOException {
        final String base = "#xini 1\n#scripts allow\n#module base\nscript { enum Mode { Slow, Fast } "
                + "pub fn spawn() -> int = 1; }\nmode: Mode = Slow\n";
        this.write("base.xini", base);
        this.write("top.xini", HEAD + "#ifdef PROD\n#include 'prod.xini'\n#endif\n");
        this.write("prod.xini", "#xini 1\nmode = Fast\n");
        try (LspTestClient client = this.start()) {
            client.open(this.uri("base.xini"), "xini", base);
            assertThat(this.refused(client, "base.xini", base, "Fast", "Quick")).endsWith("(top.xini:5:10)");
            assertThat(client.shutdownAndExit()).isZero();
        }

        this.write("prod.xini", "#xini 1\n#scripts allow\nscript { use base::spawn; }\na = ${ spawn() }\n");
        try (LspTestClient client = this.start()) {
            client.open(this.uri("base.xini"), "xini", base);
            assertThat(this.refused(client, "base.xini", base, "spawn", "born")).endsWith("(top.xini:5:10)");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a public item of a file that is a module only under a condition is searched in every file")
    void searchesForAConditionalModule() throws IOException {
        final String base = "#xini 1\n#scripts allow\n#ifdef PROD\n#module base\n#endif\n"
                + "script { pub fn spawn() -> int = 1; }\npub unit Ticks { t = 1 }\n";
        this.write("base.xini", base);
        this.write("top.xini", HEAD + "a = ${ base::spawn() }\nb: base::Ticks = 1t\n");
        try (LspTestClient client = this.start()) {
            client.open(this.uri("base.xini"), "xini", base);
            assertThat(this.refused(client, "base.xini", base, "spawn", "born")).endsWith("(top.xini:4:14)");
            assertThat(this.refused(client, "base.xini", base, "Ticks", "Span")).endsWith("(top.xini:5:10)");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    @DisplayName("a private helper of an ordinary project changes, whatever else lies in the project")
    void changesAPrivateHelperOfAProject(@NotNull @TempDir final Path outside) throws IOException {
        final String shop = "#xini 1\n#scripts allow\n#module shop\n#ifdef PROD\n#define SALE 1\n#endif\n"
                + "script {\n    fn half(total: int) -> int = total / 2;\n"
                + "    pub fn price(total: int) -> int = half(total) + 1;\n}\n"
                + "#ifdef PROD\nleast = 5\n#endif\nmost = ${ half(80) }\n";
        final String tax = "#xini 1\n#scripts allow\n#module tax\nscript { fn half() -> int = 5; "
                + "pub fn rate() -> int = half(); }\n";
        this.write("shop.xini", shop);
        this.write("tax.xini", tax);
        this.write("server.xini", "#xini 1\n#scripts allow\n#include 'shop.xini'\n#include 'tax.xini'\n"
                + "#ifdef PROD\n#include 'prod.xini'\n#endif\nk = ${ shop::price(4) + tax::rate() }\n");
        this.write("prod.xini", "#xini 1\n#scripts allow\nscript { fn cut(half: int) -> int = half; }\n"
                + "[prod]\nhalf = ${ cut(1) }\n");
        this.write("players.ini", "[players]\nhalf=1\n");
        this.write("shop.xini.bak", shop);
        this.write("notes/half.md", "half");
        this.write("huge.xini", "; " + "x".repeat(1_048_576));
        this.write("data/world.xini", shop);
        this.write("data/world.dat", "half");
        Files.writeString(outside.resolve("far.xini"), shop);
        Files.createSymbolicLink(this.folder.resolve("shared"), outside);
        Files.createSymbolicLink(this.folder.resolve("far.xini"), outside.resolve("far.xini"));
        final Set<PosixFilePermission> before = Files.getPosixFilePermissions(this.folder.resolve("data"));
        Files.setPosixFilePermissions(this.folder.resolve("data"), Set.of());
        try (LspTestClient client = this.start()) {
            assumeFalse(Files.isReadable(this.folder.resolve("data")), "this user may read every file");
            client.open(this.uri("shop.xini"), "xini", shop);
            assertThat(this.renamed(client, "shop.xini", shop, "half", "part")).isEqualTo(Map.of(
                    "shop.xini", shop.replace("half", "part")));
            assertThat(client.shutdownAndExit()).isZero();
        } finally {
            Files.setPosixFilePermissions(this.folder.resolve("data"), before);
        }
    }

    @Test
    @DisplayName("a file of any extension that includes the name's file changes, also in a hidden folder")
    void changesFilesOfEveryName() throws IOException {
        final String reader = "k = ${ base::spawn() }\n";
        this.write("base.xini", BASE);
        this.write("b.conf", HEAD + reader);
        this.write(".config/b.xini", HEAD.replace("base", "../base") + reader);
        this.write("mid.conf", HEAD);
        this.write("top.xini", HEAD.replace("base.xini", "mid.conf") + reader);
        this.write("build/b.xini", HEAD.replace("base", "../base") + reader);
        this.write("main.c", "#include 'base.xini'\n#include <spawn.h>\n");
        try (LspTestClient client = this.start()) {
            client.open(this.uri("base.xini"), "xini", BASE);

            assertThat(this.renamed(client, "base.xini", BASE, "spawn", "born")).isEqualTo(Map.of(
                    "base.xini", BASE.replace("spawn", "born"),
                    "b.conf", HEAD + "k = ${ base::born() }\n",
                    ".config/b.xini", HEAD.replace("base", "../base") + "k = ${ base::born() }\n",
                    "top.xini", HEAD.replace("base.xini", "mid.conf") + "k = ${ base::born() }\n"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("the editor gets the name to edit, a refusal for a foreign name and a word about the application")
    void tellsTheEditor() throws IOException {
        this.write("base.xini", BASE);
        try (LspTestClient client = this.start()) {
            client.open(this.uri("base.xini"), "xini", BASE);

            final RpcResponse own = client.requestRaw("textDocument/prepareRename",
                    this.caret("base.xini", BASE, BASE.indexOf("sec")).build());
            assertThat(own.result()).hasToString("{\"range\":{\"start\":{\"line\":4,\"character\":24},"
                    + "\"end\":{\"line\":4,\"character\":27}},\"placeholder\":\"sec\"}");
            final RpcResponse foreign = client.requestRaw("textDocument/prepareRename",
                    this.caret("base.xini", BASE, BASE.indexOf("int")).build());
            assertThat(Objects.requireNonNull(foreign.error()).message())
                    .isEqualTo("`int` belongs to the standard library and cannot be renamed.");
            assertThat(this.renamed(client, "base.xini", BASE, "sec", "round")).hasSize(1);
            assertThat(client.awaitNotification("window/showMessage").params()).hasToString("{\"type\":3,\"message\":"
                    + "\"Renamed in 1 file. Your application may use this name too; change it there as well.\"}");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Renames a name and applies the edit to the files.
     *
     * @param client the client
     * @param file the file with the caret
     * @param text its text
     * @param oldName the name to change; the caret stands at its first place
     * @param newName the new name
     * @return the texts of the changed files, a closed one with its byte order mark
     * @throws IOException if a file cannot be read
     */
    @NotNull
    private Map<String, String> renamed(@NotNull final LspTestClient client, @NotNull final String file,
                                        @NotNull final String text, @NotNull final String oldName,
                                        @NotNull final String newName) throws IOException {
        final RpcResponse answer = this.rename(client, file, text, oldName, newName);
        assertThat(answer.error()).isNull();
        final Map<String, String> result = new TreeMap<>();
        for (final JsonObject change : objects(answer.result(), "documentChanges")) {
            final String uri = JsonFields.require(JsonFields.requireObject(
                    JsonFields.require(change, "textDocument", JsonCodecs.RAW)), "uri", JsonCodecs.STRING);
            final String name = uri.substring(this.uri("").length());
            final String whole = name.equals(file) ? text : Files.readString(this.folder.resolve(name));
            final String mark = whole.startsWith("\uFEFF") ? "\uFEFF" : "";
            result.put(name, mark + apply(whole.substring(mark.length()), objects(change, "edits")));
        }
        return result;
    }

    /**
     * Asks for a rename that is refused.
     *
     * @param client the client
     * @param file the file with the caret
     * @param text its text
     * @param oldName the text at the caret
     * @param newName the new name
     * @return the message
     */
    @NotNull
    private String refused(@NotNull final LspTestClient client, @NotNull final String file,
                           @NotNull final String text, @NotNull final String oldName,
                           @NotNull final String newName) {
        final RpcResponse answer = this.rename(client, file, text, oldName, newName);
        assertThat(answer.error()).as("renaming %s in %s", oldName, file).isNotNull();
        return Objects.requireNonNull(answer.error()).message();
    }

    /**
     * Writes changes into a text.
     *
     * @param text the text
     * @param edits the changes as they were sent
     * @return the changed text
     */
    @NotNull
    private static String apply(@NotNull final String text, @NotNull final List<JsonObject> edits) {
        final List<JsonObject> last = new ArrayList<>(edits);
        last.sort(Comparator.comparingInt((JsonObject edit) -> offset(text, edit, "start")).reversed());
        final StringBuilder result = new StringBuilder(text);
        for (final JsonObject edit : last) {
            result.replace(offset(text, edit, "start"), offset(text, edit, "end"),
                    JsonFields.require(edit, "newText", JsonCodecs.STRING));
        }
        return result.toString();
    }

    /**
     * Finds one end of a change.
     *
     * @param text the text
     * @param edit the change
     * @param end the name of the end
     * @return its offset
     */
    private static int offset(@NotNull final String text, @NotNull final JsonObject edit, @NotNull final String end) {
        final JsonObject position = JsonFields.requireObject(JsonFields.require(JsonFields.requireObject(
                JsonFields.require(edit, "range", JsonCodecs.RAW)), end, JsonCodecs.RAW));
        int start = 0;
        for (int line = JsonFields.require(position, "line", JsonCodecs.INT); line > 0; line--) {
            start = text.indexOf('\n', start) + 1;
        }
        return start + JsonFields.require(position, "character", JsonCodecs.INT);
    }

    /**
     * Reads a member that is an array of objects.
     *
     * @param object the object
     * @param name the name of the member
     * @return the elements
     */
    @NotNull
    private static List<JsonObject> objects(@NotNull final JsonValue object, @NotNull final String name) {
        return JsonFields.require(JsonFields.requireObject(object), name, JsonCodecs.listOf(JsonCodecs.RAW)).stream()
                .map(JsonFields::requireObject).toList();
    }

    /**
     * Asks for a rename.
     *
     * @param client the client
     * @param file the file with the caret
     * @param text its text
     * @param oldName the name to change; the caret stands at its first place
     * @param newName the new name
     * @return the answer
     */
    @NotNull
    private RpcResponse rename(@NotNull final LspTestClient client, @NotNull final String file,
                               @NotNull final String text, @NotNull final String oldName,
                               @NotNull final String newName) {
        return client.requestRaw("textDocument/rename",
                this.caret(file, text, text.indexOf(oldName)).put("newName", newName).build());
    }

    /**
     * Starts the parameters of a request at a caret.
     *
     * @param file the file
     * @param text its text
     * @param offset the caret
     * @return the parameters so far
     */
    @NotNull
    private JsonObject.Builder caret(@NotNull final String file, @NotNull final String text, final int offset) {
        final String before = text.substring(0, offset);
        return JsonObject.builder()
                .put("textDocument", JsonObject.builder().put("uri", this.uri(file)).build())
                .put("position", JsonObject.builder().put("line", (int) before.chars().filter(c -> c == '\n').count())
                        .put("character", offset - before.lastIndexOf('\n') - 1).build());
    }

    /**
     * Starts a server on the workspace.
     *
     * @return the client
     */
    @NotNull
    private LspTestClient start() {
        final LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(20));
        client.initialize(new LspInitializeParams(null, null, null, null, ClientCapabilityPresets.vscodeLike(), null,
                null, List.of(new LspWorkspaceFolder(ResourceId.file(this.folder).canonical(), "w"))));
        return client;
    }

    /**
     * Writes a file of the workspace.
     *
     * @param name its path
     * @param text its text
     * @throws IOException if it cannot be written
     */
    private void write(@NotNull final String name, @NotNull final String text) throws IOException {
        final Path file = this.folder.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    /**
     * Returns the address of a file.
     *
     * @param name its path, empty for the folder with a slash at its end
     * @return the address
     */
    @NotNull
    private String uri(@NotNull final String name) {
        return ResourceId.file(this.folder).canonical() + '/' + name;
    }
}
