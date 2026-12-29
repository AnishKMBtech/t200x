package com.headphones.app.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

data class T200ProductList(
    val id: Int,
    val name: String,
    val deviceList: List<T200Device>,
)

data class T200Device(
    val abbreviatoryName: String,
    val bluetoothName: String,
    val displayName: String,
    val modelID: String,
    val name: String,
    val productId: String,
    val type: String,
)

data class T200AndroidConfig(
    val modelId: String,
    val sdkVendor: String,
    val sppUUIDType: String,
)

data class T200RusConfig(
    val androidConfig: T200AndroidConfig,
    val canUploadLog: Int? = null,
)

class T200ConfigRepository(private val context: Context) {
    private val gson = Gson()

    fun loadProductDevices(): List<T200Device> {
        val json = context.assets.open("t200/t200_product_config.json").bufferedReader().use { it.readText() }
        val type = object : TypeToken<List<T200ProductList>>() {}.type
        val lists: List<T200ProductList> = gson.fromJson(json, type)
        return lists.flatMap { it.deviceList }
    }

    fun loadPrimaryRus(): T200RusConfig {
        val json = context.assets.open("t200/realme Buds T200x.json").bufferedReader().use { it.readText() }
        return gson.fromJson(json, T200RusConfig::class.java)
    }

    fun loadDeviceRusMap(): Map<String, String> {
        val json = context.assets.open("t200/t200_device_rus_map.json").bufferedReader().use { it.readText() }
        val type = object : TypeToken<Map<String, String>>() {}.type
        return gson.fromJson(json, type)
    }
}
