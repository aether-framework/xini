# 🚢 Release runbook

The steps that turn `develop` into artifacts on Maven Central and a release on GitHub. The
[release workflow](workflows/release.yml) does the building, signing and uploading; a maintainer decides twice, with the
tag and in the Central Portal.

---

## What the repository needs

| Secret | What it is |
| --- | --- |
| `CENTRAL_USERNAME`, `CENTRAL_TOKEN` | The two halves of a Central Portal user token |
| `GPG_PRIVATE_KEY`, `GPG_PASSPHRASE` | The release signing key, armored, and its passphrase; see [SECURITY.md](../SECURITY.md) |

The workflow uses the environment `maven-central`; a required reviewer there adds one more stop before the upload. The
private half of the signing key never enters this repository.

---

Aether Nodes comes first: the version in `aether-nodes.version` has to be on Maven Central, because XINI cannot be
built without it.

---

## 1. Prepare the release branch

```bash
git switch -c release/0.1.0 develop
git grep -lz '0\.1\.0-SNAPSHOT' -- 'pom.xml' '*/pom.xml' editors/intellij/gradle.properties \
  | xargs -0 sed -i 's/0\.1\.0-SNAPSHOT/0.1.0/'
python3 build-config/release/check-release.py
```

- That is the version of every module and of its parent, the version of Aether Nodes, and the language server jar the
  IntelliJ plugin packages. `check-release.py` names every `SNAPSHOT` that is left, with its file and line.
- The editor plugins carry the version themselves: `editors/vscode/package.json` and its lock file,
  `editors/intellij/build.gradle.kts`.
- Move the `Unreleased` entries of [CHANGELOG.md](../CHANGELOG.md) under `## [0.1.0] - <date of the release>`, and update
  the links at its end.
- Update the version in the installation blocks of the [README](../README.md), and the supported versions in
  [SECURITY.md](../SECURITY.md) when the minor version changes.
- Prepare the documentation of the new version; `python3 build-config/docsite/check-pages.py` fails until the files agree:
  - `docs/v.list`: the `version` variable, and the `version` of the `<instance>` in `docs/writerside.cfg`, are the
    version in the poms without `-SNAPSHOT`.
  - `docs/cfg/buildprofiles.xml`: the `<custom-banner>` names the new version.
  - `build-config/docsite/versions.json`: the entry of the previous release moves to
    `/user/aether/xini/archive/<previous>/` with `"isCurrent": false`, and the new version is appended as the last
    entry, `/user/aether/xini/` with `"isCurrent": true`. The version switcher of every published version reads this
    list, and it shows an entry after the current one as an early-access version.
  - `pom.xml`: the property `xini.javadoc.bottom` links the archived JavaDoc of every older version, newest first, the
    previous release included.

## 2. Rehearse

Push the branch and start the **Release** workflow on it by hand with `dry_run` on. It runs the whole gate, builds the
signed bundle and both editor plugins, compares it with the list of published artifacts and publishes nothing. The release files are attached to
the run.

## 3. Tag

Merge the release branch into `main` with a pull request, then:

```bash
git switch main && git pull
git tag -a v0.1.0 -m "XINI 0.1.0"
git push origin v0.1.0
```

The workflow refuses a tag that differs from the poms, a `SNAPSHOT` in any pom and a version without a changelog section.
Then it verifies, builds the editor plugins, signs, uploads and creates the GitHub Release with the
programs and the plugins attached.

## 4. Publish on Maven Central

The upload stops at [central.sonatype.com](https://central.sonatype.com/publishing/deployments) as a validated deployment.
Check that it lists the 12 artifacts and press **Publish**. This cannot be undone. Maven Central shows the version after
some minutes.

## 5. Publish the documentation

- User documentation: https://docs.splatgames.de/user/aether/xini
- JavaDoc: https://docs.splatgames.de/java/aether/xini

Both addresses keep their `archive/` folder, which holds one tree per older version; an upload of the current version
replaces everything else. Build the trees from the tag:

| Tree | Command | Goes to |
| --- | --- | --- |
| User documentation | `python3 build-config/docsite/build-site.py --out DIR` | `DIR/site/` to `user/aether/xini/` |
| JavaDoc | `mvn -B -DskipTests compile`, then `mvn -B -Pjavadoc-site validate` | `target/reports/apidocs/` to `java/aether/xini/` |
| User documentation of the previous release | `python3 build-config/docsite/build-archive.py --tag v<previous> --version <previous> --current <new> --out DIR` | `DIR/site/` to `user/aether/xini/archive/<previous>/` |
| JavaDoc of the previous release | the JavaDoc commands in a checkout of `v<previous>`, the second with `-Dxini.javadoc.bottom='...'` | `target/reports/apidocs/` to `java/aether/xini/archive/<previous>/` |

`build-archive.py` builds the site of a tag with that tag's own pages and checks. It moves the site below
`archive/<previous>/`, points its API links at the archived JavaDoc, gives it the version list of this checkout, and keeps
it out of search results, without canonical links or a sitemap. Only the current site ships `versions.json`.

The footer of the archived JavaDoc says that it is an older version and links `https://docs.splatgames.de/java/aether/xini/`.
The tags `v0.1.0` and `v0.1.1` have no `xini.javadoc.bottom` property; their footer is passed as `-Dbottom='...'`.

## 6. Open the next version

Merge `main` back into `develop` and set the next `-SNAPSHOT` version there.

Once the release is on Maven Central, move the API baseline to it: set `aether.api.baseline.version` in the root
`pom.xml` to the released version and run `python3 build-config/release/render-api-baseline.py`. It writes the listings
in `xini-architecture-tests/src/test/resources/api/baseline`, which `PromotionRuleTest` reads, anew from the released
jars. The profile `api-compatibility` then compares every later build with this release.

A module that the release published for the first time has a baseline now: remove `japicmp.skip` and
`aether.api.firstRelease` from its POM. The build fails until both are gone.

### A new published module

A module that was never released has no jar to compare with. Its POM says so with two properties, where the second
names the version being built without `-SNAPSHOT`:

```xml
<japicmp.skip>true</japicmp.skip>
<aether.api.firstRelease>0.2.0</aether.api.firstRelease>
```

The comparison of that module is skipped, so no build asks Maven Central for a version that is not there.
`ExperimentalApiTest` accepts the two properties only while the module has no baseline listing and the version is the
one named.

---

## If something goes wrong

| Situation | What to do |
| --- | --- |
| The run fails before the upload | Nothing was published. Delete the tag, fix the cause on the release branch, tag again |
| The Portal rejects the bundle | Read its validation report in the log of the run; drop the deployment in the Portal and start again |
| The upload worked, the GitHub Release did not | Run only the failed job again |
| The wrong thing was published | A version on Maven Central cannot be removed. Publish the fix as the next patch version and say so in the changelog |
| The signing key has to be replaced | Change `KEYS` and the fingerprint in SECURITY.md in the same commit |
