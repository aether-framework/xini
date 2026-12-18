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
package de.splatgames.aether.xini.model.internal.entry;

import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies annotation retention, shape validation and type resolution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeAnnotationsTest {

    /**
     * Nested, qualified and optional references retain canonical model text.
     */
    @Test
    void retainsUsableReferenceTrees() {
        assertThat(declaration("x: List<Map<string, int?>> = []\n").typeRef().toString())
                .isEqualTo("List<Map<string, int?>>");
        assertThat(declaration("x: app.base::Ticks = 3sec\n").typeRef().toString())
                .isEqualTo("app.base::Ticks");
    }

    /**
     * Every wrong generic arity poisons the annotation and reports malformed type.
     */
    @Test
    void rejectsWrongGenericArity() {
        final List<String> sources = List.of(
                "x: List = []\n", "x: Map<string> = {}\n",
                "x: int<long> = 1\n", "x: List<int, long> = []\n");
        for (final String source : sources) {
            final ModelLoads.Load load = ModelLoads.load("app.xini", source);
            final Declaration declaration = fileDeclaration(load);
            assertThat(declaration.hasTypeAnnotation()).isTrue();
            assertThat(declaration.typeRef()).isNull();
            assertThat(codes(load)).contains("XINI1101");
        }
    }

    /**
     * An annotation exceeding the retained-text limit names the source document in its limit report.
     */
    @Test
    void reportsOverlongAnnotationAgainstItsDocument() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "x: " + "a".repeat(1_000_001) + " = 1\n");
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI0040"))
                .singleElement().extracting(diagnostic -> diagnostic.message().toPlainString())
                .isEqualTo("`mem:/app.xini` exceeds the limit of 1000000 type annotation characters");
    }

    /**
     * Resolution reports nested optional, non-string map keys and unknown names once.
     */
    @Test
    void reportsResolutionErrorsWithoutConformanceNoise() {
        assertThat(codes(ModelLoads.load("app.xini", "x: int?? = 1\n"))).contains("XINI1116");
        assertThat(codes(ModelLoads.load("app.xini", "x: Map<Foo, int> = {}\n"))).contains("XINI1115");
        assertThat(codes(ModelLoads.load("app.xini", "x: integer = 1\n"))).contains("XINI1100");
        assertThat(codes(ModelLoads.load("app.xini", "x: app.base::Ticks = 3sec\n"))).contains("XINI1100");
    }

    /**
     * Reads the first file declaration.
     *
     * @param source one-entry source
     * @return retained declaration
     */
    @NotNull
    private static Declaration declaration(@NotNull final String source) {
        return fileDeclaration(ModelLoads.load("app.xini", source));
    }

    /**
     * Reads the first declaration of a load.
     *
     * @param load model fixture
     * @return retained declaration
     */
    @NotNull
    private static Declaration fileDeclaration(@NotNull final ModelLoads.Load load) {
        return load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root())).declarations().getFirst();
    }

    /**
     * Runs model checking and returns diagnostic identifiers.
     *
     * @param load model fixture
     * @return identifiers in accumulation order
     */
    @NotNull
    private static List<String> codes(@NotNull final ModelLoads.Load load) {
        return load.evaluator().accumulated(
                        XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS).stream()
                .map(diagnostic -> diagnostic.code().id()).toList();
    }
}
