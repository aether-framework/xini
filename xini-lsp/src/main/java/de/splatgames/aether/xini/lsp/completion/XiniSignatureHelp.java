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

package de.splatgames.aether.xini.lsp.completion;

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.signature.Signature;
import de.splatgames.aether.nodes.ide.signature.SignatureHelp;
import de.splatgames.aether.nodes.ide.signature.SignatureHelpProvider;
import de.splatgames.aether.nodes.ide.signature.SignatureHelpTrigger;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.xini.lsp.analysis.XiniEditorLoad;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.script.CaretKey;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.check.CaretTypes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Shows the signature of the function whose call surrounds the caret in a script.
 *
 * <p>The answer has the one signature of the innermost call, and marks the parameter that the argument at the caret
 * belongs to. No parameter is marked when the call has more arguments than the function takes. Outside the parentheses
 * of a call, and for a callee that the checker does not know, there is no answer.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * <h2>Thread safety</h2>
 * The provider has no state.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public enum XiniSignatureHelp implements SignatureHelpProvider {

    /**
     * The only provider.
     */
    INSTANCE;

    /**
     * Characters after which an editor asks without being told to.
     */
    @NotNull
    public static final Set<Character> TRIGGERS = Set.of('(', ',');

    /**
     * Characters after which an editor asks again while it shows a signature.
     */
    @NotNull
    public static final Set<Character> RETRIGGERS = Set.of(')');

    /**
     * {@inheritDoc}
     *
     * @param context {@inheritDoc}
     * @param offset {@inheritDoc}
     * @param trigger {@inheritDoc}
     * @return {@inheritDoc}
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Override
    @Nullable
    public SignatureHelp signatureHelp(@NotNull final FeatureContext context,
                                       @Range(from = 0, to = Integer.MAX_VALUE) final int offset,
                                       @NotNull final SignatureHelpTrigger trigger) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(trigger, "trigger");
        if (LibraryDocuments.isLibraryDocument(context)) {
            return null;
        }
        try (XiniEditorLoad load = XiniEditorLoad.openForHelp(context)) {
            final LoadedCaret at = LoadedCaret.of(context, load, offset);
            final CaretTypes.Call call = at == null ? null
                    : load.evaluator().get(XiniScriptQueries.CARET_TYPES, new CaretKey(at.file(), offset)).call();
            final Signature signature = call == null ? null : new CalleeSignatures(at).of(call.callee());
            if (signature == null) {
                return null;
            }
            final SignatureHelp help = SignatureHelp.of(List.of(signature), 0);
            return call.argument() < signature.parameters().size() ? help.withActiveParameter(call.argument()) : help;
        } catch (final QueryFailedException failed) {
            XiniCompletion.rethrowCancelled(context, failed);
            return null;
        }
    }
}
