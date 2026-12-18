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

package de.splatgames.aether.xini.internal.live;

import de.splatgames.aether.xini.event.XiniChange;
import de.splatgames.aether.xini.event.XiniChangeListener;
import de.splatgames.aether.xini.event.XiniSubscription;
import de.splatgames.aether.xini.internal.state.StateDiff;
import de.splatgames.aether.xini.internal.view.SnapshotView;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Keeps the change listeners of one configuration and delivers its publications to them one at a time.
 *
 * <p>Publishing and delivering are separate steps. {@link #publish} runs under the writer lock of the configuration and
 * only appends to a queue, which fixes the order. {@link #deliver} runs after that lock was released and empties the
 * queue unless another thread already does; a writer therefore never waits for a listener of another thread, and a
 * write inside a listener only queues instead of deepening the stack.
 *
 * <p>The queue lock guards the queue and the task in charge. No listener, executor or exception handler is ever called
 * while it is held.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ChangeNotifier {

    /**
     * Listener array without a registration.
     */
    @NotNull
    private static final Subscription[] NONE = new Subscription[0];

    /**
     * Executor for delivery tasks, or {@code null} to deliver on the calling thread.
     */
    @Nullable
    private final Executor executor;

    /**
     * Current registrations in registration order; the array is replaced and never modified.
     */
    @NotNull
    private final AtomicReference<Subscription[]> subscriptions = new AtomicReference<>(NONE);

    /**
     * Guards {@link #queue} and {@link #active}.
     */
    @NotNull
    private final ReentrantLock queueLock = new ReentrantLock();

    /**
     * Published states that wait for delivery, guarded by {@link #queueLock}.
     */
    @NotNull
    private final ArrayDeque<Notification> queue = new ArrayDeque<>();

    /**
     * Task in charge of the queue, guarded by {@link #queueLock}.
     */
    @Nullable
    private Delivery active;

    /**
     * Creates a notifier without listeners.
     *
     * @param executor executor for delivery tasks, or {@code null} to deliver on the calling thread
     */
    ChangeNotifier(@Nullable final Executor executor) {
        this.executor = executor;
    }

    /**
     * Registers a listener without taking a lock.
     *
     * @param prefix absolute path at or below which a key has to change
     * @param listener listener to call
     * @return new subscription
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    XiniSubscription subscribe(@NotNull final XiniPath prefix, @NotNull final XiniChangeListener listener) {
        final Subscription added = new Subscription(this, Objects.requireNonNull(prefix, "prefix"),
                Objects.requireNonNull(listener, "listener"));
        this.subscriptions.updateAndGet(known -> {
            final Subscription[] next = Arrays.copyOf(known, known.length + 1);
            next[known.length] = added;
            return next;
        });
        return added;
    }

    /**
     * Queues one publication for the listeners registered now.
     *
     * <p>The caller holds the writer lock and has already written the new state. Reading the listeners after that write
     * closes the gap in which a thread registers, reads the old state and is never told about the new one.
     *
     * @param previous view published before
     * @param current view that was just published
     * @param cause publishing operation
     */
    void publish(@NotNull final SnapshotView previous, @NotNull final SnapshotView current,
                 @NotNull final XiniChange.Cause cause) {
        final Subscription[] receivers = this.subscriptions.get();
        if (receivers.length == 0) {
            return;
        }
        final Notification notification = new Notification(previous, current, cause, receivers);
        this.queueLock.lock();
        try {
            this.queue.addLast(notification);
        } finally {
            this.queueLock.unlock();
        }
    }

    /**
     * Delivers waiting publications unless a task is already in charge of them.
     *
     * <p>The caller must not hold the writer lock. A rejected task leaves the queue as it is; the next call tries
     * again. A thread that published while the submission was under way has returned, because a task was in charge, and
     * would never learn of the rejection; this call therefore submits a second time on its behalf. There is no third
     * attempt, so an executor that always rejects cannot hold the calling thread. Failures go to the
     * uncaught-exception handler of the calling thread and never to the caller.
     */
    void deliver() {
        if (this.submit()) {
            this.submit();
        }
    }

    /**
     * Puts a new task in charge of a waiting queue and runs or submits it.
     *
     * @return whether the task was rejected and a publication was queued since it was put in charge
     */
    private boolean submit() {
        final Delivery task = this.claim();
        if (task == null) {
            return false;
        }
        try {
            if (this.executor == null) {
                task.run();
            } else {
                this.executor.execute(task);
            }
            return false;
        } catch (final Throwable failure) {
            final boolean outdated = this.abandon(task);
            report(failure);
            return outdated;
        }
    }

    /**
     * Puts a new task in charge unless there is one or nothing waits.
     *
     * @return task in charge, or {@code null} when there is nothing to do
     */
    @Nullable
    private Delivery claim() {
        this.queueLock.lock();
        try {
            if (this.active != null || this.queue.isEmpty()) {
                return null;
            }
            final Delivery task = new Delivery(this, this.queue.size());
            this.active = task;
            return task;
        } finally {
            this.queueLock.unlock();
        }
    }

    /**
     * Starts a task if it is in charge and has not run before.
     *
     * <p>A task whose submission failed is no longer in charge, so an executor that both rejects and runs it delivers
     * nothing twice.
     *
     * @param task task that begins to run
     * @return whether the task may empty the queue
     */
    @SuppressWarnings("ReferenceEquality")
    private boolean start(@NotNull final Delivery task) {
        this.queueLock.lock();
        try {
            if (this.active != task || task.started) {
                return false;
            }
            task.started = true;
            return true;
        } finally {
            this.queueLock.unlock();
        }
    }

    /**
     * Takes the next publication, or ends the charge of the task when none waits.
     *
     * <p>Both happen in one critical section. A publication queued afterwards finds no task in charge and starts one.
     *
     * @return next publication, or {@code null} when the task is done
     */
    @Nullable
    private Notification next() {
        this.queueLock.lock();
        try {
            final Notification notification = this.queue.pollFirst();
            if (notification == null) {
                this.active = null;
            }
            return notification;
        } finally {
            this.queueLock.unlock();
        }
    }

    /**
     * Ends the charge of a task that did not start.
     *
     * <p>Only a started task takes publications out of the queue, so a queue longer than at the beginning has grown
     * under this task. A task that started in spite of the failure empties the queue itself and is left alone.
     *
     * @param task task whose submission failed
     * @return whether the task did not start and a publication was queued since it was put in charge
     */
    @SuppressWarnings("ReferenceEquality")
    private boolean abandon(@NotNull final Delivery task) {
        this.queueLock.lock();
        try {
            if (this.active != task || task.started) {
                return false;
            }
            this.active = null;
            return this.queue.size() > task.waiting;
        } finally {
            this.queueLock.unlock();
        }
    }

    /**
     * Ends the charge of a task that leaves its loop in any way.
     *
     * @param task leaving task
     */
    @SuppressWarnings("ReferenceEquality")
    private void finish(@NotNull final Delivery task) {
        this.queueLock.lock();
        try {
            if (this.active == task) {
                this.active = null;
            }
        } finally {
            this.queueLock.unlock();
        }
    }

    /**
     * Removes a closed subscription by identity.
     *
     * @param closed subscription to remove
     */
    @SuppressWarnings("ReferenceEquality")
    private void remove(@NotNull final Subscription closed) {
        this.subscriptions.updateAndGet(known -> {
            for (int index = 0; index < known.length; index++) {
                if (known[index] == closed) {
                    final Subscription[] next = new Subscription[known.length - 1];
                    System.arraycopy(known, 0, next, 0, index);
                    System.arraycopy(known, index + 1, next, index, next.length - index);
                    return next;
                }
            }
            return known;
        });
    }

    /**
     * Computes one change and calls its open, matching listeners in registration order.
     *
     * <p>The comparison is linear in the number of keys and runs here, on the delivering thread, so that it neither
     * extends the writer lock nor happens when nobody listens any more.
     *
     * @param notification publication to deliver
     */
    private static void dispatch(@NotNull final Notification notification) {
        if (!notification.isWanted()) {
            return;
        }
        final LiveChange change;
        try {
            final List<XiniPath> paths = StateDiff.changedPaths(
                    notification.previous.state(), notification.current.state());
            if (paths.isEmpty()) {
                return;
            }
            change = new LiveChange(notification.previous, notification.current, notification.cause, paths);
        } catch (final Throwable failure) {
            report(failure);
            return;
        }
        for (final Subscription receiver : notification.receivers) {
            try {
                receiver.accept(change);
            } catch (final Throwable failure) {
                report(failure);
            }
        }
    }

    /**
     * Hands a failure to the uncaught-exception handler of the current thread.
     *
     * @param failure failure of a listener, the comparison or the executor
     */
    private static void report(@NotNull final Throwable failure) {
        final Thread thread = Thread.currentThread();
        try {
            thread.getUncaughtExceptionHandler().uncaughtException(thread, failure);
        } catch (final Throwable ignored) {
            // A failing handler has nobody left to tell, and delivery has to go on, as for an ending thread.
        }
    }

    /**
     * Holds one publication together with the listeners that were registered at that time.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Notification {

        /**
         * View published before.
         */
        @NotNull
        private final SnapshotView previous;

        /**
         * View that was published.
         */
        @NotNull
        private final SnapshotView current;

        /**
         * Publishing operation.
         */
        @NotNull
        private final XiniChange.Cause cause;

        /**
         * Registrations at publication in registration order, never modified.
         */
        @NotNull
        private final Subscription[] receivers;

        /**
         * Stores one publication.
         *
         * @param previous view published before
         * @param current view that was published
         * @param cause publishing operation
         * @param receivers registrations at publication
         */
        private Notification(@NotNull final SnapshotView previous, @NotNull final SnapshotView current,
                             @NotNull final XiniChange.Cause cause, @NotNull final Subscription[] receivers) {
            this.previous = previous;
            this.current = current;
            this.cause = cause;
            this.receivers = receivers;
        }

        /**
         * Reports whether a receiver is still open.
         *
         * @return whether computing the change can have an effect
         */
        private boolean isWanted() {
            for (final Subscription receiver : this.receivers) {
                if (receiver.listener != null) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * Empties the queue as the only task in charge.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Delivery implements Runnable {

        /**
         * Notifier whose queue this task empties.
         */
        @NotNull
        private final ChangeNotifier notifier;

        /**
         * Number of publications that waited when the task was put in charge.
         */
        private final int waiting;

        /**
         * Whether the task began to run, guarded by the queue lock of the notifier.
         */
        private boolean started;

        /**
         * Creates a task that has not started.
         *
         * @param notifier owning notifier
         * @param waiting number of publications that wait now
         */
        private Delivery(@NotNull final ChangeNotifier notifier, final int waiting) {
            this.notifier = notifier;
            this.waiting = waiting;
        }

        /**
         * Delivers until the queue is empty.
         *
         * <p>The charge ends however the run ends, a failing start included. Only a refused start keeps it: the
         * first run of the same task may still be delivering.
         */
        @Override
        public void run() {
            boolean refused = false;
            try {
                if (!this.notifier.start(this)) {
                    refused = true;
                    return;
                }
                Notification notification = this.notifier.next();
                while (notification != null) {
                    dispatch(notification);
                    notification = this.notifier.next();
                }
            } finally {
                if (!refused) {
                    this.notifier.finish(this);
                }
            }
        }

        /**
         * Returns a constant, because an executor quotes a rejected task in its exception message.
         *
         * @return constant task name
         */
        @NotNull
        @Override
        public String toString() {
            return "XINI change delivery";
        }
    }

    /**
     * Implements one registration.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Subscription implements XiniSubscription {

        /**
         * Notifier that holds this registration.
         */
        @NotNull
        private final ChangeNotifier notifier;

        /**
         * Path at or below which a key has to change.
         */
        @NotNull
        private final XiniPath prefix;

        /**
         * Registered listener, or {@code null} once closed.
         */
        @Nullable
        private volatile XiniChangeListener listener;

        /**
         * Creates an open registration.
         *
         * @param notifier owning notifier
         * @param prefix path prefix
         * @param listener registered listener
         */
        private Subscription(@NotNull final ChangeNotifier notifier, @NotNull final XiniPath prefix,
                             @NotNull final XiniChangeListener listener) {
            this.notifier = notifier;
            this.prefix = prefix;
            this.listener = listener;
        }

        /**
         * Calls the listener when the registration is open and the change affects its prefix.
         *
         * @param change change to deliver
         */
        private void accept(@NotNull final LiveChange change) {
            if (!change.affects(this.prefix)) {
                return;
            }
            final XiniChangeListener open = this.listener;
            if (open != null) {
                open.changed(change);
            }
        }

        /**
         * Clears the listener first, so that queued publications skip it, and then leaves the registrations.
         */
        @Override
        public void close() {
            this.listener = null;
            this.notifier.remove(this);
        }

        /**
         * Returns the registration state without the prefix or the listener.
         *
         * @return constant summary of the state
         */
        @NotNull
        @Override
        public String toString() {
            return this.listener == null ? "XiniSubscription[closed]" : "XiniSubscription[open]";
        }
    }
}
