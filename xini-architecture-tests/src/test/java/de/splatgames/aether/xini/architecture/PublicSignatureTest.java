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

package de.splatgames.aether.xini.architecture;

import de.splatgames.aether.xini.architecture.support.ApiSurface;
import de.splatgames.aether.xini.architecture.support.CompiledClasses;
import de.splatgames.aether.xini.architecture.support.Findings;
import de.splatgames.aether.xini.architecture.support.Repository;
import de.splatgames.aether.xini.architecture.support.SyntheticRepository;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.SignatureAttribute;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Checks forbidden JDK types in accessible compiled signatures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PublicSignatureTest {

    /**
     * Optional and primitive-optional descriptors in JVM signatures.
     */
    private static final Pattern OPTIONAL =
            Pattern.compile("Ljava/util/Optional(Int|Long|Double)?[;<]");

    /**
     * Modules whose API parameters must not expose method-handle types.
     */
    private static final Set<String> INVOKE_FREE = Set.of("xini-syntax", "xini-model");

    @Test
    @DisplayName("public signatures do not name java.util.Optional")
    void noOptionalInAPublicSignature() {
        assertThat(scan(Repository.current()).optionals()).isEmpty();
    }

    @Test
    @DisplayName("syntax and model parameters do not name java.lang.invoke types")
    void syntaxAndModelTakeNoInvokeTypeAsParameter() {
        assertThat(scan(Repository.current()).invokeParameters()).isEmpty();
    }

    @Test
    @DisplayName("accessible types do not inherit API through inaccessible supertypes")
    void accessibleTypesDoNotInheritApiThroughInaccessibleSupertypes() {
        assertThat(ApiSurface.scan(Repository.current()).inaccessibleSupertypes())
                .as("accessible types must not expose inherited API through an inaccessible direct supertype")
                .isEmpty();
    }

    /**
     * Scans accessible non-internal class-file signatures for forbidden types.
     *
     * @param repository repository containing compiled production classes
     * @return sorted immutable findings for both signature rules
     * @throws NullPointerException if {@code repository} is {@code null}
     */
    @NotNull
    static Report scan(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final Findings optionals = Findings.create();
        final Findings invokes = Findings.create();
        for (final ApiSurface.ApiClass apiClass : ApiSurface.scan(repository).classes()) {
            if (apiClass.stability() == ApiSurface.Stability.INTERNAL) {
                continue;
            }
            final SignatureAttribute classSignature =
                    apiClass.model().findAttribute(Attributes.signature()).orElse(null);
            if (classSignature != null && namesOptional(classSignature.signature().stringValue())) {
                optionals.add(apiClass.relativePath(), 0,
                        apiClass.binaryName() + " names java.util.Optional in its supertypes");
            }
            if (INVOKE_FREE.contains(apiClass.module()) && classSignature != null
                    && typeParameterBoundsNameInvoke(classSignature.signature().stringValue())) {
                invokes.add(apiClass.relativePath(), 0, apiClass.binaryName()
                        + " takes a java.lang.invoke type as a parameter through a type-parameter bound");
            }
            for (final FieldModel field : apiClass.model().fields()) {
                if (!publicOrProtected(field.flags().flagsMask())
                        || has(field.flags().flagsMask(), ClassFile.ACC_SYNTHETIC)) {
                    continue;
                }
                final SignatureAttribute signature = field.findAttribute(Attributes.signature()).orElse(null);
                if (namesOptional(field.fieldType().stringValue())
                        || (signature != null && namesOptional(signature.signature().stringValue()))) {
                    optionals.add(apiClass.relativePath(), 0, memberMessage(apiClass, field.fieldName().stringValue(),
                            field.fieldType().stringValue()));
                }
            }
            for (final MethodModel method : apiClass.model().methods()) {
                if (!publicOrProtected(method.flags().flagsMask())
                        || has(method.flags().flagsMask(), ClassFile.ACC_SYNTHETIC)
                        || has(method.flags().flagsMask(), ClassFile.ACC_BRIDGE)) {
                    continue;
                }
                final String descriptor = method.methodType().stringValue();
                final SignatureAttribute signature = method.findAttribute(Attributes.signature()).orElse(null);
                final String generic = signature == null ? "" : signature.signature().stringValue();
                if (namesOptional(descriptor) || namesOptional(generic)) {
                    optionals.add(apiClass.relativePath(), 0,
                            memberMessage(apiClass, method.methodName().stringValue(), descriptor));
                }
                if (INVOKE_FREE.contains(apiClass.module())
                        && (parametersNameInvoke(descriptor) || parametersNameInvoke(generic)
                        || typeParameterBoundsNameInvoke(generic))) {
                    invokes.add(apiClass.relativePath(), 0, apiClass.binaryName() + "#"
                            + method.methodName().stringValue() + descriptor
                            + " takes a java.lang.invoke type as a parameter");
                }
            }
        }
        return new Report(optionals.list(), invokes.list());
    }

    /**
     * Builds the actionable Optional finding for a field or method.
     *
     * @param apiClass declaring class
     * @param member member name
     * @param descriptor JVM descriptor
     * @return finding message without repository location
     */
    @NotNull
    private static String memberMessage(@NotNull final ApiSurface.ApiClass apiClass,
                                        @NotNull final String member, @NotNull final String descriptor) {
        return apiClass.binaryName() + "#" + member + descriptor
                + " names java.util.Optional; return @Nullable or offer find*";
    }

    /**
     * Tests the Optional descriptor family in one descriptor or generic signature.
     *
     * @param text JVM descriptor or signature
     * @return whether an Optional type occurs
     */
    private static boolean namesOptional(@NotNull final String text) {
        return OPTIONAL.matcher(text).find();
    }

    /**
     * Tests method parameters, excluding return and throwable text, for an invoke-package type.
     *
     * @param methodText method descriptor or signature, or empty text
     * @return whether the parameter span names {@code java.lang.invoke}
     */
    private static boolean parametersNameInvoke(@NotNull final String methodText) {
        final int start = methodText.indexOf('(');
        final int end = methodText.indexOf(')', start + 1);
        return start >= 0 && end > start
                && methodText.substring(start + 1, end).contains("Ljava/lang/invoke/");
    }

    /**
     * Tests whether generic type-parameter bounds name an invoke-package type.
     *
     * @param signature generic signature, or empty text when absent
     * @return whether a type-parameter bound names {@code java.lang.invoke}
     */
    private static boolean typeParameterBoundsNameInvoke(@NotNull final String signature) {
        if (!signature.startsWith("<")) {
            return false;
        }
        int depth = 0;
        for (int index = 0; index < signature.length(); index++) {
            final char character = signature.charAt(index);
            if (character == '<') {
                depth++;
            } else if (character == '>') {
                depth--;
                if (depth == 0) {
                    return signature.substring(0, index + 1).contains("Ljava/lang/invoke/");
                }
            }
        }
        return false;
    }

    /**
     * Tests public or protected access.
     *
     * @param flags class-file access mask
     * @return whether either API access bit is set
     */
    private static boolean publicOrProtected(final int flags) {
        return has(flags, ClassFile.ACC_PUBLIC) || has(flags, ClassFile.ACC_PROTECTED);
    }

    /**
     * Tests one class-file flag.
     *
     * @param flags class-file access mask
     * @param flag flag bit
     * @return whether the bit is set
     */
    private static boolean has(final int flags, final int flag) {
        return (flags & flag) != 0;
    }

    /**
     * Carries sorted findings from both signature rules.
     *
     * @param optionals optional findings
     * @param invokeParameters invoke-parameter findings
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Report(@NotNull List<String> optionals, @NotNull List<String> invokeParameters) {

        /**
         * Rejects nulls and copies both finding lists.
         *
         * @throws NullPointerException if a list or element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Report {
            optionals = List.copyOf(Objects.requireNonNull(optionals, "optionals"));
            invokeParameters = List.copyOf(Objects.requireNonNull(invokeParameters, "invokeParameters"));
        }
    }

    /**
     * Verifies both scanners against synthetic class files.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class CheckerItself {

        /**
         * Test-owned synthetic repository directory.
         */
        @TempDir
        @NotNull
        Path directory;

        @Test
        @DisplayName("rejects an Optional return")
        void rejectsOptionalReturn() throws IOException {
            final Repository repository = this.repository("optional-return", "xini-syntax");
            this.compile(repository, "xini-syntax", "de/splatgames/aether/xini/syntax/Api.java", """
                    package de.splatgames.aether.xini.syntax;
                    public class Api { public java.util.Optional<String> o() { return java.util.Optional.empty(); } }
                    """);

            assertThat(scan(repository).optionals()).containsExactly(
                    "xini-syntax/target/classes/de/splatgames/aether/xini/syntax/Api.class: "
                            + "de.splatgames.aether.xini.syntax.Api#o()Ljava/util/Optional; names java.util.Optional; "
                            + "return @Nullable or offer find*");
        }

        @Test
        @DisplayName("rejects Optional inside a type argument")
        void rejectsOptionalTypeArgument() throws IOException {
            final Repository repository = this.repository("optional-argument", "xini-syntax");
            this.compile(repository, "xini-syntax", "de/splatgames/aether/xini/syntax/Api.java", """
                    package de.splatgames.aether.xini.syntax;
                    public class Api { public java.util.List<java.util.Optional<String>> o() { return null; } }
                    """);

            assertThat(scan(repository).optionals()).singleElement().asString()
                    .contains("Api#o()Ljava/util/List;");
        }

        @Test
        @DisplayName("rejects OptionalInt plus Optional parameters and fields")
        void rejectsOptionalIntAndOptionalParameterAndField() throws IOException {
            final Repository repository = this.repository("optional-members", "xini-syntax");
            this.compile(repository, "xini-syntax", "de/splatgames/aether/xini/syntax/Api.java", """
                    package de.splatgames.aether.xini.syntax;
                    public class Api {
                        public java.util.Optional<String> field;
                        public void take(java.util.OptionalInt value) { }
                    }
                    """);

            assertThat(scan(repository).optionals()).containsExactly(
                    "xini-syntax/target/classes/de/splatgames/aether/xini/syntax/Api.class: "
                            + "de.splatgames.aether.xini.syntax.Api#fieldLjava/util/Optional; names "
                            + "java.util.Optional; "
                            + "return @Nullable or offer find*",
                    "xini-syntax/target/classes/de/splatgames/aether/xini/syntax/Api.class: "
                            + "de.splatgames.aether.xini.syntax.Api#take(Ljava/util/OptionalInt;)V names "
                            + "java.util.Optional; return @Nullable or offer find*");
        }

        @Test
        @DisplayName("rejects Optional arrays in protected members and invoke constructor parameters")
        void rejectsOptionalArraysAndInvokeConstructorParameters() throws IOException {
            final Repository repository = this.repository("optional-array-constructor", "xini-syntax");
            this.compile(repository, "xini-syntax", "de/splatgames/aether/xini/syntax/Api.java", """
                    package de.splatgames.aether.xini.syntax;
                    public class Api {
                        protected java.util.Optional<String>[] values;
                        public Api(java.lang.invoke.MethodHandles.Lookup lookup) { }
                    }
                    """);

            assertThat(scan(repository).optionals()).containsExactly(
                    "xini-syntax/target/classes/de/splatgames/aether/xini/syntax/Api.class: "
                            + "de.splatgames.aether.xini.syntax.Api#values[Ljava/util/Optional; names "
                            + "java.util.Optional; return @Nullable or offer find*");
            assertThat(scan(repository).invokeParameters()).containsExactly(
                    "xini-syntax/target/classes/de/splatgames/aether/xini/syntax/Api.class: "
                            + "de.splatgames.aether.xini.syntax.Api#<init>"
                            + "(Ljava/lang/invoke/MethodHandles$Lookup;)V takes a java.lang.invoke type "
                            + "as a parameter");
        }

        @Test
        @DisplayName("rejects Optional in a generic supertype")
        void rejectsOptionalInSupertype() throws IOException {
            final Repository repository = this.repository("optional-super", "xini-syntax");
            this.compile(repository, "xini-syntax", "de/splatgames/aether/xini/syntax/Api.java", """
                    package de.splatgames.aether.xini.syntax;
                    public abstract class Api implements java.util.function.Supplier<java.util.Optional<String>> { }
                    """);

            assertThat(scan(repository).optionals()).containsExactly(
                    "xini-syntax/target/classes/de/splatgames/aether/xini/syntax/Api.class: "
                            + "de.splatgames.aether.xini.syntax.Api names java.util.Optional in its supertypes");
        }

        @Test
        @DisplayName("ignores Optional in private members internal packages and method bodies")
        void ignoresOptionalInPrivateMemberInternalPackageAndMethodBody() throws IOException {
            final Repository repository = this.repository("optional-ignored", "xini-syntax");
            this.compile(repository, "xini-syntax", "de/splatgames/aether/xini/syntax/Api.java", """
                    package de.splatgames.aether.xini.syntax;
                    public class Api {
                        private java.util.Optional<String> hidden;
                        public String body() { return java.util.Optional.of("x").orElseThrow(); }
                    }
                    """, "de/splatgames/aether/xini/syntax/internal/Hidden.java", """
                    package de.splatgames.aether.xini.syntax.internal;
                    public class Hidden { public java.util.Optional<String> value; }
                    """);

            assertThat(scan(repository).optionals()).isEmpty();
        }

        @Test
        @DisplayName("ignores a project type named Optional")
        void ignoresAProjectTypeNamedOptional() throws IOException {
            final Repository repository = this.repository("project-optional", "xini-syntax");
            this.compile(repository, "xini-syntax", "de/splatgames/aether/xini/syntax/Optional.java", """
                    package de.splatgames.aether.xini.syntax;
                    public class Optional { }
                    """, "de/splatgames/aether/xini/syntax/Api.java", """
                    package de.splatgames.aether.xini.syntax;
                    public class Api { public Optional value; }
                    """);

            assertThat(scan(repository).optionals()).isEmpty();
        }

        @Test
        @DisplayName("reports forbidden API inherited from an inaccessible superclass")
        void reportsForbiddenApiInheritedFromAnInaccessibleSuperclass() throws IOException {
            final Repository repository = this.repository("inaccessible-base", "xini-syntax");
            this.compile(repository, "xini-syntax", "de/splatgames/aether/xini/syntax/Api.java", """
                    package de.splatgames.aether.xini.syntax;
                    abstract class Base {
                        public java.util.Optional<String> optional() { return java.util.Optional.empty(); }
                        public void bind(java.lang.invoke.MethodHandles.Lookup lookup) { }
                        public java.util.Optional<String> field;
                    }
                    interface Contract {
                        java.util.Optional<String> INTERFACE_FIELD = java.util.Optional.empty();
                        default java.util.Optional<String> inherited() { return INTERFACE_FIELD; }
                    }
                    public final class Api extends Base implements Contract { }
                    """);

            assertThat(ApiSurface.scan(repository).inaccessibleSupertypes()).containsExactly(
                    "de.splatgames.aether.xini.syntax.Api extends inaccessible type "
                            + "de.splatgames.aether.xini.syntax.Base; make de.splatgames.aether.xini.syntax.Base "
                            + "public or declare the inherited API directly on de.splatgames.aether.xini.syntax.Api",
                    "de.splatgames.aether.xini.syntax.Api implements inaccessible type "
                            + "de.splatgames.aether.xini.syntax.Contract; make "
                            + "de.splatgames.aether.xini.syntax.Contract public or declare the inherited API directly "
                            + "on de.splatgames.aether.xini.syntax.Api");
        }

        @Test
        @DisplayName("rejects a Lookup parameter in syntax")
        void rejectsLookupParameterInSyntax() throws IOException {
            final Repository repository = this.repository("lookup", "xini-syntax");
            this.compile(repository, "xini-syntax", "de/splatgames/aether/xini/syntax/Api.java", """
                    package de.splatgames.aether.xini.syntax;
                    public class Api { public void bind(java.lang.invoke.MethodHandles.Lookup lookup) { } }
                    """);

            assertThat(scan(repository).invokeParameters()).containsExactly(
                    "xini-syntax/target/classes/de/splatgames/aether/xini/syntax/Api.class: "
                            + "de.splatgames.aether.xini.syntax.Api#bind(Ljava/lang/invoke/MethodHandles$Lookup;)V "
                            + "takes a java.lang.invoke type as a parameter");
        }

        @Test
        @DisplayName("rejects a MethodHandle type argument in a model parameter")
        void rejectsMethodHandleTypeArgumentInModelParameter() throws IOException {
            final Repository repository = this.repository("handle", "xini-model");
            this.compile(repository, "xini-model", "de/splatgames/aether/xini/model/Api.java", """
                    package de.splatgames.aether.xini.model;
                    public class Api { public void bind(java.util.List<java.lang.invoke.MethodHandle> handles) { } }
                    """);

            assertThat(scan(repository).invokeParameters()).singleElement().asString()
                    .contains("Api#bind(Ljava/util/List;)V takes a java.lang.invoke type as a parameter");
        }

        @Test
        @DisplayName("rejects invoke types reached through class and method type-parameter bounds")
        void rejectsInvokeTypesInTypeParameterBounds() throws IOException {
            final Repository repository = this.repository("invoke-bounds", "xini-model");
            this.compile(repository, "xini-model", "de/splatgames/aether/xini/model/Api.java", """
                    package de.splatgames.aether.xini.model;
                    public class Api<T extends java.util.List<java.lang.invoke.MethodHandle>> {
                        public <U extends java.util.List<java.lang.invoke.MethodHandle>> void bind(U handles) { }
                        public void bindClass(T handles) { }
                    }
                    """);

            assertThat(scan(repository).invokeParameters()).containsExactly(
                    "xini-model/target/classes/de/splatgames/aether/xini/model/Api.class: "
                            + "de.splatgames.aether.xini.model.Api takes a java.lang.invoke type as a parameter "
                            + "through a type-parameter bound",
                    "xini-model/target/classes/de/splatgames/aether/xini/model/Api.class: "
                            + "de.splatgames.aether.xini.model.Api#bind(Ljava/util/List;)V takes a java.lang.invoke "
                            + "type as a parameter");
        }

        @Test
        @DisplayName("accepts an invoke return type")
        void acceptsInvokeReturnType() throws IOException {
            final Repository repository = this.repository("invoke-return", "xini-syntax");
            this.compile(repository, "xini-syntax", "de/splatgames/aether/xini/syntax/Api.java", """
                    package de.splatgames.aether.xini.syntax;
                    public class Api { public java.lang.invoke.MethodHandle handle() { return null; } }
                    """);

            assertThat(scan(repository).invokeParameters()).isEmpty();
        }

        @Test
        @DisplayName("ignores an invoke parameter in store")
        void ignoresInvokeParameterInStore() throws IOException {
            final Repository repository = this.repository("store-invoke", "xini-store");
            this.compile(repository, "xini-store", "de/splatgames/aether/xini/store/Api.java", """
                    package de.splatgames.aether.xini.store;
                    public class Api { public void bind(java.lang.invoke.MethodHandle handle) { } }
                    """);

            assertThat(scan(repository).invokeParameters()).isEmpty();
        }

        @Test
        @DisplayName("rejects a null repository")
        void rejectsNullRepository() {
            assertThatThrownBy(() -> scan(null))
                    .isInstanceOf(NullPointerException.class).hasMessage("repository");
        }

        /**
         * Builds a synthetic repository with selected published modules.
         *
         * @param name unique test directory name
         * @param module module artifact id
         * @return repository ready for compilation
         */
        @NotNull
        private Repository repository(@NotNull final String name, @NotNull final String module) {
            return SyntheticRepository.in(this.directory.resolve(name)).module(module).build();
        }

        /**
         * Compiles source path/content pairs into one synthetic module.
         *
         * @param repository synthetic repository
         * @param module target module
         * @param pathAndSource alternating source paths and contents
         * @throws IOException if source or output files cannot be written
         */
        private void compile(@NotNull final Repository repository, @NotNull final String module,
                             @NotNull final String... pathAndSource) throws IOException {
            if ((pathAndSource.length & 1) != 0) {
                throw new IllegalArgumentException("source arguments must be path/content pairs");
            }
            final Path sourceRoot = repository.moduleDirectory(module).resolve("generated-test-sources");
            final Path output = CompiledClasses.outputDirectory(repository, module);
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
                        "--release", "25", "-proc:none", "-classpath", System.getProperty("java.class.path"),
                        "-d", output.toString());
                final Boolean succeeded = compiler.getTask(null, files, null, options, null,
                        files.getJavaFileObjectsFromPaths(sources)).call();
                assertThat(succeeded).as("synthetic source compilation").isTrue();
            }
        }
    }
}
