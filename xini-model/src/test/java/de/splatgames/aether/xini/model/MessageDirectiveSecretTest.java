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

package de.splatgames.aether.xini.model;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that message directives and demotion cannot disclose a secret entry value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MessageDirectiveSecretTest {

    @Test
    @DisplayName("message directives and inactive diagnostics carry no secret value argument")
    void diagnosticsKeepSecretTextMasked() {
        final String marker = "R4nd0mSecretMarker";
        final String source = "#xini 1\nsecret password = [" + marker + "]\n"
                + "#error \"boom\"\n#warning \"notice\"\n"
                + "#if false\nbroken line\ny = [1,\n#endif\n";
        final ModelLoads.Load load = ModelLoads.load("app.xini", source);
        final FileKey file = new FileKey(load.key(), load.key().root());
        load.evaluator().get(XiniModelQueries.FILE_ENTRIES, file);
        final List<Diagnostic> diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                .contains("XINI1730", "XINI1731", "XINI1716");
        for (int start = 0; start <= marker.length() - 4; start++) {
            final String window = marker.substring(start, start + 4);
            assertThat(diagnostics).allSatisfy(diagnostic -> {
                assertThat(diagnostic.message().toRawString()).doesNotContain(window);
                assertThat(diagnostic.labels()).allSatisfy(label -> {
                    if (label.message() != null) {
                        assertThat(label.message().toRawString()).doesNotContain(window);
                    }
                });
                assertThat(diagnostic.notes()).allSatisfy(note ->
                        assertThat(note.message().toRawString()).doesNotContain(window));
            });
        }
        assertThat(source).contains(marker);
    }
}
