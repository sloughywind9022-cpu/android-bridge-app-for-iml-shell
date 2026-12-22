package com.iml.deskclock

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings
import android.service.notification.NotificationListenerService

data class TrackInfo(
    val title: String = "No Active Media",
    val artist: String = "Tap badge to enable metadata",
    val isPlaying: Boolean = false
)

class MediaNotificationListener : NotificationListenerService() {
    companion object {
        fun isPermissionGranted(context: Context): Boolean {
            val flat = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ) ?: return false
            val cn = ComponentName(context, MediaNotificationListener::class.java)
            return flat.contains(cn.flattenToString())
        }

        fun queryActiveTrack(context: Context): TrackInfo? {
            if (!isPermissionGranted(context)) return null
            return try {
                val mgr = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
                val cn = ComponentName(context, MediaNotificationListener::class.java)
                val controllers: List<MediaController> = mgr.getActiveSessions(cn)
                val active = controllers.firstOrNull {
                    it.playbackState?.state == PlaybackState.STATE_PLAYING
                } ?: controllers.firstOrNull() ?: return TrackInfo(
                    title = "Ready to Play",
                    artist = "Anrimian / System Media",
                    isPlaying = false
                )

                val meta = active.metadata
                val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
                    ?.takeIf { it.isNotBlank() } ?: "Unknown Track"
                val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                    ?.takeIf { it.isNotBlank() } ?: "Unknown Artist"
                val playing = active.playbackState?.state == PlaybackState.STATE_PLAYING
                TrackInfo(title = title, artist = artist, isPlaying = playing)
            } catch (_: Exception) {
                null
            }
        }
    }
}
