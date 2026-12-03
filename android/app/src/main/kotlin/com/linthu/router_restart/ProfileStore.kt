package com.linthujan.router_restart

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class Profile(
    val id: String,
    val name: String,
    val host: String,
    val account: String,
    val secret: String,
    val restartOnOpen: Boolean = true,
    val model: String = "",
    val ssid: String = "",
    val bssids: List<String> = emptyList(),
) {
    val noLogin: Boolean get() = !needsSignIn(model)
}

/** Router profiles; each password is encrypted with a key held in Android Keystore. */
class ProfileStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("router", Context.MODE_PRIVATE)

    init {
        migrate()
    }

    fun all(): List<Profile> {
        val list = JSONArray(prefs.getString("profiles", "[]"))
        return (0 until list.length()).map { list.getJSONObject(it) }.map {
            Profile(
                it.getString("id"), it.getString("name"), it.getString("host"),
                it.getString("account"), it.getString("secret"), it.getBoolean("restartOnOpen"),
                it.optString("model"), it.optString("ssid"),
                it.optString("bssids").split(",").filter(String::isNotEmpty),
            )
        }
    }

    fun get(id: String?): Profile? = all().firstOrNull { it.id == id }

    /** The profile that the tile, widget, shortcut and app icon restart. */
    fun active(): Profile? = get(prefs.getString("active", null)) ?: all().firstOrNull()

    fun select(id: String) = prefs.edit().putString("active", id).apply()

    /** Selects the router saved for the connected access point. True if the selection changed. */
    fun follow(current: Wifi): Boolean {
        val selected = active()
        val matches = all().filter {
            if (current.bssid.isNotEmpty()) current.bssid in it.bssids
            else current.ssid.isNotEmpty() && it.ssid == current.ssid
        }
        // Keep the selection if it fits; don't guess between several.
        if (selected in matches) return false
        val match = matches.singleOrNull() ?: return false
        select(match.id)
        return true
    }

    /** Adds the profile, or replaces the one with the same id. */
    fun put(profile: Profile) {
        val list = all()
        write(
            if (list.any { it.id == profile.id }) list.map { if (it.id == profile.id) profile else it }
            else list + profile
        )
    }

    fun delete(id: String) = write(all().filter { it.id != id })

    fun newId(): String = UUID.randomUUID().toString()

    /** True when the profile has all it needs to restart. */
    fun ready(profile: Profile): Boolean = profile.noLogin || password(profile) != null

    fun password(profile: Profile): String? = try {
        val (iv, data) = profile.secret.split(":").map { Base64.decode(it, Base64.NO_WRAP) }
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        String(cipher.doFinal(data))
    } catch (e: Exception) {
        null // key lost (e.g. restored backup): ask for the password again
    }

    fun encrypt(password: String): String {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val data = cipher.doFinal(password.toByteArray())
        return listOf(cipher.iv, data).joinToString(":") { Base64.encodeToString(it, Base64.NO_WRAP) }
    }

    private fun write(list: List<Profile>) {
        val json = JSONArray()
        list.forEach {
            json.put(
                JSONObject().put("id", it.id).put("name", it.name).put("host", it.host)
                    .put("account", it.account).put("secret", it.secret)
                    .put("restartOnOpen", it.restartOnOpen).put("model", it.model).put("ssid", it.ssid)
                    .put("bssids", it.bssids.joinToString(","))
            )
        }
        prefs.edit().putString("profiles", json.toString()).apply()
    }

    /** Turns the single sign-in saved by the first version into a profile. */
    private fun migrate() {
        val secret = prefs.getString("password", null) ?: return
        // The first version stored no address. Wait until a router's Wi-Fi is connected.
        val host = RouterClient.gateway(context) ?: return
        put(
            Profile(
                newId(), "My router", host,
                prefs.getString("account", null) ?: "admin", secret,
                prefs.getBoolean("restartOnOpen", true),
            )
        )
        prefs.edit().remove("password").remove("account").remove("restartOnOpen").apply()
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as SecretKey?)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val ALIAS = "router_password"
        const val TRANSFORM = "AES/GCM/NoPadding"
    }
}
