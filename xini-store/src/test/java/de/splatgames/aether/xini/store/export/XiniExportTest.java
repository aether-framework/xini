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

package de.splatgames.aether.xini.store.export;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the options value of an export: defaults, validation, copies, equality and its description.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniExportTest {

    @Test
    @DisplayName("the JSON defaults are written out literally")
    void jsonDefaults() {
        final XiniExport options = XiniExport.json();
        assertAll(
                () -> assertThat(options).hasToString("XiniExport[format=JSON, volatile=FILE, secrets=REDACT, "
                        + "computed=EVALUATE, order=SOURCE, indent=2, origins=false, maxLength=67108864]"),
                () -> assertThat(options.format()).isEqualTo(XiniExport.Format.JSON),
                () -> assertThat(options.indent()).isEqualTo(2),
                () -> assertThat(options.maxLength()).isEqualTo(XiniExport.DEFAULT_MAX_LENGTH),
                () -> assertThat(XiniExport.DEFAULT_MAX_LENGTH).isEqualTo(67_108_864));
    }

    @Test
    @DisplayName("the flattened XINI defaults are written out literally")
    void flatDefaults() {
        final XiniExport options = XiniExport.flatXini();
        assertAll(
                () -> assertThat(options).hasToString("XiniExport[format=FLAT_XINI, volatile=FILE, secrets=REDACT, "
                        + "computed=EVALUATE, order=SOURCE, indent=0, origins=false, maxLength=67108864]"),
                () -> assertThat(options.volatileValues()).isEqualTo(XiniExport.VolatileValues.FILE),
                () -> assertThat(options.secrets()).isEqualTo(XiniExport.Secrets.REDACT),
                () -> assertThat(options.computed()).isEqualTo(XiniExport.Computed.EVALUATE),
                () -> assertThat(options.order()).isEqualTo(XiniExport.Order.SOURCE),
                () -> assertThat(options.origins()).isFalse());
    }

    @Test
    @DisplayName("every with method rejects null and names the parameter")
    void rejectsNull() {
        assertAll(
                () -> assertThatThrownBy(() -> XiniExport.json().withVolatileValues(null))
                        .isInstanceOf(NullPointerException.class).hasMessageContaining("values"),
                () -> assertThatThrownBy(() -> XiniExport.json().withSecrets(null))
                        .isInstanceOf(NullPointerException.class).hasMessageContaining("secrets"),
                () -> assertThatThrownBy(() -> XiniExport.json().withComputed(null))
                        .isInstanceOf(NullPointerException.class).hasMessageContaining("computed"),
                () -> assertThatThrownBy(() -> XiniExport.json().withOrder(null))
                        .isInstanceOf(NullPointerException.class).hasMessageContaining("order"));
    }

    @Test
    @DisplayName("the with methods change one option each")
    void withChangesOneOption() {
        final XiniExport changed = XiniExport.flatXini().withVolatileValues(XiniExport.VolatileValues.CURRENT)
                .withSecrets(XiniExport.Secrets.OMIT).withComputed(XiniExport.Computed.SOURCE)
                .withOrder(XiniExport.Order.SORTED).withOrigins(true).withMaxLength(500);
        assertThat(changed).hasToString("XiniExport[format=FLAT_XINI, volatile=CURRENT, secrets=OMIT, "
                + "computed=SOURCE, order=SORTED, indent=0, origins=true, maxLength=500]");
        assertThat(XiniExport.json().withIndent(0)).hasToString("XiniExport[format=JSON, volatile=FILE, "
                + "secrets=REDACT, computed=EVALUATE, order=SOURCE, indent=0, origins=false, maxLength=67108864]");
    }

    @Test
    @DisplayName("source text of computed keys exists for flattened XINI only")
    void sourceIsFlatOnly() {
        assertAll(
                () -> assertThatThrownBy(() -> XiniExport.json().withComputed(XiniExport.Computed.SOURCE))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("Computed.SOURCE exists for flattened XINI only"),
                () -> assertThat(XiniExport.json().withComputed(XiniExport.Computed.OMIT).computed())
                        .isEqualTo(XiniExport.Computed.OMIT));
    }

    @Test
    @DisplayName("the indentation is 0 or 2 for JSON and unavailable for flattened XINI")
    void indentation() {
        assertAll(
                () -> assertThatThrownBy(() -> XiniExport.json().withIndent(4))
                        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("4"),
                () -> assertThatThrownBy(() -> XiniExport.json().withIndent(-1))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniExport.json().withIndent(1))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniExport.flatXini().withIndent(2))
                        .isInstanceOf(IllegalStateException.class),
                () -> assertThatThrownBy(() -> XiniExport.flatXini().withIndent(0))
                        .isInstanceOf(IllegalStateException.class));
    }

    @Test
    @DisplayName("origin comments exist for flattened XINI only")
    void originsAreFlatOnly() {
        assertAll(
                () -> assertThatThrownBy(() -> XiniExport.json().withOrigins(true))
                        .isInstanceOf(IllegalStateException.class),
                () -> assertThat(XiniExport.json().withOrigins(false)).isEqualTo(XiniExport.json()),
                () -> assertThat(XiniExport.flatXini().withOrigins(true).origins()).isTrue());
    }

    @Test
    @DisplayName("the output limit is at least one and at most the largest int")
    void maxLengthBounds() {
        assertAll(
                () -> assertThatThrownBy(() -> XiniExport.json().withMaxLength(0))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniExport.json().withMaxLength(-5))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThat(XiniExport.json().withMaxLength(1).maxLength()).isEqualTo(1),
                () -> assertThat(XiniExport.json().withMaxLength(Integer.MAX_VALUE).maxLength())
                        .isEqualTo(Integer.MAX_VALUE));
    }

    @Test
    @DisplayName("a with that changes nothing returns the same instance")
    void unchangedWithReturnsThis() {
        final XiniExport options = XiniExport.json();
        assertAll(
                () -> assertThat(options.withVolatileValues(XiniExport.VolatileValues.FILE)).isSameAs(options),
                () -> assertThat(options.withSecrets(XiniExport.Secrets.REDACT)).isSameAs(options),
                () -> assertThat(options.withComputed(XiniExport.Computed.EVALUATE)).isSameAs(options),
                () -> assertThat(options.withOrder(XiniExport.Order.SOURCE)).isSameAs(options),
                () -> assertThat(options.withIndent(2)).isSameAs(options),
                () -> assertThat(options.withOrigins(false)).isSameAs(options),
                () -> assertThat(options.withMaxLength(XiniExport.DEFAULT_MAX_LENGTH)).isSameAs(options));
    }

    @Test
    @DisplayName("equality covers every option and agrees with the hash code")
    void equalsAndHashCode() {
        final XiniExport base = XiniExport.json();
        assertAll(
                () -> assertThat(base).isEqualTo(XiniExport.json()).hasSameHashCodeAs(XiniExport.json()),
                () -> assertThat(base).isNotEqualTo(XiniExport.flatXini()),
                () -> assertThat(base).isNotEqualTo(base.withSecrets(XiniExport.Secrets.REVEAL)),
                () -> assertThat(base).isNotEqualTo(base.withMaxLength(5)),
                () -> assertThat(base).isNotEqualTo(base.withIndent(0)),
                () -> assertThat(base).isNotEqualTo("XiniExport"),
                () -> assertThat(base.equals(null)).isFalse());
    }

    @Test
    @DisplayName("options that differ in one field only hash apart")
    void hashesApartAcrossOneChangedField() {
        final Set<Integer> hashes = new HashSet<>();
        final XiniExport base = XiniExport.flatXini();
        hashes.add(base.hashCode());
        hashes.add(base.withVolatileValues(XiniExport.VolatileValues.CURRENT).hashCode());
        hashes.add(base.withSecrets(XiniExport.Secrets.OMIT).hashCode());
        hashes.add(base.withSecrets(XiniExport.Secrets.REVEAL).hashCode());
        hashes.add(base.withComputed(XiniExport.Computed.OMIT).hashCode());
        hashes.add(base.withOrder(XiniExport.Order.SORTED).hashCode());
        hashes.add(base.withOrigins(true).hashCode());
        hashes.add(base.withMaxLength(100).hashCode());
        hashes.add(base.withMaxLength(101).hashCode());
        hashes.add(XiniExport.json().hashCode());
        assertThat(hashes).hasSize(10);
    }
}
