---
okf_version: "0.3"
title: okf-cli
description: The documentation of okf-cli, the command-line tool that keeps an OKF docs bundle consistent with the code. Read it to use the CLI, write documents that pass its checks, or build and release the tool.
---
# okf-cli — docs

This directory is an [Open Knowledge Format (OKF) v0.3](https://github.com/open-knowledge-format/open-knowledge-format/blob/527e81aff55992be21507e97004286789126f88c/SPEC.md) bundle: the documentation of okf-cli. It is checked by the code this repo builds: `./gradlew okfIndex okfCheck okfImpact` runs `com.sharpbitstudio.okf.cli.Main` from this build's own output, not a released jar. Settings live in the root [`okf.yaml`](../okf.yaml); the landing page is the root [`README.md`](../README.md).

## Documents

| File | What's inside |
|---|---|
| [reference.md](reference.md) | The `okf` CLI (commands, options, exit codes, `init` and `wrapper`), the `okf.yaml` schema, the rule for code that needs a document (`docs_required_for`), how to list the code without a document and the documents of a file (`undocumented`, `docs`), the bundle rules for multi-repo setups (`Satellite Note`, `repos:`, optional sub-indexes, the hub's "Repos" section, line endings), the differences between OKF 0.2 and 0.3 bundles, the hub's cross-repo check (`xcheck`), how to run the tool, and the compatibility contract |
| [authoring.md](authoring.md) | How to write documents the checks accept: frontmatter, `code_paths` and its glob syntax, code references in document bodies and how to opt a line out, `Docs-Impact:` commit trailers (grammar, document IDs, which commits a trailer covers), code that needs a document (`docs_required_for`), and the steps for a first document and for ADRs |
| [launcher.md](launcher.md) | The `okfw` launcher and the pin file: what `./okfw` does (download, SHA-256 check, Java), the pin grammar, `okfw --update` and `okfw --verify` (build-provenance policy, minimum `gh`, version tie), command line, environment, exit codes and messages, cache and offline use, requirements, Windows, and the first bootstrap |
| [github-actions.md](github-actions.md) | The okf-cli GitHub Action: usage, inputs and output, the impact base and strictness per event, the full-history rule, requirements and permissions, the action's commit and the pin, fork pull requests, the optional provenance check, exit codes and messages; the xcheck action, which clones a hub's satellites and runs the cross-repo check |
| [build-release.md](build-release.md) | Build and test (bytecode 17, the three jars and the licence files inside them), CI, the release flow (assets, checksum, build-provenance attestation), how this repo checks its own docs, dependency updates, and the third-party licences |
