package cn.edu.sicnu.scnujw.core.qqchannel

import android.content.Context
import cn.edu.sicnu.scnujw.core.auth.SecureStore
import cn.edu.sicnu.scnujw.core.jw.ScoreCache
import java.security.MessageDigest

/** Per-student encrypted storage for an explicitly authorized QQ access token. */
object QqChannelStore {
    private const val PREFS = "scnu_prefs"
    private const val KEY_PREFIX = "qq_channel_token_v1"

    fun loadToken(ctx: Context): String? {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = preferenceKey(ctx)
        val blob = prefs.getString(key, null) ?: return null
        val token = SecureStore.decrypt(blob, SecureStore.SCOPE_QQ_CHANNEL)
        if (token.isNullOrBlank()) prefs.edit().remove(key).apply()
        return token?.takeIf { it.isNotBlank() }
    }

    fun saveToken(ctx: Context, token: String): Boolean {
        val value = token.trim()
        if (value.isBlank()) return false
        val blob = SecureStore.encrypt(value, SecureStore.SCOPE_QQ_CHANNEL) ?: return false
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(preferenceKey(ctx), blob)
            .apply()
        return true
    }

    fun clear(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(preferenceKey(ctx))
            .apply()
    }

    private fun preferenceKey(ctx: Context): String {
        val student = ScoreCache.profileCode(ctx).orEmpty().ifBlank { "local" }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(student.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
            .take(32)
        return "$KEY_PREFIX/$digest"
    }
}
