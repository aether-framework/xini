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

package de.splatgames.aether.xini.intellij;

import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

/**
 * Copies the language-server jar into a content-addressed directory, so each server build is transferred once.
 *
 * <p>The copy lands in {@code <root>/<digest>/xini-lsp-all.jar}, where {@code <digest>} is the first sixteen
 * hexadecimal digits of the jar's SHA-256 digest. A different build therefore never reuses an older copy, and an
 * existing copy is reused only while its size and its digest are those of the jar. The jar is first written to a
 * uniquely named sibling
 * and then moved to its final name, atomically where the file system supports it, so a concurrent or interrupted
 * transfer never leaves a truncated jar under the final name.
 *
 * <p>The root may belong to any file system provider, including the IDE's view of a remote environment; only
 * standard {@link Files} operations are used. All operations are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniTargetEnvironment#installServerJar(Path)
 */
final class XiniServerCopy {

    /**
     * Number of hexadecimal digest digits naming the content directory.
     */
    private static final int DIGEST_DIGITS = 16;

    /**
     * Prevents construction of the stateless copy function.
     */
    private XiniServerCopy() {
    }

    /**
     * Copies a jar below a root unless an equal copy is already there.
     *
     * @param source existing jar to copy
     * @param root directory below which the content directory is created; it need not exist
     * @return the path of the copy below {@code root}
     * @throws IOException if the source cannot be read or the copy cannot be written
     * @throws NullPointerException if {@code source} or {@code root} is {@code null}
     */
    @NotNull
    static Path install(@NotNull final Path source, @NotNull final Path root) throws IOException {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(root, "root");
        final String whole = digest(source);
        final Path directory = root.resolve(whole.substring(0, DIGEST_DIGITS));
        final Path target = directory.resolve(XiniIdentity.SERVER_JAR_NAME);
        if (Files.isRegularFile(target) && Files.size(target) == Files.size(source) && digest(target).equals(whole)) {
            return target;
        }
        Files.createDirectories(directory);
        final Path partial = directory.resolve(XiniIdentity.SERVER_JAR_NAME + "." + UUID.randomUUID() + ".part");
        try {
            Files.copy(source, partial);
            try {
                Files.move(partial, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (final AtomicMoveNotSupportedException ignored) {
                Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(partial);
        }
        return target;
    }

    /**
     * Computes the SHA-256 digest of a file as lowercase hexadecimal digits.
     *
     * @param file file to read
     * @return sixty-four lowercase hexadecimal digits
     * @throws IOException if the file cannot be read
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    static String digest(@NotNull final Path file) throws IOException {
        Objects.requireNonNull(file, "file");
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Every Java platform provides SHA-256.", exception);
        }
        final byte[] buffer = new byte[64 * 1024];
        try (InputStream input = Files.newInputStream(file)) {
            int read;
            while ((read = input.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
