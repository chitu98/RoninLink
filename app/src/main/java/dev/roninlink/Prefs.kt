package dev.roninlink

import android.content.Context

object Prefs {
    private fun p(c: Context) = c.getSharedPreferences("ronin", Context.MODE_PRIVATE)

    fun address(c: Context): String? = p(c).getString("address", null)
    fun bikeName(c: Context): String? = p(c).getString("bikeName", null)
    fun saveBike(c: Context, name: String, address: String) =
        p(c).edit().putString("address", address).putString("bikeName", name).apply()
    fun forgetBike(c: Context) = p(c).edit().remove("address").remove("bikeName").apply()

    fun riderName(c: Context): String = p(c).getString("rider", "") ?: ""
    fun setRiderName(c: Context, v: String) = p(c).edit().putString("rider", v).apply()

    /** Home for "Navigate home": an address, place name, plus code or "lat,lng". */
    fun home(c: Context): String = p(c).getString("home", "") ?: ""
    fun setHome(c: Context, v: String) = p(c).edit().putString("home", v.trim()).apply()

    fun revBest(c: Context): Int = p(c).getInt("revBest", 0)
    fun setRevBest(c: Context, v: Int) = p(c).edit().putInt("revBest", v).apply()

    /** Live share: private repo "owner/name" and a fine-grained token for that repo only. Never exported. */
    fun shareRepo(c: Context): String = p(c).getString("shareRepo", "chitu98/RoninLink-logs") ?: ""
    fun setShareRepo(c: Context, v: String) = p(c).edit().putString("shareRepo", v.trim()).apply()
    fun shareToken(c: Context): String = p(c).getString("shareToken", "") ?: ""
    fun setShareToken(c: Context, v: String) = p(c).edit().putString("shareToken", v.trim()).apply()

    fun verbose(c: Context): Boolean = p(c).getBoolean("verbose", false)
    fun setVerbose(c: Context, v: Boolean) = p(c).edit().putBoolean("verbose", v).apply()

    /** null in storage = follow the phone's setting. */
    fun use24h(c: Context, phoneDefault: Boolean): Boolean =
        if (p(c).contains("use24h")) p(c).getBoolean("use24h", true) else phoneDefault
    fun setUse24h(c: Context, v: Boolean) = p(c).edit().putBoolean("use24h", v).apply()
}
