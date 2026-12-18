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

package de.splatgames.aether.xini.architecture.support;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.attribute.RuntimeInvisibleAnnotationsAttribute;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Resolves experimental package and enclosing-type marks from class-file resources.
 *
 * <p>Package marks and every enclosing class are considered because nested class files do not inherit either mark.
 * Results are cached per resource. Instances are mutable and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CompiledMarks {

    /**
     * Class-file descriptor of the JetBrains experimental marker.
     */
    private static final String EXPERIMENTAL = "Lorg/jetbrains/annotations/ApiStatus$Experimental;";

    /**
     * Resource reader supplied by the factory.
     */
    private final ClassBytes bytes;

    /**
     * Per-resource direct mark cache, never iterated.
     */
    private final Map<String, ResourceMark> cache = new HashMap<>();

    /**
     * Creates a resolver around a class-resource reader.
     *
     * @param bytes class-resource reader
     */
    private CompiledMarks(@NotNull final ClassBytes bytes) {
        this.bytes = bytes;
    }

    /**
     * Creates a mark resolver around an arbitrary resource reader.
     *
     * @param bytes reader receiving slash-separated class resource names
     * @return fresh resolver confined to the calling thread
     * @throws NullPointerException if {@code bytes} is {@code null}
     */
    @NotNull
    public static CompiledMarks of(@NotNull final ClassBytes bytes) {
        return new CompiledMarks(Objects.requireNonNull(bytes, "bytes"));
    }

    /**
     * Creates a resolver that reads and closes resources from a class loader.
     *
     * @param loader class loader providing class-file resources
     * @return fresh resolver confined to the calling thread
     * @throws NullPointerException if {@code loader} is {@code null}
     */
    @NotNull
    public static CompiledMarks ofClassPath(@NotNull final ClassLoader loader) {
        Objects.requireNonNull(loader, "loader");
        return of((@NotNull final String resource) -> {
            try (InputStream stream = loader.getResourceAsStream(resource)) {
                return stream == null ? null : stream.readAllBytes();
            }
        });
    }

    /**
     * Determines whether a qualified type is stable, experimental or unavailable.
     *
     * <p>An absent nested class after an existing outer class is treated as a member name and therefore stable. An
     * absent top-level class is missing.
     *
     * @param qualifiedTypeName dotted qualified type name
     * @return resolved stability mark
     * @throws NullPointerException if {@code qualifiedTypeName} is {@code null}
     * @throws UncheckedIOException if a class resource cannot be read
     * @throws IllegalArgumentException if a present resource is not a class file
     */
    @NotNull
    public Mark markOf(@NotNull final String qualifiedTypeName) {
        Objects.requireNonNull(qualifiedTypeName, "qualifiedTypeName");
        final String packageName = JavaNames.packageOf(qualifiedTypeName);
        if (packageName.isEmpty() || packageName.length() == qualifiedTypeName.length()) {
            return Mark.MISSING;
        }
        final String packagePath = packageName.replace('.', '/');
        if (this.resourceMark(packagePath + "/package-info.class") == ResourceMark.EXPERIMENTAL) {
            return Mark.EXPERIMENTAL;
        }
        final String classPart = qualifiedTypeName.substring(packageName.length() + 1);
        final String[] classes = classPart.split("\\.", -1);
        if (classes.length == 0 || classes[0].isEmpty()) {
            return Mark.MISSING;
        }
        String resource = packagePath + "/" + classes[0] + ".class";
        ResourceMark direct = this.resourceMark(resource);
        if (direct == ResourceMark.MISSING) {
            return Mark.MISSING;
        }
        if (direct == ResourceMark.EXPERIMENTAL) {
            return Mark.EXPERIMENTAL;
        }
        final StringBuilder binary = new StringBuilder(classes[0]);
        for (int index = 1; index < classes.length; index++) {
            binary.append('$').append(classes[index]);
            resource = packagePath + "/" + binary + ".class";
            direct = this.resourceMark(resource);
            if (direct == ResourceMark.MISSING) {
                return Mark.STABLE;
            }
            if (direct == ResourceMark.EXPERIMENTAL) {
                return Mark.EXPERIMENTAL;
            }
        }
        return Mark.STABLE;
    }

    /**
     * Reads and caches the direct mark of one class-file resource.
     *
     * @param resource slash-separated class resource
     * @return direct resource mark
     * @throws UncheckedIOException if the resource reader fails
     */
    @NotNull
    private ResourceMark resourceMark(@NotNull final String resource) {
        final ResourceMark cached = this.cache.get(resource);
        if (cached != null) {
            return cached;
        }
        final byte[] content;
        try {
            content = this.bytes.read(resource);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + resource, exception);
        }
        final ResourceMark result;
        if (content == null) {
            result = ResourceMark.MISSING;
        } else {
            final ClassModel model = ClassFile.of().parse(content);
            final RuntimeInvisibleAnnotationsAttribute annotations = model
                    .findAttribute(Attributes.runtimeInvisibleAnnotations()).orElse(null);
            final boolean marked = annotations != null && annotations.annotations().stream()
                    .anyMatch(annotation -> EXPERIMENTAL.equals(annotation.className().stringValue()));
            result = marked ? ResourceMark.EXPERIMENTAL : ResourceMark.STABLE;
        }
        this.cache.put(resource, result);
        return result;
    }

    /**
     * Describes the effective stability of a qualified type.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Mark {

        /**
         * No package, enclosing class or class carries the experimental mark.
         */
        STABLE,

        /**
         * The package, an enclosing class or the class carries the experimental mark.
         */
        EXPERIMENTAL,

        /**
         * The name has no resolvable top-level class resource.
         */
        MISSING
    }

    /**
     * Reads bytes for one class-path resource without loading its class.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface ClassBytes {

        /**
         * Reads one slash-separated class-file resource.
         *
         * @param resource resource such as {@code a/b/C$D.class}
         * @return complete bytes, or {@code null} when absent
         * @throws IOException if reading fails
         */
        byte @Nullable [] read(@NotNull final String resource) throws IOException;
    }

    /**
     * Stores a direct resource result, including absence.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum ResourceMark {

        /**
         * Resource does not exist.
         */
        MISSING,

        /**
         * Resource exists without a direct experimental mark.
         */
        STABLE,

        /**
         * Resource directly carries the experimental mark.
         */
        EXPERIMENTAL
    }
}
