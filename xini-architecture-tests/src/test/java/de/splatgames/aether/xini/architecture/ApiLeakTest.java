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

import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.ModifiersTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeParameterTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import de.splatgames.aether.xini.architecture.support.CompiledMarks;
import de.splatgames.aether.xini.architecture.support.CompiledMarks.Mark;
import de.splatgames.aether.xini.architecture.support.Declarations;
import de.splatgames.aether.xini.architecture.support.Findings;
import de.splatgames.aether.xini.architecture.support.JavaNames;
import de.splatgames.aether.xini.architecture.support.JavaSources;
import de.splatgames.aether.xini.architecture.support.ModuleMap;
import de.splatgames.aether.xini.architecture.support.ModuleMap.ModuleSpec;
import de.splatgames.aether.xini.architecture.support.NodesArtifacts;
import de.splatgames.aether.xini.architecture.support.ParsedSource;
import de.splatgames.aether.xini.architecture.support.PublishedSignatures;
import de.splatgames.aether.xini.architecture.support.PublishedSignatures.Signature;
import de.splatgames.aether.xini.architecture.support.PublishedSignatures.TypeName;
import de.splatgames.aether.xini.architecture.support.References;
import de.splatgames.aether.xini.architecture.support.References.Origin;
import de.splatgames.aether.xini.architecture.support.References.Reference;
import de.splatgames.aether.xini.architecture.support.Repository;
import de.splatgames.aether.xini.architecture.support.SourceFile;
import de.splatgames.aether.xini.architecture.support.SourceSet;
import de.splatgames.aether.xini.architecture.support.SyntheticRepository;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Rejects internal and experimental implementation types exposed by stable published signatures.
 *
 * <p>Parse-only resolution does not recognize an inherited nested type named without qualification. Types reached only
 * through star imports are not resolved; the project forbids star imports independently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.xini.architecture.support.ApiSurface
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ApiLeakTest {

    /**
     * Simple imported annotation spelling.
     */
    private static final String EXPERIMENTAL = "Experimental";

    /**
     * Nested annotation spelling.
     */
    private static final String EXPERIMENTAL_NESTED = "ApiStatus.Experimental";

    /**
     * Fully qualified annotation spelling.
     */
    private static final String EXPERIMENTAL_QUALIFIED =
            "org.jetbrains.annotations.ApiStatus.Experimental";

    /**
     * Simple imported internal annotation spelling.
     */
    private static final String INTERNAL = "Internal";

    /**
     * Nested internal annotation spelling.
     */
    private static final String INTERNAL_NESTED = "ApiStatus.Internal";

    /**
     * Fully qualified internal annotation spelling.
     */
    private static final String INTERNAL_QUALIFIED = "org.jetbrains.annotations.ApiStatus.Internal";

    /**
     * Report for the real repository, initialized before test methods run.
     */
    @NotNull
    private Report report = Report.empty();

    /**
     * Scans the real repository once.
     */
    @BeforeAll
    void scanRepository() {
        this.report = scan(Repository.current());
    }

    @Test
    @DisplayName("published signatures do not expose internal implementation packages")
    void publishedSignaturesDoNotLeakInternals() {
        assertThat(this.report.leaks()).as("published API leaks").isEmpty();
    }

    @Test
    @DisplayName("stable signatures name no experimental type")
    void stableSignaturesNameNoExperimentalType() {
        assertThat(this.report.experimental()).as("experimental types in stable API").isEmpty();
    }

    @Test
    @DisplayName("stable and experimental signatures name no type marked internal")
    void publishedSignaturesNameNoInternalType() {
        assertThat(this.report.internal()).as("internal types in published API").isEmpty();
    }

    /**
     * Scans published production sources using marks from the test class path.
     *
     * @param repository repository to inspect
     * @return immutable API report
     * @throws NullPointerException if {@code repository} is {@code null}
     */
    @NotNull
    static Report scan(@NotNull final Repository repository) {
        return scan(repository, CompiledMarks.ofClassPath(ApiLeakTest.class.getClassLoader())::markOf);
    }

    /**
     * Scans published production sources using a supplied framework stability lookup.
     *
     * @param repository repository to inspect
     * @param framework stability lookup for qualified framework type names
     * @return immutable API report
     * @throws NullPointerException if either parameter or a lookup result is {@code null}
     */
    @NotNull
    static Report scan(@NotNull final Repository repository,
                       @NotNull final Function<String, Mark> framework) {
        Objects.requireNonNull(repository, "repository");
        Objects.requireNonNull(framework, "framework");
        final Findings leaks = Findings.create();
        final Findings experimental = Findings.create();
        final Set<String> experimentalPackages = new LinkedHashSet<>();
        final Set<String> internalPackages = new LinkedHashSet<>();
        final Set<String> declaredTypes = new LinkedHashSet<>();
        final Set<String> experimentalTypes = new LinkedHashSet<>();
        final Set<String> internalTypes = new LinkedHashSet<>();
        final List<Candidate> candidates = new ArrayList<>();
        final List<Candidate> published = new ArrayList<>();
        JavaSources.forEach(repository, ApiLeakTest::isPublishedMainSource,
                (@NotNull final ParsedSource source) -> scanSource(source, leaks, experimentalPackages,
                        internalPackages, declaredTypes, experimentalTypes, internalTypes, candidates, published));
        decideCandidates(framework, experimentalPackages, internalPackages, declaredTypes, experimentalTypes,
                candidates, experimental);
        final Findings internal = Findings.create();
        decideInternal(internalPackages, declaredTypes, internalTypes, published, internal);
        return new Report(leaks.list(), experimental.list(), internal.list());
    }

    /**
     * Selects production sources owned by published modules with source roots.
     *
     * @param file candidate source
     * @return {@code true} when API-leak checking applies
     */
    private static boolean isPublishedMainSource(@NotNull final SourceFile file) {
        if (file.set() != SourceSet.MAIN || !ModuleMap.hasSources(file.module())) {
            return false;
        }
        final ModuleSpec module = ModuleMap.find(file.module());
        return module != null && module.published();
    }

    /**
     * Indexes marks and collects signature candidates from one source.
     *
     * @param source parsed source
     * @param leaks internal-package findings
     * @param experimentalPackages indexed experimental packages
     * @param internalPackages indexed internal packages
     * @param declaredTypes indexed project types
     * @param experimentalTypes indexed directly or enclosing-marked types
     * @param internalTypes indexed types marked internal directly or through an enclosing type
     * @param candidates stable signature candidates
     * @param published stable and experimental signature candidates
     */
    private static void scanSource(@NotNull final ParsedSource source, @NotNull final Findings leaks,
                                   @NotNull final Set<String> experimentalPackages,
                                   @NotNull final Set<String> internalPackages,
                                   @NotNull final Set<String> declaredTypes,
                                   @NotNull final Set<String> experimentalTypes,
                                   @NotNull final Set<String> internalTypes,
                                   @NotNull final List<Candidate> candidates,
                                   @NotNull final List<Candidate> published) {
        final Set<String> markImports = collectImportedMarks(source);
        indexPackage(source, markImports, experimentalPackages, internalPackages);
        final List<String> unitTypes = new ArrayList<>();
        new TreePathScanner<Void, Void>() {
            /*
             * Indexes member and top-level type declarations.
             *
             * @param node class declaration
             * @param unused scanner context
             * @return scan continuation result
             */
            @Override
            @Nullable
            public Void visitClass(@NotNull final ClassTree node, @Nullable final Void unused) {
                final TreePath path = this.getCurrentPath();
                if (Declarations.isMemberOrTopLevel(path)) {
                    final String qualified = Declarations.qualifiedTypeName(path, source.packageName());
                    declaredTypes.add(qualified);
                    unitTypes.add(qualified);
                    if (pathHasMark(path, markImports, EXPERIMENTAL)) {
                        experimentalTypes.add(qualified);
                    }
                    if (pathHasMark(path, markImports, INTERNAL)) {
                        internalTypes.add(qualified);
                    }
                }
                return super.visitClass(node, null);
            }
        }.scan(source.unit(), null);
        if (JavaNames.isInternal(source.packageName())) {
            return;
        }
        for (final Signature signature : PublishedSignatures.of(source)) {
            for (final TypeName type : signature.types()) {
                final String qualified = type.qualified();
                if (qualified != null && JavaNames.isInternal(JavaNames.packageOf(qualified))) {
                    leaks.add(source.file().relativePath(), source.line(signature.declaration()),
                            signature.description() + " exposes " + qualified + " from an internal package");
                }
            }
            if (pathHasMark(signature.path(), markImports, INTERNAL)) {
                continue;
            }
            final Candidate candidate = candidate(source, signature, unitTypes);
            published.add(candidate);
            if (!pathHasMark(signature.path(), markImports, EXPERIMENTAL)) {
                candidates.add(candidate);
            }
        }
    }

    /**
     * Indexes package-level stability annotations.
     *
     * @param source parsed package source
     * @param importedMarks fully qualified marks imported by the source
     * @param experimentalPackages destination experimental packages
     * @param internalPackages destination internal packages
     */
    private static void indexPackage(@NotNull final ParsedSource source, @NotNull final Set<String> importedMarks,
                                     @NotNull final Set<String> experimentalPackages,
                                     @NotNull final Set<String> internalPackages) {
        if (!source.file().relativePath().endsWith("/package-info.java") || source.unit().getPackage() == null) {
            return;
        }
        final List<? extends AnnotationTree> annotations = source.unit().getPackage().getAnnotations();
        if (hasMark(annotations, importedMarks, EXPERIMENTAL)) {
            experimentalPackages.add(source.packageName());
        }
        if (hasMark(annotations, importedMarks, INTERNAL)) {
            internalPackages.add(source.packageName());
        }
    }

    /**
     * Creates a source-independent signature candidate before compiler trees expire.
     *
     * @param source parsed source
     * @param signature published signature
     * @param unitTypes types declared in the same compilation unit
     * @return immutable candidate
     */
    @NotNull
    private static Candidate candidate(@NotNull final ParsedSource source, @NotNull final Signature signature,
                                       @NotNull final List<String> unitTypes) {
        final Set<String> names = new LinkedHashSet<>();
        final Set<String> typeParameters = typeParameters(signature.path());
        for (final TypeName type : signature.types()) {
            final int separator = type.written().indexOf('.');
            final String first = separator < 0 ? type.written() : type.written().substring(0, separator);
            final String rest = separator < 0 ? "" : type.written().substring(separator);
            if (typeParameters.contains(first)) {
                continue;
            }
            final Set<String> memberTypes = memberTypesInScope(source, signature, unitTypes, first, rest);
            if (!memberTypes.isEmpty()) {
                names.addAll(memberTypes);
            } else if (type.qualified() != null) {
                names.add(type.qualified());
            } else {
                names.add(source.packageName().isEmpty()
                        ? type.written() : source.packageName() + "." + type.written());
            }
        }
        return new Candidate(source.file().relativePath(), source.line(signature.declaration()),
                signature.description(), source.packageName(), List.copyOf(names));
    }

    /**
     * Resolves a member type only when its declaring type lexically encloses the signature.
     *
     * @param source source that owns the signature
     * @param signature declaration being resolved
     * @param unitTypes member and top-level types of the compilation unit
     * @param first first source name segment
     * @param rest remaining source name segments including the dot
     * @return ordered matching member type names
     */
    @NotNull
    private static Set<String> memberTypesInScope(@NotNull final ParsedSource source,
                                                   @NotNull final Signature signature,
                                                   @NotNull final List<String> unitTypes, @NotNull final String first,
                                                   @NotNull final String rest) {
        final Set<String> enclosingTypes = new LinkedHashSet<>();
        TreePath path = signature.path();
        while (path != null) {
            if (path.getLeaf() instanceof ClassTree) {
                enclosingTypes.add(Declarations.qualifiedTypeName(path, source.packageName()));
            }
            path = path.getParentPath();
        }
        final Set<String> result = new LinkedHashSet<>();
        for (final String declared : unitTypes) {
            final int separator = declared.lastIndexOf('.');
            final String owner = separator < 0 ? "" : declared.substring(0, separator);
            if (JavaNames.simpleName(declared).equals(first) && enclosingTypes.contains(owner)) {
                result.add(declared + rest);
            }
        }
        return result;
    }

    /**
     * Collects type variables visible from a published declaration.
     *
     * @param path declaration path
     * @return names of the enclosing method and type parameters
     */
    @NotNull
    private static Set<String> typeParameters(@NotNull final TreePath path) {
        final Set<String> names = new LinkedHashSet<>();
        TreePath current = path;
        while (current != null) {
            final Tree leaf = current.getLeaf();
            if (leaf instanceof final ClassTree type) {
                addTypeParameters(type.getTypeParameters(), names);
            } else if (leaf instanceof final MethodTree method) {
                addTypeParameters(method.getTypeParameters(), names);
            }
            current = current.getParentPath();
        }
        return names;
    }

    /**
     * Adds type parameter names to the candidate-resolution scope.
     *
     * @param parameters declared type parameters
     * @param names destination names
     */
    private static void addTypeParameters(@NotNull final List<? extends TypeParameterTree> parameters,
                                          @NotNull final Set<String> names) {
        for (final TypeParameterTree parameter : parameters) {
            names.add(parameter.getName().toString());
        }
    }

    /**
     * Resolves collected candidates after all source marks have been indexed.
     *
     * @param framework framework stability lookup
     * @param experimentalPackages indexed experimental packages
     * @param internalPackages indexed internal packages
     * @param declaredTypes indexed project types
     * @param experimentalTypes indexed experimental types
     * @param candidates stable signature candidates
     * @param findings destination findings
     */
    private static void decideCandidates(@NotNull final Function<String, Mark> framework,
                                         @NotNull final Set<String> experimentalPackages,
                                         @NotNull final Set<String> internalPackages,
                                         @NotNull final Set<String> declaredTypes,
                                         @NotNull final Set<String> experimentalTypes,
                                         @NotNull final List<Candidate> candidates,
                                         @NotNull final Findings findings) {
        for (final Candidate candidate : candidates) {
            if (experimentalPackages.contains(candidate.sourcePackage())
                    || internalPackages.contains(candidate.sourcePackage())) {
                continue;
            }
            for (final String qualified : candidate.names()) {
                final String packageName = JavaNames.packageOf(qualified);
                if (JavaNames.isWithin(packageName, ModuleMap.ROOT_PACKAGE)) {
                    if (hasTypeInExperimentalPackage(declaredTypes, experimentalPackages, qualified)
                            || hasTypeOrEnclosing(experimentalTypes, qualified)) {
                        addExperimental(candidate, qualified, findings);
                    }
                } else if (NodesArtifacts.artifactOf(packageName) != null) {
                    final Mark mark = Objects.requireNonNull(framework.apply(qualified), "framework result");
                    if (mark == Mark.EXPERIMENTAL) {
                        addExperimental(candidate, qualified, findings);
                    } else if (mark == Mark.MISSING) {
                        findings.add(candidate.path(), candidate.line(), candidate.description() + " names "
                                + qualified + ", whose class file is not on the test class path; its stability cannot "
                                + "be checked");
                    }
                }
            }
        }
    }

    /**
     * Reports stable and experimental signatures that name a project type marked internal.
     *
     * <p>A type marked internal may change or vanish in any release, so no signature that callers may rely on names
     * it, experimental ones included. Signatures in packages marked internal are skipped like the types themselves.
     *
     * @param internalPackages indexed packages marked internal
     * @param declaredTypes indexed project types
     * @param internalTypes indexed types marked internal directly or through an enclosing type
     * @param published stable and experimental signature candidates
     * @param findings destination findings
     */
    private static void decideInternal(@NotNull final Set<String> internalPackages,
                                       @NotNull final Set<String> declaredTypes,
                                       @NotNull final Set<String> internalTypes,
                                       @NotNull final List<Candidate> published, @NotNull final Findings findings) {
        for (final Candidate candidate : published) {
            if (internalPackages.contains(candidate.sourcePackage())) {
                continue;
            }
            for (final String qualified : candidate.names()) {
                if (JavaNames.isWithin(JavaNames.packageOf(qualified), ModuleMap.ROOT_PACKAGE)
                        && (hasTypeOrEnclosing(internalTypes, qualified)
                        || hasTypeInExperimentalPackage(declaredTypes, internalPackages, qualified))) {
                    findings.add(candidate.path(), candidate.line(), candidate.description() + " names " + qualified
                            + ", which is marked internal; a published signature names no internal type");
                }
            }
        }
    }

    /**
     * Tests whether a candidate names a declared type of an experimental package.
     *
     * @param declaredTypes indexed project types
     * @param experimentalPackages indexed experimental packages
     * @param qualified candidate type name
     * @return {@code true} when a type prefix belongs to an experimental package
     */
    private static boolean hasTypeInExperimentalPackage(@NotNull final Set<String> declaredTypes,
                                                        @NotNull final Set<String> experimentalPackages,
                                                        @NotNull final String qualified) {
        String current = qualified;
        while (!current.isEmpty()) {
            if (declaredTypes.contains(current) && experimentalPackages.contains(JavaNames.packageOf(current))) {
                return true;
            }
            final int separator = current.lastIndexOf('.');
            if (separator < 0) {
                return false;
            }
            current = current.substring(0, separator);
        }
        return false;
    }

    /**
     * Tests whether a type or one of its dot-bounded enclosing names is marked.
     *
     * @param experimentalTypes indexed type marks
     * @param qualified candidate type name
     * @return {@code true} when the type or an enclosing type is marked
     */
    private static boolean hasTypeOrEnclosing(@NotNull final Set<String> experimentalTypes,
                                              @NotNull final String qualified) {
        String current = qualified;
        while (!current.isEmpty()) {
            if (experimentalTypes.contains(current)) {
                return true;
            }
            final int separator = current.lastIndexOf('.');
            if (separator < 0) {
                return false;
            }
            current = current.substring(0, separator);
        }
        return false;
    }

    /**
     * Adds the common experimental-name finding.
     *
     * @param candidate source declaration
     * @param qualified experimental type name
     * @param findings destination findings
     */
    private static void addExperimental(@NotNull final Candidate candidate, @NotNull final String qualified,
                                        @NotNull final Findings findings) {
        findings.add(candidate.path(), candidate.line(), candidate.description() + " names " + qualified
                + ", which is experimental; a stable signature names no experimental type");
    }

    /**
     * Reports whether a declaration path or an enclosing type has a selected stability annotation.
     *
     * @param path declaration path
     * @param importedMarks fully qualified marks imported by the source
     * @param simple simple imported annotation name
     * @return {@code true} when the declaration or an enclosing type carries the mark
     */
    private static boolean pathHasMark(@NotNull final TreePath path, @NotNull final Set<String> importedMarks,
                                       @NotNull final String simple) {
        TreePath current = path;
        while (current != null) {
            final Tree leaf = current.getLeaf();
            final ModifiersTree modifiers;
            if (leaf instanceof final ClassTree type) {
                modifiers = type.getModifiers();
            } else if (leaf instanceof final com.sun.source.tree.MethodTree method) {
                modifiers = method.getModifiers();
            } else if (leaf instanceof final com.sun.source.tree.VariableTree variable) {
                modifiers = variable.getModifiers();
            } else {
                modifiers = null;
            }
            if (modifiers != null && hasMark(modifiers.getAnnotations(), importedMarks, simple)) {
                return true;
            }
            current = current.getParentPath();
        }
        return false;
    }

    /**
     * Finds the fully qualified mark annotations imported by a source once.
     *
     * @param source source owning the imports
     * @return imported experimental and internal marks
     */
    @NotNull
    private static Set<String> collectImportedMarks(@NotNull final ParsedSource source) {
        final Set<String> imported = new LinkedHashSet<>();
        for (final Reference reference : References.collect(source)) {
            if ((reference.origin() == Origin.IMPORT || reference.origin() == Origin.STATIC_IMPORT)
                    && (EXPERIMENTAL_QUALIFIED.equals(reference.qualifiedName())
                    || INTERNAL_QUALIFIED.equals(reference.qualifiedName()))) {
                imported.add(reference.qualifiedName());
            }
        }
        return imported;
    }

    /**
     * Tests annotations against nested, qualified and explicitly imported spellings.
     *
     * @param annotations declaration annotations
     * @param importedMarks fully qualified marks imported by the source
     * @param simple simple imported annotation name
     * @return {@code true} when the requested annotation occurs
     */
    private static boolean hasMark(@NotNull final List<? extends AnnotationTree> annotations,
                                   @NotNull final Set<String> importedMarks, @NotNull final String simple) {
        final String nested = "Experimental".equals(simple) ? EXPERIMENTAL_NESTED : INTERNAL_NESTED;
        final String qualified = "Experimental".equals(simple) ? EXPERIMENTAL_QUALIFIED : INTERNAL_QUALIFIED;
        for (final AnnotationTree annotation : annotations) {
            final String name = JavaNames.qualifiedName(annotation.getAnnotationType());
            if (qualified.equals(name) || nested.equals(name)
                    || (importedMarks.contains(qualified) && simple.equals(name))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Stores one stable declaration until all project marks are indexed.
     *
     * @param path repository-relative source path
     * @param line declaration line
     * @param description declaration description
     * @param sourcePackage exact source package
     * @param names candidate qualified names
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Candidate(@NotNull String path, long line, @NotNull String description,
                             @NotNull String sourcePackage, @NotNull List<String> names) {
    }

    /**
     * Groups API-leak findings.
     *
     * @param leaks internal types exposed from published signatures
     * @param experimental experimental types named by stable signatures
     * @param internal types marked internal named by stable or experimental signatures
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Report(@NotNull List<String> leaks, @NotNull List<String> experimental, @NotNull List<String> internal) {

        /**
         * Returns an empty report for field initialization.
         *
         * @return immutable empty report
         */
        @NotNull
        static Report empty() {
            return new Report(List.of(), List.of(), List.of());
        }
    }

    /**
     * Verifies the checker against isolated repository trees.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class CheckerItself {

        /**
         * Test-owned directory for synthetic repositories.
         */
        @TempDir
        @NotNull
        Path directory;

        @Test
        @DisplayName("rejects an imported internal type in a public method signature")
        void rejectsImportedInternalReturnType() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            import de.splatgames.aether.xini.store.internal.Frame;
                            public class Api { public Frame frame() { return null; } }
                            """)
                    .build();

            assertThat(scan(repository).leaks()).containsExactly(
                    "xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java:3: "
                            + "method frame exposes de.splatgames.aether.xini.store.internal.Frame "
                            + "from an internal package");
        }

        @Test
        @DisplayName("ignores an internal type used only in a method body")
        void ignoresMethodBodyUse() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            import de.splatgames.aether.xini.store.internal.Frame;
                            public class Api { public void read() { Frame frame = null; } }
                            """)
                    .build();

            assertThat(scan(repository).leaks()).isEmpty();
        }

        @Test
        @DisplayName("ignores internal annotation types attached to a public signature")
        void ignoresSignatureAnnotations() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            import de.splatgames.aether.xini.store.internal.Marker;
                            public class Api { public @Marker String value() { return ""; } }
                            """)
                    .build();

            assertThat(scan(repository).leaks()).isEmpty();
        }

        @Test
        @DisplayName("ignores an internal type exposed only by a private method")
        void ignoresPrivateMethodSignature() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            import de.splatgames.aether.xini.store.internal.Frame;
                            public class Api { private Frame frame() { return null; } }
                            """)
                    .build();

            assertThat(scan(repository).leaks()).isEmpty();
        }

        @Test
        @DisplayName("rejects an internal generic argument in a public return type")
        void rejectsInternalGenericArgument() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            import de.splatgames.aether.xini.store.internal.Frame;
                            import java.util.List;
                            public class Api { public List<Frame> frames() { return null; } }
                            """)
                    .build();

            assertThat(scan(repository).leaks()).containsExactly(
                    "xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java:4: "
                            + "method frames exposes de.splatgames.aether.xini.store.internal.Frame "
                            + "from an internal package");
        }

        @Test
        @DisplayName("rejects an internal superclass of a public type")
        void rejectsInternalSuperclass() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            import de.splatgames.aether.xini.store.internal.Base;
                            public class Api extends Base { }
                            """)
                    .build();

            assertThat(scan(repository).leaks()).containsExactly(
                    "xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java:3: "
                            + "type Api exposes de.splatgames.aether.xini.store.internal.Base from an internal "
                            + "package");
        }

        @Test
        @DisplayName("ignores permits clauses naming internal implementations")
        void ignoresPermitsClause() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            public sealed interface Api
                                    permits de.splatgames.aether.xini.store.internal.Implementation { }
                            """)
                    .build();

            assertThat(scan(repository).leaks()).isEmpty();
        }

        @Test
        @DisplayName("ignores public declarations inside an internal source package")
        void ignoresInternalSourcePackage() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/internal/Api.java", """
                            package de.splatgames.aether.xini.store.internal;
                            public class Api { public Frame frame() { return null; } }
                            """)
                    .build();

            assertThat(scan(repository).leaks()).isEmpty();
        }

        @Test
        @DisplayName("rejects a framework internal type in a public method signature")
        void rejectsFrameworkInternalReturnType() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/Api.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.nodes.preprocess.internal.State;
                            public class Api { public State state() { return null; } }
                            """)
                    .build();

            assertThat(scan(repository).leaks()).containsExactly(
                    "xini-model/src/main/java/de/splatgames/aether/xini/model/Api.java:3: method state exposes "
                            + "de.splatgames.aether.nodes.preprocess.internal.State from an internal package");
        }

        @Test
        @DisplayName("checks implicitly public interface methods")
        void checksImplicitInterfaceMethod() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            import de.splatgames.aether.xini.store.internal.Frame;
                            public interface Api { Frame frame(); }
                            """)
                    .build();

            assertThat(scan(repository).leaks()).containsExactly(
                    "xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java:3: "
                            + "method frame exposes de.splatgames.aether.xini.store.internal.Frame "
                            + "from an internal package");
        }

        @Test
        @DisplayName("repository, framework lookup and lookup results are required")
        void rejectsNullScanInputs() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/Api.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.nodes.fx.Type;
                            public class Api { public Type value() { return null; } }
                            """)
                    .build();

            assertThatThrownBy(() -> scan(null)).isInstanceOf(NullPointerException.class)
                    .hasMessage("repository");
            assertThatThrownBy(() -> scan(repository, null)).isInstanceOf(NullPointerException.class)
                    .hasMessage("framework");
            assertThatThrownBy(() -> scan(repository, (@NotNull final String _) -> null))
                    .isInstanceOf(NullPointerException.class).hasMessage("framework result");
        }

        @Test
        @DisplayName("rejects an experimental project type returned by a stable method")
        void rejectsExperimentalProjectType() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            import de.splatgames.aether.xini.store.plan.Draft;
                            public class Api { public Draft frame() { return null; } }
                            """)
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/plan/Draft.java", """
                            package de.splatgames.aether.xini.store.plan;
                            import org.jetbrains.annotations.ApiStatus;
                            @ApiStatus.Experimental public class Draft { }
                            """)
                    .build();

            assertThat(scan(repository, (@NotNull final String _) -> Mark.MISSING).experimental())
                    .containsExactly("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java:3: "
                            + "method frame names de.splatgames.aether.xini.store.plan.Draft, which is experimental; "
                            + "a stable signature names no experimental type");
        }

        @Test
        @DisplayName("an experimental declaration may name an experimental project type")
        void acceptsExperimentalDeclaration() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            import de.splatgames.aether.xini.store.plan.Draft;
                            import org.jetbrains.annotations.ApiStatus;
                            public class Api {
                                @ApiStatus.Experimental public Draft frame() { return null; }
                            }
                            """)
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/plan/Draft.java", """
                            package de.splatgames.aether.xini.store.plan;
                            import org.jetbrains.annotations.ApiStatus;
                            @ApiStatus.Experimental public class Draft { }
                            """)
                    .build();

            assertThat(scan(repository, (@NotNull final String _) -> Mark.MISSING).experimental()).isEmpty();
        }

        @Test
        @DisplayName("rejects a type marked internal that an experimental method returns")
        void rejectsInternalTypeInExperimentalSignature() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            import de.splatgames.aether.xini.store.plan.Draft;
                            import org.jetbrains.annotations.ApiStatus;
                            public class Api {
                                @ApiStatus.Experimental public Draft frame() { return null; }
                                @ApiStatus.Internal public Draft hidden() { return null; }
                            }
                            """)
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/plan/Draft.java", """
                            package de.splatgames.aether.xini.store.plan;
                            import org.jetbrains.annotations.ApiStatus;
                            @ApiStatus.Internal public class Draft { }
                            """)
                    .build();

            assertThat(scan(repository, (@NotNull final String _) -> Mark.MISSING).internal())
                    .containsExactly("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java:5: "
                            + "method frame names de.splatgames.aether.xini.store.plan.Draft, which is marked "
                            + "internal; a published signature names no internal type");
        }

        @Test
        @DisplayName("rejects a type of a package marked internal that a stable method returns")
        void rejectsTypeOfInternalPackage() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            import de.splatgames.aether.xini.store.plan.Draft;
                            public class Api { public Draft frame() { return null; } }
                            """)
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/plan/package-info.java", """
                            @ApiStatus.Internal
                            package de.splatgames.aether.xini.store.plan;
                            import org.jetbrains.annotations.ApiStatus;
                            """)
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/plan/Draft.java", """
                            package de.splatgames.aether.xini.store.plan;
                            public class Draft { }
                            """)
                    .build();

            assertThat(scan(repository, (@NotNull final String _) -> Mark.MISSING).internal())
                    .containsExactly("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java:3: "
                            + "method frame names de.splatgames.aether.xini.store.plan.Draft, which is marked "
                            + "internal; a published signature names no internal type");
        }

        @Test
        @DisplayName("resolves an experimental type from the stable declaration package")
        void resolvesSamePackageExperimentalType() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            public class Api { public Draft frame() { return null; } }
                            """)
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Draft.java", """
                            package de.splatgames.aether.xini.store;
                            import org.jetbrains.annotations.ApiStatus;
                            @ApiStatus.Experimental public class Draft { }
                            """)
                    .build();

            assertThat(scan(repository, (@NotNull final String _) -> Mark.MISSING).experimental())
                    .containsExactly("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java:2: "
                            + "method frame names de.splatgames.aether.xini.store.Draft, which is experimental; "
                            + "a stable signature names no experimental type");
        }

        @Test
        @DisplayName("package and enclosing-type marks make referenced project types experimental")
        void resolvesPackageAndEnclosingMarks() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            import de.splatgames.aether.xini.store.plan.Plain;
                            import de.splatgames.aether.xini.store.other.Outer;
                            public class Api {
                                public Plain plain() { return null; }
                                public Outer.Inner nested() { return null; }
                            }
                            """)
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/plan/package-info.java", """
                            @org.jetbrains.annotations.ApiStatus.Experimental
                            package de.splatgames.aether.xini.store.plan;
                            """)
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/plan/Plain.java", """
                            package de.splatgames.aether.xini.store.plan;
                            public class Plain { }
                            """)
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/other/Outer.java", """
                            package de.splatgames.aether.xini.store.other;
                            import org.jetbrains.annotations.ApiStatus;
                            @ApiStatus.Experimental public class Outer { public class Inner { } }
                            """)
                    .build();

            assertThat(scan(repository, (@NotNull final String _) -> Mark.MISSING).experimental()).containsExactly(
                    "xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java:5: method plain names "
                            + "de.splatgames.aether.xini.store.plan.Plain, which is experimental; a stable signature "
                            + "names no experimental type",
                    "xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java:6: method nested names "
                            + "de.splatgames.aether.xini.store.other.Outer.Inner, which is experimental; a stable "
                            + "signature names no experimental type");
        }

        @Test
        @DisplayName("rejects an inherited nested type of a type in an experimental package")
        void rejectsInheritedNestedExperimentalPackageType() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-syntax")
                    .module("xini-store")
                    .file("xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/lex/package-info.java", """
                            @org.jetbrains.annotations.ApiStatus.Experimental
                            package de.splatgames.aether.xini.syntax.lex;
                            """)
                    .file("xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/lex/Base.java", """
                            package de.splatgames.aether.xini.syntax.lex;
                            public class Base { public static class Frame { } }
                            """)
                    .file("xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/lex/XiniLexer.java", """
                            package de.splatgames.aether.xini.syntax.lex;
                            public class XiniLexer extends Base { }
                            """)
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            import de.splatgames.aether.xini.syntax.lex.XiniLexer;
                            public class Api { public XiniLexer.Frame frame() { return null; } }
                            """)
                    .build();

            assertThat(scan(repository, (@NotNull final String _) -> Mark.MISSING).experimental()).containsExactly(
                    "xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java:3: method frame names "
                            + "de.splatgames.aether.xini.syntax.lex.XiniLexer.Frame, which is experimental; a stable "
                            + "signature names no experimental type");
        }

        @Test
        @DisplayName("prefers nested declarations and type variables over same-package types")
        void resolvesNestedDeclarationsAndTypeVariablesBeforeSamePackageTypes() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            public class Api<T> {
                                public static class Draft { }
                                public Draft frame() { return null; }
                                public T value() { return null; }
                            }
                            """)
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Draft.java", """
                            package de.splatgames.aether.xini.store;
                            import org.jetbrains.annotations.ApiStatus;
                            @ApiStatus.Experimental public class Draft { }
                            """)
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/T.java", """
                            package de.splatgames.aether.xini.store;
                            import org.jetbrains.annotations.ApiStatus;
                            @ApiStatus.Experimental public class T { }
                            """)
                    .build();

            assertThat(scan(repository, (@NotNull final String _) -> Mark.MISSING).experimental()).isEmpty();
        }

        @Test
        @DisplayName("resolves only member types in the enclosing declaration scope")
        void resolvesMemberTypesInTheirDeclarationScope() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Other.java", """
                            package de.splatgames.aether.xini.store;
                            public class Other {
                                public static class Holder { public static class Draft { } }
                                public Draft frame() { return null; }
                            }
                            """)
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Draft.java", """
                            package de.splatgames.aether.xini.store;
                            import org.jetbrains.annotations.ApiStatus;
                            @ApiStatus.Experimental public class Draft { }
                            """)
                    .build();

            assertThat(scan(repository, (@NotNull final String _) -> Mark.MISSING).experimental()).containsExactly(
                    "xini-store/src/main/java/de/splatgames/aether/xini/store/Other.java:4: method frame names "
                            + "de.splatgames.aether.xini.store.Draft, which is experimental; a stable signature "
                            + "names no experimental type");
        }

        @Test
        @DisplayName("does not resolve a sibling type member into another nested type")
        void doesNotResolveSiblingTypeMember() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            import org.jetbrains.annotations.ApiStatus;
                            public class Api {
                                public static class A {
                                    public static class Builder { }
                                    public Builder builder() { return null; }
                                }
                                @ApiStatus.Experimental public static class B { public static class Builder { } }
                            }
                            """)
                    .build();

            assertThat(scan(repository, (@NotNull final String _) -> Mark.MISSING).experimental()).isEmpty();
        }

        @Test
        @DisplayName("a type parameter shadows an imported type in a signature")
        void typeParameterShadowsImportedType() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            import de.splatgames.aether.xini.store.plan.T;
                            public class Api { public <T> T value() { return null; } }
                            """)
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/plan/T.java", """
                            package de.splatgames.aether.xini.store.plan;
                            import org.jetbrains.annotations.ApiStatus;
                            @ApiStatus.Experimental public class T { }
                            """)
                    .build();

            assertThat(scan(repository, (@NotNull final String _) -> Mark.MISSING).experimental()).isEmpty();
        }

        @Test
        @DisplayName("a stable declaration names its own nested experimental type")
        void rejectsOwnNestedExperimentalType() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            import org.jetbrains.annotations.ApiStatus;
                            public class Api {
                                @ApiStatus.Experimental public static class Draft { }
                                public Draft frame() { return null; }
                            }
                            """)
                    .build();

            assertThat(scan(repository, (@NotNull final String _) -> Mark.MISSING).experimental()).containsExactly(
                    "xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java:5: method frame names "
                            + "de.splatgames.aether.xini.store.Api.Draft, which is experimental; a stable signature "
                            + "names no experimental type");
        }

        @Test
        @DisplayName("type and enclosing experimental marks exempt every nested declaration")
        void acceptsExperimentalTypeAndEnclosingTypeDeclarations() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            import org.jetbrains.annotations.ApiStatus.Experimental;
                            @Experimental public class Api { public Draft frame() { return null; } }
                            @Experimental class Draft {
                                public static class Nested { public Draft value() { return null; } }
                            }
                            """)
                    .build();

            assertThat(scan(repository, (@NotNull final String _) -> Mark.MISSING).experimental()).isEmpty();
        }

        @Test
        @DisplayName("experimental names outside public signatures are ignored")
        void ignoresExperimentalNamesOutsideSignatures() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            import de.splatgames.aether.xini.store.plan.Draft;
                            @interface Note { Class<?> value(); }
                            public class Api {
                                private Draft privateType() { return null; }
                                public void body() { Draft local = null; }
                                @Note(Draft.class) public String marked() { return ""; }
                            }
                            """)
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/plan/Draft.java", """
                            package de.splatgames.aether.xini.store.plan;
                            import org.jetbrains.annotations.ApiStatus;
                            @ApiStatus.Experimental public class Draft { }
                            """)
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/internal/Internal.java", """
                            package de.splatgames.aether.xini.store.internal;
                            import de.splatgames.aether.xini.store.plan.Draft;
                            public class Internal { public Draft exposed() { return null; } }
                            """)
                    .build();

            assertThat(scan(repository, (@NotNull final String _) -> Mark.MISSING).experimental()).isEmpty();
        }

        @Test
        @DisplayName("recognizes an experimental annotation imported statically")
        void recognizesStaticallyImportedExperimentalAnnotation() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            import de.splatgames.aether.xini.store.plan.Draft;
                            public class Api { public Draft frame() { return null; } }
                            """)
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/plan/Draft.java", """
                            package de.splatgames.aether.xini.store.plan;
                            import static org.jetbrains.annotations.ApiStatus.Experimental;
                            @Experimental public class Draft { }
                            """)
                    .build();

            assertThat(scan(repository, (@NotNull final String _) -> Mark.MISSING).experimental()).containsExactly(
                    "xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java:3: method frame names "
                            + "de.splatgames.aether.xini.store.plan.Draft, which is experimental; a stable signature "
                            + "names no experimental type");
        }

        @Test
        @DisplayName("a single-type imported experimental annotation marks its type")
        void acceptsSingleTypeImportedExperimentalAnnotation() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            import de.splatgames.aether.xini.store.plan.Draft;
                            public class Api { public Draft frame() { return null; } }
                            """)
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/plan/Draft.java", """
                            package de.splatgames.aether.xini.store.plan;
                            import org.jetbrains.annotations.ApiStatus.Experimental;
                            @Experimental public class Draft { }
                            """)
                    .build();

            assertThat(scan(repository, (@NotNull final String _) -> Mark.MISSING).experimental()).containsExactly(
                    "xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java:3: method frame names "
                            + "de.splatgames.aether.xini.store.plan.Draft, which is experimental; a stable signature "
                            + "names no experimental type");
        }

        @Test
        @DisplayName("simple imported marks, package marks and internal declarations are stable exemptions")
        void appliesAllProjectStabilityExemptions() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/plan/package-info.java", """
                            @org.jetbrains.annotations.ApiStatus.Experimental
                            package de.splatgames.aether.xini.store.plan;
                            """)
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/plan/Draft.java", """
                            package de.splatgames.aether.xini.store.plan;
                            import org.jetbrains.annotations.ApiStatus.Experimental;
                            @Experimental public class Draft { }
                            """)
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/plan/Api.java", """
                            package de.splatgames.aether.xini.store.plan;
                            public class Api { public Draft frame() { return null; } }
                            """)
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/InternalApi.java", """
                            package de.splatgames.aether.xini.store;
                            import de.splatgames.aether.xini.store.plan.Draft;
                            import org.jetbrains.annotations.ApiStatus.Internal;
                            public class InternalApi { @Internal public Draft frame() { return null; } }
                            """)
                    .build();

            assertThat(scan(repository, (@NotNull final String _) -> Mark.MISSING).experimental()).isEmpty();
        }

        @Test
        @DisplayName("a stable framework type is accepted and no lookup runs without a framework name")
        void acceptsStableFrameworkTypeAndSkipsUnneededLookup() {
            final Repository frameworkRepository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            import de.splatgames.aether.nodes.fx.Stable;
                            public class Api { public Stable value() { return null; } }
                            """)
                    .build();

            assertThat(scan(frameworkRepository, (@NotNull final String _) -> Mark.STABLE).experimental()).isEmpty();
        }

        @Test
        @DisplayName("framework package marks and names from another XINI module are experimental")
        void checksFrameworkPackagesAndCrossModuleTypes() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-syntax")
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/Api.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.nodes.fxp.InPackage;
                            import de.splatgames.aether.xini.syntax.Draft;
                            public class Api {
                                public InPackage framework() { return null; }
                                public Draft project() { return null; }
                            }
                            """)
                    .file("xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/Draft.java", """
                            package de.splatgames.aether.xini.syntax;
                            import org.jetbrains.annotations.ApiStatus;
                            @ApiStatus.Experimental public class Draft { }
                            """)
                    .build();

            assertThat(scan(repository, (@NotNull final String name) -> name.endsWith("InPackage")
                    ? Mark.EXPERIMENTAL : Mark.MISSING).experimental()).containsExactly(
                    "xini-model/src/main/java/de/splatgames/aether/xini/model/Api.java:5: method framework names "
                            + "de.splatgames.aether.nodes.fxp.InPackage, which is experimental; a stable signature "
                            + "names no experimental type",
                    "xini-model/src/main/java/de/splatgames/aether/xini/model/Api.java:6: method project names "
                            + "de.splatgames.aether.xini.syntax.Draft, which is experimental; a stable signature "
                            + "names no experimental type");
        }

        @Test
        @DisplayName("a project-only signature does not invoke the framework lookup")
        void skipsFrameworkLookupWithoutFrameworkNames() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            public class Api { public String value() { return \"\"; } }
                            """)
                    .build();

            assertThat(scan(repository, (@NotNull final String _) -> {
                throw new AssertionError("framework lookup");
            }).experimental()).isEmpty();
        }

        @Test
        @DisplayName("rejects an experimental framework type and reports a missing framework class")
        void checksFrameworkMarks() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store")
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java", """
                            package de.splatgames.aether.xini.store;
                            import de.splatgames.aether.nodes.fx.Fresh;
                            import de.splatgames.aether.nodes.fx.Absent;
                            public class Api {
                                public Fresh fresh() { return null; }
                                public Absent absent() { return null; }
                            }
                            """)
                    .build();

            assertThat(scan(repository, (@NotNull final String name) ->
                    name.endsWith("Fresh") ? Mark.EXPERIMENTAL : Mark.MISSING).experimental()).containsExactly(
                    "xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java:5: method fresh names "
                            + "de.splatgames.aether.nodes.fx.Fresh, which is experimental; a stable signature names no "
                            + "experimental type",
                    "xini-store/src/main/java/de/splatgames/aether/xini/store/Api.java:6: method absent names "
                            + "de.splatgames.aether.nodes.fx.Absent, whose class file is not on the test class path; "
                            + "its stability cannot be checked");
        }
    }
}
