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
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.xini.model.source.FileRead;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes image consistency and lexical resolver containment with committed seeds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniResolversFuzzTest {

    /**
     * Maximum file bytes processed by one invocation.
     */
    private static final int MAX_BYTES = 65_536;

    @FuzzTest
    @DisplayName("images of arbitrary bounded bytes remain internally consistent")
    void imageOfArbitraryBytesIsConsistent(@NotNull final byte[] data) throws NoSuchAlgorithmException {
        final Charset[] charsets = {StandardCharsets.UTF_8, StandardCharsets.UTF_16LE,
                Charset.forName("windows-1252"), Charset.forName("windows-31j")};
        final int selector = data.length == 0 ? 0 : data[0] & 0xFF;
        final byte[] bytes = data.length <= 1 ? new byte[0]
                : Arrays.copyOfRange(data, 1, Math.min(data.length, MAX_BYTES + 1));
        final ResourceResolver resolver = XiniResolvers.memory(java.util.Map.of("f", bytes),
                XiniResolvers.decoder(charsets[selector % charsets.length], MAX_BYTES));
        final FileRead read = XiniResolvers.read(XiniResolvers.snapshot(resolver), ResourceId.parse("mem:/f"));

        if (read instanceof final FileRead.Loaded loaded) {
            final String expectedHash = java.util.HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(bytes));
            final String text = loaded.image().text().asString();
            assertAll(
                    () -> assertThat(loaded.image().size()).isEqualTo(bytes.length),
                    () -> assertThat(loaded.image().contentHash().hex()).isEqualTo(expectedHash),
                    () -> assertThat(loaded.image().bomLength()).isBetween(0, 4),
                    () -> assertThat(count(text, '\n')).isEqualTo(
                            loaded.image().lfCount() + loaded.image().crlfCount()),
                    () -> assertThat(count(text, '\r')).isEqualTo(
                            loaded.image().crCount() + loaded.image().crlfCount()),
                    () -> {
                        if (loaded.image().isReproducible()) {
                            final byte[] encoded = text.getBytes(loaded.image().charset());
                            final byte[] combined = join(loaded.image().mark(), encoded);
                            assertThat(combined).containsExactly(bytes);
                        }
                    });
        } else {
            final LoadProblem problem = ((FileRead.Failed) read).problem();
            assertAll(
                    () -> assertThat(problem.kind()).isNotEqualTo(LoadProblem.Kind.IO),
                    () -> assertThat(problem.byteOffset()).isBetween(0L, (long) bytes.length));
        }
    }

    @FuzzTest
    @DisplayName("lexical resolution never returns an identity outside a member root")
    void lexicalResolutionStaysBelowTheRoot(@NotNull final byte[] data) {
        final String value = new String(data, 0, Math.min(data.length, 4_096), StandardCharsets.UTF_8);
        final int separator = value.indexOf('\n');
        final String includer = separator < 0 ? "dir/base.xini" : value.substring(0, separator);
        final String request = separator < 0 ? value : value.substring(separator + 1);
        final ResourceResolver memory = XiniResolvers.memory(name -> new byte[0],
                XiniResolvers.decoder(StandardCharsets.UTF_8, 8));
        final ResourceResolver classpath = XiniResolvers.classpath(new AnyFileLoader(), "cfg",
                XiniResolvers.decoder(StandardCharsets.UTF_8, 8));

        checkContained(memory.resolve(request, ResourceId.parse("mem:/" + includer)), "mem:/");
        checkContained(classpath.resolve(request, ResourceId.parse("classpath:/cfg/" + includer)),
                "classpath:/cfg/");
    }

    @Test
    @DisplayName("committed resolver seeds reach their declared image and lexical shapes")
    void seedsReachTheirShapes() throws IOException, NoSuchAlgorithmException {
        final Path root = Path.of("src/test/resources/de/splatgames/aether/xini/model/load",
                "XiniResolversFuzzTestInputs");
        final byte[] empty = imageSeed(root, "empty");
        final byte[] loneCr = imageSeed(root, "lone-cr");
        final byte[] malformed = imageSeed(root, "malformed-after-bom");
        final byte[] sjis = imageSeed(root, "sjis-not-reproducible");
        final byte[] utf16 = imageSeed(root, "utf16le-bom");
        final byte[] utf8Bom = imageSeed(root, "utf8-bom-crlf");
        final byte[] absolute = lexicalSeed(root, "absolute");
        final byte[] backslash = lexicalSeed(root, "backslash");
        final byte[] climb = lexicalSeed(root, "climb-and-return");
        final byte[] deep = lexicalSeed(root, "deep");
        final byte[] dots = lexicalSeed(root, "dots");
        final byte[] trailingSlash = lexicalSeed(root, "trailing-slash");
        final ResourceResolver memory = XiniResolvers.memory(name -> new byte[0],
                XiniResolvers.decoder(StandardCharsets.UTF_8, 8));
        final FileRead.Loaded emptyRead = (FileRead.Loaded) readImageSeed(empty);
        final FileRead.Loaded loneCrRead = (FileRead.Loaded) readImageSeed(loneCr);
        final FileRead.Failed malformedRead = (FileRead.Failed) readImageSeed(malformed);
        final FileRead.Loaded sjisRead = loadedFromImageSeed(sjis, Charset.forName("windows-31j"));
        final FileRead.Loaded utf16Read = loadedFromImageSeed(utf16, StandardCharsets.UTF_16LE);
        final FileRead.Loaded utf8BomRead = (FileRead.Loaded) readImageSeed(utf8Bom);

        this.imageOfArbitraryBytesIsConsistent(empty);
        this.imageOfArbitraryBytesIsConsistent(loneCr);
        this.imageOfArbitraryBytesIsConsistent(malformed);
        this.imageOfArbitraryBytesIsConsistent(sjis);
        this.imageOfArbitraryBytesIsConsistent(utf16);
        this.imageOfArbitraryBytesIsConsistent(utf8Bom);
        this.lexicalResolutionStaysBelowTheRoot(absolute);
        this.lexicalResolutionStaysBelowTheRoot(backslash);
        this.lexicalResolutionStaysBelowTheRoot(climb);
        this.lexicalResolutionStaysBelowTheRoot(deep);
        this.lexicalResolutionStaysBelowTheRoot(dots);
        this.lexicalResolutionStaysBelowTheRoot(trailingSlash);

        assertAll(
                () -> assertThat(emptyRead.image().size()).isZero(),
                () -> assertThat(loneCrRead.image().crCount()).isEqualTo(1),
                () -> assertThat(malformedRead.problem().kind()).isEqualTo(LoadProblem.Kind.MALFORMED_INPUT),
                () -> assertThat(malformedRead.problem().byteOffset()).isEqualTo(3),
                () -> assertThat(sjisRead.image().isReproducible()).isFalse(),
                () -> assertThat(utf16Read.image().charset()).isEqualTo(StandardCharsets.UTF_16LE),
                () -> assertThat(utf8BomRead.image().bomLength()).isEqualTo(3),
                () -> assertThat(utf8BomRead.image().crlfCount()).isEqualTo(1),
                () -> assertThat(resolveLexicalSeed(memory, absolute)).isEqualTo(
                        new ResourceLookup.NotFound(List.of())),
                () -> assertThat(resolveLexicalSeed(memory, backslash)).isEqualTo(new ResourceLookup.Invalid(
                        "request contains a backslash; use '/' as the separator")),
                () -> assertThat(resolveLexicalSeed(memory, climb)).isEqualTo(
                        new ResourceLookup.Denied("path leaves the in-memory files")),
                () -> assertThat(resolveLexicalSeed(memory, dots)).isEqualTo(
                        new ResourceLookup.Found(ResourceId.parse("mem:/dir/b.xini"))),
                () -> assertThat(resolveLexicalSeed(memory, trailingSlash)).isEqualTo(
                        new ResourceLookup.Invalid("empty path segment")),
                () -> assertThat(resolveLexicalSeed(memory, deep)).isEqualTo(
                        new ResourceLookup.Found(ResourceId.parse("mem:/dir/f.xini"))),
                () -> assertThat(lexicalRequest(deep).length()).isGreaterThan(500));
    }

    /**
     * Reads one committed image seed.
     *
     * @param root the fuzz-input root
     * @param name the seed file name
     * @return the raw seed bytes
     * @throws IOException if the committed seed cannot be read
     */
    @NotNull
    private static byte[] imageSeed(@NotNull final Path root, @NotNull final String name) throws IOException {
        return Files.readAllBytes(root.resolve("imageOfArbitraryBytesIsConsistent").resolve(name));
    }

    /**
     * Reads one committed lexical seed.
     *
     * @param root the fuzz-input root
     * @param name the seed file name
     * @return the raw seed bytes
     * @throws IOException if the committed seed cannot be read
     */
    @NotNull
    private static byte[] lexicalSeed(@NotNull final Path root, @NotNull final String name) throws IOException {
        return Files.readAllBytes(root.resolve("lexicalResolutionStaysBelowTheRoot").resolve(name));
    }

    /**
     * Replays an image seed through its selector-selected decoder.
     *
     * @param seed the selector-prefixed seed bytes
     * @return the read outcome
     */
    @NotNull
    private static FileRead readImageSeed(@NotNull final byte[] seed) {
        final Charset[] charsets = {StandardCharsets.UTF_8, StandardCharsets.UTF_16LE,
                Charset.forName("windows-1252"), Charset.forName("windows-31j")};
        final int selector = seed.length == 0 ? 0 : seed[0] & 0xFF;
        final byte[] bytes = seed.length <= 1 ? new byte[0] : Arrays.copyOfRange(seed, 1, seed.length);
        final ResourceResolver resolver = XiniResolvers.memory(java.util.Map.of("f", bytes),
                XiniResolvers.decoder(charsets[selector % charsets.length], MAX_BYTES));
        return XiniResolvers.read(XiniResolvers.snapshot(resolver), ResourceId.parse("mem:/f"));
    }

    /**
     * Resolves the request stored after the first line of a lexical seed.
     *
     * @param resolver the resolver to query
     * @param seed the lexical seed bytes
     * @return the resulting lookup
     */
    @NotNull
    private static ResourceLookup resolveLexicalSeed(@NotNull final ResourceResolver resolver,
                                                      @NotNull final byte[] seed) {
        final String source = new String(seed, StandardCharsets.UTF_8);
        final int separator = source.indexOf('\n');
        return resolver.resolve(source.substring(separator + 1), ResourceId.parse("mem:/" + source.substring(0,
                separator)));
    }

    /**
     * Returns the request stored after the first line of a lexical seed.
     *
     * @param seed the lexical seed bytes
     * @return the request spelling
     */
    @NotNull
    private static String lexicalRequest(@NotNull final byte[] seed) {
        final String source = new String(seed, StandardCharsets.UTF_8);
        return source.substring(source.indexOf('\n') + 1);
    }

    /**
     * Replays an image seed through the memory resolver and its image adapter.
     *
     * @param seed the selector-prefixed seed bytes
     * @param charset the charset selected by the seed's first byte
     * @return the loaded image result
     */
    @NotNull
    private static FileRead.Loaded loadedFromImageSeed(@NotNull final byte[] seed, @NotNull final Charset charset) {
        final byte[] bytes = Arrays.copyOfRange(seed, 1, seed.length);
        final ResourceResolver resolver = XiniResolvers.memory(java.util.Map.of("f", bytes),
                XiniResolvers.decoder(charset, MAX_BYTES));
        return (FileRead.Loaded) XiniResolvers.read(XiniResolvers.snapshot(resolver), ResourceId.parse("mem:/f"));
    }

    /**
     * Checks every found identity for normalized containment.
     *
     * @param lookup the resolver outcome
     * @param prefix the required canonical prefix
     */
    private static void checkContained(@NotNull final ResourceLookup lookup, @NotNull final String prefix) {
        if (lookup instanceof final ResourceLookup.Found found) {
            assertThat(found.resource().canonical()).startsWith(prefix);
            final String path = found.resource().canonical().substring(prefix.length());
            assertThat(List.of(path.split("/", -1))).allSatisfy(segment ->
                    assertThat(segment).isNotEmpty().isNotEqualTo(".").isNotEqualTo(".."));
        }
    }

    /**
     * Counts one code unit in text independently of production census logic.
     *
     * @param text the text to scan
     * @param expected the code unit to count
     * @return the occurrence count
     */
    private static int count(@NotNull final String text, final char expected) {
        int result = 0;
        for (int index = 0; index < text.length(); index++) {
            if (text.charAt(index) == expected) {
                result++;
            }
        }
        return result;
    }

    /**
     * Concatenates a mark and encoded text.
     *
     * @param first the mark
     * @param second the encoded text
     * @return the combined bytes
     */
    @NotNull
    private static byte[] join(@NotNull final byte[] first, @NotNull final byte[] second) {
        final byte[] result = Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, result, first.length, second.length);
        return result;
    }

    /**
     * Answers every regular class-path name with an empty file.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class AnyFileLoader extends ClassLoader {

        /**
         * Creates an isolated fake loader.
         */
        private AnyFileLoader() {
            super(null);
        }

        /**
         * Opens every non-directory name.
         *
         * @param name the requested name
         * @return an empty stream, or {@code null} for a directory-shaped name
         */
        @Nullable
        @Override
        public InputStream getResourceAsStream(@NotNull final String name) {
            return name.endsWith("/") ? null : new ByteArrayInputStream(new byte[0]);
        }
    }
}
