package com.abstractforge

import android.app.Application
import android.content.*
import android.net.Uri
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlinx.coroutines.*

class MainViewModel(app: Application) : AndroidViewModel(app) {
    var prompt by mutableStateOf("calm ocean dream")
    var seed by mutableStateOf("42")
    var style by mutableIntStateOf(0)
    var aspect by mutableIntStateOf(0)
    var fps by mutableIntStateOf(30)
    var seconds by mutableFloatStateOf(10f)
    var intensity by mutableFloatStateOf(.6f)
    var progress by mutableFloatStateOf(0f)
    var busy by mutableStateOf(false)
    var status by mutableStateOf("Ready")
    var videos by mutableStateOf(listOf<Pair<String, Uri>>())
    private var job: Job? = null

    init { refresh() }
    fun params() = PromptParser.parse(prompt, seed.toLongOrNull() ?: 0L, style, intensity)
    fun cancel() { job?.cancel() }

    fun export() {
        if (busy) return
        busy = true
        progress = 0f
        val p = params()
        val a = aspect; val f = fps; val s = seconds.toInt(); val id = seed.toLongOrNull() ?: 0L
        job = viewModelScope.launch(Dispatchers.Default) {
            val app = getApplication<Application>()
            val heat = app.getSystemService(PowerManager::class.java).currentThermalStatus
            var sizes = listOf(1080, 720, 480)
            if (heat >= PowerManager.THERMAL_STATUS_MODERATE) sizes = sizes.drop(1)
            try {
                for (short in sizes) {
                    val (w, h) = Exporter.size(a, short)
                    status = "Rendering ${w}x$h"
                    try {
                        val name = "abstract_${id}_${w}x${h}_${System.currentTimeMillis()}.mp4"
                        Exporter.export(app, p, w, h, f, s, name, { !isActive }) { progress = it }
                        status = "Saved to Movies/AbstractForge/$name"
                        break
                    } catch (e: Exception) {
                        Log.e("AbstractForge", "Export failed at ${w}x$h", e)
                        if (!isActive) { status = "Export cancelled"; break }
                        status = "Export failed: ${e.javaClass.simpleName}"
                        if (short == sizes.last()) break
                        if (e is TooHot) { status = "Device hot. Cooling for 30 seconds, then lowering resolution"; delay(30_000) }
                    }
                }
            } finally {
                busy = false
                refresh()
            }
        }
    }

    private fun refresh() {
        val base = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val found = mutableListOf<Pair<String, Uri>>()
        getApplication<Application>().contentResolver.query(base,
            arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME),
            "${MediaStore.Video.Media.RELATIVE_PATH}=?", arrayOf("Movies/AbstractForge/"),
            "${MediaStore.Video.Media.DATE_ADDED} DESC")?.use {
            while (it.moveToNext()) found += it.getString(1) to ContentUris.withAppendedId(base, it.getLong(0))
        }
        videos = found
    }
}

private class Preview(context: Context) : GLSurfaceView(context) {
    @Volatile var params: Params? = null
    init {
        setEGLContextClientVersion(3)
        setRenderer(object : GLSurfaceView.Renderer {
            private var scene: Scene? = null
            private var w = 1
            private var h = 1
            private val start = SystemClock.elapsedRealtime()
            override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) { scene = Scene() }
            override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) { w = width; h = height }
            override fun onDrawFrame(gl: GL10?) {
                params?.let { scene?.draw(it, w, h, (SystemClock.elapsedRealtime() - start) / 1000f) }
            }
        })
    }
}

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { Screen(vm) } } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choices(labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { i, s -> FilterChip(i == selected, { onPick(i) }, { Text(s) }) }
    }
}

@Composable
private fun Screen(vm: MainViewModel) {
    val view = LocalView.current
    val context = view.context
    SideEffect { view.keepScreenOn = vm.busy }
    Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().height(320.dp), androidx.compose.ui.Alignment.Center) {
            if (vm.busy) CircularProgressIndicator() else {
                val ratio = listOf(9f / 16f, 16f / 9f, 1f)[vm.aspect]
                val p = vm.params()
                AndroidView({ Preview(it) }, Modifier.aspectRatio(ratio, vm.aspect == 0)) { it.params = p }
            }
        }
        OutlinedTextField(vm.prompt, { vm.prompt = it }, Modifier.fillMaxWidth(), label = { Text("Prompt (English)") })
        OutlinedTextField(vm.seed, { s -> vm.seed = s.filter { it in '0'..'9' }.take(18) }, label = { Text("Seed") })
        Text("Style"); Choices(MODES, vm.style) { vm.style = it }
        Text("Aspect ratio"); Choices(listOf("9:16", "16:9", "1:1"), vm.aspect) { vm.aspect = it }
        val rates = listOf(24, 30, 60)
        Text("Frames per second"); Choices(rates.map { "$it" }, rates.indexOf(vm.fps)) { vm.fps = rates[it] }
        Text("Duration: ${vm.seconds.toInt()} s"); Slider(vm.seconds, { vm.seconds = it }, valueRange = 5f..60f)
        Text("Abstract Intensity"); Slider(vm.intensity, { vm.intensity = it })
        Text("Warning: rendering uses significant battery and creates heat. Keep the app open. " +
            "Resolution is lowered automatically if the device gets too hot.")
        Button({ if (vm.busy) vm.cancel() else vm.export() }) { Text(if (vm.busy) "Cancel" else "Export MP4") }
        if (vm.busy) LinearProgressIndicator({ vm.progress }, Modifier.fillMaxWidth())
        Text(vm.status)
        Text("Gallery")
        vm.videos.forEach { (name, uri) ->
            Text(name)
            Row {
                TextButton({
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                        .onFailure { vm.status = "No video player found" }
                }) { Text("Play") }
                TextButton({
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4")
                        .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share video"))
                }) { Text("Share") }
            }
        }
    }
}
