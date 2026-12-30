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

package de.splatgames.aether.xini.model.header;

import de.splatgames.aether.nodes.source.ResourceId;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Grants a fallback script ceiling with deterministic overrides below canonical directories and by module claim.
 *
 * <p>The longest matching directory prefix replaces the fallback. Matching is lexical on canonical resource identities:
 * it performs no I/O, case folding or symbolic-link resolution. A directory must use the canonical form produced by the
 * resolver used for the load. An unnormalized resource identity containing a {@code .} or {@code ..} path segment is
 * denied rather than matched. A module grant can only make the directory answer stricter.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=scriptCeiling :
 * final ScriptCeiling ceiling = ScriptCeiling.of(ScriptMode.DENY)
 *         .withBelow(ResourceId.parse("mem:/trusted/"), ScriptMode.ALLOW);
 * return ceiling.grantFor(ResourceId.parse("mem:/trusted/app.xini")).keyword() + " "
 *         + ceiling.grantFor(ResourceId.parse("mem:/other/app.xini")).keyword();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Module claims</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=scriptCeilingModule :
 * final ModuleName module = ModuleName.of("app.base");
 * final ScriptCeiling ceiling = ScriptCeiling.of(ScriptMode.ALLOW)
 *         .withModule(module, ScriptMode.TEXT);
 * final ResourceId file = ResourceId.parse("mem:/app.xini");
 * return ceiling.grantFor(file, module).keyword() + " " + ceiling.grantFor(file).keyword();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Performance</h2>
 * Directory lookup performs at most 1,024 prefix comparisons. Module lookup is logarithmic in at most 1,024 entries.
 * Copy operations sort and copy only the grant family they change.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class ScriptCeiling {

    /**
     * Maximum number of distinct grants in each of the directory and module families.
     */
    public static final int MAX_GRANTS = 1_024;

    /**
     * Shared ceiling used when the host says nothing.
     */
    @NotNull
    private static final ScriptCeiling SILENT = new ScriptCeiling(
            ScriptMode.DENY, Collections.emptySortedMap(), Collections.emptySortedMap());

    /**
     * Mode used outside every granted directory.
     */
    @NotNull
    private final ScriptMode fallback;

    /**
     * Canonical directory prefixes in lexical order.
     */
    @NotNull
    private final SortedMap<String, ScriptMode> grants;

    /**
     * Exact module-name spellings in lexical order.
     */
    @NotNull
    private final SortedMap<String, ScriptMode> moduleGrants;

    /**
     * Stores one already-copied ceiling.
     *
     * @param fallback fallback mode
     * @param grants immutable directory grants in lexical order
     * @param moduleGrants immutable module grants in lexical order
     */
    private ScriptCeiling(@NotNull final ScriptMode fallback, @NotNull final SortedMap<String, ScriptMode> grants,
                          @NotNull final SortedMap<String, ScriptMode> moduleGrants) {
        this.fallback = fallback;
        this.grants = grants;
        this.moduleGrants = moduleGrants;
    }

    /**
     * Returns the shared ceiling for a silent host.
     *
     * @return a {@code deny} fallback with no directory or module grants
     */
    @NotNull
    @Contract(pure = true)
    public static ScriptCeiling silent() {
        return SILENT;
    }

    /**
     * Creates a ceiling with one fallback and no grants.
     *
     * @param fallback mode used outside every directory grant
     * @return a new ceiling, or the shared silent value for {@code deny}
     * @throws NullPointerException if {@code fallback} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static ScriptCeiling of(@NotNull final ScriptMode fallback) {
        Objects.requireNonNull(fallback, "fallback");
        return fallback == ScriptMode.DENY ? SILENT
                : new ScriptCeiling(fallback, Collections.emptySortedMap(), Collections.emptySortedMap());
    }

    /**
     * Returns a copy with a ceiling below one canonical directory.
     *
     * <p>A missing trailing slash is added before storage, so spellings with and without it replace the same grant. A
     * replacement does not increase {@link #grantCount()}. Module grants are retained unchanged.
     *
     * @param directory canonical hierarchical directory identity
     * @param ceiling mode that replaces the fallback below the directory
     * @return a new immutable ceiling
     * @throws NullPointerException if {@code directory} or {@code ceiling} is {@code null}
     * @throws IllegalArgumentException if the identity is opaque, contains a dot segment, or a distinct grant would
     *         exceed {@link #MAX_GRANTS}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public ScriptCeiling withBelow(@NotNull final ResourceId directory, @NotNull final ScriptMode ceiling) {
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(ceiling, "ceiling");
        if (!directory.isHierarchical()) {
            throw new IllegalArgumentException(
                    "a directory grant needs a hierarchical identity: " + directory.scheme());
        }
        final String canonical = directory.canonical();
        if (hasDotSegment(canonical)) {
            throw new IllegalArgumentException("a directory grant cannot contain dot segments: " + directory.scheme());
        }
        final String prefix = canonical.endsWith("/") ? canonical : canonical + '/';
        if (!this.grants.containsKey(prefix) && this.grants.size() == MAX_GRANTS) {
            throw new IllegalArgumentException("more than 1024 script grants");
        }
        final SortedMap<String, ScriptMode> copied = new TreeMap<>(this.grants);
        copied.put(prefix, ceiling);
        return new ScriptCeiling(this.fallback, Collections.unmodifiableSortedMap(copied), this.moduleGrants);
    }

    /**
     * Returns a copy with a ceiling associated with one exact module name.
     *
     * <p>A module name is a claim made by the file, not a selector for a file, class or resource. The model applies the
     * grant only when the load's module table counts the file being checked to that module; a duplicate claim is denied
     * for every claimant. Even for a file of the module, the grant may only lower the fallback-or-directory answer and
     * can never raise it. A replacement does not increase {@link #moduleGrantCount()}.
     *
     * @param name exact module-name claim
     * @param ceiling maximum mode permitted for that claim
     * @return a new immutable ceiling
     * @throws NullPointerException if {@code name} or {@code ceiling} is {@code null}
     * @throws IllegalArgumentException if a distinct module grant would exceed {@link #MAX_GRANTS}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public ScriptCeiling withModule(@NotNull final ModuleName name, @NotNull final ScriptMode ceiling) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(ceiling, "ceiling");
        if (!this.moduleGrants.containsKey(name.text()) && this.moduleGrants.size() == MAX_GRANTS) {
            throw new IllegalArgumentException("more than 1024 script grants");
        }
        final SortedMap<String, ScriptMode> copied = new TreeMap<>(this.moduleGrants);
        copied.put(name.text(), ceiling);
        return new ScriptCeiling(this.fallback, this.grants, Collections.unmodifiableSortedMap(copied));
    }

    /**
     * Returns the mode used outside all directory grants.
     *
     * @return the fallback mode
     */
    @NotNull
    @Contract(pure = true)
    public ScriptMode fallback() {
        return this.fallback;
    }

    /**
     * Returns the number of distinct directory prefixes.
     *
     * @return a value from zero through {@link #MAX_GRANTS}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = MAX_GRANTS) int grantCount() {
        return this.grants.size();
    }

    /**
     * Reports whether an exact module name has a grant.
     *
     * @param name exact module name
     * @return whether a grant is present
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Contract(pure = true)
    public boolean hasModuleGrant(@NotNull final ModuleName name) {
        Objects.requireNonNull(name, "name");
        return this.moduleGrants.containsKey(name.text());
    }

    /**
     * Returns the number of distinct exact module-name grants.
     *
     * @return a value from zero through {@link #MAX_GRANTS}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = MAX_GRANTS) int moduleGrantCount() {
        return this.moduleGrants.size();
    }

    /**
     * Finds the most specific directory-based script ceiling for a resource.
     *
     * <p>The longest matching canonical directory prefix replaces the fallback, whether it is stricter or more
     * permissive. Opaque identities use the fallback. Hierarchical identities with dot segments fail safely to
     * {@link ScriptMode#DENY}. Module grants are intentionally ignored by this overload.
     *
     * @param resource canonical resource identity
     * @return the matching directory grant, safe denial or fallback
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public ScriptMode grantFor(@NotNull final ResourceId resource) {
        return this.grantFor(resource, null);
    }

    /**
     * Finds a resource ceiling and optionally lowers it with an exact module-name grant.
     *
     * <p>The dot-segment denial takes precedence. A present module grant is combined with the directory answer through
     * {@link ScriptMode#stricter(ScriptMode, ScriptMode)}; it therefore never grants more authority than the resource
     * receives without a name. The caller is responsible for passing a name only for a file that the load's
     * module table counts to that module.
     *
     * @param resource canonical resource identity
     * @param name name of the module the file belongs to, or {@code null}
     * @return the directory answer, optionally lowered by the module grant
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public ScriptMode grantFor(@NotNull final ResourceId resource, @Nullable final ModuleName name) {
        Objects.requireNonNull(resource, "resource");
        final String canonical = resource.canonical();
        if (resource.isHierarchical() && hasDotSegment(canonical)) {
            return ScriptMode.DENY;
        }
        final ScriptMode directory = this.directoryGrant(canonical);
        if (name == null) {
            return directory;
        }
        final ScriptMode module = this.moduleGrants.get(name.text());
        return module == null ? directory : ScriptMode.stricter(directory, module);
    }

    /**
     * Finds the longest matching directory prefix after resource validation.
     *
     * @param canonical validated canonical resource spelling
     * @return the matching directory mode or fallback
     */
    @NotNull
    private ScriptMode directoryGrant(@NotNull final String canonical) {
        String longest = null;
        ScriptMode selected = this.fallback;
        for (final Map.Entry<String, ScriptMode> grant : this.grants.entrySet()) {
            final String prefix = grant.getKey();
            if (canonical.startsWith(prefix) && (longest == null || prefix.length() > longest.length())) {
                longest = prefix;
                selected = grant.getValue();
            }
        }
        return selected;
    }

    /**
     * Detects complete dot path segments without normalizing the identity.
     *
     * @param canonical complete canonical identity
     * @return whether a slash-delimited segment is {@code .} or {@code ..}
     */
    private static boolean hasDotSegment(@NotNull final String canonical) {
        final int colon = canonical.indexOf(':');
        int segment = colon + 1;
        for (int index = segment; index <= canonical.length(); index++) {
            if (index == canonical.length() || canonical.charAt(index) == '/') {
                final int length = index - segment;
                if ((length == 1 && canonical.charAt(segment) == '.')
                        || (length == 2 && canonical.charAt(segment) == '.'
                        && canonical.charAt(segment + 1) == '.')) {
                    return true;
                }
                segment = index + 1;
            }
        }
        return false;
    }

    /**
     * Compares the fallback and both ordered grant families.
     *
     * @param other value to compare
     * @return structural equality independent of grant insertion order
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ScriptCeiling that
                && this.fallback == that.fallback && this.grants.equals(that.grants)
                && this.moduleGrants.equals(that.moduleGrants));
    }

    /**
     * Hashes canonical prefixes, exact module names and keyword spellings without enum identity hashes.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        int result = this.fallback.keyword().hashCode();
        result = 31 * result + this.grants.size();
        for (final Map.Entry<String, ScriptMode> grant : this.grants.entrySet()) {
            result = 31 * result + grant.getKey().hashCode();
            result = 31 * result + grant.getValue().keyword().hashCode();
        }
        result = 31 * result + this.moduleGrants.size();
        for (final Map.Entry<String, ScriptMode> grant : this.moduleGrants.entrySet()) {
            result = 31 * result + grant.getKey().hashCode();
            result = 31 * result + grant.getValue().keyword().hashCode();
        }
        return result;
    }

    /**
     * Returns the fallback and bounded grant counts without revealing directory identities or module names.
     *
     * @return bounded source-free summary
     */
    @NotNull
    @Override
    public String toString() {
        return "ScriptCeiling[" + this.fallback.keyword() + ", " + this.grants.size() + " grants"
                + (this.moduleGrants.isEmpty() ? "" : ", " + this.moduleGrants.size() + " module grants") + ']';
    }
}
