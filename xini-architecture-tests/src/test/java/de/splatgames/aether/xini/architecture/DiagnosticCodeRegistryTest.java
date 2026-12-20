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

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.architecture.support.CodeAllocation;
import de.splatgames.aether.xini.architecture.support.CodeAllocations;
import de.splatgames.aether.xini.architecture.support.CodeEnums;
import de.splatgames.aether.xini.architecture.support.CompiledClass;
import de.splatgames.aether.xini.architecture.support.CompiledClasses;
import de.splatgames.aether.xini.architecture.support.Findings;
import de.splatgames.aether.xini.architecture.support.ModuleMap;
import de.splatgames.aether.xini.architecture.support.Repository;
import de.splatgames.aether.xini.architecture.support.SyntheticRepository;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.code.ExplanationSource;
import de.splatgames.aether.nodes.testkit.SnapshotMismatchError;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Discovers and validates every diagnostic-code enum compiled by a published module.
 *
 * <p>The registry is derived from class files rather than compile-time enum references. Each discovered enum must be
 * loadable from its owning reactor output, registered in the allocation table, valid against its permanent lock file
 * and free of duplicate XINI ids. Explanation and lock resources must remain in their owning module locations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DiagnosticCodeRegistryTest {

    /**
     * Relative explanation path and captured XINI id for a valid resource file.
     */
    private static final Pattern XINI_EXPLANATION = Pattern.compile("XINI/(XINI\\d{4})\\.md");

    /**
     * Published modules whose code enums are available to the facade at this stage.
     */
    private static final Set<String> FACADE_CODE_MODULES = Set.of("xini", "xini-syntax", "xini-model", "xini-script",
            "xini-runtime", "xini-store");

    /**
     * Memoized live discovery, initialized only when a live test requests it.
     */
    @Nullable
    private LiveCodes live;

    @Test
    @DisplayName("finds and loads at least one code enum and every discovered one")
    void discoversAndLoadsEveryCodeEnum() {
        final LiveCodes codes = this.live();
        assertThat(codes.problems()).as("code enum discovery and loading problems").isEmpty();
        assertThat(codes.loaded()).isNotEmpty().hasSameSizeAs(codes.discovered());
    }

    @Test
    @DisplayName("every code enum has an allocation for the module that declares it")
    void everyCodeEnumHasAnAllocation() {
        final LiveCodes codes = this.live();
        assertThat(registrationViolations(codes.repository(), codes.discovered()))
                .as("code enum allocations")
                .isEmpty();
    }

    @Test
    @DisplayName("every code enum is a top-level Xini...Codes type in its module diagnostic package")
    void everyCodeEnumLivesInTheDiagnosticPackage() {
        assertThat(placementViolations(this.live().discovered()))
                .as("code enum placement")
                .isEmpty();
    }

    @Test
    @DisplayName("every code of a published module belongs to the XINI code space")
    void everyCodeUsesTheXiniSpace() {
        assertThat(xiniSpaceViolations(this.live().loaded()))
                .as("code spaces of published code enums")
                .isEmpty();
    }

    @Test
    @DisplayName("the facade explains every discovered error and warning code")
    void facadeExplainsEveryDiscoveredErrorAndWarningCode() {
        final List<DiagnosticCode> required = this.live().loaded().stream()
                .filter(loaded -> FACADE_CODE_MODULES.contains(loaded.compiled().module()))
                .flatMap((final LoadedEnum loaded) -> loaded.codes().stream())
                .filter(code -> code.defaultSeverity() == Severity.ERROR || code.defaultSeverity() == Severity.WARNING)
                .toList();
        assertThat(required).allSatisfy(code -> assertThat(Xini.explain(code.id())).startsWith("# " + code.id()));
    }

    @Test
    @DisplayName("every code number lies in its enum allocation and a topic block its module raises")
    void everyCodeLiesInItsAllocationAndBlock() {
        final List<DeclaredIds> declarations = this.live().loaded().stream()
                .map((final LoadedEnum loaded) -> new DeclaredIds(
                        loaded.compiled().relativePath(), loaded.compiled().module(),
                        loaded.compiled().binaryName(),
                        loaded.codes().stream().map(DiagnosticCode::id).toList()))
                .toList();

        assertThat(numberViolations(declarations)).as("code number allocations").isEmpty();
    }

    @TestFactory
    @DisplayName("every code enum passes the code verifier against its lock file")
    @NotNull
    Stream<DynamicTest> codeEnumsMatchTheirLockFiles() {
        final LiveCodes codes = this.live();
        return codes.loaded().stream().map((final LoadedEnum loaded) -> DynamicTest.dynamicTest(
                loaded.compiled().binaryName(),
                () -> verifyAgainstLockFile(codes.repository(), loaded)));
    }

    @Test
    @DisplayName("no code id or lint name is declared by two code enums")
    void codeIdsAndLintNamesAreUniqueAcrossEnums() {
        final List<DiagnosticCode> xiniCodes = this.live().loaded().stream()
                .flatMap((final LoadedEnum loaded) -> loaded.codes().stream())
                .filter((final DiagnosticCode code) -> code.space() == XiniCodeSpace.SPACE)
                .toList();

        assertThat(CodeSpaceVerifier.verify(XiniCodeSpace.SPACE, xiniCodes, List.of()))
                .as("XINI codes of all code enums together")
                .isEmpty();
    }

    @Test
    @DisplayName("every explanation lies in the main resources of the module that declares its code")
    void explanationsBelongToTheirDeclaringModules() {
        final LiveCodes codes = this.live();
        assertThat(explanationViolations(codes.repository(), codeFacts(codes.loaded())))
                .as("diagnostic explanation placement")
                .isEmpty();
    }

    @Test
    @DisplayName("every lock file belongs to a discovered code enum")
    void everyLockFileHasAnOwner() {
        final LiveCodes codes = this.live();
        final List<LockOwner> owners = codes.loaded().stream()
                .map((final LoadedEnum loaded) -> new LockOwner(
                        loaded.compiled().module(), simpleName(loaded.compiled().binaryName())))
                .toList();

        assertThat(lockFileViolations(codes.repository(), owners))
                .as("diagnostic code lock-file ownership")
                .isEmpty();
    }

    /**
     * Returns the lazily computed live repository scan for the test instance.
     *
     * @return memoized immutable live-code facts
     */
    @NotNull
    private LiveCodes live() {
        if (this.live == null) {
            this.live = scanLiveCodes();
        }
        return this.live;
    }

    /**
     * Discovers class-file declarations and loads each from the current test class path.
     *
     * @return immutable facts and sorted loading problems for the current repository
     */
    @NotNull
    private static LiveCodes scanLiveCodes() {
        final Repository repository = Repository.current();
        final Findings findings = Findings.create();
        final List<CompiledClass> discovered = new ArrayList<>();
        for (final String module : CompiledClasses.scannedModules(repository)) {
            if (Files.isDirectory(CompiledClasses.outputDirectory(repository, module))) {
                discovered.addAll(CodeEnums.discover(CompiledClasses.list(repository, module), findings));
            }
        }
        final List<LoadedEnum> loaded = new ArrayList<>();
        for (final CompiledClass compiled : discovered) {
            final LoadedEnum value = load(repository, compiled, findings);
            if (value != null) {
                loaded.add(value);
            }
        }
        return new LiveCodes(repository, List.copyOf(discovered), List.copyOf(loaded), findings.list());
    }

    /**
     * Returns every live XINI code discovered from the compiled published modules.
     *
     * @return immutable XINI codes in module and enum declaration order
     * @throws AssertionError if discovery or loading reports a problem
     */
    @NotNull
    static @Unmodifiable List<DiagnosticCode> liveXiniCodes() {
        final LiveCodes codes = scanLiveCodes();
        if (!codes.problems().isEmpty()) {
            throw new AssertionError("cannot inspect XINI explanations: " + codes.problems());
        }
        return codes.loaded().stream()
                .flatMap((final LoadedEnum loaded) -> loaded.codes().stream())
                .filter((final DiagnosticCode code) -> code.space() == XiniCodeSpace.SPACE)
                .toList();
    }

    /**
     * Loads one discovered enum without initialization, verifies its source location and obtains its constants.
     *
     * @param repository repository containing the compiled declaration
     * @param compiled discovered class-file description
     * @param findings destination for load and initialization failures
     * @return loaded enum facts, or {@code null} after recording a failure
     */
    @Nullable
    private static LoadedEnum load(@NotNull final Repository repository, @NotNull final CompiledClass compiled,
                                   @NotNull final Findings findings) {
        final Class<?> type;
        try {
            type = Class.forName(
                    compiled.binaryName(), false, DiagnosticCodeRegistryTest.class.getClassLoader());
        } catch (final ClassNotFoundException | LinkageError exception) {
            findings.add(compiled.relativePath(), 0,
                    compiled.binaryName() + " is compiled in " + compiled.module()
                            + " but cannot be loaded from the test class path (" + describe(exception)
                            + "); declare " + compiled.module()
                            + " as a test-scope dependency of xini-architecture-tests");
            return null;
        }
        if (!hasExpectedCodeSource(repository, compiled, type, findings)) {
            return null;
        }
        if (!type.isEnum() || !DiagnosticCode.class.isAssignableFrom(type)) {
            findings.add(compiled.relativePath(), 0,
                    compiled.binaryName() + " is not a diagnostic code enum on the test class path");
            return null;
        }
        final Object[] constants;
        try {
            constants = type.getEnumConstants();
        } catch (final LinkageError exception) {
            final Throwable cause = exception.getCause() == null ? exception : exception.getCause();
            findings.add(compiled.relativePath(), 0,
                    compiled.binaryName() + " failed to initialize: " + describe(cause));
            return null;
        }
        final List<DiagnosticCode> codes = new ArrayList<>();
        for (final Object constant : Objects.requireNonNull(constants)) {
            codes.add((DiagnosticCode) constant);
        }
        return new LoadedEnum(compiled, type, List.copyOf(codes));
    }

    /**
     * Verifies that a loaded class came from the matching module target directory.
     *
     * @param repository repository containing the module
     * @param compiled discovered class-file description
     * @param type class loaded from the test class path
     * @param findings destination for source-location failures
     * @return {@code true} when the code source lies below the expected target directory
     */
    private static boolean hasExpectedCodeSource(@NotNull final Repository repository,
                                                 @NotNull final CompiledClass compiled,
                                                 @NotNull final Class<?> type,
                                                 @NotNull final Findings findings) {
        final CodeSource source = type.getProtectionDomain().getCodeSource();
        final String location = source == null ? "<no code source>" : source.getLocation().toString();
        if (source != null) {
            try {
                final Path loaded = Path.of(source.getLocation().toURI()).toRealPath();
                final Path expected = repository.moduleDirectory(compiled.module()).resolve("target").toRealPath();
                if (loaded.startsWith(expected)) {
                    return true;
                }
            } catch (final IOException | URISyntaxException exception) {
                // The finding below includes the original location; no secondary parser detail changes the remedy.
            }
        }
        findings.add(compiled.relativePath(), 0,
                compiled.binaryName() + " was loaded from " + location + ", not from " + compiled.module()
                        + "/target; build the whole reactor");
        return false;
    }

    /**
     * Renders an exception class and message for a single-line architecture finding.
     *
     * @param throwable failure to describe
     * @return simple class name followed by its possibly null message
     */
    @NotNull
    private static String describe(@NotNull final Throwable throwable) {
        return throwable.getClass().getSimpleName() + ": " + throwable.getMessage();
    }

    /**
     * Finds missing, misallocated, stale and uncompiled code-enum registrations.
     *
     * @param repository repository to inspect
     * @param discovered compiled declarations found by class-file discovery
     * @return sorted immutable registration findings
     * @throws NullPointerException if an argument or discovered entry is {@code null}
     */
    @NotNull
    static List<String> registrationViolations(@NotNull final Repository repository,
                                               @NotNull final List<CompiledClass> discovered) {
        Objects.requireNonNull(repository, "repository");
        final List<CompiledClass> copied = List.copyOf(Objects.requireNonNull(discovered, "discovered"));
        final Findings findings = Findings.create();
        final Set<String> discoveredNames = new LinkedHashSet<>();
        for (final CompiledClass compiled : copied) {
            discoveredNames.add(compiled.binaryName());
            final CodeAllocation allocation = CodeAllocations.find(compiled.binaryName());
            if (allocation == null) {
                findings.add(compiled.relativePath(), 0,
                        "code enum " + compiled.binaryName()
                                + " has no code allocation; add its sub-ranges to CodeAllocations");
            } else if (!allocation.module().equals(compiled.module())) {
                findings.add(compiled.relativePath(), 0,
                        "code enum " + compiled.binaryName() + " is declared in " + compiled.module()
                                + " but allocated to " + allocation.module());
            }
            final Path source = sourceFile(repository, compiled.module(), compiled.binaryName());
            if (!Files.isRegularFile(source)) {
                findings.add(compiled.relativePath(), 0,
                        "no source file declares " + compiled.binaryName()
                                + "; the class is stale, rebuild with mvn clean");
            }
        }
        final Set<String> existingModules = Set.copyOf(repository.existingModules());
        for (final CodeAllocation allocation : CodeAllocations.all()) {
            if (!existingModules.contains(allocation.module())) {
                continue;
            }
            final Path source = sourceFile(repository, allocation.module(), allocation.binaryName());
            if (Files.isRegularFile(source) && !discoveredNames.contains(allocation.binaryName())) {
                findings.add(repository.relative(source), 0,
                        allocation.binaryName() + " is allocated and its source exists, but " + allocation.module()
                                + "/target/classes holds no enum implementing CodeDeclaration by that name");
            }
        }
        return findings.list();
    }

    /**
     * Finds nested enums, foreign packages and malformed code-enum names.
     *
     * @param discovered compiled declarations found by class-file discovery
     * @return sorted immutable placement findings
     * @throws NullPointerException if the list or an entry is {@code null}
     */
    @NotNull
    static List<String> placementViolations(@NotNull final List<CompiledClass> discovered) {
        final List<CompiledClass> copied = List.copyOf(Objects.requireNonNull(discovered, "discovered"));
        final Findings findings = Findings.create();
        for (final CompiledClass compiled : copied) {
            final String binaryName = compiled.binaryName();
            final String simpleName = simpleName(binaryName);
            if (binaryName.indexOf('$') >= 0) {
                findings.add(compiled.relativePath(), 0,
                        binaryName + " is nested; a code enum is a top-level type");
            }
            final ModuleMap.ModuleSpec module = ModuleMap.find(compiled.module());
            if (module != null && module.rootPackage() != null) {
                final int separator = binaryName.lastIndexOf('.');
                final String packageName = separator < 0 ? "" : binaryName.substring(0, separator);
                final String expected = module.rootPackage() + ".diagnostic";
                if (!packageName.equals(expected)) {
                    findings.add(compiled.relativePath(), 0,
                            binaryName + " lives outside " + expected + ", the diagnostic package of "
                                    + compiled.module());
                }
            }
            if (simpleName.indexOf('$') >= 0 || !simpleName.matches("Xini[A-Z][A-Za-z0-9]*Codes")) {
                findings.add(compiled.relativePath(), 0,
                        binaryName + ": the simple name of a code enum is Xini<Topic>Codes");
            }
        }
        return findings.list();
    }

    /**
     * Finds ids outside their enum sub-ranges or their module's topic blocks.
     *
     * @param declared code ids grouped by declaration
     * @return sorted immutable number findings
     * @throws NullPointerException if the list, an entry or an id is {@code null}
     */
    @NotNull
    static List<String> numberViolations(@NotNull final List<DeclaredIds> declared) {
        final List<DeclaredIds> copied = List.copyOf(Objects.requireNonNull(declared, "declared"));
        final Findings findings = Findings.create();
        for (final DeclaredIds declaration : copied) {
            final CodeAllocation allocation = CodeAllocations.find(declaration.binaryName());
            for (final String id : declaration.ids()) {
                if (!id.matches("XINI\\d{4}")) {
                    continue;
                }
                final int number = Integer.parseInt(id.substring(4));
                if (allocation != null && !allocation.contains(number)) {
                    final String ranges = allocation.ranges().stream()
                            .map(CodeAllocations::render)
                            .reduce((final String left, final String right) -> left + ", " + right)
                            .orElseThrow();
                    findings.add(declaration.relativePath(), 0,
                            id + " of " + declaration.binaryName() + " is outside its sub-ranges " + ranges
                                    + "; a new code adds its number to the entry of its enum in CodeAllocations");
                }
                final CodeAllocations.TopicBlock block = CodeAllocations.blockOf(number);
                if (block == null) {
                    findings.add(declaration.relativePath(), 0,
                            id + " of " + declaration.binaryName() + " lies in no topic block");
                } else if (!block.modules().contains(declaration.module())) {
                    findings.add(declaration.relativePath(), 0,
                            id + " of " + declaration.binaryName() + " lies in the block "
                                    + CodeAllocations.render(block.range()) + ", which " + declaration.module()
                                    + " does not raise");
                }
            }
        }
        return findings.list();
    }

    /**
     * Resolves the top-level source file expected to produce a binary name.
     *
     * @param repository repository containing the module
     * @param module declaring module artifact id
     * @param binaryName top-level or nested binary name
     * @return expected main-source path of the outermost type
     */
    @NotNull
    private static Path sourceFile(@NotNull final Repository repository, @NotNull final String module,
                                   @NotNull final String binaryName) {
        final int nested = binaryName.indexOf('$');
        final String outer = nested < 0 ? binaryName : binaryName.substring(0, nested);
        return repository.moduleDirectory(module).resolve("src/main/java/" + outer.replace('.', '/') + ".java");
    }

    /**
     * Finds constants whose declared code space is not the XINI singleton.
     *
     * @param loaded loaded enum facts
     * @return sorted immutable code-space findings
     */
    @NotNull
    private static List<String> xiniSpaceViolations(@NotNull final List<LoadedEnum> loaded) {
        final Findings findings = Findings.create();
        for (final LoadedEnum declaration : loaded) {
            for (final DiagnosticCode code : declaration.codes()) {
                if (code.space() != XiniCodeSpace.SPACE) {
                    findings.add(declaration.compiled().relativePath(), 0,
                            declaration.type().getSimpleName() + "." + enumName(code) + " declares " + code.id()
                                    + " in code space " + code.space().key()
                                    + "; published modules declare XINI codes only");
                }
            }
        }
        return findings.list();
    }

    /**
     * Returns the source-level enum constant name of a loaded diagnostic code.
     *
     * @param code enum-backed diagnostic code
     * @return exact enum constant name
     * @throws ClassCastException if a discovered enum returned a non-enum constant
     */
    @NotNull
    private static String enumName(@NotNull final DiagnosticCode code) {
        return ((Enum<?>) code).name();
    }

    /**
     * Runs the code verifier for one loaded enum and prepends declaration context to assertion failures.
     *
     * @param repository repository containing the lock file
     * @param loaded loaded enum declaration
     * @throws AssertionError if verifier or lock-file validation fails
     * @throws SnapshotMismatchError if the current expectation mode reports a snapshot mismatch
     */
    private static void verifyAgainstLockFile(@NotNull final Repository repository,
                                              @NotNull final LoadedEnum loaded) {
        final CompiledClass compiled = loaded.compiled();
        final String simpleName = simpleName(compiled.binaryName());
        final Path file = lockFile(repository, compiled.module(), simpleName);
        final String header = "code enum " + compiled.binaryName() + " in " + compiled.module() + ", lock file "
                + repository.relative(file) + ": ";
        try {
            assertValidRaw(loaded.type(), file);
        } catch (final SnapshotMismatchError mismatch) {
            throw new SnapshotMismatchError(
                    header + summaryOf(mismatch), mismatch.expected(), mismatch.actual(), mismatch.location());
        } catch (final AssertionError failure) {
            throw new AssertionError(header + failure.getMessage(), failure);
        }
    }

    /**
     * Bridges a class discovered at run time to the verifier's intersection-bounded generic API.
     *
     * @param rawType class already verified as a diagnostic-code enum
     * @param lockFile absolute lock-file path
     * @throws AssertionError if declaration or lock-file validation fails
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void assertValidRaw(@NotNull final Class rawType, @NotNull final Path lockFile) {
        CodeSpaceVerifier.assertValid(rawType, lockFile);
    }

    /**
     * Returns only the first summary line of a snapshot mismatch message.
     *
     * @param mismatch snapshot mismatch to summarize
     * @return complete message when single-line, otherwise text before the first line feed
     */
    @NotNull
    private static String summaryOf(@NotNull final SnapshotMismatchError mismatch) {
        final String message = mismatch.getMessage();
        final int lineFeed = message.indexOf('\n');
        return lineFeed < 0 ? message : message.substring(0, lineFeed);
    }

    /**
     * Resolves the conventional lock-file path for one enum.
     *
     * <p>Every declaring module owns its lock file directly. {@link CodeSpaceVerifier} documents the same path
     * convention.
     *
     * @param repository repository containing the module
     * @param module declaring module artifact id
     * @param simpleName enum binary tail, including a nested marker when present
     * @return absolute conventional lock-file path
     * @throws NullPointerException if any argument is {@code null}
     */
    @NotNull
    static Path lockFile(@NotNull final Repository repository, @NotNull final String module,
                         @NotNull final String simpleName) {
        Objects.requireNonNull(repository, "repository");
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(simpleName, "simpleName");
        return repository.moduleDirectory(module)
                .resolve("src/test/resources/aether-codes/XINI/" + simpleName + ".codes");
    }

    /**
     * Builds explanation-placement facts from every loaded XINI code.
     *
     * @param loaded loaded enum declarations
     * @return immutable facts in discovery and enum-constant order
     */
    @NotNull
    private static List<CodeFact> codeFacts(@NotNull final List<LoadedEnum> loaded) {
        final List<CodeFact> facts = new ArrayList<>();
        for (final LoadedEnum declaration : loaded) {
            for (final DiagnosticCode code : declaration.codes()) {
                if (code.space() != XiniCodeSpace.SPACE) {
                    continue;
                }
                boolean explained;
                try {
                    explained = XiniCodeSpace.SPACE.explanation(code) != null;
                } catch (final RuntimeException exception) {
                    explained = false;
                }
                facts.add(new CodeFact(
                        declaration.compiled().module(),
                        declaration.type().getSimpleName() + "." + enumName(code),
                        code.id(),
                        ExplanationSource.resourcePath(code),
                        explained));
            }
        }
        return List.copyOf(facts);
    }

    /**
     * Finds missing, foreign, orphaned and misplaced explanation resources.
     *
     * @param repository repository to inspect
     * @param facts XINI-code declaration and class-path explanation facts
     * @return sorted immutable explanation findings
     * @throws NullPointerException if an argument or fact is {@code null}
     */
    @NotNull
    static List<String> explanationViolations(@NotNull final Repository repository,
                                              @NotNull final List<CodeFact> facts) {
        Objects.requireNonNull(repository, "repository");
        final List<CodeFact> copiedFacts = List.copyOf(Objects.requireNonNull(facts, "facts"));
        final Findings findings = Findings.create();
        final Map<String, CodeFact> byId = new LinkedHashMap<>();
        for (final CodeFact fact : copiedFacts) {
            byId.putIfAbsent(fact.id(), fact);
            final Path expected = repository.moduleDirectory(fact.module())
                    .resolve("src/main/resources")
                    .resolve(fact.resourcePath());
            if (fact.explained() && !Files.isRegularFile(expected)) {
                findings.add(repository.relative(expected), 0,
                        "missing; the explanation of " + fact.id() + " (" + fact.declaration()
                                + ") is found on the class path but ships from another location");
            }
        }
        for (final String module : CompiledClasses.scannedModules(repository)) {
            final Path root = repository.moduleDirectory(module)
                    .resolve("src/main/resources/META-INF/aether-nodes/explain");
            inspectExplanationFiles(repository, root, module, false, byId, findings);
        }
        final Path architectureRoot = repository.moduleDirectory("xini-architecture-tests")
                .resolve("src/test/resources/META-INF/aether-nodes/explain");
        inspectExplanationFiles(
                repository, architectureRoot, "xini-architecture-tests", true, byId, findings);
        return findings.list();
    }

    /**
     * Checks all explanation files below one module-specific root.
     *
     * @param repository repository used for deterministic walking and rendering
     * @param root directory directly above code-space directories
     * @param module module containing the files
     * @param architectureTestResources whether the files are in architecture-test resources
     * @param byId first declaration fact for each XINI id
     * @param findings destination for placement findings
     */
    private static void inspectExplanationFiles(@NotNull final Repository repository, @NotNull final Path root,
                                                @NotNull final String module,
                                                final boolean architectureTestResources,
                                                @NotNull final Map<String, CodeFact> byId,
                                                @NotNull final Findings findings) {
        for (final Path file : repository.walk(root, (final Path candidate) -> true)) {
            if (architectureTestResources) {
                findings.add(repository.relative(file), 0,
                        "explanations ship in the main resources of the declaring module");
                continue;
            }
            final String resource = slashRelative(root, file);
            final Matcher matcher = XINI_EXPLANATION.matcher(resource);
            if (!matcher.matches()) {
                findings.add(repository.relative(file), 0,
                        "published modules ship explanations of XINI codes only");
                continue;
            }
            final String id = matcher.group(1);
            final CodeFact fact = byId.get(id);
            if (fact == null) {
                findings.add(repository.relative(file), 0, "no code enum declares " + id);
            } else if (!fact.module().equals(module)) {
                findings.add(repository.relative(file), 0,
                        "declared by " + fact.declaration() + " in " + fact.module()
                                + "; explanations ship in the module that declares the code");
            }
        }
    }

    /**
     * Renders one path below another with forward slashes on every platform.
     *
     * @param root relative-path root
     * @param file file below the root
     * @return slash-separated relative path
     */
    @NotNull
    private static String slashRelative(@NotNull final Path root, @NotNull final Path file) {
        final List<String> elements = new ArrayList<>();
        for (final Path element : root.relativize(file)) {
            elements.add(element.toString());
        }
        return String.join("/", elements);
    }

    /**
     * Finds lock files that do not correspond to a discovered enum at the conventional owner path.
     *
     * @param repository repository to inspect
     * @param owners loaded enum module and simple-name pairs
     * @return sorted immutable lock-file findings
     * @throws NullPointerException if an argument or owner is {@code null}
     */
    @NotNull
    static List<String> lockFileViolations(@NotNull final Repository repository,
                                           @NotNull final List<LockOwner> owners) {
        Objects.requireNonNull(repository, "repository");
        final List<LockOwner> copiedOwners = List.copyOf(Objects.requireNonNull(owners, "owners"));
        final Set<Path> expected = new LinkedHashSet<>();
        for (final LockOwner owner : copiedOwners) {
            expected.add(lockFile(repository, owner.module(), owner.simpleName()).toAbsolutePath().normalize());
        }
        final Findings findings = Findings.create();
        for (final String module : repository.existingModules()) {
            final Path root = repository.moduleDirectory(module).resolve("src/test/resources/aether-codes");
            for (final Path file : repository.walk(root, (final Path candidate) -> true)) {
                if (!expected.contains(file.toAbsolutePath().normalize())) {
                    findings.add(repository.relative(file), 0,
                            "no discovered code enum owns this lock file; a lock file is named " + module
                                    + "/src/test/resources/aether-codes/XINI/<EnumSimpleName>.codes and stays as "
                                    + "long as its enum");
                }
            }
        }
        return findings.list();
    }

    /**
     * Returns the binary tail after the final package separator.
     *
     * @param binaryName fully qualified binary name
     * @return simple binary name, retaining nested markers
     */
    @NotNull
    private static String simpleName(@NotNull final String binaryName) {
        return binaryName.substring(binaryName.lastIndexOf('.') + 1);
    }

    /**
     * Supplies a non-XINI code space for the registry self-test.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum ForeignCode implements DiagnosticCode {

        /**
         * Foreign code used by the code-space validation fixture.
         */
        FOREIGN;

        /**
         * Space that intentionally differs from the XINI code space.
         */
        private static final CodeSpace SPACE = CodeSpace.numeric("TEST")
                .range(1, 1, "fixture")
                .build();

        /**
         * Returns the fixture code id.
         *
         * @return the id accepted by {@link #space()}
         */
        @NotNull
        @Override
        public String id() {
            return "TEST0001";
        }

        /**
         * Returns the fixture's foreign code space.
         *
         * @return code space distinct from XINI
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return SPACE;
        }

        /**
         * Returns the fixture severity.
         *
         * @return error severity
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            return Severity.ERROR;
        }

        /**
         * Returns the fixture summary.
         *
         * @return stable non-blank summary
         */
        @NotNull
        @Override
        public String summary() {
            return "foreign test code";
        }
    }

    /**
     * Carries a discovered class, its loaded type and immutable enum constants.
     *
     * @param compiled discovered class-file description
     * @param type loaded enum class
     * @param codes immutable diagnostic-code constants in declaration order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record LoadedEnum(@NotNull CompiledClass compiled, @NotNull Class<?> type,
                              @NotNull @Unmodifiable List<DiagnosticCode> codes) {

        /**
         * Rejects null components and copies the code list.
         *
         * @throws NullPointerException if a component or code is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        LoadedEnum {
            Objects.requireNonNull(compiled, "compiled");
            Objects.requireNonNull(type, "type");
            codes = List.copyOf(Objects.requireNonNull(codes, "codes"));
        }
    }

    /**
     * Carries memoized facts and loading problems for one live repository scan.
     *
     * @param repository scanned repository
     * @param discovered immutable class-file discoveries
     * @param loaded immutable successfully loaded enum facts
     * @param problems immutable sorted discovery and loading findings
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record LiveCodes(@NotNull Repository repository,
                             @NotNull @Unmodifiable List<CompiledClass> discovered,
                             @NotNull @Unmodifiable List<LoadedEnum> loaded,
                             @NotNull @Unmodifiable List<String> problems) {

        /**
         * Rejects null components and copies every list.
         *
         * @throws NullPointerException if a component or list element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        LiveCodes {
            Objects.requireNonNull(repository, "repository");
            discovered = List.copyOf(Objects.requireNonNull(discovered, "discovered"));
            loaded = List.copyOf(Objects.requireNonNull(loaded, "loaded"));
            problems = List.copyOf(Objects.requireNonNull(problems, "problems"));
        }
    }

    /**
     * Describes where one XINI code and its optional explanation belong.
     *
     * @param module module that declares the code enum
     * @param declaration enum simple name and constant name
     * @param id stable XINI code id
     * @param resourcePath conventional explanation resource path
     * @param explained whether class-path lookup found an explanation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record CodeFact(@NotNull String module, @NotNull String declaration, @NotNull String id,
                    @NotNull String resourcePath, boolean explained) {

        /**
         * Rejects null text components.
         *
         * @throws NullPointerException if a text component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        CodeFact {
            Objects.requireNonNull(module, "module");
            Objects.requireNonNull(declaration, "declaration");
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(resourcePath, "resourcePath");
        }
    }

    /**
     * Groups declared ids with the class-file location and module of their enum.
     *
     * @param relativePath repository-relative class-file path
     * @param module module that declares the enum
     * @param binaryName enum binary name
     * @param ids immutable code ids in declaration order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record DeclaredIds(@NotNull String relativePath, @NotNull String module, @NotNull String binaryName,
                       @NotNull @Unmodifiable List<String> ids) {

        /**
         * Rejects null components and copies the id list.
         *
         * @throws NullPointerException if a component or id is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        DeclaredIds {
            Objects.requireNonNull(relativePath, "relativePath");
            Objects.requireNonNull(module, "module");
            Objects.requireNonNull(binaryName, "binaryName");
            ids = List.copyOf(Objects.requireNonNull(ids, "ids"));
        }
    }

    /**
     * Identifies the conventional lock-file owner of one discovered enum.
     *
     * @param module module that declares the enum
     * @param simpleName enum binary tail used as the lock-file name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record LockOwner(@NotNull String module, @NotNull String simpleName) {

        /**
         * Rejects null components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        LockOwner {
            Objects.requireNonNull(module, "module");
            Objects.requireNonNull(simpleName, "simpleName");
        }
    }

    /**
     * Verifies registry helpers against isolated repository trees.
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
        @DisplayName("reports a discovered code enum without an allocation")
        void registrationReportsUnallocatedEnum() {
            final String binaryName = "de.splatgames.aether.xini.model.diagnostic.XiniOtherCodes";
            final String source = "xini-model/src/main/java/de/splatgames/aether/xini/model/diagnostic/"
                    + "XiniOtherCodes.java";
            final Repository repository = SyntheticRepository.in(this.directory.resolve("unallocated"))
                    .module("xini-model")
                    .file(source, "enum XiniOtherCodes { VALUE }\n")
                    .build();
            final CompiledClass declaration = compiled(repository, "xini-model", binaryName);

            assertThat(registrationViolations(repository, List.of(declaration))).containsExactly(
                    declaration.relativePath() + ": code enum " + binaryName
                            + " has no code allocation; add its sub-ranges to CodeAllocations");
        }

        @Test
        @DisplayName("reports a code enum compiled by a module other than its allocation")
        void registrationReportsWrongModule() {
            final String binaryName = "de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes";
            final String source = "xini-model/src/main/java/de/splatgames/aether/xini/syntax/diagnostic/"
                    + "XiniSyntaxCodes.java";
            final Repository repository = SyntheticRepository.in(this.directory.resolve("wrong-module"))
                    .module("xini-model")
                    .file(source, "enum XiniSyntaxCodes { VALUE }\n")
                    .build();
            final CompiledClass declaration = compiled(repository, "xini-model", binaryName);

            assertThat(registrationViolations(repository, List.of(declaration))).containsExactly(
                    declaration.relativePath() + ": code enum " + binaryName
                            + " is declared in xini-model but allocated to xini-syntax");
        }

        @Test
        @DisplayName("reports a discovered class whose source file is absent")
        void registrationReportsStaleClass() {
            final String binaryName = "de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes";
            final Repository repository = this.repository("stale", "xini-syntax");
            final CompiledClass declaration = compiled(repository, "xini-syntax", binaryName);

            assertThat(registrationViolations(repository, List.of(declaration))).containsExactly(
                    declaration.relativePath() + ": no source file declares " + binaryName
                            + "; the class is stale, rebuild with mvn clean");
        }

        @Test
        @DisplayName("reports an allocated source whose code-declaration enum was not compiled")
        void registrationReportsAllocatedButUncompiled() {
            final String source = "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/diagnostic/"
                    + "XiniSyntaxCodes.java";
            final Repository repository = SyntheticRepository.in(this.directory.resolve("uncompiled"))
                    .module("xini-syntax")
                    .file(source, "enum XiniSyntaxCodes { VALUE }\n")
                    .build();

            assertThat(registrationViolations(repository, List.of())).containsExactly(
                    source + ": de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes is allocated and its "
                            + "source exists, but xini-syntax/target/classes holds no enum implementing "
                            + "CodeDeclaration by that name");
        }

        @Test
        @DisplayName("ignores allocations whose modules are absent from the repository")
        void registrationIgnoresAllocationsOfAbsentModules() {
            final Repository repository = this.repository("absent", "xini-store");

            assertThat(registrationViolations(repository, List.of())).isEmpty();
        }

        @Test
        @DisplayName("ignores an inert allocation whose source file does not exist")
        void registrationIgnoresAllocationsWithoutSource() {
            final Repository repository = this.repository("without-source", "xini-model");

            assertThat(registrationViolations(repository, List.of())).isEmpty();
        }

        @Test
        @DisplayName("reports nested enums, foreign packages and malformed names")
        void placementReportsNestedForeignPackageAndName() {
            final Repository repository = this.repository("placement", "xini-model", "xini");
            final List<CompiledClass> declarations = List.of(
                    compiled(repository, "xini-model",
                            "de.splatgames.aether.xini.model.diagnostic.Outer$XiniInnerCodes"),
                    compiled(repository, "xini-model", "de.splatgames.aether.xini.model.path.XiniPathCodes"),
                    compiled(repository, "xini-model", "de.splatgames.aether.xini.model.diagnostic.PathCodes"),
                    compiled(repository, "xini", "de.splatgames.aether.xini.diagnostic.XiniAccessCodes"));

            assertThat(placementViolations(declarations)).containsExactly(
                    declarations.get(0).relativePath() + ": " + declarations.get(0).binaryName()
                            + " is nested; a code enum is a top-level type",
                    declarations.get(0).relativePath() + ": " + declarations.get(0).binaryName()
                            + ": the simple name of a code enum is Xini<Topic>Codes",
                    declarations.get(2).relativePath() + ": " + declarations.get(2).binaryName()
                            + ": the simple name of a code enum is Xini<Topic>Codes",
                    declarations.get(1).relativePath() + ": " + declarations.get(1).binaryName()
                            + " lives outside de.splatgames.aether.xini.model.diagnostic, the diagnostic package of "
                            + "xini-model");
        }

        @Test
        @DisplayName("reports a published enum that declares a foreign code space")
        void codeSpaceReportsForeignCode() {
            final CompiledClass compiled = new CompiledClass(
                    this.directory.resolve("XiniForeignCodes.class"),
                    "xini-syntax/target/classes/XiniForeignCodes.class",
                    "xini-syntax",
                    "de.splatgames.aether.xini.syntax.diagnostic.XiniForeignCodes");
            final LoadedEnum foreign = new LoadedEnum(compiled, ForeignCode.class, List.of(ForeignCode.FOREIGN));

            assertThat(xiniSpaceViolations(List.of(foreign))).containsExactly(
                    compiled.relativePath() + ": ForeignCode.FOREIGN declares TEST0001 in code space TEST; published "
                            + "modules declare XINI codes only");
        }

        @Test
        @DisplayName("reports a code outside its enum sub-ranges")
        void numbersReportCodeOutsideItsSubRange() {
            final DeclaredIds declaration = new DeclaredIds(
                    "xini-model/target/classes/de/splatgames/aether/xini/model/diagnostic/XiniPathCodes.class",
                    "xini-model", "de.splatgames.aether.xini.model.diagnostic.XiniPathCodes",
                    List.of("XINI1201", "XINI1207"));

            assertThat(numberViolations(List.of(declaration))).containsExactly(
                    declaration.relativePath() + ": XINI1207 of " + declaration.binaryName()
                            + " is outside its sub-ranges 1201-1206, 1214; a new code adds its number to the entry of "
                            + "its enum in CodeAllocations");
        }

        @Test
        @DisplayName("reports foreign and missing topic blocks but ignores malformed ids")
        void numbersReportForeignAndMissingBlocks() {
            final DeclaredIds syntax = new DeclaredIds(
                    "xini-syntax/target/classes/de/splatgames/aether/xini/syntax/diagnostic/XiniOtherCodes.class",
                    "xini-syntax", "de.splatgames.aether.xini.syntax.diagnostic.XiniOtherCodes",
                    List.of("XINI3001", "XINI0250", "AN0001", "XINI12"));
            final DeclaredIds format = new DeclaredIds(
                    "xini-format/target/classes/de/splatgames/aether/xini/format/diagnostic/XiniFormatCodes.class",
                    "xini-format", "de.splatgames.aether.xini.format.diagnostic.XiniFormatCodes",
                    List.of("XINI7150", "XINI7300"));

            assertThat(numberViolations(List.of(syntax, format))).containsExactly(
                    format.relativePath() + ": XINI7150 of " + format.binaryName()
                            + " is outside its sub-ranges 7000-7007; a new code adds its number to the entry of "
                            + "its enum in CodeAllocations",
                    format.relativePath() + ": XINI7150 of " + format.binaryName()
                            + " lies in the block 7100-7199, which xini-format does not raise",
                    format.relativePath() + ": XINI7300 of " + format.binaryName()
                            + " is outside its sub-ranges 7000-7007; a new code adds its number to the entry of "
                            + "its enum in CodeAllocations",
                    format.relativePath() + ": XINI7300 of " + format.binaryName()
                            + " lies in the block 7300-7999, which xini-format does not raise",
                    syntax.relativePath() + ": XINI0250 of " + syntax.binaryName() + " lies in no topic block",
                    syntax.relativePath() + ": XINI3001 of " + syntax.binaryName()
                            + " lies in the block 3000-3999, which xini-syntax does not raise");
        }

        @Test
        @DisplayName("resolves every lock file in the declaring module")
        void lockFileLivesInTheDeclaringModule() {
            final Repository repository = this.repository("lock-paths", "xini-syntax", "xini");

            assertThat(lockFile(repository, "xini-syntax", "XiniSyntaxCodes")).isEqualTo(
                    repository.root().resolve(
                            "xini-syntax/src/test/resources/aether-codes/XINI/XiniSyntaxCodes.codes"));
            assertThat(lockFile(repository, "xini", "XiniAccessCodes")).isEqualTo(
                    repository.root().resolve("xini/src/test/resources/aether-codes/XINI/XiniAccessCodes.codes"));
        }

        @Test
        @DisplayName("reports orphaned and misplaced lock files")
        void lockFilesReportOrphanAndMisplaced() {
            final Repository repository = SyntheticRepository.in(this.directory.resolve("lock-violations"))
                    .module("xini-syntax")
                    .module("xini-model")
                    .module("xini-architecture-tests")
                    .file("xini-syntax/src/test/resources/aether-codes/XINI/XiniSyntaxCodes.codes", "")
                    .file("xini-syntax/src/test/resources/aether-codes/AN/XiniSyntaxCodes.codes", "")
                    .file("xini-model/src/test/resources/aether-codes/XINI/XiniSyntaxCodes.codes", "")
                    .file("xini-architecture-tests/src/test/resources/aether-codes/XINI/XiniSyntaxCodes.codes", "")
                    .build();

            assertThat(lockFileViolations(
                    repository, List.of(new LockOwner("xini-syntax", "XiniSyntaxCodes"))))
                    .containsExactly(
                            "xini-architecture-tests/src/test/resources/aether-codes/XINI/XiniSyntaxCodes.codes: no "
                                    + "discovered code enum owns this lock file; a lock file is named "
                                    + "xini-architecture-tests/src/test/resources/aether-codes/XINI/"
                                    + "<EnumSimpleName>.codes and stays as long as its enum",
                            "xini-model/src/test/resources/aether-codes/XINI/XiniSyntaxCodes.codes: no discovered code "
                                    + "enum owns this lock file; a lock file is named "
                                    + "xini-model/src/test/resources/aether-codes/XINI/<EnumSimpleName>.codes and "
                                    + "stays as long as its enum",
                            "xini-syntax/src/test/resources/aether-codes/AN/XiniSyntaxCodes.codes: no discovered code "
                                    + "enum owns this lock file; a lock file is named "
                                    + "xini-syntax/src/test/resources/aether-codes/XINI/<EnumSimpleName>.codes and "
                                    + "stays as long as its enum");
        }

        @Test
        @DisplayName("reports misplaced, orphaned and foreign explanations")
        void explanationsReportMisplacedOrphanAndForeign() {
            final List<CodeFact> facts = List.of(
                    new CodeFact("xini-model", "XiniPathCodes.KEY_DEFINED_TWICE", "XINI1201",
                            "META-INF/aether-nodes/explain/XINI/XINI1201.md", true),
                    new CodeFact("xini-syntax", "XiniSyntaxCodes.EMPTY_KEY", "XINI0024",
                            "META-INF/aether-nodes/explain/XINI/XINI0024.md", false));
            final Repository repository = SyntheticRepository.in(this.directory.resolve("explanations"))
                    .module("xini-syntax")
                    .module("xini-model")
                    .module("xini-architecture-tests")
                    .file("xini-syntax/src/main/resources/META-INF/aether-nodes/explain/XINI/XINI1201.md", "x")
                    .file("xini-syntax/src/main/resources/META-INF/aether-nodes/explain/XINI/XINI0999.md", "x")
                    .file("xini-syntax/src/main/resources/META-INF/aether-nodes/explain/ZZ/ZZ0001.md", "x")
                    .file("xini-architecture-tests/src/test/resources/META-INF/aether-nodes/explain/XINI/"
                                    + "XINI0024.md", "x")
                    .build();

            assertThat(explanationViolations(repository, facts)).containsExactly(
                    "xini-architecture-tests/src/test/resources/META-INF/aether-nodes/explain/XINI/XINI0024.md: "
                            + "explanations ship in the main resources of the declaring module",
                    "xini-model/src/main/resources/META-INF/aether-nodes/explain/XINI/XINI1201.md: missing; the "
                            + "explanation of XINI1201 (XiniPathCodes.KEY_DEFINED_TWICE) is found on the class path "
                            + "but ships from another location",
                    "xini-syntax/src/main/resources/META-INF/aether-nodes/explain/XINI/XINI0999.md: no code enum "
                            + "declares XINI0999",
                    "xini-syntax/src/main/resources/META-INF/aether-nodes/explain/XINI/XINI1201.md: declared by "
                            + "XiniPathCodes.KEY_DEFINED_TWICE in xini-model; explanations ship in the module that "
                            + "declares the code",
                    "xini-syntax/src/main/resources/META-INF/aether-nodes/explain/ZZ/ZZ0001.md: published modules ship "
                            + "explanations of XINI codes only");

            final Repository correct = SyntheticRepository.in(this.directory.resolve("correct-explanations"))
                    .module("xini-syntax")
                    .module("xini-model")
                    .module("xini-architecture-tests")
                    .file("xini-model/src/main/resources/META-INF/aether-nodes/explain/XINI/XINI1201.md", "x")
                    .build();
            assertThat(explanationViolations(correct, facts)).isEmpty();
        }

        @Test
        @DisplayName("checker functions reject null inputs")
        void checkerFunctionsRejectNullInputs() {
            assertThatThrownBy(() -> registrationViolations(null, List.of()))
                    .isInstanceOf(NullPointerException.class).hasMessage("repository");
            assertThatThrownBy(() -> placementViolations(null))
                    .isInstanceOf(NullPointerException.class).hasMessage("discovered");
            assertThatThrownBy(() -> numberViolations(null))
                    .isInstanceOf(NullPointerException.class).hasMessage("declared");
            assertThatThrownBy(() -> lockFile(null, "xini-syntax", "XiniSyntaxCodes"))
                    .isInstanceOf(NullPointerException.class).hasMessage("repository");
            assertThatThrownBy(() -> lockFileViolations(null, List.of()))
                    .isInstanceOf(NullPointerException.class).hasMessage("repository");
            assertThatThrownBy(() -> explanationViolations(null, List.of()))
                    .isInstanceOf(NullPointerException.class).hasMessage("repository");
        }

        /**
         * Builds a synthetic repository with the supplied known modules.
         *
         * @param name test directory name
         * @param modules module artifact ids
         * @return synthetic repository
         */
        @NotNull
        private Repository repository(@NotNull final String name, @NotNull final String... modules) {
            final SyntheticRepository.Builder builder = SyntheticRepository.in(this.directory.resolve(name));
            for (final String module : modules) {
                assertThat(builder.module(module)).isSameAs(builder);
            }
            return builder.build();
        }

        /**
         * Creates one synthetic compiled-class description at its conventional output path.
         *
         * @param repository repository containing the module
         * @param module declaring module artifact id
         * @param binaryName class binary name
         * @return compiled-class description without writing a class file
         */
        @NotNull
        private static CompiledClass compiled(@NotNull final Repository repository, @NotNull final String module,
                                              @NotNull final String binaryName) {
            final Path path = CompiledClasses.outputDirectory(repository, module)
                    .resolve(binaryName.replace('.', '/') + ".class");
            return new CompiledClass(path, repository.relative(path), module, binaryName);
        }
    }
}
