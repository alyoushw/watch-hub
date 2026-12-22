package com.alyoushw.watchhub.data

import android.app.Activity
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** Public account settings, served by the user's web app at /config.json (from its environment). */
@Serializable
data class CloudConfig(
    val enabled: Boolean = false,
    val firebase: FirebaseConfig? = null,
    val googleWebClientId: String = "",
    val deviceLogin: Boolean = false,
    /** "Scan to sign in" (a signed-in phone approves a TV) is set up on the server. */
    val qrLogin: Boolean = false,
) {
    @Serializable
    data class FirebaseConfig(
        val apiKey: String = "",
        val projectId: String = "",
        val appId: String = "",
        val androidAppId: String = "",
        val authDomain: String = "",
    )

    val usable: Boolean get() = enabled && firebase != null && firebase.apiKey.isNotBlank() && firebase.projectId.isNotBlank()
}

/** "Scan to sign in": the TV shows [url] as a QR code; a signed-in phone opens it and approves. */
data class Pairing(val id: String, val secret: String, val url: String, val expiresIn: Int)

/** A sign-in code to show on a TV: enter [userCode] at [verificationUrl] from a phone or computer. */
data class DeviceCode(val deviceCode: String, val userCode: String, val verificationUrl: String, val expiresIn: Int, val interval: Int)

class CloudException(message: String) : Exception(message)

/**
 * The Watch Hub account: Google sign-in, and keeping "قائمتي", "تابع المشاهدة" (with the exact
 * position) and the Xtream accounts the same on every device signed in to it — phone, TV, web.
 *
 * Data lives in Firestore under users/<uid>/ (only that user can read or write it):
 *   history/<entry key>     one document per channel / film / episode watched
 *   watchlist/<type:id>     one document per title in "قائمتي"
 *   meta/xtream             the list of Xtream accounts
 * Every document carries updatedAt (ms); the newest copy wins. Removals are kept as
 * { deleted: true } so a device that was offline cannot bring them back.
 * The web app (web/public/js/cloud.js) reads and writes exactly the same documents.
 */
class CloudSync(
    private val context: Context,
    private val settings: SettingsStore,
    private val history: WatchHistory,
    private val store: LocalStore,
) {
    sealed interface State {
        /** The web app has no account settings yet (or can't be reached the first time). */
        data object NotConfigured : State
        data object SignedOut : State
        data class SignedIn(val name: String?, val email: String?, val photo: String?) : State
    }

    private val prefs = context.getSharedPreferences("cloud", Context.MODE_PRIVATE)

    /** «ملخص المشاهدات»: this device's counters go to the account, and the other devices' come back. */
    var stats: WatchStats? = null
        set(value) {
            field = value
            value?.onChange = { scheduleStatsPush() }
        }
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; encodeDefaults = true }
    private val http = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<State>(State.NotConfigured)
    val state: StateFlow<State> = _state.asStateFlow()

    /** When this device last received or sent something (0 = never). */
    private val _lastSync = MutableStateFlow(0L)
    val lastSync: StateFlow<Long> = _lastSync.asStateFlow()

    var config: CloudConfig? = loadCachedConfig()
        private set

    private var auth: FirebaseAuth? = null
    private var db: FirebaseFirestore? = null
    private var uid: String? = null
    private val listeners = mutableListOf<ListenerRegistration>()
    private val defaultDeviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
    private val deviceName get() = prefs.getString(KEY_DEVICE_NAME, null)?.takeIf { it.isNotBlank() } ?: defaultDeviceName

    // ---------- start-up and configuration ----------

    /** Called once when the app starts: hooks the local stores and connects if possible. */
    @Volatile private var started = false

    /** Ten minutes unused: the live link to the account closes; changes made meanwhile are kept and sent on [wake]. */
    fun sleep() { runCatching { db?.disableNetwork() } }
    fun wake() { runCatching { db?.enableNetwork() } }

    /** Connects the account (once): when the app is first opened, or by the owner's report check. */
    @Synchronized fun start() {
        if (started) return
        started = true
        history.onChange = { entry, key, removedAt, important -> pushHistory(entry, key, removedAt, important) }
        history.onHidden = { key, at -> pushHidden(mapOf(key to at)) }
        store.onWatchChanged = { item, key, removedAt -> pushWatch(item, key, removedAt) }
        settings.onXtreamAccountsChanged = { list, at -> pushXtream(list, at) }
        settings.onKoraChanged = { pushKora() }
        settings.onMatchPrefsChanged = { pushMatchPrefs() }
        settings.onHiddenChannelsChanged = { pushHiddenChannels() }
        settings.onChannelsChanged = { pushChannels() }
        config?.let { connect(it) }
        startReloginWatch()
        // Refresh the settings in the background (they rarely change; the cached copy works offline).
        scope.launch { refreshConfig() }
    }

    private fun loadCachedConfig(): CloudConfig? =
        prefs.getString(KEY_CONFIG, null)?.let { runCatching { json.decodeFromString(CloudConfig.serializer(), it) }.getOrNull() }
            ?.takeIf { it.usable }

    /** Reads /config.json from the web app. Returns true when accounts are available. */
    suspend fun refreshConfig(): Boolean {
        val base = settings.webUrl.value.trimEnd('/')
        val fresh = withContext(Dispatchers.IO) {
            runCatching {
                http.newCall(Request.Builder().url("$base/config.json").build()).execute().use { res ->
                    if (!res.isSuccessful) return@use null
                    json.decodeFromString(CloudConfig.serializer(), res.body?.string().orEmpty())
                }
            }.getOrNull()
        } ?: return config != null
        if (!fresh.usable) {
            if (config == null) _state.value = State.NotConfigured
            return config != null
        }
        prefs.edit().putString(KEY_CONFIG, json.encodeToString(CloudConfig.serializer(), fresh)).apply()
        val first = config == null
        config = fresh
        if (first || auth == null) connect(fresh)
        return true
    }

    private fun connect(cfg: CloudConfig) {
        if (auth != null || !cfg.usable) return
        val fb = cfg.firebase ?: return
        try {
            val options = FirebaseOptions.Builder()
                .setApiKey(fb.apiKey)
                .setProjectId(fb.projectId)
                .setApplicationId(fb.androidAppId.ifBlank { fb.appId })
                .build()
            val app = FirebaseApp.getApps(context).firstOrNull { it.name == APP_NAME }
                ?: FirebaseApp.initializeApp(context, options, APP_NAME)
            val a = FirebaseAuth.getInstance(app)
            auth = a
            db = FirebaseFirestore.getInstance(app).also { fs ->
                // Once: drop the queue of saves piled up while the daily write limit was used up
                // (old positions every 10 s). Must run before anything else uses Firestore.
                if (!prefs.getBoolean("pending_cleared_1", false)) {
                    fs.clearPersistence()
                        .addOnSuccessListener { prefs.edit().putBoolean("pending_cleared_1", true).apply() }
                        .addOnFailureListener { Log.w(TAG, "clear pending failed", it) }
                }
            }
            _state.value = State.SignedOut
            a.addAuthStateListener { onUser(it.currentUser) }
        } catch (e: Exception) {
            Log.w(TAG, "Firebase start failed", e)
            _state.value = State.NotConfigured
        }
    }

    // ---------- profiles: the device's guest, or the signed-in account ----------
    //
    // The personal data on screen (history, list, Xtream accounts, favourite channels) is always
    // the current profile's. Signing in puts the guest's aside and shows the account's (the
    // guest's is never copied into the account). Signing out deletes the account's copy from the
    // device (it lives in the account) and brings the guest's back. So nobody using the device
    // after you sees what you watched.

    private val profile: String get() = prefs.getString(KEY_PROFILE, GUEST) ?: GUEST

    /** Called when the device changes person (sign in / out): their own links (YouTube) go. */
    var onProfileChange: (() -> Unit)? = null

    private suspend fun switchProfile(to: String, discardCurrent: Boolean) {
        val from = profile
        if (from == to) return
        onProfileChange?.invoke()
        history.switchProfile(from, to, discardCurrent)
        stats?.switchProfile(from, to)
        stats?.clearRemote()
        store.switchWatchProfile(from, to, discardCurrent)
        settings.switchProfile(from, to, discardCurrent)
        // The device's copy of an account is dropped when leaving it, so the next visit must fetch its whole history
        // again (not only what changed since the last sync, which left the history and home page empty after a switch).
        prefs.edit().putString(KEY_PROFILE, to).apply {
            if (discardCurrent && from.startsWith("u:")) remove("hist_since_" + from.removePrefix("u:"))
            if (to.startsWith("u:")) remove("hist_since_" + to.removePrefix("u:"))
        }.commit()
    }

    /** True when this device shows the guest's data (nobody signed in). */
    val isGuest: Boolean get() = profile == GUEST

    /** Clears the guest's history, list, Xtream accounts and favourite channels on this device. */
    suspend fun clearGuestData() {
        if (!isGuest) return
        history.clearAll()
        store.clearWatchlist()
        settings.clearProfile()
    }

    private fun onUser(user: FirebaseUser?) {
        // Versions before profiles kept no profile: whatever is on the device belongs to whoever
        // is signed in right now (or to the guest), so it is labelled, not moved.
        if (!prefs.contains(KEY_PROFILE)) {
            prefs.edit().putString(KEY_PROFILE, if (user == null) GUEST else "u:${user.uid}").commit()
        }
        if (user == null) {
            stopListening()
            uid = null
            _pinHash.value = null
            _verified.value = false
            prefs.edit().remove("pin_ok").apply()
            _state.value = if (auth != null) State.SignedOut else State.NotConfigured
            if (!isGuest) scope.launch { switchProfile(GUEST, discardCurrent = true) }
            return
        }
        _state.value = State.SignedIn(user.displayName, user.email, user.photoUrl?.toString())
        rememberAccount(user)
        ensureSwitchKey(user)
        if (uid == user.uid) return
        uid = user.uid
        _verified.value = prefs.getString("pin_ok", null) == user.uid
        _pinHash.value = prefs.getString("pin_${user.uid}", null)
        val mine = "u:${user.uid}"
        scope.launch {
            // Another account's copy (signed in without signing out) is not kept either.
            if (profile != mine) {
                switchProfile(mine, discardCurrent = !isGuest)
                prefs.edit().putLong(KEY_SIGNIN_AT, System.currentTimeMillis()).apply()
            }
            if (uid == user.uid) startSyncing(user.uid)
        }
    }

    // ---------- signing in ----------

    /** Phone: the usual "Sign in with Google" sheet (Credential Manager). */
    suspend fun signInWithGoogle(activity: Activity) {
        beginSwitch()
        val cfg = config ?: throw CloudException("إعدادات الحساب ما وصلت من موقعك بعد")
        if (cfg.googleWebClientId.isBlank()) throw CloudException("GOOGLE_WEB_CLIENT_ID ناقص في إعدادات موقعك على Render")
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(GetSignInWithGoogleOption.Builder(cfg.googleWebClientId).build())
            .build()
        val credential = try {
            CredentialManager.create(activity).getCredential(activity, request).credential
        } catch (e: GetCredentialCancellationException) {
            throw CloudException("انلغى تسجيل الدخول")
        } catch (e: GetCredentialException) {
            Log.w(TAG, "Google sign-in failed", e)
            throw CloudException("ما ضبط تسجيل الدخول بـ Google على هذا الجهاز. جرّب «دخول برمز».")
        }
        if (credential !is CustomCredential || credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            throw CloudException("رد غير متوقع من Google")
        }
        signInWithIdToken(GoogleIdTokenCredential.createFrom(credential.data).idToken)
    }

    // ---------- email + password ----------

    /** Firebase's error for an email / password step, in plain Arabic. */
    private fun emailMessage(e: Exception): String {
        if (e is com.google.firebase.FirebaseNetworkException) return "تأكد من الإنترنت وجرّب"
        return when ((e as? com.google.firebase.auth.FirebaseAuthException)?.errorCode) {
            "ERROR_INVALID_EMAIL" -> "الإيميل مكتوب غلط"
            "ERROR_WRONG_PASSWORD", "ERROR_INVALID_CREDENTIAL", "ERROR_USER_NOT_FOUND" ->
                "الإيميل أو كلمة المرور غلط. لو سجّلت بـ Google قبل، اضغط «نسيت كلمة المرور» عشان تفعّل الدخول بكلمة مرور."
            "ERROR_EMAIL_ALREADY_IN_USE" -> "هذا الإيميل مسجّل من قبل. اضغط «دخول»، أو «نسيت كلمة المرور» لو سجّلت بـ Google."
            "ERROR_WEAK_PASSWORD" -> "كلمة المرور ضعيفة، اكتب ٦ أحرف على الأقل"
            "ERROR_OPERATION_NOT_ALLOWED" -> "الدخول بالإيميل مو مفعّل في Firebase (Authentication ← Sign-in method ← Email/Password)"
            "ERROR_TOO_MANY_REQUESTS" -> "محاولات كثيرة، انتظر شوي وجرّب"
            "ERROR_USER_DISABLED" -> "هذا الحساب موقوف"
            else -> "ما ضبط الدخول: ${e.message ?: "خطأ"}"
        }
    }

    private fun emailAuth(): com.google.firebase.auth.FirebaseAuth =
        auth ?: throw CloudException("إعدادات الحساب ما وصلت من موقعك بعد")

    /** Email + password. Same account as Google when the email is the same, so the data follows you. */
    suspend fun signInWithEmail(email: String, password: String) {
        val mail = email.trim()
        if (mail.isEmpty()) throw CloudException("اكتب الإيميل")
        if (password.isEmpty()) throw CloudException("اكتب كلمة المرور")
        try {
            emailAuth().signInWithEmailAndPassword(mail, password).await()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.w(TAG, "email sign-in failed", e)
            throw CloudException(emailMessage(e))
        }
    }

    suspend fun signUpWithEmail(email: String, password: String) {
        val mail = email.trim()
        if (mail.isEmpty()) throw CloudException("اكتب الإيميل")
        if (password.isEmpty()) throw CloudException("اكتب كلمة المرور")
        try {
            emailAuth().createUserWithEmailAndPassword(mail, password).await()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.w(TAG, "email sign-up failed", e)
            throw CloudException(emailMessage(e))
        }
    }

    /** Mails a link to set a new password (this also switches password sign-in on for an account that only used Google). */
    suspend fun sendPasswordReset(email: String) {
        val mail = email.trim()
        if (mail.isEmpty()) throw CloudException("اكتب إيميلك أول")
        try {
            emailAuth().sendPasswordResetEmail(mail).await()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.w(TAG, "password reset failed", e)
            throw CloudException(emailMessage(e))
        }
    }

    /** TV (or any device): asks the web app for a code to enter at google.com/device. */
    private fun parseObject(body: String): kotlinx.serialization.json.JsonObject? =
        runCatching { json.parseToJsonElement(body) as? kotlinx.serialization.json.JsonObject }.getOrNull()

    suspend fun startDeviceLogin(): DeviceCode {
        val body = postJson("/auth/device/start", "{}")
        // Render's free server may still be waking up (it answers with its own page meanwhile).
        val o = parseObject(body) ?: throw CloudException("موقعك لسا يصحى، انتظر دقيقة وجرّب مرة ثانية")
        fun str(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
        if (str("userCode").isBlank()) throw CloudException("الدخول برمز غير مفعّل في موقعك (GOOGLE_TV_CLIENT_ID)")
        return DeviceCode(str("deviceCode"), str("userCode"), str("verificationUrl").ifBlank { "https://www.google.com/device" },
            str("expiresIn").toIntOrNull() ?: 1800, str("interval").toIntOrNull() ?: 5)
    }

    /** Waits until the code is approved (true), or refused / expired (false). */
    suspend fun finishDeviceLogin(code: DeviceCode): Boolean {
        var wait = code.interval.coerceAtLeast(3) * 1000L
        val until = System.currentTimeMillis() + code.expiresIn * 1000L
        while (System.currentTimeMillis() < until) {
            delay(wait)
            val body = runCatching { postJson("/auth/device/poll", """{"deviceCode":"${code.deviceCode}"}""") }.getOrNull() ?: continue
            val o = parseObject(body) ?: continue
            when ((o["status"] as? kotlinx.serialization.json.JsonPrimitive)?.content) {
                "ok" -> {
                    signInWithIdToken((o["idToken"] as kotlinx.serialization.json.JsonPrimitive).content)
                    return true
                }
                "slow_down" -> wait += 2000
                "denied", "expired" -> return false
            }
        }
        return false
    }

    private suspend fun getText(path: String): String = withContext(Dispatchers.IO) {
        val base = settings.webUrl.value.takeIf { it.isNotBlank() } ?: "https://watch-hub-ddfg.onrender.com"
        http.newCall(Request.Builder().url(base.trimEnd('/') + path).build()).execute().use { it.body?.string().orEmpty() }
    }

    private suspend fun postJson(path: String, body: String): String = withContext(Dispatchers.IO) {
        val url = settings.webUrl.value.trimEnd('/') + path
        try {
            http.newCall(
                Request.Builder().url(url).post(body.toRequestBody("application/json".toMediaType())).build(),
            ).execute().use { res ->
                if (res.code == 501) throw CloudException("الدخول برمز غير مفعّل في موقعك (GOOGLE_TV_CLIENT_ID)")
                res.body?.string().orEmpty()
            }
        } catch (e: java.io.IOException) {
            throw CloudException("ما قدرنا نوصل لموقعك، تأكد من الرابط والإنترنت")
        }
    }

    // ---------- "scan to sign in" ----------

    /** A link opened from a TV's QR code, waiting for this phone's answer (see MainActivity). */
    private val _pendingPairing = MutableStateFlow<String?>(null)
    val pendingPairing: StateFlow<String?> = _pendingPairing.asStateFlow()

    fun openPairingLink(id: String?) {
        if (!id.isNullOrBlank()) _pendingPairing.value = id
    }

    fun dismissPairing() {
        _pendingPairing.value = null
    }

    /** TV: starts a sign-in to show as a QR code. */
    suspend fun startPairing(): Pairing {
        val o = parseObject(postJson("/pair/start", """{"device":${kotlinx.serialization.json.JsonPrimitive(deviceName)}}"""))
            ?: throw CloudException("موقعك لسا يصحى، انتظر دقيقة وجرّب مرة ثانية")
        fun str(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
        if (str("id").isBlank()) throw CloudException("الدخول بالمسح غير مفعّل في موقعك (FIREBASE_SERVICE_ACCOUNT)")
        return Pairing(str("id"), str("secret"), str("url"), str("expiresIn").toIntOrNull() ?: 600)
    }

    /** TV: waits for the phone. True once signed in; false when refused or expired. */
    suspend fun finishPairing(p: Pairing): Boolean {
        val until = System.currentTimeMillis() + p.expiresIn * 1000L
        while (System.currentTimeMillis() < until) {
            delay(2_000)
            val body = runCatching { postJson("/pair/poll", """{"id":"${p.id}","secret":"${p.secret}"}""") }.getOrNull() ?: continue
            val o = parseObject(body) ?: continue
            when ((o["status"] as? kotlinx.serialization.json.JsonPrimitive)?.content) {
                "approved" -> {
                    val token = (o["token"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return false
                    val a = auth ?: return false
                    beginSwitch()
                    try {
                        a.signInWithCustomToken(token).await()
                    } catch (e: Exception) {
                        Log.w(TAG, "custom token sign-in failed", e)
                        throw CloudException("ما قبل Firebase الدخول: ${e.message ?: "خطأ"}")
                    }
                    return true
                }
                "denied", "expired" -> return false
            }
        }
        return false
    }

    /** Phone: which device is asking (null when the link expired). */
    suspend fun pairingDevice(id: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            http.newCall(Request.Builder().url(settings.webUrl.value.trimEnd('/') + "/pair/info?id=" + id).build()).execute().use { res ->
                val o = parseObject(res.body?.string().orEmpty()) ?: return@use null
                if ((o["status"] as? kotlinx.serialization.json.JsonPrimitive)?.content != "pending") null
                else (o["device"] as? kotlinx.serialization.json.JsonPrimitive)?.content
            }
        }.getOrNull()
    }

    /** Phone: lets the device in to this account ([approve]) or refuses it. */
    suspend fun answerPairing(id: String, approve: Boolean) {
        val user = auth?.currentUser ?: throw CloudException("سجّل دخولك في هذا الجوال أول")
        val idToken = user.getIdToken(false).await().token ?: throw CloudException("ما قدرنا نتأكد من حسابك")
        val body = postJson("/pair/approve", """{"id":"$id","idToken":"$idToken","approve":$approve}""")
        val status = (parseObject(body)?.get("status") as? kotlinx.serialization.json.JsonPrimitive)?.content
        if (approve && status != "approved") throw CloudException("انتهت صلاحية الرمز، اطلب رمز جديد من التلفاز")
    }

    private suspend fun signInWithIdToken(idToken: String) {
        val a = auth ?: throw CloudException("إعدادات الحساب ما وصلت من موقعك بعد")
        try {
            a.signInWithCredential(GoogleAuthProvider.getCredential(idToken, null)).await()
        } catch (e: Exception) {
            Log.w(TAG, "Firebase sign-in failed", e)
            throw CloudException("ما قبل Firebase الدخول: ${e.message ?: "خطأ"}")
        }
    }

    fun signOut() {
        // Positions still waiting for their 10-second turn go out first.
        pendingHistory.keys.toList().forEach { key ->
            historyJobs.remove(key)?.cancel()
            sendHistory(key)
        }
        // This device stays in «أجهزتي» as a past device (marked signed-out), so it can be seen and removed later.
        userDoc()?.collection("devices")?.document(myDeviceId)?.update(mapOf("signedOut" to true, "lastSeen" to System.currentTimeMillis()))
        auth?.signOut()
        scope.launch {
            runCatching { androidx.credentials.CredentialManager.create(context).clearCredentialState(androidx.credentials.ClearCredentialStateRequest()) }
        }
    }

    // ---------- watch statistics ----------

    private var statsJob: Job? = null

    /** The counters change every few seconds while playing: upload at most once in a while. */
    private fun scheduleStatsPush() {
        if (userDoc() == null || statsJob?.isActive == true) return
        statsJob = scope.launch {
            delay(STATS_EVERY_MS)
            pushStats()
        }
    }

    private fun pushStats() {
        val s = stats ?: return
        val ref = userDoc()?.collection("stats")?.document(s.deviceId) ?: return
        ref.set(mapOf("json" to s.exportMine(), "updatedAt" to System.currentTimeMillis(), "device" to deviceName))
            .addOnFailureListener { Log.w(TAG, "stats push failed", it) }
    }

    // ---------- my devices ----------

    /** A device signed in to this account (it reports itself each time the app starts). */
    data class Device(val id: String, val name: String, val tv: Boolean, val lastSeen: Long, val since: Long, val mine: Boolean, val version: String?, val signedOut: Boolean = false)

    private val _devices = MutableStateFlow<List<Device>>(emptyList())
    /** «أجهزتي»: every device still signed in to this account, this one first. */
    val devices: StateFlow<List<Device>> = _devices.asStateFlow()

    private val myDeviceId: String by lazy {
        prefs.getString(KEY_DEVICE_ID, null) ?: java.util.UUID.randomUUID().toString().also { prefs.edit().putString(KEY_DEVICE_ID, it).apply() }
    }

    /** When this device signed in (its own clock): a sign-out sent from another device names this value, so it never hits a later sign-in. */
    private fun mySince(): Long = prefs.getLong(KEY_SIGNIN_AT, 0L).takeIf { it > 0 }
        ?: System.currentTimeMillis().also { prefs.edit().putLong(KEY_SIGNIN_AT, it).apply() }

    private fun pushDevice(base: com.google.firebase.firestore.DocumentReference) {
        val pm = context.packageManager
        val tv = pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK) || !pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TOUCHSCREEN)
        val data = mutableMapOf<String, Any>("name" to deviceName, "tv" to tv, "lastSeen" to System.currentTimeMillis(), "since" to mySince(),
            "version" to com.alyoushw.watchhub.BuildConfig.VERSION_NAME, "signedOut" to false)
        // Counts each new build this device opens (a download from the link or an update), once per build.
        val code = com.alyoushw.watchhub.BuildConfig.VERSION_CODE
        if (prefs.getInt(KEY_COUNTED_BUILD, 0) != code) {
            data["installs"] = com.google.firebase.firestore.FieldValue.increment(1)
            prefs.edit().putInt(KEY_COUNTED_BUILD, code).apply()
        }
        base.collection("devices").document(myDeviceId).set(
            data,
            SetOptions.merge(),
        ).addOnFailureListener { Log.w(TAG, "device push failed", it) }
        // Once this device has signed in, it may be signed back in remotely from «أجهزتي».
        prefs.edit().putBoolean(KEY_RELOGIN, true).apply()
    }

    /** Phone: signs a past (signed-out) device back into this account remotely — no QR on it. */
    suspend fun reloginDevice(d: Device) {
        val user = auth?.currentUser ?: throw CloudException("سجّل دخولك في هذا الجوال أول")
        val idToken = user.getIdToken(false).await().token ?: throw CloudException("ما قدرنا نتأكد من حسابك")
        // The account name travels with the grant so the target device can show it on its accept/reject prompt.
        val nameJson = kotlinx.serialization.json.JsonPrimitive((user.displayName ?: user.email ?: "").take(80))
        val body = postJson("/relogin/grant", """{"idToken":"$idToken","deviceId":"${d.id}","name":$nameJson}""")
        val status = (parseObject(body)?.get("status") as? kotlinx.serialization.json.JsonPrimitive)?.content
        if (status != "ok") throw CloudException(
            if (status == "not_configured") "الدخول عن بُعد غير مفعّل في موقعك (FIREBASE_SERVICE_ACCOUNT)"
            else "ما قدرنا نرسل الطلب، جرّب مرة ثانية",
        )
    }

    /** A re-login request waiting for «قبول/رفض» on this (target) device: the account name to show and the token. */
    data class PendingRelogin(val accountName: String, val token: String)
    private val _pendingRelogin = MutableStateFlow<PendingRelogin?>(null)
    val pendingRelogin: StateFlow<PendingRelogin?> = _pendingRelogin.asStateFlow()

    /** This device keeps asking whether the owner pressed «تسجيل دخول» for it; when they did, it shows a «قبول/رفض» prompt. */
    private var reloginJob: Job? = null
    private fun startReloginWatch() {
        if (reloginJob?.isActive == true) return
        reloginJob = scope.launch {
            while (true) {
                delay(15_000)
                // Only while the app is on screen: no asking every 15 s from the background.
                if (!com.alyoushw.watchhub.AppVisible.visible) continue
                val a = auth ?: continue
                if (a.currentUser != null || !prefs.getBoolean(KEY_RELOGIN, false) || config?.usable != true) continue
                if (_pendingRelogin.value != null) continue // a prompt is already showing; wait for the person
                val body = runCatching { postJson("/relogin/poll", """{"deviceId":"$myDeviceId"}""") }.getOrNull() ?: continue
                val obj = parseObject(body) ?: continue
                val token = (obj["token"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: continue
                val name = (obj["name"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
                _pendingRelogin.value = PendingRelogin(name, token)
            }
        }
    }

    /** «قبول» on this device: sign in with the granted token. */
    fun acceptRelogin() {
        val p = _pendingRelogin.value ?: return
        _pendingRelogin.value = null
        scope.launch { runCatching { auth?.signInWithCustomToken(p.token)?.await() }.onFailure { Log.w(TAG, "remote re-login failed", it) } }
    }

    /** «رفض» on this device: drop the request (the token was single-use and is already spent). */
    fun rejectRelogin() { _pendingRelogin.value = null }

    /** Ends [d]'s session: it signs out by itself as soon as it is online (this device: right now). */
    suspend fun signOutDevice(d: Device) {
        if (d.id == myDeviceId) { signOut(); return }
        userDoc()?.collection("devices")?.document(d.id)?.update("signOutFor", d.since)?.await()
            ?: throw CloudException("سجّل دخول أول")
    }

    /** Removes a device from «أجهزتي» entirely (a past, signed-out device). */
    suspend fun removeDevice(d: Device) {
        userDoc()?.collection("devices")?.document(d.id)?.delete()?.await() ?: throw CloudException("سجّل دخول أول")
    }

    /** Renames this device as it shows in «أجهزتي» (kept on this device and pushed to the account). */
    fun renameThisDevice(name: String) {
        val clean = name.trim().take(40)
        prefs.edit().putString(KEY_DEVICE_NAME, clean.ifBlank { null }).apply()
        userDoc()?.collection("devices")?.document(myDeviceId)?.update("name", deviceName)
    }

    /**
     * Renames ANY device on the account from any signed-in device. The name is stored in a separate
     * [displayName] field, so when that device next pushes its own name it does not overwrite this.
     */
    suspend fun renameDevice(d: Device, name: String) {
        val clean = name.trim().take(40)
        val ref = userDoc()?.collection("devices")?.document(d.id) ?: throw CloudException("سجّل دخول أول")
        if (d.id == myDeviceId) prefs.edit().putString(KEY_DEVICE_NAME, clean.ifBlank { null }).apply()
        if (clean.isBlank()) ref.update("displayName", com.google.firebase.firestore.FieldValue.delete()).await()
        else ref.update("displayName", clean).await()
    }

    // ---------- syncing ----------

    private fun userDoc() = uid?.let { db?.collection("users")?.document(it) }

    // ---------- admin (the owner's account only; Firestore rules enforce it too) ----------

    private val _openReports = MutableStateFlow(0)
    /** Problem reports nobody marked «تم» yet (the owner's account only). */
    val openReports: StateFlow<Int> = _openReports.asStateFlow()

    data class AdminUser(val uid: String, val email: String?, val name: String?, val lastSeen: Long, val device: String?, val photo: String? = null, val build: Int = 0, val version: String? = null)

    /** True for the owner's account. The real lock is in firestore.rules; this only shows the page. */
    val isAdmin: Boolean
        get() = (state.value as? State.SignedIn)?.email.equals(ADMIN_EMAIL, ignoreCase = true)

    /** Every person who opened the app since profiles were added, newest first. */
    suspend fun adminUsers(): List<AdminUser> {
        val docs = db?.collection("users")?.get()?.await()?.documents.orEmpty()
        return docs.mapNotNull { d ->
            if (d.getString("email") == null && d.getLong("lastSeen") == null) return@mapNotNull null
            val (b, v) = newestBuild(d)
            AdminUser(d.id, d.getString("email"), d.getString("name"), d.getLong("lastSeen") ?: 0, d.getString("device"), d.getString("photo"), b, v)
        }.sortedByDescending { it.lastSeen }
    }

    /** One signed-in device of a person, as it reported itself (name, TV or not, app version, last use). */
    data class AdminDevice(val email: String?, val person: String?, val device: String, val tv: Boolean, val version: String?, val lastSeen: Long, val installs: Int = 0)

    /** Every device of [users] (each person's «أجهزتي» list), for the owner's page. */
    suspend fun adminDevices(users: List<AdminUser>): List<AdminDevice> = kotlinx.coroutines.coroutineScope {
        val base = db ?: return@coroutineScope emptyList()
        users.map { u ->
            async {
                try {
                    base.collection("users").document(u.uid).collection("devices").get().await().documents.map { d ->
                        AdminDevice(u.email, u.name, d.getString("name")?.takeIf { it.isNotBlank() } ?: "غير معروف",
                            d.getBoolean("tv") == true, d.getString("version"), d.getLong("lastSeen") ?: 0, d.getLong("installs")?.toInt() ?: 0)
                    }
                } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { emptyList() }
            }
        }.awaitAll().flatten()
    }

    /** The newest build among a person's devices (and its version name), not just the device that wrote last. */
    private fun newestBuild(d: com.google.firebase.firestore.DocumentSnapshot): Pair<Int, String?> {
        val builds = (d.get("builds") as? Map<*, *>).orEmpty()
        val versions = (d.get("versions") as? Map<*, *>).orEmpty()
        val top = builds.entries.maxByOrNull { (it.value as? Number)?.toInt() ?: 0 }
        val own = d.getLong("build")?.toInt() ?: 0
        val topBuild = (top?.value as? Number)?.toInt() ?: 0
        return if (topBuild > own) topBuild to (versions[top?.key] as? String) else own to d.getString("version")
    }

    /** One person's history as they see it (newest first, removed entries left out). */
    suspend fun adminHistory(uid: String): List<WatchEntry> {
        val docs = db?.collection("users")?.document(uid)?.collection("history")?.get()?.await()?.documents.orEmpty()
        return docs.filter { it.getBoolean("deleted") != true }.mapNotNull { it.toEntry() }.sortedByDescending { it.updatedAt }
    }

    /** Everything in one person's account except the history, as it is stored. */
    data class AdminProfile(
        val list: List<WatchItem>,
        val accounts: List<XtreamAccount>,
        val koraUrl: String?,
        val vipUser: String?,
        val vipPass: String?,
        val devices: List<String>,
        val byKind: Map<String, Long>,
        val topTitles: List<Pair<String, Long>>,
        val finished: Int,
    )

    suspend fun adminProfile(uid: String): AdminProfile {
        val base = db?.collection("users")?.document(uid) ?: error("no db")
        val list = base.collection("watchlist").get().await().documents
            .filter { it.getBoolean("deleted") != true }.mapNotNull { it.toWatchItem() }
            .sortedByDescending { it.updatedAt }
        val accounts = runCatching { base.collection("meta").document("xtream").get().await().toAccounts() }.getOrDefault(emptyList())
        val kora = runCatching { base.collection("meta").document("kora").get().await() }.getOrNull()
        val m = java.time.YearMonth.now().toString()
        val kinds = mutableMapOf<String, Long>()
        val titles = mutableMapOf<String, Long>()
        val done = mutableSetOf<String>()
        val devices = mutableListOf<String>()
        base.collection("stats").get().await().documents.forEach { d ->
            d.getString("device")?.let { devices += it }
            val month = runCatching { org.json.JSONObject(d.getString("json").orEmpty()).optJSONObject(m) }.getOrNull() ?: return@forEach
            month.optJSONObject("kind")?.let { o -> o.keys().forEach { k -> kinds.merge(k, o.optLong(k), Long::plus) } }
            month.optJSONObject("title")?.let { o -> o.keys().forEach { k -> titles.merge(k, o.optLong(k), Long::plus) } }
            month.optJSONArray("done")?.let { arr -> for (i in 0 until arr.length()) done += arr.optString(i) }
        }
        return AdminProfile(
            list, accounts, kora?.getString("url"), kora?.getString("vipUser"), kora?.getString("vipPass"), devices.distinct(),
            kinds, titles.entries.sortedByDescending { it.value }.take(5).map { it.key to it.value }, done.size,
        )
    }

    /** Replaces that person's IPTV accounts (their devices take the new list on the next sync). */
    suspend fun adminSetAccounts(uid: String, accounts: List<XtreamAccount>) {
        val ref = db?.collection("users")?.document(uid)?.collection("meta")?.document("xtream") ?: error("no db")
        val clean = accounts.map { a ->
            val host = XtreamApi.normalizeHost(a.host.trim()); val user = a.username.trim()
            a.copy(host = host, username = user, password = a.password.trim(), name = a.name.trim(), id = XtreamAccount.stableId(host, user))
        }.distinctBy { it.id }
        ref.set(mapOf("accounts" to clean.map { it.toMap() }, "updatedAt" to System.currentTimeMillis())).await()
    }

    /** Removes entries from that person's account (their devices drop them on the next sync). */
    suspend fun adminRemove(uid: String, keys: List<String>) {
        val col = db?.collection("users")?.document(uid)?.collection("history") ?: return
        val at = System.currentTimeMillis()
        keys.forEach { col.document(docId(it)).set(mapOf("key" to it, "deleted" to true, "updatedAt" to at)).await() }
    }

    // ---- problem reports (anyone signed in sends; only the owner reads)

    data class Report(val id: String, val uid: String, val email: String?, val name: String?, val text: String,
        val problem: String?, val device: String?, val version: String?, val at: Long, val done: Boolean,
        val place: String? = null, val targetType: String? = null, val targetId: Int? = null)

    /** The last playback failure on this device, attached to the next report so nobody has to describe it. */
    fun noteProblem(text: String) {
        prefs.edit().putString("last_problem", text).putLong("last_problem_at", System.currentTimeMillis()).apply()
    }

    fun lastProblem(): String? {
        val at = prefs.getLong("last_problem_at", 0)
        return prefs.getString("last_problem", null)?.takeIf { System.currentTimeMillis() - at < 24 * 3600_000 }
    }

    suspend fun sendReport(text: String, withProblem: Boolean, place: String? = null, targetType: String? = null, targetId: Int? = null) {
        val u = auth?.currentUser ?: throw CloudException("سجّل دخولك أول عشان توصل رسالتك")
        val col = db?.collection("reports") ?: throw CloudException("الخدمة مب جاهزة")
        col.add(mapOf(
            "uid" to u.uid, "email" to u.email, "name" to u.displayName, "text" to text.trim(),
            "problem" to if (withProblem) lastProblem() else null,
            "device" to deviceName, "version" to com.alyoushw.watchhub.BuildConfig.VERSION_NAME,
            "at" to System.currentTimeMillis(), "done" to false,
            "place" to place, "targetType" to targetType, "targetId" to targetId,
        )).await()
    }

    suspend fun adminReports(): List<Report> =
        db?.collection("reports")?.get()?.await()?.documents.orEmpty().map { d ->
            Report(d.id, d.getString("uid").orEmpty(), d.getString("email"), d.getString("name"), d.getString("text").orEmpty(),
                d.getString("problem"), d.getString("device"), d.getString("version"), d.getLong("at") ?: 0, d.getBoolean("done") == true,
                d.getString("place"), d.getString("targetType"), d.getLong("targetId")?.toInt())
        }.sortedByDescending { it.at }

    /** One crash or forced close of a device, for the owner's «الأعطال» tab. */
    data class AdminCrash(val email: String?, val person: String?, val device: String, val version: String?, val tv: Boolean, val kind: String, val text: String, val at: Long)

    /**
     * Sends this device's last crash (written by the app's crash catcher) and, on Android 11+, the times the system
     * closed the app (froze, out of memory, internal error) to the person's own account, once each.
     */
    private fun pushProblems(base: com.google.firebase.firestore.DocumentReference) {
        val pm = context.packageManager
        val tv = pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK) || !pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TOUCHSCREEN)
        val col = base.collection("crashes")
        fun send(kind: String, text: String, at: Long) {
            val safe = text.replace(Regex("https?://\\S+", RegexOption.IGNORE_CASE), "[link]").take(4000)
            col.document("${myDeviceId.take(12)}_$at").set(mapOf("kind" to kind, "text" to safe, "at" to at, "device" to deviceName, "tv" to tv,
                "version" to com.alyoushw.watchhub.BuildConfig.VERSION_NAME))
                .addOnFailureListener { Log.w(TAG, "crash push failed", it) }
        }
        val f = java.io.File(context.filesDir, "last_crash.txt")
        if (f.exists() && prefs.getLong(KEY_CRASH_CLOUD, 0L) != f.lastModified()) {
            send(CrashInfo.CRASH, f.readText(), f.lastModified())
            prefs.edit().putLong(KEY_CRASH_CLOUD, f.lastModified()).apply()
        }
        ExitReports.read(context, "cloud").forEach { send(it.kind, it.text, it.at) }
    }

    /** Every person's recent crashes (newest 15 each), for the owner's page. */
    suspend fun adminCrashes(users: List<AdminUser>): List<AdminCrash> = kotlinx.coroutines.coroutineScope {
        val base = db ?: return@coroutineScope emptyList()
        users.map { u ->
            async {
                try {
                    base.collection("users").document(u.uid).collection("crashes")
                        .orderBy("at", com.google.firebase.firestore.Query.Direction.DESCENDING).limit(15).get().await().documents.map { d ->
                            AdminCrash(u.email, u.name, d.getString("device")?.takeIf { it.isNotBlank() } ?: "غير معروف", d.getString("version"),
                                d.getBoolean("tv") == true, d.getString("kind") ?: CrashInfo.CRASH, d.getString("text").orEmpty(), d.getLong("at") ?: 0)
                        }
                } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { emptyList() }
            }
        }.awaitAll().flatten()
    }

    /** Crashes the site got from devices with no account (kept in memory there, the last 50). */
    suspend fun siteCrashes(): List<AdminCrash> = try {
        val arr = kotlinx.serialization.json.Json.parseToJsonElement(getText("/crash/list")) as? kotlinx.serialization.json.JsonArray
        arr.orEmpty().mapNotNull { el ->
            val o = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            fun str(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content
            val (kind, text) = CrashInfo.untag(str("text").orEmpty())
            AdminCrash(null, null, str("device")?.substringBefore(" · ")?.takeIf { it.isNotBlank() } ?: "غير معروف", str("version"), false,
                kind, text, str("at")?.toLongOrNull() ?: 0)
        }
    } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { emptyList() }

    suspend fun adminReportDone(id: String, done: Boolean) { db?.collection("reports")?.document(id)?.update("done", done)?.await() }
    suspend fun adminReportDelete(id: String) { db?.collection("reports")?.document(id)?.delete()?.await() }

    private fun pushProfile(base: com.google.firebase.firestore.DocumentReference) {
        val u = auth?.currentUser ?: return
        base.set(
            mapOf("email" to u.email, "name" to u.displayName, "lastSeen" to System.currentTimeMillis(), "device" to deviceName, "photo" to u.photoUrl?.toString(),
                "build" to com.alyoushw.watchhub.BuildConfig.VERSION_CODE, "version" to com.alyoushw.watchhub.BuildConfig.VERSION_NAME,
                // Each device's own build too: a person's old TV no longer hides the phone they already updated.
                "builds" to mapOf(myDeviceId to com.alyoushw.watchhub.BuildConfig.VERSION_CODE),
                "versions" to mapOf(myDeviceId to com.alyoushw.watchhub.BuildConfig.VERSION_NAME)),
            SetOptions.merge(),
        ).addOnFailureListener { Log.w(TAG, "profile push failed", it) }
    }

    private fun startSyncing(uid: String) {
        stopListening()
        val base = db?.collection("users")?.document(uid) ?: return
        pushProfile(base)
        pushDevice(base)
        Thread { runCatching { pushProblems(base) } }.start()
        scope.launch {
            // The account PIN comes first, before the long first sync, so a protected account is locked at once.
            runCatching {
                val h = base.collection("meta").document("pin").get().await().getString("hash")?.takeIf { it.isNotBlank() }
                if (this@CloudSync.uid == uid) {
                    prefs.edit().apply { if (h == null) remove("pin_$uid") else putString("pin_$uid", h) }.apply()
                    _pinHash.value = h
                }
            }
            // The first meeting gets at most 20 seconds: after that the live link starts anyway, so a slow
            // or stuck first sync never leaves this device without instant updates from the others.
            // Once per account on this device: the whole history again (account switches before this fix left it empty here).
            if (!prefs.getBoolean("hist_refetch_1_$uid", false)) prefs.edit().remove("hist_since_$uid").putBoolean("hist_refetch_1_$uid", true).commit()
            if (withTimeoutOrNull(20_000) { firstSync(base) } == null) Log.w(TAG, "first sync slow: live link started anyway")
            if (this@CloudSync.uid != uid) return@launch
            // 2) From now on, every change from another device arrives within a second or so.
            startLive(base, uid)
        }
    }

    private suspend fun firstSync(base: com.google.firebase.firestore.DocumentReference) {
            try {
                // 1) First meeting: send what only this device has (or has newer), take the rest.
                // Only what changed since this device last synced (the whole history every start used up the
                // free daily Firestore reads, and then nothing synced until the next day).
                val since = histSince(base.id)
                val q = if (since > 0) base.collection("history").whereGreaterThan("updatedAt", since - HIST_MARGIN_MS) else base.collection("history")
                mergeHistory(q.get().await().documents, since)
                mergeWatchlist(base.collection("watchlist").get().await().documents)
                if (alerts != null) runCatching { mergeAlerts(base.collection("alerts").get().await().documents) }
                    .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; Log.w(TAG, "alerts sync failed", it) }
                mergeXtream(base.collection("meta").document("xtream").get().await())
                mergeKora(base.collection("meta").document("kora").get().await())
                mergeMatchPrefs(base.collection("meta").document("matches").get().await())
                runCatching { mergeHiddenChannels(base.collection("meta").document("hiddenChannels").get().await()) }
                    .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; Log.w(TAG, "hidden channels sync failed", it) }
                runCatching { mergeChannels(base.collection("meta").document("channels").get().await()) }
                    .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; Log.w(TAG, "channels sync failed", it) }
                applyMarks(base.collection("meta").document("seriesMarks").get().await())
                marks?.seriesKeys()?.takeIf { it.isNotEmpty() }?.let(::pushMarks)
                history.mergeHidden(hiddenOf(base.collection("meta").document("continueHidden").get().await()))
                history.continueHidden.value.takeIf { it.isNotEmpty() }?.let(::pushHidden)
                recommender?.let { rec ->
                    rec.mergeDismissed(hiddenOf(base.collection("meta").document("dismissed").get().await()).keys)
                    rec.dismissedKeys().takeIf { it.isNotEmpty() }?.let(::pushDismissed)
                }
                _lastSync.value = System.currentTimeMillis()
            } catch (e: Exception) {
                Log.w(TAG, "first sync failed", e)
            }
    }

    private fun startLive(base: com.google.firebase.firestore.DocumentReference, uid: String) {
            pushStats()
            // Every two minutes (a read each time counts against the free daily quota) the account list is also read from the server: it catches anything the live link missed,
            // and the «last update» time of the sync stays the real, current time.
            heartbeatJob?.cancel()
            heartbeatJob = scope.launch {
                while (true) {
                    delay(HEARTBEAT_MS)
                    if (this@CloudSync.uid != uid) break
                    if (!com.alyoushw.watchhub.AppVisible.visible) continue
                    try {
                        applyXtreamDoc(base.collection("meta").document("xtream").get(com.google.firebase.firestore.Source.SERVER).await())
                        _lastSync.value = System.currentTimeMillis()
                    } catch (_: Exception) { /* offline: try again next time */ }
                }
            }
            if (isAdmin) {
                runCatching { AdminReportsWorker.schedule(context) }
                // The owner is told inside the app when someone sends a problem report.
                val startedAt = System.currentTimeMillis()
                listeners += db?.collection("reports")?.whereEqualTo("done", false)?.addSnapshotListener { snap, e ->
                    if (e != null || snap == null) return@addSnapshotListener
                    _openReports.value = snap.size()
                    val fresh = snap.documentChanges.count {
                        it.type == com.google.firebase.firestore.DocumentChange.Type.ADDED && (it.document.getLong("at") ?: 0) > startedAt - 5_000
                    }
                    if (fresh > 0) android.widget.Toast.makeText(context, "📨 وصلك بلاغ جديد من مستخدم (لوحة المدير)", android.widget.Toast.LENGTH_LONG).show()
                }.let { listOfNotNull(it) }.orEmpty()
                // The owner hears when someone opens a newer build (each person's profile carries its build number).
                val builds = mutableMapOf<String, Int>()
                listeners += db?.collection("users")?.addSnapshotListener { snap, e ->
                    if (e != null || snap == null) return@addSnapshotListener
                    snap.documentChanges.forEach { c ->
                        val d = c.document
                        val (b, v) = newestBuild(d)
                        val before = builds[d.id]
                        if (before == null || b > before) builds[d.id] = b
                        if (before != null && b > before && d.id != uid) {
                            val who = d.getString("name")?.takeIf { it.isNotBlank() } ?: d.getString("email") ?: "مستخدم"
                            android.widget.Toast.makeText(context, "📲 $who حدّث التطبيق (نسخة ${v ?: b})", android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                }.let { listOfNotNull(it) }.orEmpty()
            }
            listeners += base.collection("devices").addSnapshotListener { snap, e ->
                if (e != null || snap == null) return@addSnapshotListener
                val since = mySince()
                // Signed out from another device: this one ends its session too.
                snap.documents.firstOrNull { it.id == myDeviceId }?.let { d ->
                    if (d.getLong("signOutFor") == since) { scope.launch(Dispatchers.Main) { signOut() }; return@addSnapshotListener }
                }
                _devices.value = snap.documents.map { d ->
                        val out = d.getBoolean("signedOut") == true || (d.id != myDeviceId && d.getLong("signOutFor") != null && d.getLong("signOutFor") == d.getLong("since"))
                        // A name set from «أجهزتي» (any device) is kept in displayName, so the device's own push never overwrites it.
                        val shown = (d.getString("displayName")?.takeIf { it.isNotBlank() } ?: d.getString("name")).orEmpty().ifBlank { "جهاز" }
                        Device(d.id, shown, d.getBoolean("tv") == true, d.getLong("lastSeen") ?: 0,
                            d.getLong("since") ?: 0, d.id == myDeviceId, d.getString("version"), out)
                    }.sortedWith(compareByDescending<Device> { it.mine }.thenBy { it.signedOut }.thenByDescending { it.lastSeen })
            }
            listeners += base.collection("stats").addSnapshotListener { snap, e ->
                if (e != null || snap == null) return@addSnapshotListener
                snap.documentChanges.forEach { change ->
                    val id = change.document.id
                    if (change.type == com.google.firebase.firestore.DocumentChange.Type.REMOVED) stats?.setRemote(id, null)
                    else stats?.setRemote(id, change.document.getString("json"))
                }
            }
            val liveFrom = histSince(uid).let { if (it > 0) it - HIST_MARGIN_MS else System.currentTimeMillis() - HIST_MARGIN_MS }
            listeners += base.collection("history").whereGreaterThan("updatedAt", liveFrom).addSnapshotListener { snap, e ->
                if (e != null || snap == null || snap.metadata.hasPendingWrites()) return@addSnapshotListener
                var any = false
                snap.documentChanges.forEach { any = applyHistoryDoc(it.document) || any }
                if (any || !snap.metadata.isFromCache) _lastSync.value = System.currentTimeMillis()
            }
            listeners += base.collection("watchlist").addSnapshotListener { snap, e ->
                if (e != null || snap == null || snap.metadata.hasPendingWrites()) return@addSnapshotListener
                scope.launch { snap.documentChanges.forEach { applyWatchDoc(it.document) } }
                _lastSync.value = System.currentTimeMillis()
            }
            listeners += base.collection("alerts").addSnapshotListener { snap, e ->
                if (e != null || snap == null || snap.metadata.hasPendingWrites()) return@addSnapshotListener
                scope.launch(Dispatchers.IO) { snap.documentChanges.forEach { runCatching { applyAlertDoc(it.document) } } }
            }
            listeners += base.collection("meta").document("xtream").addSnapshotListener { snap, e ->
                if (e != null || snap == null || snap.metadata.hasPendingWrites()) return@addSnapshotListener
                applyXtreamDoc(snap)
            }
            listeners += base.collection("meta").document("pin").addSnapshotListener { snap, e ->
                if (e != null || snap == null) return@addSnapshotListener
                val h = snap.getString("hash")?.takeIf { it.isNotBlank() }
                prefs.edit().apply { if (h == null) remove("pin_$uid") else putString("pin_$uid", h) }.apply()
                _pinHash.value = h
            }
            listeners += base.collection("meta").document("continueHidden").addSnapshotListener { snap, e ->
                if (e != null || snap == null || snap.metadata.hasPendingWrites()) return@addSnapshotListener
                history.mergeHidden(hiddenOf(snap))
            }
            listeners += base.collection("meta").document("dismissed").addSnapshotListener { snap, e ->
                if (e != null || snap == null || snap.metadata.hasPendingWrites()) return@addSnapshotListener
                recommender?.mergeDismissed(hiddenOf(snap).keys)
            }
            listeners += base.collection("meta").document("kora").addSnapshotListener { snap, e ->
                if (e != null || snap == null || snap.metadata.hasPendingWrites()) return@addSnapshotListener
                applyKora(snap)
            }
            listeners += base.collection("meta").document("matches").addSnapshotListener { snap, e ->
                if (e != null || snap == null || snap.metadata.hasPendingWrites()) return@addSnapshotListener
                applyMatchPrefs(snap)
            }
            listeners += base.collection("meta").document("channels").addSnapshotListener { snap, e ->
                if (e != null || snap == null || snap.metadata.hasPendingWrites()) return@addSnapshotListener
                applyChannels(snap)
            }
            listeners += base.collection("meta").document("hiddenChannels").addSnapshotListener { snap, e ->
                if (e != null || snap == null || snap.metadata.hasPendingWrites()) return@addSnapshotListener
                applyHiddenChannels(snap)
            }
            listeners += base.collection("meta").document("seriesMarks").addSnapshotListener { snap, e ->
                if (e != null || snap == null || snap.metadata.hasPendingWrites()) return@addSnapshotListener
                applyMarks(snap)
            }
    }

    // Optional PIN of the signed-in account: its hash lives in users/<uid>/meta/pin, so it follows the account on every device.
    private val _pinHash = MutableStateFlow<String?>(null)
    val pinHash: StateFlow<String?> = _pinHash.asStateFlow()
    /** Accounts that signed in on this device before (kept after sign-out) for the «تبديل الحساب» list. */
    data class KnownAccount(val uid: String, val name: String?, val email: String?, val photo: String?)
    fun knownAccounts(): List<KnownAccount> = runCatching {
        val a = org.json.JSONArray(prefs.getString("known_accounts", "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            KnownAccount(o.getString("uid"), o.optString("name").ifBlank { null }, o.optString("email").ifBlank { null }, o.optString("photo").ifBlank { null })
        }
    }.getOrDefault(emptyList())
    private fun rememberAccount(user: FirebaseUser) {
        runCatching {
            val rest = knownAccounts().filter { it.uid != user.uid }
            val arr = org.json.JSONArray()
            (listOf(KnownAccount(user.uid, user.displayName, user.email, user.photoUrl?.toString())) + rest).take(8).forEach {
                arr.put(org.json.JSONObject().put("uid", it.uid).put("name", it.name ?: "").put("email", it.email ?: "").put("photo", it.photo ?: ""))
            }
            prefs.edit().putString("known_accounts", arr.toString()).apply()
        }
    }

    // Silent switching: each account gets a key from the server (once, while signed in); later the key brings it back without Google.
    private fun switchKeys(): org.json.JSONObject = runCatching { org.json.JSONObject(prefs.getString("switch_keys", "{}")) }.getOrDefault(org.json.JSONObject())
    fun hasSwitchKey(uid: String): Boolean = switchKeys().has(uid)
    private fun ensureSwitchKey(user: FirebaseUser) {
        if (hasSwitchKey(user.uid)) return
        scope.launch {
            runCatching {
                val idToken = user.getIdToken(false).await().token ?: return@runCatching
                val body = postJson("/switch/issue", """{"idToken":${kotlinx.serialization.json.JsonPrimitive(idToken)}}""")
                val o = parseObject(body) ?: return@runCatching
                val key = (o["key"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return@runCatching
                prefs.edit().putString("switch_keys", switchKeys().put(user.uid, key).toString()).apply()
            }
        }
    }
    /** The account we were in before switching, so a cancelled PIN can go back to it. */
    private var prevUid: String? = null
    /** Any sign-in from inside an account: remember where we came from, and ask the PIN of the account we land on. */
    private fun beginSwitch() {
        prevUid = uid
        prefs.edit().remove("pin_ok").apply()
    }
    /** Signs in to a known account without Google. False when this account has no key yet (or the server is older). */
    suspend fun switchToKnown(uid: String): Boolean {
        prevUid = this.uid
        return signInKnown(uid, null)
    }
    private suspend fun signInKnown(uid: String, verifiedUid: String?): Boolean {
        val key = switchKeys().optString(uid).ifBlank { return false }
        val a = auth ?: return false
        val body = runCatching { postJson("/switch/redeem", """{"uid":${kotlinx.serialization.json.JsonPrimitive(uid)},"key":${kotlinx.serialization.json.JsonPrimitive(key)}}""") }.getOrNull() ?: return false
        val token = (parseObject(body)?.get("token") as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return false
        // Positions still waiting for their 10-second turn go out first; the PIN of the account we land on is asked unless we are going back.
        pendingHistory.keys.toList().forEach { k -> historyJobs.remove(k)?.cancel(); sendHistory(k) }
        prefs.edit().apply { if (verifiedUid == null) remove("pin_ok") else putString("pin_ok", verifiedUid) }.apply()
        return runCatching { a.signInWithCustomToken(token).await() }.isSuccess
    }
    /** The PIN of the account we just entered was cancelled or wrong: back to the account we came from (guest when there is none). */
    suspend fun cancelPinEntry() {
        val back = prevUid
        prevUid = null
        if (back != null && hasSwitchKey(back) && signInKnown(back, back)) return
        signOut()
    }

    private val _verified = MutableStateFlow(false)
    /** True once the PIN was typed on this device for the signed-in account (kept across restarts until sign-out). */
    val pinVerified: StateFlow<Boolean> = _verified.asStateFlow()
    fun markPinVerified() { prevUid = null; prefs.edit().putString("pin_ok", uid).apply(); _verified.value = true }
    private fun hashPin(pin: String) = java.security.MessageDigest.getInstance("SHA-256").digest("wh|$uid|$pin".toByteArray()).joinToString("") { "%02x".format(it) }
    /** True when the account has a PIN (also from the saved copy while offline). */
    fun hasPin(): Boolean = (_pinHash.value ?: uid?.let { prefs.getString("pin_$it", null) }) != null
    fun checkPin(pin: String): Boolean {
        val h = _pinHash.value ?: uid?.let { prefs.getString("pin_$it", null) } ?: return true
        return h == hashPin(pin)
    }
    /** Set (or with null remove) the account PIN for every device. */
    fun setPin(pin: String?) {
        val ref = userDoc()?.collection("meta")?.document("pin") ?: return
        val h = pin?.takeIf { it.isNotEmpty() }?.let { hashPin(it) }
        prefs.edit().apply { if (h == null) remove("pin_$uid") else putString("pin_$uid", h) }.apply()
        _pinHash.value = h
        if (h != null) markPinVerified()
        if (h == null) ref.delete() else ref.set(mapOf("hash" to h, "pin" to pin))
    }

    /** Admin: the account's PIN as typed by its owner (null = none). */
    suspend fun adminGetPin(uid: String): String? =
        db?.collection("users")?.document(uid)?.collection("meta")?.document("pin")?.get()?.await()?.getString("pin")
    /** Admin: change (or with null/blank remove) that account's PIN; its devices follow on their own. */
    suspend fun adminSetPin(uid: String, pin: String?) {
        val ref = db?.collection("users")?.document(uid)?.collection("meta")?.document("pin") ?: error("no db")
        val clean = pin?.filter { it.isDigit() }?.takeIf { it.length == 4 }
        if (clean == null) ref.delete().await()
        else ref.set(mapOf("hash" to java.security.MessageDigest.getInstance("SHA-256").digest("wh|$uid|$clean".toByteArray()).joinToString("") { "%02x".format(it) }, "pin" to clean)).await()
    }
    /** The owner forgot the PIN: a report reaches the admin page, who can see or reset it. */
    suspend fun forgotPin() = sendReport("نسيت الرقم السري لحسابي — أبغى أعرفه أو يتلغى", withProblem = false, place = "pin")

    private var heartbeatJob: Job? = null

    private fun stopListening() {
        heartbeatJob?.cancel()
        listeners.forEach { it.remove() }
        listeners.clear()
        pendingHistory.clear()
        historyJobs.values.forEach { it.cancel() }
        historyJobs.clear()
    }

    // ---- history

    private fun docId(key: String) = key.replace('/', '_')

    /** Set once the recommender exists: its «مو لي» list is synced like the removals below. */
    var recommender: Recommender? = null
        set(value) {
            field = value
            value?.onDismiss = { key -> pushDismissed(setOf(key)) }
        }

    /** Set once the «نبّهني» bells exist: switching a bell on/off follows the account on every device. */
    var alerts: TitleAlerts? = null
        set(value) {
            field = value
            value?.onPush = { key, alert, at -> pushAlert(key, alert, at) }
        }

    private fun pushAlert(key: String, alert: TitleAlerts.Alert?, at: Long) {
        val ref = userDoc()?.collection("alerts")?.document(docId(key)) ?: return
        val data = if (alert == null) mapOf("key" to key, "deleted" to true, "updatedAt" to at)
        else mapOf("key" to key, "type" to alert.type, "id" to alert.tmdbId, "title" to alert.title, "updatedAt" to at, "deleted" to false,
            "android" to json.encodeToString(TitleAlerts.Alert.serializer(), alert))
        ref.set(data).addOnFailureListener { Log.w(TAG, "alert push failed", it) }
    }

    /** One bell document from the account; anything this device knows that the account lacks is sent back. */
    private fun applyAlertDoc(doc: DocumentSnapshot) {
        val a = alerts ?: return
        val key = doc.getString("key") ?: return
        val at = doc.getLong("updatedAt") ?: return
        val remote = if (doc.getBoolean("deleted") == true) null
        else doc.getString("android")?.let { raw -> runCatching { json.decodeFromString(TitleAlerts.Alert.serializer(), raw) }.getOrNull() } ?: return
        if (!a.applyRemote(key, remote, at)) return
        val (on, off) = a.snapshot()
        on.firstOrNull { it.key == key }?.let { pushAlert(key, it, it.at) } ?: off[key]?.let { pushAlert(key, null, it) }
    }

    private fun mergeAlerts(remote: List<DocumentSnapshot>) {
        val a = alerts ?: return
        val seen = remote.mapNotNull { it.getString("key") }.toSet()
        remote.forEach { applyAlertDoc(it) }
        val (on, off) = a.snapshot()
        on.filter { it.key !in seen }.forEach { pushAlert(it.key, it, it.at) }
        off.filterKeys { it !in seen }.forEach { (key, at) -> pushAlert(key, null, at) }
    }

    /** Set once the player's learned marks exist, so intro/credits sync across devices. */
    var marks: com.alyoushw.watchhub.player.SeriesMarks? = null
        set(value) {
            field = value
            value?.onChange = { series -> pushMarks(setOf(series)) }
        }

    private fun pushMarks(series: Set<String>) {
        val m = marks ?: return
        val ref = userDoc()?.collection("meta")?.document("seriesMarks") ?: return
        val data = series.associate { s ->
            val r = m.record(s)
            hiddenField(s) to org.json.JSONObject(mapOf(
                "intro" to r.intro, "introAt" to r.introAt, "credits" to r.credits, "creditsAt" to r.creditsAt,
            )).toString()
        }
        if (data.isEmpty()) return
        scope.launch { runCatching { ref.set(data, SetOptions.merge()).await() }.onFailure { Log.w(TAG, "marks sync failed", it) } }
    }

    private fun applyMarks(doc: DocumentSnapshot) {
        val m = marks ?: return
        doc.data.orEmpty().forEach { (field, value) ->
            val series = runCatching { String(android.util.Base64.decode(field, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING)) }.getOrNull() ?: return@forEach
            val o = runCatching { org.json.JSONObject(value as String) }.getOrNull() ?: return@forEach
            m.applyRemote(series, o.optString("intro", null.toString()).takeIf { it != "null" && it.isNotBlank() },
                o.optLong("introAt"), o.optLong("credits", -1), o.optLong("creditsAt"))
        }
    }

    private fun applyKora(doc: DocumentSnapshot) {
        if (!doc.exists()) return
        doc.getString("url")?.let { settings.setKoraUrlFromCloud(it, doc.getLong("urlAt") ?: 0) }
        val vipUser = doc.getString("vipUser")
        if (vipUser != null) settings.setKoraVipFromCloud(vipUser, doc.getString("vipPass").orEmpty(), doc.getLong("vipAt") ?: 0)
    }

    private suspend fun mergeKora(doc: DocumentSnapshot) {
        applyKora(doc)
        // Send what this device has that the cloud is missing or older than.
        val urlNewer = settings.koraUrl.value.isNotBlank() && settings.koraUrlUpdatedAt > (doc.getLong("urlAt") ?: 0)
        val urlMissing = settings.koraUrl.value.isNotBlank() && doc.getString("url").isNullOrBlank()
        val vipNewer = settings.koraVipUser.value.isNotBlank() && settings.koraVipUpdatedAt > (doc.getLong("vipAt") ?: 0)
        val vipMissing = settings.koraVipUser.value.isNotBlank() && doc.getString("vipUser").isNullOrBlank()
        if (urlNewer || urlMissing || vipNewer || vipMissing) pushKora()
    }

    private fun applyMatchPrefs(doc: DocumentSnapshot) {
        if (!doc.exists()) return
        val at = doc.getLong("at") ?: return
        fun set(k: String) = doc.getString(k).orEmpty().split(',').filter { it.isNotBlank() }.toSet()
        settings.setMatchPrefsFromCloud(set("leagues"), set("teams"), at)
    }

    private fun mergeMatchPrefs(doc: DocumentSnapshot) {
        applyMatchPrefs(doc)
        val newer = settings.matchPrefsUpdatedAt > (doc.getLong("at") ?: 0)
        if (newer) pushMatchPrefs()
    }

    private fun applyHiddenChannels(doc: DocumentSnapshot) {
        if (!doc.exists()) return
        val at = doc.getLong("at") ?: return
        settings.setHiddenChannelsFromCloud(doc.getString("list").orEmpty().split('\n').filter { it.isNotBlank() }.toSet(), at)
    }

    private fun mergeHiddenChannels(doc: DocumentSnapshot) {
        applyHiddenChannels(doc)
        if (settings.hiddenChannelsAt > (doc.getLong("at") ?: 0)) pushHiddenChannels()
    }

    // ---- «قنواتي», starred channels and channel folders

    private fun channelsOf(doc: DocumentSnapshot): Map<String, String> =
        listOf("fav", "folders", "folderFav", "mine").associateWith { doc.getString(it).orEmpty() }

    private fun applyChannels(doc: DocumentSnapshot) {
        if (!doc.exists()) return
        val at = doc.getLong("at") ?: return
        settings.setChannelsFromCloud(channelsOf(doc), at)
    }

    /** First sync: the newer side wins; a device that never synced them joins its own to the account's. */
    private fun mergeChannels(doc: DocumentSnapshot) {
        val remoteAt = if (doc.exists()) doc.getLong("at") ?: 0 else 0
        when {
            settings.channelsAt == 0L && remoteAt > 0 -> { settings.joinChannelsFromCloud(channelsOf(doc)); pushChannels() }
            remoteAt > settings.channelsAt -> applyChannels(doc)
            settings.channelsAt > remoteAt -> pushChannels()
            remoteAt == 0L && settings.hasChannels() -> pushChannels()
        }
    }

    private fun pushChannels() {
        val ref = userDoc()?.collection("meta")?.document("channels") ?: return
        val at = settings.channelsAt.takeIf { it > 0 } ?: System.currentTimeMillis()
        val data: Map<String, Any> = settings.channelsBlob() + ("at" to at)
        scope.launch { runCatching { ref.set(data).await() }.onFailure { Log.w(TAG, "channels sync failed", it) } }
    }

    private fun pushHiddenChannels() {
        val ref = userDoc()?.collection("meta")?.document("hiddenChannels") ?: return
        val data = mapOf("list" to settings.hiddenChannels.value.joinToString("\n"), "at" to settings.hiddenChannelsAt)
        scope.launch { runCatching { ref.set(data).await() }.onFailure { Log.w(TAG, "hidden channels sync failed", it) } }
    }

    private fun pushMatchPrefs() {
        val ref = userDoc()?.collection("meta")?.document("matches") ?: return
        val data = mapOf(
            "leagues" to settings.matchLeagues.value.joinToString(","),
            "teams" to settings.matchTeams.value.joinToString(","),
            "at" to settings.matchPrefsUpdatedAt,
        )
        scope.launch { runCatching { ref.set(data).await() }.onFailure { Log.w(TAG, "match prefs sync failed", it) } }
    }

    private fun pushKora() {
        val ref = userDoc()?.collection("meta")?.document("kora") ?: return
        val data = buildMap<String, Any> {
            settings.koraUrl.value.takeIf { it.isNotBlank() }?.let { put("url", it); put("urlAt", settings.koraUrlUpdatedAt) }
            settings.koraVipUser.value.takeIf { it.isNotBlank() }?.let {
                put("vipUser", it); put("vipPass", settings.koraVipPass.value); put("vipAt", settings.koraVipUpdatedAt)
            }
        }
        if (data.isEmpty()) return
        scope.launch { runCatching { ref.set(data, SetOptions.merge()).await() }.onFailure { Log.w(TAG, "kora sync failed", it) } }
    }

    private fun pushDismissed(keys: Set<String>) {
        val ref = userDoc()?.collection("meta")?.document("dismissed") ?: return
        scope.launch {
            runCatching { ref.set(keys.associate { hiddenField(it) to System.currentTimeMillis() }, SetOptions.merge()).await() }
                .onFailure { Log.w(TAG, "dismissed sync failed", it) }
        }
    }

    // «تابع المشاهدة» removals: one document, field = base64 of the group key (keys hold ':' and '.'), value = when.
    private fun hiddenField(key: String) = android.util.Base64.encodeToString(key.toByteArray(), android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING)

    private fun hiddenOf(doc: DocumentSnapshot): Map<String, Long> = doc.data.orEmpty().mapNotNull { (field, value) ->
        val key = runCatching { String(android.util.Base64.decode(field, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING)) }.getOrNull()
        val at = (value as? Number)?.toLong()
        if (key == null || at == null) null else key to at
    }.toMap()

    private fun pushHidden(items: Map<String, Long>) {
        val ref = userDoc()?.collection("meta")?.document("continueHidden") ?: return
        scope.launch {
            runCatching { ref.set(items.entries.associate { hiddenField(it.key) to it.value }, SetOptions.merge()).await() }
                .onFailure { Log.w(TAG, "hidden sync failed", it) }
        }
    }

    private fun WatchEntry.toMap(): Map<String, Any?> = mapOf(
        "key" to key, "kind" to kind, "itemId" to itemId, "title" to title, "subtitle" to subtitle,
        "image" to image, "ext" to ext, "seriesId" to seriesId, "positionMs" to positionMs,
        "durationMs" to durationMs, "updatedAt" to updatedAt, "accountId" to accountId, "tmdbId" to tmdbId,
        "deleted" to false, "device" to deviceName,
        "animeRef" to animeRef?.let { json.encodeToString(AnimeEpisodeRef.serializer(), it) },
        "sourceRef" to sourceRef?.let { json.encodeToString(WatchSourceRef.serializer(), it) },
        "fourURef" to fourURef?.let { json.encodeToString(FourURef.serializer(), it) },
    )

    private fun DocumentSnapshot.toEntry(): WatchEntry? {
        val key = getString("key") ?: return null
        return WatchEntry(
            key = key,
            kind = getString("kind") ?: return null,
            itemId = getString("itemId") ?: return null,
            title = getString("title").orEmpty(),
            subtitle = getString("subtitle"),
            image = getString("image"),
            ext = getString("ext"),
            seriesId = getString("seriesId"),
            positionMs = getLong("positionMs") ?: 0,
            durationMs = getLong("durationMs") ?: 0,
            updatedAt = getLong("updatedAt") ?: 0,
            accountId = getString("accountId"),
            tmdbId = getLong("tmdbId")?.toInt(),
            fourURef = getString("fourURef")?.let { raw ->
                runCatching { json.decodeFromString(FourURef.serializer(), raw) }.getOrNull()
            },
            sourceRef = getString("sourceRef")?.let { raw ->
                runCatching { json.decodeFromString(WatchSourceRef.serializer(), raw) }.getOrNull()
            },
            animeRef = getString("animeRef")?.let { raw ->
                runCatching { json.decodeFromString(AnimeEpisodeRef.serializer(), raw) }.getOrNull()
            },
        )
    }

    private fun applyHistoryDoc(doc: DocumentSnapshot): Boolean {
        val key = doc.getString("key") ?: return false
        val at = doc.getLong("updatedAt") ?: return false
        noteHistStamp(at)
        return if (doc.getBoolean("deleted") == true) history.applyRemote(key, null, at)
        else history.applyRemote(key, doc.toEntry() ?: return false, at)
    }

    /** Newest history time this device has seen for the account; the next start asks only for what is newer. */
    private fun histSince(uid: String) = prefs.getLong("hist_since_$uid", 0L)
    private fun noteHistStamp(at: Long) {
        val u = uid ?: return
        if (at > histSince(u)) prefs.edit().putLong("hist_since_$u", minOf(at, System.currentTimeMillis() + HIST_MARGIN_MS)).apply()
    }

    private suspend fun mergeHistory(remote: List<DocumentSnapshot>, since: Long = 0L) {
        val byKey = remote.associateBy { it.getString("key") }
        remote.forEach { d -> d.getLong("updatedAt")?.let(::noteHistStamp) }
        // All the account's entries at once (one disk write, not one per entry).
        history.applyRemoteBatch(remote.mapNotNull { doc ->
            val key = doc.getString("key") ?: return@mapNotNull null
            val at = doc.getLong("updatedAt") ?: return@mapNotNull null
            if (doc.getBoolean("deleted") == true) Triple(key, null, at)
            else doc.toEntry()?.let { Triple(key, it, at) }
        })
        val base = userDoc() ?: return
        // With only the recent part of the account at hand, just what changed here since then goes up.
        history.entries.value.forEach { e ->
            val r = byKey[e.key]
            if (since > 0 && r == null && e.updatedAt <= since) return@forEach
            if (r == null || (r.getLong("updatedAt") ?: 0) < e.updatedAt) {
                base.collection("history").document(docId(e.key)).set(e.toMap())
            }
        }
        history.removedKeys().forEach { (key, at) ->
            val r = byKey[key]
            val push = if (r != null) r.getBoolean("deleted") != true && (r.getLong("updatedAt") ?: 0) < at else since > 0 && at > since
            if (push) {
                base.collection("history").document(docId(key)).set(mapOf("key" to key, "deleted" to true, "updatedAt" to at))
            }
        }
    }

    private val pendingHistory = mutableMapOf<String, Pair<WatchEntry?, Long?>>()
    private val historyJobs = mutableMapOf<String, Job>()
    private val lastHistoryPush = mutableMapOf<String, Long>()

    /**
     * Sends a history change. Starting, pausing, stopping and removing go out at once; the
     * player's periodic position saves go out at most every [PROGRESS_EVERY_MS] per title.
     */
    private fun pushHistory(entry: WatchEntry?, key: String, removedAt: Long?, important: Boolean) {
        if (userDoc() == null) return
        scope.launch {
            pendingHistory[key] = entry to removedAt
            val since = System.currentTimeMillis() - (lastHistoryPush[key] ?: 0)
            if (important || since >= PROGRESS_EVERY_MS) {
                historyJobs.remove(key)?.cancel()
                sendHistory(key)
            } else if (historyJobs[key]?.isActive != true) {
                historyJobs[key] = scope.launch {
                    delay(PROGRESS_EVERY_MS - since)
                    sendHistory(key)
                }
            }
        }
    }

    private fun sendHistory(key: String) {
        val (entry, removedAt) = pendingHistory.remove(key) ?: return
        val ref = userDoc()?.collection("history")?.document(docId(key)) ?: return
        lastHistoryPush[key] = System.currentTimeMillis()
        val data = entry?.toMap() ?: mapOf("key" to key, "deleted" to true, "updatedAt" to (removedAt ?: System.currentTimeMillis()))
        ref.set(data).addOnSuccessListener { _lastSync.value = System.currentTimeMillis() }
            .addOnFailureListener { Log.w(TAG, "history push failed", it) }
    }

    /**
     * Right before playing: the newest position from the account (another device may have
     * moved on in the last seconds). Waits at most [timeoutMs]; the local copy is used otherwise.
     */
    suspend fun refreshEntry(key: String, timeoutMs: Long = 2_000) {
        val ref = userDoc()?.collection("history")?.document(docId(key)) ?: return
        withTimeoutOrNull(timeoutMs) {
            runCatching { ref.get().await() }.getOrNull()?.takeIf { it.exists() }?.let { applyHistoryDoc(it) }
        }
    }

    // ---- watchlist

    private fun WatchItem.toMap(): Map<String, Any?> = mapOf(
        "key" to key,
        "type" to type.path,
        "id" to id,
        "title" to title,
        "poster" to posterPath,
        "status" to when (status) {
            WatchStatus.PLANNED -> "want"
            WatchStatus.WATCHING -> "watching"
            WatchStatus.DONE -> "done"
        },
        "progressSeason" to progress?.season,
        "progressEpisode" to progress?.episode,
        "addedAt" to addedAt,
        "updatedAt" to updatedAt,
        "deleted" to false,
        // Everything else this app keeps (seasons, links…), for other Android devices.
        "android" to json.encodeToString(WatchItem.serializer(), this),
    )

    private fun DocumentSnapshot.toWatchItem(): WatchItem? {
        val season = getLong("progressSeason")?.toInt()
        val episode = getLong("progressEpisode")?.toInt()
        val status = when (getString("status")) {
            "watching" -> WatchStatus.WATCHING
            "done" -> WatchStatus.DONE
            else -> WatchStatus.PLANNED
        }
        val progress = if (season != null && episode != null) EpisodeMark(season, episode) else null
        // The top-level fields are what every device edits (the web app only changes those),
        // so they win over the Android-only copy kept alongside.
        getString("android")?.let { raw ->
            runCatching { json.decodeFromString(WatchItem.serializer(), raw) }.getOrNull()?.let {
                return it.copy(status = status, progress = progress ?: it.progress, title = getString("title") ?: it.title)
            }
        }
        val type = MediaType.fromPath(getString("type")) ?: return null
        val id = getLong("id")?.toInt() ?: return null
        return WatchItem(
            id = id,
            type = type,
            title = getString("title").orEmpty(),
            posterPath = getString("poster"),
            status = status,
            progress = progress,
            addedAt = getLong("addedAt") ?: System.currentTimeMillis(),
        )
    }

    private suspend fun applyWatchDoc(doc: DocumentSnapshot) {
        val key = doc.getString("key") ?: return
        val at = doc.getLong("updatedAt") ?: return
        if (doc.getBoolean("deleted") == true) store.applyRemoteWatch(key, null, at)
        else store.applyRemoteWatch(key, doc.toWatchItem() ?: return, at)
    }

    private suspend fun mergeWatchlist(remote: List<DocumentSnapshot>) {
        val byKey = remote.associateBy { it.getString("key") }
        remote.forEach { applyWatchDoc(it) }
        val base = userDoc() ?: return
        val data = store.data.value
        data.watchlist.forEach { item ->
            val r = byKey[item.key]
            // Items from before syncing existed carry no time: use when they were added.
            val stamped = if (item.updatedAt == 0L) item.copy(updatedAt = item.addedAt) else item
            if (r == null || (r.getLong("updatedAt") ?: 0) < stamped.updatedAt) {
                base.collection("watchlist").document(docId(item.key)).set(stamped.toMap())
            }
        }
        data.removedWatch.forEach { (key, at) ->
            val r = byKey[key]
            if (r != null && r.getBoolean("deleted") != true && (r.getLong("updatedAt") ?: 0) < at) {
                base.collection("watchlist").document(docId(key)).set(mapOf("key" to key, "deleted" to true, "updatedAt" to at))
            }
        }
    }

    private fun pushWatch(item: WatchItem?, key: String, removedAt: Long?) {
        val ref = userDoc()?.collection("watchlist")?.document(docId(key)) ?: return
        val data = item?.toMap() ?: mapOf("key" to key, "deleted" to true, "updatedAt" to (removedAt ?: System.currentTimeMillis()))
        ref.set(data).addOnSuccessListener { _lastSync.value = System.currentTimeMillis() }
            .addOnFailureListener { Log.w(TAG, "watchlist push failed", it) }
    }

    // ---- Xtream accounts

    private fun XtreamAccount.toMap(): Map<String, Any?> =
        mapOf("id" to id, "name" to name, "host" to host, "user" to username, "pass" to password, "off" to off)

    @Suppress("UNCHECKED_CAST")
    private fun DocumentSnapshot.toAccounts(): List<XtreamAccount> =
        (get("accounts") as? List<Map<String, Any?>>).orEmpty().mapNotNull { m ->
            val host = m["host"] as? String ?: return@mapNotNull null
            val user = m["user"] as? String ?: return@mapNotNull null
            XtreamAccount(host, user, m["pass"] as? String ?: "", XtreamAccount.stableId(host, user), m["name"] as? String ?: "", m["off"] as? Boolean ?: false)
        }

    private fun applyXtreamDoc(doc: DocumentSnapshot) {
        if (!doc.exists()) return
        val at = doc.getLong("updatedAt") ?: return
        if (at <= settings.xtreamAccountsUpdatedAt) return
        settings.setXtreamAccountsFromCloud(doc.toAccounts(), at)
        _lastSync.value = System.currentTimeMillis()
    }

    private suspend fun mergeXtream(doc: DocumentSnapshot) {
        val remoteAt = if (doc.exists()) doc.getLong("updatedAt") ?: 0 else 0
        val local = settings.xtreamAccounts.value
        when {
            remoteAt > settings.xtreamAccountsUpdatedAt -> applyXtreamDoc(doc)
            local.isNotEmpty() -> {
                // Nothing newer in the account: send this device's list (stamped now if it never was).
                val at = settings.xtreamAccountsUpdatedAt.takeIf { it > 0 } ?: System.currentTimeMillis()
                userDoc()?.collection("meta")?.document("xtream")?.set(mapOf("accounts" to local.map { it.toMap() }, "updatedAt" to at), SetOptions.merge())?.await()
            }
        }
    }

    private fun pushXtream(list: List<XtreamAccount>, at: Long) {
        val ref = userDoc()?.collection("meta")?.document("xtream") ?: return
        ref.set(mapOf("accounts" to list.map { it.toMap() }, "updatedAt" to at))
            .addOnSuccessListener { _lastSync.value = System.currentTimeMillis() }
            .addOnFailureListener { Log.w(TAG, "xtream push failed", it) }
    }

    private companion object {
        const val TAG = "CloudSync"
        const val ADMIN_EMAIL = "alyoushw@gmail.com"
        const val APP_NAME = "watchhub"
        const val KEY_CONFIG = "config"
        const val KEY_PROFILE = "profile"
        const val STATS_EVERY_MS = 5 * 60_000L
        const val HEARTBEAT_MS = 2 * 60_000L
        const val HIST_MARGIN_MS = 60 * 60_000L
        const val KEY_DEVICE_ID = "deviceId"
        const val KEY_COUNTED_BUILD = "countedBuild"
        const val KEY_CRASH_CLOUD = "crashCloudAt"
        const val KEY_DEVICE_NAME = "deviceName"
        const val KEY_SIGNIN_AT = "signedInAt"
        const val KEY_RELOGIN = "reloginArmed"
        const val GUEST = "guest"
        const val PROGRESS_EVERY_MS = 60_000L
    }
}
