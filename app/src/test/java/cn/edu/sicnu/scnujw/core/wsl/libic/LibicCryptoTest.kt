package cn.edu.sicnu.scnujw.core.wsl.libic

import org.junit.Assert.assertEquals
import org.junit.Test
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.util.Base64
import javax.crypto.Cipher

/**
 * 登录口令加密的格式验证：`Base64(RSA/ECB/PKCS1Padding(明文 + ";" + nonceStr))`。
 *
 * 用本地生成的密钥对加密再解密，断言明文拼接顺序与服务端的解密结果一致——真实的服务器公钥
 * 与验证码无法在单测里获得，但加密格式（PKCS#1 + X509EncodedKeySpec）可以在这里兜住。
 */
class LibicCryptoTest {

    @Test
    fun `encrypts plain password plus semicolon plus nonce with pkcs1`() {
        val pair = keyPair()
        val encrypted = LibicCrypto.encryptPassword("123456", NONCE, publicKeyBase64(pair))
        assertEquals("123456;$NONCE", decrypt(pair.private, encrypted))
    }

    @Test
    fun `accepts public key body wrapped at 64 columns`() {
        val pair = keyPair()
        val wrapped = publicKeyBase64(pair).chunked(64).joinToString("\n")
        val encrypted = LibicCrypto.encryptPassword("abcdef", NONCE, "\n$wrapped\n")
        assertEquals("abcdef;$NONCE", decrypt(pair.private, encrypted))
    }

    @Test
    fun `does not trim the password`() {
        val pair = keyPair()
        val encrypted = LibicCrypto.encryptPassword(" 123 ", NONCE, publicKeyBase64(pair))
        assertEquals(" 123 ;$NONCE", decrypt(pair.private, encrypted))
    }

    private fun keyPair(): KeyPair =
        KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()

    private fun publicKeyBase64(pair: KeyPair): String =
        Base64.getEncoder().encodeToString(pair.public.encoded)

    private fun decrypt(key: PrivateKey, base64: String): String {
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.DECRYPT_MODE, key)
        return String(cipher.doFinal(Base64.getDecoder().decode(base64)), Charsets.UTF_8)
    }

    private companion object {
        const val NONCE = "0123456789abcdef0123456789abcdef"
    }
}
