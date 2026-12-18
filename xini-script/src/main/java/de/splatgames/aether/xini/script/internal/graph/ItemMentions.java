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

package de.splatgames.aether.xini.script.internal.graph;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.entry.ScriptReference;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.script.CheckedScript;
import de.splatgames.aether.xini.script.check.CheckedBody;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ReadSite;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.KeyFacts;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiPredicate;

/**
 * Entry of the walk for the public {@code ScriptMentions}: everything a checked script takes from files.
 *
 * <p>Three sources are merged: the names that the checker recorded where it resolved them, the declarations that the
 * checked tree names without a name of their own (the owner of a method, the type of a built structure), and the keys
 * the script reads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ItemMentions {

    /**
     * Prevents construction of the stateless namespace.
     */
    private ItemMentions() {
        throw new AssertionError("no instances");
    }

    /**
     * Lists what a checked script takes from files.
     *
     * @param script the checked script
     * @param cancellation the cancellation token polled during the walk
     * @param winner tells whether a file holds the definition of a key that the configuration uses
     * @return the references in the order of their first mention in the source, each once
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static List<ScriptReference> of(@NotNull final CheckedScript script,
                                           @NotNull final Cancellation cancellation,
                                           @NotNull final BiPredicate<XiniPath, ResourceId> winner) {
        final Budget budget = Budget.builder().cancellation(cancellation).build();
        final HirMentions.Walk walk = HirMentions.walk(script.body().body(), budget);
        final List<Located> located = new ArrayList<>();
        for (final CheckedBody.Reference reference : script.body().references()) {
            located.add(new Located(reference.reference(), reference.span()));
        }
        for (final HirMentions.Mention mention : walk.mentions()) {
            item(mention, located);
        }
        for (final HirMentions.Mention mention : walk.types()) {
            item(mention, located);
        }
        for (final HirMentions.QuantityUse use : walk.quantities()) {
            located.add(new Located(new ScriptReference.Quantity(use.type()), use.span()));
        }
        for (final var host : walk.hosts()) {
            located.add(new Located(new ScriptReference.Unsupported("host function `" + host.function().name().text()
                    + "`, which a file declares with an `extern fn`"), host.span()));
        }
        for (final var capability : walk.capabilities()) {
            located.add(new Located(new ScriptReference.Unsupported("capability call `"
                    + capability.function().module() + "::" + capability.function().functionName()
                    + "`, which a file declares with `extern`"), capability.span()));
        }
        for (final var write : walk.writes()) {
            located.add(new Located(new ScriptReference.Unsupported("write to a key"), write.span()));
        }
        for (final Span lookup : walk.lookups()) {
            located.add(new Located(new ScriptReference.Unsupported("read of a key by a name that is computed"),
                    lookup));
        }
        for (final ReadSite site : script.reads().sites()) {
            located.add(new Located(read(site, script, winner), site.span()));
        }
        located.sort(Comparator.comparingInt((Located entry) -> entry.span().range().start())
                .thenComparing(entry -> entry.reference().describe()));
        final Set<ScriptReference> seen = new LinkedHashSet<>();
        final List<ScriptReference> result = new ArrayList<>();
        for (final Located entry : located) {
            if (seen.add(entry.reference())) {
                result.add(entry.reference());
            }
        }
        return result;
    }

    /**
     * Adds the declaration that a mention names.
     *
     * @param mention the mention
     * @param into the collected references
     */
    private static void item(@NotNull final HirMentions.Mention mention, @NotNull final List<Located> into) {
        final XiniSymbol.Item item = mention.item();
        if (item.kind() == ItemKind.QUANTITY) {
            return;
        }
        into.add(new Located(new ScriptReference.Item(item.kind().phrase() + " `" + item.name().text() + "`"),
                mention.span()));
    }

    /**
     * Turns one read of the script into a reference.
     *
     * @param site the read
     * @param script the checked script that holds the facts of the key
     * @param winner tells whether a file holds the definition of a key that the configuration uses
     * @return a key, or the reason that the read cannot be carried
     */
    @NotNull
    private static ScriptReference read(@NotNull final ReadSite site, @NotNull final CheckedScript script,
                                        @NotNull final BiPredicate<XiniPath, ResourceId> winner) {
        if (!(site.target() instanceof final ConfigurationTarget.Key key)) {
            return new ScriptReference.Unsupported("read of a section");
        }
        if (key.definingFile() != null) {
            return new ScriptReference.Unsupported("key `" + key.path() + "` that is read in one file only (a `local` "
                    + "key, or a read that names a module)");
        }
        final KeyFacts facts = script.facts().get(key);
        if (facts == null || !winner.test(key.path(), facts.file())) {
            return new ScriptReference.Unsupported("key `" + key.path() + "`, whose definition the export does not "
                    + "write");
        }
        return new ScriptReference.Key(key.path());
    }

    /**
     * A reference with the place where the script names it.
     *
     * @param reference the reference
     * @param span the place
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Located(@NotNull ScriptReference reference, @NotNull Span span) {
    }
}
