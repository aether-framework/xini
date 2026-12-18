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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.CodingErrorAction;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * Strictly re-encodes edited text while proving that every unchanged byte is reproducible.
 *
 * <p>Every edit boundary starts a fresh charset encoder. The encoded old partitions must reconstruct the loaded byte
 * count and SHA-256 digest before their unchanged pieces may be reused. This rejects unsafe cuts in stateful encodings
 * and encoders that emit a mark for every segment. The final array is allocated only after its exact size is within the
 * caller's finite byte bound.
 *
 * <p>The operation is iterative, polls cancellation every 1,024 encoded pieces and retains no state. It is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class Reencoding {

    /**
     * Number of encoded pieces between cancellation checks.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Prevents construction of the stateless namespace.
     */
    private Reencoding() {
        throw new AssertionError("no instances");
    }

    /**
     * Encodes one edited image under the loaded image's charset and mark.
     *
     * @param image loaded byte image whose digest is the reproduction proof
     * @param oldText decoded text represented by {@code image}
     * @param changes sorted non-overlapping changes in {@code oldText} coordinates
     * @param newText edited text produced by applying {@code changes}
     * @param maxBytes greatest accepted encoded size, including the mark
     * @param cancellation cooperative cancellation token
     * @return successful bytes or one bounded failure
     * @throws NullPointerException if an argument or list element is {@code null}
     * @throws IllegalArgumentException if the changes leave {@code oldText}, overlap, or do not produce {@code newText}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static Result encode(@NotNull final XiniFileImage image, @NotNull final String oldText,
                                @NotNull final List<TextChange> changes, @NotNull final String newText,
                                @Range(from = 0, to = Integer.MAX_VALUE) final int maxBytes,
                                @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(image, "image");
        Objects.requireNonNull(oldText, "oldText");
        Objects.requireNonNull(changes, "changes");
        Objects.requireNonNull(newText, "newText");
        Objects.requireNonNull(cancellation, "cancellation").checkCancelled();
        if (maxBytes < 0) {
            throw new IllegalArgumentException("maxBytes must not be negative: " + maxBytes);
        }
        validateChanges(oldText, changes, newText, cancellation);
        if (!image.isReproducible() || !image.charset().canEncode()) {
            return Result.failed(Failure.NOT_REPRODUCIBLE, -1);
        }

        final byte[] mark = image.mark();
        final MessageDigest proof = sha256();
        proof.update(mark);
        long oldSize = mark.length;
        long newSize = mark.length;
        final int pieceCapacity = (int) Math.min((long) changes.size() * 2L + 1L, 65_537L);
        final List<byte[]> newPieces = new ArrayList<>(pieceCapacity);
        int cursor = 0;
        int processed = 0;
        boolean encodedOldPiece = false;
        for (int index = 0; index < changes.size(); index++) {
            final TextChange change = changes.get(index);
            if (cursor < change.offset()) {
                final byte[] unchanged = strictEncode(image.charset(), oldText, cursor, change.offset());
                if (unchanged == null) {
                    return Result.failed(Failure.NOT_REPRODUCIBLE, -1);
                }
                proof.update(unchanged);
                oldSize += unchanged.length;
                newSize += unchanged.length;
                newPieces.add(unchanged);
                encodedOldPiece = true;
                processed = poll(cancellation, processed);
            }
            if (change.length() > 0) {
                final byte[] replaced = strictEncode(image.charset(), oldText, change.offset(), change.end());
                if (replaced == null) {
                    return Result.failed(Failure.NOT_REPRODUCIBLE, -1);
                }
                proof.update(replaced);
                oldSize += replaced.length;
                encodedOldPiece = true;
                processed = poll(cancellation, processed);
            }
            final byte[] replacement = strictEncode(image.charset(), change.replacement(), 0,
                    change.replacement().length());
            if (replacement == null) {
                return Result.failed(Failure.UNENCODABLE, index);
            }
            newSize += replacement.length;
            newPieces.add(replacement);
            processed = poll(cancellation, processed);
            cursor = change.end();
        }
        if (cursor < oldText.length() || !encodedOldPiece) {
            final byte[] unchanged = strictEncode(image.charset(), oldText, cursor, oldText.length());
            if (unchanged == null) {
                return Result.failed(Failure.NOT_REPRODUCIBLE, -1);
            }
            proof.update(unchanged);
            oldSize += unchanged.length;
            newSize += unchanged.length;
            newPieces.add(unchanged);
            poll(cancellation, processed);
        }

        final String proofHash = HexFormat.of().formatHex(proof.digest());
        if (oldSize != image.size() || !proofHash.equals(image.contentHash().hex())) {
            return Result.failed(Failure.NOT_REPRODUCIBLE, -1);
        }
        if (newSize > maxBytes) {
            return Result.failed(Failure.TOO_LARGE, -1);
        }
        final byte[] bytes = new byte[(int) newSize];
        System.arraycopy(mark, 0, bytes, 0, mark.length);
        int output = mark.length;
        for (int index = 0; index < newPieces.size(); index++) {
            if ((index + 1) % CANCELLATION_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final byte[] piece = newPieces.get(index);
            System.arraycopy(piece, 0, bytes, output, piece.length);
            output += piece.length;
        }
        final String decoded = strictDecode(image.charset(), bytes, mark.length);
        if (!newText.equals(decoded)) {
            Arrays.fill(bytes, (byte) 0);
            return Result.failed(Failure.NOT_REPRODUCIBLE, -1);
        }
        return Result.success(bytes);
    }

    /**
     * Validates change coordinates and the caller's edited-text relation.
     *
     * @param oldText unchanged source text
     * @param changes candidate sorted changes
     * @param newText claimed edited text
     * @param cancellation cooperative cancellation token
     * @throws NullPointerException if a change is {@code null}
     * @throws IllegalArgumentException if coordinates, order or edited text disagree
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private static void validateChanges(@NotNull final String oldText, @NotNull final List<TextChange> changes,
                                        @NotNull final String newText, @NotNull final Cancellation cancellation) {
        int end = 0;
        long length = oldText.length();
        for (int index = 0; index < changes.size(); index++) {
            if ((index + 1) % CANCELLATION_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final TextChange change = Objects.requireNonNull(changes.get(index),
                    "changes contains null at index " + index);
            if (change.offset() < end || change.end() > oldText.length()) {
                throw new IllegalArgumentException("changes are not sorted non-overlapping ranges in oldText");
            }
            length += change.delta();
            end = change.end();
        }
        if (length != newText.length()) {
            throw new IllegalArgumentException("newText length does not match the changes");
        }
        final String applied = TextChanges.apply(oldText, changes, cancellation);
        if (!applied.equals(newText)) {
            throw new IllegalArgumentException("newText does not equal the applied changes");
        }
    }

    /**
     * Strictly encodes one character range with a fresh encoder.
     *
     * @param charset selected charset
     * @param text source text
     * @param start inclusive UTF-16 start
     * @param end exclusive UTF-16 end
     * @return exact encoded bytes, or {@code null} when the range is not encodable
     */
    private static byte @Nullable [] strictEncode(@NotNull final Charset charset, @NotNull final String text,
                                                   final int start, final int end) {
        final CharsetEncoder encoder = charset.newEncoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            final ByteBuffer encoded = encoder.encode(CharBuffer.wrap(text, start, end));
            final byte[] bytes = new byte[encoded.remaining()];
            encoded.get(bytes);
            return bytes;
        } catch (final CharacterCodingException ignored) {
            return null;
        }
    }

    /**
     * Strictly decodes generated bytes after the separately represented mark.
     *
     * @param charset selected charset
     * @param bytes generated complete byte sequence
     * @param offset first encoded byte after the separate mark
     * @return decoded text, or {@code null} when decoding fails
     */
    @Nullable
    private static String strictDecode(@NotNull final Charset charset, @NotNull final byte[] bytes, final int offset) {
        final CharsetDecoder decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            return decoder.decode(ByteBuffer.wrap(bytes, offset, bytes.length - offset)).toString();
        } catch (final CharacterCodingException ignored) {
            return null;
        }
    }

    /**
     * Polls cancellation after one more encoded piece.
     *
     * @param cancellation cooperative token
     * @param processed prior piece count
     * @return incremented count
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed at the interval
     */
    private static int poll(@NotNull final Cancellation cancellation, final int processed) {
        final int next = processed + 1;
        if (next % CANCELLATION_INTERVAL == 0) {
            cancellation.checkCancelled();
        }
        return next;
    }

    /**
     * Acquires the mandatory SHA-256 implementation.
     *
     * @return a fresh digest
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
     * Classifies a refused re-encoding without exposing source text.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Internal
    public enum Failure {
        /**
         * Segment encoding does not reproduce the loaded image, or generated bytes do not decode back to the text.
         */
        NOT_REPRODUCIBLE,
        /**
         * One edit replacement contains a character the selected charset cannot encode.
         */
        UNENCODABLE,
        /**
         * The exact generated byte count exceeds the finite caller limit.
         */
        TOO_LARGE
    }

    /**
     * Holds either verified bytes or one bounded failure.
     *
     * <p>The byte array is owned by the save pipeline and is returned directly; callers must not modify it. The string
     * form never contains bytes or source text. Instances are immutable by ownership and thread-safe while that
     * contract is observed.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Internal
    public static final class Result {

        /**
         * Verified bytes, or {@code null} after failure.
         */
        private final byte @Nullable [] bytes;

        /**
         * Failure category, or {@code null} after success.
         */
        @Nullable
        private final Failure failure;

        /**
         * Replacement index for an encoding failure, otherwise negative one.
         */
        private final int failedChange;

        /**
         * Stores one validated internal outcome.
         *
         * @param bytes verified bytes, or {@code null}
         * @param failure failure category, or {@code null}
         * @param failedChange failed replacement index, or negative one
         */
        private Result(@Nullable final byte[] bytes, @Nullable final Failure failure, final int failedChange) {
            this.bytes = bytes;
            this.failure = failure;
            this.failedChange = failedChange;
        }

        /**
         * Creates one successful result.
         *
         * @param bytes verified owned bytes
         * @return successful result
         */
        @NotNull
        private static Result success(@NotNull final byte[] bytes) {
            return new Result(bytes, null, -1);
        }

        /**
         * Creates one failed result.
         *
         * @param failure failure category
         * @param failedChange replacement index, or negative one
         * @return failed result
         */
        @NotNull
        private static Result failed(@NotNull final Failure failure, final int failedChange) {
            return new Result(null, failure, failedChange);
        }

        /**
         * Returns verified generated bytes.
         *
         * @return owned byte array, or {@code null} after failure
         */
        @Contract(pure = true)
        public byte @Nullable [] bytes() {
            return this.bytes;
        }

        /**
         * Returns the failure category.
         *
         * @return failure, or {@code null} after success
         */
        @Nullable
        @Contract(pure = true)
        public Failure failure() {
            return this.failure;
        }

        /**
         * Returns the edit whose replacement could not be encoded.
         *
         * @return zero-based change index for {@link Failure#UNENCODABLE}, otherwise negative one
         */
        @Contract(pure = true)
        public int failedChange() {
            return this.failedChange;
        }

        /**
         * Returns a value-free outcome summary.
         *
         * @return success byte count or failure category and index
         */
        @NotNull
        @Override
        public String toString() {
            return this.failure == null ? "Reencoding.Result[" + this.bytes.length + " bytes]"
                    : "Reencoding.Result[" + this.failure + ", failedChange=" + this.failedChange + ']';
        }
    }
}
