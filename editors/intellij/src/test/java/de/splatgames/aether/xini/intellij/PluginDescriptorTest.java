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

package de.splatgames.aether.xini.intellij;

import de.splatgames.aether.xini.intellij.lang.XiniPsiLanguage;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that {@code META-INF/plugin.xml} names the same identity as the Java sources.
 *
 * <p>The implementation classes are compared as literal names; the descriptor is a resource, so no class needs
 * loading.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PluginDescriptorTest {

    /**
     * Root element of the parsed plugin descriptor, read once for all cases.
     */
    private static Element plugin;

    /**
     * Parses the plugin descriptor from the test class path with external entities and DTD loading disabled.
     *
     * @throws Exception if the descriptor is missing or not well-formed
     */
    @BeforeAll
    static void parse() throws Exception {
        final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        final DocumentBuilder builder = factory.newDocumentBuilder();
        try (InputStream input = PluginDescriptorTest.class.getClassLoader()
                .getResourceAsStream("META-INF/plugin.xml")) {
            assertNotNull(input, "META-INF/plugin.xml is not on the test class path");
            final Document document = builder.parse(input);
            plugin = document.getDocumentElement();
        }
    }

    @Test
    @DisplayName("the root element is idea-plugin")
    void rootElement() {
        assertEquals("idea-plugin", plugin.getTagName());
    }

    @Test
    @DisplayName("the plugin id equals the identity constant")
    void pluginId() {
        assertEquals(XiniIdentity.PLUGIN_ID, text("id"));
        assertEquals("de.splatgames.aether.xini", text("id"));
    }

    @Test
    @DisplayName("the plugin name is XINI")
    void pluginName() {
        assertEquals("XINI", text("name"));
    }

    @Test
    @DisplayName("the file type carries the display name and the extension of the identity")
    void fileType() {
        final Element fileType = only("fileType");
        assertEquals(XiniIdentity.DISPLAY_NAME, fileType.getAttribute("name"));
        assertEquals(XiniIdentity.FILE_EXTENSION, fileType.getAttribute("extensions"));
        assertEquals("XINI", fileType.getAttribute("name"));
        assertEquals("xini", fileType.getAttribute("extensions"));
        assertEquals("INSTANCE", fileType.getAttribute("fieldName"));
    }

    @Test
    @DisplayName("the file type names the XINI file type class")
    void fileTypeClass() {
        assertEquals("de.splatgames.aether.xini.intellij.XiniFileType",
                only("fileType").getAttribute("implementationClass"));
    }

    @Test
    @DisplayName("the LSP integration provider names the XINI provider class")
    void integrationProvider() {
        assertEquals("de.splatgames.aether.xini.intellij.XiniLspIntegrationProvider",
                only("platform.lsp.integrationProvider").getAttribute("implementation"));
    }

    @Test
    @DisplayName("the colour settings page names the XINI page class")
    void colorSettingsPage() {
        assertEquals("de.splatgames.aether.xini.intellij.XiniColorSettingsPage",
                only("colorSettingsPage").getAttribute("implementation"));
    }

    @ParameterizedTest
    @CsvSource({"additionalLibraryRootsProvider, implementation, XiniLibraryRootsProvider",
            "codeInsight.lineMarkerProvider, implementationClass, overrides.XiniOverridesMarkers",
            "postStartupActivity, implementation, XiniLibraryPresence$Search",
            "lang.syntaxHighlighterFactory, implementationClass, XiniHighlighterFactory",
            "lang.parserDefinition, implementationClass, lang.XiniParserDefinition",
            "psi.referenceContributor, implementation, XiniLibraryReferences",
            "psi.implicitReferenceProvider, implementation, XiniUses",
            "platform.backend.documentation.inlineDocumentationProvider, implementation, XiniInlineDocumentation",
            "platform.backend.documentation.linkHandler, implementation, XiniDocLinks",
            "lang.psiStructureViewFactory, implementationClass, structure.XiniStructureViewFactory",
            "breadcrumbsInfoProvider, implementation, structure.XiniBreadcrumbs",
            "psi.declarationProvider, implementation, usages.XiniDeclarations",
            "searcher, implementationClass, usages.XiniUsageSearcher",
            "codeInsight.gotoSuper, implementationClass, overrides.XiniGotoSuper",
            "extendWordSelectionHandler, implementation, moving.XiniSelectionHandler",
            "basicWordSelectionFilter, implementation, moving.XiniWordFilter",
            "statementUpDownMover, implementation, moving.XiniMover",
            "lang.commenter, implementationClass, typing.XiniCommenter",
            "lang.braceMatcher, implementationClass, typing.XiniBraceMatcher",
            "lang.quoteHandler, implementationClass, typing.XiniQuoteHandler",
            "lang.surroundDescriptor, implementationClass, XiniSurroundDescriptor",
            "lineIndentProvider, implementation, typing.XiniLineIndentProvider",
            "inlineActionHandler, implementation, XiniInlineHandler",
            "lang.refactoringSupport, implementationClass, XiniRefactoringSupport",
            "enterBetweenBracesDelegate, implementationClass, typing.XiniEnterBetweenBraces",
            "typingActionsExtension, implementation, typing.XiniTypingActions",
            "typedHandler, implementation, typing.XiniBracketHandler",
            "backspaceHandlerDelegate, implementation, typing.XiniBackspaceHandler",
            "copyPastePreProcessor, implementation, typing.XiniPasteHandler",
            "completion.contributor, implementationClass, typing.XiniItemInsertion",
            "lookup.charFilter, implementation, typing.XiniAcceptingCharacters",
            "vfs.asyncListener, implementation, XiniHighlighterFactory$Renames"})
    @DisplayName("the extensions name their classes")
    void extensions(final String tag, final String attribute, final String type) throws Exception {
        final String name = "de.splatgames.aether.xini.intellij." + type;

        assertEquals(name, only(tag).getAttribute(attribute));
        assertEquals(name, Class.forName(name, false, PluginDescriptorTest.class.getClassLoader()).getName());
    }

    @Test
    @DisplayName("Enter has a handler for comments, one for open brackets and one for strings")
    void enterHandlers() throws Exception {
        final NodeList nodes = plugin.getElementsByTagName("enterHandlerDelegate");
        final List<String> names = new ArrayList<>();
        for (int index = 0; index < nodes.getLength(); index++) {
            final String name = ((Element) nodes.item(index)).getAttribute("implementation");
            names.add(Class.forName(name, false, PluginDescriptorTest.class.getClassLoader()).getSimpleName());
        }

        assertEquals(List.of("XiniEnterInComment", "XiniEnterAfterBrace", "XiniEnterInString"), names);
    }

    @Test
    @DisplayName("library files and project files have one documentation each")
    void documentations() throws Exception {
        final NodeList nodes = plugin.getElementsByTagName("platform.backend.documentation.targetProvider");
        final List<String> names = new ArrayList<>();
        for (int index = 0; index < nodes.getLength(); index++) {
            final String name = ((Element) nodes.item(index)).getAttribute("implementation");
            names.add(Class.forName(name, false, PluginDescriptorTest.class.getClassLoader()).getSimpleName());
        }
        assertEquals(List.of("XiniLibraryDocumentation", "XiniDocumentation"), names);
    }

    @Test
    @DisplayName("library files and project files have one folding builder each")
    void foldingBuilders() throws Exception {
        final NodeList nodes = plugin.getElementsByTagName("lang.foldingBuilder");
        final List<String> names = new ArrayList<>();
        for (int index = 0; index < nodes.getLength(); index++) {
            final Element builder = (Element) nodes.item(index);
            final String name = builder.getAttribute("implementationClass");
            assertEquals("XINI", builder.getAttribute("language"), name);
            assertEquals(name, Class.forName(name, false, PluginDescriptorTest.class.getClassLoader()).getName());
            names.add(name);
        }
        assertEquals(List.of("de.splatgames.aether.xini.intellij.XiniLibraryFolding",
                "de.splatgames.aether.xini.intellij.structure.XiniFolding"), names);
    }

    @Test
    @DisplayName("the plugin listens for early navigation, made-up values, a wish to format and new XINI files")
    void listeners() throws Exception {
        final NodeList listeners = plugin.getElementsByTagName("listener");
        final List<String> found = new ArrayList<>();
        for (int index = 0; index < listeners.getLength(); index++) {
            final Element listener = (Element) listeners.item(index);
            final String name = listener.getAttribute("class");
            assertEquals(name, Class.forName(name, false, PluginDescriptorTest.class.getClassLoader()).getName());
            found.add(listener.getAttribute("topic") + " " + name);
        }

        assertEquals(List.of("com.intellij.openapi.actionSystem.ex.AnActionListener "
                        + "de.splatgames.aether.xini.intellij.usages.XiniStartingNavigation",
                "com.intellij.openapi.command.CommandListener "
                        + "de.splatgames.aether.xini.intellij.XiniValueSelection",
                "com.intellij.openapi.actionSystem.ex.AnActionListener "
                        + "de.splatgames.aether.xini.intellij.formatting.XiniAskedFormatting",
                "com.intellij.openapi.vfs.newvfs.BulkFileListener "
                        + "de.splatgames.aether.xini.intellij.XiniLibraryPresence$Arrival"), found);
    }

    @Test
    @DisplayName("the file type and the extensions of the language name it")
    void languageKeys() {
        for (final String tag : List.of("fileType", "lang.parserDefinition", "lang.syntaxHighlighterFactory",
                "psi.referenceContributor", "lang.psiStructureViewFactory", "lang.commenter", "lang.braceMatcher",
                "lang.quoteHandler", "lang.surroundDescriptor", "completion.contributor", "enterBetweenBracesDelegate",
                "codeInsight.lineMarkerProvider")) {
            assertEquals("XINI", only(tag).getAttribute("language"), tag);
        }
        assertEquals("XINI", XiniPsiLanguage.INSTANCE.getID());
    }

    @Test
    @DisplayName("the plugin requires build 262 or newer")
    void sinceBuild() {
        assertEquals("262", only("idea-version").getAttribute("since-build"));
    }

    @Test
    @DisplayName("the build script sets since-build 262 and no until-build")
    void buildScriptRange() throws Exception {
        final String script = java.nio.file.Files.readString(java.nio.file.Path.of("build.gradle.kts"));

        assertTrue(script.contains("sinceBuild = \"262\""), "sinceBuild");
        assertTrue(script.contains("untilBuild = provider { null }"), "untilBuild");
        assertFalse(plugin.getElementsByTagName("idea-version").item(0).getAttributes()
                .getNamedItem("until-build") != null, "until-build in plugin.xml");
    }

    @Test
    @DisplayName("the plugin depends on the platform and on its LSP module")
    void dependencies() {
        final NodeList nodes = plugin.getElementsByTagName("depends");
        final List<String> modules = new ArrayList<>();
        for (int index = 0; index < nodes.getLength(); index++) {
            modules.add(nodes.item(index).getTextContent().strip());
        }
        assertEquals(List.of("com.intellij.modules.platform", "com.intellij.modules.lsp"), modules);
    }

    /**
     * Returns the stripped text of the single element with a tag name.
     *
     * @param tag tag name of the element
     * @return its text without surrounding white space
     */
    @NotNull
    private static String text(@NotNull final String tag) {
        return only(tag).getTextContent().strip();
    }

    /**
     * Returns the single element with a tag name and fails when there is none or more than one.
     *
     * @param tag tag name of the element
     * @return the element
     */
    @NotNull
    private static Element only(@NotNull final String tag) {
        final NodeList nodes = plugin.getElementsByTagName(tag);
        assertEquals(1, nodes.getLength(), "number of <" + tag + "> elements");
        return (Element) nodes.item(0);
    }
}
