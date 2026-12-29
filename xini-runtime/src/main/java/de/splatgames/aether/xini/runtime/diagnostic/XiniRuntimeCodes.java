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

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpec;
import de.splatgames.aether.nodes.diagnostic.code.LintInfo;
import de.splatgames.aether.xini.script.diagnostic.XiniScriptCodes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Declares stable diagnostics for script execution, limits and host boundaries.
 *
 * <p>Identifiers, severities, summaries and templates are stable API. Every user-visible failed run uses one of these
 * declarations or another declaration in the same XINI code space; a framework code may appear only in a diagnostic
 * note. {@link #INTERNAL_FAILURE} is a bug diagnostic for a defect that escapes a run boundary. All other declarations
 * have error severity.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * <h2>Explanation lookup</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=explainRuntimeCode :
 * final String explanation = XiniRuntimeCodes.DIVISION_BY_ZERO.space()
 *         .explanation(XiniRuntimeCodes.DIVISION_BY_ZERO);
 * return explanation.startsWith("# XINI3002");
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Enum constants and their declaration metadata are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniTrap
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniRuntimeCodes implements CodeDeclaration {
    /**
     * Reports overflow of checked integer arithmetic.
     */
    INTEGER_OVERFLOW(CodeSpec.of("XINI3001", Severity.ERROR, "integer overflow in a script",
            "{type} overflow in {op}")),
    /**
     * Reports integer or real division by zero.
     */
    DIVISION_BY_ZERO(CodeSpec.of("XINI3002", Severity.ERROR, "division by zero in a script", "division by zero")),
    /**
     * Reports a shift count outside the operand width.
     */
    SHIFT_OUT_OF_RANGE(CodeSpec.of("XINI3003", Severity.ERROR, "shift count out of range in a script",
            "shift count {count} out of range for {type}")),
    /**
     * Reports a list, string or tuple index outside its value.
     */
    INDEX_OUT_OF_RANGE(CodeSpec.of("XINI3004", Severity.ERROR, "index out of range in a script",
            "index {index} out of range for length {length}")),
    /**
     * Reports a lookup of a key absent from a script map.
     */
    KEY_NOT_IN_MAP(CodeSpec.of("XINI3005", Severity.ERROR, "missing map key in a script",
            "key {key} is not in the map")),
    /**
     * Reports a checked value conversion that cannot preserve the value.
     */
    CONVERSION_FAILED(CodeSpec.of("XINI3006", Severity.ERROR, "failed conversion in a script",
            "{value} cannot be converted to {type}")),
    /**
     * Reports an operation that requires the value of an absent optional or of a failed result.
     *
     * <p>The argument {@code detail} is empty, or a colon, a space and the text the script gives for this case.
     */
    ABSENT_VALUE(CodeSpec.of("XINI3007", Severity.ERROR, "absent value unwrapped in a script",
            "{method} on an absent value{detail}")),
    /**
     * Reports an error result that reaches a computed value without handling.
     */
    UNHANDLED_ERROR(CodeSpec.of("XINI3008", Severity.ERROR, "unhandled error in a computed value",
            "unhandled error in computed value {path}: {error}")),
    /**
     * Reports an explicit script failure operation.
     */
    EXPLICIT_FAILURE(CodeSpec.of("XINI3009", Severity.ERROR, "explicit failure in a script", "{message}")),
    /**
     * Reports a dynamic dependency cycle between computed values.
     */
    EVALUATION_CYCLE(CodeSpec.of("XINI3010", Severity.ERROR, "evaluation cycle between computed values",
            "{path} needs its own value: {chain}")),
    /**
     * Reports exhaustion of the deterministic work-step limit.
     */
    STEP_LIMIT(CodeSpec.of("XINI3011", Severity.ERROR, "script step limit exceeded",
            "step limit of {limit} exceeded while evaluating {path}")),
    /**
     * Reports exhaustion of the deterministic guest call-depth limit.
     */
    CALL_DEPTH_LIMIT(CodeSpec.of("XINI3012", Severity.ERROR, "script call depth limit exceeded",
            "call depth limit of {limit} exceeded")),
    /**
     * Reports exhaustion of allocation units or the value-length limit.
     */
    ALLOCATION_LIMIT(CodeSpec.of("XINI3013", Severity.ERROR, "script allocation or length limit exceeded",
            "allocation limit exceeded ({detail})")),
    /**
     * Reports attempted output beyond the fixed output limit.
     */
    OUTPUT_LIMIT(CodeSpec.of("XINI3014", Severity.ERROR, "script output limit exceeded",
            "output limit of {limit} characters exceeded")),
    /**
     * Reports expiration of the elapsed-time backstop.
     */
    DEADLINE(CodeSpec.of("XINI3015", Severity.ERROR, "script deadline exceeded",
            "deadline of {duration} exceeded while evaluating {path}")),
    /**
     * Reports host or caller cancellation of evaluation.
     */
    CANCELLED(CodeSpec.of("XINI3016", Severity.ERROR, "script evaluation cancelled",
            "evaluation of {path} was cancelled")),
    /**
     * Reports native stack exhaustion before the guest depth limit.
     */
    NATIVE_STACK_EXHAUSTED(CodeSpec.of("XINI3017", Severity.ERROR, "native stack exhausted by a script",
            "evaluation of {path} nests too deeply")),
    /**
     * Reports a host function that throws or returns an outcome outside its declared result type.
     */
    HOST_FUNCTION_FAILED(CodeSpec.of("XINI3018", Severity.ERROR, "host function failed",
            "host function {name} failed: {reason}")),
    /**
     * Reports a dynamic read of a computed key from a file whose scripts do not run.
     */
    SCRIPT_DENIED(CodeSpec.of("XINI3019", Severity.ERROR, "dynamic read of a script that does not run",
            "{path} is a script in a file where scripts do not run")),
    /**
     * Reports a non-secret body dynamically reading a secret key.
     */
    SECRET_READ(CodeSpec.of("XINI3020", Severity.ERROR, "dynamic read of a secret key",
            "{path} is secret and cannot be read from a value that is not `secret`")),
    /**
     * Reports a key write of a mutating function that is refused, because its file cannot be written or because the
     * host did not grant it; {@code reason} is one of a closed set of texts that XINI writes.
     */
    WRITE_REFUSED(CodeSpec.of("XINI3021", Severity.ERROR, "key write refused",
            "cannot write {path}: {reason}")),
    /**
     * Reports a configuration check that failed during load or transaction validation.
     */
    CHECK_FAILED(CodeSpec.of("XINI3022", Severity.ERROR, "check failed", "check {path} failed: {message}")),
    /**
     * Reports guest code that ignores cancellation past the executor grace period.
     */
    UNRESPONSIVE(CodeSpec.of("XINI3023", Severity.ERROR, "script evaluation unresponsive",
            "evaluation of {path} did not respond to cancellation")),
    /**
     * Reports a file constant that traps during load-time evaluation.
     */
    CONSTANT_FAILED(CodeSpec.of("XINI3024", Severity.ERROR, "constant could not be evaluated",
            "constant {name} could not be evaluated: {trap}")),
    /**
     * Reports a function's declared error outcome at the host boundary.
     */
    RETURNED_ERROR(CodeSpec.of("XINI3025", Severity.ERROR, "function returned an error",
            "function {path} returned an error: {error}")),
    /**
     * Reports an unexpected internal defect escaping script evaluation.
     */
    INTERNAL_FAILURE(CodeSpec.of("XINI3026", Severity.BUG, "internal error during script evaluation",
            "evaluation of {path} failed with an internal error")),
    /**
     * Reports a script that did not run because another evaluation or change of the configuration did not end in time.
     */
    HELD_UP(CodeSpec.of("XINI3027", Severity.ERROR, "configuration busy for too long",
            "{path} did not run: another evaluation or change of the configuration did not end within {duration}"));

    /**
     * Immutable declaration metadata.
     */
    @NotNull
    private final CodeSpec spec;

    /**
     * Optional lint metadata; every runtime declaration uses {@code null}.
     */
    @Nullable
    private final LintInfo lint;

    /**
     * Stores one non-lint declaration.
     *
     * @param spec declaration metadata
     * @throws NullPointerException if {@code spec} is {@code null}
     */
    XiniRuntimeCodes(@NotNull final CodeSpec spec) {
        this(spec, null);
    }

    /**
     * Stores declaration metadata and optional lint policy.
     *
     * @param spec declaration metadata
     * @param lint lint policy, or {@code null}
     * @throws NullPointerException if {@code spec} is {@code null}
     */
    XiniRuntimeCodes(@NotNull final CodeSpec spec, @Nullable final LintInfo lint) {
        this.spec = Objects.requireNonNull(spec, "spec");
        this.lint = lint;
    }

    /**
     * Returns immutable declaration metadata.
     *
     * @return configured specification
     */
    @NotNull
    @Override
    public CodeSpec spec() {
        return this.spec;
    }

    /**
     * Returns the one XINI code space.
     *
     * <p>The space is reached through a script-layer declaration because the runtime layer has no dependency on the
     * syntax layer that owns the space.
     *
     * @return the shared XINI code space
     */
    @NotNull
    @Override
    public CodeSpace space() {
        return XiniScriptCodes.UNKNOWN_TYPE.space();
    }

    /**
     * Returns configurable lint policy.
     *
     * @return {@code null} for every declaration
     */
    @Nullable
    @Override
    public LintInfo lint() {
        return this.lint;
    }

    /**
     * Returns the stable wire identifier.
     *
     * @return configured id
     */
    @NotNull
    @Override
    public String toString() {
        return this.spec.id();
    }
}
