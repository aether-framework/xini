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

/**
 * The part of the text of a quick fix that the server made up and asks to have selected, so that typing replaces it.
 *
 * The protocol has no caret for a code action, so the kind of the action names the part:
 * `quickfix.xini.select.<start>.<length>`, both in UTF-16 units of the text of the document once all edits of the
 * action are applied.
 */

/** The part of a text to select. */
export interface Part {
    readonly start: number;
    readonly length: number;
}

const KIND = /^quickfix\.xini\.select\.(\d+)\.(\d+)$/;

/** Returns the part that the kind of a code action names, or nothing for every other kind. */
export function selectedPart(kind: string | undefined): Part | undefined {
    const match = KIND.exec(kind ?? '');
    return match === null ? undefined : { start: Number(match[1]), length: Number(match[2]) };
}
