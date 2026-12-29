package com.sharpbitstudio.okf.cli

import com.sharpbitstudio.okf.DocsRequired
import com.sharpbitstudio.okf.DocsRequiredResult
import com.sharpbitstudio.okf.FederatedRepo
import com.sharpbitstudio.okf.ImpactFinding
import com.sharpbitstudio.okf.ImpactState
import com.sharpbitstudio.okf.OkfBundle
import com.sharpbitstudio.okf.OkfChecker
import com.sharpbitstudio.okf.OkfConfig
import com.sharpbitstudio.okf.OkfConfigException
import com.sharpbitstudio.okf.OkfCoverage
import com.sharpbitstudio.okf.OkfException
import com.sharpbitstudio.okf.OkfFrontmatter
import com.sharpbitstudio.okf.OkfGit
import com.sharpbitstudio.okf.OkfGithubActions
import com.sharpbitstudio.okf.OkfImpact
import com.sharpbitstudio.okf.OkfIndexRenderer
import com.sharpbitstudio.okf.OkfRefChecker
import com.sharpbitstudio.okf.OkfRefChecker.Companion.printable
import com.sharpbitstudio.okf.OkfVersion
import com.sharpbitstudio.okf.OkfXcheck
import com.sharpbitstudio.okf.RefDoc
import com.sharpbitstudio.okf.RepoIndex
import com.sharpbitstudio.okf.XcheckSetupException
import java.io.File
import java.io.IOException
import java.io.PrintStream
import java.time.Instant
import java.util.Properties

/**
 * The `okf` command line: `index` regenerates the bundle's sub-indexes, `check` validates the bundle
 * ([OkfChecker] + [OkfRefChecker]), `impact` reports docs made stale by code changes ([OkfImpact]),
 * `undocumented` lists the code without a document and `docs` the documents of a file ([OkfCoverage]),
 * `xcheck` checks the hub and its satellites together ([OkfXcheck]), `init` writes `okf.yaml` and the bundle root for a
 * new bundle ([OkfInit]), `wrapper` writes or refreshes the launcher `okfw` ([OkfWrapper]).
 * Console lines and GitHub Actions annotations are part of the output contract: info lines
 * and annotations on [out], warnings and failures on [err]; the summary of `undocumented` goes to [err] too, so that
 * [out] holds only the list. Exit codes: [EXIT_OK], [EXIT_FINDINGS]
 * (findings that fail under the given strictness, or an operation that cannot complete — broken
 * frontmatter for the index, git not runnable), [EXIT_USAGE] (bad command line or `okf.yaml`).
 */
class OkfCli(
    private val out: PrintStream,
    private val err: PrintStream,
    /** Whether workflow-command annotations are printed ([OkfGithubActions.enabled] in production). */
    private val githubActions: Boolean = OkfGithubActions.enabled(),
    private val now: () -> Instant = Instant::now,
    /**
     * Where this code was loaded from: the `all` jar, the thin jar or a classes directory (`null` when unknown). `wrapper`
     * and `init` write a pin only for the `all` jar of a release build ([SelfJar.isReleaseAllJar]).
     */
    private val selfJar: File? = SelfJar.codeSource(),
    /** The version this code reports (`okf version`, the pin `wrapper` and `init` write). */
    private val toolVersion: String = version(),
) {
    /** Runs one command line; returns the process exit code. */
    fun run(args: List<String>, cwd: File = File("").absoluteFile): Int {
        if (args.isEmpty()) {
            err.println(USAGE)
            return EXIT_USAGE
        }
        // `--help` / `-h` anywhere (`okf check --help`), `help` as the command.
        if (args.first() == "help" || args.any { it in HELP_FLAGS }) {
            out.println(USAGE)
            return EXIT_OK
        }
        val parsed = try {
            CliArgs.parse(args, cwd)
        } catch (e: UsageException) {
            err.println("okf: ${e.message}")
            err.println(USAGE)
            return EXIT_USAGE
        }
        if (parsed.command == Command.VERSION) {
            out.println("okf-cli $toolVersion")
            return EXIT_OK
        }
        return try {
            requireWorkTreeRoot(parsed.repo)
            // `init` writes okf.yaml and the bundle, and `wrapper` the launcher, so neither loads nor requires them.
            if (parsed.command == Command.INIT) return OkfInit(out, err, SelfJar(selfJar, toolVersion)).run(parsed)
            if (parsed.command == Command.WRAPPER) return OkfWrapper(out, err, SelfJar(selfJar, toolVersion)).run(parsed)
            val config = OkfConfig.load(parsed.repo)
            val bundle = config.bundleDir(parsed.repo)
            if (!bundle.isDirectory) throw OkfConfigException("docs_root '${config.docsRoot}' is not a directory in ${parsed.repo.path}")
            when (parsed.command) {
                Command.INDEX -> index(bundle, config)
                Command.CHECK -> check(parsed, bundle, config)
                Command.IMPACT -> impact(parsed, bundle, config)
                Command.UNDOCUMENTED -> undocumented(parsed, bundle, config)
                Command.DOCS -> docs(parsed, bundle, config)
                Command.XCHECK -> xcheck(parsed, config)
                Command.VERSION, Command.INIT, Command.WRAPPER -> error("handled above")
            }
        } catch (e: OkfConfigException) {
            err.println("okf ${parsed.command.cliName}: ${e.message}")
            EXIT_USAGE
        } catch (e: Failure) {
            err.println(e.message)
            EXIT_FINDINGS
        } catch (e: OkfException) {
            err.println("okf ${parsed.command.cliName}: ${e.message}")
            EXIT_FINDINGS
        }
    }

    /**
     * `--repo` must be the git work-tree root: repo-relative paths (`git ls-files`, `code_paths`, refs) are
     * computed against it. Compared as canonical files, so drive-letter case, `/` vs `\` and Windows short
     * names do not matter.
     */
    private fun requireWorkTreeRoot(repo: File) {
        if (!repo.isDirectory) throw OkfConfigException("${CliArgs.REPO} '${repo.path}' is not a directory")
        val root = OkfGit.workTreeRoot(repo)
            ?: throw OkfConfigException("${CliArgs.REPO} must be the git work-tree root (${repo.path} is not inside a git work tree)")
        if (root.canonicalFile != repo.canonicalFile) {
            throw OkfConfigException("${CliArgs.REPO} must be the git work-tree root (${repo.path} is inside ${root.path})")
        }
    }

    /** Fails the command with [message] on [err]. */
    private class Failure(message: String) : RuntimeException(message)

    /**
     * Regenerates the sub-index of each existing sub-directory (`adr/`, `features/`); a missing one is skipped.
     * In the hub (`satellites`), also the "Repos" section of the bundle-root index.md.
     */
    private fun index(bundle: File, config: OkfConfig): Int {
        val version = OkfBundle.version(bundle)
        OkfBundle.requireNoLinkedIndex(bundle, version)
        val renderers = listOf<Pair<String, (File, String) -> String>>(
            OkfIndexRenderer.ADR_DIR to { dir, command ->
                OkfIndexRenderer.renderAdrIndex(dir, command, config.indexLanguage, config.adrReadmeLink, version)
            },
            OkfIndexRenderer.FEATURES_DIR to { dir, command -> OkfIndexRenderer.renderFeaturesIndex(dir, command, config.indexLanguage, version) },
        )
        // Render all before writing any, so broken frontmatter leaves the indexes untouched.
        val rendered = renderers.filter { (name, _) -> OkfBundle.hasDirectory(bundle, name, version) }
            .map { (name, render) -> bundle.resolve(name) to render }
            .map { (dir, render) -> dir.resolve("index.md") to render(dir, config.indexCommand) }
        val rootIndex = bundle.resolve("index.md")
        val repos = if (config.satellites.isEmpty()) {
            null
        } else {
            if (!rootIndex.isFile) throw OkfException(OkfChecker.MISSING_ROOT_INDEX)
            val text = OkfFrontmatter.normalize(rootIndex.readText(Charsets.UTF_8))
            OkfIndexRenderer.replaceReposBlock(text, OkfIndexRenderer.renderReposBlock(config.satellites, config.indexCommand), version)
        }
        rendered.forEach { (file, text) -> OkfIndexRenderer.write(file, text) }
        repos?.let { OkfIndexRenderer.write(rootIndex, it, keepBom = true) }
        return EXIT_OK
    }

    private fun check(args: CliArgs, bundle: File, config: OkfConfig): Int {
        val repo = args.repo
        val version = OkfBundle.version(bundle)
        val index = RepoIndex.fromDisk(repo, OkfGit.listFiles(repo), config.sourceRoots)
        val refs = OkfRefChecker(index, bundle.relativeTo(repo).invariantSeparatorsPath, config.externalRepos, config.refExtensions, version) {
            OkfGit.ignored(repo, it)
        }
        val result = OkfChecker.check(
            bundle,
            config,
            args.strict,
            now = now(),
            refs = refs,
            refsStrict = args.refsStrict,
            codePathsRequired = args.codePathsRequired,
            version = version,
        )
        result.warnings.forEach { err.println("OKF WARNING: $it") }
        // Workflow commands on stdout become PR annotations on the offending doc line.
        if (githubActions) {
            val level = if (args.refsStrict) "error" else "warning"
            result.refFindings.forEach {
                val file = "${refs.bundlePath}/${it.doc}".removePrefix("/")
                out.println(OkfGithubActions.annotation(level, "OKF ref", it.message, file, it.line))
            }
        }
        if (!args.strict && result.unmigrated.isNotEmpty()) {
            out.println(
                "OKF INFO: ${result.unmigrated.size} files not yet migrated (no frontmatter); ${CliArgs.STRICT} makes them failures.",
            )
        }
        if (!args.codePathsRequired && result.codePathsMissing.isNotEmpty()) {
            val kinds = result.codePathsMissingByKind.keys
            // ADRs and Feature Records are named together whichever is missing, so without a Satellite Note
            // the line is the same whichever of the two is missing.
            val named = listOfNotNull(
                "${OkfChecker.CODE_PATHS_ADRS} / ${OkfChecker.CODE_PATHS_FEATURE_RECORDS}"
                    .takeIf { kinds.any { it != OkfChecker.CODE_PATHS_SATELLITE_NOTES } },
                OkfChecker.CODE_PATHS_SATELLITE_NOTES.takeIf { it in kinds },
            ).joinToString(" / ")
            out.println(
                "OKF INFO: ${result.codePathsMissing.size} $named have no `code_paths`; ${CliArgs.CODE_PATHS_REQUIRED} makes them failures.",
            )
        }
        if (result.undocumented.isNotEmpty()) {
            out.println(
                "OKF INFO: ${result.undocumented.size} of ${result.docsRequiredCount} files under docs_required_for " +
                    "have no document; okf impact asks for one when such a file changes.",
            )
        }
        if (result.problems.isNotEmpty()) {
            throw Failure("okf check found ${result.problems.size} problem(s):\n" + result.problems.joinToString("\n") { "  - $it" })
        }
        val refSummary = when {
            result.refFindings.isEmpty() -> ", ${result.refsChecked} code references resolved"
            else ->
                ", ${result.refsChecked} code references checked " +
                    "(${result.refFindings.size} warnings; ${CliArgs.REFS_STRICT} fails on them)"
        }
        out.println("okf check OK: ${result.validated} documents with frontmatter validated$refSummary.")
        return EXIT_OK
    }

    /**
     * Lists the documents whose `code_paths` match code changed since the merge-base with `--base` (absent:
     * `origin/<base_ref>`, fallback `<base_ref>`, [OkfConfig.baseRef]), and whether each was updated or
     * acknowledged by a `Docs-Impact:` trailer ([OkfImpact] has the coverage rules). Changed =
     * `git diff <merge-base>` (work tree, so uncommitted edits count locally) plus untracked files; trailers
     * come from the commits in `<merge-base>..HEAD`.
     */
    private fun impact(args: CliArgs, bundle: File, config: OkfConfig): Int {
        val repo = args.repo
        val bundlePath = bundlePath(repo, bundle)
        val strict = args.impactStrict

        val requested = args.base
        if (requested != null && (requested.isBlank() || ZERO_SHA.matches(requested.trim()))) {
            out.println("okf impact skipped: no base to compare against (${CliArgs.BASE}='$requested').")
            return EXIT_OK
        }
        val candidates = if (requested == null) listOf("origin/${config.baseRef}", config.baseRef) else listOf(requested.trim())
        val baseRef = candidates.firstOrNull { OkfGit.resolveCommit(repo, it) != null }
            ?: return impactUnavailable(strict, "base ${candidates.joinToString(" / ") { "'$it'" }} not found — fetch it or pass ${CliArgs.BASE}=<ref>")
        val mergeBase = OkfGit.mergeBase(repo, baseRef)
            ?: return impactUnavailable(strict, "no merge-base between '$baseRef' and HEAD (shallow clone? CI needs fetch-depth: 0)")

        val version = OkfBundle.version(bundle)
        val docs = documents(bundle, version)
        val changes = OkfGit.changes(repo, mergeBase)
        val changed = changes.all
        val commits = OkfGit.commits(repo, "$mergeBase..HEAD")
        // A trailer or doc update at commit K covers what K could see (every toucher of a file K or an
        // ancestor of K); the work tree and untracked files are not covered (except by a doc update there).
        val uncommitted = OkfGit.changedFiles(repo, "HEAD")
        val touchers = mutableMapOf<String, List<String>>()
        val ancestry = mutableMapOf<Pair<String, String>, Boolean>()
        val result = OkfImpact.evaluate(
            docs,
            bundlePath,
            changed,
            commits,
            uncommitted,
            touchers = { path -> touchers.getOrPut(path) { OkfGit.commitsTouching(repo, "$mergeBase..HEAD", path) } },
            isAncestorOrSelf = { a, b -> a == b || ancestry.getOrPut(a to b) { OkfGit.isAncestor(repo, a, b) } },
            version = version,
            docsRequired = docsRequired(repo, config, bundlePath, docs, version, changes),
        )

        val against = "merge-base ${mergeBase.take(7)} with ${if (FULL_SHA.matches(baseRef)) baseRef.take(7) else baseRef}"
        result.entries.forEach { if (it.state == ImpactState.NOT_UPDATED) err.println(it.line()) else out.println(it.line()) }
        val required = result.docsRequired
        required?.acknowledged?.forEach { out.println(it.line()) }
        reportImpact(strict, result.findings)
        out.println(
            when {
                changed.isEmpty() && commits.isEmpty() -> "okf impact: nothing changed since $against."
                result.documents == 0 && required == null ->
                    "okf impact: 0 documents with code_paths — nothing to match (${result.changedCode.size} changed files outside $bundlePath/ since $against)."
                else -> {
                    val counts = ImpactState.entries.joinToString(", ") { state -> "${result.entries.count { it.state == state }} ${state.label}" }
                    "okf impact: ${result.changedCode.size} changed files outside $bundlePath/ since $against; " +
                        "${result.documents} documents with code_paths, ${result.entries.size} impacted ($counts)" +
                        required?.let { docsRequiredCounts(it) }.orEmpty() +
                        if (result.deprecatedSkipped > 0) "; ${result.deprecatedSkipped} deprecated skipped." else "."
                }
            },
        )
        return EXIT_OK
    }

    private fun documents(bundle: File, version: OkfVersion, read: (File) -> String = { it.readText(Charsets.UTF_8) }): List<RefDoc> =
        OkfBundle.markdownFiles(bundle, version)
            .filter { it.file.name !in OkfFrontmatter.RESERVED }
            .map { (path, file) -> RefDoc(path, read(file)) }

    private fun undocumented(args: CliArgs, bundle: File, config: OkfConfig): Int {
        if (config.docsRequiredFor.isEmpty()) throw OkfConfigException("okf.yaml has no docs_required_for")
        val coverage = coverage(args.repo, bundle, config)
        val files = files(args.repo)
        val required = files.filter(coverage::requiresDocument)
        val undocumented = required.filterNot(coverage::isCovered)
        undocumented.forEach { listLine(printable(it)) }
        val problems = coverage.unmatchedProblems(files)
        if (problems.isNotEmpty()) {
            throw Failure("okf undocumented found ${problems.size} problem(s):\n" + problems.joinToString("\n") { "  - $it" })
        }
        err.println("okf undocumented: ${undocumented.size} of ${required.size} files under docs_required_for have no document.")
        return EXIT_OK
    }

    private fun docs(args: CliArgs, bundle: File, config: OkfConfig): Int {
        val repo = args.repo
        val repoPaths = RepoPaths(repo)
        val paths = args.paths.map(repoPaths::relative)
        val coverage = coverage(repo, bundle, config)
        val files = files(repo)
        val bundlePath = bundlePath(repo, bundle)
        fun inBundle(path: String) = path == bundlePath || path.startsWith("$bundlePath/")

        val entries = sortedMapOf<String, List<String>>()
        paths.forEach { path ->
            when {
                inBundle(path) -> entries[path] = listOf("in the docs bundle")
                path in files -> entries[path] = documentLines(coverage, path)
                else -> {
                    val below = files.filter { (path.isEmpty() || it.startsWith("$path/")) && !inBundle(it) }
                    below.forEach { entries[it] = documentLines(coverage, it) }
                    if (below.isEmpty()) {
                        when (repoPaths.kind(path)) {
                            RepoPaths.Kind.DIRECTORY -> entries[path.ifEmpty { "." }] = listOf("no files")
                            RepoPaths.Kind.MISSING -> entries[path] = documentLines(coverage, path)
                            RepoPaths.Kind.OTHER -> entries[path] = documentLines(coverage, path, inScope = false)
                        }
                    }
                }
            }
        }
        entries.forEach { (path, lines) ->
            listLine(printable(path))
            lines.forEach { listLine("  $it") }
        }
        return EXIT_OK
    }

    private fun documentLines(
        coverage: OkfCoverage,
        file: String,
        inScope: Boolean = coverage.requiresDocument(file),
    ): List<String> {
        val documents = coverage.documentsFor(file)
        val closing = when {
            documents.any { it.reason == null } -> null
            inScope -> "no document counts; docs_required_for asks for one"
            documents.isEmpty() -> "no document"
            else -> null
        }
        return documents.map { (doc, reason) ->
            printable(doc) + reason?.let { " (does not count for docs_required_for: $it)" }.orEmpty()
        } + listOfNotNull(closing)
    }

    private fun coverage(repo: File, bundle: File, config: OkfConfig): OkfCoverage {
        val version = OkfBundle.version(bundle)
        return OkfCoverage(
            config.docsRequiredFor,
            config.docsRequiredExcept,
            bundlePath(repo, bundle),
            documents(bundle, version) { readDocument(repo, it) },
            version,
        )
    }

    private fun readDocument(repo: File, file: File): String =
        try {
            file.readText(Charsets.UTF_8)
        } catch (e: IOException) {
            throw OkfException("cannot read ${printable(file.relativeTo(repo).invariantSeparatorsPath)}: ${printable(reason(e))}")
        }

    private fun files(repo: File): Set<String> = RepoIndex.fromDisk(repo, OkfGit.listFiles(repo)).files

    private fun bundlePath(repo: File, bundle: File) = bundle.relativeTo(repo).invariantSeparatorsPath

    // Not `println`: its CR LF on Windows would stay in the paths of a list piped into a POSIX tool.
    private fun listLine(line: String) = out.print(line + "\n")

    private fun docsRequired(
        repo: File,
        config: OkfConfig,
        bundlePath: String,
        docs: List<RefDoc>,
        version: OkfVersion,
        changes: OkfGit.Changes,
    ): DocsRequired? {
        if (config.docsRequiredFor.isEmpty()) return null
        fun files(paths: Set<String>) = paths.filter { repo.resolve(it).isFile }.toSet()
        return DocsRequired(
            OkfCoverage(config.docsRequiredFor, config.docsRequiredExcept, bundlePath, docs, version),
            files(changes.added),
            files(changes.inWorkTree),
        )
    }

    private fun docsRequiredCounts(result: DocsRequiredResult): String {
        val acknowledged = result.acknowledged.sumOf { it.files.size }
        return "; docs required for ${result.covered + acknowledged + result.undocumented.size} files " +
            "(${result.covered} covered, $acknowledged acknowledged, ${result.undocumented.size} WITHOUT A DOCUMENT)"
    }

    private fun reportImpact(strict: Boolean, findings: List<ImpactFinding>) {
        if (findings.isEmpty()) return
        val level = if (strict) "error" else "warning"
        if (githubActions) {
            findings.forEach {
                val file = it.doc ?: it.file
                out.println(OkfGithubActions.annotation(level, IMPACT_TITLE, it.message, file, file?.let { 1 }))
            }
        }
        if (strict) {
            throw Failure("okf impact found ${findings.size} problem(s):\n" + findings.joinToString("\n") { "  - $it" })
        }
        // Under GitHub Actions the annotations carry the doc findings; locally the hint (trailer / update) must be in the log.
        findings.filter { it.doc == null || !githubActions }.forEach { err.println("OKF IMPACT WARNING: $it") }
        err.println("OKF IMPACT: ${findings.size} finding(s); ${CliArgs.IMPACT_STRICT} fails on them.")
    }

    /**
     * Checks the federation — this hub and every satellite under `--workspace` ([OkfXcheck]). Warnings go to [err] one
     * per line, failures as one block, the summary line to [out]. `--report` gets the Markdown report when there is
     * anything to report (setup problems included) and is deleted after a clean run, so a CI step can test for it.
     */
    private fun xcheck(args: CliArgs, config: OkfConfig): Int {
        if (config.satellites.isEmpty()) throw OkfConfigException("xcheck runs in the hub; okf.yaml has no satellites")
        val workspace = checkNotNull(args.workspace) { "parse requires ${CliArgs.WORKSPACE} for xcheck" }
        if (!workspace.isDirectory) throw OkfConfigException("${CliArgs.WORKSPACE} '${workspace.path}' is not a directory")
        val satellites = try {
            OkfXcheck.loadSatellites(workspace, config)
        } catch (e: XcheckSetupException) {
            // A report that cannot be written is reported, but the setup error decides the exit code.
            args.report?.let { report ->
                try {
                    writeReport(report, OkfXcheck.report(config.repo, e.findings, emptyList(), "okf xcheck: setup failed — no check ran."))
                } catch (reportError: OkfException) {
                    err.println("okf ${Command.XCHECK.cliName}: ${reportError.message}")
                }
            }
            throw OkfConfigException(e.message.orEmpty())
        }
        val result = OkfXcheck.check(FederatedRepo(args.repo, config), satellites)
        result.warnings.forEach { err.println("OKF XCHECK WARNING: $it") }
        if (result.problems.isNotEmpty()) {
            err.println("okf xcheck found ${result.problems.size} problem(s):\n" + result.problems.joinToString("\n") { "  - $it" })
        }
        out.println(result.summary())
        args.report?.let { report ->
            if (result.problems.isEmpty() && result.warnings.isEmpty()) {
                deleteReport(report)
            } else {
                writeReport(report, OkfXcheck.report(config.repo, result.problems, result.warnings, result.summary()))
            }
        }
        return if (result.problems.isEmpty()) EXIT_OK else EXIT_FINDINGS
    }

    /** Writes the `xcheck` report; a failure is an [OkfException] (`cannot write report …`), not a stack trace. */
    private fun writeReport(file: File, text: String) {
        try {
            if (file.isDirectory) throw IOException("it is a directory")
            file.absoluteFile.parentFile?.mkdirs()
            file.writeText(text, Charsets.UTF_8)
        } catch (e: IOException) {
            throw OkfException("cannot write report ${file.path}: ${e.message}")
        }
    }

    /** Removes a report left by an earlier run, so a clean run leaves no file at that path. */
    private fun deleteReport(file: File) {
        when {
            file.isDirectory -> throw OkfException("cannot delete report ${file.path}: it is a directory")
            file.exists() && !file.delete() -> throw OkfException("cannot delete report ${file.path}")
        }
    }

    /** The impact check cannot run (no base / merge-base): a failure under `--impact-strict`, else a skipped-check warning. */
    private fun impactUnavailable(strict: Boolean, message: String): Int {
        if (strict) throw Failure("okf impact: $message")
        err.println("OKF IMPACT WARNING: $message — impact check skipped.")
        if (githubActions) out.println(OkfGithubActions.annotation("warning", IMPACT_TITLE, message))
        return EXIT_OK
    }

    companion object {
        const val EXIT_OK = 0
        const val EXIT_FINDINGS = 1
        const val EXIT_USAGE = 2

        private const val IMPACT_TITLE = "OKF docs impact"
        private val HELP_FLAGS = setOf("--help", "-h")
        private val ZERO_SHA = Regex("0+")
        private val FULL_SHA = Regex("[0-9a-f]{40}", RegexOption.IGNORE_CASE)

        val USAGE =
            """
            |Usage: okf <command> [options]
            |
            |Commands:
            |  index     regenerate <docs_root>/adr/index.md and <docs_root>/features/index.md from frontmatter
            |            (each only when its directory exists; an unchanged index is not rewritten); in the hub
            |            also the Repos section of <docs_root>/index.md from okf.yaml satellites
            |  check     validate frontmatter, generated indexes and code references in doc bodies
            |  impact    report docs whose code_paths match changed code but were neither updated nor acknowledged;
            |            with docs_required_for in okf.yaml, also changed code that no document covers
            |  undocumented
            |            list the files under docs_required_for in okf.yaml that no document covers
            |  docs      list the documents whose code_paths match each file, or each file under a directory
            |  xcheck    check the hub and its satellites together (run in the hub): cross-repo code references,
            |            hub:/repos: links, drift of hub records, satellite index URLs
            |  version   print the tool version
            |  init      write okf.yaml and the bundle-root index.md for a new bundle, and the launcher okfw with
            |            its pin (as wrapper does); never overwrites
            |  wrapper   write or refresh the launcher okfw / okfw.cmd, and the pin okf-wrapper.properties when
            |            absent (from a release jar)
            |
            |Options (boolean flags: bare = true, or =true|false):
            |  <path>...                   files or directories, from the repo root or absolute          [docs, required]
            |  --repo=<dir>                git work-tree root holding okf.yaml (init writes it there)    [all but version]
            |                              (default: working directory)
            |  --strict                    files without frontmatter are failures                        [check]
            |  --refs-strict               broken code references are failures                           [check]
            |  --code-paths-required       Accepted/Resolved ADRs, Feature Records and Satellite Notes    [check]
            |                              need code_paths
            |  --base=<ref>                compare against merge-base with <ref> (default
            |                              origin/<base_ref>, fallback <base_ref>; base_ref in okf.yaml
            |                              defaults to main; empty or all-zero SHA = skip)                [impact]
            |  --impact-strict             impact findings are failures                                   [impact]
            |  --workspace=<dir>           directory holding every satellite checkout as <dir>/<repo>    [xcheck, required]
            |  --report=<file>             Markdown report, written when there are findings and deleted  [xcheck]
            |                              after a clean run
            |  --name=<repo>               repository name (default: the name of the --repo directory)   [init]
            |  --docs-root=<dir>           repo-relative directory of the bundle (default: docs)         [init]
            |  --index-command=<command>   the one-line command that regenerates the indexes             [init]
            |                              (default: ./okfw index; required with --launcher=false)
            |  --adopt                     use a docs root that already holds documents as the bundle    [init]
            |                              (no existing file is changed)
            |  --launcher                  also write the launcher okfw / okfw.cmd, its pin and          [init]
            |                              .gitattributes (default: true)
            |
            |Exit codes: 0 OK, 1 findings (or the command could not complete), 2 usage or okf.yaml error
            |(xcheck: 0 also with drift warnings only; 2 also for a missing or misconfigured satellite checkout).
            """.trimMargin()

        /** The version the jar was built with (`com/sharpbitstudio/okf/version.properties`, expanded at build time). */
        fun version(): String {
            val properties = Properties()
            OkfCli::class.java.getResourceAsStream("/com/sharpbitstudio/okf/version.properties")?.use(properties::load)
            return properties.getProperty("version")?.takeUnless { it.startsWith("$") } ?: "unknown"
        }
    }
}
