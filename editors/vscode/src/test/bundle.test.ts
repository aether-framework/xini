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

import { deepStrictEqual, equal } from 'node:assert/strict';
import * as path from 'node:path';
import { test } from 'node:test';

import { Environment } from '../server';
import { bundleTarget, selectBundleSource } from '../tools/bundle';

const EXTENSION_PATH = '/repo/editors/vscode';
const BUNDLED = '/repo/editors/vscode/out/server/xini-lsp-all.jar';
const CHECKOUT = '/repo/xini-lsp/target/xini-lsp-0.2.0-SNAPSHOT-all.jar';

/** Creates an injected lookup environment with only the named files. */
function environment(
    files: readonly string[],
    env: Readonly<Record<string, string | undefined>> = {}
): Environment {
    const present = new Set(files);
    return {
        platform: 'linux',
        env,
        extensionPath: EXTENSION_PATH,
        development: false,
        isFile: (file: string): boolean => present.has(file),
        listFiles: (directory: string): readonly string[] => files
            .filter((file) => path.posix.dirname(file) === directory)
            .map((file) => path.posix.basename(file))
    };
}

test('bundles the development checkout jar and ignores the bundled jar and the variable', () => {
    deepStrictEqual(
        selectBundleSource(environment([BUNDLED, CHECKOUT, '/servers/xini.jar'], {
            XINI_SERVER_JAR: '/servers/xini.jar'
        })),
        { ok: true, path: CHECKOUT, source: 'the development checkout' }
    );
});

test('ignores a variable that names a missing jar when bundling', () => {
    deepStrictEqual(
        selectBundleSource(environment([CHECKOUT], { XINI_SERVER_JAR: '/servers/missing.jar' })),
        { ok: true, path: CHECKOUT, source: 'the development checkout' }
    );
});

test('reports the lookup message when no checkout jar can be bundled', () => {
    deepStrictEqual(
        selectBundleSource(environment([BUNDLED])),
        {
            ok: false,
            message: 'The server jar was not found. Tried: /repo/editors/vscode/out/server/xini-lsp-all.jar, '
                + '/repo/xini-lsp/target/xini-lsp-*-all.jar. '
                + 'Build it with "mvn -B -pl xini-lsp -am package -DskipTests" in the XINI project directory, '
                + 'or set xini.server.jar.'
        }
    );
});

test('reports several checkout jars when bundling', () => {
    deepStrictEqual(
        selectBundleSource(environment([CHECKOUT, '/repo/xini-lsp/target/xini-lsp-0.0.9-all.jar'])),
        {
            ok: false,
            message: 'More than one server jar is in /repo/xini-lsp/target: xini-lsp-0.0.9-all.jar, '
                + 'xini-lsp-0.2.0-SNAPSHOT-all.jar. Remove the stale jars or set xini.server.jar.'
        }
    );
});

test('bundles into the server directory of the extension output', {
    skip: process.platform === 'win32' ? 'compares a POSIX path' : false
}, () => {
    equal(bundleTarget(EXTENSION_PATH), '/repo/editors/vscode/out/server/xini-lsp-all.jar');
});

test('skips the bundled jar in Windows path syntax', () => {
    const extensionPath = 'C:\\repo\\editors\\vscode';
    const files = ['C:\\repo\\editors\\vscode\\out\\server\\xini-lsp-all.jar'];
    const windows: Environment = {
        platform: 'win32',
        env: {},
        extensionPath,
        development: false,
        isFile: (file: string): boolean => files.includes(file),
        listFiles: (): readonly string[] => []
    };

    equal(selectBundleSource(windows).ok, false);
});
