package com.hermeswebui.android.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.io.IOException
import java.security.GeneralSecurityException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Shared factory for [EncryptedSharedPreferences] that prevents unrecoverable crash loops when
 * Android Keystore is temporarily unavailable or corrupted.
 *
 * Strategy: try once, retry once (transient Keystore binder failures often recover immediately),
 * and if still failing, fall back to an in-memory [SharedPreferences] without deleting the on-disk
 * encrypted file so user settings are preserved if Keystore recovers on a later launch.
 */
@Suppress("DEPRECATION")
internal object EncryptedPrefsFactory {
    private const val TAG = "EncryptedPrefsFactory"

    fun create(context: Context, fileName: String): SharedPreferences =
        createWithFallback(fileName) {
            val appContext = context.applicationContext ?: context
            EncryptedSharedPreferences.create(
                appContext,
                fileName,
                MasterKey.Builder(appContext)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build(),
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }

    internal fun createWithFallback(
        fileName: String,
        creator: () -> SharedPreferences,
    ): SharedPreferences {
        var lastError: Throwable? = null
        repeat(2) { attempt ->
            try {
                return creator()
            } catch (error: GeneralSecurityException) {
                lastError = error
            } catch (error: IOException) {
                lastError = error
            } catch (error: RuntimeException) {
                lastError = error
            }
            if (attempt == 0) {
                runCatching { Log.w(TAG, "Retrying encrypted prefs open for $fileName after ${lastError.javaClass.simpleName}") }
            }
        }
        runCatching { Log.e(TAG, "Falling back to in-memory prefs for $fileName after ${lastError?.javaClass?.simpleName}") }
        return InMemorySharedPreferences()
    }
}

internal class InMemorySharedPreferences : SharedPreferences {
    private val values = ConcurrentHashMap<String, Any>()
    private val listeners = CopyOnWriteArraySet<SharedPreferences.OnSharedPreferenceChangeListener>()

    override fun getAll(): MutableMap<String, *> = HashMap(values)

    override fun getString(key: String?, defValue: String?): String? =
        if (key == null) defValue else values[key] as? String ?: defValue

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        if (key == null) defValues else (values[key] as? Set<String>)?.toMutableSet() ?: defValues

    override fun getInt(key: String?, defValue: Int): Int =
        if (key == null) defValue else values[key] as? Int ?: defValue

    override fun getLong(key: String?, defValue: Long): Long =
        if (key == null) defValue else values[key] as? Long ?: defValue

    override fun getFloat(key: String?, defValue: Float): Float =
        if (key == null) defValue else values[key] as? Float ?: defValue

    override fun getBoolean(key: String?, defValue: Boolean): Boolean =
        if (key == null) defValue else values[key] as? Boolean ?: defValue

    override fun contains(key: String?): Boolean = key != null && values.containsKey(key)

    override fun edit(): SharedPreferences.Editor = EditorImpl()

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
        if (listener != null) listeners.add(listener)
    }

    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
        if (listener != null) listeners.remove(listener)
    }

    private inner class EditorImpl : SharedPreferences.Editor {
        private val pending = LinkedHashMap<String, Any?>()
        private var clearAll = false

        override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = value
        }

        override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = values?.toSet()
        }

        override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = value
        }

        override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = value
        }

        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = value
        }

        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = value
        }

        override fun remove(key: String?): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = null
        }

        override fun clear(): SharedPreferences.Editor = apply {
            clearAll = true
        }

        override fun commit(): Boolean {
            apply()
            return true
        }

        override fun apply() {
            val changed = mutableListOf<String>()
            if (clearAll) {
                changed += values.keys
                values.clear()
            }
            pending.forEach { (k, v) ->
                if (v == null) values.remove(k) else values[k] = v
                changed += k
            }
            changed.forEach { key ->
                listeners.forEach { it.onSharedPreferenceChanged(this@InMemorySharedPreferences, key) }
            }
        }
    }
}
