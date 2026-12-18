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
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.store.export.XiniExport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that an export writes what a snapshot reads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class ExportFacadeTest {

    /**
     * Configuration with every treatment of keys but a computed one.
     */
    private static final String TEXT = "#xini 1\nname = old\ngone = 1\n[s]\nsecret token = \"Q7vK9mR2pL4x\"\n"
            + "volatile level = 1\n";

    @Test
    @DisplayName("unsaved changes are part of the export, and the snapshot before them keeps its values")
    void exportsUnsavedChanges() {
        final XiniConfig config = Xini.parse(TEXT);
        final XiniSnapshot before = config.snapshot();
        config.set("name", "new");
        config.set("s.added", 7);
        config.remove("gone");

        final String json = config.snapshot().export(XiniExport.json().withSecrets(XiniExport.Secrets.OMIT));

        assertAll(
                () -> assertThat(json).containsPattern("\"name\"\\s*:\\s*\"new\"")
                        .containsPattern("\"added\"\\s*:\\s*7").doesNotContain("gone").doesNotContain("old"),
                () -> assertThat(before.export(XiniExport.json())).contains("old").contains("gone")
                        .doesNotContain("added"),
                () -> assertThat(config.unsavedChanges()).hasSize(3));
    }

    @Test
    @DisplayName("a flattened export with secrets loads as the same values")
    void roundTripsFlattenedXini() {
        final XiniConfig config = Xini.parse(TEXT);
        config.set("name", "new");
        config.set("s.added", 7);
        config.set("s.token", "W3nB8sT6yH1z");
        config.remove("gone");
        final XiniExport options = XiniExport.flatXini().withSecrets(XiniExport.Secrets.REVEAL);

        final String text = config.snapshot().export(options);
        final XiniConfig again = Xini.parse(text);

        assertAll(
                () -> assertThat(again.getString("name")).isEqualTo("new"),
                () -> assertThat(again.getInt("s.added")).isEqualTo(7),
                () -> assertThat(again.getString("s.token")).isEqualTo("W3nB8sT6yH1z"),
                () -> assertThat(again.getInt("s.level")).isEqualTo(1),
                () -> assertThat(again.has("gone")).isFalse(),
                () -> assertThat(config.snapshot().export(options)).isEqualTo(text));
    }

    @Test
    @DisplayName("secrets are masked unless the options reveal them, also when they are not saved yet")
    void masksSecrets() {
        final XiniConfig config = Xini.parse(TEXT);
        final String loaded = config.snapshot().export(XiniExport.json());
        config.set("s.token", "W3nB8sT6yH1z");

        assertAll(
                () -> assertThat(loaded).contains("token").doesNotContain("Q7vK9mR2pL4x"),
                () -> assertThat(config.snapshot().export(XiniExport.json())).contains("token")
                        .doesNotContain("W3nB8sT6yH1z").doesNotContain("Q7vK9mR2pL4x"),
                () -> assertThat(config.snapshot().export(XiniExport.flatXini())).doesNotContain("W3nB8sT6yH1z"),
                () -> assertThat(config.snapshot().export(
                        XiniExport.json().withSecrets(XiniExport.Secrets.REVEAL))).contains("W3nB8sT6yH1z"));
    }

    @Test
    @DisplayName("volatile keys have the value of the file unless the current one is asked for")
    void exportsVolatileValues() {
        final XiniExport current = XiniExport.json().withVolatileValues(XiniExport.VolatileValues.CURRENT);
        final XiniConfig config = Xini.parse("#xini 1\nvolatile [v]\na = 1\nb = 2\n");
        config.set("v.a", 11);
        config.set("v.memory", 33);

        final String file = config.snapshot().export(XiniExport.json());
        final String now = config.snapshot().export(current);
        config.remove("v.b");
        final String removed = config.snapshot().export(current);

        assertAll(
                () -> assertThat(file).containsPattern("\"a\"\\s*:\\s*1\\b").doesNotContain("memory"),
                () -> assertThat(now).containsPattern("\"a\"\\s*:\\s*11\\b").doesNotContain("memory"),
                () -> assertThat(removed).containsPattern("\"b\"\\s*:\\s*2\\b"));
    }

    @Test
    @DisplayName("an export that is too long is refused with its code and can be narrowed down")
    void reportsARefusedExport() {
        final XiniConfig config = Xini.parse(TEXT);

        final XiniExportException failure = catchThrowableOfType(XiniExportException.class,
                () -> config.snapshot().export(XiniExport.json().withMaxLength(5)));

        assertAll(
                () -> assertThat(failure.code()).startsWith("XINI410"),
                () -> assertThat(failure.render()).doesNotContain("Q7vK9mR2pL4x"));
    }

    @Test
    @DisplayName("a computed key is XINI4100 without scripts and XINI4101 without a value")
    void computedKeyCodes() {
        final String allow = "#xini 1\n#scripts allow\nk = ${ 1 + 1 }\n";
        final String none = "#xini 1\n#scripts allow\nk = ${ let p: int? = None; p }\n";
        final XiniConfig denied = Xini.loader().scripts(de.splatgames.aether.xini.model.header.ScriptMode.DENY)
                .load(XiniSource.text("a.xini", allow));
        final XiniConfig granted = Xini.loader().scripts(de.splatgames.aether.xini.model.header.ScriptMode.ALLOW)
                .load(XiniSource.text("a.xini", allow));
        final XiniConfig empty = Xini.loader().scripts(de.splatgames.aether.xini.model.header.ScriptMode.ALLOW)
                .load(XiniSource.text("a.xini", none));
        final XiniExport json = XiniExport.json().withComputed(XiniExport.Computed.EVALUATE);

        assertAll(
                () -> assertThat(catchThrowableOfType(XiniExportException.class,
                        () -> denied.snapshot().export(json)).code()).isEqualTo("XINI4100"),
                () -> assertThat(granted.snapshot().export(json)).containsPattern("\"k\"\\s*:\\s*2"),
                () -> assertThat(catchThrowableOfType(XiniExportException.class,
                        () -> empty.snapshot().export(json)).code()).isEqualTo("XINI4101"));
    }
}
