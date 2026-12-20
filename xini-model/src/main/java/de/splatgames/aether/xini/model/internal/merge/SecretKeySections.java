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

package de.splatgames.aether.xini.model.internal.merge;

import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.diagnostic.XiniModifierCodes;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.internal.entry.ModelReports;
import de.splatgames.aether.xini.model.internal.modifier.ModifierReports;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Finds keys that are written with {@code secret} while keys below the same path are not secret.
 *
 * <p>A modifier on a key covers the value of this key only, so a section of the same path stays open. Every open key
 * belongs to the nearest secret key above it, and each secret key gives at most one report. The walk unites all files
 * of a load, because key and section may stand in different files. A {@code local} key is compared inside its own
 * file.
 *
 * <p>All loops are iterative, bounded by the entries of the load and the length of a path, and check cancellation.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class SecretKeySections {

    /**
     * Prevents construction of the static helper.
     */
    private SecretKeySections() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports every secret key with open keys below it.
     *
     * @param context active query context
     * @param graph ranked source graph
     * @param entriesByRank entries of every file in rank order
     * @param maximum highest number of reports
     * @return number of emitted reports
     * @throws NullPointerException if an argument is {@code null}
     */
    static int report(@NotNull final QueryContext context, @NotNull final XiniSourceGraph graph,
                      @NotNull final List<FileEntries> entriesByRank, final int maximum) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(entriesByRank, "entriesByRank");
        final Map<Scope, Secret> secrets = new HashMap<>();
        for (final FileEntries entries : entriesByRank) {
            forEachKey(context, entries, key -> addSecret(key, entries.file().resource(), secrets));
        }
        if (secrets.isEmpty()) {
            return 0;
        }
        final Map<Secret, Site> sites = new LinkedHashMap<>();
        for (int rank = 0; rank < entriesByRank.size(); rank++) {
            final boolean ini = graph.documents().get(rank).level() == XiniLevel.INI;
            final FileEntries entries = entriesByRank.get(rank);
            forEachKey(context, entries, key -> addSite(context, key, entries, ini, secrets, sites));
        }
        int reports = 0;
        for (final Map.Entry<Secret, Site> entry : sites.entrySet()) {
            final Span secret = entry.getKey().keySpan();
            final Span open = entry.getValue().span();
            final boolean ini = entry.getValue().preference() >= Site.INI;
            final Span primary = ini ? secret : open;
            if (!context.diagnostics().isEnabled(XiniModifierCodes.SECRET_KEY_OPEN_SECTION, primary)) {
                continue;
            }
            if (reports == maximum) {
                ModelReports.limit(context.diagnostics(), primary, graph.documents().getLast().unit().name(), maximum,
                        "diagnostics", null);
                return reports;
            }
            ModifierReports.openBelowSecretKey(context.diagnostics(), entry.getKey().path(), primary,
                    ini ? open : secret, ini);
            reports++;
        }
        return reports;
    }

    /**
     * Visits the active keys of one file, those whose value waits for a unit included.
     *
     * @param context active query context
     * @param entries entries of the file
     * @param action receives each key, in no guaranteed order
     */
    private static void forEachKey(@NotNull final QueryContext context, @NotNull final FileEntries entries,
                                   @NotNull final Consumer<Key> action) {
        int inspected = 0;
        for (final Declaration declaration : entries.declarations()) {
            if ((inspected++ & 1_023) == 0) {
                context.checkCancelled();
            }
            action.accept(new Key(declaration.path(), declaration.keySpan(), declaration.modifiers(),
                    declaration.effectiveModifiers()));
        }
        for (final XiniPath path : entries.chainPaths()) {
            if ((inspected++ & 1_023) == 0) {
                context.checkCancelled();
            }
            for (final FileEntries.DeferredComposite deferred : entries.deferredFind(path)) {
                action.accept(new Key(path, deferred.keySpan(), deferred.modifiers(), deferred.effectiveModifiers()));
            }
        }
    }

    /**
     * Records a key that is written with {@code secret}.
     *
     * @param key visited key
     * @param file file of the key
     * @param secrets secret keys of the load, extended with the key
     */
    private static void addSecret(@NotNull final Key key, @NotNull final ResourceId file,
                                  @NotNull final Map<Scope, Secret> secrets) {
        if (!key.written().contains(XiniModifier.SECRET)) {
            return;
        }
        Secret secret = new Secret(key.path(), key.isLocal() ? file : null, key.keySpan());
        if (!key.isLocal()) {
            final Secret first = secrets.putIfAbsent(new Scope(key.path(), null), secret);
            secret = first == null ? secret : first;
        }
        secrets.putIfAbsent(new Scope(key.path(), file), secret);
    }

    /**
     * Assigns an open key to the nearest secret key above it.
     *
     * @param context active query context
     * @param key visited key
     * @param entries entries of the file of the key
     * @param ini whether the file is a plain INI file
     * @param secrets secret keys of the load
     * @param sites best site per secret key, extended with the site of the key
     */
    private static void addSite(@NotNull final QueryContext context, @NotNull final Key key,
                                @NotNull final FileEntries entries, final boolean ini,
                                @NotNull final Map<Scope, Secret> secrets, @NotNull final Map<Secret, Site> sites) {
        if (key.effective().contains(XiniModifier.SECRET)) {
            return;
        }
        XiniPath above = key.path();
        while (above.length() > 1) {
            if ((above.length() & 63) == 0) {
                context.checkCancelled();
            }
            above = above.parent();
            Secret secret = key.isLocal() ? null : secrets.get(new Scope(above, null));
            if (secret == null) {
                secret = secrets.get(new Scope(above, entries.file().resource()));
            }
            if (secret != null) {
                sites.merge(secret, site(entries.sections(), key.keySpan(), above, ini), Site::better);
                return;
            }
        }
    }

    /**
     * Chooses the line that stands for one open key.
     *
     * @param sections sections of the file in document order
     * @param keySpan span of the open key
     * @param secret path of the secret key above it
     * @param ini whether the file is a plain INI file
     * @return the section line when the section lies at or below the secret key, otherwise the key
     */
    @NotNull
    private static Site site(@NotNull final List<SectionDeclaration> sections, @NotNull final Span keySpan,
                             @NotNull final XiniPath secret, final boolean ini) {
        int low = 0;
        int high = sections.size();
        while (low < high) {
            final int middle = (low + high) >>> 1;
            if (sections.get(middle).span().start() < keySpan.start()) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        final SectionDeclaration section = low == 0 ? null : sections.get(low - 1);
        final int file = ini ? Site.INI : 0;
        return section != null && section.path().startsWith(secret) ? new Site(section.pathSpan(), file)
                : new Site(keySpan, file + 1);
    }

    /**
     * Holds the facts about one written key.
     *
     * @param path absolute path
     * @param keySpan span of the key
     * @param written modifiers written before the key
     * @param effective modifiers that apply to the key, inherited ones included
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Key(@NotNull XiniPath path, @NotNull Span keySpan, @NotNull ModifierSet written,
                       @NotNull ModifierSet effective) {

        /**
         * Tells whether the key is visible in its own file only.
         *
         * @return whether {@code local} applies to the key
         */
        boolean isLocal() {
            return this.effective.contains(XiniModifier.LOCAL);
        }
    }

    /**
     * Names the place where a secret key can be looked up.
     *
     * @param path absolute path of the secret key
     * @param file file that sees the key, or {@code null} for every file of the load
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Scope(@NotNull XiniPath path, @Nullable ResourceId file) {
    }

    /**
     * Describes one secret key, the first one when several files write it.
     *
     * @param path absolute path
     * @param file file of a {@code local} key, or {@code null} for any other key
     * @param keySpan span of the key
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Secret(@NotNull XiniPath path, @Nullable ResourceId file, @NotNull Span keySpan) {
    }

    /**
     * Describes one line that can stand for the open keys below a secret key.
     *
     * @param span reported span
     * @param preference order of choice, where a lower number is better: section lines before keys, and any line of a
     *                   XINI file before the lines of a plain INI file
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Site(@NotNull Span span, int preference) {

        /**
         * Lowest preference of a line in a plain INI file.
         */
        private static final int INI = 2;

        /**
         * Chooses between two lines of one secret key.
         *
         * @param other line found later
         * @return the better line, in one file the earlier one of two equal lines
         */
        @NotNull
        Site better(@NotNull final Site other) {
            if (this.preference != other.preference) {
                return this.preference < other.preference ? this : other;
            }
            return this.span.unit().equals(other.span.unit()) && other.span.start() < this.span.start()
                    ? other : this;
        }
    }
}
