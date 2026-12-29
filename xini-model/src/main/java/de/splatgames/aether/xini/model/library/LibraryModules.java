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

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.syntax.LevelDetection;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The modules of the standard library that a file reaches with {@code #include 'xini:<module>'}.
 *
 * <p>The list of modules is fixed. A module is never read from a file system, a class loader or a resolver of the
 * host: its text is joined from the compiled parts of {@link LibraryTexts}. The first part keeps the header and the
 * file documentation of the module; every other part contributes its lines below its own header. Before a module is
 * handed out for the first time in a JVM, the hash of each of its parts is compared with the hash compiled beside it.
 *
 * <p>Thread-safe.
 *
 * <p>Experimental: the modules of XINI share this type, which is why it is public. It is not meant for applications
 * and may change in a minor release.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public final class LibraryModules {

    /**
     * Start of every library request and identity.
     */
    public static final String SCHEME = "xini";

    /**
     * Modules that a file includes, in alphabetical order.
     */
    private static final List<String> INCLUDABLE = List.of("checks", "units");

    /**
     * Modules that every file sees without an include, in alphabetical order.
     */
    private static final List<String> ALWAYS_LOADED = List.of("clock", "env", "prelude", "random");

    /**
     * Joined modules by id, built at the first use.
     */
    @NotNull
    private static final Map<String, Module> JOINED = new ConcurrentHashMap<>();

    /**
     * Result of the integrity check by module id, computed once per JVM.
     */
    @NotNull
    private static final Map<String, Boolean> INTACT = new ConcurrentHashMap<>();

    /**
     * Rejects instantiation.
     *
     * @throws AssertionError always
     */
    private LibraryModules() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the modules that a file includes.
     *
     * @return the module ids in alphabetical order
     */
    @NotNull
    @Contract(pure = true)
    public static @Unmodifiable List<String> includable() {
        return INCLUDABLE;
    }

    /**
     * Reports whether a file reaches a module with an include.
     *
     * @param id module id, such as {@code units}
     * @return {@code true} for a module of {@link #includable()}
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isIncludable(@NotNull final String id) {
        return INCLUDABLE.contains(Objects.requireNonNull(id, "id"));
    }

    /**
     * Reports whether a module is always loaded, so that an include of it does nothing.
     *
     * @param id module id, such as {@code prelude}
     * @return {@code true} for the prelude and the capability modules
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isAlwaysLoaded(@NotNull final String id) {
        return ALWAYS_LOADED.contains(Objects.requireNonNull(id, "id"));
    }

    /**
     * Returns the identity of an includable module.
     *
     * @param id module id
     * @return the opaque identity {@code xini:<id>}
     * @throws NullPointerException if {@code id} is {@code null}
     * @throws IllegalArgumentException if the module is not includable
     */
    @NotNull
    @Contract(pure = true)
    public static ResourceId resource(@NotNull final String id) {
        if (!isIncludable(id)) {
            throw new IllegalArgumentException("not an includable library module: " + id);
        }
        return ResourceId.parse(SCHEME + ':' + id);
    }

    /**
     * Returns the module id of a library identity.
     *
     * @param resource any identity
     * @return the id of the includable module the identity names, or {@code null}
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static String moduleOf(@NotNull final ResourceId resource) {
        final String canonical = Objects.requireNonNull(resource, "resource").canonical();
        if (!canonical.startsWith(SCHEME + ':')) {
            return null;
        }
        final String id = canonical.substring(SCHEME.length() + 1);
        return isIncludable(id) ? id : null;
    }

    /**
     * Reports whether a text is the one that the standard library holds under an identity: a whole includable module
     * or one of its parts.
     *
     * @param resource identity of the text
     * @param text candidate text
     * @return {@code true} when the identity names a text of the library and the candidate equals it
     * @throws NullPointerException if an argument is {@code null}
     */
    @Contract(pure = true)
    public static boolean isLibraryText(@NotNull final ResourceId resource, @NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final String module = moduleOf(resource);
        if (module != null) {
            return text(module).equals(text);
        }
        final LibraryPart part = LibraryTexts.find(resource);
        return part != null && part.text().equals(text);
    }

    /**
     * Returns the text of an includable module, joined from its parts.
     *
     * @param id module id
     * @return the text, with lines that end in U+000A
     * @throws NullPointerException if {@code id} is {@code null}
     * @throws IllegalArgumentException if the module is not includable
     */
    @NotNull
    public static String text(@NotNull final String id) {
        return joined(id).text();
    }

    /**
     * Finds the part and the offset in it that an offset of a joined module text comes from.
     *
     * @param id module id
     * @param offset UTF-16 offset in {@link #text(String)}
     * @return the place in the part, or {@code null} when the offset lies in a line that the join wrote itself
     * @throws NullPointerException if {@code id} is {@code null}
     * @throws IllegalArgumentException if the module is not includable
     */
    @Nullable
    public static PartPlace locate(@NotNull final String id, final int offset) {
        for (final Line line : joined(id).lines()) {
            if (offset >= line.start() && offset <= line.start() + line.length()) {
                return new PartPlace(line.part(), line.partStart() + offset - line.start());
            }
        }
        return null;
    }

    /**
     * Reports whether a file may include the standard library: its valid marker states version 1.1 or later.
     *
     * <p>A file without a marker, also one forced to the XINI level, is at version 1.0.
     *
     * @param detection level detection of the file
     * @return {@code true} at version 1.1 and later
     * @throws NullPointerException if {@code detection} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isAvailable(@NotNull final LevelDetection detection) {
        Objects.requireNonNull(detection, "detection");
        return detection.marker() == LevelDetection.MarkerState.VALID
                && (detection.markerMajor() > 1 || detection.markerMajor() == 1 && detection.markerMinor() >= 1);
    }

    /**
     * Reports whether every part of a module still has the hash compiled beside it.
     *
     * <p>The check runs once per module and JVM; later calls return the remembered answer.
     *
     * @param id module id
     * @return {@code true} when every part is intact
     * @throws NullPointerException if {@code id} is {@code null}
     * @throws IllegalArgumentException if the module is not includable
     */
    public static boolean isIntact(@NotNull final String id) {
        resource(id);
        return INTACT.computeIfAbsent(id, key -> intact(partsOf(LibraryTexts.parts(), key),
                LibraryPartHashes.hashes()));
    }

    /**
     * Compares the hash of each part with the expected one.
     *
     * @param parts parts of one module
     * @param hashes expected hashes by part identity
     * @return {@code true} when every part has its expected hash and there is at least one part
     */
    static boolean intact(@NotNull final List<LibraryPart> parts, @NotNull final Map<String, String> hashes) {
        if (parts.isEmpty()) {
            return false;
        }
        for (final LibraryPart part : parts) {
            if (!sha256(part.text()).equals(hashes.get(part.resource().canonical()))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Computes the SHA-256 hash of the UTF-8 bytes of a text.
     *
     * @param text text to hash
     * @return the hash in lower-case hexadecimal
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalStateException if the platform offers no SHA-256, which every Java platform must
     */
    @NotNull
    public static String sha256(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (final NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("every Java platform has SHA-256", impossible);
        }
    }

    /**
     * Returns the joined module, building it at the first use.
     *
     * @param id module id
     * @return the joined module
     * @throws IllegalArgumentException if the module is not includable
     */
    @NotNull
    private static Module joined(@NotNull final String id) {
        resource(id);
        return JOINED.computeIfAbsent(id, key -> join(partsOf(LibraryTexts.parts(), key)));
    }

    /**
     * Selects the parts of one module.
     *
     * @param parts every part
     * @param id module id
     * @return the parts of the module, the first part first
     */
    @NotNull
    private static List<LibraryPart> partsOf(@NotNull final List<LibraryPart> parts, @NotNull final String id) {
        final List<LibraryPart> result = new ArrayList<>();
        for (final LibraryPart part : parts) {
            if (part.module().equals(id)) {
                result.add(part);
            }
        }
        return result;
    }

    /**
     * Joins the parts of a module into one text.
     *
     * <p>The header lines of the first part stay, except the stage mark, which only a library parse accepts. Every
     * other part loses its header lines and its file documentation, and is set apart by an empty line.
     *
     * @param parts parts of one module, the first part first
     * @return the joined module
     */
    @NotNull
    static Module join(@NotNull final List<LibraryPart> parts) {
        final StringBuilder text = new StringBuilder();
        final List<Line> lines = new ArrayList<>();
        for (int index = 0; index < parts.size(); index++) {
            final LibraryPart part = parts.get(index);
            final boolean first = index == 0;
            if (!first) {
                text.append('\n');
            }
            final String source = part.text();
            int start = 0;
            while (start < source.length()) {
                final int end = source.indexOf('\n', start);
                final int stop = end < 0 ? source.length() : end;
                final String line = source.substring(start, stop);
                if (keeps(line, first)) {
                    lines.add(new Line(text.length(), stop - start, part, start));
                    text.append(line).append('\n');
                }
                start = stop + 1;
            }
        }
        return new Module(text.toString(), List.copyOf(lines));
    }

    /**
     * Decides whether a line of a part stays in the joined text.
     *
     * @param line the line without its end
     * @param first whether the part is the first of its module
     * @return {@code true} to keep the line
     */
    private static boolean keeps(@NotNull final String line, final boolean first) {
        if (line.startsWith("#![")) {
            return false;
        }
        if (first) {
            return true;
        }
        return !(line.startsWith("#xini ") || line.startsWith("#module ") || line.startsWith("#scripts ")
                || line.startsWith("//!"));
    }

    /**
     * A place in a part of the library.
     *
     * @param part the part
     * @param offset the UTF-16 offset in the text of the part
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    public record PartPlace(@NotNull LibraryPart part, int offset) {

        /**
         * Rejects a missing part.
         *
         * @throws NullPointerException if {@code part} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public PartPlace {
            Objects.requireNonNull(part, "part");
        }
    }

    /**
     * A joined module text and where its lines come from.
     *
     * @param text the joined text
     * @param lines the kept lines in text order
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Module(@NotNull String text, @NotNull @Unmodifiable List<Line> lines) {
    }

    /**
     * One kept line of a joined text.
     *
     * @param start offset of the line in the joined text
     * @param length length of the line without its end
     * @param part part the line comes from
     * @param partStart offset of the line in the part
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Line(int start, int length, @NotNull LibraryPart part, int partStart) {
    }
}
