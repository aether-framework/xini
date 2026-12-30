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

package de.splatgames.aether.xini.model.secret;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Decides whether a failed load may show its diagnostics only as summaries, and builds those summaries.
 *
 * <p>Every method answers as the same method of {@link SecretReports}, which has taken the place of this type.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
 */
@ApiStatus.Internal
@Deprecated(since = "0.2.0", forRemoval = true)
public final class SecretSummaries {

    /**
     * Prevents construction of the utility class.
     */
    private SecretSummaries() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns whether the diagnostics of a load may only be shown as summaries.
     *
     * @param graph source graph of the load, complete or failed
     * @param diagnostics every diagnostic the view shows of the load
     * @param cancellation cooperative cancellation token
     * @return whether the load fails and counts as writing a secret
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    public static boolean summarise(@NotNull final XiniSourceGraph graph,
                                    @NotNull final DiagnosticList diagnostics,
                                    @NotNull final Cancellation cancellation) {
        return SecretReports.summarise(graph, diagnostics, cancellation);
    }

    /**
     * Returns whether a load writes a secret anywhere, in an active or an inactive part of any of its files.
     *
     * @param graph source graph of the load, complete or failed
     * @param diagnostics diagnostics of the load
     * @param cancellation cooperative cancellation token
     * @return whether a {@code secret} modifier is written or proposed by the parser
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    public static boolean writtenSecret(@NotNull final XiniSourceGraph graph,
                                        @NotNull final DiagnosticList diagnostics,
                                        @NotNull final Cancellation cancellation) {
        return SecretReports.writtenSecret(graph, diagnostics, cancellation);
    }

    /**
     * Returns whether an unknown-modifier diagnostic, or its inactive-branch copy, proposes {@code secret}.
     *
     * @param diagnostics diagnostics of the load
     * @return whether an unknown modifier is matched to {@code secret}
     * @throws NullPointerException if {@code diagnostics} is {@code null}
     */
    public static boolean matchesSecretModifier(@NotNull final DiagnosticList diagnostics) {
        return SecretReports.matchesSecretModifier(diagnostics);
    }

    /**
     * Returns whether the diagnostics of a load count as failed for the summary rule.
     *
     * @param diagnostics diagnostics of the load
     * @return whether an error, or the warning copy of a problem in a branch not taken, is among them
     * @throws NullPointerException if {@code diagnostics} is {@code null}
     */
    public static boolean fails(@NotNull final DiagnosticList diagnostics) {
        return SecretReports.fails(diagnostics);
    }

    /**
     * Rebuilds one diagnostic in summary form.
     *
     * @param source diagnostic to reduce
     * @param code code the summary is shown under
     * @return the summary diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Diagnostic summary(@NotNull final Diagnostic source, @NotNull final DiagnosticCode code) {
        return SecretReports.summary(source, code);
    }
}
