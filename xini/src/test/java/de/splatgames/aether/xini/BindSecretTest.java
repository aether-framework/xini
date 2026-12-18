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

import de.splatgames.aether.xini.bind.BindOptions;
import de.splatgames.aether.xini.bind.XiniCodec;
import de.splatgames.aether.xini.bind.XiniDecodeException;
import de.splatgames.aether.xini.bind.XiniNode;
import de.splatgames.aether.xini.bind.XiniNodeWriter;
import de.splatgames.aether.xini.exception.XiniBindException;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.read.XiniRender;
import de.splatgames.aether.xini.read.XiniResult;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies typed secret release and non-disclosure on every binding failure view.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BindSecretTest {

    @Test
    void typedComponentsReceiveRealValuesWhileUntypedComponentsStayMasked() {
        final String marker = "mR7pQ2vK9zL4";
        final XiniConfig config = Xini.parse("#xini 1\n[s]\nsecret password = '" + marker + "'\n");
        final Password typed = config.section("s").bind(Password.class);
        final UntypedPassword untyped = config.section("s").bind(UntypedPassword.class);
        assertAll(
                () -> assertThat(typed.password()).isEqualTo(marker),
                () -> assertThat(untyped.password()).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(SecretPayloads.reveal((XiniValue.Secret) untyped.password()).text()).isEqualTo(marker),
                () -> assertThat(untyped.password().toString()).doesNotContain(marker));
    }

    @Test
    void constructorReasonAndCauseAreVisibleForOrdinaryValues() {
        final String marker = "73194628";
        final XiniResult<Port> result = Xini.parse(
                "#xini 1\n[s]\nvalue = " + marker + "\n").section("s").tryBind(Port.class);
        final XiniBindException failure = (XiniBindException) failure(result);
        assertAll(
                () -> assertThat(failure.getCause()).isInstanceOf(IllegalArgumentException.class),
                () -> assertThat(result.render()).contains(marker),
                () -> assertThat(failure.getMessage()).contains(marker));
    }

    @Test
    void constructorReasonAndCauseAreWithheldForSecretValues() {
        final String marker = "73194628";
        final XiniResult<Port> result = Xini.parse(
                "#xini 1\n[s]\nsecret value = " + marker + "\n").section("s").tryBind(Port.class);
        final XiniBindException failure = (XiniBindException) failure(result);
        assertAll(
                () -> assertThat(failure.getCause()).isNull(),
                () -> assertThat(result.render()).contains("reason is not shown"));
        assertNoMarker(result, failure, marker);
    }

    @Test
    void codecReasonAndCauseAreWithheldForSecretNodes() {
        final String marker = "qZ7vK9mR2pL4";
        final XiniCodec<Rejected> codec = new RejectingCodec();
        final XiniResult<RejectedHolder> result = Xini.parse(
                "#xini 1\n[s]\nsecret value = '" + marker + "'\n").section("s").tryBind(
                RejectedHolder.class, BindOptions.defaults().withCodec(Rejected.class, codec));
        final XiniBindException failure = (XiniBindException) failure(result);
        assertAll(
                () -> assertThat(result.codes()).containsExactly("XINI5055"),
                () -> assertThat(failure.getCause()).isNull(),
                () -> assertThat(result.render()).contains("reason is not shown"));
        assertNoMarker(result, failure, marker);
    }

    @Test
    void secretSectionsTaintNestedConstructorFailures() {
        final String marker = "84627193";
        final XiniResult<Outer> result = Xini.parse("""
                #xini 1
                [s]
                secret [s.inner]
                value = %s
                """.formatted(marker)).section("s").tryBind(Outer.class);
        final XiniBindException failure = (XiniBindException) failure(result);
        assertThat(failure.getCause()).isNull();
        assertNoMarker(result, failure, marker);
    }

    @NotNull
    private static Throwable failure(@NotNull final XiniResult<?> result) {
        return org.assertj.core.api.Assertions.catchThrowable(result::valueOrThrow);
    }

    private static void assertNoMarker(@NotNull final XiniResult<?> result,
                                       @NotNull final XiniBindException failure,
                                       @NotNull final String marker) {
        final List<String> views = new ArrayList<>();
        views.add(result.render());
        views.add(stripSgr(result.render(XiniRender.terminal())));
        views.add(result.toString());
        views.add(failure.getMessage());
        views.add(failure.toString());
        for (final XiniDiagnostic diagnostic : result.diagnostics()) {
            views.add(diagnostic.message());
            views.add(diagnostic.render());
            views.add(diagnostic.toString());
        }
        final StringWriter stack = new StringWriter();
        failure.printStackTrace(new PrintWriter(stack));
        views.add(stack.toString());
        for (int index = 0; index <= marker.length() - 4; index++) {
            final String window = marker.substring(index, index + 4);
            assertThat(views).allSatisfy(view -> assertThat(view).doesNotContain(window));
        }
    }

    /**
     * Removes terminal select-graphic-rendition escapes before checking rendered text.
     *
     * @param text terminal rendering
     * @return rendering without SGR escapes
     */
    @NotNull
    private static String stripSgr(@NotNull final String text) {
        return text.replaceAll("\\u001B\\[[0-9;]*m", "");
    }

    /**
     * Typed secret fixture.
     *
     * @param password secret text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Password(@NotNull String password) {
    }

    /**
     * Untyped secret fixture.
     *
     * @param password masked value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record UntypedPassword(@NotNull XiniValue password) {
    }

    /**
     * Constructor-rejection fixture.
     *
     * @param value invalid port
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Port(int value) {

        /**
         * Rejects every fixture value while including it in the application exception.
         *
         * @param value invalid port
         * @throws IllegalArgumentException always
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Port {
            throw new IllegalArgumentException("bad " + value);
        }
    }

    /**
     * Marker type for a rejecting codec.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Rejected {

        /**
         * Creates a marker value.
         */
        public Rejected() {
        }
    }

    /**
     * Holds the rejecting codec component.
     *
     * @param value rejected component
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record RejectedHolder(@NotNull Rejected value) {
    }

    /**
     * Nested secret-taint fixture.
     *
     * @param inner nested rejected record
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Outer(@NotNull Port inner) {
    }

    /**
     * Codec whose reason intentionally contains the revealed value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RejectingCodec implements XiniCodec<Rejected> {

        /**
         * Rejects with a secret-derived application reason.
         *
         * @param node secret source node
         * @return never returns
         * @throws XiniDecodeException always
         */
        @NotNull
        @Override
        public Rejected decode(@NotNull final XiniNode node) {
            throw new XiniDecodeException("bad " + node.revealedValue().text());
        }

        /**
         * Refuses the unused encode direction.
         *
         * @param value marker value
         * @param out destination writer
         * @throws UnsupportedOperationException always
         */
        @Override
        public void encode(@NotNull final Rejected value, @NotNull final XiniNodeWriter out) {
            throw new UnsupportedOperationException();
        }
    }
}
