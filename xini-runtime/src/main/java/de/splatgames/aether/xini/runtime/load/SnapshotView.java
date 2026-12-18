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

package de.splatgames.aether.xini.runtime.load;

import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.entry.KeyProvenance;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.DeclarationChain;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.eval.ConfigurationView;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.type.KeyFacts;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Describes one resolved snapshot to the memo cells.
 *
 * <p>The entries are built once, when the view is created: the winner of every key and, for a key that several files
 * define, each file's last definition, which a read through {@code m::} sees. A data value is described from the
 * snapshot alone; a value that is a script asks {@code KEY_FACTS} of its definition for its form, whether it runs and
 * whether it is secret. The {@code local} keys of each file are described for that file alone: only a read that names
 * the defining file finds one, and no local key is a winner, a listed key or a writable key. A key is secret when its
 * chain of definitions is or when any definition is, so the view masks at least as much as the checker.
 *
 * <p>Immutable once built, and therefore safe for the concurrent reads of several runs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SnapshotView implements ConfigurationView {

    /**
     * Winning entries by path.
     */
    @NotNull
    private final Map<XiniPath, Entry> winners;

    /**
     * Entries by path and defining file, for every file that defines the path.
     */
    @NotNull
    private final Map<XiniPath, Map<ResourceId, Entry>> definitions;

    /**
     * Names of the keys of each section, in file order, without function keys.
     */
    @NotNull
    private final Map<XiniPath, List<String>> keys;

    /**
     * The snapshot, for its sections.
     */
    @NotNull
    private final XiniResolvedSnapshot snapshot;

    /**
     * Paths of the keys declared {@code volatile}, which accept a write whatever their file.
     */
    @NotNull
    private final Set<XiniPath> volatileKeys;

    /**
     * Whether the host can write a file.
     */
    @NotNull
    private final Predicate<ResourceId> writableFile;

    /**
     * Creates a view from the entries built by {@link #of}.
     *
     * @param winners winning entries
     * @param definitions entries by path and file
     * @param keys key names by section
     * @param snapshot the snapshot
     * @param volatileKeys paths of the volatile keys
     * @param writableFile whether the host can write a file
     */
    private SnapshotView(@NotNull final Map<XiniPath, Entry> winners,
                         @NotNull final Map<XiniPath, Map<ResourceId, Entry>> definitions,
                         @NotNull final Map<XiniPath, List<String>> keys,
                         @NotNull final XiniResolvedSnapshot snapshot, @NotNull final Set<XiniPath> volatileKeys,
                         @NotNull final Predicate<ResourceId> writableFile) {
        this.winners = winners;
        this.definitions = definitions;
        this.keys = keys;
        this.snapshot = snapshot;
        this.volatileKeys = volatileKeys;
        this.writableFile = writableFile;
    }

    /**
     * Describes a snapshot.
     *
     * @param queries evaluator of the load, called outside every provider
     * @param load the load
     * @param snapshot its resolved snapshot
     * @param writableFile whether the host can write a file; asked for each write, never while the view is built
     * @return the view
     * @throws NullPointerException if {@code writableFile} is {@code null}
     */
    @NotNull
    static SnapshotView of(@NotNull final QueryEvaluator queries, @NotNull final LoadKey load,
                           @NotNull final XiniResolvedSnapshot snapshot,
                           @NotNull final Predicate<ResourceId> writableFile) {
        Objects.requireNonNull(writableFile, "writableFile");
        final Set<XiniPath> volatileKeys = new HashSet<>();
        final Map<XiniPath, Entry> winners = new HashMap<>();
        final Map<XiniPath, Map<ResourceId, Entry>> definitions = new HashMap<>();
        final Map<XiniPath, List<String>> keys = new HashMap<>();
        for (final ResolvedEntry resolved : snapshot.entries()) {
            final XiniPath path = resolved.path();
            if (resolved.modifiers().contains(XiniModifier.VOLATILE)) {
                volatileKeys.add(path);
            }
            final Map<ResourceId, Entry> perFile = new HashMap<>();
            Entry winner = null;
            for (final KeyProvenance provenance : resolved.provenance()) {
                final ResourceId file = snapshot.resource(provenance.origin().file());
                final Entry entry = entry(queries, load, resolved, file, provenance.value());
                perFile.put(file, entry);
                if (provenance.isWinner()) {
                    winner = entry;
                }
            }
            if (winner == null) {
                final ResourceId file = snapshot.resource(resolved.winner().origin().file());
                winner = entry(queries, load, resolved, file, resolved.value());
            }
            winners.put(path, winner);
            definitions.put(path, perFile);
            final XiniPath section = path.parent();
            if (section != null && winner.form() != KeyFacts.Form.FUNCTION
                    && winner.form() != KeyFacts.Form.MUT_FUNCTION) {
                keys.computeIfAbsent(section, _ -> new ArrayList<>()).add(path.last());
            }
        }
        addLocals(queries, load, snapshot, definitions);
        final Map<XiniPath, Map<ResourceId, Entry>> frozenDefinitions = new HashMap<>();
        definitions.forEach((path, perFile) -> frozenDefinitions.put(path, Map.copyOf(perFile)));
        final Map<XiniPath, List<String>> frozen = new HashMap<>();
        keys.forEach((section, names) -> frozen.put(section, List.copyOf(names)));
        return new SnapshotView(Map.copyOf(winners), Map.copyOf(frozenDefinitions), Map.copyOf(frozen), snapshot,
                Set.copyOf(volatileKeys), writableFile);
    }

    /**
     * Adds the {@code local} keys of every file to the definitions of that file.
     *
     * <p>A local key is a helper of its own file: it is never a winner, never listed in a section and never accepts a
     * write, and only a read that names its defining file finds one. Its value is the one the declaration chain
     * conforms to the type its own file declares, so a local is typed exactly like a public key. A public definition of
     * the same path in the same file is kept.
     *
     * @param queries evaluator of the load
     * @param load the load
     * @param snapshot the resolved snapshot
     * @param definitions entries by path and file, extended in place
     */
    private static void addLocals(@NotNull final QueryEvaluator queries, @NotNull final LoadKey load,
                                  @NotNull final XiniResolvedSnapshot snapshot,
                                  @NotNull final Map<XiniPath, Map<ResourceId, Entry>> definitions) {
        final Set<XiniPath> seen = new HashSet<>();
        for (final XiniFile xini : snapshot.files()) {
            final FileEntries entries = queries.get(XiniModelQueries.FILE_ENTRIES,
                    new FileKey(load, snapshot.resource(xini)));
            for (final XiniPath path : localPaths(entries)) {
                if (!seen.add(path)) {
                    continue;
                }
                final DeclarationChain chain = queries.get(XiniModelQueries.DECLARATION_CHAIN, new KeyRef(load, path));
                final Map<ResourceId, Declaration> lastPerFile = new HashMap<>();
                for (final Declaration declaration : chain.locals()) {
                    // the last definition of a file wins, as for a public key
                    lastPerFile.put(declaration.resource(), declaration);
                }
                lastPerFile.forEach((file, declaration) -> definitions.computeIfAbsent(path, _ -> new HashMap<>())
                        .computeIfAbsent(file, _ -> entry(queries, load, path, declaration.isSecret(), file,
                                declaration.value())));
            }
        }
    }

    /**
     * Lists the paths with a {@code local} definition in a file, including a literal that the typing withheld.
     *
     * @param entries the declarations of the file
     * @return the paths
     */
    @NotNull
    private static List<XiniPath> localPaths(@NotNull final FileEntries entries) {
        final List<XiniPath> found = new ArrayList<>();
        for (final XiniPath path : entries.paths()) {
            if (anyLocal(entries.find(path))) {
                found.add(path);
            }
        }
        for (final XiniPath path : entries.withheldPaths()) {
            if (anyLocal(entries.findWithheld(path))) {
                found.add(path);
            }
        }
        return found;
    }

    /**
     * Reports whether one of the declarations is {@code local}.
     *
     * @param declarations the declarations
     * @return {@code true} if one carries the modifier
     */
    private static boolean anyLocal(@NotNull final List<Declaration> declarations) {
        for (final Declaration declaration : declarations) {
            if (declaration.effectiveModifiers().contains(XiniModifier.LOCAL)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Describes one file's definition of a key.
     *
     * @param queries evaluator of the load
     * @param load the load
     * @param resolved the resolved key
     * @param file the defining file
     * @param raw the value as the file defines it
     * @return the entry
     */
    @NotNull
    private static Entry entry(@NotNull final QueryEvaluator queries, @NotNull final LoadKey load,
                               @NotNull final ResolvedEntry resolved, @NotNull final ResourceId file,
                               @Nullable final XiniValue raw) {
        return entry(queries, load, resolved.path(), resolved.isSecret(), file, raw);
    }

    /**
     * Describes one file's definition of a key.
     *
     * @param queries evaluator of the load
     * @param load the load
     * @param path the path of the key
     * @param secret whether the key is secret by its modifiers or its chain
     * @param file the defining file
     * @param raw the value as the file defines it
     * @return the entry
     */
    @NotNull
    private static Entry entry(@NotNull final QueryEvaluator queries, @NotNull final LoadKey load,
                               @NotNull final XiniPath path, final boolean secret, @NotNull final ResourceId file,
                               @Nullable final XiniValue raw) {
        final XiniValue value = SecretPayloads.unmask(raw);
        final boolean masked = secret || raw instanceof XiniValue.Secret;
        if (!(value instanceof XiniValue.Script)) {
            return new Entry(path, file, KeyFacts.Form.DATA, masked, true, value);
        }
        final KeyFacts facts = queries.get(XiniScriptQueries.KEY_FACTS,
                new KeyDefinition(new FileKey(load, file), path));
        return new Entry(path, file, facts.form(), masked || facts.secret(), facts.runs(), null);
    }

    /**
     * Returns the winning definition of a key.
     *
     * @param path absolute path
     * @return its entry, or {@code null} if no key has this path
     */
    @Nullable
    @Override
    public Entry entry(@NotNull final XiniPath path) {
        return this.winners.get(path);
    }

    /**
     * Returns one file's definition of a key.
     *
     * @param path absolute path
     * @param definingFile file whose definition is asked for
     * @return its entry, or {@code null} if the file defines no key with this path
     */
    @Nullable
    @Override
    public Entry entry(@NotNull final XiniPath path, @NotNull final ResourceId definingFile) {
        final Map<ResourceId, Entry> perFile = this.definitions.get(path);
        return perFile == null ? null : perFile.get(definingFile);
    }

    /**
     * Returns the names of the keys of a section.
     *
     * @param section absolute path of a section
     * @return last segments in file order, without function keys
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<String> keys(@NotNull final XiniPath section) {
        return this.keys.getOrDefault(section, List.of());
    }

    /**
     * Returns the names of the sections directly below a section.
     *
     * @param section absolute path of a section
     * @return last segments in file order
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<String> sections(@NotNull final XiniPath section) {
        final List<XiniPath> children = this.snapshot.childSections(section);
        final List<String> names = new ArrayList<>(children.size());
        for (final XiniPath child : children) {
            names.add(child.last());
        }
        return List.copyOf(names);
    }

    /**
     * Reports whether a key is volatile or its winning definition lies in a file the host can write.
     *
     * @param key absolute key
     * @return {@code true} if a write of the key may be committed
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @Override
    public boolean acceptsWrite(@NotNull final XiniPath key) {
        final Entry winner = this.winners.get(Objects.requireNonNull(key, "key"));
        return winner != null && (this.volatileKeys.contains(key) || this.writableFile.test(winner.file()));
    }

    /**
     * Reports whether a path names a section.
     *
     * @param path absolute path
     * @return {@code true} if the snapshot has a section with this path
     */
    @Override
    public boolean isSection(@NotNull final XiniPath path) {
        return this.snapshot.hasSection(path);
    }

    /**
     * Describes the view without any value.
     *
     * @return the number of keys
     */
    @NotNull
    @Override
    public String toString() {
        return "SnapshotView[keys=" + this.winners.size() + ']';
    }
}
