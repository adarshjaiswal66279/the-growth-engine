package com.nexora.smssync

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.provider.Telephony
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity() {
    private lateinit var web: WebView
    private val requestCodeSms = 701

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = false
        web.webViewClient = WebViewClient()
        web.webChromeClient = WebChromeClient()
        web.addJavascriptInterface(SmsBridge(), "NexoraSmsBridge")
        setContentView(web)
        web.loadUrl("https://adarshjaiswal66279.github.io/the-growth-engine/?nativeSms=1")
        if (!hasSmsPermission()) requestPermissions(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS), requestCodeSms)
    }

    private fun hasSmsPermission() = checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    inner class SmsBridge {
        @JavascriptInterface fun hasPermission(): Boolean = hasSmsPermission()
        @JavascriptInterface fun requestPermission() {
            runOnUiThread {
                if (!hasSmsPermission()) requestPermissions(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS), requestCodeSms)
            }
        }
        @JavascriptInterface fun getDebitMessages(): String {
            if (!hasSmsPermission()) return JSONArray().toString()
            val rows = JSONArray()
            val projection = arrayOf("_id", "address", "body", "date")
            val selection = "type = ?"
            val args = arrayOf(Telephony.Sms.MESSAGE_TYPE_INBOX.toString())
            val cursor = contentResolver.query(Telephony.Sms.CONTENT_URI, projection, selection, args, "date DESC")
            cursor?.use {
                val idCol = it.getColumnIndexOrThrow("_id")
                val bodyCol = it.getColumnIndexOrThrow("body")
                val dateCol = it.getColumnIndexOrThrow("date")
                while (it.moveToNext()) {
                    val body = it.getString(bodyCol) ?: continue
                    if (!isDebitMessage(body)) continue
                    val item = JSONObject()
                    item.put("id", it.getString(idCol))
                    item.put("body", body)
                    item.put("date", it.getLong(dateCol))
                    rows.put(item)
                }
            }
            return rows.toString()
        }
        private fun isDebitMessage(body: String): Boolean {
            val s = body.lowercase()
            val debit = listOf("debited", "debit", "spent", "paid", "sent", "purchase", "payment of", "upi txn", "withdrawn", "transferred")
            val credit = listOf("credited", "credit received", "refund", "cashback", "received")
            return debit.any { s.contains(it) } && credit.none { s.contains(it) }
        }
    }
}
