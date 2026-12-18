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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Finds the XINI diagnostic-code enums on the test class path.
 *
 * <p>The search reads class files instead of naming enums, so an enum that a module adds is covered without a change
 * here. It walks every directory and jar of {@code java.class.path} for top-level classes
 * {@code de/splatgames/aether/xini/**}{@code /diagnostic/*Codes.class} and keeps the enums that implement the
 * framework's {@code DiagnosticCode}. A module the conformance suite does not depend on is not on that path, and its
 * enum is not found.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CodeEnums {

    /**
     * Class-file path of a code enum, relative to a class-path root, with {@code /} as separator.
     */
    private static final Pattern CLASS_FILE =
            Pattern.compile("de/splatgames/aether/xini/(?:[a-z0-9]+/)*diagnostic/Xini[A-Za-z0-9]*Codes\\.class");

    /**
     * Largest number of entries one class-path directory or jar may hold before the walk is refused.
     */
    private static final int MAX_ENTRIES = 1_000_000;

    /**
     * Prevents instantiation of the static helper.
     */
    private CodeEnums() {
    }

    /**
     * Returns the code enums of the current class path in class-name order.
     *
     * @return immutable enums implementing {@code DiagnosticCode}, each once
     * @throws UncheckedIOException if a class-path entry cannot be read
     * @throws IllegalStateException if a class-path entry holds more than a million entries
     */
    @NotNull
    @Unmodifiable
    static List<Class<? extends Enum<?>>> discover() {
        final String classPath = System.getProperty("java.class.path", "");
        final TreeSet<String> names = new TreeSet<>();
        for (final String entry : classPath.split(Pattern.quote(java.io.File.pathSeparator))) {
            if (entry.isEmpty()) {
                continue;
            }
            final Path path = Path.of(entry);
            if (Files.isDirectory(path)) {
                names.addAll(fromDirectory(path));
            } else if (Files.isRegularFile(path) && entry.endsWith(".jar")) {
                names.addAll(fromJar(path));
            }
        }
        final List<Class<? extends Enum<?>>> enums = new ArrayList<>();
        for (final String name : names) {
            final Class<?> type = load(name);
            if (type.isEnum() && DiagnosticCode.class.isAssignableFrom(type)) {
                @SuppressWarnings("unchecked")
                final Class<? extends Enum<?>> codes = (Class<? extends Enum<?>>) type;
                enums.add(codes);
            }
        }
        return List.copyOf(enums);
    }

    /**
     * Returns the codes one enum declares, in declaration order.
     *
     * @param codes code enum
     * @return immutable codes of the enum
     * @throws NullPointerException if {@code codes} is {@code null}
     * @throws IllegalArgumentException if a constant does not implement {@code DiagnosticCode}
     */
    @NotNull
    @Unmodifiable
    static List<DiagnosticCode> codes(@NotNull final Class<? extends Enum<?>> codes) {
        final List<DiagnosticCode> result = new ArrayList<>();
        for (final Enum<?> constant : Objects.requireNonNull(codes, "codes").getEnumConstants()) {
            if (!(constant instanceof final DiagnosticCode code)) {
                throw new IllegalArgumentException(codes.getName() + '.' + constant.name() + " is no diagnostic code");
            }
            result.add(code);
        }
        return List.copyOf(result);
    }

    /**
     * Returns the directory name of an enum below {@code diagnostics/}: its simple name in lower-case words joined
     * by hyphens, {@code XiniSyntaxCodes} becoming {@code xini-syntax-codes}.
     *
     * @param codes code enum
     * @return kebab-case directory name
     * @throws NullPointerException if {@code codes} is {@code null}
     */
    @NotNull
    static String directory(@NotNull final Class<?> codes) {
        return Objects.requireNonNull(codes, "codes").getSimpleName()
                .replaceAll("([a-z0-9])([A-Z])", "$1-$2").toLowerCase(Locale.ROOT);
    }

    /**
     * Collects the binary names of the code-enum class files below one class-path directory.
     *
     * @param root class-path directory
     * @return binary class names, unsorted
     * @throws UncheckedIOException if the directory cannot be walked
     * @throws IllegalStateException if the directory holds more than a million entries
     */
    @NotNull
    private static List<String> fromDirectory(@NotNull final Path root) {
        final List<String> names = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            final List<Path> all = files.limit(MAX_ENTRIES + 1L).toList();
            if (all.size() > MAX_ENTRIES) {
                throw new IllegalStateException("more than " + MAX_ENTRIES + " entries below " + root);
            }
            for (final Path file : all) {
                final String relative = root.relativize(file).toString().replace(java.io.File.separatorChar, '/');
                if (CLASS_FILE.matcher(relative).matches()) {
                    names.add(binaryName(relative));
                }
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot walk class-path directory " + root, exception);
        }
        return names;
    }

    /**
     * Collects the binary names of the code-enum class files of one jar.
     *
     * @param jar class-path jar
     * @return binary class names, unsorted
     * @throws UncheckedIOException if the jar cannot be read
     * @throws IllegalStateException if the jar holds more than a million entries
     */
    @NotNull
    private static List<String> fromJar(@NotNull final Path jar) {
        final List<String> names = new ArrayList<>();
        try (JarFile file = new JarFile(jar.toFile())) {
            final Enumeration<JarEntry> entries = file.entries();
            int seen = 0;
            while (entries.hasMoreElements()) {
                if (++seen > MAX_ENTRIES) {
                    throw new IllegalStateException("more than " + MAX_ENTRIES + " entries in " + jar);
                }
                final String name = entries.nextElement().getName();
                if (CLASS_FILE.matcher(name).matches()) {
                    names.add(binaryName(name));
                }
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read class-path jar " + jar, exception);
        }
        return names;
    }

    /**
     * Converts a class-file path to a binary class name.
     *
     * @param classFile path with {@code /} separators ending in {@code .class}
     * @return binary class name
     */
    @NotNull
    private static String binaryName(@NotNull final String classFile) {
        return classFile.substring(0, classFile.length() - ".class".length()).replace('/', '.');
    }

    /**
     * Loads a class without initializing it.
     *
     * @param name binary class name
     * @return loaded class
     * @throws IllegalStateException if the class file on the class path cannot be loaded
     */
    @NotNull
    private static Class<?> load(@NotNull final String name) {
        try {
            return Class.forName(name, false, CodeEnums.class.getClassLoader());
        } catch (final ClassNotFoundException | LinkageError exception) {
            throw new IllegalStateException("cannot load code enum " + name, exception);
        }
    }
}
