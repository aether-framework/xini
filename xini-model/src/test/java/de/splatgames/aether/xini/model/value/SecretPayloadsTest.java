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

package de.splatgames.aether.xini.model.value;

import de.splatgames.aether.xini.model.type.XiniType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests that the payload of a secret is reachable only through the library's own accessor.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("removal")
final class SecretPayloadsTest {

    @Test
    @DisplayName("every public method of a secret is on an explicit allow list, whatever it returns")
    void secretHasNoPublicPayloadMethod() {
        final Set<String> allowed = Set.of("kind", "type", "isAdaptable", "sourceText", "text", "toJava", "equals",
                "hashCode", "toString", "getClass", "notify", "notifyAll", "wait");
        final List<String> unexpected = Arrays.stream(XiniValue.Secret.class.getMethods())
                .filter(method -> Modifier.isPublic(method.getModifiers()))
                .map(Method::getName)
                .filter(name -> !allowed.contains(name))
                .distinct()
                .toList();

        assertThat(unexpected).isEmpty();
    }

    @Test
    @DisplayName("the accessor gives the payload of a secret and passes every other value through")
    void accessorGivesPayload() {
        final XiniValue payload = XiniValue.of("hunter2");
        final XiniValue.Secret secret = XiniValue.secret(payload);
        final XiniValue plain = XiniValue.of(7);

        assertAll(
                () -> assertThat(SecretPayloads.reveal(secret)).isSameAs(payload),
                () -> assertThat(SecretPayloads.unmask(secret)).isSameAs(payload),
                () -> assertThat(SecretPayloads.unmask(plain)).isSameAs(plain),
                () -> assertThat(SecretPayloads.unmask(null)).isNull(),
                () -> assertThat(SecretPayloads.reveal(secret).text()).isEqualTo("hunter2"));
    }

    @Test
    @DisplayName("public conversion of a secret returns a masked refusal and the library path converts it")
    void conversionOfSecretIsRefusedPublicly() {
        final XiniValue.Secret secret = XiniValue.secret(XiniValue.of("hunter2"));

        final XiniConversion.Outcome strict = XiniConversion.convert(secret, XiniType.STRING);
        final XiniConversion.Outcome lenient = XiniConversion.convertLenient(secret, XiniType.STRING);
        assertAll(
                () -> assertThat(strict).isInstanceOf(XiniConversion.Mismatch.class),
                () -> assertThat(lenient).isInstanceOf(XiniConversion.Mismatch.class),
                () -> assertThat(strict.toString()).doesNotContain("hunter2"),
                () -> assertThat(lenient.toString()).doesNotContain("hunter2"),
                () -> assertThat(SecretPayloads.convert(secret, XiniType.STRING))
                        .isEqualTo(new XiniConversion.Converted("hunter2")),
                () -> assertThat(SecretPayloads.convertLenient(secret, XiniType.STRING))
                        .isEqualTo(new XiniConversion.Converted("hunter2")),
                () -> assertThat(XiniConversion.convert(XiniValue.of("open"), XiniType.STRING))
                        .isEqualTo(new XiniConversion.Converted("open")));
    }
}
