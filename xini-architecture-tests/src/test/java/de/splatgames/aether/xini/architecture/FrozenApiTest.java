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
import de.splatgames.aether.xini.architecture.support.Repository;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins stable sealed hierarchies and classifies every stable non-diagnostic enum.
 *
 * <p>A pinned hierarchy is frozen, except one whose JavaDoc announces that later minor releases may add permitted
 * subtypes. Such a type may gain subtypes, and keeps the pinned ones in their order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FrozenApiTest {

    /**
     * Syntax of one sealed-hierarchy pin.
     */
    private static final Pattern SEALED_LINE = Pattern.compile("^([A-Za-z_$][A-Za-z0-9_$.]*) = (.+)$");

    /**
     * Syntax of a frozen enum pin.
     */
    private static final Pattern FROZEN_ENUM_LINE =
            Pattern.compile("^frozen ([A-Za-z_$][A-Za-z0-9_$.]*) = (.+)$");

    /**
     * Syntax of an open enum classification.
     */
    private static final Pattern OPEN_ENUM_LINE = Pattern.compile("^open ([A-Za-z_$][A-Za-z0-9_$.]*)$");

    /**
     * Repository-relative sealed pin file.
     */
    private static final String SEALED_RESOURCE =
            "xini-architecture-tests/src/test/resources/api/sealed-types.txt";

    /**
     * Repository-relative enum classification file.
     */
    private static final String ENUM_RESOURCE =
            "xini-architecture-tests/src/test/resources/api/enums.txt";

    /**
     * Sealed types whose JavaDoc announces further permitted subtypes.
     */
    private static final Set<String> GROWABLE_SEALED_TYPES =
            Set.of("de.splatgames.aether.xini.model.value.XiniValue");

    @Test
    @DisplayName("every stable sealed type pins its permitted set in declaration order")
    void everyStableSealedTypePinsItsPermittedSet() {
        final Repository repository = Repository.current();
        final ApiSurface surface = ApiSurface.scan(repository);

        assertThat(sealedViolations(surface.sealedTypes(), readLines(repository, SEALED_RESOURCE)))
                .as("stable sealed API pins; rebuild with mvn clean if a removed class is reported")
                .isEmpty();
    }

    @Test
    @DisplayName("every stable non-diagnostic enum is classified as frozen or open")
    void everyStableEnumIsClassified() {
        final Repository repository = Repository.current();
        final ApiSurface surface = ApiSurface.scan(repository);

        assertThat(enumViolations(surface.enums(), readLines(repository, ENUM_RESOURCE)))
                .as("stable enum classifications; rebuild with mvn clean if a removed class is reported")
                .isEmpty();
    }

    @Test
    @DisplayName("pin files contain the expected non-trivial release surface")
    void pinsAreNotEmpty() {
        final Repository repository = Repository.current();
        final ParsedSealed sealed = parseSealed(readLines(repository, SEALED_RESOURCE));
        final ParsedEnums enums = parseEnums(readLines(repository, ENUM_RESOURCE));
        final long frozenCount = enums.entries().values().stream().filter(EnumPin::frozen).count();

        assertThat(sealed.entries()).isNotEmpty();
        assertThat(frozenCount).isPositive();
    }

    /**
     * Compares stable sealed declarations with resource lines.
     *
     * @param types scanned sealed declarations
     * @param lines pin-file lines
     * @return sorted immutable findings
     * @throws NullPointerException if either argument or one entry is {@code null}
     */
    @NotNull
    static List<String> sealedViolations(@NotNull final List<ApiSurface.SealedType> types,
                                         @NotNull final List<String> lines) {
        final List<ApiSurface.SealedType> copiedTypes = List.copyOf(Objects.requireNonNull(types, "types"));
        final ParsedSealed parsed = parseSealed(lines);
        final List<String> findings = new ArrayList<>(parsed.findings());
        final Map<String, ApiSurface.SealedType> stable = new LinkedHashMap<>();
        for (final ApiSurface.SealedType type : copiedTypes) {
            if (type.stability() == ApiSurface.Stability.STABLE) {
                stable.put(type.binaryName(), type);
            }
        }
        for (final ApiSurface.SealedType type : stable.values()) {
            final List<String> pin = parsed.entries().get(type.binaryName());
            final String required = type.binaryName() + " = " + String.join(", ", type.permitted());
            if (pin == null) {
                findings.add(type.binaryName() + " is a stable sealed type without a pin; add `" + required
                        + "` to " + SEALED_RESOURCE + " at its sorted position");
            } else if (!keepsPin(type, pin)) {
                findings.add(type.binaryName() + " permits " + type.permitted() + " but the pin says " + pin
                        + "; adding, removing or reordering a permitted subtype breaks exhaustive switches; replace "
                        + "its line in " + SEALED_RESOURCE + " with `" + required + "`");
            }
        }
        for (final String binaryName : parsed.entries().keySet()) {
            if (!stable.containsKey(binaryName)) {
                findings.add(binaryName + " is pinned but is not a stable sealed type; delete its line from "
                        + SEALED_RESOURCE);
            }
        }
        findings.sort(String::compareTo);
        return List.copyOf(findings);
    }

    /**
     * Reports whether a permitted set still honors its pin.
     *
     * @param type scanned sealed declaration
     * @param pin pinned permitted names
     * @return whether the set equals the pin, or a growable type only gained names
     */
    private static boolean keepsPin(@NotNull final ApiSurface.SealedType type, @NotNull final List<String> pin) {
        if (!GROWABLE_SEALED_TYPES.contains(type.binaryName())) {
            return type.permitted().equals(pin);
        }
        return type.permitted().stream().filter(pin::contains).toList().equals(pin);
    }

    /**
     * Compares stable non-diagnostic enum declarations with frozen/open resource lines.
     *
     * @param types scanned enum declarations
     * @param lines classification-file lines
     * @return sorted immutable findings
     * @throws NullPointerException if either argument or one entry is {@code null}
     */
    @NotNull
    static List<String> enumViolations(@NotNull final List<ApiSurface.EnumType> types,
                                       @NotNull final List<String> lines) {
        final List<ApiSurface.EnumType> copiedTypes = List.copyOf(Objects.requireNonNull(types, "types"));
        final ParsedEnums parsed = parseEnums(lines);
        final List<String> findings = new ArrayList<>(parsed.findings());
        final Map<String, ApiSurface.EnumType> stableEnums = new LinkedHashMap<>();
        for (final ApiSurface.EnumType type : copiedTypes) {
            if (!type.diagnosticCode() && type.stability() == ApiSurface.Stability.STABLE) {
                stableEnums.put(type.binaryName(), type);
            }
        }
        for (final ApiSurface.EnumType type : stableEnums.values()) {
            final EnumPin pin = parsed.entries().get(type.binaryName());
            if (pin == null) {
                final String required = "frozen " + type.binaryName() + " = "
                        + String.join(", ", type.constants());
                findings.add(type.binaryName() + " is a stable enum without a frozen/open classification; add `"
                        + required + "` to " + ENUM_RESOURCE + " at its sorted position");
            } else if (pin.frozen() && !type.constants().equals(pin.constants())) {
                final String required = "frozen " + type.binaryName() + " = "
                        + String.join(", ", type.constants());
                findings.add(type.binaryName() + " constants are " + type.constants() + " but the frozen pin says "
                        + pin.constants() + "; replace its line in " + ENUM_RESOURCE + " with `" + required + "`");
            }
        }
        for (final String binaryName : parsed.entries().keySet()) {
            if (!stableEnums.containsKey(binaryName)) {
                findings.add(binaryName + " is classified but is not a stable non-diagnostic enum; "
                        + "delete its line from " + ENUM_RESOURCE);
            }
        }
        findings.sort(String::compareTo);
        return List.copyOf(findings);
    }

    /**
     * Reads a UTF-8 architecture resource from the repository.
     *
     * @param repository repository root
     * @param relativePath repository-relative path
     * @return immutable lines in file order
     * @throws UncheckedIOException if the resource cannot be read
     */
    @NotNull
    private static List<String> readLines(@NotNull final Repository repository,
                                          @NotNull final String relativePath) {
        final Path path = repository.root().resolve(relativePath);
        try {
            return List.copyOf(Files.readAllLines(path, StandardCharsets.UTF_8));
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + relativePath, exception);
        }
    }

    /**
     * Parses and validates sealed pin syntax, uniqueness and ordering.
     *
     * @param lines raw resource lines
     * @return parsed entries and syntax findings
     */
    @NotNull
    private static ParsedSealed parseSealed(@NotNull final List<String> lines) {
        final List<String> copiedLines = List.copyOf(Objects.requireNonNull(lines, "lines"));
        final Map<String, List<String>> entries = new LinkedHashMap<>();
        final List<String> findings = new ArrayList<>();
        String previous = null;
        for (int index = 0; index < copiedLines.size(); index++) {
            final String line = copiedLines.get(index).strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            final Matcher matcher = SEALED_LINE.matcher(line);
            if (!matcher.matches()) {
                findings.add(SEALED_RESOURCE + ":" + (index + 1) + ": malformed line `" + line
                        + "`; replace or delete this line");
                continue;
            }
            final String name = matcher.group(1);
            final List<String> permitted = splitNames(matcher.group(2));
            if (permitted.isEmpty()) {
                findings.add(SEALED_RESOURCE + ":" + (index + 1)
                        + ": permitted list is empty; add one or more permitted type names after ` = `");
                continue;
            }
            if (entries.putIfAbsent(name, permitted) != null) {
                findings.add(SEALED_RESOURCE + ":" + (index + 1) + ": duplicate pin for " + name
                        + "; delete this duplicate line");
            }
            if (previous != null && previous.compareTo(name) >= 0) {
                findings.add(SEALED_RESOURCE + ":" + (index + 1)
                        + ": entries are not strictly sorted; move this line to its sorted position");
            }
            previous = name;
        }
        return new ParsedSealed(entries, findings);
    }

    /**
     * Parses and validates enum classification syntax, uniqueness and ordering.
     *
     * @param lines raw resource lines
     * @return parsed entries and syntax findings
     */
    @NotNull
    private static ParsedEnums parseEnums(@NotNull final List<String> lines) {
        final List<String> copiedLines = List.copyOf(Objects.requireNonNull(lines, "lines"));
        final Map<String, EnumPin> entries = new LinkedHashMap<>();
        final List<String> findings = new ArrayList<>();
        String previous = null;
        for (int index = 0; index < copiedLines.size(); index++) {
            final String line = copiedLines.get(index).strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            final Matcher frozen = FROZEN_ENUM_LINE.matcher(line);
            final Matcher open = OPEN_ENUM_LINE.matcher(line);
            final String name;
            final EnumPin pin;
            if (frozen.matches()) {
                name = frozen.group(1);
                final List<String> constants = splitNames(frozen.group(2));
                if (constants.isEmpty()) {
                    findings.add(ENUM_RESOURCE + ":" + (index + 1)
                            + ": frozen constant list is empty; add one or more constant names after ` = `");
                    continue;
                }
                pin = new EnumPin(true, constants);
            } else if (open.matches()) {
                name = open.group(1);
                pin = new EnumPin(false, List.of());
            } else {
                findings.add(ENUM_RESOURCE + ":" + (index + 1) + ": malformed line `" + line
                        + "`; replace or delete this line");
                continue;
            }
            if (entries.putIfAbsent(name, pin) != null) {
                findings.add(ENUM_RESOURCE + ":" + (index + 1) + ": duplicate classification for " + name
                        + "; delete this duplicate line");
            }
            if (previous != null && previous.compareTo(name) >= 0) {
                findings.add(ENUM_RESOURCE + ":" + (index + 1)
                        + ": entries are not strictly sorted; move this line to its sorted position");
            }
            previous = name;
        }
        return new ParsedEnums(entries, findings);
    }

    /**
     * Splits a comma-space name sequence and rejects blank components.
     *
     * @param text name sequence
     * @return immutable names, or an empty list for malformed syntax
     */
    @NotNull
    private static List<String> splitNames(@NotNull final String text) {
        final String[] parts = text.split(", ", -1);
        final List<String> names = new ArrayList<>();
        for (final String part : parts) {
            if (part.isBlank() || !part.matches("[A-Za-z_$][A-Za-z0-9_$.]*")) {
                return List.of();
            }
            names.add(part);
        }
        return List.copyOf(names);
    }

    /**
     * Verifies the comparison logic without using live class files.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class CheckerItself {

        @Test
        @DisplayName("reports added, removed and reordered permitted subtypes")
        void reportsPermittedSetChanges() {
            final ApiSurface.SealedType type = sealed("p.S", "S$A", "S$B");

            assertThat(sealedViolations(List.of(type), List.of("p.S = S$A, S$B, S$C")))
                    .singleElement().asString().contains("permits [S$A, S$B]");
            assertThat(sealedViolations(List.of(type), List.of("p.S = S$A")))
                    .singleElement().asString().contains("pin says [S$A]");
            assertThat(sealedViolations(List.of(type), List.of("p.S = S$B, S$A")))
                    .singleElement().asString().contains("pin says [S$B, S$A]");
        }

        @Test
        @DisplayName("allows a sealed type that announces growth to gain subtypes, and nothing else")
        void allowsAdditionsToAGrowableSealedType() {
            final String name = "de.splatgames.aether.xini.model.value.XiniValue";
            final List<String> pin = List.of(name + " = XiniValue$A, XiniValue$B");

            assertThat(sealedViolations(List.of(sealed(name, "XiniValue$A", "XiniValue$New", "XiniValue$B")), pin))
                    .isEmpty();
            assertThat(sealedViolations(List.of(sealed(name, "XiniValue$A")), pin)).hasSize(1);
            assertThat(sealedViolations(List.of(sealed(name, "XiniValue$B", "XiniValue$A")), pin)).hasSize(1);
        }

        @Test
        @DisplayName("reports unpinned stable and pinned experimental sealed types")
        void reportsWrongSealedCoverage() {
            final ApiSurface.SealedType stable = sealed("p.Stable", "Stable$A");
            final ApiSurface.SealedType experimental = new ApiSurface.SealedType(
                    "xini-syntax", "p.Experimental", List.of("Experimental$A"),
                    ApiSurface.Stability.EXPERIMENTAL);

            assertThat(sealedViolations(List.of(stable), List.of()))
                    .containsExactly("p.Stable is a stable sealed type without a pin; add `p.Stable = Stable$A` to "
                            + SEALED_RESOURCE + " at its sorted position");
            assertThat(sealedViolations(List.of(experimental), List.of("p.Experimental = Experimental$A")))
                    .containsExactly("p.Experimental is pinned but is not a stable sealed type; delete its line from "
                            + SEALED_RESOURCE);
        }

        @Test
        @DisplayName("reports unclassified enums and changed frozen constants")
        void reportsEnumCoverageAndConstants() {
            final ApiSurface.EnumType type = enumeration("p.Mode", "A", "B");

            assertThat(enumViolations(List.of(type), List.of()))
                    .containsExactly("p.Mode is a stable enum without a frozen/open classification; add `frozen "
                            + "p.Mode = A, B` to " + ENUM_RESOURCE + " at its sorted position");
            assertThat(enumViolations(List.of(type), List.of("frozen p.Mode = A, C")))
                    .containsExactly("p.Mode constants are [A, B] but the frozen pin says [A, C]; replace its line "
                            + "in " + ENUM_RESOURCE + " with `frozen p.Mode = A, B`");
            assertThat(enumViolations(List.of(type), List.of("frozen p.Mode = B, A")))
                    .singleElement().asString().contains("pin says [B, A]");
        }

        @Test
        @DisplayName("accepts changed constants of an open enum")
        void acceptsOpenEnumChanges() {
            assertThat(enumViolations(List.of(enumeration("p.Mode", "A", "B", "C")),
                    List.of("open p.Mode"))).isEmpty();
        }

        @Test
        @DisplayName("ignores experimental enums without classifications")
        void ignoresExperimentalEnums() {
            final ApiSurface.EnumType experimental = new ApiSurface.EnumType(
                    "xini-syntax", "p.Mode", List.of("A"), false, ApiSurface.Stability.EXPERIMENTAL);

            assertThat(enumViolations(List.of(experimental), List.of())).isEmpty();
        }

        @Test
        @DisplayName("reports a classified experimental enum")
        void reportsClassifiedExperimentalEnum() {
            final ApiSurface.EnumType experimental = new ApiSurface.EnumType(
                    "xini-syntax", "p.Mode", List.of("A"), false, ApiSurface.Stability.EXPERIMENTAL);

            assertThat(enumViolations(List.of(experimental), List.of("frozen p.Mode = A")))
                    .containsExactly("p.Mode is classified but is not a stable non-diagnostic enum; delete its line "
                            + "from " + ENUM_RESOURCE);
        }

        @Test
        @DisplayName("rejects duplicate and malformed resource lines")
        void rejectsBadResourceLines() {
            final ApiSurface.SealedType type = sealed("p.S", "S$A");

            assertThat(sealedViolations(List.of(type), List.of("p.S = S$A", "p.S = S$A")))
                    .contains(SEALED_RESOURCE + ":2: duplicate pin for p.S; delete this duplicate line");
            assertThat(sealedViolations(List.of(type), List.of("not a pin")))
                    .contains(SEALED_RESOURCE + ":1: malformed line `not a pin`; replace or delete this line");
            assertThat(enumViolations(List.of(enumeration("p.Mode", "A")), List.of("closed p.Mode")))
                    .contains(ENUM_RESOURCE + ":1: malformed line `closed p.Mode`; replace or delete this line");
        }

        @Test
        @DisplayName("rejects unsorted, empty and duplicate hand-written pin entries")
        void rejectsUnsortedEmptyAndDuplicateHandWrittenPins() {
            final ApiSurface.SealedType sealed = sealed("p.S", "S$A");
            final ApiSurface.EnumType enumeration = enumeration("p.Mode", "A");

            assertThat(sealedViolations(List.of(sealed), List.of("p.Z = Z$A", "p.A = A", "p.Empty = ,")))
                    .contains(
                            SEALED_RESOURCE + ":2: entries are not strictly sorted; "
                                    + "move this line to its sorted position",
                            SEALED_RESOURCE + ":3: permitted list is empty; "
                                    + "add one or more permitted type names after ` = `",
                            "p.Z is pinned but is not a stable sealed type; delete its line from " + SEALED_RESOURCE);
            assertThat(enumViolations(List.of(enumeration), List.of(
                    "frozen p.Z = Z", "frozen p.A = A", "frozen p.Empty = ,", "frozen p.Z = Z")))
                    .contains(
                            ENUM_RESOURCE + ":2: entries are not strictly sorted; "
                                    + "move this line to its sorted position",
                            ENUM_RESOURCE + ":3: frozen constant list is empty; "
                                    + "add one or more constant names after ` = `",
                            ENUM_RESOURCE + ":4: duplicate classification for p.Z; delete this duplicate line");
        }

        @Test
        @DisplayName("ignores stable diagnostic enums and rejects their classifications")
        void ignoresStableDiagnosticEnumsAndRejectsTheirClassifications() {
            final ApiSurface.EnumType diagnostic = new ApiSurface.EnumType(
                    "xini-syntax", "p.Code", List.of("A"), true, ApiSurface.Stability.STABLE);

            assertThat(enumViolations(List.of(diagnostic), List.of())).isEmpty();
            assertThat(enumViolations(List.of(diagnostic), List.of("frozen p.Code = A")))
                    .containsExactly("p.Code is classified but is not a stable non-diagnostic enum; delete its line "
                            + "from " + ENUM_RESOURCE);
        }

        /**
         * Creates a stable synthetic sealed declaration.
         *
         * @param name binary class name
         * @param permitted permitted relative names
         * @return sealed declaration
         */
        @NotNull
        private ApiSurface.SealedType sealed(@NotNull final String name,
                                             @NotNull final String... permitted) {
            return new ApiSurface.SealedType("xini-syntax", name, List.of(permitted),
                    ApiSurface.Stability.STABLE);
        }

        /**
         * Creates a stable synthetic enum declaration.
         *
         * @param name binary class name
         * @param constants constants in declaration order
         * @return enum declaration
         */
        @NotNull
        private ApiSurface.EnumType enumeration(@NotNull final String name,
                                                @NotNull final String... constants) {
            return new ApiSurface.EnumType("xini-syntax", name, List.of(constants), false,
                    ApiSurface.Stability.STABLE);
        }
    }

    /**
     * Carries parsed sealed pins and their file-format findings.
     *
     * @param entries pins by binary name
     * @param findings syntax, duplicate and ordering findings
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ParsedSealed(@NotNull Map<String, List<String>> entries,
                                @NotNull List<String> findings) {

        /**
         * Copies parsed values for deterministic comparison.
         */
        private ParsedSealed {
            entries = Map.copyOf(entries);
            findings = List.copyOf(findings);
        }
    }

    /**
     * Carries parsed enum classifications and their file-format findings.
     *
     * @param entries classifications by binary name
     * @param findings syntax, duplicate and ordering findings
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ParsedEnums(@NotNull Map<String, EnumPin> entries,
                               @NotNull List<String> findings) {

        /**
         * Copies parsed values for deterministic comparison.
         */
        private ParsedEnums {
            entries = Map.copyOf(entries);
            findings = List.copyOf(findings);
        }
    }

    /**
     * Describes one frozen or open enum classification.
     *
     * @param frozen whether constants are pinned
     * @param constants pinned constants, empty for open enums
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record EnumPin(boolean frozen, @NotNull List<String> constants) {

        /**
         * Copies the constant list.
         */
        private EnumPin {
            constants = List.copyOf(constants);
        }
    }
}
