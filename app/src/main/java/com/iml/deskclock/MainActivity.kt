package com.iml.deskclock

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val BgBase = Color(0xFF15171B)
private val SurfaceCard = Color(0xFF202329)
private val SurfaceElevated = Color(0xFF292D34)
private val BorderSubtle = Color(0xFF2F343D)
private val CoralPrimary = Color(0xFFFF786F)
private val TextPrimary = Color(0xFFF2F4F8)
private val TextMuted = Color(0xFF8B92A0)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        hideSystemBars()

        setContent {
            ImlDeskClockApp()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}

@Composable
fun ImlDeskClockApp() {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()

    var shiftX by remember { mutableStateOf(0.dp) }
    var shiftY by remember { mutableStateOf(0.dp) }

    var currentTime by remember { mutableStateOf(LocalTime.now()) }
    var currentDate by remember { mutableStateOf(LocalDate.now()) }
    var phoneTrack by remember { mutableStateOf(TrackInfo()) }
    var pcStatus by remember { mutableStateOf(PcStatus()) }
    var usePcSource by remember { mutableStateOf(true) }
    var hasNotifPerm by remember { mutableStateOf(false) }

    var showHostDialog by remember { mutableStateOf(false) }
    var hostInput by remember { mutableStateOf("") }

    var brightness by remember { mutableFloatStateOf(0.55f) }
    var nightDim by remember { mutableStateOf(false) }
    var showBrightnessHud by remember { mutableStateOf(false) }
    var hudTrigger by remember { mutableIntStateOf(0) }

    LaunchedEffect(brightness, nightDim) {
        activity?.window?.let { win ->
            val lp = win.attributes
            lp.screenBrightness = if (nightDim) 0.02f else brightness.coerceIn(0.01f, 1.0f)
            win.attributes = lp
        }
    }

    LaunchedEffect(hudTrigger) {
        if (hudTrigger > 0) {
            showBrightnessHud = true
            delay(1500L)
            showBrightnessHud = false
        }
    }

    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    LaunchedEffect(Unit) {
        var tick = 0
        while (true) {
            currentTime = LocalTime.now()
            currentDate = LocalDate.now()
            hasNotifPerm = MediaNotificationListener.isPermissionGranted(context)
            val queried = MediaNotificationListener.queryActiveTrack(context)
            phoneTrack = queried ?: TrackInfo(
                title = if (audioManager.isMusicActive) "Playing Media" else "No Active Media",
                artist = "Tap status pill to grant access",
                isPlaying = audioManager.isMusicActive
            )

            pcStatus = LinuxBridgeClient.fetchStatus(context)

            tick++
            if (tick % 60 == 0) {
                shiftX = (-4..4).random().dp
                shiftY = (-4..4).random().dp
            }
            delay(1000L)
        }
    }

    var batteryPct by remember { mutableIntStateOf(100) }
    var isCharging by remember { mutableStateOf(false) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                intent ?: return
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (level >= 0 && scale > 0) {
                    batteryPct = (level * 100) / scale
                }
                val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
            }
        }
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        onDispose { context.unregisterReceiver(receiver) }
    }

    val activeTrack = if (usePcSource) pcStatus.track else phoneTrack

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BgBase)
            .pointerInput(Unit) {
                detectVerticalDragGestures { change, dragAmount ->
                    if (change.position.x < size.width * 0.5f) {
                        nightDim = false
                        brightness = (brightness - dragAmount / 600f).coerceIn(0.02f, 1.0f)
                        hudTrigger++
                    }
                }
            }
            .padding(16.dp)
            .offset(x = shiftX, y = shiftY)
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                modifier = Modifier
                    .weight(0.62f)
                    .fillMaxHeight(),
                shape = RoundedCornerShape(16.dp),
                color = SurfaceCard,
                border = BorderStroke(1.dp, BorderSubtle)
            ) {
                ClockIsland(
                    time = currentTime,
                    date = currentDate,
                    batteryPct = batteryPct,
                    isCharging = isCharging,
                    pcStatus = pcStatus,
                    nightDim = nightDim,
                    onClickPcPill = {
                        hostInput = LinuxBridgeClient.getSavedHost(context)
                        showHostDialog = true
                    },
                    onToggleNightDim = { nightDim = !nightDim }
                )
            }

            Column(
                modifier = Modifier
                    .weight(0.38f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .weight(0.48f)
                        .fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = SurfaceCard,
                    border = BorderStroke(1.dp, BorderSubtle)
                ) {
                    MediaIsland(
                        track = activeTrack,
                        usePcSource = usePcSource,
                        pcOnline = pcStatus.online,
                        hasPermission = hasNotifPerm,
                        onToggleSource = { usePcSource = !usePcSource },
                        onRequestPermission = {
                            context.startActivity(
                                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        },
                        onMediaAction = { keyCode, pcAction ->
                            if (usePcSource) {
                                scope.launch {
                                    LinuxBridgeClient.sendMediaAction(context, pcAction)
                                    delay(150L)
                                    pcStatus = LinuxBridgeClient.fetchStatus(context)
                                }
                            } else {
                                sendMediaKey(audioManager, keyCode)
                                phoneTrack = phoneTrack.copy(isPlaying = !phoneTrack.isPlaying)
                            }
                        }
                    )
                }

                Surface(
                    modifier = Modifier
                        .weight(0.52f)
                        .fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = SurfaceCard,
                    border = BorderStroke(1.dp, BorderSubtle)
                ) {
                    PomodoroIsland(context = context)
                }
            }
        }

        AnimatedVisibility(
            visible = showBrightnessHud,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = SurfaceElevated,
                border = BorderStroke(1.dp, CoralPrimary)
            ) {
                Text(
                    text = "BRIGHTNESS  ${(brightness * 100).toInt()}%",
                    color = TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
        }

        if (showHostDialog) {
            AlertDialog(
                onDismissRequest = { showHostDialog = false },
                containerColor = SurfaceCard,
                titleContentColor = TextPrimary,
                textContentColor = TextMuted,
                title = {
                    Text(
                        text = "PC Bridge Wi-Fi Host",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Leave empty to auto-discover over Wi-Fi LAN, or enter laptop IP:",
                            fontSize = 12.sp
                        )
                        OutlinedTextField(
                            value = hostInput,
                            onValueChange = { hostInput = it },
                            singleLine = true,
                            placeholder = { Text("e.g. 192.168.1.15", color = TextMuted) }
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        LinuxBridgeClient.saveHost(context, hostInput)
                        showHostDialog = false
                        scope.launch {
                            pcStatus = LinuxBridgeClient.fetchStatus(context)
                        }
                    }) {
                        Text("SAVE", color = CoralPrimary, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        LinuxBridgeClient.saveHost(context, "")
                        showHostDialog = false
                        scope.launch {
                            LinuxBridgeClient.discoverHost(context)
                            pcStatus = LinuxBridgeClient.fetchStatus(context)
                        }
                    }) {
                        Text("AUTO SCAN", color = TextPrimary)
                    }
                }
            )
        }
    }
}

@Composable
private fun ClockIsland(
    time: LocalTime,
    date: LocalDate,
    batteryPct: Int,
    isCharging: Boolean,
    pcStatus: PcStatus,
    nightDim: Boolean,
    onClickPcPill: () -> Unit,
    onToggleNightDim: () -> Unit
) {
    val dateFormatter = remember { DateTimeFormatter.ofPattern("EEE, MMM dd", Locale.ENGLISH) }
    val hhMm = remember(time.hour, time.minute) {
        String.format(Locale.US, "%02d:%02d", time.hour, time.minute)
    }
    val ss = remember(time.second) {
        String.format(Locale.US, ":%02d", time.second)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = date.format(dateFormatter).uppercase(Locale.ENGLISH),
                color = TextMuted,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 2.sp
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = SurfaceElevated,
                    border = BorderStroke(1.dp, if (pcStatus.online) CoralPrimary else BorderSubtle),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { onClickPcPill() }
                ) {
                    Text(
                        text = if (pcStatus.online) "PC ${pcStatus.cpu}% · RAM ${pcStatus.ram}%" else "PC OFFLINE",
                        color = if (pcStatus.online) TextPrimary else TextMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = SurfaceElevated,
                    border = BorderStroke(1.dp, if (isCharging) CoralPrimary else BorderSubtle)
                ) {
                    Text(
                        text = if (isCharging) "CHG $batteryPct%" else "BAT $batteryPct%",
                        color = if (isCharging) CoralPrimary else TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.Bottom
        ) {
            Text(
                text = hhMm,
                color = TextPrimary,
                style = TextStyle(
                    fontSize = 118.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    fontFeatureSettings = "tnum"
                )
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = ss,
                color = CoralPrimary,
                style = TextStyle(
                    fontSize = 36.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    fontFeatureSettings = "tnum"
                ),
                modifier = Modifier.padding(bottom = 18.dp)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "SWIPE LEFT TO DIM",
                color = TextMuted,
                fontSize = 11.sp,
                letterSpacing = 1.2.sp
            )

            Surface(
                shape = RoundedCornerShape(50),
                color = if (nightDim) CoralPrimary else SurfaceElevated,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { onToggleNightDim() }
            ) {
                Text(
                    text = if (nightDim) "NIGHT DIM: ON" else "NIGHT DIM: OFF",
                    color = if (nightDim) BgBase else TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun MediaIsland(
    track: TrackInfo,
    usePcSource: Boolean,
    pcOnline: Boolean,
    hasPermission: Boolean,
    onToggleSource: () -> Unit,
    onRequestPermission: () -> Unit,
    onMediaAction: (Int, String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "MEDIA",
                    color = TextMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.5.sp
                )
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (usePcSource) CoralPrimary else SurfaceElevated,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { onToggleSource() }
                ) {
                    Text(
                        text = if (usePcSource) "SRC: PC" else "SRC: PHONE",
                        color = if (usePcSource) BgBase else TextPrimary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(50),
                color = SurfaceElevated,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { if (!usePcSource && !hasPermission) onRequestPermission() }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    val isActive = if (usePcSource) (pcOnline && track.isPlaying) else (!hasPermission || track.isPlaying)
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (isActive) CoralPrimary else TextMuted)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = when {
                            usePcSource && !pcOnline -> "OFFLINE"
                            !usePcSource && !hasPermission -> "GRANT"
                            track.isPlaying -> "PLAYING"
                            else -> "IDLE"
                        },
                        color = if (isActive) CoralPrimary else TextMuted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = track.title,
                color = TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier.basicMarquee()
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = track.artist,
                color = TextMuted,
                fontSize = 12.sp,
                maxLines = 1,
                modifier = Modifier.basicMarquee()
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            MediaIconButton(size = 40.dp, bg = SurfaceElevated, onClick = {
                onMediaAction(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "previous")
            }) {
                Canvas(modifier = Modifier.size(14.dp)) {
                    drawRect(TextPrimary, topLeft = Offset(0f, 0f), size = androidx.compose.ui.geometry.Size(size.width * 0.2f, size.height))
                    val path = Path().apply {
                        moveTo(size.width, 0f)
                        lineTo(size.width * 0.25f, size.height * 0.5f)
                        lineTo(size.width, size.height)
                        close()
                    }
                    drawPath(path, TextPrimary)
                }
            }

            MediaIconButton(size = 50.dp, bg = CoralPrimary, onClick = {
                onMediaAction(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "play-pause")
            }) {
                Canvas(modifier = Modifier.size(18.dp)) {
                    if (track.isPlaying) {
                        val barW = size.width * 0.28f
                        drawRect(BgBase, topLeft = Offset(size.width * 0.15f, 0f), size = androidx.compose.ui.geometry.Size(barW, size.height))
                        drawRect(BgBase, topLeft = Offset(size.width * 0.57f, 0f), size = androidx.compose.ui.geometry.Size(barW, size.height))
                    } else {
                        val path = Path().apply {
                            moveTo(size.width * 0.15f, 0f)
                            lineTo(size.width * 0.95f, size.height * 0.5f)
                            lineTo(size.width * 0.15f, size.height)
                            close()
                        }
                        drawPath(path, BgBase)
                    }
                }
            }

            MediaIconButton(size = 40.dp, bg = SurfaceElevated, onClick = {
                onMediaAction(KeyEvent.KEYCODE_MEDIA_NEXT, "next")
            }) {
                Canvas(modifier = Modifier.size(14.dp)) {
                    val path = Path().apply {
                        moveTo(0f, 0f)
                        lineTo(size.width * 0.75f, size.height * 0.5f)
                        lineTo(0f, size.height)
                        close()
                    }
                    drawPath(path, TextPrimary)
                    drawRect(TextPrimary, topLeft = Offset(size.width * 0.8f, 0f), size = androidx.compose.ui.geometry.Size(size.width * 0.2f, size.height))
                }
            }
        }
    }
}

@Composable
private fun MediaIconButton(
    size: androidx.compose.ui.unit.Dp,
    bg: Color,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(bg)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun PomodoroIsland(context: Context) {
    val presets = remember { listOf(25, 50, 5, 15) }
    var presetIdx by remember { mutableIntStateOf(0) }
    var totalSeconds by remember { mutableIntStateOf(presets[0] * 60) }
    var remainingSeconds by remember { mutableIntStateOf(presets[0] * 60) }
    var isRunning by remember { mutableStateOf(false) }

    LaunchedEffect(isRunning) {
        while (isRunning && remainingSeconds > 0) {
            delay(1000L)
            remainingSeconds--
            if (remainingSeconds == 0) {
                isRunning = false
                vibrateDone(context)
            }
        }
    }

    val mins = remainingSeconds / 60
    val secs = remainingSeconds % 60
    val progress = if (totalSeconds > 0) remainingSeconds.toFloat() / totalSeconds else 0f

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "FOCUS TIMER",
                color = TextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.5.sp
            )
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = SurfaceElevated,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        isRunning = false
                        presetIdx = (presetIdx + 1) % presets.size
                        totalSeconds = presets[presetIdx] * 60
                        remainingSeconds = totalSeconds
                    }
            ) {
                Text(
                    text = "${presets[presetIdx]}M",
                    color = CoralPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = String.format(Locale.US, "%02d : %02d", mins, secs),
                color = TextPrimary,
                style = TextStyle(
                    fontSize = 36.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    fontFeatureSettings = "tnum"
                )
            )
            Spacer(modifier = Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(SurfaceElevated)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .fillMaxHeight()
                        .background(CoralPrimary)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = CoralPrimary,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { isRunning = !isRunning }
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 8.dp)) {
                    Text(
                        text = if (isRunning) "PAUSE" else "START",
                        color = BgBase,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = SurfaceElevated,
                modifier = Modifier
                    .weight(0.7f)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        isRunning = false
                        remainingSeconds = totalSeconds
                    }
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 8.dp)) {
                    Text(
                        text = "RESET",
                        color = TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

private fun sendMediaKey(audioManager: AudioManager, keyCode: Int) {
    audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
    audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
}

@Suppress("DEPRECATION")
private fun vibrateDone(context: Context) {
    val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val mgr = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
        mgr.defaultVibrator
    } else {
        context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    }
    vibrator.vibrate(VibrationEffect.createOneShot(400L, VibrationEffect.DEFAULT_AMPLITUDE))
}
