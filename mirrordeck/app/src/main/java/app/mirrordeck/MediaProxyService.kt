package app.mirrordeck

import android.media.browse.MediaBrowser.MediaItem
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.service.media.MediaBrowserService

/**
 * Shows whatever plays on the phone in Android Auto's own media screen, by repeating that app's
 * title, artwork and state and passing the buttons back to it. It plays nothing itself.
 */
class MediaProxyService : MediaBrowserService() {
    private lateinit var session: MediaSession
    private val refresh: () -> Unit = { repeatState() }

    override fun onCreate() {
        super.onCreate()
        session = MediaSession(this, "MirrorDeck").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { MediaControl.transport?.play() ?: MediaControl.playPause(this@MediaProxyService) }
                override fun onPause() { MediaControl.transport?.pause() }
                override fun onStop() { MediaControl.transport?.stop() }
                override fun onSkipToNext() = MediaControl.next(this@MediaProxyService)
                override fun onSkipToPrevious() = MediaControl.previous(this@MediaProxyService)
                override fun onPlayFromSearch(query: String?, extras: Bundle?) {
                    MediaControl.transport?.playFromSearch(query.orEmpty(), extras)
                }
                override fun onSeekTo(pos: Long) { MediaControl.transport?.seekTo(pos) }
            })
        }
        sessionToken = session.sessionToken
        MediaControl.init(this)
        MediaControl.listeners.add(refresh)
        repeatState()
    }

    override fun onDestroy() {
        MediaControl.listeners.remove(refresh)
        session.release()
        super.onDestroy()
    }

    // The framework has already checked that the package name belongs to the caller.
    override fun onGetRoot(clientPackageName: String, clientUid: Int, rootHints: Bundle?): BrowserRoot? =
        if (clientPackageName in CLIENTS || clientPackageName == packageName) BrowserRoot("root", null) else null

    override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaItem>>) =
        result.sendResult(mutableListOf())

    private fun repeatState() {
        val s = MediaControl.state
        session.setMetadata(MediaControl.metadata)
        // Custom actions are left out: their icons live in the other app's resources.
        session.setPlaybackState(PlaybackState.Builder().apply {
            setActions(s?.actions ?: PlaybackState.ACTION_PLAY)
            setState(s?.state ?: PlaybackState.STATE_PAUSED, s?.position ?: 0, s?.playbackSpeed ?: 0f,
                s?.lastPositionUpdateTime ?: android.os.SystemClock.elapsedRealtime())
        }.build())
        session.isActive = s != null
    }

    private companion object {
        val CLIENTS = setOf("com.google.android.projection.gearhead", "com.google.android.googlequicksearchbox",
            "com.google.android.carassistant", "com.android.systemui")
    }
}
