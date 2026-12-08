// SPDX-License-Identifier: GPL-3.0-or-later

// The notices that go with every copy of the app: each library built into
// it, the licence it comes under, and that licence's own words.
//
//   ./gradlew :app:thirdPartyNotices        writes them again
//   ./gradlew :app:checkThirdPartyNotices   fails when the libraries have
//                                           changed since they were written
//
// Every build runs the check, so the file in the APK can't fall behind
// bridge/Cargo.lock or the Gradle dependencies without the build saying so.
//
// The Rust crates are the bridge's normal dependencies for the Android
// targets, as `cargo metadata` resolves them, each with the licence files
// its own package carries. The Android libraries are the app's release
// runtime classpath, each with the licence its POM names and any notice
// its own archive carries. Nothing here is typed by hand.

import groovy.json.JsonSlurper
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedArtifactResult
import org.gradle.api.artifacts.type.ArtifactTypeDefinition
import org.gradle.maven.MavenModule
import org.gradle.maven.MavenPomArtifact
import org.w3c.dom.Element

val licences = layout.projectDirectory.dir("src/main/assets/licenses")
val notices = licences.file("THIRD-PARTY.txt").asFile
val apacheText = licences.file("Apache-2.0.txt").asFile
val bridge = rootProject.layout.projectDirectory.dir("bridge").asFile

/** The Rust targets the bridge is built for: cargo-ndk's arm64-v8a and x86_64. */
val rustTargets = listOf("aarch64-linux-android", "x86_64-linux-android")

val lockLine = "    Cargo.lock "
val classpathLine = "    classpath  "
val rule = "=".repeat(72)

fun sha256(text: String): String =
    MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

/** A text as it is compared and written: Unix line ends, no trailing blanks, no blank ends. */
fun tidy(text: String): String =
    text.replace("\r\n", "\n").replace('\r', '\n').removePrefix("﻿")
        .lines().joinToString("\n") { it.trimEnd() }.trim('\n')

fun lockPrint(): String = sha256(tidy(File(bridge, "Cargo.lock").readText()))

fun modules(): List<ModuleComponentIdentifier> =
    configurations.getByName("releaseRuntimeClasspath").incoming.resolutionResult.allComponents
        .mapNotNull { it.id as? ModuleComponentIdentifier }
        .distinctBy { it.displayName }
        .sortedBy { it.displayName }

fun classpathPrint(): String = sha256(modules().joinToString("\n") { it.displayName })

// ---------------------------------------------------------------- Rust

class Crate(
    val name: String,
    val version: String,
    val licence: String,
    val repository: String,
    val authors: List<String>,
    val dir: File,
    val ours: Boolean,
    /** Only a macro crate, or used only by one: it builds the library and is not in it. */
    var buildOnly: Boolean = true,
) {
    val label get() = "$name $version"
}

@Suppress("UNCHECKED_CAST")
fun crates(): List<Crate> {
    val cargo = (extra["cargo"] as String)
    val found = sortedMapOf<String, Crate>()
    for (target in rustTargets) {
        val run = ProcessBuilder(cargo, "metadata", "--format-version", "1", "--locked", "--filter-platform", target)
            .directory(bridge)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        val out = run.inputStream.readBytes().toString(Charsets.UTF_8)
        check(run.waitFor() == 0) { "`cargo metadata` failed for $target: is Rust installed, and has the bridge been built once?" }
        val meta = JsonSlurper().parseText(out) as Map<String, Any?>
        val packages = (meta["packages"] as List<Map<String, Any?>>).associateBy { it["id"] as String }
        val nodes = ((meta["resolve"] as Map<String, Any?>)["nodes"] as List<Map<String, Any?>>).associateBy { it["id"] as String }
        val root = packages.values.single { it["name"] == "tgbridge" }["id"] as String
        fun macros(id: String) = (packages.getValue(id)["targets"] as List<Map<String, Any?>>)
            .any { (it["kind"] as List<String>).contains("proc-macro") }
        // The normal dependencies from the bridge down: once through
        // everything, and once stopping at each macro crate, which is run
        // by the compiler and not linked.
        fun walk(throughMacros: Boolean): Set<String> {
            val seen = linkedSetOf<String>()
            val todo = ArrayDeque(listOf(root))
            while (todo.isNotEmpty()) {
                val id = todo.removeLast()
                if (!seen.add(id)) continue
                if (!throughMacros && macros(id)) continue
                for (dep in nodes.getValue(id)["deps"] as List<Map<String, Any?>>) {
                    val normal = (dep["dep_kinds"] as List<Map<String, Any?>>).any { it["kind"] == null }
                    if (normal) todo.add(dep["pkg"] as String)
                }
            }
            return seen
        }
        val linked = walk(throughMacros = false).filterNot(::macros).toSet()
        for (id in walk(throughMacros = true)) {
            val p = packages.getValue(id)
            val name = p["name"] as String
            if (name == "tgbridge") continue
            val version = p["version"] as String
            val crate = found.getOrPut("$name $version") {
                Crate(
                    name = name,
                    version = version,
                    licence = (p["license"] as String?) ?: "",
                    repository = (p["repository"] as String?) ?: "",
                    authors = (p["authors"] as List<String>?) ?: emptyList(),
                    dir = File(p["manifest_path"] as String).parentFile,
                    ours = name == "timegrapher-core",
                )
            }
            if (id in linked) crate.buildOnly = false
        }
    }
    return found.values.toList()
}

val licenceFile = Regex("^(LICEN[SC]E|COPYING|NOTICE|UNLICENSE|COPYRIGHT)", RegexOption.IGNORE_CASE)

/** A crate's own licence files, by name: at the top of its package, or in a folder of them there. */
fun licenceFiles(crate: Crate): List<Pair<String, String>> =
    (crate.dir.listFiles() ?: emptyArray())
        .filter { licenceFile.containsMatchIn(it.name) }
        .flatMap { top ->
            if (top.isFile) listOf(top.name to top)
            else (top.listFiles() ?: emptyArray()).filter { it.isFile }.map { "${top.name}/${it.name}" to it }
        }
        .sortedBy { it.first }
        .map { (name, file) -> name to tidy(file.readText()) }
        .filter { it.second.isNotBlank() }

// ------------------------------------------------------------- Android

class PomLicence(val name: String, val url: String)

fun children(e: Element, tag: String): List<Element> {
    val out = mutableListOf<Element>()
    val kids = e.childNodes
    for (i in 0 until kids.length) {
        val k = kids.item(i)
        if (k is Element && k.tagName == tag) out.add(k)
    }
    return out
}

fun childText(e: Element, tag: String): String = children(e, tag).firstOrNull()?.textContent?.trim().orEmpty()

fun pomOf(coordinates: String): File =
    configurations.detachedConfiguration(dependencies.create("$coordinates@pom")).apply { isTransitive = false }.singleFile

/** The licences a POM names, or the ones its parent names for it. */
fun pomLicences(pom: File, depth: Int = 0): List<PomLicence> {
    val project = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(pom).documentElement
    val named = children(project, "licenses").flatMap { children(it, "license") }
        .map { PomLicence(childText(it, "name"), childText(it, "url")) }
        .filter { it.name.isNotBlank() }
    if (named.isNotEmpty() || depth > 4) return named
    val parent = children(project, "parent").firstOrNull() ?: return emptyList()
    val at = listOf("groupId", "artifactId", "version").joinToString(":") { childText(parent, it) }
    return pomLicences(pomOf(at), depth + 1)
}

// AndroidX keeps its own under META-INF/androidx/<group>/<name>/LICENSE.txt.
val noticeEntry = Regex("(^|/)(LICEN[SC]E|NOTICE|COPYING)([.-][^/]*)?$", RegexOption.IGNORE_CASE)

/** The licence and notice files inside a jar or an aar, and inside an aar's own classes.jar. */
fun carried(archive: ByteArray, inside: String = ""): List<Pair<String, String>> {
    val out = mutableListOf<Pair<String, String>>()
    ZipInputStream(archive.inputStream()).use { zip ->
        var entry: ZipEntry? = zip.nextEntry
        while (entry != null) {
            val name = entry.name
            if (!entry.isDirectory && noticeEntry.containsMatchIn(name)) {
                out.add((inside + name) to tidy(zip.readBytes().toString(Charsets.UTF_8)))
            } else if (!entry.isDirectory && name == "classes.jar") {
                out.addAll(carried(zip.readBytes(), "classes.jar!/"))
            }
            entry = zip.nextEntry
        }
    }
    return out.filter { it.second.isNotBlank() }
}

/** Each library's own archive, as it was published: the aar or the jar. */
fun archives(): Map<String, File> {
    val out = sortedMapOf<String, File>()
    for (type in listOf("aar", ArtifactTypeDefinition.JAR_TYPE)) {
        val view = configurations.getByName("releaseRuntimeClasspath").incoming.artifactView {
            attributes { attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, type) }
            isLenient = true
        }
        for (a in view.artifacts.artifacts) {
            val id = a.id.componentIdentifier as? ModuleComponentIdentifier ?: continue
            if (a.file.extension == type) out.putIfAbsent(id.displayName, a.file)
        }
    }
    return out
}

// ----------------------------------------------------------- the file

fun write(): String {
    val crates = crates()
    val modules = modules()
    val out = StringBuilder()
    fun line(s: String = "") { out.append(s).append('\n') }
    fun head(s: String) { line(); line(rule); line(s); line(rule); line() }

    line("Third-Party Software in Tablet Timegrapher")
    line()
    line("The libraries built into this app, the licence each comes under, and")
    line("each licence's own words. Tablet Timegrapher itself, and the core it is")
    line("built on, are under the GNU General Public License, version 3 or later,")
    line("which is given beside this file.")
    line()
    line("Written by `./gradlew :app:thirdPartyNotices` from bridge/Cargo.lock and")
    line("the app's release runtime classpath, whose SHA-256 sums were:")
    line(lockLine + lockPrint())
    line(classpathLine + classpathPrint())

    // The texts, each given once with everything that comes with it. Two
    // copies are one text when their words are the same: many differ only
    // in how far each line is set in.
    val texts = linkedMapOf<String, Pair<String, MutableList<String>>>()
    fun give(text: String, from: String) {
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
        texts.getOrPut(words) { text to mutableListOf() }.second.add(from)
    }

    head("Rust crates")
    val theirs = crates.filterNot { it.ours }
    line("The bridge's library, libtgbridge.so, is built from these crates.")
    // Counted over every crate listed, core among them, as it is in the library too (DECISIONS 137).
    line("${crates.count { !it.buildOnly }} are in it; ${crates.count { it.buildOnly }}, marked \"build only\", are macros the compiler runs and")
    line("what those use, and are in no copy of the app.")
    line()
    for (c in crates.filter { it.ours }) {
        line("${c.label}: ${c.licence}")
        line("    ${c.repository}")
        line("    Open Timegrapher's core, by Peter Hudson and its contributors: every")
        line("    measurement the app shows is made by it.")
        line()
    }
    val missing = mutableListOf<String>()
    for (c in theirs) {
        check(c.licence.isNotBlank()) { "${c.label} names no licence: look at it before it goes in the app." }
        line("${c.label}: ${c.licence}" + (if (c.buildOnly) " (build only)" else ""))
        if (c.repository.isNotBlank()) line("    ${c.repository}")
        val files = licenceFiles(c)
        if (files.isEmpty()) {
            missing.add(c.label)
            line("    Its package carries no licence file." + if (c.authors.isEmpty()) "" else " By ${c.authors.joinToString(", ")}.")
        }
        for ((name, text) in files) give(text, "${c.label} ($name)")
    }
    // A crate with no licence file is fine while it only builds the
    // library. One that is in the library has to bring its notice.
    val unlicensed = theirs.filter { !it.buildOnly && it.label in missing }
    check(unlicensed.isEmpty()) {
        "No licence file in the package of: ${unlicensed.joinToString { it.label }}. Its notice has to be found and added by hand."
    }
    line()
    line("The Rust standard library is in libtgbridge.so too: Apache-2.0 OR MIT,")
    line("copyright The Rust Project Developers (https://thanks.rust-lang.org). Its")
    line("full notices, and those of the crates it is built from, come with every")
    line("Rust toolchain as share/doc/rust/COPYRIGHT-library.html.")

    head("Android and Kotlin libraries")
    line("The libraries on the app's release runtime classpath, under the licence")
    line("each one's publisher names for it.")
    val byLicence = sortedMapOf<String, MutableList<String>>()
    val archives = archives()
    val apache = tidy(apacheText.readText())
    var apacheUsed = false
    val bare = mutableListOf<String>()
    var carriedCount = 0
    for (m in modules) {
        val named = pomLicences(pomOf(m.displayName))
        check(named.isNotEmpty()) { "${m.displayName} names no licence in its POM: look at it before it goes in the app." }
        for (l in named) {
            byLicence.getOrPut(l.name + (if (l.url.isBlank()) "" else " <${l.url}>")) { mutableListOf() }.add(m.displayName)
            val isApache = l.name.contains("Apache", ignoreCase = true) && l.name.contains("2.0")
            check(isApache) { "${m.displayName} is under \"${l.name}\": add that licence's text here before it goes in the app." }
            apacheUsed = true
        }
        // A library published for several platforms has a module that
        // only points at the one for Android: it has no archive itself.
        val archive = archives[m.displayName]
        if (archive == null) bare.add(m.displayName)
        else for ((name, text) in carried(archive.readBytes())) {
            give(text, "${m.displayName} ($name)")
            carriedCount += 1
        }
    }
    check(bare.size < modules.size / 2) { "Most of the Android libraries gave no archive to look in: ${bare.take(5)}..." }
    logger.lifecycle(
        "Android libraries: ${modules.size}; ${bare.size} are pointers with no archive of their own; " +
            "$carriedCount licence or notice files found inside the others.",
    )
    for ((licence, under) in byLicence) {
        line()
        line("$licence:")
        for (m in under) line("    $m")
    }
    if (apacheUsed) give(apache, "the Android and Kotlin libraries listed under an Apache licence above")

    head("The licences' own words")
    line("Each text is given once, under the names of what carries it.")
    for ((text, from) in texts.values) {
        line()
        line("-".repeat(72))
        // Wrapped by hand: a text carried by sixty crates names them all.
        var row = "From: "
        for ((i, f) in from.withIndex()) {
            val piece = f + if (i < from.size - 1) ", " else ""
            if (row.length + piece.length > 72 && row.isNotBlank()) { line(row.trimEnd()); row = "    " }
            row += piece
        }
        line(row.trimEnd())
        line("-".repeat(72))
        line()
        line(text)
    }
    return out.toString()
}

/** The two inputs the notices on disk were written from. */
fun written(): Pair<String?, String?> {
    if (!notices.isFile) return null to null
    val lines = notices.readLines()
    fun after(prefix: String) = lines.firstOrNull { it.startsWith(prefix) }?.removePrefix(prefix)?.trim()
    return after(lockLine) to after(classpathLine)
}

tasks.register("thirdPartyNotices") {
    group = "build"
    description = "Writes the third-party notices that go in the APK, from Cargo and Gradle's own dependency lists."
    doLast {
        notices.writeText(write())
        println("Wrote ${notices.relativeTo(rootDir).invariantSeparatorsPath} (${notices.length() / 1024} KB)")
    }
}

val checkThirdPartyNotices = tasks.register("checkThirdPartyNotices") {
    group = "verification"
    description = "Fails when the app's libraries have changed since the third-party notices were written."
    inputs.file(File(bridge, "Cargo.lock"))
    doLast {
        val (lock, classpath) = written()
        val stale = mutableListOf<String>()
        if (lock != lockPrint()) stale.add("bridge/Cargo.lock")
        if (classpath != classpathPrint()) stale.add("the Gradle dependencies")
        if (stale.isNotEmpty()) {
            throw GradleException(
                "The third-party notices in the APK are behind ${stale.joinToString(" and ")}.\n" +
                    "Run `./gradlew :app:thirdPartyNotices`, read what changed in " +
                    "${notices.relativeTo(rootDir).invariantSeparatorsPath}, and commit it.",
            )
        }
    }
}

tasks.named("preBuild") {
    dependsOn(checkThirdPartyNotices)
}
