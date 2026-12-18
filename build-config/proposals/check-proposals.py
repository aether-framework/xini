#!/usr/bin/env python3
# Copyright (c) 2026 Splatgames.de Software and Contributors
# Licensed under the Apache License, Version 2.0. See LICENSE.
"""Check that every XINI proposal (XIP) follows the fixed format of proposals/README.md.

Usage:
  check-proposals.py [PROJECT_ROOT]   check proposals/ of the project (default: the project of this script)
  check-proposals.py --self-test      check that every rule actually detects what it claims to

Rules, each reported with its name:
  file-name      a proposal is proposals/XIP-NNNN-<kebab-title>.md; no other file lies in proposals/
  numbering      numbers are unique and contiguous from 0001
  title          line 1 is "# XIP-NNNN: <Title>"; the number matches the file; the file name is the title in lower
                 case, words joined by hyphens, parenthesised parts left out
  header         the header table has exactly the fields XIP, Title, Project, Author, Status, Target, Language level,
                 Created, Issues in this order, each with an allowed value; Project is one of the seven projects
  sections       the ten sections are present as "## " headings, in order, nothing else at that level, none empty
  summary        Summary has at most three sentences and 120 words
  open-questions an Accepted or Implemented proposal has no open question ("None." ...)
  placeholder    no template placeholder "[[...]]" is left outside code
  index          the index table of proposals/README.md lists every proposal once, grouped by project in the order of
                 the projects and sorted by number inside a project, with title, project, status and target equal to
                 its header
  fences         code fences are balanced
  line-length    prose lines have 120 characters at most; tables, code and link definitions are exempt
  whitespace     no trailing whitespace, no tab outside code, the file ends with exactly one newline
  template       proposals/TEMPLATE.md exists and has the header fields and the sections of the format, in order
  emoji          no emoji in a proposal or in the template; emojis belong to the explanatory part of README.md only
  research       a research note is proposals/research/<file name of an existing proposal>
  planning       a proposal does not refer to planning material (ai-docs, build-config/implementation, research notes,
                 the decision register, .claude/)

Exit code 0 when every proposal conforms, 1 otherwise.
"""
import datetime
import os
import re
import sys

FIELDS = ['XIP', 'Title', 'Project', 'Author', 'Status', 'Target', 'Language level', 'Created', 'Issues']
PROJECTS = ['Bonsai', 'Origami', 'Samurai', 'Kanji', 'Kabuki', 'Kanna', 'Kaizen']
STATUSES = ['Draft', 'Review', 'Accepted', 'Rejected', 'Implemented', 'Withdrawn']
SECTIONS = ['Summary', 'Motivation', 'Design', 'Versioning', 'Compatibility', 'Security', 'Conformance',
            'Alternatives', 'Prior art', 'Open questions']
INDEX_HEADER = '| XIP | Title | Project | Status | Target |'
INDEX_RULE = '|---|---|---|---|---|'
MAX_LINE = 120
MAX_SUMMARY_SENTENCES = 3
MAX_SUMMARY_WORDS = 120

FILE_NAME = re.compile(r'XIP-(\d{4})-([a-z0-9]+(?:-[a-z0-9]+)*)\.md')
TITLE_LINE = re.compile(r'# XIP-(\d{4}): (.+)')
TARGET = re.compile(r'(?:0|[1-9]\d*)\.(?:0|[1-9]\d*)\.0|unscheduled')
LEVEL = re.compile(r'`#xini [1-9]\d*(?:\.\d+)?`|none')
DATE = re.compile(r'\d{4}-\d{2}-\d{2}')
LINK = r'\[[^\]]+\]\(https://[^)\s]+\)'
ISSUES = re.compile(r'none yet|' + LINK + r'(?:, ' + LINK + r')*')
FENCE = re.compile(r'\s*(```|~~~)')
LINK_DEFINITION = re.compile(r'\s*\[[^\]]+\]:\s')
PLACEHOLDER = re.compile(r'\[\[[^\]]*\]\]')
PLANNING = re.compile(r'ai-docs|build-config/implementation|proposals/research|research/XIP-|decision[- ]register'
                      r'|\.claude/')
INDEX_ROW = re.compile(r'\| \[(\d{4})\]\((XIP-\d{4}-[a-z0-9-]+\.md)\) \| (.+?) \| (.+?) \| (.+?) \| (.+?) \|')
EMOJI = re.compile('[\U0001F000-\U0001FAFF\u2600-\u27BF\u2B00-\u2BFF\u3297\u3299\uFE0F\u200D]')
OTHER_FILES = {'README.md', 'TEMPLATE.md', 'research'}


def kebab(title):
    """Returns the file-name form of a title: lower case ASCII words joined by hyphens, parenthesised parts left out."""
    return re.sub(r'[^a-z0-9]+', '-', re.sub(r'\([^)]*\)', '', title).lower()).strip('-')


def code_mask(lines):
    """Returns per line whether it is part of a fenced code block, fence lines included."""
    mask = []
    fence = None
    for line in lines:
        match = FENCE.match(line)
        if fence is None and match:
            fence = match.group(1)
            mask.append(True)
        elif fence is not None and match and match.group(1) == fence and line.strip() == fence:
            fence = None
            mask.append(True)
        else:
            mask.append(fence is not None)
    return mask, fence is not None


def sentences(text):
    """Counts the sentences of a paragraph, with code spans and link targets removed."""
    text = re.sub(r'`[^`]*`', 'CODE', text)
    text = re.sub(r'\]\([^)]*\)', ']', text)
    text = re.sub(r'\b(e\.g|i\.e|etc|vs)\.', 'X', text)
    parts = [part for part in re.split(r'(?<=[.!?])\s+(?=[A-Z"(*\[])', text.strip()) if part.strip()]
    return len(parts)


def check_proposal(name, text, errors):
    """Checks one proposal file; returns (number, title, status, target) or None when its header is unusable."""
    def error(line, rule, message):
        errors.append(f'proposals/{name}:{line}: [{rule}] {message}')

    file_match = FILE_NAME.fullmatch(name)
    if not file_match:
        error(1, 'file-name', 'the name must be XIP-NNNN-<kebab-title>.md')
    lines = text.split('\n')
    if not text.endswith('\n') or text.endswith('\n\n'):
        error(len(lines), 'whitespace', 'the file must end with exactly one newline')
    if lines and lines[-1] == '':
        lines = lines[:-1]
    mask, open_fence = code_mask(lines)
    if open_fence:
        error(len(lines), 'fences', 'a code fence is not closed')

    for number, (line, in_code) in enumerate(zip(lines, mask), start=1):
        if line != line.rstrip():
            error(number, 'whitespace', 'trailing whitespace')
        if not in_code and '\t' in line:
            error(number, 'whitespace', 'tab outside code')
        stripped = line.strip()
        if not in_code and len(line) > MAX_LINE and not stripped.startswith('|') \
                and not LINK_DEFINITION.match(line):
            error(number, 'line-length', f'{len(line)} characters, at most {MAX_LINE}')
        placeholder = PLACEHOLDER.search(re.sub(r'`[^`]*`', '', line)) if not in_code else None
        if placeholder:
            error(number, 'placeholder', f'template placeholder left: {placeholder.group(0)}')
        emoji = EMOJI.search(line)
        if emoji:
            error(number, 'emoji', f'emoji U+{ord(emoji.group(0)):04X}; proposals carry no emoji')
        planning = PLANNING.search(line)
        if planning:
            error(number, 'planning', f'reference to planning material: {planning.group(0)}')

    # Title line.
    title_match = TITLE_LINE.fullmatch(lines[0]) if lines else None
    title = None
    if not title_match:
        error(1, 'title', 'line 1 must be "# XIP-NNNN: <Title>"')
    else:
        title = title_match.group(2)
        if file_match and title_match.group(1) != file_match.group(1):
            error(1, 'title', f'number {title_match.group(1)} differs from the file name')
        if file_match and kebab(title) != file_match.group(2):
            error(1, 'title', f'the file name must end in "-{kebab(title)}.md" for the title "{title}"')
        if not title[0].isupper() or title.endswith('.'):
            error(1, 'title', 'the title is in sentence case, starts with a capital letter and has no full stop')

    # Header table: lines 3 to 12, framed by blank lines.
    values = {}
    expected = ['', '| Field | Value |', '|---|---|']
    header_ok = True
    for offset, want in enumerate(expected, start=1):
        if len(lines) <= offset or lines[offset] != want:
            error(offset + 1, 'header', f'expected "{want}"')
            header_ok = False
    if header_ok:
        for index, field in enumerate(FIELDS):
            number = 4 + index
            line = lines[number] if len(lines) > number else ''
            match = re.fullmatch(r'\| ([^|]+?) \| (.+?) \|', line)
            if not match or match.group(1) != field:
                error(number + 1, 'header', f'field {index + 1} must be "| {field} | <value> |"')
                header_ok = False
                break
            values[field] = match.group(2)
        end = 4 + len(FIELDS)
        if header_ok and (len(lines) <= end + 1 or lines[end] != '' or not lines[end + 1].startswith('## ')):
            error(end + 1, 'header', 'the header table has exactly eight fields and a blank line, then "## Summary"')
    if len(values) == len(FIELDS):
        check_values(values, file_match, title, error)

    # Sections.
    headings = [(number, line[3:]) for number, (line, in_code) in enumerate(zip(lines, mask), start=1)
                if not in_code and line.startswith('## ')]
    tops = [number for number, (line, in_code) in enumerate(zip(lines, mask), start=1)
            if not in_code and line.startswith('# ') and number != 1]
    for number in tops:
        error(number, 'sections', 'only line 1 is a "# " heading')
    names = [heading for _, heading in headings]
    if names != SECTIONS:
        for heading_line, heading in headings:
            if heading not in SECTIONS:
                error(heading_line, 'sections', f'"## {heading}" is not a section; use "###" below a section')
        missing = [section for section in SECTIONS if section not in names]
        if missing:
            error(1, 'sections', 'missing: ' + ', '.join(missing))
        known = [heading for heading in names if heading in SECTIONS]
        if known != [section for section in SECTIONS if section in known]:
            error(1, 'sections', 'sections out of order or repeated: ' + ', '.join(known))
    bodies = {}
    for index, (heading_line, heading) in enumerate(headings):
        end = headings[index + 1][0] - 1 if index + 1 < len(headings) else len(lines)
        body = '\n'.join(lines[heading_line:end]).strip()
        bodies.setdefault(heading, body)
        if not body:
            error(heading_line, 'sections', f'"## {heading}" is empty; write "None." and the reason')

    summary = bodies.get('Summary')
    if summary:
        count = sentences(' '.join(summary.split('\n')))
        words = len(summary.split())
        if count > MAX_SUMMARY_SENTENCES:
            error(headings[names.index('Summary')][0], 'summary',
                  f'{count} sentences, at most {MAX_SUMMARY_SENTENCES}')
        if words > MAX_SUMMARY_WORDS:
            error(headings[names.index('Summary')][0], 'summary', f'{words} words, at most {MAX_SUMMARY_WORDS}')
    open_questions = bodies.get('Open questions')
    if open_questions is not None and values.get('Status') in ('Accepted', 'Implemented') \
            and not open_questions.startswith('None.'):
        error(headings[names.index('Open questions')][0], 'open-questions',
              f'a proposal that is {values["Status"]} has no open question; the section reads "None." and why')

    if not file_match:
        return None
    return (file_match.group(1), values.get('Title'), values.get('Project'), values.get('Status'), values.get('Target'))


def check_values(values, file_match, title, error):
    """Checks the values of the header fields."""
    line = {field: 5 + index for index, field in enumerate(FIELDS)}
    if file_match and values['XIP'] != file_match.group(1):
        error(line['XIP'], 'header', f'XIP must be {file_match.group(1)}, the number of the file name')
    if title is not None and values['Title'] != title:
        error(line['Title'], 'header', 'Title must equal the title in line 1')
    if values['Author'].startswith('[[') or not values['Author'].strip():
        error(line['Author'], 'header', 'Author names a person')
    if values['Project'] not in PROJECTS:
        error(line['Project'], 'header', 'Project must be one of ' + ', '.join(PROJECTS))
    if values['Status'] not in STATUSES:
        error(line['Status'], 'header', 'Status must be one of ' + ', '.join(STATUSES))
    if not TARGET.fullmatch(values['Target']):
        error(line['Target'], 'header', 'Target must be a release version X.Y.0, such as 0.2.0, or "unscheduled"')
    if not LEVEL.fullmatch(values['Language level']):
        error(line['Language level'], 'header', 'Language level must be `#xini N` or `#xini N.M` in code font, or "none"')
    created = values['Created']
    valid = DATE.fullmatch(created) is not None
    if valid:
        try:
            datetime.date.fromisoformat(created)
        except ValueError:
            valid = False
    if not valid:
        error(line['Created'], 'header', 'Created must be a date YYYY-MM-DD')
    if not ISSUES.fullmatch(values['Issues']):
        error(line['Issues'], 'header', 'Issues must be "none yet" or Markdown links to https URLs, separated by ", "')


def check_index(readme, proposals, errors):
    """Checks the index table of proposals/README.md against the headers of the proposal files."""
    lines = readme.split('\n')
    try:
        start = lines.index(INDEX_HEADER)
    except ValueError:
        errors.append(f'proposals/README.md:1: [index] the index table "{INDEX_HEADER}" is missing')
        return
    if start + 1 >= len(lines) or lines[start + 1] != INDEX_RULE:
        errors.append(f'proposals/README.md:{start + 2}: [index] expected "{INDEX_RULE}"')
        return
    rows = []
    number = start + 2
    while number < len(lines) and lines[number].startswith('|'):
        match = INDEX_ROW.fullmatch(lines[number])
        if not match:
            errors.append(f'proposals/README.md:{number + 1}: [index] row must be '
                          f'"| [NNNN](XIP-NNNN-title.md) | Title | Project | Status | Target |"')
        else:
            rows.append((number + 1, match.groups()))
        number += 1
    listed = [groups[0] for _, groups in rows]
    if len(set(listed)) != len(listed):
        errors.append(f'proposals/README.md:{start + 1}: [index] each number is listed once')
    order = [(PROJECTS.index(groups[3]) if groups[3] in PROJECTS else len(PROJECTS), groups[0]) for _, groups in rows]
    if order != sorted(order):
        errors.append(f'proposals/README.md:{start + 1}: [index] rows must be grouped by project in the order '
                      + ', '.join(PROJECTS) + ', and sorted by number inside a project')
    by_number = {groups[0]: (row, groups) for row, groups in rows}
    for file_name, (xip, title, project, status, target) in sorted(proposals.items()):
        if xip not in by_number:
            errors.append(f'proposals/README.md:{start + 1}: [index] {file_name} is not listed')
            continue
        row, (_, link, row_title, row_project, row_status, row_target) = by_number[xip]
        if link != file_name:
            errors.append(f'proposals/README.md:{row}: [index] the link must be {file_name}')
        for field, want, have in (('title', title, row_title), ('project', project, row_project),
                                  ('status', status, row_status), ('target', target, row_target)):
            if want is not None and want != have:
                errors.append(f'proposals/README.md:{row}: [index] {field} "{have}" differs from the header "{want}"')
    known = {result[0] for result in proposals.values()}
    for row, groups in rows:
        if groups[0] not in known:
            errors.append(f'proposals/README.md:{row}: [index] XIP {groups[0]} has no proposal file')


def check_template(template, errors):
    """Checks that the template carries the fields and sections of the format, in order."""
    if template is None:
        errors.append('proposals/TEMPLATE.md:1: [template] the template is missing')
        return
    lines = template.split('\n')
    mask, _ = code_mask(lines)
    fields = [match.group(1) for line in lines[4:]
              for match in [re.fullmatch(r'\| ([^|]+?) \| .+ \|', line)] if match][:len(FIELDS)]
    if fields != FIELDS:
        errors.append('proposals/TEMPLATE.md:5: [template] header fields must be ' + ', '.join(FIELDS))
    for number, line in enumerate(lines, start=1):
        emoji = EMOJI.search(line)
        if emoji:
            errors.append(f'proposals/TEMPLATE.md:{number}: [emoji] emoji U+{ord(emoji.group(0)):04X}; the template '
                          f'carries no emoji')
    headings = [line[3:] for line, in_code in zip(lines, mask) if not in_code and line.startswith('## ')]
    if headings != SECTIONS:
        errors.append('proposals/TEMPLATE.md:1: [template] sections must be ' + ', '.join(SECTIONS))


def check_all(files, readme, research):
    """Checks a set of proposals: files maps names in proposals/ to their text (None for directories)."""
    errors = []
    proposals = {}
    for name in sorted(files):
        if name in OTHER_FILES:
            continue
        if not name.startswith('XIP-'):
            errors.append(f'proposals/{name}:1: [file-name] only proposals, README.md, TEMPLATE.md and research/ '
                          f'belong here')
            continue
        result = check_proposal(name, files[name], errors)
        if result:
            proposals[name] = result
    numbers = sorted(result[0] for result in proposals.values())
    if len(set(numbers)) != len(numbers):
        duplicates = sorted({number for number in numbers if numbers.count(number) > 1})
        errors.append('proposals:1: [numbering] numbers used twice: ' + ', '.join(duplicates))
    expected = [f'{number:04d}' for number in range(1, len(set(numbers)) + 1)]
    if sorted(set(numbers)) != expected:
        errors.append('proposals:1: [numbering] numbers must run from 0001 without gaps, found: ' + ', '.join(numbers))
    check_index(readme, proposals, errors)
    check_template(files.get('TEMPLATE.md'), errors)
    for name in sorted(research):
        if not FILE_NAME.fullmatch(name):
            errors.append(f'proposals/research/{name}:1: [research] the name must be XIP-NNNN-<kebab-title>.md')
        elif name not in proposals:
            same = [proposal for proposal in proposals if proposal[:8] == name[:8]]
            hint = f'; rename it to {same[0]}' if same else '; no proposal has this number'
            errors.append(f'proposals/research/{name}:1: [research] does not match a proposal file{hint}')
    return errors


def read_tree(root):
    """Reads proposals/ of a project root."""
    directory = os.path.join(root, 'proposals')
    files = {}
    for name in os.listdir(directory):
        path = os.path.join(directory, name)
        if os.path.isdir(path):
            files[name] = None
        else:
            with open(path, encoding='utf-8', newline='') as handle:
                files[name] = handle.read()
    readme = files.get('README.md') or ''
    research_dir = os.path.join(directory, 'research')
    research = os.listdir(research_dir) if os.path.isdir(research_dir) else []
    return files, readme, research


VALID = '''# XIP-0001: Example change

| Field | Value |
|---|---|
| XIP | 0001 |
| Title | Example change |
| Project | Origami |
| Author | Erik Pförtner |
| Status | Draft |
| Target | 0.2.0 |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

A file gains one example form. It changes nothing else, e.g. no value. It is gated by `#xini 1.1`.

## Motivation

Today a file cannot say it.

## Design

### Syntax

```xini
#xini 1.1
key = 1
```

## Versioning

Version 1.1 gates it.

## Compatibility

No file changes meaning.

## Security

None, because it adds no authority.

## Conformance

The group `example` pins it.

## Alternatives

Doing nothing leaves the gap.

## Prior art

[TOML][1] has no such form.

[1]: https://toml.io/en/v1.0.0

## Open questions

None.
'''

README = '''# XINI proposals

## Index

| XIP | Title | Project | Status | Target |
|---|---|---|---|---|
| [0001](XIP-0001-example-change.md) | Example change | Origami | Draft | 0.2.0 |
'''

NAME = 'XIP-0001-example-change.md'


def self_test():
    """Checks that the valid fixture passes and that each mutation is caught by the rule that claims it."""
    def run(text=VALID, name=NAME, readme=README, research=(NAME,), extra=None):
        files = {name: text, 'README.md': readme, 'TEMPLATE.md': VALID, 'research': None}
        files.update(extra or {})
        return check_all(files, readme, list(research))

    baseline = run()
    if baseline:
        sys.exit('self-test failed: the valid fixture is rejected:\n' + '\n'.join(baseline))
    second = VALID.replace('0001', '0002').replace('Example change', 'Second change')
    readme_two = README + '| [0002](XIP-0002-second-change.md) | Second change | Origami | Draft | 0.2.0 |\n'
    if run(readme=readme_two, extra={'XIP-0002-second-change.md': second}):
        sys.exit('self-test failed: two valid proposals are rejected')
    bonsai_name = 'XIP-0002-second-change.md'
    bonsai = second.replace('| Project | Origami |', '| Project | Bonsai |')
    bonsai_row = '| [0002](XIP-0002-second-change.md) | Second change | Bonsai | Draft | 0.2.0 |\n'
    mixed_readme = README.replace('|---|---|---|---|---|\n', '|---|---|---|---|---|\n' + bonsai_row)
    if run(readme=mixed_readme, extra={bonsai_name: bonsai}):
        sys.exit('self-test failed: an index grouped by project is rejected: '
                 + str(run(readme=mixed_readme, extra={bonsai_name: bonsai})))
    third = VALID.replace('0001', '0003').replace('Example change', 'Third change')
    long_line = ('word ' * 30).strip()
    cases = [
        ('file-name', dict(name='XIP-1-Example.md')),
        ('file-name', dict(extra={'notes.md': 'x\n'})),
        ('numbering', dict(readme=README + '| [0003](XIP-0003-third-change.md) | Third change | Origami | Draft | 0.2.0 |\n',
                           extra={'XIP-0003-third-change.md': third})),
        ('numbering', dict(extra={'XIP-0001-other.md': VALID.replace('Example change', 'Other')})),
        ('title', dict(text=VALID.replace('# XIP-0001: Example change', '# Example change'))),
        ('title', dict(text=VALID.replace('Example change', 'Example changes'))),
        ('title', dict(text=VALID.replace('# XIP-0001: Example change', '# XIP-0002: Example change'))),
        ('header', dict(text=VALID.replace('| Author | Erik Pförtner |\n| Status | Draft |',
                                           '| Status | Draft |\n| Author | Erik Pförtner |'))),
        ('header', dict(text=VALID.replace('| Issues | none yet |\n', ''))),
        ('header', dict(text=VALID.replace('| Issues | none yet |\n', '| Issues | none yet |\n| Owner | me |\n'))),
        ('header', dict(text=VALID.replace('| Status | Draft |', '| Status | Proposed |'))),
        ('header', dict(text=VALID.replace('| Project | Origami |', '| Project | Valhalla |'))),
        ('header', dict(text=VALID.replace('| Project | Origami |\n', ''))),
        ('index', dict(readme=README.replace('| Origami |', '| Bonsai |'))),
        ('index', dict(readme=mixed_readme.replace(bonsai_row, '') + bonsai_row, extra={bonsai_name: bonsai})),
        ('template', dict(extra={'TEMPLATE.md': VALID.replace('| Project | Origami |\n', '')})),
        ('header', dict(text=VALID.replace('| Target | 0.2.0 |', '| Target | 0.2 |'))),
        ('header', dict(text=VALID.replace('| Target | 0.2.0 |', '| Target | later |'))),
        ('header', dict(text=VALID.replace('`#xini 1.1`', '#xini 1.1'))),
        ('header', dict(text=VALID.replace('2026-12-17', '2026-02-30'))),
        ('header', dict(text=VALID.replace('| Issues | none yet |', '| Issues | soon |'))),
        ('header', dict(text=VALID.replace('| XIP | 0001 |', '| XIP | 0002 |'))),
        ('header', dict(text=VALID.replace('| Title | Example change |', '| Title | Example |'))),
        ('sections', dict(text=VALID.replace('## Security\n\nNone, because it adds no authority.\n\n', ''))),
        ('sections', dict(text=VALID.replace('## Versioning', '## Compatibility2').replace(
            '## Compatibility\n', '## Versioning\n').replace('## Compatibility2', '## Compatibility'))),
        ('sections', dict(text=VALID.replace('Doing nothing leaves the gap.', ''))),
        ('sections', dict(text=VALID.replace('### Syntax', '## Syntax'))),
        ('sections', dict(text=VALID.replace('### Syntax', '# Syntax'))),
        ('summary', dict(text=VALID.replace('It is gated', 'It is small. It is gated'))),
        ('summary', dict(text=VALID.replace('It changes nothing else', 'It changes ' + 'nothing ' * 120))),
        ('open-questions', dict(text=VALID.replace('| Status | Draft |', '| Status | Accepted |').replace(
            '## Open questions\n\nNone.', '## Open questions\n\n- Which name?'),
            readme=README.replace('| Draft |', '| Accepted |'))),
        ('placeholder', dict(text=VALID.replace('Today a file cannot say it.', '[[The problem.]]'))),
        ('index', dict(readme=README.replace('| Draft |', '| Review |'))),
        ('index', dict(readme=README.replace('| Example change |', '| Example |'))),
        ('index', dict(readme=README.replace('| 0.2.0 |', '| 0.3.0 |'))),
        ('index', dict(readme=README.replace('| [0001](XIP-0001-example-change.md) | Example change | Origami | Draft | 0.2.0 |\n',
                                             ''))),
        ('index', dict(readme=readme_two)),
        ('index', dict(readme=README.split('## Index')[0])),
        ('index', dict(readme=readme_two.replace(
            '| [0001](XIP-0001-example-change.md) | Example change | Origami | Draft | 0.2.0 |\n', '') +
            '| [0001](XIP-0001-example-change.md) | Example change | Origami | Draft | 0.2.0 |\n',
            extra={'XIP-0002-second-change.md': second})),
        ('fences', dict(text=VALID.replace('key = 1\n```\n', 'key = 1\n'))),
        ('line-length', dict(text=VALID.replace('Today a file cannot say it.', long_line))),
        ('whitespace', dict(text=VALID.replace('Today a file cannot say it.', 'Today a file cannot say it. '))),
        ('whitespace', dict(text=VALID + '\n')),
        ('whitespace', dict(text=VALID.replace('Today a file', 'Today\ta file'))),
        ('template', dict(extra={'TEMPLATE.md': VALID.replace('## Security', '## Safety')})),
        ('template', dict(extra={'TEMPLATE.md': VALID.replace('| Author | Erik Pförtner |\n', '')})),
        ('emoji', dict(text=VALID.replace('Today a file cannot say it.', 'Today a file cannot say it \U0001F333.'))),
        ('emoji', dict(text=VALID.replace('key = 1', 'key = "\u2694\uFE0F"'))),
        ('emoji', dict(extra={'TEMPLATE.md': VALID.replace('## Summary', '## Summary \U0001F4C8')})),
        ('research', dict(research=(NAME, 'XIP-0001-old-title.md'))),
        ('research', dict(research=(NAME, 'XIP-0009-future.md'))),
        ('research', dict(research=(NAME, 'notes.md'))),
        ('planning', dict(text=VALID.replace('Today a file cannot say it.', 'See ai-docs/10 for it.'))),
        ('planning', dict(text=VALID.replace('Today a file cannot say it.',
                                             'See build-config/implementation/research/X.md.'))),
        ('planning', dict(text=VALID.replace('Today a file cannot say it.', 'See research/XIP-0001-x.md.'))),
    ]
    for rule, arguments in cases:
        result = run(**arguments)
        if not any(f'[{rule}]' in line for line in result):
            sys.exit(f'self-test failed: rule {rule} did not detect {arguments}; got {result}')
    exempt = [
        VALID.replace('key = 1', 'key = ' + long_line),
        VALID.replace('| Issues | none yet |\n\n', '| Issues | none yet |\n\n').replace(
            'Today a file cannot say it.', '| a | ' + long_line + ' |'),
        VALID.replace('[1]: https://toml.io/en/v1.0.0', '[1]: https://toml.io/' + 'a' * 130),
        VALID.replace('Today a file cannot say it.', 'Placeholders such as `[[x]]` in code are fine.'),
        VALID.replace('| Target | 0.2.0 |', '| Target | unscheduled |'),
        VALID.replace('Example change', 'Example change (`x`)'),
        VALID.replace('| Issues | none yet |', '| Issues | [#1](https://example.org/1), [#2](https://example.org/2) |'),
    ]
    emoji_readme = README.replace('# XINI proposals', '# \U0001F333 XINI proposals \u2694\uFE0F \U0001F3AD')
    if run(readme=emoji_readme):
        sys.exit('self-test failed: emojis in README.md are rejected')
    for index, text in enumerate(exempt):
        readme = README.replace('| 0.2.0 |', '| unscheduled |') if 'unscheduled' in text else README
        readme = readme.replace('| Example change |', '| Example change (`x`) |') if '(`x`)' in text else readme
        result = run(text=text, readme=readme)
        if result:
            sys.exit(f'self-test failed: exempt case {index} is rejected: {result}')
    print(f'self-test: {len(cases) + len(exempt) + 3} cases passed')


def main(argv):
    if argv[1:] == ['--self-test']:
        self_test()
        return 0
    if len(argv) > 2:
        print(__doc__)
        return 2
    root = argv[1] if len(argv) == 2 else os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
    files, readme, research = read_tree(root)
    errors = check_all(files, readme, research)
    for line in errors:
        print(line)
    count = sum(1 for name in files if name.startswith('XIP-'))
    if errors:
        print(f'{len(errors)} problems in {count} proposals')
        return 1
    print(f'{count} proposals conform')
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
