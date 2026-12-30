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
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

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
    @DisplayName("the doc comments of a standard library module are not the file's to answer for")
    void leavesTheStandardLibraryUnchecked() {
        // the doc comments of the module show a port 8080
        final XiniLoadResult result = Xini.loader().checkDocumentation(true)
                .lint("missing-docs", XiniLintLevel.WARN)
                .tryLoad(XiniSource.text("app.xini", "#xini 1.1\n#include 'xini:checks'\nsecret port = 8080\n"));
        assertThat(result.codes()).isEmpty();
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
        assertThatThrownBy(() -> foreign.lint("missing-docs", XiniLintLevel.WARN))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("a lint level turns on missing-docs, raises a lint or lowers it, by name or code")
    void setsLintLevels() {
        final XiniSource module = XiniSource.text("lib.xini", "#xini 1.1\n#module app.lib\nport = 1\n");
        assertThat(Xini.loader().checkDocumentation(true).build().tryLoad(module).codes()).isEmpty();
        assertThat(Xini.loader().checkDocumentation(true).lint("missing-docs", XiniLintLevel.WARN).build()
                .tryLoad(module).codes()).containsExactly("XINI0128");
        final XiniSource source = XiniSource.text("app.xini", BROKEN);
        assertThat(Xini.loader().checkDocumentation(true).lint("XINI0120", XiniLintLevel.ALLOW).build()
                .tryLoad(source).codes()).isEmpty();
        final XiniLoadResult denied = Xini.loader().checkDocumentation(true)
                .lint("broken-doc-link", XiniLintLevel.DENY).build().tryLoad(source);
        assertThat(denied.codes()).containsExactly("XINI0120");
        assertThat(denied.hasErrors()).isTrue();
        assertThat(Xini.loader().lint("missing-docs", XiniLintLevel.WARN).build().tryLoad(module).codes())
                .isEmpty();
    }

    @Test
    @DisplayName("a lint that is no lint of the documentation check is refused")
    void refusesAnUnknownLint() {
        assertThatThrownBy(() -> Xini.loader().lint("missing-doc", XiniLintLevel.WARN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Xini.loader().lint("XINI0127", XiniLintLevel.ALLOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Xini.loader().lint("number-like-text", XiniLintLevel.WARN))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("an example of a doc comment is loaded beside its file and fails when it does not load")
    void loadsExamples() {
        final String example = "#xini 1.1\n/// The port.\n///\n/// ```xini\n/// #xini 1.1\n/// port = 1\n"
                + "/// %s\n/// ```\nport = 1\n";
        final XiniLoader checking = Xini.loader().checkDocumentation(true).build();
        assertThat(checking.tryLoad(XiniSource.text("app.xini", example.formatted("host = 2"))).codes()).isEmpty();
        final XiniLoadResult broken = checking.tryLoad(XiniSource.text("app.xini", example.formatted("[broken")));
        assertThat(broken.codes()).containsExactly("XINI0125");
        assertThat(broken.hasErrors()).isFalse();
    }

    @Test
    @DisplayName("a failed example says why in the help of its diagnostic, without a secret of its files")
    void saysWhyAnExampleFails(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("app.xini"), "#xini 1.1\n/// ```xini\n/// #xini 1.1\n"
                + "/// port = 1\n/// port = 2\n/// ```\nport = 1\n");
        final XiniLoadResult result = Xini.loader().root(directory).checkDocumentation(true)
                .tryLoad(directory.resolve("app.xini"));
        assertThat(result.codes()).containsExactly("XINI0125");
        assertThat(result.diagnostics().getFirst().help()).startsWith("error[XINI").contains("port");
        assertThat(result.render()).contains("= help: error[XINI");

        // the error of the example quotes a key that is named like a secret value of the file it includes
        Files.writeString(directory.resolve("secrets.xini"),
                "#xini 1.1\nsecret password = 'hunter22zz'\nhunter22zz = 1\nhunter22zz = 2\n");
        Files.writeString(directory.resolve("app.xini"), "#xini 1.1\n/// ```xini\n/// #xini 1.1\n"
                + "/// #include 'secrets.xini'\n/// ```\nport = 1\n");
        final XiniLoadResult hidden = Xini.loader().root(directory).checkDocumentation(true)
                .tryLoad(directory.resolve("app.xini"));
        assertThat(hidden.codes()).containsExactly("XINI0125");
        assertThat(hidden.render()).doesNotContain("hunter22zz");
        assertThat(String.valueOf(hidden.diagnostics().getFirst().help())).doesNotContain("hunter22zz");
    }

    @Test
    @DisplayName("the last level of a lint wins, whether it is named or given by code")
    void takesTheLastLevel() {
        final XiniSource module = XiniSource.text("lib.xini", "#xini 1.1\n#module app.lib\nport = 1\n");
        assertThat(Xini.loader().checkDocumentation(true).lint("XINI0128", XiniLintLevel.WARN)
                .lint("missing-docs", XiniLintLevel.ALLOW).build().tryLoad(module).codes()).isEmpty();
        assertThat(Xini.loader().checkDocumentation(true).lint("missing-docs", XiniLintLevel.ALLOW)
                .lint("XINI0128", XiniLintLevel.WARN).build().tryLoad(module).codes()).containsExactly("XINI0128");
    }

    @Test
    @DisplayName("a forbidden lint fails the load and no later level lowers it, by name or code")
    void keepsAForbiddenLint() {
        final XiniSource module = XiniSource.text("lib.xini", "#xini 1.1\n#module app.lib\nport = 1\n");
        for (final XiniLintLevel later : XiniLintLevel.values()) {
            final XiniLoadResult result = Xini.loader().checkDocumentation(true)
                    .lint("missing-docs", XiniLintLevel.FORBID).lint("XINI0128", later).build().tryLoad(module);
            assertThat(result.codes()).as(later.name()).containsExactly("XINI0128");
            assertThat(result.hasErrors()).as(later.name()).isTrue();
        }
        assertThat(Xini.loader().checkDocumentation(true).lint("missing-docs", XiniLintLevel.ALLOW)
                .lint("missing-docs", XiniLintLevel.FORBID).build().tryLoad(module).hasErrors()).isTrue();
    }

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("many examples that include a large file stop at the read budget")
    void boundsTheExamples(@TempDir @NotNull final Path directory) throws IOException {
        final StringBuilder text = new StringBuilder("#xini 1.1\n");
        for (int index = 0; index < 200; index++) {
            text.append("/// ```xini\n/// #xini 1.1\n/// #include 'large.xini'\n/// ```\nk").append(index)
                    .append(" = 1\n");
        }
        final StringBuilder large = new StringBuilder("#xini 1.1\n");
        for (int index = 0; large.length() < 500_000; index++) {
            large.append("large").append(index).append(" = 'a value of some length for this key'\n");
        }
        Files.writeString(directory.resolve("large.xini"), large);
        Files.writeString(directory.resolve("app.xini"), text);
        final XiniLoadResult result = Xini.loader().root(directory).checkDocumentation(true)
                .tryLoad(directory.resolve("app.xini"));
        assertThat(result.codes()).containsExactly("XINI0126");
        assertThat(result.render()).contains("16 MiB read by examples per check");
    }
}
