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

package de.splatgames.aether.xini.model.entry;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies file-local quantity lookup in declared type annotations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DeclaredTypeQuantityTest {

    @Test
    @DisplayName("an unqualified optional name resolves to the file's quantity type")
    void resolvesFileLocalQuantityType() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                unit Ticks { t = 1, sec = 20t }
                spare: Ticks?
                """);
        final QuantityTypes quantities = load.evaluator().get(XiniModelQueries.QUANTITY_TYPES,
                new FileKey(load.key(), load.key().root()));
        final DeclaredType declared = declared(load.evaluator(), load.key(), "spare");
        final XiniType quantity = Objects.requireNonNull(
                Objects.requireNonNull(quantities.find("Ticks"), "Ticks").type(), "Ticks type");

        assertAll(
                () -> assertThat(declared.status()).isEqualTo(DeclaredType.Status.DECLARED),
                () -> assertThat(declared.type()).isEqualTo(quantity.optional()),
                () -> assertThat(codes(load.evaluator(), load.key(), "spare")).doesNotContain("XINI1100"));
    }

    @Test
    @DisplayName("NFD quantity declarations resolve from NFC and NFD annotations")
    void normalizesQuantityNamesDuringAnnotationResolution() {
        final String decomposed = "Café";
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                unit %s { t = 1 }
                nfc: Café?
                nfd: %s?
                """.formatted(decomposed, decomposed));
        final DeclaredType nfc = declared(load.evaluator(), load.key(), "nfc");
        final DeclaredType nfd = declared(load.evaluator(), load.key(), "nfd");
        final XiniType type = Objects.requireNonNull(nfc.type(), "nfc type");

        assertAll(
                () -> assertThat(nfc.status()).isEqualTo(DeclaredType.Status.DECLARED),
                () -> assertThat(nfd.status()).isEqualTo(DeclaredType.Status.DECLARED),
                () -> assertThat(nfd.type()).isEqualTo(type),
                () -> assertThat(codes(load.evaluator(), load.key(), "nfc")).doesNotContain("XINI1100"),
                () -> assertThat(codes(load.evaluator(), load.key(), "nfd")).doesNotContain("XINI1100"));
    }

    @Test
    @DisplayName("a valued key recognizes a file-local quantity before value conformance")
    void valuedKeyRecognizesFileLocalQuantityType() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                unit Ticks { t = 1 }
                x: Ticks = 60t
                """);

        load.evaluator().get(XiniModelQueries.MODEL_CHECK, load.key());
        final List<String> codes = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS).stream()
                .map(Diagnostic::code).map(code -> code.id()).toList();

        assertThat(codes).doesNotContain("XINI1100");
    }

    @Test
    @DisplayName("an inactive quantity declaration leaves its annotation unknown")
    void inactiveQuantityDeclarationLeavesAnnotationUnknown() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                #if false
                unit A { t = 1 }
                #endif
                x: A?
                """);
        final DeclaredType declared = declared(load.evaluator(), load.key(), "x");

        assertAll(
                () -> assertThat(declared.status()).isEqualTo(DeclaredType.Status.INVALID),
                () -> assertThat(codes(load.evaluator(), load.key(), "x")).contains("XINI1100"));
    }

    @Test
    @DisplayName("a poisoned quantity name makes the annotation invalid without an unknown-type report")
    void poisonedQuantityIsSilentlyInvalid() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                unit Ticks { t = 2 }
                spare: Ticks?
                """);
        final DeclaredType declared = declared(load.evaluator(), load.key(), "spare");
        final List<String> codes = codes(load.evaluator(), load.key(), "spare");

        assertAll(
                () -> assertThat(declared.status()).isEqualTo(DeclaredType.Status.INVALID),
                () -> assertThat(codes).contains("XINI1126"),
                () -> assertThat(codes).doesNotContain("XINI1100"));
    }

    @Test
    @DisplayName("qualified names do not resolve through the file-local quantity table")
    void qualifiedQuantityNameRemainsUnknown() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                unit Ticks { t = 1 }
                spare: app::Ticks?
                """);
        final DeclaredType declared = declared(load.evaluator(), load.key(), "spare");

        assertAll(
                () -> assertThat(declared.status()).isEqualTo(DeclaredType.Status.INVALID),
                () -> assertThat(codes(load.evaluator(), load.key(), "spare")).contains("XINI1100"));
    }

    @Test
    @DisplayName("the script type seam cannot inject a quantity type")
    void ignoresQuantityReturnedByTypeResolver() {
        final ModelLoads.Load fixture = ModelLoads.load("app.xini", "#xini 1\nspare: Foreign?\n");
        final FileKey file = new FileKey(fixture.key(), fixture.key().root());
        final XiniType injected = XiniType.quantity("Foreign", XiniType.LONG,
                List.of(XiniUnit.of("u", BigInteger.ONE)));
        final TypeResolver resolver = name -> name.equals("Foreign") ? injected : null;
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, fixture.key(), fixture.options())
                .input(XiniModelQueries.TYPE_RESOLVER, file, resolver)
                .build();
        final DeclaredType declared = declared(evaluator, fixture.key(), "spare");

        assertAll(
                () -> assertThat(declared.status()).isEqualTo(DeclaredType.Status.INVALID),
                () -> assertThat(codes(evaluator, fixture.key(), "spare")).contains("XINI1100"));
    }

    @NotNull
    private static DeclaredType declared(@NotNull final QueryEvaluator evaluator, @NotNull final LoadKey key,
                                         @NotNull final String path) {
        return evaluator.get(XiniModelQueries.DECLARED_TYPE, new KeyRef(key, XiniPath.of(path)));
    }

    @NotNull
    private static List<String> codes(@NotNull final QueryEvaluator evaluator, @NotNull final LoadKey key,
                                      @NotNull final String path) {
        final KeyRef reference = new KeyRef(key, XiniPath.of(path));
        return evaluator.accumulated(XiniModelQueries.DECLARED_TYPE, reference, Accumulator.DIAGNOSTICS).stream()
                .map(Diagnostic::code).map(code -> code.id()).toList();
    }
}
