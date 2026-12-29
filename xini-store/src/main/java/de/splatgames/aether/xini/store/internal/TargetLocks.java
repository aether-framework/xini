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

package de.splatgames.aether.xini.store.internal;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * One lock per target file, shared by every writer of it in the same class loader.
 *
 * <p>A save checks a file and replaces it later; without one lock over both steps a second writer passes its check in
 * between and its replacement, or the first one, is lost although both report success. The locks do not reach other
 * processes. An entry exists only while a thread holds or awaits its lock.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class TargetLocks {

    /**
     * Milliseconds between two looks at the cancellation token while waiting.
     */
    private static final long WAIT_MILLIS = 20;

    /**
     * Locks that are held or awaited. Entries are only changed inside {@code compute}.
     */
    @NotNull
    private static final ConcurrentHashMap<Path, Entry> LOCKS = new ConcurrentHashMap<>();

    /**
     * No instances.
     */
    private TargetLocks() {
        throw new AssertionError("no instances");
    }

    /**
     * Locks all targets, always in the same order so that two multi-file saves cannot block each other.
     *
     * @param targets real paths of the files to write
     * @param cancellation token polled while waiting
     * @return handle that releases every lock
     * @throws NullPointerException if an argument is {@code null}
     * @throws CancelledException if cancellation is observed, or the thread is interrupted, while waiting
     */
    @NotNull
    @Blocking
    public static Held acquire(@NotNull final Collection<Path> targets, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(cancellation, "cancellation");
        final TreeSet<Path> ordered = new TreeSet<>(Comparator.comparing((Path path) -> path.toUri().toString()));
        ordered.addAll(Objects.requireNonNull(targets, "targets"));
        final Held held = new Held(new ArrayList<>(ordered.size()));
        boolean complete = false;
        try {
            for (final Path target : ordered) {
                held.targets.add(lock(target, cancellation));
            }
            complete = true;
            return held;
        } finally {
            if (!complete) {
                held.close();
            }
        }
    }

    /**
     * Locks one target.
     *
     * @param target file to lock
     * @param cancellation token polled while waiting
     * @return the locked target
     * @throws CancelledException if cancellation is observed, or the thread is interrupted, while waiting
     */
    @NotNull
    @Blocking
    private static Path lock(@NotNull final Path target, @NotNull final Cancellation cancellation) {
        final Entry entry = LOCKS.compute(target, (ignored, current) -> {
            final Entry found = current == null ? new Entry() : current;
            found.users++;
            return found;
        });
        boolean locked = false;
        try {
            // The untimed attempt succeeds for an interrupted thread too, so an uncontended save behaves as before.
            locked = entry.lock.tryLock();
            while (!locked) {
                cancellation.checkCancelled();
                locked = entry.lock.tryLock(WAIT_MILLIS, TimeUnit.MILLISECONDS);
            }
            return target;
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw CancelledException.shared();
        } finally {
            if (!locked) {
                release(target);
            }
        }
    }

    /**
     * Forgets one user of a target.
     *
     * @param target locked file
     */
    private static void release(@NotNull final Path target) {
        LOCKS.computeIfPresent(target, (ignored, entry) -> --entry.users == 0 ? null : entry);
    }

    /**
     * Locks held by one save.
     *
     * @param targets locked files
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Held(@NotNull List<Path> targets) implements AutoCloseable {

        /**
         * Releases every lock.
         */
        @Override
        public void close() {
            for (final Path target : this.targets) {
                Objects.requireNonNull(LOCKS.get(target), "held lock").lock.unlock();
                release(target);
            }
            this.targets.clear();
        }
    }

    /**
     * One lock and the number of threads that hold or await it.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Entry {

        /**
         * The lock of the file.
         */
        @NotNull
        private final ReentrantLock lock = new ReentrantLock();

        /**
         * Holders and waiters; guarded by the map's {@code compute}.
         */
        private int users;
    }
}
