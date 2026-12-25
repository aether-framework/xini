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

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.KeyChoice;
import de.splatgames.aether.xini.script.KeyPlace;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.name.ReadSite;
import de.splatgames.aether.xini.script.type.WriteFacts;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Lists what a script can name behind a section.
 *
 * <p>The names come from the same lookup that resolves a path, so a listed name is one that resolves. A key is left out
 * where the use of it is an error: a check, a key whose script does not run, a value that leads back to the one that
 * asks, and at an assignment everything that no script of the file may write.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class KeyChoices {
    /**
     * Most computed values followed to find those that lead back to the asking one.
     */
    private static final int MAX_FOLLOWED = 10_000;

    /**
     * Prevents construction of the listing.
     */
    private KeyChoices() {
        throw new AssertionError("no instances");
    }

    /**
     * Lists the names behind a section.
     *
     * @param context active query context
     * @param place the place in the script
     * @return the names in the order of the key table
     */
    @NotNull
    public static @Unmodifiable List<KeyChoice> list(@NotNull final QueryContext context,
                                                     @NotNull final KeyPlace place) {
        final LoadKey load = place.file().load();
        final Budget budget = KeyChecks.budget(context);
        final KeyTable table = context.get(KeyQueries.KEY_TABLE, load);
        final List<String> base = place.section().segments();
        if (base.size() == XiniPath.MAX_LENGTH) {
            return List.of();
        }
        final List<KeyTable.Seen> names = table.find(place.file().resource(), place.module(), base, base.size())
                .next().all(budget);
        final KeyFactsBuilder.Winners winners = new KeyFactsBuilder.Winners(context, load);
        final Set<KeyDefinition> harmless = new HashSet<>();
        final List<KeyChoice> result = new ArrayList<>(names.size());
        for (final KeyTable.Seen seen : names) {
            budget.step();
            ConfigurationTarget.Key key = null;
            if (seen.key()) {
                final List<String> segments = new ArrayList<>(base);
                segments.add(seen.name());
                final XiniPath path = XiniPath.of(segments.toArray(String[]::new));
                final ResourceId module = place.module();
                key = new ConfigurationTarget.Key(path, seen.local() ? place.file().resource()
                        : module == null ? null : table.definer(place.file().resource(), module, path));
                final KeyDefinition definition = winners.definitionOf(key);
                final KeyTable.Placed placed = table.definition(definition.path(), definition.file().resource());
                if (placed == null || !(place.use() == KeyPlace.Use.WRITE
                        ? isWritable(context, place, key, placed.item(), definition)
                        : isReadable(context, place, placed.item(), definition, winners, harmless, budget))) {
                    // the path names the key, so a section of the same name cannot be reached either
                    continue;
                }
            }
            result.add(new KeyChoice(seen.name(), key, seen.section()));
        }
        return List.copyOf(result);
    }

    /**
     * Reports whether a script may assign a key.
     *
     * @param context active query context
     * @param place the place in the script
     * @param key the key as the path selects it
     * @param item what the winning file defines
     * @param definition the winning definition
     * @return {@code true} for a written value that nothing protects from the file
     */
    private static boolean isWritable(@NotNull final QueryContext context, @NotNull final KeyPlace place,
                                      @NotNull final ConfigurationTarget.Key key, @NotNull final KeyTable.Item item,
                                      @NotNull final KeyDefinition definition) {
        if (item.kind() != KeyTable.Kind.DATA || key.definingFile() != null || item.readOnly()) {
            return false;
        }
        final WriteFacts marks = context.get(KeyQueries.WRITE_FACTS, definition);
        return !marks.readOnly() && !marks.isFinalFor(place.file().resource());
    }

    /**
     * Reports whether a script can read or call a key.
     *
     * @param context active query context
     * @param place the place in the script
     * @param item what the winning file defines
     * @param definition the winning definition
     * @param winners the winning definitions found so far
     * @param harmless definitions known not to lead back
     * @param budget budget stepped for every followed definition
     * @return {@code false} for a check, for a script that does not run and for a value that leads back
     */
    private static boolean isReadable(@NotNull final QueryContext context, @NotNull final KeyPlace place,
                                      @NotNull final KeyTable.Item item, @NotNull final KeyDefinition definition,
                                      @NotNull final KeyFactsBuilder.Winners winners,
                                      @NotNull final Set<KeyDefinition> harmless, @NotNull final Budget budget) {
        return switch (item.kind()) {
            case DATA -> true;
            case CHECK -> false;
            case COMPUTED, FUNCTION, MUT_FUNCTION ->
                    context.get(XiniModelQueries.SCRIPT_MODE, definition.file()).runsScripts()
                            && !leadsBack(context, place.own(), definition, winners, harmless, budget);
        };
    }

    /**
     * Follows the keys that a script reads until one of them is the asking value.
     *
     * @param context active query context
     * @param own path of the asking value, or {@code null}
     * @param first the script
     * @param winners the winning definitions found so far
     * @param harmless definitions known not to lead back, extended by this call
     * @param budget budget stepped for every followed definition
     * @return {@code true} if the value would need itself
     */
    private static boolean leadsBack(@NotNull final QueryContext context, @Nullable final XiniPath own,
                                     @NotNull final KeyDefinition first,
                                     @NotNull final KeyFactsBuilder.Winners winners,
                                     @NotNull final Set<KeyDefinition> harmless, @NotNull final Budget budget) {
        if (own == null) {
            return false;
        }
        final KeyTable table = context.get(KeyQueries.KEY_TABLE, first.file().load());
        final Set<KeyDefinition> followed = new HashSet<>();
        final Deque<KeyDefinition> open = new ArrayDeque<>();
        open.push(first);
        while (!open.isEmpty() && followed.size() < MAX_FOLLOWED) {
            budget.step();
            final KeyDefinition next = open.pop();
            if (next.path().equals(own)) {
                return true;
            }
            final KeyTable.Placed placed = table.definition(next.path(), next.file().resource());
            if (placed == null || placed.item().kind() == KeyTable.Kind.DATA || harmless.contains(next)
                    || !followed.add(next)) {
                continue;
            }
            for (final ReadSite site : context.get(XiniScriptQueries.KEY_READS, next).sites()) {
                if (site.target() instanceof final ConfigurationTarget.Key read) {
                    open.push(winners.definitionOf(read));
                }
            }
        }
        harmless.addAll(followed);
        return false;
    }
}
