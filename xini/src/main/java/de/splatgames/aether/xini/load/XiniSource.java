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

package de.splatgames.aether.xini.load;

import de.splatgames.aether.xini.internal.session.ClasspathMember;
import de.splatgames.aether.xini.internal.load.SourceSpec;
import de.splatgames.aether.xini.model.load.LoadLimits;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Describes a file, resource, text, byte array, stream snapshot, or named in-memory file to load.
 *
 * <p>Factories other than {@link #stream(String, InputStream)} perform no source I/O. A file path becomes absolute and
 * real when a load starts. A resource is looked up below its anchor package or the directory containing its supplied
 * class-loader name. Text supplied as a Java string must be well-formed UTF-16 and is encoded as UTF-8 independently of
 * loader charset settings. Named text, bytes, streams, resources, and memory-file sources choose their language level
 * from marker and extension; unnamed {@link #text(String)} is XINI level. A text, byte-array, or stream root has no
 * place of its own. Its relative includes come from the one include member of the loader: one memory set, one
 * class-path member, or one host resolver; the file-system root never answers them. With several such members each
 * include, optional or not, is {@code XINI1423}; without any, each include is denied with {@code XINI1404}. A root
 * whose includes belong to one member is loaded from that member: as a file, a resource, or a memory root.
 *
 * <h2>Parsing text</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=facadeParseText :
 * return Xini.parse("[server]\nport = 8080\n").getString("server.port");
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Source descriptors are immutable and thread-safe. A memory descriptor observes its live file set separately for each
 * load. Diagnostics identify a memory source as {@code mem:/<name>}. Source summaries contain only kind and name,
 * never content.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface XiniSource {

    /**
     * Describes a path on the default file system without opening it.
     *
     * @param file path resolved at load time
     * @return a new file source
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the path belongs to another file system
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static XiniSource file(@NotNull final Path file) {
        Objects.requireNonNull(file, "file");
        if (!file.getFileSystem().equals(FileSystems.getDefault())) {
            throw new IllegalArgumentException("only a path of the default file system can be loaded");
        }
        return SourceSpec.file(file);
    }

    /**
     * Describes a class-path resource below an anchor class's package.
     *
     * <p>For an anchor in package {@code example.config}, the name {@code defaults/app.xini} resolves to
     * {@code example/config/defaults/app.xini}. The root is read only through that anchor, and its relative includes
     * are resolved only below the anchor package; no configured resolver member is asked for the root or for them, so a
     * missing include is {@code XINI1403} even when a memory set or another class-path member has a file of that
     * name.
     *
     * @param anchor class or interface through which resources are accessed
     * @param name non-empty slash-separated name below the anchor package
     * @return a new class-path resource source
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the anchor is primitive or an array, or if the name is malformed
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static XiniSource resource(@NotNull final Class<?> anchor, @NotNull final String name) {
        final ClasspathMember member = ClasspathMember.anchor(Objects.requireNonNull(anchor, "anchor"));
        final String request = SourceSpec.resourceName(Objects.requireNonNull(name, "name"));
        return SourceSpec.resource(member, request);
    }

    /**
     * Describes a class-path resource through an explicit loader.
     *
     * <p>The last slash separates the member root from its root request. For example, {@code conf/app.xini} creates a
     * member rooted at {@code conf} and requests {@code app.xini}. The root is read only through the supplied loader,
     * and its relative includes are resolved only through that loader below {@code conf}; no configured resolver member
     * is asked for the root or for them. A name without a slash uses the class-loader root.
     *
     * @param loader class loader used for resource access
     * @param name non-empty slash-separated class-loader resource name
     * @return a new class-path resource source
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the name is malformed
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static XiniSource resource(@NotNull final ClassLoader loader, @NotNull final String name) {
        Objects.requireNonNull(loader, "loader");
        final String normalized = SourceSpec.resourceName(Objects.requireNonNull(name, "name"));
        final int slash = normalized.lastIndexOf('/');
        final String prefix = slash < 0 ? "" : normalized.substring(0, slash);
        final String request = normalized.substring(slash + 1);
        return SourceSpec.resource(ClasspathMember.loader(loader, prefix), request);
    }

    /**
     * Describes an immediate snapshot of an input stream.
     *
     * <p>The stream is consumed synchronously before returning and is not closed. The resulting descriptor is
     * independent of subsequent stream changes. At most {@value LoadLimits#MAX_FILE_BYTES_CEILING} bytes are retained;
     * the loader's configured per-file limit is still enforced later and may be lower.
     *
     * @param name slash-separated memory name
     * @param stream stream read immediately but not closed
     * @return a new immutable byte source
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the name is malformed or the stream exceeds the hard byte ceiling
     * @throws UncheckedIOException if reading the stream fails
     */
    @NotNull
    @Blocking
    static XiniSource stream(@NotNull final String name, @NotNull final InputStream stream) {
        final String normalized = SourceSpec.memoryName(Objects.requireNonNull(name, "name"));
        return SourceSpec.bytes(normalized, readStream(Objects.requireNonNull(stream, "stream")));
    }

    /**
     * Reads one stream through a fixed-size transfer buffer and enforces the absolute byte ceiling.
     *
     * @param stream non-null source stream
     * @return all observed bytes
     * @throws IllegalArgumentException if the stream exceeds the hard byte ceiling
     * @throws UncheckedIOException if reading fails
     */
    private static byte @NotNull [] readStream(@NotNull final InputStream stream) {
        final byte[] transfer = new byte[8192];
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        long count = 0;
        try {
            while (true) {
                final int read = stream.read(transfer);
                if (read < 0) {
                    break;
                }
                if (read == 0) {
                    final int single = stream.read();
                    if (single < 0) {
                        break;
                    }
                    count++;
                    if (count > LoadLimits.MAX_FILE_BYTES_CEILING) {
                        throw streamTooLarge();
                    }
                    output.write(single);
                    continue;
                }
                count += read;
                if (count > LoadLimits.MAX_FILE_BYTES_CEILING) {
                    throw streamTooLarge();
                }
                output.write(transfer, 0, read);
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return output.toByteArray();
    }

    /**
     * Creates the stable hard-ceiling failure.
     *
     * @return a new exception
     */
    @NotNull
    private static IllegalArgumentException streamTooLarge() {
        return new IllegalArgumentException("the stream holds more than 2147483639 bytes");
    }

    /**
     * Describes unnamed XINI-level text held under the name {@code <text>}.
     *
     * @param text well-formed Java text
     * @return a new text source
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} is not well-formed UTF-16
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static XiniSource text(@NotNull final String text) {
        return SourceSpec.text("<text>", Objects.requireNonNull(text, "text"), true);
    }

    /**
     * Describes text whose language level is detected from marker and name.
     *
     * @param name slash-separated memory name
     * @param text well-formed Java text
     * @return a new named text source
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the name is malformed or either string is not well-formed UTF-16
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static XiniSource text(@NotNull final String name, @NotNull final String text) {
        return SourceSpec.text(Objects.requireNonNull(name, "name"), Objects.requireNonNull(text, "text"), false);
    }

    /**
     * Describes copied encoded bytes whose language level is detected from marker and name.
     *
     * @param name slash-separated memory name
     * @param bytes encoded bytes copied immediately
     * @return a new byte source
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the name is malformed or not well-formed UTF-16
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static XiniSource bytes(@NotNull final String name, @NotNull final byte[] bytes) {
        return SourceSpec.bytes(Objects.requireNonNull(name, "name"), Objects.requireNonNull(bytes, "bytes"));
    }

    /**
     * Describes a named file looked up from a live in-memory set at load time.
     *
     * <p>The root is read only from {@code files}, and its relative includes are resolved only in {@code files}; no
     * other configured memory set, class-path member or host resolver is asked for them, so a missing include is
     * {@code XINI1403}.
     *
     * @param files live thread-safe file set
     * @param name slash-separated memory name
     * @return a new memory source
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the name is malformed or not well-formed UTF-16
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static XiniSource memory(@NotNull final XiniMemoryFiles files, @NotNull final String name) {
        return SourceSpec.memory(Objects.requireNonNull(files, "files"), Objects.requireNonNull(name, "name"));
    }

    /**
     * Returns the path spelling or normalized in-memory name used to describe the source.
     *
     * @return a non-null source name without content
     */
    @NotNull
    String name();
}
