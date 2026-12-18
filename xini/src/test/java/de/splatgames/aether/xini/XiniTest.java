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

package de.splatgames.aether.xini;

import de.splatgames.aether.xini.exception.XiniLoadException;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests the static facade entry points.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniTest {

    /**
     * Isolated directory for disk loads.
     */
    @TempDir
    private Path tempDir;

    @Test
    void loadsAnIniFileFromDisk() throws IOException {
        final Path file = Files.writeString(this.tempDir.resolve("app.ini"), "; c\n[general]\nname = Demo\n",
                StandardCharsets.UTF_8);
        assertThat(Xini.load(file).getString("general.name")).isEqualTo("Demo");
    }

    @Test
    void loadsDiskFileWhoseNameContainsABackslash() throws IOException {
        Assumptions.assumeTrue("/".equals(this.tempDir.getFileSystem().getSeparator()),
                "a backslash is not an ordinary file-name character on this platform");
        final Path file = Files.writeString(this.tempDir.resolve("a\\b.ini"), "k = v\n", StandardCharsets.UTF_8);
        assertThat(Xini.load(file).getString("k")).isEqualTo("v");
    }

    @Test
    void summariesAndViewsKeepNewlinesInDiskPathsOnOneLine() throws IOException {
        Assumptions.assumeTrue("/".equals(this.tempDir.getFileSystem().getSeparator()),
                "a line feed is not an ordinary file-name character on this platform");
        final Path file = Files.writeString(this.tempDir.resolve("a\nb.ini"), "[s]\n = v\n", StandardCharsets.UTF_8);
        final XiniLoadException exception = assertThrows(XiniLoadException.class, () -> Xini.load(file));
        assertThat(exception.summary()).doesNotContain("\n").doesNotContain("\r");
    }

    @Test
    void resolvesRelativePathsAtLoadTime() throws IOException {
        final Path file = Files.writeString(this.tempDir.resolve("relative.ini"), "k = v\n",
                StandardCharsets.UTF_8).toRealPath();
        final Path working = Path.of("").toAbsolutePath();
        Assumptions.assumeTrue(working.getRoot().equals(file.getRoot()), "working directory has another path root");
        assertThat(Xini.load(working.relativize(file)).getString("k")).isEqualTo("v");
    }

    @Test
    void loadIsTheLoaderWithDefaults() {
        final XiniSource source = XiniSource.text("a.ini", "[a.b]\nk = v\n");
        assertThat(Xini.load(source).getString("\"a.b\".k"))
                .isEqualTo(Xini.loader().load(source).getString("\"a.b\".k"));
    }

    @Test
    void parseReadsXiniLevelAndMatchesUnnamedText() {
        final XiniConfig parsed = Xini.parse("k = v\n");
        final XiniConfig loaded = Xini.load(XiniSource.text("k = v\n"));
        assertThat(parsed.snapshot().files().getFirst().level()).isEqualTo(XiniLevel.XINI);
        assertThat(parsed.getString("k")).isEqualTo(loaded.getString("k"));
    }

    @Test
    void versionIsAVersion() {
        assertThat(Xini.version()).matches("\\d+\\.\\d+\\.\\d+(-SNAPSHOT)?").isSameAs(Xini.version());
    }

    @Test
    void versionReportsTheDocumentedExceptionWithoutItsResource() throws Exception {
        final Path classes = this.tempDir.resolve("classes");
        Files.createDirectories(classes);
        copyClass(Xini.class, Xini.class.getName(), classes);
        copyClass(Xini.class, Xini.class.getName() + "$VersionHolder", classes);
        try (URLClassLoader loader = new URLClassLoader(new java.net.URL[]{classes.toUri().toURL()},
                Xini.class.getClassLoader()) {
            @NotNull
            @Override
            protected Class<?> loadClass(@NotNull final String name,
                                         final boolean resolve) throws ClassNotFoundException {
                if (!name.equals(Xini.class.getName()) && !name.startsWith(Xini.class.getName() + "$")) {
                    return super.loadClass(name, resolve);
                }
                final Class<?> loaded = findLoadedClass(name);
                final Class<?> defined = loaded == null ? findClass(name) : loaded;
                if (resolve) {
                    resolveClass(defined);
                }
                return defined;
            }

            @Nullable
            @Override
            public URL getResource(@NotNull final String name) {
                if (name.equals("de/splatgames/aether/xini/version.properties")) {
                    return null;
                }
                return super.getResource(name);
            }
        }) {
            final Class<?> facade = Class.forName(Xini.class.getName(), true, loader);
            final Method version = facade.getMethod("version");
            for (int index = 0; index < 2; index++) {
                final Throwable exception = catchThrowable(() -> version.invoke(null));
                assertThat(exception).isInstanceOf(InvocationTargetException.class)
                        .cause().isInstanceOf(IllegalStateException.class)
                        .hasMessage("the XINI version resource is missing or unreadable");
            }
        }
    }

    /**
     * Copies a compiled class to a class-path root without its neighbouring resources.
     *
     * @param locationType class locating the output root
     * @param binaryName binary name of the class whose bytecode is copied
     * @param destination class-path root receiving the bytecode
     * @throws IOException if the bytecode cannot be copied
     */
    private static void copyClass(@NotNull final Class<?> locationType, @NotNull final String binaryName,
                                  @NotNull final Path destination) throws IOException {
        final Path sourceRoot;
        try {
            sourceRoot = Path.of(locationType.getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (final java.net.URISyntaxException exception) {
            throw new IOException("the compiled test class has no file location", exception);
        }
        final Path relative = Path.of(binaryName.replace('.', '/') + ".class");
        final Path copied = destination.resolve(relative);
        Files.createDirectories(copied.getParent());
        Files.copy(sourceRoot.resolve(relative), copied);
    }

    @Test
    void rejectsNull() {
        assertThatThrownBy(() -> Xini.load((Path) null)).isInstanceOf(NullPointerException.class)
                .hasMessage("file");
        assertThatThrownBy(() -> Xini.load((XiniSource) null)).isInstanceOf(NullPointerException.class)
                .hasMessage("source");
        assertThatThrownBy(() -> Xini.parse(null)).isInstanceOf(NullPointerException.class).hasMessage("text");
    }
}
