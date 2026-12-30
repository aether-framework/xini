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

package de.splatgames.aether.xini.store.io;

import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.channels.ClosedByInterruptException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Checks whether a file still holds the raw bytes identified by a {@link FileFingerprint}.
 *
 * <p>The probe reads the file once and compares both byte count and SHA-256 digest. It deliberately ignores
 * modification times, file identity and a size-only shortcut. It reads at most {@code maxBytes + 1} bytes and checks
 * before opening and before every read. Interrupt-related I/O restores the interrupt flag and returns
 * {@link State#ABORTED}; other I/O conditions become {@link Result} values.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=changeProbe :
 * final byte[] bytes = "port = 8080\n".getBytes(StandardCharsets.UTF_8);
 * final Path file = directory.resolve("server.ini");
 * final FileFingerprint expected = FileFingerprint.of(bytes);
 * Files.write(file, bytes);
 * final ChangeProbe probe = ChangeProbe.of(XiniFileStore.disk());
 * final ChangeProbe.State first = probe.check(file, expected).state();
 * Files.write(file, new byte[]{'x'}, StandardOpenOption.APPEND);
 * final ChangeProbe.State second = probe.check(file, expected).state();
 * Files.delete(file);
 * final ChangeProbe.State third = probe.check(file, expected).state();
 * return List.of(first, second, third);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Race window</h2>
 * A separate process can change the file after a successful check and before a later replacement. The caller controls
 * that interval and must treat the check as change detection rather than a lock.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe when their store and cancellation hook are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FileFingerprint
 */
public final class ChangeProbe {

    /**
     * Default maximum number of file bytes to fingerprint: one mebibyte.
     */
    public static final long DEFAULT_MAX_BYTES = 1_048_576L;

    /**
     * Number of bytes requested from the stream in one read.
     */
    private static final int BUFFER_SIZE = 8_192;

    /**
     * Classifies the comparison result.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum State {

        /**
         * Size and digest equal the expected fingerprint.
         */
        UNCHANGED,

        /**
         * Size or digest differs, or the file exceeds the configured bound.
         */
        CHANGED,

        /**
         * The file did not exist when opening was attempted.
         */
        MISSING,

        /**
         * Another I/O condition prevented a complete read.
         */
        UNREADABLE,

        /**
         * Cooperative cancellation or interrupt-related I/O stopped the check.
         */
        ABORTED
    }

    /**
     * File operations used to open content.
     */
    @NotNull
    private final XiniFileStore store;

    /**
     * Maximum number of file bytes eligible for a complete fingerprint.
     */
    private final long maxBytes;

    /**
     * Cooperative cancellation hook.
     */
    @NotNull
    private final BooleanSupplier cancelled;

    /**
     * Creates one immutable probe policy.
     *
     * @param store source of file bytes
     * @param maxBytes maximum complete fingerprint size
     * @param cancelled cancellation hook
     */
    private ChangeProbe(@NotNull final XiniFileStore store,
                        @Range(from = 0, to = Long.MAX_VALUE) final long maxBytes,
                        @NotNull final BooleanSupplier cancelled) {
        this.store = store;
        this.maxBytes = maxBytes;
        this.cancelled = cancelled;
    }

    /**
     * Creates a probe bounded to one mebibyte with cancellation disabled.
     *
     * @param store source of file bytes
     * @return a new probe with default policy
     * @throws NullPointerException if {@code store} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ChangeProbe of(@NotNull final XiniFileStore store) {
        return new ChangeProbe(Objects.requireNonNull(store, "store"), DEFAULT_MAX_BYTES, () -> false);
    }

    /**
     * Returns a copy with a maximum complete-fingerprint size.
     *
     * <p>A file one byte over the bound is classified as changed without constructing a partial fingerprint. Zero is a
     * valid bound and permits only an empty file to receive a fingerprint.
     *
     * @param maxBytes maximum number of file bytes to fingerprint completely
     * @return a new probe with the requested bound
     * @throws IllegalArgumentException if {@code maxBytes} is negative
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ChangeProbe withMaxBytes(@Range(from = 0, to = Long.MAX_VALUE) final long maxBytes) {
        if (maxBytes < 0) {
            throw new IllegalArgumentException("maxBytes must not be negative: " + maxBytes);
        }
        return new ChangeProbe(this.store, maxBytes, this.cancelled);
    }

    /**
     * Returns a copy using a cooperative cancellation hook.
     *
     * @param cancelled hook returning {@code true} when work must stop
     * @return a new probe with the cancellation hook
     * @throws NullPointerException if {@code cancelled} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ChangeProbe withCancellation(@NotNull final BooleanSupplier cancelled) {
        return new ChangeProbe(this.store, this.maxBytes, Objects.requireNonNull(cancelled, "cancelled"));
    }

    /**
     * Returns the greatest file size eligible for a complete fingerprint.
     *
     * @return maximum raw byte count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Long.MAX_VALUE) long maxBytes() {
        return this.maxBytes;
    }

    /**
     * Compares current raw file content with an expected fingerprint.
     *
     * <p>The expected size must fit the configured bound because a file loaded under the same bound cannot be larger.
     * The operation is linear in the smaller of the current file size and {@code maxBytes + 1}, uses an 8,192-byte
     * buffer, and never throws for an I/O condition.
     *
     * @param file file to check
     * @param expected fingerprint taken from the loaded bytes
     * @return immutable comparison result
     * @throws NullPointerException if {@code file} or {@code expected} is {@code null}
     * @throws IllegalArgumentException if the expected size exceeds the configured bound
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    public Result check(@NotNull final Path file, @NotNull final FileFingerprint expected) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(expected, "expected");
        if (expected.size() > this.maxBytes) {
            throw new IllegalArgumentException("expected size " + expected.size() + " exceeds maximum "
                    + this.maxBytes + " bytes");
        }
        if (this.cancelled.getAsBoolean()) {
            return Result.of(State.ABORTED, file, expected, null, null);
        }

        if (isSpecial(file)) {
            return Result.of(State.UNREADABLE, file, expected, null, "not a regular file");
        }

        final InputStream input;
        try {
            input = this.store.newInputStream(file);
        } catch (final NoSuchFileException missing) {
            return Result.of(State.MISSING, file, expected, null, null);
        } catch (final IOException failure) {
            return resultFromIo(file, expected, failure);
        }

        try (input) {
            final MessageDigest digest = sha256();
            final byte[] buffer = new byte[BUFFER_SIZE];
            long count = 0;
            while (true) {
                if (this.cancelled.getAsBoolean()) {
                    return Result.of(State.ABORTED, file, expected, null, null);
                }
                final long remaining = this.maxBytes - count;
                final int requested = remaining >= BUFFER_SIZE ? BUFFER_SIZE : (int) remaining + 1;
                final int read = input.read(buffer, 0, requested);
                if (read < 0) {
                    final FileFingerprint current = new FileFingerprint(count,
                            HexFormat.of().formatHex(digest.digest()));
                    final State state = current.equals(expected) ? State.UNCHANGED : State.CHANGED;
                    return Result.of(state, file, expected, current, null);
                }
                count += read;
                if (count > this.maxBytes) {
                    return Result.of(State.CHANGED, file, expected, null,
                            "the file is larger than " + this.maxBytes + " bytes");
                }
                digest.update(buffer, 0, read);
            }
        } catch (final IOException failure) {
            return resultFromIo(file, expected, failure);
        }
    }

    /**
     * Reports a named pipe, a socket or a device, which is never opened: the open of a pipe blocks until something
     * writes to it.
     *
     * @param file file to check
     * @return {@code true} for a special file
     * @since 0.2.0
     */
    private static boolean isSpecial(@NotNull final Path file) {
        try {
            return Files.readAttributes(file, BasicFileAttributes.class).isOther();
        } catch (final IOException ignored) {
            // Opening reports a missing or unreadable file.
            return false;
        }
    }

    /**
     * Converts a stream failure to an unreadable or interrupted result.
     *
     * <p>Interruption is not a property of the file. It stops the operation, restores the interrupt flag and therefore
     * reports the same aborted state as the cooperative cancellation hook.
     *
     * @param file file being checked
     * @param expected expected fingerprint
     * @param failure stream failure
     * @return unreadable or aborted result
     */
    @NotNull
    private static Result resultFromIo(@NotNull final Path file, @NotNull final FileFingerprint expected,
                                       @NotNull final IOException failure) {
        if (failure instanceof ClosedByInterruptException || failure instanceof InterruptedIOException) {
            Thread.currentThread().interrupt();
            return Result.of(State.ABORTED, file, expected, null, null);
        }
        return Result.of(State.UNREADABLE, file, expected, null, IoReasons.of(failure));
    }

    /**
     * Acquires the mandatory digest implementation.
     *
     * @return new SHA-256 digest
     * @throws IllegalStateException if the Java platform lacks SHA-256
     */
    @NotNull
    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (final NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 is unavailable", failure);
        }
    }

    /**
     * Holds one change-detection observation.
     *
     * <p>Instances are immutable and thread-safe and use identity equality. The string form contains only the state;
     * it excludes paths, hashes and reasons.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Result {

        /**
         * Comparison state.
         */
        @NotNull
        private final State state;

        /**
         * Path that was checked.
         */
        @NotNull
        private final Path file;

        /**
         * Fingerprint supplied by the caller.
         */
        @NotNull
        private final FileFingerprint expected;

        /**
         * Complete current fingerprint where one was computed.
         */
        @Nullable
        private final FileFingerprint current;

        /**
         * Path-free detail for an unreadable or oversized file.
         */
        @Nullable
        private final String reason;

        /**
         * Stores one observation assembled by the enclosing probe.
         *
         * @param state comparison state
         * @param file checked path
         * @param expected expected fingerprint
         * @param current current fingerprint, or {@code null}
         * @param reason path-free detail, or {@code null}
         */
        private Result(@NotNull final State state, @NotNull final Path file,
                       @NotNull final FileFingerprint expected, @Nullable final FileFingerprint current,
                       @Nullable final String reason) {
            this.state = state;
            this.file = file;
            this.expected = expected;
            this.current = current;
            this.reason = reason;
        }

        /**
         * Creates one internal observation.
         *
         * @param state comparison state
         * @param file checked path
         * @param expected expected fingerprint
         * @param current current fingerprint, or {@code null}
         * @param reason path-free detail, or {@code null}
         * @return a new result
         */
        @NotNull
        private static Result of(@NotNull final State state, @NotNull final Path file,
                                 @NotNull final FileFingerprint expected, @Nullable final FileFingerprint current,
                                 @Nullable final String reason) {
            return new Result(state, file, expected, current, reason);
        }

        /**
         * Returns the comparison state.
         *
         * @return the state of the check
         */
        @NotNull
        @Contract(pure = true)
        public State state() {
            return this.state;
        }

        /**
         * Returns the path supplied to the check.
         *
         * @return checked path
         */
        @NotNull
        @Contract(pure = true)
        public Path file() {
            return this.file;
        }

        /**
         * Returns the expected fingerprint supplied to the check.
         *
         * @return expected fingerprint
         */
        @NotNull
        @Contract(pure = true)
        public FileFingerprint expected() {
            return this.expected;
        }

        /**
         * Returns the complete fingerprint read from the file.
         *
         * @return current fingerprint for an unchanged or ordinary changed file; otherwise {@code null}
         */
        @Nullable
        @Contract(pure = true)
        public FileFingerprint current() {
            return this.current;
        }

        /**
         * Returns path-free detail for an unreadable or oversized file.
         *
         * @return detail text, or {@code null} for every other result
         */
        @Nullable
        @Contract(pure = true)
        public String reason() {
            return this.reason;
        }

        /**
         * Reports whether size and digest both match.
         *
         * @return {@code true} exactly for {@link State#UNCHANGED}
         */
        @Contract(pure = true)
        public boolean isUnchanged() {
            return this.state == State.UNCHANGED;
        }

        /**
         * Returns a bounded summary without paths, hashes or reasons.
         *
         * @return the state in result notation
         */
        @NotNull
        @Override
        public String toString() {
            return "ChangeProbe.Result[" + this.state + "]";
        }
    }
}
