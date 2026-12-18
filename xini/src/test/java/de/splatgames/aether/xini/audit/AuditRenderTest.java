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

package de.splatgames.aether.xini.audit;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.audit.XiniAudit.ScriptItem;
import de.splatgames.aether.xini.audit.XiniAudit.SymbolRead;
import de.splatgames.aether.xini.internal.audit.AuditOutcome;
import de.splatgames.aether.xini.internal.audit.AuditSession;
import de.splatgames.aether.xini.internal.session.LoadRoot;
import de.splatgames.aether.xini.internal.session.LoadSettings;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests the text form of an audit: its exact layout, its agreement with the report it is made from, and that it shows
 * no key value, script text, source line or host value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AuditRenderTest {

    /**
     * The value of two keys, one of them secret.
     */
    private static final String VALUE_MARKER = "JQXZVKJQXZVK";

    /**
     * Text inside the body of a script.
     */
    private static final String SCRIPT_MARKER = "ZVQKXJZVQKXJ";

    /**
     * Text of a comment line, which no row describes.
     */
    private static final String LINE_MARKER = "KXVZQJKXVZQJ";

    /**
     * The value of a host symbol.
     */
    private static final String HOST_MARKER = "XJZQKVXJZQKV";

    /**
     * The root: includes both other files, reads two host symbols, overrides a key and declares a secret.
     */
    private static final String ROOT = """
            #xini 1
            ; KXVZQJKXVZQJ
            #include 'lib.xini'
            #include 'tool.xini'
            #if PROFILE == "prod"
            speed = JQXZVKJQXZVK
            #endif
            name = top
            region = ${REGION}
            secret token = "JQXZVKJQXZVK"
            """;

    /**
     * A file of data whose key the root overrides.
     */
    private static final String LIB = """
            #xini 1
            name = base
            """;

    /**
     * A file that requests {@code allow}, so that the audit analyses it under the default loader.
     */
    private static final String TOOL = """
            #xini 1
            #scripts allow
            script {
              extern fn lookup(name: string) -> string;
            }
            zone = ${ host::lookup("ZVQKXJZVQKXJ") }
            """;

    /**
     * The text form of the audit of the three files, with the analysis of {@code tool.xini} forced.
     */
    private static final String GOLDEN = "xini-audit 1\n"
            + "summary complete true contains-scripts true files 3 includes 2 scripts 1 overrides 1 secrets 1\n"
            + "file \"mem:/lib.xini\" rank 0 level xini module none\n"
            + "  modes requested deny written false grant deny effective deny\n"
            + "  content hash b323b8c6ac79edfd025aafe77b2f4c21daa2f4e1ffee466aa8bbbef19d4b93be"
            + " raw-bytes true truncated false\n"
            + "file \"mem:/tool.xini\" rank 1 level xini module none\n"
            + "  modes requested allow written true grant deny effective deny\n"
            + "  content hash 1d59cd21eb5c92ba1b6e26a8dee5af06a7ef2b9bd82482c61e073b19cfa0687a"
            + " raw-bytes true truncated false\n"
            + "  extern \"lookup\" at 4:3 signature \"fn lookup(name: string) -> string\""
            + " volatile false bound false used true\n"
            + "  script computed at 6:1 path \"zone\" owner none name none mode deny analysed true secret false"
            + " host-functions [\"lookup\"] capabilities [] writes [] symbols [] effects [uses-host]\n"
            + "file \"mem:/root.xini\" rank 2 level xini module none\n"
            + "  modes requested deny written false grant deny effective deny\n"
            + "  content hash 18ee7b8753e4db140450c7501342c6209937a7acac0f2ca7d1ee25bcb4768195"
            + " raw-bytes true truncated false\n"
            + "  symbol \"PROFILE\" origin host condition true reference false script false value host value\n"
            + "  symbol \"REGION\" origin host condition false reference true script false value host value\n"
            + "  symbol-reference \"region\" symbol \"REGION\" at 9:1\n"
            + "  secret \"token\"\n"
            + "include from \"mem:/root.xini\" at 3:1 written \"lib.xini\" request \"lib.xini\""
            + " optional false outcome entered"
            + " target \"mem:/lib.xini\" failure none\n"
            + "include from \"mem:/root.xini\" at 4:1 written \"tool.xini\" request \"tool.xini\""
            + " optional false outcome entered"
            + " target \"mem:/tool.xini\" failure none\n"
            + "override \"name\" from \"mem:/lib.xini\" line 2 by \"mem:/root.xini\" at 8:1"
            + " mode deny script false refused false\n"
            + "secret \"token\"\n";

    /**
     * Returns the three files of the fixture.
     *
     * @return the files by name
     */
    @NotNull
    private static Map<String, String> fixture() {
        return Map.of("root.xini", ROOT, "lib.xini", LIB, "tool.xini", TOOL);
    }

    /**
     * Returns the loader of the fixture: the default policy with two host symbols.
     *
     * @return the loader
     */
    @NotNull
    private static XiniLoader loader() {
        return Xini.loader().files(XiniMemoryFiles.of(fixture())).define("PROFILE", "prod")
                .define("REGION", HOST_MARKER).build();
    }

    /**
     * Returns every window of four characters of a marker.
     *
     * @param marker the marker
     * @return the windows
     */
    @NotNull
    private static List<String> windows(@NotNull final String marker) {
        final List<String> windows = new ArrayList<>();
        for (int start = 0; start + 4 <= marker.length(); start++) {
            windows.add(marker.substring(start, start + 4));
        }
        return windows;
    }

    /**
     * Joins every text form of an audit: the rendering, the summary, every row and every diagnostic.
     *
     * @param audit the audit
     * @return the joined text
     */
    @NotNull
    private static String views(@NotNull final XiniAudit audit) {
        final StringBuilder text = new StringBuilder(audit.render()).append('\n').append(audit);
        for (final List<?> rows : List.of(audit.files(), audit.includes(), audit.scripts(), audit.hostFunctions(),
                audit.capabilities(), audit.symbols(), audit.symbolReferences(), audit.overrides(),
                audit.secrets())) {
            for (final Object row : rows) {
                text.append('\n').append(row);
            }
        }
        audit.diagnostics().forEach(diagnostic -> text.append('\n').append(diagnostic.render())
                .append('\n').append(diagnostic));
        return text.toString();
    }

    @Test
    @DisplayName("the text of a three-file audit with one forced file equals its golden form")
    void rendersGoldenText() {
        final String text = loader().audit(XiniSource.memory(XiniMemoryFiles.of(fixture()), "root.xini")).render();

        assertAll(
                () -> assertEquals(GOLDEN, text),
                () -> assertThat(text).startsWith("xini-audit 1\n").endsWith("\n").doesNotContain("\r"));
    }

    @Test
    @DisplayName("the text of the facade equals the text of the merged report it is made from")
    void equalsMergedReport() {
        final Map<String, String> files = fixture();
        final LoadSettings settings = LoadSettings.defaults().withHostSymbols(LoadSettings.defaults().hostSymbols()
                .toBuilder().define("PROFILE", "prod").define("REGION", HOST_MARKER).build());
        final AuditOutcome outcome = AuditSession.audit(settings, LoadRoot.memory("root.xini",
                name -> files.containsKey(name) ? files.get(name).getBytes(StandardCharsets.UTF_8) : null, null));
        final XiniAudit audit = loader().audit(XiniSource.memory(XiniMemoryFiles.of(files), "root.xini"));

        assertAll(
                () -> assertThat(outcome.forced()).isTrue(),
                () -> assertEquals(outcome.report().render(), audit.render()),
                () -> assertThat(audit.render()).contains("mode deny analysed true"));
    }

    @Test
    @DisplayName("no text form shows a key value, script text, source line or host value, which the load does reach")
    void showsNoValueTextOrLine() {
        final XiniSource source = XiniSource.memory(XiniMemoryFiles.of(fixture()), "root.xini");
        final XiniAudit audit = loader().audit(source);
        final String views = views(audit);
        final XiniConfig config = Xini.loader().files(XiniMemoryFiles.of(fixture())).define("PROFILE", "prod")
                .define("REGION", HOST_MARKER).scripts(ScriptMode.TEXT).build().tryLoad(source).config();

        assertAll(
                () -> assertThat(windows(VALUE_MARKER)).noneMatch(views::contains),
                () -> assertThat(windows(SCRIPT_MARKER)).noneMatch(views::contains),
                () -> assertThat(windows(LINE_MARKER)).noneMatch(views::contains),
                () -> assertThat(windows(HOST_MARKER)).noneMatch(views::contains),
                () -> assertThat(views).contains("host value"),
                () -> assertThat(config.getString("speed")).isEqualTo(VALUE_MARKER),
                () -> assertThat(config.getString("token")).isEqualTo(VALUE_MARKER),
                () -> assertThat(config.getString("region")).isEqualTo(HOST_MARKER),
                () -> assertThat(audit.symbols()).filteredOn(read -> read.name().equals("REGION"))
                        .extracting(SymbolRead::value).containsExactly(HOST_MARKER),
                () -> assertThat(audit.scripts()).extracting(ScriptItem::line, ScriptItem::hostFunctions)
                        .containsExactly(tuple(6, List.of("lookup"))),
                () -> assertThat(ROOT).contains(LINE_MARKER),
                () -> assertThat(TOOL).contains(SCRIPT_MARKER));
    }

    @Test
    @DisplayName("an unreadable root renders the text of an empty, incomplete report")
    void rendersUnreadableRoot() {
        final XiniAudit audit = Xini.loader().files(XiniMemoryFiles.of(Map.of())).build()
                .audit(XiniSource.memory(XiniMemoryFiles.of(Map.of()), "none.xini"));

        assertEquals("""
                xini-audit 1
                summary complete false contains-scripts false files 0 includes 0 scripts 0 overrides 0 secrets 0
                """, audit.render());
    }

    @Test
    @DisplayName("two audits by equally built loaders render the same text")
    void rendersDeterministically() {
        final XiniSource source = XiniSource.memory(XiniMemoryFiles.of(fixture()), "root.xini");

        assertEquals(loader().audit(source).render(), loader().audit(source).render());
    }
}
