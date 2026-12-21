package com.bongorian.signa1

import androidx.core.view.WindowCompat
import androidx.core.graphics.drawable.toDrawable
import android.app.Dialog
import android.content.ContentUris
import android.content.Context
import android.content.DialogInterface
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.ImageDecoder.ImageInfo
import android.graphics.ImageDecoder.OnHeaderDecodedListener
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioManager.OnAudioFocusChangeListener
import android.media.MediaPlayer
import android.media.MediaPlayer.OnCompletionListener
import android.media.MediaPlayer.OnVideoSizeChangedListener
import android.net.Uri
import android.os.CancellationSignal
import android.provider.MediaStore
import android.text.TextUtils
import android.text.format.DateFormat
import android.util.Size
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ScaleGestureDetector.SimpleOnScaleGestureListener
import android.view.Surface
import android.view.TextureView
import android.view.TextureView.SurfaceTextureListener
import android.view.View
import android.view.Window
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.SeekBar.OnSeekBarChangeListener
import android.widget.TextView
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * App-owned mixed-media viewer. Only the visible item is decoded; close releases playback before
 * camera attachment. No gallery permission, external player, or camera ownership overlap.
 */
internal class MediaPreview(val a: MainActivity, val initial: Uri?, val initialVideo: Boolean, val imported: Boolean = false) {
    internal class Item(
        val uri: Uri,
        val video: Boolean,
        val raw: Boolean,
        val taken: Long,
        val name: String?,
    )

    val dialog: Dialog
    val panel: LinearLayout
    val media: FrameLayout
    val title: TextView
    val page: TextView
    val notice: TextView
    val previous: ImageView
    val next: ImageView
    val play: TextView
    val time: TextView
    val external: ImageView
    val signal: TextView
    private val remix = a.button(a.getString(R.string.studio_label)).apply {
        tag = "media-studio"
        visibility = View.GONE
        setPadding(a.dp(8f), 0, a.dp(8f), 0)
        contentDescription = a.getString(R.string.studio_open)
        setOnClickListener {
            val selected = items.getOrNull(index) ?: return@setOnClickListener
            if (!selected.video && !selected.raw && a.creative.editable) {
                // Configure before dismiss() reattaches the surface. Reversing these
                // calls can invalidate the pending attach and leave the preview black.
                a.enterTap(TapInput(selected.uri, video = false, studio = true))
                dismiss()
            }
        }
    }
    val footer: LinearLayout
    val navigation: LinearLayout
    var savedSignal: SavedSignal? = null
    var signalDialog: Dialog? = null
    val seek: SeekBar
    val worker: ExecutorService = Executors.newSingleThreadExecutor()
    val scan: CancellationSignal = CancellationSignal()
    val items: MutableList<Item> = ArrayList<Item>()
    var index: Int = 0

    @Volatile var generation: Int = 0

    @Volatile var closed: Boolean = false
    var cameraReleased: Boolean = false
    var prepared: Boolean = false
    var seeking: Boolean = false
    var focusGranted: Boolean = false
    var videoFrameSeen: Boolean = false
    var image: ImageView? = null
    var video: TextureView? = null
    var player: MediaPlayer? = null
    var videoSurface: Surface? = null
    var zoom: Float = 1f
    var videoW: Int = 0
    var videoH: Int = 0
    val audio: AudioManager?
    var focus: AudioFocusRequest? = null

    fun show() {
        a.mediaPreview = this
        a.ready(false)
        a.handler.removeCallbacks(a.previewAcknowledgement)
        a.engine.detach()
        a.engine.gl.post(
            Runnable@{
                a.handler.post(
                    Runnable@{
                        cameraReleased = true
                        if (!closed && video != null && video!!.isAvailable())
                            prepareVideo(
                                generation,
                                video!!.surfaceTexture,
                            )
                    }
                )
            }
        )
        dialog.show()
        dialog.window!!.setLayout(-1, -1)
        panel.requestApplyInsets()
        media.addView(notice, FrameLayout.LayoutParams(-1, -1))
        worker.execute(
            Runnable@{
                val found = scan()
                a.handler.post(
                    Runnable@{
                        if (closed) return@Runnable
                        items.addAll(found)
                        index = 0
                        for (n in items.indices) if (items.get(n).uri == initial) {
                            index = n
                            break
                        }
                        if (items.isEmpty()) {
                            footer.visibility = View.GONE
                            navigation.visibility = View.GONE
                            title.text = a.getString(R.string.photo_open)
                            notice.text = a.getString(R.string.photo_empty)
                            previous.isEnabled = false; next.isEnabled = false; external.isEnabled = false
                            play.visibility = View.GONE; seek.visibility = View.GONE
                            signal.isEnabled = false; signal.text = a.getString(R.string.saved_signal_missing)
                        } else showItem()
                    }
                )
            }
        )
    }

    fun scan(): MutableList<Item> {
        if (imported && initial != null) return mutableListOf(Item(initial, false,
            runCatching { a.contentResolver.getType(requireNotNull(initial))?.contains("dng") == true }.getOrDefault(false), 0, null))
        val found: MutableList<Item> = ArrayList<Item>()
        val projection =
            arrayOf<String>(
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.MEDIA_TYPE,
                MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.DATE_ADDED,
                MediaStore.MediaColumns.DATE_TAKEN,
            )
        val selection =
            "(" +
                MediaStore.Files.FileColumns.MEDIA_TYPE +
                "=1 OR " +
                MediaStore.Files.FileColumns.MEDIA_TYPE +
                "=3) AND " +
                MediaStore.MediaColumns.IS_PENDING +
                "=0 AND (" +
                MediaStore.MediaColumns.RELATIVE_PATH +
                "=? OR " +
                MediaStore.MediaColumns.RELATIVE_PATH +
                "=? OR " +
                MediaStore.MediaColumns.RELATIVE_PATH +
                "=?)"
        try {
            a.contentResolver
                .query(
                    MediaStore.Files.getContentUri("external"),
                    projection,
                    selection,
                    arrayOf<String>("DCIM/5igna1/", "Pictures/5igna1/", "Movies/5igna1/"),
                    MediaStore.MediaColumns.DATE_ADDED +
                        " DESC, " +
                        MediaStore.Files.FileColumns._ID +
                        " DESC",
                    scan,
                )
                .use { cursor ->
                    if (cursor != null)
                        while (cursor.moveToNext()) {
                            val movie = cursor.getInt(1) == 3
                            val mime = cursor.getString(2)
                            val taken = cursor.getLong(5)
                            found.add(
                                Item(
                                    ContentUris.withAppendedId(
                                        if (movie) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                                        else MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                                        cursor.getLong(0),
                                    ),
                                    movie,
                                    mime != null && mime.contains("dng"),
                                    if (taken > 0) taken else cursor.getLong(4) * 1000,
                                    cursor.getString(3),
                                )
                            )
                        }
                }
        } catch (ignored: Exception) {}
        if (initial != null && found.stream().noneMatch { item: Item? -> item!!.uri == initial }) {
            var mime: String? = null
            try {
                mime = a.contentResolver.getType(initial)
            } catch (ignored: Exception) {}
            found.add(
                0,
                Item(
                    initial,
                    initialVideo,
                    mime != null && mime.contains("dng"),
                    System.currentTimeMillis(),
                    "",
                ),
            )
        }
        return found
    }

    fun move(delta: Int) {
        if (closed || index + delta < 0 || index + delta >= items.size) return
        index += delta
        showItem()
    }

    fun showItem() {
        if (closed || items.isEmpty()) return
        footer.visibility = View.VISIBLE
        val ticket = ++generation
        signalDialog?.dismiss()
        signalDialog = null
        savedSignal = null
        signal.isEnabled = false
        signal.text = a.getString(R.string.saved_signal_loading)
        releasePlayback()
        media.removeAllViews()
        image = null
        video = null
        zoom = 1f
        videoH = 0
        videoW = videoH
        prepared = false
        seeking = false
        videoFrameSeen = false
        val item = items.get(index)
        val date =
            DateFormat.getDateFormat(a).format(Date(item.taken)) +
                " · " +
                DateFormat.getTimeFormat(a).format(Date(item.taken))
        val format = if (item.video) "MP4" else if (item.raw) "RAW" else if (imported) "PHOTO" else "JPG"
        title.text = a.getString(R.string.media_date_format, if (imported) a.getString(R.string.photo_imported) else date, format)
        page.text = a.getString(R.string.media_counter, index + 1, items.size)
        navigation.visibility = if (items.size > 1) View.VISIBLE else View.GONE
        previous.setEnabled(index > 0)
        previous.setAlpha(if (index > 0) 1f else .25f)
        next.setEnabled(index + 1 < items.size)
        next.setAlpha(if (index + 1 < items.size) 1f else .25f)
        remix.visibility = if (!item.raw && !item.video && a.externalCapture == null) View.VISIBLE else View.GONE
        play.setVisibility(if (item.video) View.VISIBLE else View.GONE)
        play.setEnabled(false)
        seek.setVisibility(if (item.video) View.VISIBLE else View.GONE)
        seek.setEnabled(false)
        seek.setProgress(0)
        time.visibility = if (item.video) View.VISIBLE else View.GONE
        time.setText(if (item.video) "0:00 / —" else a.getString(R.string.media_gestures))
        notice.setText(a.getString(R.string.media_loading))
        notice.setVisibility(View.VISIBLE)
        worker.execute {
            val metadata = runCatching {
                if (item.video) VideoMetadata.read(a,item.uri)
                else a.contentResolver.openInputStream(item.uri)?.use { input ->
                    val exif = androidx.exifinterface.media.ExifInterface(input)
                    val candidates = listOf(androidx.exifinterface.media.ExifInterface.TAG_USER_COMMENT,
                        androidx.exifinterface.media.ExifInterface.TAG_IMAGE_DESCRIPTION).mapNotNull { SavedSignal.read(exif.getAttribute(it)) }
                    candidates.firstOrNull { it.state != null } ?: candidates.firstOrNull()
                }
            }.getOrNull()
            a.handler.post {
                if (!closed && ticket == generation) {
                    savedSignal = metadata
                    signal.text = metadata?.let { a.getString(R.string.saved_signal_label, it.chain) }
                        ?: a.getString(R.string.saved_signal_missing)
                    signal.isEnabled = metadata != null
                }
            }
        }
        if (item.video) {
            video = TextureView(a)
            media.addView(video, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
            video!!.setSurfaceTextureListener(
                object : SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(
                        texture: SurfaceTexture,
                        w: Int,
                        h: Int,
                    ) {
                        prepareVideo(ticket, texture)
                    }

                    override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) {}

                    override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean {
                        if (ticket == generation) releasePlayback()
                        return true
                    }

                    override fun onSurfaceTextureUpdated(t: SurfaceTexture) {
                        if (ticket == generation) {
                            videoFrameSeen = true
                            notice.setVisibility(View.GONE)
                        }
                    }
                }
            )
        } else {
            image = ImageView(a)
            image!!.setScaleType(ImageView.ScaleType.FIT_CENTER)
            media.addView(image, FrameLayout.LayoutParams(-1, -1))
            worker.execute(
                Runnable@{
                    if (closed || ticket != generation) return@Runnable
                    var bitmap: Bitmap? = null
                    try {
                        if (item.raw)
                            bitmap =
                                a.contentResolver.loadThumbnail(item.uri, Size(1536, 1536), scan)
                        else
                            bitmap =
                                ImageDecoder.decodeBitmap(
                                    ImageDecoder.createSource(
                                        a.contentResolver,
                                        item.uri,
                                    ),
                                    OnHeaderDecodedListener {
                                        decoder: ImageDecoder?,
                                        info: ImageInfo?,
                                        source: ImageDecoder.Source? ->
                                        val size = info!!.size
                                        val scale = min(1f, 2048f / max(size.width, size.height))
                                        decoder!!.setTargetSize(
                                            max(1, Math.round(size.width * scale)),
                                            max(1, Math.round(size.height * scale)),
                                        )
                                        decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE)
                                    },
                                )
                    } catch (ignored: Exception) {} catch (ignored: OutOfMemoryError) {}
                    val result = bitmap
                    a.handler.post(
                        Runnable@{
                            if (closed || ticket != generation) {
                                if (result != null) result.recycle()
                                return@Runnable
                            }
                            if (result == null) {
                                notice.setText(a.getString(R.string.media_preview_unavailable))
                                return@Runnable
                            }
                            image!!.setImageBitmap(result)
                            notice.setVisibility(View.GONE)
                        }
                    )
                }
            )
        }
        media.addView(notice, FrameLayout.LayoutParams(-1, -1))
    }

    fun prepareVideo(ticket: Int, texture: SurfaceTexture?) {
        if (closed || ticket != generation || !cameraReleased || player != null) return
        val item = items.get(index)
        if (!item.video) return
        try {
            val candidate = MediaPlayer()
            player = candidate
            videoSurface = Surface(texture)
            candidate.setSurface(videoSurface)
            candidate.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build()
            )
            candidate.setOnPreparedListener(
                OnPreparedListener@{ mp: MediaPlayer? ->
                    if (closed || ticket != generation || player !== mp) return@OnPreparedListener
                    a.handler.removeCallbacks(prepareTimeout)
                    prepared = true
                    videoW = mp!!.videoWidth
                    videoH = mp.videoHeight
                    fitVideo()
                    play.setEnabled(true)
                    seek.setEnabled(true)
                    startPlayback()
                    a.handler.post(tick)
                }
            )
            candidate.setOnVideoSizeChangedListener(
                OnVideoSizeChangedListener { mp: MediaPlayer?, w: Int, h: Int ->
                    if (player === mp) {
                        videoW = w
                        videoH = h
                        fitVideo()
                    }
                }
            )
            candidate.setOnCompletionListener(
                OnCompletionListener { mp: MediaPlayer? ->
                    if (player === mp) {
                        play.setText("▶")
                        play.setContentDescription(a.getString(R.string.media_play))
                        abandonFocus()
                    }
                }
            )
            candidate.setOnErrorListener(
                MediaPlayer.OnErrorListener { mp: MediaPlayer?, what: Int, extra: Int ->
                    if (ticket == generation) {
                        releasePlayback()
                        notice.setText(a.getString(R.string.media_preview_unavailable))
                        notice.setVisibility(View.VISIBLE)
                        play.setEnabled(false)
                        seek.setEnabled(false)
                    }
                    true
                }
            )
            candidate.setDataSource(a, item.uri)
            candidate.prepareAsync()
            a.handler.postDelayed(prepareTimeout, 12000)
        } catch (error: Exception) {
            releasePlayback()
            notice.setText(a.getString(R.string.media_preview_unavailable))
            notice.setVisibility(View.VISIBLE)
        }
    }

    val prepareTimeout: Runnable =
        object : Runnable {
            override fun run() {
                if (!closed && !prepared && player != null) {
                    releasePlayback()
                    notice.setText(a.getString(R.string.media_preview_unavailable))
                    notice.setVisibility(View.VISIBLE)
                }
            }
        }

    fun fitVideo() {
        if (video == null || videoW <= 0 || videoH <= 0 || media.width <= 0 || media.height <= 0)
            return
        val scale = min(media.width / videoW.toFloat(), media.height / videoH.toFloat())
        val p = video!!.layoutParams as FrameLayout.LayoutParams
        val w = Math.round(videoW * scale)
        val h = Math.round(videoH * scale)
        if (p.width != w || p.height != h) {
            p.width = w
            p.height = h
            p.gravity = Gravity.CENTER
            video!!.setLayoutParams(p)
        }
    }

    fun startPlayback() {
        if (!prepared || player == null) return
        try {
            if (audio != null && !focusGranted) {
                val ticket = generation
                val focusedPlayer = player
                focus =
                    AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                        .setAudioAttributes(
                            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
                        )
                        .setOnAudioFocusChangeListener(
                            OnAudioFocusChangeListener { change: Int ->
                                if (
                                    change <= 0 &&
                                        ticket == generation &&
                                        player === focusedPlayer &&
                                        prepared
                                )
                                    pausePlayback()
                            },
                            a.handler,
                        )
                        .build()
                focusGranted =
                    audio.requestAudioFocus(focus!!) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                if (!focusGranted) {
                    notice.setText(a.getString(R.string.media_play))
                    play.setText("▶")
                    play.setContentDescription(a.getString(R.string.media_play))
                    return
                }
            }
            player!!.start()
            play.setText("Ⅱ")
            play.setContentDescription(a.getString(R.string.live_pause))
        } catch (ignored: IllegalStateException) {}
    }

    fun pausePlayback() {
        if (!prepared || player == null) return
        try {
            player!!.pause()
        } catch (ignored: IllegalStateException) {}
        play.setText("▶")
        play.setContentDescription(a.getString(R.string.media_play))
        abandonFocus()
    }

    fun togglePlayback() {
        if (!prepared || player == null) return
        try {
            if (player!!.isPlaying()) pausePlayback() else startPlayback()
        } catch (ignored: IllegalStateException) {}
    }

    fun abandonFocus() {
        if (audio != null && focus != null) audio.abandonAudioFocusRequest(focus!!)
        focus = null
        focusGranted = false
    }

    val tick: Runnable =
        object : Runnable {
            override fun run() {
                if (closed || !prepared || player == null) return
                try {
                    val current = player!!.currentPosition
                    val duration = player!!.duration
                    time.text = a.getString(R.string.media_position_pair, clock(current), clock(duration))
                    if (!seeking)
                        seek.setProgress(
                            if (duration <= 0) 0 else (current * 1000L / duration).toInt()
                        )
                } catch (ignored: IllegalStateException) {}
                a.handler.postDelayed(this, 250)
            }
        }

    private fun navigationIcon(resource: Int, label: Int, name: String) =
        a.iconButton(resource, a.getString(label)).apply {
            tag = name
            setPadding(a.dp(10f), a.dp(10f), a.dp(10f), a.dp(10f))
            setColorFilter(MainActivity.WHITE)
            background = a.detailBg(MainActivity.PANEL, 0)
        }

    init {
        audio = a.getSystemService(Context.AUDIO_SERVICE) as AudioManager?
        // A floating dialog can leave a strip of the camera visible beneath the system bars.
        dialog = Dialog(a, R.style.Theme_Signa1)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        panel = LinearLayout(a)
        panel.setOrientation(LinearLayout.VERTICAL)
        panel.setBackgroundColor(MainActivity.BG)
        panel.setPadding(a.dp(16f), a.dp(8f), a.dp(16f), a.dp(8f))
        val header = a.row()
        val close = navigationIcon(R.drawable.ic_close, R.string.ui_close, "media-close")
        close.setBackgroundColor(Color.TRANSPARENT)
        header.addView(close, LinearLayout.LayoutParams(a.dp(ControlSize.STANDARD), a.dp(ControlSize.STANDARD)))
        close.setOnClickListener(OnClickListener@{ v: View? -> dismiss() })
        val heading = a.text(a.getString(R.string.media_preview_title), 14, MainActivity.WHITE)
        a.typography(heading, 15, true)
        heading.isAccessibilityHeading = true
        heading.setSingleLine(true)
        heading.ellipsize = TextUtils.TruncateAt.END
        heading.setPadding(a.dp(8f), 0, a.dp(8f), 0)
        heading.gravity = Gravity.CENTER_VERTICAL
        header.addView(heading, LinearLayout.LayoutParams(0, a.dp(ControlSize.STANDARD), 1f))
        header.addView(a.button(a.getString(R.string.photo_open)).apply {
            tag = "media-open-photo"
            textSize = 12f
            setSingleLine(true)
            setTextColor(MainActivity.LIME)
            background = a.detailBg(MainActivity.PANEL, 0)
            setPadding(a.dp(12f), 0, a.dp(12f), 0)
            setOnClickListener { a.chooseSettingsPhoto() }
        }, LinearLayout.LayoutParams(-2, a.dp(ControlSize.STANDARD)))
        external = navigationIcon(R.drawable.ic_open_external, R.string.media_open_external, "media-external")
        external.setOnClickListener(
            OnClickListener@{ v: View? ->
                if (!items.isEmpty()) a.openExternal(items.get(index).uri)
            }
        )
        panel.addView(header)
        media = MediaSurface(a)
        media.setClipChildren(true)
        media.setContentDescription(a.getString(R.string.media_gestures))
        panel.addView(media, LinearLayout.LayoutParams(-1, 0, 1f))
        media.addOnLayoutChangeListener(
            OnLayoutChangeListener@{
                v: View?,
                l: Int,
                t: Int,
                r: Int,
                b: Int,
                ol: Int,
                ot: Int,
                or: Int,
                ob: Int ->
                fitVideo()
            }
        )
        notice = a.text(a.getString(R.string.media_loading), 13, MainActivity.MUTED)
        notice.setGravity(Gravity.CENTER)
        notice.setPadding(a.dp(20f), a.dp(20f), a.dp(20f), a.dp(20f))
        footer = LinearLayout(a)
        footer.setOrientation(LinearLayout.VERTICAL)
        footer.setPadding(0, a.dp(8f), 0, 0)
        time = a.text("", 11, MainActivity.MUTED)
        time.setGravity(Gravity.CENTER)

        signal = a.button(a.getString(R.string.saved_signal_loading))
        signal.setTextSize(12f)
        signal.maxLines = 2
        signal.ellipsize = TextUtils.TruncateAt.END
        signal.gravity = Gravity.CENTER_VERTICAL
        signal.setPadding(a.dp(12f), 0, a.dp(12f), 0)
        signal.background = a.detailBg(MainActivity.PANEL, 0)
        signal.setTextColor(MainActivity.LIME)
        signal.isEnabled = false
        signal.setOnClickListener { showSignal() }
        seek = SeekBar(a)
        seek.setMax(1000)
        seek.setContentDescription(a.getString(R.string.media_position))
        seek.setProgressTintList(ColorStateList.valueOf(MainActivity.LIME))
        seek.setThumbTintList(ColorStateList.valueOf(MainActivity.LIME))
        footer.addView(seek, LinearLayout.LayoutParams(-1, a.dp(34f)))
        seek.setOnSeekBarChangeListener(
            object : OnSeekBarChangeListener {
                override fun onStartTrackingTouch(s: SeekBar?) {
                    seeking = true
                }

                override fun onStopTrackingTouch(s: SeekBar) {
                    if (prepared && player != null)
                        try {
                            player!!.seekTo((player!!.duration * s.progress / 1000L).toInt())
                        } catch (ignored: IllegalStateException) {}
                    seeking = false
                }

                override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) {}
            }
        )
        val controls = a.row()
        navigation = controls
        previous = navigationIcon(R.drawable.ic_previous, R.string.media_previous, "media-previous")
        controls.addView(previous, LinearLayout.LayoutParams(a.dp(ControlSize.STANDARD), a.dp(ControlSize.STANDARD)))
        previous.setOnClickListener(OnClickListener@{ v: View? -> move(-1) })
        page = a.text("", 13, MainActivity.WHITE)
        page.setGravity(Gravity.CENTER)
        title = a.text("", 13, MainActivity.MUTED).apply {
            setSingleLine(true); ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, a.dp(6f))
        }
        controls.addView(page, LinearLayout.LayoutParams(0, a.dp(ControlSize.STANDARD), 1f))
        play = a.button("Ⅱ")
        play.setContentDescription(a.getString(R.string.live_pause))
        val playback = a.row()
        playback.addView(play, LinearLayout.LayoutParams(a.dp(ControlSize.STANDARD), -2))
        playback.addView(time, LinearLayout.LayoutParams(0, -2, 1f))
        footer.addView(playback, 0)
        play.setOnClickListener(OnClickListener@{ v: View? -> togglePlayback() })
        next = navigationIcon(R.drawable.ic_next, R.string.media_next, "media-next")
        val np = LinearLayout.LayoutParams(a.dp(ControlSize.STANDARD), a.dp(ControlSize.STANDARD))

        controls.addView(next, np)
        next.setOnClickListener(OnClickListener@{ v: View? -> move(1) })
        panel.addView(controls, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = a.dp(8f)
            bottomMargin = a.dp(8f)
        })
        navigation.visibility = View.GONE
        footer.addView(title, 0, LinearLayout.LayoutParams(-1, -2))
        val actions = a.row()
        actions.addView(signal, LinearLayout.LayoutParams(0, a.dp(ControlSize.STANDARD), 1f))
        actions.addView(remix, LinearLayout.LayoutParams(-2, a.dp(ControlSize.STANDARD)).apply { leftMargin = a.dp(6f) })
        actions.addView(external, LinearLayout.LayoutParams(a.dp(ControlSize.STANDARD), a.dp(ControlSize.STANDARD)).apply {
            leftMargin = a.dp(8f)
        })
        footer.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = a.dp(8f) })
        panel.addView(footer)
        dialog.setContentView(panel)
        dialog.window!!.setBackgroundDrawable(MainActivity.BG.toDrawable())
        WindowCompat.setDecorFitsSystemWindows(dialog.window!!, false)
        panel.setOnApplyWindowInsetsListener(
            OnApplyWindowInsetsListener@{ v: View?, insets: WindowInsets? ->
                val safe =
                    insets!!.getInsets(
                        WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                    )
                panel.setPadding(
                    a.dp(16f) + safe.left,
                    a.dp(8f) + safe.top,
                    a.dp(16f) + safe.right,
                    a.dp(8f) + safe.bottom,
                )
                insets
            }
        )
        dialog.setOnDismissListener(OnDismissListener@{ v: DialogInterface? -> dismiss() })
    }

    fun showSignal() {
        val selected = savedSignal ?: return
        val ticket = generation
        val body = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        fun block(text: String, size: Int, color: Int, gap: Int, medium: Boolean = false): TextView {
            val label = a.text(text,size,color)
            a.typography(label,size,medium)
            label.setTextIsSelectable(true)
            body.addView(label,LinearLayout.LayoutParams(-1,-2).apply { topMargin = a.dp(gap.toFloat()) })
            return label
        }
        block(a.getString(R.string.saved_signal_heading),10,MainActivity.MUTED,0,true).letterSpacing = .12f
        block(selected.chain,18,MainActivity.WHITE,8,true)
        selected.state?.let { block(a.getString(R.string.saved_signal_level,Math.round(it.amount*100)),12,MainActivity.LIME,12,true) }
        block(a.getString(R.string.saved_signal_scope),11,MainActivity.MUTED,20)
        if (selected.state == null) block(a.getString(R.string.saved_signal_incomplete),11,MainActivity.MUTED,12)
        body.addView(View(a).apply { setBackgroundColor(MainActivity.PANEL) },
            LinearLayout.LayoutParams(-1,a.dp(1f)).apply { topMargin = a.dp(20f); bottomMargin = a.dp(16f) })
        block(a.getString(R.string.saved_signal_metadata),10,MainActivity.MUTED,0,true).letterSpacing = .12f
        val data = block(selected.description.replace(" | ","\n\n"),10,MainActivity.MUTED,10)
        data.typeface = android.graphics.Typeface.MONOSPACE
        data.setLineSpacing(a.dp(3f).toFloat(),1f)
        signalDialog = SignalSheet.content(a,a.getString(R.string.saved_signal_title),body,
            if (selected.state != null) (if (imported) R.string.photo_use_settings else R.string.saved_signal_use) else 0,
            Runnable {
                if (!closed && ticket == generation && savedSignal === selected) {
                    if (a.engine.photoBusy || a.recording) {
                        android.widget.Toast.makeText(a,R.string.ui_change_settings_after_capture_finishes,android.widget.Toast.LENGTH_SHORT).show()
                        return@Runnable
                    }
                    a.commitEffects(selected.state!!)
                    selected.experimental?.let { enabled ->
                        if (a.settings.experimentalSignals != enabled)
                            a.applySettings(CaptureSettings(a.settings).apply { experimentalSignals = enabled })
                    }
                    android.widget.Toast.makeText(a,R.string.saved_signal_applied,android.widget.Toast.LENGTH_SHORT).show()
                    if (imported) dialog.dismiss()
                }
            }, .75f)
    }

    fun releasePlayback() {
        a.handler.removeCallbacks(tick)
        a.handler.removeCallbacks(prepareTimeout)
        prepared = false
        abandonFocus()
        val old = player
        player = null
        if (old != null) {
            try {
                old.setOnPreparedListener(null)
                old.setOnCompletionListener(null)
                old.setOnErrorListener(null)
            } catch (ignored: RuntimeException) {}
            try {
                old.release()
            } catch (ignored: RuntimeException) {}
        }
        if (videoSurface != null) {
            videoSurface!!.release()
            videoSurface = null
        }
    }

    private inner class MediaSurface(context: Context) : FrameLayout(context) {
        init {
            isClickable = true
            isFocusable = true
        }

        override fun performClick(): Boolean {
            super.performClick()
            val photo = image
            if (photo != null && zoom > 1f) {
                zoom = 1f
                photo.scaleX = 1f
                photo.scaleY = 1f
                photo.translationX = 0f
                photo.translationY = 0f
            } else togglePlayback()
            return true
        }

        private val scale =
            ScaleGestureDetector(
                a,
                object : SimpleOnScaleGestureListener() {
                    override fun onScale(detector: ScaleGestureDetector): Boolean {
                        if (image == null) return false
                        zoom = max(1f, min(5f, zoom * detector.scaleFactor))
                        image!!.setScaleX(zoom)
                        image!!.setScaleY(zoom)
                        clampImage()
                        return true
                    }
                },
            )
        private var startX: Float = 0f
        private var startY: Float = 0f
        private var lastX: Float = 0f
        private var lastY: Float = 0f
        private var multiple: Boolean = false

        override fun onTouchEvent(event: MotionEvent): Boolean {
            scale.onTouchEvent(event)
            val rawX = event.rawX
            val rawY = event.rawY
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = rawX
                    startX = rawX
                    lastY = rawY
                    startY = rawY
                    multiple = false
                    panel.animate().cancel()
                    return true
                }

                MotionEvent.ACTION_POINTER_DOWN -> {
                    multiple = true
                    panel.setTranslationY(0f)
                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    if (scale.isInProgress()) return true
                    if (image != null && zoom > 1) {
                        image!!.setTranslationX(image!!.translationX + rawX - lastX)
                        image!!.setTranslationY(image!!.translationY + rawY - lastY)
                        clampImage()
                    } else if (!multiple && rawY - startY > 0 && rawY - startY > abs(rawX - startX) * 1.2f)
                        panel.setTranslationY((rawY - startY) * .75f)
                    lastX = rawX
                    lastY = rawY
                    return true
                }

                MotionEvent.ACTION_UP -> {
                    val dx = rawX - startX
                    val dy = rawY - startY
                    if (!multiple && zoom <= 1 && dy > a.dp(80f) && dy > abs(dx) * 1.2f) {
                        this@MediaPreview.dismiss()
                        return true
                    }
                    if (
                        !multiple &&
                            zoom <= 1 &&
                            abs(dx) > a.dp(64f) &&
                            abs(dx) > abs(dy) * 1.2f
                    )
                        move(if (dx < 0) 1 else -1)
                    else if (!multiple && abs(dx) < a.dp(8f) && abs(dy) < a.dp(8f))
                        performClick()
                    panel.animate().translationY(0f).setDuration(140).start()
                    return true
                }

                MotionEvent.ACTION_CANCEL -> {
                    panel.animate().translationY(0f).setDuration(140).start()
                    return true
                }
            }
            return true
        }
    }

    fun clampImage() {
        if (image == null || image!!.drawable == null) return
        val ratio =
            image!!.drawable.intrinsicWidth /
                max(
                        1,
                        image!!.drawable.intrinsicHeight,
                    )
                    .toFloat()
        val w = min(media.width.toFloat(), media.height * ratio)
        val h = w / ratio
        val maxX = max(0f, (w * zoom - media.width) / 2)
        val maxY = max(0f, (h * zoom - media.height) / 2)
        image!!.setTranslationX(max(-maxX, min(maxX, image!!.translationX)))
        image!!.setTranslationY(max(-maxY, min(maxY, image!!.translationY)))
    }

    fun dismiss() {
        if (closed) return
        closed = true
        signalDialog?.dismiss()
        signalDialog = null
        generation++
        scan.cancel()
        panel.animate().cancel()
        releasePlayback()
        worker.shutdownNow()
        if (image != null) image!!.setImageDrawable(null)
        dialog.dismiss()
        if (a.mediaPreview == this) {
            a.mediaPreview = null
            a.resumeCameraPreview()
        }
    }

    companion object {
        fun clock(millis: Int): String {
            val seconds = max(0, millis / 1000)
            return String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60)
        }
    }
}
