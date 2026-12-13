package app.liminal.core

import java.io.File
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ScriptPinsTest {
    private val root = File(System.getProperty("liminal.root"))

    @Test fun bundledEngineIsThePinnedOne() {
        val f = File(root, "ios/engine/engine.js").readBytes()
        assertFalse(f.contains('\r'.code.toByte()), "engine.js must have LF line ends (.gitattributes)")
        assertTrue(ScriptPins.matches(f, ScriptPins.ENGINE_SHA256), "engine.js changed: review it and update ScriptPins")
        assertTrue(String(f).contains("var ENGINE_VERSION = ${ScriptPins.ENGINE_VERSION};"))
    }

    @Test fun bundledPatchIsThePinnedOne() {
        val f = File(root, "ios/patch/patch.js").readBytes()
        assertFalse(f.contains('\r'.code.toByte()), "patch.js must have LF line ends (.gitattributes)")
        assertTrue(ScriptPins.matches(f, ScriptPins.PATCH_SHA256), "patch.js changed: review it and update ScriptPins")
        assertTrue(String(f).contains("var PATCH_VERSION = ${ScriptPins.PATCH_VERSION};"))
    }

    @Test fun aTamperedScriptDoesNotMatch() {
        val f = File(root, "ios/engine/engine.js").readBytes()
        val bad = f.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }
        assertFalse(ScriptPins.matches(bad, ScriptPins.ENGINE_SHA256))
        assertFalse(ScriptPins.matches(f + "\n//x".encodeToByteArray(), ScriptPins.ENGINE_SHA256))
        assertFalse(ScriptPins.matches(ByteArray(0), ScriptPins.ENGINE_SHA256))
    }
}

class PinTest {
    @Test fun newFormatRoundTrip() {
        val salt = Random(1).nextBytes(16)
        val h = PinHash.make("p1", "4321", salt, 1000)
        assertTrue(h.startsWith("p2$1000$"))
        assertTrue(PinHash.verify("p1", "4321", h))
        assertFalse(PinHash.verify("p1", "4322", h))
        assertFalse(PinHash.verify("p2", "4321", h), "bound to the person")
        assertFalse(PinHash.make("p1", "4321", Random(2).nextBytes(16), 1000) == h, "salted")
    }

    @Test fun legacyHashesStillWorkAndAreRecognised() {
        val old = PinHash.legacy("p1", "1111")
        assertFalse(PinHash.isCurrent(old))
        assertTrue(PinHash.verify("p1", "1111", old))
        assertFalse(PinHash.verify("p1", "1112", old))
    }

    @Test fun malformedStoredValuesNeverVerify() {
        for (s in listOf("", "p2$", "p2\$x\$y\$z", "p2$0$00$00", "p2$1000\$zz\$00", "p2$99999999999$00$00", "p2$1000$" + "00".repeat(8) + "$00")) {
            assertFalse(PinHash.verify("p1", "1234", s), s)
        }
    }

    @Test fun defaultIterationsAreAffordable() {
        val t = System.nanoTime()
        PinHash.make("p1", "123456", Random(3).nextBytes(16))
        val ms = (System.nanoTime() - t) / 1_000_000
        println("PBKDF2 x${PinHash.ITERATIONS} on this JVM: $ms ms")
        assertTrue(ms < 5_000)
    }

    @Test fun lockoutGrows() {
        assertEquals(0, PinGuard.waitAfter(4))
        assertEquals(30_000, PinGuard.waitAfter(5))
        assertEquals(15 * 60_000L, PinGuard.waitAfter(50))
        assertTrue(PinGuard.allowed(4, 1_000, 1_001))
        assertFalse(PinGuard.allowed(5, 1_000, 20_000))
        assertTrue(PinGuard.allowed(5, 1_000, 31_000))
        assertEquals(10_000, PinGuard.remaining(5, 1_000, 21_000))
        // a clock set back never locks someone out for ever
        assertTrue(PinGuard.allowed(9, 10_000, 5_000))
    }
}

class UpdateChannelTest {
    private val m = UpdateChannel.Manifest("stable", "engine", 13, "a".repeat(64), 1000, 60, 99, 1, "liminal-2026")
    private val good = UpdateChannel.Verifier { _, _, sig -> sig.contentEquals(byteArrayOf(1)) }

    private fun decide(man: UpdateChannel.Manifest = m, sig: ByteArray = byteArrayOf(1), installed: Int = 12, highest: Int = 12, build: Int = 70) =
        UpdateChannel.decide(ByteArray(3), sig, man, "stable", "engine", installed, highest, build, setOf("liminal-2026"), good)

    @AfterTest fun off() { UpdateChannel.ENABLED_FOR_TESTS = false }

    @Test fun disabledInThisPhase() {
        assertFalse(UpdateChannel.ENABLED)
        assertIs<UpdateChannel.Decision.Reject>(decide())
    }

    @Test fun rules() {
        UpdateChannel.ENABLED_FOR_TESTS = true
        assertIs<UpdateChannel.Decision.Accept>(decide())
        assertIs<UpdateChannel.Decision.Reject>(decide(sig = byteArrayOf(2)), "bad signature")
        assertIs<UpdateChannel.Decision.Reject>(decide(man = m.copy(keyId = "other")), "unknown key")
        assertIs<UpdateChannel.Decision.Reject>(decide(man = m.copy(version = 12)), "same version")
        assertIs<UpdateChannel.Decision.Reject>(decide(installed = 11, highest = 14), "rollback below the highest ever accepted")
        assertIs<UpdateChannel.Decision.Reject>(decide(man = m.copy(channel = "beta")))
        assertIs<UpdateChannel.Decision.Reject>(decide(man = m.copy(artifact = "patch")))
        assertIs<UpdateChannel.Decision.Reject>(decide(build = 100), "app too new")
        assertIs<UpdateChannel.Decision.Reject>(decide(build = 59), "app too old")
        assertIs<UpdateChannel.Decision.Reject>(decide(man = m.copy(bridgePolicy = 2)))
        assertIs<UpdateChannel.Decision.Reject>(decide(man = m.copy(size = UpdateChannel.MAX_ARTIFACT_BYTES + 1)))
        assertIs<UpdateChannel.Decision.Reject>(decide(man = m.copy(sha256 = "xyz")))
    }

    @Test fun payloadMustMatchTheManifest() {
        val payload = "var ENGINE_VERSION = 13;".encodeToByteArray()
        val man = m.copy(sha256 = Crypto.hex(Crypto.sha256(payload)), size = payload.size.toLong())
        assertTrue(UpdateChannel.acceptPayload(man, payload))
        assertFalse(UpdateChannel.acceptPayload(man, payload + byteArrayOf(0)))
        assertFalse(UpdateChannel.acceptPayload(man.copy(size = 1), payload))
    }
}
