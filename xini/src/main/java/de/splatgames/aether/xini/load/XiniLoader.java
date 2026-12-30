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

package de.splatgames.aether.xini.load;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.audit.XiniAudit;
import de.splatgames.aether.xini.exception.XiniCancelledException;
import de.splatgames.aether.xini.exception.XiniLoadException;
import de.splatgames.aether.xini.host.XiniHostOptions;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.schema.UnknownKeys;
import de.splatgames.aether.xini.schema.XiniSchema;
import de.splatgames.aether.xini.store.XiniSaveOptions;
import de.splatgames.aether.xini.store.XiniWritePolicy;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * Loads independent configurations with one immutable set of options.
 *
 * <p>A loader is reusable. Each call creates its own resolver snapshot and evaluator and reads the source again. Files
 * default to UTF-8 when no byte-order mark selects UTF-8, UTF-16 or UTF-32. INI section names are opaque by default.
 * Model limits allow 1,048,576 encoded bytes per file, 100,000 keys and 10,000,000 load steps.
 *
 * <h2>Reuse</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=facadeLoaderReuse :
 * final XiniLoader loader = Xini.loader().build();
 * return List.of(loader.load(XiniSource.text("a.ini", "k = one\n")).getString("k"),
 *         loader.load(XiniSource.text("b.ini", "k = two\n")).getString("k"));
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Errors</h2>
 * A load with warnings succeeds. Any error, unreadable or missing root, truncation, oversize input or decoding failure
 * throws {@link XiniLoadException}; no {@link java.io.IOException} appears in the API.
 *
 * <h2>Thread safety</h2>
 * Built loaders are immutable and thread-safe. Builders are mutable, confined to one thread and not synchronized.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface XiniLoader {

    /**
     * Loads a path from the default file system.
     *
     * @param file path resolved at the start of this call
     * @return a new loaded configuration
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the path belongs to another file system
     * @throws XiniLoadException if loading reports an error or incomplete snapshot
     * @throws XiniCancelledException if the token of the host options cancels the load
     */
    @NotNull
    @Blocking
    XiniConfig load(@NotNull final Path file);

    /**
     * Loads a source created by {@link XiniSource}.
     *
     * @param source source descriptor
     * @return a new loaded configuration
     * @throws NullPointerException if {@code source} is {@code null}
     * @throws IllegalArgumentException if another implementation supplied the source
     * @throws XiniLoadException if loading reports an error or incomplete snapshot
     * @throws XiniCancelledException if the token of the host options cancels the load
     */
    @NotNull
    @Blocking
    XiniConfig load(@NotNull final XiniSource source);

    /**
     * Loads a path and returns reported input failures as diagnostics.
     *
     * @param file path resolved at the start of this call
     * @return loaded configuration or diagnostic failure
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the path belongs to another file system
     * @throws XiniCancelledException if the token of the host options cancels the load
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    XiniLoadResult tryLoad(@NotNull final Path file);

    /**
     * Loads a facade-created source and returns reported input failures as diagnostics.
     *
     * @param source source descriptor
     * @return loaded configuration or diagnostic failure
     * @throws NullPointerException if {@code source} is {@code null}
     * @throws IllegalArgumentException if another implementation supplied the source
     * @throws XiniCancelledException if the token of the host options cancels the load
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    XiniLoadResult tryLoad(@NotNull final XiniSource source);

    /**
     * Audits a path: tells what the configuration contains and would do, without running anything.
     *
     * <p>The audit uses this loader's resolvers, roots, limits, symbols, charset, profile, level and script policy,
     * ignores its schema and runs no script. Bad input, an unreadable root, errors and limits never throw; they are
     * reported in {@link XiniAudit#diagnostics()}.
     *
     * @param file path resolved at the start of this call
     * @return the audit
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the path belongs to another file system
     * @see Xini#audit(Path)
     */
    @ApiStatus.Experimental
    @NotNull
    @Blocking
    @CheckReturnValue
    XiniAudit audit(@NotNull final Path file);

    /**
     * Audits a facade-created source: tells what the configuration contains and would do, without running anything.
     *
     * <p>The audit uses this loader's resolvers, roots, limits, symbols, charset, profile, level and script policy,
     * ignores its schema and runs no script. Bad input, an unreadable root, errors and limits never throw; they are
     * reported in {@link XiniAudit#diagnostics()}.
     *
     * @param source source descriptor
     * @return the audit
     * @throws NullPointerException if {@code source} is {@code null}
     * @throws IllegalArgumentException if another implementation supplied the source
     * @see Xini#audit(XiniSource)
     */
    @ApiStatus.Experimental
    @NotNull
    @Blocking
    @CheckReturnValue
    XiniAudit audit(@NotNull final XiniSource source);

    /**
     * Returns an independent builder preset with this loader's settings.
     *
     * @return a new mutable builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    Builder toBuilder();

    /**
     * Builds immutable loaders and can perform a one-shot load.
     *
     * <p>The last call for an option wins. A build copies current settings, so later mutations do not affect a built
     * loader. The initial charset is UTF-8 and INI section names remain opaque.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.NonExtendable
    @CheckReturnValue
    interface Builder {

        /**
         * Forces the language level of the root source.
         *
         * <p>The forced level overrides marker and extension detection, including the XINI level implied by unnamed
         * text. Included files still select their own level. A builder cannot return to automatic detection; create a
         * new builder when automatic detection is required.
         *
         * @param level forced root level
         * @return this builder
         * @throws NullPointerException if {@code level} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        Builder level(@NotNull final XiniLevel level);

        /**
         * Selects whether extension-selected XINI files require an explicit version marker.
         *
         * <p>When required, a {@code .xini} file without a marker reports {@code XINI0006} instead of the ordinary
         * {@code XINI0005} warning. A level forced by {@link #level(XiniLevel)} or by the source is unaffected.
         *
         * @param required whether extension-selected XINI requires a marker
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        Builder requireVersionMarker(final boolean required);

        /**
         * Selects the compatibility profile used for INI-level files.
         *
         * <p>The default is {@link XiniProfile#INI_1}. The profile has no effect on XINI-level files.
         *
         * @param profile INI compatibility profile
         * @return this builder
         * @throws NullPointerException if {@code profile} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        Builder profile(@NotNull final XiniProfile profile);

        /**
         * Splits INI section names at one visible character.
         *
         * <p>The option never splits keys and has no effect at XINI level.
         * <!-- @formatter:off -->
         * {@snippet lang=java id=facadeIniSections :
         * final XiniConfig opaque = Xini.load(XiniSource.text("app.ini", "[server.tls]\ncert = c\n"));
         * final XiniConfig split = Xini.loader().iniSectionSeparator('.').load(
         *         XiniSource.text("app.ini", "[server.tls]\ncert = c\n"));
         * return List.of(opaque.getString("\"server.tls\".cert"), split.getString("server.tls.cert"));
         * }
         * <!-- @formatter:on -->
         *
         * @param separator visible Unicode scalar character
         * @return this builder
         * @throws IllegalArgumentException if the character is a surrogate, space, tab or ISO control character
         */
        @NotNull
        @Contract("_ -> this")
        Builder iniSectionSeparator(final char separator);

        /**
         * Selects the fallback charset for bytes without a byte-order mark.
         *
         * <p>A detected mark still selects its Unicode encoding. This option applies to disk, byte-array and
         * memory-file sources, but not to Java text sources, which the facade encodes and decodes as UTF-8.
         *
         * @param charset fallback charset
         * @return this builder
         * @throws NullPointerException if {@code charset} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        Builder charset(@NotNull final Charset charset);

        /**
         * Replaces the file-system jail with one directory.
         *
         * <p>The path becomes absolute and normalized immediately and is resolved to its current real path for every
         * load. Once a replacement jail is selected, a disk root outside this directory and all directories added by
         * {@link #allowRoot(Path)} is refused with {@code XINI1405}. There is no option that removes the jail; an
         * absolute include is admitted exactly when its target is below a granted root.
         *
         * @param directory replacement jail on the default file system
         * @return this builder
         * @throws NullPointerException if {@code directory} is {@code null}
         * @throws IllegalArgumentException if the path belongs to another file system
         */
        @NotNull
        @Contract("_ -> this")
        Builder root(@NotNull final Path directory);

        /**
         * Adds an allowed file-system root.
         *
         * <p>The path becomes absolute and normalized immediately and is resolved to its current real path for every
         * load. Repeating the same normalized spelling has no effect. Absolute includes are admitted only below the
         * replacement jail or an allowed root; the jail cannot be disabled.
         *
         * @param directory additional root on the default file system
         * @return this builder
         * @throws NullPointerException if {@code directory} is {@code null}
         * @throws IllegalArgumentException if the path belongs to another file system
         */
        @NotNull
        @Contract("_ -> this")
        Builder allowRoot(@NotNull final Path directory);

        /**
         * Adds a class-path include member rooted at an anchor class's package.
         *
         * <p>A member answers the includes of the files its own loader has, below its prefix; a file on disk, in a
         * memory set, or in another class-path member never takes a missing include from it. It answers the includes
         * of a text, byte-array, or stream root only when it is the one include member of the loader; with several,
         * those includes are {@code XINI1423}. A root is looked up in the members in call order, after the disk jail
         * and the memory sets.
         * Repeating the same anchor has no effect. The member never scans or lists its package.
         *
         * <!-- @formatter:off -->
         * {@snippet lang=java id=facadeClasspathInclude :
         * final XiniLoader loader = Xini.loader().resources(LoadExamples.class).build();
         * final XiniConfig config = loader.load(XiniSource.text("root.xini",
         *         "#xini 1\n#include 'defaults.xini'\n"));
         * return config.getString("server.host");
         * }
         * <!-- @formatter:on -->
         *
         * @param anchor class or interface through which resources are accessed
         * @return this builder
         * @throws NullPointerException if {@code anchor} is {@code null}
         * @throws IllegalArgumentException if {@code anchor} is primitive or an array
         */
        @NotNull
        @Contract("_ -> this")
        Builder resources(@NotNull final Class<?> anchor);

        /**
         * Adds a class-path include member rooted below an explicit loader prefix.
         *
         * <p>A member answers the includes of the files its own loader has, below its prefix; a file on disk, in a
         * memory set, or in another class-path member never takes a missing include from it. It answers the includes
         * of a text, byte-array, or stream root only when it is the one include member of the loader; with several,
         * those includes are {@code XINI1423}. A root is looked up in the members in call order, after the disk jail
         * and the memory sets.
         * Repeating the same loader identity and normalized prefix has no effect. The member never scans or lists the
         * loader.
         *
         * @param loader class loader used for resource access
         * @param prefix slash-separated member root, possibly empty
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code prefix} contains an empty, dot or parent segment, backslash or NUL
         */
        @NotNull
        @Contract("_, _ -> this")
        Builder resources(@NotNull final ClassLoader loader, @NotNull final String prefix);

        /**
         * Adds a live in-memory include member.
         *
         * <p>A set answers the includes of its own files; a file on disk or in another member never takes a missing
         * include from it. It answers the includes of a text, byte-array, or stream root only when it is the one
         * include member of the loader; with several, those includes are {@code XINI1423}. A root is looked up in the
         * sets in call order, after the disk jail and before class-path members. Two sets of one load should not share
         * a file name: a load reads each file from one set, and the second set that answers the name is
         * {@code XINI1423}. Repeating the identical set has no effect. A built loader retains the set itself
         * and observes its current immutable snapshot on every load.
         *
         * @param files live thread-safe memory set
         * @return this builder
         * @throws NullPointerException if {@code files} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        Builder files(@NotNull final XiniMemoryFiles files);

        /**
         * Replaces every finite syntax, loading, script and report limit.
         *
         * <p>The default is {@link XiniLimits#defaults()}. The error limit caps the returned report but does not stop
         * model loading. Script budgets apply separately to each top-level computed-value evaluation.
         *
         * @param limits complete facade limit set
         * @return this builder
         * @throws NullPointerException if {@code limits} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        Builder limits(@NotNull final XiniLimits limits);

        /**
         * Defines a host boolean symbol with value {@code true}.
         *
         * <p>String, integer and boolean symbols can jointly select configuration branches.
         * <!-- @formatter:off -->
         * {@snippet lang=java id=facadeHostSymbols :
         * final XiniConfig config = Xini.loader()
         *         .define("ENV", "production")
         *         .define("WORKERS", 8)
         *         .load(XiniSource.text("""
         *                 #xini 1
         *                 #if ENV == "production" && WORKERS >= 8
         *                 size = 64
         *                 #else
         *                 size = 1
         *                 #endif
         *                 """));
         * return config.getInt("size");
         * }
         * <!-- @formatter:on -->
         *
         * @param name valid condition symbol name
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         * @throws IllegalArgumentException if {@code name} is invalid
         */
        @NotNull
        @Contract("_ -> this")
        Builder define(@NotNull final String name);

        /**
         * Defines a host string symbol.
         *
         * <p>A later definition of the same name replaces the earlier one. Host definitions may replace built-in names.
         * The value is never included in the loader's string representation.
         *
         * @param name valid condition symbol name
         * @param value well-formed string value
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if the name is invalid or the value is malformed UTF-16
         */
        @NotNull
        @Contract("_, _ -> this")
        Builder define(@NotNull final String name, @NotNull final String value);

        /**
         * Defines a host string symbol of one character.
         *
         * <p>This is {@link #define(String, String)} of {@code String.valueOf(value)}: a {@code char} never becomes an
         * integer symbol.
         *
         * @param name valid condition symbol name
         * @param value character; an unpaired surrogate is refused
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         * @throws IllegalArgumentException if the name is invalid or the value is malformed UTF-16
         * @since 0.2.0
         */
        @NotNull
        @Contract("_, _ -> this")
        default Builder define(@NotNull final String name, final char value) {
            return this.define(name, String.valueOf(value));
        }

        /**
         * Defines a host integer symbol.
         *
         * @param name valid condition symbol name
         * @param value signed integer value
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         * @throws IllegalArgumentException if {@code name} is invalid
         */
        @NotNull
        @Contract("_, _ -> this")
        Builder define(@NotNull final String name, final long value);

        /**
         * Defines a host boolean symbol.
         *
         * @param name valid condition symbol name
         * @param value boolean value
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         * @throws IllegalArgumentException if {@code name} is invalid
         */
        @NotNull
        @Contract("_, _ -> this")
        Builder define(@NotNull final String name, final boolean value);

        /**
         * Defines a map of host symbols atomically.
         *
         * <p>Accepted values are {@link String}, {@link Character}, {@link Long}, {@link Integer}, {@link Short},
         * {@link Byte} and {@link Boolean}. Each defines what {@code define} with that argument defines: a character
         * a string, and the four integer types an integer. Every entry is
         * validated before any definition is changed. Later entries and later calls replace earlier definitions.
         *
         * @param symbols symbol names mapped to supported non-null values
         * @return this builder
         * @throws NullPointerException if the map, a key or a value is {@code null}
         * @throws IllegalArgumentException if a name or string is malformed, or a value has an unsupported type
         */
        @NotNull
        @Contract("_ -> this")
        Builder defines(@NotNull final Map<String, ?> symbols);

        /**
         * Allows named environment variables to define string condition symbols at load time.
         *
         * <p>Names are validated immediately, but values are read separately for every load. An unset or malformed
         * value defines nothing; a set value replaces a builder definition with the same name. Silence grants no
         * environment access. Environment values never appear in diagnostics, exceptions or string representations.
         *
         * @param names valid symbol and environment-variable names
         * @return this builder
         * @throws NullPointerException if the array or an element is {@code null}
         * @throws IllegalArgumentException if a name is not a valid symbol name
         */
        @NotNull
        @Contract("_ -> this")
        Builder defineFromEnvironment(@NotNull final String... names);

        /**
         * Allows files to replace or remove selected host symbols.
         *
         * <p>A mark without a host or built-in definition has no effect. A refused lower-layer value is never selected.
         *
         * @param names valid symbol names to mark as overridable
         * @return this builder
         * @throws NullPointerException if the array or an element is {@code null}
         * @throws IllegalArgumentException if a name is invalid
         */
        @NotNull
        @Contract("_ -> this")
        Builder overridableSymbols(@NotNull final String... names);

        /**
         * Selects the fallback script ceiling.
         *
         * <p>The default is {@link ScriptMode#DENY}. A file must still request a mode with {@code #scripts}; silence by
         * either the file or this builder denies script execution.
         * <!-- @formatter:off -->
         * {@snippet lang=java id=facadeScriptGrants :
         * final XiniLoader loader = Xini.loader()
         *         .scripts(ScriptMode.DENY)
         *         .scriptsForModule("app.main", ScriptMode.TEXT)
         *         .build();
         * return loader.toString().contains("scripts=DENY")
         *         && loader.toString().contains("scriptsForModule=1");
         * }
         * <!-- @formatter:on -->
         *
         * @param ceiling maximum fallback mode
         * @return this builder
         * @throws NullPointerException if {@code ceiling} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        Builder scripts(@NotNull final ScriptMode ceiling);

        /**
         * Hands the loader the script policy of the host: its ceiling and what the scripts of every load may use.
         *
         * <p>The ceiling of the policy is the fallback, as by {@link #scripts(ScriptMode)};
         * {@link #scriptsBelow(Path, ScriptMode)} and {@link #scriptsForModule(String, ScriptMode)} still lower it. The
         * grants - host functions, clock, random numbers and environment variables - apply to every file of a load
         * whose effective mode is {@code allow}, and a declaration the policy does not grant is an error of the load.
         * {@link #scripts(ScriptMode)} is the same as a policy without grants: {@link ScriptPolicy#deny()},
         * {@link ScriptPolicy#text()} or {@code ScriptPolicy.allow().build()}. Of the two forms the last call wins.
         * Without either call the ceiling is {@link ScriptMode#DENY}, and nothing is granted.
         *
         * <p>The loader keeps the policy by reference and never names a function, a variable or a value of it in
         * the {@code toString} of the loader.
         * <!-- @formatter:off -->
         * {@snippet lang=java id=facadeScriptPolicy :
         * final ScriptPolicy policy = ScriptPolicy.allow()
         *         .function(HostSignature.of("twice", FunctionResultType.of(XiniType.LONG), XiniType.LONG),
         *                 call -> HostResult.of(XiniValue.of(call.getLong(0) * 2L)))
         *         .build();
         * final XiniConfig config = Xini.loader().scripts(policy).load(XiniSource.text("""
         *         #xini 1
         *         #scripts allow
         *         script {
         *           extern fn twice(x: long) -> long;
         *         }
         *         base: long = 21
         *         doubled: long = ${ host::twice(self.base) }
         *         """));
         * return config.getLong("doubled");
         * }
         * <!-- @formatter:on -->
         *
         * @param policy policy of the host
         * @return this builder
         * @throws NullPointerException if {@code policy} is {@code null}
         * @see ScriptPolicy
         */
        @NotNull
        @Contract("_ -> this")
        @ApiStatus.Experimental
        Builder scripts(@NotNull final ScriptPolicy policy);

        /**
         * Hands the loader the factory that makes the executor of the scripts of every load.
         *
         * <p>The factory is called once for every load and every reload that has scripts to run, with the compiled
         * scripts and the policy of {@link #scripts(ScriptPolicy)}, and never for a read; saves and live writes reuse
         * the executor of their state. The loader never closes an executor the factory made. A later call replaces an
         * earlier factory. Without this call scripts run in the process, as by
         * {@link ScriptExecutorFactory#inProcess()}.
         *
         * <p>A factory that names a {@link ScriptExecutorFactory#policy() policy} of its own, as one that runs scripts
         * in another process does, decides the policy: the loader adopts its grants, signatures and ceiling, and a
         * policy or mode given to this builder as well must grant the same, or {@link #build()} refuses.
         *
         * @param factory executor factory of the host
         * @return this builder
         * @throws NullPointerException if {@code factory} is {@code null}
         * @see ScriptExecutorFactory
         */
        @NotNull
        @Contract("_ -> this")
        @ApiStatus.Experimental
        Builder executor(@NotNull final ScriptExecutorFactory factory);

        /**
         * Adds or replaces the script ceiling for disk files below one directory.
         *
         * <p>The absolute normalized spelling is stored immediately and made real separately for every load, so a
         * changed symbolic-link target changes the grant. The deepest matching directory wins. Class-path and memory
         * resources use the fallback ceiling instead.
         *
         * @param directory directory on the default file system
         * @param ceiling maximum mode below the directory
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if the path uses another file system or more than 1,024 grants are added
         */
        @NotNull
        @Contract("_, _ -> this")
        Builder scriptsBelow(@NotNull final Path directory, @NotNull final ScriptMode ceiling);

        /**
         * Adds or replaces the ceiling for the files of one module.
         *
         * <p>The name is the files' own {@code #module} claim. This grant applies to the files of the module: its only
         * file, or its {@code module.xini} and the files that it includes as parts. It can lower, but never raise, the
         * answer from {@link #scripts(ScriptMode)} or {@link #scriptsBelow(Path, ScriptMode)}. A name claimed by files
         * that are not one module receives {@link ScriptMode#DENY} wherever this builder grants it.
         *
         * @param module valid module name claimed by a file, or the name of a module of the standard library such as
         *               {@code xini.checks}
         * @param ceiling maximum mode for the files of the module
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if the name is invalid or more than 1,024 module grants are added
         */
        @NotNull
        @Contract("_, _ -> this")
        Builder scriptsForModule(@NotNull final String module, @NotNull final ScriptMode ceiling);

        /**
         * Selects the host policy used to choose a target file for persistent live writes.
         *
         * <p>The default writes an existing key to its defining file. It places an insertion in the highest-ranked
         * writable file that declares the exact section, or in the root file when no such declaration exists. The
         * policy runs while a write is serialized and must not call back into the same configuration. A loader copies
         * the policy reference; equality and string summaries use the policy's own stable value semantics.
         *
         * @param policy persistent write-target policy
         * @return this builder
         * @throws NullPointerException if {@code policy} is {@code null}
         */
        @NotNull
        @ApiStatus.Experimental
        @Contract("_ -> this")
        Builder writePolicy(@NotNull final XiniWritePolicy policy);

        /**
         * Selects how the configurations of this loader save when a call names no options.
         *
         * <p>The options apply to {@link XiniConfig#save()}, {@link XiniConfig#trySave()},
         * {@link XiniConfig#previewSave()} and {@link XiniConfig#saveTo(Path)}. The default is
         * {@link XiniSaveOptions#defaults()}.
         *
         * @param options save options
         * @return this builder
         * @throws NullPointerException if {@code options} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        Builder saveOptions(@NotNull final XiniSaveOptions options);

        /**
         * Selects the executor that runs the change listeners of every configuration this loader creates.
         *
         * <p>By default a notification runs on the thread that published the change, after its write completed, or on
         * the thread that is already delivering for the same configuration. With an executor, publishing submits a
         * task when none is under way for the configuration; that task delivers every waiting change, one at a time
         * and in publication order, whatever number of threads the executor has.
         *
         * <p>The executor has to run or reject every task. A task it drops silently stops the notifications of that
         * configuration for good. When {@link Executor#execute(Runnable)} throws, the write still succeeds, the
         * exception goes to the uncaught-exception handler of the writing thread, and the changes wait. Every further
         * write, even one that changes nothing, submits a task again, which delivers them in order or is rejected like
         * the first. A change that another thread publishes during a rejected submission is submitted once more at
         * once; if that is rejected too, it waits like the others. The number of waiting changes is not limited: an
         * executor that is shut down while the configuration is still written lets them pile up. The loader neither
         * starts nor stops the executor.
         *
         * @param executor executor for delivery tasks
         * @return this builder
         * @throws NullPointerException if {@code executor} is {@code null}
         * @see XiniConfig#onChange(de.splatgames.aether.xini.event.XiniChangeListener)
         */
        @NotNull
        @Contract("_ -> this")
        Builder listenerExecutor(@NotNull final Executor executor);

        /**
         * Hands the loader settings that are stated in Aether Nodes types: resolvers and a cancellation token.
         *
         * <p>The options replace those of an earlier call as a whole. Their resolvers are asked after every other
         * resolver, after {@link #resources(Class)} as well, in the order they were appended, for a root and for the
         * includes of the files that no memory set, class-path member or disk root of the loader has. The includes of a
         * text root go to them only when one host resolver is the one include member of the loader. A file one of them
         * supplies is never written, and a write to one of its keys is refused with
         * {@link de.splatgames.aether.xini.store.XiniWritability#SOURCE_IS_RESOURCE}. Their token cancels a load, a
         * reload and a save, which then throw {@link de.splatgames.aether.xini.exception.XiniCancelledException}; it is
         * never observed by reads. Without this call there is no host resolver and nothing cancels.
         *
         * @param options settings of the host
         * @return this builder
         * @throws NullPointerException if {@code options} is {@code null}
         * @see XiniHostOptions
         */
        @NotNull
        @Contract("_ -> this")
        @ApiStatus.Experimental
        Builder host(@NotNull final XiniHostOptions options);

        /**
         * Selects whether refused overrides are reported as warnings instead of errors.
         *
         * <p>When enabled, the three diagnostics for overrides refused by the lower layer are lowered to warnings after
         * model evaluation and the load continues with the lower value. Winner selection is unchanged: the refused
         * value is never used. The default is {@code false}.
         *
         * @param lenient whether the three refused-override diagnostics are warnings
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        Builder lenientOverrides(final boolean lenient);

        /**
         * Makes {@code getString} refuse a key whose declared type is not {@code string}.
         *
         * <p>Without this option {@code getString} returns the text of any value that has one. With it,
         * {@code getString} and {@code findString} of a configuration, a section or a snapshot refuse a key declared
         * with a type annotation other than {@code string} or {@code string?}, and fail with {@code XINI5001}; a
         * fallback does not replace a refused value. A key without a declared type is read as before, so the reads of
         * an {@code INI}-level file never change. {@code lenient().getString}, binding, {@code get} with a class and
         * the list and map accessors are not affected. The option cannot be taken back on one builder.
         *
         * @return this builder
         * @throws UnsupportedOperationException if the implementation does not support the option
         * @since 0.2.0
         */
        @NotNull
        @Contract("-> this")
        default Builder strictStrings() {
            throw new UnsupportedOperationException("this loader builder does not support strictStrings()");
        }

        /**
         * Registers an application record for the quantities of one named type.
         *
         * <p>The record has exactly one component of type {@code byte}, {@code short}, {@code int}, {@code long} or
         * {@link java.math.BigInteger}, which receives the count in base units. Every configuration of the loader then
         * reads the class wherever a class is asked for: {@code get}, {@code find}, {@code tryGet}, {@code getList},
         * {@code getMap}, and binding as a component, inside {@code Optional}, {@code List} and
         * {@code Map<String, R>}. Binding options that name the class themselves, such as
         * {@link de.splatgames.aether.xini.bind.BindOptions#withQuantity(String, Class)}, win. A section is never bound
         * into a registered class.
         *
         * <p>A file need not declare the type, and a type the file declares need not be registered. Only the name is
         * compared, not the units, so the count is in the base unit of the file. A load fails with {@code XINI5056}
         * for every declaration of the name whose base type the component cannot hold; this check also runs on reload
         * and before a save, with and without a schema, and a schema is not checked when it fails.
         * <!-- @formatter:off -->
         * {@snippet lang=java id=quantityRegistration :
         * final XiniConfig config = Xini.loader()
         *         .quantity("Ticks", Ticks.class)
         *         .load(XiniSource.text("wave.xini", """
         *                 #xini 1
         *                 unit Ticks: long { t = 1, sec = 20t }
         *                 respawn: Ticks = 3sec
         *                 delays: List<Ticks> = [1sec, 40t]
         *                 """));
         * final Ticks respawn = config.get("respawn", Ticks.class);
         * final List<Ticks> delays = config.getList("delays", Ticks.class);
         * return List.of(respawn.count(), delays.get(0).count(), delays.get(1).count());
         * }
         * <!-- @formatter:on -->
         *
         * @param <T> record type
         * @param typeName name of the quantity type, as in {@code unit Ticks: long}
         * @param recordType record class, reachable with {@link java.lang.invoke.MethodHandles#publicLookup()}
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if the text cannot name a quantity type; the record has not exactly one
         *                                  component of an accepted type; the class, its constructor or its accessor is
         *                                  not reachable; the name or the class is registered already, even with the
         *                                  same partner; or 1,024 records are registered; the builder is then
         *                                  unchanged
         */
        @NotNull
        @Contract("_, _ -> this")
        <T extends Record> Builder quantity(@NotNull final String typeName, @NotNull final Class<T> recordType);

        /**
         * Registers an application record, reached with a given lookup, for the quantities of one named type.
         *
         * <p>It behaves as {@link #quantity(String, Class)}, except that the record's constructor and accessor are
         * looked up with {@code lookup}; {@code MethodHandles.lookup()} of a class in the record's package reaches a
         * package-private record.
         *
         * @param <T> record type
         * @param typeName name of the quantity type
         * @param recordType record class
         * @param lookup lookup that reaches the canonical constructor and the accessor
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException as {@link #quantity(String, Class)} describes; the builder is then unchanged
         */
        @NotNull
        @Contract("_, _, _ -> this")
        <T extends Record> Builder quantity(@NotNull final String typeName, @NotNull final Class<T> recordType,
                                            @NotNull final java.lang.invoke.MethodHandles.Lookup lookup);

        /**
         * Replaces the typed schema validated after successful language checks.
         *
         * <p>A later call replaces the earlier schema. Validation errors become ordinary load diagnostics, and a load
         * with schema errors fails without publishing a configuration.
         *
         * <!-- @formatter:off -->
         * {@snippet lang=java id=schemaLoader :
         * final XiniKey<Integer> port = XiniKey.ofInt("server.port")
         *         .check(value -> value >= 1 && value <= 65_535, "be between 1 and 65535");
         * final XiniSchema schema = XiniSchema.of(port, XiniKey.ofString("server.host"));
         * final XiniLoadResult result = Xini.loader()
         *         .schema(schema)
         *         .unknownKeys(UnknownKeys.ERROR)
         *         .tryLoad(XiniSource.text("server.xini",
         *                 "#xini 1\n[server]\nhost = localhost\nport = 8080\n"));
         * return result.config().get(port);
         * }
         * <!-- @formatter:on -->
         *
         * @param schema immutable schema
         * @return this builder
         * @throws NullPointerException if {@code schema} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        Builder schema(@NotNull final XiniSchema schema);

        /**
         * Selects how an installed schema treats keys it does not declare.
         *
         * <p>The default is {@link UnknownKeys#ALLOW}. This option has no effect until a schema is installed. Record
         * binding has its own, stricter default: a key that no record component binds is the error {@code XINI5053}
         * unless {@link de.splatgames.aether.xini.bind.BindOptions} relax it.
         *
         * @param handling unknown-key policy
         * @return this builder
         * @throws NullPointerException if {@code handling} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        Builder unknownKeys(@NotNull final UnknownKeys handling);

        /**
         * Selects whether a load checks the documentation of its files.
         *
         * <p>The default is {@code false}: a load reads doc comments only as far as their placement, which is syntax,
         * and reports none of {@code XINI0103} and {@code XINI0120} to {@code XINI0128}. With {@code true}, a load
         * whose language checks report no error also checks the doc comments of every file at version {@code 1.1} or
         * later: links, tags, examples, limits and secrets. Its warnings join the result, and documentation that
         * repeats the value of a {@code secret} key fails the load with {@code XINI0127}. The check loads each example
         * as a file beside the documented one, at most 1,024 per check, and runs nothing;
         * {@link #lint(String, XiniLintLevel)} sets the levels of its lints.
         *
         * <p>The builders of this library all implement the check. A builder from elsewhere that does not override it
         * returns itself for {@code false} and refuses {@code true}, so that no load leaves out the check of secrets
         * without a word.
         *
         * @param check whether to check the documentation
         * @return this builder
         * @throws UnsupportedOperationException if {@code check} is {@code true} and the builder cannot check
         * @since 0.2.0
         */
        @NotNull
        @Contract("_ -> this")
        default Builder checkDocumentation(final boolean check) {
            if (check) {
                throw new UnsupportedOperationException("this builder cannot check documentation");
            }
            return this;
        }

        /**
         * Sets the level of one lint of the documentation check.
         *
         * <p>The lint is named by its name, such as {@code missing-docs}, or by its code, such as {@code XINI0128}.
         * The lints of the documentation check are {@code XINI0103}, {@code XINI0120} to {@code XINI0125} and
         * {@code XINI0128}. Their levels apply only when {@link #checkDocumentation(boolean)} turns the check on;
         * without it this call is accepted and changes nothing. A later call for the same lint, by name or by code,
         * replaces an earlier one, except that {@link XiniLintLevel#FORBID} stays: a later level for a forbidden lint
         * is ignored, as the command line lowers no lint that {@code -F} forbids. {@code missing-docs} is allowed by
         * default, the other lints warn.
         *
         * <p>{@code XINI0126}, documentation beyond a limit, and {@code XINI0127}, documentation that repeats a
         * secret, are no lints and have no level: this call fails for either of them with
         * {@link IllegalArgumentException}. {@code XINI0127} fails the load whenever the check runs, because it
         * keeps a secret out of the documentation.
         *
         * <p>The builders of this library all implement the levels. A builder from elsewhere that does not override
         * it refuses every level.
         *
         * @param lint name or code of the lint
         * @param level level to report it at
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code lint} names no lint of the documentation check
         * @throws UnsupportedOperationException if the builder cannot set lint levels
         * @since 0.2.0
         */
        @NotNull
        @Contract("_, _ -> this")
        default Builder lint(@NotNull final String lint, @NotNull final XiniLintLevel level) {
            throw new UnsupportedOperationException("this builder cannot set lint levels");
        }

        /**
         * Builds an immutable loader from copied settings.
         *
         * @return a new reusable loader
         * @throws IllegalStateException if the executor factory names a policy and the policy or mode given to this
         *                               builder grants something else; the message names the difference, never a
         *                               value
         */
        @NotNull
        @Contract(value = "-> new", pure = true)
        XiniLoader build();

        /**
         * Builds a loader and loads one path.
         *
         * @param file path resolved at the start of this call
         * @return a new loaded configuration
         * @throws NullPointerException if {@code file} is {@code null}
         * @throws IllegalArgumentException if the path belongs to another file system
         * @throws XiniLoadException if loading reports an error or incomplete snapshot
         */
        @NotNull
        @Blocking
        XiniConfig load(@NotNull final Path file);

        /**
         * Builds a loader and loads one source.
         *
         * @param source source descriptor
         * @return a new loaded configuration
         * @throws NullPointerException if {@code source} is {@code null}
         * @throws IllegalArgumentException if another implementation supplied the source
         * @throws XiniLoadException if loading reports an error or incomplete snapshot
         */
        @NotNull
        @Blocking
        XiniConfig load(@NotNull final XiniSource source);

        /**
         * Builds a loader, loads one path and returns input failures as diagnostics.
         *
         * @param file path resolved at the start of this call
         * @return loaded configuration or diagnostic failure
         * @throws NullPointerException if {@code file} is {@code null}
         * @throws IllegalArgumentException if the path belongs to another file system
         */
        @NotNull
        @Blocking
        @CheckReturnValue
        XiniLoadResult tryLoad(@NotNull final Path file);

        /**
         * Builds a loader, loads one source and returns input failures as diagnostics.
         *
         * @param source source descriptor
         * @return loaded configuration or diagnostic failure
         * @throws NullPointerException if {@code source} is {@code null}
         * @throws IllegalArgumentException if another implementation supplied the source
         */
        @NotNull
        @Blocking
        @CheckReturnValue
        XiniLoadResult tryLoad(@NotNull final XiniSource source);

        /**
         * Builds a loader and audits one path without running anything.
         *
         * @param file path resolved at the start of this call
         * @return the audit
         * @throws NullPointerException if {@code file} is {@code null}
         * @throws IllegalArgumentException if the path belongs to another file system
         * @see XiniLoader#audit(Path)
         */
        @ApiStatus.Experimental
        @NotNull
        @Blocking
        @CheckReturnValue
        XiniAudit audit(@NotNull final Path file);

        /**
         * Builds a loader and audits one source without running anything.
         *
         * @param source source descriptor
         * @return the audit
         * @throws NullPointerException if {@code source} is {@code null}
         * @throws IllegalArgumentException if another implementation supplied the source
         * @see XiniLoader#audit(XiniSource)
         */
        @ApiStatus.Experimental
        @NotNull
        @Blocking
        @CheckReturnValue
        XiniAudit audit(@NotNull final XiniSource source);
    }
}
