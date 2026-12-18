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

package de.splatgames.aether.xini.runtime.foreign;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.eval.ConfigurationView;
import de.splatgames.aether.xini.script.type.KeyFacts;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Stands in for a reader of a configuration view outside the script runtime.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ForeignViewReaderTest {

    @Test
    @DisplayName("the value of a secret entry reads as a mask for every reader outside the runtime")
    void secretEntryIsMasked() {
        final ResourceId file = ResourceId.virtual("app.xini");
        final ConfigurationView.Entry secret = new ConfigurationView.Entry(XiniPath.of("db.password"), file,
                KeyFacts.Form.DATA, true, true, XiniValue.of("hunter2"));
        final ConfigurationView.Entry open = new ConfigurationView.Entry(XiniPath.of("db.host"), file,
                KeyFacts.Form.DATA, false, true, XiniValue.of("localhost"));

        assertAll(
                () -> assertThat(secret.value()).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(String.valueOf(secret.value())).doesNotContain("hunter2"),
                () -> assertThat(String.valueOf(secret)).doesNotContain("hunter2"),
                () -> assertThat(open.value()).isEqualTo(XiniValue.of("localhost")));
    }
}
