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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.structure.DocumentLink;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the links of include paths.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class XiniLinksTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    @Test
    @DisplayName("entered and shared includes are linked; missing, cyclic and inactive ones are not")
    void enteredAndSharedIncludesAreLinked() {
        final MapFileLoader disk = new MapFileLoader()
                .put("file:///w/b.xini", "#xini 1\nx = 1\n")
                .put("file:///w/c.xini", "#xini 1\n#include 'b.xini'\n")
                .put("file:///w/d.xini", "#xini 1\n");
        final String text = "#xini 1\n#include 'c.xini'\n#include 'b.xini'\n#include 'm.xini'\n#include 'a.xini'\n"
                + "#if false\n#include 'd.xini'\n#endif\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), disk)) {
            assertThat(fixture.analysis().links(fixture.file(), Cancellation.none())).containsExactly(
                    new DocumentLink(TextRange.of(17, 25), VfsPath.of("file:///w/c.xini"), null, null),
                    new DocumentLink(TextRange.of(35, 43), VfsPath.of("file:///w/b.xini"), null, null));
        }
    }

    @Test
    @DisplayName("documents without includes have no links, and a second request is equal")
    void noLinksWithoutIncludes() {
        for (final String text : new String[] {"", "#xini 1\n", "[s]\nk=v\n"}) {
            try (XiniAnalysis fixture = XiniAnalysis.open("file:///w/e.xini", text)) {
                assertThat(fixture.analysis().links(fixture.file(), Cancellation.none())).as(text).isEmpty();
                assertThat(fixture.analysis().links(fixture.file(), Cancellation.none())).as(text).isEmpty();
            }
        }
    }
}
