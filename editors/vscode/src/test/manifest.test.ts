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

import {
    deepStrictEqual,
    doesNotThrow,
    equal,
    match,
    ok
} from 'node:assert/strict';
import { existsSync, readFileSync } from 'node:fs';
import * as path from 'node:path';
import { test } from 'node:test';

import { LANGUAGE_ID } from '../server';

const ROOT = path.resolve(__dirname, '..', '..');
const EXACT_VERSION = /^\d+\.\d+\.\d+$/;
const EXACT_LOCK_VERSION = /^\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?(?:\+[0-9A-Za-z.-]+)?$/;
const REGISTRY_PREFIX = 'https://registry.npmjs.org/';

interface Manifest {
    readonly name: string;
    readonly displayName: string;
    readonly version: string;
    readonly publisher: string;
    readonly private: boolean;
    readonly main: string;
    readonly engines: Readonly<Record<string, string>>;
    readonly activationEvents?: readonly string[];
    readonly scripts: Readonly<Record<string, string>>;
    readonly dependencies: Readonly<Record<string, string>>;
    readonly devDependencies: Readonly<Record<string, string>>;
    readonly optionalDependencies?: Readonly<Record<string, string>>;
    readonly peerDependencies?: Readonly<Record<string, string>>;
    readonly overrides?: Readonly<Record<string, unknown>>;
    readonly contributes: {
        readonly languages: readonly {
            readonly id: string;
            readonly aliases: readonly string[];
            readonly extensions: readonly string[];
            readonly configuration: string;
        }[];
        readonly grammars: readonly {
            readonly language: string;
            readonly scopeName: string;
            readonly path: string;
        }[];
        readonly semanticTokenTypes?: readonly unknown[];
        readonly configuration: {
            readonly properties: Readonly<Record<string, {
                readonly scope?: string;
                readonly type?: string;
                readonly enum?: readonly string[];
                readonly default?: unknown;
                readonly description?: string;
                readonly markdownDescription?: string;
            }>>;
        };
    };
}

interface LockPackage {
    readonly name?: string;
    readonly version?: string;
    readonly resolved?: string;
    readonly integrity?: string;
    readonly hasInstallScript?: boolean;
    readonly dependencies?: Readonly<Record<string, string>>;
    readonly devDependencies?: Readonly<Record<string, string>>;
}

interface PackageLock {
    readonly name: string;
    readonly lockfileVersion: number;
    readonly packages: Readonly<Record<string, LockPackage>>;
}

interface LanguageConfiguration {
    readonly comments: { readonly lineComment: string };
    readonly brackets: readonly unknown[];
    readonly autoClosingPairs: readonly unknown[];
    readonly surroundingPairs: readonly unknown[];
    readonly [key: string]: unknown;
}

interface Grammar {
    readonly scopeName: string;
}

interface LaunchConfiguration {
    readonly configurations: readonly {
        readonly type: string;
        readonly args: readonly string[];
        readonly preLaunchTask: string;
    }[];
}

/** Reads one committed JSON file relative to the extension root. */
function readJson<T>(relativePath: string): T {
    return JSON.parse(readFileSync(path.join(ROOT, relativePath), 'utf8')) as T;
}

test('all committed JSON files parse strictly', () => {
    const files = [
        'package.json',
        'package-lock.json',
        'tsconfig.json',
        'language-configuration.json',
        'syntaxes/xini.tmLanguage.json',
        '.vscode/launch.json',
        '.vscode/tasks.json'
    ];

    files.forEach((file) => {
        doesNotThrow(() => JSON.parse(readFileSync(path.join(ROOT, file), 'utf8')), file);
    });
});

test('manifest identities, contributions, and settings agree', () => {
    const manifest = readJson<Manifest>('package.json');
    const language = manifest.contributes.languages[0];
    const grammarContribution = manifest.contributes.grammars[0];
    const grammar = readJson<Grammar>(grammarContribution.path);
    const settingEntries = Object.entries(manifest.contributes.configuration.properties);

    equal(LANGUAGE_ID, 'xini');
    equal(manifest.name, 'xini');
    equal(manifest.displayName, 'XINI');
    equal(manifest.publisher, 'splatgames');
    equal(manifest.version, '0.2.0');
    equal(manifest.private, true);
    equal(manifest.main, './out/extension.js');
    equal(manifest.contributes.languages.length, 1);
    equal(manifest.contributes.grammars.length, 1);
    equal(language.id, LANGUAGE_ID);
    deepStrictEqual(language.aliases, ['XINI', 'xini']);
    deepStrictEqual(language.extensions, ['.xini']);
    ok(existsSync(path.join(ROOT, language.configuration)));
    equal(grammarContribution.language, LANGUAGE_ID);
    ok(existsSync(path.join(ROOT, grammarContribution.path)));
    equal(grammarContribution.scopeName, `source.${LANGUAGE_ID}`);
    equal(grammarContribution.path, `./syntaxes/${LANGUAGE_ID}.tmLanguage.json`);
    equal(grammar.scopeName, grammarContribution.scopeName);
    deepStrictEqual(settingEntries.map(([key]) => key).sort(), [
        'xini.inlayHints.parameterNames',
        'xini.inlayHints.types',
        'xini.inlayHints.units',
        'xini.server.jar',
        'xini.server.javaHome',
        'xini.symbols',
        'xini.trace.server'
    ]);
    settingEntries.forEach(([key]) => {
        ok(key.startsWith(`${LANGUAGE_ID}.`), key);
    });
    const properties = manifest.contributes.configuration.properties;
    equal(properties['xini.server.jar'].scope, 'machine');
    equal(properties['xini.server.javaHome'].scope, 'machine');
    equal(properties['xini.trace.server'].scope, 'window');
    deepStrictEqual(properties['xini.inlayHints.parameterNames'].enum, ['literals', 'all', 'off']);
    equal(properties['xini.inlayHints.parameterNames'].default, 'literals');
    equal(properties['xini.inlayHints.types'].default, true);
    equal(properties['xini.inlayHints.units'].default, false);
    equal(properties['xini.symbols'].type, 'object');
    deepStrictEqual(properties['xini.symbols'].default, {});
    match(properties['xini.symbols'].markdownDescription ?? '', /in the editor only\. A `#define` in the file wins/);
    deepStrictEqual(properties['xini.trace.server'].enum, ['off', 'messages', 'verbose']);
    equal(properties['xini.trace.server'].default, 'off');
    match(properties['xini.trace.server'].description ?? '', /verbose trace contains the text of open files/);
    equal(manifest.activationEvents?.includes('*') ?? false, false);
    ok(manifest.activationEvents?.includes('onFileSystem:xini') ?? false, 'a restored library tab activates it');
});

test('manifest contributes the unit and field token types with their fallbacks', () => {
    const manifest = readJson<Manifest>('package.json');

    deepStrictEqual(manifest.contributes.semanticTokenTypes, [
        { id: 'unit', superType: 'enumMember', description: 'A unit of a quantity type.' },
        { id: 'field', superType: 'variable', description: 'A field of a struct or enum variant.' }
    ]);
});

test('manifest declares only approved direct packages at exact versions and no dependency overrides', () => {
    const manifest = readJson<Manifest>('package.json');

    deepStrictEqual(manifest.dependencies, {
        'vscode-languageclient': '12.0.0'
    });
    deepStrictEqual(manifest.devDependencies, {
        '@types/node': '20.19.43',
        '@types/vscode': '1.91.0',
        '@vscode/vsce': '4.1.1',
        typescript: '7.0.2'
    });
    deepStrictEqual(manifest.optionalDependencies ?? {}, {});
    deepStrictEqual(manifest.peerDependencies ?? {}, {});
    deepStrictEqual(manifest.overrides ?? {}, {});
    const directDependencies = {
        ...manifest.dependencies,
        ...manifest.devDependencies,
        ...(manifest.optionalDependencies ?? {}),
        ...(manifest.peerDependencies ?? {})
    };
    Object.entries(directDependencies).forEach(([name, version]) => {
        match(version, EXACT_VERSION, `${name} must have an exact x.y.z version`);
    });

    match(manifest.version, EXACT_VERSION);
    const engine = manifest.engines.vscode;
    equal(engine, '^1.91.0');
    equal(manifest.devDependencies['@types/vscode'], engine.slice(1));
    equal(
        manifest.scripts.package,
        'vsce package --skip-license --out out/xini-0.2.0.vsix'
    );
    equal(manifest.scripts.test, 'npm run compile && node --test "out/test/**/*.test.js"');
    equal(manifest.scripts.bundle, 'npm run compile && node out/tools/bundle.js');
    equal(manifest.scripts['vscode:prepublish'], 'npm run compile');
});

test('lock pins every package to the npm registry with a SHA-512 integrity', () => {
    const manifest = readJson<Manifest>('package.json');
    const lock = readJson<PackageLock>('package-lock.json');
    const root = lock.packages[''];

    equal(lock.lockfileVersion, 3);
    equal(lock.name, 'xini');
    equal(root.name, 'xini');
    deepStrictEqual(root.dependencies, manifest.dependencies);
    deepStrictEqual(root.devDependencies, manifest.devDependencies);

    const entries = Object.entries(lock.packages).filter(([packagePath]) => packagePath !== '');
    ok(entries.length > 0);
    entries.forEach(([packagePath, locked]) => {
        ok(packagePath.startsWith('node_modules/'), packagePath);
        ok(locked.version !== undefined, `${packagePath} has no version`);
        match(locked.version, EXACT_LOCK_VERSION, `${packagePath} has a non-exact version`);
        ok(locked.integrity !== undefined, `${packagePath} has no integrity`);
        match(
            locked.integrity,
            /^sha512-[A-Za-z0-9+/]+={0,2}$/,
            `${packagePath} does not use a SHA-512 integrity hash`
        );
        ok(locked.resolved !== undefined, `${packagePath} has no resolved source`);
        ok(locked.resolved.startsWith(REGISTRY_PREFIX), `${packagePath} has a non-registry source`);
    });

    deepStrictEqual(
        entries
            .filter(([, locked]) => locked.hasInstallScript)
            .map(([packagePath, locked]) => ({ packagePath, version: locked.version })),
        [{ packagePath: 'node_modules/@vscode/vsce-sign', version: '2.1.1' }]
    );
});

test('language configuration comments with a semicolon and pairs brackets and quotes', () => {
    const configuration = readJson<LanguageConfiguration>('language-configuration.json');

    deepStrictEqual(configuration, {
        comments: { lineComment: ';' },
        brackets: [
            ['[', ']'],
            ['{', '}'],
            ['(', ')']
        ],
        autoClosingPairs: [
            { open: '[', close: ']' },
            { open: '{', close: '}' },
            { open: '(', close: ')' },
            { open: '"', close: '"', notIn: ['comment', 'string'] },
            { open: "'", close: "'", notIn: ['comment', 'string'] }
        ],
        surroundingPairs: [
            ['[', ']'],
            ['{', '}'],
            ['(', ')'],
            ['"', '"'],
            ["'", "'"]
        ]
    });
});

test('launch configuration starts an extension host through the compile task', () => {
    const manifest = readJson<Manifest>('package.json');
    const launch = readJson<LaunchConfiguration>('.vscode/launch.json');

    equal(launch.configurations.length, 1);
    const configuration = launch.configurations[0];
    equal(configuration.type, 'extensionHost');
    ok(configuration.args.includes('--extensionDevelopmentPath=${workspaceFolder}'));
    ok(configuration.args.includes('${workspaceFolder}/sample'));
    equal(configuration.preLaunchTask, 'npm: compile');
    ok(Object.hasOwn(manifest.scripts, 'compile'));
});

test('npm and packaging configuration preserves the offline-safe build contract', () => {
    const npmrc = readFileSync(path.join(ROOT, '.npmrc'), 'utf8').trim().split('\n');
    const vscodeignore = readFileSync(path.join(ROOT, '.vscodeignore'), 'utf8').trim().split('\n');

    deepStrictEqual(npmrc, [
        'audit=false',
        'fund=false',
        'update-notifier=false',
        'ignore-scripts=true',
        'save-exact=true'
    ]);
    ok(vscodeignore.includes('src/**'));
    ok(vscodeignore.includes('out/test/**'));
    ok(vscodeignore.includes('out/tools/**'));
    ok(vscodeignore.includes('out/*.vsix'));
});
