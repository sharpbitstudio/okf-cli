# okf-cli

`okf` is a command-line tool that keeps the documentation bundle of a software repository (its `docs/` directory)
consistent with the code, locally and in CI. The bundle follows the
[Open Knowledge Format (OKF)](https://github.com/open-knowledge-format/open-knowledge-format), a specification
first published by Google Cloud for knowledge bundles: a directory of Markdown documents with YAML frontmatter and an
`index.md` at its root ([SPEC.md](https://github.com/open-knowledge-format/open-knowledge-format/blob/main/SPEC.md)).

## Commands

- `okf index` regenerates the generated sub-indexes (`adr/index.md`, `features/index.md`, each only when its
  directory exists) and, in a hub repo, the "Repos" section of the bundle-root `index.md`.
- `okf check` validates frontmatter (including `code_paths` globs), the freshness of the generated indexes and
  the code references in document bodies.
- `okf impact` reports documents whose `code_paths` match code changed since the merge-base with a base ref and
  that were neither updated nor acknowledged by a `Docs-Impact:` commit trailer. With `docs_required_for` in
  `okf.yaml`, it also reports new and changed code that no document covers.
- `okf undocumented` lists the files under `docs_required_for` that no document covers.
- `okf docs <path>...` lists the documents whose `code_paths` match a file, or each file under a directory.
- `okf xcheck` runs in a hub repo and checks the hub and its satellite repos together: cross-repo code
  references, `hub:` / `repos:` links, drift between satellite notes and hub records, satellite index URLs.
- `okf version` prints `okf-cli <version>`.
- `okf init` starts a bundle: it writes `okf.yaml`, the bundle-root `docs/index.md` and, by default, the launcher.
- `okf wrapper` writes or refreshes the launcher `okfw` (with `okfw.cmd`) and, when there is none, writes its pin
  file `okf-wrapper.properties`, so `./okfw <command>` runs the okf-cli version the repository pins.

## OKF version

| | |
|---|---|
| OKF specs implemented | [v0.2][okf-0.2] and [v0.3][okf-0.3]: the bundle-root `index.md` must declare `okf_version: "0.2"` or `okf_version: "0.3"`, which selects the rules (v0.3 needs okf-cli 1.1.0 or later) |
| Latest published OKF spec | [v0.3][okf-0.3] (checked 2026-12-24) |

[okf-0.2]: https://github.com/open-knowledge-format/open-knowledge-format/blob/0b87c52c6ef999286c745e19998fdfcd03d5dbee/SPEC.md
[okf-0.3]: https://github.com/open-knowledge-format/open-knowledge-format/blob/527e81aff55992be21507e97004286789126f88c/SPEC.md

How the checks of a bundle that declares `"0.3"` relate to the v0.3 spec:

- **From the spec:** every frontmatter block is a YAML 1.2 mapping (core schema) without repeated keys; `generated.at`,
  `verified` `at` and `stale_after` are RFC 3339 date-times with an offset or `Z`, or dates, and `stale_after` gives a
  warning from that moment on; an empty `status`, `stale_after`, `superseded_by` or `tags` counts as absent, and `tags`
  as one string is one tag; `index.md` and `log.md` are reserved and carry no frontmatter, except `index.md` at the
  bundle root; links that start with `/` resolve from the bundle root; names that start with `.` are not part of the
  bundle.
- **Stricter than the spec:**
  - the bundle-root `index.md` with a supported `okf_version` is required;
  - `type` comes from a taxonomy of eight built-in types (`ADR`, `Feature Record`, `Plan`, `Guide`, `Risk Register`,
    `Convention`, `Product Spec`, `Satellite Note`), which a repo can extend with `extra_types`; frontmatter without
    `type` is a problem, and with `--strict` so is a file without frontmatter;
  - `status`, when present, is `draft`, `stable` or `deprecated`, and `generated` and `verified` are not empty and need
    both `by` and `at`;
  - `superseded_by` outside ADRs is allowed only with `status: deprecated` and names an existing document of the bundle
    or an `http(s)` URL;
  - ADRs are named `adr/ADR-NNN-<slug>.md` and need `title`, `description`, `tags`, an `adr_status` consistent with
    `status`, and an `adr_date`; `superseded_by` is required on a superseded ADR and names another ADR;
  - every level-2 heading of a `log.md` is a date, newest first;
  - links to files that do not exist are findings;
  - symbolic links are not part of the bundle, also when they point into it.
- **Read differently:** the `---` lines may have trailing blanks, and frontmatter after blank lines is an error; the
  YAML syntax is that of SnakeYAML, a YAML 1.1 parser, with the value types of the core schema; timestamps have at
  most nine fraction digits, offsets up to 18 hours and no leap second; a relative link may leave the bundle and is
  then checked in the repository; reference definitions are recognised in the common forms only
  ([`docs/authoring.md`](docs/authoring.md#links)).
- **Additions beyond the spec:** `code_paths` (the code a document describes), `amended` on ADRs, `hub` / `repos`
  (documentation spread over several repos), `Docs-Impact:` commit trailers, code references in document bodies,
  generated sub-indexes.
- **Not checked:** `sources`, `usage_window`, `resource`, `license`, the Attested Computation fields, trust tiers, the
  form of actors, and the entries of a log file.

In a bundle that declares `"0.2"`, plain YAML values are those of YAML 1.1, every timestamp needs a time, the root
`index.md` holds no key but `okf_version`, dot names and symbolic links are read like any other, `superseded_by` is
checked on ADRs only, and log files, links that start with `/` and reference definitions are not checked.
[`docs/reference.md`](docs/reference.md#okf-versions) lists every difference and the steps to move a bundle to 0.3.

A new OKF version arrives as a new okf-cli release; the rules of a declared version stay the same within a major version
(see [Compatibility](docs/reference.md#compatibility)).

## Status

Stable: `1.0.0` is the first release under the compatibility contract
([`docs/reference.md`](docs/reference.md#compatibility)). Releases are on the
[releases page](https://github.com/sharpbitstudio/okf-cli/releases). Running the tool needs Java 17 or later and
`git` on the `PATH`; building it from source needs JDK 17 or later (CI builds on JDK 25) and runs through the Gradle
wrapper.

Upgrading from `1.0.0-alpha.1`: [`CHANGELOG.md`](CHANGELOG.md) lists what changed (defaults, new keys, console
lines) and how to keep the old output.

## Quick start

In the root of the git work tree whose docs you want to check, download the self-contained jar and its checksum
into a directory outside the work tree (here `$HOME/okf-cli`), then start a bundle with `okf init` and check it
through the launcher. Each step runs only if the one before it passed, so nothing runs the jar unless the download
and the checksum passed (`version` prints `okf-cli 1.2.0`):

```bash
VERSION=1.2.0
BASE="https://github.com/sharpbitstudio/okf-cli/releases/download/v$VERSION"
DL="$HOME/okf-cli"
JAR="$DL/okf-cli-$VERSION-all.jar"
mkdir -p "$DL" &&
  (cd "$DL" &&
    curl -fsSLO "$BASE/okf-cli-$VERSION-all.jar" &&
    curl -fsSLO "$BASE/okf-cli-$VERSION-all.jar.sha256" &&
    sha256sum -c "okf-cli-$VERSION-all.jar.sha256") &&
  java -jar "$JAR" version &&
  java -jar "$JAR" init &&
  git add okf.yaml docs/index.md okfw okfw.cmd okf-wrapper.properties .gitattributes &&
  git add --chmod=+x okfw &&
  ./okfw check --strict --refs-strict --code-paths-required
```

Where there is no `sha256sum` (macOS has `shasum`), use `shasum -a 256 -c` in its place.

`okf init` writes `okf.yaml`, the bundle root `docs/index.md`, the launcher `okfw` / `okfw.cmd`, the pin
`okf-wrapper.properties` with the SHA-256 of the jar it ran from ([`docs/launcher.md`](docs/launcher.md)) and,
when there is none, a `.gitattributes` that keeps the launcher's line ends; commit them. From then on,
`./okfw <command>` downloads the pinned jar once into a per-user cache and checks it before every run.
[`docs/build-release.md`](docs/build-release.md#release) also shows how to verify the jar's build provenance, on
which the pin then rests. To build the jar from source instead, follow the "Build" section of
[`docs/build-release.md`](docs/build-release.md#build), which produces `build/libs/okf-cli-<version>-all.jar`.

- A repository that already has `okf.yaml` gets the launcher and the pin with `java -jar "$JAR" wrapper` instead of
  `init` (then stage the files without `okf.yaml` and `docs/index.md`).
- In CI, the GitHub Action runs `check` and `impact` with the pinned version, and the xcheck action runs a hub's
  cross-repo check ([`docs/github-actions.md`](docs/github-actions.md)).
- Without the launcher, run the jar with `java -jar` ([`docs/reference.md`](docs/reference.md#running-it)).
- Writing documents: what `okf check` and `okf impact` accept, and how to acknowledge a code change with a
  `Docs-Impact:` trailer ([`docs/authoring.md`](docs/authoring.md)).

`okf init` sets `index_command: ./okfw index`, the command named in the generated indexes and in every "run …"
hint; it must be one line. All `okf.yaml` keys and their rules are in [`docs/reference.md`](docs/reference.md).

## Exit codes and CI annotations

`0` OK; `1` findings that fail under the given strictness, or the command could not complete (for example
broken frontmatter for `index`, or git not runnable); `2` a usage, `--repo` or `okf.yaml` error. Info lines go
to stdout, warnings and failures to stderr, as does the summary of `undocumented`. Under GitHub Actions
(`GITHUB_ACTIONS=true`) the code-reference findings of `check` and the findings of `impact` are also printed as
`::warning` / `::error` workflow commands, GitHub's annotation format: a code-reference finding names the file and the
line of the reference, an impact finding line 1 of the document it is about or, for code without a document, of the
first such file; an impact finding about a commit trailer names no file (details in
[`docs/reference.md`](docs/reference.md#cli)).

## Documentation

The documentation is this repo's own OKF bundle ([`docs/index.md`](docs/index.md)), checked by its own build:

- [`docs/reference.md`](docs/reference.md): the CLI (options, exit codes), the `okf.yaml` schema, the bundle
  rules, the OKF versions and how they differ, the cross-repo check (`xcheck`), how to run the tool, and the
  compatibility contract;
- [`docs/authoring.md`](docs/authoring.md): writing documents that pass the checks (frontmatter, `code_paths` globs,
  code references and how to opt a line out, `Docs-Impact:` trailers, first steps for documents and ADRs);
- [`docs/launcher.md`](docs/launcher.md): the launcher `okfw`, its pin file, `okfw --update` / `--verify` and the
  provenance policy;
- [`docs/github-actions.md`](docs/github-actions.md): the GitHub Action (`check` and `impact`) and the xcheck
  action (a hub's cross-repo check) for CI;
- [`docs/build-release.md`](docs/build-release.md): build, CI, the release flow and how to verify release
  assets, the self-check of `docs/`, third-party licences;
- [`CHANGELOG.md`](CHANGELOG.md): changes per version.

## Contributing

Contributions are welcome: [`CONTRIBUTING.md`](CONTRIBUTING.md) describes the build, the self-checked docs and how
pull requests are merged. Report a vulnerability privately, as [`SECURITY.md`](SECURITY.md) describes.

## Licence

Apache-2.0: see [`LICENSE`](LICENSE) and [`NOTICE`](NOTICE). The self-contained `-all` jar also bundles
third-party components (Kotlin Standard Library, JetBrains Annotations, SnakeYAML); their licences are in
`META-INF/licenses/` inside that jar and in [`third-party-licenses/`](third-party-licenses/).

OKF is a specification first published by Google Cloud; okf-cli is an independent project, not affiliated with or
endorsed by Google or the OKF project.
