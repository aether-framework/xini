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

import de.splatgames.aether.xini.architecture.support.CompiledMarks.Mark;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies class-file stability mark resolution without loading fixture classes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CompiledMarksTest {

    /**
     * Test-owned fixture output directory.
     */
    @TempDir
    @NotNull
    static Path directory;

    /**
     * Compiled fixture class directory.
     */
    @NotNull
    private static Path classes;

    /**
     * Compiles package, enclosing-class and plain-class fixture shapes.
     *
     * @throws IOException if fixture sources cannot be written
     */
    @BeforeAll
    static void compileFixtures() throws IOException {
        final Path sources = directory.resolve("sources");
        classes = directory.resolve("classes");
        write(sources.resolve("org/jetbrains/annotations/ApiStatus.java"), """
                package org.jetbrains.annotations;
                public final class ApiStatus {
                    public @interface Experimental { }
                    public @interface Internal { }
                }
                """);
        write(sources.resolve("p/q/package-info.java"), """
                @org.jetbrains.annotations.ApiStatus.Experimental package p.q;
                """);
        write(sources.resolve("p/q/A.java"), "package p.q; public class A { public class In { } }\n");
        write(sources.resolve("p/r/B.java"), """
                package p.r;
                @org.jetbrains.annotations.ApiStatus.Experimental
                public class B { public class In { public class Deep { } } }
                """);
        write(sources.resolve("p/s/C.java"),
                "package p.s; public class C { public class In { } public static final int CONSTANT = 1; }\n");
        Files.createDirectories(classes);
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        final int result = compiler.run(null, null, null, "-d", classes.toString(), "-proc:none",
                sources.resolve("org/jetbrains/annotations/ApiStatus.java").toString(),
                sources.resolve("p/q/package-info.java").toString(), sources.resolve("p/q/A.java").toString(),
                sources.resolve("p/r/B.java").toString(), sources.resolve("p/s/C.java").toString());
        assertThat(result).as("fixture compiler exit code").isZero();
    }

    @Test
    @DisplayName("plain top-level, nested and member names are stable")
    void resolvesStableNames() {
        final CompiledMarks marks = fixtureMarks();

        assertThat(marks.markOf("p.s.C")).isEqualTo(Mark.STABLE);
        assertThat(marks.markOf("p.s.C.In")).isEqualTo(Mark.STABLE);
        assertThat(marks.markOf("p.s.C.CONSTANT")).isEqualTo(Mark.STABLE);
    }

    @Test
    @DisplayName("an enclosing class mark applies to every nested type")
    void resolvesEnclosingMark() {
        final CompiledMarks marks = fixtureMarks();

        assertThat(marks.markOf("p.r.B")).isEqualTo(Mark.EXPERIMENTAL);
        assertThat(marks.markOf("p.r.B.In.Deep")).isEqualTo(Mark.EXPERIMENTAL);
    }

    @Test
    @DisplayName("a package mark applies to classes and nested classes")
    void resolvesPackageMark() {
        final CompiledMarks marks = fixtureMarks();

        assertThat(marks.markOf("p.q.A")).isEqualTo(Mark.EXPERIMENTAL);
        assertThat(marks.markOf("p.q.A.In")).isEqualTo(Mark.EXPERIMENTAL);
    }

    @Test
    @DisplayName("missing top-level classes and non-type names are missing")
    void resolvesMissingNames() {
        final CompiledMarks marks = fixtureMarks();

        assertThat(marks.markOf("p.s.Missing")).isEqualTo(Mark.MISSING);
        assertThat(marks.markOf("p.none.X")).isEqualTo(Mark.MISSING);
        assertThat(marks.markOf("p.s")).isEqualTo(Mark.MISSING);
        assertThat(marks.markOf("Unqualified")).isEqualTo(Mark.MISSING);
    }

    @Test
    @DisplayName("the class-path factory reads annotation classes without loading them")
    void readsClassPathResources() {
        final CompiledMarks marks = CompiledMarks.ofClassPath(this.getClass().getClassLoader());

        assertThat(marks.markOf("org.jetbrains.annotations.ApiStatus")).isEqualTo(Mark.STABLE);
        assertThat(marks.markOf("org.jetbrains.annotations.NoSuchType")).isEqualTo(Mark.MISSING);
    }

    @Test
    @DisplayName("the class-path factory reads an experimental framework class")
    void readsExperimentalClassPathResource() {
        final CompiledMarks marks = CompiledMarks.ofClassPath(this.getClass().getClassLoader());

        assertThat(marks.markOf("de.splatgames.aether.nodes.lex.TokenStream")).isEqualTo(Mark.EXPERIMENTAL);
    }

    @Test
    @DisplayName("malformed class bytes are rejected by the class-file parser")
    void rejectsMalformedClassBytes() {
        final CompiledMarks empty = CompiledMarks.of(resource -> new byte[0]);
        final CompiledMarks truncated = CompiledMarks.of(resource -> new byte[10]);

        assertThatThrownBy(() -> empty.markOf("p.s.C")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> truncated.markOf("p.s.C")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("resource results are cached across repeated type checks")
    void cachesResources() {
        final AtomicInteger reads = new AtomicInteger();
        final CompiledMarks marks = CompiledMarks.of(resource -> {
            reads.incrementAndGet();
            final Path file = classes.resolve(resource);
            return Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
        });

        assertThat(marks.markOf("p.s.C")).isEqualTo(Mark.STABLE);
        final int firstReads = reads.get();
        assertThat(marks.markOf("p.s.C")).isEqualTo(Mark.STABLE);
        assertThat(reads.get()).isEqualTo(firstReads);
    }

    @Test
    @DisplayName("reader failures become resource-specific unchecked input failures")
    void wrapsReaderFailure() {
        final CompiledMarks marks = CompiledMarks.of(resource -> {
            throw new IOException("broken");
        });

        assertThatThrownBy(() -> marks.markOf("p.s.C"))
                .isInstanceOf(UncheckedIOException.class)
                .hasMessage("cannot read p/s/package-info.class");
    }

    @Test
    @DisplayName("factories and lookups reject null")
    void rejectsNull() {
        assertThatThrownBy(() -> CompiledMarks.of(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("bytes");
        assertThatThrownBy(() -> CompiledMarks.ofClassPath(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("loader");
        assertThatThrownBy(() -> fixtureMarks().markOf(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("qualifiedTypeName");
    }

    /**
     * Creates a resolver over compiled fixture files.
     *
     * @return fresh resolver
     */
    @NotNull
    private CompiledMarks fixtureMarks() {
        return CompiledMarks.of(resource -> {
            final Path file = classes.resolve(resource);
            return Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
        });
    }

    /**
     * Writes one UTF-8 compiler fixture.
     *
     * @param path output path
     * @param content source content
     * @throws IOException if the source cannot be written
     */
    private static void write(@NotNull final Path path, @NotNull final String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }
}
