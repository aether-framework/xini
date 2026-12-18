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
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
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
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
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
        final Set<Object> evaluators = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
        final LanguageFeatures probing = probing(context -> {
            try (XiniEditorLoad load = XiniEditorLoad.openShared(context, context.path())) {
                assertThat(load.graph().documents()).hasSize(1);
                evaluators.add(load.evaluator());
                await(together);
            }
        });
        try (XiniAnalysis open = XiniAnalysis.open("file:///w/together.xini", TEXT, probing);
             ExecutorService threads = Executors.newFixedThreadPool(requests)) {
            for (int round = 0; round < 3; round++) {
                evaluators.clear();
                final List<Future<?>> running = new ArrayList<>();
                for (int request = 0; request < requests; request++) {
                    running.add(threads.submit(() -> request(open)));
                }
                for (final Future<?> request : running) {
                    request.get(60, TimeUnit.SECONDS);
                }
                assertThat(evaluators).as("round %d", round).hasSize(requests);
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
                first.add(evaluator(context, "file:///w/limit-" + file + ".xini"));
            }
            for (final int file : List.of(65, 1, 0, 2, 1)) {
                kept.add(evaluator(context, "file:///w/limit-" + file + ".xini") == first.get(file));
            }
        });
        try (XiniAnalysis open = XiniAnalysis.open("file:///w/limit.xini", TEXT, probing, disk)) {
            request(open);
        }
        assertThat(kept).containsExactly(true, true, false, false, true);
    }

    /**
     * Verifies that a cancelled request leaves its load to nobody.
     */
    @Test
    @DisplayName("the load of a cancelled request is not used again")
    void cancelledRequest() {
        final List<Object> evaluators = new ArrayList<>();
        try (CancellationSource source = CancellationSource.create()) {
            final LanguageFeatures probing = probing(context -> {
                evaluators.add(evaluator(context, context.path().value()));
                if (evaluators.size() == 2) {
                    try (XiniEditorLoad load = XiniEditorLoad.openShared(context, context.path())) {
                        assertThat(load.evaluator()).isSameAs(evaluators.getFirst());
                        source.cancel();
                        context.cancellation().checkCancelled();
                    }
                }
            });
            try (XiniAnalysis open = XiniAnalysis.open("file:///w/stopped.xini", TEXT, probing)) {
                request(open);
                assertThatThrownBy(() -> open.analysis().documentHighlights(new FilePosition(open.file(), 0),
                        source.token())).isInstanceOf(CancelledException.class);
                request(open);
                request(open);
            }
        }
        assertThat(evaluators).hasSize(4);
        assertThat(evaluators.get(1)).isSameAs(evaluators.get(0));
        assertThat(evaluators.get(2)).isNotSameAs(evaluators.get(0));
        assertThat(evaluators.get(3)).isSameAs(evaluators.get(2));
    }

    /**
     * Verifies that nothing holds the loads of a host that is closed.
     *
     * @throws InterruptedException if the test is interrupted
     */
    @Test
    @DisplayName("the loads of a closed host are dropped")
    void closedHost() throws InterruptedException {
        final WeakReference<Object> evaluator = closed();
        for (int attempt = 0; attempt < 50 && evaluator.get() != null; attempt++) {
            System.gc();
            Thread.sleep(20);
        }
        assertThat(evaluator.get()).isNull();
    }

    /**
     * Uses a host for one request and closes it.
     *
     * @return the evaluator of the load that the request left behind
     */
    @NotNull
    private static WeakReference<Object> closed() {
        final List<WeakReference<Object>> evaluators = new ArrayList<>();
        final LanguageFeatures probing = probing(context ->
                evaluators.add(new WeakReference<>(evaluator(context, context.path().value()))));
        try (XiniAnalysis open = XiniAnalysis.open("file:///w/closed.xini", TEXT, probing)) {
            request(open);
        }
        return evaluators.getFirst();
    }

    /**
     * Opens a shared load, reads its files and closes it.
     *
     * @param context the context of the request
     * @param path the root file
     * @return the evaluator of the load
     */
    @NotNull
    private static Object evaluator(@NotNull final FeatureContext context, @NotNull final String path) {
        try (XiniEditorLoad load = XiniEditorLoad.openShared(context, VfsPath.of(path))) {
            assertThat(load.graph().documents()).hasSize(1);
            return load.evaluator();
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
