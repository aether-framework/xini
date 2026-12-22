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
import { test } from 'node:test';

import { OVERRIDES_REQUEST, announcesOverrides, overrideLenses } from '../overrides';

const RANGE = { start: { line: 1, character: 0 }, end: { line: 1, character: 7 } };
const BASE = { uri: 'file:///w/base.xini', range: RANGE };
const TOP = { uri: 'file:///w/top.xini', range: RANGE };
const LOCAL = { uri: 'file:///w/local.xini', range: RANGE };

/** Asks once without a pause and answers with one fixed result. */
function lensesOf(result: unknown): Promise<unknown> {
    return overrideLenses(() => Promise.resolve(), () => false, () => Promise.resolve(result));
}

test('the request has the name the server registers', () => {
    equal(OVERRIDES_REQUEST, 'xini/keyOverrides');
});

test('only a server that announces the request is asked', () => {
    equal(announcesOverrides({ experimental: { xiniKeyOverrides: true } }), true);
    for (const capabilities of [undefined, null, {}, { experimental: null }, { experimental: true },
        { experimental: {} }, { experimental: { xiniKeyOverrides: false } }]) {
        equal(announcesOverrides(capabilities), false);
    }
});

test('a key shows both directions with their number and leads to the places', async () => {
    deepStrictEqual(await lensesOf({
        complete: true,
        keys: [
            { name: 'a.b', range: RANGE, overrides: [BASE], overriddenBy: [TOP, LOCAL] },
            { name: 'c', range: RANGE, overrides: [], overriddenBy: [TOP] }
        ]
    }), [
        { title: 'overrides 1', range: RANGE, targets: [BASE] },
        { title: 'overridden by 2', range: RANGE, targets: [TOP, LOCAL] },
        { title: 'overridden by 1', range: RANGE, targets: [TOP] }
    ]);
});

test('numbers of an answer that is not complete are lower bounds', async () => {
    deepStrictEqual(await lensesOf({
        complete: false,
        keys: [{ name: 'a', range: RANGE, overrides: [], overriddenBy: [TOP] }]
    }), [{ title: 'overridden by at least 1', range: RANGE, targets: [TOP] }]);
});

test('parts of an answer without the documented form are left out', async () => {
    for (const result of [null, undefined, 5, 'keys', [], {}, { keys: null }, { complete: true, keys: [null, 5, {}] },
        { complete: true, keys: [{ range: { start: {} }, overrides: [BASE] }] },
        { complete: true, keys: [{ range: RANGE, overrides: 'x', overriddenBy: [null, { uri: 5, range: RANGE }] }] }]) {
        deepStrictEqual(await lensesOf(result), []);
    }
});

test('no request is sent when the document changes during the pause', async () => {
    let quiet = true;
    let asked = 0;
    const lenses = await overrideLenses(() => {
        quiet = false;
        return Promise.resolve();
    }, () => !quiet, () => {
        asked++;
        return Promise.resolve({ complete: true, keys: [] });
    });

    equal(lenses, undefined);
    equal(asked, 0);
});

test('a failed request is repeated after a pause, three times at most', async () => {
    const events: string[] = [];
    const run = (failures: number): Promise<unknown> => overrideLenses(() => {
        events.push('pause');
        return Promise.resolve();
    }, () => false, () => {
        events.push('ask');
        return events.length / 2 <= failures
            ? Promise.reject(new Error('content modified'))
            : Promise.resolve({ complete: true, keys: [] });
    });

    deepStrictEqual(await run(1), []);
    deepStrictEqual(events, ['pause', 'ask', 'pause', 'ask']);
    events.length = 0;
    equal(await run(9), undefined);
    deepStrictEqual(events, ['pause', 'ask', 'pause', 'ask', 'pause', 'ask']);
});
