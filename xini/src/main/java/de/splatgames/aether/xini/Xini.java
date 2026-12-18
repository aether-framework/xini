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

package de.splatgames.aether.xini;

import de.splatgames.aether.xini.audit.XiniAudit;
import de.splatgames.aether.xini.exception.XiniLoadException;
import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.internal.render.CodeIndex;
import de.splatgames.aether.xini.internal.load.LoaderBuilder;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniSource;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Properties;

/**
 * Provides the first-step facade for loading XINI and INI configurations.
 *
 * <h2>Usage</h2>
 * A disk file loads with finite defaults and exposes values through typed lookup methods. The path becomes real when
 * the call begins; the returned configuration holds no open file handle.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=facadeLoadFile :
 * final XiniConfig config = Xini.load(file);
 * return config.getString("general.name");
 * }
 * <!-- @formatter:on -->
 *
 * <h2>INI section names</h2>
 * INI section names are opaque by default. A header {@code [server.tls]} therefore contributes one segment, and a key
 * below it is addressed with a quoted path segment. {@link XiniLoader.Builder#iniSectionSeparator(char)} opts into
 * splitting INI section names while leaving keys unchanged.
 *
 * <h2>Errors</h2>
 * A load with warnings succeeds. A missing or unreadable file, malformed content, exceeded limit or any other error
 * throws {@link XiniLoadException}. String access to an absent key throws {@link XiniMissingKeyException}. No operation
 * in this facade exposes {@link java.io.IOException}.
 *
 * <h2>Thread safety</h2>
 * The facade is stateless and thread-safe. Each load is independent.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Xini {

    /**
     * Prevents construction of the static facade.
     *
     * @throws AssertionError always
     */
    private Xini() {
        throw new AssertionError("no instances");
    }

    /**
     * Loads a path with default settings.
     *
     * @param file path on the default file system
     * @return a new loaded configuration
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the path belongs to another file system
     * @throws XiniLoadException if loading reports an error or incomplete snapshot
     */
    @NotNull
    @Blocking
    public static XiniConfig load(@NotNull final Path file) {
        return loader().build().load(Objects.requireNonNull(file, "file"));
    }

    /**
     * Loads a facade-created source with default settings.
     *
     * @param source source descriptor
     * @return a new loaded configuration
     * @throws NullPointerException if {@code source} is {@code null}
     * @throws IllegalArgumentException if another implementation supplied the source
     * @throws XiniLoadException if loading reports an error or incomplete snapshot
     */
    @NotNull
    @Blocking
    public static XiniConfig load(@NotNull final XiniSource source) {
        return loader().build().load(Objects.requireNonNull(source, "source"));
    }

    /**
     * Loads a path with default settings and returns input failures as diagnostics.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=facadeTryLoad :
     * final XiniLoadResult result = Xini.tryLoad(file);
     * if (result.hasErrors()) {
     *     return result.codes();
     * }
     * return List.of(result.config().getString("general.name"));
     * }
     * <!-- @formatter:on -->
     *
     * @param file path on the default file system
     * @return loaded configuration or diagnostic failure
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the path belongs to another file system
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    public static XiniLoadResult tryLoad(@NotNull final Path file) {
        return loader().build().tryLoad(Objects.requireNonNull(file, "file"));
    }

    /**
     * Loads a facade-created source with default settings and returns input failures as diagnostics.
     *
     * @param source source descriptor
     * @return loaded configuration or diagnostic failure
     * @throws NullPointerException if {@code source} is {@code null}
     * @throws IllegalArgumentException if another implementation supplied the source
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    public static XiniLoadResult tryLoad(@NotNull final XiniSource source) {
        return loader().build().tryLoad(Objects.requireNonNull(source, "source"));
    }

    /**
     * Parses unnamed text at XINI level with default settings.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=facadeParseText :
     * return Xini.parse("[server]\nport = 8080\n").getString("server.port");
     * }
     * <!-- @formatter:on -->
     *
     * @param text well-formed Java text encoded internally as UTF-8
     * @return a new loaded configuration
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} is not well-formed UTF-16
     * @throws XiniLoadException if parsing reports an error or incomplete snapshot
     */
    @NotNull
    public static XiniConfig parse(@NotNull final String text) {
        return load(XiniSource.text(Objects.requireNonNull(text, "text")));
    }

    /**
     * Parses unnamed text at XINI level and returns input failures as diagnostics.
     *
     * @param text well-formed Java text encoded internally as UTF-8
     * @return loaded configuration or diagnostic failure
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} is not well-formed UTF-16
     */
    @NotNull
    @CheckReturnValue
    public static XiniLoadResult tryParse(@NotNull final String text) {
        return tryLoad(XiniSource.text(Objects.requireNonNull(text, "text")));
    }

    /**
     * Audits a path with the default loader: tells what the configuration contains and would do, without running it.
     *
     * <p>Equivalent to {@code Xini.loader().build().audit(file)}. Bad input, an unreadable root, errors and limits
     * never throw; they are reported in {@link XiniAudit#diagnostics()}.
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
    public static XiniAudit audit(@NotNull final Path file) {
        return loader().build().audit(Objects.requireNonNull(file, "file"));
    }

    /**
     * Audits a facade-created source with the default loader: tells what the configuration contains and would do,
     * without running it.
     *
     * <p>Equivalent to {@code Xini.loader().build().audit(source)}. Under the default loader every file's effective
     * script mode is {@code deny}; the audit still lists the files, includes, symbols and secret paths, and it analyses
     * the scripts of every file that requests {@code allow} without running them. Bad input, an unreadable root,
     * errors and limits never throw; they are reported in {@link XiniAudit#diagnostics()}.
     *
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
    public static XiniAudit audit(@NotNull final XiniSource source) {
        return loader().build().audit(Objects.requireNonNull(source, "source"));
    }

    /**
     * Starts a mutable loader builder with UTF-8 and opaque INI section names.
     *
     * @return a new independent builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static XiniLoader.Builder loader() {
        return new LoaderBuilder();
    }

    /**
     * Finds the packaged Markdown explanation for an exact XINI diagnostic identifier.
     *
     * <p>The codes of {@link de.splatgames.aether.xini.diagnostic.XiniCodeCatalog#codes()} are indexed, script and
     * runtime codes included. Unknown identifiers, identifiers from another code space and XINI codes without an
     * explanation resource return {@code null}.
     *
     * @param code exact upper-case XINI identifier
     * @return Markdown explanation text, or {@code null}
     * @throws NullPointerException if {@code code} is {@code null}
     * @throws IllegalStateException if a packaged explanation is malformed or oversized
     */
    @Nullable
    public static String explain(@NotNull final String code) {
        return CodeIndex.explain(Objects.requireNonNull(code, "code"));
    }

    /**
     * Returns the implementation version embedded in the artifact.
     *
     * @return the unmodified Maven project version
     * @throws IllegalStateException if the embedded version resource is missing or unreadable
     */
    @NotNull
    public static String version() {
        try {
            return VersionHolder.VERSION;
        } catch (final ExceptionInInitializerError | NoClassDefFoundError exception) {
            throw new IllegalStateException("the XINI version resource is missing or unreadable", exception);
        }
    }

    /**
     * Initializes the version exactly once without affecting other facade operations.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class VersionHolder {

        /**
         * Version loaded from the one filtered resource.
         */
        @NotNull
        private static final String VERSION = read();

        /**
         * Prevents construction of the lazy holder.
         *
         * @throws AssertionError always
         */
        private VersionHolder() {
            throw new AssertionError("no instances");
        }

        /**
         * Reads the ISO-8859-1 properties resource beside the facade class.
         *
         * @return the non-null version property
         * @throws IllegalStateException if the resource or key is absent or reading fails
         */
        @NotNull
        private static String read() {
            try (InputStream input = Xini.class.getResourceAsStream("version.properties")) {
                if (input == null) {
                    throw new IllegalStateException("the XINI version resource is missing or unreadable");
                }
                final Properties properties = new Properties();
                properties.load(input);
                final String value = properties.getProperty("version");
                if (value == null) {
                    throw new IllegalStateException("the XINI version resource is missing or unreadable");
                }
                return value;
            } catch (final IOException exception) {
                throw new IllegalStateException("the XINI version resource is missing or unreadable", exception);
            }
        }
    }
}
