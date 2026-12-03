package com.example.poker.ui.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.poker.ui.util.RecordedVoiceClip
import com.example.poker.ui.util.VoiceNoteAudioManager
import kotlinx.coroutines.delay

private val VoiceGold = Color(0xFFF3C969)
private val VoiceEmerald = Color(0xFF10B981)
private val VoiceCrimson = Color(0xFFEF4444)
private val VoiceSurface = Color(0xFF0E2920)
private val VoicePillBg = Color(0xEB220B0E)

/**
 * Press-and-hold push-to-talk microphone button for table HUDs.
 * Requests [Manifest.permission.RECORD_AUDIO] on first tap if not yet granted.
 */
@Composable
fun PushToTalkMicButton(
    onVoiceClipRecorded: (RecordedVoiceClip) -> Unit,
    onHint: (String) -> Unit,
    onRecordingStateChanged: (isRecording: Boolean, elapsedMs: Long) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val latestOnClip by rememberUpdatedState(onVoiceClipRecorded)
    val latestOnHint by rememberUpdatedState(onHint)
    val latestOnRecChanged by rememberUpdatedState(onRecordingStateChanged)

    val recorderManager = remember(context) { VoiceNoteAudioManager(context) }
    var isRecording by remember { mutableStateOf(false) }
    var elapsedMs by remember { mutableLongStateOf(0L) }
    var recordStartMs by remember { mutableLongStateOf(0L) }

    DisposableEffect(recorderManager) {
        onDispose {
            recorderManager.release()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            latestOnHint("Đã cấp quyền micro — nhấn giữ nút mic để gửi tin nhắn thoại.")
        } else {
            latestOnHint("Cần cấp quyền Micro để gửi tin nhắn thoại khi chơi.")
        }
    }

    // Live elapsed timer + 15s auto-finish
    LaunchedEffect(isRecording) {
        if (!isRecording) {
            elapsedMs = 0L
            latestOnRecChanged(false, 0L)
            return@LaunchedEffect
        }
        while (isRecording) {
            val nowElapsed = (System.currentTimeMillis() - recordStartMs).coerceAtLeast(0L)
            elapsedMs = nowElapsed
            latestOnRecChanged(true, nowElapsed)
            if (nowElapsed >= VoiceNoteAudioManager.MAX_DURATION_MS) {
                isRecording = false
                val clip = recorderManager.stopRecording()
                latestOnRecChanged(false, 0L)
                if (clip != null) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    latestOnClip(clip)
                }
                break
            }
            delay(100L)
        }
    }

    val pulseTransition = rememberInfiniteTransition(label = "micPulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.14f,
        animationSpec = infiniteRepeatable(
            animation = tween(550, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "micScale"
    )

    val containerColor = if (isRecording) VoiceCrimson else VoiceSurface
    val borderColor = if (isRecording) Color(0xFFFCA5A5) else VoiceGold.copy(alpha = 0.55f)
    val iconTint = if (isRecording) Color.White else VoiceGold

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(48.dp)
            .scale(if (isRecording) pulseScale else 1f)
            .clip(CircleShape)
            .background(containerColor)
            .border(if (isRecording) 2.dp else 1.dp, borderColor, CircleShape)
            .semantics {
                contentDescription = "Nhấn giữ để gửi tin nhắn thoại"
            }
            .testTag("table_voice_mic_button")
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        val hasPerm = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (!hasPerm) {
                            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            return@detectTapGestures
                        }

                        val started = recorderManager.startRecording()
                        if (!started) {
                            latestOnHint("Không thể mở micro. Vui lòng thử lại.")
                            return@detectTapGestures
                        }

                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        recordStartMs = System.currentTimeMillis()
                        isRecording = true

                        val released = try {
                            tryAwaitRelease()
                        } catch (_: Exception) {
                            false
                        }

                        if (isRecording) {
                            isRecording = false
                            latestOnRecChanged(false, 0L)
                            val clip = recorderManager.stopRecording()
                            if (clip != null) {
                                latestOnClip(clip)
                            } else if (released) {
                                latestOnHint("Giữ nút mic lâu hơn một chút để gửi tin nhắn thoại.")
                            }
                        }
                    }
                )
            }
    ) {
        Icon(
            imageVector = Icons.Filled.Mic,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(22.dp)
        )
    }
}

/**
 * Floating recording status pill shown while holding the push-to-talk mic button.
 */
@Composable
fun VoiceRecordingPill(
    isRecording: Boolean,
    elapsedMs: Long,
    modifier: Modifier = Modifier
) {
    val dotTransition = rememberInfiniteTransition(label = "recDot")
    val dotScale by dotTransition.animateFloat(
        initialValue = 0.75f,
        targetValue = 1.2f,
        animationSpec = infiniteRepeatable(
            animation = tween(420, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "recDotScale"
    )

    AnimatedVisibility(
        visible = isRecording,
        enter = fadeIn(tween(140)) + scaleIn(tween(140), initialScale = 0.92f),
        exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.92f),
        modifier = modifier
    ) {
        val secText = String.format("%.1fs", (elapsedMs / 1000f).coerceAtLeast(0f))
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = VoicePillBg,
            border = BorderStroke(1.2.dp, VoiceCrimson.copy(alpha = 0.85f)),
            shadowElevation = 6.dp
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .scale(dotScale)
                        .clip(CircleShape)
                        .background(VoiceCrimson)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Đang thu âm $secText • Thả để gửi",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

/**
 * Animated pulsing speaker indicator shown on the seat card of a player whose voice clip is playing.
 */
@Composable
fun SpeakingSpeakerBadge(
    isSpeaking: Boolean,
    modifier: Modifier = Modifier
) {
    val waveTransition = rememberInfiniteTransition(label = "speakerWave")
    val waveScale by waveTransition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(380, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "speakerScale"
    )

    AnimatedVisibility(
        visible = isSpeaking,
        enter = fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.7f),
        exit = fadeOut(tween(180)) + scaleOut(tween(180), targetScale = 0.7f),
        modifier = modifier
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = VoiceEmerald,
            border = BorderStroke(1.dp, VoiceGold),
            shadowElevation = 4.dp,
            modifier = Modifier
                .scale(waveScale)
                .testTag("player_speaking_badge")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = "Đang phát tin nhắn thoại",
                    tint = Color(0xFF041A12),
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}
