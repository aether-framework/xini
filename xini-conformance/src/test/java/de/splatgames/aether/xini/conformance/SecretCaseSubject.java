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

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.audit.XiniAudit;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Loads exact secret-case bytes and enforces the redaction and fixture-control invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SecretCaseSubject implements CaseSubject {

    /**
     * Shared stateless subject.
     */
    @NotNull
    private static final SecretCaseSubject INSTANCE = new SecretCaseSubject();

    /**
     * Prevents subjects other than the shared instance.
     */
    private SecretCaseSubject() {
    }

    /**
     * Returns the shared secret-case subject.
     *
     * @return stateless subject
     */
    @NotNull
    static SecretCaseSubject create() {
        return INSTANCE;
    }

    /**
     * Produces the stable location-only diagnostic listing, or the whole report as a user reads it.
     *
     * @param subject case and parsed manifest
     * @param kind requested snapshot kind
     * @return sorted newline-terminated diagnostics or the newline-terminated report, or an empty string
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if {@code kind} is neither {@code diagnostics} nor {@code rendered}
     */
    @NotNull
    @Override
    public String snapshot(@NotNull final ConformanceCase subject, @NotNull final String kind) {
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(kind, "kind");
        if (kind.equals("rendered")) {
            final String report = load(subject).render();
            return report.isEmpty() ? "" : report + '\n';
        }
        if (!kind.equals("diagnostics")) {
            throw new AssertionError("secret cases do not produce snapshot kind '" + kind + "'");
        }
        final List<XiniDiagnostic> diagnostics = new ArrayList<>(load(subject).diagnostics());
        diagnostics.sort(Comparator
                .comparing((XiniDiagnostic diagnostic) -> Objects.toString(diagnostic.file(), ""))
                .thenComparingInt(XiniDiagnostic::line)
                .thenComparingInt(XiniDiagnostic::column)
                .thenComparing(XiniDiagnostic::code)
                .thenComparing(diagnostic -> diagnostic.severity().name()));
        final StringBuilder text = new StringBuilder();
        for (final XiniDiagnostic diagnostic : diagnostics) {
            text.append(diagnostic.severity().name().toLowerCase(Locale.ROOT))
                    .append(' ')
                    .append(diagnostic.code())
                    .append(' ');
            if (diagnostic.file() == null || diagnostic.line() == 0) {
                text.append('-');
            } else {
                text.append(diagnostic.file())
                        .append(':')
                        .append(diagnostic.line())
                        .append(':')
                        .append(diagnostic.column());
            }
            text.append('\n');
        }
        return text.toString();
    }

    /**
     * Reports whether a fresh exact-byte load has an error.
     *
     * @param subject case and parsed manifest
     * @return whether loading reports at least one error
     * @throws NullPointerException if {@code subject} is {@code null}
     */
    @Override
    public boolean hasErrors(@NotNull final ConformanceCase subject) {
        return load(Objects.requireNonNull(subject, "subject")).hasErrors();
    }

    /**
     * Checks the fixed level, default profile, marker isolation, redaction and positive-control contracts.
     *
     * @param subject case and parsed manifest
     * @throws NullPointerException if {@code subject} is {@code null}
     * @throws AssertionError if the fixture or a user-visible view violates a contract
     */
    @Override
    public void check(@NotNull final ConformanceCase subject) {
        Objects.requireNonNull(subject, "subject");
        if (subject.manifest().level() != XiniLevel.XINI) {
            throw new AssertionError(subject.name() + ": secret cases must use XINI level");
        }
        if (subject.manifest().profile() != XiniProfile.INI_1) {
            throw new AssertionError(subject.name() + ": secret cases must use the default profile");
        }
        final Map<String, byte[]> files = new LinkedHashMap<>();
        for (final String file : subject.files()) {
            final byte[] bytes = subject.bytes(file);
            assertMarkerIsolation(subject.name(), file, bytes);
            files.put(file, bytes);
        }
        checkLoaded(subject.name(), files, subject.manifest().root());
    }

    /**
     * Loads and audits an in-memory case and applies the view oracle and positive controls.
     *
     * @param name case name used in failures
     * @param files exact source bytes by portable relative name
     * @param root root file name
     * @throws NullPointerException if an argument, file name or byte array is {@code null}
     * @throws AssertionError if a view of a load or of an audit under the default or the {@code allow} policy leaks,
     *         or the fixture lacks a positive control
     */
    static void checkLoaded(@NotNull final String name,
                            @NotNull final Map<String, byte[]> files,
                            @NotNull final String root) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(files, "files");
        Objects.requireNonNull(root, "root");
        final XiniMemoryFiles memory = XiniMemoryFiles.create();
        for (final Map.Entry<String, byte[]> entry : files.entrySet()) {
            memory.putBytes(Objects.requireNonNull(entry.getKey(), "file name"),
                    Objects.requireNonNull(entry.getValue(), "file bytes"));
        }
        final XiniSource source = XiniSource.memory(memory, root);
        final XiniLoadResult result = Xini.tryLoad(source);
        final List<String> leaks = new ArrayList<>(SecretViews.leaks(SecretViews.MARKER, result));
        leaks.addAll(SecretViews.leaksOfLoad(SecretViews.MARKER, source));
        final XiniAudit defaultAudit = Xini.audit(source);
        final XiniAudit allowAudit = Xini.loader().scripts(ScriptMode.ALLOW).build().audit(source);
        leaks.addAll(SecretViews.leaksOfAudit(SecretViews.MARKER, defaultAudit));
        leaks.addAll(SecretViews.leaksOfAudit(SecretViews.MARKER, allowAudit));
        if (SecretViews.containsWindow(memory.toString(), SecretViews.MARKER)) {
            leaks.add("memoryFiles.toString: " + memory);
        }
        if (!leaks.isEmpty()) {
            throw new AssertionError(name + ": secret marker leaked through\n" + String.join("\n", leaks));
        }
        assertHeaderCoordinates(name, result);
        final boolean declaresSecret = !result.hasErrors() && SecretViews.revealed(SecretViews.MARKER, result.config());
        for (final XiniAudit audit : List.of(defaultAudit, allowAudit)) {
            if (audit.files().isEmpty()) {
                throw new AssertionError(name + ": the audit lists no file, so its views prove nothing");
            }
            if (declaresSecret && audit.secrets().isEmpty()) {
                throw new AssertionError(name + ": the audit lists no secret of a case that declares one");
            }
        }
        if (!hasPositiveControl(files, result)) {
            throw new AssertionError(name + ": no positive control - the fixture does not reach the secret");
        }
    }

    /**
     * Loads a case afresh from exact bytes.
     *
     * @param subject case to load
     * @return non-throwing facade result
     */
    @NotNull
    private static XiniLoadResult load(@NotNull final ConformanceCase subject) {
        final XiniMemoryFiles files = XiniMemoryFiles.create();
        for (final String file : subject.files()) {
            files.putBytes(file, subject.bytes(file));
        }
        return Xini.tryLoad(XiniSource.memory(files, subject.manifest().root()));
    }

    /**
     * Ensures the reserved marker alphabet occurs only as part of a complete marker.
     *
     * @param name case name
     * @param file relative file name
     * @param bytes exact file bytes
     * @throws AssertionError if a marker-alphabet character remains after complete markers are removed
     */
    private static void assertMarkerIsolation(@NotNull final String name,
                                              @NotNull final String file,
                                              @NotNull final byte[] bytes) {
        final String remainder = new String(bytes, StandardCharsets.UTF_8).replace(SecretViews.MARKER, "");
        for (int index = 0; index < remainder.length(); index++) {
            final char candidate = remainder.charAt(index);
            if (SecretViews.ALPHABET.indexOf(candidate) >= 0) {
                throw new AssertionError(name + ": " + file
                        + " contains reserved marker character outside the complete marker at offset " + index);
            }
        }
    }

    /**
     * Checks that every positioned diagnostic's own rendering repeats its public coordinates.
     *
     * @param name case name
     * @param result load result
     * @throws AssertionError if a rendered diagnostic header disagrees with its accessors
     */
    private static void assertHeaderCoordinates(@NotNull final String name,
                                                @NotNull final XiniLoadResult result) {
        for (final XiniDiagnostic diagnostic : result.diagnostics()) {
            if (diagnostic.file() == null || diagnostic.line() == 0) {
                continue;
            }
            final String coordinate = diagnostic.file() + ':' + diagnostic.line() + ':' + diagnostic.column();
            if (!hasRenderedCoordinate(diagnostic.render(), coordinate)) {
                throw new AssertionError(name + ": rendered diagnostic omits coordinate " + coordinate);
            }
        }
    }

    /**
     * Reports whether a rendered diagnostic contains the supplied complete coordinate field.
     *
     * <p>A following decimal digit belongs to the rendered column, rather than to the supplied coordinate. This avoids
     * accepting column {@code 1} for a rendering at column {@code 13}.
     *
     * @param rendered rendered diagnostic text
     * @param coordinate expected public coordinate
     * @return whether the rendering contains the complete coordinate
     */
    static boolean hasRenderedCoordinate(@NotNull final String rendered, @NotNull final String coordinate) {
        int start = rendered.indexOf(coordinate);
        while (start >= 0) {
            final int end = start + coordinate.length();
            if (end == rendered.length() || !Character.isDigit(rendered.charAt(end))) {
                return true;
            }
            start = rendered.indexOf(coordinate, start + 1);
        }
        return false;
    }

    /**
     * Recognizes a marker-bearing diagnosed source line or a successful typed reveal.
     *
     * @param files exact source bytes by name
     * @param result load result
     * @return whether the fixture proves that its marker reached a secret-bearing route
     */
    private static boolean hasPositiveControl(@NotNull final Map<String, byte[]> files,
                                              @NotNull final XiniLoadResult result) {
        for (final XiniDiagnostic diagnostic : result.diagnostics()) {
            if (diagnostic.file() == null || diagnostic.line() == 0) {
                continue;
            }
            final byte[] bytes = files.get(memoryName(diagnostic.file()));
            if (bytes == null) {
                continue;
            }
            final String sourceLine = line(new String(bytes, StandardCharsets.UTF_8), diagnostic.line());
            if (sourceLine != null && SecretViews.containsWindow(sourceLine, SecretViews.MARKER)) {
                return true;
            }
        }
        return !result.hasErrors() && SecretViews.revealed(SecretViews.MARKER, result.config());
    }

    /**
     * Converts the public memory URI spelling back to its case-file key.
     *
     * @param file diagnostic file spelling
     * @return relative memory-file name
     */
    @NotNull
    private static String memoryName(@NotNull final String file) {
        return file.startsWith("mem:/") ? file.substring("mem:/".length()) : file;
    }

    /**
     * Extracts one one-based physical line while treating CRLF as one terminator.
     *
     * @param text source text
     * @param requested one-based line number
     * @return line without its terminator, or {@code null} when absent
     */
    @Nullable
    private static String line(@NotNull final String text, final int requested) {
        if (requested < 1) {
            return null;
        }
        int number = 1;
        int start = 0;
        int cursor = 0;
        while (cursor < text.length()) {
            final char current = text.charAt(cursor);
            if (current != '\r' && current != '\n') {
                cursor++;
                continue;
            }
            if (number == requested) {
                return text.substring(start, cursor);
            }
            if (current == '\r' && cursor + 1 < text.length() && text.charAt(cursor + 1) == '\n') {
                cursor++;
            }
            cursor++;
            start = cursor;
            number++;
        }
        return number == requested ? text.substring(start) : null;
    }
}
