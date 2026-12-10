package com.columbina.pet.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.columbina.pet.R
import com.columbina.pet.data.PetAssetManifest
import com.columbina.pet.data.PetConfigRepository
import com.columbina.pet.overlay.BubbleOverlayWindow
import com.columbina.pet.overlay.FloatingPetWindow
import com.columbina.pet.sound.PetSoundPlayer
import com.columbina.pet.ui.MainActivity
import com.columbina.pet.widget.ColumbinaWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

data class PetServiceState(
    val isRunning: Boolean = false,
    val isVisible: Boolean = true,
    val isClickThrough: Boolean = false,
    val isSleeping: Boolean = false,
    val activeTestClip: String? = null
)

class PetForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var configRepository: PetConfigRepository
    private lateinit var soundPlayer: PetSoundPlayer
    private lateinit var bubbleWindow: BubbleOverlayWindow
    private var petWindow: FloatingPetWindow? = null

    private var isVisible = true
    private var isClickThrough = false
    private var isSleeping = false
    private var activeTestClip: String? = null
    private var screenReceiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> petWindow?.setScreenOff(true)
                Intent.ACTION_SCREEN_ON -> petWindow?.setScreenOff(false)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        configRepository = PetConfigRepository(applicationContext)
        soundPlayer = PetSoundPlayer(applicationContext)
        bubbleWindow = BubbleOverlayWindow(applicationContext)

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        val manifest = PetAssetManifest.load(applicationContext)
        petWindow = FloatingPetWindow(
            context = applicationContext,
            manifest = manifest,
            soundPlayer = soundPlayer,
            bubbleWindow = bubbleWindow,
            onOpenPanel = {
                val intent = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                startActivity(intent)
            },
            onSleepStateChanged = { sleeping ->
                isSleeping = sleeping
                publishState()
                updateNotification()
            },
            onTestClipChanged = { clipName ->
                activeTestClip = clipName
                publishState()
            }
        ).apply {
            show()
            setLandscape(resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
        }

        val screenFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        registerReceiver(screenReceiver, screenFilter)
        screenReceiverRegistered = true

        serviceScope.launch {
            configRepository.configFlow.collectLatest { cfg ->
                isClickThrough = cfg.clickThroughEnabled
                petWindow?.applyConfig(cfg)
                petWindow?.setLandscape(
                    resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                )
                publishState()
                updateNotification()
            }
        }

        publishState()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        petWindow?.setLandscape(newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat()

        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_VISIBILITY -> {
                isVisible = !isVisible
                petWindow?.setPetVisible(isVisible)
                publishState()
                updateNotification()
            }
            ACTION_TOGGLE_CLICK_THROUGH -> {
                val next = !isClickThrough
                isClickThrough = next
                serviceScope.launch { configRepository.setClickThrough(next) }
            }
            ACTION_TOGGLE_SLEEP -> {
                petWindow?.toggleCrescentSleep()
            }
            ACTION_TRIGGER_SPEECH -> {
                petWindow?.triggerRandomSpeech()
            }
            ACTION_TRIGGER_SPIRIT -> {
                petWindow?.triggerSpiritInteraction()
            }
            ACTION_PLAY_TEST_CLIP -> {
                val clipName = intent.getStringExtra(EXTRA_CLIP_NAME)
                if (!clipName.isNullOrBlank()) {
                    petWindow?.playTestClip(clipName)
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        if (screenReceiverRegistered) {
            runCatching { unregisterReceiver(screenReceiver) }
            screenReceiverRegistered = false
        }
        petWindow?.destroy()
        petWindow = null
        bubbleWindow.destroy()
        soundPlayer.release()
        serviceScope.cancel()
        _state.value = PetServiceState(isRunning = false)
        requestTileRefresh()
        ColumbinaWidgetProvider.refreshAll(applicationContext)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundCompat() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun updateNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val visibilityAction = NotificationCompat.Action.Builder(
            0,
            getString(if (isVisible) R.string.action_hide else R.string.action_show),
            serviceActionPendingIntent(1, ACTION_TOGGLE_VISIBILITY)
        ).build()

        val clickThroughAction = NotificationCompat.Action.Builder(
            0,
            getString(if (isClickThrough) R.string.action_click_through_off else R.string.action_click_through_on),
            serviceActionPendingIntent(2, ACTION_TOGGLE_CLICK_THROUGH)
        ).build()

        val sleepAction = NotificationCompat.Action.Builder(
            0,
            getString(if (isSleeping) R.string.action_wake else R.string.action_sleep),
            serviceActionPendingIntent(3, ACTION_TOGGLE_SLEEP)
        ).build()

        val contentText = when {
            !isVisible -> getString(R.string.notification_text_hidden)
            isSleeping -> getString(R.string.notification_text_sleep)
            else -> getString(R.string.notification_text_active)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_columbina)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(contentText)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setSilent(true)
            .addAction(visibilityAction)
            .addAction(clickThroughAction)
            .addAction(sleepAction)
            .build()
    }

    private fun serviceActionPendingIntent(requestCode: Int, action: String): PendingIntent {
        val intent = Intent(this, PetForegroundService::class.java).apply {
            this.action = action
        }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun publishState() {
        _state.value = PetServiceState(
            isRunning = true,
            isVisible = isVisible,
            isClickThrough = isClickThrough,
            isSleeping = isSleeping,
            activeTestClip = activeTestClip
        )
        requestTileRefresh()
        ColumbinaWidgetProvider.refreshAll(applicationContext)
    }

    private fun requestTileRefresh() {
        runCatching {
            TileService.requestListeningState(
                applicationContext,
                ComponentName(applicationContext, PetTileService::class.java)
            )
        }
    }

    companion object {
        private const val CHANNEL_ID = "columbina_pet_channel"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_START = "com.columbina.pet.action.START"
        const val ACTION_STOP = "com.columbina.pet.action.STOP"
        const val ACTION_TOGGLE_VISIBILITY = "com.columbina.pet.action.TOGGLE_VISIBILITY"
        const val ACTION_TOGGLE_CLICK_THROUGH = "com.columbina.pet.action.TOGGLE_CLICK_THROUGH"
        const val ACTION_TOGGLE_SLEEP = "com.columbina.pet.action.TOGGLE_SLEEP"
        const val ACTION_TRIGGER_SPEECH = "com.columbina.pet.action.TRIGGER_SPEECH"
        const val ACTION_TRIGGER_SPIRIT = "com.columbina.pet.action.TRIGGER_SPIRIT"
        const val ACTION_PLAY_TEST_CLIP = "com.columbina.pet.action.PLAY_TEST_CLIP"
        const val EXTRA_CLIP_NAME = "clip_name"

        private val _state = MutableStateFlow(PetServiceState())
        val state: StateFlow<PetServiceState> = _state.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, PetForegroundService::class.java).apply {
                action = ACTION_START
            }
            context.startForegroundService(intent)
        }

        fun sendAction(context: Context, action: String) {
            val intent = Intent(context, PetForegroundService::class.java).apply {
                this.action = action
            }
            context.startService(intent)
        }

        fun playTestClip(context: Context, clipName: String) {
            val intent = Intent(context, PetForegroundService::class.java).apply {
                action = ACTION_PLAY_TEST_CLIP
                putExtra(EXTRA_CLIP_NAME, clipName)
            }
            context.startService(intent)
        }
    }
}
