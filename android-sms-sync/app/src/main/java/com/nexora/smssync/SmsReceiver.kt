package com.nexora.smssync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        // SMS remains in the device inbox. NEXORA reads it locally after the user opens Sync SMS.
        // No message content is uploaded or transmitted by this receiver.
    }
}
