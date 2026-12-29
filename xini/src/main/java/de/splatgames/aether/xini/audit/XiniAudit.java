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

package de.splatgames.aether.xini.audit;

import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Tells a host what a configuration contains and would do, without running a line of it.
 *
 * <p>An audit reads the root and every file it includes with the resolvers, roots, limits, symbols, charset, profile,
 * level and script policy of the loader that made it. It lists the files with their script modes and content hashes,
 * every include with its outcome, the script sites, the host functions they declare, the symbols the files read, the
 * keys that a value references a symbol from, the overrides between files and the paths of secret keys. It runs no
 * script, calls no host function and ignores the schema of the loader, which is code of the application.
 *
 * <h2>Usage</h2>
 * Audit a file before anybody grants it scripts. A file that requests {@code allow} is analysed even when the loader
 * does not grant it, so its host functions and script sites are listed while their mode stays that of the loader's
 * policy:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=auditUntrustedFile :
 * final XiniAudit audit = Xini.audit(source);
 * final List<String> findings = new ArrayList<>();
 * for (final XiniAudit.ExternDeclaration function : audit.hostFunctions()) {
 *     findings.add("host function " + function.name() + " at line " + function.line());
 * }
 * for (final XiniAudit.ScriptItem script : audit.scripts()) {
 *     findings.add(script.kind() + " at line " + script.line() + ", analysed " + script.analysed());
 * }
 * for (final XiniPath secret : audit.secrets()) {
 *     findings.add("secret " + secret);
 * }
 * if (!audit.isComplete()) {
 *     findings.add("incomplete");
 * }
 * return findings;
 * }
 * <!-- @formatter:on -->
 *
 * <p>{@link #render()} gives the whole audit as deterministic text.
 *
 * <h2>Contract</h2>
 * An audit never throws for its input. A file with errors, an unreadable root, an include that is missing, denied,
 * cyclic or failed, and a limit that cuts the load short all give an audit; their diagnostics are in
 * {@link #diagnostics()}, with the same codes a load of the same loader reports, after the same
 * {@code lenientOverrides} and {@code maxErrors} rules. A root that cannot be opened gives an audit without rows.
 * {@link #isComplete()} is {@code false} whenever keys may be missing from the rows: an unreadable root, a missing,
 * denied or failed include, or a file cut by a limit.
 *
 * <p>Two audits of the same files by equally built loaders have equal rows in the same order.
 *
 * <h2>Secrets</h2>
 * No row, no text form and no diagnostic carries the value of a {@code secret} key. A symbol that a secret key
 * references is masked in every file: its {@link SymbolRead#masked()} is {@code true} and its
 * {@link SymbolRead#value()} is {@code null}. The text form of a row never shows a symbol value, masked or not.
 *
 * <h2>Thread safety</h2>
 * An audit and its rows are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.xini.load.XiniLoader#audit(de.splatgames.aether.xini.load.XiniSource)
 */
@ApiStatus.NonExtendable
@ApiStatus.Experimental
public interface XiniAudit {

    /**
     * Returns the files of the configuration in report order.
     *
     * <p>The order follows the include graph by rank: a file comes before the files that include it, and the root comes
     * last. The descriptors equal those of {@code tryLoad(..).config().snapshot().files()} for a load of the same
     * loader, as a set; each carries the requested and the effective script mode and the content hash.
     *
     * @return the files, empty when the root cannot be opened
     */
    @NotNull
    @Contract(pure = true)
    @Unmodifiable
    List<XiniFile> files();

    /**
     * Returns every include directive of an active branch with its outcome.
     *
     * <p>The rows are ordered by the rank of the including file, then by the position of the directive. An include in
     * a branch that is not taken is no row.
     *
     * @return the includes
     */
    @NotNull
    @Contract(pure = true)
    @Unmodifiable
    List<IncludeEdge> includes();

    /**
     * Returns the script sites, per file in the order of {@link #files()}, then by position.
     *
     * @return the script sites
     */
    @NotNull
    @Contract(pure = true)
    @Unmodifiable
    List<ScriptItem> scripts();

    /**
     * Returns the host functions the files declare with {@code extern fn}, per file, then by position.
     *
     * @return the declarations
     */
    @NotNull
    @Contract(pure = true)
    @Unmodifiable
    List<ExternDeclaration> hostFunctions();

    /**
     * Returns the distinct capabilities the files declare, in {@link String} order.
     *
     * @return the capability names
     */
    @NotNull
    @Contract(pure = true)
    @Unmodifiable
    List<String> capabilities();

    /**
     * Returns the symbols each file reads, per file in the order of {@link #files()}.
     *
     * <p>A symbol read in a condition, in an {@code #ifdef}, or referenced by a value is listed, also when the branch
     * that reads it is not taken.
     *
     * @return the symbol reads
     */
    @NotNull
    @Contract(pure = true)
    @Unmodifiable
    List<SymbolRead> symbols();

    /**
     * Returns the keys whose value is a symbol reference such as {@code ${REGION}}, per file, then by position.
     *
     * <p>A symbol reference is data: it is no script site in any script mode.
     *
     * @return the references
     */
    @NotNull
    @Contract(pure = true)
    @Unmodifiable
    List<SymbolReference> symbolReferences();

    /**
     * Returns the overrides between files, by path, then by the rank of the overriding file.
     *
     * @return the overrides
     */
    @NotNull
    @Contract(pure = true)
    @Unmodifiable
    List<OverrideEdge> overrides();

    /**
     * Returns the distinct paths of secret keys in path order; no value is part of an audit.
     *
     * @return the secret paths
     */
    @NotNull
    @Contract(pure = true)
    @Unmodifiable
    List<XiniPath> secrets();

    /**
     * Reports whether a script site exists.
     *
     * <p>Symbol references and unit declarations are no script sites.
     *
     * @return whether {@link #scripts()} is not empty
     */
    @Contract(pure = true)
    boolean containsScripts();

    /**
     * Reports whether the rows describe every key of the configuration.
     *
     * <p>The audit is not complete when the root cannot be opened, when an include is missing, denied or failed, or
     * when a limit cut the load short. A cycle and an absent optional include leave no key out.
     *
     * @return whether nothing was left out
     */
    @Contract(pure = true)
    boolean isComplete();

    /**
     * Returns the diagnostics a load of the same loader would report, without those of the schema.
     *
     * @return the diagnostics in report order
     */
    @NotNull
    @Contract(pure = true)
    @Unmodifiable
    List<XiniDiagnostic> diagnostics();

    /**
     * Returns the findings of the analysis of the files, which treats every file as if the host had granted it the
     * scripts it requests and runs nothing.
     *
     * <p>A script of a file that requests {@code allow} is read and type-checked even when the loader denies it, so a
     * type error of such a script is among these findings and not among {@link #diagnostics()}. The findings about a
     * missing host grant ({@code XINI2610} to {@code XINI2613}) are left out: the analysis grants everything, so they
     * say nothing about the file. When the loader already grants every request, the findings are those of
     * {@link #diagnostics()}.
     *
     * @return the diagnostics of the analysis in report order
     */
    @NotNull
    @Contract(pure = true)
    @Unmodifiable
    List<XiniDiagnostic> analysisDiagnostics();

    /**
     * Returns the audit as deterministic text for people and for comparison.
     *
     * <p>The first line is {@code xini-audit 1}, the second a {@code summary} line with the completeness, whether
     * scripts exist and the row counts. Each file follows in the order of {@link #files()} with its rank, level and
     * module, a {@code modes} line (requested, written, granted, effective), a {@code content hash} line with the raw
     * byte count and whether a limit cut it, then indented lines for its capabilities, host functions, symbols,
     * symbol references, secret keys and script sites. After the files come the includes, the overrides and the secret
     * keys of the whole configuration. This text also shows what the rows leave out: the granted mode, the raw byte
     * count and the truncation of each file.
     *
     * <p>Every line ends with a line feed and nothing else. Every name, path and request is quoted; a backslash, a
     * quote, a control character, a line or paragraph separator, a bidirectional control and a lone surrogate are
     * written as escapes, so one row is always one line. Numbers, booleans and words do not depend on the default
     * locale. Two audits with equal rows render equal text.
     *
     * <p>The text never contains a key value, script text or source line. A symbol shows its typed value only when it
     * comes from a file or is built in and no secret key reads it; a masked symbol shows {@code masked}, an undefined
     * one {@code undefined}, and a symbol of the host shows {@code host value} and never its value. An audit whose
     * root cannot be opened renders the first two lines only.
     *
     * @return the text, ending with a line feed
     */
    @NotNull
    @Contract(pure = true)
    String render();

    /**
     * Classifies what an include directive did.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Outcome {
        /**
         * The target was read and entered for the first time.
         */
        ENTERED,
        /**
         * The target had been entered already; its keys count once.
         */
        SHARED,
        /**
         * An optional target was absent and ignored.
         */
        MISSING_OPTIONAL,
        /**
         * A mandatory target was absent, reported as {@code XINI1403}.
         */
        MISSING,
        /**
         * The target lies outside the allowed roots or has no resolver, reported as {@code XINI1404}.
         */
        DENIED,
        /**
         * The directive closes an include cycle, reported as {@code XINI1406}.
         */
        CYCLE,
        /**
         * The request or the target failed in another way; {@link IncludeEdge#code()} names how.
         */
        FAILED
    }

    /**
     * Classifies a script site.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Kind {
        /**
         * A computed value {@code ${ .. }} of a key.
         */
        COMPUTED,
        /**
         * A function {@code fn}.
         */
        FUNCTION,
        /**
         * A function {@code mut fn} that writes keys.
         */
        MUT_FUNCTION,
        /**
         * A {@code check}.
         */
        CHECK,
        /**
         * A function declared inside an item.
         */
        ITEM_FUNCTION,
        /**
         * A method of a type.
         */
        METHOD,
        /**
         * A {@code script { }} block of a file whose body is not analysed.
         */
        SCRIPT_BLOCK
    }

    /**
     * Describes one include directive and what it did.
     *
     * @param includer the file that holds the directive
     * @param line one-based line of the directive
     * @param column one-based column of the directive, in code points
     * @param written the request as written in the file
     * @param request the request after unquoting
     * @param optional whether the directive is {@code #include?}
     * @param outcome what the directive did
     * @param code the XINI code of the failure, {@code null} for {@link Outcome#ENTERED}, {@link Outcome#SHARED} and
     *             {@link Outcome#MISSING_OPTIONAL}
     * @param target the included file for {@link Outcome#ENTERED} and {@link Outcome#SHARED}, otherwise {@code null}
     * @param resolved the canonical identity of the resolved target, or {@code null} when the request resolved to none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record IncludeEdge(@NotNull XiniFile includer,
                       int line,
                       int column,
                       @NotNull String written,
                       @NotNull String request,
                       boolean optional,
                       @NotNull Outcome outcome,
                       @Nullable String code,
                       @Nullable XiniFile target,
                       @Nullable String resolved) {

        /**
         * Validates the row.
         *
         * @throws NullPointerException if {@code includer}, {@code written}, {@code request} or {@code outcome} is
         *         {@code null}
         * @throws IllegalArgumentException if the line or the column is below one
         */
        @SuppressWarnings("RequireJavadocComplete")
        public IncludeEdge {
            Objects.requireNonNull(includer, "includer");
            AuditRowText.position(line, "line");
            AuditRowText.position(column, "column");
            Objects.requireNonNull(written, "written");
            Objects.requireNonNull(request, "request");
            Objects.requireNonNull(outcome, "outcome");
        }

        /**
         * Compares all components; enum constants by identity.
         *
         * @param other the object to compare with
         * @return whether {@code other} is a row with equal components
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other instanceof final IncludeEdge that && Objects.equals(this.includer, that.includer)
                    && this.line == that.line && this.column == that.column
                    && Objects.equals(this.written, that.written) && Objects.equals(this.request, that.request)
                    && this.optional == that.optional && this.outcome == that.outcome
                    && Objects.equals(this.code, that.code) && Objects.equals(this.target, that.target)
                    && Objects.equals(this.resolved, that.resolved);
        }

        /**
         * Returns a hash code that is stable across runs.
         *
         * @return the hash code of the components, the outcome by its ordinal
         */
        @Override
        public int hashCode() {
            return Objects.hash(this.includer, this.line, this.column, this.written, this.request, this.optional,
                    AuditRowText.ordinal(this.outcome), this.code, this.target, this.resolved);
        }

        /**
         * Returns one bounded line with the includer, the position, the request and the outcome.
         *
         * @return the text of the row
         */
        @NotNull
        @Override
        public String toString() {
            return "IncludeEdge[" + AuditRowText.file(this.includer) + ':' + this.line + ':' + this.column + ", "
                    + AuditRowText.bounded(this.written) + (this.optional ? " (optional)" : "") + ", " + this.outcome
                    + (this.code == null ? "" : ' ' + this.code) + ']';
        }
    }

    /**
     * Describes one script site and what its body uses.
     *
     * <p>The lists and flags are empty and {@code false} for a site whose body was not analysed.
     *
     * @param file the file of the site
     * @param kind what the site is
     * @param path the key of a computed value, or {@code null}
     * @param owner the item or type that declares the site, or {@code null}
     * @param name the name of a function, check or method, or {@code null}
     * @param line one-based line of the site
     * @param column one-based column of the site, in code points
     * @param mode the effective script mode of the file under the loader's policy
     * @param analysed whether the body was analysed
     * @param secret whether the site is declared {@code secret}
     * @param hostFunctions the host functions the body calls
     * @param capabilities the capabilities the body needs
     * @param writes the keys the body writes
     * @param symbols the symbols the body reads
     * @param usesHost whether the body calls the host
     * @param readsSecret whether the body reads a secret key
     * @param readsDynamically whether the body reads keys it computes at run time
     * @param isVolatile whether the result can differ between runs
     * @param writesOpen whether the body writes keys it computes at run time
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record ScriptItem(@NotNull XiniFile file,
                      @NotNull Kind kind,
                      @Nullable XiniPath path,
                      @Nullable String owner,
                      @Nullable String name,
                      int line,
                      int column,
                      @NotNull ScriptMode mode,
                      boolean analysed,
                      boolean secret,
                      @NotNull @Unmodifiable List<String> hostFunctions,
                      @NotNull @Unmodifiable List<String> capabilities,
                      @NotNull @Unmodifiable List<XiniPath> writes,
                      @NotNull @Unmodifiable List<String> symbols,
                      boolean usesHost,
                      boolean readsSecret,
                      boolean readsDynamically,
                      boolean isVolatile,
                      boolean writesOpen) {

        /**
         * Validates the row and copies the lists.
         *
         * @throws NullPointerException if {@code file}, {@code kind}, {@code mode} or a list is {@code null}, or a
         *         list contains {@code null}
         * @throws IllegalArgumentException if the line or the column is below one
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ScriptItem {
            Objects.requireNonNull(file, "file");
            Objects.requireNonNull(kind, "kind");
            AuditRowText.position(line, "line");
            AuditRowText.position(column, "column");
            Objects.requireNonNull(mode, "mode");
            hostFunctions = AuditRowText.copy(hostFunctions, "hostFunctions");
            capabilities = AuditRowText.copy(capabilities, "capabilities");
            writes = AuditRowText.copy(writes, "writes");
            symbols = AuditRowText.copy(symbols, "symbols");
        }

        /**
         * Compares all components; enum constants by identity.
         *
         * @param other the object to compare with
         * @return whether {@code other} is a row with equal components
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other instanceof final ScriptItem that && Objects.equals(this.file, that.file)
                    && this.kind == that.kind && Objects.equals(this.path, that.path)
                    && Objects.equals(this.owner, that.owner) && Objects.equals(this.name, that.name)
                    && this.line == that.line && this.column == that.column && this.mode == that.mode
                    && this.analysed == that.analysed && this.secret == that.secret
                    && Objects.equals(this.hostFunctions, that.hostFunctions)
                    && Objects.equals(this.capabilities, that.capabilities) && Objects.equals(this.writes, that.writes)
                    && Objects.equals(this.symbols, that.symbols) && this.usesHost == that.usesHost
                    && this.readsSecret == that.readsSecret && this.readsDynamically == that.readsDynamically
                    && this.isVolatile == that.isVolatile && this.writesOpen == that.writesOpen;
        }

        /**
         * Returns a hash code that is stable across runs.
         *
         * @return the hash code of the components, the kind and the mode by their ordinals
         */
        @Override
        public int hashCode() {
            return Objects.hash(this.file, AuditRowText.ordinal(this.kind), this.path, this.owner, this.name,
                    this.line, this.column, AuditRowText.ordinal(this.mode), this.analysed, this.secret,
                    this.hostFunctions, this.capabilities, this.writes, this.symbols, this.usesHost, this.readsSecret,
                    this.readsDynamically, this.isVolatile, this.writesOpen);
        }

        /**
         * Returns one bounded line with the file, the position, the kind, the site's names and the mode.
         *
         * @return the text of the row
         */
        @NotNull
        @Override
        public String toString() {
            return "ScriptItem[" + AuditRowText.file(this.file) + ':' + this.line + ':' + this.column + ", "
                    + this.kind + ' ' + AuditRowText.optional(this.path) + ' ' + AuditRowText.optional(this.owner)
                    + ' ' + AuditRowText.optional(this.name) + ", " + this.mode + (this.secret ? ", secret" : "")
                    + (this.analysed ? "" : ", not analysed") + ']';
        }
    }

    /**
     * Describes one {@code extern fn} declaration.
     *
     * @param file the declaring file
     * @param name the function name
     * @param line one-based line of the declaration
     * @param column one-based column of the declaration, in code points
     * @param signature the host form of the declared shape, or {@code null} when the shape has none
     * @param isVolatile whether the declaration is {@code volatile}
     * @param bound whether the loader binds a host function of that name
     * @param used whether a script site calls it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record ExternDeclaration(@NotNull XiniFile file,
                             @NotNull String name,
                             int line,
                             int column,
                             @Nullable HostSignature signature,
                             boolean isVolatile,
                             boolean bound,
                             boolean used) {

        /**
         * Validates the row.
         *
         * @throws NullPointerException if {@code file} or {@code name} is {@code null}
         * @throws IllegalArgumentException if the line or the column is below one
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ExternDeclaration {
            Objects.requireNonNull(file, "file");
            Objects.requireNonNull(name, "name");
            AuditRowText.position(line, "line");
            AuditRowText.position(column, "column");
        }

        /**
         * Returns one bounded line with the file, the position and the function name.
         *
         * @return the text of the row
         */
        @NotNull
        @Override
        public String toString() {
            return "ExternDeclaration[" + AuditRowText.file(this.file) + ':' + this.line + ':' + this.column + ", "
                    + AuditRowText.bounded(this.name) + (this.isVolatile ? ", volatile" : "")
                    + (this.bound ? ", bound" : "") + (this.used ? ", used" : "") + ']';
        }
    }

    /**
     * Describes one symbol a file reads.
     *
     * @param file the reading file
     * @param name the symbol name
     * @param origin where the visible definition comes from, or {@code null} when the symbol is undefined
     * @param defined whether the symbol is defined for this file
     * @param value the value as {@link Boolean}, {@link Long} or {@link String}, or {@code null} when the symbol is
     *              undefined or masked
     * @param masked whether a secret key references the symbol in any file
     * @param condition whether a condition or an {@code #ifdef} reads it
     * @param reference whether a value references it as {@code ${NAME}}
     * @param script whether a script body reads it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record SymbolRead(@NotNull XiniFile file,
                      @NotNull String name,
                      XiniSymbols.@Nullable Origin origin,
                      boolean defined,
                      @Nullable Object value,
                      boolean masked,
                      boolean condition,
                      boolean reference,
                      boolean script) {

        /**
         * Validates the row.
         *
         * @throws NullPointerException if {@code file} or {@code name} is {@code null}
         * @throws IllegalArgumentException if a {@code value} is given for a masked symbol or for one that is not
         *         defined
         */
        @SuppressWarnings("RequireJavadocComplete")
        public SymbolRead {
            Objects.requireNonNull(file, "file");
            Objects.requireNonNull(name, "name");
            if (value != null && (masked || !defined)) {
                throw new IllegalArgumentException("a masked or undefined symbol has no value");
            }
        }

        /**
         * Compares all components; enum constants by identity.
         *
         * @param other the object to compare with
         * @return whether {@code other} is a row with equal components
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other instanceof final SymbolRead that && Objects.equals(this.file, that.file)
                    && Objects.equals(this.name, that.name) && this.origin == that.origin
                    && this.defined == that.defined && Objects.equals(this.value, that.value)
                    && this.masked == that.masked && this.condition == that.condition
                    && this.reference == that.reference && this.script == that.script;
        }

        /**
         * Returns a hash code that is stable across runs.
         *
         * @return the hash code of the components, the origin by its ordinal
         */
        @Override
        public int hashCode() {
            return Objects.hash(this.file, this.name, AuditRowText.ordinal(this.origin), this.defined, this.value,
                    this.masked, this.condition, this.reference, this.script);
        }

        /**
         * Returns one bounded line with the file, the symbol name and where it is read; never the value.
         *
         * @return the text of the row
         */
        @NotNull
        @Override
        public String toString() {
            return "SymbolRead[" + AuditRowText.file(this.file) + ", " + AuditRowText.bounded(this.name) + ", "
                    + (this.defined ? String.valueOf(this.origin) : "undefined") + (this.masked ? ", masked" : "")
                    + (this.condition ? ", condition" : "") + (this.reference ? ", reference" : "")
                    + (this.script ? ", script" : "") + ']';
        }
    }

    /**
     * Describes one key whose value references a symbol.
     *
     * @param file the file of the key
     * @param path the key
     * @param symbol the referenced symbol name
     * @param line one-based line of the key
     * @param column one-based column of the key, in code points
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record SymbolReference(@NotNull XiniFile file,
                           @NotNull XiniPath path,
                           @NotNull String symbol,
                           int line,
                           int column) {

        /**
         * Validates the row.
         *
         * @throws NullPointerException if {@code file}, {@code path} or {@code symbol} is {@code null}
         * @throws IllegalArgumentException if the line or the column is below one
         */
        @SuppressWarnings("RequireJavadocComplete")
        public SymbolReference {
            Objects.requireNonNull(file, "file");
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(symbol, "symbol");
            AuditRowText.position(line, "line");
            AuditRowText.position(column, "column");
        }

        /**
         * Returns one bounded line with the file, the position, the key and the symbol name.
         *
         * @return the text of the row
         */
        @NotNull
        @Override
        public String toString() {
            return "SymbolReference[" + AuditRowText.file(this.file) + ':' + this.line + ':' + this.column + ", "
                    + AuditRowText.optional(this.path) + " -> " + AuditRowText.bounded(this.symbol) + ']';
        }
    }

    /**
     * Describes one key that a file of higher rank overrides.
     *
     * @param path the overridden key
     * @param overridden the file whose definition loses
     * @param overriddenLine one-based line of the losing definition
     * @param overriding the file whose definition wins
     * @param line one-based line of the winning definition
     * @param column one-based column of the winning definition, in code points
     * @param mode the effective script mode of the overriding file
     * @param script whether the winning definition is a script site
     * @param permitted whether the override is allowed; a refused one is reported in the diagnostics
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record OverrideEdge(@NotNull XiniPath path,
                        @NotNull XiniFile overridden,
                        int overriddenLine,
                        @NotNull XiniFile overriding,
                        int line,
                        int column,
                        @NotNull ScriptMode mode,
                        boolean script,
                        boolean permitted) {

        /**
         * Validates the row.
         *
         * @throws NullPointerException if {@code path}, {@code overridden}, {@code overriding} or {@code mode} is
         *         {@code null}
         * @throws IllegalArgumentException if a line or the column is below one
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OverrideEdge {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(overridden, "overridden");
            AuditRowText.position(overriddenLine, "overriddenLine");
            Objects.requireNonNull(overriding, "overriding");
            AuditRowText.position(line, "line");
            AuditRowText.position(column, "column");
            Objects.requireNonNull(mode, "mode");
        }

        /**
         * Compares all components; enum constants by identity.
         *
         * @param other the object to compare with
         * @return whether {@code other} is a row with equal components
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other instanceof final OverrideEdge that && Objects.equals(this.path, that.path)
                    && Objects.equals(this.overridden, that.overridden) && this.overriddenLine == that.overriddenLine
                    && Objects.equals(this.overriding, that.overriding) && this.line == that.line
                    && this.column == that.column && this.mode == that.mode && this.script == that.script
                    && this.permitted == that.permitted;
        }

        /**
         * Returns a hash code that is stable across runs.
         *
         * @return the hash code of the components, the mode by its ordinal
         */
        @Override
        public int hashCode() {
            return Objects.hash(this.path, this.overridden, this.overriddenLine, this.overriding, this.line,
                    this.column, AuditRowText.ordinal(this.mode), this.script, this.permitted);
        }

        /**
         * Returns one bounded line with the key, both definitions and whether the override is permitted.
         *
         * @return the text of the row
         */
        @NotNull
        @Override
        public String toString() {
            return "OverrideEdge[" + AuditRowText.optional(this.path) + ", " + AuditRowText.file(this.overridden)
                    + ':' + this.overriddenLine + " <- " + AuditRowText.file(this.overriding) + ':' + this.line
                    + ':' + this.column + ", " + this.mode + (this.script ? ", script" : "")
                    + (this.permitted ? "" : ", refused") + ']';
        }
    }
}
