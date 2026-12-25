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

package de.splatgames.aether.xini.intellij.overrides;

import com.intellij.codeInsight.daemon.LineMarkerInfo;
import com.intellij.codeInsight.daemon.LineMarkerProviderDescriptor;
import com.intellij.codeInsight.daemon.MergeableLineMarkerInfo;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.editor.markup.GutterIconRenderer;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.xml.util.XmlStringUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Icon;
import java.util.Collection;
import java.util.List;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * Draws an icon beside each key that overrides an entry of another place, and one beside each that is overridden.
 *
 * <p>Both are the icons of a Java method in the same position. A click opens the other place, or a list when there are
 * several. The keys come from {@link XiniOverridesService}, which asks the language server; without a server there are
 * no icons. The user can switch them off among the gutter icons of the editor.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniOverridesMarkers extends LineMarkerProviderDescriptor implements DumbAware {

    /**
     * Creates the provider.
     */
    public XiniOverridesMarkers() {
    }

    /**
     * Returns the name of the icons in the settings.
     *
     * @return the name
     */
    @Override
    @NotNull
    public String getName() {
        return "Overriding or overridden key";
    }

    /**
     * Returns the icon of the entry in the settings.
     *
     * @return the icon of an overriding key
     */
    @Override
    @NotNull
    public Icon getIcon() {
        return AllIcons.Gutter.OverridingMethod;
    }

    /**
     * Gives no icon, because all of them come from {@link #collectSlowLineMarkers(List, Collection)}.
     *
     * @param element element of a file
     * @return {@code null}
     */
    @Override
    @Nullable
    public LineMarkerInfo<?> getLineMarkerInfo(@NotNull final PsiElement element) {
        return null;
    }

    /**
     * Adds the icons of the keys that begin in some elements.
     *
     * @param elements elements of one file
     * @param result receives the icons
     */
    @Override
    public void collectSlowLineMarkers(@NotNull final List<? extends PsiElement> elements,
                                       @NotNull final Collection<? super LineMarkerInfo<?>> result) {
        final VirtualFile file = elements.isEmpty() ? null
                : elements.getFirst().getContainingFile().getOriginalFile().getVirtualFile();
        if (file == null) {
            return;
        }
        final XiniOverridesService service = XiniOverridesService.of(elements.getFirst().getProject());
        final NavigableMap<Integer, XiniOverridesService.Marked> marks = new TreeMap<>();
        for (final XiniOverridesService.Marked mark : service.marks(file)) {
            marks.put(mark.marker().getStartOffset(), mark);
        }
        if (marks.isEmpty()) {
            return;
        }
        for (final PsiElement element : elements) {
            final TextRange range = element.getTextRange();
            if (element.getFirstChild() == null && !range.isEmpty()) {
                for (final XiniOverridesService.Marked mark : marks.subMap(range.getStartOffset(), true,
                        range.getEndOffset(), false).values()) {
                    add(element, mark, service, result);
                }
            }
        }
    }

    /**
     * Adds the icons of one key.
     *
     * @param element leaf in which the key begins
     * @param mark the key
     * @param service service of the project
     * @param result receives the icons
     */
    private static void add(@NotNull final PsiElement element, @NotNull final XiniOverridesService.Marked mark,
                            @NotNull final XiniOverridesService service,
                            @NotNull final Collection<? super LineMarkerInfo<?>> result) {
        final String name = mark.key().name();
        if (!mark.key().overrides().isEmpty()) {
            final OverridePlaces places = new OverridePlaces(element.getProject(), service, mark.key().overrides(),
                    mark.complete());
            final String text = "Overrides " + name + " " + places.describe();
            result.add(new Mark(element, Kind.OVERRIDING, places, text, text, overriddenBy(name)));
        }
        if (!mark.key().overriddenBy().isEmpty()) {
            final OverridePlaces places = new OverridePlaces(element.getProject(), service, mark.key().overriddenBy(),
                    mark.complete());
            final String where = places.describe();
            result.add(new Mark(element, Kind.OVERRIDDEN, places, "Overridden " + where,
                    name + " is overridden " + where, "Entries Overriding " + name));
        }
    }

    /**
     * Returns the title of the list of entries that a key overrides.
     *
     * @param name full name of the key
     * @return the title
     */
    @NotNull
    static String overriddenBy(@NotNull final String name) {
        return "Entries Overridden by " + name;
    }

    /**
     * The two icons.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private enum Kind {

        /**
         * The key overrides an entry.
         */
        OVERRIDING(AllIcons.Gutter.OverridingMethod),

        /**
         * The key is overridden by an entry.
         */
        OVERRIDDEN(AllIcons.Gutter.OverridenMethod);

        /**
         * Icon in the gutter.
         */
        @NotNull
        private final Icon icon;

        /**
         * Creates a kind.
         *
         * @param icon icon in the gutter
         */
        Kind(@NotNull final Icon icon) {
            this.icon = icon;
        }
    }

    /**
     * One icon. Several keys on one line share the icon of a kind, and a click then lets the user choose the key.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Mark extends MergeableLineMarkerInfo<PsiElement> {

        /**
         * Which icon it is.
         */
        @NotNull
        private final Kind kind;

        /**
         * Creates an icon.
         *
         * @param element leaf the icon belongs to
         * @param kind which icon it is
         * @param places places the icon leads to
         * @param text what the tooltip and a screen reader say
         * @param entry what the list of keys says when several share the icon
         * @param title title of the list of places
         */
        private Mark(@NotNull final PsiElement element, @NotNull final Kind kind, @NotNull final OverridePlaces places,
                     @NotNull final String text, @NotNull final String entry, @NotNull final String title) {
            super(element, element.getTextRange(), kind.icon,
                    leaf -> XmlStringUtil.wrapInHtml(XmlStringUtil.escapeString(text)), leaf -> entry,
                    (event, leaf) -> places.open(new RelativePoint(event), title),
                    GutterIconRenderer.Alignment.LEFT, () -> text);
            this.kind = kind;
        }

        /**
         * Tells whether two icons on one line become one.
         *
         * @param other the other icon
         * @return whether both have the same meaning
         */
        @Override
        public boolean canMergeWith(@NotNull final MergeableLineMarkerInfo<?> other) {
            return other instanceof Mark mark && mark.kind == this.kind;
        }

        /**
         * Returns the icon of several keys on one line.
         *
         * @param infos icons that become one
         * @return the icon of their kind
         */
        @Override
        @NotNull
        public Icon getCommonIcon(@NotNull final List<? extends MergeableLineMarkerInfo<?>> infos) {
            return this.kind.icon;
        }
    }
}
