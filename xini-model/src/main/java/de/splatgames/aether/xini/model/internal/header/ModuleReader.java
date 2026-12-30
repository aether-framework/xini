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
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTraversal;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.XiniHeader;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.source.OriginKind;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.HeaderView;
import de.splatgames.aether.xini.syntax.view.directive.ModuleDirectiveView;
import de.splatgames.aether.xini.model.library.LibraryModules;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Reads the first module directive counted by the parser from one supported XINI header.
 *
 * <p>A module directive inside a preceding conditional group consumes the one naming position but contributes no name.
 * This preserves the parser's placement decision even though placement diagnostics do not mark the directive node.
 * Malformed input produces an unchanged header and diagnostics rather than an exception.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModuleReader {

    /**
     * Prevents construction of the static reader.
     */
    private ModuleReader() {
        throw new AssertionError("no instances");
    }

    /**
     * Adds the first valid unconditional module name to interpreted header facts.
     *
     * <p>The direct header walk and nested group traversal are iterative. Cancellation is checked every 1,024 direct
     * elements and by the framework traversal every 1,024 visited nodes.
     *
     * @param document parsed document
     * @param header interpreted level, version and script facts
     * @param diagnostics active query collector
     * @param cancellation cooperative token
     * @return {@code header} unchanged or a copy carrying one valid name
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static XiniHeader read(@NotNull final XiniDocument document, @NotNull final XiniHeader header,
                           @NotNull final Diagnostics diagnostics, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(header, "header");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        if (document.level() == XiniLevel.INI || !header.isVersionSupported()) {
            return header;
        }
        final FileView file = document.view();
        if (file == null) {
            return header;
        }
        final HeaderView view = file.header();
        if (view == null) {
            return header;
        }
        final SyntaxNode syntax = view.syntax();
        for (int index = 0; index < syntax.elementCount(); index++) {
            if ((index & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final SyntaxElement element = syntax.element(index);
            if (!(element instanceof final SyntaxNode child)) {
                continue;
            }
            if (child.kind().equals(XiniKind.ERROR.kind())) {
                return header;
            }
            if (child.kind().equals(XiniKind.CONDITIONAL_GROUP.kind())) {
                if (containsModule(child, cancellation)) {
                    return header;
                }
                continue;
            }
            if (!child.kind().equals(XiniKind.MODULE_DIRECTIVE.kind())) {
                continue;
            }
            final ModuleDirectiveView module = new ModuleDirectiveView(child);
            if (!module.isWellFormed()) {
                return header;
            }
            final SyntaxToken token = module.name();
            if (token == null) {
                return header;
            }
            if (token.kind().equals(XiniKind.STRING.kind()) || token.kind().equals(XiniKind.RAW_STRING.kind())) {
                ModuleReports.invalidName(diagnostics, token, "the name is written without quotes");
                return header;
            }
            final ModuleName.Violation violation = ModuleName.check(token.text());
            if (violation == ModuleName.Violation.RESERVED && isLibrary(document)) {
                return header.withModuleName(Objects.requireNonNull(ModuleName.lookup(token.text())), token.span());
            }
            if (violation == ModuleName.Violation.RESERVED) {
                ModuleReports.reservedName(diagnostics, token);
                return header;
            }
            if (violation != null) {
                ModuleReports.invalidName(diagnostics, token, violation.reason());
                return header;
            }
            return header.withModuleName(ModuleName.of(token.text()), token.span());
        }
        return header;
    }

    /**
     * Reports whether a document is a module of the standard library, which alone declares a name in the reserved
     * namespace. The origin of the image is not enough, since anyone can build an image of that origin: the identity
     * and the text must be those of the library.
     *
     * @param document parsed document
     * @return {@code true} for a document read from the standard library
     * @since 0.2.0
     */
    private static boolean isLibrary(@NotNull final XiniDocument document) {
        final XiniFileImage image = document.image();
        return image != null && image.origin() == OriginKind.LIBRARY
                && LibraryModules.isLibraryText(image.resource(), image.text().asString());
    }

    /**
     * Reports whether a module directive occurs anywhere below one conditional group.
     *
     * @param group conditional group node
     * @param cancellation cooperative token
     * @return whether a descendant is a module directive
     */
    private static boolean containsModule(@NotNull final SyntaxNode group,
                                          @NotNull final Cancellation cancellation) {
        for (final SyntaxNode descendant : SyntaxTraversal.nodes().withCancellation(cancellation).descendants(group)) {
            if (descendant.kind().equals(XiniKind.MODULE_DIRECTIVE.kind())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether one directive has exactly one valid unquoted module-name argument.
     *
     * <p>The check emits no diagnostic and performs no resource access.
     *
     * @param view module directive to validate
     * @return whether the directive would contribute a module name at a valid placement
     * @throws NullPointerException if {@code view} is {@code null}
     */
    static boolean isValidArguments(@NotNull final ModuleDirectiveView view) {
        Objects.requireNonNull(view, "view");
        if (!view.isWellFormed()) {
            return false;
        }
        final SyntaxToken token = view.name();
        return token != null && token.kind().equals(XiniKind.DIRECTIVE_ARGUMENT.kind())
                && ModuleName.check(token.text()) == null;
    }
}
