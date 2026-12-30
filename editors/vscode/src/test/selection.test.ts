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

import { selectedPart } from '../selection';

test('the kind of a quick fix names the part to select', () => {
    deepStrictEqual(selectedPart('quickfix.xini.select.19.3'), { start: 19, length: 3 });
});

test('every other kind selects nothing', () => {
    for (const kind of [undefined, '', 'quickfix', 'quickfix.xini.select', 'quickfix.xini.select.1',
        'source.fixAll', 'quickfix.xini.select.1.2.3']) {
        equal(selectedPart(kind), undefined);
    }
});
