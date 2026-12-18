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

package de.splatgames.aether.xini;

import de.splatgames.aether.xini.audit.XiniAudit;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that a literal which a {@code mut fn} writes into a {@code secret} key is masked in every view of a warning.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WrittenSecretMaskTest {

    /**
     * The literal that must never be shown.
     */
    private static final String LITERAL = "HUSH-next";

    /**
     * A file whose function writes a literal into a secret key, without a grant of the write capability.
     */
    private static final String TEXT = "#xini 1\n#scripts allow\nsecret pw = \"HUSH-old\"\n"
            + "mut fn rotate() { self.pw = \"" + LITERAL + "\"; }\n";

    @Test
    @DisplayName("a literal written into a secret key is masked in the audit text, the message and the notes")
    void masksWrittenLiteral() {
        final XiniAudit audit = Xini.loader().scripts(ScriptMode.ALLOW).build()
                .audit(XiniSource.text("w.xini", TEXT));

        assertThat(audit.diagnostics()).extracting(XiniDiagnostic::code).contains("XINI2610");
        assertThat(audit.render()).doesNotContain("HUSH-next");
        for (final XiniDiagnostic diagnostic : audit.diagnostics()) {
            assertThat(diagnostic.render()).doesNotContain(LITERAL);
            assertThat(diagnostic.message()).doesNotContain(LITERAL);
            assertThat(diagnostic.toString()).doesNotContain(LITERAL);
        }
    }
}
