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

import de.splatgames.aether.xini.architecture.support.Findings;
import de.splatgames.aether.xini.architecture.support.ListingFile;
import de.splatgames.aether.xini.architecture.support.ListingFile.Entry;
import de.splatgames.aether.xini.architecture.support.Repository;
import de.splatgames.aether.xini.architecture.support.SyntheticRepository;
import de.splatgames.aether.xini.runtime.builtin.BuiltinBody;
import de.splatgames.aether.xini.runtime.builtin.BuiltinCode;
import de.splatgames.aether.xini.runtime.builtin.BuiltinCost;
import de.splatgames.aether.xini.runtime.builtin.BuiltinFunction;
import de.splatgames.aether.xini.runtime.builtin.BuiltinTable;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that every built-in the checker types is implemented or listed as pending, and that nothing else is.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BuiltinCompletenessTest {

    /**
     * List of the built-ins without an implementation.
     */
    private static final String PENDING =
            "xini-architecture-tests/src/test/resources/closed-world/pending-builtins.txt";

    @Test
    @DisplayName("every signature is implemented or pending, and every implementation has a signature")
    void signaturesEqualImplementations() {
        assertThat(findings(Repository.current(), signatureIds(), implementedIds())).isEmpty();
    }

    @Test
    @DisplayName("the run time accepts the id of every signature as a function name")
    void idsAreFunctionNames() {
        assertThat(signatureIds()).contains("List.push", "prelude.min", "integer.checked_add");
        final BuiltinCost cost = new BuiltinCost(BuiltinCost.Steps.CONSTANT, BuiltinCost.Allocation.NONE);
        final BuiltinBody body = (call, price) -> new BuiltinCode.OfLong((frame, context) -> 0L);
        assertThat(signatureIds().stream().map(id -> new BuiltinFunction(id, cost, body).name()).toList())
                .isEqualTo(signatureIds());
    }

    /**
     * Returns the ids a call can reach; constants are values and have no implementation.
     *
     * @return the ids in table order
     */
    @NotNull
    private static List<String> signatureIds() {
        return BuiltinSignatures.standard().all().stream()
                .filter(signature -> signature.form() != BuiltinSignature.Form.CONSTANT)
                .map(BuiltinSignature::id).toList();
    }

    /**
     * Returns the names the run time implements.
     *
     * @return the names in table order
     */
    @NotNull
    private static List<String> implementedIds() {
        return BuiltinTable.standard().functions().stream().map(BuiltinFunction::name).toList();
    }

    /**
     * Compares signatures, implementations and the pending list.
     *
     * @param repository repository with the pending list
     * @param signatures ids of the callable signatures
     * @param implemented names of the implemented functions
     * @return sorted findings
     */
    @NotNull
    private static List<String> findings(@NotNull final Repository repository,
                                         @NotNull final List<String> signatures,
                                         @NotNull final List<String> implemented) {
        final Findings findings = Findings.create();
        final ListingFile listing = ListingFile.read(repository, PENDING);
        if (listing == null) {
            findings.add(PENDING, 0, "the list of pending built-ins is missing");
            return findings.list();
        }
        final Set<String> pending = new HashSet<>();
        String previous = "";
        for (final Entry entry : listing.entries()) {
            final String id = entry.text();
            if (id.compareTo(previous) <= 0) {
                findings.add(PENDING, entry.line(), id + " is out of order or listed twice");
            }
            if (!signatures.contains(id)) {
                findings.add(PENDING, entry.line(), id + " has no signature");
            }
            if (implemented.contains(id)) {
                findings.add(PENDING, entry.line(), id + " is implemented; remove it from the list");
            }
            pending.add(id);
            previous = id;
        }
        for (final String id : signatures) {
            if (!pending.contains(id) && !implemented.contains(id)) {
                findings.add(PENDING, 0, id + " has a signature, but is neither implemented nor pending");
            }
        }
        for (final String name : implemented) {
            if (!signatures.contains(name)) {
                findings.add(PENDING, 0, name + " is implemented without a signature");
            }
        }
        return findings.list();
    }

    /**
     * Verifies each finding on a synthetic pending list.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class CheckerItself {

        /**
         * Directory of the synthetic repository.
         */
        @TempDir
        @NotNull
        Path directory;

        @Test
        @DisplayName("accepts a list that names exactly the rest")
        void acceptsCompleteList() {
            assertThat(findings(this.repository("# rest\nB.b\nC.c\n"), List.of("A.a", "B.b", "C.c"), List.of("A.a")))
                    .isEmpty();
        }

        @Test
        @DisplayName("reports every direction of a difference")
        void reportsDifferences() {
            assertThat(findings(this.repository("A.a\n"), List.of("A.a", "B.b"), List.of()))
                    .containsExactly(PENDING + ": B.b has a signature, but is neither implemented nor pending");
            assertThat(findings(this.repository("A.a\n"), List.of("A.a"), List.of("A.a")))
                    .containsExactly(PENDING + ":1: A.a is implemented; remove it from the list");
            assertThat(findings(this.repository("A.a\n"), List.of(), List.of()))
                    .containsExactly(PENDING + ":1: A.a has no signature");
            assertThat(findings(this.repository("A.a\n"), List.of("A.a"), List.of("X.x")))
                    .containsExactly(PENDING + ": X.x is implemented without a signature");
            assertThat(findings(this.repository("B.b\nA.a\n"), List.of("A.a", "B.b"), List.of()))
                    .containsExactly(PENDING + ":2: A.a is out of order or listed twice");
        }

        @Test
        @DisplayName("reports a missing list")
        void reportsMissingList() {
            assertThat(findings(SyntheticRepository.in(this.directory).module("xini-runtime").build(), List.of(),
                    List.of())).containsExactly(PENDING + ": the list of pending built-ins is missing");
        }

        /**
         * Builds a repository with a pending list.
         *
         * @param text text of the list
         * @return the repository
         */
        @NotNull
        private Repository repository(@NotNull final String text) {
            return SyntheticRepository.in(this.directory).module("xini-runtime").file(PENDING, text).build();
        }
    }
}
