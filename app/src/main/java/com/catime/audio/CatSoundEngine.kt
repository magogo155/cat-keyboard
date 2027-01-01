package com.catime.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.SoundPool
import android.os.Build
import com.catime.R
import com.catime.cat.CatSkinStore
import com.catime.cat.KeyFeedbackType
import kotlin.random.Random

/**
 * Ultra-low-latency key sound feedback using SoundPool.
 * - Uses USAGE_ASSISTANCE_SONIFICATION (never steals AudioFocus from music/calls)
 * - Caches Bluetooth output state via AudioDeviceCallback (ZERO Binder IPC on key press!)
 * - API 24-34 safe (guards API 31+ BLE audio constants)
 * - Subtle pitch randomization (0.96..1.04) for organic woodblock/bubble feel
 */
class CatSoundEngine(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val soundPool: SoundPool
    private var tapId: Int = 0
    private var deleteId: Int = 0
    private var actionId: Int = 0
    private var gunshotId: Int = 0

    var soundEnabled: Boolean = CatSkinStore.isSoundEnabled(appContext)
    var muteOnBluetooth: Boolean = CatSkinStore.isMuteOnBluetooth(appContext)

    @Volatile
    private var bluetoothConnected: Boolean = false

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshBluetoothState()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshBluetoothState()
        }
    }

    init {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        soundPool = SoundPool.Builder()
            .setMaxStreams(8)
            .setAudioAttributes(attrs)
            .build()

        tapId = soundPool.load(appContext, R.raw.key_tap, 1)
        deleteId = soundPool.load(appContext, R.raw.key_delete, 1)
        actionId = soundPool.load(appContext, R.raw.key_action, 1)
        gunshotId = soundPool.load(appContext, R.raw.colt_shot, 1)

        refreshBluetoothState()
        audioManager.registerAudioDeviceCallback(audioDeviceCallback, null)
    }

    fun playKeySound(type: KeyFeedbackType) {
        if (!soundEnabled) return
        if (muteOnBluetooth && bluetoothConnected) return
        if (audioManager.ringerMode != AudioManager.RINGER_MODE_NORMAL) return

        val sampleId = when (type) {
            KeyFeedbackType.DELETE -> deleteId
            KeyFeedbackType.ACTION, KeyFeedbackType.SPACE -> actionId
            else -> tapId
        }
        if (sampleId == 0) return

        val rate = if (type == KeyFeedbackType.DELETE) {
            0.98f + Random.nextFloat() * 0.06f
        } else {
            0.96f + Random.nextFloat() * 0.08f
        }
        val volume = if (type == KeyFeedbackType.DELETE) 0.55f else 0.65f
        soundPool.play(sampleId, volume, volume, 1, 0, rate)
    }

    fun playGunshot() {
        if (!soundEnabled || (muteOnBluetooth && bluetoothConnected)) return
        if (audioManager.ringerMode != AudioManager.RINGER_MODE_NORMAL || gunshotId == 0) return
        soundPool.play(gunshotId, 0.72f, 0.72f, 1, 0, 1.0f)
    }

    private fun refreshBluetoothState() {
        val outputs = try {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        } catch (_: Exception) {
            emptyArray()
        }
        var found = false
        for (dev in outputs) {
            val t = dev.type
            if (t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
                found = true
                break
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                (t == AudioDeviceInfo.TYPE_BLE_HEADSET || t == AudioDeviceInfo.TYPE_BLE_SPEAKER)
            ) {
                found = true
                break
            }
        }
        bluetoothConnected = found
    }

    fun release() {
        try {
            audioManager.unregisterAudioDeviceCallback(audioDeviceCallback)
        } catch (_: Exception) {
        }
        soundPool.release()
    }
}
