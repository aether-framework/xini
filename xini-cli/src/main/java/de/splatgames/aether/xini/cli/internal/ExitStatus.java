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

package de.splatgames.aether.xini.cli.internal;

import de.splatgames.aether.nodes.driver.ExitCode;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * The exit statuses of every {@code xini} command, in one table.
 *
 * <p>Each command returns one of these statuses and no other number. The meaning of a status is the same for every
 * command; only {@link #FINDINGS} depends on what the command reports: errors for {@code check} and {@code export}, a
 * file that would change for {@code format --check}, a refusal for {@code migrate}, a code without explanation text
 * for {@code explain}. A file that a command must read but that has errors and does not load is
 * {@link #INPUT_ERRORS} in {@code format} and {@code migrate}, whose result is not a verdict about errors.
 *
 * <p>When a run meets several conditions, {@link #worst(ExitStatus)} keeps the one of greater precedence. The
 * precedence follows {@link ExitCode#worst(ExitCode)} of the compiler driver, with {@link #INPUT_ERRORS} between
 * {@link #FINDINGS} and {@link #USAGE}; the numbers do not define it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public enum ExitStatus {

    /**
     * Success, nothing to report.
     */
    SUCCESS(0, 0),

    /**
     * The command's result: errors found, a file that would change, or a refusal.
     */
    FINDINGS(1, 1),

    /**
     * A usage error, or no file found to work on.
     */
    USAGE(2, 3),

    /**
     * A file is missing or cannot be read or written.
     */
    UNREADABLE(3, 5),

    /**
     * An internal error of XINI.
     */
    INTERNAL_ERROR(4, 6),

    /**
     * A file has errors and does not load, in a command whose result is not a verdict about errors.
     */
    INPUT_ERRORS(5, 2),

    /**
     * The run was cancelled.
     */
    CANCELLED(130, 4);

    /**
     * The process status.
     */
    private final int code;

    /**
     * The precedence when statuses combine.
     */
    private final int rank;

    /**
     * Creates a status.
     *
     * @param code the process status
     * @param rank the precedence when statuses combine
     */
    ExitStatus(final int code, final int rank) {
        this.code = code;
        this.rank = rank;
    }

    /**
     * Returns the process status.
     *
     * @return an integer from {@code 0} through {@code 255}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = 255) int code() {
        return this.code;
    }

    /**
     * Returns the status of greater precedence.
     *
     * @param other the status to combine with this one
     * @return this status when its precedence is at least the other's, otherwise {@code other}
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public ExitStatus worst(@NotNull final ExitStatus other) {
        Objects.requireNonNull(other, "other");
        return this.rank >= other.rank ? this : other;
    }

    /**
     * Returns the status of a compiler-driver result, which {@code check} and {@code export} return unchanged.
     *
     * @param driven the driver's status
     * @return the status with the same number
     * @throws NullPointerException if {@code driven} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static ExitStatus of(@NotNull final ExitCode driven) {
        return switch (Objects.requireNonNull(driven, "driven")) {
            case SUCCESS -> SUCCESS;
            case COMPILATION_FAILED -> FINDINGS;
            case USAGE -> USAGE;
            case ENVIRONMENT -> UNREADABLE;
            case INTERNAL_ERROR -> INTERNAL_ERROR;
            case CANCELLED -> CANCELLED;
        };
    }
}
