package com.nexora.smssync

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.provider.Telephony
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var scanButton: Button
    private val requestCodeSms = 701

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 44, 28, 28)
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val scroll = ScrollView(this)
        val title = TextView(this).apply {
            text = "NEXORA SMS Sync"
            textSize = 26f
            setTextColor(0xFF17243A.toInt())
            gravity = Gravity.CENTER
        }
        val description = TextView(this).apply {
            text = "Scan your phone inbox for debit and UPI payment alerts. NEXORA will open your existing Expense Tracker with detected transactions ready for review. SMS stays on your phone."
            textSize = 16f
            setTextColor(0xFF536174.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 20, 0, 24)
        }
        status = TextView(this).apply {
            text = "Tap below to scan your inbox. The first scan asks for SMS permission."
            textSize = 14f
            setTextColor(0xFF536174.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 16, 0, 20)
        }
        scanButton = Button(this).apply {
            text = "Scan debit SMS & open NEXORA"
            textSize = 16f
            setOnClickListener { beginScan() }
        }
        root.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(description, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scanButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        scroll.addView(root)
        setContentView(scroll)
        if (hasSmsPermission()) beginScan()
    }

    private fun hasSmsPermission() =
        checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    private fun beginScan() {
        if (!hasSmsPermission()) {
            status.text = "Please allow SMS access so NEXORA can read debit transaction alerts."
            requestPermissions(arrayOf(Manifest.permission.READ_SMS), requestCodeSms)
            return
        }
        scanButton.isEnabled = false
        status.text = "Scanning inbox for debit/payment messages…"
        Thread {
            try {
                val messages = scanDebitMessages()
                var json = messages.toString()
                var encoded = Base64.encodeToString(json.toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
                while (encoded.length > 700000 && messages.length() > 1) {
                    messages.remove(messages.length() - 1)
                    json = messages.toString()
                    encoded = Base64.encodeToString(json.toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
                }
                val target = "https://adarshjaiswal66279.github.io/the-growth-engine/#nexoraSmsImport=" + encoded
                runOnUiThread {
                    status.text = "${messages.length()} debit/payment SMS message(s) found. Opening your existing NEXORA Expense Tracker…"
                    scanButton.isEnabled = true
                    val chromeIntent = Intent(Intent.ACTION_VIEW, Uri.parse(target)).setPackage("com.android.chrome")
                    try { startActivity(chromeIntent) } catch (_: Exception) { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target))) }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Could not read SMS. Check the SMS permission and try again."
                    scanButton.isEnabled = true
                }
            }
        }.start()
    }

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
            while (it.moveToNext() && rows.length() < 1500) {
                val body = it.getString(bodyCol) ?: continue
                if (!isDebitMessage(body)) continue
                rows.put(JSONObject().put("id", it.getString(idCol)).put("body", body).put("date", it.getLong(dateCol)))
            }
        }
        return rows
    }

    private fun isDebitMessage(body: String): Boolean {
        val s = body.lowercase()
        val debit = listOf("debited", "debit", "spent", "paid", "sent", "purchase", "payment of", "upi txn", "withdrawn", "transferred", "transaction of", "withdrawal")
        val credit = listOf("credited", "credit received", "refund", "cashback", "received")
        return debit.any { s.contains(it) } && credit.none { s.contains(it) }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == requestCodeSms) {
            if (hasSmsPermission()) beginScan()
            else status.text = "SMS permission was not granted. You can allow it in Android Settings and try again."
        }
    }
}
