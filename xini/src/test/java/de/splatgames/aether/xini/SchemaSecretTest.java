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

import de.splatgames.aether.xini.bind.XiniCodec;
import de.splatgames.aether.xini.bind.XiniCodecs;
import de.splatgames.aether.xini.bind.XiniDecodeException;
import de.splatgames.aether.xini.bind.XiniNode;
import de.splatgames.aether.xini.bind.XiniNodeWriter;
import de.splatgames.aether.xini.exception.XiniBindException;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.read.XiniRender;
import de.splatgames.aether.xini.read.XiniResult;
import de.splatgames.aether.xini.schema.UnknownKeys;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.schema.XiniSchema;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * Verifies that schema diagnostics and typed-key failures never disclose secret values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SchemaSecretTest {

    @Test
    @DisplayName("Typed codec and key getters are the intentional release path for secret values.")
    void typedGettersReleaseSecretValues() {
        final String marker = "vK9mR2pL4qZ7";
        final XiniConfig config = Xini.parse("#xini 1\nsecret password = '" + marker + "'\n");

        assertThat(config.get("password", XiniCodecs.STRING)).isEqualTo(marker);
        assertThat(config.get(XiniKey.ofString("password"))).isEqualTo(marker);
    }

    @Test
    @DisplayName("A secret value with the wrong declared type remains masked in every failure view.")
    void wrongTypeNeverDisclosesSecretText() {
        final String marker = "mR7pQ2vK9zL4";
        final XiniSchema schema = XiniSchema.of(XiniKey.ofInt("password"));
        final XiniLoadResult result = load(schema, "#xini 1\nsecret password = '" + marker + "'\n");
        final XiniException failure = (XiniException) catchThrowable(result::configOrThrow);

        assertThat(result.codes()).containsExactly("XINI5061");
        assertNoMarker(result, failure, marker);
    }

    @Test
    @DisplayName("Secret constraint diagnostics omit even otherwise displayable numeric values.")
    void constraintNeverDisclosesSecretNumber() {
        final String marker = "73194628";
        final XiniKey<Integer> key = XiniKey.ofInt("port").check(value -> value < 10, "be below 10");
        final XiniLoadResult result = load(XiniSchema.of(key),
                "#xini 1\nsecret port = " + marker + "\n");
        final XiniException failure = (XiniException) catchThrowable(result::configOrThrow);

        assertThat(result.codes()).containsExactly("XINI5062");
        assertThat(result.diagnostics().getFirst().render()).contains("XINI5062").doesNotContain(marker);
        assertNoMarker(result, failure, marker);
    }

    @Test
    @DisplayName("Application rule exception messages are hidden for a secret typed-key read.")
    void throwingRuleExposesOnlyExceptionClass() {
        final String marker = "84627193";
        final XiniKey<Integer> key = XiniKey.ofInt("port").check(value -> {
            throw new IllegalStateException("bad " + value);
        }, "pass its checks");
        final XiniConfig config = Xini.parse("#xini 1\nsecret port = " + marker + "\n");
        final XiniResult<XiniSection> result = XiniSchema.of(key).validate(config);
        final XiniException failure = (XiniException) catchThrowable(result::valueOrThrow);

        assertThat(result.render()).contains("the check threw IllegalStateException");
        assertNoMarker(result, failure, marker);
    }

    @Test
    @DisplayName("A codec reason and cause derived from a secret are withheld for getters and schemas.")
    void codecReasonAndCauseAreWithheld() {
        final String marker = "qZ7vK9mR2pL4";
        final XiniCodec<String> codec = new SecretRejectingCodec();
        final XiniConfig config = Xini.parse("#xini 1\nsecret password = '" + marker + "'\n");
        final XiniException getter = (XiniException) catchThrowable(() -> config.get("password", codec));
        final XiniResult<XiniSection> validation = XiniSchema.of(XiniKey.of("password", codec)).validate(config);
        final XiniException schema = (XiniException) catchThrowable(validation::valueOrThrow);

        assertThat(getter).isInstanceOf(XiniBindException.class);
        assertThat(getter.getCause()).isNull();
        assertThat(validation.codes()).containsExactly("XINI5061");
        assertNoMarker(validation, schema, marker);
        assertThat(getter.getMessage()).doesNotContain(marker.substring(0, 4));
    }

    /**
     * Loads one source under strict schema handling.
     *
     * @param schema schema to apply
     * @param text source text
     * @return failed non-throwing load result
     */
    @NotNull
    private static XiniLoadResult load(@NotNull final XiniSchema schema, @NotNull final String text) {
        return Xini.loader().schema(schema).unknownKeys(UnknownKeys.ERROR)
                .tryLoad(XiniSource.text("secret.xini", text));
    }

    /**
     * Checks overlapping marker windows across every load-result string view.
     *
     * @param result failed load result
     * @param failure captured facade exception
     * @param marker secret marker
     */
    private static void assertNoMarker(@NotNull final XiniLoadResult result,
                                       @NotNull final XiniException failure,
                                       @NotNull final String marker) {
        final List<String> views = new ArrayList<>();
        views.add(result.render());
        views.add(result.render(XiniRender.terminal()));
        views.add(result.toString());
        for (final XiniDiagnostic diagnostic : result.diagnostics()) {
            appendDiagnosticViews(views, diagnostic);
        }
        appendFailureViews(views, failure, marker);
    }

    /**
     * Checks overlapping marker windows across every generic-result string view.
     *
     * @param result failed facade result
     * @param failure captured facade exception
     * @param marker secret marker
     */
    private static void assertNoMarker(@NotNull final XiniResult<?> result,
                                       @NotNull final XiniException failure,
                                       @NotNull final String marker) {
        final List<String> views = new ArrayList<>();
        views.add(result.render());
        views.add(result.render(XiniRender.terminal()));
        views.add(result.toString());
        for (final XiniDiagnostic diagnostic : result.diagnostics()) {
            appendDiagnosticViews(views, diagnostic);
        }
        appendFailureViews(views, failure, marker);
    }

    /**
     * Appends one diagnostic's public string views.
     *
     * @param views destination strings
     * @param diagnostic public diagnostic
     */
    private static void appendDiagnosticViews(@NotNull final List<String> views,
                                              @NotNull final XiniDiagnostic diagnostic) {
        views.add(diagnostic.message());
        views.add(diagnostic.render());
        views.add(diagnostic.toString());
    }

    /**
     * Appends exception views and checks every overlapping four-character marker window.
     *
     * @param views accumulated result and diagnostic strings
     * @param failure captured facade exception
     * @param marker secret marker
     */
    private static void appendFailureViews(@NotNull final List<String> views,
                                           @NotNull final XiniException failure,
                                           @NotNull final String marker) {
        views.add(failure.getMessage());
        views.add(failure.toString());
        final StringWriter stack = new StringWriter();
        failure.printStackTrace(new PrintWriter(stack));
        views.add(stack.toString());
        for (int index = 0; index <= marker.length() - 4; index++) {
            final String window = marker.substring(index, index + 4);
            assertThat(views).allSatisfy(view -> assertThat(view).doesNotContain(window));
        }
    }

    /**
     * Codec that deliberately derives its rejection reason from revealed input.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SecretRejectingCodec implements XiniCodec<String> {

        /**
         * Reveals the value before rejecting it to exercise reason masking.
         *
         * @param node source node
         * @return never returns successfully
         * @throws XiniDecodeException always
         */
        @NotNull
        @Override
        public String decode(@NotNull final XiniNode node) {
            final XiniValue value = node.value();
            final XiniValue revealed = SecretPayloads.unmask(value);
            throw new XiniDecodeException("bad " + revealed.text());
        }

        /**
         * Refuses the unused write direction.
         *
         * @param value application value
         * @param out destination writer
         * @throws UnsupportedOperationException always
         */
        @Override
        public void encode(@NotNull final String value, @NotNull final XiniNodeWriter out) {
            throw new UnsupportedOperationException();
        }
    }

}
