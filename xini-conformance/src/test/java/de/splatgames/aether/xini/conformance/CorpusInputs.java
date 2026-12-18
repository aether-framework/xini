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

import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Lists every configuration input of the conformance corpus together with what loading it needs.
 *
 * <p>Every {@code .ini} and {@code .xini} file, and every root a case manifest names, is one input; a root without
 * such an extension is loaded at its case's level. A file of a directory case sees every file of its case and the
 * case's profile and host; any other file sees the input files of its own directory and the profile of its group.
 * Every input of a {@code .corpus} file is one input alone, named {@code input.xini} when it opens with a
 * {@code #xini} marker and {@code input.ini} otherwise. The corpus-wide sweeps share this one walk so that they agree
 * on what an input is.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CorpusInputs {

    /**
     * Bounded fixture depth, two levels above the deepest input below the corpus root.
     */
    static final int MAX_WALK_DEPTH = 8;

    /**
     * Upper bound of files below the corpus root, far above the current corpus.
     */
    private static final int MAX_FILES = 20_000;

    /**
     * Canonical opening and closing header pair preceding one corpus input.
     *
     * <p>The same form is read by {@code CorpusPrimaryCodesTest}; a corpus input never holds a carriage return.
     */
    @NotNull
    private static final Pattern CORPUS_HEADER = Pattern.compile("(?m)^===\\n([^\\n]+)\\n(?::[^\\n]*\\n)*===\\n");

    /**
     * Prevents instantiation of the static walk.
     */
    private CorpusInputs() {
    }

    /**
     * Lists every input below a corpus root in path order, the inputs of one corpus file in their order.
     *
     * @param root corpus root
     * @return inputs in a stable order
     * @throws NullPointerException if {@code root} is {@code null}
     * @throws IllegalStateException if the root holds more than 20,000 files
     * @throws UncheckedIOException if a file cannot be read
     * @throws AssertionError if a corpus input has no expectation separator
     */
    @NotNull
    @Unmodifiable
    static List<Input> every(@NotNull final Path root) {
        Objects.requireNonNull(root, "root");
        final List<Path> files;
        try (Stream<Path> paths = Files.walk(root, MAX_WALK_DEPTH)) {
            files = paths.filter(Files::isRegularFile).limit(MAX_FILES + 1L).sorted().toList();
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot walk " + root, exception);
        }
        if (files.size() > MAX_FILES) {
            throw new IllegalStateException("more than " + MAX_FILES + " files below " + root);
        }
        final List<Input> result = new ArrayList<>();
        try {
            for (final Path file : files) {
                final String name = file.getFileName().toString();
                if (name.endsWith(ConformanceLayout.CORPUS_SUFFIX)) {
                    corpusInputs(root, file, result);
                } else if (isInput(name) || isManifestRoot(root, file)) {
                    result.add(fileInput(root, file));
                }
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read below " + root, exception);
        }
        return List.copyOf(result);
    }

    /**
     * Builds the input of one file loaded as root with its case or directory neighbours.
     *
     * @param root corpus root
     * @param file input file
     * @return input of the file
     * @throws IOException if a file cannot be read
     */
    @NotNull
    private static Input fileInput(@NotNull final Path root, @NotNull final Path file) throws IOException {
        final Path caseDirectory = caseDirectory(root, file);
        final Map<String, byte[]> files = new LinkedHashMap<>();
        final UnaryOperator<XiniLoadOptions> configure;
        final XiniProfile profile;
        final XiniLevel forced;
        final Path base;
        if (caseDirectory != null) {
            final CaseManifest manifest = manifest(root, caseDirectory);
            try (Stream<Path> paths = Files.walk(caseDirectory, MAX_WALK_DEPTH)) {
                for (final Path member : paths.filter(Files::isRegularFile).sorted().toList()) {
                    files.put(portable(caseDirectory.relativize(member)), Files.readAllBytes(member));
                }
            }
            forced = isInput(file.getFileName().toString()) ? null : manifest.level();
            profile = manifest.profile();
            configure = options -> manifest.host().apply(options.withProfile(manifest.profile())
                    .withForcedLevel(forced));
            base = caseDirectory;
        } else {
            try (Stream<Path> siblings = Files.list(file.getParent())) {
                for (final Path sibling : siblings.filter(Files::isRegularFile)
                        .filter(path -> isInput(path.getFileName().toString())).sorted().toList()) {
                    files.put(sibling.getFileName().toString(), Files.readAllBytes(sibling));
                }
            }
            forced = null;
            profile = groupProfile(root, file);
            configure = options -> options.withProfile(profile);
            base = file.getParent();
        }
        final String rootName = portable(base.relativize(file));
        return new Input(portable(root.relativize(file)), files, rootName, profile, forced, configure, false,
                isUtf8(Objects.requireNonNull(files.get(rootName))));
    }

    /**
     * Adds every input of one corpus file, each loaded alone.
     *
     * @param root corpus root
     * @param file corpus file
     * @param result list receiving the inputs
     * @throws IOException if the file cannot be read
     */
    private static void corpusInputs(@NotNull final Path root,
                                     @NotNull final Path file,
                                     @NotNull final List<Input> result) throws IOException {
        final String corpus = Files.readString(file, StandardCharsets.UTF_8);
        final XiniProfile profile = groupProfile(root, file);
        final Matcher headers = CORPUS_HEADER.matcher(corpus);
        while (headers.find()) {
            final int inputStart = headers.end();
            final int inputEnd = corpus.indexOf("\n---\n", inputStart);
            final int nextHeader = corpus.indexOf("\n===\n", inputStart);
            if (inputEnd < 0 || (nextHeader >= 0 && nextHeader < inputEnd)) {
                throw new AssertionError("missing corpus expectation separator in " + file);
            }
            final String input = corpus.substring(inputStart, inputEnd);
            final String rootName = input.startsWith("#xini") ? "input.xini" : "input.ini";
            result.add(new Input(portable(root.relativize(file)) + '/' + headers.group(1),
                    Map.of(rootName, input.getBytes(StandardCharsets.UTF_8)), rootName, profile, null,
                    options -> options.withProfile(profile), true, true));
        }
    }

    /**
     * Reads the manifest of a case directory.
     *
     * @param root corpus root
     * @param caseDirectory directory holding the manifest
     * @return parsed manifest
     */
    @NotNull
    private static CaseManifest manifest(@NotNull final Path root, @NotNull final Path caseDirectory) {
        final String caseName = portable(root.relativize(caseDirectory));
        return CaseManifest.parse(CaseDirectories.readManifest(
                caseDirectory.resolve(ConformanceLayout.MANIFEST), caseName), caseName);
    }

    /**
     * Finds the nearest directory case that owns a file.
     *
     * @param root corpus root
     * @param file input file
     * @return the case directory, or {@code null} when no ancestor below the root holds a manifest
     */
    @Nullable
    private static Path caseDirectory(@NotNull final Path root, @NotNull final Path file) {
        for (Path directory = file.getParent(); directory != null && directory.startsWith(root)
                && !directory.equals(root); directory = directory.getParent()) {
            if (Files.isRegularFile(directory.resolve(ConformanceLayout.MANIFEST))) {
                return directory;
            }
        }
        return null;
    }

    /**
     * Selects the profile of a file outside a directory case from its top-level group.
     *
     * <p>The migration goldens below {@code migrate/text/<profile>/} take the profile their directory names.
     *
     * @param root corpus root
     * @param file input or corpus file
     * @return profile of the group, the reference profile by default
     */
    @NotNull
    static XiniProfile groupProfile(@NotNull final Path root, @NotNull final Path file) {
        final Path relative = root.relativize(file);
        final String group = relative.getName(0).toString();
        if (group.equals("migrate") && relative.getNameCount() > 3 && relative.getName(1).toString().equals("text")) {
            return switch (relative.getName(2).toString()) {
                case "configparser" -> XiniProfile.CONFIGPARSER;
                case "windows" -> XiniProfile.WINDOWS;
                default -> XiniProfile.INI_1;
            };
        }
        return switch (group) {
            case "profile-configparser" -> XiniProfile.CONFIGPARSER;
            case "profile-windows" -> XiniProfile.WINDOWS;
            default -> XiniProfile.INI_1;
        };
    }

    /**
     * Tells whether a file name is a configuration input.
     *
     * @param name file name
     * @return whether it ends in {@code .ini} or {@code .xini}
     */
    private static boolean isInput(@NotNull final String name) {
        return name.endsWith(".ini") || name.endsWith(".xini");
    }

    /**
     * Tells whether a file is the root a case manifest names, whatever its extension.
     *
     * @param root corpus root
     * @param file file below the corpus root
     * @return whether the nearest case directory names this file as its root
     */
    private static boolean isManifestRoot(@NotNull final Path root, @NotNull final Path file) {
        final Path caseDirectory = caseDirectory(root, file);
        return caseDirectory != null
                && portable(caseDirectory.relativize(file)).equals(manifest(root, caseDirectory).root());
    }

    /**
     * Tells whether bytes are well-formed UTF-8.
     *
     * @param bytes file bytes
     * @return whether a strict decoder accepts them
     */
    static boolean isUtf8(@NotNull final byte[] bytes) {
        try {
            StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes));
            return true;
        } catch (final CharacterCodingException exception) {
            return false;
        }
    }

    /**
     * Spells a relative path with forward slashes.
     *
     * @param relative relative path
     * @return slash-separated path
     */
    @NotNull
    private static String portable(@NotNull final Path relative) {
        return relative.toString().replace(java.io.File.separatorChar, '/');
    }

    /**
     * One configuration input with everything a load of it needs.
     *
     * @param label path of the input below the corpus root, with the case name appended for a corpus input
     * @param files names mapped to bytes, the root among them
     * @param rootName name of the root among {@code files}
     * @param profile profile the input is loaded under
     * @param level level forced on the root, or {@code null} when its name decides
     * @param configure load option transformation applying profile, level and host
     * @param fromCorpus whether the input is one case of a {@code .corpus} file
     * @param text whether the root is well-formed UTF-8
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Input(@NotNull String label,
                 @NotNull @Unmodifiable Map<String, byte[]> files,
                 @NotNull String rootName,
                 @NotNull XiniProfile profile,
                 @Nullable XiniLevel level,
                 @NotNull UnaryOperator<XiniLoadOptions> configure,
                 boolean fromCorpus,
                 boolean text) {

        /**
         * Freezes the file map, keeping its order, and rejects a root that is not among the files.
         *
         * @throws NullPointerException if a reference component other than {@code level} is {@code null}
         * @throws IllegalArgumentException if {@code rootName} is not a key of {@code files}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Input {
            Objects.requireNonNull(label, "label");
            files = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(files, "files")));
            Objects.requireNonNull(rootName, "rootName");
            Objects.requireNonNull(profile, "profile");
            Objects.requireNonNull(configure, "configure");
            if (!files.containsKey(rootName)) {
                throw new IllegalArgumentException(label + ": root " + rootName + " is not among the files");
            }
        }

        /**
         * Returns the bytes of the root.
         *
         * @return root bytes, shared with the file map
         */
        byte @NotNull [] root() {
            return Objects.requireNonNull(this.files.get(this.rootName));
        }
    }
}
