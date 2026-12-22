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

import { execFile } from 'node:child_process';
import { readdirSync, statSync } from 'node:fs';
import * as path from 'node:path';

/** Language identifier shared by the extension manifest and the server. */
export const LANGUAGE_ID = 'xini';

/** File name of the language server jar bundled inside the extension. */
export const SERVER_JAR_NAME = 'xini-lsp-all.jar';

/**
 * Name of the shaded server jar a development checkout builds; the Maven version sits between prefix and suffix,
 * as in `xini-lsp-0.2.0-SNAPSHOT-all.jar`.
 */
export const DEVELOPMENT_JAR_PATTERN = /^xini-lsp-.+-all\.jar$/;

/** Environment variable that can select the language server jar. */
export const SERVER_JAR_VARIABLE = 'XINI_SERVER_JAR';

/** Oldest Java feature release that can run the language server. */
export const REQUIRED_JAVA_FEATURE = 25;

/** Maximum default duration of the Java version probe. */
export const JAVA_PROBE_TIMEOUT_MILLIS = 10_000;

/** User-configurable paths used to start the server. */
export interface ServerSettings {
    /** Java installation directory; an empty value selects automatic lookup. */
    readonly javaHome: string;
    /** Absolute server jar path; an empty value selects automatic lookup. */
    readonly jar: string;
}

/** Host operations injected into path lookup so every platform can be tested. */
export interface Environment {
    /** Platform whose executable names and path syntax are used. */
    readonly platform: NodeJS.Platform;
    /** Environment variables visible to the extension process. */
    readonly env: Readonly<Record<string, string | undefined>>;
    /** Absolute root directory of the installed or development extension. */
    readonly extensionPath: string;
    /**
     * Whether the extension runs from a development checkout; only then may the lookup leave the extension folder
     * to find the jar the checkout builds.
     */
    readonly development: boolean;
    /** Returns whether a path names a regular file. */
    readonly isFile: (file: string) => boolean;
    /** Returns the entry names (not paths) of a directory, or none when it is missing or unreadable. */
    readonly listFiles: (directory: string) => readonly string[];
}

/** Successful path lookup or an actionable failure message. */
export type Located =
    | { readonly ok: true; readonly path: string; readonly source: string }
    | { readonly ok: false; readonly message: string };

/**
 * Returns a configuration value when it is a string.
 * Unexpected configuration values are represented by `undefined` so activation can report an actionable error.
 *
 * @param value value returned by the VS Code configuration service
 * @returns the configured string, or `undefined` when the value is not a string
 */
export function configurationString(value: unknown): string | undefined {
    return typeof value === 'string' ? value : undefined;
}

/**
 * Returns the Java executable name for a platform.
 *
 * @param platform platform whose executable naming convention is used
 * @returns `java.exe` on Windows and `java` elsewhere
 */
export function javaExecutableName(platform: NodeJS.Platform): string {
    return platform === 'win32' ? 'java.exe' : 'java';
}

/**
 * Locates Java from the explicit setting, `JAVA_HOME`, or the process path, in that order.
 * A configured path that does not exist is an error and does not fall through.
 *
 * @param settings server settings supplied by VS Code
 * @param environment host paths and file lookup
 * @returns the executable and its source, or a failure message
 */
export function locateJava(settings: ServerSettings, environment: Environment): Located {
    const executable = javaExecutableName(environment.platform);
    const pathApi = platformPath(environment.platform);
    const configuredHome = settings.javaHome.trim();
    if (configuredHome.length > 0) {
        const candidate = pathApi.join(configuredHome, 'bin', executable);
        if (environment.isFile(candidate)) {
            return { ok: true, path: candidate, source: 'setting xini.server.javaHome' };
        }
        return {
            ok: false,
            message: `xini.server.javaHome is ${configuredHome}, but ${candidate} does not exist.`
        };
    }

    const environmentHome = environment.env.JAVA_HOME?.trim() ?? '';
    if (environmentHome.length > 0) {
        const candidate = pathApi.join(environmentHome, 'bin', executable);
        if (environment.isFile(candidate)) {
            return { ok: true, path: candidate, source: 'environment variable JAVA_HOME' };
        }
        return {
            ok: false,
            message: `JAVA_HOME is ${environmentHome}, but ${candidate} does not exist.`
        };
    }

    return { ok: true, path: executable, source: 'PATH' };
}

/**
 * Locates the server jar from the setting, environment, packaged extension, or development checkout.
 * A configured location that does not exist is an error and does not fall through. The development checkout must hold
 * exactly one file whose name matches {@link DEVELOPMENT_JAR_PATTERN}; several are an error naming them.
 *
 * @param settings server settings supplied by VS Code
 * @param environment host paths and file lookup
 * @returns the jar and its source, or a failure message
 */
export function locateJar(settings: ServerSettings, environment: Environment): Located {
    const pathApi = platformPath(environment.platform);
    const configuredJar = settings.jar.trim();
    if (configuredJar.length > 0) {
        if (!pathApi.isAbsolute(configuredJar)) {
            return {
                ok: false,
                message: `xini.server.jar is ${configuredJar}; an absolute path is required.`
            };
        }
        if (environment.isFile(configuredJar)) {
            return { ok: true, path: configuredJar, source: 'setting xini.server.jar' };
        }
        return {
            ok: false,
            message: `xini.server.jar is ${configuredJar}, but that file does not exist.`
        };
    }

    const environmentJar = environment.env[SERVER_JAR_VARIABLE]?.trim() ?? '';
    if (environmentJar.length > 0) {
        if (!pathApi.isAbsolute(environmentJar)) {
            return {
                ok: false,
                message: `${SERVER_JAR_VARIABLE} is ${environmentJar}; an absolute path is required.`
            };
        }
        if (environment.isFile(environmentJar)) {
            return {
                ok: true,
                path: environmentJar,
                source: `environment variable ${SERVER_JAR_VARIABLE}`
            };
        }
        return {
            ok: false,
            message: `${SERVER_JAR_VARIABLE} is ${environmentJar}, but that file does not exist.`
        };
    }

    const bundledJar = pathApi.join(environment.extensionPath, 'out', 'server', SERVER_JAR_NAME);
    if (environment.isFile(bundledJar)) {
        return { ok: true, path: bundledJar, source: 'the extension' };
    }

    if (!environment.development) {
        return {
            ok: false,
            message: `The server jar was not found. Tried: ${bundledJar}. `
                + 'Reinstall the extension, or set xini.server.jar.'
        };
    }

    const checkoutDirectory = pathApi.join(environment.extensionPath, '..', '..', 'xini-lsp', 'target');
    const checkoutJars = environment.listFiles(checkoutDirectory)
        .filter((name) => DEVELOPMENT_JAR_PATTERN.test(name))
        .filter((name) => environment.isFile(pathApi.join(checkoutDirectory, name)))
        .sort();
    if (checkoutJars.length === 1) {
        return {
            ok: true,
            path: pathApi.join(checkoutDirectory, checkoutJars[0]),
            source: 'the development checkout'
        };
    }
    if (checkoutJars.length > 1) {
        return {
            ok: false,
            message: `More than one server jar is in ${checkoutDirectory}: ${checkoutJars.join(', ')}. `
                + 'Remove the stale jars or set xini.server.jar.'
        };
    }

    const checkoutCandidates = pathApi.join(checkoutDirectory, 'xini-lsp-*-all.jar');
    return {
        ok: false,
        message: `The server jar was not found. Tried: ${bundledJar}, ${checkoutCandidates}. `
            + 'Build it with "mvn -B -pl xini-lsp -am package -DskipTests" in the XINI project directory, '
            + 'or set xini.server.jar.'
    };
}

/** Everything needed to start the server, or all problems that prevent it. */
export type Startable =
    | { readonly ok: true; readonly java: string; readonly jar: string }
    | { readonly ok: false; readonly message: string };

/**
 * Locates the jar and Java together and reports every problem found, not only the first.
 *
 * @param settings server settings supplied by VS Code
 * @param environment host paths and file lookup
 * @returns both paths, or one message that joins the failure of each lookup
 */
export function locateServer(settings: ServerSettings, environment: Environment): Startable {
    const jar = locateJar(settings, environment);
    const java = locateJava(settings, environment);
    if (jar.ok && java.ok) {
        return { ok: true, java: java.path, jar: jar.path };
    }
    const problems: string[] = [];
    for (const located of [jar, java]) {
        if (!located.ok) {
            problems.push(located.message);
        }
    }
    return { ok: false, message: problems.join(' ') };
}

/**
 * Parses the feature release from the output of `java -version`.
 * Legacy `1.x` releases use the second numeric component; current releases use the first.
 *
 * @param versionOutput output written by a Java launcher
 * @returns the feature release, or `undefined` when the output has no Java version
 */
export function parseJavaFeatureVersion(versionOutput: string): number | undefined {
    const match = /version "(\d+)(?:\.(\d+))?[^"]*"/.exec(versionOutput);
    if (match === null) {
        return undefined;
    }
    if (match[1] === '1' && match[2] !== undefined) {
        return Number.parseInt(match[2], 10);
    }
    return Number.parseInt(match[1], 10);
}

/**
 * Runs a bounded Java version probe without a shell and converts every failure to a value.
 *
 * @param java executable path or name
 * @param timeoutMillis maximum probe duration in milliseconds
 * @returns the executable with its Java feature release, or an actionable failure
 */
export function probeJava(
    java: string,
    timeoutMillis: number = JAVA_PROBE_TIMEOUT_MILLIS
): Promise<Located> {
    return new Promise((resolve) => {
        execFile(
            java,
            ['-version'],
            { encoding: 'utf8', timeout: timeoutMillis, windowsHide: true },
            (error, _stdout, stderr) => {
                if (error !== null) {
                    resolve({ ok: false, message: `Cannot run ${java} -version: ${error.message}` });
                    return;
                }
                const feature = parseJavaFeatureVersion(stderr);
                if (feature === undefined) {
                    resolve({
                        ok: false,
                        message: `Cannot read the Java version from the output of ${java} -version.`
                    });
                    return;
                }
                if (feature < REQUIRED_JAVA_FEATURE) {
                    resolve({
                        ok: false,
                        message: `${java} is Java ${feature}; the server needs Java ${REQUIRED_JAVA_FEATURE} or newer.`
                    });
                    return;
                }
                resolve({ ok: true, path: java, source: `Java ${feature}` });
            }
        );
    });
}

/**
 * Creates the environment used by the running extension.
 * File lookup returns `false` for missing, inaccessible, or non-regular paths; directory listing returns no names for a
 * missing or unreadable directory.
 *
 * @param extensionPath absolute extension root supplied by VS Code
 * @param development whether the extension runs from a development checkout
 * @returns the current process environment with safe file lookup
 */
export function realEnvironment(extensionPath: string, development: boolean): Environment {
    return {
        platform: process.platform,
        env: process.env,
        extensionPath,
        development,
        isFile: (file: string): boolean => {
            try {
                return statSync(file).isFile();
            } catch {
                return false;
            }
        },
        listFiles: (directory: string): readonly string[] => {
            try {
                return readdirSync(directory);
            } catch {
                return [];
            }
        }
    };
}

/** Selects a path implementation independently of the host running the tests. */
function platformPath(platform: NodeJS.Platform): path.PlatformPath {
    return platform === 'win32' ? path.win32 : path.posix;
}
