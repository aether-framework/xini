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

package de.splatgames.aether.xini.examples.howto;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.exception.XiniReadOnlyException;
import de.splatgames.aether.xini.read.XiniRender;
import de.splatgames.aether.xini.cli.XiniMain;
import de.splatgames.aether.xini.examples.tutorial.SampleFiles;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.export.XiniExport;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Loads every sample file of the how-to pages, one test per page directory below {@code examples/howto/}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HowToSamplesTest {

    /**
     * The class-path folder that holds one sub-folder per how-to page.
     */
    private static final String BASE = "/examples/howto/";

    /**
     * The clear value of the sample password, which no view but the typed getter may show.
     */
    private static final String PASSWORD = "change-me";

    /**
     * Directory the sample files are copied into.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("howto/types: declared types read, and a wrong value is an error")
    void types() {
        final Path config = SampleFiles.copy(this.tempDir.resolve("ok"), BASE + "types/config/", "server.xini");
        final XiniLoadResult result = Xini.tryLoad(config.resolve("server.xini"));
        assertEquals(List.of(), result.codes());
        final XiniConfig loaded = result.configOrThrow();
        assertEquals(List.of("0.0.0.0", 8080, "Welcome aboard"), List.of(loaded.getString("server.host"),
                loaded.getInt("server.port"), loaded.getString("server.motd")));

        final Path wrong = SampleFiles.copy(this.tempDir.resolve("wrong"), BASE + "types/wrong/config/",
                "server.xini");
        final XiniLoadResult refused = Xini.tryLoad(wrong.resolve("server.xini"));
        assertTrue(refused.hasErrors());
        assertEquals(List.of("XINI1102"), refused.codes());
        // the page shows what the check prints from the project directory
        final Path project = SampleFiles.copy(this.tempDir.resolve("types-cli"), BASE + "types/wrong/",
                "config/server.xini");
        assertEquals(SampleFiles.read(BASE + "types/wrong/error.txt"), cliCheck(project, 1));
    }

    @Test
    @DisplayName("howto/units: typed ticks are counted, and an untyped 40t stays text with the lint XINI1032")
    void units() {
        final Path config = SampleFiles.copy(this.tempDir, BASE + "units/config/", "gameplay.xini");
        final XiniLoadResult result = Xini.tryLoad(config.resolve("gameplay.xini"));
        assertEquals(List.of("XINI1032"), result.codes());
        assertFalse(result.hasErrors());
        final XiniConfig loaded = result.configOrThrow();
        assertEquals(60L, loaded.getQuantity("gameplay.respawn").count());
        assertEquals(12_000L, loaded.getQuantity("gameplay.payday").count());
        assertEquals("40t", loaded.getString("gameplay.delay"));
        assertEquals("string", loaded.entry("gameplay.delay").type().name());
        // the page shows what the check prints from the project directory
        final Path project = SampleFiles.copy(this.tempDir.resolve("cli"), BASE + "units/", "config/gameplay.xini");
        assertEquals(SampleFiles.read(BASE + "units/warning.txt"), cliCheck(project, 0));
    }

    @Test
    @DisplayName("howto/lists: comma text stays text, admins and ports become lists, limits a map, bare names fail")
    void lists() throws IOException {
        final Path before = SampleFiles.copy(this.tempDir.resolve("before"), BASE + "lists/before/config/",
                "server.xini");
        final XiniLoadResult text = Xini.tryLoad(before.resolve("server.xini"));
        assertEquals(List.of(), text.codes());
        assertEquals("ada, grace", text.configOrThrow().getString("server.admins"));
        assertEquals("string", text.configOrThrow().entry("server.admins").type().name());

        final Path config = SampleFiles.copy(this.tempDir.resolve("ok"), BASE + "lists/config/", "server.xini");
        final XiniLoadResult result = Xini.tryLoad(config.resolve("server.xini"));
        assertEquals(List.of(), result.codes());
        final XiniConfig loaded = result.configOrThrow();
        assertEquals(List.of("ada", "grace"), loaded.getList("server.admins", String.class));
        assertEquals(List.of(8080, 8443), loaded.getList("server.ports", Integer.class));
        assertEquals(Map.of("chat_per_minute", 30, "uploads_per_hour", 10),
                loaded.getMap("server.limits", Integer.class));

        final Path wrong = SampleFiles.copy(this.tempDir.resolve("wrong"), BASE + "lists/wrong/config/",
                "server.xini");
        final XiniLoadResult refused = Xini.tryLoad(wrong.resolve("server.xini"));
        assertTrue(refused.hasErrors());
        assertEquals(List.of("XINI1011", "XINI1011"), refused.codes());
        // the page shows what the check prints from the project directory
        final Path project = SampleFiles.copy(this.tempDir.resolve("wrong-cli"), BASE + "lists/wrong/",
                "config/server.xini");
        assertEquals(SampleFiles.read(BASE + "lists/wrong/error.txt"), cliCheck(project, 1));

        // the page checks the good file and exports it to JSON
        final Path good = SampleFiles.copy(this.tempDir.resolve("good-cli"), BASE + "lists/", "config/server.xini");
        assertEquals("", cliCheck(good, 0));
        assertEquals(SampleFiles.read(BASE + "lists/server.json"), cliExport(good, "server.json"));
    }

    @Test
    @DisplayName("howto/secrets: the password is masked in every view but the typed getter")
    void secrets() throws IOException {
        final Path config = SampleFiles.copy(this.tempDir, BASE + "secrets/config/", "database.xini");
        final XiniLoadResult result = Xini.tryLoad(config.resolve("database.xini"));
        assertEquals(List.of(), result.codes());
        final XiniConfig loaded = result.configOrThrow();
        final String json = loaded.snapshot().export(XiniExport.json());
        assertFalse(json.contains(PASSWORD), "the export masks the password");
        assertFalse(String.valueOf(loaded.entry("database.password")).contains(PASSWORD), "the entry is masked");
        assertFalse(String.valueOf(loaded).contains(PASSWORD), "the configuration is masked");
        assertTrue(loaded.entry("database.password").value() instanceof XiniValue.Secret);
        assertEquals(PASSWORD.length(), loaded.getString("database.password").length());
        assertTrue(PASSWORD.equals(loaded.getString("database.password")), "the typed getter reveals it");
        assertEquals("***", loaded.entry("database.password").value().text());

        // the file before the step: the password is an ordinary string
        final Path plain = SampleFiles.copy(this.tempDir.resolve("plain"), BASE + "secrets/plain/config/",
                "database.xini");
        final XiniLoadResult before = Xini.tryLoad(plain.resolve("database.xini"));
        assertEquals(List.of(), before.codes());
        assertFalse(before.configOrThrow().entry("database.password").value() instanceof XiniValue.Secret);

        // the page exports the directory on the command line and shows the masked JSON
        final Path work = SampleFiles.copy(this.tempDir.resolve("cli"), BASE + "secrets/", "config/database.xini");
        final StringBuilder out = new StringBuilder();
        final StringBuilder err = new StringBuilder();
        final int status = XiniMain.run(List.of("export", "--format", "json", "-o", "build/config-json", "config"),
                out, err, work);
        assertEquals(0, status, () -> "out: " + out + " err: " + err);
        assertEquals(SampleFiles.read(BASE + "secrets/database.json"),
                Files.readString(work.resolve("build/config-json/database.json"), StandardCharsets.UTF_8));

        // a modifier in another letter case is unknown, and the report still masks the value
        final Path wrong = SampleFiles.copy(this.tempDir.resolve("wrong"), BASE + "secrets/wrong/config/",
                "database.xini");
        final XiniLoadResult refused = Xini.tryLoad(wrong.resolve("database.xini"));
        assertTrue(refused.hasErrors());
        assertEquals(List.of("XINI1300"), refused.codes());
        assertFalse(refused.render(XiniRender.plain()).contains(PASSWORD), "the report masks the password");
        // the check prints no text of the line, so neither the value nor the misspelt modifier appears
        final Path wrongProject = SampleFiles.copy(this.tempDir.resolve("wrong-cli"), BASE + "secrets/wrong/",
                "config/database.xini");
        final String report = cliCheck(wrongProject, 1);
        assertTrue(report.startsWith("error[XINI1300]: unknown modifier"), report);
        assertFalse(report.contains(PASSWORD), "the check masks the password");
        assertFalse(report.contains("Secret password"), "the check prints no text of the line");
    }

    @Test
    @DisplayName("howto/scripts: max_players is computed only when the host grants scripts")
    void scripts() {
        final Path config = SampleFiles.copy(this.tempDir, BASE + "scripts/config/", "server.xini");
        final XiniConfig granted = Xini.loader().scripts(ScriptMode.ALLOW).load(config.resolve("server.xini"));
        assertEquals(64, granted.getInt("server.max_players"));

        final XiniLoadResult denied = Xini.tryLoad(config.resolve("server.xini"));
        assertEquals(List.of("XINI0241", "XINI2015"), denied.codes());
        assertFalse(denied.hasErrors());
    }

    @Test
    @DisplayName("howto/override: local.xini changes the port, without it the default holds, a final key refuses it")
    void override() throws IOException {
        final Path withLocal = SampleFiles.copy(this.tempDir.resolve("local"), BASE + "override/config/",
                "server.xini", "defaults.xini", "local.xini");
        final XiniLoadResult result = Xini.loader().root(withLocal).build().tryLoad(withLocal.resolve("server.xini"));
        assertEquals(List.of(), result.codes());
        assertEquals(9090, result.configOrThrow().getInt("server.port"));
        assertEquals("0.0.0.0", result.configOrThrow().getString("server.host"));

        // a plain INI file overrides a typed key without a diagnostic
        final Path ini = SampleFiles.copy(this.tempDir.resolve("ini"), BASE + "override/config/", "defaults.xini");
        Files.writeString(ini.resolve("server.xini"), "#xini 1\n#include 'defaults.xini'\n#include? 'local.ini'\n",
                StandardCharsets.UTF_8);
        Files.writeString(ini.resolve("local.ini"), "[server]\nport = 9090\n", StandardCharsets.UTF_8);
        final XiniLoadResult fromIni = Xini.loader().root(ini).build().tryLoad(ini.resolve("server.xini"));
        assertEquals(List.of(), fromIni.codes());
        assertEquals(9090, fromIni.configOrThrow().getInt("server.port"));

        // the page checks, then exports the merged values of server.xini
        final Path cli = SampleFiles.copy(this.tempDir.resolve("export"), BASE + "override/", "config/server.xini",
                "config/defaults.xini", "config/local.xini");
        assertEquals("", cliCheck(cli, 0));
        assertEquals(SampleFiles.read(BASE + "override/server.json"), cliExport(cli, "server.json"));

        final Path shared = SampleFiles.copy(this.tempDir.resolve("shared"), BASE + "override/config/",
                "server.xini", "defaults.xini");
        final XiniLoadResult without = Xini.loader().root(shared).build().tryLoad(shared.resolve("server.xini"));
        assertEquals(List.of(), without.codes());
        assertEquals(8080, without.configOrThrow().getInt("server.port"));

        final Path before = SampleFiles.copy(this.tempDir.resolve("before"), BASE + "override/config/",
                "defaults.xini");
        SampleFiles.copy(before, BASE + "override/before/config/", "server.xini");
        final XiniLoadResult first = Xini.loader().root(before).build().tryLoad(before.resolve("server.xini"));
        assertEquals(List.of(), first.codes());
        assertEquals(8080, first.configOrThrow().getInt("server.port"));

        final Path locked = SampleFiles.copy(this.tempDir.resolve("final"), BASE + "override/config/",
                "server.xini");
        SampleFiles.copy(locked, BASE + "override/final/config/", "defaults.xini", "local.xini");
        final XiniLoadResult refused = Xini.loader().root(locked).build().tryLoad(locked.resolve("server.xini"));
        assertTrue(refused.hasErrors());
        assertEquals(List.of("XINI1600"), refused.codes());
        // the page shows what the check prints from the project directory
        final Path project = SampleFiles.copy(this.tempDir.resolve("final-cli"), BASE + "override/",
                "config/server.xini");
        SampleFiles.copy(project, BASE + "override/final/", "config/defaults.xini", "config/local.xini");
        assertEquals(SampleFiles.read(BASE + "override/final/error.txt"), cliCheck(project, 1));
    }

    @Test
    @DisplayName("howto/conditions: production gets more players, and an unguarded undefined ENV is XINI1721")
    void conditions() {
        final Path before = SampleFiles.copy(this.tempDir.resolve("before"), BASE + "conditions/before/config/",
                "server.xini");
        final XiniLoadResult plain = Xini.tryLoad(before.resolve("server.xini"));
        assertEquals(List.of(), plain.codes());
        assertEquals(8, plain.configOrThrow().getInt("server.max_players"));

        final Path config = SampleFiles.copy(this.tempDir, BASE + "conditions/config/", "server.xini");
        final XiniConfig production = Xini.loader().define("ENV", "production").load(config.resolve("server.xini"));
        final XiniConfig development = Xini.loader().define("ENV", "development")
                .load(config.resolve("server.xini"));
        assertEquals(List.of(256, 8), List.of(production.getInt("server.max_players"),
                development.getInt("server.max_players")));
        assertEquals(8080, production.getInt("server.port"));
        // without ENV, as in the command-line check, the guarded group takes its #else branch
        final XiniLoadResult unset = Xini.tryLoad(config.resolve("server.xini"));
        assertEquals(List.of(), unset.codes());
        assertEquals(8, unset.configOrThrow().getInt("server.max_players"));

        final Path work = SampleFiles.copy(this.tempDir.resolve("cli"), BASE + "conditions/", "config/server.xini");
        assertEquals("", cliCheck(work, 0));

        // the page runs the compiled sample, which defines ENV on the loader builder and prints the limit
        final ByteArrayOutputStream printed = new ByteArrayOutputStream();
        try (PrintStream stream = new PrintStream(printed, true, StandardCharsets.UTF_8)) {
            ConditionsHowTo.printLimit(config.resolve("server.xini"), stream);
        }
        assertEquals(SampleFiles.read(BASE + "conditions/output.txt"),
                printed.toString(StandardCharsets.UTF_8).replace(System.lineSeparator(), "\n"));

        final Path wrong = SampleFiles.copy(this.tempDir.resolve("wrong"), BASE + "conditions/wrong/config/",
                "server.xini");
        final XiniLoadResult refused = Xini.tryLoad(wrong.resolve("server.xini"));
        assertTrue(refused.hasErrors());
        assertEquals(List.of("XINI1721"), refused.codes());
        // the page shows what the check prints from the project directory
        final Path project = SampleFiles.copy(this.tempDir.resolve("wrong-cli"), BASE + "conditions/wrong/",
                "config/server.xini");
        assertEquals(SampleFiles.read(BASE + "conditions/wrong/error.txt"), cliCheck(project, 1));
        final XiniConfig hostDefined = Xini.loader().define("ENV", "production").load(wrong.resolve("server.xini"));
        assertEquals(256, hostDefined.getInt("server.max_players"));
    }

    @Test
    @DisplayName("howto/migrate: xini migrate writes the committed file, and the typed step keeps delay as text")
    void migrate() throws IOException {
        final Path work = SampleFiles.copy(this.tempDir, BASE + "migrate/", "config/server.ini");
        final StringBuilder out = new StringBuilder();
        final StringBuilder err = new StringBuilder();
        final int status = XiniMain.run(List.of("migrate", "--profile", "ini-1", "config/server.ini"), out, err,
                work);
        assertEquals(0, status, () -> "out: " + out + " err: " + err);
        assertEquals(SampleFiles.read(BASE + "migrate/migrated/config/server.xini"),
                Files.readString(work.resolve("config/server.xini"), StandardCharsets.UTF_8));
        SampleFiles.assertNoMachinePath(out + "\n" + err, work);

        final Path typed = SampleFiles.copy(this.tempDir.resolve("typed"), BASE + "migrate/typed/config/",
                "server.xini");
        final XiniLoadResult result = Xini.tryLoad(typed.resolve("server.xini"));
        assertEquals(List.of("XINI1032"), result.codes());
        final XiniConfig loaded = result.configOrThrow();
        assertEquals(60L, loaded.getQuantity("gameplay.respawn").count());
        assertEquals("40t", loaded.getString("gameplay.delay"));
        // the page shows what the check prints from the project directory
        final Path project = SampleFiles.copy(this.tempDir.resolve("typed-cli"), BASE + "migrate/typed/",
                "config/server.xini");
        assertEquals(SampleFiles.read(BASE + "migrate/typed/warning.txt"), cliCheck(project, 0));
    }

    @Test
    @DisplayName("howto/problems: every file shows its one symptom")
    void problems() {
        final List<String> files = List.of("reserved-name.xini", "unclosed-string.xini", "missing-include.xini",
                "type-mismatch.xini", "untyped-unit.xini", "script-not-granted.xini", "read-only.xini",
                "duplicate-key.xini");
        final Path config = SampleFiles.copy(this.tempDir, BASE + "problems/config/",
                files.toArray(String[]::new));
        final Map<String, List<String>> codes = new LinkedHashMap<>();
        for (final String file : files) {
            codes.put(file, load(config, file).codes());
        }
        final Map<String, List<String>> expected = new LinkedHashMap<>();
        expected.put("reserved-name.xini", List.of("XINI1211"));
        expected.put("unclosed-string.xini", List.of("XINI1000"));
        expected.put("missing-include.xini", List.of("XINI1403"));
        expected.put("type-mismatch.xini", List.of("XINI1102"));
        expected.put("untyped-unit.xini", List.of("XINI1032"));
        expected.put("script-not-granted.xini", List.of("XINI0241", "XINI2015"));
        expected.put("read-only.xini", List.of());
        expected.put("duplicate-key.xini", List.of("XINI1201"));
        assertEquals(expected, codes);

        final XiniConfig readOnly = load(config, "read-only.xini").configOrThrow();
        final XiniReadOnlyException refused = assertThrows(XiniReadOnlyException.class,
                () -> readOnly.set("server.max_players", 128));
        assertEquals("XINI4000", refused.code());
        // the page shows the headline of the refused change
        final String refusal = refused.render().lines().filter(line -> line.contains("[XINI4000]:")).findFirst()
                .orElse("");
        assertEquals(SampleFiles.read(BASE + "problems/read-only.txt"), refusal);
        for (final String file : files) {
            // the page shows the headline of the last diagnostic, which names the code and never the file
            final XiniLoadResult result = load(config, file);
            final String code = result.codes().isEmpty() ? "" : "[" + result.codes().getLast() + "]:";
            final String headline = result.render().lines().filter(line -> line.contains(code)).findFirst()
                    .orElse("");
            assertEquals(code.isEmpty(), headline.isEmpty(), file);
            SampleFiles.assertNoMachinePath(headline, config);
            if (!headline.isEmpty()) {
                // the page shows this headline as the symptom of the file
                assertEquals(SampleFiles.read(BASE + "problems/" + file.replace(".xini", ".txt")), headline, file);
                final Path project = SampleFiles.copy(this.tempDir.resolve("cli-" + file), BASE + "problems/",
                        "config/" + file);
                final String report = cliCheck(project, result.hasErrors() ? 1 : 0);
                if ("script-not-granted.xini".equals(file)) {
                    // whether a script may run is the application's decision, so the check is silent about it
                    assertEquals("", report, file);
                } else {
                    // the check prints the same line
                    assertTrue(report.contains(headline.strip()), file);
                }
            }
        }
    }

    /**
     * Loads one sample file without throwing, inside its directory.
     *
     * @param config the directory of the file
     * @param file the file name
     * @return the result of the load
     */
    @NotNull
    private static XiniLoadResult load(@NotNull final Path config, @NotNull final String file) {
        return Xini.loader().root(config).build().tryLoad(config.resolve(file));
    }

    /**
     * Runs {@code xini check config} inside a project directory and returns what the tool prints.
     *
     * @param project the project directory that holds {@code config}
     * @param status the exit status the page shows
     * @return the text on standard error; standard output is asserted empty
     */
    @NotNull
    private static String cliCheck(@NotNull final Path project, final int status) {
        final StringBuilder out = new StringBuilder();
        final StringBuilder err = new StringBuilder();
        final int actual = XiniMain.run(List.of("check", "config"), out, err, project);
        assertEquals(status, actual, () -> "out: " + out + " err: " + err);
        assertEquals("", out.toString());
        SampleFiles.assertNoMachinePath(err, project);
        return err.toString();
    }

    /**
     * Runs {@code xini export --format json -o build/config-json config} and reads one written file.
     *
     * @param project the project directory that holds {@code config}
     * @param name the name of the JSON file
     * @return the text of the file
     * @throws IOException if the file cannot be read
     */
    @NotNull
    private static String cliExport(@NotNull final Path project, @NotNull final String name) throws IOException {
        final StringBuilder out = new StringBuilder();
        final StringBuilder err = new StringBuilder();
        final int status = XiniMain.run(List.of("export", "--format", "json", "-o", "build/config-json", "config"),
                out, err, project);
        assertEquals(0, status, () -> "out: " + out + " err: " + err);
        return Files.readString(project.resolve("build/config-json").resolve(name), StandardCharsets.UTF_8);
    }
}
