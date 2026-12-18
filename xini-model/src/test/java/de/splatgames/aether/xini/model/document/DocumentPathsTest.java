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

package de.splatgames.aether.xini.model.document;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.view.SectionView;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies document-local model path reading.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DocumentPathsTest {

    @Test
    @DisplayName("reads root, section and relative key paths at XINI level")
    void readsXiniPaths() {
        final XiniDocument document = XiniDocument.parse("app.xini", "#xini 1\nr = 0\n[a.\"b c\"]\nd.e = 1\n");
        final SectionView root = document.view().rootSection();
        final SectionView section = document.view().sections().getFirst();
        final EntryView entry = section.entries().getFirst();

        assertAll(
                () -> assertThat(DocumentPaths.section(root, XiniLevel.XINI,
                        XiniLoadOptions.NO_INI_SECTION_SEPARATOR, 32, Cancellation.NONE))
                        .isEqualTo(XiniPath.root()),
                () -> assertThat(DocumentPaths.section(section, XiniLevel.XINI,
                        XiniLoadOptions.NO_INI_SECTION_SEPARATOR, 32, Cancellation.NONE))
                        .isEqualTo(XiniPath.of("a", "b c")),
                () -> assertThat(DocumentPaths.key(entry, XiniLevel.XINI, 32, Cancellation.NONE))
                        .isEqualTo(XiniPath.of("d", "e")),
                () -> assertThat(DocumentPaths.isComplete(document, Cancellation.NONE)).isTrue());
    }

    @Test
    @DisplayName("splits only INI section names at the configured separator")
    void readsIniPaths() {
        final XiniDocument document = XiniDocument.parse("app.ini", "[server.http]\nport.name=1\n");
        final SectionView section = document.view().sections().getFirst();
        final EntryView entry = section.entries().getFirst();

        assertAll(
                () -> assertThat(DocumentPaths.section(section, XiniLevel.INI, '.', 32, Cancellation.NONE))
                        .isEqualTo(XiniPath.of("server", "http")),
                () -> assertThat(DocumentPaths.section(section, XiniLevel.INI,
                        XiniLoadOptions.NO_INI_SECTION_SEPARATOR, 32, Cancellation.NONE))
                        .isEqualTo(XiniPath.of("server.http")),
                () -> assertThat(DocumentPaths.key(entry, XiniLevel.INI, 32, Cancellation.NONE))
                        .isEqualTo(XiniPath.of("port.name")));
    }

    @Test
    @DisplayName("document paths agree with loaded file-entry identities")
    void agreesWithLoadedFileEntries() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "#xini 1\nr = 0\n[a.\"b c\"]\nd.e = 1\n");
        final FileKey file = new FileKey(load.key(), load.key().root());
        final XiniDocument document = load.evaluator().get(XiniModelQueries.DOCUMENT, file);
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES, file);
        final SectionView root = document.view().rootSection();
        final SectionView section = document.view().sections().getFirst();
        final XiniPath sectionPath = DocumentPaths.section(section, document.level(),
                document.iniSectionSeparator(), document.options().limits().maxPathDepth(), Cancellation.NONE);
        final XiniPath rootKey = DocumentPaths.key(root.entries().getFirst(), document.level(),
                document.options().limits().maxPathDepth(), Cancellation.NONE);
        final XiniPath sectionKey = DocumentPaths.key(section.entries().getFirst(), document.level(),
                document.options().limits().maxPathDepth(), Cancellation.NONE);

        assertAll(
                () -> assertThat(rootKey).isEqualTo(entries.declarations().getFirst().path()),
                () -> assertThat(sectionPath).isEqualTo(XiniPath.of("a", "b c")),
                () -> assertThat(sectionKey).isEqualTo(XiniPath.of("d", "e")),
                () -> assertThat(entries.declarations().getLast().path())
                        .isEqualTo(XiniPath.of("a", "b c", "d", "e")));
    }

    @Test
    @DisplayName("returns null for recovered and over-depth paths")
    void unavailablePathsReturnNull() {
        final XiniDocument malformed = XiniDocument.parse("app.xini", "#xini 1\na/b = 1\n[a.b]\nk = 2\n");
        final EntryView entry = malformed.view().rootSection().entries().getFirst();
        final SectionView section = malformed.view().sections().getFirst();

        assertAll(
                () -> assertThat(DocumentPaths.key(entry, XiniLevel.XINI, 32, Cancellation.NONE)).isNull(),
                () -> assertThat(DocumentPaths.section(section, XiniLevel.XINI,
                        XiniLoadOptions.NO_INI_SECTION_SEPARATOR, 1, Cancellation.NONE)).isNull());
    }

    @Test
    @DisplayName("rejects invalid bounds, separators and null arguments")
    void validatesArguments() {
        final XiniDocument document = XiniDocument.parse("app.ini", "[a]\nk=1\n");
        final SectionView section = document.view().sections().getFirst();
        final EntryView entry = section.entries().getFirst();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> DocumentPaths.section(
                        section, XiniLevel.INI, ' ', 32, Cancellation.NONE)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> DocumentPaths.section(
                        section, XiniLevel.INI, -2, 32, Cancellation.NONE)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> DocumentPaths.key(
                        entry, XiniLevel.INI, 0, Cancellation.NONE)),
                () -> assertThatNullPointerException().isThrownBy(() -> DocumentPaths.isComplete(null,
                        Cancellation.NONE)),
                () -> assertThatNullPointerException().isThrownBy(() -> DocumentPaths.isComplete(document, null)));
    }
}
