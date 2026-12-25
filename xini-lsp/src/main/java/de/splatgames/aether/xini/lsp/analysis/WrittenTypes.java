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

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.lsp.analysis.XiniEditorLoad;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Names types as a file writes them.
 *
 * <p>Some built-in types have two names, such as {@code bool} and {@code boolean}, and the checked type knows only one
 * of them. A reader looks for the one in the file. The checked type decides what is shown; the file only says which of
 * two names for the same type it uses, so a text that says something else is never shown.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class WrittenTypes {

    /**
     * A word or a mark in a type.
     */
    private static final Pattern PART = Pattern.compile("\\w+|\\S");

    /**
     * Prevents instances.
     */
    private WrittenTypes() {
    }

    /**
     * Returns the name of a type that messages use, whichever of its names the file writes.
     *
     * @param written the name in the file
     * @return the first name of a built-in type, and any other text unchanged
     * @throws NullPointerException if {@code written} is {@code null}
     */
    @NotNull
    public static String canonical(@NotNull final String written) {
        final XiniType type = XiniType.builtIn(Objects.requireNonNull(written, "written"));
        return type == null ? written : type.name();
    }

    /**
     * Gives the types in a text the names that a file uses at a place.
     *
     * @param shown the text with checked types, such as {@code : boolean}
     * @param text the text of the file
     * @param offset where the same types stand in the file, with or without blanks in front
     * @return the text with the names of the file, or unchanged when the file says something else there
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static String at(@NotNull final String shown, @NotNull final String text, final int offset) {
        Objects.requireNonNull(shown, "shown");
        if (offset < 0 || offset > Objects.requireNonNull(text, "text").length()) {
            return shown;
        }
        final Matcher parts = PART.matcher(shown);
        final Matcher written = PART.matcher(text);
        written.region(offset, text.length());
        final StringBuilder named = new StringBuilder();
        while (parts.find()) {
            if (!written.find() || !canonical(written.group()).equals(canonical(parts.group()))) {
                return shown;
            }
            parts.appendReplacement(named, Matcher.quoteReplacement(written.group()));
        }
        return parts.appendTail(named).toString();
    }

    /**
     * Gives the type of a member the names that the declaration around it uses.
     *
     * @param load the load of the request
     * @param owner the struct or enum that declares the member
     * @param name the name of the member
     * @param shown the text behind the name, such as {@code : boolean} or {@code (int, int)}
     * @return the text with the names of the file, or unchanged when the member is not found
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static String ofMember(@NotNull final XiniEditorLoad load, @NotNull final XiniSymbol.Item owner,
                                  @NotNull final String name, @NotNull final String shown) {
        final XiniDocument document = load.graph().find(owner.file());
        final ScriptItems.Declaration declaration = document == null ? null : load.evaluator()
                .get(XiniScriptQueries.SCRIPT_ITEMS, new FileKey(load.key(), owner.file()))
                .find(owner.name().text(), owner.namespace());
        if (declaration == null) {
            return shown;
        }
        final Matcher place = Pattern.compile("\\b" + Pattern.quote(name) + "\\b").matcher(document.text());
        place.region(declaration.nameSpan().end(), declaration.span().end());
        while (place.find()) {
            final String named = at(shown, document.text(), place.end());
            if (!named.equals(shown)) {
                return named;
            }
        }
        return shown;
    }

    /**
     * Gives the type of a key the names that its annotation uses.
     *
     * @param load the load of the request
     * @param file the file that declares the key
     * @param path the path of the key
     * @param shown the type of the key
     * @return the type with the names of the file, or unchanged when the file declares no type for the key
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static String ofKey(@NotNull final XiniEditorLoad load, @NotNull final ResourceId file,
                               @NotNull final XiniPath path, @NotNull final String shown) {
        final XiniDocument document = load.graph().find(file);
        final Declaration declaration = document == null ? null : load.evaluator()
                .get(XiniModelQueries.FILE_ENTRIES, new FileKey(load.key(), file)).find(path).stream()
                .filter(Declaration::hasTypeAnnotation).findFirst().orElse(null);
        final Span type = declaration == null ? null : declaration.typeSpan();
        return type == null ? shown : at(shown, document.text(), type.start());
    }
}
