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

import { deepStrictEqual, doesNotThrow, equal, ok } from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import * as path from 'node:path';
import { test } from 'node:test';

const ROOT = path.resolve(__dirname, '..', '..');

interface GrammarPattern {
    readonly match?: string;
    readonly begin?: string;
    readonly end?: string;
    readonly include?: string;
    readonly name?: string;
    readonly captures?: Readonly<Record<string, { readonly name: string }>>;
    readonly beginCaptures?: Readonly<Record<string, { readonly name: string }>>;
    readonly patterns?: readonly GrammarPattern[];
}

interface Grammar {
    readonly scopeName: string;
    readonly patterns: readonly GrammarPattern[];
    readonly repository?: Readonly<Record<string, GrammarPattern>>;
}

/** One scope the emulated scanner assigned, with the text it covers. */
type Token = readonly [scope: string, text: string];

const GRAMMAR = JSON.parse(
    readFileSync(path.join(ROOT, 'syntaxes', 'xini.tmLanguage.json'), 'utf8')
) as Grammar;

/** Every expression source of a pattern, recursively, for the structural tests. */
function sourcesOf(pattern: GrammarPattern): string[] {
    return [pattern.match, pattern.begin, pattern.end]
        .filter((source): source is string => source !== undefined)
        .concat((pattern.patterns ?? []).flatMap(sourcesOf));
}

/** Every scope name a pattern assigns, recursively. */
function namesOf(pattern: GrammarPattern): string[] {
    return [pattern.name, ...Object.values(pattern.captures ?? {}).map((capture) => capture.name),
        ...Object.values(pattern.beginCaptures ?? {}).map((capture) => capture.name)]
        .filter((name): name is string => name !== undefined)
        .concat((pattern.patterns ?? []).flatMap(namesOf));
}

/** All patterns of the grammar including the repository. */
function allPatterns(): GrammarPattern[] {
    return [...GRAMMAR.patterns, ...Object.values(GRAMMAR.repository ?? {})];
}

/** Flattens `include` references of a pattern list into concrete patterns. */
function resolve(patterns: readonly GrammarPattern[]): GrammarPattern[] {
    return patterns.flatMap((pattern) => {
        if (pattern.include === undefined) {
            return [pattern];
        }
        const target = GRAMMAR.repository?.[pattern.include.slice(1)];
        if (target === undefined) {
            throw new Error(`unknown include ${pattern.include}`);
        }
        return resolve([target]);
    });
}

/** An open begin/end rule while scanning. */
interface Frame {
    readonly rule: GrammarPattern;
}

/**
 * Scans lines the way vscode-textmate does: every line is scanned with a line feed appended, at each position the
 * earliest match wins (an end pattern wins a tie, then the earlier pattern), and a begin/end rule carries over to the
 * following lines. Returns the whole-match name and every numbered capture of each match taken.
 */
function scanLines(lines: readonly string[]): Token[] {
    const tokens: Token[] = [];
    const stack: Frame[] = [];
    for (const raw of lines) {
        const line = `${raw}\n`;
        let position = 0;
        let chunkStart = 0;
        const flush = (until: number): void => {
            const top = stack[stack.length - 1];
            if (top?.rule.name !== undefined && until > chunkStart) {
                tokens.push([top.rule.name, line.slice(chunkStart, until).replace(/\n$/, '')]);
            }
        };
        while (position <= line.length) {
            const top = stack[stack.length - 1];
            const candidates = resolve(top === undefined ? GRAMMAR.patterns : top.rule.patterns ?? []);
            let best: { readonly pattern?: GrammarPattern; readonly match: RegExpExecArray } | undefined;
            if (top !== undefined) {
                const expression = new RegExp(top.rule.end as string, 'gdm');
                expression.lastIndex = position;
                const match = expression.exec(line);
                if (match !== null) {
                    best = { match };
                }
            }
            for (const pattern of candidates) {
                const expression = new RegExp((pattern.match ?? pattern.begin) as string, 'gdm');
                expression.lastIndex = position;
                const match = expression.exec(line);
                if (match !== null && (best === undefined || match.index < best.match.index)) {
                    best = { pattern, match };
                }
            }
            if (best === undefined) {
                break;
            }
            const match = best.match;
            const end = match.index + match[0].length;
            if (best.pattern === undefined) {
                flush(end);
                stack.pop();
                chunkStart = end;
            } else {
                const pattern = best.pattern;
                const captures = pattern.captures ?? pattern.beginCaptures ?? {};
                if (pattern.begin !== undefined) {
                    chunkStart = match.index;
                    stack.push({ rule: pattern });
                } else if (pattern.name !== undefined) {
                    tokens.push([pattern.name, match[0]]);
                }
                for (const [group, capture] of Object.entries(captures)) {
                    const text = match[Number(group)];
                    if (text !== undefined) {
                        tokens.push([capture.name, text]);
                    }
                }
            }
            position = end > match.index ? end : match.index + 1;
        }
        flush(line.length);
    }
    return tokens;
}

/** Scans one line. */
function scan(line: string): Token[] {
    return scanLines([line]);
}

/** Returns the texts the scanner assigned to one scope on a line. */
function textsOf(line: string, scope: string): string[] {
    return scan(line).filter(([name]) => name === scope).map(([, text]) => text);
}

/** Returns every scope name used anywhere on a line. */
function scopesOf(line: string): string[] {
    return scan(line).map(([name]) => name);
}

const UNIT = 'constant.numeric.unit.xini';

test('every pattern compiles as a JavaScript regular expression and names a xini scope', () => {
    equal(GRAMMAR.scopeName, 'source.xini');
    ok(GRAMMAR.patterns.length > 0);
    for (const pattern of allPatterns()) {
        for (const source of sourcesOf(pattern)) {
            doesNotThrow(() => new RegExp(source, 'gdm'), source);
        }
        const names = namesOf(pattern);
        if (pattern.include === undefined && pattern.patterns === undefined) {
            ok(names.length > 0, String(pattern.match ?? pattern.begin));
        }
        for (const name of names) {
            ok(name.endsWith('.xini'), name);
        }
    }
});

test('patterns use only the regular expression subset Oniguruma reads the same way', () => {
    for (const source of allPatterns().flatMap(sourcesOf)) {
        ok(!/\\[wWdDsSbB]/.test(source), `class whose meaning differs between engines in ${source}`);
        ok(!/\\[hHAGzZ]/.test(source), `anchor or class unknown to JavaScript in ${source}`);
        ok(!/(?<!\\)[*+?}]\+/.test(source), `possessive quantifier in ${source}`);
        for (const lookbehind of source.matchAll(/\(\?<[=!]((?:\\.|\[[^\]]*\]|[^()])*)\)/g)) {
            ok(!/(?<!\\)[*+?{|]/.test(lookbehind[1].replace(/\[[^\]]*\]/g, '')),
                `variable-length lookbehind in ${source}`);
        }
    }
});

test('colours a semicolon line as a comment', () => {
    deepStrictEqual(scan('; note'), [['comment.line.semicolon.xini', '; note']]);
    deepStrictEqual(textsOf('  ; indented', 'comment.line.semicolon.xini'), ['; indented']);
});

test('colours a number-sign line that is no directive as a comment', () => {
    deepStrictEqual(scan('# note'), [['comment.line.number-sign.xini', '# note']]);
    deepStrictEqual(scan('#!/x'), [['comment.line.number-sign.xini', '#!/x']]);
    deepStrictEqual(scan('#'), [['comment.line.number-sign.xini', '#']]);
});

test('colours a directive name and its quoted argument', () => {
    deepStrictEqual(scan('#xini 1'), [
        ['keyword.control.directive.xini', '#xini'],
        ['constant.numeric.xini', '1']
    ]);
    deepStrictEqual(scan("#include 'base.xini'"), [
        ['keyword.control.directive.xini', '#include'],
        ['string.quoted.single.xini', "'base.xini'"]
    ]);
    deepStrictEqual(scan('#if DEBUG'), [['keyword.control.directive.xini', '#if']]);
});

test('marks a line that starts with an attribute opener as reserved', () => {
    deepStrictEqual(scan('#[x]'), [['invalid.illegal.reserved-attribute.xini', '#[x]']]);
    deepStrictEqual(scan('  #![x]'), [['invalid.illegal.reserved-attribute.xini', '#![x]']]);
    deepStrictEqual(scan('#[intrinsics]'), [['invalid.illegal.reserved-attribute.xini', '#[intrinsics]']]);
    deepStrictEqual(scan('# [x]'), [['comment.line.number-sign.xini', '# [x]']]);
});

test('keeps a number-sign name followed by a delimiter a comment', () => {
    deepStrictEqual(scan('#debug = 1'), [['comment.line.number-sign.xini', '#debug = 1']]);
    deepStrictEqual(scan('#debug: 1'), [['comment.line.number-sign.xini', '#debug: 1']]);
});

test('colours the name of a section', () => {
    deepStrictEqual(textsOf('[server]', 'entity.name.section.xini'), ['server']);
    deepStrictEqual(textsOf('[a.b]', 'entity.name.section.xini'), ['a.b']);
});

test('colours the head of a unit declaration and the literals of its body', () => {
    const line = 'unit Ticks: long { t = 1, sec = 20t }';
    deepStrictEqual(textsOf(line, 'keyword.other.unit.xini'), ['unit']);
    deepStrictEqual(textsOf(line, 'entity.name.type.quantity.xini'), ['Ticks']);
    deepStrictEqual(textsOf(line, UNIT), ['20t']);
    deepStrictEqual(textsOf(line, 'constant.numeric.xini'), ['1']);
});

test('colours a public unit declaration', () => {
    deepStrictEqual(scan('pub unit Health {'), [
        ['storage.modifier.xini', 'pub'],
        ['keyword.other.unit.xini', 'unit'],
        ['entity.name.type.quantity.xini', 'Health']
    ]);
});

test('needs a name and a colon or brace after unit for a unit head', () => {
    for (const line of ['unitary = 1', 'unit = 5', 'unit Ticks = 5']) {
        const scopes = scopesOf(line);
        ok(!scopes.includes('keyword.other.unit.xini'), line);
        ok(!scopes.includes('entity.name.type.quantity.xini'), line);
    }
});

test('colours unit literals whatever the type of the key', () => {
    deepStrictEqual(textsOf('respawn: Ticks = 60t', UNIT), ['60t']);
    deepStrictEqual(textsOf('x = 1minute30sec', UNIT), ['1minute30sec']);
    deepStrictEqual(textsOf('y = -2.5hp', UNIT), ['-2.5hp']);
    deepStrictEqual(textsOf('delay = 40t', UNIT), ['40t']);
    deepStrictEqual(textsOf('x = 1_000t', UNIT), ['1_000t']);
});

test('colours no unit literal in other runs of digits and letters', () => {
    for (const line of ['v = 0x1F', 'v = 1.5.2t', 'v = t20', 'v = abc5t', 'v = 1e5', 'v = 0b1h']) {
        deepStrictEqual(textsOf(line, UNIT), [], line);
    }
});

test('colours quoted strings and no comment inside them', () => {
    deepStrictEqual(scan('motd = "a ; b"'), [['string.quoted.double.xini', '"a ; b"']]);
    deepStrictEqual(scan("p = 'x'"), [['string.quoted.single.xini', "'x'"]]);
    deepStrictEqual(scan("p = 'a ; b'"), [['string.quoted.single.xini', "'a ; b'"]]);
    deepStrictEqual(textsOf('motd = "say \\"hi\\"" ; note', 'string.quoted.double.xini'), ['"say \\"hi\\""']);
});

test('colours an inline semicolon after a blank as a comment', () => {
    deepStrictEqual(scan('port = 8080 ; default'), [
        ['constant.numeric.xini', '8080'],
        ['comment.line.semicolon.xini', '; default']
    ]);
    deepStrictEqual(textsOf('path = a;b', 'comment.line.semicolon.xini'), []);
});

test('colours plain numbers', () => {
    deepStrictEqual(scan('port: int = 25565'), [['constant.numeric.xini', '25565']]);
    deepStrictEqual(textsOf('v = 0x1F', 'constant.numeric.xini'), ['0x1F']);
    deepStrictEqual(textsOf('v = -1.5e3', 'constant.numeric.xini'), ['-1.5e3']);
    deepStrictEqual(textsOf('host = 10.0.0.1', 'constant.numeric.xini'), []);
});

const DIRECTIVE = 'keyword.control.directive.xini';
const HASH_COMMENT = 'comment.line.number-sign.xini';
const SEMI_COMMENT = 'comment.line.semicolon.xini';
const MODIFIER = 'storage.modifier.xini';
const SECTION = 'entity.name.section.xini';

test('takes only the reserved directive names as directives and every other number-sign line as a comment', () => {
    for (const line of [
        '#TODO tidy up', '#Database settings', '#includes x', '#INCLUDE', '#if!DEBUG', '#endif;',
        "#include'base.xini'", '#elseif DEBUG', '#include = yes', '#if=1', '#unsafe = 1', '#feature: x', '#features x', '#Unsafe', '#inlcude x', '#!/usr/bin/env xini'
    ]) {
        deepStrictEqual(scan(line), [[HASH_COMMENT, line]], line);
    }
    deepStrictEqual(scan("#include? 'local.xini'"), [
        [DIRECTIVE, '#include?'],
        ['string.quoted.single.xini', "'local.xini'"]
    ]);
    for (const line of ['#if(DEBUG)', '#endif', '  #else', '#pragma once', '#elifdef X', '#region the 5 label',
        '#feature x', '#preview', '#unsafe']) {
        equal(scan(line)[0][0], DIRECTIVE, line);
    }
    deepStrictEqual(scan('#endif ; server block'), [[DIRECTIVE, '#endif'], [SEMI_COMMENT, '; server block']]);
});

test('matches section headers in linear time', () => {
    for (const line of ['[' + ' '.repeat(4000), '  [' + ' \t'.repeat(1000), '[a' + ' \t'.repeat(1000) + 'x']) {
        const started = performance.now();
        scan(line);
        const elapsed = performance.now() - started;
        ok(elapsed < 100, `${elapsed} ms for ${line.length} characters`);
    }
});

test('colours the comment behind a value after a blank and behind a section header', () => {
    deepStrictEqual(textsOf('port = 8080 # default', HASH_COMMENT), ['# default']);
    deepStrictEqual(textsOf('pw = abc #1', HASH_COMMENT), ['#1']);
    deepStrictEqual(textsOf('[server]# main', HASH_COMMENT), ['# main']);
    deepStrictEqual(textsOf('[server] # main', HASH_COMMENT), ['# main']);
    deepStrictEqual(textsOf('[server];main', SEMI_COMMENT), [';main']);
    deepStrictEqual(textsOf('color = #ff0000', HASH_COMMENT), []);
    deepStrictEqual(textsOf('url = http://host/#top', HASH_COMMENT), []);
    deepStrictEqual(textsOf('color = #ff0000 ; red', SEMI_COMMENT), ['; red']);
});

test('reads a value that starts with a comment character as text', () => {
    deepStrictEqual(scan('x = ; note'), [['string.unquoted.xini', '; note']]);
    deepStrictEqual(textsOf('x =\t# note', HASH_COMMENT), []);
    deepStrictEqual(textsOf('x = ;a ; b', SEMI_COMMENT), ['; b']);
});

test('keeps the content of text blocks a string over several lines', () => {
    const tokens = scanLines(['t = """', '#if DEBUG', '; not a comment, [a] 5t', '"""', '[next]']);
    deepStrictEqual(tokens.filter(([name]) => name === 'string.quoted.triple.xini').map(([, text]) => text),
        ['"""', '#if DEBUG', '; not a comment, [a] 5t', '"""']);
    deepStrictEqual(tokens.filter(([name]) => name === SECTION), [[SECTION, 'next']]);
    const raw = scanLines(["t = '''", '[a]', "'''"]);
    ok(!raw.some(([name]) => name === SECTION));
    deepStrictEqual(raw.filter(([name]) => name === 'string.quoted.triple.xini').length, 3);
});

test('colours timestamps and suffixed numbers as what they are, never as units', () => {
    deepStrictEqual(textsOf('since = 2026-10-06', 'constant.other.timestamp.xini'), ['2026-10-06']);
    deepStrictEqual(textsOf('t = 2026-10-06T12:30:00Z', 'constant.other.timestamp.xini'), ['2026-10-06T12:30:00Z']);
    deepStrictEqual(textsOf('t = 12:30:15', 'constant.other.timestamp.xini'), ['12:30:15']);
    deepStrictEqual(textsOf('t = 2026-10-06T12:30+02:00', UNIT), []);
    deepStrictEqual(textsOf('x = 5L', 'constant.numeric.xini'), ['5L']);
    deepStrictEqual(textsOf('x = 1.5e3f', 'constant.numeric.xini'), ['1.5e3f']);
    for (const line of ['x = 5L', 'x = 1.5e3f', 'x = 2026-10-06', 'x = 1e5s', 'x = 12:30']) {
        deepStrictEqual(textsOf(line, UNIT), [], line);
    }
    deepStrictEqual(scan('x = 1e5s'), []);
});

test('colours modifiers and the header of a modified section', () => {
    deepStrictEqual(scan('read-only [a]'), [[MODIFIER, 'read-only'], [SECTION, 'a']]);
    deepStrictEqual(scan('secret [a]'), [[MODIFIER, 'secret'], [SECTION, 'a']]);
    deepStrictEqual(scan('final [s]'), [[MODIFIER, 'final'], [SECTION, 's']]);
    deepStrictEqual(scan('secret read-only [a.b] ; c'), [
        [MODIFIER, 'secret read-only'], [SECTION, 'a.b'], [SEMI_COMMENT, '; c']
    ]);
    deepStrictEqual(textsOf('open(app.prod) [a]', MODIFIER), ['open(app.prod)']);
    deepStrictEqual(textsOf('deprecated("use x") [a]', MODIFIER), ['deprecated("use x")']);
    deepStrictEqual(textsOf('raed-only [a]', MODIFIER), []);
});

test('starts a quoted string only at the start of a value', () => {
    deepStrictEqual(textsOf("note = don't say it's fine", 'string.quoted.single.xini'), []);
    deepStrictEqual(textsOf("note = it's 'x'", 'string.quoted.single.xini'), []);
    deepStrictEqual(textsOf("note = 'x'", 'string.quoted.single.xini'), ["'x'"]);
    deepStrictEqual(textsOf("l = [1, 'a']", 'string.quoted.single.xini'), ["'a'"]);
    deepStrictEqual(textsOf('x = say "hi"', 'string.quoted.double.xini'), []);
});

test('ties the scanner to the Oniguruma reading: ASCII classes and an appended line feed', () => {
    deepStrictEqual(textsOf('x = 1٣t', UNIT), []);
    deepStrictEqual(scan('; noteé'), [[SEMI_COMMENT, '; noteé']]);
});

test('colours the attributes and documentation comments of library texts', () => {
    const attribute = 'storage.modifier.attribute.xini';
    const documentation = 'comment.line.documentation.xini';

    deepStrictEqual(scan('    #[intrinsic]'), [[attribute, '#[intrinsic]']]);
    deepStrictEqual(scan('#[stable(version = "1.1")]'), [[attribute, '#[stable(version = "1.1")]']]);
    deepStrictEqual(scan('#![stable(version = "1.0")]'), [[attribute, '#![stable(version = "1.0")]']]);
    deepStrictEqual(scan('//! Methods of `List<T>`, from 5s.'), [
        [documentation, '//! Methods of `List<T>`, from 5s.']
    ]);
    deepStrictEqual(scan('    /// [demo] # 443'), [[documentation, '/// [demo] # 443']]);
    deepStrictEqual(textsOf('a = /// x', documentation), []);
});
