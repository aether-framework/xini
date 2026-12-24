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
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.diagnostic.XiniOverrideCodes;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests which loads the editor keeps between requests, for whom and how long.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class LoadCacheTest {

    /**
     * The text of every document.
     */
    private static final String TEXT = "#xini 1\nk = 1\n";

    /**
     * Verifies that requests at the same time never share a load.
     *
     * @throws Exception if a request fails or does not end in time
     */
    @Test
    @DisplayName("requests at the same time use loads of their own")
    void concurrentRequests() throws Exception {
        final int requests = 8;
        final CyclicBarrier together = new CyclicBarrier(requests);
        final Set<Object> states = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
        final LanguageFeatures probing = probing(context -> {
            try (XiniEditorLoad load = XiniEditorLoad.openShared(context, context.path())) {
                assertThat(load.graph().documents()).hasSize(1);
                states.add(load.key());
                await(together);
            }
        });
        try (XiniAnalysis open = XiniAnalysis.open("file:///w/together.xini", TEXT, probing);
             ExecutorService threads = Executors.newFixedThreadPool(requests)) {
            for (int round = 0; round < 3; round++) {
                states.clear();
                final List<Future<?>> running = new ArrayList<>();
                for (int request = 0; request < requests; request++) {
                    running.add(threads.submit(() -> request(open)));
                }
                for (final Future<?> request : running) {
                    request.get(60, TimeUnit.SECONDS);
                }
                assertThat(states).as("round %d", round).hasSize(requests);
            }
        }
    }

    /**
     * Verifies that 65 loads are kept and that the one used least recently goes first.
     */
    @Test
    @DisplayName("the cache keeps 65 loads and drops the one used least recently")
    void limit() {
        final MapFileLoader disk = new MapFileLoader();
        for (int file = 0; file < 66; file++) {
            disk.put("file:///w/limit-" + file + ".xini", TEXT);
        }
        final List<Boolean> kept = new ArrayList<>();
        final LanguageFeatures probing = probing(context -> {
            final List<Object> first = new ArrayList<>();
            for (int file = 0; file < 66; file++) {
                first.add(state(context, "file:///w/limit-" + file + ".xini"));
            }
            for (final int file : List.of(65, 1, 0, 2, 1)) {
                kept.add(state(context, "file:///w/limit-" + file + ".xini") == first.get(file));
            }
        });
        try (XiniAnalysis open = XiniAnalysis.open("file:///w/limit.xini", TEXT, probing, disk)) {
            request(open);
        }
        assertThat(kept).containsExactly(true, true, false, false, true);
    }

    /**
     * Verifies that the load of a document goes when the editor closes it, and that of a file that never
     * was open stays.
     */
    @Test
    @DisplayName("the load of a closed document is dropped with the next request")
    void closedDocument() {
        final List<Object> closed = new ArrayList<>();
        final List<Object> never = new ArrayList<>();
        final LanguageFeatures probing = probing(context -> {
            closed.add(state(context, "file:///w/other.xini"));
            never.add(state(context, "file:///w/never.xini"));
        });
        try (XiniAnalysis open = XiniAnalysis.open("file:///w/first.xini", TEXT, probing, new MapFileLoader()
                .put("file:///w/other.xini", TEXT).put("file:///w/never.xini", TEXT))) {
            open.overlay("file:///w/other.xini", TEXT);
            request(open);
            request(open);
            open.removeOverlay("file:///w/other.xini");
            request(open);
            request(open);
        }
        assertThat(closed.get(1)).isSameAs(closed.get(0));
        assertThat(closed.get(2)).isNotSameAs(closed.get(0));
        assertThat(closed.get(3)).isSameAs(closed.get(2));
        assertThat(never.get(3)).isSameAs(never.get(0));
    }

    /**
     * Verifies that a document that is closed while a request still uses its load does not keep that load.
     *
     * @throws Exception if a request fails or does not end in time
     */
    @Test
    @DisplayName("a load that is in use while its document is closed is dropped with the next request")
    void closedWhileInUse() throws Exception {
        final String other = "file:///w/other.xini";
        final CountDownLatch inUse = new CountDownLatch(1);
        final CountDownLatch goOn = new CountDownLatch(1);
        final List<Object> states = Collections.synchronizedList(new ArrayList<>());
        final LanguageFeatures probing = probing(context -> {
            try (XiniEditorLoad load = XiniEditorLoad.openShared(context, VfsPath.of(other))) {
                states.add(load.key());
                inUse.countDown();
                await(goOn);
            }
        });
        try (XiniAnalysis open = XiniAnalysis.open("file:///w/first.xini", TEXT, probing,
                new MapFileLoader().put(other, TEXT));
             ExecutorService threads = Executors.newFixedThreadPool(2)) {
            open.overlay(other, TEXT);
            final Future<?> first = threads.submit(() -> request(open));
            await(inUse);
            final Future<?> closing = threads.submit(() -> open.removeOverlay(other));
            assertThatThrownBy(() -> closing.get(200, TimeUnit.MILLISECONDS)).as("closing waits for the request")
                    .isInstanceOf(TimeoutException.class);
            goOn.countDown();
            closing.get(60, TimeUnit.SECONDS);
            assertThatCode(() -> first.get(60, TimeUnit.SECONDS)).satisfiesAnyOf(
                    failure -> assertThat(failure).isNull(),
                    failure -> assertThat(failure).hasCauseInstanceOf(CancelledException.class));
            request(open);
            request(open);
        }
        assertThat(states).hasSize(3);
        assertThat(states.get(1)).isNotSameAs(states.get(0));
        assertThat(states.get(2)).isSameAs(states.get(1));
    }

    /**
     * Verifies that a load takes the tree of the open document instead of parsing the text again.
     */
    @Test
    @DisplayName("the document of a load shares its nodes with the tree of the editor, before and after an edit")
    void oneParse() {
        final List<Boolean> shared = new ArrayList<>();
        final LanguageFeatures probing = probing(context -> {
            final GreenNode opened = context.syntax().tree().green();
            try (XiniEditorLoad load = XiniEditorLoad.openShared(context, context.path())) {
                shared.add(load.graph().documents().getFirst().syntax().green() == opened);
            }
        });
        try (XiniAnalysis open = XiniAnalysis.open("file:///w/parse.xini", TEXT, probing)) {
            request(open);
            open.update(TEXT + "b = \"open\n", List.of());
            request(open);
        }
        assertThat(shared).containsExactly(true, true);
    }

    /**
     * Verifies that a request that is cancelled while it computes leaves its load to the next one.
     */
    @Test
    @DisplayName("the load of a cancelled request goes on and answers in full")
    void cancelledRequest() {
        final List<Object> states = new ArrayList<>();
        final List<XiniResolvedSnapshot> snapshots = new ArrayList<>();
        try (CancellationSource source = CancellationSource.create()) {
            final LanguageFeatures probing = probing(context -> {
                try (XiniEditorLoad load = XiniEditorLoad.openShared(context, context.path())) {
                    states.add(load.key());
                    if (states.size() == 2) {
                        source.cancel();
                    }
                    snapshots.add(load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key()));
                }
            });
            try (XiniAnalysis open = XiniAnalysis.open("file:///w/stopped.xini", TEXT, probing)) {
                request(open);
                open.overlay("file:///w/stopped.xini", TEXT + "l = 2\n");
                assertThatThrownBy(() -> open.analysis().documentHighlights(new FilePosition(open.file(), 0),
                        source.token())).isInstanceOf(CancelledException.class);
                request(open);
            }
        }
        assertThat(states).hasSize(3);
        assertThat(states.get(1)).isSameAs(states.get(0));
        assertThat(states.get(2)).isSameAs(states.get(0));
        assertThat(snapshots).hasSize(2);
        assertThat(snapshots.get(0).entries()).hasSize(1);
        assertThat(snapshots.get(1).entries()).hasSize(2);
    }

    /**
     * Verifies that what a caller keeps with a load ends with the texts it was made from.
     */
    @Test
    @DisplayName("an object kept with a load ends with an edit, the load does not")
    void keptObjects() {
        final List<Object> states = new ArrayList<>();
        final List<Object> objects = new ArrayList<>();
        final LanguageFeatures probing = probing(context -> {
            try (XiniEditorLoad load = XiniEditorLoad.openShared(context, context.path())) {
                states.add(load.key());
                assertThat(load.graph().documents()).hasSize(1);
                objects.add(load.kept(StringBuilder.class, StringBuilder::new));
            }
        });
        try (XiniAnalysis open = XiniAnalysis.open("file:///w/objects.xini", TEXT, probing)) {
            request(open);
            request(open);
            open.overlay("file:///w/objects.xini", TEXT + "l = 2\n");
            request(open);
        }
        assertThat(states.get(2)).isSameAs(states.get(0));
        assertThat(objects.get(1)).isSameAs(objects.get(0));
        assertThat(objects.get(2)).isNotSameAs(objects.get(0));
    }

    /**
     * Verifies that an edit of the root leaves the document of an included file alone.
     */
    @Test
    @DisplayName("an edit parses no other file again")
    void unchangedInclude() {
        final String root = "#xini 1\n#include 'base.xini'\nk = 1\n";
        final List<XiniDocument> included = new ArrayList<>();
        final LanguageFeatures probing = probing(context -> {
            try (XiniEditorLoad load = XiniEditorLoad.openShared(context, context.path())) {
                included.addAll(load.graph().documents().stream()
                        .filter(document -> !document.unit().resource().equals(load.document())).toList());
            }
        });
        try (XiniAnalysis open = XiniAnalysis.open("file:///w/root.xini", root, probing,
                new MapFileLoader().put("file:///w/base.xini", TEXT))) {
            request(open);
            open.overlay("file:///w/root.xini", root + "l = 2\n");
            request(open);
        }
        assertThat(included).hasSize(2);
        assertThat(included.get(1).syntax()).isSameAs(included.get(0).syntax());
    }

    /**
     * Verifies that an error on the heading of a function follows an edit of the heading.
     */
    @Test
    @DisplayName("an error on the heading of a function grows with the heading")
    void grownFunction() {
        final String before = "#xini 1.0 full\n#scripts allow\noverride fn add(): int { return 1 }\n";
        final List<Span> spans = new ArrayList<>();
        final LanguageFeatures probing = probing(context -> {
            try (XiniEditorLoad load = XiniEditorLoad.openShared(context, context.path())) {
                load.evaluator().accumulated(XiniScriptQueries.SCRIPT_CHECK, load.key(),
                                Accumulator.DIAGNOSTICS).stream()
                        .filter(report -> report.code() == XiniOverrideCodes.OVERRIDES_NOTHING)
                        .forEach(report -> spans.add(report.anchorSpan()));
            }
        });
        try (XiniAnalysis open = XiniAnalysis.open("file:///w/grown.xini", before, probing, new MapFileLoader())) {
            request(open);
            open.overlay("file:///w/grown.xini", before.replace("add()", "adds()"));
            request(open);
        }
        assertThat(spans).extracting(Span::length).containsExactly(15, 16);
    }

    /**
     * Verifies that nothing holds the loads of a host that is closed.
     *
     * @throws InterruptedException if the test is interrupted
     */
    @Test
    @DisplayName("the loads of a closed host are dropped")
    void closedHost() throws InterruptedException {
        final WeakReference<Object> state = closed();
        for (int attempt = 0; attempt < 50 && state.get() != null; attempt++) {
            System.gc();
            Thread.sleep(20);
        }
        assertThat(state.get()).isNull();
    }

    /**
     * Verifies that the shorter text of a long document goes with the document.
     *
     * @throws InterruptedException if the test is interrupted
     */
    @Test
    @DisplayName("the shorter text of a closed document is dropped with the next request")
    void closedShorterText() throws InterruptedException {
        final List<WeakReference<Object>> kept = new ArrayList<>();
        final LanguageFeatures probing = probing(context -> {
            assertThat(state(context, context.path().value())).isNotNull();
            if (kept.isEmpty()) {
                final ChangeProof.Shorter made = new ChangeProof.Shorter(null, null, null);
                kept.add(new WeakReference<>(made));
                LoadCache.of(context).giveShorter(CheckedChanges.State.of(context, Map.of()), made);
            }
        });
        try (XiniAnalysis open = XiniAnalysis.open("file:///w/long.xini", TEXT, probing)) {
            open.overlay("file:///w/other.xini", TEXT);
            request(open);
            final FileId other = open.file("file:///w/other.xini");
            open.removeOverlay("file:///w/long.xini");
            assertThat(open.analysis().documentHighlights(new FilePosition(other, 0), Cancellation.none())).isEmpty();
            for (int attempt = 0; attempt < 50 && kept.getFirst().get() != null; attempt++) {
                System.gc();
                Thread.sleep(20);
            }
            assertThat(kept.getFirst().get()).isNull();
        }
    }

    /**
     * Uses a host for one request and closes it.
     *
     * @return the identity of the load that the request left behind
     */
    @NotNull
    private static WeakReference<Object> closed() {
        final List<WeakReference<Object>> states = new ArrayList<>();
        final LanguageFeatures probing = probing(context ->
                states.add(new WeakReference<>(state(context, context.path().value()))));
        try (XiniAnalysis open = XiniAnalysis.open("file:///w/closed.xini", TEXT, probing)) {
            request(open);
        }
        return states.getFirst();
    }

    /**
     * Opens a shared load, reads its files and closes it.
     *
     * @param context the context of the request
     * @param path the root file
     * @return the identity of the load, which every load has for itself
     */
    @NotNull
    private static Object state(@NotNull final FeatureContext context, @NotNull final String path) {
        try (XiniEditorLoad load = XiniEditorLoad.openShared(context, VfsPath.of(path))) {
            assertThat(load.graph().documents()).hasSize(1);
            return load.key();
        }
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

    /**
     * Waits for a step of the test.
     *
     * @param step the step
     */
    private static void await(@NotNull final CountDownLatch step) {
        try {
            assertThat(step.await(60, TimeUnit.SECONDS)).isTrue();
        } catch (final InterruptedException failure) {
            throw new IllegalStateException("the test was interrupted", failure);
        }
    }

    /**
     * Waits until every request has its load.
     *
     * @param barrier the barrier of the requests
     */
    private static void await(@NotNull final CyclicBarrier barrier) {
        try {
            barrier.await(60, TimeUnit.SECONDS);
        } catch (final Exception failure) {
            throw new IllegalStateException("the requests did not run together", failure);
        }
    }
}
