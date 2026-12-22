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

/** Protocol method that returns which keys of a document override another one and which are overridden. */
export const OVERRIDES_REQUEST = `${LANGUAGE_ID}/keyOverrides`;

/** Attempts for one state of a document; a change of another document ends an attempt with an error. */
const MAX_ATTEMPTS = 3;

/** Zero-based position in the client's encoding, as the protocol writes it. */
export interface ProtocolPosition {
    readonly line: number;
    readonly character: number;
}

/** Range of the protocol. */
export interface ProtocolRange {
    readonly start: ProtocolPosition;
    readonly end: ProtocolPosition;
}

/** Location of the protocol. */
export interface ProtocolLocation {
    readonly uri: string;
    readonly range: ProtocolRange;
}

/** One entry shown above a key, with the places it leads to. */
export interface OverrideLens {
    readonly title: string;
    readonly range: ProtocolRange;
    readonly targets: readonly ProtocolLocation[];
}

/** Tells whether the capabilities of a server announce the request. */
export function announcesOverrides(capabilities: unknown): boolean {
    return isObject(capabilities) && isObject(capabilities.experimental)
        && capabilities.experimental.xiniKeyOverrides === true;
}

/**
 * Asks for the entries of a document once the user has stopped typing.
 *
 * Never rejects. A failed request is repeated after another pause, a few times at most.
 *
 * @param pause waits until the document has been quiet long enough to be worth a request
 * @param cancelled tells whether the editor no longer needs the entries, for example after another change
 * @param ask sends the request
 * @returns the entries, or `undefined` when they are no longer needed or no attempt succeeded
 */
export async function overrideLenses(
    pause: () => Promise<void>,
    cancelled: () => boolean,
    ask: () => Promise<unknown>
): Promise<OverrideLens[] | undefined> {
    for (let attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
        await pause();
        if (cancelled()) {
            return undefined;
        }
        try {
            return toLenses(await ask());
        } catch {
            // The next attempt asks for the state after the change that ended this one.
        }
    }
    return undefined;
}

/** Turns an answer into entries, without the parts that do not have the documented form. */
function toLenses(answer: unknown): OverrideLens[] {
    if (!isObject(answer) || !Array.isArray(answer.keys)) {
        return [];
    }
    const atLeast = answer.complete === true ? '' : 'at least ';
    const lenses: OverrideLens[] = [];
    for (const key of answer.keys as unknown[]) {
        if (!isObject(key) || !isRange(key.range)) {
            continue;
        }
        const lower = locations(key.overrides);
        const higher = locations(key.overriddenBy);
        if (lower.length > 0) {
            lenses.push({ title: `overrides ${atLeast}${lower.length}`, range: key.range, targets: lower });
        }
        if (higher.length > 0) {
            lenses.push({ title: `overridden by ${atLeast}${higher.length}`, range: key.range, targets: higher });
        }
    }
    return lenses;
}

/** Returns the locations in a value that should be an array of them. */
function locations(value: unknown): ProtocolLocation[] {
    return Array.isArray(value) ? (value as unknown[]).filter(isLocation) : [];
}

/** Tells whether a value is a location. */
function isLocation(value: unknown): value is ProtocolLocation {
    return isObject(value) && typeof value.uri === 'string' && isRange(value.range);
}

/** Tells whether a value is a range. */
function isRange(value: unknown): value is ProtocolRange {
    return isObject(value) && isPosition(value.start) && isPosition(value.end);
}

/** Tells whether a value is a position. */
function isPosition(value: unknown): value is ProtocolPosition {
    return isObject(value) && typeof value.line === 'number' && typeof value.character === 'number';
}

/** Tells whether a value is an object with members. */
function isObject(value: unknown): value is Record<string, unknown> {
    return typeof value === 'object' && value !== null;
}
