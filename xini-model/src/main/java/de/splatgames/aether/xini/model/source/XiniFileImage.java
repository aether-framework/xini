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

package de.splatgames.aether.xini.model.source;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;

/**
 * Describes the byte-level image and decoded text of one loaded file.
 *
 * <p>An exact image retains the raw-byte hash, size and byte-order mark observed by a XINI resolver. An image derived
 * from a host resolver hashes XINI's encoding of the supplied text; that equals the original-byte hash for well-formed
 * UTF-8, UTF-16 and UTF-32 text with the same standard mark. {@link OriginKind#hasRawBytes()} distinguishes the cases.
 * No accessor exposes file content except {@link #text()} itself, and {@link #toString()} never includes content.
 *
 * <h2>Line endings</h2>
 * LF, CRLF and lone CR are counted separately. The dominant terminator is the most frequent, with the earliest first
 * occurrence breaking ties; a file without a terminator uses LF. Other Unicode line-separator characters are ordinary
 * content.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=fileImage :
 * final byte[] bytes = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'a', '\r', '\n'};
 * final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8, 64);
 * final LoadResult.Loaded decoded = (LoadResult.Loaded) decoder.decode("mem:/a.xini", bytes);
 * final XiniFileImage image = XiniFileImage.ofBytes(
 *         ResourceId.parse("mem:/a.xini"), OriginKind.MEMORY, bytes, decoded);
 * return List.of(image.charset().name(), image.bomLength(), image.lineEnding(), image.isReproducible());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety and performance</h2>
 * Instances are immutable and thread-safe. Construction performs a bounded number of linear passes over the byte array
 * and decoded text. The loader's finite byte limit bounds that work; construction does not accept cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ContentHash
 * @see OriginKind
 */
@ApiStatus.Experimental
@Debug.Renderer(text = "toString()")
public final class XiniFileImage {

    /**
     * Canonical resource identity returned by the resolver.
     */
    @NotNull
    private final ResourceId resource;

    /**
     * Kind of resolver that supplied the file.
     */
    @NotNull
    private final OriginKind origin;

    /**
     * Charset actually selected during decoding.
     */
    @NotNull
    private final Charset charset;

    /**
     * Raw byte-order mark bytes, when known.
     */
    private final byte @NotNull [] mark;

    /**
     * Number of byte-order-mark bytes represented by the image.
     */
    private final int bomLength;

    /**
     * Digest of the exact or derived encoded bytes.
     */
    @NotNull
    private final ContentHash contentHash;

    /**
     * Number of exact or derived encoded bytes.
     */
    private final long size;

    /**
     * Dominant line terminator.
     */
    @NotNull
    private final String lineEnding;

    /**
     * Number of lone LF terminators.
     */
    private final int lfCount;

    /**
     * Number of CRLF terminators.
     */
    private final int crlfCount;

    /**
     * Number of lone CR terminators.
     */
    private final int crCount;

    /**
     * Whether the text ends with a recognized terminator.
     */
    private final boolean finalNewline;

    /**
     * Whether strict re-encoding reproduces the represented byte sequence.
     */
    private final boolean reproducible;

    /**
     * Decoded source text without the stripped mark.
     */
    @NotNull
    private final SourceText text;

    /**
     * Stores a complete validated image and derives its line census.
     *
     * @param resource the canonical identity
     * @param origin the answering resolver kind
     * @param charset the effective charset
     * @param mark the owned mark bytes
     * @param bomLength the represented mark length
     * @param contentHash the encoded-byte digest
     * @param size the encoded-byte count
     * @param reproducible whether strict encoding reproduces the bytes
     * @param text the decoded text
     */
    private XiniFileImage(@NotNull final ResourceId resource,
                          @NotNull final OriginKind origin,
                          @NotNull final Charset charset,
                          @NotNull final byte @NotNull [] mark,
                          final int bomLength,
                          @NotNull final ContentHash contentHash,
                          final long size,
                          final boolean reproducible,
                          @NotNull final SourceText text) {
        this.resource = resource;
        this.origin = origin;
        this.charset = charset;
        this.mark = mark;
        this.bomLength = bomLength;
        this.contentHash = contentHash;
        this.size = size;
        this.reproducible = reproducible;
        this.text = text;
        final Census census = Census.of(text.asString());
        this.lineEnding = census.lineEnding();
        this.lfCount = census.lfCount();
        this.crlfCount = census.crlfCount();
        this.crCount = census.crCount();
        this.finalNewline = census.finalNewline();
    }

    /**
     * Creates an exact image from raw bytes and their successful decoding.
     *
     * <p>The bytes are copied only into the digest and mark facts and are not retained. Reproducibility requires strict
     * encoding of the decoded text to equal every byte after the stripped mark.
     *
     * @param resource the canonical identity returned by the resolver
     * @param origin the resolver kind that observed the bytes
     * @param bytes the exact encoded bytes, including any mark
     * @param decoded the successful decoding of {@code bytes}
     * @return a new immutable image
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the decoded mark is longer than the byte sequence
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new", pure = true)
    public static XiniFileImage ofBytes(@NotNull final ResourceId resource,
                                        @NotNull final OriginKind origin,
                                        @NotNull final byte @NotNull [] bytes,
                                        @NotNull final LoadResult.Loaded decoded) {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(decoded, "decoded");
        final int bomLength = decoded.text().bomLength();
        if (bomLength > bytes.length) {
            throw new IllegalArgumentException("the byte-order mark is longer than the file");
        }
        final byte[] mark = Arrays.copyOf(bytes, bomLength);
        final byte[] encoded = strictEncode(decoded.charset(), decoded.text().asString());
        final boolean reproducible = !decoded.replacedMalformedInput()
                && encoded != null
                && Arrays.equals(bytes, bomLength, bytes.length, encoded, 0, encoded.length);
        return new XiniFileImage(resource, origin, decoded.charset(), mark, bomLength, ContentHash.of(bytes),
                bytes.length, reproducible, decoded.text());
    }

    /**
     * Creates a derived image for decoded text whose original bytes were not available.
     *
     * <p>The represented byte sequence is the standard mark, when the effective charset and mark length agree, followed
     * by a strict encoding of the text. A charset encoder that writes its own standard mark retains it as part of that
     * encoding rather than representing it separately. If strict encoding is impossible, the charset's replacement
     * encoding is used; a decoder-only charset falls back to UTF-8. Such a fallback image is not reproducible.
     *
     * @param resource the canonical identity returned by the resolver
     * @param origin the resolver kind that supplied the text
     * @param decoded the successful decoded-text result
     * @return a new immutable image
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static XiniFileImage ofText(@NotNull final ResourceId resource,
                                       @NotNull final OriginKind origin,
                                       @NotNull final LoadResult.Loaded decoded) {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(decoded, "decoded");
        final int bomLength = decoded.text().bomLength();
        final byte[] candidate = standardMark(decoded.charset());
        final String value = decoded.text().asString();
        final byte[] strict = strictEncode(decoded.charset(), value);
        final byte[] encoded = strict != null ? strict
                : value.getBytes(decoded.charset().canEncode() ? decoded.charset() : StandardCharsets.UTF_8);
        final byte[] mark = candidate.length == bomLength && !encoderWritesMark(decoded.charset())
                ? candidate : new byte[0];
        final byte[] bytes = new byte[mark.length + encoded.length];
        System.arraycopy(mark, 0, bytes, 0, mark.length);
        System.arraycopy(encoded, 0, bytes, mark.length, encoded.length);
        final boolean reproducible = !decoded.replacedMalformedInput() && strict != null && mark.length == bomLength;
        return new XiniFileImage(resource, origin, decoded.charset(), mark, bomLength, ContentHash.of(bytes),
                bytes.length, reproducible, decoded.text());
    }

    /**
     * Strictly encodes text or reports that encoding is impossible.
     *
     * @param charset the target charset
     * @param value the text to encode
     * @return the exact encoded bytes, or {@code null} when strict encoding fails
     */
    private static byte @Nullable [] strictEncode(@NotNull final Charset charset, @NotNull final String value) {
        if (!charset.canEncode()) {
            return null;
        }
        try {
            final ByteBuffer buffer = charset.newEncoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .encode(CharBuffer.wrap(value));
            final byte[] result = new byte[buffer.remaining()];
            buffer.get(result);
            return result;
        } catch (final CharacterCodingException ignored) {
            return null;
        }
    }

    /**
     * Reports whether an encoder emits the standard mark as part of every encoding.
     *
     * @param charset the charset to classify
     * @return {@code true} when the encoder writes a mark before text bytes
     */
    private static boolean encoderWritesMark(@NotNull final Charset charset) {
        return switch (charset.name()) {
            case "UTF-16", "x-UTF-16LE-BOM", "X-UTF-32LE-BOM", "X-UTF-32BE-BOM" -> true;
            default -> false;
        };
    }

    /**
     * Returns the standard mark for exact UTF encodings.
     *
     * @param charset the effective charset
     * @return a fresh mark array, or an empty array for other charsets
     */
    private static byte @NotNull [] standardMark(@NotNull final Charset charset) {
        return switch (charset.name()) {
            case "UTF-8" -> new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
            case "UTF-16", "UTF-16BE" -> new byte[]{(byte) 0xFE, (byte) 0xFF};
            case "UTF-16LE", "x-UTF-16LE-BOM" -> new byte[]{(byte) 0xFF, (byte) 0xFE};
            case "UTF-32BE", "X-UTF-32BE-BOM" -> new byte[]{0, 0, (byte) 0xFE, (byte) 0xFF};
            case "UTF-32LE", "X-UTF-32LE-BOM" -> new byte[]{(byte) 0xFF, (byte) 0xFE, 0, 0};
            default -> new byte[0];
        };
    }

    /**
     * Returns the canonical identity selected by resolution.
     *
     * @return the immutable resource identity
     */
    @NotNull
    @Contract(pure = true)
    public ResourceId resource() {
        return this.resource;
    }

    /**
     * Returns the kind of resolver that supplied the file.
     *
     * @return the origin classification
     */
    @NotNull
    @Contract(pure = true)
    public OriginKind origin() {
        return this.origin;
    }

    /**
     * Returns the charset actually selected during decoding.
     *
     * @return the effective charset
     */
    @NotNull
    @Contract(pure = true)
    public Charset charset() {
        return this.charset;
    }

    /**
     * Returns the number of byte-order-mark bytes represented by this image.
     *
     * <p>An exact image reports bytes stripped before decoding. A derived image reports the mark length of its supplied
     * text. A self-marking charset encoder retains its mark in the encoding, so the derived mark can be empty.
     *
     * @return zero, two, three or four
     */
    @Contract(pure = true)
    public @Range(from = 0, to = 4) int bomLength() {
        return this.bomLength;
    }

    /**
     * Returns the observed or derived byte-order mark.
     *
     * <p>A derived image can have an empty mark while {@link #bomLength()} is nonzero when the charset and mark length
     * do not identify one standard mark. In that case the image is not reproducible.
     *
     * @return a fresh array containing at most four bytes
     */
    @Contract(value = "-> new", pure = true)
    public byte @NotNull [] mark() {
        return this.mark.clone();
    }

    /**
     * Returns the SHA-256 digest of the exact or derived encoded bytes.
     *
     * @return the immutable content hash
     */
    @NotNull
    @Contract(pure = true)
    public ContentHash contentHash() {
        return this.contentHash;
    }

    /**
     * Returns the number of exact or derived encoded bytes, including a mark.
     *
     * @return a nonnegative byte count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Long.MAX_VALUE) long size() {
        return this.size;
    }

    /**
     * Returns the dominant recognized line terminator.
     *
     * @return LF, CRLF or CR; LF when the text has no terminator
     */
    @NotNull
    @Contract(pure = true)
    public String lineEnding() {
        return this.lineEnding;
    }

    /**
     * Returns the number of LF terminators not preceded by CR.
     *
     * @return the lone-LF count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int lfCount() {
        return this.lfCount;
    }

    /**
     * Returns the number of CRLF terminators.
     *
     * @return the CRLF count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int crlfCount() {
        return this.crlfCount;
    }

    /**
     * Returns the number of CR terminators not followed by LF.
     *
     * @return the lone-CR count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int crCount() {
        return this.crCount;
    }

    /**
     * Reports whether decoded text ends in LF or CR.
     *
     * @return {@code true} exactly when a recognized terminator ends the text
     */
    @Contract(pure = true)
    public boolean hasFinalNewline() {
        return this.finalNewline;
    }

    /**
     * Reports whether strict encoding with the represented mark reproduces the represented bytes.
     *
     * @return {@code true} when unchanged saving can encode the byte sequence exactly
     */
    @Contract(pure = true)
    public boolean isReproducible() {
        return this.reproducible;
    }

    /**
     * Returns the exact decoded text without a stripped byte-order mark.
     *
     * @return the same immutable source-text instance supplied at construction
     */
    @NotNull
    @Contract(pure = true)
    public SourceText text() {
        return this.text;
    }

    /**
     * Compares the byte-level identity and structural decoded text of two images.
     *
     * @param other the value to compare
     * @return {@code true} when every represented file fact is equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof final XiniFileImage that
                && this.bomLength == that.bomLength
                && this.size == that.size
                && this.reproducible == that.reproducible
                && this.resource.equals(that.resource)
                && this.origin == that.origin
                && this.charset.equals(that.charset)
                && Arrays.equals(this.mark, that.mark)
                && this.contentHash.equals(that.contentHash)
                && this.text.equals(that.text);
    }

    /**
     * Hashes identity and content without identity-based enum hashing.
     *
     * @return a deterministic hash consistent with equality
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return 31 * this.resource.hashCode() + this.contentHash.hashCode();
    }

    /**
     * Names a resource for a {@code toString}: the last segment of a file path, otherwise the canonical form, so that
     * no directory above the file is revealed.
     *
     * @param resource the resource
     * @return the shown name
     */
    @NotNull
    private static String shown(@NotNull final ResourceId resource) {
        final String canonical = resource.canonical();
        if (!"file".equals(resource.scheme())) {
            return canonical;
        }
        final int slash = Math.max(canonical.lastIndexOf('/'), canonical.lastIndexOf('\\'));
        return slash < 0 ? canonical : canonical.substring(slash + 1);
    }

    /**
     * Returns a bounded summary containing identity and fingerprints but no decoded content.
     *
     * @return the bounded non-content summary
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "XiniFileImage[" + shown(this.resource) + ", " + this.origin + ", " + this.charset.name()
                + ", bom=" + this.bomLength + ", " + this.size + " bytes, sha256:"
                + this.contentHash.hex().substring(0, 12) + "]";
    }

    /**
     * Carries a one-pass line-ending census.
     *
     * @param lineEnding the dominant ending
     * @param lfCount the lone-LF count
     * @param crlfCount the CRLF count
     * @param crCount the lone-CR count
     * @param finalNewline whether text ends in LF or CR
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Census(@NotNull String lineEnding, int lfCount, int crlfCount, int crCount, boolean finalNewline) {

        /**
         * Scans text once and chooses a dominant terminator by count and first occurrence.
         *
         * @param value the decoded text
         * @return the complete census
         */
        @NotNull
        private static Census of(@NotNull final String value) {
            int lf = 0;
            int crlf = 0;
            int cr = 0;
            int firstLf = Integer.MAX_VALUE;
            int firstCrlf = Integer.MAX_VALUE;
            int firstCr = Integer.MAX_VALUE;
            for (int index = 0; index < value.length(); index++) {
                final char current = value.charAt(index);
                if (current == '\r') {
                    if (index + 1 < value.length() && value.charAt(index + 1) == '\n') {
                        if (firstCrlf == Integer.MAX_VALUE) {
                            firstCrlf = index;
                        }
                        crlf++;
                        index++;
                    } else {
                        if (firstCr == Integer.MAX_VALUE) {
                            firstCr = index;
                        }
                        cr++;
                    }
                } else if (current == '\n') {
                    if (firstLf == Integer.MAX_VALUE) {
                        firstLf = index;
                    }
                    lf++;
                }
            }
            final int maximum = Math.max(lf, Math.max(crlf, cr));
            final String ending;
            if (maximum == 0) {
                ending = "\n";
            } else {
                int earliest = Integer.MAX_VALUE;
                String selected = "\n";
                if (lf == maximum) {
                    earliest = firstLf;
                }
                if (crlf == maximum && firstCrlf < earliest) {
                    earliest = firstCrlf;
                    selected = "\r\n";
                }
                if (cr == maximum && firstCr < earliest) {
                    selected = "\r";
                }
                ending = selected;
            }
            final boolean finalNewline = !value.isEmpty()
                    && (value.charAt(value.length() - 1) == '\n' || value.charAt(value.length() - 1) == '\r');
            return new Census(ending, lf, crlf, cr, finalNewline);
        }
    }
}
