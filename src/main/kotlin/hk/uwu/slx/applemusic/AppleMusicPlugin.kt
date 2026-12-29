/*
 * Copyright (C) 2025-2026 HChenX
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package hk.uwu.slx.applemusic

import android.app.Application
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.os.Handler
import android.os.Looper
import com.hchen.hooktool.kt.hook
import com.hchen.hooktool.reflect.Reflect
import com.hchen.superlyricx.plugin.api.AppHookContext
import com.hchen.superlyricx.plugin.api.AppHookPlugin
import com.hchen.superlyricx.plugin.api.PluginLyricDoc
import com.hchen.superlyricx.plugin.api.PluginLyricLine
import com.hchen.superlyricx.plugin.api.SubmitOptions
import org.luckypray.dexkit.query.FindClass
import org.luckypray.dexkit.query.matchers.ClassMatcher
import java.lang.reflect.Method
import java.lang.reflect.Modifier

class AppleMusicPlugin : AppHookPlugin {
    override fun onHookPackage(context: AppHookContext) {
        if (context.packageName == APPLE_MUSIC) AppleHooks(context).install()
    }
}

private class AppleHooks(private val context: AppHookContext) {
    private val loader = context.appClassLoader
    private val playbackItem = loader.loadClass("$APPLE_MUSIC.model.PlaybackItem")
    private val viewModelClass = loader.loadClass("$APPLE_MUSIC.player.viewmodel.PlayerLyricsViewModel")
    private val main = Handler(Looper.getMainLooper())
    private val requestToken = Any()
    private var application: Application? = null
    private var viewModel: Any? = null
    private val loadLyrics by lazy { viewModelClass.voidMethod(playbackItem) }
    private var lastRequestedId: String? = null

    @Volatile private var localTrack: AppleTrack? = null

    fun install() {
        val songPtr = loader.loadClass("$APPLE_MUSIC.ttml.javanative.model.SongInfo\$SongInfoPtr")
        hook(viewModelClass.voidMethod(songPtr)) {
            after {
                val song = arg(0)?.read("get") ?: return@after
                runCatching { onSong(song) }.onFailure { context.logger.w("Cannot read Apple lyrics", it) }
            }
        }
        hook(MediaSession::class.java) {
            method("setMetadata", MediaMetadata::class.java) {
                after {
                    localTrack = (arg(0) as? MediaMetadata)?.let { metadata ->
                        AppleTrack(
                            appleId = metadata.getString("$APPLE_MUSIC.playback.metadata.METADATA_KEY_MEDIA_ID"),
                            mediaId = metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID),
                            title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty(),
                            artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty(),
                        )
                    }
                }
            }
        }
        hook("$APPLE_MUSIC.AppleMusicApplication", loader) {
            method("onCreate") {
                after {
                    val app = thisObject as Application
                    application = app
                    runCatching { hookQueue(app) }.onFailure { context.logger.w("Apple queue hook unavailable", it) }
                }
            }
        }
        // 部分版本的队列回调被混淆；只接收队列构建路径上的 PlaybackItem。
        hook("$APPLE_MUSIC.model.BaseContentItem", loader) {
            method("setId", String::class.java) {
                after {
                    val item = thisObject ?: return@after
                    if (!playbackItem.isInstance(item) || usableId(arg(0) as? String) == null) return@after
                    val stack = Thread.currentThread().stackTrace
                    if (stack.any { "getItemAtIndex" in it.methodName } && stack.any { it.methodName.startsWith("accept") }) {
                        schedule(item)
                    }
                }
            }
        }
    }

    private fun Class<*>.voidMethod(vararg types: Class<*>): Method = declaredMethods.first {
        !Modifier.isStatic(it.modifiers) && !it.isSynthetic && it.returnType == Void.TYPE &&
            it.parameterTypes.contentEquals(types)
    }.apply { isAccessible = true }

    private fun hookQueue(app: Application) {
        val version = app.packageManager.getPackageInfo(APPLE_MUSIC, 0).longVersionCode
        val cache = context.dexKit.cacheFor(APPLE_MUSIC, version)
        val key = "apple_pm_class_v1"
        val managerName = cache.getString(key) ?: context.dexKit.open(context.applicationInfo.sourceDir).use { dex ->
            val matcher = ClassMatcher.create().usingEqStrings("Unrecognized PlayerTimedTextItem.AnchorType: ")
            val found = dex.findClass(FindClass.create().matcher(matcher))
            found.firstOrNull()?.name ?: error("MediaPlaybackManager not found")
        }
        val manager = loader.loadClass(managerName)
        val controller = loader.loadClass("$APPLE_MUSIC.playback.controller.MediaPlayerController")
        val queueItem = loader.loadClass("$APPLE_MUSIC.playback.model.PlayerQueueItem")
        for (types in listOf(arrayOf(controller, queueItem, queueItem), arrayOf(controller, queueItem))) {
            val target = runCatching { manager.voidMethod(*types) }.getOrNull() ?: continue
            hook(target) {
                before {
                    val media = arg(types.lastIndex)?.read("getItem") ?: return@before
                    val item = Reflect.getObjectFieldIfExists(media, "playbackItem") ?: media
                    if (playbackItem.isInstance(item)) schedule(item)
                }
            }
            cache.putString(key, managerName)
        }
    }

    // 同一轮队列更新只请求最后一首；ViewModel 只能在主线程创建和调用。
    @Synchronized
    private fun schedule(item: Any) {
        main.removeCallbacksAndMessages(requestToken)
        main.postDelayed({
            val id = usableId(item.read("getId")?.toString())
            if (id != null && id == lastRequestedId) return@postDelayed
            runCatching {
                if (item.reportsNoLyrics()) {
                    if (id != null && submit(id, null)) lastRequestedId = id
                } else {
                    val app = application ?: return@postDelayed
                    val model = viewModel ?: Reflect.newInstance(viewModelClass, app).also { viewModel = it }
                    loadLyrics.invoke(model, item)
                    lastRequestedId = id
                }
            }.onFailure { context.logger.w("Apple lyric request failed", it) }
        }, requestToken, 350L)
    }

    private fun onSong(song: Any) {
        val id = usableId(song.read("getAdamId")?.toString()) ?: return
        runCatching {
            val locale = loader.loadClass("$APPLE_MUSIC.playback.util.LocaleUtil")
            val language = Reflect.callStaticMethod(locale, "getSystemLyricsLanguage") as? String
            if (!language.isNullOrEmpty()) Reflect.callMethod(song, "setTranslation", language)
        }.onFailure { context.logger.d("Apple translation unavailable: ${it.message}") }
        val lines = AppleLyrics.extract(song)
        if (lines.isNotEmpty()) submit(id, lines)
    }

    // 只有三个歌词标志均为 false 时才传 null；读取失败不能判为纯音乐。
    private fun submit(itemId: String, lines: List<PluginLyricLine>?): Boolean {
        val track = context.bridge.currentTrack() ?: return false
        val id = track.verifiedId(itemId, localTrack) ?: return false
        if (lines == null) {
            return context.bridge.submitPureMusic(APPLE_MUSIC, track.title, track.artist, track.durationMs)
        }
        val doc = PluginLyricDoc(lines, track.title, track.artist, track.album, track.durationMs, id)
        return context.bridge.submitLyric(
            APPLE_MUSIC, doc,
            SubmitOptions(
                enableCoreOffsetCalibration = context.config.getBoolean("enable_core_calibration", false),
                sourceLabel = "Apple Music",
            ),
        )
    }
}
