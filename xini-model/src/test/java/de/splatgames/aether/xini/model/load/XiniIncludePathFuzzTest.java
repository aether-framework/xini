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

package de.splatgames.aether.xini.model.load;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourcePolicy;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.load.internal.LoadSession;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes include-path validation, resolver gating and file-system containment.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniIncludePathFuzzTest {

    /**
     * Maximum arbitrary bytes decoded by one invocation.
     */
    private static final int MAX_BYTES = 2_048;

    /**
     * Owned temporary directory for file-system fuzz replay.
     */
    @Nullable
    private static Path fixture;

    /**
     * Granted real root below the owned fixture.
     */
    @Nullable
    private static Path root;

    /**
     * Snapshot used by the file-system containment target.
     */
    @Nullable
    private static ResourceResolver fileResolver;

    /**
     * Identity outside the granted root that must never be found.
     */
    @Nullable
    private static ResourceId outsideSecret;

    /**
     * Canonical identity of the including fixture file.
     */
    @Nullable
    private static ResourceId fileBase;

    @BeforeAll
    static void createFileFixture() throws IOException {
        XiniIncludePathFuzzTest.fixture = Files.createTempDirectory("xini-include-fuzz-").toRealPath();
        XiniIncludePathFuzzTest.root = Files.createDirectories(XiniIncludePathFuzzTest.fixture.resolve("root"));
        final Path conf = Files.createDirectories(XiniIncludePathFuzzTest.root.resolve("conf"));
        Files.writeString(XiniIncludePathFuzzTest.root.resolve("app.xini"), "root", StandardCharsets.UTF_8);
        Files.writeString(conf.resolve("db.xini"), "database", StandardCharsets.UTF_8);
        final Path outside = Files.createDirectories(XiniIncludePathFuzzTest.fixture.resolve("outside"));
        final Path secret = Files.writeString(outside.resolve("secret.xini"), "secret", StandardCharsets.UTF_8);
        try {
            Files.createSymbolicLink(XiniIncludePathFuzzTest.root.resolve("out"), outside);
        } catch (final UnsupportedOperationException | IOException ignored) {
            // The containment oracle still covers lexical paths when links are unavailable.
        }
        XiniIncludePathFuzzTest.fileResolver = XiniResolvers.fileSystem(
                ResourcePolicy.builder().allowRoot(XiniIncludePathFuzzTest.root).build());
        final ResourceSnapshot snapshot = XiniResolvers.snapshot(XiniIncludePathFuzzTest.fileResolver);
        final ResourceLookup lookup = snapshot.resolve(
                XiniIncludePathFuzzTest.root.resolve("conf/db.xini").toString(), null);
        XiniIncludePathFuzzTest.fileBase = ((ResourceLookup.Found) lookup).resource();
        XiniIncludePathFuzzTest.outsideSecret = ResourceId.parse(secret.toUri().toString());
    }

    @AfterAll
    static void removeFileFixture() throws IOException {
        final Path owned = XiniIncludePathFuzzTest.fixture;
        if (owned == null) {
            return;
        }
        try (Stream<Path> paths = Files.walk(owned)) {
            final List<Path> descending = paths.sorted(Comparator.reverseOrder()).toList();
            for (final Path path : descending) {
                Files.deleteIfExists(path);
            }
        }
    }

    @FuzzTest
    @DisplayName("include path checking is total stable and normalized")
    void checkIsTotalAndStable(@NotNull final byte[] data) {
        final String text = decode(data);
        final IncludePathCheck check = XiniResolvers.checkIncludePath(text);
        assertThat(check.written()).isEqualTo(text);
        if (check instanceof final IncludePathCheck.Accepted accepted) {
            assertResolverSafe(accepted.request());
            assertNormalStructure(accepted);
            assertThat(accepted.request().length()).isLessThanOrEqualTo(IncludePathCheck.MAX_LENGTH);
            assertThat(XiniResolvers.checkIncludePath(accepted.request())).isEqualTo(
                    new IncludePathCheck.Accepted(accepted.request(), accepted.request(), accepted.form(), false));
        } else {
            assertThat(((IncludePathCheck.Rejected) check).reason()).isNotEmpty();
        }
    }

    @FuzzTest
    @DisplayName("no rejected or non-normal request reaches a resolver")
    void nothingUnvalidatedReachesAResolver(@NotNull final byte[] data) {
        final String text = decode(data);
        final IncludePathCheck check = XiniResolvers.checkIncludePath(text);
        for (final boolean drives : List.of(false, true)) {
            final RecordingResolver first = new RecordingResolver();
            final RecordingResolver second = new RecordingResolver();
            final LoadSession session = new LoadSession(XiniResolvers.chain(List.of(first, second)), drives);
            final ResourceId base = ResourceId.parse("mem:/dir/base.xini");
            session.resolve(text, base);
            if (!(check instanceof final IncludePathCheck.Accepted accepted) || !accepted.request().equals(text)) {
                assertThat(first.requests()).isEmpty();
                assertThat(second.requests()).isEmpty();
            }
            if (check instanceof final IncludePathCheck.Accepted accepted) {
                session.resolve(accepted.request(), base);
            }
            for (final String request : Stream.concat(first.requests().stream(), second.requests().stream()).toList()) {
                assertResolverSafe(request);
                final IncludePathCheck reached = XiniResolvers.checkIncludePath(request);
                assertThat(reached).isEqualTo(new IncludePathCheck.Accepted(request, request,
                        ((IncludePathCheck.Accepted) reached).form(), false));
            }
        }
    }

    @FuzzTest
    @DisplayName("file-system answers remain inside granted roots")
    void fileSystemAnswersStayInsideTheRoots(@NotNull final byte[] data) {
        final String text = decode(data);
        final IncludePathCheck check = XiniResolvers.checkIncludePath(text);
        final ResourceSnapshot snapshot = XiniResolvers.snapshot(
                Objects.requireNonNull(XiniIncludePathFuzzTest.fileResolver));
        final ResourceId base = Objects.requireNonNull(XiniIncludePathFuzzTest.fileBase);
        final Path granted = Objects.requireNonNull(XiniIncludePathFuzzTest.root);
        final ResourceId outside = Objects.requireNonNull(XiniIncludePathFuzzTest.outsideSecret);
        final ResourceLookup _ = snapshot.resolve(text, base);
        if (check instanceof final IncludePathCheck.Accepted accepted) {
            final ResourceLookup lookup = snapshot.resolve(accepted.request(), base);
            if (lookup instanceof final ResourceLookup.Found found) {
                assertThat(found.resource().toPath()).startsWith(granted);
                assertThat(found.resource()).isNotEqualTo(outside);
            }
        }
    }

    @Test
    @DisplayName("committed seeds reach their intended accepted forms and rejection rules")
    void seedsReachTheirShapes() throws IOException {
        final Path inputs = Path.of("src/test/resources/de/splatgames/aether/xini/model/load",
                "XiniIncludePathFuzzTestInputs");
        for (final String target : List.of("checkIsTotalAndStable", "nothingUnvalidatedReachesAResolver",
                "fileSystemAnswersStayInsideTheRoots")) {
            final Path directory = inputs.resolve(target);
            this.assertAcceptedSeed(directory, "relative", IncludePathCheck.Form.RELATIVE);
            this.assertAcceptedSeed(directory, "backslash", IncludePathCheck.Form.RELATIVE);
            this.assertAcceptedSeed(directory, "drive", IncludePathCheck.Form.DRIVE);
            this.assertAcceptedSeed(directory, "rooted", IncludePathCheck.Form.ROOTED);
            this.assertAcceptedSeed(directory, "dot-tilde", IncludePathCheck.Form.RELATIVE);
            this.assertAcceptedSeed(directory, "root-only", IncludePathCheck.Form.ROOTED);
            this.assertAcceptedSeed(directory, "drive-only", IncludePathCheck.Form.DRIVE);
            this.assertRejectedSeed(directory, "unc", IncludePathCheck.Rule.NETWORK_PATH);
            this.assertRejectedSeed(directory, "url", IncludePathCheck.Rule.COLON);
            this.assertRejectedSeed(directory, "device", IncludePathCheck.Rule.DEVICE_NAME);
            this.assertRejectedSeed(directory, "superscript-device", IncludePathCheck.Rule.DEVICE_NAME);
            this.assertRejectedSeed(directory, "glob", IncludePathCheck.Rule.GLOB);
            this.assertRejectedSeed(directory, "climb-out", IncludePathCheck.Rule.ABOVE_ROOT);
            this.assertAcceptedSeed(directory, "lone-surrogate", IncludePathCheck.Form.RELATIVE);
            this.assertRejectedSeed(directory, "too-long", IncludePathCheck.Rule.TOO_LONG);
        }
        final Path containment = inputs.resolve("fileSystemAnswersStayInsideTheRoots");
        this.assertContainmentSeed(containment, "inside-file", ResourceLookup.Found.class);
        this.assertContainmentSeed(containment, "inside-parent", ResourceLookup.Found.class);
        this.assertContainmentSeed(containment, "inside-directory", ResourceLookup.Found.class);
        this.assertContainmentSeed(containment, "parent-directory", ResourceLookup.Found.class);
        this.assertContainmentSeed(containment, "link-outside", ResourceLookup.Denied.class);
        this.assertContainmentSeed(containment, "lexical-outside", ResourceLookup.Denied.class);
    }

    /**
     * Asserts that a containment-target seed reaches its expected resolver answer.
     *
     * @param directory containment-target seed directory
     * @param name committed seed name
     * @param type expected lookup implementation
     * @throws IOException if the committed seed cannot be read
     */
    private void assertContainmentSeed(@NotNull final Path directory, @NotNull final String name,
                                       @NotNull final Class<? extends ResourceLookup> type) throws IOException {
        final ResourceSnapshot snapshot = XiniResolvers.snapshot(
                Objects.requireNonNull(XiniIncludePathFuzzTest.fileResolver));
        final ResourceLookup lookup = snapshot.resolve(decode(Files.readAllBytes(directory.resolve(name))),
                Objects.requireNonNull(XiniIncludePathFuzzTest.fileBase));
        assertThat(lookup).isInstanceOf(type);
    }

    /**
     * Asserts that a named seed decodes into an accepted path of its intended form.
     *
     * @param directory target-specific seed directory
     * @param name committed seed name
     * @param form expected accepted form
     * @throws IOException if the committed seed cannot be read
     */
    private void assertAcceptedSeed(@NotNull final Path directory, @NotNull final String name,
                                    @NotNull final IncludePathCheck.Form form) throws IOException {
        final IncludePathCheck check = XiniResolvers.checkIncludePath(
                decode(Files.readAllBytes(directory.resolve(name))));
        assertThat(check).isInstanceOf(IncludePathCheck.Accepted.class)
                .extracting(value -> ((IncludePathCheck.Accepted) value).form()).isEqualTo(form);
    }

    /**
     * Asserts that a named seed decodes into its intended rejection rule.
     *
     * @param directory target-specific seed directory
     * @param name committed seed name
     * @param rule expected rejection rule
     * @throws IOException if the committed seed cannot be read
     */
    private void assertRejectedSeed(@NotNull final Path directory, @NotNull final String name,
                                    @NotNull final IncludePathCheck.Rule rule) throws IOException {
        final IncludePathCheck check = XiniResolvers.checkIncludePath(
                decode(Files.readAllBytes(directory.resolve(name))));
        assertThat(check).isInstanceOf(IncludePathCheck.Rejected.class)
                .extracting(value -> ((IncludePathCheck.Rejected) value).rule()).isEqualTo(rule);
    }

    /**
     * Checks resolver-facing safety without calling the production scanner.
     *
     * @param request request observed by the host resolver
     */
    private static void assertResolverSafe(@NotNull final String request) {
        assertThat(request).isNotEmpty().doesNotContain("\\");
        final boolean drive = request.length() >= 3 && request.charAt(1) == ':' && request.charAt(2) == '/';
        final int start = request.startsWith("/") ? 1 : drive ? 3 : 0;
        int segmentStart = start;
        for (int index = start; index <= request.length(); index++) {
            if (index < request.length()) {
                final char unit = request.charAt(index);
                assertThat(unit <= '\u001F' || (unit >= '\u007F' && unit <= '\u009F')).isFalse();
                assertThat("*?[]{}".indexOf(unit)).isNegative();
                if (unit == ':') {
                    assertThat(drive && index == 1).isTrue();
                }
                if (unit != '/') {
                    continue;
                }
            }
            final String segment = request.substring(segmentStart, index);
            assertThat(segment).isNotEmpty();
            assertThat(isDevice(segment)).isFalse();
            segmentStart = index + 1;
        }
    }

    /**
     * Checks the independent dot and parent-segment structure of a normal form.
     *
     * @param accepted accepted value whose request is inspected
     */
    private static void assertNormalStructure(@NotNull final IncludePathCheck.Accepted accepted) {
        final String request = accepted.request();
        if (request.equals(".") || request.equals("/.") || request.matches("[a-z]:/\\.")) {
            return;
        }
        final boolean tildePrefix = request.startsWith("./~");
        final int start = request.startsWith("./") ? 2
                : accepted.form() == IncludePathCheck.Form.ROOTED ? 1
                : accepted.form() == IncludePathCheck.Form.DRIVE ? 3 : 0;
        boolean leadingParents = true;
        for (final String segment : request.substring(start).split("/", -1)) {
            assertThat(segment).isNotEmpty();
            if (segment.equals(".")) {
                assertThat(tildePrefix).isTrue();
            }
            if (segment.equals("..")) {
                assertThat(accepted.form()).isEqualTo(IncludePathCheck.Form.RELATIVE);
                assertThat(leadingParents).isTrue();
            } else {
                leadingParents = false;
            }
        }
    }

    /**
     * Classifies a segment with an independent literal device-name oracle.
     *
     * @param segment non-empty slash-free segment
     * @return {@code true} when the trimmed stem names a Windows device
     */
    private static boolean isDevice(@NotNull final String segment) {
        final int dot = segment.indexOf('.');
        final String beforeDot = dot < 0 ? segment : segment.substring(0, dot);
        int end = beforeDot.length();
        while (end > 0 && beforeDot.charAt(end - 1) == ' ') {
            end--;
        }
        final StringBuilder folded = new StringBuilder(end);
        for (int index = 0; index < end; index++) {
            folded.append(Character.toUpperCase(beforeDot.charAt(index)));
        }
        return switch (folded.toString()) {
            case "CON", "PRN", "AUX", "NUL", "CONIN$", "CONOUT$",
                 "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
                 "COM¹", "COM²", "COM³",
                 "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
                 "LPT¹", "LPT²", "LPT³" -> true;
            default -> false;
        };
    }

    /**
     * Decodes bounded fuzz bytes as UTF-8 or direct little-endian UTF-16 units.
     *
     * @param data arbitrary bytes whose first byte selects the decoding
     * @return bounded text, including lone surrogates under the UTF-16 branch
     */
    @NotNull
    private static String decode(@NotNull final byte[] data) {
        final int length = Math.min(data.length, MAX_BYTES);
        if (length == 0) {
            return "";
        }
        if ((data[0] & 1) == 0) {
            return new String(data, 1, length - 1, StandardCharsets.UTF_8);
        }
        final char[] units = new char[(length - 1) / 2];
        for (int index = 0; index < units.length; index++) {
            final int offset = 1 + index * 2;
            units[index] = (char) ((data[offset] & 0xFF) | (data[offset + 1] & 0xFF) << 8);
        }
        return new String(units);
    }

    /**
     * Records requests and always reports absence.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingResolver implements ResourceResolver {

        /**
         * Requests that reached the host boundary.
         */
        @NotNull
        private final List<String> requests = new ArrayList<>();

        /**
         * Records the request.
         *
         * @param request request text
         * @param base including identity, or {@code null}
         * @return an empty absence result
         */
        @NotNull
        @Override
        public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
            this.requests.add(request);
            return new ResourceLookup.NotFound(List.of());
        }

        /**
         * Fails because the resolver-gate target never loads.
         *
         * @param resource identity that would be loaded
         * @param cancellation cancellation token
         * @return never returns
         * @throws AssertionError always
         */
        @NotNull
        @Override
        public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
            throw new AssertionError("unexpected load");
        }

        /**
         * Returns recorded requests.
         *
         * @return requests in encounter order
         */
        @NotNull
        private List<String> requests() {
            return this.requests;
        }
    }
}
