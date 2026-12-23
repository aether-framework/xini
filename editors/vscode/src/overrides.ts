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

/** Failed requests in a row after which asking ends; a change of another document ends a request with an error. */
const MAX_FAILURES = 3;

/** Answers that are not complete after which asking ends; each request lets the server read further. */
const MAX_PARTIAL = 6;

/** Answers in a row that are no fuller than the best one after which a limit of the server has been reached. */
const MAX_STALE = 2;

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
 * An answer that is not complete is asked for again after another pause, until one is complete, two in a row are no
 * fuller than the fullest one, or enough have been read. A failed request is repeated in the same way, a few times at
 * most. Never rejects.
 *
 * @param pause waits until the document has been quiet long enough to be worth a request
 * @param cancelled tells whether the editor no longer needs the entries, for example after another change
 * @param ask sends the request
 * @param last the entries that the document shows now, which stay when no request succeeds
 * @returns the entries of the complete answer or of the fullest one; `last` when every request failed; `undefined`
 * when the entries are no longer needed
 */
export async function overrideLenses(
    pause: () => Promise<void>,
    cancelled: () => boolean,
    ask: () => Promise<unknown>,
    last?: readonly OverrideLens[]
): Promise<readonly OverrideLens[] | undefined> {
    let best: readonly OverrideLens[] | undefined;
    let failures = 0;
    let partial = 0;
    let stale = 0;
    while (failures < MAX_FAILURES && partial < MAX_PARTIAL && stale < MAX_STALE) {
        await pause();
        if (cancelled()) {
            return undefined;
        }
        let answer: unknown;
        try {
            answer = await ask();
        } catch {
            // The next attempt asks for the state after the change that ended this one.
            failures++;
            continue;
        }
        const lenses = toLenses(answer);
        if (isObject(answer) && answer.complete === true) {
            return lenses;
        }
        failures = 0;
        partial++;
        if (best === undefined || places(lenses) > places(best)) {
            best = lenses;
            stale = 0;
        } else {
            stale++;
        }
    }
    return best ?? last;
}

/** Collects calls that follow one another closely into one, which runs after the last of them. */
export function bundled<T>(
    run: () => void,
    schedule: (run: () => void) => T,
    unschedule: (timer: T) => void
): { touch(): void; dispose(): void } {
    let timer: T | undefined;
    const dispose = (): void => {
        if (timer !== undefined) {
            unschedule(timer);
            timer = undefined;
        }
    };
    return {
        touch: (): void => {
            dispose();
            timer = schedule(run);
        },
        dispose
    };
}

/** Counts the places that entries lead to. */
function places(lenses: readonly OverrideLens[]): number {
    return lenses.reduce((sum, lens) => sum + lens.targets.length, 0);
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
