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

package de.splatgames.aether.xini.store;

import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourcePolicy;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.nodes.source.resource.SymlinkPolicy;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.io.XiniFileStore;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies disk replacement, symbolic-link authority and permission preservation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniStoreDiskTest {

    /**
     * Per-test disk directory.
     */
    @TempDir
    private Path temporary;

    @Test
    @DisplayName("disk save atomically installs planned bytes")
    void writesDiskFile() throws IOException {
        final Path file = Files.writeString(this.temporary.resolve("app.xini"), "#xini 1\nk = 1\n");
        final DiskState state = load(file);
        final SavePlan plan = planSet(state, XiniValue.of(2));

        final SaveResult result = XiniStore.disk().save(plan, XiniSaveOptions.defaults());

        assertAll(
                () -> assertThat(result.files().getFirst().status()).isEqualTo(SaveResult.Status.WRITTEN),
                () -> assertThat(Files.readString(file)).isEqualTo("#xini 1\nk = 2\n"));
    }

    @Test
    @Tag("symlink")
    @DisplayName("a root loaded through a link replaces its target and keeps the link")
    void keepsLoadedLink() throws IOException {
        final Path target = Files.writeString(this.temporary.resolve("target.xini"), "#xini 1\nk = 1\n");
        final Path link = this.temporary.resolve("link.xini");
        assumeSymlink(link, target.getFileName());
        final DiskState state = load(link);
        final SavePlan plan = planSet(state, XiniValue.of(2));

        final SaveResult result = XiniStore.disk().save(plan, XiniSaveOptions.defaults());

        assertAll(
                () -> assertThat(result.files().getFirst().status()).isEqualTo(SaveResult.Status.WRITTEN),
                () -> assertThat(Files.isSymbolicLink(link)).isTrue(),
                () -> assertThat(Files.readString(target)).isEqualTo("#xini 1\nk = 2\n"));
    }

    @Test
    @Tag("symlink")
    @DisplayName("a link introduced after loading is refused even under overwrite")
    void refusesNewLink() throws IOException {
        final Path file = Files.writeString(this.temporary.resolve("app.xini"), "#xini 1\nk = 1\n");
        final DiskState state = load(file);
        final SavePlan plan = planSet(state, XiniValue.of(2));
        final Path other = Files.writeString(this.temporary.resolve("other.xini"), "other\n");
        Files.delete(file);
        assumeSymlink(file, other.getFileName());

        final SaveResult result = XiniStore.disk().save(plan,
                XiniSaveOptions.defaults().withConflict(XiniSaveOptions.Conflict.OVERWRITE));

        assertAll(
                () -> assertThat(result.files().getFirst().status()).isEqualTo(SaveResult.Status.FAILED),
                () -> assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI4035"),
                () -> assertThat(Files.readString(other)).isEqualTo("other\n"),
                () -> assertThat(Files.isSymbolicLink(file)).isTrue());
    }

    @Test
    @Tag("posix")
    @DisplayName("atomic replacement retains POSIX permissions")
    void retainsPosixPermissions() throws IOException {
        final Path file = Files.writeString(this.temporary.resolve("app.xini"), "#xini 1\nk = 1\n");
        Assumptions.assumeTrue(Files.getFileAttributeView(file, PosixFileAttributeView.class) != null);
        final Set<PosixFilePermission> permissions = Set.of(
                PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.GROUP_READ);
        Files.setPosixFilePermissions(file, permissions);
        final DiskState state = load(file);
        final SavePlan plan = planSet(state, XiniValue.of(2));

        final SaveResult result = XiniStore.disk().save(plan, XiniSaveOptions.defaults());

        assertAll(
                () -> assertThat(result.isSuccess()).isTrue(),
                () -> assertThat(Files.getPosixFilePermissions(file)).isEqualTo(permissions));
    }

    @Test
    @DisplayName("a relative planned path identifies the loaded disk file")
    void acceptsRelativePlannedPath() throws IOException {
        final Path file = Files.writeString(this.temporary.resolve("app.xini"), "#xini 1\nk = 1\n");
        final DiskState state = load(file);
        final Path working = Path.of("").toAbsolutePath().normalize();
        Assumptions.assumeTrue(working.getRoot().equals(file.toAbsolutePath().getRoot()),
                "the working directory lies on another drive");
        final Path relative = working.relativize(file.toAbsolutePath());
        final XiniStore store = XiniStore.builder().fileStore(XiniStore.disk().fileStore())
                .paths(ignored -> relative).build();
        final ChangeLog log = state.planner().planSet(XiniPath.of("k"), XiniValue.of(2), ChangeLog.empty())
                .applyTo(ChangeLog.empty());
        final SavePlan plan = store.plan(state.evaluator(), state.load(), log);

        final SaveResult result = store.save(plan, XiniSaveOptions.defaults());

        assertAll(
                () -> assertThat(result.files().getFirst().status()).isEqualTo(SaveResult.Status.WRITTEN),
                () -> assertThat(Files.readString(file)).isEqualTo("#xini 1\nk = 2\n"));
    }

    @Test
    @DisplayName("a file deleted with its parent reports a deletion conflict")
    void reportsDeletionWhenParentIsGone() throws IOException {
        final Path directory = Files.createDirectory(this.temporary.resolve("gone"));
        final Path file = Files.writeString(directory.resolve("app.xini"), "#xini 1\nk = 1\n");
        final DiskState state = load(file);
        final SavePlan plan = planSet(state, XiniValue.of(2));
        Files.delete(file);
        Files.delete(directory);

        final SaveResult result = XiniStore.disk().save(plan, XiniSaveOptions.defaults());

        assertAll(
                () -> assertThat(result.files().getFirst().status()).isEqualTo(SaveResult.Status.CONFLICT),
                () -> assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI4032"),
                () -> assertThat(result.files().getFirst().currentHash()).isNull());
    }

    @Test
    @DisplayName("overwrite recreates a deleted loaded file")
    void recreatesDeletedFile() throws IOException {
        final Path file = Files.writeString(this.temporary.resolve("app.xini"), "#xini 1\nk = 1\n");
        final DiskState state = load(file);
        final SavePlan plan = planSet(state, XiniValue.of(2));
        Files.delete(file);

        final SaveResult result = XiniStore.disk().save(plan,
                XiniSaveOptions.defaults().withConflict(XiniSaveOptions.Conflict.OVERWRITE));

        assertAll(
                () -> assertThat(result.files().getFirst().status()).isEqualTo(SaveResult.Status.WRITTEN),
                () -> assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI4042"),
                () -> assertThat(Files.readString(file)).isEqualTo("#xini 1\nk = 2\n"));
    }

    @Test
    @Timeout(30)
    @DisplayName("a second save waits for the first, so only one of two plans of one state is written")
    void serializesSavesOfOneFile() throws Exception {
        final Path file = Files.writeString(this.temporary.resolve("app.xini"), "#xini 1\nk = 1\n");
        final SavePlan first = planSet(load(file), XiniValue.of(2));
        final SavePlan second = planSet(load(file), XiniValue.of(3));
        final CountDownLatch replacing = new CountDownLatch(1);
        final CountDownLatch secondDone = new CountDownLatch(1);
        final XiniStore slow = XiniStore.builder().fileStore(beforeReplace(() -> {
            replacing.countDown();
            try {
                // Times out when the second save is held back, which is what has to happen.
                secondDone.await(1, TimeUnit.SECONDS);
            } catch (final InterruptedException interrupted) {
                throw new IllegalStateException(interrupted);
            }
        })).build();

        final ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            final Future<SaveResult> one = threads.submit(() -> slow.save(first, XiniSaveOptions.defaults()));
            assertThat(replacing.await(10, TimeUnit.SECONDS)).isTrue();
            final Future<SaveResult> two = threads.submit(() -> {
                try {
                    return XiniStore.disk().save(second, XiniSaveOptions.defaults());
                } finally {
                    secondDone.countDown();
                }
            });

            assertThat(one.get(10, TimeUnit.SECONDS).files().getFirst().status())
                    .isEqualTo(SaveResult.Status.WRITTEN);
            assertThat(two.get(10, TimeUnit.SECONDS).files().getFirst().status())
                    .isEqualTo(SaveResult.Status.CONFLICT);
            assertThat(Files.readString(file)).isEqualTo("#xini 1\nk = 2\n");
        } finally {
            stop(threads);
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("of sixteen concurrent saves no written change is lost")
    void losesNoWrittenChange() throws Exception {
        final int count = 16;
        final StringBuilder text = new StringBuilder("#xini 1\n");
        for (int index = 0; index < count; index++) {
            text.append('k').append(index).append(" = 0\n");
        }
        final Path file = Files.writeString(this.temporary.resolve("app.xini"), text);
        final CyclicBarrier together = new CyclicBarrier(count);
        final List<Future<SaveResult.Status>> saves = new ArrayList<>();
        final ExecutorService threads = Executors.newFixedThreadPool(count);
        try {
            for (int index = 0; index < count; index++) {
                final DiskState state = load(file);
                final ChangeLog log = state.planner()
                        .planSet(XiniPath.of("k" + index), XiniValue.of(1), ChangeLog.empty())
                        .applyTo(ChangeLog.empty());
                final SavePlan plan = XiniStore.disk().plan(state.evaluator(), state.load(), log);
                saves.add(threads.submit(() -> {
                    together.await(10, TimeUnit.SECONDS);
                    return XiniStore.disk().save(plan, XiniSaveOptions.defaults()).files().getFirst().status();
                }));
            }
            final List<String> written = new ArrayList<>();
            for (int index = 0; index < count; index++) {
                if (saves.get(index).get(30, TimeUnit.SECONDS) == SaveResult.Status.WRITTEN) {
                    written.add("k" + index + " = 1");
                }
            }

            assertThat(written).hasSize(1);
            assertThat(Files.readString(file).lines()).containsAll(written);
        } finally {
            stop(threads);
        }
    }

    /**
     * Stops the threads of a test without waiting for them without bound.
     *
     * @param threads executor of the test
     * @throws InterruptedException if the wait is interrupted
     */
    private static void stop(@NotNull final ExecutorService threads) throws InterruptedException {
        threads.shutdownNow();
        assertThat(threads.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
    }

    /**
     * Wraps the disk store so that a hook runs before each atomic replacement.
     *
     * @param hook hook
     * @return wrapping store
     */
    @NotNull
    private static XiniFileStore beforeReplace(@NotNull final Runnable hook) {
        final XiniFileStore disk = XiniFileStore.disk();
        return (XiniFileStore) Proxy.newProxyInstance(XiniFileStore.class.getClassLoader(),
                new Class<?>[]{XiniFileStore.class}, (proxy, method, arguments) -> {
                    if ("replace".equals(method.getName())) {
                        hook.run();
                    }
                    try {
                        return method.invoke(disk, arguments);
                    } catch (final InvocationTargetException failure) {
                        throw failure.getCause();
                    }
                });
    }

    /**
     * Creates a symbolic link or skips the current test when unsupported.
     *
     * @param link link path
     * @param target relative target
     */
    private static void assumeSymlink(@NotNull final Path link, @NotNull final Path target) {
        try {
            Files.createSymbolicLink(link, target);
        } catch (final IOException | UnsupportedOperationException | SecurityException failure) {
            Assumptions.abort("symbolic links unavailable: " + failure.getClass().getSimpleName());
        }
    }

    /**
     * Loads one disk file under its real parent jail.
     *
     * @param requested root path, possibly a symbolic link
     * @return loaded evaluator and planner
     * @throws IOException if real path setup fails
     */
    @NotNull
    private static DiskState load(@NotNull final Path requested) throws IOException {
        final Path root = requested.getParent().toRealPath();
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8,
                LoadLimits.defaults().maxFileBytes());
        final ResourcePolicy policy = ResourcePolicy.builder()
                .allowRoot(root)
                .symlinks(SymlinkPolicy.FOLLOW_WITHIN_ROOTS)
                .loader(decoder)
                .build();
        final ResourceSnapshot resources = XiniResolvers.snapshot(XiniResolvers.fileSystem(policy));
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve(
                root.resolve(requested.getFileName()).toString(), null);
        final LoadKey load = LoadKey.of(found.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, load, XiniLoadOptions.of(resources))
                .build();
        return new DiskState(evaluator, load, EditPlanner.builder(evaluator, load).build());
    }

    /**
     * Plans one update through the disk state.
     *
     * @param state loaded disk state
     * @param value replacement value
     * @return verified save plan
     */
    @NotNull
    private static SavePlan planSet(@NotNull final DiskState state, @NotNull final XiniValue value) {
        final ChangeLog log = state.planner().planSet(XiniPath.of("k"), value, ChangeLog.empty())
                .applyTo(ChangeLog.empty());
        return XiniStore.disk().plan(state.evaluator(), state.load(), log);
    }

    /**
     * Retains one disk load and planner.
     *
     * @param evaluator configured evaluator
     * @param load root load identity
     * @param planner edit planner
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DiskState(@NotNull QueryEvaluator evaluator, @NotNull LoadKey load,
                             @NotNull EditPlanner planner) {
    }
}
