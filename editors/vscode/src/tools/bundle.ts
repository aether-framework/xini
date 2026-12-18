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

import { copyFileSync, mkdirSync } from 'node:fs';
import * as path from 'node:path';

import {
    Environment,
    Located,
    SERVER_JAR_NAME,
    SERVER_JAR_VARIABLE,
    locateJar,
    realEnvironment
} from '../server';

/**
 * Returns the path the packaged extension loads its bundled server jar from.
 *
 * @param extensionPath absolute extension root
 * @returns `out/server/xini-lsp-all.jar` below the extension root
 */
export function bundleTarget(extensionPath: string): string {
    return path.join(extensionPath, 'out', 'server', SERVER_JAR_NAME);
}

/**
 * Selects the jar to bundle: the development-checkout step of the server lookup alone.
 * The setting, the environment variable and an already bundled jar are skipped, so a stale bundle is never copied onto
 * itself and a personal override never ends up in the package.
 *
 * @param environment host paths, file lookup and directory listing
 * @returns the checkout jar, or the lookup's failure message when none or several are found
 */
export function selectBundleSource(environment: Environment): Located {
    const pathApi = environment.platform === 'win32' ? path.win32 : path.posix;
    const bundled = pathApi.join(environment.extensionPath, 'out', 'server', SERVER_JAR_NAME);
    const checkoutOnly: Environment = {
        ...environment,
        development: true,
        env: { ...environment.env, [SERVER_JAR_VARIABLE]: undefined },
        isFile: (file: string): boolean => file !== bundled && environment.isFile(file)
    };
    return locateJar({ javaHome: '', jar: '' }, checkoutOnly);
}

/**
 * Copies the development-checkout jar into the extension output, printing source and target.
 * A failed lookup prints its message and sets exit status 1.
 */
function main(): void {
    const extensionPath = path.resolve(__dirname, '..', '..');
    const source = selectBundleSource(realEnvironment(extensionPath, true));
    if (!source.ok) {
        console.error(source.message);
        process.exitCode = 1;
        return;
    }
    const target = bundleTarget(extensionPath);
    mkdirSync(path.dirname(target), { recursive: true });
    copyFileSync(source.path, target);
    console.log(`Copied ${source.path} to ${target}`);
}

if (require.main === module) {
    main();
}
