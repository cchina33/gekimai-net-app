@file:Suppress("DEPRECATION")
package com.miahina.ongekimai

import android.content.Context
import android.util.Base64
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.preference.PreferenceManager
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

// DataStoreの定義（破損時は空のPreferencesに復旧）
private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

class CredentialManager(context: Context) {

    private val appContext: Context = context.applicationContext

    companion object {
        private const val TAG = "CredentialManager"
        private const val TINK_KEYSET_NAME = "tink_keyset"
        private const val TINK_PREFS_NAME = "tink_prefs"
        private const val TINK_MASTER_KEY_URI = "android-keystore://tink_master_key"
        private const val LEGACY_PREFS_NAME = "secure_prefs"

        private val LEGACY_PLAINTEXT_KEYS = listOf(
            "sega_id",
            "sega_pass",
            "score_log_js",
            "chuni_bookmarklet_js"
        )

        private val cacheRef = AtomicReference<Preferences?>(null)
        private val collectorStarted = AtomicBoolean(false)
        private val migrationChecked = AtomicBoolean(false)
        private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val aeadLock = Any()
        @Volatile
        private var cachedAead: Aead? = null
    }

    private object PreferencesKeys {
        val SEGA_ID = stringPreferencesKey("sega_id")
        val SEGA_PASS = stringPreferencesKey("sega_pass")
        val COLOR_MODE = intPreferencesKey("color_mode")
        val DEFAULT_WEBVIEW = intPreferencesKey("default_webview")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val SCORE_LOG_JS = stringPreferencesKey("score_log_js")
        val CHUNI_BOOKMARKLET_JS = stringPreferencesKey("chuni_bookmarklet_js")
        val REMINDER_ENABLED = booleanPreferencesKey("reminder_enabled")
        val REMINDER_HOUR = intPreferencesKey("reminder_hour")
        val REMINDER_MINUTE = intPreferencesKey("reminder_minute")
        val INTIMACY_DATA = stringPreferencesKey("intimacy_data")
        val INTIMACY_GOAL = intPreferencesKey("intimacy_goal")
        val COPY_PASTE_ENABLED = booleanPreferencesKey("copy_paste_enabled")
        val MIGRATED = booleanPreferencesKey("migrated")
    }

    init {
        ensureCache()
        checkMigrationIfNeeded()
    }

    private fun ensureCache(): Preferences {
        cacheRef.get()?.let { return it }

        val loaded = try {
            runBlocking(Dispatchers.IO) {
                appContext.dataStore.data
                    .catch { e ->
                        if (e is IOException) {
                            Log.e(TAG, "Failed to read DataStore, falling back to empty", e)
                            emit(emptyPreferences())
                        } else {
                            throw e
                        }
                    }
                    .first()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error loading DataStore", e)
            emptyPreferences()
        }

        if (!cacheRef.compareAndSet(null, loaded)) {
            return cacheRef.get() ?: loaded
        }

        if (collectorStarted.compareAndSet(false, true)) {
            ioScope.launch {
                appContext.dataStore.data
                    .catch { e ->
                        Log.e(TAG, "DataStore observation error", e)
                        emit(cacheRef.get() ?: emptyPreferences())
                    }
                    .collect { prefs ->
                        cacheRef.set(prefs)
                    }
            }
        }
        return loaded
    }

    private fun getOrInitAead(): Aead? {
        cachedAead?.let { return it }
        synchronized(aeadLock) {
            cachedAead?.let { return it }
            val initialized = try {
                createAead()
            } catch (e: Exception) {
                if (e is GeneralSecurityException || e is IOException) {
                    Log.w(TAG, "Tink keyset corrupted or inaccessible, regenerating keyset", e)
                    try {
                        appContext.getSharedPreferences(TINK_PREFS_NAME, Context.MODE_PRIVATE)
                            .edit()
                            .clear()
                            .commit()
                        createAead()
                    } catch (retryError: Exception) {
                        Log.e(TAG, "Failed to recreate Tink keyset", retryError)
                        null
                    }
                } else {
                    Log.e(TAG, "Unexpected error initializing Tink", e)
                    null
                }
            }
            cachedAead = initialized
            return initialized
        }
    }

    private fun createAead(): Aead {
        AeadConfig.register()
        val keysetHandle = AndroidKeysetManager.Builder()
            .withSharedPref(appContext, TINK_KEYSET_NAME, TINK_PREFS_NAME)
            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
            .withMasterKeyUri(TINK_MASTER_KEY_URI)
            .build()
            .keysetHandle
        return keysetHandle.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }

    private fun checkMigrationIfNeeded() {
        if (!migrationChecked.compareAndSet(false, true)) return
        val isMigrated = ensureCache()[PreferencesKeys.MIGRATED] ?: false
        if (!isMigrated) {
            ioScope.launch {
                migrateFromEncryptedPrefs()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun migrateFromEncryptedPrefs() {
        val legacyFile = File(appContext.applicationInfo.dataDir, "shared_prefs/$LEGACY_PREFS_NAME.xml")
        if (!legacyFile.exists()) {
            editPrefs { it[PreferencesKeys.MIGRATED] = true }
            return
        }

        try {
            val mainKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()

            val oldPrefs = EncryptedSharedPreferences.create(
                appContext,
                LEGACY_PREFS_NAME,
                mainKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )

            val oldId = oldPrefs.getString("sega_id", "") ?: ""
            val oldPass = oldPrefs.getString("sega_pass", "") ?: ""
            val oldColorMode = oldPrefs.getInt("color_mode", 0)
            val oldBiometric = oldPrefs.getBoolean("biometric_enabled", false)
            val oldScoreLogJs = oldPrefs.getString("score_log_js", "") ?: ""
            val oldReminder = oldPrefs.getBoolean("reminder_enabled", true)
            val oldHour = oldPrefs.getInt("reminder_hour", 10)
            val oldMinute = oldPrefs.getInt("reminder_minute", 22)

            editPrefs { prefs ->
                if (oldId.isNotEmpty()) prefs[PreferencesKeys.SEGA_ID] = encrypt(oldId)
                if (oldPass.isNotEmpty()) prefs[PreferencesKeys.SEGA_PASS] = encrypt(oldPass)
                prefs[PreferencesKeys.COLOR_MODE] = oldColorMode
                prefs[PreferencesKeys.BIOMETRIC_ENABLED] = oldBiometric
                prefs[PreferencesKeys.SCORE_LOG_JS] = oldScoreLogJs
                prefs[PreferencesKeys.REMINDER_ENABLED] = oldReminder
                prefs[PreferencesKeys.REMINDER_HOUR] = oldHour
                prefs[PreferencesKeys.REMINDER_MINUTE] = oldMinute
                prefs[PreferencesKeys.MIGRATED] = true
            }
        } catch (e: Exception) {
            Log.e(TAG, "Migration from EncryptedSharedPreferences failed", e)
            editPrefs { it[PreferencesKeys.MIGRATED] = true }
        }
    }

    /**
     * 過去に PreferenceScreen が既定の SharedPreferences へ平文保存した認証情報・スクリプトを削除する。
     */
    fun clearLegacyPlaintextPreferences() {
        try {
            val defaultPrefs = PreferenceManager.getDefaultSharedPreferences(appContext)
            val editor = defaultPrefs.edit()
            var removed = false
            for (key in LEGACY_PLAINTEXT_KEYS) {
                if (defaultPrefs.contains(key)) {
                    editor.remove(key)
                    removed = true
                }
            }
            if (removed) {
                editor.apply()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to clear legacy plaintext preferences", e)
        }
    }

    // 暗号化/復号化
    private fun encrypt(value: String): String {
        if (value.isEmpty()) return ""
        val aead = getOrInitAead() ?: return ""
        return try {
            val encrypted = aead.encrypt(value.toByteArray(Charsets.UTF_8), null)
            Base64.encodeToString(encrypted, Base64.NO_WRAP)
        } catch (e: Exception) {
            Log.e(TAG, "Encryption failed", e)
            ""
        }
    }

    private fun decrypt(value: String): String {
        if (value.isEmpty()) return ""
        val aead = getOrInitAead() ?: return ""
        return try {
            val decoded = Base64.decode(value, Base64.DEFAULT)
            String(aead.decrypt(decoded, null), Charsets.UTF_8)
        } catch (e: Exception) {
            Log.e(TAG, "Decryption failed", e)
            ""
        }
    }

    private fun <T> getValue(key: Preferences.Key<T>, defaultValue: T): T {
        return ensureCache()[key] ?: defaultValue
    }

    private fun <T> setValue(key: Preferences.Key<T>, value: T) {
        editPrefs { it[key] = value }
    }

    private fun editPrefs(block: (MutablePreferences) -> Unit) {
        try {
            runBlocking(Dispatchers.IO) {
                val updated = appContext.dataStore.edit(block)
                cacheRef.set(updated)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to write DataStore preferences", e)
        }
    }

    fun saveCredentials(id: String, pass: String) {
        editPrefs { prefs ->
            prefs[PreferencesKeys.SEGA_ID] = encrypt(id)
            prefs[PreferencesKeys.SEGA_PASS] = encrypt(pass)
        }
    }

    fun getId(): String = decrypt(getValue(PreferencesKeys.SEGA_ID, ""))
    fun getPassword(): String = decrypt(getValue(PreferencesKeys.SEGA_PASS, ""))

    fun saveColorMode(mode: Int) = setValue(PreferencesKeys.COLOR_MODE, mode)
    fun getColorMode(): Int = getValue(PreferencesKeys.COLOR_MODE, 0)

    fun saveDefaultWebView(mode: Int) = setValue(PreferencesKeys.DEFAULT_WEBVIEW, mode)
    fun getDefaultWebView(): Int = getValue(PreferencesKeys.DEFAULT_WEBVIEW, 0) // 0: Ongeki, 1: Maimai, 2: Chunithm

    fun saveBiometricEnabled(isEnabled: Boolean) = setValue(PreferencesKeys.BIOMETRIC_ENABLED, isEnabled)
    fun isBiometricEnabled(): Boolean = getValue(PreferencesKeys.BIOMETRIC_ENABLED, false)

    fun saveScoreLogJs(jsCode: String) = setValue(PreferencesKeys.SCORE_LOG_JS, jsCode)
    fun getScoreLogJs(): String = getValue(PreferencesKeys.SCORE_LOG_JS, "")

    fun saveChuniBookmarkletJs(jsCode: String) = setValue(PreferencesKeys.CHUNI_BOOKMARKLET_JS, jsCode)
    fun getChuniBookmarkletJs(): String = getValue(PreferencesKeys.CHUNI_BOOKMARKLET_JS, "")

    fun isReminderEnabled(): Boolean = getValue(PreferencesKeys.REMINDER_ENABLED, true)
    fun saveReminderEnabled(enabled: Boolean) = setValue(PreferencesKeys.REMINDER_ENABLED, enabled)

    fun getReminderHour(): Int = getValue(PreferencesKeys.REMINDER_HOUR, 10)
    fun getReminderMinute(): Int = getValue(PreferencesKeys.REMINDER_MINUTE, 22)
    fun saveReminderTime(hour: Int, minute: Int) {
        editPrefs { prefs ->
            prefs[PreferencesKeys.REMINDER_HOUR] = hour
            prefs[PreferencesKeys.REMINDER_MINUTE] = minute
        }
    }

    fun saveIntimacyData(json: String) = setValue(PreferencesKeys.INTIMACY_DATA, json)
    fun getIntimacyData(): String = getValue(PreferencesKeys.INTIMACY_DATA, "")

    fun saveIntimacyGoal(goal: Int) = setValue(PreferencesKeys.INTIMACY_GOAL, goal)
    fun getIntimacyGoal(): Int = getValue(PreferencesKeys.INTIMACY_GOAL, 800)

    fun saveCopyPasteEnabled(enabled: Boolean) = setValue(PreferencesKeys.COPY_PASTE_ENABLED, enabled)
    fun isCopyPasteEnabled(): Boolean = getValue(PreferencesKeys.COPY_PASTE_ENABLED, true)
}
