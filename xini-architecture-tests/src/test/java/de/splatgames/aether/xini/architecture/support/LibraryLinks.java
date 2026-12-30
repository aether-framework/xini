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
package de.splatgames.aether.xini.architecture.support;

import de.splatgames.aether.xini.architecture.support.LibraryDeclarations.Declared;
import de.splatgames.aether.xini.architecture.support.LibraryDeclarations.Kind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves the links of library docs, such as {@code [min()]}, {@code [List::find]} and {@code @see now}.
 *
 * <p>A name without a module means a declaration of the same module or of the prelude. A name of another module is
 * written with it: {@code xini.clock::now}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class LibraryLinks {

    /**
     * Form of a link target: an optional kind, the name and optional parentheses.
     */
    private static final String TARGET =
            "(?:([a-z]+)@)?([A-Za-z_][A-Za-z0-9_]*(?:(?:\\.|::)[A-Za-z_][A-Za-z0-9_]*)*)(\\(\\))?";

    /**
     * Text that is a link target as a whole.
     */
    private static final Pattern WHOLE_TARGET = Pattern.compile(TARGET);

    /**
     * Target in backticks between brackets, which is a link and no code.
     */
    private static final Pattern CODED_TARGET = Pattern.compile("\\[`(" + TARGET + ")`]");

    /**
     * Code span.
     */
    private static final Pattern CODE = Pattern.compile("(?<!`)(`+)(?!`).+?(?<!`)\\1(?!`)");

    /**
     * Brackets with what may follow them: a destination or a second label.
     */
    private static final Pattern BRACKETS =
            Pattern.compile("\\[([^\\[\\]]+)](?:\\(((?:[^()\\s]|\\(\\))*)\\)|\\[([^\\[\\]]*)])?");

    /**
     * Destination outside the library.
     */
    private static final Pattern ADDRESS = Pattern.compile("(?:https?://|mailto:)\\S+");

    /**
     * What each written kind stands for.
     */
    private static final Map<String, Set<Kind>> KINDS = Map.of(
            "type", Set.of(Kind.TYPE, Kind.ALIAS, Kind.ENUM, Kind.QUANTITY),
            "unit", Set.of(Kind.UNIT),
            "variant", Set.of(Kind.VARIANT),
            "fn", Set.of(Kind.FUNCTION),
            "method", Set.of(Kind.METHOD),
            "const", Set.of(Kind.CONSTANT));

    /**
     * Declarations that a link can name.
     */
    @NotNull private final List<Declared> declared;

    /**
     * Creates a resolver.
     *
     * @param declared declarations that a link can name
     * @throws NullPointerException if {@code declared} is {@code null}
     */
    public LibraryLinks(@NotNull final List<Declared> declared) {
        this.declared = List.copyOf(Objects.requireNonNull(declared, "declared"));
    }

    /**
     * Checks every link of a paragraph.
     *
     * @param paragraph text without code blocks
     * @param module id of the module that holds the text
     * @return one message for each broken link, in the order written
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public @Unmodifiable List<String> broken(@NotNull final String paragraph, @NotNull final String module) {
        Objects.requireNonNull(paragraph, "paragraph");
        Objects.requireNonNull(module, "module");
        final String prose = CODE.matcher(CODED_TARGET.matcher(paragraph).replaceAll("[$1]")).replaceAll(" ");
        final List<String> result = new ArrayList<>();
        final Matcher matcher = BRACKETS.matcher(prose);
        while (matcher.find()) {
            final String destination = matcher.group(2);
            final String second = matcher.group(3);
            final String target = destination != null ? destination
                    : second != null && !second.isBlank() ? second : matcher.group(1);
            // Brackets that hold no target are prose, but a written destination always means a link.
            if (destination != null || WHOLE_TARGET.matcher(target).matches()) {
                final String problem = this.problem(target, module);
                if (problem != null) {
                    result.add(problem);
                }
            }
        }
        return List.copyOf(result);
    }

    /**
     * Checks one link target.
     *
     * @param target target or address as written
     * @param module id of the module that holds the link
     * @return what is wrong, or {@code null} when the target names one declaration, a module or an address
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public String problem(@NotNull final String target, @NotNull final String module) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(module, "module");
        if (ADDRESS.matcher(target).matches()) {
            return null;
        }
        final Matcher matcher = WHOLE_TARGET.matcher(target);
        if (!matcher.matches()) {
            return "the link `" + target + "` is neither a name nor an address";
        }
        final String kind = matcher.group(1);
        final String name = matcher.group(2);
        final boolean called = matcher.group(3) != null;
        long found = this.declared.stream()
                .filter(each -> kind == null || KINDS.getOrDefault(kind, Set.of()).contains(each.kind()))
                .filter(each -> !called || each.kind() == Kind.FUNCTION || each.kind() == Kind.METHOD)
                .filter(each -> names(each, name, module)).count();
        if (!called && (kind == null || kind.equals("module"))
                && this.declared.stream().anyMatch(each -> name.equals("xini." + each.part().module()))) {
            found++;
        }
        if (found == 1) {
            return null;
        }
        return "the link `" + target + "` names " + (found == 0 ? "nothing" : "more than one declaration");
    }

    /**
     * Tells whether a name means a declaration.
     *
     * @param declared the declaration
     * @param name name as written in the link
     * @param module id of the module that holds the link
     * @return whether the name means the declaration
     */
    private static boolean names(@NotNull final Declared declared, @NotNull final String name,
                                 @NotNull final String module) {
        final String id = declared.id();
        final String home = declared.part().module();
        final String local = declared.kind() == Kind.FUNCTION
                ? id.substring(id.startsWith(home + "::") ? home.length() + 2 : home.length() + 1)
                : id.replace(".", "::");
        return name.equals("xini." + home + "::" + local)
                || name.equals(local) && (home.equals(module) || home.equals("prelude"));
    }
}
