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

package de.splatgames.aether.xini.lsp.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.ide.SyntaxProvider;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.LevelDetection;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.Set;

/**
 * Parses editor documents at the level selected by their marker and URI.
 *
 * <p>The provider keeps one immutable language instance per level, and one more for the versions that have
 * documentation comments, and parses the source unit supplied by the IDE host.
 * A provider that reports diagnostics emits parse and level-detection diagnostics unchanged except that a
 * missing-delimiter argument is masked when secret-modifier recovery makes the apparent key ambiguous. The registered
 * editor features use a provider that reports nothing, because the XINI model reports the same findings with
 * conditional branches taken into account, and two sources would publish one error twice with different severities.
 * A text with a library address is read with the forms that only the library may write; every other file, whatever it
 * contains, is not.
 * Malformed source returns a lossless tree and never causes a provider failure. Instances are immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class XiniSyntaxProvider implements SyntaxProvider {

    /**
     * Number of diagnostics between cancellation polls.
     */
    private static final int POLL_INTERVAL = 256;

    /**
     * Configured INI-level parser.
     */
    @NotNull
    private final XiniLanguage ini;

    /**
     * Configured XINI-level parser.
     */
    @NotNull
    private final XiniLanguage xini;

    /**
     * Configured XINI-level parser of the files whose version has documentation comments.
     */
    @NotNull
    private final XiniLanguage xiniDocs;

    /**
     * Whether parse and level-detection diagnostics are emitted to the host.
     */
    private final boolean reportDiagnostics;

    /**
     * Creates a reporting provider with the same bounded parse options at both language levels.
     *
     * @param options immutable parse options
     * @throws NullPointerException if {@code options} is {@code null}
     */
    public XiniSyntaxProvider(@NotNull final XiniParseOptions options) {
        this(options, true);
    }

    /**
     * Creates a provider with the same bounded parse options at both language levels.
     *
     * @param options immutable parse options
     * @param reportDiagnostics whether parse and level-detection diagnostics are emitted to the host
     * @throws NullPointerException if {@code options} is {@code null}
     */
    public XiniSyntaxProvider(@NotNull final XiniParseOptions options, final boolean reportDiagnostics) {
        final XiniParseOptions checked = Objects.requireNonNull(options, "options");
        this.ini = XiniLanguage.of(XiniLevel.INI, checked);
        this.xini = XiniLanguage.of(XiniLevel.XINI, checked.withDocComments(false));
        this.xiniDocs = XiniLanguage.of(XiniLevel.XINI, checked.withDocComments(true));
        this.reportDiagnostics = reportDiagnostics;
    }

    /**
     * Parses the current host unit and, when reporting, forwards every XINI diagnostic with ambiguous secret recovery
     * masked.
     *
     * @param text exact immutable document text
     * @param sources current source lineage
     * @param unit host-owned source unit for {@code text}
     * @param diagnostics open host-owned diagnostic collector
     * @param cancellation request and revision cancellation
     * @return parsed file attached to {@code unit}
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public ParsedFile parse(@NotNull final SourceText text,
                            @NotNull final SourceMap sources,
                            @NotNull final SourceUnit unit,
                            @NotNull final Diagnostics diagnostics,
                            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();

        final LevelDetection detection = XiniLanguage.detectLevel(text, null, text.name());
        final XiniLanguage language = LibraryDocuments.isLibraryName(text.name()) ? XiniLanguage.library()
                : detection.level() == XiniLevel.INI ? this.ini
                : this.xini.options().forVersion(detection).docComments() ? this.xiniDocs : this.xini;
        final XiniParse result = language.parse(unit, cancellation);
        RecentParses.add(result);
        if (!this.reportDiagnostics) {
            return new ParsedFile(text, result.tree());
        }
        final Set<Integer> ambiguousSecretKeys =
                SecretKeyMasking.ambiguousSecretKeys(result.tree().root(), cancellation);
        int diagnosticCount = 0;
        for (final Diagnostic diagnostic : result.diagnostics()) {
            if (diagnosticCount++ % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            diagnostics.emit(SecretKeyMasking.mask(diagnostic, ambiguousSecretKeys));
        }
        for (final Diagnostic diagnostic : detection.diagnostics(unit.id())) {
            if (diagnosticCount++ % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            diagnostics.emit(diagnostic);
        }
        return new ParsedFile(text, result.tree());
    }
}
