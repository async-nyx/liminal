package app.liminal.core

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CryptoTest {
    @Test fun sha256KnownVectors() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", Crypto.hex(Crypto.sha256(ByteArray(0))))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Crypto.hex(Crypto.sha256("abc".encodeToByteArray())))
        assertEquals(
            "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
            Crypto.hex(Crypto.sha256("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq".encodeToByteArray())),
        )
    }

    @Test fun sha256MatchesJdkForManyLengths() {
        val md = MessageDigest.getInstance("SHA-256")
        val r = Random(7)
        for (n in 0..300) {
            val b = r.nextBytes(n)
            assertEquals(Crypto.hex(md.digest(b)), Crypto.hex(Crypto.sha256(b)), "length $n")
        }
    }

    @Test fun hmacRfc4231Case2AndJdk() {
        assertEquals(
            "5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843",
            Crypto.hex(Crypto.hmacSha256("Jefe".encodeToByteArray(), "what do ya want for nothing?".encodeToByteArray())),
        )
        val r = Random(11)
        for (k in listOf(0, 1, 32, 64, 65, 131)) {
            val key = r.nextBytes(k); val msg = r.nextBytes(r.nextInt(200))
            val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(if (k == 0) byteArrayOf(0) else key, "HmacSHA256")) }
            if (k > 0) assertEquals(Crypto.hex(mac.doFinal(msg)), Crypto.hex(Crypto.hmacSha256(key, msg)), "key length $k")
        }
    }

    @Test fun pbkdf2Rfc7914Vector() {
        assertEquals(
            "55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc49ca9cccf179b645991664b39d77ef317c71b845b1e30bd509112041d3a19783",
            Crypto.hex(Crypto.pbkdf2Sha256("passwd".encodeToByteArray(), "salt".encodeToByteArray(), 1, 64)),
        )
    }

    @Test fun pbkdf2MatchesJdk() {
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        for ((pw, it) in listOf("1234" to 1, "0000" to 2, "987654" to 1000, "pin" to 4096)) {
            val salt = Random(it).nextBytes(16)
            val jdk = f.generateSecret(PBEKeySpec(pw.toCharArray(), salt, it, 256)).encoded
            assertEquals(Crypto.hex(jdk), Crypto.hex(Crypto.pbkdf2Sha256(pw.encodeToByteArray(), salt, it)), "$pw/$it")
        }
    }

    @Test fun constantTimeEquals() {
        assertTrue(Crypto.constantTimeEquals("abc", "abc"))
        assertFalse(Crypto.constantTimeEquals("abc", "abd"))
        assertFalse(Crypto.constantTimeEquals("abc", "abcd"))
        assertFalse(Crypto.constantTimeEquals("", "a"))
        assertTrue(Crypto.constantTimeEquals("", ""))
    }
}
