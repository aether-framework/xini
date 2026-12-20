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

package de.splatgames.aether.xini.lsp.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.EditDistance;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.IdeInputs;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import de.splatgames.aether.xini.lsp.diagnostic.XiniLspCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniModuleCodes;
import de.splatgames.aether.xini.model.library.LibraryDoc;
import de.splatgames.aether.xini.model.library.LibraryPart;
import de.splatgames.aether.xini.model.library.LibraryTexts;
import de.splatgames.aether.xini.script.diagnostic.XiniScriptCodes;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.declaration.ConstDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.EnumDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.FieldDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.FnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ImplDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.LibraryAttributeView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ParamView;
import de.splatgames.aether.xini.syntax.view.script.declaration.StructDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.TypeAliasDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.TypeParamListView;
import de.splatgames.aether.xini.syntax.view.script.type.NamedTypeView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Checks the declarations of a source file of the standard library.
 *
 * <p>The parser of library files finds the mistakes of the syntax. This check finds what the syntax allows and the
 * library cannot have: a type name that nothing declares, an attribute that does not exist, a module that the tree
 * does not have, a key or a section, a function without a body that is no {@code #[intrinsic]}, a name that is
 * declared twice, a documentation tag that the library does not have, an author without a name, and a documentation
 * link that names nothing. It is silent on every text that the library ships.
 *
 * <p>The names come from the whole source tree: the files that the host can read and every open document. A file of
 * the tree that is neither is not known, so a name that only it declares is reported as unknown; the same holds for a
 * duplicate that it would complete. The shipped text of a part stands in for a part whose file the host cannot read.
 *
 * <p>The messages name declarations of the library, which holds no secret by the rule of
 * {@link LibraryDocument#isSource(String)}.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class LibrarySourceCheck {

    /**
     * Nodes between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 256;

    /**
     * The attributes of the library and the names of the arguments each takes.
     */
    @NotNull
    private static final Map<String, Set<String>> ATTRIBUTES = Map.of("intrinsic", Set.of(), "stable",
            Set.of("version"));

    /**
     * The documentation tags of the library that need no check here.
     */
    @NotNull
    private static final Set<String> TAGS = Set.of("param", "return", "trap", "see");

    /**
     * Every tag name that a near miss can be mistaken for.
     */
    @NotNull
    private static final List<String> KNOWN = List.of("param", "return", "trap", "see", "author", "since");

    /**
     * The version that {@code #[stable]} states.
     */
    @NotNull
    private static final Pattern VERSION = Pattern.compile("1\\.(0|[1-9][0-9]{0,3})");

    /**
     * The dependency on the open documents, which the check reads. A document that opens or closes changes the
     * names of the tree, so the answers have to be made again.
     */
    @NotNull
    private static final QueryDef<String, List<FileId>> OPEN_DOCUMENTS =
            QueryDef.of("xini.lsp.librarySourceTree", (context, key) -> context.input(IdeInputs.OPEN_FILES, key));

    /**
     * The names that the shipped texts declare and the bounds they use. The texts are fixed, so this is read once.
     */
    @NotNull
    private static final Names SHIPPED = shipped();

    /**
     * Prevents construction of the namespace.
     *
     * @throws AssertionError always
     */
    private LibrarySourceCheck() {
        throw new AssertionError("no instances");
    }

    /**
     * Checks a source file of the library.
     *
     * @param context context of the request
     * @param document the document, which has a root folder
     * @return the findings in the order of their places
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static List<Diagnostic> check(@NotNull final FeatureContext context, @NotNull final LibraryDocument document) {
        final Cancellation cancellation = context.cancellation();
        context.query(OPEN_DOCUMENTS, IdeInputs.WORKSPACE);
        final String folder = document.folder();
        final Names own = new Names();
        final List<Item> items = new ArrayList<>();
        new Walker(cancellation).declarations(document.root(), moduleOf(document.source()), own, items);
        final Names tree = new Names();
        tree.add(own);
        tree.bounds.clear();
        final Names others = new Names();
        final Set<ResourceId> covered = new HashSet<>();
        covered.add(document.source());
        for (final LibraryDocument.TreeFile file : folder == null ? List.<LibraryDocument.TreeFile>of()
                : LibraryDocument.treeFiles(context, folder)) {
            if (file.resource().equals(context.path().resource()) || !covered.add(file.source())) {
                continue;
            }
            final Names names = new Names();
            new Walker(cancellation).declarations(XiniLanguage.library()
                            .parse(SourceUnit.standalone(file.text()), cancellation).tree().root(),
                    moduleOf(file.source()), names, new ArrayList<>());
            others.add(names);
        }
        tree.add(others);
        for (final Map.Entry<ResourceId, Names> entry : SHIPPED.sources.entrySet()) {
            tree.bounds.addAll(entry.getValue().bounds);
            if (!covered.contains(entry.getKey())) {
                tree.add(entry.getValue());
                others.add(entry.getValue());
            }
        }
        final List<Diagnostic> found = new ArrayList<>();
        final Reporter reporter = new Reporter(context.unit(), context.text(), found);
        new Rules(context, document, tree, others.byKey, items, reporter).run();
        found.sort((left, right) -> Integer.compare(start(left), start(right)));
        return found;
    }

    /**
     * Returns where a diagnostic of this check begins.
     *
     * @param diagnostic a diagnostic of this check
     * @return the start of its primary label
     */
    private static int start(@NotNull final Diagnostic diagnostic) {
        return diagnostic.labels().isEmpty() ? 0 : diagnostic.labels().get(0).span().start();
    }

    /**
     * Names the module that a text belongs to.
     *
     * @param source address of the text in the library, such as {@code xini:prelude/collections/list}
     * @return {@code prelude}, or the name of a single-file module; empty for another address
     */
    @NotNull
    static String moduleOf(@NotNull final ResourceId source) {
        final String address = source.canonical();
        if (!address.startsWith(LibraryDocuments.PREFIX)) {
            return "";
        }
        final String name = address.substring(LibraryDocuments.PREFIX.length());
        final int slash = name.indexOf('/');
        return slash < 0 ? name : name.substring(0, slash);
    }

    /**
     * Reads the declarations of the shipped texts.
     *
     * @return the names, by text
     */
    @NotNull
    private static Names shipped() {
        final Names names = new Names();
        for (final LibraryPart part : LibraryTexts.parts()) {
            final Names declared = new Names();
            new Walker(Cancellation.NONE).declarations(XiniLanguage.library()
                            .parse(SourceUnit.standalone(SourceText.of(part.resource().canonical(), part.text())),
                                    Cancellation.NONE).tree().root(),
                    moduleOf(part.resource()), declared, new ArrayList<>());
            names.sources.put(part.resource(), declared);
        }
        return names;
    }

    /**
     * One declared name of the file under check.
     *
     * @param key the kind, the module, the owner and the name
     * @param range the place of the name
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Item(@NotNull String key, @NotNull TextRange range) {
    }

    /**
     * A declaration that another file of the tree has.
     *
     * @param key the key of the declaration
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Declared(@NotNull String key) {
    }

    /**
     * The names that a set of texts declares.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Names {

        /**
         * Names of types.
         */
        @NotNull
        private final Set<String> types = new HashSet<>();

        /**
         * Names of enum variants, alone and after their enum.
         */
        @NotNull
        private final Set<String> variants = new HashSet<>();

        /**
         * Names of the functions of the prelude, and the members by owner, with a dot between them.
         */
        @NotNull
        private final Set<String> members = new HashSet<>();

        /**
         * Names of constants that no owner has.
         */
        @NotNull
        private final Set<String> constants = new HashSet<>();

        /**
         * Names of functions that no owner has.
         */
        @NotNull
        private final Set<String> functions = new HashSet<>();

        /**
         * Names that a bound can have.
         */
        @NotNull
        private final Set<String> bounds = new HashSet<>();

        /**
         * Every declaration by its key.
         */
        @NotNull
        private final Map<String, Declared> byKey = new HashMap<>();

        /**
         * The names of each shipped text, for the shipped set only.
         */
        @NotNull
        private final Map<ResourceId, Names> sources = new HashMap<>();

        /**
         * Adds the names of another set.
         *
         * @param other the other set
         */
        private void add(@NotNull final Names other) {
            this.types.addAll(other.types);
            this.variants.addAll(other.variants);
            this.members.addAll(other.members);
            this.functions.addAll(other.functions);
            this.constants.addAll(other.constants);
            this.bounds.addAll(other.bounds);
            this.byKey.putAll(other.byKey);
        }
    }

    /**
     * Collects the declarations of a tree.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Walker {

        /**
         * Cancellation of the request.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Starts a walk.
         *
         * @param cancellation cancellation of the request
         */
        private Walker(@NotNull final Cancellation cancellation) {
            this.cancellation = cancellation;
        }

        /**
         * Reads every declaration of a tree.
         *
         * @param root the root of the tree
         * @param module module of the text
         * @param names receives the names
         * @param items receives each declaration with its place
         */
        private void declarations(@NotNull final SyntaxNode root, @NotNull final String module,
                                  @NotNull final Names names, @NotNull final List<Item> items) {
            int steps = 0;
            int end = 0;
            for (final SyntaxNode node : root.descendants()) {
                if (++steps % POLL_INTERVAL == 0) {
                    this.cancellation.checkCancelled();
                }
                final XiniKind kind = XiniKind.of(node.kind());
                if (kind == null) {
                    continue;
                }
                if (kind == XiniKind.TYPE_PARAM_LIST) {
                    for (final TypeParamListView.TypeParam parameter : new TypeParamListView(node).parameters()) {
                        if (parameter.bound() != null) {
                            names.bounds.add(parameter.bound());
                        }
                    }
                } else if (kind == XiniKind.WHERE_CLAUSE) {
                    for (SyntaxToken token = node.firstToken(); token != null
                            && token.range().end() <= node.range().end(); token = token.nextToken()) {
                        if (token.kind().equals(XiniKind.IDENT.kind()) && !token.text().equals("where")) {
                            names.bounds.add(token.text());
                        }
                    }
                }
                if (node.range().start() < end) {
                    continue;
                }
                switch (kind) {
                    case FN_DECL -> {
                        this.put(names, items, module, "", "F", new FnDeclView(node).nameToken());
                        names.functions.add(name(new FnDeclView(node).nameToken()));
                    }
                    case CONST_DECL -> {
                        this.put(names, items, module, "", "C", new ConstDeclView(node).nameToken());
                        names.constants.add(name(new ConstDeclView(node).nameToken()));
                    }
                    case TYPE_ALIAS_DECL -> {
                        this.put(names, items, module, "", "T", new TypeAliasDeclView(node).nameToken());
                        names.types.add(name(new TypeAliasDeclView(node).nameToken()));
                    }
                    case ENUM_DECL -> {
                        final EnumDeclView view = new EnumDeclView(node);
                        this.put(names, items, module, "", "T", view.nameToken());
                        names.types.add(name(view.nameToken()));
                        final String owner = name(view.nameToken());
                        view.variants().forEach(variant -> {
                            this.put(names, items, module, owner, "V", variant.nameToken());
                            names.variants.add(name(variant.nameToken()));
                            names.variants.add(owner + '.' + name(variant.nameToken()));
                        });
                    }
                    case STRUCT_DECL -> {
                        final StructDeclView view = new StructDeclView(node);
                        this.put(names, items, module, "", "T", view.nameToken());
                        names.types.add(name(view.nameToken()));
                        for (final FieldDeclView field : view.fields()) {
                            names.members.add(name(view.nameToken()) + '.' + name(field.nameToken()));
                        }
                    }
                    case IMPL_DECL -> this.members(new ImplDeclView(node), module, names, items);
                    default -> {
                        continue;
                    }
                }
                end = node.range().end();
            }
        }

        /**
         * Reads the constants and methods of an {@code impl} block.
         *
         * @param view the block
         * @param module module of the text
         * @param names receives the names
         * @param items receives each declaration with its place
         */
        private void members(@NotNull final ImplDeclView view, @NotNull final String module,
                             @NotNull final Names names, @NotNull final List<Item> items) {
            final String owner = owner(view);
            if (owner == null) {
                return;
            }
            for (final ConstDeclView constant : view.constants()) {
                this.put(names, items, module, owner, "M", constant.nameToken());
                names.members.add(owner + '.' + name(constant.nameToken()));
            }
            for (final FnDeclView method : view.methods()) {
                this.put(names, items, module, owner, "M", method.nameToken());
                names.members.add(owner + '.' + name(method.nameToken()));
            }
        }

        /**
         * Records a declaration.
         *
         * @param names receives the names
         * @param items receives each declaration with its place
         * @param module module of the text
         * @param owner the type or group that has it, or an empty string
         * @param form one letter for the kind
         * @param token the name, or {@code null}
         */
        private void put(@NotNull final Names names, @NotNull final List<Item> items, @NotNull final String module,
                         @NotNull final String owner, @NotNull final String form, @Nullable final SyntaxToken token) {
            if (token == null || token.range().isEmpty()) {
                return;
            }
            final String key = form + ':' + module + ':' + owner + '.' + token.text();
            items.add(new Item(key, token.range()));
            names.byKey.put(key, new Declared(key));
            if (form.equals("F") && module.equals("prelude")) {
                names.members.add("prelude." + token.text());
            }
        }

        /**
         * Returns the text of a name.
         *
         * @param token the name token, or {@code null}
         * @return the text, or an empty string
         */
        @NotNull
        private static String name(@Nullable final SyntaxToken token) {
            return token == null ? "" : token.text();
        }
    }

    /**
     * Names what a block of members belongs to: its type, or the group that its type parameter stands for.
     *
     * @param view the block
     * @return the name, or {@code null} without one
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
     * Builds the diagnostics of the check.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Reporter {

        /**
         * The unit of the document.
         */
        @NotNull
        private final SourceUnit unit;

        /**
         * The text of the document.
         */
        @NotNull
        private final SourceText text;

        /**
         * The findings.
         */
        @NotNull
        private final List<Diagnostic> found;

        /**
         * Creates a reporter.
         *
         * @param unit the unit of the document
         * @param text the text of the document
         * @param found receives the findings
         */
        private Reporter(@NotNull final SourceUnit unit, @NotNull final SourceText text,
                         @NotNull final List<Diagnostic> found) {
            this.unit = unit;
            this.text = text;
            this.found = found;
        }

        /**
         * Reports a finding of {@link XiniLspCodes#LIBRARY_SOURCE_PROBLEM}.
         *
         * @param range the place
         * @param problem the fixed text of the problem
         */
        private void problem(@NotNull final TextRange range, @NotNull final String problem) {
            this.found.add(Diagnostic.builder(XiniLspCodes.LIBRARY_SOURCE_PROBLEM,
                            XiniLspCodes.LIBRARY_SOURCE_PROBLEM.message(Arg.text("problem", problem)))
                    .primary(this.span(range), null).build());
        }

        /**
         * Reports an unresolved documentation link.
         *
         * @param range the place of the name
         * @param link the text of the link
         */
        private void link(@NotNull final TextRange range, @NotNull final String link) {
            this.found.add(Diagnostic.builder(XiniLspCodes.LIBRARY_LINK_UNRESOLVED,
                            XiniLspCodes.LIBRARY_LINK_UNRESOLVED.message(Arg.text("link", link)))
                    .primary(this.span(range), null).build());
        }

        /**
         * Reports a type that nothing declares.
         *
         * @param range the place of the name
         * @param name the name
         */
        private void type(@NotNull final TextRange range, @NotNull final String name) {
            this.found.add(Diagnostic.builder(XiniScriptCodes.UNKNOWN_TYPE,
                            XiniScriptCodes.UNKNOWN_TYPE.message(Arg.text("name", name)))
                    .primary(this.span(range), null).build());
        }

        /**
         * Reports an attribute or an argument that the library does not have.
         *
         * @param range the place
         * @param name the name as written
         */
        private void attribute(@NotNull final TextRange range, @NotNull final String name) {
            this.found.add(Diagnostic.builder(XiniScriptSyntaxCodes.UNKNOWN_ATTRIBUTE,
                            XiniScriptSyntaxCodes.UNKNOWN_ATTRIBUTE.message(Arg.text("name", name)))
                    .primary(this.span(range), null).build());
        }

        /**
         * Reports a module name that the tree does not have.
         *
         * @param range the place of the name
         * @param name the name as written
         * @param reason why it is wrong
         */
        private void module(@NotNull final TextRange range, @NotNull final String name,
                            @NotNull final String reason) {
            this.found.add(Diagnostic.builder(XiniModuleCodes.INVALID_MODULE_NAME,
                            XiniModuleCodes.INVALID_MODULE_NAME.message(Arg.text("text", name),
                                    Arg.text("reason", reason)))
                    .primary(this.span(range), null).build());
        }

        /**
         * Reports a name that two declarations have.
         *
         * @param range the place of the second name
         * @param name the name
         */
        private void duplicate(@NotNull final TextRange range, @NotNull final String name) {
            this.found.add(Diagnostic.builder(XiniScriptCodes.DUPLICATE_DEFINITION,
                            XiniScriptCodes.DUPLICATE_DEFINITION.message(Arg.text("name", name)))
                    .primary(this.span(range), null).build());
        }

        /**
         * Makes the span of a range.
         *
         * @param range the range
         * @return the span in the unit of the document
         */
        @NotNull
        private Span span(@NotNull final TextRange range) {
            return new Span(this.unit.id(), range.start(), Math.min(range.end(), this.text.length()));
        }

        /**
         * Returns the end of the line that a place is on.
         *
         * @param start a place
         * @return the end of its line, without the line end
         */
        private int lineEnd(final int start) {
            final String all = this.text.asString();
            final int end = all.indexOf('\n', start);
            return end < 0 ? all.length() : end;
        }
    }

    /**
     * The rules, applied to one document.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Rules {

        /**
         * Context of the request.
         */
        @NotNull
        private final FeatureContext context;

        /**
         * The document.
         */
        @NotNull
        private final LibraryDocument document;

        /**
         * What the tree declares.
         */
        @NotNull
        private final Names tree;

        /**
         * What the other files of the tree declare.
         */
        @NotNull
        private final Map<String, Declared> others;

        /**
         * What the document declares.
         */
        @NotNull
        private final List<Item> items;

        /**
         * Receives the findings.
         */
        @NotNull
        private final Reporter reporter;

        /**
         * Type parameter names by the range of the declaration that has them.
         */
        @NotNull
        private final Map<TextRange, Set<String>> parameters = new HashMap<>();

        /**
         * Creates the rules.
         *
         * @param context context of the request
         * @param document the document
         * @param tree what the tree declares
         * @param others what the other files declare
         * @param items what the document declares
         * @param reporter receives the findings
         */
        private Rules(@NotNull final FeatureContext context, @NotNull final LibraryDocument document,
                      @NotNull final Names tree, @NotNull final Map<String, Declared> others,
                      @NotNull final List<Item> items, @NotNull final Reporter reporter) {
            this.context = context;
            this.document = document;
            this.tree = tree;
            this.others = others;
            this.items = items;
            this.reporter = reporter;
        }

        /**
         * Applies every rule.
         */
        private void run() {
            this.module();
            this.duplicates();
            int steps = 0;
            final Cancellation cancellation = this.context.cancellation();
            this.scan(this.document.root(), cancellation);
            for (SyntaxToken token = this.document.root().firstToken(); token != null; token = token.nextToken()) {
                if (++steps % POLL_INTERVAL == 0) {
                    cancellation.checkCancelled();
                }
                final int after = this.comments(token.green().leadingTrivia(), token.fullRange().start());
                this.comments(token.green().trailingTrivia(), after + token.green().tokenText().length());
            }
        }

        /**
         * Checks the module of the header.
         */
        private void module() {
            final String text = this.context.text().asString();
            final String expected = "xini." + moduleOf(this.document.source());
            int start = 0;
            while (start < text.length()) {
                int end = text.indexOf('\n', start);
                if (end < 0) {
                    end = text.length();
                }
                final String line = text.substring(start, end);
                final String stripped = line.strip();
                if (!stripped.startsWith("//") && !stripped.isEmpty() && !stripped.startsWith("#")) {
                    return;
                }
                final String name = LibraryDocument.moduleName(stripped);
                if (name != null) {
                    final int at = start + line.indexOf(name, line.indexOf("#module") + "#module".length());
                    if (!moduleOf(this.document.source()).isEmpty() && !name.equals(expected)) {
                        this.reporter.module(TextRange.of(at, at + name.length()), name,
                                "the library has no such module here; the file belongs to " + expected);
                    }
                    return;
                }
                start = end + 1;
            }
        }

        /**
         * Reports every name that is declared twice.
         */
        private void duplicates() {
            final Set<String> seen = new HashSet<>();
            for (final Item item : this.items) {
                if (!seen.add(item.key()) || this.others.containsKey(item.key())) {
                    this.reporter.duplicate(item.range(), item.key().substring(item.key().lastIndexOf('.') + 1));
                }
            }
        }

        /**
         * Walks the tree for the rules of syntax nodes.
         *
         * @param root the root of the tree
         * @param cancellation cancellation of the request
         */
        private void scan(@NotNull final SyntaxNode root, @NotNull final Cancellation cancellation) {
            int steps = 0;
            int skip = 0;
            for (final SyntaxNode node : root.descendants()) {
                if (++steps % POLL_INTERVAL == 0) {
                    cancellation.checkCancelled();
                }
                if (node.range().start() < skip) {
                    continue;
                }
                final XiniKind kind = XiniKind.of(node.kind());
                if (kind == null) {
                    continue;
                }
                switch (kind) {
                    case ENTRY, SECTION -> {
                        final int start = node.range().start();
                        this.reporter.problem(TextRange.of(start, Math.max(start + 1,
                                        Math.min(node.range().end(), this.reporter.lineEnd(start)))),
                                "a library file holds one `script` block; a key or a section is not allowed here");
                        skip = node.range().end();
                    }
                    case LIBRARY_ATTRIBUTE -> this.attribute(new LibraryAttributeView(node));
                    case FN_DECL -> this.function(new FnDeclView(node));
                    case STRUCT_DECL -> this.fields(new StructDeclView(node));
                    case TYPE_REFERENCE -> {
                        this.reference(node);
                    }
                    case TYPE_PARAM, WHERE_CLAUSE -> this.bound(node);
                    default -> {
                        // nothing to check
                    }
                }
            }
        }

        /**
         * Checks one attribute and its arguments.
         *
         * @param attribute the attribute
         */
        private void attribute(@NotNull final LibraryAttributeView attribute) {
            final SyntaxToken name = attribute.nameToken();
            if (name == null) {
                return;
            }
            final Set<String> arguments = ATTRIBUTES.get(name.text());
            if (arguments == null) {
                this.reporter.attribute(name.range(), name.text());
                return;
            }
            if (name.text().equals("stable")) {
                final String version = attribute.argument("version");
                if (version == null || !VERSION.matcher(version).matches()) {
                    this.reporter.problem(name.range(),
                            "#[stable] has to state the version as version = \"1.N\", such as \"1.1\"");
                }
            }
            for (SyntaxToken token = name.nextToken(); token != null
                    && token.range().end() <= attribute.syntax().range().end(); token = token.nextToken()) {
                if (token.kind().equals(XiniKind.IDENT.kind()) && next(token) == XiniKind.EQUALS
                        && !arguments.contains(token.text())) {
                    this.reporter.attribute(token.range(), name.text() + '(' + token.text() + ')');
                }
            }
        }

        /**
         * Returns the kind of the token behind a token, trivia aside.
         *
         * @param token a token
         * @return the kind, or {@code null} at the end
         */
        @Nullable
        private static XiniKind next(@NotNull final SyntaxToken token) {
            SyntaxToken after = token.nextToken();
            while (after != null && after.kind().isTrivia()) {
                after = after.nextToken();
            }
            return after == null ? null : XiniKind.of(after.kind());
        }

        /**
         * Checks that a function has a body or is an intrinsic.
         *
         * @param function the function
         */
        private void function(@NotNull final FnDeclView function) {
            final SyntaxToken name = function.nameToken();
            if (name == null || name.range().isEmpty()) {
                return;
            }
            this.parameters(function);
            if (function.block() != null || function.expression() != null) {
                for (final LibraryAttributeView attribute : function.libraryAttributes()) {
                    if (attribute.nameToken() != null && attribute.nameToken().text().equals("intrinsic")) {
                        this.reporter.problem(attribute.nameToken().range(),
                                "a function with a body cannot be #[intrinsic]; the runtime provides it");
                    }
                }
                return;
            }
            for (final LibraryAttributeView attribute : function.libraryAttributes()) {
                if (attribute.nameToken() != null && attribute.nameToken().text().equals("intrinsic")) {
                    return;
                }
            }
            final SyntaxNode impl = enclosing(function.syntax(), XiniKind.IMPL_DECL);
            if (impl != null) {
                for (final LibraryAttributeView attribute : new ImplDeclView(impl).libraryAttributes()) {
                    if (attribute.nameToken() != null && attribute.nameToken().text().equals("intrinsic")) {
                        return;
                    }
                }
            }
            this.reporter.problem(name.range(),
                    "a function without a body has to be marked #[intrinsic]");
        }

        /**
         * Reports the parameters of a function that repeat a name.
         *
         * @param function the function
         */
        private void parameters(@NotNull final FnDeclView function) {
            if (function.parameters() == null) {
                return;
            }
            final Set<String> seen = new HashSet<>();
            for (final ParamView parameter : function.parameters().parameters()) {
                final SyntaxToken name = parameter.nameToken();
                if (name != null && !name.range().isEmpty() && !seen.add(name.text())) {
                    this.reporter.duplicate(name.range(), name.text());
                }
            }
        }

        /**
         * Reports the fields of a struct that repeat a name.
         *
         * @param struct the struct
         */
        private void fields(@NotNull final StructDeclView struct) {
            final Set<String> seen = new HashSet<>();
            for (final FieldDeclView field : struct.fields()) {
                final SyntaxToken name = field.nameToken();
                if (name != null && !name.range().isEmpty() && !seen.add(name.text())) {
                    this.reporter.duplicate(name.range(), name.text());
                }
            }
        }

        /**
         * Checks the head of a type reference.
         *
         * @param node the reference
         */
        private void reference(@NotNull final SyntaxNode node) {
            for (SyntaxToken token = node.firstToken(); token != null
                    && token.range().end() <= node.range().end(); token = token.nextToken()) {
                if (token.kind().equals(XiniKind.IDENT.kind()) && token.parent().equals(node)) {
                    final SyntaxToken before = token.previousToken();
                    if (before == null || !before.kind().equals(XiniKind.COLON_COLON.kind())) {
                        this.type(token);
                    }
                    return;
                }
            }
        }

        /**
         * Checks the bounds of a type parameter and of a where clause.
         *
         * @param node the parameter or the clause
         */
        private void bound(@NotNull final SyntaxNode node) {
            int index = 0;
            for (SyntaxToken token = node.firstToken(); token != null
                    && token.range().end() <= node.range().end(); token = token.nextToken()) {
                if (!token.kind().equals(XiniKind.IDENT.kind()) || !token.parent().equals(node)) {
                    continue;
                }
                final boolean keyword = XiniKind.of(node.kind()) == XiniKind.WHERE_CLAUSE
                        && token.text().equals("where") && index == 0;
                if (!keyword && (XiniKind.of(node.kind()) == XiniKind.WHERE_CLAUSE || index > 0)) {
                    this.type(token);
                }
                index++;
            }
        }

        /**
         * Reports a type name that nothing declares.
         *
         * @param token the name
         */
        private void type(@NotNull final SyntaxToken token) {
            final String name = token.text();
            if (name.equals("Self") || this.tree.types.contains(name) || this.tree.bounds.contains(name)
                    || this.isTypeParameter(token.parent(), name)) {
                return;
            }
            this.reporter.type(token.range(), name);
        }

        /**
         * Returns whether a name is a type parameter of an enclosing declaration.
         *
         * @param node the node that uses the name
         * @param name the name
         * @return whether a declaration around the node has a type parameter of this name
         */
        private boolean isTypeParameter(@NotNull final SyntaxNode node, @NotNull final String name) {
            for (SyntaxNode owner = node; owner != null; owner = owner.parent()) {
                final XiniKind kind = XiniKind.of(owner.kind());
                if ((kind == XiniKind.FN_DECL || kind == XiniKind.IMPL_DECL || kind == XiniKind.TYPE_ALIAS_DECL
                        || kind == XiniKind.ENUM_DECL || kind == XiniKind.STRUCT_DECL)
                        && this.parameters.computeIfAbsent(owner.range(), parametersOf(owner)).contains(name)) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Reads the type parameters of a declaration.
         *
         * @param owner the declaration
         * @return a function that gives the names
         */
        @NotNull
        private static Function<TextRange, Set<String>> parametersOf(@NotNull final SyntaxNode owner) {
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
         * Finds the declaration that contains a node.
         *
         * @param node the node
         * @param kind the kind to find
         * @return the enclosing node, or {@code null}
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
         * Checks the tags and resolves the documentation links in the comments of one piece of trivia.
         *
         * <p>Each run of comment lines is a comment of its own: a blank line or a change between {@code //!} and
         * {@code ///} ends it.
         *
         * @param trivia the trivia
         * @param start where the first piece begins
         * @return where the pieces end
         */
        private int comments(@NotNull final List<GreenTrivia> trivia, final int start) {
            final String all = this.context.text().asString();
            StringBuilder comment = new StringBuilder();
            List<Integer> lines = new ArrayList<>();
            List<Integer> offsets = new ArrayList<>();
            String mark = "";
            int previous = -1;
            int position = start;
            for (final GreenTrivia piece : trivia) {
                final String text = piece.text();
                if (text.startsWith("///") || text.startsWith("//!")) {
                    final boolean apart = previous >= 0 && (!text.startsWith(mark)
                            || newlines(all, previous, position) > 1);
                    if (apart) {
                        this.comment(comment.toString(), lines, offsets);
                        comment = new StringBuilder();
                        lines = new ArrayList<>();
                        offsets = new ArrayList<>();
                    }
                    mark = text.substring(0, 3);
                    final int content = text.startsWith(" ", 3) ? 4 : 3;
                    lines.add(comment.length());
                    offsets.add(position + content);
                    comment.append(text, content, text.length()).append('\n');
                    previous = position + text.stripTrailing().length();
                }
                position += text.length();
            }
            if (!lines.isEmpty()) {
                this.comment(comment.toString(), lines, offsets);
            }
            return position;
        }

        /**
         * Counts the line ends in a piece of the document.
         *
         * @param text the document
         * @param from first offset
         * @param to offset behind the piece
         * @return the number of line feeds
         */
        private static int newlines(@NotNull final String text, final int from, final int to) {
            int count = 0;
            for (int index = from; index < to && index < text.length(); index++) {
                if (text.charAt(index) == '\n') {
                    count++;
                }
            }
            return count;
        }

        /**
         * Checks the tags and resolves the documentation links of one comment.
         *
         * @param comment the comment without its marks
         * @param lines where each line begins in the comment
         * @param offsets where each line begins in the document
         */
        private void comment(@NotNull final String comment, @NotNull final List<Integer> lines,
                             @NotNull final List<Integer> offsets) {
            this.tags(comment, lines, offsets);
            int line = 0;
            for (final TextRange range : LibraryMarkdown.references(comment)) {
                while (line + 1 < lines.size() && lines.get(line + 1) <= range.start()) {
                    line++;
                }
                final int at = offsets.get(line) + range.start() - lines.get(line);
                final String link = comment.substring(range.start(), range.end());
                if (!this.resolves(link)) {
                    this.reporter.link(TextRange.of(at, at + link.length()), link);
                }
            }
        }

        /**
         * Checks the tags of one comment.
         *
         * @param comment the comment without its marks
         * @param lines where each line begins in the comment
         * @param offsets where each line begins in the document
         */
        private void tags(@NotNull final String comment, @NotNull final List<Integer> lines,
                          @NotNull final List<Integer> offsets) {
            final Set<String> authors = new HashSet<>();
            for (final LibraryDoc.Tag tag : LibraryDoc.tags(comment)) {
                final String problem;
                if (tag.miss()) {
                    problem = "`@" + tag.name() + "` is no tag" + suggestion(tag.name());
                } else if (tag.name().equals("author")) {
                    final String wrong = LibraryDoc.Author.problem(tag.text());
                    final LibraryDoc.Author author = LibraryDoc.Author.of(tag.text());
                    problem = wrong == null && !authors.add(author.identity()) ? "this author is named twice" : wrong;
                    if (tag.stray() != null) {
                        this.report(tag.stray(), "the text of an `@author` ends at an empty line or a code block, "
                                + "and what follows is no part of the name", lines, offsets);
                    }
                } else if (tag.name().equals("since")) {
                    problem = "`@since` is not written in the library; `#[stable(version = \"1.N\")]` states it";
                } else {
                    problem = TAGS.contains(tag.name()) ? null
                            : "the library has the tags @param, @return, @trap, @see and @author only"
                            + suggestion(tag.name());
                }
                if (problem != null) {
                    this.report(tag.range(), problem, lines, offsets);
                }
            }
        }

        /**
         * Names the tag that a word was meant to be.
         *
         * @param written the word behind {@code @} as written
         * @return {@code "; did you mean `@name`?"}, or an empty string when no tag is close
         */
        @NotNull
        private static String suggestion(@NotNull final String written) {
            final StringBuilder letters = new StringBuilder();
            written.codePoints().filter(Character::isLetter).forEach(letters::appendCodePoint);
            final String word = letters.toString().toLowerCase(Locale.ROOT);
            final String best = KNOWN.contains(word) ? word : EditDistance.bestMatch(word, KNOWN);
            return best == null ? "" : "; did you mean `@" + best + "`?";
        }

        /**
         * Reports a problem at a range of a comment.
         *
         * @param range the range in the comment
         * @param problem the fixed text of the problem
         * @param lines where each line begins in the comment
         * @param offsets where each line begins in the document
         */
        private void report(@NotNull final TextRange range, @NotNull final String problem,
                            @NotNull final List<Integer> lines, @NotNull final List<Integer> offsets) {
            int line = 0;
            while (line + 1 < lines.size() && lines.get(line + 1) <= range.start()) {
                line++;
            }
            final int at = offsets.get(line) + range.start() - lines.get(line);
            this.reporter.problem(TextRange.of(at, at + range.length()), problem);
        }

        /**
         * Returns whether a link names a declaration of the tree.
         *
         * @param link the text between the brackets
         * @return whether it resolves
         */
        private boolean resolves(@NotNull final String link) {
            int end = 0;
            while (end < link.length() && "<(".indexOf(link.charAt(end)) < 0) {
                end++;
            }
            final String path = link.substring(0, end);
            final int separator = path.lastIndexOf("::");
            final String name = separator < 0 ? path : path.substring(separator + 2);
            final String owner = separator < 0 ? "" : path.substring(0, separator);
            if (separator < 0) {
                return this.tree.functions.contains(name) || this.tree.constants.contains(name)
                        || this.tree.types.contains(name)
                        || this.tree.variants.contains(name) || this.tree.members.contains("prelude." + name);
            }
            return this.tree.members.contains(owner + '.' + name)
                    || (owner.equals("duration") || owner.equals("size"))
                    && this.tree.members.contains("quantity." + name)
                    || this.tree.types.contains(owner) && this.tree.variants.contains(owner + '.' + name);
        }
    }
}
