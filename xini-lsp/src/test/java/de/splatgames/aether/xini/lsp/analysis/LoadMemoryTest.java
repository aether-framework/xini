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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.query.Snapshot;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.CaretKey;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.check.CaretTypes;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that a load which lives on over many edits and carets does not grow.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class LoadMemoryTest {

    /**
     * Path of the open document.
     */
    private static final String ROOT = "file:///w/root.xini";

    /**
     * Start of every text.
     */
    private static final String HEAD = """
            #xini 1.1
            #scripts allow
            script { fn add(a: int, b: int) -> int { a + b } }
            [s]
            """;

    @Test
    @DisplayName("10,000 edits leave no computed value behind")
    void edits() {
        final List<Long> live = new ArrayList<>();
        final Set<LoadKey> states = Collections.newSetFromMap(new IdentityHashMap<>());
        final int[] edit = new int[1];
        final LanguageFeatures probing = probing(context -> {
            try (XiniEditorLoad load = XiniEditorLoad.openShared(context, context.path())) {
                states.add(load.key());
                load.evaluator().accumulated(XiniScriptQueries.SCRIPT_CHECK, load.key(), Accumulator.DIAGNOSTICS);
                assertThat(load.evaluator().get(XiniModelQueries.DECLARATION_CHAIN, new KeyRef(load.key(),
                        XiniPath.of("s", "k" + edit[0]))).occurrences()).hasSize(1);
                final CaretTypes types = load.evaluator().get(XiniScriptQueries.CARET_TYPES,
                        new CaretKey(load.rootFile(), text(edit[0]).indexOf("add(") + 4));
                assertThat(types).isNotNull();
                live.add(((Snapshot) load.evaluator()).statistics().liveMemos());
            }
        });
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, text(0), probing)) {
            for (edit[0] = 0; edit[0] < 10_000; edit[0]++) {
                open.overlay(ROOT, text(edit[0]));
                request(open);
            }
        }
        assertThat(states).hasSize(1);
        final long early = Collections.max(live.subList(0, 100));
        assertThat(Collections.max(live.subList(100, live.size()))).isLessThanOrEqualTo(early + early / 10);
    }

    @Test
    @DisplayName("the types of at most a few carets are kept")
    void carets() {
        final List<Long> live = new ArrayList<>();
        final int[] caret = new int[1];
        final LanguageFeatures probing = probing(context -> {
            try (XiniEditorLoad load = XiniEditorLoad.openShared(context, context.path())) {
                load.evaluator().get(XiniScriptQueries.CARET_TYPES,
                        new CaretKey(load.rootFile(), caret[0] % HEAD.length()));
                live.add(((Snapshot) load.evaluator()).statistics().liveMemos());
            }
        });
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, HEAD, probing)) {
            for (caret[0] = 0; caret[0] < 10_000; caret[0]++) {
                if (caret[0] % 10 == 0) {
                    open.overlay(ROOT, HEAD + "k = " + caret[0] + "\n");
                } else {
                    // another file changes, so the host asks again and the load has no edit
                    open.overlay("file:///w/other.xini", "k = " + caret[0] + "\n");
                }
                request(open);
            }
        }
        final long early = Collections.max(live.subList(0, 200));
        assertThat(Collections.max(live.subList(200, live.size()))).isLessThanOrEqualTo(early + early / 10);
    }

    @Test
    @DisplayName("a load ends before the paths that were typed pile up")
    void typedPaths() {
        final Set<LoadKey> states = Collections.newSetFromMap(new IdentityHashMap<>());
        final LanguageFeatures probing = probing(context -> {
            try (XiniEditorLoad load = XiniEditorLoad.openShared(context, context.path())) {
                assertThat(load.graph().documents()).hasSize(1);
                states.add(load.key());
            }
        });
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, HEAD, probing, new MapFileLoader())) {
            for (int path = 0; path < 1_000; path++) {
                open.overlay(ROOT, "#xini 1\n#include 'p" + path + ".xini'\n");
                request(open);
            }
        }
        assertThat(states.size()).isBetween(3, 6);
    }

    /**
     * Writes a document whose key and call have names of their own.
     *
     * @param edit the number of the edit
     * @return the text
     */
    @NotNull
    private static String text(final int edit) {
        return HEAD + "k" + edit + " = ${ add(" + edit + ", 1) }\n";
    }

    /**
     * Builds features whose request for marks runs an action.
     *
     * @param action the action, given the context of the request
     * @return the features
     */
    @NotNull
    private static LanguageFeatures probing(@NotNull final Consumer<FeatureContext> action) {
        return XiniLanguageFeatures.builder(XiniParseOptions.defaults()).documentHighlights((context, _) -> {
            action.accept(context);
            return List.of();
        }).build();
    }

    /**
     * Runs the action of the features once.
     *
     * @param open the open document
     */
    private static void request(@NotNull final XiniAnalysis open) {
        assertThat(open.analysis().documentHighlights(new FilePosition(open.file(), 0), Cancellation.none())).isEmpty();
    }
}
