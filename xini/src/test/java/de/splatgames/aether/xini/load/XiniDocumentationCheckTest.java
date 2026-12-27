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
package de.splatgames.aether.xini.load;

import de.splatgames.aether.xini.Xini;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests the check of documentation that a loader runs when it is asked to.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class XiniDocumentationCheckTest {

    /**
     * A file with a link that resolves to nothing.
     */
    private static final String BROKEN = "#xini 1.1\n/// See [a.b].\nport = 1\n";

    @Test
    @DisplayName("only a loader asked to check reports documentation, and toBuilder keeps the choice")
    void checksOnlyWhenAsked() {
        final XiniSource source = XiniSource.text("app.xini", BROKEN);
        assertThat(Xini.loader().build().tryLoad(source).codes()).isEmpty();
        final XiniLoader checking = Xini.loader().checkDocumentation(true).build();
        assertThat(checking.tryLoad(source).codes()).containsExactly("XINI0120");
        assertThat(checking.toBuilder().build().tryLoad(source).codes()).containsExactly("XINI0120");
        assertThat(checking.toBuilder().checkDocumentation(false).build().tryLoad(source).codes()).isEmpty();
    }

    @Test
    @DisplayName("a doc comment in an included file that repeats a secret fails the load")
    void findsASecretAcrossFiles(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("docs.xini"), "#xini 1.1\n/// The password is hunter22.\n[db]\n");
        Files.writeString(directory.resolve("app.xini"),
                "#xini 1.1\n#include 'docs.xini'\n[db]\nsecret password = 'hunter22'\n");
        final XiniLoadResult result = Xini.loader().root(directory).checkDocumentation(true)
                .tryLoad(directory.resolve("app.xini"));
        assertThat(result.codes()).containsExactly("XINI0127");
        assertThat(result.hasErrors()).isTrue();
        assertThat(result.render()).doesNotContain("hunter22");
    }

    @Test
    @DisplayName("documentation is not checked when the load reports an error")
    void skipsAFailedLoad() {
        final XiniLoadResult result = Xini.loader().checkDocumentation(true)
                .tryLoad(XiniSource.text("app.xini", BROKEN + "[broken\n"));
        assertThat(result.hasErrors()).isTrue();
        assertThat(result.codes()).doesNotContain("XINI0120");
    }

    @Test
    @DisplayName("a builder from outside refuses to check and accepts not to")
    void refusesInABuilderThatCannotCheck() {
        final XiniLoader.Builder foreign = (XiniLoader.Builder) Proxy.newProxyInstance(
                XiniLoader.Builder.class.getClassLoader(), new Class<?>[]{XiniLoader.Builder.class},
                (proxy, method, arguments) -> InvocationHandler.invokeDefault(proxy, method, arguments));
        assertThat(foreign.checkDocumentation(false)).isSameAs(foreign);
        assertThatThrownBy(() -> foreign.checkDocumentation(true))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
