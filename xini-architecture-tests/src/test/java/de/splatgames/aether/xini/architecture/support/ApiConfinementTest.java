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

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies parse-only API confinement findings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ApiConfinementTest {

    /**
     * Test-owned synthetic repository directory.
     */
    @TempDir
    @NotNull
    Path directory;

    @Test
    @DisplayName("forbidden imports and simple names are reported at their own trees")
    void reportsPackagesAndNames() {
        final List<String> findings = findings("""
                package de.splatgames.aether.xini.syntax;
                import java.io.File;
                public class A { void f() { Thread.currentThread(); } }
                """, Set.of("java.io"), Set.of("Thread"));

        assertThat(findings).containsExactly(
                path() + ":2: S may not reference java.io",
                path() + ":3: S may not name Thread");
    }

    @Test
    @DisplayName("a fully qualified forbidden name yields one finding")
    void reportsQualifiedNameOnce() {
        final List<String> findings = findings("""
                package de.splatgames.aether.xini.syntax;
                public class A { void f() { java.lang.Thread.onSpinWait(); } }
                """, Set.of(), Set.of("Thread"));

        assertThat(findings).containsExactly(path() + ":2: S may not name Thread");
    }

    @Test
    @DisplayName("an imported nested type is reported at the import and not its uses")
    void reportsImportedNameOnce() {
        final List<String> findings = findings("""
                package de.splatgames.aether.xini.syntax;
                import java.lang.Thread.State;
                public class A { State state; }
                """, Set.of(), Set.of("Thread"));

        assertThat(findings).containsExactly(path() + ":2: S may not name Thread");
    }

    @Test
    @DisplayName("similar identifiers and unrelated packages remain available")
    void ignoresSimilarNames() {
        final List<String> findings = findings("""
                package de.splatgames.aether.xini.syntax;
                import java.nio.charset.StandardCharsets;
                public class A { ThreadLocal<String> local; RuntimeException failure; }
                """, Set.of("java.io"), Set.of("Thread", "Runtime"));

        assertThat(findings).isEmpty();
    }

    @Test
    @DisplayName("empty rule sets yield no finding")
    void acceptsEmptyRules() {
        assertThat(findings("""
                package de.splatgames.aether.xini.syntax;
                import java.io.File;
                public class A { Thread value; }
                """, Set.of(), Set.of())).isEmpty();
    }

    @Test
    @DisplayName("every parameter is required")
    void rejectsNullParameters() {
        final ParsedSource[] source = new ParsedSource[1];
        final Repository repository = repository("package de.splatgames.aether.xini.syntax; public class A { }\n");
        JavaSources.forEach(repository, file -> true, parsed -> source[0] = parsed);
        final Findings findings = Findings.create();

        assertThatThrownBy(() -> ApiConfinement.check(null, Set.of(), Set.of(), "S", findings))
                .isInstanceOf(NullPointerException.class).hasMessage("source");
        assertThatThrownBy(() -> ApiConfinement.check(source[0], null, Set.of(), "S", findings))
                .isInstanceOf(NullPointerException.class).hasMessage("packages");
        assertThatThrownBy(() -> ApiConfinement.check(source[0], Set.of(), null, "S", findings))
                .isInstanceOf(NullPointerException.class).hasMessage("names");
        assertThatThrownBy(() -> ApiConfinement.check(source[0], Set.of(), Set.of(), null, findings))
                .isInstanceOf(NullPointerException.class).hasMessage("subject");
        assertThatThrownBy(() -> ApiConfinement.check(source[0], Set.of(), Set.of(), "S", null))
                .isInstanceOf(NullPointerException.class).hasMessage("findings");
    }

    /**
     * Runs the checker while the parser trees remain callback-valid.
     *
     * @param source fixture source
     * @param packages forbidden package prefixes
     * @param names forbidden simple names
     * @return rendered findings
     */
    @NotNull
    private List<String> findings(@NotNull final String source, @NotNull final Set<String> packages,
                                  @NotNull final Set<String> names) {
        final Findings findings = Findings.create();
        JavaSources.forEach(this.repository(source), file -> true,
                parsed -> ApiConfinement.check(parsed, packages, names, "S", findings));
        return findings.list();
    }

    /**
     * Creates one syntax-module source fixture.
     *
     * @param source fixture source
     * @return synthetic repository
     */
    @NotNull
    private Repository repository(@NotNull final String source) {
        return SyntheticRepository.in(this.directory).module("xini-syntax").file(this.path(), source).build();
    }

    /**
     * Returns the stable fixture path.
     *
     * @return repository-relative source path
     */
    @NotNull
    private String path() {
        return "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java";
    }
}
