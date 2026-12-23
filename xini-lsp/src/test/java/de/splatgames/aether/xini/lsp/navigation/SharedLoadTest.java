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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlight;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.lsp.analysis.XiniEditorLoad;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that requests on unchanged files share one load and that every change is seen.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SharedLoadTest {

    /**
     * The open document.
     */
    private static final String ROOT = "file:///w/shared.xini";

    /**
     * The included file.
     */
    private static final String LIB = "file:///w/shared-lib.xini";

    /**
     * A document that includes a file and calls its function.
     */
    private static final String TEXT = "#xini 1\n#include \"shared-lib.xini\"\n#scripts allow\n[s]\nk: int = 1\n"
            + "a: int = ${ self.k }\nb: int = ${ app.lib::f(2) }\n";

    /**
     * The text of the included file.
     */
    private static final String LIBRARY = "#xini 1\n#module app.lib\n#scripts allow\nscript {\n"
            + "    pub fn f(n: int) -> int { n }\n}\n";

    /**
     * Verifies that every load of an open document continues with one key and reads the present text.
     */
    @Test
    @DisplayName("a document keeps its load, which reads the text after an edit")
    void sharesTheLoad() {
        final List<Object> keys = new ArrayList<>();
        final List<String> texts = new ArrayList<>();
        final LanguageFeatures probing = XiniLanguageFeatures.builder(XiniParseOptions.defaults())
                .diagnostics((context, diagnostics) -> {
                    for (int round = 0; round < 2; round++) {
                        try (XiniEditorLoad load = XiniEditorLoad.openShared(context, context.path())) {
                            load.graph().documents().forEach(document -> texts.add(document.text()));
                            keys.add(load.key());
                        }
                    }
                })
                .build();
        try (XiniAnalysis open = XiniAnalysis.open("file:///w/kept.xini", "#xini 1\nk = 1\n", probing)) {
            assertThat(open.analysis().diagnostics(open.file(), Cancellation.none())).isEmpty();
            open.update("#xini 1\nk = 2\n", List.of());
            assertThat(open.analysis().diagnostics(open.file(), Cancellation.none())).isEmpty();
        }
        assertThat(keys).hasSize(4);
        assertThat(keys).allSatisfy(key -> assertThat(key).isSameAs(keys.getFirst()));
        assertThat(texts).containsExactly("#xini 1\nk = 1\n", "#xini 1\nk = 1\n", "#xini 1\nk = 2\n",
                "#xini 1\nk = 2\n");
    }

    /**
     * Verifies that the sites of a file are collected once for all requests on unchanged files.
     */
    @Test
    @DisplayName("an unchanged file keeps its index, a changed one gets a new index")
    void keepsTheIndex() {
        final List<SiteIndex> indexes = new ArrayList<>();
        final LanguageFeatures probing = XiniLanguageFeatures.builder(XiniParseOptions.defaults())
                .documentHighlights((context, _) -> {
                    try (NavigationLoad load = NavigationLoad.open(context)) {
                        assertThat(load).isNotNull();
                        indexes.add(load.index(load.document()));
                    }
                    return List.of();
                })
                .build();
        try (XiniAnalysis open = XiniAnalysis.open("file:///w/index.xini", TEXT, probing)) {
            assertThat(marks(open, TEXT, "k: int")).isEmpty();
            assertThat(marks(open, TEXT, "a: int")).isEmpty();
            open.update(TEXT + "c = 1\n", List.of());
            assertThat(marks(open, TEXT, "k: int")).isEmpty();
        }
        assertThat(indexes).hasSize(3);
        assertThat(indexes.get(1)).isSameAs(indexes.get(0));
        assertThat(indexes.get(2)).isNotSameAs(indexes.get(0));
    }

    /**
     * Verifies that an edit of the document is seen.
     */
    @Test
    @DisplayName("an edit of the document changes the marks")
    void documentEdit() {
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, TEXT, XiniLanguageFeatures.create(),
                new MapFileLoader().put(LIB, LIBRARY))) {
            assertThat(marks(open, TEXT, "k: int")).containsExactly("k", "k");
            final String changed = TEXT.replace("self.k", "12");
            open.update(changed, List.of());
            assertThat(marks(open, changed, "k: int")).containsExactly("k");
            open.update(TEXT, List.of());
            assertThat(marks(open, TEXT, "k: int")).containsExactly("k", "k");
        }
    }

    /**
     * Verifies that an edit of an included file, its removal and its return are seen.
     */
    @Test
    @DisplayName("a changed, missing or new included file changes the marks")
    void includedFile() {
        final MapFileLoader disk = new MapFileLoader();
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, TEXT, XiniLanguageFeatures.create(), disk)) {
            assertThat(marks(open, TEXT, "f(2)")).isEmpty();
            open.overlay(LIB, LIBRARY);
            assertThat(marks(open, TEXT, "f(2)")).containsExactly("f");
            open.overlay(LIB, LIBRARY.replace("fn f", "fn g"));
            assertThat(marks(open, TEXT, "f(2)")).isEmpty();
            open.overlay(LIB, LIBRARY);
            assertThat(marks(open, TEXT, "f(2)")).containsExactly("f");
            open.removeOverlay(LIB);
            assertThat(marks(open, TEXT, "f(2)")).isEmpty();
        }
    }

    /**
     * Verifies that a changed symbol of the editor settings is seen.
     */
    @Test
    @DisplayName("a changed symbol in the settings changes the marks")
    void settings() {
        final String text = "#xini 1\n#scripts allow\n#if DEBUG\nk: int = 1\n#endif\na: int = ${ self.k }\n";
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, text)) {
            open.settings(Map.of("xini.symbols.DEBUG", "true"));
            assertThat(marks(open, text, "k: int")).containsExactly("k", "k");
            open.settings(Map.of("xini.symbols.DEBUG", "false"));
            assertThat(marks(open, text, "k: int")).isEmpty();
            open.settings(Map.of("xini.symbols.DEBUG", "true"));
            assertThat(marks(open, text, "k: int")).containsExactly("k", "k");
        }
    }

    /**
     * Requests the marks at a caret.
     *
     * @param open the open document
     * @param text its text
     * @param caret the text whose first occurrence holds the caret
     * @return the marked texts in order
     */
    @NotNull
    private static List<String> marks(@NotNull final XiniAnalysis open, @NotNull final String text,
                                      @NotNull final String caret) {
        final List<String> result = new ArrayList<>();
        for (final DocumentHighlight mark : open.analysis().documentHighlights(
                new FilePosition(open.file(), text.indexOf(caret)), Cancellation.none())) {
            result.add(text.substring(mark.range().start(), mark.range().end()));
        }
        return result;
    }
}
