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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Describes the complete outcome of one atomic-file-writer call.
 *
 * <p>A successful outcome carries the fingerprint of the exact bytes supplied to the writer. A failed outcome carries
 * a path-free reason and, where an I/O operation failed, its exception. Paths and byte content never appear in the
 * string form. Instances use identity equality because a failure may carry an exception.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AtomicFileWriter
 */
public final class WriteOutcome {

    /**
     * Classifies how the call completed.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Status {

        /**
         * The target was replaced atomically.
         */
        WRITTEN,

        /**
         * The target was rewritten in place after an atomic move was unavailable and fallback was allowed.
         */
        WRITTEN_IN_PLACE,

        /**
         * The requested content was not written successfully.
         */
        FAILED
    }

    /**
     * Classifies a failed write without exposing a path or file content.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Failure {

        /**
         * The target or its directory did not permit the write.
         */
        NOT_WRITABLE,

        /**
         * An unclassified I/O operation failed.
         */
        IO_ERROR,

        /**
         * Every configured atomic-replacement attempt was refused.
         */
        REPLACE_REFUSED,

        /**
         * The target cannot be replaced atomically where it lies.
         */
        ATOMIC_MOVE_UNSUPPORTED,

        /**
         * Cancellation or thread interruption stopped the write.
         */
        CANCELLED
    }

    /**
     * Completion category.
     */
    @NotNull
    private final Status status;

    /**
     * Failure category, absent after a successful write.
     */
    @Nullable
    private final Failure failure;

    /**
     * Resolved target when available, otherwise the path supplied by the caller.
     */
    @NotNull
    private final Path target;

    /**
     * Fingerprint of successfully written bytes.
     */
    @Nullable
    private final FileFingerprint fingerprint;

    /**
     * Number of replacement calls made.
     */
    private final int attempts;

    /**
     * Whether the target is known to retain its pre-call content.
     */
    private final boolean targetUntouched;

    /**
     * Temporary file that cleanup could not remove.
     */
    @Nullable
    private final Path leftover;

    /**
     * Path-free failure text.
     */
    @Nullable
    private final String reason;

    /**
     * I/O failure underlying a failed result.
     */
    @Nullable
    private final IOException cause;

    /**
     * Stores one validated result assembled by the writer.
     *
     * @param status completion category
     * @param failure failure category, or {@code null}
     * @param target affected target
     * @param fingerprint written-content fingerprint, or {@code null}
     * @param attempts replacement-call count
     * @param targetUntouched whether the prior target content is known to remain
     * @param leftover undeleted temporary path, or {@code null}
     * @param reason path-free failure reason, or {@code null}
     * @param cause underlying I/O failure, or {@code null}
     * @throws NullPointerException if {@code status} or {@code target} is {@code null}
     */
    private WriteOutcome(@NotNull final Status status, @Nullable final Failure failure, @NotNull final Path target,
                         @Nullable final FileFingerprint fingerprint,
                         @Range(from = 0, to = 17) final int attempts, final boolean targetUntouched,
                         @Nullable final Path leftover, @Nullable final String reason,
                         @Nullable final IOException cause) {
        this.status = Objects.requireNonNull(status, "status");
        this.failure = failure;
        this.target = Objects.requireNonNull(target, "target");
        this.fingerprint = fingerprint;
        this.attempts = attempts;
        this.targetUntouched = targetUntouched;
        this.leftover = leftover;
        this.reason = reason;
        this.cause = cause;
    }

    /**
     * Creates a successful result.
     *
     * @param status written status
     * @param target resolved target
     * @param fingerprint fingerprint of written bytes
     * @param attempts replacement-call count
     * @param leftover undeleted temporary path, or {@code null}
     * @return the successful result
     */
    @NotNull
    static WriteOutcome written(@NotNull final Status status, @NotNull final Path target,
                                @NotNull final FileFingerprint fingerprint,
                                @Range(from = 0, to = 17) final int attempts, @Nullable final Path leftover) {
        return new WriteOutcome(status, null, target, fingerprint, attempts, false, leftover, null, null);
    }

    /**
     * Creates a failed result.
     *
     * @param failure failure category
     * @param target resolved or requested target
     * @param attempts replacement-call count
     * @param targetUntouched whether the prior target content is known to remain
     * @param leftover undeleted temporary path, or {@code null}
     * @param reason path-free reason
     * @param cause underlying I/O failure, or {@code null}
     * @return the failed result
     * @throws NullPointerException if {@code failure}, {@code target} or {@code reason} is {@code null}
     */
    @NotNull
    static WriteOutcome failed(@NotNull final Failure failure, @NotNull final Path target,
                               @Range(from = 0, to = 17) final int attempts, final boolean targetUntouched,
                               @Nullable final Path leftover, @NotNull final String reason,
                               @Nullable final IOException cause) {
        return new WriteOutcome(Status.FAILED, Objects.requireNonNull(failure, "failure"), target, null, attempts,
                targetUntouched, leftover, Objects.requireNonNull(reason, "reason"), cause);
    }

    /**
     * Returns how the write completed.
     *
     * @return atomic success, in-place success or failure
     */
    @NotNull
    @Contract(pure = true)
    public Status status() {
        return this.status;
    }

    /**
     * Returns why the write failed.
     *
     * @return the failure category when {@link #status()} is {@link Status#FAILED}; otherwise {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public Failure failure() {
        return this.failure;
    }

    /**
     * Reports whether either supported write mode completed.
     *
     * @return {@code true} unless the status is {@link Status#FAILED}
     */
    @Contract(pure = true)
    public boolean isWritten() {
        return this.status != Status.FAILED;
    }

    /**
     * Returns the affected path.
     *
     * <p>The path is the resolved real path once resolution succeeded; otherwise it is exactly the caller's path.
     *
     * @return affected target path
     */
    @NotNull
    @Contract(pure = true)
    public Path target() {
        return this.target;
    }

    /**
     * Returns the fingerprint of bytes that were written successfully.
     *
     * @return the written fingerprint, or {@code null} after failure
     */
    @Nullable
    @Contract(pure = true)
    public FileFingerprint fingerprint() {
        return this.fingerprint;
    }

    /**
     * Returns the number of atomic-replacement calls made.
     *
     * @return a value from zero through seventeen
     */
    @Contract(pure = true)
    public @Range(from = 0, to = 17) int attempts() {
        return this.attempts;
    }

    /**
     * Reports whether the target is known to retain its content from before the call.
     *
     * <p>The value is {@code true} for every failure except a failed or cancelled in-place rewrite. It is
     * {@code false} after either successful write mode.
     *
     * @return whether the pre-call target content is known to remain
     */
    @Contract(pure = true)
    public boolean targetUntouched() {
        return this.targetUntouched;
    }

    /**
     * Returns a temporary path cleanup could not remove.
     *
     * @return undeleted temporary path, or {@code null} when cleanup succeeded or no temporary file was created
     */
    @Nullable
    @Contract(pure = true)
    public Path leftover() {
        return this.leftover;
    }

    /**
     * Returns path-free failure text.
     *
     * <p>The value may contain operating-system text but never a path or file content.
     *
     * @return failure reason, or {@code null} after success
     */
    @Nullable
    @Contract(pure = true)
    public String reason() {
        return this.reason;
    }

    /**
     * Returns the I/O failure underlying a failed outcome.
     *
     * @return I/O cause when one exists; otherwise {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public IOException cause() {
        return this.cause;
    }

    /**
     * Returns a bounded summary that excludes paths and byte content.
     *
     * @return status, failure category, attempt count and optional path-free reason
     */
    @NotNull
    @Override
    public String toString() {
        final String failureText = this.failure == null ? "" : " " + this.failure;
        final String reasonText = this.reason == null ? "" : ": " + this.reason;
        return "WriteOutcome[" + this.status + failureText + ", attempts=" + this.attempts + reasonText + "]";
    }
}
