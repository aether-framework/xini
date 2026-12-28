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

package de.splatgames.aether.xini.script.internal.audit;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.LineColumn;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.condition.SymbolReference;
import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.header.EffectiveScriptMode;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.EffectSet;
import de.splatgames.aether.xini.script.ItemRef;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.audit.AuditedFile;
import de.splatgames.aether.xini.script.audit.AuditedInclude;
import de.splatgames.aether.xini.script.audit.AuditedScript;
import de.splatgames.aether.xini.script.audit.XiniAuditReport;
import de.splatgames.aether.xini.script.internal.effect.BodyEffects;
import de.splatgames.aether.xini.script.internal.item.ItemChecks;
import de.splatgames.aether.xini.script.internal.item.RefusedIncludes;
import de.splatgames.aether.xini.script.internal.key.KeyQueries;
import de.splatgames.aether.xini.script.internal.key.KeyTable;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.type.CapabilityFunction;
import de.splatgames.aether.xini.script.type.ExternBindings;
import de.splatgames.aether.xini.script.type.ExternDeclarations;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import de.splatgames.aether.xini.script.type.TypeTable;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Builds the audit of a load from the facts that the model and the script analysis already hold.
 *
 * <p>Nothing is evaluated: the rows are read from the source graph, the documents, the entries and the key table. The
 * audit raises no diagnostic of its own; the diagnostics of the queries it demands accumulate as usual.
 *
 * <p>Positions are the starts of key paths and directives, converted to one-based lines and code-point columns, so
 * that a row can point at a place without carrying any of the text there.
 *
 * <h2>Thread safety</h2>
 * The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class AuditBuilder {

    /**
     * Number of rows between two looks at the cancellation token.
     */
    private static final int POLL_INTERVAL = 64;
    /**
     * The capability of a {@code mut fn} that writes keys.
     */
    @NotNull
    private static final String WRITE = "write";
    /**
     * The effect of writing keys that are not known before the body runs.
     *
     * <p>The language writes only keys that the body names: a write has a static target, and a path that is computed
     * at run time can never be written. So no body has the effect, and the flag stays {@code false} until the
     * language gets a write to a computed path. The analysis flag {@link EffectSet#writesOpen()} means something
     * else, a write to a key that is not {@code secret}, and it is not reported.
     */
    private static final boolean WRITES_OPEN = false;
    /**
     * The facts of a definition that does not count: it is never checked and never runs.
     */
    @NotNull
    private static final AuditFacts.Facts NO_FACTS = new AuditFacts.Facts(List.of(), List.of(), List.of(),
            List.of(), EffectSet.NONE);

    /**
     * Prevents construction of the provider container.
     */
    private AuditBuilder() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds the audit of one load.
     *
     * <p>The model check and the script check run first so that the diagnostics of the load accumulate under this query
     * too. The report is
     * complete when the root was read, the include budget lasted, and no include left out a file whose keys belong to
     * the load: a missing, denied, refused or failed request does, a cycle and an absent optional file do not. A load
     * whose root cannot be read gives a report without files. The overrides are read from the key table of the load and
     * the declaration chains of the paths that two or more files define.
     *
     * @param context active query context
     * @param key load key
     * @return the report
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    public static XiniAuditReport audit(@NotNull final QueryContext context, @NotNull final LoadKey key) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(key, "key");
        context.get(XiniModelQueries.MODEL_CHECK, key);
        context.get(XiniScriptQueries.SCRIPT_CHECK, key);
        final XiniSourceGraph graph = context.get(XiniModelQueries.SOURCE_GRAPH, key);
        final Cancellation cancellation = context.cancellation();
        final List<AuditedFile> files = new ArrayList<>(graph.documents().size());
        for (final XiniDocument document : graph.documents()) {
            final XiniFileImage image = document.image();
            if (image == null) {
                continue;
            }
            poll(cancellation, files.size());
            files.add(context.get(AuditQueries.AUDIT_FILE, new FileKey(key, image.resource())));
        }
        final List<AuditedInclude> includes = includes(context, key, graph);
        boolean complete = graph.isComplete() && graph.rootFailure() == null;
        for (final AuditedInclude include : includes) {
            complete &= switch (include.outcome()) {
                case ENTERED, SHARED, MISSING_OPTIONAL, CYCLE -> true;
                case MISSING, DENIED, FAILED -> false;
            };
        }
        return XiniAuditReport.of(files, includes,
                AuditOverrides.collect(context, key, context.get(KeyQueries.KEY_TABLE, key)), complete);
    }

    /**
     * Builds the row of one file.
     *
     * @param context active query context
     * @param key file key
     * @return the row
     * @throws IllegalStateException if the file is not in the source graph of its load
     */
    @NotNull
    static AuditedFile file(@NotNull final QueryContext context, @NotNull final FileKey key) {
        final XiniDocument document = context.get(XiniModelQueries.DOCUMENT, key);
        final EffectiveScriptMode mode = context.get(XiniModelQueries.SCRIPT_MODE, key);
        final ActiveItems active = context.get(XiniModelQueries.ACTIVE_ITEMS, key);
        final FileEntries entries = context.get(XiniModelQueries.FILE_ENTRIES, key);
        final KeyTable table = context.get(KeyQueries.KEY_TABLE, key.load());
        final int slot = table.rank(key.resource());
        final KeyTable.FileKeys keys = slot < 0 ? null : table.files().get(slot);
        final int rank = context.get(XiniModelQueries.SOURCE_GRAPH, key.load()).rank(key.resource());
        if (rank < 0) {
            throw new IllegalStateException("the file " + key.resource() + " is not in the source graph of its load");
        }
        final Set<String> masked = new TreeSet<>(context.get(AuditQueries.MASKED_SYMBOLS, key.load()));
        final Cancellation cancellation = context.cancellation();
        final List<AuditedFile.SymbolReference> references = new ArrayList<>();
        final Set<String> referenced = new TreeSet<>();
        final boolean analysed = context.get(XiniScriptQueries.SCRIPT_SYNTAX, key).tree() != null;
        int count = 0;
        for (final Declaration declaration : entries.declarations()) {
            poll(cancellation, count++);
            final SymbolReference reference = entries.symbolReference(declaration);
            final String name = reference != null ? reference.name()
                    : undefinedName(context, key, document, declaration, analysed);
            if (name != null) {
                final int offset = declaration.keySpan().start();
                final LineColumn position = position(document, offset);
                references.add(new AuditedFile.SymbolReference(declaration.path(), name, offset,
                        position.line() + 1, position.column() + 1));
                referenced.add(name);
            }
        }
        final List<AuditedScript> scripts = context.get(AuditQueries.AUDIT_SCRIPTS, key);
        final Set<String> read = new TreeSet<>();
        boolean mutating = false;
        for (final AuditedScript script : scripts) {
            poll(cancellation, count++);
            read.addAll(script.symbols());
            mutating |= script.kind() == AuditedScript.Kind.MUT_FUNCTION;
        }
        final Set<String> conditions = ConditionSymbols.collect(document.syntax().root(), cancellation);
        final TreeSet<String> names = new TreeSet<>(conditions);
        names.addAll(referenced);
        names.addAll(read);
        final XiniSymbols symbols = active.symbols();
        final List<AuditedFile.Symbol> rows = new ArrayList<>(names.size());
        for (final String name : names) {
            poll(cancellation, count++);
            final boolean hidden = masked.contains(name);
            final boolean valid = XiniSymbols.isValidName(name);
            final SymbolValue value = valid ? symbols.find(name) : null;
            rows.add(new AuditedFile.Symbol(name, value == null ? null : symbols.originOf(name), value != null,
                    hidden ? null : value, hidden, conditions.contains(name), referenced.contains(name),
                    read.contains(name)));
        }
        final XiniFileImage image = document.image();
        return new AuditedFile(key.resource(), rank, document.level(),
                context.get(XiniModelQueries.HEADER, key).moduleName(), mode.request(), mode.isRequested(),
                mode.grant(), mode.effective(), image == null ? null : image.contentHash(),
                image != null && image.origin().hasRawBytes(),
                analysed ? externs(context, key, document, scripts) : List.of(),
                capabilities(context, key, analysed, mutating), rows, references,
                keys == null ? List.of() : secrets(keys), scripts, keys != null && keys.truncated());
    }

    /**
     * Finds the symbol that a computed value names alone when the symbol is not defined.
     *
     * <p>The entries record a reference only to a defined symbol. A body that is one name, such as {@code ${REGION}},
     * names a symbol in every script mode, so the audit reads the name from the text of the value itself. Where the
     * scripts are analysed, a name that an item of a {@code script} block declares is that item, not a symbol.
     *
     * @param context active query context
     * @param key the file
     * @param document the document of the file
     * @param declaration the declaration
     * @param analysed whether the scripts of the file are analysed
     * @return the name, or {@code null} when the value is no computed value, holds more than one name, or names a
     *     key through {@code self} or {@code root}, or a function or constant of a {@code script} block of the file
     */
    @Nullable
    private static String undefinedName(@NotNull final QueryContext context, @NotNull final FileKey key,
                                        @NotNull final XiniDocument document, @NotNull final Declaration declaration,
                                        final boolean analysed) {
        final Span span = declaration.valueSpan();
        if (span == null || !(declaration.value() instanceof XiniValue.Script)) {
            return null;
        }
        final String text = document.text();
        if (span.start() < 0 || span.end() > text.length() || span.end() - span.start() < 3) {
            return null;
        }
        final String written = text.substring(span.start(), span.end());
        if (!written.startsWith("${") || !written.endsWith("}")) {
            return null;
        }
        final String inner = written.substring(2, written.length() - 1).strip();
        for (int index = 0; index < inner.length(); index++) {
            final char unit = inner.charAt(index);
            if (!(unit >= 'A' && unit <= 'Z' || unit >= 'a' && unit <= 'z' || unit >= '0' && unit <= '9'
                    || unit == '_' || unit == '.')) {
                return null;
            }
        }
        if (!XiniSymbols.isValidName(inner) || inner.startsWith("self.") || inner.startsWith("root.")) {
            return null;
        }
        return analysed && context.get(XiniScriptQueries.SCRIPT_ITEMS, key).find(inner, XiniNamespace.VALUE) != null
                ? null : inner;
    }

    /**
     * Lists the script rows of one file with what each analysed script does.
     *
     * <p>The sites come from the entries, the section items and the items of the file. A file whose scripts are
     * analysed adds to each row the direct uses of its body and its effects through all calls; the facts are demanded
     * in slices of {@link AuditFacts#SLICE} scripts, so this execution records one dependency per slice, not per
     * script. An item is secret when it reads a secret, itself or through its calls. A {@code mut fn} that writes keys
     * lists the capability {@code write}.
     *
     * @param context active query context
     * @param key file key
     * @return the rows in source order
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static @Unmodifiable List<AuditedScript> scripts(@NotNull final QueryContext context,
                                                     @NotNull final FileKey key) {
        final XiniDocument document = context.get(XiniModelQueries.DOCUMENT, key);
        final KeyTable table = context.get(KeyQueries.KEY_TABLE, key.load());
        final int slot = table.rank(key.resource());
        final List<AuditedScript> sites = AuditSites.collect(context, key, document,
                context.get(XiniModelQueries.SCRIPT_MODE, key).effective(), slot < 0 ? null : table.files().get(slot),
                context.get(XiniModelQueries.FILE_ENTRIES, key), context.get(XiniModelQueries.ACTIVE_ITEMS, key));
        if (sites.isEmpty() || !sites.getFirst().analysed()) {
            return List.copyOf(sites);
        }
        final Cancellation cancellation = context.cancellation();
        final Map<AuditFacts.Subject, Integer> index = new HashMap<>();
        final List<AuditFacts.Subject> subjects = new ArrayList<>();
        final int[] slots = new int[sites.size()];
        final Set<Integer> shadowed = shadowed(context, key, sites);
        for (int row = 0; row < sites.size(); row++) {
            poll(cancellation, row);
            if (shadowed.contains(row)) {
                slots[row] = -1;
                continue;
            }
            final AuditFacts.Subject subject = subject(context, key, sites.get(row));
            final Integer known = index.putIfAbsent(subject, subjects.size());
            if (known == null) {
                slots[row] = subjects.size();
                subjects.add(subject);
            } else {
                slots[row] = known;
            }
        }
        final List<AuditFacts.Facts> facts = new ArrayList<>(subjects.size());
        for (int start = 0; start < subjects.size(); start += AuditFacts.SLICE) {
            cancellation.checkCancelled();
            facts.addAll(context.get(AuditQueries.AUDIT_FACTS, new AuditFacts.Key(subjects.subList(start,
                    Math.min(subjects.size(), start + AuditFacts.SLICE)))).facts());
        }
        final List<AuditedScript> rows = new ArrayList<>(sites.size());
        for (int row = 0; row < sites.size(); row++) {
            poll(cancellation, row);
            final AuditedScript site = sites.get(row);
            final AuditFacts.Facts found = slots[row] < 0 ? NO_FACTS : facts.get(slots[row]);
            final EffectSet effects = found.effects();
            final boolean item = site.path() == null;
            final List<String> capabilities = site.kind() == AuditedScript.Kind.MUT_FUNCTION
                    && !found.writes().isEmpty() ? withWrite(found.capabilities()) : found.capabilities();
            rows.add(new AuditedScript(site.file(), site.kind(), site.path(), site.owner(), site.name(),
                    site.offset(), site.line(), site.column(), site.mode(), slots[row] >= 0,
                    item ? effects.readsSecret() : site.secret(), found.hosts(), capabilities, found.writes(),
                    found.symbols(), new AuditedScript.Effects(effects.readsSecret(), effects.readsDynamically(),
                            effects.usesHost(), effects.isVolatile(), WRITES_OPEN)));
        }
        return List.copyOf(rows);
    }

    /**
     * Finds the rows of a path that the file defines more than once and whose definition does not count.
     *
     * <p>The analysis checks and runs one script per path and file: the one that the key script query finds, the last
     * public definition. A row of an earlier or a local definition of the same path is never checked and never runs,
     * so it lists nothing and has no effects; it must not borrow the facts of the definition that counts. Paths that
     * occur once are not looked up, so a file with many keys demands nothing per key.
     *
     * @param context active query context
     * @param key the file
     * @param sites the rows in source order
     * @return the indexes of the rows that do not count
     */
    @NotNull
    private static Set<Integer> shadowed(@NotNull final QueryContext context, @NotNull final FileKey key,
                                         @NotNull final List<AuditedScript> sites) {
        final Map<XiniPath, List<Integer>> byPath = new HashMap<>();
        for (int row = 0; row < sites.size(); row++) {
            final XiniPath path = sites.get(row).path();
            if (path != null) {
                byPath.computeIfAbsent(path, ignored -> new ArrayList<>(1)).add(row);
            }
        }
        final Set<Integer> result = new HashSet<>();
        for (final Map.Entry<XiniPath, List<Integer>> entry : byPath.entrySet()) {
            if (entry.getValue().size() < 2) {
                continue;
            }
            final SyntaxNode node = context.get(KeyQueries.KEY_SCRIPT, new KeyDefinition(key, entry.getKey())).node();
            int winner = -1;
            for (final int row : entry.getValue()) {
                if (node != null && sites.get(row).offset() <= node.range().start()) {
                    winner = row;
                }
            }
            for (final int row : entry.getValue()) {
                if (row != winner) {
                    result.add(row);
                }
            }
        }
        return result;
    }

    /**
     * Names the script of one row of an analysed file.
     *
     * <p>A method is named by the file of its type, which may be another file of the module than the row's.
     *
     * @param context active query context
     * @param key the file
     * @param site the row
     * @return the definition of a section script, or the item of a function or method
     */
    @NotNull
    private static AuditFacts.Subject subject(@NotNull final QueryContext context, @NotNull final FileKey key,
                                              @NotNull final AuditedScript site) {
        final XiniPath path = site.path();
        if (path != null) {
            return new AuditFacts.Subject(new KeyDefinition(key, path), null);
        }
        final String name = Objects.requireNonNull(site.name(), "name");
        return new AuditFacts.Subject(null, ItemChecks.home(context, new ItemRef(key, site.owner(), name)));
    }

    /**
     * Adds the capability {@code write} to a sorted list.
     *
     * @param capabilities distinct and sorted names
     * @return the names with {@code write}, distinct and sorted
     */
    @NotNull
    private static List<String> withWrite(@NotNull final List<String> capabilities) {
        final Set<String> names = new TreeSet<>(capabilities);
        names.add(WRITE);
        return List.copyOf(names);
    }

    /**
     * Lists the host functions that an analysed file declares.
     *
     * <p>A declaration whose signature could not be lowered is in error already and gives no row.
     *
     * @param context active query context
     * @param key the file
     * @param document its document
     * @param scripts the script rows of the file
     * @return the declarations in source order
     */
    @NotNull
    private static List<AuditedFile.Extern> externs(@NotNull final QueryContext context, @NotNull final FileKey key,
                                                    @NotNull final XiniDocument document,
                                                    @NotNull final List<AuditedScript> scripts) {
        final Set<String> used = new HashSet<>();
        for (final AuditedScript script : scripts) {
            used.addAll(script.hostFunctions());
        }
        final TypeTable types = context.get(XiniScriptQueries.TYPE_TABLE, key.load());
        final ExternBindings bindings = context.get(XiniScriptQueries.EXTERN_BINDINGS, key.load());
        final ExternDeclarations declarations = context.get(XiniScriptQueries.EXTERN_DECLARATIONS, key);
        final Cancellation cancellation = context.cancellation();
        final List<AuditedFile.Extern> rows = new ArrayList<>();
        int count = 0;
        for (final ScriptItems.Declaration declaration : context.get(XiniScriptQueries.SCRIPT_ITEMS, key)
                .declarations()) {
            poll(cancellation, count++);
            if (!declaration.isAccepted() || declaration.symbol().kind() != ItemKind.EXTERN_FN) {
                continue;
            }
            final FunctionSignature signature = types.signature(declaration.symbol());
            if (signature == null) {
                continue;
            }
            final String name = declaration.symbol().name().text();
            final int offset = declaration.span().start();
            final LineColumn position = position(document, offset);
            rows.add(new AuditedFile.Extern(name, offset, position.line() + 1, position.column() + 1, signature,
                    declarations.isVolatile(name), bindings.function(declaration.symbol()) != null,
                    used.contains(name)));
        }
        rows.sort(Comparator.comparingInt(AuditedFile.Extern::offset));
        return rows;
    }

    /**
     * Lists the capabilities that a file declares.
     *
     * @param context active query context
     * @param key the file
     * @param analysed whether the scripts of the file are analysed
     * @param mutating whether the file has a {@code mut fn}
     * @return {@code clock}, {@code random}, {@code env:NAME} per variable and {@code write}, distinct and sorted
     */
    @NotNull
    private static List<String> capabilities(@NotNull final QueryContext context, @NotNull final FileKey key,
                                             final boolean analysed, final boolean mutating) {
        final Set<String> names = new TreeSet<>();
        if (analysed) {
            final ExternDeclarations declarations = context.get(XiniScriptQueries.EXTERN_DECLARATIONS, key);
            if (declarations.clock() != null) {
                names.add(CapabilityFunction.CLOCK_NOW.module());
            }
            if (declarations.random() != null) {
                names.add(CapabilityFunction.RANDOM_NEXT_LONG.module());
            }
            for (final ExternDeclarations.Variable variable : declarations.variables()) {
                names.add(CapabilityFunction.ENV_GET.module() + ":" + variable.name());
            }
        }
        if (mutating) {
            names.add(WRITE);
        }
        return List.copyOf(names);
    }

    /**
     * Collects the names of the symbols that a secret key of the load references or that a secret script reads.
     *
     * <p>Such a value is part of the secret, so no row of any file shows it. A secret script reads the symbols of the
     * functions it calls as well, at any depth, so those are masked too; a public key that it only reads is not
     * followed, since the value of that key is visible anyway.
     *
     * @param context active query context
     * @param key load key
     * @return the names, sorted
     */
    @NotNull
    static @Unmodifiable List<String> maskedSymbols(@NotNull final QueryContext context,
                                                   @NotNull final LoadKey key) {
        final XiniSourceGraph graph = context.get(XiniModelQueries.SOURCE_GRAPH, key);
        final KeyTable table = context.get(KeyQueries.KEY_TABLE, key);
        final Cancellation cancellation = context.cancellation();
        final Set<String> names = new TreeSet<>();
        final List<Object> pending = new ArrayList<>();
        int count = 0;
        for (final XiniDocument document : graph.documents()) {
            final XiniFileImage image = document.image();
            final int rank = image == null ? -1 : table.rank(image.resource());
            if (rank < 0) {
                continue;
            }
            final Set<XiniPath> secret = new TreeSet<>(secrets(table.files().get(rank)));
            final FileEntries entries = context.get(XiniModelQueries.FILE_ENTRIES, new FileKey(key,
                    image.resource()));
            for (final Declaration declaration : entries.declarations()) {
                poll(cancellation, count++);
                final SymbolReference reference = entries.symbolReference(declaration);
                if (reference != null && (declaration.isSecret() || secret.contains(declaration.path()))) {
                    names.add(reference.name());
                }
            }
        }
        for (final XiniDocument document : graph.documents()) {
            final XiniFileImage image = document.image();
            if (image == null) {
                continue;
            }
            for (final AuditedScript script : context.get(AuditQueries.AUDIT_SCRIPTS,
                    new FileKey(key, image.resource()))) {
                poll(cancellation, count++);
                if (script.secret()) {
                    names.addAll(script.symbols());
                    final XiniPath path = script.path();
                    final FileKey file = new FileKey(key, script.file());
                    if (path != null) {
                        pending.add(new KeyDefinition(file, path));
                    } else if (script.name() != null) {
                        pending.add(script.owner() == null ? new ItemRef(file, script.name())
                                : ItemChecks.home(context, new ItemRef(file, script.owner(), script.name())));
                    }
                }
            }
        }
        reached(context, pending, names, cancellation);
        return List.copyOf(names);
    }

    /**
     * Adds the symbols that the scripts read which a secret script reaches through calls.
     *
     * <p>The edges are those of the effect analysis: the functions and methods of {@code script} blocks that a body
     * names, and the section functions it reads, followed to any depth. What such a function reads belongs to the
     * result of the secret script that calls it, so the symbol is masked too. A key that a secret script merely reads
     * is not followed, whatever it is: its value is visible on its own, and so is what its body reads.
     *
     * @param context active query context
     * @param pending the scripts to start from, each a {@link KeyDefinition} or an {@link ItemRef}
     * @param names receives the names
     * @param cancellation the token
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private static void reached(@NotNull final QueryContext context, @NotNull final List<Object> pending,
                                @NotNull final Set<String> names, @NotNull final Cancellation cancellation) {
        final Set<Object> seen = new HashSet<>(pending);
        int count = 0;
        for (int index = 0; index < pending.size(); index++) {
            poll(cancellation, count++);
            final Object script = pending.get(index);
            final BodyEffects body = script instanceof final KeyDefinition definition
                    ? context.get(KeyQueries.KEY_EFFECTS, definition)
                    : context.get(KeyQueries.ITEM_EFFECTS, (ItemRef) script);
            names.addAll(body.symbols());
            for (final BodyEffects.Use use : body.uses()) {
                if (seen.add(use.item())) {
                    pending.add(use.item());
                }
            }
            for (final BodyEffects.Call call : body.calls()) {
                if (seen.add(call.target())) {
                    pending.add(call.target());
                }
            }
        }
    }

    /**
     * Lists the include rows of a load.
     *
     * <p>Every request of the load has a row. A directive whose path the loader refused before it made a request has
     * a row too, with the failure {@link IncludeEdgeInfo.Failure#INVALID_REQUEST}, so the report is not complete.
     *
     * @param context active query context
     * @param key load key
     * @param graph the source graph
     * @return the rows by includer rank and directive offset; a directive whose path the path rules refuse has a failed
     *     row, although the loader made no request of it
     */
    @NotNull
    private static List<AuditedInclude> includes(@NotNull final QueryContext context,
                                                 @NotNull final LoadKey key,
                                                 @NotNull final XiniSourceGraph graph) {
        final List<IncludeEdgeInfo> edges = new ArrayList<>(graph.edges());
        edges.sort(Comparator.comparingInt((IncludeEdgeInfo edge) -> graph.rank(edge.includer()))
                .thenComparingInt(edge -> edge.directive().start()));
        final List<AuditedInclude> rows = new ArrayList<>(edges.size());
        for (final IncludeEdgeInfo edge : edges) {
            poll(context.cancellation(), rows.size());
            final XiniDocument includer = graph.find(edge.includer());
            if (includer == null) {
                continue;
            }
            final int offset = directiveStart(includer.syntax().root(), edge.directive().start());
            final LineColumn position = position(includer, offset);
            final IncludeEdgeInfo.Failure failure = edge.failure();
            final AuditedInclude.Outcome outcome = outcome(edge.outcome(), failure);
            rows.add(new AuditedInclude(edge.includer(), offset, position.line() + 1, position.column() + 1,
                    edge.written(), edge.request(), edge.isOptional(), outcome, edge.target(),
                    outcome == AuditedInclude.Outcome.FAILED ? failure : null));
        }
        for (final XiniDocument document : graph.documents()) {
            final XiniFileImage image = document.image();
            if (image != null) {
                rows.addAll(RefusedIncludes.of(document, context.get(XiniModelQueries.ACTIVE_ITEMS,
                        new FileKey(key, image.resource())), context.cancellation()));
            }
        }
        rows.sort(Comparator.comparingInt((AuditedInclude row) -> graph.rank(row.includer()))
                .thenComparingInt(AuditedInclude::offset));
        return rows;
    }

    /**
     * Finds the start of the include directive that contains the request at an offset.
     *
     * <p>The edge records the span of the request, the string after {@code #include}; a row points at the directive
     * itself. The descent picks the child that contains the offset by binary search, since the children of a node are
     * ordered by position and the root of a large file has many.
     *
     * @param root the root of the includer's tree
     * @param offset the start of the request
     * @return the start of the directive, or {@code offset} when no directive contains it
     */
    private static int directiveStart(@NotNull final SyntaxNode root, final int offset) {
        SyntaxNode node = root;
        while (true) {
            if (XiniKind.of(node.kind()) == XiniKind.INCLUDE_DIRECTIVE) {
                return node.range().start();
            }
            int low = 0;
            int high = node.elementCount() - 1;
            SyntaxNode next = null;
            while (low <= high) {
                final int middle = (low + high) >>> 1;
                final SyntaxElement element = node.element(middle);
                if (element.range().end() <= offset) {
                    low = middle + 1;
                } else if (element.range().start() > offset) {
                    high = middle - 1;
                } else {
                    next = element instanceof final SyntaxNode child ? child : null;
                    break;
                }
            }
            if (next == null) {
                return offset;
            }
            node = next;
        }
    }

    /**
     * Maps the outcome of an include edge to the outcome of its row.
     *
     * @param outcome the outcome of the edge
     * @param failure the failure of a failed edge
     * @return the outcome of the row
     */
    @NotNull
    private static AuditedInclude.Outcome outcome(@NotNull final IncludeEdgeInfo.Outcome outcome,
                                                  @Nullable final IncludeEdgeInfo.Failure failure) {
        return switch (outcome) {
            case ENTERED -> AuditedInclude.Outcome.ENTERED;
            case CACHED -> AuditedInclude.Outcome.SHARED;
            case SKIPPED -> AuditedInclude.Outcome.MISSING_OPTIONAL;
            case FAILED -> failure == null ? AuditedInclude.Outcome.FAILED : switch (failure) {
                case NOT_FOUND -> AuditedInclude.Outcome.MISSING;
                case DENIED -> AuditedInclude.Outcome.DENIED;
                case CYCLE -> AuditedInclude.Outcome.CYCLE;
                case INVALID_REQUEST, RESERVED_SCHEME, UNREADABLE, MALFORMED, FILE_TOO_LARGE, TOO_DEEP, TOO_MANY_FILES,
                     TOTAL_TOO_LARGE, LIBRARY_DAMAGED, UNKNOWN_LIBRARY_MODULE, MALFORMED_LIBRARY_REQUEST,
                     UNKNOWN_PREFIX, AMBIGUOUS ->
                        AuditedInclude.Outcome.FAILED;
            };
        };
    }

    /**
     * Lists the secret paths of one file.
     *
     * @param keys what the file defines
     * @return the distinct paths, sorted
     */
    @NotNull
    private static List<XiniPath> secrets(@NotNull final KeyTable.FileKeys keys) {
        final Set<XiniPath> paths = new TreeSet<>();
        for (final KeyTable.Item item : keys.items()) {
            if (item.secret()) {
                paths.add(item.path());
            }
        }
        return List.copyOf(paths);
    }

    /**
     * Converts an offset of a document into a zero-based line and code-point column.
     *
     * @param document the document
     * @param offset UTF-16 offset
     * @return the position
     */
    @NotNull
    static LineColumn position(@NotNull final XiniDocument document, final int offset) {
        return document.unit().text().lines().lineColumn(offset, ColumnUnit.CODE_POINT);
    }

    /**
     * Looks at the cancellation token every few rows.
     *
     * @param cancellation the token
     * @param count rows handled so far
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    static void poll(@NotNull final Cancellation cancellation, final int count) {
        if (count % POLL_INTERVAL == 0) {
            cancellation.checkCancelled();
        }
    }
}
