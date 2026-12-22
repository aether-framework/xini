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

import { deepStrictEqual, equal, match } from 'node:assert/strict';
import { chmodSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import * as path from 'node:path';
import { test } from 'node:test';

import {
    DEVELOPMENT_JAR_PATTERN,
    Environment,
    JAVA_PROBE_TIMEOUT_MILLIS,
    LANGUAGE_ID,
    REQUIRED_JAVA_FEATURE,
    SERVER_JAR_NAME,
    SERVER_JAR_VARIABLE,
    configurationString,
    javaExecutableName,
    locateJar,
    locateJava,
    locateServer,
    parseJavaFeatureVersion,
    probeJava,
    realEnvironment
} from '../server';

const EXTENSION_PATH = '/repo/editors/vscode';
const BUNDLED = '/repo/editors/vscode/out/server/xini-lsp-all.jar';
const CHECKOUT = '/repo/xini-lsp/target/xini-lsp-0.2.0-SNAPSHOT-all.jar';
const NOT_FOUND = 'The server jar was not found. Tried: /repo/editors/vscode/out/server/xini-lsp-all.jar, '
    + '/repo/xini-lsp/target/xini-lsp-*-all.jar. '
    + 'Build it with "mvn -B -pl xini-lsp -am package -DskipTests" in the XINI project directory, '
    + 'or set xini.server.jar.';

/** Creates an executable launcher that writes one supplied version line to standard error. */
function versionLauncher(version: string): { readonly executable: string; readonly remove: () => void } {
    const directory = mkdtempSync(path.join(__dirname, 'java-launcher-'));
    const executable = path.join(directory, 'java');
    writeFileSync(executable, `#!/bin/sh\nprintf '%s\\n' '${version}' >&2\n`, 'utf8');
    chmodSync(executable, 0o755);
    return {
        executable,
        remove: (): void => rmSync(directory, { recursive: true, force: true })
    };
}

/** Creates an injected lookup environment with only the named files and directories. */
function environment(
    files: readonly string[],
    env: Readonly<Record<string, string | undefined>> = {},
    platform: NodeJS.Platform = 'linux',
    extensionPath: string = EXTENSION_PATH,
    directories: readonly string[] = [],
    development: boolean = true
): Environment {
    const present = new Set(files);
    const pathApi = platform === 'win32' ? path.win32 : path.posix;
    return {
        platform,
        env,
        extensionPath,
        development,
        isFile: (file: string): boolean => present.has(file),
        listFiles: (directory: string): readonly string[] => [...files, ...directories]
            .filter((entry) => pathApi.dirname(entry) === directory)
            .map((entry) => pathApi.basename(entry))
    };
}

test('names the XINI language, server jar, variable, and Java requirement', () => {
    equal(LANGUAGE_ID, 'xini');
    equal(SERVER_JAR_NAME, 'xini-lsp-all.jar');
    equal(DEVELOPMENT_JAR_PATTERN.source, '^xini-lsp-.+-all\\.jar$');
    equal(SERVER_JAR_VARIABLE, 'XINI_SERVER_JAR');
    equal(REQUIRED_JAVA_FEATURE, 25);
    equal(JAVA_PROBE_TIMEOUT_MILLIS, 10_000);
});

test('uses the platform Java executable name', () => {
    equal(javaExecutableName('linux'), 'java');
    equal(javaExecutableName('win32'), 'java.exe');
});

test('rejects non-string configuration values without throwing', () => {
    equal(configurationString('configured jar'), 'configured jar');
    equal(configurationString(''), '');
    equal(configurationString(undefined), undefined);
    equal(configurationString(null), undefined);
    equal(configurationString(5), undefined);
});

test('uses Java from PATH when no home is configured', () => {
    deepStrictEqual(
        locateJava({ javaHome: '', jar: '' }, environment([])),
        { ok: true, path: 'java', source: 'PATH' }
    );
});

test('uses the configured Java home before JAVA_HOME', () => {
    const actual = locateJava(
        { javaHome: ' /jdk ', jar: '' },
        environment(['/jdk/bin/java', '/env/bin/java'], { JAVA_HOME: '/env' })
    );

    deepStrictEqual(actual, {
        ok: true,
        path: '/jdk/bin/java',
        source: 'setting xini.server.javaHome'
    });
});

test('does not fall through when the configured Java home is missing', () => {
    const actual = locateJava(
        { javaHome: '/jdk', jar: '' },
        environment(['/env/bin/java'], { JAVA_HOME: '/env' })
    );

    deepStrictEqual(actual, {
        ok: false,
        message: 'xini.server.javaHome is /jdk, but /jdk/bin/java does not exist.'
    });
});

test('uses JAVA_HOME after an empty setting', () => {
    const actual = locateJava(
        { javaHome: '  ', jar: '' },
        environment(['/env/bin/java'], { JAVA_HOME: ' /env ' })
    );

    deepStrictEqual(actual, {
        ok: true,
        path: '/env/bin/java',
        source: 'environment variable JAVA_HOME'
    });
});

test('reports a missing JAVA_HOME executable', () => {
    deepStrictEqual(
        locateJava({ javaHome: '', jar: '' }, environment([], { JAVA_HOME: '/env' })),
        { ok: false, message: 'JAVA_HOME is /env, but /env/bin/java does not exist.' }
    );
});

test('uses Windows path syntax for a Windows Java home', () => {
    deepStrictEqual(
        locateJava(
            { javaHome: 'C:\\jdk', jar: '' },
            environment(['C:\\jdk\\bin\\java.exe'], {}, 'win32', 'C:\\repo\\editors\\vscode')
        ),
        {
            ok: true,
            path: 'C:\\jdk\\bin\\java.exe',
            source: 'setting xini.server.javaHome'
        }
    );
});

test('requires an absolute configured server jar', () => {
    deepStrictEqual(
        locateJar({ javaHome: '', jar: 'server.jar' }, environment([])),
        { ok: false, message: 'xini.server.jar is server.jar; an absolute path is required.' }
    );
});

test('uses Windows paths for configured, bundled, and checkout server jars', () => {
    const extensionPath = 'C:\\repo\\editors\\vscode';
    const bundled = 'C:\\repo\\editors\\vscode\\out\\server\\xini-lsp-all.jar';
    const checkout = 'C:\\repo\\xini-lsp\\target\\xini-lsp-0.2.0-SNAPSHOT-all.jar';

    deepStrictEqual(
        locateJar(
            { javaHome: '', jar: 'C:\\servers\\xini.jar' },
            environment(['C:\\servers\\xini.jar'], {}, 'win32', extensionPath)
        ),
        { ok: true, path: 'C:\\servers\\xini.jar', source: 'setting xini.server.jar' }
    );
    deepStrictEqual(
        locateJar({ javaHome: '', jar: '' }, environment([bundled, checkout], {}, 'win32', extensionPath)),
        { ok: true, path: bundled, source: 'the extension' }
    );
    deepStrictEqual(
        locateJar({ javaHome: '', jar: '' }, environment([checkout], {}, 'win32', extensionPath)),
        { ok: true, path: checkout, source: 'the development checkout' }
    );
});

test('reports every automatic server jar location in Windows path syntax', () => {
    deepStrictEqual(
        locateJar({ javaHome: '', jar: '' }, environment([], {}, 'win32', 'C:\\repo\\editors\\vscode')),
        {
            ok: false,
            message: 'The server jar was not found. Tried: C:\\repo\\editors\\vscode\\out\\server\\xini-lsp-all.jar, '
                + 'C:\\repo\\xini-lsp\\target\\xini-lsp-*-all.jar. '
                + 'Build it with "mvn -B -pl xini-lsp -am package -DskipTests" in the XINI project directory, '
                + 'or set xini.server.jar.'
        }
    );
});

test('uses an existing configured server jar', () => {
    deepStrictEqual(
        locateJar({ javaHome: '', jar: ' /servers/xini.jar ' }, environment(['/servers/xini.jar'])),
        { ok: true, path: '/servers/xini.jar', source: 'setting xini.server.jar' }
    );
});

test('reports a missing configured server jar even when a bundled jar exists', () => {
    deepStrictEqual(
        locateJar(
            { javaHome: '', jar: '/servers/xini.jar' },
            environment([BUNDLED, CHECKOUT], { XINI_SERVER_JAR: '/servers/environment.jar' })
        ),
        {
            ok: false,
            message: 'xini.server.jar is /servers/xini.jar, but that file does not exist.'
        }
    );
});

test('uses the configured server jar before the environment variable', () => {
    deepStrictEqual(
        locateJar(
            { javaHome: '', jar: '/servers/configured.jar' },
            environment(
                ['/servers/configured.jar', '/servers/environment.jar'],
                { XINI_SERVER_JAR: '/servers/environment.jar' }
            )
        ),
        { ok: true, path: '/servers/configured.jar', source: 'setting xini.server.jar' }
    );
});

test('treats a blank server jar setting as empty', () => {
    deepStrictEqual(
        locateJar(
            { javaHome: '', jar: '  ' },
            environment(['/servers/xini.jar', BUNDLED], { XINI_SERVER_JAR: '/servers/xini.jar' })
        ),
        { ok: true, path: '/servers/xini.jar', source: 'environment variable XINI_SERVER_JAR' }
    );
    deepStrictEqual(
        locateJar({ javaHome: '', jar: '  ' }, environment([BUNDLED])),
        { ok: true, path: BUNDLED, source: 'the extension' }
    );
});

test('uses the server jar environment variable', () => {
    deepStrictEqual(
        locateJar(
            { javaHome: '', jar: '' },
            environment(['/servers/xini.jar'], { XINI_SERVER_JAR: ' /servers/xini.jar ' })
        ),
        {
            ok: true,
            path: '/servers/xini.jar',
            source: 'environment variable XINI_SERVER_JAR'
        }
    );
});

test('does not fall through when the server jar environment variable is missing', () => {
    deepStrictEqual(
        locateJar(
            { javaHome: '', jar: '' },
            environment([BUNDLED, CHECKOUT], { XINI_SERVER_JAR: '/servers/missing.jar' })
        ),
        {
            ok: false,
            message: 'XINI_SERVER_JAR is /servers/missing.jar, but that file does not exist.'
        }
    );
});

test('prefers a server jar bundled in the extension', () => {
    deepStrictEqual(
        locateJar({ javaHome: '', jar: '' }, environment([BUNDLED, CHECKOUT])),
        { ok: true, path: BUNDLED, source: 'the extension' }
    );
});

test('uses the one versioned server jar of the development checkout', () => {
    const asked: string[] = [];
    const lookup = environment([CHECKOUT]);
    const recording: Environment = {
        ...lookup,
        listFiles: (directory: string): readonly string[] => {
            asked.push(directory);
            return lookup.listFiles(directory);
        }
    };

    deepStrictEqual(
        locateJar({ javaHome: '', jar: '' }, recording),
        { ok: true, path: CHECKOUT, source: 'the development checkout' }
    );
    deepStrictEqual(asked, ['/repo/xini-lsp/target']);
});

test('ignores checkout jars that are not the shaded server jar', () => {
    const plain = '/repo/xini-lsp/target/xini-lsp-0.2.0-SNAPSHOT.jar';
    const sources = '/repo/xini-lsp/target/xini-lsp-0.2.0-SNAPSHOT-sources.jar';
    const unversioned = '/repo/xini-lsp/target/xini-lsp-all.jar';

    deepStrictEqual(
        locateJar({ javaHome: '', jar: '' }, environment([plain, sources, unversioned])),
        { ok: false, message: NOT_FOUND }
    );
    deepStrictEqual(
        locateJar({ javaHome: '', jar: '' }, environment([plain, CHECKOUT, sources])),
        { ok: true, path: CHECKOUT, source: 'the development checkout' }
    );
});

test('reports several shaded checkout jars by sorted name', () => {
    const older = '/repo/xini-lsp/target/xini-lsp-0.0.9-all.jar';

    deepStrictEqual(
        locateJar({ javaHome: '', jar: '' }, environment([CHECKOUT, older])),
        {
            ok: false,
            message: 'More than one server jar is in /repo/xini-lsp/target: xini-lsp-0.0.9-all.jar, '
                + 'xini-lsp-0.2.0-SNAPSHOT-all.jar. Remove the stale jars or set xini.server.jar.'
        }
    );
});

test('ignores a matching checkout name that is not a file', () => {
    const directory = '/repo/xini-lsp/target/xini-lsp-0.0.9-all.jar';

    deepStrictEqual(
        locateJar({ javaHome: '', jar: '' }, environment([CHECKOUT], {}, 'linux', EXTENSION_PATH, [directory])),
        { ok: true, path: CHECKOUT, source: 'the development checkout' }
    );
    deepStrictEqual(
        locateJar({ javaHome: '', jar: '' }, environment([], {}, 'linux', EXTENSION_PATH, [directory])),
        { ok: false, message: NOT_FOUND }
    );
});

test('reports every automatic server jar location', () => {
    deepStrictEqual(
        locateJar({ javaHome: '', jar: '' }, environment([])),
        { ok: false, message: NOT_FOUND }
    );
});

test('lists file names of a real directory and nothing for a missing one', () => {
    const directory = mkdtempSync(path.join(__dirname, 'listing-'));
    try {
        writeFileSync(path.join(directory, 'xini-lsp-0.2.0-SNAPSHOT-all.jar'), '', 'utf8');
        const real = realEnvironment(EXTENSION_PATH, true);

        deepStrictEqual(real.listFiles(directory), ['xini-lsp-0.2.0-SNAPSHOT-all.jar']);
        deepStrictEqual(real.listFiles(path.join(directory, 'missing')), []);
    } finally {
        rmSync(directory, { recursive: true, force: true });
    }
});

test('parses current, early-access, legacy, and single-component Java versions', () => {
    equal(parseJavaFeatureVersion('openjdk version "25.0.3" 2026-04-21 LTS'), 25);
    equal(parseJavaFeatureVersion('java version "1.8.0_402"'), 8);
    equal(parseJavaFeatureVersion('openjdk version "26-ea" 2027-03-16'), 26);
    equal(parseJavaFeatureVersion('openjdk version "9"'), 9);
    equal(parseJavaFeatureVersion('nonsense'), undefined);
});

test('turns a missing Java executable into a failure value', { timeout: 120_000 }, async () => {
    const actual = await probeJava('/nonexistent/bin/java');

    equal(actual.ok, false);
    if (!actual.ok) {
        match(actual.message, /^Cannot run \/nonexistent\/bin\/java -version:/);
    }
});

test('rejects a process that is not a Java launcher', { timeout: 120_000 }, async () => {
    const actual = await probeJava(process.execPath);

    equal(actual.ok, false);
});

test('rejects Java launchers with an unreadable version', {
    skip: process.platform === 'win32' ? 'uses a POSIX executable test launcher' : false,
    timeout: 120_000
}, async () => {
    const launcher = versionLauncher('not a Java version');
    try {
        const actual = await probeJava(launcher.executable);
        deepStrictEqual(actual, {
            ok: false,
            message: `Cannot read the Java version from the output of ${launcher.executable} -version.`
        });
    } finally {
        launcher.remove();
    }
});

test('rejects Java launchers older than the server requirement', {
    skip: process.platform === 'win32' ? 'uses a POSIX executable test launcher' : false,
    timeout: 120_000
}, async () => {
    const launcher = versionLauncher('openjdk version "21.0.2"');
    try {
        const actual = await probeJava(launcher.executable);
        deepStrictEqual(actual, {
            ok: false,
            message: `${launcher.executable} is Java 21; the server needs Java 25 or newer.`
        });
    } finally {
        launcher.remove();
    }
});

test('accepts the Java launcher available to the extension', { timeout: 120_000 }, async (context) => {
    const located = locateJava({ javaHome: '', jar: '' }, realEnvironment(EXTENSION_PATH, true));
    if (!located.ok) {
        context.skip(located.message);
        return;
    }

    const actual = await probeJava(located.path);
    if (!actual.ok) {
        context.skip(actual.message);
        return;
    }

    deepStrictEqual(actual.path, located.path);
    match(actual.source, /^Java (2[5-9]|[3-9][0-9]|[1-9][0-9]{2,})$/);
});

test('requires the jar variable to be absolute and names the variable', () => {
    deepStrictEqual(
        locateJar({ javaHome: '', jar: '' }, environment([BUNDLED, CHECKOUT], { XINI_SERVER_JAR: 'xini.jar' })),
        { ok: false, message: 'XINI_SERVER_JAR is xini.jar; an absolute path is required.' }
    );
});

test('an installed extension never looks outside its folder', () => {
    const asked: string[] = [];
    const lookup = environment([CHECKOUT], {}, 'linux', EXTENSION_PATH, [], false);
    const recording: Environment = {
        ...lookup,
        listFiles: (directory: string): readonly string[] => {
            asked.push(directory);
            return lookup.listFiles(directory);
        }
    };

    const actual = locateJar({ javaHome: '', jar: '' }, recording);

    equal(actual.ok, false);
    deepStrictEqual(asked, []);
    deepStrictEqual(
        locateJar({ javaHome: '', jar: '' }, environment([BUNDLED, CHECKOUT], {}, 'linux', EXTENSION_PATH, [], false)),
        { ok: true, path: BUNDLED, source: 'the extension' }
    );
});

test('reports the jar problem and the Java problem together', () => {
    const actual = locateServer(
        { javaHome: '/missing/jdk', jar: '' },
        environment([], {})
    );

    equal(actual.ok, false);
    if (!actual.ok) {
        match(actual.message, /The server jar was not found/);
        match(actual.message, /xini\.server\.javaHome is \/missing\/jdk/);
    }
    deepStrictEqual(
        locateServer({ javaHome: '', jar: '' }, environment([CHECKOUT])),
        { ok: true, java: 'java', jar: CHECKOUT }
    );
});
