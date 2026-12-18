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

package de.splatgames.aether.xini.model.internal.header;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.header.XiniHeader;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.syntax.LevelDetection;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.HeaderView;
import de.splatgames.aether.xini.syntax.view.directive.ScriptsDirectiveView;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Interprets level detection and direct header directives into bounded header facts.
 *
 * <p>The first scripts directive decides even when malformed. A recovered header error or a conditional group before
 * that directive leaves the request silent, so neither a directive inside a group nor one behind it can raise script
 * authority. Body directives have no effect. The helper is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class HeaderReader {

    /**
     * Prevents instantiation of the static helper.
     */
    private HeaderReader() {
        throw new AssertionError("no instances");
    }

    /**
     * Reads one parsed document and reports marker diagnostics.
     *
     * @param document parsed document
     * @param options load options
     * @param diagnostics active query collector
     * @param cancellation cooperative token
     * @return immutable interpreted header facts
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static XiniHeader read(@NotNull final XiniDocument document, @NotNull final XiniLoadOptions options,
                           @NotNull final Diagnostics diagnostics, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        final ErrorReported _ = diagnostics.emitAll(document.detection().diagnostics(document.unit().id()));
        if (document.level() == XiniLevel.INI) {
            return XiniHeader.ini();
        }

        final LevelDetection detection = document.detection();
        final XiniHeader header = switch (detection.marker()) {
            case UNSUPPORTED -> XiniHeader.xini(
                    detection.markerMajor(), detection.markerMinor(), true, false);
            case VALID -> XiniHeader.xini(detection.markerMajor(), detection.markerMinor(), true, true);
            case MALFORMED -> XiniHeader.xini(1, 0, false, true);
            case NONE -> {
                if (detection.reason() == LevelDetection.Reason.EXTENSION) {
                    if (options.isMarkerRequired()) {
                        HeaderReports.markerRequired(diagnostics, document.unit());
                    } else {
                        HeaderReports.missingMarker(diagnostics, document.unit());
                    }
                }
                yield XiniHeader.xini(1, 0, false, true);
            }
        };
        if (!header.isVersionSupported()) {
            return header;
        }

        final FileView file = document.view();
        if (file == null) {
            return header;
        }
        final HeaderView syntax = file.header();
        if (syntax == null) {
            return header;
        }
        final SyntaxNode headerSyntax = syntax.syntax();
        for (int index = 0; index < headerSyntax.elementCount(); index++) {
            if ((index & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final SyntaxElement child = headerSyntax.element(index);
            if (child.kind() == XiniKind.ERROR.kind() || child.kind() == XiniKind.CONDITIONAL_GROUP.kind()) {
                return header;
            }
            if (child.kind() != XiniKind.SCRIPTS_DIRECTIVE.kind()) {
                continue;
            }
            final ScriptsDirectiveView scripts = new ScriptsDirectiveView((SyntaxNode) child);
            if (!scripts.isWellFormed()) {
                return header;
            }
            final SyntaxToken token = scripts.mode();
            if (token == null) {
                return header;
            }
            final ScriptMode request = ScriptMode.ofKeyword(token.text());
            return request == null ? header : header.withScriptRequest(request, token.span());
        }
        return header;
    }
}
