## Summary

What this pull request changes, and why.

## Type of Change

- [ ] Bug fix
- [ ] New feature
- [ ] Breaking change
- [ ] Refactoring
- [ ] Documentation
- [ ] Build / CI

## Related Issues

Closes #...

## Verification

- [ ] `mvn -B clean verify` passes (enforcer, Checkstyle, Error Prone with Aether Style Guard, tests, conformance
      suite, architecture tests, JavaDoc)
- [ ] Tests were added or updated for the behaviour this changes, and a fix comes with a test that fails without it
- [ ] Every new or changed type, field, constructor and method carries JavaDoc with its tags
- [ ] JavaDoc examples are compiled snippets in `xini-examples`
- [ ] If `editors/` changed: the editor plugin build passes

## Project Rules

- [ ] No `module-info.java` was added, and nothing requires the module path or `--add-opens`
- [ ] No banned or new dependency was added (see CONTRIBUTING.md), or the pull request states why one is needed
- [ ] No preview or incubator feature is used
- [ ] Malformed input produces diagnostics; the only exception it raises is `XiniLoadException` from `Xini.load`
- [ ] No committed `INI-1` conformance expectation was changed, or the pull request states why one had to be
- [ ] The value of a `secret` key is readable only in the places [SECURITY.md](/SECURITY.md) lists: typed getters and
      binding, the typed call of a secret function, the text of the file and its document, an export with `REVEAL`,
      arguments of a granted host function, the script executor and its isolation worker, layer types documented to hold
      a revealed value, and a verbose trace or a formatting edit of the language server

## Breaking Changes

Any breaking change and the migration step a consumer has to take. Write "None" if there is none.

## AI Disclosure

- [ ] This pull request contains AI-generated or AI-assisted content
- If checked, which parts and which tool: ...

See [AI Usage Guidelines](/AI_USAGE.md).

## Checklist

- [ ] The commit messages say what changed and why
- [ ] Commits are signed off (`git commit -s`), per the [DCO](/DCO)
- [ ] `CHANGELOG.md` has an entry under `Unreleased` for a change people notice
