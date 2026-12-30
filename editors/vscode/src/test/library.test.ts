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

import { DOCUMENT_SELECTOR, SendRequest, libraryText } from '../library';

/** Answers every request with one fixed result. */
function answering(result: unknown): () => Promise<SendRequest> {
    return () => Promise.resolve(() => Promise.resolve(result));
}

test('the client reports files, unsaved documents and library texts to the server', () => {
    deepStrictEqual(DOCUMENT_SELECTOR, [
        { scheme: 'file', language: 'xini' },
        { scheme: 'untitled', language: 'xini' },
        { scheme: 'xini', language: 'xini' }
    ]);
});

test('asks the server for the address and shows the text of the answer', async () => {
    const sent: unknown[] = [];
    const text = await libraryText('xini:clock/time', () => Promise.resolve((method, parameters) => {
        sent.push([method, parameters]);
        return Promise.resolve({ uri: 'xini:clock/time', languageId: 'xini', version: 0, text: '#xini 1.1\n' });
    }));

    equal(text, '#xini 1.1\n');
    deepStrictEqual(sent, [['xini/libraryText', { uri: 'xini:clock/time' }]]);
});

test('shows an empty text as it is', async () => {
    equal(await libraryText('xini:clock/time', answering({ text: '' })), '');
});

test('says in a comment that the library has no such text', async () => {
    for (const result of [null, undefined, 'text', 5, {}, { text: 5 }]) {
        equal(await libraryText('xini:nothing', answering(result)),
            '; xini:nothing\n; The library of the running XINI language server has no text with this address.\n');
    }
});

test('says in a comment that no server is running or that it did not answer', async () => {
    const silent = '; xini:clock/time\n; The XINI language server did not answer the request for this text.\n';

    equal(await libraryText('xini:clock/time', () => Promise.resolve(undefined)),
        '; xini:clock/time\n; The XINI language server, which holds this text, is not running.\n');
    equal(await libraryText('xini:clock/time', () => Promise.reject(new Error('start failed'))), silent);
    equal(await libraryText('xini:clock/time', () => Promise.resolve(() => Promise.reject(new Error('gone')))), silent);
});

test('keeps an address with line ends inside its comment', async () => {
    equal((await libraryText('xini:a\r\n[s]', answering(null))).split('\n')[0], '; xini:a [s]');
});
