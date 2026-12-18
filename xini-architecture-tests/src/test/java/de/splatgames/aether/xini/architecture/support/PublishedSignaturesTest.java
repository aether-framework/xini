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

import de.splatgames.aether.xini.architecture.support.PublishedSignatures.Signature;
import de.splatgames.aether.xini.architecture.support.PublishedSignatures.TypeName;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies published signature extraction from parse-only Java trees.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PublishedSignaturesTest {

    /**
     * Test-owned synthetic repository directory.
     */
    @TempDir
    @NotNull
    Path directory;

    @Test
    @DisplayName("extracts published declarations and distinct type names in source order")
    void extractsPublishedSignatures() {
        final Repository repository = SyntheticRepository.in(this.directory)
                .module("xini-model")
                .file("xini-model/src/main/java/de/splatgames/aether/xini/model/A.java", """
                        package de.splatgames.aether.xini.model;
                        import java.util.List;
                        public class A extends Base implements Comparable<A> {
                            public List<? extends B.Inner> e(B[] x,
                                    java.util.Map.Entry<String, de.z.Y.N> y) throws de.z.E { return null; }
                            public B field;
                            private B hidden() { return null; }
                        }
                        class Hidden { public B no() { return null; } }
                        """)
                .build();

        final List<View> views = views(repository);

        assertThat(views).containsExactly(
                new View("type A", List.of("Base=null", "Comparable=null", "A=null")),
                new View("method e", List.of("List=java.util.List", "B.Inner=null", "B=null",
                        "java.util.Map.Entry=java.util.Map.Entry", "String=null", "de.z.Y.N=de.z.Y.N",
                        "de.z.E=de.z.E")),
                new View("field field", List.of("B=null")));
    }

    @Test
    @DisplayName("resolves a nested type through its imported outer type")
    void resolvesNestedImportedType() {
        final Repository repository = SyntheticRepository.in(this.directory)
                .module("xini-model")
                .file("xini-model/src/main/java/de/splatgames/aether/xini/model/A.java", """
                        package de.splatgames.aether.xini.model;
                        import a.b.Outer;
                        public class A { public Outer.Inner value() { return null; } }
                        """)
                .build();

        assertThat(views(repository)).containsExactly(
                new View("type A", List.of()),
                new View("method value", List.of("Outer.Inner=a.b.Outer.Inner")));
    }

    @Test
    @DisplayName("type-use annotations are not signature names")
    void omitsAnnotations() {
        final Repository repository = SyntheticRepository.in(this.directory)
                .module("xini-model")
                .file("xini-model/src/main/java/de/splatgames/aether/xini/model/A.java", """
                        package de.splatgames.aether.xini.model;
                        import java.util.List;
                        import org.jetbrains.annotations.NotNull;
                        public class A { public List<@NotNull String> value(@NotNull String x) { return null; } }
                        """)
                .build();

        assertThat(views(repository).get(1).types()).containsExactly("List=java.util.List", "String=null");
    }

    @Test
    @DisplayName("records a nested type selected from a parameterized outer type")
    void recordsNestedTypeSelectedFromParameterizedOuter() {
        final Repository repository = SyntheticRepository.in(this.directory)
                .module("xini-model")
                .file("xini-model/src/main/java/de/splatgames/aether/xini/model/Api.java", """
                        package de.splatgames.aether.xini.model;
                        import de.splatgames.aether.xini.model.plan.Outer;
                        public class Api { public Outer<String>.Inner value() { return null; } }
                        """)
                .build();

        assertThat(views(repository).get(1).types()).containsExactly(
                "Outer.Inner=de.splatgames.aether.xini.model.plan.Outer.Inner", "String=null");
    }

    @Test
    @DisplayName("record components and enum constants are published signatures while local members are not")
    void handlesSpecialDeclarations() {
        final Repository repository = SyntheticRepository.in(this.directory)
                .module("xini-model")
                .file("xini-model/src/main/java/de/splatgames/aether/xini/model/R.java", """
                        package de.splatgames.aether.xini.model;
                        public record R(String value) {
                            public void f() { class Local { public String hidden; } }
                        }
                        public enum E { ONE }
                        """)
                .build();

        assertThat(views(repository).stream().map(View::description)).containsExactly(
                "type R", "record component value", "method f", "type E", "enum constant ONE");
    }

    @Test
    @DisplayName("the parsed source is required")
    void rejectsNullSource() {
        assertThatThrownBy(() -> PublishedSignatures.of(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("source");
    }

    /**
     * Takes source-independent snapshots while parser trees are callback-valid.
     *
     * @param repository repository containing one or more fixtures
     * @return signature snapshots in source order
     */
    @NotNull
    private static List<View> views(@NotNull final Repository repository) {
        final List<View> result = new ArrayList<>();
        JavaSources.forEach(repository, file -> true, source -> {
            for (final Signature signature : PublishedSignatures.of(source)) {
                final List<String> types = signature.types().stream()
                        .map(PublishedSignaturesTest::render)
                        .toList();
                result.add(new View(signature.description(), types));
            }
        });
        return List.copyOf(result);
    }

    /**
     * Renders one type name for literal assertions.
     *
     * @param type extracted type name
     * @return written and resolved names
     */
    @NotNull
    private static String render(@NotNull final TypeName type) {
        return type.written() + "=" + type.qualified();
    }

    /**
     * Stores one source-independent signature snapshot.
     *
     * @param description declaration description
     * @param types rendered type names
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record View(@NotNull String description, @NotNull List<String> types) {
    }
}
