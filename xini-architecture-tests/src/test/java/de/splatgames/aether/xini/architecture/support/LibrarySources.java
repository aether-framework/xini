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

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.library.LibraryDoc;
import de.splatgames.aether.xini.model.library.LibraryPart;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.SequencedMap;

/**
 * Reads the library declarations from the source tree and renders the Java sources that carry them.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class LibrarySources {

    /**
     * Repository-relative directory of the declarations.
     */
    public static final String DIRECTORY = "xini-model/src/main/stdlib";

    /**
     * Repository-relative directory of the generated Java sources.
     */
    public static final String GENERATED_DIRECTORY =
            "xini-model/src/main/java/de/splatgames/aether/xini/model/library";

    /**
     * Text that every generated source carries and no other source in its directory does.
     */
    public static final String GENERATED_MARK = "Generated from {@code " + DIRECTORY + "}, never edited.";

    /**
     * Most bytes of one string constant in a class file.
     */
    private static final int MAX_CONSTANT_BYTES = 65_535;

    /**
     * Longest line of a Java source.
     */
    private static final int MAX_LINE = 120;

    /**
     * File name of the part that describes its module.
     */
    private static final String MODULE_FILE = "module.xini";

    /**
     * Start of every identity.
     */
    private static final String SCHEME = "xini:";

    /**
     * License header and package of every generated source.
     */
    private static final String PREAMBLE = """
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

            package de.splatgames.aether.xini.model.library;

            """;

    /**
     * Rejects instantiation.
     *
     * @throws AssertionError always
     */
    private LibrarySources() {
        throw new AssertionError("no instances");
    }

    /**
     * Reads every part from the source tree, in the order of the compiled parts.
     *
     * @param repository repository to read
     * @return the parts
     * @throws NullPointerException if {@code repository} is {@code null}
     * @throws UncheckedIOException if a file cannot be read as UTF-8
     */
    @NotNull
    public static @Unmodifiable List<LibraryPart> read(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final List<LibraryPart> result = new ArrayList<>();
        for (final String file : files(repository)) {
            final String identity = identity(file);
            result.add(new LibraryPart(ResourceId.parse(SCHEME + identity), module(identity), text(repository, file)));
        }
        result.sort(Comparator.comparing(LibraryPart::module)
                .thenComparing(part -> !part.resource().canonical().equals(SCHEME + part.module() + "/module"))
                .thenComparing(part -> part.resource().canonical()));
        return List.copyOf(result);
    }

    /**
     * Checks the layout of the source tree and the form every part has.
     *
     * @param repository repository to inspect
     * @return sorted messages that each name a file and its repair
     * @throws NullPointerException if {@code repository} is {@code null}
     * @throws UncheckedIOException if a file cannot be read as UTF-8
     */
    @NotNull
    public static @Unmodifiable List<String> violations(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final List<String> result = new ArrayList<>();
        final List<String> files = files(repository);
        for (final String file : files) {
            final String identity = identity(file);
            final String module = module(identity);
            final boolean part = !identity.equals(module + "/module");
            if (!file.matches("([a-z][a-z0-9_]*/){1,3}[a-z][a-z0-9_]*\\.xini")) {
                result.add(file + " needs a folder of its module, lower-case names and at most two folders below it");
            }
            if (!files.contains(module + '/' + MODULE_FILE)) {
                result.add(file + " has no " + module + '/' + MODULE_FILE + ", which describes the module");
            }
            final String text = text(repository, file);
            if (!text.startsWith("#xini 1.1\n#module xini." + module + "\n")) {
                result.add(file + " must begin with `#xini 1.1` and `#module xini." + module + "`");
            }
            if (part && text.lines().anyMatch(line -> line.startsWith("#scripts") || line.startsWith("#include"))) {
                result.add(file + " has a `#scripts` or `#include` line, which only " + MODULE_FILE + " may have");
            }
            if (LibraryDoc.file(text).summary().isEmpty()) {
                result.add(file + " has no file doc; describe it in `//!` lines in the header");
            }
            if (!text.endsWith("\n") || text.chars().anyMatch(unit -> unit != '\n' && Character.isISOControl(unit))) {
                result.add(file + " must end in a line feed and hold no other control character");
            }
            if (constantBytes(text) > MAX_CONSTANT_BYTES) {
                result.add(file + " has " + constantBytes(text) + " bytes, a class file holds at most "
                        + MAX_CONSTANT_BYTES + "; split it");
            }
        }
        return result.stream().sorted().toList();
    }

    /**
     * Renders the Java sources that carry the parts: one class for the parts of each folder, and the index.
     *
     * @param parts parts in the order of the index
     * @return the sources by file name, in a fixed order
     * @throws NullPointerException if {@code parts} is {@code null}
     */
    @NotNull
    public static @Unmodifiable SequencedMap<String, String> render(@NotNull final List<LibraryPart> parts) {
        Objects.requireNonNull(parts, "parts");
        final SequencedMap<String, List<LibraryPart>> folders = new LinkedHashMap<>();
        for (final LibraryPart part : parts) {
            folders.computeIfAbsent(className(part), _ -> new ArrayList<>()).add(part);
        }
        final SequencedMap<String, String> result = new LinkedHashMap<>();
        folders.forEach((name, members) -> result.put(name + ".java", renderTexts(name, members)));
        result.put("LibraryPartIndex.java", renderIndex(parts));
        result.put("LibraryPartHashes.java", renderHashes(parts));
        return Collections.unmodifiableSequencedMap(result);
    }

    /**
     * Returns the command that rewrites the generated sources.
     *
     * @return the command, to be run in the project directory
     */
    @NotNull
    public static String regenerationCommand() {
        return "timeout 300 mvn -B -pl xini-architecture-tests -am verify -Daether.expect=update "
                + "-Dtest='Library*GoldenTest' -Dsurefire.failIfNoSpecifiedTests=false";
    }

    /**
     * Writes a text as the lines of a text block that begin in the first column.
     *
     * <p>A backslash and the third of three quotes are escaped, and so is a blank at the end of a line, which a text
     * block would drop. A line that is too long for a Java source continues behind a backslash, after a space where
     * there is one.
     *
     * @param text text whose last line ends in a line feed
     * @return the lines between the delimiters of the text block
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    public static String textBlock(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final StringBuilder result = new StringBuilder(text.length());
        StringBuilder line = new StringBuilder();
        int space = 0;
        int quotes = 0;
        for (int index = 0; index < text.length(); index += Character.charCount(text.codePointAt(index))) {
            final int point = text.codePointAt(index);
            if (point == '\n') {
                result.append(line).append('\n');
                line = new StringBuilder();
                space = 0;
                quotes = 0;
                continue;
            }
            quotes = point == '"' ? quotes + 1 : 0;
            final String unit = escape(text, index, quotes);
            final boolean last = index + Character.charCount(point) == text.length()
                    || text.charAt(index + Character.charCount(point)) == '\n';
            if (line.length() + unit.length() > (last ? MAX_LINE : MAX_LINE - 1)) {
                final int cut = space == 0 ? line.length() : space;
                result.append(line, 0, cut).append("\\\n");
                line.delete(0, cut);
                space = 0;
            }
            line.append(unit);
            space = point == ' ' ? line.length() : space;
        }
        return result.append(line).toString();
    }

    /**
     * Writes one character of a text block.
     *
     * @param text text that holds the character
     * @param index offset of the character
     * @param quotes number of quotes that end at {@code index}
     * @return the character, escaped where a text block needs it
     */
    @NotNull
    private static String escape(@NotNull final String text, final int index, final int quotes) {
        final int point = text.codePointAt(index);
        if (point == '\\') {
            return "\\\\";
        }
        if (point == '"' && quotes % 3 == 0) {
            return "\\\"";
        }
        if (point == ' ' && (index + 1 == text.length() || text.charAt(index + 1) == '\n')) {
            return "\\s";
        }
        return Character.toString(point);
    }

    /**
     * Renders the class that carries the parts of one folder.
     *
     * @param name simple class name
     * @param parts parts of the folder
     * @return the Java source
     */
    @NotNull
    private static String renderTexts(@NotNull final String name, @NotNull final List<LibraryPart> parts) {
        final StringBuilder result = new StringBuilder(PREAMBLE).append("""
                import org.jetbrains.annotations.NotNull;

                /**
                 * Carries library texts of the module {@code %s}. %s
                 *
                 * <p>Each text is returned by a method and not held in a constant: the compiler would copy a constant
                 * into every class that names it.
                 *
                 * @author Erik Pförtner
                 * @since 0.2.0
                 */
                final class %s {

                %s""".formatted(parts.getFirst().module(), GENERATED_MARK, name, constructor(name)));
        result.append("\n    // @formatter:off\n");
        for (final LibraryPart part : parts) {
            result.append("""

                        /**
                         * Returns the text of {@code %s}.
                         *
                         * @return the text, with lines that end in U+000A
                         */
                        @NotNull
                        static String %s() {
                            return \"""
                    """.formatted(part.resource().canonical(), methodName(part)));
            result.append(textBlock(part.text())).append("\"\"\";\n    }\n");
        }
        return result.append("\n    // @formatter:on\n}\n").toString();
    }

    /**
     * Renders the class that lists the parts.
     *
     * @param parts parts in the order of the index
     * @return the Java source
     */
    @NotNull
    private static String renderIndex(@NotNull final List<LibraryPart> parts) {
        final StringBuilder rows = new StringBuilder();
        for (final LibraryPart part : parts) {
            final String head = " ".repeat(16) + "part(\"" + part.module() + "\", \"" + part.resource().canonical()
                    + "\",";
            final String text = className(part) + "." + methodName(part) + "()),";
            rows.append(rows.isEmpty() ? "" : "\n").append(head)
                    .append(head.length() + 1 + text.length() > MAX_LINE ? "\n                        " : " ")
                    .append(text);
        }
        rows.setCharAt(rows.length() - 1, ')');
        return PREAMBLE + """
                import de.splatgames.aether.nodes.source.ResourceId;
                import org.jetbrains.annotations.NotNull;
                import org.jetbrains.annotations.Unmodifiable;

                import java.util.List;

                /**
                 * Lists the library texts with their identities. %s
                 *
                 * @author Erik Pförtner
                 * @since 0.2.0
                 */
                final class LibraryPartIndex {

                %s
                    /**
                     * Returns every part, module by module.
                     *
                     * @return the parts in the order of {@link LibraryTexts#parts()}
                     */
                    @NotNull
                    static @Unmodifiable List<LibraryPart> parts() {
                        // @formatter:off
                        return List.of(
                %s;
                        // @formatter:on
                    }

                    /**
                     * Creates one part.
                     *
                     * @param module id of the module
                     * @param identity identity of the part
                     * @param text text of the part
                     * @return the part
                     */
                    @NotNull
                    private static LibraryPart part(@NotNull final String module,
                                                    @NotNull final String identity,
                                                    @NotNull final String text) {
                        return new LibraryPart(ResourceId.parse(identity), module, text);
                    }
                }
                """.formatted(GENERATED_MARK, constructor("LibraryPartIndex"), rows);
    }

    /**
     * Renders the class that lists the SHA-256 hash of every part.
     *
     * @param parts parts in the order of the index
     * @return the Java source
     */
    @NotNull
    private static String renderHashes(@NotNull final List<LibraryPart> parts) {
        final StringBuilder rows = new StringBuilder();
        for (final LibraryPart part : parts) {
            rows.append(rows.isEmpty() ? "" : ",\n").append(" ".repeat(16)).append("Map.entry(\"")
                    .append(part.resource().canonical()).append("\",\n").append(" ".repeat(24)).append('"')
                    .append(sha256(part.text())).append("\")");
        }
        return PREAMBLE + """
                import org.jetbrains.annotations.NotNull;
                import org.jetbrains.annotations.Unmodifiable;

                import java.util.Map;

                /**
                 * Lists the SHA-256 hash of every part. %s
                 *
                 * @author Erik Pförtner
                 * @since 0.2.0
                 */
                final class LibraryPartHashes {

                %s
                    /**
                     * Returns the hash of every part by the identity of the part.
                     *
                     * @return the hashes, one for each part of {@link LibraryTexts#parts()}
                     */
                    @NotNull
                    static @Unmodifiable Map<String, String> hashes() {
                        // @formatter:off
                        return Map.ofEntries(
                %s);
                        // @formatter:on
                    }
                }
                """.formatted(GENERATED_MARK, constructor("LibraryPartHashes"), rows);
    }

    /**
     * Computes the SHA-256 hash of the UTF-8 bytes of a text.
     *
     * @param text text to hash
     * @return the hash in lower-case hexadecimal
     */
    @NotNull
    private static String sha256(@NotNull final String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (final NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("every Java platform has SHA-256", impossible);
        }
    }

    /**
     * Renders the constructor of a class without instances.
     *
     * @param name simple class name
     * @return the constructor with its comment, ended by a line feed
     */
    @NotNull
    private static String constructor(@NotNull final String name) {
        return """
                    /**
                     * Rejects instantiation.
                     *
                     * @throws AssertionError always
                     */
                    private %s() {
                        throw new AssertionError("no instances");
                    }
                """.formatted(name);
    }

    /**
     * Names the class that carries a part after the folder of the part.
     *
     * @param part part to place
     * @return simple class name, such as {@code PreludeCollectionsTexts}
     */
    @NotNull
    private static String className(@NotNull final LibraryPart part) {
        final String identity = part.resource().canonical().substring(SCHEME.length());
        final int separator = identity.lastIndexOf('/');
        return camelCase(separator < 0 ? identity : identity.substring(0, separator)) + "Texts";
    }

    /**
     * Names the method that returns a part. The ending keeps names such as {@code float} legal.
     *
     * @param part part to name
     * @return method name, such as {@code listText}
     */
    @NotNull
    private static String methodName(@NotNull final LibraryPart part) {
        final String identity = part.resource().canonical().substring(SCHEME.length());
        final String name = camelCase(identity.substring(identity.lastIndexOf('/') + 1));
        return Character.toLowerCase(name.charAt(0)) + name.substring(1) + "Text";
    }

    /**
     * Joins the words of a path in camel case.
     *
     * @param path lower-case names separated by slashes and underscores
     * @return the joined name with an upper-case first letter
     */
    @NotNull
    private static String camelCase(@NotNull final String path) {
        final StringBuilder result = new StringBuilder();
        for (final String word : path.split("[/_]")) {
            result.append(Character.toUpperCase(word.charAt(0))).append(word, 1, word.length());
        }
        return result.toString();
    }

    /**
     * Lists the files of the library.
     *
     * @param repository repository to read
     * @return sorted paths relative to the library directory, separated by slashes
     */
    @NotNull
    private static @Unmodifiable List<String> files(@NotNull final Repository repository) {
        final Path directory = repository.root().resolve(DIRECTORY);
        return repository.walk(directory, path -> path.getFileName().toString().endsWith(".xini")).stream()
                .map(path -> repository.relative(path).substring(DIRECTORY.length() + 1))
                .sorted()
                .toList();
    }

    /**
     * Derives the identity of a file without its scheme.
     *
     * @param file path relative to the library directory
     * @return identity such as {@code prelude/collections/list}
     */
    @NotNull
    private static String identity(@NotNull final String file) {
        return file.substring(0, file.length() - ".xini".length());
    }

    /**
     * Returns the module that a part belongs to.
     *
     * @param identity identity of the part without its scheme
     * @return the first folder, or the whole identity when the file lies in none
     */
    @NotNull
    private static String module(@NotNull final String identity) {
        final int separator = identity.indexOf('/');
        return separator < 0 ? identity : identity.substring(0, separator);
    }

    /**
     * Reads one file of the library.
     *
     * @param repository repository to read
     * @param file path relative to the library directory
     * @return its text
     * @throws UncheckedIOException if the file cannot be read as UTF-8
     */
    @NotNull
    private static String text(@NotNull final Repository repository, @NotNull final String file) {
        try {
            return Files.readString(repository.root().resolve(DIRECTORY).resolve(file), StandardCharsets.UTF_8);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + DIRECTORY + "/" + file, exception);
        }
    }

    /**
     * Counts the bytes of a string constant. A class file encodes each surrogate on its own.
     *
     * @param text constant without U+0000
     * @return number of bytes in the class file
     */
    private static int constantBytes(@NotNull final String text) {
        return text.chars().map(unit -> unit < 0x80 ? 1 : unit < 0x800 ? 2 : 3).sum();
    }
}
