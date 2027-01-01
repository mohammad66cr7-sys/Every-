package ir.hamkharj.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONArray
import java.net.URLEncoder
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class SupabaseConfig(val projectUrl: String, val publishableKey: String)
data class SupabaseSession(val accessToken: String, val refreshToken: String, val userId: String)

class SupabaseConfigStore(context: Context) {
    private val prefs = context.getSharedPreferences("hamkharj_supabase", Context.MODE_PRIVATE)

    fun load(): SupabaseConfig? {
        val url = prefs.getString("project_url", null) ?: return null
        val key = prefs.getString("publishable_key", null) ?: return null
        return SupabaseConfig(url, key)
    }

    fun save(projectUrl: String, publishableKey: String) {
        val cleanUrl = projectUrl.trim().removeSuffix("/")
        require(cleanUrl.startsWith("https://") && cleanUrl.length < 300) { "Project URL must use HTTPS" }
        require(publishableKey.trim().isNotEmpty() && publishableKey.length < 1000) { "Publishable key is required" }
        prefs.edit().putString("project_url", cleanUrl)
            .putString("publishable_key", publishableKey.trim()).apply()
    }

    fun clear() {
        prefs.edit().remove("project_url").remove("publishable_key").apply()
    }
}

class SupabaseSessionVault(context: Context) {
    private val prefs = context.getSharedPreferences("hamkharj_secure_session", Context.MODE_PRIVATE)
    private val alias = "hamkharj_supabase_session_key"

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    fun save(session: SupabaseSession) {
        val json = JSONObject()
            .put("access", session.accessToken)
            .put("refresh", session.refreshToken)
            .put("user", session.userId)
            .toString().toByteArray(StandardCharsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(json)
        val packed = cipher.iv + encrypted
        prefs.edit().putString("encrypted", Base64.encodeToString(packed, Base64.NO_WRAP)).apply()
    }

    fun load(): SupabaseSession? = runCatching {
        val packed = Base64.decode(prefs.getString("encrypted", null), Base64.NO_WRAP)
        require(packed.size > 12)
        val iv = packed.copyOfRange(0, 12)
        val encrypted = packed.copyOfRange(12, packed.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        val json = JSONObject(String(cipher.doFinal(encrypted), StandardCharsets.UTF_8))
        SupabaseSession(json.getString("access"), json.getString("refresh"), json.getString("user"))
    }.getOrNull()

    fun clear() {
        prefs.edit().remove("encrypted").apply()
    }
}

private class SupabaseHttpException(val statusCode: Int, message: String) : IllegalStateException(message)

class SupabaseRestClient(context: Context) {
    private val configStore = SupabaseConfigStore(context)
    private val sessionVault = SupabaseSessionVault(context)

    fun isConfigured(): Boolean = configStore.load() != null
    fun currentSession(): SupabaseSession? = sessionVault.load()

    suspend fun sendPhoneOtp(phone: String) = withContext(Dispatchers.IO) {
        require(phone.trim().matches(Regex("^\\+[1-9][0-9]{7,14}$"))) {
            "شماره را با کد کشور وارد کن؛ مانند +989121234567"
        }
        request("/auth/v1/otp", "POST", JSONObject()
            .put("phone", phone.trim())
            .put("create_user", true))
    }

    suspend fun verifyPhoneOtp(phone: String, token: String): SupabaseSession = withContext(Dispatchers.IO) {
        require(token.trim().length in 4..10) { "کد تأیید معتبر نیست." }
        val response = request("/auth/v1/verify", "POST", JSONObject()
            .put("phone", phone.trim())
            .put("token", token.trim())
            .put("type", "sms"))
        val user = response.optJSONObject("user") ?: throw IllegalStateException("پاسخ ورود ناقص است.")
        val session = SupabaseSession(
            response.getString("access_token"),
            response.getString("refresh_token"),
            user.getString("id")
        )
        sessionVault.save(session)
        session
    }

    suspend fun signOut() = withContext(Dispatchers.IO) {
        val session = sessionVault.load()
        if (session != null) {
            runCatching { request("/auth/v1/logout", "POST", JSONObject(), session.accessToken) }
        }
        sessionVault.clear()
    }

    suspend fun rpc(function: String, arguments: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        require(function.matches(Regex("^[a-z_]{2,64}$"))) { "Invalid RPC name" }
        val session = sessionVault.load() ?: throw IllegalStateException("ابتدا وارد حساب شو.")
        authorizedRequest("/rest/v1/rpc/$function", "POST", arguments)
    }

    suspend fun createOnlineGroup(name: String): String {
        require(name.trim().isNotEmpty()) { "نام گروه را وارد کن." }
        val result = rpc("create_expense_group", JSONObject().put("p_name", name.trim()))
        return result.optString("value").ifBlank { result.optString("id") }
            .ifBlank { throw IllegalStateException("شناسه گروه از سرور دریافت نشد.") }
            .removeSurrounding("\"")
    }

    suspend fun createInvite(groupId: String, days: Int = 7, maxUses: Int = 10): String {
        val result = rpc("create_group_invite", JSONObject()
            .put("p_group_id", groupId).put("p_expires_in_days", days).put("p_max_uses", maxUses))
        return result.optString("value").ifBlank { throw IllegalStateException("کد دعوت دریافت نشد.") }
            .removeSurrounding("\"")
    }

    suspend fun acceptInvite(code: String): String {
        require(code.trim().length == 36) { "کد دعوت معتبر نیست." }
        val result = rpc("accept_group_invite", JSONObject().put("p_code", code.trim()))
        return result.optString("value").ifBlank { throw IllegalStateException("پاسخ سرور ناقص است.") }
            .removeSurrounding("\"")
    }

    suspend fun loadOnlineGroups(): List<JSONObject> = withContext(Dispatchers.IO) {
        val session = sessionVault.load() ?: throw IllegalStateException("ابتدا وارد حساب شو.")
        val uid = URLEncoder.encode(session.userId, "UTF-8")
        val result = authorizedRequest("/rest/v1/expense_groups?select=id,name,created_at,group_members!inner(user_id)&group_members.user_id=eq.$uid&order=created_at.desc", "GET", JSONObject())
        val array = result.optJSONArray("array") ?: JSONArray()
        (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }

    suspend fun loadMyProfileName(): String = withContext(Dispatchers.IO) {
        val session = sessionVault.load() ?: throw IllegalStateException("ابتدا وارد حساب شو.")
        val uid = URLEncoder.encode(session.userId, "UTF-8")
        val result = authorizedRequest("/rest/v1/profiles?select=display_name&id=eq.$uid", "GET", JSONObject())
        result.optJSONArray("array")?.optJSONObject(0)?.optString("display_name").orEmpty()
    }

    suspend fun saveMyProfileName(name: String) = withContext(Dispatchers.IO) {
        require(name.trim().length in 2..50) { "نام نمایشی باید بین ۲ تا ۵۰ حرف باشد." }
        val session = sessionVault.load() ?: throw IllegalStateException("ابتدا وارد حساب شو.")
        val uid = URLEncoder.encode(session.userId, "UTF-8")
        val query = "/rest/v1/profiles?id=eq.$uid"
        val existing = authorizedRequest("$query&select=id", "GET", JSONObject())
        val rows = existing.optJSONArray("array") ?: JSONArray()
        if (rows.length() > 0) authorizedRequest(query, "PATCH", JSONObject().put("display_name", name.trim()))
        else authorizedRequest("/rest/v1/profiles", "POST", JSONObject().put("id", session.userId).put("display_name", name.trim()))
    }

    suspend fun loadOnlineGroupMembers(groupId: String): List<JSONObject> = withContext(Dispatchers.IO) {
        val session = sessionVault.load() ?: throw IllegalStateException("ابتدا وارد حساب شو.")
        val gid = URLEncoder.encode(groupId, "UTF-8")
        val result = authorizedRequest("/rest/v1/group_members?select=user_id,role,joined_at&group_id=eq.$gid&order=joined_at.asc", "GET", JSONObject())
        val array = result.optJSONArray("array") ?: JSONArray()
        (0 until array.length()).mapNotNull { index ->
            array.optJSONObject(index)?.also { member ->
                val uid = URLEncoder.encode(member.optString("user_id"), "UTF-8")
                val profile = authorizedRequest("/rest/v1/profiles?select=display_name&id=eq.$uid", "GET", JSONObject())
                    .optJSONArray("array")?.optJSONObject(0)
                member.put("display_name", profile?.optString("display_name").orEmpty())
            }
        }
    }

    suspend fun createOnlineExpense(
        groupId: String, title: String, total: Long, paidBy: String, paymentType: String,
        shares: List<Pair<String, Long>>
    ): String {
        require(total > 0 && shares.isNotEmpty()) { "مبلغ و سهم‌ها باید معتبر باشند." }
        require(shares.map { it.first }.distinct().size == shares.size) { "عضو تکراری در سهم‌ها وجود دارد." }
        require(shares.all { it.second >= 0 } && shares.sumOf { it.second } == total) { "مجموع سهم‌ها باید برابر مبلغ هزینه باشد." }
        val jsonShares = JSONArray()
        shares.forEach { (userId, amount) ->
            jsonShares.put(JSONObject().put("user_id", userId).put("share_amount", amount))
        }
        val result = rpc("create_group_expense", JSONObject()
            .put("p_group_id", groupId).put("p_title", title.trim()).put("p_total_amount", total)
            .put("p_paid_by", paidBy).put("p_payment_type", paymentType).put("p_shares", jsonShares))
        return result.optString("value").ifBlank { throw IllegalStateException("هزینه در سرور ثبت نشد.") }
            .removeSurrounding("\"")
    }

    suspend fun reviewOnlineExpense(expenseId: String, approved: Boolean) {
        rpc("review_group_expense", JSONObject().put("p_expense_id", expenseId).put("p_approved", approved))
    }

    suspend fun loadOnlineExpenses(groupId: String): List<JSONObject> = withContext(Dispatchers.IO) {
        val session = sessionVault.load() ?: throw IllegalStateException("ابتدا وارد حساب شو.")
        val gid = URLEncoder.encode(groupId, "UTF-8")
        val result = authorizedRequest("/rest/v1/group_expenses?select=*,expense_shares(user_id,share_amount)&group_id=eq.$gid&order=created_at.desc", "GET", JSONObject())
        val array = result.optJSONArray("array") ?: JSONArray()
        (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }

    suspend fun createOnlineDebt(debtorId: String, creditorId: String, amount: Long, note: String, dueDate: String? = null): String {
        require(amount > 0 && debtorId != creditorId) { "اطلاعات بدهی معتبر نیست." }
        val args = JSONObject().put("p_debtor_id", debtorId).put("p_creditor_id", creditorId)
            .put("p_amount", amount).put("p_note", note)
            .put("p_due_date", dueDate?.let { org.json.JSONObject.wrap(it) } ?: JSONObject.NULL)
        val result = rpc("create_personal_debt", args)
        return result.optString("value").ifBlank { throw IllegalStateException("بدهی ثبت نشد.") }.removeSurrounding("\"")
    }

    suspend fun repayOnlineDebt(debtId: String, amount: Long, note: String = "") {
        require(amount > 0) { "مبلغ بازپرداخت باید بیشتر از صفر باشد." }
        rpc("record_personal_repayment", JSONObject().put("p_debt_id", debtId).put("p_amount", amount).put("p_note", note))
    }

    suspend fun loadOnlinePersonalDebts(): List<JSONObject> = withContext(Dispatchers.IO) {
        val session = sessionVault.load() ?: throw IllegalStateException("ابتدا وارد حساب شو.")
        val uid = URLEncoder.encode(session.userId, "UTF-8")
        val result = authorizedRequest("/rest/v1/personal_debts?select=*,personal_debt_payments(*)&or=(debtor_id.eq.$uid,creditor_id.eq.$uid)&order=created_at.desc", "GET", JSONObject())
        val array = result.optJSONArray("array") ?: JSONArray()
        (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }

    private suspend fun authorizedRequest(path: String, method: String, body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val session = sessionVault.load() ?: throw IllegalStateException("ابتدا وارد حساب شو.")
        try {
            request(path, method, body, session.accessToken)
        } catch (error: SupabaseHttpException) {
            if (error.statusCode != 401) throw error
            val refreshed = request("/auth/v1/token?grant_type=refresh_token", "POST",
                JSONObject().put("refresh_token", session.refreshToken))
            val user = refreshed.optJSONObject("user")
            val next = SupabaseSession(
                refreshed.getString("access_token"),
                refreshed.optString("refresh_token").ifBlank { session.refreshToken },
                user?.optString("id").takeUnless { it.isNullOrBlank() } ?: session.userId
            )
            sessionVault.save(next)
            request(path, method, body, next.accessToken)
        }
    }

    private fun request(path: String, method: String, body: JSONObject, bearer: String? = null): JSONObject {
        val config = configStore.load() ?: throw IllegalStateException("تنظیمات سرور ذخیره نشده است.")
        val connection = (URL(config.projectUrl + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15000
            readTimeout = 20000
            doOutput = method != "GET"
            setRequestProperty("apikey", config.publishableKey)
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Authorization", "Bearer " + (bearer ?: config.publishableKey))
        }
        try {
            if (method != "GET") connection.outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val message = runCatching {
                    val json = JSONObject(response)
                    json.optString("msg").ifBlank { json.optString("message") }
                        .ifBlank { json.optString("error_description") }
                        .ifBlank { json.optString("error") }
                }.getOrDefault("")
                throw SupabaseHttpException(status, message.ifBlank { "خطای ارتباط با سرور ($status)" })
            }
            if (response.isBlank()) return JSONObject()
            return runCatching { JSONObject(response) }.getOrElse {
                if (response.trimStart().startsWith("[")) JSONObject().put("array", JSONArray(response))
                else JSONObject().put("value", response.trim().removeSurrounding("\""))
            }
        } finally {
            connection.disconnect()
        }
    }
}
