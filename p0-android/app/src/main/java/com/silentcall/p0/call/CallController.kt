package com.silentcall.p0.call

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telecom.TelecomManager
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

class CallController(
    private val context: Context,
    private val onState: (State) -> Unit
) {
    enum class State { IDLE, RINGING, OFFHOOK, UNKNOWN }

    private val telephonyManager = context.getSystemService(TelephonyManager::class.java)
    private var callback: TelephonyCallback? = null
    private var legacyListener: PhoneStateListener? = null

    @SuppressLint("MissingPermission")
    fun register() {
        val permission = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE)
        if (permission != PackageManager.PERMISSION_GRANTED) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                override fun onCallStateChanged(state: Int) {
                    onState(mapState(state))
                }
            }
            callback = cb
            telephonyManager.registerTelephonyCallback(context.mainExecutor, cb)
        } else {
            @Suppress("DEPRECATION")
            val listener = object : PhoneStateListener() {
                @Deprecated("Deprecated in Java")
                override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                    onState(mapState(state))
                }
            }
            legacyListener = listener
            @Suppress("DEPRECATION")
            telephonyManager.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
        }
    }

    fun unregister() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            callback?.let { runCatching { telephonyManager.unregisterTelephonyCallback(it) } }
        } else {
            @Suppress("DEPRECATION")
            legacyListener?.let { runCatching { telephonyManager.listen(it, PhoneStateListener.LISTEN_NONE) } }
        }
        callback = null
        legacyListener = null
    }

    @SuppressLint("MissingPermission")
    fun placeCall(rawNumber: String): Boolean {
        val permission = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE)
        if (permission != PackageManager.PERMISSION_GRANTED) return false

        val number = rawNumber.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        val uri = Uri.fromParts("tel", number, null)
        val intent = Intent(Intent.ACTION_CALL, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching {
                val telecom = context.getSystemService(TelecomManager::class.java)
                val handle = telecom?.getDefaultOutgoingPhoneAccount("tel")
                if (handle != null) {
                    putExtra("android.telecom.extra.PHONE_ACCOUNT_HANDLE", handle)
                }
            }
        }
        context.startActivity(intent)
        return true
    }

    @SuppressLint("MissingPermission")
    fun defaultAccountDescription(): String = runCatching {
        val telecom = context.getSystemService(TelecomManager::class.java)
        val handle = telecom?.getDefaultOutgoingPhoneAccount("tel")
        handle?.componentName?.flattenToShortString() ?: "none"
    }.getOrDefault("unknown")

    private fun mapState(state: Int): State = when (state) {
        TelephonyManager.CALL_STATE_IDLE -> State.IDLE
        TelephonyManager.CALL_STATE_RINGING -> State.RINGING
        TelephonyManager.CALL_STATE_OFFHOOK -> State.OFFHOOK
        else -> State.UNKNOWN
    }
}
