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

package de.splatgames.aether.xini.model.load;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.EnvironmentValue;
import de.splatgames.aether.nodes.source.resource.ListingResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.load.internal.LoadSession;
import de.splatgames.aether.xini.model.source.FileRead;
import de.splatgames.aether.xini.model.source.OriginKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies one-load snapshot behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniResolversSnapshotTest {

    @Test
    @DisplayName("one snapshot retains the first bytes and returns the identical file-read result")
    void snapshotRetainsFirstRead() {
        final AtomicReference<byte[]> bytes = new AtomicReference<>(new byte[]{'a'});
        final AtomicInteger reads = new AtomicInteger();
        final ResourceResolver resolver = XiniResolvers.memory(name -> {
            reads.incrementAndGet();
            return bytes.get();
        }, XiniResolvers.decoder(StandardCharsets.UTF_8, 8));
        final ResourceId resource = ((ResourceLookup.Found) resolver.resolve("a.xini", null)).resource();
        final ResourceSnapshot snapshot = XiniResolvers.snapshot(resolver);
        final FileRead first = XiniResolvers.read(snapshot, resource);
        bytes.set(new byte[]{'b'});
        final FileRead second = XiniResolvers.read(snapshot, resource);
        final FileRead.Loaded fresh = (FileRead.Loaded) XiniResolvers.read(XiniResolvers.snapshot(resolver), resource);

        assertAll(
                () -> assertThat(second).isSameAs(first),
                () -> assertThat(((FileRead.Loaded) second).image().text().asString()).isEqualTo("a"),
                () -> assertThat(fresh.image().text().asString()).isEqualTo("b"),
                () -> assertThat(reads).hasValue(3));
    }

    @Test
    @DisplayName("snapshot framework views expose the exact decoded text and loaded identity")
    void frameworkViewsContainRealText() {
        final ResourceResolver resolver = XiniResolvers.memory(Map.of("a.xini", new byte[]{'a'}),
                XiniResolvers.decoder(StandardCharsets.UTF_8, 8));
        final ResourceId resource = ((ResourceLookup.Found) resolver.resolve("a.xini", null)).resource();
        final ResourceSnapshot snapshot = XiniResolvers.snapshot(resolver);
        final FileRead.Loaded read = (FileRead.Loaded) XiniResolvers.read(snapshot, resource);

        assertAll(
                () -> assertThat(snapshot.contentOf(resource)).isSameAs(read.image().text()),
                () -> assertThat(snapshot.loadedResources()).containsExactly(resource),
                () -> assertThat(snapshot.load(resource, Cancellation.NONE)).isSameAs(
                        snapshot.load(resource, Cancellation.NONE)));
    }

    @Test
    @DisplayName("cancellation stores nothing and a later live read succeeds")
    void cancellationDoesNotPopulateSnapshot() {
        final ResourceResolver resolver = XiniResolvers.memory(Map.of("a.xini", new byte[]{'a'}),
                XiniResolvers.decoder(StandardCharsets.UTF_8, 8));
        final ResourceId resource = ((ResourceLookup.Found) resolver.resolve("a.xini", null)).resource();
        final ResourceSnapshot snapshot = XiniResolvers.snapshot(resolver);
        final AtomicBoolean cancelled = new AtomicBoolean(true);

        assertThatThrownBy(() -> XiniResolvers.read(snapshot, resource, cancelled::get))
                .isInstanceOf(CancelledException.class);
        cancelled.set(false);
        assertThat(XiniResolvers.read(snapshot, resource, cancelled::get)).isInstanceOf(FileRead.Loaded.class);
    }

    @Test
    @Timeout(60)
    @DisplayName("concurrent duplicate reads return the same first stored result instance")
    void concurrentDuplicateReadsAgree() throws InterruptedException {
        final RacingResolver resolver = new RacingResolver();
        final LoadSession session = new LoadSession(resolver);
        final ResourceId resource = ResourceId.parse("host:/race.xini");
        final AtomicReference<LoadResult> first = new AtomicReference<>();
        final AtomicReference<LoadResult> second = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread firstThread = new Thread(() -> runLoad(session, resource, first, failure), "xini-first-read");
        final Thread secondThread = new Thread(() -> runLoad(session, resource, second, failure), "xini-second-read");

        firstThread.start();
        assertThat(resolver.firstStarted.await(60, TimeUnit.SECONDS))
                .as("the first delegate read starts").isTrue();
        secondThread.start();
        secondThread.join(60_000);
        assertThat(secondThread.isAlive()).as("the second read completes").isFalse();
        resolver.releaseFirst.countDown();
        firstThread.join(60_000);
        assertThat(firstThread.isAlive()).as("the first read completes").isFalse();

        assertAll(
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(first.get()).isSameAs(second.get()),
                () -> assertThat(((LoadResult.Loaded) first.get()).text().asString()).isEqualTo("second"),
                () -> assertThat(session.readOf(resource, first.get())).isNotNull());
    }

    @Test
    @DisplayName("a framework snapshot not made by XINI produces a host image")
    void externalSnapshotProducesHostImage() {
        final ResourceResolver resolver = ResourceResolvers.inMemory(Map.of("/a.xini", "a"));
        final ResourceId resource = ((ResourceLookup.Found) resolver.resolve("/a.xini", null)).resource();
        final FileRead.Loaded read = (FileRead.Loaded) XiniResolvers.read(
                ResourceResolvers.snapshot(resolver), resource);

        assertAll(
                () -> assertThat(read.image().origin()).isEqualTo(OriginKind.HOST),
                () -> assertThat(read.image().charset()).isEqualTo(StandardCharsets.UTF_8),
                () -> assertThat(read.image().contentHash().hex()).isEqualTo(
                        "ca978112ca1bbdcafac231b39a23dc4da786eff8147c4e72b9807785afee48bb"));
    }

    @Test
    @DisplayName("session snapshots deny listing and environment access and reject nesting")
    void deniesAmbientCapabilitiesAndNestedSnapshots() {
        final ResourceSnapshot snapshot = XiniResolvers.snapshot(ResourceResolvers.denyAll());

        assertAll(
                () -> assertThat(snapshot.list(ResourceId.parse("mem:/"), Cancellation.NONE))
                        .isInstanceOf(ListingResult.Denied.class),
                () -> assertThat(snapshot.environment("HOME")).isInstanceOf(EnvironmentValue.Denied.class),
                () -> assertThatThrownBy(() -> XiniResolvers.snapshot(snapshot))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("the resolver is already a snapshot; one load uses one snapshot"));
    }

    /**
     * Runs one session load and captures every outcome for assertions on the test thread.
     *
     * @param session the shared session
     * @param resource the identity to load
     * @param result the destination for a successful result
     * @param failure the destination for a thrown failure
     */
    private static void runLoad(@NotNull final LoadSession session,
                                @NotNull final ResourceId resource,
                                @NotNull final AtomicReference<LoadResult> result,
                                @NotNull final AtomicReference<Throwable> failure) {
        try {
            result.set(session.load(resource, Cancellation.NONE));
        } catch (final Throwable thrown) {
            failure.compareAndSet(null, thrown);
        }
    }

    /**
     * Returns different text from two deliberately overlapping delegate reads.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RacingResolver implements ResourceResolver {

        /**
         * Signals that the first read is waiting.
         */
        @NotNull
        private final CountDownLatch firstStarted = new CountDownLatch(1);

        /**
         * Releases the first read after the second has won storage.
         */
        @NotNull
        private final CountDownLatch releaseFirst = new CountDownLatch(1);

        /**
         * Allocates stable call numbers.
         */
        @NotNull
        private final AtomicInteger calls = new AtomicInteger();

        /**
         * Creates an unopened racing resolver.
         */
        private RacingResolver() {
        }

        /**
         * Resolves directly to the fixed race identity.
         *
         * @param request the ignored request
         * @param base the ignored base
         * @return the fixed identity
         */
        @NotNull
        @Override
        public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
            return new ResourceLookup.Found(ResourceId.parse("host:/race.xini"));
        }

        /**
         * Blocks the first read while the second returns.
         *
         * @param resource the loaded identity
         * @param cancellation the cooperative token
         * @return first- or second-call text
         */
        @NotNull
        @Override
        public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
            final int call = this.calls.incrementAndGet();
            if (call == 1) {
                this.firstStarted.countDown();
                try {
                    if (!this.releaseFirst.await(60, TimeUnit.SECONDS)) {
                        throw new AssertionError("the first read was not released within 10 seconds");
                    }
                } catch (final InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError("the first read was interrupted", exception);
                }
            }
            final String text = call == 1 ? "first" : "second";
            return new LoadResult.Loaded(SourceText.of(resource.canonical(), text), StandardCharsets.UTF_8, false);
        }
    }
}
