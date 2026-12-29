---
type: Guide
title: "okf CLI reference"
description: "The okf CLI (commands, options, exit codes), the okf.yaml schema, the rule for code that needs a document (docs_required_for), how to list the code without a document and the documents of a file (undocumented, docs), the bundle rules the tool enforces in multi-repo setups, how the rules of OKF 0.2 and 0.3 bundles differ and how to move a bundle to 0.3, the hub's cross-repo check (xcheck), starting a bundle and writing the launcher (init, wrapper), how to run the tool, and the compatibility contract."
tags: [okf, cli, okf-yaml, okf-version, satellite-note, xcheck, init, wrapper, compatibility, reference]
code_paths: ["src/main/kotlin/com/sharpbitstudio/okf/**"]
---
# okf CLI reference

okf-cli builds one CLI, `okf`, for OKF (Open Knowledge Format) docs bundles, v0.2 and v0.3
([OKF versions](#okf-versions)). Three commands work on a repo's bundle (`docs_root` in `okf.yaml`, default `docs`):

- `okf index` regenerates `<docs_root>/adr/index.md` and `<docs_root>/features/index.md` from frontmatter
  (each only when its directory exists) and, in the hub, the "Repos" section of `<docs_root>/index.md`;
- `okf check` validates frontmatter (incl. `code_paths` globs), the freshness of the generated indexes
  and the code references in document bodies (against `git ls-files`);
- `okf impact` reports documents whose `code_paths` match code changed since the merge-base with a base
  ref and that were neither updated nor acknowledged by a `Docs-Impact:` commit trailer. With `docs_required_for` in
  `okf.yaml`, it also reports changed code that no document covers
  ([Code that needs a document](#code-that-needs-a-document)).

Two commands only list, and change nothing:

- `okf undocumented` lists the files under `docs_required_for` that no document covers
  ([Listing code without a document](#listing-code-without-a-document-okf-undocumented));
- `okf docs <path>...` lists the documents whose `code_paths` match a file, or each file under a directory
  ([The documents of a file](#the-documents-of-a-file-okf-docs)).

`okf xcheck` runs in the hub and checks the hub and its satellites together
([Cross-repo check](#cross-repo-check-xcheck)). `okf version` prints `okf-cli <version>`. `okf init` starts a
bundle: it writes `okf.yaml`, the bundle-root `<docs_root>/index.md` and the launcher
([Starting a bundle](#starting-a-bundle-okf-init)). `okf wrapper` writes or refreshes the launcher `okfw`, which runs
the okf-cli version a repository pins ([The launcher](#the-launcher-okf-wrapper), [launcher.md](launcher.md)).

How to write `code_paths` globs, code references and `Docs-Impact:` trailers is in [authoring.md](authoring.md).

Documentation can be spread over several repos (a federation): one **hub** repo holds the Feature Records, and
**satellite** repos hold `Satellite Note`s that belong to a feature recorded in the hub. A single repo needs none
of this: it uses the commands above except `xcheck` and leaves `hub_repo` and `satellites` out of its `okf.yaml`.

## CLI

```
okf <index|check|impact|undocumented|docs|xcheck|version|init|wrapper> [options] (--help / -h anywhere: print the usage)

  <path>...                files or directories, from the repo root or absolute         [docs, required]
  --repo=<dir>             git work-tree root holding okf.yaml (init writes it there)   [all but version]
                           (default: working directory)
  --strict                 files without frontmatter are failures                       [check]
  --refs-strict            broken code references are failures                          [check]
  --code-paths-required    Accepted/Resolved ADRs, Feature Records and Satellite Notes   [check]
                           need code_paths
  --base=<ref>             merge-base with <ref>; absent = origin/<base_ref>, fallback   [impact]
                           <base_ref> (base_ref in okf.yaml, default main); empty or an
                           all-zero SHA = skip the check
  --impact-strict          impact findings are failures                                  [impact]
  --workspace=<dir>        directory holding every satellite checkout as <dir>/<repo>    [xcheck, required]
  --report=<file>          Markdown report, written when there are findings and deleted  [xcheck]
                           after a clean run
  --name=<repo>            repository name (default: the name of the --repo directory)   [init]
  --docs-root=<dir>        repo-relative directory of the bundle (default: docs)         [init]
  --index-command=<command>
                           the one-line command that regenerates the indexes             [init]
                           (default: ./okfw index; required with --launcher=false)
  --adopt                  use a docs root that already holds documents as the bundle    [init]
                           (no existing file is changed)
  --launcher               also write the launcher okfw / okfw.cmd, its pin and          [init]
                           .gitattributes (default: true)
```

Boolean flags are `--flag` (true) or `--flag=true|false`; any other value is a usage error. Value
options take `--opt=<value>` or `--opt <value>` (the space form never takes a value starting with `--`).
An option that does not apply to the command is a usage error too. Only `docs` takes paths, before or after its options.
`--repo` must be the git work-tree root (`git rev-parse --show-toplevel`), not a directory below it.

Exit codes: `0` OK, `1` findings that fail under the given strictness (or the command could not
complete, e.g. broken frontmatter for `index`, git not runnable), `2` usage, `--repo` or `okf.yaml` error.
For `xcheck`, `0` also covers drift warnings only, and `2` also a missing or misconfigured satellite checkout.
For `init`, `1` means a conflict, a Markdown file in the docs root that cannot be read, or a failed write (nothing
is left written), and `2` also an invalid `--name`, `--docs-root` (including the control-character and
trailing-dot/blank rule) or `--index-command`. For `wrapper`, `1` means a file in the way that is not an okf-cli
launcher (nothing written) or a failed write. For `undocumented`, `0` also covers files without a document, `1` also
means that a glob of `docs_required_for` matches no file, and `2` also an `okf.yaml` without `docs_required_for`. For
`docs`, `0` also covers files without a document, and `2` also a path that it cannot take. For both, `1` also means a
document that cannot be read.
Info lines and annotations go to stdout, warnings and failures to stderr. One summary goes to stderr too, the one of
`okf undocumented`, so that its stdout holds only the list. Under GitHub Actions
(`GITHUB_ACTIONS=true`) the code-reference findings of `check` and the findings of `impact` are also printed as
`::warning` / `::error` workflow commands, GitHub's annotation format: a code-reference finding names the file and
the line of the reference, an impact finding the document it is about and line 1, or, for code without a document, the
first of the files and line 1. An impact finding about a commit trailer names no file, nor does the warning that the
base or merge-base cannot be found (printed without `--impact-strict`; with it, that case fails without an
annotation).

```bash
java -jar okf-cli-<version>-all.jar check --repo=. --strict --refs-strict --code-paths-required
java -jar okf-cli-<version>-all.jar impact --base=origin/main --impact-strict
java -jar okf-cli-<version>-all.jar xcheck --repo=<hub> --workspace=<dir> --report=<file>
```

### Console lines

A line that starts with `okf <command>` reports on that command; a line that starts with `OKF ` is a labelled
notice. `N`, `<problem>` and the other placeholders stand for the variable parts; `(1 warnings)` and similar plurals
are written as shown.

Every command:

- `okf: <usage error>` on stderr, followed by the usage text (exit `2`);
- `okf <command>: <message>` on stderr for an `okf.yaml` or `--repo` error (exit `2`) and for an operation that
  cannot complete (exit `1`), e.g. `okf index: adr/<file>: unknown or missing adr_status '<value>'` or, in a 0.3
  bundle, `okf index: <path> is a symbolic link — replace it with a regular file`.

`okf index` prints nothing when it succeeds.

`okf check`:

- `OKF WARNING: <warning>` on stderr, one per warning (e.g. a `stale_after` that has passed, an over-broad
  `code_paths` glob, and the code-reference findings without `--refs-strict`);
- `OKF INFO: N files not yet migrated (no frontmatter); --strict makes them failures.` on stdout, without `--strict`;
- ``OKF INFO: N <kinds> have no `code_paths`; --code-paths-required makes them failures.`` on stdout, without
  `--code-paths-required`; `<kinds>` is `Accepted/Resolved ADRs / Feature Records`, `Satellite Notes`, or both
  joined by ` / `;
- `OKF INFO: U of F files under docs_required_for have no document; okf impact asks for one when such a file changes.`
  on stdout, with `docs_required_for`, when `U` is not 0; never a warning or a problem, whatever the options;
- on failure, one block on stderr (exit `1`): `okf check found N problem(s):`, then one line `  - <problem>` per
  problem;
- otherwise one summary line on stdout, without or with code-reference warnings:
  - `okf check OK: N documents with frontmatter validated, M code references resolved.`
  - `okf check OK: N documents with frontmatter validated, M code references checked (K warnings; --refs-strict fails on them).`
- under GitHub Actions, each code-reference finding also as an annotation with the title `OKF ref` (`::warning`,
  `::error` with `--refs-strict`).

`okf impact`:

- one line per impacted document: `[updated] <doc> <- <files>` and `[acknowledged: <sha7>] <doc> <- <files>` on
  stdout, `[NOT UPDATED] <doc> <- <files>` on stderr; `<files>` lists at most three files, then `(+N more)`;
- with `docs_required_for`, `[no document, acknowledged: <sha7>] <files>` on stdout for the acknowledged files without a
  document. A file belongs to one line, that of the newest trailer commit that could see one of its changes, or of the
  newest one when `git log` shows no commit for the file; only commits that get a file have a line, newest first;
- without `--impact-strict`: `OKF IMPACT WARNING: <finding>` on stderr (under GitHub Actions only for findings that are
  not about a document), then `OKF IMPACT: N finding(s); --impact-strict fails on them.`;
- with `--impact-strict` and findings, one block on stderr (exit `1`): `okf impact found N problem(s):`, then one
  line `  - <finding>` per finding, and no summary line;
- otherwise one summary line on stdout, where `<against>` is `merge-base <sha7> with <base>`:
  - `okf impact: nothing changed since <against>.`
  - `okf impact: 0 documents with code_paths — nothing to match (N changed files outside <docs_root>/ since <against>).`
  - `okf impact: N changed files outside <docs_root>/ since <against>; D documents with code_paths, I impacted (U updated, A acknowledged, X NOT UPDATED)`,
    then `; S deprecated skipped.` when documents with `code_paths` were skipped as `deprecated`, `.` otherwise;
  - with `docs_required_for`, the third form also with 0 documents, and in it, before the `;` or `.` that follows the
    counts, `; docs required for F files (C covered, K acknowledged, W WITHOUT A DOCUMENT)`: the changed files that need
    a document, and how many of them a document covers, a trailer acknowledges, or neither;
- `okf impact skipped: no base to compare against (--base='<value>').` on stdout when `--base` is empty or an
  all-zero SHA;
- when the base or the merge-base cannot be found: `OKF IMPACT WARNING: <reason> — impact check skipped.` on
  stderr, or with `--impact-strict` `okf impact: <reason>` (exit `1`);
- under GitHub Actions, each finding also as an annotation with the title `OKF docs impact` (`::warning`, `::error`
  with `--impact-strict`), and without `--impact-strict` a base or merge-base that cannot be found also as a
  `::warning` annotation with that title.

`okf undocumented` ([Listing code without a document](#listing-code-without-a-document-okf-undocumented)):

- one line per file without a document on stdout, its path and nothing else, sorted by UTF-16 code unit;
- then, on stderr, `okf undocumented: U of F files under docs_required_for have no document.`, also when `U` or `F` is
  0;
- when a glob of `docs_required_for` matches no file, the list on stdout, and instead of that line one block on stderr
  (exit `1`): `okf undocumented found N problem(s):`, then for each such glob the line of `okf check`,
  `  - okf.yaml: docs_required_for '<glob>' matches no file in the repo`;
- `okf undocumented: okf.yaml has no docs_required_for` on stderr (exit `2`), also for an empty list.

`okf docs` ([The documents of a file](#the-documents-of-a-file-okf-docs)), on stdout:

- one line `<path>` per file, sorted by UTF-16 code unit, each path once, and below it:
  - `  <doc>` for each document that counts, sorted by path;
  - `  <doc> (does not count for docs_required_for: <reason>)` for each other one, sorted by path; the reasons are those
    of `okf impact`;
  - `  no document counts; docs_required_for asks for one` when no document counts and the path is in the scope of
    `docs_required_for`;
  - `  no document` when none matches and the path is not in that scope (with no `docs_required_for`, no path is);
- `<path>`, then `  no files`, for a directory without a file to list (the repo root is shown as `.`);
- `<path>`, then `  in the docs bundle`, for a path in the docs root, a directory too;
- an error (exit `2`) goes to stderr, before anything is printed:
  - ``okf: <path> is required for `okf docs` ``, then the usage text
  - `okf docs: a path must not be empty`
  - `okf docs: '<path>' is a pattern; pass files or directories` (it holds `*` or `?` and names nothing in the repo)
  - `okf docs: '<path>' is not a valid path` (the operating system or the Java version does not allow it)
  - `okf docs: '<path>' is outside the repository`

  An error in one path stops the whole command, so nothing is printed for the others.

Both commands stop with `okf <command>: cannot read <path>: <reason>` on stderr (exit `1`), before anything is printed
on stdout, when a document cannot be read. They end every line on stdout with LF on every system, so that a list can be
piped into another tool. Control characters and line separators in a path are shown as `\uNNNN`. Such a path is for
reading: it cannot be passed back to a command.

`okf xcheck` ([Cross-repo check](#cross-repo-check-xcheck)), where `<counts>` is
`R repos checked, <refs>, U references to non-federated repos not checked, S Satellite Notes linked to F Feature Records`
and `<refs>` is `C cross-repo references resolved`, or `C cross-repo references checked (B broken)` when a reference
is broken:

- a setup error (exit `2`): `okf xcheck: <repo>: <reason>` on stderr, or for several satellites
  `okf xcheck: N setup problems:`, then one line `  - <repo>: <reason>` per satellite; no check runs and no summary
  line is printed;
- `OKF XCHECK WARNING: <finding>` on stderr, one per warning;
- on failure, one block on stderr (exit `1`): `okf xcheck found N problem(s):`, then one line `  - <finding>` per
  problem;
- then one summary line on stdout:
  - `okf xcheck OK: <counts>.`
  - `okf xcheck OK: <counts>; M warning(s).`
  - `okf xcheck: <counts>; N problem(s), M warning(s).`

`okf init` ([Starting a bundle](#starting-a-bundle-okf-init)), where `<docs_root>` is the docs root as given:

- `okf init: <message>` on stderr (exit `2`) for a missing `--index-command` (with `--launcher=false`), an invalid
  `--name`, a `--docs-root` with a control character or a segment ending in `.` or a blank, a `--docs-root` that
  collides with a file `init` writes or `.git`, and a value that `okf.yaml` rejects (`okf init: okf.yaml: …`) or that
  would not read back as given:
  - `okf init: --index-command=<command> is required: the one-line command that regenerates the indexes in this repository (with --launcher=false)`
  - `okf init: --name '<value>' must be a repository name (letters, digits, '.', '_' or '-')`
  - `okf init: the directory name '<value>' cannot be the repository name (letters, digits, '.', '_' or '-') — pass --name=<repo>`
  - `okf init: --docs-root '<value>' must not contain control characters or a segment ending in '.' or a blank`
  - `okf init: --docs-root '<value>' collides with <path>` (`<path>` is `okf.yaml`, `.git` or, with the launcher,
    `okfw`, `okfw.cmd`, the pin file `<repo>/okf-wrapper.properties` or `.gitattributes`)
  - `okf init: --<option> '<value>' cannot be written to okf.yaml as given` (`<option>` is `docs-root` or
    `index-command`)
- on a conflict, one block on stderr (exit `1`): `okf init found N problem(s); nothing was written:`, then one line
  `  - <problem>` per problem, in this order:
  - `okf.yaml already exists — this repository is already set up (okf wrapper adds or refreshes the launcher)`
  - `<path> exists and is not a directory` (the docs root or one of its parent directories)
  - `<docs_root>/ already holds M Markdown file(s) (A without frontmatter, B with frontmatter, C with invalid frontmatter, D non-root index.md with frontmatter) — pass --adopt to use it as the bundle (no existing file is changed), or --docs-root=<dir> for a separate bundle`
    (without `--adopt`)
  - `<docs_root>/<sub>/ already exists — pass --adopt to use <docs_root>/ as the bundle, or --docs-root=<dir> for a separate bundle`
    (without `--adopt`; `<sub>` is `adr`, then `features`, one line each; `<dir>` is printed as is)
  - `<docs_root>/index.md exists but is not a bundle root: <problem>` (with `--adopt`; the first problem `okf check`
    would report for it)
  - `<file> already exists — init never replaces it; run okf wrapper to refresh an okf-cli launcher, or pass --launcher=false`
    (with the launcher; `<file>` is `okfw`, then `okfw.cmd`, an okf-cli launcher that differs from the one this version
    writes)
  - `<file> exists and is not an okf-cli launcher — move it away, or pass --launcher=false` (with the launcher, for
    any other file or directory at that path)
- `okf init: cannot read <path>: <reason>` on stderr (exit `1`, nothing written) when a Markdown file in the docs
  root cannot be read, and `okf init: cannot write <path>: <reason>; the files created by this run were removed`
  (exit `1`) when a write fails midway; in both, `<reason>` comes from the operating system or the Java runtime;
- otherwise, on stdout:
  - `[created] <path>` or `[kept] <path>` per file, repo-relative, in write order: `okf.yaml`, `<docs_root>/index.md`,
    then with the launcher `okfw`, `okfw.cmd`, the pin `<repo>/okf-wrapper.properties` and `.gitattributes`, as for
    [`okf wrapper`](#the-launcher-okf-wrapper) but create-only (an existing launcher file identical to the one this
    version writes, and an existing pin, are `[kept]`; an existing `.gitattributes` gets no line);
  - `OKF INFO: <docs_root>/ holds M Markdown file(s) that were not changed; okf check --strict lists what to migrate.`
    (with `--adopt`, when the docs root holds Markdown files besides a kept `index.md`);
  - `OKF INFO: <docs_root>/<sub>/index.md is generated: <index_command> creates or replaces it.` (with `--adopt`,
    `<sub>` is `adr`, then `features`, one line each for an existing directory; control characters and line
    separators in `<index_command>` are shown as `\uNNNN`);
  - with the launcher, the `OKF INFO` lines of `okf wrapper` about the pin and `.gitattributes`, and the one about
    `git add --chmod=+x okfw` when `okfw` was created;
  - `okf init OK: N file(s) created.`

`okf wrapper` ([The launcher](#the-launcher-okf-wrapper)):

- on a file in the way, one block on stderr (exit `1`): `okf wrapper found N problem(s); nothing was written:`, then
  one line per file, `okfw` before `okfw.cmd`:
  `  - <file> exists and is not an okf-cli launcher — move it away and run okf wrapper again`;
- `okf wrapper: cannot read <file>: <reason>` on stderr (exit `1`, nothing written) when an existing `okfw` or
  `okfw.cmd`, or the running release jar for the pin (a corrupt or unreadable jar), cannot be read (`okf init`
  reports the same as `okf init: cannot read …`);
- `okf wrapper: cannot write <path>: <reason>; the files created by this run were removed` on stderr (exit `1`)
  when a write fails midway (`<reason>` comes from the operating system or the Java runtime; a file already
  `[updated]` keeps its new content, which is a valid launcher);
- otherwise, on stdout:
  - one line per file, in this order: `okfw` and `okfw.cmd` as `[created]`, `[updated]` or `[unchanged]`;
    the pin as `[created] okf-wrapper.properties` or `[kept] okf-wrapper.properties`, or no line when no pin is
    written; `.gitattributes` as `[created]`, or no line when it exists;
  - `OKF INFO: no pin written: okf-cli <version> is not a released build; run ./okfw --update <version> to pin a release.`
    (no pin exists and this is not the `all` jar of a release; the second `<version>` is printed as is);
  - `OKF INFO: add to .gitattributes: /okfw text eol=lf, /okfw.cmd text eol=crlf, /okf-wrapper.properties text eol=lf`
    (an existing `.gitattributes` lacks one of these lines);
  - `OKF INFO: commit the launcher as executable: git add --chmod=+x okfw`;
  - `okf wrapper OK: N file(s) written.` (`N` counts `[created]` and `[updated]`).

## Starting a bundle (`okf init`)

```bash
java -jar okf-cli-<version>-all.jar init
java -jar okf-cli-<version>-all.jar init --launcher=false --index-command="java -jar tools/okf.jar index"
```

`okf init` writes the two files a bundle needs: `okf.yaml` at the work-tree root and the bundle-root
`<docs_root>/index.md` (frontmatter `okf_version: "0.3"`, a title and one sentence). It creates the docs root and
its parent directories as needed and adds no other bundle file (no `adr/` or `features/`). Unless `--launcher=false`,
it also writes the launcher `okfw` / `okfw.cmd`, the pin and `.gitattributes` as
[`okf wrapper`](#the-launcher-okf-wrapper) does, but create-only (below). `--repo` must be the git work-tree root, as
for the other commands; `okf.yaml` is not read.

- `--index-command=<command>` is the one-line command that regenerates the indexes in this repository, written as
  `index_command` (it is rendered into the generated indexes and every "run …" hint). With the launcher it defaults to
  `./okfw index`, which works in `sh`, Git Bash and PowerShell; with `--launcher=false` it is required.
- `--name=<repo>` is written as `repo`; by default the name of the `--repo` directory. A repository name holds
  letters, digits, `.`, `_` or `-` and is not `.` or `..`.
- `--docs-root=<dir>` is written as `docs_root` when it is not `docs` (the default); it follows the `docs_root`
  rules, holds no control characters or line separators, has no segment ending in `.` or a blank (Windows would
  drop them), and must not be `okf.yaml`, `.git` or a path below either (compared ignoring case).
- The values are checked by parsing the `okf.yaml` about to be written, with the rules of
  [`okf.yaml`](#okfyaml-schema-v1); a value YAML would read as something else (`123`, `1e3`, `0x1F`, `true`,
  `2026-01-01`, a leading `*` or `&`, ` #`) is written double-quoted, and a value that would not read back exactly
  as given (leading or trailing blanks) is an error. `index_language: en` is written too, so the generated indexes
  do not depend on a default.

It never changes an existing file, and it is all or nothing: every conflict is reported in one block before
anything is written (exit `1`), and when a write fails midway the files and directories this run created are
removed again. Conflicts are an existing `okf.yaml` (the repository is already set up; `okf wrapper` adds the
launcher to such a repository), a docs root or parent directory that is a file, without `--adopt` a docs root that
already holds documentation, and with the launcher a launcher file in the way: `init` keeps an `okfw` or `okfw.cmd`
that is identical to the one it would write (`[kept]`) and never replaces another one (`okf wrapper` refreshes an
okf-cli launcher). An existing pin is kept as it is, and an existing `.gitattributes` is never changed.

A **repository without documentation** is one whose docs root is absent, or exists holding no `.md` file and no
`adr/` or `features/` directory. There `okf init` needs no `--adopt`, and the bundle it creates passes
`okf check --strict --refs-strict --code-paths-required` of the same version right away, before a commit, with the
launcher and with `--launcher=false`.

`--adopt` uses a docs root that already holds documentation as the bundle. No existing file is changed: a valid
bundle-root `index.md` is kept (`[kept]`), and one that `okf check` would reject by the rules of the version it
declares is a conflict ([OKF versions](#okf-versions)), in a 0.3 bundle also one that is a symbolic link. Without a
bundle-root `index.md`, `init` writes one that declares 0.3, so `okf check` judges the documents by the 0.3 rules. The
documents found are named in an info line (`okf check --strict` lists the ones without frontmatter), and an existing
`adr/` or `features/` gets one too, because `okf check` then requires its generated `index.md`, which the index command
creates or replaces. These lines do not depend on the version: `init` counts every `.md` file below the docs root, dot
names and files behind symbolic links included, and names an `adr/` or `features/` that is a symbolic link, although it
has no index in a 0.3 bundle. The strict check passing right after `init` is not promised for an adopted docs root.

## The launcher (`okf wrapper`)

```bash
java -jar okf-cli-<version>-all.jar wrapper
```

`okf wrapper` writes the launcher into the work-tree root: `okfw`, a POSIX `sh` script, and `okfw.cmd`, which runs
it from `cmd` and PowerShell with Git for Windows' `sh.exe`. `./okfw <okf arguments>` runs the okf-cli version that
the pin file `<repo>/okf-wrapper.properties` names, downloaded once and checked against the pinned SHA-256 before every
run. What the launcher does, the pin file's grammar, its messages and exit codes are in [launcher.md](launcher.md).
`--repo` must be the git work-tree root; `okf.yaml` is not needed. `./okfw --update <version>` changes the pin after
checking the release's build provenance, then runs `okf wrapper` of that version
([launcher.md](launcher.md#changing-and-verifying-the-pin)).

- `okfw` and `okfw.cmd` are the copies embedded in the running jar, written with LF and CRLF line ends. An absent one
  is created; an identical one is `[unchanged]`; one that carries the launcher marker (`okf-cli launcher` within its
  first three lines) but differs (an older launcher revision, a copy checked out with CRLF) is replaced (`[updated]`);
  anything else at that path is a problem, and then nothing is written. `okfw` gets the executable bit where the
  file system has one; `git add --chmod=+x okfw` records it in git on every system.
- The pin is written only when there is none and the running jar is the `all` jar of a release (a jar whose manifest
  names `com.sharpbitstudio.okf.cli.Main`, with a release version: SemVer 2.0 without build metadata or a leading `v`,
  and not a `-SNAPSHOT`); it then
  records that jar's own version and SHA-256. An existing pin is never read or changed. A build that is not a release
  writes no pin and says how to pin a release.
- `.gitattributes` is created with three lines (`/okfw text eol=lf`, `/okfw.cmd text eol=crlf`,
  `/okf-wrapper.properties text eol=lf`) when it is absent. An existing one is never changed; when it lacks one of
  these lines (compared after trimming), an info line names them.

## `okf.yaml` (schema v1)

Every repo under OKF has an `okf.yaml` at its root. Parsing is strict: an unknown key, a wrong type, a
missing file or an unsupported `schema_version` is an error (exit `2`). `schema_version` is checked first, so a
file written for a newer schema is reported as that and not as unknown keys. A date-like value (`2026-01-01`) is
read as the text written, as in frontmatter.

| Key | Required | Default | Meaning |
|---|---|---|---|
| `schema_version` | yes | — | must be `1` |
| `repo` | yes | — | repository name |
| `docs_root` | no | `docs` | repo-relative path of the OKF bundle (`/`-separated; no `./`, `..`, `//` or trailing `/`) |
| `index_command` | no | `okf index` | command that regenerates the indexes; named in the generated marker, the ADR index header and every "run …" hint (one line; no backtick, no `-->`) |
| `external_repos` | no | `[]` | sibling repositories; a code reference written as `<repo>/<path>` points there and is not checked |
| `ref_extensions` | no | `[]` | extensions (no dot) added to the base list a code-span path must end with (`java`, `kt`, `kts`, `yml`, `yaml`, `xml`, `json`, `sql`, `properties`, `puml`, `toml`, `sh`, `md`) |
| `source_roots` | no | `[]` | extra repo-relative code roots, resolved like the `src/{main,test}/{java,kotlin,resources}` convention roots (incl. the descent to the base package); same path rules as `docs_root` |
| `hub_repo` | no | — | the hub repository holding the Feature Records that `Satellite Note`s point to; a repository name that must also be in `external_repos` and differ from `repo`. Required for any `Satellite Note` in the repo; absent in the hub itself |
| `satellites` | no | `[]` | hub only (not allowed together with `hub_repo`): the satellite repositories, a list of mappings with exactly `repo` (a repository name from `external_repos`, not this repo, listed once; no `/`, `\`, `.` or `..`), `description` (one line) and `index` (an `https://` URL with a host, as `java.net.URI` parses it, of the satellite's bundle-root `index.md`; one line, no whitespace and none of `(`, `)`, `<`, `>`, since it becomes a Markdown link target). Order is kept. Turns on the "Repos" section of `<docs_root>/index.md` and `okf xcheck` |
| `index_language` | no | `en` | language of the fixed text of the generated `<docs_root>/adr/index.md` and `<docs_root>/features/index.md` (`sr` or `en`, case-sensitive): the ADR index title and intro, the "not migrated" section and its entries, the amended suffix; the marker line, status headings, entry format and the Repos section are the same in both |
| `adr_readme_link` | no | `auto` | whether the intro of the generated `<docs_root>/adr/index.md` ends with a link to `<docs_root>/adr/README.md` ("Conventions, template and lifecycle"): `auto` only when that file exists (the name is matched exactly), `always` unconditionally (case-sensitive: `always` or `auto`). With `auto`, adding or removing the file makes the index stale until `okf index` runs |
| `base_ref` | no | `main` | the branch `okf impact` compares against when `--base` is absent: the merge-base with `origin/<base_ref>`, or with `<base_ref>` when that remote-tracking ref does not exist (resolved as `git rev-parse` resolves it, so a tag or a commit of that spelling also matches). A branch name without the remote: parts of ASCII letters, digits, `.`, `_` or `-` joined by `/`, each starting with a letter, digit or `_` and not ending with `.` or `.lock`, without `..`; not `HEAD` or a name without `/` ending in `_HEAD` (git reserves those, such as `FETCH_HEAD` and `ORIG_HEAD`), compared ignoring case; quote a name that YAML would read as a number, a boolean or null |
| `extra_types` | no | `[]` | document types added to the built-in ones ([Bundle rules](#bundle-rules)): a list of one-line names. An added type has no rules of its own (it is not an ADR, a Feature Record or a Satellite Note). A name equal to a built-in type, ignoring case, is an error; a repeated name counts once. The built-in types do not change within a major version, so an added name never collides later |
| `drift_days` | no | `14` | hub only (an error in a repo without a non-empty `satellites`): after how many days, `1` to `3650`, `okf xcheck` reports drift between a Satellite Note and its hub record (check (d)). Write a plain decimal number, unquoted (YAML 1.1 reads forms such as a leading `0` as octal) |
| `docs_required_for` | no | `[]` | globs of the code that needs a document ([Code that needs a document](#code-that-needs-a-document)), with the syntax and the path rules of `code_paths` ([authoring.md](authoring.md#code_paths)): from the repository root, `/`-separated, no `..`, no leading `./`, not in the docs root. A repeated glob counts once. Empty means the rule is off |
| `docs_required_except` | no | `[]` | globs of the files that `docs_required_for` matches and that need no document, such as generated code; same rules. An error without a non-empty `docs_required_for` |

A key unknown to the jar is an error. In a federation, a repo checked by the hub's `okf xcheck` may use a new
key only once the hub's tool version knows it, because `xcheck` parses every satellite's `okf.yaml` with the
hub's jar (see [Compatibility](#compatibility)).

A satellite:

```yaml
schema_version: 1
repo: plaza-web-app
index_command: npm run okf:index
external_repos: [plaza-server-app, plaza-mobile-protos]
hub_repo: plaza-server-app
ref_extensions: [ts, tsx]
source_roots: [web/src, web/test]
```

The hub lists its satellites:

```yaml
schema_version: 1
repo: plaza-server-app
external_repos: [plaza-web-app, plaza-mobile-protos, fiord-server]
satellites:
  - repo: plaza-web-app
    description: Web app
    index: https://github.com/example-org/plaza-web-app/blob/main/docs/index.md
```

### Code that needs a document

With `docs_required_for`, code needs a document that describes it. The rule and its two keys need okf-cli 1.2.0 or
later; an earlier version rejects the keys as unknown. A file is in scope when a glob of `docs_required_for`
matches it, none of `docs_required_except` does, it lies outside the docs root, and it is a file in the work tree,
tracked or untracked and not ignored. A document covers the file when its `code_paths` match it and the document counts:
it is not `draft` or `deprecated`, not an ADR, a Plan or a Risk Register, and it has a title, a description and text
([the conditions](authoring.md#which-documents-count)).

`okf impact` looks at the changed files in scope that no document covers:

| File | Result |
|---|---|
| not in the merge-base: added, moved to a new path, or untracked | a finding; a trailer does not help |
| changed, and acknowledged by a `Docs-Impact: undocumented — <reason>` trailer | listed as acknowledged |
| changed, otherwise | a finding |

There is one finding per directory and kind (new files, changed files, and changed files of which a trailer saw only a
part of the changes, by trailer), such as
``src/pay/: 2 new files that no document covers (Card.kt, Cash.kt) — add them to the `code_paths` of the document that describes them, or write one``.
It also names up to three documents that match the files but do not count, each with the reason:
``; `docs/adr/ADR-007-pay.md` matches but does not count: type is ADR``. Control characters and line separators in
these names are shown as `\uNNNN`. The findings are failures with `--impact-strict`, and they come after the ones about
trailers and documents, which do not change.

`okf check` reports a glob of `docs_required_for` that matches no file as a problem
(`okf.yaml: docs_required_for '<glob>' matches no file in the repo`), since a renamed source directory would otherwise
turn the rule off unseen; it does not report such a glob of `docs_required_except`. The files that have no document yet
are only counted in an info line; `okf undocumented` lists them. `okf index` and `okf xcheck` do nothing with the two
keys. What to do with a finding is in [authoring.md](authoring.md#code-that-needs-a-document).

### Listing code without a document (`okf undocumented`)

`okf undocumented` prints the files that `okf check` only counts: those in the scope of `docs_required_for` that no
document covers. The numbers in its summary are the ones of `okf check`. It needs okf-cli 1.3.0 or later, like
`okf docs`.

- It reports and never gates: the exit code is `0` with files in the list too. `1` means that the list may be
  incomplete, because a glob of `docs_required_for` matches no file, for example after a directory was renamed.
- It validates nothing else. A document with invalid frontmatter covers nothing, and only `okf check` says why, so run
  `okf check` first.
- `okf docs <path>` says why a document that matches a listed file does not count.

### The documents of a file (`okf docs`)

`okf docs <path>...` prints, for each file, every document whose `code_paths` match it. It works without
`docs_required_for` too. For example, `okf docs src/pay/New.kt src/pay/Card.kt` prints:

```text
src/pay/Card.kt
  docs/guides/PAY.md
  docs/adr/ADR-007-pay.md (does not count for docs_required_for: type is ADR)
src/pay/New.kt
  no document counts; docs_required_for asks for one
```

"Does not count" speaks only of `docs_required_for`. An ADR or a draft that matches is still worth reading before the
file is changed, and `okf impact` still asks for its update; only a deprecated document is left out there.

| Path | Meaning |
|---|---|
| relative | from the repo root (`--repo`), not from the working directory; `.`, `..`, a trailing `/` and, on Windows, `\` are resolved from the text alone |
| absolute | accepted inside the repo; the repo root is found also through a link to it, a Windows short name or a drive letter in the other case; links below the root are not followed |
| a directory | every file under it that git tracks, or that is untracked and not ignored, and that is on disk, without the docs bundle; `.` is the whole repo |
| in the docs root | not looked up, so a list of changed files needs no filtering |
| exists, but is not such a file: git ignores it, it lies in a submodule, or it is a link to a directory | the documents that match it; it is never in the scope of `docs_required_for` |
| does not exist, or lies below a link in the repo | answered like a file: the documents that would match it, and whether `docs_required_for` would ask for one; git's ignore rules and submodules are not applied to it |

Paths are compared case-sensitively, like `code_paths`, on Windows too: a name in the wrong case is answered like one
that does not exist. Globs are not accepted: pass a directory. A file name that starts with `-` is passed as `./-name`.

To ask about the tracked files that changed since `<base>`, run this from the repo root:

```bash
git diff --name-only --no-renames --line-prefix=./ -z <base> | xargs -0 -r ./okfw docs
```

Untracked files are not in this list. Deleted files are, and are answered like any path that does not exist.
`--no-renames` keeps the old path of a renamed file, `--line-prefix=./` protects names that start with `-`, `-z` keeps
git from quoting unusual names, and `-r` runs nothing when the list is empty.

On Windows, three things happen outside okf:

- Java expands `*` and `?` in the last part of an argument before okf sees it, also when it was quoted in Git Bash or
  PowerShell. It looks in the working directory, but okf reads the names it finds from the repo root, so from another
  working directory the answer is about other paths. Pass a directory instead.
- Characters that the system code page does not have reach Java as `?`. Pass the directory of such a file instead.
- PowerShell reads the output of okf with the code page of the console, unless `[Console]::OutputEncoding` is UTF-8.

## OKF versions

The bundle-root `index.md` declares the version of the OKF spec that the bundle follows, as a quoted string:

```yaml
---
okf_version: "0.3"
---
```

okf-cli supports `"0.2"` and `"0.3"`, and every command judges the bundle by the rules of the declared version;
`okf.yaml` is read the same way for both. Only a file named exactly `index.md` counts, on every operating system.
Everything else is judged by the 0.2 rules, and `okf check` reports it: no such file, no frontmatter or frontmatter
that does not parse, no `okf_version`, an unquoted value (a number) and a version that is not supported. A root
`index.md` that only the YAML rules of 0.3 reject still declares 0.3, and `okf check` reports what they reject.

### Differences between 0.2 and 0.3

| | `"0.2"` | `"0.3"` |
|---|---|---|
| Keys of the root `index.md` | `okf_version` only | `okf_version` and any other key |
| Plain YAML values | YAML 1.1 | the YAML 1.2 core schema ([Values](#values)) |
| `generated.at`, `verified` `at`, `stale_after` | a date-time with an offset or `Z` in any form that Java's `OffsetDateTime` reads: also without seconds, with an offset such as `+02`, or with a year that does not have four digits | a date-time with seconds and an offset or `Z`, or a date ([Values](#values)) |
| `stale_after` gives a warning | after that instant | from that instant on |
| Empty `status`, `stale_after`, `superseded_by`, `tags` | a blank `status` or `stale_after` counts as absent, `[]` does not; an empty `superseded_by` is a problem on an ADR that is not `Superseded` | no value, a blank string and `[]` count as absent |
| `tags` as one string | split at commas in the indexes; a problem on an ADR | one tag, not split; accepted on an ADR when it holds no comma |
| `superseded_by` on an ADR | a relative path as written, looked up through the file system | a relative path or `/adr/ADR-NNN-<slug>.md`, percent-decoded, within the bundle, compared in exact case ([`superseded_by`](#superseded_by)) |
| `superseded_by` in the ADR index | linked as written; the ADR number comes from the last part of the path as written | `/…` is linked as `./<file>`; the number comes from the decoded last part ([`superseded_by`](#superseded_by)) |
| `superseded_by` on other documents | not checked | checked ([`superseded_by`](#superseded_by)) |
| Names that start with `.`, symbolic links | read like any other | not part of the bundle ([What belongs to the bundle](#what-belongs-to-the-bundle)) |
| Log files, `<directory>/log.md` | not checked | checked ([Log files](#log-files)) |
| Links that start with `/` | skipped | checked from the bundle root ([authoring.md](authoring.md#links)) |
| Reference definitions, `[label]: target` | not recognised | checked ([authoring.md](authoring.md#links)) |
| Code spans in the text of a reference-style link | checked like any other | not a reference when the label is defined ([authoring.md](authoring.md#code-spans)) |
| `hub:` of a Satellite Note, by the version of the hub | the file system decides how `xcheck` reports a name in another case | the name is compared in exact case ([Cross-repo check](#cross-repo-check-xcheck)) |
| Marker lines of the "Repos" section | matched in the whole file | matched below the frontmatter |

#### Values

The YAML rules apply to the frontmatter of every file of the bundle.

- 0.3 reads `yes`, `no`, `on` and `off` as text; booleans are `true` and `false` (also `True`, `TRUE`, `False`,
  `FALSE`). 0.2 reads all of them as booleans.
- 0.3 shows a number as it is written, in findings and in the indexes: `010`, `1.10`, `1e3`. 0.2 shows `8`, `1.1` and
  `1000.0`. Forms that only YAML 1.1 knows (`1_000`, `1:30`, `0b11`) are text in 0.3. The other way round, `08` and
  `0o17` are text in 0.2 and numbers in 0.3, so quote them where text is meant, such as a tag.
- In 0.3, `<<` is an ordinary key; in 0.2 it merges a mapping. A value with an explicit `!!int`, `!!float`, `!!bool` or
  `!!null` tag has to have a form of the core schema in 0.3: `!!bool yes` and `!!int 1_000`, which 0.2 reads, are
  errors.
- A repeated key is an error in both, but keys are compared as they are read: `yes` and `on`, or `1` and `0x1`, are the
  same key in 0.2 and two keys in 0.3.
- In both, a date stays the text as written, and a number is not a string: `tags: [2024]` is a problem on an ADR.

A 0.3 timestamp is `YYYY-MM-DDThh:mm:ss`, optionally with a fraction of at most nine digits, and then `Z` or an offset
`+hh:mm` / `-hh:mm` of at most 18 hours (`t` and `z` are accepted too), or a date `YYYY-MM-DD`, which means the start of
that day in UTC. A leap second (`:60`) is not accepted.

#### `superseded_by`

When an ADR needs or may have it is the same in both versions, an empty value aside ([Bundle rules](#bundle-rules)).
On any other document, 0.3 allows it only with `status: deprecated`, and it names what replaces the document: another
document of the bundle, whose `type` is a non-blank string (an unquoted `2024` is a number), or an `http:` or `https:`
URL with a host, which is not fetched. The value itself is a string.

In 0.3, a path is relative to the file that holds it, or starts with `/` and is relative to the bundle root. It is a URI
reference: percent escapes are decoded (`two%20words.md`), and a `#`, a `?`, a `%` that is not a valid escape and `%2F`
are problems. So are a backslash, a control character, a drive letter, an empty segment (`a//b.md`, a trailing `/`), a
last segment `.` or `..`, and a path that climbs above the bundle root. The path is compared in exact case with the
files of the bundle. An ADR may name another ADR file that has no frontmatter yet.

The ADR index writes a path that starts with `/` as `./<file>`, because GitHub resolves a leading `/` from the
repository root; a relative path is written as it is. In 0.3 it takes the ADR number from the percent-decoded last part
of the path, so `./%41DR-002-cache.md` is shown as `ADR-002`.

#### What belongs to the bundle

Below the bundle root, a 0.3 bundle holds no file and no directory whose name starts with `.`, and nothing behind a
symbolic link, whether the link points into the bundle or out of it. `check`, `impact`, `xcheck` and the generated
indexes leave them out, the `README.md` that `adr_readme_link: auto` looks for included. An `adr/` or `features/` that
is a symbolic link has no index. The bundle root itself may be a link or start with `.`, and a root `index.md` that is a
link is still read for the declared version.

An index that is itself a symbolic link (the root `index.md`, or the `index.md` of `adr/` or `features/`) is a problem
in `okf check`; `okf index` stops at it with exit `1` before it writes anything, since writing would change the file the
link points to. Windows junctions are not recognised as links.

`code_paths` and the targets of references in document bodies are about the repository, not the bundle, so a document
may refer to a file below a dot directory in both versions.

#### Log files

In a 0.3 bundle a log file, `<directory>/log.md` in any directory of the bundle, also at its root, has no frontmatter,
and each of its level-2 headings is a date, `## YYYY-MM-DD`, not later than the date above it (newest first; the same
date may repeat). The rest is free text. Only headings written with `##` count, not underlined ones; headings in
fenced blocks, block quotes and HTML comments are not looked at. Lists are not recognised, so an indented `##` line of
a list item counts when it has at most three spaces before it. When a log file has frontmatter, only that is reported.

### Moving a bundle to 0.3

1. Pin okf-cli 1.1.0 or later: `./okfw --update 1.1.0`. In a federation, a repository declares 0.3 once every okf-cli
   that checks it is 1.1.0 or later, so update the hub first: an older hub reads the repository by the 0.2 rules, dot
   names, symbolic links and YAML 1.1 values included, and does not say so.
2. Set `okf_version: "0.3"` in the root `index.md`; `title` and `description` may join it.
3. Regenerate the indexes with the index command (`./okfw index`).
4. Run `./okfw check --strict --refs-strict --code-paths-required` and fix what it reports.

## Bundle rules

What the tool enforces beyond the frontmatter of single documents (how those rules relate to the OKF spec is
summarised in the [README](../README.md#okf-version); what differs by the declared version, in
[OKF versions](#okf-versions); how to write documents that pass them, in [authoring.md](authoring.md)):

- **Document types** (`type`): the built-in types `ADR`, `Feature Record`, `Plan`, `Guide`, `Risk Register`,
  `Convention`, `Product Spec`, `Satellite Note`, plus the names in `extra_types`. Only the built-in `ADR`,
  `Feature Record` and `Satellite Note` carry rules of their own.
- **ADRs** (`type: ADR`, files named `adr/ADR-NNN-<slug>.md` with a three-digit number): an ADR needs a non-empty
  `title` and `description`, `tags` as a non-empty YAML list of non-blank strings (in a 0.3 bundle also one string
  without a comma), and `adr_date` as a valid `YYYY-MM-DD` date;
  `amended`, when present, lists the dates of later changes, strictly ascending and each after `adr_date`. It is kept
  in sync both ways with the amendment markers in the body: a heading `## Update YYYY-MM-DD`,
  `### Update YYYY-MM-DD`, `## Amendment — YYYY-MM-DD` or `### Amendment — YYYY-MM-DD` at the start of a line,
  or `**Update YYYY-MM-DD` anywhere in a line (usually written `**Update YYYY-MM-DD:**`; the older
  `**Naknadna napomena (YYYY-MM-DD` also counts); fenced blocks and code spans are not scanned. A listed date
  without a marker and a marker whose date is not listed are both problems, and a marker dated the same day as
  `adr_date` is reported as one to drop, since same-day changes are part of the original decision. The ADR index
  shows the latest `amended` date after the entry's link. `adr_status` is one of
  `Proposed`, `Accepted`, `Resolved`, `Superseded`, `Deprecated`, `Rejected`, and `status` must be the matching
  lifecycle value: `draft` for `Proposed`, `stable` for `Accepted` and `Resolved`, `deprecated` for `Superseded`,
  `Deprecated` and `Rejected`. The generated ADR index groups the entries under the headings `Accepted`,
  `Proposed`, `Resolved`, `Superseded / Deprecated` and `Rejected`, in that order, and leaves out empty ones.
  `superseded_by` is required with `Superseded` and not allowed otherwise: the path of another ADR file that exists in
  the same `adr/` directory, relative to the ADR's own file, usually `./ADR-NNN-<slug>.md` (write it with `/`), or in
  a 0.3 bundle from the bundle root, `/adr/ADR-NNN-<slug>.md` ([the path rules of 0.3](#superseded_by)). The ADR index
  adds `→ [ADR-NNN](<superseded_by>)` to the entry (a path that starts with `/` becomes `./<file>` in a 0.3 bundle), the
  number taken from the last `/`-separated part of the path, percent-decoded in a 0.3 bundle; when that part is not an
  ADR file name, the label is the path as written. `code_paths` is mandatory under `--code-paths-required` only for
  `Accepted` and `Resolved`; `okf impact` asks for no update of a document whose `status` is `deprecated`.
- **`Satellite Note`**: a note in a sibling repo that belongs to a feature whose record lives in the hub.
  `hub: features/<slug>` is required (slug: lowercase letters and digits, words joined by single hyphens,
  e.g. `hub: features/checkout`) and names the hub's Feature Record in the `Docs-Impact:` ID form.
  `okf check` validates the format only; whether the record exists is a cross-repo check. A Satellite Note
  needs `hub_repo` in `okf.yaml`; `hub:` on any other type is a problem. `code_paths` covers the
  satellite repo's own code and is mandatory under `--code-paths-required`, like on a Feature Record.
- **`repos:` on a Feature Record** (optional): a YAML list of the sibling repos that hold Satellite Notes for
  it, e.g. `repos: [plaza-mobile-protos]`; each entry must be in `external_repos`, no duplicates. Not
  allowed on other types.
- **Sub-indexes are optional**: `okf index` writes `<docs_root>/adr/index.md` and
  `<docs_root>/features/index.md` only when that directory exists, and `okf check` requires (and checks the
  freshness of) only those. A repo without `adr/` and `features/` needs just the bundle-root `index.md`.
- **"Repos" section (hub)**: with `satellites` in `okf.yaml`, the bundle-root `index.md` must hold one
  `<!-- okf:repos-start -->` line followed by one `<!-- okf:repos-end -->` line (each alone on its line). Marker
  lines are matched as whole lines anywhere below the frontmatter (in a 0.2 bundle, anywhere in the file), fenced
  blocks included, so a document that shows them must quote them inline or with other text on the line, never as a
  whole line inside a fence. `okf index` replaces everything between them with a generated note naming
  `index_command`, a blank line and one line `* [<repo>](<index>) - <description>` per satellite, in `okf.yaml` order;
  the text outside the markers, including the heading above them, is the repo's own, and a UTF-8 BOM of the file is
  kept. Missing, duplicated or
  out-of-order markers, or a missing bundle-root `index.md`, fail `okf index` (exit `1`, nothing is written) and
  are a problem in `okf check`, which also reports a stale or hand-edited section
  (`index.md: Repos section out of date or edited by hand — run <index_command>`). Without `satellites` the
  bundle-root `index.md` is neither written nor checked for it.
- **Line endings**: `okf index` does not rewrite an index whose content is unchanged (compared with BOM and
  line endings normalized, as `okf check` compares); when it does write over an existing index it keeps that
  file's line endings (CRLF if it has any, else LF), and a new index gets LF. On Windows with
  `core.autocrlf=true`, `okf index` on an unchanged tree therefore leaves `git status` clean.

## Cross-repo check (`xcheck`)

`okf xcheck` runs in the hub (`--repo`, whose `okf.yaml` must have `satellites`; otherwise exit `2`) and checks the
federation, the hub plus every satellite, from work trees only, without network access. `--workspace` holds each
satellite checkout as `<workspace>/<repo>`. A missing checkout, a checkout that is not a git work-tree root, a
satellite without `okf.yaml`, a satellite `okf.yaml` that does not parse, whose `repo` is not its directory name,
whose `hub_repo` is not the hub's `repo` or whose `docs_root` does not exist is a setup error (exit `2`; every
failing satellite is listed, prefixed with its name).

Each repository is read by the rules of the version its own bundle declares ([OKF versions](#okf-versions)), so a hub
and its satellites may declare different ones. `okf xcheck` does not check the root `index.md` files; `okf check` in
each repository does.

The checks (failures exit `1`, warnings alone exit `0`):

- **(a) Cross-repo references.** Every bundle document of every federated repo is scanned exactly as `okf check`
  scans it (body, fenced blocks and opt-out markers, code-span grammar). The grammar is the SOURCE repo's: its own
  `ref_extensions` decide what is a reference, so a hub document writing `plaza-web-app/src/x.tsx`
  is not a reference unless the hub lists `tsx`. A
  code-span reference that `okf check` skips as `<repo>/<path>` is resolved in the target repo when that repo is
  federated: repo root, then its package roots (incl. `source_roots`), then a path suffix (two or more segments must
  be unique; a line reference needs a unique file), with line numbers checked against the target's file and
  gitignored paths in the target skipped (a path inside a submodule or below a symbolic link follows the rule of
  `okf check`: skipped when, checked from the top down, a directory above it is ignored before git refuses one);
  otherwise it is "not found in `<repo>`". As in `okf check`, a path with
  `.` / `..` segments after the repo name is explicitly relative and resolves from the target's root only; one
  that names just the repo or climbs out of it is not looked up (and not counted). Findings come in document and
  line order. References to repos that are only
  in `external_repos` (reference projects outside the federation) are counted, not checked. Markdown links are not
  part of the check.
- **(b) `hub:`.** Every `Satellite Note` in every satellite must name, with `hub: features/<slug>`, a file
  `<docs_root>/features/<slug>.md` in the hub whose `type` is `Feature Record`. A file whose name differs in case is
  not that file. In a hub that declares 0.3 it is always reported as not existing; in a 0.2 hub the file system
  decides, and one that ignores case reports it as not a Feature Record.
- **(c) `repos:` and Satellite Notes agree.** Every repo in a hub Feature Record's `repos:` must be a satellite holding
  at least one Satellite Note whose `hub:` names that record, and the record of every Satellite Note (when it exists)
  must list the note's repo in `repos:`.
- **(d) Drift (warning).** For every Satellite Note and its hub record, the last commit time of each file is compared
  (committer time, `git log -1 --format=%ct`). A note committed more than `drift_days` days (14 unless the hub's
  `okf.yaml` sets it) after its record is reported:
  `hub record <path> is N days older than <repo>/<note> — distill the satellite changes into the record`. A
  shallow clone anywhere in the federation is a failure (`xcheck needs full history: fetch-depth: 0`).
- **(e) Satellite index URL.** Every `satellites[].index` must end with `/<docs_root>/index.md`, the `docs_root` taken
  from that satellite's own `okf.yaml`.

Findings are written as `<repo>/<repo-relative path>:<line>: <message>`; for (b) and (c) the line is that of the
`hub:` / `repos:` key in the frontmatter, for (e) that of the URL in the hub's `okf.yaml`, and a repo-wide finding
(shallow clone) is named by the repo alone. Warnings go to stderr as `OKF XCHECK WARNING: …`, failures as one block
`okf xcheck found N problem(s):` on stderr, and a summary line on stdout: repos checked, cross-repo references
resolved, references to non-federated repos not checked, and Satellite Notes linked to Feature Records
(`okf xcheck OK: …` when nothing failed). No GitHub annotations are printed: the findings are in other repos.

With `--report=<file>`, a run with at least one failure or warning (setup errors included) writes a Markdown report
there: the findings grouped by check, one bullet each, and as footer the summary line, or after a setup error the
fixed line `okf xcheck: setup failed — no check ran.` (no summary line exists then). A clean run writes nothing
and deletes a report left at that path, so a CI step can test for the file (`[ -s <file> ]`) to open or update an
issue, and close it when the run is clean. A report that cannot be written or deleted (e.g. the path is a directory)
is reported as `okf xcheck: cannot write report …` / `cannot delete report …` and exits `1`, after the findings
and the summary line; after a setup error the exit code stays `2`.

## Running it

The tool is the self-contained jar `okf-cli-<version>-all.jar` (classifier `all`; Kotlin stdlib, JetBrains
Annotations and SnakeYAML included). It runs with `java -jar` on Java 17 or later and needs `git` on the `PATH`:

```bash
java -jar okf-cli-<version>-all.jar index --repo=.
java -jar okf-cli-<version>-all.jar check --repo=. --strict --refs-strict --code-paths-required
```

Download the jar from the [releases page](https://github.com/sharpbitstudio/okf-cli/releases) and verify it
([build-release.md](build-release.md#release)), or build it from source. In a repository with the launcher
(`okf init` or `okf wrapper`), `./okfw <command> …` runs the pinned version without a manual download
([launcher.md](launcher.md)).

A Gradle repo can wrap the jar in `JavaExec` tasks. A sketch over a local copy of the jar, with one
`-Pokf.*` property per option:

```kotlin
// The self-contained jar, at a fixed path in the repo.
val okfJar = files("tools/okf-cli.jar")

fun okfTask(name: String, command: String, vararg flags: Pair<String, String>) =
    tasks.register<JavaExec>(name) {
        group = "documentation"
        classpath = okfJar
        mainClass.set("com.sharpbitstudio.okf.cli.Main")
        args(command, "--repo=${layout.projectDirectory.asFile}")
        val properties = flags.map { (property, option) -> option to providers.gradleProperty(property) }
        argumentProviders.add(
            CommandLineArgumentProvider { properties.mapNotNull { (option, value) -> value.orNull?.let { "$option=$it" } } },
        )
    }

okfTask("okfIndex", "index")
okfTask(
    "okfCheck", "check",
    "okf.strict" to "--strict", "okf.refs.strict" to "--refs-strict", "okf.codePaths.required" to "--code-paths-required",
).configure { mustRunAfter("okfIndex") }
okfTask("okfImpact", "impact", "okf.base" to "--base", "okf.impact.strict" to "--impact-strict")
    .configure { mustRunAfter("okfCheck") }
```

With these task names, `index_command: ./gradlew okfIndex` names the task that regenerates the indexes.

okf runs git without the variables that would select another repository or index (`GIT_DIR`, `GIT_WORK_TREE`,
`GIT_INDEX_FILE`), inject configuration (`GIT_CONFIG_COUNT`, `GIT_CONFIG_PARAMETERS`), trace git (`GIT_TRACE*`) or
change how git reads paths (`GIT_LITERAL_PATHSPECS`, `GIT_GLOB_PATHSPECS`, `GIT_NOGLOB_PATHSPECS`,
`GIT_ICASE_PATHSPECS`), whatever the case of their names.

## Compatibility

- Semver. From **1.0.0 final**, within a major: for the same repository content, `okf.yaml`, command-line flags,
  git state and clock (`stale_after`), the findings, exit codes and generated indexes stay identical. New
  behaviour arrives only behind new optional keys, as new commands and with newly supported OKF versions; bug fixes are
  listed in `CHANGELOG.md`. Pre-releases are exempt. The guarantee covers, for every command, bundles that declare a
  version the release supports ([OKF versions](#okf-versions)).
- For message text, "identical" covers what the tool writes itself: every finding, the console lines (summary
  lines, the lists of `okf undocumented` and `okf docs`, the `OKF …` info and warning lines, the `found N problem(s)`
  blocks), the `okf.yaml` and command-line error messages (`okf <command>: …`, `okf: …`), the `::warning` / `::error`
  annotations with their titles, and the `xcheck --report` Markdown. Three things are outside it:
  - text passed through from elsewhere: the YAML parser's description of a syntax error (what follows
    `does not parse:`) and the type name it reports in `must be a YAML mapping, got …`, git's own error output
    (what follows `git <command> failed (exit N) in <dir>:` and `git check-ignore gave an unexpected answer in
    <dir>:`) and operating-system messages (what follows `cannot prepare git <command>:`, a file that cannot be read
    or written, a program that cannot be started). They can change with a dependency, git or Java version;
  - lists of allowed values inside a message (the `okf.yaml` keys, `index_language`, `adr_readme_link`, the
    `adr_status` values, the `okf_version` values, the commands): a minor version may add an entry, and the message
    then names it. The built-in document types do not change within a major version;
  - the usage text printed by `--help` and after a usage error.
- `okf init` and `okf wrapper`: their options, exit codes and console lines, which files they create for a given
  command line and repository state, and that they never change a file they did not generate, are covered. A bundle
  that `okf init` creates in a repository without documentation passes
  `okf check --strict --refs-strict --code-paths-required` of the same version. The text of the starter files and of
  the launcher scripts is not covered: a later version may write better ones, and files already written change only
  through `okf wrapper` or `okfw --update`.
- The launcher files a version embeds carry a launcher revision number and may improve between versions; for the
  same repository, `okf wrapper` of a later version may therefore report `[updated]` where an earlier one reported
  `[unchanged]`. The wording and format of its lines stay covered.
- The pin file: its name, its place at the repository root, the keys `version` and `sha256` and its grammar do not
  change within a major version; a launcher or the Action of the same major version reads every pin written by one.
- The launcher ([launcher.md](launcher.md)): its command line (`okfw <okf arguments>`, `okfw --update <version>`,
  `okfw --verify`), the variables `OKFW_PIN` and `OKFW_CACHE_DIR`, its exit codes (`2` and `3` for its own errors, the
  tool's code otherwise) and its own `okfw: …` messages are covered; so is that it prints nothing on standard output
  when it runs a command, downloads only from this project's release assets over HTTPS, and checks the pinned SHA-256
  before every run. Output of `curl`, `gh`, `sh.exe` and Java, and the cache layout, are not.
- The minimum `gh` version and the provenance policy of `okfw --update` and `okfw --verify` may be tightened in any
  release; each change is listed in `CHANGELOG.md`.
- The GitHub Actions ([github-actions.md](github-actions.md)): input and output names, defaults and the
  base/strictness table are covered for a given commit; they are referenced by commit, and a later commit may add
  inputs.
- Input that a version rejects may be valid in a later minor version: a new optional key or a new allowed value
  turns the former `okf.yaml` error (exit `2`) into accepted input, and a later minor version may accept input that an
  earlier one reported as a problem. It never reports a problem or a warning for input that an earlier one accepted
  without one.
- The file name `okf.yaml` and the keys `repo`, `hub_repo`, `satellites` never change (tooling built around
  `okf.yaml` may rely on them).
- Federation rule: a repo checked by a hub's `okf xcheck` may use a new key only once the hub's tool version
  knows it (`xcheck` parses every satellite's `okf.yaml` with the hub's jar).
