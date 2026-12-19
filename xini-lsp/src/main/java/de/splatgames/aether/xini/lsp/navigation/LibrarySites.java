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
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.HighlightModifier;
import de.splatgames.aether.nodes.ide.highlight.HighlightSink;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.lsp.internal.LibraryMarkdown;
import de.splatgames.aether.xini.lsp.internal.XiniHighlighting;
import de.splatgames.aether.xini.model.library.LibraryPart;
import de.splatgames.aether.xini.model.library.LibraryTexts;
import de.splatgames.aether.xini.script.type.BuiltinDeclaration;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.declaration.ImplDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.TypeParamListView;
import de.splatgames.aether.xini.syntax.view.script.type.NamedTypeView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Finds the names in one text of the standard library and what each of them names.
 *
 * <p>A library text is no configuration file, so there is no load to ask. Its syntax tree tells which names are
 * declared and used, and the table of the built-ins tells where a used name is declared. The names are those of the
 * declared functions, methods, constants, types and variants, the types in a signature, type parameters, parameters,
 * and the names in documentation comments such as {@code [List::push]}. The marks of an attribute such as
 * {@code #[intrinsic]} are listed as well, so that they get a color.
 *
 * <p>An editor can open a library address with a changed text. The names declared in such a text lead nowhere, and
 * one that is written wrongly is left out. Nothing here throws because of a text.
 *
 * <h2>Thread safety</h2>
 * Immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see LibraryDocuments
 */
final class LibrarySites {

    /**
     * Tokens and names between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 256;

    /**
     * Colour of a type that the library declares or stands for.
     */
    private static final int LIBRARY = HighlightModifier.DEFAULT_LIBRARY.mask();

    /**
     * Version that an attribute in front of a declaration states.
     */
    @NotNull
    private static final Pattern STABLE =
            Pattern.compile("#\\[stable\\(version = \"1\\.(0|[1-9][0-9]{0,3})\"\\)]");

    /**
     * Every declaration that has a signature, by the place of its name.
     */
    @NotNull
    private static final @Unmodifiable Map<Place, BuiltinSignature> SIGNATURES = BuiltinSignatures.standard()
            .all().stream().collect(Collectors.toUnmodifiableMap(
                    signature -> Place.of(signature.declaration()), Function.identity()));

    /**
     * Names in the order of the text, disjoint.
     */
    @NotNull
    private final @Unmodifiable List<Name> names;

    /**
     * Keeps the names of one text.
     *
     * @param names the names in any order, disjoint
     */
    private LibrarySites(@NotNull final List<Name> names) {
        this.names = names.stream().sorted(Comparator.comparingInt(name -> name.range().start())).toList();
    }

    /**
     * Reads the names of the document of a request.
     *
     * @param context context of the request
     * @return the names, or {@code null} when the document has no library address
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    static LibrarySites of(@NotNull final FeatureContext context) {
        if (!LibraryDocuments.isLibrary(context.path())) {
            return null;
        }
        return new LibrarySites(new Reader(context).read(context.syntax().tree().root()));
    }

    /**
     * Returns every name.
     *
     * @return the names in the order of the text, disjoint and not empty
     */
    @NotNull
    @Unmodifiable List<Name> names() {
        return this.names;
    }

    /**
     * Finds the name at a caret.
     *
     * @param offset offset of the caret
     * @return the name that holds the offset, else the one that ends there, or {@code null}
     */
    @Nullable
    Name at(final int offset) {
        int low = 0;
        int high = this.names.size() - 1;
        while (low <= high) {
            final int middle = (low + high) >>> 1;
            if (this.names.get(middle).range().start() <= offset) {
                low = middle + 1;
            } else {
                high = middle - 1;
            }
        }
        return high >= 0 && offset <= this.names.get(high).range().end() ? this.names.get(high) : null;
    }

    /**
     * Returns where the name at a caret is declared.
     *
     * @param context context of the request
     * @param offset offset of the caret
     * @return the declaration; empty at a declaration itself, and where nothing is declared
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable List<NavigationTarget> definition(@NotNull final FeatureContext context, final int offset) {
        final Name name = this.at(offset);
        if (name == null || name.target() == null || name.isDeclaration()) {
            return List.of();
        }
        final NavigationTarget target = NavigationLoad.library(context, name.target());
        return target == null ? List.of() : List.of(target);
    }

    /**
     * Describes the declaration of the name at a caret.
     *
     * @param offset offset of the caret
     * @return the same text as at a use in a configuration file, or {@code null} when nothing is declared
     */
    @Nullable
    Hover hover(final int offset) {
        final Name name = this.at(offset);
        final String text = name == null || name.target() == null ? null
                : NavigationLoad.libraryHover(name.target(), name.minor());
        return text == null ? null : new Hover(name.range(), Markup.markdown(text));
    }

    /**
     * Emits the tokens of the text and over them those of the names.
     *
     * @param context context of the request
     * @param range the requested range, or {@code null} for the whole text
     * @param sink the emission sink
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    void paint(@NotNull final FeatureContext context, @Nullable final TextRange range,
               @NotNull final HighlightSink sink) {
        final Cancellation cancellation = context.cancellation();
        final SyntaxNode root = context.syntax().tree().root();
        SyntaxPaint.paint(root, range, XiniHighlighting.CLASSIFIER,
                SecretView.ofSyntax(context.unit().id(), root, cancellation), List.of(), sink, cancellation);
        int steps = 0;
        for (final Name name : this.names) {
            if (++steps % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            if (range == null || name.range().end() > range.start() && name.range().start() < range.end()) {
                sink.token(name.range(), name.kind(), name.modifiers());
            }
        }
    }

    /**
     * One name of a library text.
     *
     * @param range where it is written
     * @param kind its token kind
     * @param modifiers its token modifiers
     * @param target the declaration that it names, or {@code null} for a name that only has a color
     * @param minor minor version of the language that added the target, {@code 0} without a target
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Name(@NotNull TextRange range, @NotNull HighlightKind kind, int modifiers,
                @Nullable BuiltinDeclaration target, int minor) {

        /**
         * Returns whether the name is written where it is declared.
         *
         * @return whether the token has the modifier of a declaration
         */
        boolean isDeclaration() {
            return (this.modifiers & HighlightModifier.DECLARATION.mask()) != 0;
        }
    }

    /**
     * The place of a declared name.
     *
     * @param source the text
     * @param name the range of the name
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Place(@NotNull ResourceId source, @NotNull TextRange name) {

        /**
         * Returns the place of a declaration.
         *
         * @param declaration the declaration
         * @return its place
         */
        @NotNull
        private static Place of(@NotNull final BuiltinDeclaration declaration) {
            return new Place(declaration.source(), declaration.name());
        }
    }

    /**
     * A name in a documentation comment that is looked up when every declaration of the text is known.
     *
     * @param start offset of the name
     * @param text the name as written
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Reference(int start, @NotNull String text) {
    }

    /**
     * Walks one syntax tree token by token.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Reader {

        /**
         * Cancellation of the request.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Address of the text.
         */
        @NotNull
        private final ResourceId source;

        /**
         * Whether the text is the one that the library has under this address.
         */
        private final boolean unchanged;

        /**
         * Names so far.
         */
        @NotNull
        private final List<Name> names = new ArrayList<>();

        /**
         * References in documentation comments so far.
         */
        @NotNull
        private final List<Reference> references = new ArrayList<>();

        /**
         * Free functions that the text declares, by name.
         */
        @NotNull
        private final Map<String, BuiltinDeclaration> functions = new HashMap<>();

        /**
         * Names of the type parameters by the range of the declaration that has them.
         */
        @NotNull
        private final Map<TextRange, Set<String>> typeParameters = new HashMap<>();

        /**
         * Starts a walk.
         *
         * @param context context of the request
         */
        private Reader(@NotNull final FeatureContext context) {
            this.cancellation = context.cancellation();
            this.source = context.path().resource();
            final LibraryPart part = LibraryTexts.find(this.source);
            this.unchanged = part != null && part.text().equals(context.text().asString());
        }

        /**
         * Reads every name.
         *
         * @param root root of the tree
         * @return the names, disjoint and in any order
         */
        @NotNull
        private List<Name> read(@NotNull final SyntaxNode root) {
            int steps = 0;
            for (SyntaxToken token = root.firstToken(); token != null; token = token.nextToken()) {
                if (++steps % POLL_INTERVAL == 0) {
                    this.cancellation.checkCancelled();
                }
                final int start = this.comments(token.green().leadingTrivia(), token.fullRange().start());
                this.comments(token.green().trailingTrivia(), start + token.green().tokenText().length());
                if (!token.range().isEmpty()) {
                    this.token(token);
                }
            }
            for (final Reference reference : this.references) {
                if (++steps % POLL_INTERVAL == 0) {
                    this.cancellation.checkCancelled();
                }
                this.reference(reference);
            }
            return this.names;
        }

        /**
         * Reads the documentation comments between two tokens.
         *
         * @param trivia the trivia
         * @param start offset of the first
         * @return the offset behind the last
         */
        private int comments(@NotNull final List<GreenTrivia> trivia, final int start) {
            final StringBuilder comment = new StringBuilder();
            final List<Integer> lines = new ArrayList<>();
            final List<Integer> offsets = new ArrayList<>();
            int position = start;
            for (final GreenTrivia piece : trivia) {
                final String text = piece.text();
                if (text.startsWith("///") || text.startsWith("//!")) {
                    final int content = text.startsWith(" ", 3) ? 4 : 3;
                    lines.add(comment.length());
                    offsets.add(position + content);
                    comment.append(text, content, text.length()).append('\n');
                }
                position += text.length();
            }
            if (lines.isEmpty()) {
                return position;
            }
            this.cancellation.checkCancelled();
            int line = 0;
            for (final TextRange range : LibraryMarkdown.references(comment.toString())) {
                while (line + 1 < lines.size() && lines.get(line + 1) <= range.start()) {
                    line++;
                }
                this.references.add(new Reference(offsets.get(line) + range.start() - lines.get(line),
                        comment.substring(range.start(), range.end())));
            }
            return position;
        }

        /**
         * Reads one token that is not empty.
         *
         * @param token the token
         */
        private void token(@NotNull final SyntaxToken token) {
            final SyntaxNode parent = token.parent();
            final XiniKind kind = XiniKind.of(parent.kind());
            if (kind == XiniKind.LIBRARY_ATTRIBUTE) {
                final XiniKind mark = XiniKind.of(token.kind());
                if (mark == XiniKind.HASH || mark == XiniKind.BANG || mark == XiniKind.L_BRACKET
                        || mark == XiniKind.R_BRACKET || mark == XiniKind.IDENT && index(token) == 0) {
                    this.add(token, HighlightKind.DECORATOR, 0, null);
                }
                return;
            }
            if (kind == null || !token.kind().equals(XiniKind.IDENT.kind())) {
                return;
            }
            switch (kind) {
                case FN_DECL -> {
                    final BuiltinDeclaration declaration = this.declared(token, parent);
                    final boolean method = enclosing(parent, XiniKind.IMPL_DECL) != null;
                    if (!method && declaration != null) {
                        this.functions.putIfAbsent(token.text(), declaration);
                    }
                    this.declare(token, method ? HighlightKind.METHOD : HighlightKind.FUNCTION, 0, declaration);
                }
                case CONST_DECL -> this.declare(token, HighlightKind.VARIABLE, HighlightModifier.READONLY.mask(),
                        this.declared(token, parent));
                case TYPE_ALIAS_DECL, ENUM_DECL, STRUCT_DECL ->
                        this.declare(token, HighlightKind.TYPE, 0, this.declared(token, parent));
                case VARIANT -> {
                    final SyntaxNode owner = enclosing(parent, XiniKind.ENUM_DECL);
                    this.declare(token, HighlightKind.ENUM_MEMBER, 0,
                            owner == null ? null : this.declared(token, owner));
                }
                case PARAM ->
                        this.add(token, HighlightKind.PARAMETER, HighlightModifier.DECLARATION.mask(), null);
                case TYPE_PARAM -> {
                    if (index(token) == 0) {
                        this.add(token, HighlightKind.TYPE_PARAMETER, HighlightModifier.DECLARATION.mask(), null);
                    } else {
                        this.type(token);
                    }
                }
                case WHERE_CLAUSE -> {
                    if (token.text().equals("where") && index(token) == 0) {
                        this.add(token, HighlightKind.KEYWORD, 0, null);
                    } else {
                        this.type(token);
                    }
                }
                case TYPE_REFERENCE -> {
                    if (token.previousToken() != null
                            && token.previousToken().kind().equals(XiniKind.COLON_COLON.kind())) {
                        this.add(token, HighlightKind.TYPE, LIBRARY, null);
                    } else {
                        this.type(token);
                    }
                }
                case TYPE_QUALIFIER -> this.type(token);
                default -> {
                    // A name in an expression, which only a changed text has, keeps the color of the syntax.
                }
            }
        }

        /**
         * Adds a name that stands for a type or a group of types.
         *
         * @param token the name
         */
        private void type(@NotNull final SyntaxToken token) {
            final String text = token.text();
            if (this.isTypeParameter(token.parent(), text)) {
                this.add(token, HighlightKind.TYPE_PARAMETER, 0, null);
                return;
            }
            final String name = text.equals("Self") ? this.receiver(token.parent()) : text;
            this.add(token, HighlightKind.TYPE, LIBRARY,
                    name == null ? null : BuiltinSignatures.standard().typeDeclaration(name));
        }

        /**
         * Names the type whose members surround a node.
         *
         * @param node the node
         * @return the name, or {@code null} when there is none or it is a type parameter
         */
        @Nullable
        private String receiver(@NotNull final SyntaxNode node) {
            final SyntaxNode members = enclosing(node, XiniKind.IMPL_DECL);
            if (members == null || !(new ImplDeclView(members).receiver() instanceof final NamedTypeView type)
                    || type.nameToken() == null) {
                return null;
            }
            if (type.optionalMarks() > 0) {
                return "Option";
            }
            final String name = type.nameToken().text();
            return this.isTypeParameter(members, name) ? null : name;
        }

        /**
         * Reports whether a declaration around a node has a type parameter.
         *
         * @param node the node
         * @param name the name
         * @return whether the name is that of a type parameter
         */
        private boolean isTypeParameter(@NotNull final SyntaxNode node, @NotNull final String name) {
            for (SyntaxNode owner = node; owner != null; owner = owner.parent()) {
                final XiniKind kind = XiniKind.of(owner.kind());
                if ((kind == XiniKind.FN_DECL || kind == XiniKind.IMPL_DECL || kind == XiniKind.TYPE_ALIAS_DECL
                        || kind == XiniKind.ENUM_DECL || kind == XiniKind.STRUCT_DECL)
                        && this.typeParameters.computeIfAbsent(owner.range(), parameters(owner)).contains(name)) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Reads the type parameters of a declaration when they are asked for.
         *
         * @param owner the declaration
         * @return a function that gives their names whatever its argument is
         */
        @NotNull
        private static Function<TextRange, Set<String>> parameters(@NotNull final SyntaxNode owner) {
            return _ -> {
                final SyntaxNode list = owner.child(XiniKind.TYPE_PARAM_LIST.kind());
                final Set<String> result = new HashSet<>();
                if (list != null) {
                    new TypeParamListView(list).parameters().forEach(parameter -> result.add(parameter.name()));
                }
                return result;
            };
        }

        /**
         * Looks up a name of a documentation comment; one that names nothing is left out.
         *
         * @param reference the name
         */
        private void reference(@NotNull final Reference reference) {
            final BuiltinSignatures table = BuiltinSignatures.standard();
            int end = 0;
            while (end < reference.text().length() && "<(".indexOf(reference.text().charAt(end)) < 0) {
                end++;
            }
            final String path = reference.text().substring(0, end);
            final int separator = path.lastIndexOf("::");
            final String name = separator < 0 ? path : path.substring(separator + 2);
            final String owner = separator < 0 ? "" : path.substring(0, separator);
            final BuiltinDeclaration type = table.typeDeclaration(separator < 0 ? name : owner);
            final BuiltinDeclaration variant = table.constructorDeclaration(name);
            final BuiltinSignature signature = table.find((separator < 0 ? "prelude" : owner) + '.' + name);
            final BuiltinDeclaration quantity = owner.equals("quantity") || owner.equals("duration")
                    || owner.equals("size") ? table.quantityMember(name) : null;
            final HighlightKind kind;
            final BuiltinDeclaration target;
            if (separator < 0 && this.functions.containsKey(name)) {
                kind = HighlightKind.FUNCTION;
                target = this.functions.get(name);
            } else if (signature != null) {
                kind = switch (signature.form()) {
                    case FUNCTION -> HighlightKind.FUNCTION;
                    case METHOD -> HighlightKind.METHOD;
                    case CONSTANT -> HighlightKind.VARIABLE;
                };
                target = signature.declaration();
            } else if (separator < 0 && type != null) {
                kind = HighlightKind.TYPE;
                target = type;
            } else if (variant != null && (separator < 0 || type != null && type.source().equals(variant.source())
                    && type.range().equals(variant.range()))) {
                kind = HighlightKind.ENUM_MEMBER;
                target = variant;
            } else if (quantity != null) {
                kind = name.equals("count") ? HighlightKind.METHOD : HighlightKind.VARIABLE;
                target = quantity;
            } else {
                return;
            }
            if (separator >= 0) {
                this.names.add(new Name(TextRange.of(reference.start(), reference.start() + separator),
                        HighlightKind.TYPE, LIBRARY, type, type == null ? 0 : minor(type)));
            }
            final int start = reference.start() + path.length() - name.length();
            this.names.add(new Name(TextRange.of(start, start + name.length()), kind,
                    kind == HighlightKind.VARIABLE ? LIBRARY | HighlightModifier.READONLY.mask() : LIBRARY,
                    target, minor(target)));
        }

        /**
         * Returns the place of a declaration of this text.
         *
         * @param name the declared name
         * @param declaration the declaration
         * @return the place, or {@code null} when the library does not have this text
         */
        @Nullable
        private BuiltinDeclaration declared(@NotNull final SyntaxToken name, @NotNull final SyntaxNode declaration) {
            return this.unchanged ? new BuiltinDeclaration(this.source, declaration.range(), name.range()) : null;
        }

        /**
         * Adds a name where it is declared.
         *
         * @param token the name
         * @param kind its token kind
         * @param modifiers modifiers beside those of every declaration
         * @param target its own declaration, or {@code null}
         */
        private void declare(@NotNull final SyntaxToken token, @NotNull final HighlightKind kind, final int modifiers,
                             @Nullable final BuiltinDeclaration target) {
            this.add(token, kind, LIBRARY | HighlightModifier.DECLARATION.mask() | modifiers, target);
        }

        /**
         * Adds a name.
         *
         * @param token the name
         * @param kind its token kind
         * @param modifiers its token modifiers
         * @param target the declaration that it names, or {@code null}
         */
        private void add(@NotNull final SyntaxToken token, @NotNull final HighlightKind kind, final int modifiers,
                         @Nullable final BuiltinDeclaration target) {
            this.names.add(new Name(token.range(), kind, modifiers, target, target == null ? 0 : minor(target)));
        }

        /**
         * Counts the identifiers in front of one in the same node.
         *
         * @param token the identifier
         * @return their number, at most {@code 1}
         */
        private static int index(@NotNull final SyntaxToken token) {
            final SyntaxNode parent = token.parent();
            for (int index = 0; index < parent.elementCount(); index++) {
                final SyntaxElement element = parent.element(index);
                if (element instanceof final SyntaxToken other && other.kind().equals(XiniKind.IDENT.kind())) {
                    return other.range().equals(token.range()) ? 0 : 1;
                }
            }
            return 0;
        }

        /**
         * Finds the nearest node of a kind around a node.
         *
         * @param node the node, which does not count
         * @param kind the kind
         * @return the node, or {@code null}
         */
        @Nullable
        private static SyntaxNode enclosing(@NotNull final SyntaxNode node, @NotNull final XiniKind kind) {
            SyntaxNode owner = node.parent();
            while (owner != null && !owner.kind().equals(kind.kind())) {
                owner = owner.parent();
            }
            return owner;
        }

        /**
         * Returns the version that added a declaration.
         *
         * @param declaration a declaration of the library
         * @return the minor version of the language
         */
        private static int minor(@NotNull final BuiltinDeclaration declaration) {
            final BuiltinSignature known = SIGNATURES.get(Place.of(declaration));
            final LibraryPart part = LibraryTexts.find(declaration.source());
            if (known != null || part == null) {
                return known == null ? 0 : known.minor();
            }
            final Matcher version = STABLE.matcher(part.text())
                    .region(declaration.range().start(), declaration.name().start());
            return version.find() ? Integer.parseInt(version.group(1)) : 0;
        }
    }
}
