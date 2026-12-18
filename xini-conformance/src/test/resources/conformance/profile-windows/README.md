# The `windows` loader profile

These expectations say how XINI reads a file under the profile `windows`. They follow the profile functions of Windows
(`GetPrivateProfileString` and its relatives), measured on Windows 11 with the ANSI code page 1252. Where XINI reads a
file differently on purpose, the difference is listed below. What has not been measured is marked as provisional.

## Rules that differ from the reference profile

| Subject | Rule |
|---|---|
| Blank characters | U+0001 to U+0020, except the line ends U+000A and U+000D |
| Section header | the name ends at the first `]`; text behind it is ignored with the warning `XINI1220` |
| Comment line | starts with `;` only; a line that starts with `#` is an entry or a key without `=` |
| Names | compared without regard to case, one UTF-16 unit with one unit; the first spelling is reported |
| Repeated section | only the first one counts; each later one is ignored with the warning `XINI1221` |
| Entries before the first section | ignored, with the warning `XINI1222` at the first of them |
| Section without a name | the first `[]` holds the root keys |
| Repeated key | every occurrence is kept, warning `XINI1202` at each later one; scalar access returns the first one with `=` |
| Key without `=` | a key with no value, without a diagnostic |

## Where XINI differs from Windows on purpose

| Subject | Windows | XINI |
|---|---|---|
| Text without a UTF-16 mark | decoded with the ANSI code page of the machine | UTF-8; the caller can name a charset |
| UTF-8 mark (`byte-order-mark/utf8-mark`) | hides a section in the first line | is removed |
| UTF-16 big endian with a mark (`bytes/ok/byte-order-mark/utf16be-mark`) | reads nothing | is read |
| UTF-16 little endian without a mark | guessed and read | an error |
| Header without `]` (`section-header/unclosed`) | opens a section named by the rest of the line | the error `XINI0020` |
| Entry without a key (`empty-key/empty`) | is stored | the error `XINI0024` |
| Composed and decomposed letters (`names/composed-and-decomposed`) | two names | one name |
| U+212A and `k`, U+212B and `å` (`names/singleton-letters`) | two names each | one name each |

## Provisional expectations

Nobody has asked a Windows system about these points. Documentation must not cite them as Windows behaviour. The cases
are listed in `provisional.tsv`, with the characters in question. A test compares that list with the cases named here by
their whole path, in both directions. A later measurement settles a case: correct its expectation if needed and delete
its row and its line here.

- **Blanks around keys and values.** Windows removes U+0001, U+0009, U+000B, U+000C, U+001C and U+001F around a section
  name. That it removes them around keys and values too is an assumption: `profile-windows/ok/blanks/control`,
  `profile-windows/ok/blanks/around-key-and-value` and `profile-matrix/blanks/vertical-tab`.
- **The other control characters.** That U+0002 to U+0008, U+000E to U+0019, U+001B, U+001D and U+001E are blanks is an
  assumption: `profile-windows/ok/blanks/remaining-controls`.
- **U+0000 beside a name or a value.** XINI keeps it: `profile-windows/ok/blanks/null-character`.
- **Letters of younger scripts.** Windows compares names with a case table of its own. Georgian and Cherokee pairs are
  equal in XINI: `profile-windows/ok/names/georgian-and-cherokee`.
- **U+0000 behind a section header.** XINI reports the error `XINI0021`. What Windows does with such a line is not
  known: `profile-windows/err/section-header/null-after`.

## Frozen files

The inputs, mappings and diagnostic listings of this group are frozen, and so are the inputs and the `windows` files of
`profile-matrix`. `frozen.sha256` lists each with its SHA-256 digest. A test fails and names the file when one is
changed, not listed, or removed while its line stays. The trees are ordinary expectations and are not listed.

The digests alone do not notice a case that is removed together with its lines. `FrozenListingTest` therefore names the
frozen cases itself and fails when one of them has no input.

A new case may be added at any time: write its files and append their lines. The test needs no change for it, but it
protects the case from being removed with its lines only once the name is added there. A changed line for an existing
file changes what the profile means. From the directory above this one,
`sha256sum -c profile-windows/frozen.sha256` checks the list, and `sha256sum <file>` prints a line for it.

The forms of the files are described in the README of the suite.
