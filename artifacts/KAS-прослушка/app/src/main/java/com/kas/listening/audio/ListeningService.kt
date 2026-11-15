package com.kas.listening.audio

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.pm.ServiceInfo
import android.app.PendingIntent
import android.content.Intent
import android.widget.RemoteViews
import android.os.Build
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.media.*
import android.os.IBinder
import com.kas.listening.MainActivity
import com.kas.listening.R
import androidx.core.app.NotificationCompat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt

class ListeningService : Service() {
    companion object {
        const val ACTION_START = "com.kas.listening.START"
        const val ACTION_LISTENING_STARTED = "com.kas.listening.LISTENING_STARTED"
        const val ACTION_SERVICE_STATE = "com.kas.listening.SERVICE_STATE"
        const val EXTRA_RUNNING = "running"
        const val EXTRA_ERROR = "error"
        const val ACTION_STOP = "com.kas.listening.STOP"
        const val ACTION_NOTIFICATION_TOGGLE = "com.kas.listening.NOTIFICATION_TOGGLE"
        const val ACTION_GAIN = "com.kas.listening.GAIN"
        const val ACTION_NOISE = "com.kas.listening.NOISE"
        const val ACTION_EQ = "com.kas.listening.EQ"
        const val ACTION_CUSTOM_EQ = "com.kas.listening.CUSTOM_EQ"
        const val ACTION_RECORD = "com.kas.listening.RECORD"
        const val ACTION_FORMAT = "com.kas.listening.FORMAT"
        const val ACTION_MIC = "com.kas.listening.MIC"
        const val ACTION_RECORD_STATE = "com.kas.listening.RECORD_STATE"
        const val EXTRA_VALUE = "value"
        const val EXTRA_FORMAT = "format"
        const val EXTRA_BANDS = "bands"
        const val EXTRA_RECORDING = "recording"
        const val EXTRA_ELAPSED = "elapsed"
        const val EXTRA_FILE = "file"
        private const val CHANNEL = "kas_listening_v3"
        private const val MEDIA_SESSION_ACTION = "com.kas.listening.MEDIA_TOGGLE"
        private const val SAMPLE_RATE = 48_000
    }

    @Volatile private var running = false
    @Volatile private var gain = 1.7f
    @Volatile private var noiseReduction = false
    @Volatile private var eq = 1
    @Volatile private var customBands = floatArrayOf(0f, 0f, 0f, 0f, 0f)
    private var worker: Thread? = null
    private var input: AudioRecord? = null
    private var output: AudioTrack? = null
    @Volatile private var recorder: AudioRecorder? = null
    @Volatile private var recordingStarted = 0L
    @Volatile private var recordingFile = ""
    @Volatile private var recordingFormat = 0
    @Volatile private var destroying = false
    private var audioManager: AudioManager? = null
    private var settings: android.content.SharedPreferences? = null
    private lateinit var mediaSession: MediaSessionCompat

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(AudioManager::class.java)
        mediaSession = MediaSessionCompat(this, "KAS-прослушка")
        mediaSession.setCallback(object : MediaSessionCompat.Callback() {
            override fun onPlay() { startListening() }
            override fun onPause() { stopListening() }
        })
        mediaSession.setPlaybackState(PlaybackStateCompat.Builder()
            .setActions(PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE)
            .setState(PlaybackStateCompat.STATE_PAUSED, 0L, 1f)
            .build())
        mediaSession.isActive = true
        settings = getSharedPreferences("kas_settings", MODE_PRIVATE)
        recordingFormat = settings?.getInt("record_format", 0) ?: 0
        settings?.getString("eq_custom_bands", null)?.split(',')?.mapNotNull { it.toFloatOrNull() }?.take(5)?.forEachIndexed { i, v -> customBands[i] = v }
        val nm = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(CHANNEL, "KAS-прослушка", NotificationManager.IMPORTANCE_HIGH)
        channel.description = "Управление прослушиванием"
        channel.lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        channel.setShowBadge(false)
        nm.createNotificationChannel(channel)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startListening()
            ACTION_STOP -> stopListening()
            ACTION_NOTIFICATION_TOGGLE -> toggleNotificationState()
            ACTION_FORMAT -> {
                recordingFormat = intent.getIntExtra(EXTRA_VALUE, recordingFormat).coerceIn(0, 1)
                settings?.edit()?.putInt("record_format", recordingFormat)?.apply()
            }
            ACTION_MIC -> Unit
            ACTION_GAIN -> gain = intent.getFloatExtra(EXTRA_VALUE, gain)
            ACTION_NOISE -> noiseReduction = intent.getBooleanExtra(EXTRA_VALUE, noiseReduction)
            ACTION_EQ -> eq = intent.getIntExtra(EXTRA_VALUE, eq)
            ACTION_CUSTOM_EQ -> intent.getFloatArrayExtra(EXTRA_BANDS)?.let { customBands = it.copyOf(5); settings?.edit()?.putString("eq_custom_bands", customBands.joinToString(","))?.apply() }
            ACTION_RECORD -> {
                recordingFormat = intent.getIntExtra(EXTRA_FORMAT, recordingFormat).coerceIn(0, 1)
                settings?.edit()?.putInt("record_format", recordingFormat)?.apply()
                val enabled = intent.getBooleanExtra(EXTRA_VALUE, false)
                if (enabled && !running) startListening()
                setRecording(enabled)
            }
        }
        return START_NOT_STICKY
    }

    private fun notification(text: String): android.app.Notification = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.kas_app_icon)
        .setContentTitle("KAS-прослушка")
        .setContentText(text)
        .setOngoing(true)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setContentIntent(mainIntent())
        .build()

    private fun mainIntent() = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun buildNotification(text: String, active: Boolean): android.app.Notification {
        val actionText = if (active) "Остановить" else "Начать"
        val actionIntent = PendingIntent.getService(
            this, 1,
            Intent(this, ListeningService::class.java).setAction(ACTION_NOTIFICATION_TOGGLE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val views = RemoteViews(packageName, R.layout.notification_collapsed).apply {
            setTextViewText(R.id.notification_title, "KAS-прослушка")
            setTextViewText(R.id.notification_text, text)
            setTextViewText(R.id.notification_action, actionText)
            setOnClickPendingIntent(R.id.notification_action, actionIntent)
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.kas_app_icon)
            .setContentTitle("KAS-прослушка")
            .setContentText(text)
            .setCustomContentView(views)
            .setCustomBigContentView(views)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(mainIntent())
            .build()
    }

    private fun toggleNotificationState() {
        if (running) stopListening() else startListening()
        updateNotification()
    }

    private fun updateNotification() {
        val text = if (running) "микрофон активен" else "прослушивание остановлено"
        getSystemService(NotificationManager::class.java).notify(7, buildNotification(text, running))
    }

    private fun sendServiceState(running: Boolean, error: String) {
        sendBroadcast(Intent(ACTION_SERVICE_STATE).apply { setPackage(packageName); putExtra(EXTRA_RUNNING, running); putExtra(EXTRA_ERROR, error) })
    }

    private fun startListening() {
        if (running) return
        try {
            val initialNotification = notification("подготовка микрофона")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(7, initialNotification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(7, initialNotification)
            }
            getSystemService(NotificationManager::class.java).notify(7, initialNotification)
        } catch (error: Exception) {
            sendServiceState(false, "уведомление не запущено: ${error.message ?: error.javaClass.simpleName}")
            stopSelf()
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            sendServiceState(false, "нет разрешения на микрофон")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        val focusResult = audioManager?.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) ?: AudioManager.AUDIOFOCUS_REQUEST_FAILED
        if (focusResult != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            sendServiceState(false, "не удалось получить аудиофокус")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuffer <= 0) {
            sendServiceState(false, "микрофон не поддерживает нужный формат")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        val bufferSize = minBuffer.coerceAtLeast(SAMPLE_RATE / 10) * 2
        val source = MediaRecorder.AudioSource.MIC
        val inRecord: AudioRecord
        val outTrack: AudioTrack
        try {
            inRecord = AudioRecord.Builder()
                .setAudioSource(source)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(SAMPLE_RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
                .setBufferSizeInBytes(bufferSize)
                .build()
            outTrack = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(SAMPLE_RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(bufferSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (error: Exception) {
            sendServiceState(false, error.message ?: "не удалось создать аудиоустройства")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        input = inRecord
        output = outTrack
        try {
            if (inRecord.state != AudioRecord.STATE_INITIALIZED || outTrack.state != AudioTrack.STATE_INITIALIZED) throw IllegalStateException("аудиоустройства не инициализированы")
            outTrack.setVolume(1.0f)
            inRecord.startRecording()
            outTrack.play()
            if (inRecord.recordingState != AudioRecord.RECORDSTATE_RECORDING || outTrack.playState != AudioTrack.PLAYSTATE_PLAYING) throw IllegalStateException("аудиопоток не запущен")
            running = true
            updateNotification()
            sendServiceState(true, "")
        } catch (error: Exception) {
            try { inRecord.release(); outTrack.release() } catch (_: Exception) { }
            input = null
            output = null
            sendServiceState(false, error.message ?: "не удалось запустить микрофон")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        worker = Thread {
            val pcm = ShortArray(bufferSize / 2)
            var envelope = 0.02f
            var reductionGain = 1f
            var lastProgress = 0L
            val filters = Array(5) { Biquad() }
            val frequencies = floatArrayOf(125f, 250f, 500f, 1000f, 4000f)
            var fadeInSamples = 0
            val fadeInLength = SAMPLE_RATE / 20 // 50ms fade-in to avoid click
            try {
                while (running && !Thread.currentThread().isInterrupted) {
                    val count = inRecord.read(pcm, 0, pcm.size)
                    if (count <= 0) continue
                    var sum = 0.0
                    for (i in 0 until count) { val v = pcm[i] / 32768f; sum += v * v }
                    val rms = sqrt((sum / count).toFloat()).coerceAtLeast(0.0001f)
                    envelope += (rms - envelope) * if (rms > envelope) 0.35f else 0.08f
                    val targetReduction = if (noiseReduction) {
                        when { envelope < 0.010f -> 0.18f; envelope < 0.022f -> 0.45f; else -> 1f }
                    } else 1f
                    reductionGain += (targetReduction - reductionGain) * if (targetReduction < reductionGain) 0.08f else 0.22f
                    val eqGain = when (eq) { 0 -> 0.86f; 1 -> 1.04f; 2 -> 1.18f; 3 -> 1.0f; else -> 1.0f }
                    val custom = customBands.sum() / 5f
                    val customGain = (1f + custom * 0.08f).coerceIn(0.1f, 2.5f)
                    if (eq == 3) {
                        customBands.forEachIndexed { index, value ->
                            filters[index].setCoefficients(frequencies[index], 0.75f, value, SAMPLE_RATE.toFloat())
                        }
                    } else {
                        val preset = when (eq) {
                            0 -> floatArrayOf(-3f, -1f, 1f, 0f, -2f)
                            1 -> floatArrayOf(-2f, 1f, 3f, 1f, -2f)
                            2 -> floatArrayOf(0f, 1f, 2f, 2f, 3f)
                            else -> floatArrayOf(0f, 0f, 0f, 0f, 0f)
                        }
                        preset.forEachIndexed { index, value ->
                            filters[index].setCoefficients(frequencies[index], 0.75f, value, SAMPLE_RATE.toFloat())
                        }
                    }
                    for (i in 0 until count) {
                        val sample = pcm[i] / 32768f
                        // Стабильный live-тракт: полосы не могут обнулить звук из-за коэффициентов.
                        var outSample = sample * reductionGain * gain * eqGain * customGain
                        for (filter in filters) outSample = filter.process(outSample)
                        outSample = outSample.coerceIn(-1f, 1f)
                        // fade-in to avoid click on start
                        if (fadeInSamples < fadeInLength) {
                            outSample *= (fadeInSamples.toFloat() / fadeInLength)
                            fadeInSamples++
                        }
                        pcm[i] = outSample.coerceIn(-1f, 1f).let { (it * 32767f).toInt().toShort() }
                    }
                    val written = outTrack.write(pcm, 0, count, AudioTrack.WRITE_BLOCKING)
                    if (written < 0) throw IllegalStateException("ошибка вывода аудио: $written")
                    recorder?.write(pcm, count)
                    val now = System.currentTimeMillis()
                    if (recorder != null && now - lastProgress > 500) { sendRecordState(true, now - recordingStarted, recordingFile); lastProgress = now }
                }
            } catch (error: Exception) {
                running = false
                sendServiceState(false, error.message ?: "аудиопоток остановлен")
            } finally {
                try { inRecord.stop() } catch (_: Exception) { }
                try { outTrack.pause() } catch (_: Exception) { }
                try { outTrack.flush() } catch (_: Exception) { }
            }
        }.also { it.start() }
    }

    private fun stopListening() {
        if (!running && worker == null) { sendServiceState(false, ""); stopForeground(STOP_FOREGROUND_REMOVE); if (!destroying) stopSelf(); return }
        running = false; worker?.interrupt()
        try { input?.stop() } catch (_: Exception) { }
        try { output?.pause() } catch (_: Exception) { }
        worker?.join(1_000); worker = null
        val file = recordingFile
        val elapsed = if (recordingStarted == 0L) 0L else System.currentTimeMillis() - recordingStarted
        recorder?.close(); recorder = null; recordingStarted = 0L; recordingFile = ""
        if (file.isNotEmpty()) sendRecordState(false, elapsed, file)
        try { input?.release() } catch (_: Exception) { }
        try { output?.flush(); output?.release() } catch (_: Exception) { }
        input = null; output = null
        sendServiceState(false, "")
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (!destroying) stopSelf()
    }

    private fun setRecording(enabled: Boolean) {
        if (enabled) {
            if (recorder == null) {
                val directory = getExternalFilesDir("recordings") ?: filesDir
                directory.mkdirs()
                val stamp = SimpleDateFormat("dd.MM.yy_HH.mm.ss.SSS", Locale.US).format(Date())
                val extension = if (recordingFormat == 1) "m4a" else "wav"
                val file = File(directory, "kas_$stamp.$extension")
                recordingFile = file.absolutePath; recordingStarted = System.currentTimeMillis(); recorder = if (recordingFormat == 1) AacRecorder(file) else WavWriter(file)
                sendRecordState(true, 0, recordingFile)
            }
        } else {
            val file = recordingFile
            val elapsed = if (recordingStarted == 0L) 0L else System.currentTimeMillis() - recordingStarted
            recorder?.close(); recorder = null; recordingStarted = 0L; recordingFile = ""
            if (file.isNotEmpty()) sendRecordState(false, elapsed, file)
        }
    }

    private fun sendRecordState(recording: Boolean, elapsed: Long, file: String) {
        sendBroadcast(Intent(ACTION_RECORD_STATE).apply { setPackage(packageName); putExtra(EXTRA_RECORDING, recording); putExtra(EXTRA_ELAPSED, elapsed); putExtra(EXTRA_FILE, file) })
    }


    override fun onDestroy() { destroying = true; stopListening(); try { mediaSession.release() } catch (_: Exception) { }; super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null

    private interface AudioRecorder {
        fun write(data: ShortArray, count: Int)
        fun close()
    }

    private class AacRecorder(private val file: File) : AudioRecorder {
        private val codec = MediaCodec.createEncoderByType("audio/mp4a-latm")
        private val muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        private var track = -1
        private var started = false
        private var pts = 0L
        private var closed = false

        init {
            val format = MediaFormat.createAudioFormat("audio/mp4a-latm", SAMPLE_RATE, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
            }
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
        }

        @Synchronized override fun write(data: ShortArray, count: Int) {
            if (closed) return
            var offset = 0
            while (offset < count) {
                val index = codec.dequeueInputBuffer(10_000)
                if (index < 0) continue
                val input = codec.getInputBuffer(index) ?: return
                input.clear()
                val amount = minOf(count - offset, input.remaining() / 2)
                val bytes = ByteBuffer.allocate(amount * 2).order(ByteOrder.LITTLE_ENDIAN)
                repeat(amount) { bytes.putShort(data[offset + it]) }
                input.put(bytes.array())
                codec.queueInputBuffer(index, 0, amount * 2, pts, 0)
                pts += amount * 1_000_000L / SAMPLE_RATE
                offset += amount
                drain(false)
            }
        }

        private fun drain(end: Boolean) {
            if (end) {
                val index = codec.dequeueInputBuffer(10_000)
                if (index >= 0) codec.queueInputBuffer(index, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            }
            val info = MediaCodec.BufferInfo()
            while (true) {
                val output = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { track = muxer.addTrack(codec.outputFormat); muxer.start(); started = true }
                    output >= 0 -> { if (info.size > 0 && started) { codec.getOutputBuffer(output)?.let { muxer.writeSampleData(track, it, info) } }; codec.releaseOutputBuffer(output, false); if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break }
                    else -> break
                }
            }
        }

        @Synchronized override fun close() {
            if (closed) return
            closed = true
            drain(true)
            try { codec.stop() } catch (_: Exception) { }
            codec.release()
            if (started) muxer.stop()
            muxer.release()
        }
    }

    private class WavWriter(private val file: File) : AudioRecorder {
        private val stream = FileOutputStream(file); private var bytes = 0; private var closed = false
        init { stream.write(ByteArray(44)) }
        @Synchronized override fun write(data: ShortArray, count: Int) { if (closed) return; val b = ByteArray(count * 2); for (i in 0 until count) { val v = data[i].toInt(); b[i * 2] = (v and 255).toByte(); b[i * 2 + 1] = (v shr 8).toByte() }; stream.write(b); bytes += b.size }
        @Synchronized override fun close() { if (closed) return; closed = true; stream.flush(); stream.close(); RandomAccessFile(file, "rw").use { it.seek(0); it.write(header(bytes)) } }
        private fun header(size: Int): ByteArray { val h = ByteArray(44); fun s(p: Int, v: String) { v.forEachIndexed { i, c -> h[p + i] = c.code.toByte() } }; fun n(p: Int, v: Int) { h[p] = v.toByte(); h[p + 1] = (v shr 8).toByte(); h[p + 2] = (v shr 16).toByte(); h[p + 3] = (v shr 24).toByte() }; s(0, "RIFF"); n(4, size + 36); s(8, "WAVEfmt "); n(16, 16); h[20] = 1; h[22] = 1; n(24, SAMPLE_RATE); n(28, SAMPLE_RATE * 2); h[32] = 2; h[34] = 16; s(36, "data"); n(40, size); return h }
    }

    private fun applyFilters(sample: Float, filters: Array<Biquad>, frequencies: FloatArray): Float {
        var result = sample
        val custom = customBands.sum() / 5f
        val gainLinear = (1f + custom * 0.12f).coerceAtLeast(0f)
        val base = (if (eq == 0) 0.82f else if (eq == 2) 1.18f else 1f) * gainLinear
        for (i in filters.indices) {
            val f = frequencies[i].coerceAtLeast(20f).coerceAtMost(20000f)
            val q = 0.7f + (eq * 0.2f).coerceIn(0f, 1f)
            val gainDb = (if (i == 0) -2f else if (i == 1) 0f else if (i == 2) 2f else if (i == 3) 1f else -1f) + custom * 2f
            filters[i].setCoefficients(f, q, gainDb, 48_000f)
            result = filters[i].process(result)
        }
        return result
    }

    private class Biquad {
        private var b0 = 1f; private var b1 = 0f; private var b2 = 0f; private var a0 = 1f; private var a1 = 0f; private var a2 = 0f
        private var x1 = 0f; private var x2 = 0f; private var y1 = 0f; private var y2 = 0f
        fun setCoefficients(f: Float, q: Float, gainDb: Float, sampleRate: Float) {
            val A = 10f.pow(gainDb / 40f)
            val omega = (2f * Math.PI * f / sampleRate).toFloat()
            val alpha = (Math.sin(omega.toDouble()) / (2f * q.toDouble())).toFloat()
            val a = A * (1f + alpha)
            val b = A * (1f - alpha)
            val c = (-2.0 * Math.cos(omega.toDouble())).toFloat()
            val d = A - alpha
            b0 = b / a; b1 = c / a; b2 = d / a; a0 = 1f
            a1 = -c / a; a2 = -d / a
        }
        fun process(input: Float): Float {
            val y = (b0 * input + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2) / a0
            x2 = x1; x1 = input
            y2 = y1; y1 = y
            return y
        }
    }
}
