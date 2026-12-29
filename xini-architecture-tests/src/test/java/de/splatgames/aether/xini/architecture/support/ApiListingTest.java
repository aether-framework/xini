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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies deterministic API listing from synthetic compiled classes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ApiListingTest {

    /**
     * Expected generated-file header shared by every complete listing assertion.
     */
    private static final String HEADER = "# Public and protected API of xini-syntax as compiled: one block per type, "
            + "members indented. Generated, never edited.\n"
            + "# A difference is an API change. Review it, then run: "
            + "timeout 300 mvn -B -pl xini-architecture-tests -am clean verify -Daether.expect=update "
            + "-Dtest='ApiSurfaceGoldenTest,ExperimentalApiTest' -Dsurefire.failIfNoSpecifiedTests=false\n";

    /**
     * Test-owned directory for synthetic repositories.
     */
    @TempDir
    @NotNull
    Path directory;

    @Test
    @DisplayName("renders only the headers for a module without API")
    void rendersHeaderOnlyForAModuleWithoutApi() {
        final Repository repository = this.repository("empty");

        assertThat(this.render(repository)).isEqualTo(HEADER);
    }

    @Test
    @DisplayName("renders class fields constructors and methods in contract order")
    void rendersClassFieldsConstructorsAndMethodsInOrder() throws IOException {
        final Repository repository = this.repository("class");
        this.compile(repository, "p/Api.java", """
                package p;
                public class Api {
                    public static final int Z = 7;
                    protected String a;
                    public Api(String value) { }
                    protected Api() { }
                    public long b(int x) { return x; }
                    public int a() { return 0; }
                    public int a(String value) { return 0; }
                }
                """);

        assertThat(this.render(repository)).isEqualTo(HEADER + """

                stable public class p.Api
                    public static final field Z: int = 7
                    protected field a: java.lang.String
                    protected constructor()
                    public constructor(java.lang.String)
                    public method a(): int
                    public method a(java.lang.String): int
                    public method b(int): long
                """);
    }

    @Test
    @DisplayName("renders enum constants in declaration order and omits enum sealing details")
    void rendersEnumConstantsInDeclarationOrder() throws IOException {
        final Repository repository = this.repository("enum");
        this.compile(repository, "p/E.java", """
                package p;
                public enum E { B { }, A }
                """);

        assertThat(this.render(repository)).isEqualTo(HEADER + """

                stable public enum p.E
                    constant B
                    constant A
                    public static method valueOf(java.lang.String): E
                    public static method values(): E[]
                """);
    }

    @Test
    @DisplayName("renders record components and generated members")
    void rendersRecordComponentsAndGeneratedMembers() throws IOException {
        final Repository repository = this.repository("record");
        this.compile(repository, "p/R.java", """
                package p;
                public record R(int x, String name) { }
                """);

        assertThat(this.render(repository)).isEqualTo(HEADER + """

                stable public record p.R
                    component x
                    component name
                    public constructor(int, java.lang.String)
                    public final method equals(java.lang.Object): boolean
                    public final method hashCode(): int
                    public method name(): java.lang.String
                    public final method toString(): java.lang.String
                    public method x(): int
                """);
    }

    @Test
    @DisplayName("renders a sealed interface with permitted types in attribute order")
    void rendersSealedInterfaceWithPermits() throws IOException {
        final Repository repository = this.repository("sealed");
        this.compile(repository, "p/S.java", """
                package p;
                public sealed interface S permits S.B, S.A {
                    final class A implements S { }
                    final class B implements S { }
                }
                """);

        assertThat(this.render(repository)).isEqualTo(HEADER + """

                stable public sealed interface p.S permits S$B, S$A

                stable public static final class p.S$A implements S
                    public constructor()

                stable public static final class p.S$B implements S
                    public constructor()
                """);
    }

    @Test
    @DisplayName("renders generics wildcards arrays and varargs")
    void rendersGenericsWildcardsArraysAndVarargs() throws IOException {
        final Repository repository = this.repository("generics");
        this.compile(repository, "p/Outer.java", """
                package p;
                import java.io.IOException;
                import java.io.Serializable;
                import java.util.Map;
                public class Outer<T> {
                    public <X extends Comparable<X> & Serializable> Map.Entry<X, ? super T> g(X[] xs, T... rest)
                            throws IOException { return null; }
                }
                """);

        assertThat(this.render(repository)).isEqualTo(HEADER
                + "\nstable public class p.Outer<T>\n"
                + "    public constructor()\n"
                + "    public method g<X extends java.lang.Comparable<X> & java.io.Serializable>(X[], T...): "
                + "java.util.Map$Entry<X, ? super T> throws java.io.IOException\n");
    }

    @Test
    @DisplayName("renders explicit Object bounds and annotation member defaults")
    void rendersExplicitObjectBoundsAndAnnotationMemberDefaults() throws IOException {
        final Repository repository = this.repository("object-bound-default");
        this.compile(repository, "p/Api.java", """
                package p;
                public class Api {
                    public <A extends Object & Comparable<A>> void objectBound(A value) { }
                }
                """, "p/Defaults.java", """
                package p;
                public @interface Defaults {
                    int value() default 1;
                    String[] names();
                }
                """);

        assertThat(this.render(repository)).isEqualTo(HEADER + """

                stable public class p.Api
                    public constructor()
                    public method objectBound<A extends java.lang.Object & java.lang.Comparable<A>>(A): void

                stable public annotation p.Defaults
                    public method names(): java.lang.String[]
                    public method value(): int default 1
                """);
    }

    @Test
    @DisplayName("renders nullable on return parameter and field declarations")
    void rendersNullableOnReturnParameterAndField() throws IOException {
        final Repository repository = this.repository("nullable");
        this.compile(repository, "p/Api.java", """
                package p;
                import org.jetbrains.annotations.Nullable;
                public class Api {
                    @Nullable public String field;
                    @Nullable public String call(@Nullable String value) { return value; }
                }
                """);

        assertThat(this.render(repository)).isEqualTo(HEADER + """

                stable public class p.Api
                    public field field: @Nullable java.lang.String
                    public constructor()
                    public method call(@Nullable java.lang.String): @Nullable java.lang.String
                """);
    }

    @Test
    @DisplayName("aligns parameter annotations of inner-class constructors from the right")
    void alignsParameterAnnotationsOfAnInnerClassConstructor() throws IOException {
        final Repository repository = this.repository("inner");
        this.compile(repository, "p/Outer.java", """
                package p;
                import java.util.List;
                import org.jetbrains.annotations.Nullable;
                public class Outer<T> {
                    public class Inner {
                        public Inner(@Nullable String a, int x) { }
                    }
                    public class Generic {
                        public Generic(@Nullable String a, List<T> b) { }
                    }
                }
                """);

        assertThat(this.render(repository)).isEqualTo(HEADER + """

                stable public class p.Outer<T>
                    public constructor()

                stable public class p.Outer$Generic
                    public constructor(Outer, @Nullable java.lang.String, java.util.List<T>)

                stable public class p.Outer$Inner
                    public constructor(Outer, @Nullable java.lang.String, int)
                """);
    }

    @Test
    @DisplayName("renders constant values without non-ASCII or embedded lines")
    void rendersConstantValues() throws IOException {
        final Repository repository = this.repository("constants");
        this.compile(repository, "p/C.java", """
                package p;
                public class C {
                    public static final boolean B = true;
                    public static final char C = 'x';
                    public static final int I = 5;
                    public static final double D = 1.5;
                    public static final float N = Float.NaN;
                    public static final String S = "a\\\"b\\né";
                }
                """);

        assertThat(this.render(repository)).isEqualTo(HEADER + """

                stable public class p.C
                    public static final field B: boolean = true
                    public static final field C: char = 120
                    public static final field D: double = 1.5
                    public static final field I: int = 5
                    public static final field N: float = NaN
                    public static final field S: java.lang.String = "a\\\"b\\u000A\\u00E9"
                    public constructor()
                """);
    }

    @Test
    @DisplayName("renders interface default static and abstract methods")
    void rendersInterfaceDefaultStaticAndAbstractMethods() throws IOException {
        final Repository repository = this.repository("interface");
        this.compile(repository, "p/I.java", """
                package p;
                public interface I {
                    void abstractMethod();
                    default int defaultMethod() { return 1; }
                    static int staticMethod() { return 2; }
                }
                """);

        assertThat(this.render(repository)).isEqualTo(HEADER + """

                stable public interface p.I
                    public method abstractMethod(): void
                    public default method defaultMethod(): int
                    public static method staticMethod(): int
                """);
    }

    @Test
    @DisplayName("renders API status and deprecated marks")
    void rendersApiStatusAndDeprecatedMarks() throws IOException {
        final Repository repository = this.repository("marks");
        this.compile(repository, "p/Api.java", """
                package p;
                import org.jetbrains.annotations.ApiStatus;
                @ApiStatus.Experimental @Deprecated
                public class Api {
                    @ApiStatus.Experimental @Deprecated public int value;
                    @ApiStatus.Experimental @Deprecated public Api() { }
                    @ApiStatus.Experimental @Deprecated public void call() { }
                    public static class Nested { }
                }
                """);

        assertThat(this.render(repository)).isEqualTo(HEADER + """

                experimental public class p.Api @ApiStatus.Experimental @Deprecated
                    public field value: int @ApiStatus.Experimental @Deprecated
                    public constructor() @ApiStatus.Experimental @Deprecated
                    public method call(): void @ApiStatus.Experimental @Deprecated

                experimental public static class p.Api$Nested
                    public constructor()
                """);
    }

    @Test
    @DisplayName("lists a marked type alone and folds a marked package with its marked types into one line")
    void foldsAMarkedPackageWithItsMarkedTypes() throws IOException {
        final Repository repository = this.repository("folded");
        this.compile(repository, "p/Marked.java", """
                package p;
                import org.jetbrains.annotations.ApiStatus;
                @ApiStatus.Internal
                public final class Marked {
                    private Marked() { }
                    public static void call() { }
                }
                """, "q/package-info.java", """
                @org.jetbrains.annotations.ApiStatus.Internal
                package q;
                """, "q/Plain.java", """
                package q;
                public final class Plain {
                    public static void call() { }
                }
                """, "q/AlsoMarked.java", """
                package q;
                import org.jetbrains.annotations.ApiStatus;
                @ApiStatus.Internal
                public final class AlsoMarked {
                    public static void call() { }
                }
                """);

        assertThat(this.render(repository)).isEqualTo(HEADER + """

                internal public final class p.Marked @ApiStatus.Internal
                    public static method call(): void

                internal package q
                """);
    }

    @Test
    @DisplayName("folds a nested class of a marked type into the line of its marked package")
    void foldsANestedClassInAMarkedPackage() throws IOException {
        final Repository repository = this.repository("nested");
        this.compile(repository, "q/package-info.java", """
                @org.jetbrains.annotations.ApiStatus.Internal
                package q;
                """, "q/Outer.java", """
                package q;
                import org.jetbrains.annotations.ApiStatus;
                @ApiStatus.Internal
                public final class Outer {
                    private Outer() { }
                    public static final class Inner {
                        private Inner() { }
                        public static void call() { }
                    }
                }
                """);

        assertThat(this.render(repository)).isEqualTo(HEADER + """

                internal package q
                """);
    }

    @Test
    @DisplayName("lists a marked type in full when no package of the module carries the mark")
    void listsAMarkedTypeInAModuleWithoutMarkedPackages() throws IOException {
        final Repository repository = this.repository("unfolded");
        this.compile(repository, "p/Marked.java", """
                package p;
                import org.jetbrains.annotations.ApiStatus;
                @ApiStatus.Internal
                public final class Marked {
                    private Marked() { }
                    public static void call() { }
                }
                """, "p/Open.java", """
                package p;
                public final class Open {
                    private Open() { }
                    public static void call() { }
                }
                """);

        assertThat(this.render(repository)).isEqualTo(HEADER + """

                internal public final class p.Marked @ApiStatus.Internal
                    public static method call(): void

                stable public final class p.Open
                    public static method call(): void
                """);
    }

    @Test
    @DisplayName("omits internal inaccessible synthetic and bridge members")
    void omitsInternalInaccessibleSyntheticAndBridgeMembers() throws IOException {
        final Repository repository = this.repository("omissions");
        this.compile(repository, "p/Api.java", """
                package p;
                public class Api implements Comparable<Api> {
                    private int hidden;
                    int packageField;
                    public int shown;
                    public int compareTo(Api other) { return 0; }
                    private void hidden() { }
                }
                """, "p/internal/Hidden.java", """
                package p.internal;
                public class Hidden { }
                """);

        assertThat(this.render(repository)).isEqualTo(HEADER + """

                stable public class p.Api implements java.lang.Comparable<Api>
                    public field shown: int
                    public constructor()
                    public method compareTo(Api): int
                """);
    }

    @Test
    @DisplayName("renders same-package names relatively and other names qualified")
    void rendersSamePackageNamesRelativeAndOthersQualified() throws IOException {
        final Repository repository = this.repository("names");
        this.compile(repository, "p/Foo.java", """
                package p;
                public class Foo {
                    public Foo self(Foo value, java.util.List<Foo> values) { return value; }
                }
                """);

        assertThat(this.render(repository)).isEqualTo(HEADER + """

                stable public class p.Foo
                    public constructor()
                    public method self(Foo, java.util.List<Foo>): Foo
                """);
    }

    @Test
    @DisplayName("renders abstract inherited generic and annotation-default API shapes")
    void rendersAbstractInheritedGenericAndAnnotationDefaultApiShapes() throws IOException {
        final Repository repository = this.repository("additional-shapes");
        this.compile(repository, "p/AbstractApi.java", """
                package p;
                public abstract class AbstractApi<T extends Number & Comparable<T>> extends java.util.ArrayList<T> {
                    public abstract <E extends Exception> T select(java.util.List<? extends T> values,
                            java.util.List<?> unknown) throws E;
                    protected static class Nested { }
                }
                """, "p/I.java", """
                package p;
                public interface I<T> extends java.util.function.Function<T, String> { }
                """, "p/Outer.java", """
                package p;
                public class Outer<T> {
                    public class Inner<U> { }
                    public Inner<java.lang.Integer> inner() { return null; }
                }
                """, "p/Defaults.java", """
                package p;
                public @interface Defaults {
                    Class<?> type() default String.class;
                    Level level() default Level.A;
                    int[] values() default {1, 2};
                    enum Level { A, B }
                }
                """);

        assertThat(this.render(repository)).isEqualTo(HEADER + "\n"
                + "stable public abstract class p.AbstractApi<T extends java.lang.Number & java.lang.Comparable<T>> "
                + "extends java.util.ArrayList<T>\n"
                + "    public constructor()\n"
                + "    public abstract method select<E extends java.lang.Exception>(java.util.List<? extends T>, "
                + "java.util.List<?>): T throws E\n"
                + "\n"
                + "stable protected static class p.AbstractApi$Nested\n"
                + "    protected constructor()\n"
                + "\n"
                + "stable public annotation p.Defaults\n"
                + "    public method level(): Defaults$Level default Defaults$Level.A\n"
                + "    public method type(): java.lang.Class<?> default java.lang.String.class\n"
                + "    public method values(): int[] default {1, 2}\n"
                + "\n"
                + "stable public enum p.Defaults$Level\n"
                + "    constant A\n"
                + "    constant B\n"
                + "    public static method valueOf(java.lang.String): Defaults$Level\n"
                + "    public static method values(): Defaults$Level[]\n"
                + "\n"
                + "stable public interface p.I<T> extends java.util.function.Function<T, java.lang.String>\n"
                + "\n"
                + "stable public class p.Outer<T>\n"
                + "    public constructor()\n"
                + "    public method inner(): Outer<T>$Inner<java.lang.Integer>\n"
                + "\n"
                + "stable public class p.Outer$Inner<U>\n"
                + "    public constructor(Outer)\n");
    }

    @Test
    @DisplayName("a changed signature changes exactly its member line")
    void aChangedSignatureChangesExactlyItsLine() throws IOException {
        final Repository repository = this.repository("change");
        this.compile(repository, "p/Api.java", """
                package p;
                public class Api { public int f(String value) { return 0; } }
                """);
        final String before = this.render(repository);
        this.compile(repository, "p/Api.java", """
                package p;
                public class Api { public long f(String value) { return 0; } }
                """);
        final String after = this.render(repository);

        assertThat(before.replace("public method f(java.lang.String): int",
                "public method f(java.lang.String): long")).isEqualTo(after);
    }

    @Test
    @DisplayName("rejects null arguments")
    void rejectsNullArguments() {
        final Repository repository = this.repository("null");
        final ApiSurface surface = ApiSurface.scan(repository);

        assertThatThrownBy(() -> ApiListing.render(null, "xini-syntax"))
                .isInstanceOf(NullPointerException.class).hasMessage("surface");
        assertThatThrownBy(() -> ApiListing.render(surface, null))
                .isInstanceOf(NullPointerException.class).hasMessage("module");
    }

    /**
     * Builds one synthetic syntax-module repository.
     *
     * @param name unique test directory name
     * @return repository ready for compilation
     */
    @NotNull
    private Repository repository(@NotNull final String name) {
        return SyntheticRepository.in(this.directory.resolve(name)).module("xini-syntax").build();
    }

    /**
     * Renders the synthetic syntax module.
     *
     * @param repository repository to scan
     * @return complete API listing
     */
    @NotNull
    private String render(@NotNull final Repository repository) {
        return ApiListing.render(ApiSurface.scan(repository), "xini-syntax");
    }

    /**
     * Compiles source path/content pairs into synthetic production output.
     *
     * @param repository synthetic repository
     * @param pathAndSource alternating source paths and contents
     * @throws IOException if source or output files cannot be written
     */
    private void compile(@NotNull final Repository repository,
                         @NotNull final String... pathAndSource) throws IOException {
        if ((pathAndSource.length & 1) != 0) {
            throw new IllegalArgumentException("source arguments must be path/content pairs");
        }
        final Path sourceRoot = repository.moduleDirectory("xini-syntax").resolve("generated-test-sources");
        final Path output = CompiledClasses.outputDirectory(repository, "xini-syntax");
        Files.createDirectories(output);
        final List<Path> sources = new ArrayList<>();
        for (int index = 0; index < pathAndSource.length; index += 2) {
            final Path source = sourceRoot.resolve(pathAndSource[index]);
            Files.createDirectories(source.getParent());
            Files.writeString(source, pathAndSource[index + 1], StandardCharsets.UTF_8);
            sources.add(source);
        }
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertThat(compiler).as("system Java compiler").isNotNull();
        try (StandardJavaFileManager files = compiler.getStandardFileManager(null, Locale.ROOT,
                StandardCharsets.UTF_8)) {
            final List<String> options = List.of(
                    "--release", "25",
                    "-proc:none",
                    "-classpath", System.getProperty("java.class.path"),
                    "-d", output.toString());
            final Boolean succeeded = compiler.getTask(null, files, null, options, null,
                    files.getJavaFileObjectsFromPaths(sources)).call();
            assertThat(succeeded).as("synthetic source compilation").isTrue();
        }
    }
}
