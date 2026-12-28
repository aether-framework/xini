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

import de.splatgames.aether.xini.audit.XiniAudit;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves how a load treats the modules of the standard library that a file includes.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(120)
class LibraryIncludeLoadTest {

    @Test
    @DisplayName("the audit row of a refused prefixed include carries the code of the diagnostic")
    void auditCodesMatchDiagnostics() {
        final XiniLoader loader = Xini.loader().build();
        for (final String[] row : new String[][] {
                {"1.1", "xini:unit", "XINI1418"}, {"1.1", "XINI:units", "XINI1420"},
                {"1.1", "xini:units/length", "XINI1420"}, {"1.1", "xini:", "XINI1420"},
                {"1.1", "acme:base.xini", "XINI1419"}, {"1.0", "xini:units", "XINI1417"},
                {"1.0", "acme:base.xini", "XINI1401"}}) {
            final XiniSource source = XiniSource.text("app.xini",
                    "#xini " + row[0] + "\n#include '" + row[1] + "'\n");
            assertThat(loader.tryLoad(source).codes()).as(row[1]).containsExactly(row[2]);
            assertThat(loader.audit(source).includes()).as(row[1])
                    .extracting(XiniAudit.IncludeEdge::code).containsExactly(row[2]);
        }
    }

    @Test
    @DisplayName("a load that grants no script execution reports nothing inside a library module")
    void reportsNothingInsideTheLibrary() {
        final XiniSource source = XiniSource.text("app.xini",
                "#xini 1.1\n#scripts allow\n#include 'xini:checks'\n#include 'xini:units'\n[s]\na = 1\n");
        for (final ScriptMode mode : List.of(ScriptMode.DENY, ScriptMode.TEXT)) {
            final XiniLoadResult result = Xini.loader().scripts(mode).build().tryLoad(source);
            assertThat(result.codes()).as(mode.keyword()).containsExactly("XINI0241");
            assertThat(result.render()).doesNotContain("xini:checks:");
        }
    }

    @Test
    @DisplayName("library modules count toward no file or byte limit of the host")
    void libraryModulesCountTowardNoLimit() {
        final XiniSource source = XiniSource.text("app.xini",
                "#xini 1.1\n#include 'xini:units'\n#include 'xini:checks'\n");
        for (final XiniLimits limits : List.of(XiniLimits.defaults().withMaxFiles(1),
                XiniLimits.defaults().withMaxFileBytes(200),
                XiniLimits.defaults().withMaxFileBytes(200).withMaxTotalBytes(200))) {
            assertThat(Xini.loader().limits(limits).build().tryLoad(source).codes()).as(limits.toString()).isEmpty();
        }
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("b.xini", "#xini 1.1\nb = 2\n"));
        final XiniLoader two = Xini.loader().files(files).limits(XiniLimits.defaults().withMaxFiles(2)).build();
        assertThat(two.tryLoad(XiniSource.text("app.xini",
                "#xini 1.1\n#include 'xini:units'\n#include 'b.xini'\n")).codes()).isEmpty();
    }

    @Test
    @DisplayName("a host lowers the mode of a library module by its name, and a directory grant does not reach it")
    void scriptGrantsOfALibraryModule(@NotNull @TempDir final Path directory) throws IOException {
        final Path file = Files.writeString(directory.resolve("app.xini"), """
                #xini 1.1
                #scripts allow
                #include 'xini:checks'
                [s]
                p = 2000
                check c = xini.checks::unprivileged(self.p)
                """);
        assertThat(Xini.loader().scripts(ScriptMode.ALLOW).build().tryLoad(file).codes()).isEmpty();
        assertThat(Xini.loader().scripts(ScriptMode.ALLOW).scriptsForModule("xini.checks", ScriptMode.DENY)
                .build().tryLoad(file).codes()).containsExactly("XINI2204");
        assertThat(Xini.loader().root(directory).scriptsBelow(directory, ScriptMode.ALLOW).build()
                .tryLoad(file).codes()).containsExactly("XINI2204");
    }

    @Test
    @DisplayName("a reason of a check function never shows the value of a secret key")
    void reasonsNeverShowSecrets() {
        final XiniLoader loader = Xini.loader().scripts(ScriptMode.ALLOW).build();
        for (final String call : List.of("ordered(self.pw, 1)", "distinct_ports([self.pw, self.pw])",
                "non_empty([self.name, \"\"])")) {
            final XiniLoadResult result = loader.tryLoad(XiniSource.text("app.xini",
                    "#xini 1.1\n#scripts allow\n#include 'xini:checks'\n[s]\nsecret pw: int = 987654\n"
                            + "secret name = \"hunter2\"\ncheck c = xini.checks::" + call + "\n"));
            assertThat(result.codes()).as(call).containsExactly("XINI3022");
            assertThat(result.render()).as(call).doesNotContain("987654", "hunter2", "occurs", "above", "element");
        }
        final XiniConfig config = loader.load(XiniSource.text("app.xini",
                "#xini 1.1\n#scripts allow\n#include 'xini:checks'\n[s]\nsecret pw: int = 987654\n"
                        + "secret fn f() -> Result<(), string> = xini.checks::ordered(self.pw, 1)\n"));
        assertThat(config.function("s.f").tryCall().render()).contains("***").doesNotContain("987654", "above");
    }

    @Test
    @DisplayName("the help for a part of an always loaded module does not ask for an include")
    void helpForAPartOfAnAlwaysLoadedModule() {
        final XiniLoadResult result = Xini.loader().build().tryLoad(XiniSource.text("app.xini",
                "#xini 1.1\n#include 'xini:prelude/core/display'\n"));
        assertThat(result.codes()).containsExactly("XINI1420");
        assertThat(result.render()).contains("`xini:prelude` is always loaded; remove the include")
                .doesNotContain("include the module");
    }

    @Test
    @DisplayName("the version of the including file decides whether it may include the library")
    void versionsDoNotMix() {
        final XiniLoader old = Xini.loader().files(XiniMemoryFiles.of(Map.of(
                "old.xini", "#xini 1\n#include 'xini:units'\n"))).build();
        assertThat(old.tryLoad(XiniSource.text("app.xini", "#xini 1.1\n#include 'old.xini'\n")).codes())
                .containsExactly("XINI1417");
        final XiniLoader later = Xini.loader().files(XiniMemoryFiles.of(Map.of(
                "new.xini", "#xini 1.1\n#include 'xini:units'\n"))).build();
        assertThat(later.tryLoad(XiniSource.text("app.xini", "#xini 1\n#include 'new.xini'\n")).codes()).isEmpty();
    }

    @Test
    @DisplayName("a module included twice and through two files is read once")
    void diamondAndDoubleInclude() {
        final XiniLoader loader = Xini.loader().files(XiniMemoryFiles.of(Map.of(
                "a.xini", "#xini 1.1\n#include 'xini:units'\n",
                "b.xini", "#xini 1.1\n#include 'xini:units'\n"))).build();
        final XiniSource source = XiniSource.text("app.xini",
                "#xini 1.1\n#include 'a.xini'\n#include 'b.xini'\n#include 'xini:units'\n#include 'xini:units'\n"
                        + "[s]\nwidth: xini.units::Length = 2m\n");
        // the same warnings as for any file that is included twice
        assertThat(loader.tryLoad(source).codes()).containsExactlyInAnyOrder("XINI1410", "XINI1411");
        assertThat(loader.audit(source).files()).extracting(XiniFile::name).containsOnlyOnce("xini:units");
    }

    @Test
    @DisplayName("a save writes the root byte for byte and never a library module")
    void savesOnlyTheRoot(@NotNull @TempDir final Path directory) throws IOException {
        final String text = "#xini 1.1\r\n#include 'xini:units'\r\n[s]\r\nwidth: xini.units::Length = 2m\r\n"
                + "n = 1\r\n";
        final Path file = Files.writeString(directory.resolve("app.xini"), text);
        final XiniConfig config = Xini.loader().build().load(file);
        config.set("s.n", 7);
        config.save();
        assertThat(Files.readAllBytes(file))
                .isEqualTo(text.replace("n = 1", "n = 7").getBytes(StandardCharsets.UTF_8));
        try (var listed = Files.list(directory)) {
            assertThat(listed).containsExactly(file);
        }
    }

    @Test
    @DisplayName("a name of the library in another case reaches nothing")
    void namesOfTheLibraryAreCaseSensitive() {
        for (final String name : List.of("XINI.units::Length", "xini.Units::Length")) {
            assertThat(Xini.loader().build().tryLoad(XiniSource.text("app.xini",
                    "#xini 1.1\n#include 'xini:units'\n[s]\nwidth: " + name + " = 2m\n")).hasErrors())
                    .as(name).isTrue();
        }
    }
}
