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
import org.jetbrains.annotations.Range;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Identifies raw file content by its byte count and SHA-256 digest.
 *
 * <p>The digest is exactly 64 lower-case hexadecimal characters. Equality compares both fields. A fingerprint reveals
 * neither the bytes nor whether they contain a secret and may therefore be used in results and messages.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param size number of raw bytes; never negative
 * @param sha256 lower-case hexadecimal SHA-256 digest
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ChangeProbe
 */
public record FileFingerprint(@Range(from = 0, to = Long.MAX_VALUE) long size, @NotNull String sha256) {

    /**
     * Validates the byte count and canonical digest spelling.
     *
     * @throws NullPointerException if {@code sha256} is {@code null}
     * @throws IllegalArgumentException if {@code size} is negative or {@code sha256} is not 64 lower-case hexadecimal
     * characters
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FileFingerprint {
        Objects.requireNonNull(sha256, "sha256");
        if (size < 0) {
            throw new IllegalArgumentException("size must not be negative: " + size);
        }
        if (sha256.length() != 64 || !sha256.chars().allMatch(FileFingerprint::isLowerHexDigit)) {
            throw new IllegalArgumentException("sha256 must be exactly 64 lower-case hexadecimal characters");
        }
    }

    /**
     * Computes the fingerprint of the given raw bytes.
     *
     * <p>The array is read during the call and is neither retained nor changed.
     *
     * @param bytes bytes to fingerprint
     * @return a new fingerprint
     * @throws NullPointerException if {@code bytes} is {@code null}
     * @throws IllegalStateException if the required SHA-256 algorithm is unavailable on the Java platform
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static FileFingerprint of(@NotNull final byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        try {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return new FileFingerprint(bytes.length, HexFormat.of().formatHex(digest.digest(bytes)));
        } catch (final NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 is unavailable", failure);
        }
    }

    /**
     * Tests whether one UTF-16 code unit belongs to the canonical digest alphabet.
     *
     * @param character code unit to test
     * @return {@code true} for a decimal digit or a lower-case letter from {@code a} through {@code f}
     */
    private static boolean isLowerHexDigit(final int character) {
        return (character >= '0' && character <= '9') || (character >= 'a' && character <= 'f');
    }
}
