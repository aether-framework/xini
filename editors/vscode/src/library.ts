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

import { LANGUAGE_ID } from './server';

/** Scheme of the addresses of the texts the XINI library is declared in. */
export const LIBRARY_SCHEME = 'xini';

/** Documents the client reports to the server: files, unsaved documents and the texts of the library. */
export const DOCUMENT_SELECTOR: { readonly scheme: string; readonly language: string }[] = [
    { scheme: 'file', language: LANGUAGE_ID },
    { scheme: 'untitled', language: LANGUAGE_ID },
    { scheme: LIBRARY_SCHEME, language: LANGUAGE_ID }
];

/** Protocol method that returns the text of one library address. */
export const LIBRARY_REQUEST = `${LANGUAGE_ID}/libraryText`;

/** Sends one request to the running language server. */
export type SendRequest = (method: string, parameters: { readonly uri: string }) => Promise<unknown>;

/**
 * Returns the text an editor shows for a library address.
 *
 * Never rejects: an address without a text, a server that is not running and a failed request give a comment that says
 * so, because the editor would otherwise show an error that names neither the cause nor a remedy.
 */
export async function libraryText(
    address: string,
    connect: () => Promise<SendRequest | undefined>
): Promise<string> {
    let result: unknown;
    try {
        const send = await connect();
        if (send === undefined) {
            return notice(address, 'The XINI language server, which holds this text, is not running.');
        }
        result = await send(LIBRARY_REQUEST, { uri: address });
    } catch {
        return notice(address, 'The XINI language server did not answer the request for this text.');
    }
    if (typeof result === 'object' && result !== null && 'text' in result && typeof result.text === 'string') {
        return result.text;
    }
    return notice(address, 'The library of the running XINI language server has no text with this address.');
}

/** Writes a message as comment lines, with the address kept on one line. */
function notice(address: string, message: string): string {
    return `; ${address.replace(/\s+/g, ' ')}\n; ${message}\n`;
}
