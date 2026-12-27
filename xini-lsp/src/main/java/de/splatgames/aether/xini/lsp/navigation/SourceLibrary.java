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
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.IdeInputs;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceLimitException;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.lsp.internal.DocPage;
import de.splatgames.aether.xini.lsp.internal.LibraryDocument;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.lsp.internal.LibraryMarkdown;
import de.splatgames.aether.xini.model.library.LibraryDoc;
import de.splatgames.aether.xini.script.type.BuiltinDeclaration;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.declaration.ConstDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.EnumDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.FnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ImplDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.LibraryAttributeView;
import de.splatgames.aether.xini.syntax.view.script.declaration.StructDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.TypeAliasDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.TypeParamListView;
import de.splatgames.aether.xini.syntax.view.script.type.NamedTypeView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The library as the files of its source tree declare it now, with the unsaved text of every open file.
 *
 * <p>A name is found by its owner and its name in the current texts, never by a place in the shipped text. The tree
 * cannot be listed, so the files are those that the shipped library has, the document of the request and every other
 * open document of the tree. A declaration in a new file that is none of these is not found until it is opened or the
 * library is built with it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class SourceLibrary implements LibraryNames {

    /**
     * Nodes between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 256;

    /**
     * Version that an attribute states.
     */
    @NotNull
    private static final Pattern VERSION = Pattern.compile("1\\.(0|[1-9][0-9]{0,3})");

    /**
     * The declarations that one host has read. The query reads nothing, so its result lives as long as the host.
     */
    @NotNull
    private static final QueryDef<String, Cache> OF_HOST =
            QueryDef.<String, Cache>builder("xini.lsp.librarySources", (_, _) -> new Cache()).noBackdate().build();

    /**
     * The files of the tree by their address.
     */
    @NotNull
    private final Map<ResourceId, SourceFile> files = new HashMap<>();

    /**
     * Types by name.
     */
    @NotNull
    private final Map<String, Declared> types = new HashMap<>();

    /**
     * Enum variants by name.
     */
    @NotNull
    private final Map<String, Declared> variants = new HashMap<>();

    /**
     * Functions, methods and constants by owner and name with a dot between them. The owner of a free function is its
     * module.
     */
    @NotNull
    private final Map<String, Declared> members = new HashMap<>();

    /**
     * Versions by declaration.
     */
    @NotNull
    private final Map<BuiltinDeclaration, Integer> versions = new HashMap<>();

    /**
     * Reads the source tree of a document.
     *
     * @param context context of the request
     * @param document the document
     * @param folder root folder of the tree with its final slash
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    SourceLibrary(@NotNull final FeatureContext context, @NotNull final LibraryDocument document,
                  @NotNull final String folder) {
        final Cache cache = context.query(OF_HOST, IdeInputs.WORKSPACE);
        final ResourceId own = context.path().resource();
        this.add(cache.read(own, document.source(), context.text(), document.root(), context.cancellation()));
        for (final LibraryDocument.TreeFile file : LibraryDocument.treeFiles(context, folder)) {
            if (!file.resource().equals(own)) {
                this.add(cache.read(file.resource(), file.source(), file.text(), null, context.cancellation()));
            }
        }
    }

    /**
     * Adds the declarations of a file. The first of two declarations with one name counts.
     *
     * @param file the file
     */
    private void add(@NotNull final SourceFile file) {
        this.files.put(file.resource(), file);
        final String module = LibraryDocuments.moduleOf(file.source());
        for (final Declared declared : file.declarations()) {
            this.versions.putIfAbsent(declared.declaration(), declared.minor());
            if (declared.kind().equals(HighlightKind.TYPE)) {
                this.types.putIfAbsent(declared.name(), declared);
            } else if (declared.kind().equals(HighlightKind.ENUM_MEMBER)) {
                this.variants.putIfAbsent(declared.name(), declared);
            } else {
                this.members.putIfAbsent((declared.owner().isEmpty() ? module : declared.owner()) + '.'
                        + declared.name(), declared);
            }
        }
    }

    /**
     * Finds a type in the current texts.
     *
     * @param name the name as written
     * @return its declaration, or {@code null}
     */
    @Nullable
    @Override
    public BuiltinDeclaration type(@NotNull final String name) {
        final Declared declared = this.types.get(name);
        return declared == null ? null : declared.declaration();
    }

    /**
     * Finds an enum variant in the current texts.
     *
     * @param name the name of the variant
     * @return its declaration, or {@code null}
     */
    @Nullable
    @Override
    public BuiltinDeclaration variant(@NotNull final String name) {
        final Declared declared = this.variants.get(name);
        return declared == null ? null : declared.declaration();
    }

    /**
     * Finds a function, a method or a constant in the current texts.
     *
     * @param owner the type or group
     * @param name the name of the member
     * @return the member, or {@code null}
     */
    @Nullable
    @Override
    public Member member(@NotNull final String owner, @NotNull final String name) {
        final Declared declared = this.members.get(owner + '.' + name);
        return declared == null ? null : new Member(declared.kind(), declared.declaration());
    }

    /**
     * Finds a function of a current text.
     *
     * @param source address of the file
     * @param name the name of the function
     * @return its declaration, or {@code null}
     */
    @Nullable
    @Override
    public BuiltinDeclaration function(@NotNull final ResourceId source, @NotNull final String name) {
        final SourceFile file = this.files.get(source);
        if (file != null) {
            for (final Declared declared : file.declarations()) {
                if (declared.owner().isEmpty() && declared.kind().equals(HighlightKind.FUNCTION)
                        && declared.name().equals(name)) {
                    return declared.declaration();
                }
            }
        }
        return null;
    }

    /**
     * Returns the declaration itself, because the document is part of the tree.
     *
     * @param declaration the declaration
     * @return the same declaration
     */
    @NotNull
    @Override
    public BuiltinDeclaration own(@NotNull final BuiltinDeclaration declaration) {
        return declaration;
    }

    /**
     * Returns the version that the attributes of a declaration state.
     *
     * @param declaration the declaration
     * @return the minor version
     */
    @Override
    public int minor(@NotNull final BuiltinDeclaration declaration) {
        return this.versions.getOrDefault(declaration, 0);
    }

    /**
     * Describes a declaration from the current text of its file.
     *
     * @param context context of the request
     * @param declaration the declaration
     * @return the page, or {@code null}
     */
    @Nullable
    @Override
    public DocPage hover(@NotNull final FeatureContext context, @NotNull final BuiltinDeclaration declaration) {
        final SourceFile file = this.files.get(declaration.source());
        if (file == null) {
            return null;
        }
        final String text = file.text().asString();
        final String head = signature(LibraryDoc.head(text, declaration.range()));
        return LibraryMarkdown.page(NavigationLoad.kind(head), head, LibraryDoc.of(text, declaration.range()),
                this.minor(declaration), file.source(), this.place(context, declaration), name -> {
                    final BuiltinDeclaration type = this.type(name);
                    return type == null ? null : this.place(context, type);
                }, DeclarationLinks.library(context, this, declaration.source()));
    }

    /**
     * Returns the place of the name of a declaration.
     *
     * @param context context of the request
     * @param declaration a declaration of this library
     * @return the place, or {@code null} when the host has no equal text
     */
    @Nullable
    private FileRange place(@NotNull final FeatureContext context, @NotNull final BuiltinDeclaration declaration) {
        final NavigationTarget target = this.target(context, declaration);
        return target == null ? null : target.focus();
    }

    /**
     * Cuts a declaration down to its signature, so that a hover shows what the declaration is and never what it does.
     *
     * <p>A function loses its body, and a constant its value. A type, an enum and a struct keep what they are written
     * with, because the variants and the fields are their signature. The hover of a shipped declaration is cut the
     * same way, so that a module written in XINI shows the same page from the jar and from its source tree.
     *
     * @param head the declaration as written, without its comments and attributes
     * @return the signature
     */
    @NotNull
    static String signature(@NotNull final String head) {
        final String keyword = head.startsWith("pub ") ? head.substring(4).stripLeading() : head;
        if (keyword.startsWith("enum ") || keyword.startsWith("struct ") || keyword.startsWith("type ")) {
            return head;
        }
        int depth = 0;
        boolean string = false;
        for (int index = 0; index < head.length(); index++) {
            final char symbol = head.charAt(index);
            if (string) {
                if (symbol == '\\') {
                    index++;
                } else if (symbol == '"') {
                    string = false;
                }
            } else if (symbol == '"') {
                string = true;
            } else if (symbol == '(' || symbol == '[') {
                depth++;
            } else if (symbol == ')' || symbol == ']') {
                depth = Math.max(0, depth - 1);
            } else if (depth == 0 && (symbol == '{' || symbol == '=')) {
                return head.substring(0, index).stripTrailing();
            }
        }
        return head;
    }

    /**
     * Locates a declaration in its source file.
     *
     * @param context context of the request
     * @param declaration the declaration
     * @return the target, or {@code null}
     */
    @Nullable
    @Override
    public NavigationTarget target(@NotNull final FeatureContext context,
                                   @NotNull final BuiltinDeclaration declaration) {
        final SourceFile file = this.files.get(declaration.source());
        if (file == null) {
            return null;
        }
        try {
            final SourceUnit unit = context.unit().map().addRoot(file.text(), file.resource());
            final FileRange range = context.locate(
                    new Span(unit.id(), declaration.range().start(), declaration.range().end()));
            return range == null ? null
                    : new NavigationTarget(range.file(), declaration.range(), declaration.name());
        } catch (final IllegalArgumentException | SourceLimitException exception) {
            return null;
        }
    }

    /**
     * One declaration of a source file.
     *
     * @param owner the type or group that has it, empty for a type and a free function
     * @param name its name
     * @param kind its token kind
     * @param declaration where it is
     * @param minor minor version that its attributes state
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Declared(@NotNull String owner, @NotNull String name, @NotNull HighlightKind kind,
                            @NotNull BuiltinDeclaration declaration, int minor) {
    }

    /**
     * The current state of one source file.
     *
     * @param resource address of the file
     * @param source address of the text in the library
     * @param text the text
     * @param declarations what it declares
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record SourceFile(@NotNull ResourceId resource, @NotNull ResourceId source, @NotNull SourceText text,
                              @NotNull @Unmodifiable List<Declared> declarations) {
    }

    /**
     * The files that one host has read last.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Cache {

        /**
         * Largest number of files. A cache that is full starts again, which only costs another read.
         */
        private static final int MAX_FILES = 256;

        /**
         * The files by their address.
         */
        @NotNull
        private final Map<ResourceId, SourceFile> files = new HashMap<>();

        /**
         * Creates an empty cache.
         */
        private Cache() {
            // the files come with the requests
        }

        /**
         * Reads a file, or takes what is known about the same text.
         *
         * @param resource address of the file
         * @param source address of the text in the library
         * @param text the text
         * @param root root of its syntax tree, or {@code null} to parse the text
         * @param cancellation cancellation of the request
         * @return the state of the file
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
         */
        @NotNull
        private SourceFile read(@NotNull final ResourceId resource, @NotNull final ResourceId source,
                                @NotNull final SourceText text, @Nullable final SyntaxNode root,
                                @NotNull final Cancellation cancellation) {
            synchronized (this.files) {
                final SourceFile known = this.files.get(resource);
                if (known != null && known.text().equals(text)) {
                    return known;
                }
            }
            final SyntaxNode tree = root != null ? root : XiniLanguage.library()
                    .parse(SourceUnit.standalone(text), cancellation).tree().root();
            final SourceFile file = new SourceFile(resource, source, text,
                    List.copyOf(new Reader(resource, cancellation).read(tree)));
            synchronized (this.files) {
                if (this.files.size() >= MAX_FILES) {
                    this.files.clear();
                }
                this.files.put(resource, file);
            }
            return file;
        }
    }

    /**
     * Collects the declarations of one syntax tree.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Reader {

        /**
         * Address of the file.
         */
        @NotNull
        private final ResourceId resource;

        /**
         * Cancellation of the request.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Declarations so far.
         */
        @NotNull
        private final List<Declared> result = new ArrayList<>();

        /**
         * Starts a walk.
         *
         * @param resource address of the file
         * @param cancellation cancellation of the request
         */
        private Reader(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
            this.resource = resource;
            this.cancellation = cancellation;
        }

        /**
         * Reads every declaration.
         *
         * @param root root of the tree
         * @return the declarations in the order of the text, the members of a type by their form
         */
        @NotNull
        private List<Declared> read(@NotNull final SyntaxNode root) {
            int steps = 0;
            int end = 0;
            for (final SyntaxNode node : root.descendants()) {
                if (++steps % POLL_INTERVAL == 0) {
                    this.cancellation.checkCancelled();
                }
                final XiniKind kind = XiniKind.of(node.kind());
                if (kind == null || node.range().start() < end) {
                    continue;
                }
                switch (kind) {
                    case FN_DECL -> {
                        final FnDeclView view = new FnDeclView(node);
                        this.add("", view.nameToken(), HighlightKind.FUNCTION, node,
                                view.libraryAttributes(), List.of());
                    }
                    case TYPE_ALIAS_DECL -> {
                        final TypeAliasDeclView view = new TypeAliasDeclView(node);
                        this.add("", view.nameToken(), HighlightKind.TYPE, node, view.libraryAttributes(), List.of());
                    }
                    case STRUCT_DECL -> {
                        final StructDeclView view = new StructDeclView(node);
                        this.add("", view.nameToken(), HighlightKind.TYPE, node, List.of(), List.of());
                        if (view.nameToken() != null) {
                            view.fields().forEach(field -> this.add(view.nameToken().text(), field.nameToken(),
                                    XiniSemanticTokens.FIELD, field.syntax(), List.of(), List.of()));
                        }
                    }
                    case ENUM_DECL -> {
                        final EnumDeclView view = new EnumDeclView(node);
                        this.add("", view.nameToken(), HighlightKind.TYPE, node, view.libraryAttributes(), List.of());
                        view.variants().forEach(variant -> this.add("", variant.nameToken(),
                                HighlightKind.ENUM_MEMBER, node, view.libraryAttributes(), List.of()));
                    }
                    case IMPL_DECL -> this.members(new ImplDeclView(node));
                    default -> {
                        continue;
                    }
                }
                end = node.range().end();
            }
            return this.result;
        }

        /**
         * Reads the constants and methods of a type or a group of types.
         *
         * @param view the block
         */
        private void members(@NotNull final ImplDeclView view) {
            final String owner = owner(view);
            if (owner == null) {
                return;
            }
            for (final ConstDeclView constant : view.constants()) {
                this.add(owner, constant.nameToken(), HighlightKind.VARIABLE, constant.syntax(),
                        constant.libraryAttributes(), view.libraryAttributes());
            }
            for (final FnDeclView method : view.methods()) {
                this.add(owner, method.nameToken(), HighlightKind.METHOD, method.syntax(),
                        method.libraryAttributes(), view.libraryAttributes());
            }
        }

        /**
         * Names what a block of members belongs to.
         *
         * @param view the block
         * @return the type, or the group that its type parameter stands for, or {@code null} without a name
         */
        @Nullable
        private static String owner(@NotNull final ImplDeclView view) {
            if (!(view.receiver() instanceof final NamedTypeView receiver) || receiver.nameToken() == null) {
                return null;
            }
            if (receiver.optionalMarks() > 0) {
                return "Option";
            }
            final String name = receiver.nameToken().text();
            final TypeParamListView parameters = view.typeParameters();
            if (parameters != null) {
                for (final TypeParamListView.TypeParam parameter : parameters.parameters()) {
                    if (name.equals(parameter.name()) && parameter.bound() != null) {
                        return parameter.bound();
                    }
                }
            }
            return name;
        }

        /**
         * Adds a declaration that has a name.
         *
         * @param owner the type or group that has it, or an empty string
         * @param name its name, or {@code null}
         * @param kind its token kind
         * @param node the whole declaration
         * @param own its attributes
         * @param outer the attributes of the block around it
         */
        private void add(@NotNull final String owner, @Nullable final SyntaxToken name,
                         @NotNull final HighlightKind kind, @NotNull final SyntaxNode node,
                         @NotNull final List<LibraryAttributeView> own,
                         @NotNull final List<LibraryAttributeView> outer) {
            if (name != null && !name.range().isEmpty()) {
                final int minor = minor(own);
                this.result.add(new Declared(owner, name.text(), kind,
                        new BuiltinDeclaration(this.resource, node.range(), name.range()),
                        Math.max(0, minor < 0 ? minor(outer) : minor)));
            }
        }

        /**
         * Reads the version of a list of attributes.
         *
         * @param attributes the attributes
         * @return the minor version, or {@code -1} when none states one
         */
        private static int minor(@NotNull final List<LibraryAttributeView> attributes) {
            for (final LibraryAttributeView attribute : attributes) {
                if (attribute.nameToken() != null && attribute.nameToken().text().equals("stable")) {
                    final String version = attribute.argument("version");
                    final Matcher matcher = VERSION.matcher(version == null ? "" : version);
                    if (matcher.matches()) {
                        return Integer.parseInt(matcher.group(1));
                    }
                }
            }
            return -1;
        }
    }
}
