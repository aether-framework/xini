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
package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.BuiltinSignature.Receiver;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds a type for a value of which only a field or a method is known.
 *
 * <p>A type of the file comes before a built-in one. Several built-in types can have the same method; then the one
 * that configuration files use most is taken. The answer is a proposal that the check of the changed text confirms.
 *
 * <h2>Thread safety</h2>
 * The class has no state.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class MemberTypes {

    /**
     * The built-in types with methods as a declaration writes them, the most used one first.
     */
    @NotNull
    private static final @Unmodifiable List<Map.Entry<Receiver, String>> RECEIVERS = List.of(
            Map.entry(Receiver.STRING, "string"), Map.entry(Receiver.LIST, "List<int>"),
            Map.entry(Receiver.MAP, "Map<string, int>"), Map.entry(Receiver.OPTION, "int?"),
            Map.entry(Receiver.RESULT, "Result<int, string>"), Map.entry(Receiver.INTEGER, "int"),
            Map.entry(Receiver.NUMERIC, "int"), Map.entry(Receiver.FLOAT, "double"),
            Map.entry(Receiver.CHAR, "char"), Map.entry(Receiver.DURATION, "duration"),
            Map.entry(Receiver.SIZE, "size"), Map.entry(Receiver.DATE, "date"), Map.entry(Receiver.TIME, "time"),
            Map.entry(Receiver.DATETIME, "datetime"), Map.entry(Receiver.OFFSETDATETIME, "offsetdatetime"),
            Map.entry(Receiver.PERIOD, "period"));

    /**
     * The name of a type without type parameters at the start of its declaration or of its functions.
     */
    @NotNull
    private static final Pattern OWNER = Pattern.compile(
            "(?:pub(?:\\([^)]*\\))?\\s+)?(?:struct|impl)\\s+([\\p{L}_][\\p{L}\\p{N}_]*)\\s*\\{");

    /**
     * Holds no state.
     */
    private MemberTypes() {
    }

    /**
     * Finds a type with a field or a method.
     *
     * @param root the syntax of the file
     * @param member the name of the field or method
     * @param isMethod whether it is called
     * @return the type as a declaration writes it, or {@code null} when none has it
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    static String find(@NotNull final SyntaxNode root, @NotNull final String member, final boolean isMethod) {
        Objects.requireNonNull(root, "root");
        final XiniKind kind = isMethod ? XiniKind.FN_DECL : XiniKind.FIELD_DECL;
        final Pattern declared = Pattern.compile("(?:pub(?:\\([^)]*\\))?\\s+)?" + (isMethod ? "fn\\s+" : "")
                + Pattern.quote(Objects.requireNonNull(member, "member")) + "\\s*[(:]");
        for (final SyntaxNode node : root.descendants()) {
            final SyntaxNode type = node.kind().equals(kind.kind()) && declared.matcher(node.text()).lookingAt()
                    ? node.parent() : null;
            final Matcher owner = OWNER.matcher(type == null ? "" : type.text());
            if (owner.lookingAt()) {
                return owner.group(1);
            }
        }
        final Set<Receiver> receivers = EnumSet.noneOf(Receiver.class);
        for (final BuiltinSignature signature : BuiltinSignatures.standard().all()) {
            if (isMethod && signature.form() == BuiltinSignature.Form.METHOD && signature.name().equals(member)) {
                final boolean _ = receivers.add(signature.receiver());
            }
        }
        return RECEIVERS.stream().filter(one -> receivers.contains(one.getKey())).map(Map.Entry::getValue)
                .findFirst().orElse(null);
    }
}
