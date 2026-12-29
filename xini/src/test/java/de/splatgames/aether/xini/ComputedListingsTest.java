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

import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.export.XiniExport;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests the flat and tree listings that choose how computed keys appear.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class ComputedListingsTest {

    /**
     * File with a function and a computed key that calls it, under the given script mode.
     */
    @NotNull
    private static final String TWICE = """
            #xini 1
            #scripts %s
            [s]
            base: int = 2
            fn twice(x: int) -> int = x * 2
            d: int = ${ self.twice(self.base) }
            """;

    @Test
    @DisplayName("omit leaves computed keys out under deny and evaluates nothing")
    void omitLeavesComputedKeysOutUnderDeny() {
        final XiniConfig config = Xini.parse("#xini 1\na = 1\nx = ${ 1 + 2 }\n[s]\ny = ${ 2 }\nz = 3\n");
        assertAll(
                () -> assertThat(config.toMap(XiniExport.Computed.OMIT).toString()).isEqualTo("{a=1, s.z=3}"),
                () -> assertThat(config.toTree(XiniExport.Computed.OMIT).toString()).isEqualTo("{a=1, s={z=3}}"),
                () -> assertThat(config.section("s").toTree(XiniExport.Computed.OMIT).toString())
                        .isEqualTo("{z=3}"));
    }

    @Test
    @DisplayName("evaluate and source report XINI5004 under deny, as the listing without an option does")
    void evaluateAndSourceAreDeniedUnderDeny() {
        final XiniConfig config = Xini.parse("#xini 1\na = 1\nx = ${ 1 + 2 }\n");
        final XiniScriptDeniedException evaluate = assertThrows(XiniScriptDeniedException.class,
                () -> config.toMap(XiniExport.Computed.EVALUATE));
        final XiniScriptDeniedException source = assertThrows(XiniScriptDeniedException.class,
                () -> config.toTree(XiniExport.Computed.SOURCE));
        assertAll(
                () -> assertThat(evaluate.code()).isEqualTo("XINI5004"),
                () -> assertThat(source.code()).isEqualTo("XINI5004"),
                () -> assertThat(source.getMessage()).contains("`x`").contains("toTree(SOURCE)"));
    }

    @Test
    @DisplayName("source gives the script text as a string under script mode text")
    void sourceGivesScriptTextUnderTextMode() {
        final XiniConfig config = load(ScriptMode.TEXT, TWICE.formatted("text"));
        final Map<String, Object> tree = config.toTree(XiniExport.Computed.SOURCE);
        assertAll(
                () -> assertThat(tree.toString()).isEqualTo("{s={base=2, d=${ self.twice(self.base) }}}"),
                () -> assertThat(((Map<?, ?>) tree.get("s")).get("d")).isEqualTo("${ self.twice(self.base) }"),
                () -> assertThat(config.toMap(XiniExport.Computed.SOURCE).get("s.d"))
                        .isEqualTo("${ self.twice(self.base) }"),
                () -> assertThat(((Map<?, ?>) config.toTree().get("s")).get("d")).isInstanceOf(ScriptText.class),
                () -> assertThat(config.toTree(XiniExport.Computed.OMIT).toString()).isEqualTo("{s={base=2}}"));
    }

    @Test
    @DisplayName("source and omit run no script of a file that allows scripts, evaluate runs it")
    void sourceAndOmitRunNothingUnderAllow() {
        final XiniConfig config = load(ScriptMode.ALLOW, "#xini 1\n#scripts allow\nzero = 0\nq = ${ 1 / self.zero }\n");
        assertAll(
                () -> assertThat(config.toMap(XiniExport.Computed.SOURCE).toString())
                        .isEqualTo("{zero=0, q=${ 1 / self.zero }}"),
                () -> assertThat(config.toMap(XiniExport.Computed.OMIT).toString()).isEqualTo("{zero=0}"),
                () -> assertThatThrownBy(() -> config.toMap(XiniExport.Computed.EVALUATE))
                        .isInstanceOf(XiniScriptFailedException.class),
                () -> assertThat(load(ScriptMode.ALLOW, TWICE.formatted("allow"))
                        .toTree(XiniExport.Computed.EVALUATE).toString()).isEqualTo("{s={base=2, d=4}}"));
    }

    @Test
    @DisplayName("a secret computed key stays masked in every form")
    void secretComputedKeyStaysMasked() {
        final XiniConfig config = load(ScriptMode.ALLOW,
                "#xini 1\n#scripts allow\na = 1\nsecret k: string = ${ \"HUSH\" + \"MARK\" }\n");
        final Map<String, Object> source = config.toMap(XiniExport.Computed.SOURCE);
        final Map<String, Object> evaluated = config.toTree(XiniExport.Computed.EVALUATE);
        assertAll(
                () -> assertThat(source.get("k")).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(source.toString()).isEqualTo("{a=1, k=***}"),
                () -> assertThat(evaluated.toString()).isEqualTo("{a=1, k=***}"),
                () -> assertThat(config.toTree(XiniExport.Computed.SOURCE).toString()).doesNotContain("HUSH"),
                () -> assertThat(config.toMap(XiniExport.Computed.OMIT).toString()).isEqualTo("{a=1}"));
    }

    @Test
    @DisplayName("source masks every computed key of a text mode load that declares a secret key")
    void sourceMasksScriptsThatMayReadASecretKey() {
        assertMasked(load(ScriptMode.TEXT, """
                #xini 1
                #scripts text
                secret pw: string = "hunter2"
                d = ${ self.pw == "hunter2" }
                e = ${ self.d && "hunter2" == "x" }
                plain = 1
                """));
    }

    @Test
    @DisplayName("source masks every computed key of a text mode load that declares a secret function")
    void sourceMasksScriptsThatMayReadASecretFunction() {
        assertMasked(load(ScriptMode.TEXT, """
                #xini 1
                #scripts text
                secret fn token() -> string = "x"
                d = ${ self.token() == "hunter2" }
                plain = 1
                """));
    }

    @Test
    @DisplayName("the flattened export applies the secrets option to a script source that may read a secret")
    void exportedSourceFollowsTheSecretsOption() {
        final XiniConfig config = load(ScriptMode.TEXT,
                "#xini 1\n#scripts text\nsecret pw: string = \"hunter2\"\nd = ${ self.pw == \"hunter2\" }\n");
        final XiniExport source = XiniExport.flatXini().withComputed(XiniExport.Computed.SOURCE);
        assertAll(
                () -> assertThat(config.snapshot().export(source)).contains("d = <redacted>").doesNotContain("hunter2"),
                () -> assertThat(config.snapshot().export(source.withSecrets(XiniExport.Secrets.OMIT)))
                        .doesNotContain("d = ").doesNotContain("hunter2"),
                () -> assertThat(config.snapshot().export(source.withSecrets(XiniExport.Secrets.REVEAL)))
                        .contains("d = ${ self.pw == \"hunter2\" }"));
    }

    @Test
    @DisplayName("a section view from outside the library answers evaluate and refuses the other options")
    void foreignSectionSupportsOnlyEvaluate() {
        final XiniSection foreign = new ForeignSection(Xini.parse("#xini 1\na = 1\n"));
        assertAll(
                () -> assertThat(foreign.toMap(XiniExport.Computed.EVALUATE)).isEqualTo(foreign.toMap()),
                () -> assertThat(foreign.toTree(XiniExport.Computed.EVALUATE)).isEqualTo(foreign.toTree()),
                () -> assertThatThrownBy(() -> foreign.toMap(XiniExport.Computed.OMIT))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> foreign.toTree(XiniExport.Computed.SOURCE))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> foreign.toMap(null)).isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> foreign.toTree(null)).isInstanceOf(NullPointerException.class));
    }

    @Test
    @DisplayName("a null option is rejected")
    void nullOptionIsRejected() {
        final XiniConfig config = Xini.parse("#xini 1\na = 1\n");
        assertAll(
                () -> assertThatThrownBy(() -> config.toMap(null)).isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> config.toTree(null)).isInstanceOf(NullPointerException.class));
    }

    /**
     * Asserts that no source view of a loaded configuration shows the word a secret holds.
     *
     * @param config configuration with a computed key {@code d}
     */
    private static void assertMasked(@NotNull final XiniConfig config) {
        final Map<String, Object> flat = config.toMap(XiniExport.Computed.SOURCE);
        final Map<String, Object> tree = config.toTree(XiniExport.Computed.SOURCE);
        final String exported = config.snapshot()
                .export(XiniExport.flatXini().withComputed(XiniExport.Computed.SOURCE));
        assertAll(
                () -> assertThat(flat.get("d")).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(flat.get("plain")).hasToString("1"),
                () -> assertThat(flat.toString()).contains("d=***").doesNotContain("hunter2"),
                () -> assertThat(tree.toString()).contains("d=***").doesNotContain("hunter2"),
                () -> assertThat(exported).doesNotContain("hunter2"));
    }

    /**
     * Loads one file under a script ceiling.
     *
     * @param mode script ceiling the host grants
     * @param text file content
     * @return loaded configuration
     */
    @NotNull
    private static XiniConfig load(@NotNull final ScriptMode mode, @NotNull final String text) {
        return Xini.loader().scripts(mode).load(XiniSource.text("app.xini", text));
    }
}
