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
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.audit.XiniAudit.Kind;
import de.splatgames.aether.xini.audit.XiniAudit.OverrideEdge;
import de.splatgames.aether.xini.audit.XiniAudit.ScriptItem;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests the script sites and the overrides of an audit through the facade.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AuditScriptsTest {

    /**
     * A file that requests {@code allow} with every kind of site an analysed file has.
     */
    private static final String SITES = """
            #xini 1
            #scripts allow
            script {
              struct P { x: int }
              impl P { fn m(self) -> int = self.x; }
              fn f() -> int = 1;
            }
            [app]
            port = 8080
            k = 0
            total = ${ 1 + 2 }
            fn twice(x: int) -> int = x * 2
            mut fn bump() { self.k = 1; }
            check positive = port > 0
            """;

    /**
     * Audits a root text under a loader of the given script ceiling.
     *
     * @param mode the ceiling the loader grants
     * @param text the text of the root
     * @return the audit
     */
    @NotNull
    private static XiniAudit audit(@NotNull final ScriptMode mode, @NotNull final String text) {
        return Xini.loader().scripts(mode).audit(XiniSource.text("root.xini", text));
    }

    @Test
    @DisplayName("computed values, functions, checks, items and methods are sites at equal positions in every mode")
    void listsEverySite() {
        final XiniAudit denied = audit(ScriptMode.DENY, SITES);

        assertThat(denied.scripts()).extracting(ScriptItem::kind, ScriptItem::path, ScriptItem::owner,
                ScriptItem::name, ScriptItem::line, ScriptItem::column, ScriptItem::analysed).containsExactly(
                tuple(Kind.METHOD, null, "P", "m", 5, 12, true),
                tuple(Kind.ITEM_FUNCTION, null, null, "f", 6, 3, true),
                tuple(Kind.COMPUTED, XiniPath.parse("app.total"), null, null, 11, 1, true),
                tuple(Kind.FUNCTION, XiniPath.parse("app.twice"), null, null, 12, 1, true),
                tuple(Kind.MUT_FUNCTION, XiniPath.parse("app.bump"), null, null, 13, 1, true),
                tuple(Kind.CHECK, XiniPath.parse("app.positive"), null, null, 14, 1, true));
        assertThat(denied.scripts()).filteredOn(row -> row.kind() == Kind.MUT_FUNCTION)
                .extracting(ScriptItem::writes, ScriptItem::capabilities, ScriptItem::writesOpen)
                .containsExactly(tuple(List.of(XiniPath.parse("app.k")), List.of("write"), false));
        for (final ScriptMode mode : List.of(ScriptMode.TEXT, ScriptMode.ALLOW)) {
            assertThat(audit(mode, SITES).scripts()).as(mode.keyword())
                    .extracting(ScriptItem::kind, ScriptItem::line, ScriptItem::column, ScriptItem::mode)
                    .containsExactly(
                            tuple(Kind.METHOD, 5, 12, mode), tuple(Kind.ITEM_FUNCTION, 6, 3, mode),
                            tuple(Kind.COMPUTED, 11, 1, mode), tuple(Kind.FUNCTION, 12, 1, mode),
                            tuple(Kind.MUT_FUNCTION, 13, 1, mode), tuple(Kind.CHECK, 14, 1, mode));
        }
    }

    @Test
    @DisplayName("a script block of a deny file is one site in every mode")
    void listsScriptBlockOfDenyFile() {
        final String text = "#xini 1\n#scripts deny\nscript {\n  fn f() -> int = 1;\n}\n";
        for (final ScriptMode mode : ScriptMode.values()) {
            assertThat(audit(mode, text).scripts()).as(mode.keyword())
                    .extracting(ScriptItem::kind, ScriptItem::line, ScriptItem::column, ScriptItem::mode,
                            ScriptItem::analysed)
                    .containsExactly(tuple(Kind.SCRIPT_BLOCK, 3, 1, ScriptMode.DENY, false));
        }
    }

    @Test
    @DisplayName("three files on one key give two edges, a refused one is not permitted, a function is a script")
    void listsOverrides() {
        final XiniLoader loader = Xini.loader().files(XiniMemoryFiles.of(Map.of(
                "a.xini", "#xini 1\nport = 1\nfinal host = \"h\"\n[s]\nfn f() -> int = 1\n",
                "b.xini", "#xini 1\nport = 2\n"))).build();
        final XiniAudit audit = loader.audit(XiniSource.text("root.xini", """
                #xini 1
                #scripts text
                #include 'a.xini'
                #include 'b.xini'
                port = 3
                host = "g"
                [s]
                fn f() -> int = 2
                """));

        assertThat(audit.overrides()).extracting(OverrideEdge::path, edge -> edge.overridden().name(),
                OverrideEdge::overriddenLine, edge -> edge.overriding().name(), OverrideEdge::line,
                OverrideEdge::mode, OverrideEdge::script, OverrideEdge::permitted).containsExactly(
                tuple(XiniPath.of("host"), "mem:/a.xini", 3, "mem:/root.xini", 6, ScriptMode.DENY, false, false),
                tuple(XiniPath.of("port"), "mem:/a.xini", 2, "mem:/b.xini", 2, ScriptMode.DENY, false, true),
                tuple(XiniPath.of("port"), "mem:/b.xini", 2, "mem:/root.xini", 5, ScriptMode.DENY, false, true),
                tuple(XiniPath.parse("s.f"), "mem:/a.xini", 5, "mem:/root.xini", 8, ScriptMode.DENY, true, true));
        assertThat(Xini.loader().files(XiniMemoryFiles.of(Map.of("a.xini", "#xini 1\nport = 1\n")))
                .scripts(ScriptMode.TEXT).audit(XiniSource.text("root.xini",
                        "#xini 1\n#scripts text\n#include 'a.xini'\nport = 3\n")).overrides())
                .extracting(OverrideEdge::mode).containsExactly(ScriptMode.TEXT);
    }

    @Test
    @DisplayName("data, symbol references and units are no scripts; one check is")
    void containsScripts() {
        final String data = """
                #xini 1
                unit Ticks { t = 1 }
                [server]
                region = ${REGION}
                timeout: Ticks = 60t
                name = "edge"
                """;

        assertAll(
                () -> assertThat(Xini.loader().define("REGION", "eu").audit(XiniSource.text("root.xini", data))
                        .containsScripts()).isFalse(),
                () -> assertThat(Xini.loader().define("REGION", "eu").audit(XiniSource.text("root.xini",
                        data + "check named = 1 > 0\n")).containsScripts()).isTrue());
    }
}
