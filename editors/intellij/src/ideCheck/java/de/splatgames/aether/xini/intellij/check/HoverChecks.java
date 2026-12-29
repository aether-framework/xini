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

package de.splatgames.aether.xini.intellij.check;

import com.intellij.codeInsight.daemon.impl.DaemonCodeAnalyzerImpl;
import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInsight.documentation.DocumentationHintEditorPane;
import com.intellij.codeInsight.documentation.DocumentationManager;
import com.intellij.codeInsight.hint.LineTooltipRenderer;
import com.intellij.codeInsight.navigation.CtrlMouseData;
import com.intellij.codeInsight.navigation.actions.GotoDeclarationOrUsageHandler2;
import com.intellij.icons.AllIcons;
import com.intellij.ide.ui.laf.UIThemeLookAndFeelInfo;
import com.intellij.ide.ui.laf.UiThemeProviderListManager;
import com.intellij.ide.ui.laf.darcula.DarculaLaf;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.colors.EditorColors;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.colors.impl.EditorColorsSchemeImpl;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.JDOMUtil;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.platform.backend.documentation.DocumentationData;
import com.intellij.platform.backend.documentation.DocumentationTarget;
import com.intellij.platform.backend.documentation.DocumentationTargetProvider;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.ui.HintHint;
import com.intellij.ui.JBColor;
import org.jdom.JDOMException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JLayeredPane;
import javax.swing.UIManager;
import javax.swing.UnsupportedLookAndFeelException;
import javax.swing.text.BadLocationException;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Checks the documentation of names and paints it as the IDE shows it.
 *
 * <p>The pictures lie beside the projects in the folder {@code pictures}, each in a light and in a dark theme. No check
 * compares them; they are there to be looked at.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class HoverChecks {

    /**
     * An icon of the platform in a page.
     */
    private static final Pattern ICON = Pattern.compile("<icon src=\"AllIcons\\.([^\"]+)\"");

    /**
     * File whose key is overridden.
     */
    private static final String BASE = """
            #xini 1.1
            [server]
            port: int = 80
            """;

    /**
     * File with one name of each kind that has a picture.
     */
    private static final String SHOP = """
            #xini 1.1
            #scripts allow
            #include 'hover-base.xini'

            unit Weight: long { gram = 1, pound = 454gram }

            /// Prices and what is added to them.
            [prices]
            limit: int = 250
            box: Weight = 2pound

            script {
                /// Adds the costs of delivery to an order.
                ///
                /// Orders of at least `free` have no costs of delivery.
                ///
                /// @param total the sum of the order in cents
                /// @param free the sum from which delivery is free
                /// @return the sum with delivery, in cents
                fn withDelivery(total: int, free: int) -> int {
                    if total >= free { total } else { total + 490 }
                }
            }

            [server]
            /// Port of the shop.
            override port: int = 8080
            /// The sum of a small order with the costs of delivery.
            ///
            /// It comes from [withDelivery] and is below [prices.limit]. The type [int] has whole numbers, and
            /// [List::push] adds one to a list. A word such as [nothing] stays as it is.
            ///
            /// @see port
            /// @see Weight
            sum: int = ${ withDelivery(100, 5000) }
            """;

    /**
     * File with one mistake of each kind that has a picture.
     */
    private static final String MISTAKES = """
            #xini 1
            #scripts allow
            port: int = "eighty"
            open: bool = "ja"
            twice = 1
            twice = 2
            letter = "\\u{110000}"
            escape = "\\uZZ"
            script {
                fn count() -> int = 1
                private fn unused() -> int = 2
            }
            typo = ${ cuont() }
            missing = ${ warehouse }
            """;

    /**
     * Names in {@link #SHOP}, by the name of their picture.
     */
    @NotNull
    private static final Map<String, String> HOVERS = new LinkedHashMap<>();

    static {
        HOVERS.put("hover-function", "withDelivery(total");
        HOVERS.put("hover-key", "port: int = 8080");
        HOVERS.put("hover-constant", "limit: int");
        HOVERS.put("hover-unit", "pound = 454");
        HOVERS.put("hover-library-type", "int = 250");
        HOVERS.put("hover-section", "[prices]\n");
        HOVERS.put("hover-links", "sum: int");
    }

    /**
     * Check that counts the failures.
     */
    @NotNull
    private final LibraryIdeCheck check;

    /**
     * Creates the checks.
     *
     * @param check check that counts the failures
     */
    HoverChecks(@NotNull final LibraryIdeCheck check) {
        this.check = check;
    }

    /**
     * Runs the checks and paints the pictures.
     *
     * @param project project with a running language server
     * @param directory directory of the project
     * @param pictures folder for the pictures
     * @throws Exception if the IDE cannot answer
     */
    void check(@NotNull final Project project, @NotNull final Path directory, @NotNull final Path pictures)
            throws Exception {
        LibraryIdeCheck.openText(project, directory.resolve("config/hover-base.xini"), BASE);
        final Editor editor = LibraryIdeCheck.openText(project, directory.resolve("config/shop.xini"), SHOP);
        final PsiFile file = LibraryIdeCheck.read(() -> Objects.requireNonNull(
                PsiDocumentManager.getInstance(project).getPsiFile(editor.getDocument())));
        final int call = SHOP.indexOf("withDelivery(100") + 1;
        this.check.expect("a call has a documentation", LibraryIdeCheck.await(() -> !html(file, call).isEmpty()),
                html(file, call));
        final Map<String, String> pages = new LinkedHashMap<>();
        for (final Map.Entry<String, String> hover : HOVERS.entrySet()) {
            final int offset = SHOP.indexOf(hover.getValue()) + 1;
            // The plugin waits only a moment for the server, so a busy server gives no page at the first question.
            final AtomicReference<String> page = new AtomicReference<>("");
            LibraryIdeCheck.await(() -> {
                page.set(html(file, offset));
                return !page.get().isEmpty();
            });
            pages.put(hover.getKey(), page.get());
        }
        this.expectParts(pages, "hover-function", "AllIcons.Nodes.Function", ">script<", "withDelivery",
                "Adds the costs of delivery", "Params:", "<code>", "Returns:", "shop.xini, line");
        this.expectParts(pages, "hover-key", "[server]", "Port of the shop.", "8080", "Overrides:",
                "hover-base.xini, line 3");
        this.expectParts(pages, "hover-library-type", "xini:prelude", "Since:");
        this.expectParts(pages, "hover-section", "Prices and what is added to them.");
        this.check.expect("no documentation names its parts twice", pages.values().stream()
                .noneMatch(page -> page.contains("```") || page.contains("Default:")), pages);
        for (final Map.Entry<String, String> hover : HOVERS.entrySet()) {
            this.expectOnePage(file, SHOP.indexOf(hover.getValue()) + 1, hover.getKey());
        }
        this.expectOnePage(file, call, "a call");
        this.checkBase(project, directory);
        this.checkLinks(file, pages.get("hover-links"));

        final long start = System.nanoTime();
        for (int round = 0; round < 20; round++) {
            html(file, call);
        }
        this.check.expectQuick("a documentation is there", 50_000, (System.nanoTime() - start) / 20_000);

        LibraryIdeCheck.await(() -> !hint(editor, file, call).isEmpty());
        final String shown = hint(editor, file, call);
        this.check.expect("the small hint of a call shows the declaration alone", shown.contains("withDelivery")
                && !shown.contains("Params") && !shown.contains("/config/") && !shown.contains("href"), shown);

        final Map<String, String> tooltips = this.tooltips(project, directory);
        Files.createDirectories(pictures);
        final EditorColorsScheme before = EditorColorsManager.getInstance().getGlobalScheme();
        for (final String theme : List.of("ExperimentalLight", "ExperimentalDark")) {
            ApplicationManager.getApplication().invokeAndWait(() -> install(theme));
            final Map<String, String> themed = new LinkedHashMap<>();
            for (final Map.Entry<String, String> hover : HOVERS.entrySet()) {
                themed.put(hover.getKey(), html(file, SHOP.indexOf(hover.getValue()) + 1));
            }
            themed.put("hint-function", hint(editor, file, call));
            final List<Picture> painted = new ArrayList<>();
            ApplicationManager.getApplication().invokeAndWait(() -> lay(project, editor, themed, tooltips, painted));
            final Map<String, List<Integer>> edges = new LinkedHashMap<>();
            ApplicationManager.getApplication().invokeAndWait(() -> painted.stream()
                    .filter(picture -> picture.name().startsWith("tooltip"))
                    .forEach(picture -> edges.put(picture.name(), edges((JEditorPane) picture.component()))));
            this.check.expect("the lines of a message begin at one left edge in " + theme, edges.values().stream()
                    .allMatch(lines -> lines.size() > 1 && lines.stream().distinct().count() == 1), edges);
            // The panes load their icons beside the painting, so they are painted until the icons are there.
            final int fill = "ExperimentalDark".equals(theme) ? 0x4F8A8E : 0x3D6F73;
            final boolean complete = LibraryIdeCheck.await(() -> {
                final AtomicBoolean drawn = new AtomicBoolean(true);
                ApplicationManager.getApplication().invokeAndWait(() -> painted.forEach(picture -> {
                    final BufferedImage image = save(picture.component(), picture.background(),
                            pictures.resolve(picture.name()));
                    if (picture.name().startsWith("hover-function") && !contains(image, fill)) {
                        drawn.set(false);
                    }
                }));
                return drawn.get();
            });
            this.check.expect("a documentation in " + theme + " shows the icon of the file", complete, painted.size());
            ApplicationManager.getApplication().invokeAndWait(() -> painted.forEach(picture -> {
                if (picture.component() instanceof final DocumentationHintEditorPane pane) {
                    Disposer.dispose(pane);
                }
            }));
        }
        ApplicationManager.getApplication().invokeAndWait(() ->
                EditorColorsManager.getInstance().setGlobalScheme(before));
    }

    /**
     * Returns what stands beside the mouse while the key for <i>Go to Declaration</i> is held.
     *
     * @param editor the editor
     * @param file its file
     * @param offset place of the mouse
     * @return the hint, or an empty text
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private static String hint(@NotNull final Editor editor, @NotNull final PsiFile file, final int offset)
            throws Exception {
        return LibraryIdeCheck.read(() -> {
            final CtrlMouseData data = GotoDeclarationOrUsageHandler2.getCtrlMouseData(editor, file, offset);
            return data == null || data.getHintText() == null ? "" : data.getHintText();
        });
    }

    /**
     * Checks that a key leads to the place that overrides it.
     *
     * @param project project of the file
     * @param directory directory of the project
     * @throws Exception if the IDE cannot answer
     */
    private void checkBase(@NotNull final Project project, @NotNull final Path directory) throws Exception {
        final Editor editor = LibraryIdeCheck.openText(project, directory.resolve("config/hover-base.xini"), BASE);
        final PsiFile file = LibraryIdeCheck.read(() -> Objects.requireNonNull(
                PsiDocumentManager.getInstance(project).getPsiFile(editor.getDocument())));
        final int port = BASE.indexOf("port") + 1;
        this.check.expect("the documentation of an overridden key lists the place that overrides it",
                LibraryIdeCheck.await(() -> html(file, port).contains("Overridden by:")), html(file, port));
    }

    /**
     * Checks that the names in a comment are links and that a click on one shows the page of what it names.
     *
     * @param file file of the editor
     * @param page the documentation with the links
     * @throws Exception if the IDE cannot answer
     */
    private void checkLinks(@NotNull final PsiFile file, @NotNull final String page) throws Exception {
        final Map<String, String> titles = Map.of("withDelivery", "Adds the costs of delivery", "prices.limit",
                ">limit<", "int", "xini:prelude", "List::push", "xini:", "port", "Port of the shop.",
                "Weight", "Weight");
        for (final Map.Entry<String, String> title : titles.entrySet()) {
            final Matcher link = Pattern.compile("<a href=\"(psi_element://[^\"]++)\"[^>]*>(?:<[^>]*>)*"
                    + Pattern.quote(title.getKey()) + "<").matcher(page);
            final boolean linked = link.find();
            this.check.expect("[" + title.getKey() + "] is a link in the documentation", linked, page);
            final String target = linked ? linked(file, SHOP.indexOf("sum: int") + 1, link.group(1)) : "";
            this.check.expect("a click on [" + title.getKey() + "] shows its documentation",
                    target.contains(title.getValue()), target);
        }
        this.check.expect("a name that nothing has is no link", page.contains("nothing")
                && !Pattern.compile("<a [^>]*>(?:<[^>]*>)*nothing").matcher(page).find(), page);
    }

    /**
     * Follows a link in the documentation at an offset.
     *
     * @param file file of the editor
     * @param offset offset in the file
     * @param url address of the link
     * @return the documentation behind the link, or an empty text when it leads nowhere or to no place in a file
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private static String linked(@NotNull final PsiFile file, final int offset, @NotNull final String url)
            throws Exception {
        return LibraryIdeCheck.read(() -> {
            for (final DocumentationTargetProvider provider : DocumentationTargetProvider.EP_NAME.getExtensionList()) {
                for (final DocumentationTarget source : provider.documentationTargets(file, offset)) {
                    final DocumentationTarget target =
                            LibraryIdeCheck.follow(source, StringUtil.unescapeXmlEntities(url));
                    if (target != null && target.getNavigatable() != null
                            && target.computeDocumentation() instanceof final DocumentationData data) {
                        return data.getHtml();
                    }
                }
            }
            return "";
        });
    }

    /**
     * Checks that a documentation has some parts.
     *
     * @param pages the documentations by the names of their pictures
     * @param name name of the picture
     * @param parts texts in the documentation
     */
    private void expectParts(@NotNull final Map<String, String> pages, @NotNull final String name,
                             @NotNull final String... parts) {
        final String page = pages.get(name);
        for (final String part : parts) {
            this.check.expect(name + " shows " + part, page.contains(part), page);
        }
    }

    /**
     * Checks that the IDE has one page about a place. It shows the pages of all providers behind each other, with
     * arrows between them, so a second page about the same name is only in the way.
     *
     * @param file file of the editor
     * @param offset offset in the file
     * @param name what stands there
     * @throws Exception if the IDE cannot answer
     */
    private void expectOnePage(@NotNull final PsiFile file, final int offset, @NotNull final String name)
            throws Exception {
        final List<String> pages = LibraryIdeCheck.pages(file, offset);
        this.check.expect(name + " has one page of documentation", pages.size() == 1, pages);
    }

    /**
     * Returns the documentation at an offset, by the first provider that has one, as the IDE asks them.
     *
     * @param file file of the editor
     * @param offset offset in the file
     * @return the documentation, or an empty text
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private static String html(@NotNull final PsiFile file, final int offset) throws Exception {
        return LibraryIdeCheck.read(() -> {
            for (final DocumentationTargetProvider provider : DocumentationTargetProvider.EP_NAME.getExtensionList()) {
                for (final DocumentationTarget target : provider.documentationTargets(file, offset)) {
                    if (target.computeDocumentation() instanceof final DocumentationData data) {
                        return data.getHtml();
                    }
                }
            }
            return "";
        });
    }

    /**
     * Opens a file with mistakes and returns what the IDE shows when the mouse rests on them.
     *
     * @param project project of the file
     * @param directory directory of the project
     * @return the texts by the names of their pictures
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private Map<String, String> tooltips(@NotNull final Project project, @NotNull final Path directory)
            throws Exception {
        final Editor editor = LibraryIdeCheck.openText(project, directory.resolve("config/mistakes.xini"), MISTAKES);
        final Map<String, Integer> places = new LinkedHashMap<>();
        places.put("tooltip-mismatch", MISTAKES.indexOf("eighty"));
        places.put("tooltip-mismatch-help", MISTAKES.indexOf("ja\""));
        places.put("tooltip-place", MISTAKES.lastIndexOf("twice"));
        places.put("tooltip-note", MISTAKES.indexOf("110000"));
        places.put("tooltip-long", MISTAKES.indexOf("uZZ"));
        places.put("tooltip-typo", MISTAKES.indexOf("cuont"));
        places.put("tooltip-unused", MISTAKES.indexOf("unused"));
        places.put("tooltip-missing", MISTAKES.indexOf("warehouse"));
        this.check.expect("each mistake has a message", LibraryIdeCheck.await(() -> places.values().stream()
                .allMatch(offset -> tooltip(project, editor, offset) != null)), places.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey,
                        entry -> String.valueOf(tooltip(project, editor, entry.getValue())))));
        final List<String> looks = LibraryIdeCheck.read(() -> places.values().stream()
                .map(offset -> look(project, editor, offset)).toList());
        this.check.expect("a wrong value has the look of an error, an unknown name that of an unknown symbol and an "
                + "unused one is grey", looks.equals(List.of("ERRORS_ATTRIBUTES", "ERRORS_ATTRIBUTES",
                "ERRORS_ATTRIBUTES", "ERRORS_ATTRIBUTES", "ERRORS_ATTRIBUTES", "WRONG_REFERENCES_ATTRIBUTES",
                "NOT_USED_ELEMENT_ATTRIBUTES", "WRONG_REFERENCES_ATTRIBUTES")), looks);
        final PsiFile file = LibraryIdeCheck.read(() -> Objects.requireNonNull(
                PsiDocumentManager.getInstance(project).getPsiFile(editor.getDocument())));
        this.expectOnePage(file, MISTAKES.indexOf("ja\""), "a wrong value");
        final Map<String, String> tooltips = new LinkedHashMap<>();
        for (final Map.Entry<String, Integer> place : places.entrySet()) {
            tooltips.put(place.getKey(), String.valueOf(tooltip(project, editor, place.getValue())));
        }
        return tooltips;
    }

    /**
     * Returns the message at an offset.
     *
     * @param project project of the editor
     * @param editor the editor
     * @param offset offset in its text
     * @return the message as HTML, or {@code null} when there is none
     */
    @Nullable
    private static String tooltip(@NotNull final Project project, @NotNull final Editor editor, final int offset) {
        return ReadAction.compute(() -> {
            final HighlightInfo info = find(project, editor, offset);
            return info == null ? null : info.getToolTip();
        });
    }

    /**
     * Returns the entry of the colour scheme that marks the message at an offset, with read access.
     *
     * @param project project of the editor
     * @param editor the editor
     * @param offset offset in its text
     * @return the name of the entry, or an empty text when there is no message
     */
    @NotNull
    private static String look(@NotNull final Project project, @NotNull final Editor editor, final int offset) {
        final HighlightInfo info = find(project, editor, offset);
        return info == null ? "" : Objects.requireNonNullElseGet(info.forcedTextAttributesKey,
                () -> info.type.getAttributesKey()).getExternalName();
    }

    /**
     * Finds the message at an offset with read access.
     *
     * @param project project of the editor
     * @param editor the editor
     * @param offset offset in its text
     * @return the message, or {@code null} when there is none
     */
    @Nullable
    private static HighlightInfo find(@NotNull final Project project, @NotNull final Editor editor, final int offset) {
        for (final HighlightInfo info : DaemonCodeAnalyzerImpl.getHighlights(editor.getDocument(),
                HighlightSeverity.INFORMATION, project)) {
            if (info.getStartOffset() <= offset && offset < info.getEndOffset() && info.getToolTip() != null) {
                return info;
            }
        }
        return null;
    }

    /**
     * Changes the IDE to a theme and to the colours of the editor that belong to it.
     *
     * @param theme identifier of the theme
     */
    private static void install(@NotNull final String theme) {
        final UIThemeLookAndFeelInfo info = Objects.requireNonNull(
                UiThemeProviderListManager.Companion.getInstance().findThemeById(theme), theme);
        // An IDE without a window knows only two schemes, so that of the theme is read from its file.
        final EditorColorsSchemeImpl scheme = new EditorColorsSchemeImpl(EditorColorsManager.getInstance().getScheme(
                info.isDark() ? "Darcula" : "Default"));
        final String source = info.isDark() ? "/themes/expUI/expUI_darkScheme.xml"
                : "/themes/expUI/expUI_lightScheme.xml";
        try (InputStream colours = UIThemeLookAndFeelInfo.class.getResourceAsStream(source)) {
            UIManager.setLookAndFeel(new DarculaLaf());
            scheme.readExternal(JDOMUtil.load(Objects.requireNonNull(colours, source)));
        } catch (final UnsupportedLookAndFeelException | JDOMException | IOException failure) {
            throw new IllegalStateException(failure);
        }
        JBColor.setDark(info.isDark());
        info.installTheme(UIManager.getLookAndFeelDefaults());
        EditorColorsManager.getInstance().setGlobalScheme(scheme);
    }

    /**
     * Lays all pictures out in the current theme.
     *
     * @param project project of the editor
     * @param editor an editor
     * @param pages the documentations by the names of their pictures
     * @param tooltips the messages by the names of their pictures
     * @param pictures receives the pictures
     */
    private static void lay(@NotNull final Project project, @NotNull final Editor editor,
                              @NotNull final Map<String, String> pages, @NotNull final Map<String, String> tooltips,
                              @NotNull final List<Picture> pictures) {
        final boolean dark = !JBColor.isBright();
        final String suffix = dark ? "-dark.png" : "-light.png";
        final Color background = Objects.requireNonNull(EditorColorsManager.getInstance().getGlobalScheme()
                .getColor(EditorColors.DOCUMENTATION_COLOR));
        for (final Map.Entry<String, String> page : pages.entrySet()) {
            final DocumentationHintEditorPane pane = new DocumentationHintEditorPane(project, Map.of(),
                    source -> null);
            // The popup of the IDE does the same, which adds the rule below the declaration.
            final String decorated = DocumentationManager.decorate(page.getValue(), null, null);
            pane.setText(ICON.matcher(decorated).replaceAll(icon -> "<img src=\"" + icon(icon.group(1), dark)
                    + "\""));
            pane.setSize(560, 4_000);
            pane.getPreferredSize();
            pictures.add(new Picture(page.getKey() + suffix, pane, background));
        }
        for (final Map.Entry<String, String> tooltip : tooltips.entrySet()) {
            final HintHint hint = new HintHint(editor, new Point()).setAwtTooltip(true);
            final JEditorPane pane = LineTooltipRenderer.createEditorPane(tooltip.getValue(), hint,
                    new JLayeredPane(), false);
            pictures.add(new Picture(tooltip.getKey() + suffix, pane, hint.getTextBackground()));
        }
    }

    /**
     * Returns where the lines of a message begin.
     *
     * @param pane the message
     * @return the distance of each line from the left side, from the top to the bottom
     */
    @NotNull
    private static List<Integer> edges(@NotNull final JEditorPane pane) {
        pane.setSize(560, 4_000);
        final List<Rectangle2D> lines = new ArrayList<>();
        try {
            for (int offset = 1; offset < pane.getDocument().getLength(); offset++) {
                final Rectangle2D sign = pane.modelToView2D(offset);
                final Rectangle2D line = lines.isEmpty() ? null : lines.getLast();
                // The font of the editor is not as high as that of the text, so signs of one line differ a little.
                if (line != null && sign.getCenterY() < line.getMaxY() && sign.getMaxY() > line.getY()) {
                    line.add(sign);
                } else {
                    lines.add(new Rectangle2D.Double(sign.getX(), sign.getY(), 0, sign.getHeight()));
                }
            }
        } catch (final BadLocationException failure) {
            throw new IllegalStateException(failure);
        }
        return lines.stream().map(line -> (int) line.getX()).toList();
    }

    /**
     * Returns an icon of the platform as an address with its drawing, because an IDE without a window has no icons.
     *
     * @param name group and name of the icon
     * @param dark whether the theme is dark
     * @return the address
     */
    @NotNull
    private static String icon(@NotNull final String name, final boolean dark) {
        final String[] names = name.split("\\.");
        final String path = "expui/" + StringUtil.decapitalize(names[0]) + "/" + StringUtil.decapitalize(names[1])
                + (dark ? "_dark.svg" : ".svg");
        try (InputStream drawing = AllIcons.class.getClassLoader().getResourceAsStream(path)) {
            return "data:image/svg+xml;base64," + Base64.getEncoder()
                    .encodeToString(Objects.requireNonNull(drawing, path).readAllBytes());
        } catch (final IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /**
     * Returns whether a picture has a colour somewhere.
     *
     * @param image the picture
     * @param color the colour without its transparency
     * @return whether a point has it
     */
    private static boolean contains(@NotNull final BufferedImage image, final int color) {
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if ((image.getRGB(x, y) & 0xFFFFFF) == color) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Paints a component at its size. Enlarged it would have wrong gaps, since a text is laid out for one size.
     *
     * @param component the component
     * @param background colour behind it
     * @param target file of the picture
     * @return the picture
     */
    @NotNull
    private static BufferedImage save(@NotNull final JComponent component, @NotNull final Color background,
                             @NotNull final Path target) {
        component.setBackground(background);
        component.setSize(new Dimension(560, 4_000));
        component.doLayout();
        final Dimension wanted = component.getPreferredSize();
        final Dimension size = new Dimension(Math.min(560, Math.max(200, wanted.width + 8)),
                Math.min(4_000, Math.max(20, wanted.height)));
        component.setSize(size);
        component.setPreferredSize(null);
        size.height = Math.min(4_000, Math.max(20, component.getPreferredSize().height));
        component.setSize(size);
        final BufferedImage image = new BufferedImage(size.width + 16, size.height + 16,
                BufferedImage.TYPE_INT_RGB);
        final Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(background);
            graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
            graphics.translate(8, 8);
            component.paint(graphics);
        } finally {
            graphics.dispose();
        }
        try {
            ImageIO.write(image, "png", target.toFile());
        } catch (final IOException failure) {
            throw new UncheckedIOException(failure);
        }
        return image;
    }

    /**
     * A component that becomes a picture.
     *
     * @param name name of the file
     * @param component the component
     * @param background colour behind it
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Picture(@NotNull String name, @NotNull JComponent component, @NotNull Color background) {
    }
}
