---
type: Guide
title: "Writing documents for the okf checks"
description: "How to write documents that okf check and okf impact accept: the frontmatter, code_paths and its glob syntax, code references in the body and how to opt a line out, Docs-Impact commit trailers (grammar, document IDs, which commits a trailer covers), code that needs a document (docs_required_for: which documents count, how to list the files without one, what to do with a finding), and the steps for a first document and for ADRs. Read it before writing or changing a document, or when okf check or okf impact reports a finding about one."
tags: [authoring, frontmatter, code-paths, globs, code-references, docs-impact, adr]
code_paths: ["src/main/kotlin/com/sharpbitstudio/okf/OkfBundle.kt", "src/main/kotlin/com/sharpbitstudio/okf/OkfCodePaths.kt", "src/main/kotlin/com/sharpbitstudio/okf/OkfCoreSchema.kt", "src/main/kotlin/com/sharpbitstudio/okf/OkfCoverage.kt", "src/main/kotlin/com/sharpbitstudio/okf/OkfFrontmatter.kt", "src/main/kotlin/com/sharpbitstudio/okf/OkfGit.kt", "src/main/kotlin/com/sharpbitstudio/okf/OkfGlob.kt", "src/main/kotlin/com/sharpbitstudio/okf/OkfImpact.kt", "src/main/kotlin/com/sharpbitstudio/okf/OkfMarkdown.kt", "src/main/kotlin/com/sharpbitstudio/okf/OkfRefChecker.kt", "src/main/kotlin/com/sharpbitstudio/okf/RepoIndex.kt"]
---
# Writing documents for the okf checks

This page is about writing the documents of a bundle that okf-cli checks: what `okf check` and `okf impact` accept,
and how to keep a document in step with the code it describes. It states what okf-cli 1.x checks; where it
simplifies, it says so or links the details. It is written for bundles that declare `okf_version: "0.3"` and names what
differs in a 0.2 bundle; all differences are in [reference.md](reference.md#okf-versions). The commands, their options
and exit codes, `okf.yaml`, the rules for ADRs, Feature Records and Satellite Notes, and every console line are in
[reference.md](reference.md).

`<docs_root>` stands for the bundle directory (`docs_root` in `okf.yaml`, default `docs`). Commands are written as
`./okfw <command>`, the launcher that `okf init` and `okf wrapper` write; without it, run the jar with `java -jar`
([reference.md](reference.md#running-it)).

## A first document

A bundle starts with `okf init` ([README](../README.md#quick-start)). A first document, here
`<docs_root>/billing.md`, describes some code and names it in `code_paths`:

```markdown
---
type: Guide
title: "Billing"
description: "How invoices are built and sent. Read it before changing the billing code."
tags: [billing, invoices]
code_paths: ["src/main/java/com/example/billing/**"]
---
# Billing

`InvoiceBuilder.java` collects the order lines; `InvoiceMailer.java` sends the result.
```

1. Check it:

   ```bash
   ./okfw check --strict --refs-strict --code-paths-required
   ```

   This validates the frontmatter, that each `code_paths` entry matches a file, and that the files named in the
   body's code spans exist ([Code references](#code-references)).
2. Commit the document on a branch. Then change a file that its `code_paths` match and run `./okfw impact`. The
   document is listed as not updated, with a finding that suggests a trailer:

   ```text
   [NOT UPDATED] docs/billing.md <- src/main/java/com/example/billing/InvoiceBuilder.java
   ```

   `okf impact` compares against `origin/<base_ref>`, or `<base_ref>` when that does not exist (`base_ref` in
   `okf.yaml`, default `main`); set `base_ref` or pass `--base` when your base branch differs. When the base or the
   merge-base cannot be found, it warns and skips the check, or fails with `--impact-strict`; an empty `--base=` (or
   an all-zero SHA) skips the check on purpose, also with `--impact-strict`. Without `--impact-strict` the finding is
   a warning; with it, as the GitHub Action runs it by default on a pull request that Dependabot did not open, the
   check fails ([github-actions.md](github-actions.md#base-and-strictness)).
3. Update the document where the change made it wrong, in the commit that changes the code or a later one on the
   same branch; it is then listed as `[updated]`. When the document is still right, acknowledge the change with a
   trailer, the last paragraph of the commit message, instead:

   ```text
   Rename the invoice builder's helper

   Docs-Impact: billing — internal rename, the billing flow is unchanged
   ```

   The document is then listed as `[acknowledged: <sha7>]`. Both kinds of line are in
   [reference.md](reference.md#console-lines).

The sections below give the rules behind each step.

## Frontmatter

A document starts with a YAML frontmatter block:

- The first line is `---`, and the block ends at the next `---` line (blanks after the dashes are allowed). A UTF-8
  byte order mark is ignored, and CRLF line ends are read as LF.
- The content must be a YAML mapping without repeated keys; an empty block counts as an empty mapping. Date-like
  values stay the text as written: `adr_date: 2026-03-02` is the string `2026-03-02`, not a date.
- An unquoted `true` or `false` is a boolean and an unquoted number (`2024`, `1.10`) a number, not text; quote it where
  text is meant, such as a tag. In a 0.2 bundle, quote `yes`, `no`, `on` and `off` too, which are booleans there
  ([reference.md](reference.md#values)).
- A `---` that is the first non-blank line but has blank lines above it is an error: frontmatter must start on
  line 1. A file whose first non-blank line is anything else has no frontmatter.

A file without frontmatter is not migrated yet: without `--strict`, `okf check` counts such files in an info line;
with it, each one is a problem. Invalid frontmatter (never closed, not parseable, not a mapping, a repeated key) is
always a problem. The body of either is not checked for code references; the body of a document with valid
frontmatter is, even when one of its fields breaks a rule.

- `index.md` is reserved: the one at the bundle root carries `okf_version: "0.3"`, quoted (YAML reads an unquoted `0.3`
  as a number), and may carry other keys, such as `title` and `description` (not in a 0.2 bundle); an `index.md` in a
  subdirectory carries no frontmatter.
- A log file, `<directory>/log.md`, is reserved too: a list of changes under date headings, `## YYYY-MM-DD`, newest
  first, without frontmatter ([the rules](reference.md#log-files); not checked in a 0.2 bundle).
- Files with these two names are not documents: references in their bodies are not checked, and `okf impact` ignores
  them. In a 0.3 bundle, files and directories whose names start with `.` and symbolic links are ignored as well
  ([reference.md](reference.md#what-belongs-to-the-bundle)).
- `type` is required and comes from a taxonomy that `extra_types` extends. The rules for `type`, `status`, the
  `generated` and `verified` stamps and `stale_after`, and where they are stricter than the OKF spec, are summarised in
  the [README](../README.md#okf-version); the rules for ADRs, Feature Records and Satellite Notes are
  in [reference.md](reference.md#bundle-rules).
- `tags` is a YAML list of strings; one string is read as one tag and not split at commas (a 0.2 bundle splits it in the
  indexes).
- `title`, `description` and `tags` are required on ADRs (`tags` with at least one tag; as one string it must not hold
  a comma, and in a 0.2 bundle it must be a list) and optional elsewhere. Give every document all three: the
  generated ADR and Feature Record indexes show `description` and `tags` after each entry, and a `description` that
  says what the document covers and when to read it tells a reader whether to open it.

## `code_paths`

`code_paths` names the code a document describes, as globs relative to the repository root. `okf impact` uses it to
find the documents that a code change may have made wrong ([`Docs-Impact` trailers](#docs-impact-trailers)).

- No `code_paths` key: the document's code is not listed yet. With `--code-paths-required` the key is required on
  Accepted and Resolved ADRs, Feature Records and Satellite Notes; without it, `okf check` counts those in an info
  line. Other types never need it.
- `code_paths: []`: the document covers no code; say why in its body. This satisfies `--code-paths-required`.
- Otherwise a YAML list of globs. Each entry, as written: a non-empty string; relative (no leading `/`, no drive
  letter such as `X:`); with `/` as the separator (no `\`); without a `..` segment or a leading `./`; not the docs
  root and not starting with `<docs_root>/`; and not repeated in the list.
- Each entry must also be a valid glob ([Glob syntax](#glob-syntax)) and match at least one file outside the docs
  root, among the files git knows in the work tree: tracked files, and untracked files that are not ignored (on a
  fresh clone, as in CI, that is the committed files). An entry that matches no file is a problem; one that matches
  more than 100 files is a warning (over-broad: narrow it to the code the document describes).

### Glob syntax

A glob matches the whole repository-relative path, with `/` between segments, case-sensitively and the same way on
every operating system. It names files: `src` matches only a file at the path `src`, `src/**` the files below it.

| Pattern | Matches |
|---|---|
| `*` | Any characters within one segment, also none. A leading `.` is not special: `*` also matches hidden files. |
| `?` | One character other than `/`. |
| `**` | Directories, and only as a whole segment (below). |
| `{a,b}` | Either alternative. Groups may nest and hold wildcards; they are expanded first, so the `**` rule applies to each alternative. At most 1000 distinct alternatives; braces inside a character class are literal. |
| `[abc]`, `[a-z]` | One character from the set or the range. |
| `[!abc]`, `[^abc]` | One character not in the set. |
| anything else | Itself. |

`**` stands for directories, and only as a whole segment. As the last segment it matches every file below, at any
depth, but not the directory itself; as the first or a middle segment it matches zero or more directories, so
`**/<name>` also matches `<name>` at the root, and `a/**/b` also matches `a/b`. `**` alone matches every file.

In a character class, a `]` right after the opening `[` (or after `!` or `^`) is a member, and so is a `-` that comes
first or last. A range runs upwards: `[a-a]` is one character, `[z-a]` an error. A class never matches `/`.

`okf check` reports an invalid glob as a problem that names the entry (`code_paths[N]`) and the reason: a trailing
`/` (globs match files: write `dir/**`), `**` inside a segment (`a**`, `**.kt`), an unclosed `[` or `{`, a `}`
without a `{`, a reversed range, a `/` inside a class, or more than 1000 alternatives.

```yaml
code_paths: ["src/main/java/com/example/billing/**"]        # every file below billing/
code_paths: ["**/package-info.java"]                          # that file in every directory, the root included
code_paths: ["src/{main,test}/kotlin/com/example/cache/**"]   # two trees, one glob
code_paths: ["config/app-[a-z][a-z].yml"]                     # one letter per character class
code_paths: []                                                # covers no code: say why in the body
```

## Code references

`okf check` checks two kinds of reference in the body of every document with valid frontmatter: inline code spans
whose whole content is a path, and Markdown links to files. The frontmatter, fenced code blocks and opted-out lines
([Opting out](#opting-out)) are not scanned. A fenced block is opened by three or more backticks or tildes, indented
by at most three spaces, also inside a block quote; a fence that is never closed runs to the end of the document, or
of its block quote.

Code spans and links are recognised within one line: a code span broken across a line break is neither a reference
nor a quote that hides a marker, and a link broken across lines is not checked.

### Code spans

The content of a code span, trimmed, is a reference when the whole of it has one of these forms (shown here without
the backticks):

```text
InvoiceBuilder.java                 a file
billing/InvoiceBuilder.java         a path, or the end of one
InvoiceBuilder.java:42              the file, and line 42 within it
InvoiceBuilder.java:12-20, 31       the file, and lines 12 to 20 and 31
InvoiceBuilder.java:build           the file; the name after the colon is not checked
src/main/resources/db/              a directory
billing/{Invoice,Payment}.java      each variant: billing/Invoice.java and billing/Payment.java
```

- A path is segments of ASCII letters and digits, `_`, `.`, `@`, `+` and `-`, joined by `/`. It ends in an extension
  from the base list (`java`, `kt`, `kts`, `yml`, `yaml`, `xml`, `json`, `sql`, `properties`, `puml`, `toml`, `sh`,
  `md`) or from `ref_extensions` in `okf.yaml`, compared case-sensitively.
- A line part is a comma-separated list of line numbers `N` and ranges `N-M` (hyphen or en dash); a space after a
  comma between two numbers is allowed. Instead of lines, a name after the colon (an ASCII letter or `_`, then
  ASCII letters and digits, `_`, `.`, `#`, `(` or `)`) may point at a member; only the file is checked. Any other
  suffix after the colon, without spaces (`<file>.java:build(String,int)`), still makes the span a reference, and it
  is reported as an invalid line reference once the file is found.
- A directory ends in `/`. A single segment, such as `api/`, is counted but not looked up: it is too generic.
- `{a,b}` groups are expanded one after another (they do not nest), and each variant is checked, up to 64 variants; a
  finding names the variant and the span it came from.

Not references:

- a span that contains `...`, `…`, `<`, `>`, `*`, `$` or a space (apart from the line list above): it is a
  placeholder or a pattern, such as `<name>.java` or `src/**`;
- a span that has none of the forms above, such as `okfw`, `LICENSE` or `notes.txt`;
- a code span anywhere in the text of a link or image: the link target is the reference. For a reference-style link
  (`[text][label]`, `[label][]` or `[label]`) this holds when the document defines the label ([Links](#links)); in a
  0.2 bundle, and with an undefined label, a code span there is checked like any other.

A code-span path resolves as follows; the first match wins:

1. From the repository root.
2. Relative to the document's directory. A path that climbs out of the repository here is skipped (not checked).
3. Unless the path has a `.` or `..` segment: below a source root. The source roots are every directory whose path
   ends in `src/{main,test}/{java,kotlin,resources}`, also inside a module (`server/src/main/java`), and every
   existing `source_roots` entry; for a code root (not `resources`), also the package directory reached by descending
   through directories that hold exactly one subdirectory and no files. So a path written from the base package
   resolves.
4. Unless the path has a `.` or `..` segment: as the end of a path anywhere in the repository, in whole segments.
5. A path whose first segment (after any `.` or `..` segments) is a repository in `external_repos`: it points to that
   repository and is not checked here; `okf xcheck` checks it when that repository belongs to the federation
   ([reference.md](reference.md#cross-repo-check-xcheck)).
6. A directory path that names the repository root itself, such as `../../` in a subdirectory of a docs root `docs`:
   the root always exists, so the path resolves.
7. A path that Git's ignore rules exclude (`.gitignore`, `.git/info/exclude`, the global excludes file; build output,
   for example): skipped. Git refuses to check a path inside a submodule or below a symbolic link; such a path is
   skipped when, checked from the top down, a directory above it is excluded before git refuses one (a gitignored
   symbolic link to build output, for example; a pattern ending in `/` does not match a symbolic link), and is not
   found otherwise. A refused path with `:` or `\` never takes the answer of a directory above it: it is not found.
8. Otherwise, the file or directory is not found.

A path end of two or more segments (step 4) must match exactly one file or directory; with several, the finding asks
to qualify the path. A single segment, a bare file name, only needs to exist somewhere. A path below the source roots
may exist under several of them (the same package in main and test). A reference with a line part always needs
exactly one file.

Line numbers start at 1, a range runs upwards, and the last line referenced must lie within the file, counted as an
editor shows lines (a final line break does not start another line). A malformed line part, such as a trailing comma
or an open range, is reported as an invalid line reference once the file is found; a missing file is reported as not
found.

The files that exist are the ones git knows in the work tree: tracked files, and untracked files that are not
ignored. Files inside a submodule are not among them. A directory exists through the files below it, so an empty
directory does not. The repository root itself always exists: for code spans at step 6, and as a link target
([Links](#links)).

### Links

Inline links and images (`[text](target)`, `![alt](target)`) on one line, outside code spans, without brackets
inside the link text and with no title or one in single or double quotes, are checked. The target is written in
`<…>`, where it may contain spaces, or bare: without spaces or tabs, of any length (an inline `data:` image, for
example), with parentheses only in balanced pairs, at most three deep (`a(b(c(d)))`). Other forms, such as a title
in parentheses or a bare target with deeper parentheses or an unclosed `(`, are not recognised and so not checked.
Reference definitions are checked as well (below). For every target:

- The part of the target before `#` or `?` is taken. A target that is then empty (a link to an anchor) or has a scheme
  (`https:`, `mailto:`) is skipped. Percent escapes such as `%20` are decoded.
- A target that starts with `/` resolves from the bundle root: `/billing.md` is `<docs_root>/billing.md`, which has
  to exist like any other target; `/` itself always does. One that climbs above the bundle root, and `//host/…`, are
  skipped. In a 0.2 bundle every target that starts with `/` is skipped. GitHub resolves such a link from the
  repository root, so a relative link is the one that works in both places.
- Any other target resolves against the document's directory only, as a rendered page resolves it. A target that leaves
  the repository is not checked. Otherwise it must be an existing file or directory, of any kind; the repository root
  itself (for example `..` from a docs root `docs`) is one. A missing target is a finding unless Git's ignore rules
  exclude it; a missing target inside a submodule or below a symbolic link follows step 7 of the code-span rules. A
  missing target that git refuses for another reason (pathspec magic git does not support here, `../:!x`; on Windows a
  drive path `../C:/x` or a path with `\` that climbs out), and one whose resolved path still contains a decoded NUL
  (`%00`), is always a finding. When a reported target is right (a file inside a submodule, for example, which is not
  among the files git knows), opt the line out ([Opting out](#opting-out)).
- Anchors are not checked. Autolinks are not recognised, so they are not checked either.

A reference definition, `[label]: target` with an optional title in double quotes, single quotes or parentheses, is
checked once, on its own line, however many links use the label; in a 0.2 bundle it is not recognised. The whole
definition stands on one line, indented by at most three spaces, also inside a block quote. The label is not blank,
holds no brackets and does not start with `^` (`[^label]:` is a footnote). A definition is recognised only where a new
block can start: at the top of the body or of a block quote, or after a blank line, a heading, a fenced block, a rule
(`---`), an HTML comment or another definition. Directly after a line of text it is part of the paragraph, and directly
after a list marker (`- [label]: target`) it is not recognised. A code span in the label or the title is not a
reference.

### Findings

Code-reference findings are warnings (`OKF WARNING:` lines), and failures with `--refs-strict`; under GitHub Actions
each one is also an annotation on the line of the reference ([reference.md](reference.md#console-lines)). Control
characters and line separators in a finding, such as a decoded `%0A` in a link target, are shown as `\uNNNN`.

### Opting out

A line that contains `<!-- okf: ignore-refs -->` is not checked. Everything from a line with
`<!-- okf: ignore-refs-start -->` to a line with `<!-- okf: ignore-refs-end -->` is not checked either, both lines
included; without the end marker, up to the end of the document. Blocks do not nest, and a line with both markers
starts a block and leaves it open, so write each marker on a line of its own. A marker inside a code span or a
fenced block is not a marker, which is how this page can show them.

To opt out a reference definition, put it in a block between the start and end markers, each on a line of its own: a
marker on the line of the definition would break the definition, since nothing but a title may follow the target. The
target is then not checked, but the label stays defined for the links that use it, inside and outside the block.

Write examples in fenced blocks, or with placeholders such as `<name>` or `...`, which are never references. Keep
the markers for real paths that cannot resolve in this repository, such as a path in another repository that is not
in `external_repos`.

## `Docs-Impact` trailers

`okf impact` compares the work tree with the merge-base of `HEAD` and a base ref (`--base`; by default
`origin/<base_ref>`, else `<base_ref>`; [reference.md](reference.md#cli)). A document whose `code_paths` match a
changed file outside the docs root must be updated or acknowledged; otherwise it is listed as `[NOT UPDATED]`, with
a finding that suggests a trailer.

- The changed files are the files that differ between the merge-base and the work tree (committed, staged or
  unstaged; a file changed and changed back does not count; deleted files count, and a rename counts as its old and
  its new path), plus untracked files that are not ignored.
- The documents that take part are those with frontmatter whose `code_paths` is a non-empty list of strings and
  whose `status` is not `deprecated`. A list with an entry that is not a string takes no part at all; a string that
  is not a valid glob matches nothing. `okf check` reports both.
- A document counts as updated when its own file is among the changed files. Any edit counts, a bump of
  `verified.at` included, so make one only once the content is re-checked. A committed update covers only the code
  changes its commit could see ([Which changes a trailer covers](#which-changes-a-trailer-covers)).
- A `Docs-Impact:` trailer in a commit message acknowledges the document instead, with the same limit. Updates and
  trailers in different commits can together cover the changed files.

### Trailer grammar

`okf impact` reads the trailers of every commit between the merge-base and `HEAD`. A commit's trailers are the last
paragraph of its message (for a message of one paragraph, the lines after the subject), and only when every line of
that paragraph is a trailer, `Key: value` with a key that starts with a letter or digit and continues with letters,
digits and hyphens, or an indented line that continues the one before. Fenced code blocks in the message are
ignored, so an example there is never a trailer. Blanks before the colon are allowed, and several `Docs-Impact:`
lines in one commit add up.

The value is the documents, a separator and the reason; with document IDs, the separator and the reason may both be
left out (`Docs-Impact: billing`):

- `Docs-Impact: none — <reason>` acknowledges every document. `none` stands alone, and its reason is required.
- `Docs-Impact: <ID>, <ID> — <reason>` acknowledges the named documents. Empty items between commas are dropped.
- `Docs-Impact: undocumented — <reason>` acknowledges changed files that no document covers, and no document. It exists
  only with `docs_required_for` in `okf.yaml` ([Code that needs a document](#code-that-needs-a-document)); without it,
  `undocumented` is a document ID like any other. `undocumented` stands alone, and its reason is required. A commit that
  needs `none` or document IDs too carries two trailers. With `docs_required_for`, a document of that name
  is acknowledged with its suffix: `Docs-Impact: undocumented.md — <reason>`.

Each form covers only the changes its commit could see
([Which changes a trailer covers](#which-changes-a-trailer-covers)).

The separator is an em dash or an en dash, with or without spaces around it, or a hyphen or two hyphens with a space
on each side; a hyphen without spaces belongs to a name such as `build-release`. The first separator in the value
counts. The reason is required with `none` and `undocumented`, and optional with document IDs; write one anyway.
Document IDs and the ADR form are case-sensitive; the key `Docs-Impact` and the words `none` and `undocumented` are not.

A document ID is one of:

- `ADR-NNN` for the ADR `<docs_root>/adr/ADR-NNN-<slug>.md` (three digits); this form is looked up first;
- the document's path in the docs root without `.md`, such as `reference` or `features/checkout`;
- without a `/`, a file name without `.md` that is unique in the bundle, such as `checkout`.

A `<docs_root>/` prefix and a `.md` suffix on an ID are ignored. An unknown or ambiguous ID is a finding; the other
IDs of the trailer still count. The finding of a document that is not updated suggests a trailer with the ADR number
for an ADR, and with the path in the docs root without `.md` for any other document. One exception: with
`docs_required_for`, a document named `undocumented` directly in the docs root keeps the suffix in it, as above.

```text
Rename the cache key builder

The key builder moves to its own file; the keys it builds do not change.

Docs-Impact: features/checkout — rename only, behaviour unchanged
```

```text
Move the cache settings into one class

Docs-Impact: reference,
  launcher — refactoring, no change in behaviour
```

### Which changes a trailer covers

A trailer or a committed update of the document acknowledges only what its commit could see. A changed file that the
document's `code_paths` match is covered when it has no uncommitted change and every commit in the range that touched
it is a commit with an applicable trailer or one that updated the document, or an ancestor of such a commit;
different commits may cover different changes. So an update of the document in an early commit does not cover a code
change made after it. The changes of a side branch merged in later need a trailer on that branch, in the merge
commit or in a commit after it, or a document update on that branch or in a commit after the merge; an edit of the
document made in the merge commit itself counts only when no non-merge commit in the range changed the document. An
update that is not committed yet covers everything.

The commits that touched a file (code or document) are its non-merge commits in the range; only when there are
none, the merge commits that touched it (an edit made while resolving a conflict). So an edit made only while
resolving a merge is not seen when a non-merge commit in the range touched the same file: a trailer that covers that
commit covers the file. Both come from a path-limited `git log` of the range, so Git's history simplification applies.
When that log shows no commit for a changed file that has no uncommitted change, any applicable trailer in the range
covers the file, an `undocumented` one included.
Whichever is newer, the document's latest update or its latest applicable trailer, decides whether the entry is listed
as `[updated]` or `[acknowledged: <sha7>]`; when both are in the same commit, it is `[updated]`.

### Invalid trailers

A trailer that names no document, combines `none` with document IDs, gives `none` without a reason, or names an
unknown or ambiguous document (with `docs_required_for`, also one that combines `undocumented` with anything else or
gives it without a reason) is a finding about its commit, not about a document; under GitHub Actions its
annotation names no file. Without `--impact-strict` it is a warning; with it, it fails the check by itself, even when
every document is covered. IDs are resolved against the bundle as it is now, so an unknown or ambiguous ID can also
be fixed by adding or renaming a document. A trailer that is malformed in itself (no document, `none` or
`undocumented` with other values or without a reason) is not cleared by a later commit: reword that commit, for
example with an interactive rebase, before it is merged.

### Merges that write new commits

Trailers come from the commits between the merge-base and `HEAD`. A merge that writes new commits (a squash merge,
or a merge queue that squashes or rebases) keeps a trailer only if the message it writes has it in its final trailer
block (other trailers may follow it). With `impact-strict` at its default, the GitHub Action makes impact findings
warnings on `merge_group` events and on pushes to the default branch or to a merge-queue branch
(`gh-readonly-queue/…`); a push to any other branch is strict unless Dependabot made it
([github-actions.md](github-actions.md#base-and-strictness)).

## Code that needs a document

A repository can require documents for its code with `docs_required_for` in `okf.yaml`
([reference.md](reference.md#code-that-needs-a-document)):

```yaml
docs_required_for: ["**/src/main/**"]
docs_required_except: ["**/package-info.java"]
```

`okf impact` then reports changed files in scope that no document covers. Files that did not change are never a finding;
`okf check` only counts the ones without a document.

The keys need okf-cli 1.2.0 or later (`./okfw --update 1.2.0`). In a federation, update the hub first: an older hub
rejects the `okf.yaml` of a repository that uses them.

### Finding the documents of a file, and the files without one

Before you change a file, ask which documents speak about it, and read them (okf-cli 1.3.0 or later):

```bash
./okfw docs src/main/java/com/example/billing/InvoiceBuilder.java
```

`okf docs` takes files and directories, and names every document whose `code_paths` match, also for a repository without
`docs_required_for`. A document that "does not count for docs_required_for", such as an ADR, still matters: read it, and
expect `okf impact` to ask for its update when the file changes (a deprecated document excepted).

`./okfw undocumented` lists every file in scope that has no document yet, the ones that `okf check` counts. Run
`okf check` first: a document with invalid frontmatter covers nothing, and only `okf check` says why. The output of both
commands is described in [reference.md](reference.md#listing-code-without-a-document-okf-undocumented).

### Which documents count

A document covers a file when its `code_paths` match the file and all of these hold:

1. Its `status` is not `deprecated` and not `draft`.
2. It has a `type`, which is not `ADR`, `Plan` or `Risk Register`, and it is not named like an ADR
   (`adr/ADR-NNN-<slug>.md`). These record a decision, an intention or a risk, not how the code works. Every other type
   counts, the ones from `extra_types` included.
3. `title` and `description` are strings with text. A number, `[]` or no value is not a title.
4. Its body has text: a letter or a digit outside headings that start with `#` (in lists and quotes too) and outside
   HTML comments. What stands in a fenced code block is text, its fence lines are not. A comment that is never closed
   runs to the end of the body, also when its `<!--` stands in a code span.

A document that matches but fails a condition is named in the finding with the first condition it fails:
``; `docs/pay.md` matches but does not count: status is draft``. A document whose frontmatter is invalid is not named;
`okf check` reports it.

### What to do with a finding

- **A new file** needs a document: add it to the `code_paths` of the document that describes it, or write one. A trailer
  does not help. A file is new when the merge-base does not have it at that path. So these are new too:
  - a file that was renamed or moved, and each file that a split creates;
  - a file that a revert restores, when it was deleted before the merge-base.

  A glob for the whole directory in one guide, such as `src/main/java/com/example/billing/**`, covers all of these at
  once, and later files as well.
- **A changed file** that was there before needs a document or a trailer. Write the document when the change is a good
  moment for it. For a small change, acknowledge it:

  ```text
  Fix a typo in the export header

  Docs-Impact: undocumented — text only, the export has no guide yet
  ```

  The trailer covers what its commit could see, by the same rule as for documents
  ([Which changes a trailer covers](#which-changes-a-trailer-covers)). When a file changed again after it, the finding
  names the commit of the trailer, `acknowledged by commit <sha7> only for the changes it could see`; add a new trailer
  in a later commit.

`undocumented` and `none` do not replace each other: `none` is about documents that may be out of date, `undocumented`
about files without one.

Two cases to know:

- A new file that the `code_paths` of a document already match, for example through a directory glob, is covered at once
  when the document counts ([Which documents count](#which-documents-count)). Only the rule for documents applies then:
  update the document, or acknowledge it with a trailer. When only documents that do not count match the file, such as
  an ADR, the file still needs a document that counts. The two rules are independent: a matching document that does not
  count gets a finding of its own only when it takes part ([`Docs-Impact` trailers](#docs-impact-trailers)) and its
  updates and trailers do not cover every change ([Which changes a trailer covers](#which-changes-a-trailer-covers)).
  An ADR added in the same commit as the file counts as updated, and a deprecated document takes no part.
- A document with `status: draft` does not count. Remove `status: draft` once the text describes the code as it is.

## ADRs

The rules for ADRs (file name, required keys, `adr_status` and `status`, `amended` and its markers, `superseded_by`,
the generated index) are in [reference.md](reference.md#bundle-rules). The steps:

**A first ADR.**

1. Create the directory `<docs_root>/adr/` and in it the file `ADR-NNN-<slug>.md`, with a three-digit number.
2. Give it `type: ADR`, `title`, `description`, `tags`, `adr_status` with the matching `status`, and `adr_date`;
   under `--code-paths-required`, an Accepted or Resolved ADR also needs `code_paths` (globs, or `[]` with the reason
   in the body).
3. Run the index command (`index_command` in `okf.yaml`). Once `<docs_root>/adr/` exists, `okf check` requires the
   generated `<docs_root>/adr/index.md` and fails while it is missing or out of date.
4. Commit the ADR and the index together.

```yaml
---
type: ADR
title: "Invoices are numbered per year"
description: "Why invoice numbers restart every year. Read it before changing invoice numbering."
tags: [billing, invoices]
adr_status: Accepted
status: stable
adr_date: 2026-03-02
code_paths: ["src/main/java/com/example/billing/numbering/**"]
---
```

**Amending an ADR.** Where a later change alters the ADR, add a marker in the body, usually `**Update YYYY-MM-DD:**`,
and the same date to `amended` (strictly ascending, each date after `adr_date`). Run the index command, since the ADR
index shows the latest `amended` date, and commit the index with the ADR. A change made on the day of `adr_date` is
part of the original decision and needs neither.

**Superseding an ADR.** Write the new ADR. In the old one, set `adr_status: Superseded`, `status: deprecated` and
`superseded_by: ./ADR-NNN-<slug>.md`, the new file relative to the old one; `/adr/ADR-NNN-<slug>.md`, from the bundle
root, is accepted too, but not in a 0.2 bundle ([reference.md](reference.md#superseded_by)). Run the index command,
which lists the old ADR under `Superseded / Deprecated` with a link to the new one, and commit both ADRs and the index.
From then on `okf impact` does not ask for an update of the old ADR, since its `status` is `deprecated`. With
`docs_required_for`, a finding about a file without a document can still name it as one that matches but does not count.
