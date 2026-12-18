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

package de.splatgames.aether.xini.script.type;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Reads the rows of the built-in signature table.
 *
 * <p>The rows are constants of this library, so a mistake in one is a mistake of its author: it ends in an exception
 * that quotes the row, never in a partly read table. A row has one of two forms:
 * <pre>
 * [mut ]receiver.name[ | name ...][&lt;P[: bound], ...&gt;](name: type, ...) -&gt; type[ where T: bound]
 * receiver: const NAME[ | NAME ...]: type
 * </pre>
 * Several names share the rest of the row. A type is a name with optional arguments, {@code ()}, a tuple, or a function
 * {@code (T) -> U}, each with any number of {@code ?} behind it; the {@code ?} behind a function belongs to its result.
 * A space separates tokens and has no meaning of its own.
 *
 * <p>An instance reads one row on one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SignatureParser {

    /**
     * Row being read.
     */
    @NotNull private final String row;
    /**
     * Names that may stand for a type in this row.
     */
    @NotNull private final Set<String> variables = new HashSet<>();
    /**
     * Names that occur in a parameter.
     */
    @NotNull private final Set<String> used = new HashSet<>();
    /**
     * Index of the next unread character.
     */
    private int position;

    /**
     * Starts at the beginning of a row.
     *
     * @param row the row
     */
    private SignatureParser(@NotNull final String row) {
        this.row = row;
    }

    /**
     * Reads one row.
     *
     * @param row the row
     * @return one signature per name
     * @throws NullPointerException if {@code row} is {@code null}
     * @throws IllegalStateException if the row is malformed
     */
    @NotNull
    static List<BuiltinSignature> parse(@NotNull final String row) {
        return new SignatureParser(Objects.requireNonNull(row, "row")).signatures();
    }

    /**
     * Reads the whole row.
     *
     * @return one signature per name
     */
    @NotNull
    private List<BuiltinSignature> signatures() {
        String word = this.word();
        final boolean mutating = "mut".equals(word);
        if (mutating) {
            word = this.word();
        }
        final BuiltinSignature.Receiver receiver = this.receiver(word);
        this.variables.addAll(receiver.names());
        final boolean constant = !mutating && this.accept(":");
        if (constant) {
            this.expect("const");
        } else {
            this.expect(".");
        }
        final List<String> names = new ArrayList<>();
        do {
            names.add(this.word());
        } while (this.accept("|"));
        final int rest = this.position;
        if (constant) {
            this.expect(":");
            final SignatureType type = this.type();
            return this.build(names, name -> new BuiltinSignature(BuiltinSignature.Form.CONSTANT, receiver, name,
                    List.of(), List.of(), type, null, false, receiver.key() + ": const " + name
                            + this.row.substring(rest)));
        }
        final List<BuiltinSignature.TypeParameter> declared = this.typeParameters();
        final List<BuiltinSignature.Parameter> parameters = this.parameters();
        final List<BuiltinSignature.TypeParameter> typeParameters = new ArrayList<>(declared.size());
        for (final BuiltinSignature.TypeParameter parameter : declared) {
            typeParameters.add(new BuiltinSignature.TypeParameter(parameter.name(), parameter.bound(),
                    !this.used.contains(parameter.name())));
        }
        this.expect("->");
        final SignatureType result = this.type();
        final BuiltinSignature.TypeParameter constraint = this.constraint(receiver);
        final BuiltinSignature.Form form = receiver == BuiltinSignature.Receiver.PRELUDE
                ? BuiltinSignature.Form.FUNCTION : BuiltinSignature.Form.METHOD;
        return this.build(names, name -> new BuiltinSignature(form, receiver, name, typeParameters, parameters, result,
                constraint, mutating, (mutating ? "mut " : "") + receiver.key() + '.' + name
                        + this.row.substring(rest)));
    }

    /**
     * Makes one signature per name at the end of the row.
     *
     * @param names the names
     * @param factory maker of a signature
     * @return the signatures in the order of the names
     */
    @NotNull
    private List<BuiltinSignature> build(@NotNull final List<String> names,
                                         @NotNull final SignatureFactory factory) {
        if (this.peek() != 0) {
            throw this.malformed("the end of the row");
        }
        final List<BuiltinSignature> signatures = new ArrayList<>(names.size());
        for (final String name : names) {
            signatures.add(factory.create(name));
        }
        return signatures;
    }

    /**
     * Finds the receiver with a key.
     *
     * @param key the key
     * @return the receiver
     */
    @NotNull
    private BuiltinSignature.Receiver receiver(@NotNull final String key) {
        for (final BuiltinSignature.Receiver receiver : BuiltinSignature.Receiver.values()) {
            if (receiver.key().equals(key)) {
                return receiver;
            }
        }
        throw this.malformed("a receiver");
    }

    /**
     * Reads the declared type parameters, if there are any.
     *
     * @return the type parameters, none of them marked explicit yet
     */
    @NotNull
    private List<BuiltinSignature.TypeParameter> typeParameters() {
        final List<BuiltinSignature.TypeParameter> result = new ArrayList<>();
        if (!this.accept("<")) {
            return result;
        }
        do {
            final String name = this.word();
            if (!this.variables.add(name)) {
                throw this.malformed("a new type parameter name");
            }
            result.add(new BuiltinSignature.TypeParameter(name,
                    this.accept(":") ? this.bound() : BuiltinSignature.Bound.ANY, false));
        } while (this.accept(","));
        this.expect(">");
        return result;
    }

    /**
     * Reads the parameter list.
     *
     * @return the parameters
     */
    @NotNull
    private List<BuiltinSignature.Parameter> parameters() {
        final List<BuiltinSignature.Parameter> result = new ArrayList<>();
        this.expect("(");
        if (this.accept(")")) {
            return result;
        }
        do {
            final String name = this.word();
            this.expect(":");
            result.add(new BuiltinSignature.Parameter(name, this.type()));
        } while (this.accept(","));
        this.expect(")");
        return result;
    }

    /**
     * Reads the bound on an argument of the receiver type.
     *
     * @param receiver the receiver
     * @return the bound, or {@code null} when the row has none
     */
    @Nullable
    private BuiltinSignature.TypeParameter constraint(@NotNull final BuiltinSignature.Receiver receiver) {
        if (this.peek() == 0) {
            return null;
        }
        this.expect("where");
        final String name = this.word();
        if (!receiver.names().contains(name)) {
            throw this.malformed("an argument of the receiver type");
        }
        this.expect(":");
        return new BuiltinSignature.TypeParameter(name, this.bound(), false);
    }

    /**
     * Reads a bound.
     *
     * @return the bound
     */
    @NotNull
    private BuiltinSignature.Bound bound() {
        final String key = this.word();
        for (final BuiltinSignature.Bound bound : BuiltinSignature.Bound.values()) {
            if (bound.key().equals(key)) {
                return bound;
            }
        }
        throw this.malformed("a bound");
    }

    /**
     * Reads a type.
     *
     * @return the type
     */
    @NotNull
    private SignatureType type() {
        SignatureType type;
        if (this.accept("(")) {
            final List<SignatureType> parts = this.types(")");
            if (this.accept("->")) {
                parts.add(this.type());
                return application(CheckType.Form.FUNCTION, parts);
            }
            if (parts.size() == 1) {
                throw this.malformed("`->` behind a single parameter type");
            }
            type = parts.isEmpty() ? new SignatureType.Fixed(CheckType.UNIT)
                    : application(CheckType.Form.TUPLE, parts);
        } else {
            type = this.named(this.word());
        }
        while (this.accept("?")) {
            type = application(CheckType.Form.OPTIONAL, List.of(type));
        }
        return type;
    }

    /**
     * Reads the arguments behind a type name and finds its type.
     *
     * @param name the type name
     * @return the type
     */
    @NotNull
    private SignatureType named(@NotNull final String name) {
        if (this.variables.contains(name)) {
            this.used.add(name);
            return new SignatureType.Variable(name);
        }
        final CheckType.Form form = switch (name) {
            case "List" -> CheckType.Form.LIST;
            case "Map" -> CheckType.Form.MAP;
            case "Result" -> CheckType.Form.RESULT;
            default -> null;
        };
        if (form != null) {
            this.expect("<");
            final List<SignatureType> arguments = this.types(">");
            if (arguments.size() != (form == CheckType.Form.LIST ? 1 : 2)) {
                throw this.malformed("another number of arguments for " + name);
            }
            return application(form, arguments);
        }
        final CheckType type = "Value".equals(name) ? CheckType.VALUE : CheckType.builtIn(name);
        if (type == null) {
            throw this.malformed("a type");
        }
        return new SignatureType.Fixed(type);
    }

    /**
     * Reads types up to a closing bracket.
     *
     * @param close the closing bracket
     * @return the types, possibly none
     */
    @NotNull
    private List<SignatureType> types(@NotNull final String close) {
        final List<SignatureType> result = new ArrayList<>();
        if (this.accept(close)) {
            return result;
        }
        do {
            result.add(this.type());
        } while (this.accept(","));
        this.expect(close);
        return result;
    }

    /**
     * Makes a composite type, fixed when none of its parts has a name in it.
     *
     * @param form the form
     * @param parts the parts
     * @return the type
     */
    @NotNull
    private static SignatureType application(@NotNull final CheckType.Form form,
                                             @NotNull final List<SignatureType> parts) {
        final SignatureType applied = new SignatureType.Applied(form, parts);
        for (final SignatureType part : parts) {
            if (!(part instanceof SignatureType.Fixed)) {
                return applied;
            }
        }
        return new SignatureType.Fixed(applied.instantiate(Map.of()));
    }

    /**
     * Reads a word of letters, digits and underscores.
     *
     * @return the word
     */
    @NotNull
    private String word() {
        this.peek();
        final int start = this.position;
        while (this.position < this.row.length() && isWordPart(this.row.charAt(this.position))) {
            this.position++;
        }
        if (start == this.position) {
            throw this.malformed("a word");
        }
        return this.row.substring(start, this.position);
    }

    /**
     * Reports whether a character belongs to a word.
     *
     * @param character the character
     * @return whether it is an ASCII letter, an ASCII digit or an underscore
     */
    private static boolean isWordPart(final char character) {
        return character == '_' || (character >= '0' && character <= '9') || (character >= 'a' && character <= 'z')
                || (character >= 'A' && character <= 'Z');
    }

    /**
     * Skips spaces and looks at the next character.
     *
     * @return the character, or 0 at the end of the row
     */
    private char peek() {
        while (this.position < this.row.length() && this.row.charAt(this.position) == ' ') {
            this.position++;
        }
        return this.position < this.row.length() ? this.row.charAt(this.position) : 0;
    }

    /**
     * Reads a fixed text when it comes next.
     *
     * @param text the text
     * @return whether it was there
     */
    private boolean accept(@NotNull final String text) {
        this.peek();
        if (!this.row.startsWith(text, this.position)) {
            return false;
        }
        this.position += text.length();
        return true;
    }

    /**
     * Reads a fixed text that must come next.
     *
     * @param text the text
     */
    private void expect(@NotNull final String text) {
        if (!this.accept(text)) {
            throw this.malformed('`' + text + '`');
        }
    }

    /**
     * Describes a mistake in the row.
     *
     * @param expected what should have come
     * @return the exception to throw
     */
    @NotNull
    private IllegalStateException malformed(@NotNull final String expected) {
        return new IllegalStateException("expected " + expected + " at " + this.position + " of: " + this.row);
    }

    /**
     * Makes the signature of one name of a row.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface SignatureFactory {

        /**
         * Makes a signature.
         *
         * @param name the name
         * @return the signature
         */
        @NotNull
        BuiltinSignature create(@NotNull final String name);
    }
}
