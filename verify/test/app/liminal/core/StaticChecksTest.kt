package app.liminal.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Static security rules over the repository (Phase 3.1). Each one guards a finding of AUDIT-NATIVE-3.0.md
 * or a Project Independence rule, so a change that brings the old behaviour back fails here, on any OS,
 * before an IPA is built.
 */
class StaticChecksTest {
    private val root = File(System.getProperty("liminal.root"))
    private fun read(p: String) = File(root, p).readText()
    private fun sources(vararg dirs: String, ext: Set<String> = setOf("kt", "swift")) =
        dirs.flatMap { d -> File(root, d).walkTopDown().filter { it.isFile && it.extension in ext }.toList() }
    private val appSources by lazy { sources("common/src", "common/ios", "common/core", "ios/src", "ios/app") }

    @Test fun noUpstreamCodeOrUpdateEndpointInTheApp() {
        val banned = listOf(
            "raw.githubusercontent.com/biolend83", "api.github.com/repos/biolend83",
            "ko-fi.com", "discord.gg", "SUPPORTERS.md", "Ko-fi", "io.github.biolend83",
            "github.com/biolend83/tubehaus#", "openExternal(\"https://github.com/biolend83",
        )
        for (f in appSources) {
            val t = f.readLines().filterNot { it.trimStart().startsWith("#") }.joinToString("\n")
            for (b in banned) if (b in t) fail("$b in ${f.relativeTo(root)}")
        }
    }

    /** the repository may become public: no private-network addresses, local paths or key material in any text file */
    @Test fun noPrivateNetworkOrPersonalDataInTheRepository() {
        val skip = setOf("build", ".gradle", ".git", ".kotlin", ".idea")
        val text = setOf("kt", "kts", "swift", "js", "mjs", "json", "yml", "yaml", "md", "txt", "plist", "properties", "py", "toml", "xcprivacy", "html")
        val banned = listOf(
            Regex("""\b192\.168\.\d{1,3}\.\d{1,3}\b"""), Regex("""\b10\.\d{1,3}\.\d{1,3}\.\d{1,3}\b"""),
            Regex("""(?i)\b[A-Z]:[\\/](Users|Documents and Settings)[\\/][A-Za-z0-9._-]{2,}"""), Regex("""(?i)/(home|Users)/[a-z0-9._-]+/(Desktop|Documents|Downloads)/"""),
            Regex("""-----BEGIN [A-Z ]*PRIVATE KEY-----"""),
        )
        root.walkTopDown().onEnter { it.name !in skip }.filter { it.isFile && it.extension in text }.forEach { f ->
            val t = f.readText()
            for (b in banned) b.find(t)?.let { fail("${f.relativeTo(root)} contains ${it.value.take(12)}…") }
        }
    }

    @Test fun engineRunsOnlyThePinnedBuiltInCopy_F01_F04_F05() {
        val e = read("common/ios/app/tubehaus/engine/Engine.kt")
        assertFalse("NSDocumentDirectory" in e, "Engine reads the Documents folder again")
        assertFalse("Net.get(" in e, "Engine downloads something again")
        assertFalse(Regex("""fun update\(""").containsMatchIn(e), "Engine.update is back")
        assertTrue("ScriptPins.matches(src.encodeToByteArray(), ScriptPins.ENGINE_SHA256)" in e, "engine hash check missing")
        val p = read("common/ios/app/tubehaus/patch/TubePatch.kt")
        assertFalse("Net." in p || "folderFile" in p || Regex("""fun update\(""").containsMatchIn(p), "TubePatch fetches or reads a folder again")
        assertTrue("ScriptPins.PATCH_SHA256" in p, "patch hash check missing")
        val m = read("ios/src/app/tubehaus/ios/Main.kt")
        assertFalse("Engine.update" in m || "TubePatch.update" in m || "writeFolderNote" in m)
    }

    /** Phase 3.5: two engine lanes, one way to make a context, so both get the pinned script and nothing else */
    @Test fun everyEngineContextIsMadeByTheCheckedLoader() {
        val e = read("common/ios/app/tubehaus/engine/Engine.kt")
        assertEquals(1, Regex("""JSContext\(\)""").findAll(e).count(), "a second way to make a JavaScript context")
        assertEquals(1, Regex("""lane\.ctx = it""").findAll(e).count())
        assertTrue("lane.ctx ?: load()" in e)
        assertFalse("setObject" in e || "objectForKeyedSubscript" in e, "a native object was put into the engine's context")
    }

    @Test fun everyEngineRequestGoesThroughTheBridgePolicy_F03() {
        val e = read("common/ios/app/tubehaus/engine/Engine.kt")
        assertTrue("BridgePolicy.check(" in e)
        val n = read("common/ios/app/tubehaus/engine/Net.kt")
        assertFalse("suspend fun raw(" in n, "the unrestricted Net.raw is back")
        assertTrue("followRedirects = false" in n && "HTTPCookieStorage = null" in n)
        // engineRequest is only called from Engine, after the policy
        val callers = appSources.filter { "engineRequest(" in it.readText() }.map { it.name }.toSet()
        assertEquals(setOf("Engine.kt", "Net.kt"), callers)
    }

    @Test fun infoPlistIsHardened_F04_F06() {
        val p = read("ios/app/Info.plist")
        assertFalse("NSAllowsArbitraryLoads" in p, "NSAllowsArbitraryLoads is back")
        assertTrue(Regex("""<key>UIFileSharingEnabled</key>\s*<false/>""").containsMatchIn(p))
        assertTrue(Regex("""<key>LSSupportsOpeningDocumentsInPlace</key>\s*<false/>""").containsMatchIn(p))
        assertTrue(Regex("""<key>NSAllowsLocalNetworking</key>\s*<true/>""").containsMatchIn(p))
        assertTrue("<string>liminal</string>" in p && "<string>Liminal</string>" in p)
        // reviewed: voice search (the microphone and Apple's speech recognition); anything more needs its own review
        val asks = Regex("""<key>(\w*Usage(?:Description)?)</key>""").findAll(p).map { it.groupValues[1] }.toSet()
        assertEquals(setOf("NSMicrophoneUsageDescription", "NSSpeechRecognitionUsageDescription"), asks, "a new permission prompt appeared: review it")
    }

    @Test fun privacyManifestAndNoticesShip() {
        val m = read("ios/app/PrivacyInfo.xcprivacy")
        assertTrue(Regex("""<key>NSPrivacyTracking</key>\s*<false/>""").containsMatchIn(m))
        assertTrue(Regex("""<key>NSPrivacyTrackingDomains</key>\s*<array/>""").containsMatchIn(m))
        val y = read("ios/app/project.yml")
        for (r in listOf("PrivacyInfo.xcprivacy", "THIRD-PARTY-NOTICES.txt", "KeychainVault.swift", "engine.js", "patch.js")) assertTrue(r in y, "$r not in project.yml")
        assertFalse("biolend83" in y)
        val n = read("ios/licenses/THIRD-PARTY-NOTICES.txt")
        for (c in listOf("GNU GENERAL PUBLIC LICENSE", "googlevideo", "bgutils-js", "meriyah", "astring", "Unlicense", "Pretendard", "Apache License", "TubeHaus by biolend83"))
            assertTrue(c in n, "$c missing from THIRD-PARTY-NOTICES.txt (run tools/notices.py)")
    }

    @Test fun playgroundNeverReachesTheIpa() {
        assertFalse("playground" in read("ios/build.gradle.kts"))
        assertFalse(Regex("(?i)playground|mock").containsMatchIn(read("ios/app/project.yml").lines().filterNot { it.trimStart().startsWith("#") }.joinToString("\n")))
        for (f in appSources) assertFalse("app.liminal.playground" in f.readText(), "${f.name} uses the playground")
    }

    @Test fun ciActionsArePinnedAndManual() {
        val dir = File(root, ".github/workflows")
        val files = dir.listFiles { f -> f.extension == "yml" }.orEmpty()
        assertTrue(files.isNotEmpty())
        for (f in files) {
            val t = f.readLines().filterNot { it.trimStart().startsWith("#") }.joinToString("\n")
            Regex("""uses:\s*(\S+)""").findAll(t).forEach { m ->
                val ref = m.groupValues[1].substringAfter('@', "")
                assertTrue(Regex("[0-9a-f]{40}").matches(ref), "${f.name}: ${m.groupValues[1]} is not pinned to a commit SHA")
            }
            assertFalse(Regex("""(?m)^\s*push:""").containsMatchIn(t), "${f.name} builds on push")
            assertFalse("secrets." in t, "${f.name} uses secrets")
        }
    }

    @Test fun gradleWrapperIsVerified() {
        val w = read("gradle/wrapper/gradle-wrapper.properties")
        assertTrue(Regex("distributionSha256Sum=[0-9a-f]{64}").containsMatchIn(w))
    }

    @Test fun secretsAreKeptOutOfTheJsonFiles_F07() {
        val s = read("common/src/app/tubehaus/data/Secrets.kt")
        for (f in listOf("serverPass", "serverToken", "serverHeaders", "aiKey")) assertTrue("\"$f\"" in s, "$f is not a vault field")
        val st = read("common/src/app/tubehaus/data/Store.kt")
        assertTrue("SettingsSecrets" in st && "PeopleSecrets" in st)
        val k = read("ios/app/KeychainVault.swift")
        assertTrue("kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly" in k)
        assertTrue("Secrets.shared.vault = KeychainVault()" in read("ios/app/App.swift"))
    }

    @Test fun hlsServerStaysLocalAndTokenised_F09() {
        val s = read("common/ios/app/tubehaus/engine/Sabr.kt")
        assertTrue("0x0100007Fu" in s, "the HLS server must bind 127.0.0.1")
        assertFalse("INADDR_ANY" in s)
        assertTrue("val key = token()" in s && "constantTimeEquals(q[\"t\"]" in s)
        assertFalse("s.id + \"-\" + Sys.nowMs().toString(36)" in s, "the guessable key is back")
    }

    @Test fun thirdPartyServicesThatAreNotEssentialAreOptIn() {
        val l = read("common/src/app/tubehaus/data/Library.kt")
        assertTrue("val showDislikes: Boolean = false" in l, "Return YouTube Dislike must be opt-in")
        assertTrue("val dearrow: Boolean = false" in l, "DeArrow must be opt-in")
        assertTrue("val checkUpdates: Boolean = false" in l, "update checks must be opt-in")
    }

    /** Phase 3.5: an item set around [put] would not get the small picture while only the sound is heard */
    @Test fun aNewItemOnTheiPhoneKeepsTheSoundOnlyLimit() {
        val p = read("ios/src/app/tubehaus/ios/IosPlayer.kt")
        val set = Regex("""replaceCurrentItemWithPlayerItem\((?!null\))\w+\)""").findAll(p).count()
        assertEquals(1, set, "items go through put()")
        assertTrue("if (detached) capForSound()" in p)
    }

    @Test fun theRecorderRunsOnlyWhenAskedForFromItsPanel() {
        val root = java.io.File(System.getProperty("liminal.root"))
        val sources = listOf("common/src", "common/ios", "ios/src").flatMap { java.io.File(root, it).walk().filter { f -> f.extension == "kt" }.toList() }
        val starters = sources.filter { f -> f.readLines().any { Regex("\\bPerf\\.start(Heat)?\\(").containsMatchIn(it) } }.map { it.name }
        kotlin.test.assertEquals(listOf("PerfPanel.kt"), starters)
        val perf = java.io.File(root, "common/src/app/tubehaus/perf/Perf.kt").readText()
        kotlin.test.assertTrue("if (!available || recording) return" in perf)
        kotlin.test.assertTrue("if (!available || heating) return" in perf)
    }

    /** the recorder is in a build only when asked for by name, in the project and in the workflow */
    @Test fun diagnosticsAreOffUnlessAskedFor() {
        assertTrue("LIMINAL_DIAGNOSTICS: \"NO\"" in read("ios/app/project.yml").replace("\r", ""))
        val input = read(".github/workflows/ios.yml").replace("\r", "").substringAfter("      diagnostics:\n").substringBefore("concurrent_gc:")
        assertTrue("default: false" in input)
    }

    /** iOS asks for the microphone and speech recognition only after the user taps the microphone */
    @Test fun theMicrophoneIsAskedForOnlyFromItsButton() {
        val asking = sources("ios/src", "common/ios", "common/src", "ios/app")
            .filter { f -> f.readText().let { "requestAuthorization" in it || "requestRecordPermission" in it } }.map { it.name }
        assertEquals(listOf("IosVoice.kt"), asking.toList())
        val search = read("common/src/app/tubehaus/ui/SearchScreen.kt")
        assertEquals(2, Regex("""\blisten\(\)""").findAll(search).count(), "listen(): its definition and the button")
        assertTrue("onClick = { listen() }" in search)
        val starts = sources("common/src").filter { Regex("""\b(v|voice\??|voiceSearch\??)\.start\(""").containsMatchIn(it.readText()) }.map { it.name }
        assertEquals(listOf("SearchScreen.kt"), starts.toList())
    }

    /** every library is checked against its publisher's key or checksum, and nothing is trusted wholesale */
    @Test fun dependenciesAreVerified() {
        val m = read("gradle/verification-metadata.xml")
        assertTrue("<verify-metadata>true</verify-metadata>" in m)
        assertTrue("<verify-signatures>true</verify-signatures>" in m)
        assertTrue("<key-servers enabled=\"false\"/>" in m, "keys come from the file in the repository only")
        assertTrue("<trusted-artifacts>" !in m && "Generated by Gradle" !in m)
        // a key trusted for any group at all would sign anything
        assertTrue(Regex("""<trusted-key id="[0-9A-F]+"\s*/>""").find(m) == null)
        assertTrue(Regex("""group="\.\*"""").find(m) == null)
        assertTrue(java.io.File(root, "gradle/verification-keyring.keys").isFile)
        // CI may only say "strict", and says it on every Gradle run
        val ci = read(".github/workflows/ios.yml")
        val runs = ci.lines().filter { "./gradlew " in it }
        assertTrue(runs.isNotEmpty() && runs.all { "./gradlew --dependency-verification strict " in it }, "every Gradle run is strict")
        val rest = (ci + read("gradle.properties"))
            .replace("--dependency-verification strict ", "").replace("dependency-verification=strict ", "")
        assertTrue("dependency-verification" !in rest && "dependency.verification" !in rest, "not switched off or softened")
    }
}
