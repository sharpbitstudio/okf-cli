# CLAUDE.md

`okf-cli` builds `okf`, a Kotlin CLI that keeps an OKF (Open Knowledge Format) v0.2 or v0.3 docs bundle (its
root `index.md` declares the version) consistent with the code: `okf index|check|impact` work on one repo's bundle,
`okf undocumented` lists the code without a document and `okf docs <path>...` the documents of a file,
`okf xcheck` checks a hub repo and its satellites together, `okf init` writes `okf.yaml` and the bundle root for
a new bundle, `okf wrapper` writes the launcher `okfw` (`launcher/`, embedded in the jar) that runs the version a
repo pins, `okf version` prints `okf-cli <version>`. Documentation lives in the repo's own OKF bundle:
`docs/index.md`; CLI, `okf.yaml` schema, bundle rules and the compatibility contract in `docs/reference.md`;
writing documents for the checks in `docs/authoring.md`; the launcher and its pin file in `docs/launcher.md`; the
GitHub Actions in `docs/github-actions.md`; build, CI, release and third-party licences in
`docs/build-release.md`. `README.md` is only the landing page;
`CHANGELOG.md` records, per version, every change to what users run (the CLI, the launcher, the GitHub Actions,
runtime dependencies, what the released jar contains), under `## Unreleased` until the release; changes to tests, CI
or docs alone get no entry.

## Commands

```bash
./gradlew build                                  # tests + thin/sources/all jars (CI gate)
./gradlew networkTest                            # launcher against a published release (network; e2e workflow)
java -jar build/libs/okf-cli-<version>-all.jar version
./gradlew okfIndex okfCheck okfImpact -Pokf.strict=true -Pokf.refs.strict=true -Pokf.codePaths.required=true -Pokf.impact.strict=true   # own docs/, as CI
```

## Docs (OKF, self-checked)

- `docs/` is checked by the code this build compiles: the `okf*` tasks run `com.sharpbitstudio.okf.cli.Main`
  from `sourceSets.main`, not a released jar.
- `docs/reference.md` carries `code_paths: src/main/kotlin/com/sharpbitstudio/okf/**`, so every behaviour change
  fails the strict `okfImpact` on a branch until the reference is updated in that commit or a commit that descends
  from it. Alternatively, add a `Docs-Impact: reference — <reason>` trailer, which fits pure refactors.
- `docs/build-release.md` covers `build.gradle.kts`, the workflows, `okf.yaml`, `LICENSE`, `NOTICE`,
  `third-party-licenses/` and `.gitattributes`; `docs/launcher.md` covers `launcher/`; `docs/github-actions.md` covers
  `action.yml`, `action/` and `xcheck/`.
- `docs/authoring.md` also covers the Kotlin files that implement what belongs to a bundle, frontmatter parsing,
  `code_paths` globs, code that needs a document, code references and `Docs-Impact:` trailers (`OkfBundle.kt`,
  `OkfCodePaths.kt`, `OkfCoreSchema.kt`, `OkfCoverage.kt`, `OkfFrontmatter.kt`, `OkfGit.kt`, `OkfGlob.kt`,
  `OkfImpact.kt`, `OkfMarkdown.kt`, `OkfRefChecker.kt`, `RepoIndex.kt`): a change there impacts it as well as
  `docs/reference.md`, and each needs an update or a trailer (one trailer can name both:
  `Docs-Impact: reference, authoring — <reason>`).
- `docs_required_for` in `okf.yaml` covers `src/main/`, `launcher/`, `action/`, `xcheck/` and `action.yml`: a new file
  there fails the strict `okfImpact` until the `code_paths` of a document match it (a trailer does not help). Today a
  document covers every one of them; `okfCheck` prints an `OKF INFO:` line when that stops being true.

## Conventions

- Kotlin, package `com.sharpbitstudio.okf` (CLI in `com.sharpbitstudio.okf.cli`, entry point
  `com.sharpbitstudio.okf.cli.Main`); bytecode 17 (consumers may run the jar on Java 17), built on JDK 25.
- English in code, comments, docs and commit messages.
- Console lines and `::warning` / `::error` annotations are a contract (CI logs, PR annotations), like the
  findings, exit codes and generated indexes.
- Anything repo-specific goes through `okf.yaml` (`OkfConfig`), never a new hard-coded constant.
- The launcher (`launcher/okfw`, `launcher/okfw.cmd`) and the GitHub Actions only fetch, verify and invoke the jar;
  every check stays in the jar.
- Deployed launchers hard-code this repository, `.github/workflows/release.yml`, `refs/heads/main`, the tag form
  `v<version>` and the asset names `okf-cli-<version>-all.jar` / `.sigstore.json`: none of them is renamed within a
  major version (`docs/build-release.md`, "Release").
- Third-party licences: the `all` jar bundles the Kotlin stdlib (with its own third-party parts), JetBrains
  Annotations and SnakeYAML; their licence texts live verbatim in `third-party-licenses/` and are named in
  `NOTICE`. After any bump of a runtime dependency, re-check that inventory against the upstream licence README
  of the exact new version and update both in the same change.

## Compatibility contract

- Semver. From **1.0.0 final**, within a major: for the same repository content, `okf.yaml`, command-line flags,
  git state and clock (`stale_after`), the findings, exit codes and generated indexes stay identical, for bundles
  that declare an OKF version the release supports. New behaviour arrives only behind new optional keys, as
  new commands and with newly supported OKF versions; bug fixes are listed in `CHANGELOG.md`. Pre-releases are exempt.
- Message text: what the tool writes itself is covered; text passed through from the YAML parser, git or the
  operating system, lists of allowed values (they grow) and the usage text are not. Details in `docs/reference.md`.
- The file name `okf.yaml` and the keys `repo`, `hub_repo`, `satellites` never change (tooling built around
  `okf.yaml` may rely on them).
- Federation rule: a repo checked by a hub's `okf xcheck` may use a new key only once the hub's tool version
  knows it (`xcheck` parses every satellite's `okf.yaml` with the hub's jar).

## Commit policy

- Work on a `feature/|fix/|docs/<scope>` branch, created before `git add`; never commit to `main`.
- Run `./gradlew build` before committing.
- Check `git status --short` before staging and stage explicit paths only (`git add -- <paths>`).
- After committing, run the `okf*` line from Commands, then push your branch (`git push -u origin <branch>`).
- Open a pull request only after review.
