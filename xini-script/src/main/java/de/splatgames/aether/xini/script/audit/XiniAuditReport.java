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

package de.splatgames.aether.xini.script.audit;

import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;

/**
 * Describes what the files of one load can do, without running any of it.
 *
 * <p>The report lists the files of the load with their script modes and content hashes, the include requests and what
 * became of them, the script sites with what they use, the keys that one file overrides in another, and the paths of
 * secret keys. Producing it evaluates nothing: no script runs, however the files are granted. It holds names, flags and
 * positions only, never a value of a key, a script text, a source line or a byte of a secret. The diagnostics of the
 * load are not part of it; they accumulate on the queries that produced it.
 *
 * <h2>What is shown</h2>
 * The audit exists to review authority: which preprocessor symbols and host functions a script uses, and which
 * capabilities a file declares. Their names are therefore shown, and so are the paths of keys; no value is. The value
 * of a symbol that a secret key references, or that a secret script reads, is withheld and the row says so. A secret
 * script reads what the functions it calls read, at any depth, so those symbols are withheld too. A public key that
 * a secret script merely reads is not followed: its value is visible on its own, and so is what its body reads.
 *
 * <h2>Capabilities</h2>
 * The capabilities of a file list what the file may request: {@code clock}, {@code random}, {@code env:NAME} per
 * declared variable and {@code write} when any {@code mut fn} of the file exists. The capabilities of a script row list
 * what that body itself uses, and {@code write} only where it writes keys.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=auditReportFiles :
 * final XiniAuditReport report = evaluator.get(XiniScriptQueries.AUDIT, load);
 * final List<String> lines = new ArrayList<>();
 * for (final AuditedFile file : report.files()) {
 *     lines.add(file.resource() + " " + file.effective().keyword() + " " + file.contentHash());
 * }
 * lines.add("secrets " + report.secrets());
 * return lines;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Order</h2>
 * Files come in the order of the load, the root last. Includes are ordered by the rank of the including file, then by
 * the position of the directive. Script sites follow their files. Of several definitions of one path in one file only
 * the one that counts, the last public one, lists what its body uses; the others are never checked and never run.
 * Overrides are ordered by path, then by the rank of the overriding file. Secret paths are distinct and sorted. Every
 * order is fixed by the input; none depends on a hash code.
 *
 * <h2>Completeness</h2>
 * {@link #isComplete()} is {@code false} when the root could not be read, the include budget of the load ran out, an
 * include request left out a file because it is missing, denied or failed, or a load limit cut the keys of a file. A
 * cycle and an absent optional file leave nothing out. A report of a load whose root cannot be read has no file.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AuditedFile
 * @see AuditedInclude
 * @see AuditedScript
 * @see AuditedOverride
 */
@ApiStatus.Experimental
public final class XiniAuditReport {

    /**
     * Files in load order.
     */
    @NotNull
    private final @Unmodifiable List<AuditedFile> files;
    /**
     * Include requests by includer rank and directive offset.
     */
    @NotNull
    private final @Unmodifiable List<AuditedInclude> includes;
    /**
     * Script sites of all files, in file order.
     */
    @NotNull
    private final @Unmodifiable List<AuditedScript> scripts;
    /**
     * Overrides by path and overriding rank.
     */
    @NotNull
    private final @Unmodifiable List<AuditedOverride> overrides;
    /**
     * Distinct secret paths of all files, sorted.
     */
    @NotNull
    private final @Unmodifiable List<XiniPath> secrets;
    /**
     * Whether every file was read and none was truncated.
     */
    private final boolean complete;

    /**
     * Stores the copied rows and derives the lists that span files.
     *
     * @param files files in load order
     * @param includes include rows
     * @param overrides override rows
     * @param complete whether the load is complete
     */
    private XiniAuditReport(@NotNull final List<AuditedFile> files, @NotNull final List<AuditedInclude> includes,
                            @NotNull final List<AuditedOverride> overrides, final boolean complete) {
        this.files = AuditRows.copy(files, "files");
        this.includes = AuditRows.copy(includes, "includes");
        this.overrides = AuditRows.copy(overrides, "overrides");
        final List<AuditedScript> sites = new ArrayList<>();
        final TreeSet<XiniPath> paths = new TreeSet<>();
        boolean truncated = false;
        for (final AuditedFile file : this.files) {
            sites.addAll(file.scripts());
            paths.addAll(file.secrets());
            truncated |= file.truncated();
        }
        this.scripts = Collections.unmodifiableList(sites);
        this.secrets = List.copyOf(paths);
        this.complete = complete && !truncated;
    }

    /**
     * Creates a report from its rows.
     *
     * <p>The script sites and the secret paths of the report are taken from the files. A report is complete only when
     * {@code complete} is {@code true} and no file is truncated.
     *
     * @param files the files in load order
     * @param includes the include requests in report order
     * @param overrides the overrides in report order
     * @param complete whether every file of the load was read and every include request processed
     * @return a new immutable report
     * @throws NullPointerException if a list or an element is {@code null}
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new", pure = true)
    public static XiniAuditReport of(@NotNull final List<AuditedFile> files,
                                     @NotNull final List<AuditedInclude> includes,
                                     @NotNull final List<AuditedOverride> overrides,
                                     final boolean complete) {
        return new XiniAuditReport(files, includes, overrides, complete);
    }

    /**
     * Returns the files of the load.
     *
     * @return the files in load order, the root last; empty when the root could not be read
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<AuditedFile> files() {
        return this.files;
    }

    /**
     * Returns the include requests of the load.
     *
     * @return the requests by the rank of the including file, then by the position of the directive
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<AuditedInclude> includes() {
        return this.includes;
    }

    /**
     * Returns the script sites of all files.
     *
     * @return the sites of the files, concatenated in file order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<AuditedScript> scripts() {
        return this.scripts;
    }

    /**
     * Returns the keys that one file overrides in another.
     *
     * @return the overrides by path, then by the rank of the overriding file
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<AuditedOverride> overrides() {
        return this.overrides;
    }

    /**
     * Returns the paths of the secret keys of all files.
     *
     * @return the distinct paths, sorted
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<XiniPath> secrets() {
        return this.secrets;
    }

    /**
     * Reports whether some file of the load has a script site.
     *
     * @return {@code true} if {@link #scripts()} is not empty
     */
    @Contract(pure = true)
    public boolean containsScripts() {
        return !this.scripts.isEmpty();
    }

    /**
     * Reports whether the report covers the whole load.
     *
     * @return {@code false} if a file of the load was left out or a load limit cut the keys of a file
     */
    @Contract(pure = true)
    public boolean isComplete() {
        return this.complete;
    }

    /**
     * Renders the report as deterministic text, for a log or a review.
     *
     * <p>The first line is {@code xini-audit 1}, where the number names the layout. The second line is a summary:
     * completeness, whether scripts exist and the number of each kind of row. Then come the files in load order, each
     * followed by its modes, its content hash, and indented lines for its capabilities, externs, symbols, symbol
     * references, secret paths and script sites; then the include requests, the overrides and the secret paths of the
     * load. Every row is one line with its fields in a fixed order; lines end with a line feed, and nothing depends on
     * the default locale.
     *
     * <p>Every string taken from the input, such as a resource identity, a path, a name or an include request as
     * written, is put in double quotes. A backslash and a quote inside it are preceded by a backslash. Control
     * characters, line and paragraph separators, bidirectional controls and lone surrogates are written as
     * a backslash and {@code u{XXXX}}, so the text cannot move the cursor or reorder a line on a terminal. An absent
     * string is written {@code none}.
     *
     * <p>The text holds no value of a key, no script text and no source line. A symbol that a secret key reads is
     * written {@code value masked}, a symbol of the host {@code value host value}, an undefined one
     * {@code value undefined}; only a value that the file itself or the platform defines appears.
     *
     * @return the text, ending with a line feed
     */
    @NotNull
    @Contract(pure = true)
    public String render() {
        return AuditRender.render(this);
    }

    /**
     * Compares the rows and the completeness.
     *
     * @param other the other object
     * @return {@code true} for a report with equal rows
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final XiniAuditReport that && this.complete == that.complete
                && this.files.equals(that.files) && this.includes.equals(that.includes)
                && this.overrides.equals(that.overrides);
    }

    /**
     * Hashes the rows and the completeness.
     *
     * @return a hash that is equal in every run for equal reports
     */
    @Override
    public int hashCode() {
        int result = this.files.hashCode();
        result = 31 * result + this.includes.hashCode();
        result = 31 * result + this.overrides.hashCode();
        return 31 * result + Boolean.hashCode(this.complete);
    }

    /**
     * Returns the sizes of the lists and the completeness.
     *
     * @return a diagnostic description that holds no value
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniAuditReport[files=" + this.files.size() + ", includes=" + this.includes.size() + ", scripts="
                + this.scripts.size() + ", overrides=" + this.overrides.size() + ", secrets=" + this.secrets.size()
                + ", complete=" + this.complete + "]";
    }
}
