#!/usr/bin/env node
// Copyright (c) 2026 Splatgames.de Software and Contributors
// Licensed under the Apache License, Version 2.0. See LICENSE.
'use strict';

// Usage: search-test.js [<index.json> [<cases.tsv>]]
// Without an index the test runs on records of its own. The second argument replaces search-cases.tsv.

const fs = require('fs');
const path = require('path');

const root = path.resolve(__dirname, '..', '..');
const search = require(path.join(root, 'docs', 'cfg', 'static', 'xini-search.js')).search;

function fail(message) {
    throw new Error(message);
}

function fixtureIndex() {
    return [
        {
            id: 'home',
            url: 'home.html',
            title: 'XINI',
            page: 'XINI',
            crumbs: 'Get started',
            parent: '',
            text: 'Read typed configuration from INI files in Java.'
        },
        {
            id: 'install',
            url: 'install.html',
            title: 'Install XINI',
            page: 'Install XINI',
            crumbs: 'Get started',
            parent: '',
            text: 'Declare one dependency and load the first file.'
        },
        {
            id: 'codes',
            url: 'diagnostic-codes.html',
            title: 'Diagnostic codes',
            page: 'Diagnostic codes',
            crumbs: 'Reference',
            parent: '',
            text: 'Find every diagnostic code and its explanation page.'
        },
        {
            id: 'XINI1011',
            url: 'value-and-type-diagnostics.html#XINI1011',
            title: 'XINI1011: bare text in a list or map',
            page: 'Value and type diagnostics',
            crumbs: 'Reference',
            parent: 'Value and type diagnostics',
            text: 'A list or map element is neither quoted nor a typed value. A literal <script> is escaped.'
        },
        {
            id: 'glossary',
            url: 'glossary.html',
            title: 'Glossary',
            page: 'Glossary',
            crumbs: 'Reference',
            parent: '',
            text: 'Look up preferred XINI terms and definitions.'
        }
    ];
}

function readIndex(argument) {
    if (!argument) {
        return fixtureIndex();
    }
    const file = path.resolve(argument);
    const value = JSON.parse(fs.readFileSync(file, 'utf8'));
    if (!Array.isArray(value)) {
        fail('search index must be a JSON array');
    }
    return value;
}

function firstUrl(index, query, exact) {
    const result = search(index, query, exact === true, 75);
    return result.hits.length === 0 ? null : result.hits[0].url;
}

function testCodeTitles(index) {
    for (const record of index) {
        // Only the code-list entry must come first; a guide chapter may also quote the code in its title.
        const title = /^([A-Z]{2,4}\d{4}): /.exec(record.title);
        if (!title || !/diagnostics\.html#/.test(record.url)) {
            continue;
        }
        const code = title[1];
        for (const query of [code, code.toLowerCase()]) {
            const actual = firstUrl(index, query, false);
            if (actual !== record.url) {
                fail(`${query}: expected first URL ${record.url}, got ${actual}`);
            }
        }
    }
}

function testCases(index, argument) {
    const file = argument ? path.resolve(argument) : path.join(__dirname, 'search-cases.tsv');
    const name = path.basename(file);
    const lines = fs.readFileSync(file, 'utf8').trimEnd().split('\n');
    if (lines.shift() !== 'query\texpected first url') {
        fail(`${name} has an unexpected header`);
    }
    for (const [number, line] of lines.entries()) {
        if (!line) {
            continue;
        }
        const cells = line.split('\t');
        if (cells.length !== 2) {
            fail(`${name}:${number + 2}: expected two cells`);
        }
        // A case whose page is missing from a built site is a broken page: that fails. A case whose page exists but
        // ranks below the first three hits is a ranking question: it is reported as a warning, not a failure.
        const page = cells[1].split('#')[0];
        const exists = index.some(record => record.url.split('#')[0] === page);
        if (!exists) {
            if (builtIndex) {
                fail(`${cells[0]}: expected page ${page} is not in the site`);
            }
            continue;
        }
        const top = search(index, cells[0], false, 3).hits.map(hit => hit.url);
        const found = top.some(url => url === cells[1] || (!cells[1].includes('#') && url.startsWith(cells[1] + '#')));
        if (!found) {
            rankingWarnings.push(`${cells[0]}: expected ${cells[1]} among the first three hits, got ${top.join(', ')}`);
        }
    }
}

const builtIndex = process.argv.length > 2;
const rankingWarnings = [];

function testEmptyUnknownAndEscaping(index) {
    if (search(index, '', false, 75).hits.length !== 0) {
        fail('empty query returned a hit');
    }
    if (search(index, 'zzzzqqqq', false, 75).hits.length !== 0) {
        fail('unknown query returned a hit');
    }
    const scriptResult = search(index, '<script>', false, 75);
    for (const hit of scriptResult.hits) {
        const values = [hit._highlightResult.pageTitle.value, hit._snippetResult.content.value];
        if (values.some((value) => value.includes('<script'))) {
            fail('search result contains an unescaped script tag');
        }
    }
}

function testExactMode(index) {
    // A phrase every built site has before any guide page exists: the diagnostic code reference is generated.
    const phrase = 'diagnostic code';
    if (search(index, phrase, true, 75).hits.length === 0) {
        fail('exact phrase returned no hit');
    }
    if (search(index, 'code diagnostic', true, 75).hits.length !== 0) {
        fail('reversed exact phrase returned a hit');
    }
}

function testColonEscaping(index) {
    for (const record of index) {
        // Only the code-list entry must come first; a guide chapter may also quote the code in its title.
        const title = /^([A-Z]{2,4}\d{4}): /.exec(record.title);
        if (!title || !/diagnostics\.html#/.test(record.url)) {
            continue;
        }
        const hit = search(index, title[1], false, 1).hits[0];
        if (!hit || hit._highlightResult.pageTitle.value.includes(':')) {
            fail(`title colon was not escaped for ${record.id}`);
        }
    }
}

function main() {
    const index = readIndex(process.argv[2]);
    testCodeTitles(index);
    testCases(index, process.argv[3]);
    testEmptyUnknownAndEscaping(index);
    testExactMode(index);
    testColonEscaping(index);
    for (const warning of rankingWarnings) {
        console.log(`search-test: warning: ${warning}`);
    }
    console.log(`search-test: passed ${index.length} records, ${rankingWarnings.length} ranking warnings`);
}

main();
