package com.aihub.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class TokenBudget(val provider:String,val tokenLimit:Long=0L,val tokensUsed:Long=0L,val renewalDate:String="")

data class ApiProfile(val id:String,val name:String,val endpoint:String,val model:String,val apiKey:String,val enabled:Boolean=true,val tokenLimit:Long=0L,val tokensUsed:Long=0L,val renewalDate:String="")

object ApiConfigStore {
    private const val PREFS="vt_ai_secure_api"
    private const val DATA="profiles"
    private const val BUDGET_DATA="provider_token_budgets"
    private const val KEY_ALIAS="vt_ai_api_keystore_key"
    private fun key(): SecretKey {
        val ks=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS,null) as? SecretKey)?.let { return it }
        val gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(KEY_ALIAS,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).build())
        return gen.generateKey()
    }
    private fun encrypt(value:String):String {
        val cipher=Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE,key())
        val iv=cipher.iv; val encrypted=cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv+encrypted,Base64.NO_WRAP)
    }
    private fun decrypt(value:String):String {
        val bytes=Base64.decode(value,Base64.NO_WRAP); val iv=bytes.copyOfRange(0,12); val data=bytes.copyOfRange(12,bytes.size)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,iv))
        return String(cipher.doFinal(data),Charsets.UTF_8)
    }
    fun get(context:Context):List<ApiProfile> { return try {
        val raw=context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getString(DATA,null) ?: return emptyList()
        val arr=JSONArray(decrypt(raw))
        (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { ApiProfile(it.optString("id"),it.optString("name"),it.optString("endpoint"),it.optString("model"),it.optString("apiKey"),it.optBoolean("enabled",true),it.optLong("tokenLimit",0L),it.optLong("tokensUsed",0L),it.optString("renewalDate")) } }
    } catch (_:Exception) { emptyList() } }
    fun save(context:Context,profiles:List<ApiProfile>) {
        val arr=JSONArray()
        profiles.forEach { p -> arr.put(JSONObject().apply { put("id",p.id);put("name",p.name);put("endpoint",p.endpoint);put("model",p.model);put("apiKey",p.apiKey);put("enabled",p.enabled);put("tokenLimit",p.tokenLimit);put("tokensUsed",p.tokensUsed);put("renewalDate",p.renewalDate) }) }
        context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putString(DATA,encrypt(arr.toString())).apply()
    }
    fun getBudgets(context:Context):List<TokenBudget> { return try {
        val raw=context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getString(BUDGET_DATA,null) ?: return emptyList()
        val arr=JSONArray(decrypt(raw))
        (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { TokenBudget(it.optString("provider"),it.optLong("tokenLimit",0L),it.optLong("tokensUsed",0L),it.optString("renewalDate")) } }
    } catch (_:Exception) { emptyList() } }
    fun saveBudgets(context:Context,budgets:List<TokenBudget>) {
        val arr=JSONArray()
        budgets.forEach { b -> arr.put(JSONObject().apply { put("provider",b.provider);put("tokenLimit",b.tokenLimit);put("tokensUsed",b.tokensUsed);put("renewalDate",b.renewalDate) }) }
        context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putString(BUDGET_DATA,encrypt(arr.toString())).apply()
    }
    fun toJson(context:Context):JSONArray {
        val arr=JSONArray()
        get(context).filter { it.enabled }.forEach { p -> arr.put(JSONObject().apply { put("id",p.id);put("name",p.name);put("endpoint",p.endpoint);put("model",p.model);put("apiKey",p.apiKey) }) }
        return arr
    }
}