package com.router.manager

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.math.BigInteger
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class RouterSignal(
    val brand: String,
    val model: String,
    val provider: String,
    val networkType: String,
    val band: String,
    val wanIp: String,
    val rsrp: String,
    val sinr: String,
    val rsrq: String,
    val rssi: String,
    val cellId: String
)

interface RouterController {
    val brandName: String
    suspend fun login(password: String): Boolean
    suspend fun getSignal(): RouterSignal?
    suspend fun lockBands(bands: List<Int>): Boolean
    suspend fun reboot(): Boolean
}

class MemoryCookieJar : CookieJar {
    private val store = mutableMapOf<String, List<Cookie>>()
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        store[url.host] = cookies
    }
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        return store[url.host] ?: emptyList()
    }
}

fun buildHttpClient(): OkHttpClient {
    return OkHttpClient.Builder()
        .cookieJar(MemoryCookieJar())
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .build()
}

// ==========================================
// 1. ZTE CONTROLLER (K10, MF283, etc.)
// ==========================================
class ZteController(private val ip: String = "192.168.0.1") : RouterController {
    override val brandName = "ZTE"
    private val client = buildHttpClient()
    private val baseUrl = "http://$ip"
    private val formType = "application/x-www-form-urlencoded; charset=UTF-8".toMediaType()

    private fun sha256Hex(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }.uppercase()
    }

    override suspend fun login(password: String): Boolean = withContext(Dispatchers.IO) {
        try {
            // LD Token စစ်ဆေးခြင်း (မော်ဒယ်သစ်များအတွက်)
            val ldReq = Request.Builder()
                .url("$baseUrl/goform/goform_get_cmd_process?isTest=false&cmd=LD")
                .header("Referer", "$baseUrl/index.html")
                .build()
            val ldBody = client.newCall(ldReq).execute().body?.string() ?: ""
            val ldToken = try { JSONObject(ldBody).optString("LD", "") } catch (e: Exception) { "" }

            val encodedPass = if (ldToken.isNotEmpty()) {
                sha256Hex(sha256Hex(password) + ldToken)
            } else {
                Base64.encodeToString(password.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            }

            // AD Token စစ်ဆေးခြင်း
            val adReq = Request.Builder()
                .url("$baseUrl/goform/goform_get_cmd_process?isTest=false&cmd=wa_inner_version,cr_version,RD")
                .header("Referer", "$baseUrl/index.html")
                .build()
            val adBody = client.newCall(adReq).execute().body?.string() ?: ""
            val adParam = try {
                val j = JSONObject(adBody)
                val v1 = j.optString("wa_inner_version", "") + j.optString("cr_version", "")
                val rd = j.optString("RD", "")
                if (v1.isNotEmpty() && rd.isNotEmpty()) "&AD=${sha256Hex(sha256Hex(v1) + rd)}" else ""
            } catch (e: Exception) { "" }

            val body = "isTest=false&goformId=LOGIN&password=$encodedPass$adParam".toRequestBody(formType)
            val postReq = Request.Builder()
                .url("$baseUrl/goform/goform_set_cmd_process")
                .header("Referer", "$baseUrl/index.html")
                .post(body)
                .build()

            val res = client.newCall(postReq).execute().body?.string() ?: ""
            res.contains("\"result\":\"0\"") || res.contains("\"result\":\"success\"")
        } catch (e: Exception) {
            false
        }
    }

    override suspend fun getSignal(): RouterSignal? = withContext(Dispatchers.IO) {
        try {
            val cmds = "model_name,network_provider,network_type,lte_band,wan_ipaddr,lte_rsrp,lte_sinr,lte_rsrq,lte_rssi,cell_id"
            val req = Request.Builder()
                .url("$baseUrl/goform/goform_get_cmd_process?isTest=false&cmd=$cmds&multi_data=1")
                .header("Referer", "$baseUrl/index.html")
                .build()
            val res = client.newCall(req).execute().body?.string() ?: return@withContext null
            val j = JSONObject(res)

            RouterSignal(
                brand = "ZTE",
                model = j.optString("model_name", "ZTE K10"),
                provider = j.optString("network_provider", "SIM Connected"),
                networkType = j.optString("network_type", "4G LTE"),
                band = "B" + j.optString("lte_band", "-"),
                wanIp = j.optString("wan_ipaddr", "0.0.0.0"),
                rsrp = j.optString("lte_rsrp", "-"),
                sinr = j.optString("lte_sinr", "-"),
                rsrq = j.optString("lte_rsrq", "-"),
                rssi = j.optString("lte_rssi", "-"),
                cellId = j.optString("cell_id", "-")
            )
        } catch (e: Exception) {
            null
        }
    }

    override suspend fun lockBands(bands: List<Int>): Boolean = withContext(Dispatchers.IO) {
        try {
            var mask = BigInteger.ZERO
            for (b in bands) {
                if (b > 0) mask = mask.add(BigInteger.ONE.shiftLeft(b - 1))
            }
            val hexMask = if (bands.isEmpty()) "7FFFFFFFFFFFFFFF" else mask.toString(16).uppercase()
            val body = "isTest=false&goformId=BAND_SELECT&is_gw_band=0&gw_band_mask=0&is_lte_band=1&lte_band_mask=$hexMask".toRequestBody(formType)
            val req = Request.Builder()
                .url("$baseUrl/goform/goform_set_cmd_process")
                .header("Referer", "$baseUrl/index.html")
                .post(body)
                .build()
            val res = client.newCall(req).execute().body?.string() ?: ""
            res.contains("success")
        } catch (e: Exception) {
            false
        }
    }

    override suspend fun reboot(): Boolean = withContext(Dispatchers.IO) {
        try {
            val body = "isTest=false&goformId=REBOOT_DEVICE".toRequestBody(formType)
            val req = Request.Builder()
                .url("$baseUrl/goform/goform_set_cmd_process")
                .header("Referer", "$baseUrl/index.html")
                .post(body)
                .build()
            client.newCall(req).execute().isSuccessful
        } catch (e: Exception) {
            false
        }
    }
}

// ==========================================
// 2. HUAWEI CONTROLLER (B316, B315, B525, etc.)
// ==========================================
class HuaweiController(private val ip: String = "192.168.8.1") : RouterController {
    override val brandName = "Huawei"
    private val client = buildHttpClient()
    private val baseUrl = "http://$ip"
    private val xmlType = "application/x-www-form-urlencoded; charset=UTF-8".toMediaType()
    private var currentToken = ""
    private var sessionCookie = ""

    private fun extractTag(xml: String, tag: String): String {
        val start = xml.indexOf("<$tag>")
        val end = xml.indexOf("</$tag>")
        return if (start != -1 && end != -1 && end > start) {
            xml.substring(start + tag.length + 2, end).trim()
        } else ""
    }

    private fun sha256Base64(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        val hex = bytes.joinToString("") { "%02x".format(it) }
        return Base64.encodeToString(hex.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
    }

    private fun refreshSesTok(): Boolean {
        return try {
            val req = Request.Builder().url("$baseUrl/api/webserver/SesTokInfo").build()
            val res = client.newCall(req).execute().body?.string() ?: return false
            val ses = extractTag(res, "SesInfo")
            val tok = extractTag(res, "TokInfo")
            if (ses.isNotEmpty()) sessionCookie = ses
            if (tok.isNotEmpty()) currentToken = tok
            tok.isNotEmpty()
        } catch (e: Exception) {
            false
        }
    }

    override suspend fun login(password: String): Boolean = withContext(Dispatchers.IO) {
        try {
            if (!refreshSesTok()) return@withContext false
            val user = "admin"
            val passHash = sha256Base64(user + sha256Base64(password) + currentToken)
            val xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <request>
                    <Username>$user</Username>
                    <Password>$passHash</Password>
                    <password_type>4</password_type>
                </request>
            """.trimIndent()

            val reqBuilder = Request.Builder()
                .url("$baseUrl/api/user/login")
                .header("__RequestVerificationToken", currentToken)
                .post(xml.toRequestBody(xmlType))
            if (sessionCookie.isNotEmpty()) reqBuilder.header("Cookie", sessionCookie)

            val response = client.newCall(reqBuilder.build()).execute()
            val newTok = response.header("__RequestVerificationToken")
            if (!newTok.isNullOrEmpty()) currentToken = newTok
            val setCookie = response.header("Set-Cookie")
            if (!setCookie.isNullOrEmpty()) sessionCookie = setCookie.substringBefore(";")

            val body = response.body?.string() ?: ""
            body.contains("<response>OK</response>")
        } catch (e: Exception) {
            false
        }
    }

    override suspend fun getSignal(): RouterSignal? = withContext(Dispatchers.IO) {
        try {
            if (currentToken.isEmpty()) refreshSesTok()
            val reqB = Request.Builder()
                .url("$baseUrl/api/device/signal")
                .header("__RequestVerificationToken", currentToken)
            if (sessionCookie.isNotEmpty()) reqB.header("Cookie", sessionCookie)
            val sigXml = client.newCall(reqB.build()).execute().body?.string() ?: return@withContext null

            val devReqB = Request.Builder()
                .url("$baseUrl/api/device/information")
                .header("__RequestVerificationToken", currentToken)
            if (sessionCookie.isNotEmpty()) devReqB.header("Cookie", sessionCookie)
            val devXml = try { client.newCall(devReqB.build()).execute().body?.string() ?: "" } catch (e: Exception) { "" }

            val bandVal = extractTag(sigXml, "band").ifEmpty { "-" }
            RouterSignal(
                brand = "Huawei",
                model = extractTag(devXml, "DeviceName").ifEmpty { "Huawei 4G CPE" },
                provider = "4G LTE Network",
                networkType = "4G LTE",
                band = if (bandVal.startsWith("B")) bandVal else "B$bandVal",
                wanIp = extractTag(devXml, "WanIPAddress").ifEmpty { "Connected" },
                rsrp = extractTag(sigXml, "rsrp").replace("dBm", "").trim().ifEmpty { "-" },
                sinr = extractTag(sigXml, "sinr").replace("dB", "").trim().ifEmpty { "-" },
                rsrq = extractTag(sigXml, "rsrq").replace("dB", "").trim().ifEmpty { "-" },
                rssi = extractTag(sigXml, "rssi").replace("dBm", "").trim().ifEmpty { "-" },
                cellId = extractTag(sigXml, "cell_id").ifEmpty { "-" }
            )
        } catch (e: Exception) {
            null
        }
    }

    override suspend fun lockBands(bands: List<Int>): Boolean = withContext(Dispatchers.IO) {
        try {
            refreshSesTok()
            var mask = BigInteger.ZERO
            for (b in bands) {
                if (b > 0) mask = mask.add(BigInteger.ONE.shiftLeft(b - 1))
            }
            val hexMask = if (bands.isEmpty()) "7FFFFFFFFFFFFFFF" else mask.toString(16).uppercase()
            val xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <request>
                    <NetworkMode>03</NetworkMode>
                    <NetworkBand>3FFFFFFF</NetworkBand>
                    <LTEBand>$hexMask</LTEBand>
                </request>
            """.trimIndent()

            val reqB = Request.Builder()
                .url("$baseUrl/api/net/net-mode")
                .header("__RequestVerificationToken", currentToken)
                .post(xml.toRequestBody(xmlType))
            if (sessionCookie.isNotEmpty()) reqB.header("Cookie", sessionCookie)

            val res = client.newCall(reqB.build()).execute().body?.string() ?: ""
            res.contains("<response>OK</response>")
        } catch (e: Exception) {
            false
        }
    }

    override suspend fun reboot(): Boolean = withContext(Dispatchers.IO) {
        try {
            refreshSesTok()
            val xml = """<?xml version="1.0" encoding="UTF-8"?><request><Control>1</Control></request>"""
            val reqB = Request.Builder()
                .url("$baseUrl/api/device/control")
                .header("__RequestVerificationToken", currentToken)
                .post(xml.toRequestBody(xmlType))
            if (sessionCookie.isNotEmpty()) reqB.header("Cookie", sessionCookie)
            client.newCall(reqB.build()).execute().isSuccessful
        } catch (e: Exception) {
            false
        }
    }
}
