package com.nexora.smssync

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Telephony
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.JavaScriptReplyProxy
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity() {
    private lateinit var web: WebView
    private val requestCodeSms = 701
    private var pendingReply: JavaScriptReplyProxy? = null

    private val smsInboxUpdated = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            web.post { web.evaluateJavascript("window.dispatchEvent(new Event('nexora-sms-inbox-updated'))", null) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = false
        web.settings.allowContentAccess = false
        web.settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
        WebViewCompat.addWebMessageListener(
            web, "NexoraSmsBridge", setOf("https://adarshjaiswal66279.github.io")
        ) { _, message, _, isMainFrame, replyProxy ->
            if (!isMainFrame) return@addWebMessageListener
            if (message.data == "scan_sms") {
                if (hasSmsPermissions()) replyProxy.postMessage(scanDebitMessages().toString())
                else {
                    pendingReply = replyProxy
                    requestPermissions(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS), requestCodeSms)
                }
            }
        }
        web.webViewClient = object : android.webkit.WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean {
                return request.url.host != "adarshjaiswal66279.github.io"
            }
            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                if (url.startsWith("https://adarshjaiswal66279.github.io/") && hasSmsPermissions()) {
                    view.evaluateJavascript("window.dispatchEvent(new Event('nexora-sms-inbox-updated'))", null)
                }
            }
        }
        setContentView(web)
        web.loadUrl("https://adarshjaiswal66279.github.io/the-growth-engine/?nativeSms=1")
    }

    override fun onStart() {
        super.onStart()
        registerReceiver(smsInboxUpdated, IntentFilter("com.nexora.smssync.NEW_SMS"))
    }

    override fun onStop() {
        try { unregisterReceiver(smsInboxUpdated) } catch (_: Exception) {}
        super.onStop()
    }

    private fun hasSmsPermissions(): Boolean =
        checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED &&
        checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED

    private fun scanDebitMessages(): JSONArray {
        val rows = JSONArray()
        val projection = arrayOf("_id", "body", "date")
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
                rows.put(JSONObject().put("id", it.getString(idCol)).put("body", body).put("date", it.getLong(dateCol)))
            }
        }
        return rows
    }

    private fun isDebitMessage(body: String): Boolean {
        val s = body.lowercase()
        val debit = listOf("debited", "debit", "spent", "paid", "sent", "purchase", "payment of", "upi txn", "withdrawn", "transferred")
        val credit = listOf("credited", "credit received", "refund", "cashback", "received")
        return debit.any { s.contains(it) } && credit.none { s.contains(it) }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == requestCodeSms) {
            val reply = pendingReply
            pendingReply = null
            if (hasSmsPermissions() && reply != null) reply.postMessage(scanDebitMessages().toString())
            else reply?.postMessage("permission_denied")
        }
    }
}
