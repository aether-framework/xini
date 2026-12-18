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

package de.splatgames.aether.xini.runtime;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpec;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.runtime.RuntimeCodes;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.script.diagnostic.XiniScriptCodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies failed-run classification, redaction and immutable value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptFailureTest {

    @Test
    @DisplayName("every runtime run code maps to its literal failure kind")
    void mapsRuntimeKinds() {
        assertAll(
                () -> assertThat(List.of(
                        XiniRuntimeCodes.INTEGER_OVERFLOW,
                        XiniRuntimeCodes.DIVISION_BY_ZERO,
                        XiniRuntimeCodes.SHIFT_OUT_OF_RANGE,
                        XiniRuntimeCodes.INDEX_OUT_OF_RANGE,
                        XiniRuntimeCodes.KEY_NOT_IN_MAP,
                        XiniRuntimeCodes.CONVERSION_FAILED,
                        XiniRuntimeCodes.ABSENT_VALUE,
                        XiniRuntimeCodes.UNHANDLED_ERROR,
                        XiniRuntimeCodes.EXPLICIT_FAILURE,
                        XiniRuntimeCodes.EVALUATION_CYCLE,
                        XiniRuntimeCodes.SCRIPT_DENIED,
                        XiniRuntimeCodes.SECRET_READ))
                        .allSatisfy(code -> assertThat(ScriptFailure.Kind.of(code))
                                .isSameAs(ScriptFailure.Kind.TRAP)),
                () -> assertThat(ScriptFailure.Kind.of(XiniRuntimeCodes.HOST_FUNCTION_FAILED))
                        .isSameAs(ScriptFailure.Kind.HOST_FUNCTION),
                () -> assertThat(ScriptFailure.Kind.of(XiniRuntimeCodes.STEP_LIMIT))
                        .isSameAs(ScriptFailure.Kind.STEP_LIMIT),
                () -> assertThat(ScriptFailure.Kind.of(XiniRuntimeCodes.CALL_DEPTH_LIMIT))
                        .isSameAs(ScriptFailure.Kind.DEPTH_LIMIT),
                () -> assertThat(ScriptFailure.Kind.of(XiniRuntimeCodes.ALLOCATION_LIMIT))
                        .isSameAs(ScriptFailure.Kind.ALLOCATION_LIMIT),
                () -> assertThat(ScriptFailure.Kind.of(XiniRuntimeCodes.OUTPUT_LIMIT))
                        .isSameAs(ScriptFailure.Kind.OUTPUT_LIMIT),
                () -> assertThat(ScriptFailure.Kind.of(XiniRuntimeCodes.DEADLINE))
                        .isSameAs(ScriptFailure.Kind.DEADLINE),
                () -> assertThat(ScriptFailure.Kind.of(XiniRuntimeCodes.CANCELLED))
                        .isSameAs(ScriptFailure.Kind.CANCELLED),
                () -> assertThat(ScriptFailure.Kind.of(XiniRuntimeCodes.NATIVE_STACK_EXHAUSTED))
                        .isSameAs(ScriptFailure.Kind.NATIVE_STACK),
                () -> assertThat(ScriptFailure.Kind.of(XiniRuntimeCodes.UNRESPONSIVE))
                        .isSameAs(ScriptFailure.Kind.UNRESPONSIVE),
                () -> assertThat(ScriptFailure.Kind.of(XiniRuntimeCodes.INTERNAL_FAILURE))
                        .isSameAs(ScriptFailure.Kind.INTERNAL),
                () -> assertThat(ScriptFailure.Kind.of(XiniRuntimeCodes.CHECK_FAILED))
                        .isSameAs(ScriptFailure.Kind.CHECK_FAILED),
                () -> assertThat(ScriptFailure.Kind.of(XiniRuntimeCodes.WRITE_REFUSED))
                        .isSameAs(ScriptFailure.Kind.WRITE_REFUSED),
                () -> assertThat(ScriptFailure.Kind.of(XiniRuntimeCodes.RETURNED_ERROR))
                        .isSameAs(ScriptFailure.Kind.RETURNED_ERROR));
    }

    @Test
    @DisplayName("foreign XINI codes are executor failures and framework codes are rejected")
    void classifiesCodeSpaces() {
        assertAll(
                () -> assertThat(ScriptFailure.Kind.of(XiniScriptCodes.UNKNOWN_TYPE))
                        .isSameAs(ScriptFailure.Kind.EXECUTOR),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ScriptFailure.Kind.of(ForeignDeclaration.VALUE))
                        .withMessage("a framework code is never the primary code: AN9999"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ScriptFailure.Kind.of(XiniRuntimeCodes.CONSTANT_FAILED))
                        .withMessage("a load-time constant diagnostic is not a run failure: XINI3024"),
                () -> assertThatNullPointerException().isThrownBy(() -> ScriptFailure.Kind.of(null))
                        .withMessage("code"));
    }

    @Test
    @DisplayName("memoisation policy is true only for traps and failures of host functions, never for a limit")
    void appliesMemoisationPolicy() {
        assertAll(
                () -> assertThat(List.of(
                        ScriptFailure.Kind.TRAP,
                        ScriptFailure.Kind.HOST_FUNCTION))
                        .allMatch(ScriptFailure.Kind::isMemoisable),
                () -> assertThat(List.of(
                        ScriptFailure.Kind.STEP_LIMIT,
                        ScriptFailure.Kind.DEPTH_LIMIT,
                        ScriptFailure.Kind.ALLOCATION_LIMIT,
                        ScriptFailure.Kind.OUTPUT_LIMIT,
                        ScriptFailure.Kind.DEADLINE,
                        ScriptFailure.Kind.CANCELLED,
                        ScriptFailure.Kind.NATIVE_STACK,
                        ScriptFailure.Kind.UNRESPONSIVE,
                        ScriptFailure.Kind.INTERNAL,
                        ScriptFailure.Kind.EXECUTOR,
                        ScriptFailure.Kind.CHECK_FAILED,
                        ScriptFailure.Kind.WRITE_REFUSED,
                        ScriptFailure.Kind.WRITE_NOT_GRANTED,
                        ScriptFailure.Kind.RETURNED_ERROR))
                        .noneMatch(ScriptFailure.Kind::isMemoisable));
    }

    @Test
    @DisplayName("a write the host did not grant has its own kind under the code of a refused write")
    void writeNotGranted() {
        final Diagnostic refused = diagnostic(XiniRuntimeCodes.WRITE_REFUSED, XiniRuntimeCodes.WRITE_REFUSED.message(
                Arg.code("path", "a.k"), Arg.text("reason", "the host did not grant writing it")));
        final ScriptFailure failure = ScriptFailure.writeNotGranted(refused);

        assertAll(
                () -> assertThat(failure.kind()).isSameAs(ScriptFailure.Kind.WRITE_NOT_GRANTED),
                () -> assertThat(failure.code()).isSameAs(XiniRuntimeCodes.WRITE_REFUSED),
                () -> assertThat(failure.redacted().kind()).isSameAs(ScriptFailure.Kind.WRITE_NOT_GRANTED),
                () -> assertThat(failure.withKeyChain(List.of(XiniPath.parse("a"))).kind())
                        .isSameAs(ScriptFailure.Kind.WRITE_NOT_GRANTED),
                () -> assertThat(failure).isNotEqualTo(ScriptFailure.of(XiniRuntimeCodes.WRITE_REFUSED, refused)),
                () -> assertThat(ScriptFailure.Kind.of(XiniRuntimeCodes.WRITE_REFUSED))
                        .isSameAs(ScriptFailure.Kind.WRITE_REFUSED),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ScriptFailure.writeNotGranted(
                        diagnostic(XiniRuntimeCodes.STEP_LIMIT, XiniRuntimeCodes.STEP_LIMIT.message(
                                Arg.number("limit", 1), Arg.text("path", "a"))))),
                () -> assertThatNullPointerException().isThrownBy(() -> ScriptFailure.writeNotGranted(null))
                        .withMessage("diagnostic"));
    }

    @Test
    @DisplayName("construction requires the identical diagnostic declaration")
    void validatesDiagnosticCodeIdentity() {
        final Diagnostic wrong = diagnostic(XiniRuntimeCodes.STEP_LIMIT,
                XiniRuntimeCodes.STEP_LIMIT.message(Arg.number("limit", 1), Arg.text("path", "a")));

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ScriptFailure.of(XiniRuntimeCodes.DEADLINE, wrong))
                        .withMessage("diagnostic code must be the supplied declaration"),
                () -> assertThatNullPointerException().isThrownBy(() -> ScriptFailure.of(null, wrong))
                        .withMessage("code"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ScriptFailure.of(XiniRuntimeCodes.DEADLINE, null))
                        .withMessage("diagnostic"));
    }

    @Test
    @DisplayName("key chains are bounded immutable snapshots in outermost-first order")
    void storesKeyChain() {
        final ScriptFailure base = failure(XiniRuntimeCodes.DIVISION_BY_ZERO,
                XiniRuntimeCodes.DIVISION_BY_ZERO.message());
        final List<XiniPath> input = new java.util.ArrayList<>(List.of(
                XiniPath.of("outer"), XiniPath.of("inner")));
        final ScriptFailure changed = base.withKeyChain(input);
        input.clear();

        assertAll(
                () -> assertThat(changed.keyChain())
                        .containsExactly(XiniPath.of("outer"), XiniPath.of("inner")),
                () -> assertThat(base.keyChain()).isEmpty(),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> base.withKeyChain(
                        Collections.nCopies(1_025, XiniPath.of("a"))))
                        .withMessage("keyChain must contain at most 1024 paths: 1025"),
                () -> assertThatNullPointerException().isThrownBy(() -> base.withKeyChain(null))
                        .withMessage("chain"),
                () -> assertThatNullPointerException().isThrownBy(() -> base.withKeyChain(
                        java.util.Arrays.asList(XiniPath.of("a"), null)))
                        .withMessage("chain[1]"));
    }

    @Test
    @DisplayName("returned errors alone may carry an error value")
    void validatesErrorValueKind() {
        final ScriptFailure returned = failure(XiniRuntimeCodes.RETURNED_ERROR,
                XiniRuntimeCodes.RETURNED_ERROR.message(
                        Arg.text("path", "deploy"), Arg.text("error", "offline")));
        final ScriptFailure trapped = failure(XiniRuntimeCodes.DIVISION_BY_ZERO,
                XiniRuntimeCodes.DIVISION_BY_ZERO.message());
        final XiniValue error = XiniValue.of("offline");

        assertAll(
                () -> assertThat(returned.withErrorValue(error).errorValue()).isSameAs(error),
                () -> assertThat(returned.withErrorValue(null).errorValue()).isNull(),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> trapped.withErrorValue(error))
                        .withMessage("an error value belongs only to RETURNED_ERROR"));
    }

    @Test
    @DisplayName("redaction keeps primary span and trace while dropping value-derived detail")
    @SuppressWarnings("CheckReturnValue")
    void redactsFailureDetail() {
        final String marker = "s3cr3t";
        final Span primary = Span.of(SourceId.of(0), 4, 8);
        final Span secondary = Span.of(SourceId.of(0), 10, 12);
        final TraceFrame frame = new TraceFrame(Message.text("f"), null);
        final Diagnostic diagnostic = Diagnostic.builder(XiniRuntimeCodes.RETURNED_ERROR,
                        XiniRuntimeCodes.RETURNED_ERROR.message(
                                Arg.text("path", "deploy"), Arg.text("error", marker)))
                .primary(primary, marker)
                .secondary(secondary, marker)
                .note(marker)
                .help(marker)
                .suggestReplace(secondary, "replacement", marker)
                .trace(frame)
                .build();
        final Throwable cause = new IllegalStateException(marker);
        final ScriptFailure original = ScriptFailure.of(XiniRuntimeCodes.RETURNED_ERROR, diagnostic)
                .withErrorValue(XiniValue.of(marker))
                .withCause(cause);

        final ScriptFailure redacted = original.redacted();

        assertAll(
                () -> assertThat(redacted.message()).isEqualTo("function returned an error"),
                () -> assertThat(redacted.diagnostic().anchorSpan()).isEqualTo(primary),
                () -> assertThat(redacted.diagnostic().labels()).hasSize(1),
                () -> assertThat(redacted.diagnostic().notes()).isEmpty(),
                () -> assertThat(redacted.diagnostic().suggestions()).isEmpty(),
                () -> assertThat(redacted.diagnostic().trace()).containsExactly(frame),
                () -> assertThat(redacted.guestStack()).containsExactly("f"),
                () -> assertThat(redacted.errorValue()).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(redacted.errorValue().text()).isEqualTo("***"),
                () -> assertThat(redacted.cause()).isNull(),
                () -> assertThat(redacted.causeType()).isEqualTo("java.lang.IllegalStateException"),
                () -> assertThat(redacted.isRedacted()).isTrue(),
                () -> assertThat(redacted.redacted()).isSameAs(redacted),
                () -> assertThat(redacted.toString()).doesNotContain(marker));
    }

    @Test
    @DisplayName("redaction remains safe when a value and cause are attached afterwards")
    void keepsRedactionAfterLaterAttachments() {
        final String marker = "s3cr3t";
        final ScriptFailure redacted = failure(XiniRuntimeCodes.RETURNED_ERROR,
                XiniRuntimeCodes.RETURNED_ERROR.message(Arg.text("path", "deploy"), Arg.text("error", marker)))
                .redacted()
                .withErrorValue(XiniValue.of(marker))
                .withCause(new IllegalStateException(marker));

        assertAll(
                () -> assertThat(redacted.isRedacted()).isTrue(),
                () -> assertThat(redacted.errorValue()).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(redacted.errorValue().text()).isEqualTo("***"),
                () -> assertThat(redacted.cause()).isNull(),
                () -> assertThat(redacted.causeType()).isEqualTo("java.lang.IllegalStateException"),
                () -> assertThat(redacted.withCause(null).causeType()).isNull());
    }

    @Test
    @DisplayName("redaction preserves the diagnostic severity")
    void preservesDiagnosticSeverity() {
        final Diagnostic warning = Diagnostic.builder(Severity.WARNING, Message.text("warning"))
                .code(XiniRuntimeCodes.DIVISION_BY_ZERO)
                .build();

        final ScriptFailure redacted = ScriptFailure.of(XiniRuntimeCodes.DIVISION_BY_ZERO, warning).redacted();

        assertThat(redacted.diagnostic().severity()).isSameAs(Severity.WARNING);
    }

    @Test
    @DisplayName("equality ignores causes and hash includes every other field")
    void hasStructuralValueSemantics() {
        final ScriptFailure baseline = failure(XiniRuntimeCodes.DIVISION_BY_ZERO,
                XiniRuntimeCodes.DIVISION_BY_ZERO.message())
                .withKeyChain(List.of(XiniPath.of("a")))
                .withCause(new IllegalStateException("first"));
        final ScriptFailure equal = failure(XiniRuntimeCodes.DIVISION_BY_ZERO,
                XiniRuntimeCodes.DIVISION_BY_ZERO.message())
                .withKeyChain(List.of(XiniPath.of("a")))
                .withCause(new IllegalArgumentException("second"));
        final ScriptFailure differentChain = equal.withKeyChain(List.of(XiniPath.of("b")));

        assertAll(
                () -> assertThat(baseline).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(baseline).isNotEqualTo(null),
                () -> assertThat(baseline).isNotEqualTo(differentChain),
                () -> assertThat(baseline.hashCode()).isNotEqualTo(differentChain.hashCode()),
                () -> assertThat(baseline.cause()).isNotSameAs(equal.cause()),
                () -> assertThat(baseline.causeType()).isEqualTo("java.lang.IllegalStateException"),
                () -> assertThat(equal.causeType()).isEqualTo("java.lang.IllegalArgumentException"));
    }

    @Test
    @DisplayName("string form omits value-bearing message arguments")
    void omitsMessageArguments() {
        final String marker = "s3cr3t";
        final ScriptFailure failure = failure(XiniRuntimeCodes.CONVERSION_FAILED,
                XiniRuntimeCodes.CONVERSION_FAILED.message(Arg.text("value", marker), Arg.text("type", "int")));

        assertThat(failure).hasToString("ScriptFailure[XINI3006 TRAP: failed conversion in a script]")
                .asString().doesNotContain(marker);
    }

    /**
     * Supplies a declaration from the framework code space to exercise space rejection despite framework runtime codes
     * implementing only the narrower diagnostic-code interface.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum ForeignDeclaration implements CodeDeclaration {
        /**
         * Sole foreign declaration.
         */
        VALUE(CodeSpec.of("AN9999", Severity.ERROR, "foreign test code"));

        /**
         * Immutable declaration metadata.
         */
        @NotNull
        private final CodeSpec spec;

        /**
         * Stores declaration metadata.
         *
         * @param spec declaration specification
         */
        ForeignDeclaration(@NotNull final CodeSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns declaration metadata.
         *
         * @return the immutable specification
         */
        @NotNull
        @Override
        public CodeSpec spec() {
            return this.spec;
        }

        /**
         * Returns the framework runtime code space.
         *
         * @return framework runtime space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return RuntimeCodes.STEP_LIMIT_EXCEEDED.space();
        }

        /**
         * Returns the stable foreign id.
         *
         * @return the declaration's stable id
         */
        @NotNull
        @Override
        public String toString() {
            return this.spec.id();
        }
    }

    /**
     * Builds one code-bearing diagnostic with no labels.
     *
     * @param code primary runtime declaration
     * @param message bound message
     * @return immutable diagnostic
     */
    @NotNull
    private static Diagnostic diagnostic(@NotNull final XiniRuntimeCodes code, @NotNull final Message message) {
        return Diagnostic.builder(code, message).build();
    }

    /**
     * Builds one failed-run value with no optional state.
     *
     * @param code primary runtime declaration
     * @param message bound message
     * @return immutable failure
     */
    @NotNull
    private static ScriptFailure failure(@NotNull final XiniRuntimeCodes code, @NotNull final Message message) {
        return ScriptFailure.of(code, diagnostic(code, message));
    }
}
