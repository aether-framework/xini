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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the library the build has exported from the bundled language server.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class PackedLibraryTest {

    /**
     * Token types that XINI shows in the colour of plain text.
     */
    private static final Set<String> PLAIN_TYPES = Set.of();

    /**
     * Link to a declaration in rendered documentation.
     */
    private static final Pattern LINK = Pattern.compile("psi_element://([^#\"]++)#([0-9]++)");

    @Test
    @DisplayName("lists the four modules, each with its place")
    void listsModules() {
        final List<XiniLibrary.Module> modules = XiniLibrary.modules();

        assertEquals(List.of("xini:prelude", "xini:clock", "xini:env", "xini:random"),
                modules.stream().map(XiniLibrary.Module::name).toList());
        assertEquals(List.of("prelude", "clock.xini", "env.xini", "random.xini"),
                modules.stream().map(XiniLibrary.Module::path).toList());
        for (final XiniLibrary.Module module : modules) {
            assertTrue(module.version().matches("\\d+\\.\\d+\\.\\d+(-.+)?"), module.toString());
        }
    }

    @Test
    @DisplayName("every text has an index with colours, documentation and foldable parts")
    void everyTextHasAnIndex() throws Exception {
        final List<String> addresses = addresses();

        assertEquals(32, addresses.size(), addresses.toString());
        for (final String address : addresses) {
            final XiniLibraryIndex index = XiniLibraryIndex.of(address);
            assertNotNull(index, address);
            assertFalse(index.tokens().isEmpty(), address);
        }
        final XiniLibraryIndex list = XiniLibraryIndex.of("xini:prelude/collections/list");
        assertFalse(list.hovers().isEmpty());
        assertFalse(list.folds().isEmpty());
        assertFalse(list.links().isEmpty());
    }

    @Test
    @DisplayName("every link ends on a packed text, on the name it stands for")
    void everyLinkEndsOnText() throws Exception {
        for (final String address : addresses()) {
            final String text = XiniLibrary.text(address);
            for (final XiniLibraryIndex.Link link : XiniLibraryIndex.of(address).links()) {
                final String target = XiniLibrary.text(link.address());
                assertNotNull(target, address + " " + link);
                assertTrue(link.targetEnd() <= target.length(), address + " " + link);
                final String name = target.substring(link.targetStart(), link.targetEnd());
                final String use = text.substring(link.start(), link.end());
                assertTrue(use.equals(name) || use.equals("Self") || use.endsWith("::" + name)
                        || use.equals(name + "()"), address + " " + use + " -> " + name);
            }
        }
    }

    @Test
    @DisplayName("every documentation comment becomes HTML without visible Markdown, and its links lead on")
    void everyCommentIsRendered() throws Exception {
        final List<String> problems = new ArrayList<>();
        int comments = 0;
        int links = 0;
        for (final String address : addresses()) {
            final String text = XiniLibrary.text(address);
            final XiniLibraryIndex index = XiniLibraryIndex.of(address);
            final List<XiniDocComments.Comment> found = XiniDocComments.scan(text, true, null, () -> { });
            assertTrue(text.startsWith("//!", found.getFirst().start()), address);
            for (final XiniDocComments.Comment comment : found) {
                comments++;
                final String html = XiniDocHtml.render(text, comment,
                        (final int start, final int end) -> XiniDocLinks.address(index, start, end));
                final String shown = html.replaceAll("(?s)<pre.*?</pre>|<code>.*?</code>", "")
                        .replaceAll("<[^>]*+>", "");
                if (html.isEmpty() || shown.matches("(?s).*(?:`|\\*\\*|\\]\\(|///|//!|(?:^|\\n)#|@[a-z]).*")) {
                    problems.add(address + " " + comment + " " + html);
                }
                final Matcher link = LINK.matcher(html);
                while (link.find()) {
                    links++;
                    final XiniLibraryIndex target = XiniLibraryIndex.of(link.group(1));
                    if (target == null || target.hoverAt(Integer.parseInt(link.group(2))) == null) {
                        problems.add(address + " leads nowhere: " + link.group());
                    }
                }
            }
        }
        assertEquals(List.of(), problems);
        assertTrue(comments > 200, comments + " comments");
        assertTrue(links > 20, links + " links");
    }

    @Test
    @DisplayName("the module of the prelude states the version its files inherit")
    void preludeStatesItsVersion() {
        assertEquals("1.0", XiniDocComments.version(XiniLibrary.text("xini:prelude/module")));
    }

    @Test
    @DisplayName("every token type has a colour or is known to be plain")
    void everyTokenHasAColour() throws Exception {
        final Set<String> missing = new TreeSet<>();
        for (final String address : addresses()) {
            for (final XiniLibraryIndex.Token token : XiniLibraryIndex.of(address).tokens()) {
                if (XiniLibraryHighlighterProvider.Highlighter.typeOf(token)
                        == XiniLibraryHighlighterProvider.Highlighter.PLAIN && !PLAIN_TYPES.contains(token.type())) {
                    missing.add(token.type());
                }
            }
        }
        assertEquals(Set.of(), missing);
    }

    /**
     * Returns the addresses of all packed texts.
     *
     * @return the addresses in a stable order
     * @throws IOException if the packed files cannot be listed
     * @throws URISyntaxException if the place of the packed files has no path
     */
    @NotNull
    private static List<String> addresses() throws IOException, URISyntaxException {
        final URL list = XiniLibrary.class.getResource("/xini-library/modules.txt");
        assertNotNull(list, "the library was not exported");
        if (!"jar".equals(list.getProtocol())) {
            return addresses(Path.of(list.toURI()).getParent());
        }
        try (FileSystem jar = FileSystems.newFileSystem(list.toURI(), Map.of())) {
            return addresses(jar.getPath("/xini-library"));
        }
    }

    /**
     * Returns the addresses of the texts below a directory.
     *
     * @param root directory of the library
     * @return the addresses in a stable order
     * @throws IOException if the directory cannot be listed
     */
    @NotNull
    private static List<String> addresses(@NotNull final Path root) throws IOException {
        final List<String> addresses = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            files.filter(Files::isRegularFile).map(file -> root.relativize(file).toString().replace('\\', '/'))
                    .filter(entry -> !"modules.txt".equals(entry)).sorted().forEach(entry -> {
                        final String address = XiniLibrary.addressOf(entry);
                        assertNotNull(address, entry);
                        addresses.add(address);
                    });
        }
        return addresses;
    }
}
