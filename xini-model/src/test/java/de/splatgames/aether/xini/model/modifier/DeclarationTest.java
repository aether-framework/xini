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
package de.splatgames.aether.xini.model.modifier;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.TypeRef;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies immutable declaration validation and display safety.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DeclarationTest {
    @Test
    @DisplayName("declarations validate positions and do not display values")
    void validatesAndRedactsDisplay() {
        final ResourceId resource = ResourceId.parse("mem:/app.ini");
        final SourceUnit unit = SourceMap.create().addRoot(SourceText.of("app.ini", "secret=value"), resource);
        final Declaration declaration = Declaration.of(XiniPath.of("secret"), resource, 0, unit.span(),
                unit.span(0, 6), unit.span(7, 12), 1, 1,
                new XiniValue.Text("value", XiniType.STRING, "value"));
        assertThat(declaration.hasValue()).isTrue();
        assertThat(declaration.toString()).doesNotContain("value");
        assertThatThrownBy(() -> Declaration.of(XiniPath.root(), resource, 0, unit.span(), unit.span(),
                null, 1, 1, null)).isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * Type annotations and value replacement preserve immutable source facts.
     */
    @Test
    void retainsTypeAndReplacesValue() {
        final ResourceId resource = ResourceId.parse("mem:/app.xini");
        final SourceUnit unit = SourceMap.create().addRoot(SourceText.of("app.xini", "port: int = 1"), resource);
        final TypeRef reference = TypeRef.named("int");
        final XiniValue first = XiniValue.of(1);
        final Declaration declaration = Declaration.of(XiniPath.of("port"), resource, 0, unit.span(),
                unit.span(0, 4), unit.span(12, 13), 1, 1, first, unit.span(6, 9), reference);
        final Declaration replaced = declaration.withValue(XiniValue.of(2));
        assertThat(declaration.hasTypeAnnotation()).isTrue();
        assertThat(declaration.typeSpan()).isEqualTo(unit.span(6, 9));
        assertThat(declaration.typeRef()).isSameAs(reference);
        assertThat(declaration.withValue(first)).isSameAs(declaration);
        assertThat(replaced.value()).isEqualTo(XiniValue.of(2));
        assertThat(replaced.typeRef()).isSameAs(reference);
        assertThat(replaced).isNotEqualTo(declaration);
        assertThatThrownBy(() -> Declaration.of(XiniPath.of("port"), resource, 0, unit.span(),
                unit.span(0, 4), unit.span(12, 13), 1, 1, first, null, reference))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
