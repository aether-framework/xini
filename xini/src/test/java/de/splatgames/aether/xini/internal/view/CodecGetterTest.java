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

package de.splatgames.aether.xini.internal.view;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.xini.ForeignSection;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.bind.XiniCodec;
import de.splatgames.aether.xini.bind.XiniCodecs;
import de.splatgames.aether.xini.bind.XiniDecodeException;
import de.splatgames.aether.xini.bind.XiniNode;
import de.splatgames.aether.xini.bind.XiniNodeWriter;
import de.splatgames.aether.xini.exception.XiniBindException;
import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.internal.bind.SchemaCheck;
import de.splatgames.aether.xini.read.XiniResult;
import de.splatgames.aether.xini.schema.UnknownKeys;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.schema.XiniSchema;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies explicit-codec and typed-key getter triads across facade views.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CodecGetterTest {

    @Test
    @DisplayName("Explicit codecs distinguish required, fallback and optional absence.")
    void codecTriadHandlesAbsence() {
        final XiniConfig config = Xini.parse("#xini 1\npresent = 1\n");

        assertThat(config.get("present", XiniCodecs.INT)).isEqualTo(1);
        assertThat(config.get("missing", XiniCodecs.INT, 7)).isEqualTo(7);
        assertThat(config.find("missing", XiniCodecs.INT)).isNull();
        assertThatThrownBy(() -> config.get("missing", XiniCodecs.INT))
                .isInstanceOf(XiniMissingKeyException.class)
                .satisfies(exception -> assertThat(((XiniMissingKeyException) exception).code())
                        .isEqualTo("XINI5000"));
        final XiniConfig suggested = Xini.parse("#xini 1\nserver.port = 8080\n");
        assertThatThrownBy(() -> suggested.get("server.prot", XiniCodecs.INT))
                .isInstanceOf(XiniMissingKeyException.class)
                .satisfies(exception -> assertThat(((XiniMissingKeyException) exception).suggestion())
                        .isEqualTo("server.port"));
    }

    @Test
    @DisplayName("Every codec and typed-key getter reads the values set and removed in the live layer.")
    void codecGettersSeeTheLiveLayer() {
        final XiniConfig config = Xini.parse("#xini 1\ni = 1\n");
        final XiniKey<Integer> added = XiniKey.ofInt("nk");
        final XiniKey<Integer> removed = XiniKey.ofInt("i");
        config.set("nk", 5);
        config.remove("i");

        assertAll(
                () -> assertThat(config.get("nk", XiniCodecs.INT)).isEqualTo(5),
                () -> assertThat(config.get("nk", XiniCodecs.INT, 7)).isEqualTo(5),
                () -> assertThat(config.find("nk", XiniCodecs.INT)).isEqualTo(5),
                () -> assertThat(config.get(added)).isEqualTo(5),
                () -> assertThat(config.get(added, 7)).isEqualTo(5),
                () -> assertThat(config.find(added)).isEqualTo(5),
                () -> assertThat(config.find("i", XiniCodecs.INT)).isNull(),
                () -> assertThat(config.get("i", XiniCodecs.INT, 7)).isEqualTo(7),
                () -> assertThat(config.find(removed)).isNull(),
                () -> assertThat(config.get(removed, 7)).isEqualTo(7),
                () -> assertThatThrownBy(() -> config.get("i", XiniCodecs.INT))
                        .isInstanceOf(XiniMissingKeyException.class),
                () -> assertThatThrownBy(() -> config.get(removed))
                        .isInstanceOf(XiniMissingKeyException.class));
        config.edit(transaction -> {
            transaction.set("tk", 9);
            transaction.remove("nk");
            assertAll(
                    () -> assertThat(transaction.find("tk", XiniCodecs.INT)).isEqualTo(9),
                    () -> assertThat(transaction.find("nk", XiniCodecs.INT)).isNull());
        });
    }

    @Test
    @DisplayName("A codec read of a secret value set in the live layer never shows the value.")
    void codecReadOfLiveSecretIsMasked() {
        final XiniConfig config = Xini.parse("#xini 1\nsecret token = \"987654321\"\n");
        config.set("token", "123456789");
        final XiniCodec<Object> throwing = new XiniCodec<>() {
            @NotNull
            @Override
            public Object decode(@NotNull final XiniNode node) {
                throw new XiniDecodeException("refused " + XiniCodecs.STRING.decode(node));
            }

            @Override
            public void encode(@NotNull final Object value, @NotNull final XiniNodeWriter out) {
                out.value(value);
            }
        };

        final Throwable failure = catchThrowable(() -> config.get("token", throwing));
        assertThat(failure).isInstanceOf(XiniBindException.class);
        assertThat(failure.getMessage()).doesNotContain("123456789");
        assertThat(((XiniBindException) failure).render()).doesNotContain("123456789");
        assertThat(failure.getCause()).isNull();
    }

    @Test
    @DisplayName("A built-in codec preserves the same concrete type fault as its scalar getter.")
    void builtInCodecPreservesAccessTypeFailure() {
        final XiniConfig config = Xini.parse("#xini 1\nport = \"wrong\"\n");
        final XiniTypeException scalar = captureType(() -> config.getInt("port"));
        final XiniTypeException codec = captureType(() -> config.get("port", XiniCodecs.INT));

        assertThat(codec.code()).isEqualTo(scalar.code());
        assertThat(codec.expected()).isEqualTo(scalar.expected());
        assertThat(codec.found()).isEqualTo(scalar.found());
    }

    @Test
    @DisplayName("Null and exceptional application codecs become targetless binding failures.")
    void applicationCodecFailuresAreBounded() {
        final XiniConfig config = Xini.parse("#xini 1\nvalue = 1\n");
        final XiniCodec<Object> empty = XiniCodec.readOnly(section -> null);
        final XiniCodec<Object> throwing = XiniCodec.readOnly(section -> {
            throw new XiniDecodeException("rejected safely");
        });

        assertTargetlessRejected(() -> config.get("value", empty));
        assertTargetlessRejected(() -> config.get("value", throwing));
    }

    @Test
    @DisplayName("A schema re-codes a null codec result with its value-acceptance expectation.")
    void schemaRecodesNullCodecResult() {
        final XiniConfig config = Xini.parse("#xini 1\n[value]\nchild = 1\n");
        final XiniCodec<Object> empty = XiniCodec.readOnly(section -> null);
        final XiniResult<XiniSection> result = XiniSchema.of(XiniKey.of("value", empty)).validate(config);

        assertThat(result.codes()).containsExactly("XINI5061");
        assertThat(result.render()).contains("a value its codec accepts");
    }

    @Test
    @DisplayName("Typed-key reads run constraints and never use a fallback for a present invalid value.")
    void typedKeysRunRulesOnEveryPresentRead() {
        final XiniConfig config = Xini.parse("#xini 1\nport = 70000\n");
        final XiniKey<Integer> port = XiniKey.ofInt("port")
                .check(value -> value >= 1 && value <= 65_535, "be between 1 and 65535");

        assertThatThrownBy(() -> config.get(port, 7)).isInstanceOf(XiniTypeException.class)
                .satisfies(exception -> {
                    final XiniTypeException failure = (XiniTypeException) exception;
                    assertThat(failure.code()).isEqualTo("XINI5062");
                    assertThat(failure.expected()).isEqualTo("must be between 1 and 65535");
                    assertThat(failure.found()).isEqualTo("a value that does not satisfy it");
                });
    }

    @Test
    @DisplayName("A throwing key rule reports only its class and never its application message.")
    void throwingRuleMessageIsNotExposed() {
        final XiniConfig config = Xini.parse("#xini 1\nvalue = 12\n");
        final XiniKey<Integer> key = XiniKey.ofInt("value").check(value -> {
            throw new IllegalStateException("bad " + value);
        }, "pass its checks");

        assertThatThrownBy(() -> config.get(key)).isInstanceOf(XiniTypeException.class)
                .hasMessageContaining("the check threw IllegalStateException")
                .hasMessageNotContaining("bad 12");
    }

    @Test
    @DisplayName("An anonymous throwing key rule receives a non-empty exception name.")
    void anonymousThrowingRuleHasANonEmptyExceptionName() {
        final XiniConfig config = Xini.parse("#xini 1\nvalue = 12\n");
        final XiniKey<Integer> key = XiniKey.ofInt("value").check(value -> {
            throw new IllegalStateException("bad " + value) {
            };
        }, "pass its checks");
        final XiniResult<XiniSection> validation = XiniSchema.of(key).validate(config);

        assertThatThrownBy(() -> config.get(key)).isInstanceOf(XiniTypeException.class)
                .hasMessageMatching("(?s).*the check threw \\S+.*")
                .hasMessageNotContaining("bad 12");
        assertThat(validation.render()).matches("(?s).*the check threw \\S+.*");
    }

    @Test
    @DisplayName("Computed nodes reject every codec form even when an absence fallback exists.")
    void computedCodecReadDoesNotUseFallback() {
        final XiniConfig config = Xini.parse("#xini 1\nvalue = ${ 1 + 1 }\n");
        assertThatThrownBy(() -> config.get("value", XiniCodecs.INT, 7))
                .isInstanceOf(XiniScriptDeniedException.class)
                .satisfies(exception -> assertThat(((XiniScriptDeniedException) exception).code())
                        .isEqualTo("XINI5004"));
    }

    @Test
    @DisplayName("A configuration exception from another read plan becomes one local value-free schema diagnostic.")
    void foreignConfigurationFailureIsNotRenderedAgainstTheLocalSource() {
        final XiniConfig foreign = Xini.parse("#xini 1\nbad = \"text\"\n");
        final XiniCodec<Integer> codec = XiniCodec.readOnly(section -> foreign.getInt("bad"));
        final XiniConfig local = Xini.parse("#xini 1\n[node]\nvalue = 1\n");
        final List<Diagnostic> diagnostics = SchemaCheck.diagnostics((ReadView) local,
                XiniSchema.of(XiniKey.of("node", codec)), UnknownKeys.ALLOW, Cancellation.NONE);

        assertThat(diagnostics).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.code().id()).isEqualTo("XINI5061");
            assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                    .containsExactly("the codec raised a configuration failure");
        });
    }

    @Test
    @DisplayName("Codec and typed-key getters work through snapshots, section nodes and relative section views.")
    void gettersWorkAcrossReadViewKinds() {
        final XiniConfig config = Xini.parse("#xini 1\n[server]\nport = 8080\n");
        final XiniKey<Integer> relative = XiniKey.ofInt("port");
        final XiniCodec<Integer> sectionCodec = XiniCodec.readOnly(section -> section.getInt("port"));

        assertThat(config.snapshot().get("server.port", XiniCodecs.INT)).isEqualTo(8080);
        assertThat(config.get("server", sectionCodec)).isEqualTo(8080);
        assertThat(config.section("server").get("", sectionCodec)).isEqualTo(8080);
        assertThat(config.section("server").get(relative)).isEqualTo(8080);
    }

    @Test
    @DisplayName("Collecting views use key defaults, abort without them and preserve validation identity.")
    @SuppressWarnings("ReferenceEquality")
    void collectingViewsSupportTypedKeysAndValidation() {
        final XiniConfig config = Xini.parse("#xini 1\nport = \"wrong\"\n");
        final XiniKey<Integer> withDefault = XiniKey.ofInt("port").withDefault(9);
        final XiniResult<Integer> mapped = config.tryMap(section -> section.get(withDefault));
        final XiniResult<Integer> noDefault = config.tryMap(section -> {
            final int first = section.get(XiniKey.ofInt("port"), 7);
            return first + section.getInt("missing");
        });
        final XiniResult<XiniResult<XiniSection>> nested = config.tryMap(section ->
                XiniSchema.of(XiniKey.ofInt("missing")).validate(section, UnknownKeys.ERROR));
        final XiniResult<Boolean> identity = config.tryMap(section ->
                XiniSchema.of().validate(section).valueOrThrow() == section);

        assertThat(mapped.codes()).containsExactly("XINI5001");
        assertThat(noDefault.codes()).containsExactly("XINI5001");
        assertThat(nested.hasErrors()).isFalse();
        assertThat(nested.valueOrThrow().codes()).containsExactly("XINI5063", "XINI5060");
        assertThat(identity.valueOrThrow()).isTrue();
    }

    @Test
    @DisplayName("Collecting views abort after a failed codec read even when the caller supplied an absence fallback.")
    void collectingViewsAbortAfterCodecFailures() {
        final XiniConfig config = Xini.parse("#xini 1\na = \"wrong\"\nb = \"wrong\"\n");
        final XiniResult<Integer> mapped = config.tryMap(section -> {
            final int first = section.get("a", XiniCodecs.INT, 7);
            final int second = section.get(XiniKey.ofInt("b"), 9);
            return first + second;
        });

        assertThat(mapped.codes()).containsExactly("XINI5001");
    }

    @Test
    @DisplayName("Each codec, typed-key and schema operation captures its read-view state exactly once.")
    void addedOperationsReadOnePublishedState() {
        final ReadView source = (ReadView) Xini.parse("#xini 1\nvalue = 1\n");
        final XiniKey<Integer> present = XiniKey.ofInt("value");
        final XiniKey<Integer> missing = XiniKey.ofInt("missing");

        final CountingReadView requiredCodec = new CountingReadView(source);
        assertThat(requiredCodec.get("value", XiniCodecs.INT)).isEqualTo(1);
        assertThat(requiredCodec.stateReads()).isEqualTo(1);
        final CountingReadView missingCodec = new CountingReadView(source);
        assertThatThrownBy(() -> missingCodec.get("missing", XiniCodecs.INT))
                .isInstanceOf(XiniMissingKeyException.class);
        assertThat(missingCodec.stateReads()).isEqualTo(1);
        final CountingReadView fallbackCodec = new CountingReadView(source);
        assertThat(fallbackCodec.get("missing", XiniCodecs.INT, 7)).isEqualTo(7);
        assertThat(fallbackCodec.stateReads()).isEqualTo(1);
        final CountingReadView optionalCodec = new CountingReadView(source);
        assertThat(optionalCodec.find("missing", XiniCodecs.INT)).isNull();
        assertThat(optionalCodec.stateReads()).isEqualTo(1);

        final CountingReadView requiredKey = new CountingReadView(source);
        assertThat(requiredKey.get(present)).isEqualTo(1);
        assertThat(requiredKey.stateReads()).isEqualTo(1);
        final CountingReadView fallbackKey = new CountingReadView(source);
        assertThat(fallbackKey.get(missing, 7)).isEqualTo(7);
        assertThat(fallbackKey.stateReads()).isEqualTo(1);
        final CountingReadView optionalKey = new CountingReadView(source);
        assertThat(optionalKey.find(missing)).isNull();
        assertThat(optionalKey.stateReads()).isEqualTo(1);

        final CountingReadView validation = new CountingReadView(source);
        assertThat(XiniSchema.of(present).validate(validation).codes()).isEmpty();
        assertThat(validation.stateReads()).isEqualTo(1);
    }

    @Test
    @DisplayName("Schema validation rejects a delegating implementation that lacks XINI's internal carrier.")
    void foreignSectionIsRejectedWithoutDynamicProxy() {
        final XiniConfig config = Xini.parse("#xini 1\na = 1\n");
        final ForeignSection foreign = new ForeignSection(config);

        assertThatThrownBy(() -> XiniSchema.of(XiniKey.ofInt("a")).validate(foreign))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the section was not created by XINI");
    }

    /**
     * Captures one expected type exception.
     *
     * @param action operation expected to fail
     * @return exact type exception
     */
    @NotNull
    private static XiniTypeException captureType(@NotNull final Runnable action) {
        try {
            action.run();
        } catch (final XiniTypeException exception) {
            return exception;
        }
        throw new AssertionError("expected XiniTypeException");
    }

    /**
     * Asserts the standard application-codec rejection contract.
     *
     * @param action operation expected to fail
     */
    private static void assertTargetlessRejected(@NotNull final Runnable action) {
        assertThatThrownBy(action::run).isInstanceOf(XiniBindException.class)
                .satisfies(exception -> {
                    final XiniBindException failure = (XiniBindException) exception;
                    assertThat(failure.code()).isEqualTo("XINI5055");
                    assertThat(failure.target()).isNull();
                });
    }

    /**
     * Counts state reads while delegating them to one immutable source view.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingReadView extends ReadView {

        /**
         * Immutable source view.
         */
        @NotNull
        private final ReadView delegate;

        /**
         * Number of state reads performed by facade operations.
         */
        private int stateReads;

        /**
         * Creates one root counting view.
         *
         * @param delegate immutable source view
         */
        private CountingReadView(@NotNull final ReadView delegate) {
            super(delegate.base());
            this.delegate = delegate;
        }

        /**
         * Returns this root view.
         *
         * @return this counting root
         */
        @NotNull
        @Override
        public ReadView root() {
            return this;
        }

        /**
         * Counts and returns one immutable source state.
         *
         * @return source state
         */
        @NotNull
        @Override
        public PublishedState state() {
            this.stateReads++;
            return this.delegate.state();
        }

        /**
         * Returns the number of state reads so far.
         *
         * @return state read count
         */
        private int stateReads() {
            return this.stateReads;
        }
    }
}
