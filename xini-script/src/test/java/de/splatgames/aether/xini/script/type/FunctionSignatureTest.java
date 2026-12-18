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
package de.splatgames.aether.xini.script.type;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies checker function signature flags and boundary conversion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FunctionSignatureTest {

    @Test
    @DisplayName("flags render in declaration order and unchanged copies retain identity")
    void rendersFlags() {
        final FunctionSignature base = FunctionSignature.of("reset", List.of(), CheckType.UNIT);
        assertThat(base.toString()).isEqualTo("fn reset()");
        assertThat(base.withMutating(true).toString()).isEqualTo("mut fn reset()");
        assertThat(base.withSecret(true).toString()).isEqualTo("secret fn reset()");
        assertThat(base.withMutating(true).withSecret(true).toString()).isEqualTo("secret mut fn reset()");
        assertThat(base.withMutating(false)).isSameAs(base);
        assertThat(base.withSecret(false)).isSameAs(base);
    }

    @Test
    @DisplayName("function type and host conversion preserve accepted shapes")
    void convertsAcceptedShapes() {
        final FunctionSignature signature = FunctionSignature.of("apply",
                List.of(new FunctionSignature.Parameter("value", CheckType.INT)),
                CheckType.resultOf(CheckType.UNIT, CheckType.STRING));
        assertThat(signature.functionType().name()).isEqualTo("fn(int) -> Result<(), string>");
        assertThat(signature.toHostSignature().toString()).isEqualTo("apply(int) -> Result<(), string>");
    }

    @Test
    @DisplayName("host conversion returns null for names and shapes that cannot cross")
    void refusesInvalidBoundaryShapes() {
        assertThat(FunctionSignature.of("f", List.of(new FunctionSignature.Parameter("p",
                CheckType.tupleOf(List.of(CheckType.INT, CheckType.INT)))), CheckType.UNIT)
                .toHostSignature()).isNull();
        assertThat(FunctionSignature.of("my-fn", List.of(), CheckType.UNIT).toHostSignature()).isNull();
        assertThat(FunctionSignature.of("f", List.of(),
                CheckType.functionOf(List.of(), CheckType.INT)).toHostSignature()).isNull();
    }

    @Test
    @DisplayName("host conversion rejects non-string map parameters and signature equality includes flags")
    void checksMapBoundaryAndEquality() {
        final FunctionSignature mapParameter = FunctionSignature.of("f", List.of(new FunctionSignature.Parameter("p",
                CheckType.mapOf(CheckType.INT, CheckType.STRING))), CheckType.UNIT);
        final FunctionSignature base = FunctionSignature.of("f", List.of(new FunctionSignature.Parameter("p",
                CheckType.INT)), CheckType.LONG);
        assertThat(mapParameter.toHostSignature()).isNull();
        assertThat(base).isEqualTo(FunctionSignature.of("f", List.of(new FunctionSignature.Parameter("p",
                CheckType.INT)), CheckType.LONG));
        assertThat(base).hasSameHashCodeAs(FunctionSignature.of("f", List.of(new FunctionSignature.Parameter("p",
                CheckType.INT)), CheckType.LONG));
        assertThat(base.withSecret(true)).isNotEqualTo(base);
    }

    @Test
    @DisplayName("empty function and parameter names are rejected")
    void rejectsEmptyNames() {
        assertThatIllegalArgumentException().isThrownBy(() -> FunctionSignature.of("", List.of(), CheckType.UNIT));
        assertThatIllegalArgumentException().isThrownBy(() -> FunctionSignature.of("f",
                List.of(new FunctionSignature.Parameter("", CheckType.INT)), CheckType.UNIT));
    }
}
