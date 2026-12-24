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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Formats every range of lines of many small files and compares what is left with the file before.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class SelectedLinesTest {

    /**
     * Files whose lines hold empty texts, lists and maps, and comments between them.
     */
    @NotNull
    private static final List<String> EMPTY_VALUES = List.of(
            "#xini 1\nl = [\"\",\n  \"\"]\nm = ['',\n\"\", ''\n, \"\"]\nn = [\"\"\n]\n",
            "#xini 1\nl = [[],\n []]\nm = [[\n], [ ],\n[\n[]]]\nk   =   []\n",
            "#xini 1\nm = { a =\n \"\", b = \"\",\n c =\n \"\" }\nn = {}\no = { a = {\n}, b = {} }\n",
            "#xini 1\nl = [ # one\n\"\", # two\n# three\n'', []\n, {} # four\n]\n",
            "#xini 1\nl = [\"\", ; one\n; two\n\n\"\"\n; three\n]\n[a]\n  k   =   \"\"\n# end\nn=''\n",
            "#xini 1\nl = [1 ; c\n, # one\n 2, \"\"]\nx   =   \"\"\n",
            "#xini 1\n#scripts allow\nx = ${ a +\n\"\" }\ny = ${\"\"\n+ \"\" }\nz   =   ${ \"\" }\n",
            "#xini 1\n#scripts allow\nscript {\nfn a(s: string) -> string {\n// one\ns + \"\" +\n\"\" // two\n}\n\n"
                    + "  fn b() -> string { \"\" }\n  const C: string =\n\"\";\n}\n",
            "#xini 1.0\n#include   \"a.xini\"\n#include   'b.xini'\nsecret   read-only k   =   \"\"\n"
                    + "unit T: long { a = 1 }\nunit U: long {\n  a = 1 # one\n  , b = 2\n}\nl = [\"\",\n\"\"]\n",
            "  #xini 1\nk = \"\"\"\n  \"\"\n  #include \"a\"\n  \"\"\"\nl = [\"\"\n, \"\"\n]",
            "#xini 1\r\nl = [\"\",\r\n  \"\"]\r\nm = {\r\n}\r\n",
            "#xini 1\nk = ${HOME:-/tmp}\nl = [\"\",\n\"\"]\n#if   A\nm = [\"\",\n''\n]\n#endif\n");

    @Test
    @DisplayName("no range of lines loses, doubles or moves a token or a comment, or changes a declaration beside it")
    void everyRangeOfLines() throws IOException {
        final Map<String, String> files = new LinkedHashMap<>();
        for (final String folder : new String[] {"corpus", "scripts"}) {
            try (Stream<Path> paths = Files.list(Path.of("..", "xini-format", "src", "test", "resources", "de",
                    "splatgames", "aether", "xini", "format", folder))) {
                for (final Path path : paths.filter(path -> path.toString().endsWith("ini")).sorted().toList()) {
                    files.put(path.getFileName().toString(), Files.readString(path));
                }
            }
        }
        assertThat(files).hasSizeGreaterThan(30);
        for (final String text : EMPTY_VALUES) {
            files.put("empty" + files.size() + ".xini", text);
        }
        int changed = 0;
        for (final Map.Entry<String, String> file : files.entrySet()) {
            changed += check(file.getKey(), file.getValue());
        }
        assertThat(changed).isGreaterThan(500);
    }

    /**
     * Formats every range of lines of a file.
     *
     * @param name name of the file
     * @param text its text
     * @return number of ranges that changed it
     */
    private static int check(@NotNull final String name, @NotNull final String text) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of(name, text));
        final LineMap lines = unit.text().lines();
        final List<String> content = content(name, text);
        final List<TextRange> declarations = declarations(text);
        int changed = 0;
        for (int first = 0; first < lines.lineCount(); first++) {
            int start = lines.lineStart(first);
            int end = lines.lineEnd(first);
            for (int last = first; last < lines.lineCount(); last++) {
                final int from = lines.lineStart(last);
                final int to = lines.lineEnd(last);
                for (final TextRange declaration : declarations) {
                    if (declaration.start() < to && declaration.end() > from) {
                        start = Math.min(start, declaration.start());
                        end = Math.max(end, declaration.end());
                        break;
                    }
                }
                end = Math.max(end, to);
                final XiniFormatting.Outcome outcome = XiniFormatting.outcome(unit,
                        List.of(new TextRange(lines.lineStart(first), to)), 4, true, Cancellation.none());
                final String place = name + " lines " + (first + 1) + " to " + (last + 1) + " of\n" + text;
                if (outcome.reason() != null) {
                    assertThat(outcome.reason()).as(place).doesNotContain("of their own");
                }
                if (outcome.text() != null) {
                    changed++;
                    assertThat(content(name, outcome.text())).as(place).isEqualTo(content);
                    assertThat(outcome.text()).as(place).startsWith(text.substring(0, start).stripTrailing())
                            .endsWith(text.substring(end).stripLeading());
                }
            }
        }
        return changed;
    }

    /**
     * Returns the parts of a text that change as a whole when one of their lines is formatted.
     *
     * @param text the text
     * @return entries, units and items of scripts with the smallest ones first
     */
    @NotNull
    private static List<TextRange> declarations(@NotNull final String text) {
        final List<TextRange> ranges = new ArrayList<>();
        final List<SyntaxNode> pending = new ArrayList<>(List.of(XiniLanguage.xini().parse(
                SourceUnit.standalone(SourceText.of("a.xini", text))).tree().root()));
        while (!pending.isEmpty()) {
            final SyntaxNode node = pending.removeLast();
            final XiniKind kind = XiniKind.of(node.kind());
            if (XiniKindSets.SCRIPT_ITEMS.contains(node.kind()) || kind == XiniKind.ENTRY
                    || kind == XiniKind.UNIT_DECLARATION || kind == XiniKind.SCRIPT_BLOCK) {
                ranges.add(node.range());
            }
            pending.addAll(node.children());
        }
        ranges.sort(Comparator.comparingInt(TextRange::length));
        return ranges;
    }

    /**
     * Returns the tokens and comments of a text without what the formatter may rewrite.
     *
     * @param name name of the file
     * @param text its text
     * @return kind and text of each token in their order, with modifiers sorted, then the comments in theirs
     */
    @NotNull
    private static List<String> content(@NotNull final String name, @NotNull final String text) {
        // Blanks in front of the first line would hide a '#xini' line there.
        final String visible = name.endsWith(".xini") ? text.replaceFirst("^\\s+(?=#xini)", "") : text;
        final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(SourceText.of(name, visible)));
        final List<String> tokens = new ArrayList<>();
        final List<String> comments = new ArrayList<>();
        final List<String> modifiers = new ArrayList<>();
        for (final SyntaxToken token : parse.tree().root().descendantTokens()) {
            Stream.concat(token.leadingTrivia().stream(), token.trailingTrivia().stream())
                    .filter(piece -> XiniKindSets.COMMENTS.contains(piece.kind()))
                    .map(SyntaxTrivia::text).map(String::strip).forEach(comments::add);
            final XiniKind kind = XiniKind.of(token.kind());
            final SyntaxNode parent = token.parent();
            final XiniKind owner = parent == null ? XiniKind.ROOT_SECTION : XiniKind.of(parent.kind());
            if (owner == XiniKind.MODIFIER) {
                modifiers.add(token.text());
                continue;
            }
            tokens.addAll(modifiers.stream().sorted().toList());
            modifiers.clear();
            if (kind == XiniKind.R_BRACE && owner == XiniKind.UNIT_LIST && !tokens.getLast().equals("COMMA ,")) {
                tokens.add("COMMA ,");
            }
            tokens.add(switch (owner) {
                case INCLUDE_DIRECTIVE -> token.text().replace('"', '\'');
                case XINI_DIRECTIVE -> token.text().replace(".0", "");
                default -> kind.name() + " " + token.text().replace("\r\n", "\n");
            });
        }
        tokens.addAll(comments);
        return tokens;
    }
}
