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

package de.splatgames.aether.xini.model.internal.entry;

import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.entry.ModifierView;
import de.splatgames.aether.xini.syntax.view.item.CheckItemView;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.text.Normalizer;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Lists the public paths of the active functions and checks of one file.
 *
 * <p>The entries of a file hold keys only, so an override that stands above a function or a check of another file
 * would look like an override of nothing. This list lets the override rules see that the path is taken. The script
 * module reads the same items for its own checks and decides what an override of a function or a check means.
 *
 * <h2>Thread safety</h2>
 * The class has no state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScriptItemPaths {

    /**
     * Public paths of the active functions and checks by file.
     */
    @NotNull
    public static final QueryDef<FileKey, Set<XiniPath>> OF = QueryDef.of("xini.model.scriptItemPaths",
            ScriptItemPaths::read);

    /**
     * Prevents construction of the static helper.
     */
    private ScriptItemPaths() {
        throw new AssertionError("no instances");
    }

    /**
     * Reads the paths of one file.
     *
     * @param context active query context
     * @param key file key
     * @return the public paths of its active functions and checks, empty for a file below the XINI level
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    private static Set<XiniPath> read(@NotNull final QueryContext context, @NotNull final FileKey key) {
        final XiniDocument document = context.get(XiniModelQueries.DOCUMENT, key);
        final FileView view = document.view();
        if (view == null || document.image() == null || document.level() != XiniLevel.XINI) {
            return Set.of();
        }
        final ActiveItems active = context.get(XiniModelQueries.ACTIVE_ITEMS, key);
        final FileEntries entries = context.get(XiniModelQueries.FILE_ENTRIES, key);
        final List<ItemWalk.Step> steps = ItemWalk.steps(view, active, context.cancellation());
        final Map<Integer, SectionDeclaration> byNumber = sections(steps, entries);
        final Set<XiniPath> result = new HashSet<>();
        for (final ItemWalk.Step step : steps) {
            if (step instanceof final ItemWalk.ScriptItem item && item.active()) {
                final XiniPath path = path(item, byNumber);
                if (path != null) {
                    result.add(path);
                }
            }
        }
        return Set.copyOf(result);
    }

    /**
     * Finds the declarations of the headers of one file.
     *
     * @param steps steps of the file
     * @param entries entries of the file
     * @return declarations by section number, without a header that has none
     * @since 0.2.0
     */
    @NotNull
    public static Map<Integer, SectionDeclaration> sections(@NotNull final List<ItemWalk.Step> steps,
                                                            @NotNull final FileEntries entries) {
        final Map<Integer, SectionDeclaration> headers = new HashMap<>();
        for (final SectionDeclaration section : entries.sections()) {
            headers.put(section.span().start(), section);
        }
        final Map<Integer, SectionDeclaration> result = new HashMap<>();
        for (final ItemWalk.Step step : steps) {
            if (step instanceof final ItemWalk.Header header) {
                final SyntaxNode node = header.view().syntax().child(XiniKind.SECTION_HEADER.kind());
                final SectionDeclaration declaration = node == null ? null : headers.get(node.span().start());
                if (declaration != null) {
                    result.put(header.section(), declaration);
                }
            }
        }
        return result;
    }

    /**
     * Finds the public path of one function or check.
     *
     * @param item the item
     * @param sections declarations of the headers by section number
     * @return the path, or {@code null} for another item, an unnamed one, a {@code local} one or one below a
     * section without a usable path
     */
    @Nullable
    private static XiniPath path(@NotNull final ItemWalk.ScriptItem item,
                                 @NotNull final Map<Integer, SectionDeclaration> sections) {
        final XiniKind kind = XiniKind.of(item.node().kind());
        final String name;
        final List<ModifierView> modifiers;
        if (kind == XiniKind.FN_ITEM) {
            final FunctionItemView function = new FunctionItemView(item.node());
            name = function.name();
            modifiers = function.modifiers();
        } else if (kind == XiniKind.CHECK_ITEM) {
            final CheckItemView check = new CheckItemView(item.node());
            name = check.name();
            modifiers = check.modifiers();
        } else {
            return null;
        }
        if (name == null || name.isEmpty()) {
            return null;
        }
        for (final ModifierView modifier : modifiers) {
            if (modifier.keyword() == XiniKind.LOCAL) {
                return null;
            }
        }
        final XiniPath section;
        if (item.section() < 0) {
            section = XiniPath.root();
        } else {
            final SectionDeclaration declaration = sections.get(item.section());
            if (declaration == null || declaration.modifiers().contains(XiniModifier.LOCAL)) {
                return null;
            }
            section = declaration.path();
        }
        return section.length() == XiniPath.MAX_LENGTH ? null
                : section.child(Normalizer.normalize(name, Normalizer.Form.NFC));
    }
}
