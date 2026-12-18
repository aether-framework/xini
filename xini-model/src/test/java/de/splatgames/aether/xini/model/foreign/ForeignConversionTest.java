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

package de.splatgames.aether.xini.model.foreign;

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniConversion;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Stands in for application code outside the library's packages that converts a secret value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ForeignConversionTest {

    @Test
    @DisplayName("an application converting a secret gets a masked refusal and never the clear carrier")
    void secretIsNotConvertedForApplications() {
        final XiniValue secret = XiniValue.secret(XiniValue.of("hunter2"));

        final XiniConversion.Outcome strict = XiniConversion.convert(secret, XiniType.STRING);
        final XiniConversion.Outcome lenient = XiniConversion.convertLenient(secret, XiniType.STRING);
        assertAll(
                () -> assertThat(strict).isInstanceOf(XiniConversion.Mismatch.class),
                () -> assertThat(lenient).isInstanceOf(XiniConversion.Mismatch.class),
                () -> assertThat(((XiniConversion.Mismatch) strict).value()).isSameAs(secret),
                () -> assertThat(strict.toString()).doesNotContain("hunter2"),
                () -> assertThat(lenient.toString()).doesNotContain("hunter2"));
    }
}
