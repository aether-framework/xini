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

package de.splatgames.aether.xini.runtime.diagnostic;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.GuestCallSite;
import de.splatgames.aether.nodes.runtime.GuestStackTrace;
import de.splatgames.aether.nodes.runtime.code.Codes;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import de.splatgames.aether.nodes.runtime.frame.SlotScope;
import de.splatgames.aether.nodes.runtime.code.ObjectCode;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies stackless XINI traps and guest-frame capture.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniTrapTest {

    @Test
    @DisplayName("a trap captures nested guest frames before calls unwind")
    void capturesNestedGuestFrames() {
        final ExecutionContext context = ExecutionContext.builder().build();
        final ObjectCode body = (ignoredFrame, activeContext) -> {
            throw XiniTrap.of(activeContext, XiniRuntimeCodes.DIVISION_BY_ZERO);
        };
        final ObjectCode nested = Codes.call(new GuestCallSite("g", null),
                Codes.call(new GuestCallSite("f", null), body));

        final Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(
                () -> nested.execute(frame(), context));

        assertThat(thrown).isInstanceOf(XiniTrap.class);
        final XiniTrap trap = (XiniTrap) thrown;
        assertAll(
                () -> assertThat(trap.guestStack().frames())
                        .extracting(frame -> frame.functionName())
                        .containsExactly("f", "g", "<main>"),
                () -> assertThat(trap.location()).isNull(),
                () -> assertThat(context.depth()).isZero());
    }

    @Test
    @DisplayName("boundary failures cannot be constructed as language traps")
    void rejectsNonTrapCodes() {
        final List<XiniRuntimeCodes> codes = List.of(
                XiniRuntimeCodes.STEP_LIMIT,
                XiniRuntimeCodes.CALL_DEPTH_LIMIT,
                XiniRuntimeCodes.OUTPUT_LIMIT,
                XiniRuntimeCodes.DEADLINE,
                XiniRuntimeCodes.CANCELLED,
                XiniRuntimeCodes.NATIVE_STACK_EXHAUSTED,
                XiniRuntimeCodes.UNRESPONSIVE,
                XiniRuntimeCodes.CONSTANT_FAILED,
                XiniRuntimeCodes.RETURNED_ERROR,
                XiniRuntimeCodes.INTERNAL_FAILURE);

        assertThat(codes).allSatisfy(code -> assertThatIllegalArgumentException()
                .isThrownBy(() -> new XiniTrap(code, code.message(arguments(code)), GuestStackTrace.empty()))
                .withMessage("not a language trap code: " + code.id()));
    }

    @Test
    @DisplayName("the trap whitelist includes only value and environment traps")
    void classifiesTrapCodes() {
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
                        XiniRuntimeCodes.ALLOCATION_LIMIT,
                        XiniRuntimeCodes.HOST_FUNCTION_FAILED,
                        XiniRuntimeCodes.SCRIPT_DENIED,
                        XiniRuntimeCodes.SECRET_READ,
                        XiniRuntimeCodes.WRITE_REFUSED,
                        XiniRuntimeCodes.CHECK_FAILED))
                        .allMatch(XiniTrap::isTrapCode),
                () -> assertThat(List.of(
                        XiniRuntimeCodes.STEP_LIMIT,
                        XiniRuntimeCodes.CALL_DEPTH_LIMIT,
                        XiniRuntimeCodes.OUTPUT_LIMIT,
                        XiniRuntimeCodes.DEADLINE,
                        XiniRuntimeCodes.CANCELLED,
                        XiniRuntimeCodes.NATIVE_STACK_EXHAUSTED,
                        XiniRuntimeCodes.UNRESPONSIVE,
                        XiniRuntimeCodes.CONSTANT_FAILED,
                        XiniRuntimeCodes.RETURNED_ERROR,
                        XiniRuntimeCodes.INTERNAL_FAILURE))
                        .noneMatch(XiniTrap::isTrapCode));
    }

    @Test
    @DisplayName("Java stack, suppression and argument-bearing messages do not leak")
    void remainsStacklessAndSecretSafe() {
        final String marker = "s3cr3t";
        final IllegalStateException cause = new IllegalStateException(marker);
        final XiniTrap trap = new XiniTrap(XiniRuntimeCodes.CONVERSION_FAILED,
                XiniRuntimeCodes.CONVERSION_FAILED.message(
                        Arg.text("value", marker), Arg.type("type", "int")), GuestStackTrace.empty(), cause);

        trap.addSuppressed(new IllegalArgumentException(marker));

        assertAll(
                () -> assertThat(trap.getStackTrace()).isEmpty(),
                () -> assertThat(trap.fillInStackTrace()).isSameAs(trap),
                () -> assertThat(trap.getSuppressed()).isEmpty(),
                () -> assertThat(trap.getCause()).isSameAs(cause),
                () -> assertThat(trap.getMessage())
                        .isEqualTo("XINI3006: failed conversion in a script").doesNotContain(marker),
                () -> assertThat(trap.toString())
                        .isEqualTo("XiniTrap[XINI3006: failed conversion in a script]").doesNotContain(marker),
                () -> assertThat(trap.trapMessage().toPlainString()).contains(marker));
    }

    @Test
    @DisplayName("construction and factories reject null and mismatched arguments")
    void rejectsInvalidArguments() {
        final ExecutionContext context = ExecutionContext.builder().build();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new XiniTrap(
                        null, XiniRuntimeCodes.DIVISION_BY_ZERO.message(), GuestStackTrace.empty())),
                () -> assertThatNullPointerException().isThrownBy(() -> new XiniTrap(
                        XiniRuntimeCodes.DIVISION_BY_ZERO, null, GuestStackTrace.empty())),
                () -> assertThatNullPointerException().isThrownBy(() -> new XiniTrap(
                        XiniRuntimeCodes.DIVISION_BY_ZERO,
                        XiniRuntimeCodes.DIVISION_BY_ZERO.message(), null)),
                () -> assertThatNullPointerException().isThrownBy(() -> XiniTrap.of(
                        null, XiniRuntimeCodes.DIVISION_BY_ZERO)),
                () -> assertThatNullPointerException().isThrownBy(() -> XiniTrap.of(context, null)),
                () -> assertThatThrownBy(() -> XiniTrap.of(context, XiniRuntimeCodes.CONVERSION_FAILED,
                        Arg.text("value", "7")))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("type"));
    }

    @Test
    @DisplayName("serialization falls back to summary message and an empty guest stack")
    void serializesSafeState() throws IOException, ClassNotFoundException {
        final XiniTrap original = new XiniTrap(XiniRuntimeCodes.EXPLICIT_FAILURE,
                XiniRuntimeCodes.EXPLICIT_FAILURE.message(Arg.text("message", "s3cr3t")),
                GuestStackTrace.empty());

        final XiniTrap restored = roundTrip(original);

        assertAll(
                () -> assertThat(restored.code()).isSameAs(XiniRuntimeCodes.EXPLICIT_FAILURE),
                () -> assertThat(restored.trapMessage().toPlainString()).isEqualTo("explicit failure in a script"),
                () -> assertThat(restored.guestStack()).isSameAs(GuestStackTrace.empty()),
                () -> assertThat(restored.location()).isNull(),
                () -> assertThat(restored.toString()).doesNotContain("s3cr3t"));
    }

    @Test
    @DisplayName("an attached location wins over the innermost frame and the first attached one stays")
    void keepsTheFirstAttachedLocation() {
        final Span first = Span.of(0, 1, 3);
        final Span second = Span.of(0, 2, 3);
        final IllegalStateException cause = new IllegalStateException("host");
        final ExecutionContext context = ExecutionContext.builder().build();
        final XiniTrap original = new XiniTrap(XiniRuntimeCodes.EXPLICIT_FAILURE,
                XiniRuntimeCodes.EXPLICIT_FAILURE.message(Arg.text("message", "stop")),
                context.captureStackTrace(), cause);

        final XiniTrap located = original.at(first);

        assertAll(
                () -> assertThat(original.location()).isNull(),
                () -> assertThat(located.location()).isSameAs(first),
                () -> assertThat(located.at(second)).isSameAs(located),
                () -> assertThat(located.code()).isSameAs(XiniRuntimeCodes.EXPLICIT_FAILURE),
                () -> assertThat(located.trapMessage()).isSameAs(original.trapMessage()),
                () -> assertThat(located.guestStack()).isSameAs(original.guestStack()),
                () -> assertThat(located.getCause()).isSameAs(cause),
                () -> assertThat(located.getStackTrace()).isEmpty(),
                () -> assertThatNullPointerException().isThrownBy(() -> original.at(null)));
    }

    @Test
    @DisplayName("serialization drops an attached location")
    void dropsTheAttachedLocationOnSerialization() throws IOException, ClassNotFoundException {
        final XiniTrap original = new XiniTrap(XiniRuntimeCodes.DIVISION_BY_ZERO,
                XiniRuntimeCodes.DIVISION_BY_ZERO.message(), GuestStackTrace.empty())
                .at(Span.of(0, 1, 3));

        final XiniTrap restored = roundTrip(original);

        assertAll(
                () -> assertThat(restored.code()).isSameAs(XiniRuntimeCodes.DIVISION_BY_ZERO),
                () -> assertThat(restored.location()).isNull());
    }

    /**
     * Supplies valid placeholder arguments for one rejected non-trap declaration.
     *
     * @param code declaration to bind
     * @return exactly the arguments required by its template
     */
    @NotNull
    private static Arg[] arguments(@NotNull final XiniRuntimeCodes code) {
        return switch (code) {
            case STEP_LIMIT -> new Arg[]{Arg.number("limit", 1), Arg.text("path", "a")};
            case CALL_DEPTH_LIMIT -> new Arg[]{Arg.number("limit", 1)};
            case OUTPUT_LIMIT -> new Arg[]{Arg.number("limit", 0)};
            case DEADLINE -> new Arg[]{Arg.text("duration", "PT1S"), Arg.text("path", "a")};
            case CANCELLED, NATIVE_STACK_EXHAUSTED, UNRESPONSIVE, INTERNAL_FAILURE ->
                    new Arg[]{Arg.text("path", "a")};
            case CONSTANT_FAILED -> new Arg[]{Arg.text("name", "a"), Arg.text("trap", "failed")};
            case RETURNED_ERROR -> new Arg[]{Arg.text("path", "a"), Arg.text("error", "failed")};
            default -> throw new AssertionError("unexpected accepted trap code: " + code);
        };
    }

    /**
     * Creates a sealed zero-slot frame for code execution.
     *
     * @return a fresh frame
     */
    @NotNull
    private static Frame frame() {
        final SlotScope scope = SlotScope.function("test");
        scope.close();
        return new Frame(scope.layout(), null);
    }

    /**
     * Serializes and deserializes one trap entirely in memory.
     *
     * @param trap trap to copy
     * @return the deserialized copy
     * @throws IOException if in-memory serialization fails
     * @throws ClassNotFoundException if the current runtime cannot resolve the trap class
     */
    @NotNull
    private static XiniTrap roundTrip(@NotNull final XiniTrap trap) throws IOException, ClassNotFoundException {
        final byte[] bytes;
        try (ByteArrayOutputStream buffer = new ByteArrayOutputStream();
             ObjectOutputStream output = new ObjectOutputStream(buffer)) {
            output.writeObject(trap);
            output.flush();
            bytes = buffer.toByteArray();
        }
        try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
            return (XiniTrap) input.readObject();
        }
    }
}
