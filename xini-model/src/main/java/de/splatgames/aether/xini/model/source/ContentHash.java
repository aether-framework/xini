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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Represents the SHA-256 digest of a byte sequence.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=contentHash :
 * final ContentHash hash = ContentHash.of("configuration".getBytes(StandardCharsets.UTF_8));
 * final String hex = hash.hex();
 * return ContentHash.parse(hex).equals(hash);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Hashing is linear in the supplied byte-array length.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class ContentHash {

    /**
     * Number of bytes in a SHA-256 digest.
     */
    public static final int LENGTH = 32;

    /**
     * Lower-case hexadecimal formatter shared by immutable instances.
     */
    @NotNull
    private static final HexFormat HEX = HexFormat.of();

    /**
     * Defensively owned digest bytes.
     */
    @NotNull
    private final byte @NotNull [] digest;

    /**
     * Stores an already validated defensive copy.
     *
     * @param digest the owned digest bytes
     */
    private ContentHash(@NotNull final byte @NotNull [] digest) {
        this.digest = digest;
    }

    /**
     * Hashes every byte of the supplied content with SHA-256.
     *
     * @param content the bytes to hash; they are neither changed nor retained
     * @return a new content hash
     * @throws NullPointerException if {@code content} is {@code null}
     * @throws IllegalStateException if SHA-256 is unavailable on the running platform
     */
    @NotNull
    @Contract(value = "null -> fail; _ -> new", pure = true)
    public static ContentHash of(@NotNull final byte @NotNull [] content) {
        Objects.requireNonNull(content, "content");
        try {
            return new ContentHash(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    /**
     * Creates a content hash from an already computed SHA-256 digest.
     *
     * @param digest the 32 digest bytes; copied immediately
     * @return a new content hash
     * @throws NullPointerException if {@code digest} is {@code null}
     * @throws IllegalArgumentException if the digest does not contain exactly 32 bytes
     */
    @NotNull
    @Contract(value = "null -> fail; _ -> new", pure = true)
    public static ContentHash ofDigest(@NotNull final byte @NotNull [] digest) {
        Objects.requireNonNull(digest, "digest");
        if (digest.length != LENGTH) {
            throw new IllegalArgumentException("a SHA-256 digest has 32 bytes: " + digest.length);
        }
        return new ContentHash(digest.clone());
    }

    /**
     * Parses exactly 64 hexadecimal digits, accepting either letter case.
     *
     * @param hex the hexadecimal SHA-256 digest
     * @return a new content hash
     * @throws NullPointerException if {@code hex} is {@code null}
     * @throws IllegalArgumentException if the input is not exactly 64 hexadecimal digits
     */
    @NotNull
    @Contract(value = "null -> fail; _ -> new", pure = true)
    public static ContentHash parse(@NotNull final String hex) {
        Objects.requireNonNull(hex, "hex");
        if (hex.length() != LENGTH * 2) {
            throw malformedHex();
        }
        final byte[] decoded;
        try {
            decoded = HEX.parseHex(hex);
        } catch (final IllegalArgumentException exception) {
            throw malformedHex();
        }
        return new ContentHash(decoded);
    }

    /**
     * Creates the fixed parse exception without exposing the rejected input.
     *
     * @return a new parse exception
     */
    @NotNull
    private static IllegalArgumentException malformedHex() {
        return new IllegalArgumentException("a SHA-256 content hash is 64 hexadecimal digits");
    }

    /**
     * Returns the digest as 64 lower-case hexadecimal digits.
     *
     * @return the canonical hexadecimal representation
     */
    @NotNull
    @Contract(pure = true)
    public String hex() {
        return HEX.formatHex(this.digest);
    }

    /**
     * Returns an independent copy of the digest bytes.
     *
     * @return a fresh 32-byte array
     */
    @Contract(value = "-> new", pure = true)
    public byte @NotNull [] toBytes() {
        return this.digest.clone();
    }

    /**
     * Compares SHA-256 digest bytes.
     *
     * @param other the value to compare
     * @return {@code true} for another content hash with identical digest bytes
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other
                || (other instanceof final ContentHash that && Arrays.equals(this.digest, that.digest));
    }

    /**
     * Returns the first four digest bytes interpreted as a big-endian integer.
     *
     * @return a content-distributed hash code
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return ((this.digest[0] & 0xFF) << 24)
                | ((this.digest[1] & 0xFF) << 16)
                | ((this.digest[2] & 0xFF) << 8)
                | (this.digest[3] & 0xFF);
    }

    /**
     * Returns the algorithm prefix followed by the complete hexadecimal digest.
     *
     * @return the canonical display form
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "sha256:" + this.hex();
    }
}
