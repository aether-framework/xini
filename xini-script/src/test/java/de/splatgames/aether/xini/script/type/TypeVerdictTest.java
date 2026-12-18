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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies type verdict invariants and literal phrases.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeVerdictTest {

    @Test
    @DisplayName("reasons produce exact diagnostic subject phrases")
    void producesPhrases() {
        assertThat(new TypeVerdict(TypeVerdict.Reason.UNRESOLVED, CheckType.variable(
                new de.splatgames.aether.nodes.analysis.unify.InferenceVar(0)), null).phrase())
                .isEqualTo("a type that is not inferred");
        assertThat(new TypeVerdict(TypeVerdict.Reason.TOO_LARGE, CheckType.INT, null).phrase())
                .isEqualTo("a type that exceeds a structural limit");
        assertThat(new TypeVerdict(TypeVerdict.Reason.MAP_KEY, CheckType.DOUBLE, null).phrase())
                .isEqualTo("the map key `double`");
        assertThat(new TypeVerdict(TypeVerdict.Reason.MAP_KEY_NOT_STRING, CheckType.INT, null).phrase())
                .isEqualTo("a map with keys of type `int`");
        assertThat(new TypeVerdict(TypeVerdict.Reason.INNER_OPTIONAL, CheckType.optionalOf(CheckType.INT),
                CheckType.listOf(CheckType.INT)).phrase()).isEqualTo("an optional inside a list");
        assertThat(new TypeVerdict(TypeVerdict.Reason.UNIT, CheckType.UNIT, null).phrase()).isEqualTo("`()`");
        assertThat(new TypeVerdict(TypeVerdict.Reason.NEVER, CheckType.NEVER, null).phrase()).isEqualTo("`never`");
        assertThat(new TypeVerdict(TypeVerdict.Reason.SECTION, CheckType.SECTION, null).phrase())
                .isEqualTo("a `Section`");
        assertThat(new TypeVerdict(TypeVerdict.Reason.DYNAMIC_VALUE, CheckType.VALUE, null).phrase())
                .isEqualTo("a `Value`");
        assertThat(new TypeVerdict(TypeVerdict.Reason.FUNCTION,
                CheckType.functionOf(java.util.List.of(), CheckType.INT), null).phrase()).isEqualTo("a function type");
        assertThat(new TypeVerdict(TypeVerdict.Reason.RESULT,
                CheckType.resultOf(CheckType.INT, CheckType.STRING), null).phrase()).isEqualTo("a `Result`");
        assertThat(new TypeVerdict(TypeVerdict.Reason.TUPLE,
                CheckType.tupleOf(java.util.List.of(CheckType.INT, CheckType.STRING)), null).phrase())
                .isEqualTo("a tuple");
        assertThat(new TypeVerdict(TypeVerdict.Reason.NESTED_OPTIONAL,
                CheckType.optionalOf(CheckType.optionalOf(CheckType.INT)), null).phrase())
                .isEqualTo("a nested optional");
        assertThat(new TypeVerdict(TypeVerdict.Reason.OPTIONAL_ERROR,
                CheckType.optionalOf(CheckType.INT), null).phrase()).isEqualTo("an optional error type");
        assertThat(new TypeVerdict(TypeVerdict.Reason.INNER_OPTIONAL, CheckType.optionalOf(CheckType.INT),
                CheckType.mapOf(CheckType.STRING, CheckType.INT)).phrase()).isEqualTo("an optional inside a map");
        assertThat(new TypeVerdict(TypeVerdict.Reason.INNER_OPTIONAL,
                CheckType.optionalOf(CheckType.INT), null).phrase()).isEqualTo("an optional inside a type");
    }

    @Test
    @DisplayName("acceptance and poison are not reportable")
    void classifiesReportability() {
        assertThat(TypeVerdict.ACCEPTED.isAccepted()).isTrue();
        assertThat(TypeVerdict.ACCEPTED.isReportable()).isFalse();
        assertThat(new TypeVerdict(TypeVerdict.Reason.POISONED, CheckType.ERROR, null).isReportable()).isFalse();
        assertThat(new TypeVerdict(TypeVerdict.Reason.TUPLE,
                CheckType.tupleOf(java.util.List.of(CheckType.INT, CheckType.INT)), null).isReportable()).isTrue();
    }

    @Test
    @DisplayName("constructor enforces offender and enclosing relations")
    void enforcesRelations() {
        assertThatNullPointerException().isThrownBy(() -> new TypeVerdict(null, null, null));
        assertThatIllegalArgumentException().isThrownBy(() -> new TypeVerdict(
                TypeVerdict.Reason.ACCEPTED, CheckType.INT, null));
        assertThatIllegalArgumentException().isThrownBy(() -> new TypeVerdict(
                TypeVerdict.Reason.UNIT, CheckType.UNIT, CheckType.listOf(CheckType.INT)));
    }
}
