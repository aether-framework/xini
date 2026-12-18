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

package de.splatgames.aether.xini.script.internal.key;

import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.ItemRef;
import de.splatgames.aether.xini.script.ScriptForms;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.internal.item.OverrideKinds;
import de.splatgames.aether.xini.script.internal.item.SectionItems;
import de.splatgames.aether.xini.script.internal.syntax.ScriptNodes;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.name.ReadSet;
import de.splatgames.aether.xini.script.name.ReadSite;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Builds {@link XiniScriptQueries#SCRIPT_FORMS} from the key table and the script mode of each file.
 *
 * <p>The key table already knows the shape of every script in every file, whatever the file's mode, so listing forms
 * parses no script. Sources come from the model's document: a computed value keeps its text in its value, a function
 * or check is cut from the file text between its keyword and the end of its body. Readers are collected only for the
 * files that run scripts, because only there are script bodies resolved; a file that denies or keeps scripts has no
 * reader by definition.
 *
 * <h2>Thread safety</h2>
 * Instances are confined to one provider call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ScriptFormsBuilder {

    /**
     * Active query context.
     */
    @NotNull private final QueryContext context;
    /**
     * The load.
     */
    @NotNull private final LoadKey load;
    /**
     * Shapes of the keys of every file.
     */
    @NotNull private final KeyTable table;
    /**
     * The definitions that the override rules refused.
     */
    @NotNull private final OverrideKinds.Refusals refusals;
    /**
     * Files whose scripts run.
     */
    @NotNull private final Set<ResourceId> running;
    /**
     * Forms by rank, path and local flag, for the winners.
     */
    @NotNull private final Map<Slot, ScriptForms.Form> slots = new HashMap<>();
    /**
     * Forms in include order, then file order.
     */
    @NotNull private final List<ScriptForms.Form> forms = new ArrayList<>();
    /**
     * Readers of each path in the order they are found.
     */
    @NotNull private final Map<XiniPath, List<ScriptForms.Reader>> readers = new LinkedHashMap<>();

    /**
     * Stores the surroundings.
     *
     * @param context active query context
     * @param load the load
     */
    private ScriptFormsBuilder(@NotNull final QueryContext context, @NotNull final LoadKey load) {
        this.context = context;
        this.load = load;
        this.table = context.get(KeyQueries.KEY_TABLE, load);
        this.refusals = context.get(KeyQueries.OVERRIDE_KINDS, load);
        this.running = new HashSet<>(context.get(XiniScriptQueries.SCOPES, load).analysedFiles());
    }

    /**
     * Lists the forms, winners and static readers of a load.
     *
     * @param context active query context
     * @param load the load
     * @return the forms of the load
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ScriptForms build(@NotNull final QueryContext context, @NotNull final LoadKey load) {
        final ScriptFormsBuilder builder = new ScriptFormsBuilder(Objects.requireNonNull(context, "context"),
                Objects.requireNonNull(load, "load"));
        builder.forms();
        final Map<XiniPath, ScriptForms.Form> winners = builder.winners();
        builder.formReaders();
        builder.itemReaders();
        return ScriptForms.create(builder.forms, winners, builder.readers);
    }

    /**
     * Adds a form for every script item of every file, in the order of the text of each file.
     */
    private void forms() {
        final List<KeyTable.FileKeys> files = this.table.files();
        for (int rank = 0; rank < files.size(); rank++) {
            final KeyTable.FileKeys file = files.get(rank);
            final FileKey key = new FileKey(this.load, file.file());
            final boolean runs = this.running.contains(file.file());
            final boolean keepsText = this.context.get(XiniModelQueries.SCRIPT_MODE, key).retainsScriptText();
            final List<Located> located = new ArrayList<>();
            for (final KeyTable.Item item : file.items()) {
                this.context.checkCancelled();
                final ScriptForms.Kind kind = kind(item.kind());
                if (kind != null) {
                    located.add(this.locate(key, item, kind, runs, keepsText));
                }
            }
            located.sort(Comparator.comparingInt(Located::offset));
            for (final Located entry : located) {
                this.forms.add(entry.form());
                this.slots.put(new Slot(rank, entry.form().definition().path(), entry.local()), entry.form());
            }
        }
    }

    /**
     * Maps each path whose load-wide definition is a script to its form.
     *
     * @return the winners
     */
    @NotNull
    private Map<XiniPath, ScriptForms.Form> winners() {
        final Map<XiniPath, ScriptForms.Form> result = new HashMap<>();
        for (final ScriptForms.Form form : this.forms) {
            this.context.checkCancelled();
            final XiniPath path = form.definition().path();
            if (result.containsKey(path)) {
                continue;
            }
            final KeyTable.Placed placed = this.table.standing(path, this.refusals);
            if (placed != null) {
                final ScriptForms.Form winner = this.slots.get(new Slot(placed.rank(), path, false));
                if (winner != null) {
                    result.put(path, winner);
                }
            }
        }
        return result;
    }

    /**
     * Adds the paths that every running form names.
     */
    private void formReaders() {
        for (final ScriptForms.Form form : this.forms) {
            if (form.runs()) {
                this.addReads(this.context.get(XiniScriptQueries.KEY_READS, form.definition()),
                        new ScriptForms.Reader(form.definition(), null));
            }
        }
    }

    /**
     * Adds the paths that the functions, methods and constants of running files name.
     */
    private void itemReaders() {
        for (final ResourceId file : this.context.get(XiniScriptQueries.SCOPES, this.load).analysedFiles()) {
            final FileKey key = new FileKey(this.load, file);
            final ScriptItems found = this.context.get(XiniScriptQueries.SCRIPT_ITEMS, key);
            for (final ScriptItems.Declaration declaration : found.declarations()) {
                this.context.checkCancelled();
                final ItemKind kind = declaration.symbol().kind();
                if (declaration.isAccepted() && (kind == ItemKind.FN || kind == ItemKind.CONST)) {
                    this.addItem(new ItemRef(key, declaration.symbol().name().text()));
                }
            }
            for (final ScriptItems.ImplBlock block : found.impls()) {
                final String owner = block.typeName().text();
                final ScriptItems.Declaration type = found.find(owner, XiniNamespace.TYPE);
                if (type == null || (type.symbol().kind() != ItemKind.STRUCT
                        && type.symbol().kind() != ItemKind.ENUM)) {
                    continue;
                }
                for (final ScriptItems.Method method : block.methods()) {
                    this.context.checkCancelled();
                    this.addItem(new ItemRef(key, owner, method.name().text()));
                }
            }
        }
    }

    /**
     * Adds the paths that one item names.
     *
     * @param item the item
     */
    private void addItem(@NotNull final ItemRef item) {
        this.addReads(this.context.get(XiniScriptQueries.ITEM_READS, item), new ScriptForms.Reader(null, item));
    }

    /**
     * Records a reader for every key that a read set names.
     *
     * @param reads the resolved paths of one body
     * @param reader the body that reads them
     */
    private void addReads(@NotNull final ReadSet reads, @NotNull final ScriptForms.Reader reader) {
        for (final ReadSite site : reads.sites()) {
            this.context.checkCancelled();
            if (site.target() instanceof final ConfigurationTarget.Key target) {
                final List<ScriptForms.Reader> list = this.readers.computeIfAbsent(target.path(),
                        _ -> new ArrayList<>());
                if (!list.contains(reader)) {
                    list.add(reader);
                }
            }
        }
    }

    /**
     * Finds where one script item is written and builds its form.
     *
     * @param file the file that defines it
     * @param item the item of the key table
     * @param kind the form kind of the item
     * @param runs whether the file runs scripts
     * @param keepsText whether the file keeps script text
     * @return the form with its offset in the file
     */
    @NotNull
    private Located locate(@NotNull final FileKey file, @NotNull final KeyTable.Item item,
                           @NotNull final ScriptForms.Kind kind, final boolean runs, final boolean keepsText) {
        final KeyDefinition definition = new KeyDefinition(file, item.path());
        if (kind == ScriptForms.Kind.COMPUTED) {
            final FileEntries entries = this.context.get(XiniModelQueries.FILE_ENTRIES, file);
            ScriptText found = null;
            int start = -1;
            final List<Declaration> candidates = new ArrayList<>(entries.find(item.path()));
            candidates.addAll(entries.findWithheld(item.path()));
            for (final Declaration declaration : candidates) {
                if (declaration.value() instanceof final XiniValue.Script script
                        && declaration.effectiveModifiers().contains(XiniModifier.LOCAL) == item.local()
                        && declaration.span().start() >= start) {
                    found = script.script();
                    start = declaration.span().start();
                }
            }
            return new Located(new ScriptForms.Form(definition, kind, runs, keepsText ? found : null), start,
                    item.local());
        }
        SectionItems.Item written = null;
        for (final SectionItems.Item candidate : this.context.get(KeyQueries.SECTION_ITEMS, file).items()) {
            if (candidate.active() && candidate.local() == item.local() && candidate.path().equals(item.path())
                    && (written == null || candidate.start() >= written.start())) {
                written = candidate;
            }
        }
        final ScriptText text = written == null || !keepsText ? null : this.itemText(file, written.start());
        return new Located(new ScriptForms.Form(definition, kind, runs, text),
                written == null ? -1 : written.start(), item.local());
    }

    /**
     * Cuts the source of a function or check from the file text.
     *
     * @param file the file that defines it
     * @param offset start offset of the item node
     * @return the text from the keyword to the end of the body, or {@code null} without an item node
     */
    @Nullable
    private ScriptText itemText(@NotNull final FileKey file, final int offset) {
        final XiniDocument document = this.context.get(XiniModelQueries.DOCUMENT, file);
        SyntaxNode node = document.syntax().root();
        while (node != null) {
            final XiniKind kind = XiniKind.of(node.kind());
            if (kind == XiniKind.FN_ITEM || kind == XiniKind.CHECK_ITEM) {
                break;
            }
            node = ScriptNodes.childAt(node, offset);
        }
        if (node == null) {
            return null;
        }
        int start = node.range().start();
        for (int index = 0; index < node.elementCount(); index++) {
            final SyntaxElement element = node.element(index);
            if (element instanceof final SyntaxToken token && isKeyword(XiniKind.of(token.kind()))) {
                start = token.range().start();
                break;
            }
        }
        final SyntaxNode body = node.child(XiniKind.SCRIPT_BODY.kind());
        final int end = body == null ? node.range().end() : body.range().end();
        final LineMap lines = document.unit().text().lines();
        final String name = document.unit().name();
        return ScriptText.of(document.text().substring(start, Math.max(start, end)),
                name.isEmpty() ? file.resource().canonical() : name, lines.lineOf(start) + 1,
                lines.column(start, ColumnUnit.CODE_POINT) + 1);
    }

    /**
     * Reports whether a token opens the text of a function or check.
     *
     * @param kind kind of a direct token of the item
     * @return whether it is {@code mut}, {@code fn} or {@code check}
     */
    private static boolean isKeyword(@NotNull final XiniKind kind) {
        return kind == XiniKind.KW_MUT || kind == XiniKind.KW_FN || kind == XiniKind.KW_CHECK;
    }

    /**
     * Maps a key-table shape to a form kind.
     *
     * @param kind the shape
     * @return the form kind, or {@code null} for data
     */
    @Nullable
    private static ScriptForms.Kind kind(@NotNull final KeyTable.Kind kind) {
        return switch (kind) {
            case DATA -> null;
            case COMPUTED -> ScriptForms.Kind.COMPUTED;
            case FUNCTION -> ScriptForms.Kind.FUNCTION;
            case MUT_FUNCTION -> ScriptForms.Kind.MUT_FUNCTION;
            case CHECK -> ScriptForms.Kind.CHECK;
        };
    }

    /**
     * Identifies one definition in the key table.
     *
     * @param rank rank of the file
     * @param path absolute path
     * @param local whether the definition is {@code local}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Slot(int rank, @NotNull XiniPath path, boolean local) {
    }

    /**
     * Pairs a form with the offset of its text, so that the forms of a file follow its text.
     *
     * @param form the form
     * @param offset start offset of its declaration or item, {@code -1} when not found
     * @param local whether the definition is {@code local}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Located(@NotNull ScriptForms.Form form, int offset, boolean local) {
    }
}
