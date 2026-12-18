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

package de.splatgames.aether.xini.internal.read;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.xini.model.diagnostic.XiniOverrideCodes;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Applies the facade's narrow diagnostic-only override leniency rule.
 *
 * <p>The model has already selected winners when this utility runs. Only errors reporting that an override grant
 * refused a lower layer are changed; values and every other diagnostic remain untouched.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class OverrideLeniency {

    /**
     * Override-refusal identifiers lowered by the facade option.
     */
    @NotNull
    private static final Set<String> LENIENT_CODES = Set.of(XiniOverrideCodes.NOT_OPEN.spec().id(),
            XiniOverrideCodes.OVERRIDE_REQUIRED.spec().id(), XiniOverrideCodes.NOT_PERMITTED.spec().id());

    /**
     * Prevents construction of the static diagnostic utility.
     *
     * @throws AssertionError always
     */
    private OverrideLeniency() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports whether a diagnostic is still an error once leniency applies.
     *
     * @param diagnostic diagnostic of the model or of the script check
     * @param lenient whether refused overrides are warnings
     * @return {@code true} if the diagnostic is an error that leniency does not lower
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     */
    @Contract(pure = true)
    public static boolean blocks(@NotNull final Diagnostic diagnostic, final boolean lenient) {
        Objects.requireNonNull(diagnostic, "diagnostic");
        if (!diagnostic.severity().isError()) {
            return false;
        }
        return !lenient || diagnostic.severity() != Severity.ERROR || !LENIENT_CODES.contains(diagnostic.code().id());
    }

    /**
     * Applies leniency without a caller cancellation token.
     *
     * @param diagnostics diagnostics in model order
     * @param lenient whether refused overrides are warnings
     * @return the original list when strict, otherwise an immutable transformed copy
     * @throws NullPointerException if {@code diagnostics} or an element is {@code null}
     */
    @NotNull
    @Contract(value = "_, false -> param1", pure = true)
    public static List<Diagnostic> apply(@NotNull final List<Diagnostic> diagnostics, final boolean lenient) {
        return apply(diagnostics, lenient, Cancellation.NONE);
    }

    /**
     * Applies leniency while observing cooperative cancellation for every diagnostic.
     *
     * @param diagnostics diagnostics in model order
     * @param lenient whether refused overrides are warnings
     * @param cancellation cooperative cancellation token
     * @return the original list when strict, otherwise an immutable transformed copy
     * @throws NullPointerException if a reference argument or diagnostic is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static List<Diagnostic> apply(@NotNull final List<Diagnostic> diagnostics, final boolean lenient,
                                         @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        if (!lenient) {
            return diagnostics;
        }
        final List<Diagnostic> result = new ArrayList<>(diagnostics.size());
        for (final Diagnostic diagnostic : diagnostics) {
            cancellation.checkCancelled();
            final Diagnostic checked = Objects.requireNonNull(diagnostic, "diagnostics element");
            if (checked.severity() == Severity.ERROR && LENIENT_CODES.contains(checked.code().id())) {
                result.add(checked.withSeverity(Severity.WARNING));
            } else {
                result.add(checked);
            }
        }
        return List.copyOf(result);
    }
}
