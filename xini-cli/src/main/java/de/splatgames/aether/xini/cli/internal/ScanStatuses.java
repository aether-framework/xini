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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.driver.DriverCodes;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.Set;

/**
 * Maps what the scan of the operands reports to the exit status, the same way for every command.
 *
 * <p>An operand that names nothing, or whose metadata or directory cannot be read, is
 * {@link ExitStatus#UNREADABLE}. Every other error of the scan is about an operand the command does not take, such as
 * a file outside the working directory or a named pipe, and is {@link ExitStatus#USAGE}, as the compiler driver counts
 * it for {@code check} and {@code export}. When both occur, {@link ExitStatus#worst(ExitStatus)} keeps
 * {@link ExitStatus#UNREADABLE}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class ScanStatuses {

    /**
     * Identifiers of the scan errors that mean a missing or unreadable input.
     */
    @NotNull
    private static final Set<String> UNREADABLE = Set.of(DriverCodes.INPUT_NOT_FOUND.id(),
            DriverCodes.UNREADABLE_INPUT.id());

    /**
     * Identifiers of the errors that the scan of the operands reports.
     */
    @NotNull
    private static final Set<String> SCAN = Set.of(DriverCodes.INPUT_NOT_FOUND.id(),
            DriverCodes.INPUT_NOT_FILE_OR_DIRECTORY.id(), DriverCodes.INVALID_GLOB.id(),
            DriverCodes.DUPLICATE_UNIT_FILE.id(), DriverCodes.INPUT_OUTSIDE_ROOT.id(),
            DriverCodes.UNREADABLE_INPUT.id(), DriverCodes.INVALID_UNIT_NAME.id(), DriverCodes.TOO_MANY_UNITS.id());

    /**
     * Prevents construction of the static helper.
     *
     * @throws AssertionError always
     */
    private ScanStatuses() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the status of one error that the scan of the operands reported.
     *
     * @param error an error of the scan
     * @return {@link ExitStatus#UNREADABLE} for an input that is missing or cannot be read, otherwise
     *         {@link ExitStatus#USAGE}
     * @throws NullPointerException if {@code error} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static ExitStatus of(@NotNull final Diagnostic error) {
        final DiagnosticCode code = Objects.requireNonNull(error, "error").code();
        return code != null && UNREADABLE.contains(code.id()) ? ExitStatus.UNREADABLE : ExitStatus.USAGE;
    }

    /**
     * Reports whether a diagnostic says that an input does not exist.
     *
     * @param diagnostic a diagnostic
     * @return whether its code is that of a missing input
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isMissing(@NotNull final Diagnostic diagnostic) {
        return has(Objects.requireNonNull(diagnostic, "diagnostic"), DriverCodes.INPUT_NOT_FOUND.id());
    }

    /**
     * Reports whether a diagnostic is one the scan of the operands reports.
     *
     * @param diagnostic a diagnostic
     * @return whether its code is one of the scan
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isOfScan(@NotNull final Diagnostic diagnostic) {
        final DiagnosticCode code = Objects.requireNonNull(diagnostic, "diagnostic").code();
        return code != null && SCAN.contains(code.id());
    }

    /**
     * Reports whether a diagnostic carries a code.
     *
     * @param diagnostic a diagnostic
     * @param id the identifier of the code
     * @return whether the diagnostic has a code with that identifier
     */
    private static boolean has(@NotNull final Diagnostic diagnostic, @NotNull final String id) {
        final DiagnosticCode code = diagnostic.code();
        return code != null && id.equals(code.id());
    }
}
