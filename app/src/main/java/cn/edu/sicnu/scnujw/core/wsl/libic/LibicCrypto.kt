package cn.edu.sicnu.scnujw.core.wsl.libic

import java.security.KeyFactory
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher

/**
 * libic 本地账号登录的口令加密（`API.md` §2.1，2026-11-06 实测通过）。
 *
 * ```
 * password = Base64( RSA/ECB/PKCS1Padding( 明文密码 + ";" + nonceStr ) )
 * ```
 *
 * 公钥来自 `GET /ic-web/login/publicKey` 的 `publicKey` 字段：它是 PEM 去掉头尾后的
 * **X.509 SubjectPublicKeyInfo（DER）** Base64 串，所以用 [X509EncodedKeySpec] 直接还原。
 *
 * 明文**不要**做 trim 或大小写处理：默认口令是身份证后 6 位，服务端按原样校验。
 */
internal object LibicCrypto {
    private const val TRANSFORMATION = "RSA/ECB/PKCS1Padding"

    /**
     * @param plainPassword   明文口令（默认身份证后 6 位）
     * @param nonceStr        `/login/publicKey` 返回的 32 位随机串，必须与公钥同批
     * @param publicKeyBase64 `/login/publicKey` 返回的 `publicKey`
     * @return 标准 Base64（无换行），直接放进 `POST /login/user` 的 `password`
     */
    fun encryptPassword(plainPassword: String, nonceStr: String, publicKeyBase64: String): String {
        val key = KeyFactory.getInstance("RSA")
            .generatePublic(X509EncodedKeySpec(decodePublicKey(publicKeyBase64)))
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val plain = "$plainPassword;$nonceStr".toByteArray(Charsets.UTF_8)
        return Base64.getEncoder().encodeToString(cipher.doFinal(plain))
    }

    /** 公钥体可能带换行（PEM 去头尾后的常见形态），MIME 解码器能容忍 `\r\n`。 */
    private fun decodePublicKey(base64: String): ByteArray =
        Base64.getMimeDecoder().decode(base64.trim())
}
