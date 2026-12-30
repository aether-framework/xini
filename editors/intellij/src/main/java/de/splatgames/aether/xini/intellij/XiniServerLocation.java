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

package de.splatgames.aether.xini.intellij;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Locates the Java executable and language-server jar used by the plugin process.
 *
 * <p>An explicit, non-blank override is authoritative. An invalid override fails instead of silently using the default,
 * so a misspelled path remains visible to the user. Symbolic links to regular files are accepted; returned paths retain
 * their original spelling and are not normalized.
 *
 * <p>A local project uses paths of the machine that runs the IDE. A project in another environment, such as a dev
 * container, a WSL distribution or an SSH host, uses {@link #remoteCommand(XiniTargetEnvironment, Path)}: the
 * platform starts the server inside that environment, so Java, the jar and the overrides are paths there. All
 * operations are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniClientDescriptor
 */
final class XiniServerLocation {

    /**
     * The first Java version that can run the server.
     *
     * @since 0.2.0
     */
    private static final int REQUIRED_JAVA = 25;

    /**
     * The line of a {@code release} file that states the version. Java 8 and earlier write it as {@code 1.8.0_402},
     * whose feature version is the second number.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final Pattern JAVA_VERSION = Pattern.compile("(?m)^JAVA_VERSION=\"(?:1\\.)?([0-9]{1,4})");

    /**
     * The refusals that a project has been told in this session, each as the project and the message.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final Set<List<String>> ANNOUNCED = ConcurrentHashMap.newKeySet();

    /**
     * Prevents construction of the location functions.
     */
    private XiniServerLocation() {
    }

    /**
     * Locates the Java executable from an override or the running IDE's Java home.
     *
     * @param configuredHome optional Java-home override; a blank value is treated as absent
     * @param runtimeHome Java home of the running IDE
     * @param windows whether the host uses the {@code java.exe} executable name
     * @return the existing regular-file executable without path normalization
     * @throws FileNotFoundException if the configured Java home has an invalid or relative path or the selected
     *                               home has no
     *                               executable
     * @throws NullPointerException if {@code runtimeHome} is {@code null}
     */
    @NotNull
    static Path javaExecutable(@Nullable final String configuredHome, @NotNull final String runtimeHome,
                               final boolean windows) throws FileNotFoundException {
        Objects.requireNonNull(runtimeHome, "runtimeHome");
        final String executable = windows ? "java.exe" : "java";
        if (configuredHome != null && !configuredHome.isBlank()) {
            final String home = configuredHome.strip();
            final Path candidate;
            try {
                if (!Path.of(home).isAbsolute()) {
                    throw new FileNotFoundException(XiniIdentity.JAVA_HOME_VARIABLE + " is " + home
                            + "; an absolute path is required.");
                }
                candidate = Path.of(home, "bin", executable);
            } catch (final InvalidPathException ignored) {
                throw invalidOverride(XiniIdentity.JAVA_HOME_VARIABLE, home, "a Java 25 home");
            }
            if (Files.isRegularFile(candidate)) {
                requireJava(localRelease(candidate), candidate.toString());
                return candidate;
            }
            throw new FileNotFoundException(XiniIdentity.JAVA_HOME_VARIABLE + " is " + home + ", but "
                    + candidate + " does not exist.");
        }

        final Path candidate = Path.of(runtimeHome, "bin", executable);
        if (Files.isRegularFile(candidate)) {
            requireJava(localRelease(candidate), candidate.toString());
            return candidate;
        }
        throw new FileNotFoundException("The IDE runtime " + runtimeHome + " has no " + Path.of("bin", executable)
                + ". Set " + XiniIdentity.JAVA_HOME_VARIABLE + " to a Java 25 installation.");
    }

    /**
     * Tells whether a refusal has not been announced to a project yet, and remembers it. The platform asks for the
     * command again on every attempt to start the server, and each project needs to be told only once per runtime.
     *
     * @param project identifies the project
     * @param refusal the message of the refusal, which names the runtime and its version
     * @return whether this is the first time for this project and message in this session of the IDE
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    static boolean firstRefusal(@NotNull final String project, @NotNull final String refusal) {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(refusal, "refusal");
        return ANNOUNCED.add(List.of(project, refusal));
    }

    /**
     * Names an executable of a project environment so that it is not taken for one of the IDE's machine.
     *
     * @param path the path in the environment
     * @param environment the environment
     * @return the path and the name of the environment
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @NotNull
    private static String inEnvironment(@NotNull final String path, @NotNull final XiniTargetEnvironment environment) {
        return path + " in the project environment " + environment.name();
    }

    /**
     * Refuses a Java runtime that is too old to run the server.
     *
     * <p>A runtime that says nothing about its version is accepted, so that an unusual installation is not locked out.
     *
     * @param release the {@code release} file of the runtime's home, or {@code null} when it cannot be read
     * @param java the executable, for the message
     * @throws OldJavaException if the file states a version below {@value #REQUIRED_JAVA}
     * @throws NullPointerException if {@code java} is {@code null}
     * @since 0.2.0
     */
    private static void requireJava(@Nullable final String release, @NotNull final String java)
            throws OldJavaException {
        Objects.requireNonNull(java, "java");
        if (release == null) {
            return;
        }
        final Matcher version = JAVA_VERSION.matcher(release);
        if (version.find() && Integer.parseInt(version.group(1)) < REQUIRED_JAVA) {
            throw new OldJavaException("XINI needs Java " + REQUIRED_JAVA + " or newer; set "
                    + XiniIdentity.JAVA_HOME_VARIABLE + ". " + java + " is Java " + version.group(1) + ".");
        }
    }

    /**
     * Reads the {@code release} file of the home of an executable on this machine, following links.
     *
     * @param java the executable
     * @return the text, or {@code null} when there is no such file that can be read
     * @throws NullPointerException if {@code java} is {@code null}
     * @since 0.2.0
     */
    @Nullable
    static String localRelease(@NotNull final Path java) {
        try {
            final Path bin = java.toRealPath().getParent();
            final Path home = bin == null ? null : bin.getParent();
            return home == null ? null : Files.readString(home.resolve("release"));
        } catch (final IOException ignored) {
            return null;
        }
    }

    /**
     * Locates the language-server jar from an override or the plugin installation.
     *
     * @param configuredJar optional server-jar override; a blank value is treated as absent
     * @param pluginDirectory plugin installation directory, or {@code null} when the plugin descriptor is unavailable
     * @return the existing regular-file jar without path normalization
     * @throws FileNotFoundException if the override has an invalid or relative path or the selected jar is not a
     *                               regular file
     */
    @NotNull
    static Path serverJar(@Nullable final String configuredJar, @Nullable final Path pluginDirectory)
            throws FileNotFoundException {
        if (configuredJar != null && !configuredJar.isBlank()) {
            final String value = configuredJar.strip();
            final Path candidate;
            try {
                candidate = Path.of(value);
            } catch (final InvalidPathException ignored) {
                throw invalidOverride(XiniIdentity.SERVER_JAR_VARIABLE, value,
                        "an absolute language-server jar path");
            }
            if (!candidate.isAbsolute()) {
                throw new FileNotFoundException(XiniIdentity.SERVER_JAR_VARIABLE + " is " + value
                        + "; an absolute path is required.");
            }
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
            if (Files.exists(candidate)) {
                throw new FileNotFoundException(XiniIdentity.SERVER_JAR_VARIABLE + " is " + value
                        + ", but it is not a regular file.");
            }
            throw new FileNotFoundException(XiniIdentity.SERVER_JAR_VARIABLE + " is " + value
                    + ", but that file does not exist.");
        }

        if (pluginDirectory == null) {
            throw missingServer("the plugin directory (unknown)");
        }
        final Path candidate = pluginDirectory.resolve(XiniIdentity.SERVER_DIRECTORY)
                .resolve(XiniIdentity.SERVER_JAR_NAME);
        if (Files.isRegularFile(candidate)) {
            return candidate;
        }
        throw missingServer(candidate.toString());
    }

    /**
     * Constructs the standard-I/O server command in process-launch order.
     *
     * @param java Java executable
     * @param jar language-server jar
     * @return an unmodifiable four-element command
     * @throws NullPointerException if {@code java} or {@code jar} is {@code null}
     */
    @NotNull
    static @Unmodifiable List<String> command(@NotNull final Path java, @NotNull final Path jar) {
        Objects.requireNonNull(java, "java");
        Objects.requireNonNull(jar, "jar");
        return command(java.toString(), jar.toString());
    }

    /**
     * Constructs the standard-I/O server command from paths spelled as the process's environment spells them.
     *
     * @param java Java executable
     * @param jar language-server jar
     * @return an unmodifiable four-element command
     * @throws NullPointerException if {@code java} or {@code jar} is {@code null}
     */
    @NotNull
    static @Unmodifiable List<String> command(@NotNull final String java, @NotNull final String jar) {
        Objects.requireNonNull(java, "java");
        Objects.requireNonNull(jar, "jar");
        return List.of(java, "-jar", jar, "--stdio");
    }

    /**
     * Decides the server command for a project whose environment is not the machine that runs the IDE.
     *
     * <p>The platform starts the process inside that environment, so every path of the command is a path there.
     * Java is the environment's own: the Java home named by the environment's {@code XINI_JAVA_HOME} when it is
     * non-blank, otherwise the first {@code java} on the environment's {@code PATH}. The jar is the one named by the
     * environment's {@code XINI_SERVER_JAR} when it is non-blank, otherwise a copy of the bundled jar that the
     * environment installs. Nothing falls back to a path of the IDE's machine: an override or a lookup that finds
     * nothing fails.
     *
     * @param environment target environment of the project
     * @param pluginDirectory plugin installation directory on the IDE's machine, or {@code null} when it is unknown
     * @return an unmodifiable four-element command in the environment's path syntax
     * @throws FileNotFoundException if Java or the jar cannot be found, or an override is not an absolute path of an
     *                               existing file in the environment
     * @throws IOException if the environment cannot be queried or the bundled jar cannot be copied into it
     * @throws NullPointerException if {@code environment} is {@code null}
     */
    @NotNull
    static @Unmodifiable List<String> remoteCommand(@NotNull final XiniTargetEnvironment environment,
                                                    @Nullable final Path pluginDirectory) throws IOException {
        Objects.requireNonNull(environment, "environment");
        final String java = remoteJavaExecutable(environment);
        final String jar = remoteServerJar(environment, pluginDirectory);
        return command(java, jar);
    }

    /**
     * Locates the Java executable inside a project environment.
     *
     * @param environment target environment of the project
     * @return the executable path in the environment's path syntax
     * @throws FileNotFoundException if the configured Java home is relative or has no executable, or no Java is on the
     *                               environment's {@code PATH}
     * @throws IOException if the environment cannot be queried
     * @throws NullPointerException if {@code environment} is {@code null}
     */
    @NotNull
    static String remoteJavaExecutable(@NotNull final XiniTargetEnvironment environment) throws IOException {
        Objects.requireNonNull(environment, "environment");
        final boolean windows = environment.windows();
        final String executable = windows ? "java.exe" : "java";
        final String configuredHome = environment.variable(XiniIdentity.JAVA_HOME_VARIABLE);
        if (configuredHome != null && !configuredHome.isBlank()) {
            final String home = configuredHome.strip();
            if (!isAbsoluteTargetPath(home, windows)) {
                throw new FileNotFoundException(XiniIdentity.JAVA_HOME_VARIABLE + " is " + home
                        + " in the project environment " + environment.name()
                        + "; an absolute path inside that environment is required.");
            }
            final String candidate = joinTargetPath(home, windows, "bin", executable);
            if (environment.isRegularFile(candidate)) {
                requireJava(environment.javaRelease(candidate), inEnvironment(candidate, environment));
                return candidate;
            }
            throw new FileNotFoundException(XiniIdentity.JAVA_HOME_VARIABLE + " is " + home
                    + " in the project environment " + environment.name() + ", but " + candidate
                    + " does not exist there.");
        }

        final String found = environment.findExecutable(executable);
        if (found != null && !found.isBlank()) {
            requireJava(environment.javaRelease(found), inEnvironment(found, environment));
            return found;
        }
        throw new FileNotFoundException("No " + executable + " was found on the PATH of the project environment "
                + environment.name() + ". Install Java 25 in that environment, or set "
                + XiniIdentity.JAVA_HOME_VARIABLE + " there to a Java 25 home inside it.");
    }

    /**
     * Locates or installs the language-server jar inside a project environment.
     *
     * @param environment target environment of the project
     * @param pluginDirectory plugin installation directory on the IDE's machine, or {@code null} when it is unknown
     * @return the jar path in the environment's path syntax
     * @throws FileNotFoundException if the configured jar is relative or not a regular file in the environment, or the
     *                               bundled jar is missing on the IDE's machine
     * @throws IOException if the environment cannot be queried or the bundled jar cannot be copied into it
     * @throws NullPointerException if {@code environment} is {@code null}
     */
    @NotNull
    static String remoteServerJar(@NotNull final XiniTargetEnvironment environment,
                                  @Nullable final Path pluginDirectory) throws IOException {
        Objects.requireNonNull(environment, "environment");
        final String configuredJar = environment.variable(XiniIdentity.SERVER_JAR_VARIABLE);
        if (configuredJar != null && !configuredJar.isBlank()) {
            final String jar = configuredJar.strip();
            if (!isAbsoluteTargetPath(jar, environment.windows())) {
                throw new FileNotFoundException(XiniIdentity.SERVER_JAR_VARIABLE + " is " + jar
                        + " in the project environment " + environment.name()
                        + "; an absolute path inside that environment is required.");
            }
            if (environment.isRegularFile(jar)) {
                return jar;
            }
            throw new FileNotFoundException(XiniIdentity.SERVER_JAR_VARIABLE + " is " + jar
                    + " in the project environment " + environment.name()
                    + ", but it is not a regular file there.");
        }
        return environment.installServerJar(serverJar(null, pluginDirectory));
    }

    /**
     * Tests whether a path is absolute in the syntax of a target environment, independent of the IDE's machine.
     *
     * <p>A POSIX path is absolute when it starts with {@code /}. A Windows path is absolute when it starts with a
     * drive letter, a colon and a separator, such as {@code C:\}, or with two backslashes of a UNC path.
     *
     * @param path path to test
     * @param windows whether the path uses Windows syntax
     * @return {@code true} when the path is absolute in that syntax
     * @throws NullPointerException if {@code path} is {@code null}
     */
    static boolean isAbsoluteTargetPath(@NotNull final String path, final boolean windows) {
        Objects.requireNonNull(path, "path");
        if (!windows) {
            return path.startsWith("/");
        }
        if (path.startsWith("\\\\")) {
            return true;
        }
        return path.length() >= 3
                && (path.charAt(0) >= 'A' && path.charAt(0) <= 'Z' || path.charAt(0) >= 'a' && path.charAt(0) <= 'z')
                && path.charAt(1) == ':'
                && (path.charAt(2) == '\\' || path.charAt(2) == '/');
    }

    /**
     * Appends names to an absolute target-environment path with that environment's separator.
     *
     * @param base absolute base path; trailing separators are dropped before joining
     * @param windows whether the path uses Windows syntax
     * @param names names appended in order
     * @return the joined path
     * @throws NullPointerException if {@code base} or {@code names} is {@code null}
     */
    @NotNull
    static String joinTargetPath(@NotNull final String base, final boolean windows, @NotNull final String... names) {
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(names, "names");
        final char separator = windows ? '\\' : '/';
        final StringBuilder result = new StringBuilder(base);
        while (!result.isEmpty() && (result.charAt(result.length() - 1) == separator
                || windows && result.charAt(result.length() - 1) == '/')) {
            result.setLength(result.length() - 1);
        }
        for (final String name : names) {
            result.append(separator).append(name);
        }
        return result.toString();
    }

    /**
     * Creates the actionable message used for an override that the file system cannot parse.
     *
     * @param variable environment variable holding the malformed override
     * @param value malformed override spelling after trimming
     * @param remedy value shape that fixes the override
     * @return a file-not-found exception with the override remedy
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    private static FileNotFoundException invalidOverride(@NotNull final String variable, @NotNull final String value,
                                                         @NotNull final String remedy) {
        Objects.requireNonNull(variable, "variable");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(remedy, "remedy");
        return new FileNotFoundException(variable + " is " + value + ", but it is not a valid path; set it to "
                + remedy + ".");
    }

    /**
     * Creates the actionable message used for a missing bundled server.
     *
     * @param location expected location or the unknown-plugin-directory description
     * @return a file-not-found exception with the server override remedy
     * @throws NullPointerException if {@code location} is {@code null}
     */
    @NotNull
    private static FileNotFoundException missingServer(@NotNull final String location) {
        Objects.requireNonNull(location, "location");
        return new FileNotFoundException("The language server jar was not found at " + location
                + ". Build the plugin with the server jar present, or set " + XiniIdentity.SERVER_JAR_VARIABLE
                + " to its absolute path.");
    }

    /**
     * Says that the Java runtime that would start the server is too old.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    static final class OldJavaException extends FileNotFoundException {

        /**
         * Version of the serialized form.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the exception.
         *
         * @param message the message for the user
         * @throws NullPointerException if {@code message} is {@code null}
         */
        private OldJavaException(@NotNull final String message) {
            super(Objects.requireNonNull(message, "message"));
        }
    }
}
