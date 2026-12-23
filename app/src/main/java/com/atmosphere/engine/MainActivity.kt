package com.atmosphere.engine

import android.app.Activity
import android.app.WallpaperManager
import android.appwidget.AppWidgetManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.atmosphere.engine.core.AppIcon
import com.atmosphere.engine.core.Background
import com.atmosphere.engine.core.DriverError
import com.atmosphere.engine.core.DriverImportResult
import com.atmosphere.engine.core.DriverInfo
import com.atmosphere.engine.core.DriverManager
import com.atmosphere.engine.core.EngineConfig
import com.atmosphere.engine.core.GpuInfo
import com.atmosphere.engine.core.GpuProbe
import com.atmosphere.engine.core.IconSwitcher
import com.atmosphere.engine.core.ImageLoader
import com.atmosphere.engine.core.LocaleHelper
import com.atmosphere.engine.core.MediaStorage
import com.atmosphere.engine.core.Quality
import com.atmosphere.engine.core.RainQuality
import com.atmosphere.engine.core.RainRenderMode
import com.atmosphere.engine.core.RainSpawnMode
import com.atmosphere.engine.core.SettingsStore
import com.atmosphere.engine.core.SourceType
import com.atmosphere.engine.core.VideoProbe
import com.atmosphere.engine.core.WidgetMediaStore

class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            val dark = isSystemInDarkTheme()
            val context = LocalContext.current

            val colors = if (Build.VERSION.SDK_INT >= 31) {
                if (dark) dynamicDarkColorScheme(context)
                else dynamicLightColorScheme(context)
            } else {
                if (dark) darkColorScheme()
                else lightColorScheme()
            }

            MaterialTheme(colorScheme = colors) {
                AtmosphereApp()
            }
        }
    }
}

private fun openWallpaperPreview(context: Context) {
    try {
        val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
            putExtra(
                WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                ComponentName(context, AtmosphereWallpaperService::class.java)
            )
        }
        context.startActivity(intent)
    } catch (e: Exception) {
        Toast.makeText(
            context,
            context.getString(R.string.err_open_wallpaper_setup),
            Toast.LENGTH_LONG
        ).show()
    }
}

private fun driverMessage(context: Context, result: DriverImportResult): String {
    val driver = result.driver
    if (driver != null) {
        return context.getString(R.string.toast_driver_added, driver.name)
    }

    return when (result.error) {
        DriverError.OPEN_FAILED -> context.getString(R.string.err_driver_open)
        DriverError.NOT_ZIP -> context.getString(R.string.err_driver_not_zip)
        DriverError.NO_META -> context.getString(R.string.err_driver_no_meta)
        DriverError.BAD_META -> context.getString(R.string.err_driver_bad_meta)
        DriverError.NO_LIBRARY -> context.getString(R.string.err_driver_no_library)
        DriverError.BAD_ELF -> context.getString(R.string.err_driver_bad_elf)
        DriverError.TOO_BIG -> context.getString(R.string.err_driver_too_big)
        DriverError.MIN_API ->
            context.getString(R.string.err_driver_min_api, result.minApi)
        DriverError.EXTRACT_FAILED -> context.getString(R.string.err_driver_extract)
        null -> context.getString(R.string.err_driver_extract)
    }
}

@Composable
fun AtmosphereApp() {
    val context = LocalContext.current
    val store = remember { SettingsStore(context) }

    var config by remember { mutableStateOf(store.load()) }
    var rain by remember { mutableStateOf(store.loadRain()) }
    var media by remember { mutableStateOf(store.loadMedia()) }
    var source by remember { mutableStateOf(store.loadSource()) }
    var preview by remember { mutableStateOf<ImageBitmap?>(null) }
    var importing by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableStateOf(0) }
    var widgetSize by rememberSaveable { mutableStateOf("2x2") }
    var widgetAudioName by remember { mutableStateOf(WidgetMediaStore.pendingTitle(context)) }
    var importingWidgetAudio by remember { mutableStateOf(false) }
    var fpsSlider by remember { mutableFloatStateOf(config.targetFps.toFloat()) }
    var qualitySlider by remember {
        mutableFloatStateOf(config.quality.ordinal.toFloat())
    }
    var currentIcon by remember { mutableStateOf(IconSwitcher.current(context)) }
    var gpu by remember { mutableStateOf<GpuInfo?>(null) }
    var probing by remember { mutableStateOf(false) }
    var drivers by remember { mutableStateOf<List<DriverInfo>>(emptyList()) }
    var importingDriver by remember { mutableStateOf(false) }
    var language by remember { mutableStateOf(store.loadLanguage()) }

    fun apply(newConfig: EngineConfig) {
        config = newConfig
        store.save(newConfig)
    }

    val versionName = remember {
        try {
            context.packageManager
                .getPackageInfo(context.packageName, 0)
                .versionName ?: ""
        } catch (e: Exception) {
            ""
        }
    }

    // Состояние источника обновляется, если его изменил сервис обоев.
    DisposableEffect(Unit) {
        val listener = store.registerListener {
            source = store.loadSource()
        }
        onDispose { store.unregisterListener(listener) }
    }

    // Список драйверов читается в фоне.
    DisposableEffect(Unit) {
        var cancelled = false
        Background.run {
            val list = DriverManager.list(context)
            Background.post { if (!cancelled) drivers = list }
        }
        onDispose { cancelled = true }
    }

    // Предпросмотр фото или первого кадра видео загружается в фоне.
    DisposableEffect(source.version, source.type) {
        var cancelled = false

        if (source.type != SourceType.NONE) {
            val file = MediaStorage.fileFor(context, source.fileName)
            val isVideo = source.type == SourceType.VIDEO
            Background.run {
                val bitmap = file?.let {
                    if (isVideo) VideoProbe.previewFrame(it, 720)
                    else ImageLoader.decodePreview(it, 720)
                }
                Background.post {
                    if (cancelled) {
                        bitmap?.recycle()
                    } else {
                        preview = bitmap?.asImageBitmap()
                    }
                }
            }
        } else {
            preview = null
        }

        onDispose { cancelled = true }
    }

    val pickPhoto = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            importing = true
            Background.run {
                val ok = MediaStorage.importPhoto(context, uri)
                Background.post {
                    importing = false
                    Toast.makeText(
                        context,
                        context.getString(
                            if (ok) R.string.toast_photo_selected
                            else R.string.toast_photo_failed
                        ),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    val pickVideo = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            importing = true
            Background.run {
                val ok = MediaStorage.importVideo(context, uri)
                Background.post {
                    importing = false
                    Toast.makeText(
                        context,
                        context.getString(
                            if (ok) R.string.toast_video_selected
                            else R.string.toast_video_import_failed
                        ),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    val pickWidgetAudio = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            importingWidgetAudio = true
            Background.run {
                val importedName = WidgetMediaStore.importAudio(context, uri)
                Background.post {
                    importingWidgetAudio = false
                    widgetAudioName = importedName
                    Toast.makeText(
                        context,
                        context.getString(
                            if (importedName != null) R.string.widget_audio_imported
                            else R.string.widget_audio_import_failed
                        ),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    val pickDriver = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            importingDriver = true
            Background.run {
                val result = DriverManager.import(context, uri)
                val list = DriverManager.list(context)
                Background.post {
                    importingDriver = false
                    drivers = list
                    Toast.makeText(
                        context,
                        driverMessage(context, result),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    val tabs = listOf(
        stringResource(R.string.tab_wallpapers),
        stringResource(R.string.tab_media),
        stringResource(R.string.tab_weather),
        stringResource(R.string.tab_graphics),
        stringResource(R.string.tab_widgets),
        stringResource(R.string.tab_settings)
    )
    val icons = listOf("⌂", "▣", "☂", "▦", "◫", "⚙")

    Scaffold(
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { index, title ->
                    NavigationBarItem(
                        selected = tab == index,
                        onClick = { tab = index },
                        icon = { Text(icons[index]) },
                        label = { Text(title) }
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            when (tab) {
                0 -> {
                    Text(
                        stringResource(R.string.title_wallpapers),
                        style = MaterialTheme.typography.headlineMedium
                    )

                    Card {
                        Column(
                            Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                stringResource(R.string.card_live_wallpaper),
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                stringResource(
                                    R.string.source_label,
                                    stringResource(
                                        when (source.type) {
                                            SourceType.PHOTO -> R.string.source_photo
                                            SourceType.VIDEO -> R.string.source_video
                                            SourceType.NONE -> R.string.source_none
                                        }
                                    )
                                )
                            )
                            Button(
                                onClick = { openWallpaperPreview(context) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.btn_preview_apply))
                            }
                            FilledTonalButton(
                                onClick = { tab = 1 },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.btn_choose_photo))
                            }
                        }
                    }

                    Card {
                        Column(Modifier.padding(20.dp)) {
                            Text(
                                stringResource(R.string.card_engine_config),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                stringResource(
                                    R.string.config_fps,
                                    config.targetFps
                                )
                            )
                            Text(
                                stringResource(
                                    R.string.config_quality,
                                    stringResource(config.quality.labelRes)
                                )
                            )
                            Text(
                                stringResource(
                                    if (config.adaptiveQuality)
                                        R.string.config_adaptive_on
                                    else R.string.config_adaptive_off
                                )
                            )
                        }
                    }
                }

                1 -> {
                    Text(
                        stringResource(R.string.title_media),
                        style = MaterialTheme.typography.headlineMedium
                    )

                    Card {
                        Column(
                            Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            val shot = preview

                            if (source.type != SourceType.NONE && shot != null) {
                                Image(
                                    bitmap = shot,
                                    contentDescription =
                                        stringResource(R.string.cd_media_preview),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(320.dp)
                                        .clip(RoundedCornerShape(24.dp))
                                )
                            } else if (source.type != SourceType.NONE) {
                                Text(stringResource(R.string.media_loading_preview))
                            } else {
                                Text(stringResource(R.string.media_empty))
                            }

                            Button(
                                onClick = {
                                    pickPhoto.launch(
                                        PickVisualMediaRequest(
                                            ActivityResultContracts.PickVisualMedia.ImageOnly
                                        )
                                    )
                                },
                                enabled = !importing,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    stringResource(
                                        when {
                                            importing -> R.string.btn_loading
                                            source.type == SourceType.PHOTO ->
                                                R.string.btn_replace_photo
                                            else -> R.string.btn_choose_photo
                                        }
                                    )
                                )
                            }

                            Button(
                                onClick = {
                                    pickVideo.launch(
                                        PickVisualMediaRequest(
                                            ActivityResultContracts.PickVisualMedia.VideoOnly
                                        )
                                    )
                                },
                                enabled = !importing,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    stringResource(
                                        when {
                                            importing -> R.string.btn_loading
                                            source.type == SourceType.VIDEO ->
                                                R.string.btn_replace_video
                                            else -> R.string.btn_choose_video
                                        }
                                    )
                                )
                            }

                            if (source.type != SourceType.NONE) {
                                OutlinedButton(
                                    onClick = { MediaStorage.clear(context) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(stringResource(R.string.btn_remove_media))
                                }
                            }

                            FilledTonalButton(
                                onClick = { openWallpaperPreview(context) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.btn_preview_apply))
                            }

                            Text(stringResource(R.string.media_note))
                        }
                    }

                    if (source.type != SourceType.NONE) {
                        Card {
                            Column(
                                Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    stringResource(R.string.card_media_view),
                                    style = MaterialTheme.typography.titleMedium
                                )

                                if (source.type == SourceType.VIDEO) {
                                    SwitchRow(
                                        stringResource(R.string.switch_video_sound),
                                        media.soundOn
                                    ) {
                                        media = media.copy(soundOn = it)
                                        store.saveMedia(media)
                                    }
                                }

                                SettingSlider(
                                    stringResource(R.string.media_zoom),
                                    media.zoom,
                                    1f..3f,
                                    { "%.1f×".format(it) }
                                ) {
                                    media = media.copy(zoom = it)
                                    store.saveMedia(media)
                                }
                                SettingSlider(
                                    stringResource(R.string.media_pos_x),
                                    media.offsetX,
                                    -1f..1f,
                                    { "%.2f".format(it) }
                                ) {
                                    media = media.copy(offsetX = it)
                                    store.saveMedia(media)
                                }
                                SettingSlider(
                                    stringResource(R.string.media_pos_y),
                                    media.offsetY,
                                    -1f..1f,
                                    { "%.2f".format(it) }
                                ) {
                                    media = media.copy(offsetY = it)
                                    store.saveMedia(media)
                                }
                            }
                        }
                    }
                }

                2 -> {
                    Text(
                        stringResource(R.string.title_weather),
                        style = MaterialTheme.typography.headlineMedium
                    )

                    Card {
                        Column(
                            Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                stringResource(R.string.card_rain),
                                style = MaterialTheme.typography.titleLarge
                            )

                            SwitchRow(
                                stringResource(R.string.switch_rain),
                                rain.enabled
                            ) {
                                rain = rain.copy(enabled = it)
                                store.saveRain(rain)
                            }

                            Text(
                                stringResource(R.string.rain_quality_label),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(
                                    selected = rain.quality == RainQuality.LOW,
                                    onClick = {
                                        rain = rain.copy(quality = RainQuality.LOW)
                                        store.saveRain(rain)
                                    },
                                    label = { Text(stringResource(R.string.quality_low)) }
                                )
                                FilterChip(
                                    selected = rain.quality == RainQuality.MEDIUM,
                                    onClick = {
                                        rain = rain.copy(quality = RainQuality.MEDIUM)
                                        store.saveRain(rain)
                                    },
                                    label = { Text(stringResource(R.string.quality_medium)) }
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(
                                    selected = rain.quality == RainQuality.HIGH,
                                    onClick = {
                                        rain = rain.copy(quality = RainQuality.HIGH)
                                        store.saveRain(rain)
                                    },
                                    label = { Text(stringResource(R.string.quality_high)) }
                                )
                                FilterChip(
                                    selected = rain.quality == RainQuality.MAXIMUM,
                                    onClick = {
                                        rain = rain.copy(quality = RainQuality.MAXIMUM)
                                        store.saveRain(rain)
                                    },
                                    label = { Text(stringResource(R.string.rain_quality_maximum)) }
                                )
                            }

                            Text("Режим отрисовки", style = MaterialTheme.typography.titleMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(
                                    selected = rain.renderMode == RainRenderMode.SIMPLE,
                                    onClick = {
                                        rain = rain.copy(renderMode = RainRenderMode.SIMPLE)
                                        store.saveRain(rain)
                                    },
                                    label = { Text("Упрощённый") }
                                )
                                FilterChip(
                                    selected = rain.renderMode == RainRenderMode.DETAILED,
                                    onClick = {
                                        rain = rain.copy(renderMode = RainRenderMode.DETAILED)
                                        store.saveRain(rain)
                                    },
                                    label = { Text("Детализированный") }
                                )
                            }

                            SettingSlider(
                                stringResource(R.string.rain_intensity),
                                rain.intensity,
                                0f..1f,
                                { "${(it * 100).toInt()}%" }
                            ) {
                                rain = rain.copy(intensity = it)
                                store.saveRain(rain)
                            }
                            SettingSlider(
                                stringResource(R.string.rain_speed),
                                rain.speed,
                                0.2f..3f,
                                { "%.1f×".format(it) }
                            ) {
                                rain = rain.copy(speed = it)
                                store.saveRain(rain)
                            }
                            SettingSlider(
                                stringResource(R.string.rain_size),
                                rain.dropSize,
                                0.5f..2f,
                                { "%.1f×".format(it) }
                            ) {
                                rain = rain.copy(dropSize = it)
                                store.saveRain(rain)
                            }
                            SettingSlider(
                                stringResource(R.string.rain_amount),
                                rain.dropAmount,
                                0f..1f,
                                { "${(it * 100).toInt()}%" }
                            ) {
                                rain = rain.copy(dropAmount = it)
                                store.saveRain(rain)
                            }
                            SettingSlider(
                                stringResource(R.string.rain_irregularity),
                                rain.irregularity,
                                0f..1f,
                                { "${(it * 100).toInt()}%" }
                            ) {
                                rain = rain.copy(irregularity = it)
                                store.saveRain(rain)
                            }
                            SettingSlider(
                                stringResource(R.string.rain_transparency),
                                rain.transparency,
                                0f..1f,
                                { "${(it * 100).toInt()}%" }
                            ) {
                                rain = rain.copy(transparency = it)
                                store.saveRain(rain)
                            }
                            SettingSlider(
                                stringResource(R.string.rain_refraction),
                                rain.refraction,
                                0f..1f,
                                { "${(it * 100).toInt()}%" }
                            ) {
                                rain = rain.copy(refraction = it)
                                store.saveRain(rain)
                            }
                            SettingSlider(
                                stringResource(R.string.rain_haze),
                                rain.haze,
                                0f..1f,
                                { "${(it * 100).toInt()}%" }
                            ) {
                                rain = rain.copy(haze = it)
                                store.saveRain(rain)
                            }
                            SettingSlider(
                                "Сила тени",
                                rain.shadowStrength,
                                0f..2f,
                                { "${(it * 100).toInt()}%" }
                            ) {
                                rain = rain.copy(shadowStrength = it)
                                store.saveRain(rain)
                            }

                            Text("Режим появления капель", style = MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(
                                    selected = rain.spawnMode == RainSpawnMode.AUTO,
                                    onClick = {
                                        rain = rain.copy(spawnMode = RainSpawnMode.AUTO)
                                        store.saveRain(rain)
                                    },
                                    label = { Text("На стекле") }
                                )
                                FilterChip(
                                    selected = rain.spawnMode == RainSpawnMode.FALLING,
                                    onClick = {
                                        rain = rain.copy(spawnMode = RainSpawnMode.FALLING)
                                        store.saveRain(rain)
                                    },
                                    label = { Text("Сверху") }
                                )
                                FilterChip(
                                    selected = rain.spawnMode == RainSpawnMode.BOTH,
                                    onClick = {
                                        rain = rain.copy(spawnMode = RainSpawnMode.BOTH)
                                        store.saveRain(rain)
                                    },
                                    label = { Text("Вместе") }
                                )
                            }

                            SwitchRow(
                                "Расширенная физика: наклон и встряхивание",
                                rain.extendedPhysics
                            ) {
                                rain = rain.copy(extendedPhysics = it)
                                store.saveRain(rain)
                            }
                            SwitchRow("Инверсия оси X", rain.invertPhysicsX) {
                                rain = rain.copy(invertPhysicsX = it)
                                store.saveRain(rain)
                            }
                            SwitchRow("Инверсия оси Y", rain.invertPhysicsY) {
                                rain = rain.copy(invertPhysicsY = it)
                                store.saveRain(rain)
                            }
                            SwitchRow(
                                "Инверсия оси Z (импульс встряхивания)",
                                rain.invertPhysicsZ
                            ) {
                                rain = rain.copy(invertPhysicsZ = it)
                                store.saveRain(rain)
                            }

                            Text(stringResource(R.string.rain_note))

                            Button(
                                onClick = { openWallpaperPreview(context) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.btn_preview_apply))
                            }
                        }
                    }
                }

                3 -> {
                    Text(
                        stringResource(R.string.title_graphics),
                        style = MaterialTheme.typography.headlineMedium
                    )

                    Card {
                        Column(Modifier.padding(20.dp)) {
                            Text(
                                stringResource(R.string.card_fps_limit),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                stringResource(
                                    R.string.fps_value,
                                    fpsSlider.toInt()
                                )
                            )
                            Slider(
                                value = fpsSlider,
                                onValueChange = { fpsSlider = it },
                                onValueChangeFinished = {
                                    apply(config.copy(targetFps = fpsSlider.toInt()))
                                },
                                valueRange = 30f..120f,
                                steps = 2
                            )
                            Text(stringResource(R.string.fps_note))
                        }
                    }

                    Card {
                        Column(Modifier.padding(20.dp)) {
                            Text(
                                stringResource(R.string.card_quality),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                stringResource(
                                    Quality.fromOrdinal(qualitySlider.toInt()).labelRes
                                )
                            )
                            Slider(
                                value = qualitySlider,
                                onValueChange = { qualitySlider = it },
                                onValueChangeFinished = {
                                    apply(
                                        config.copy(
                                            quality = Quality.fromOrdinal(
                                                qualitySlider.toInt()
                                            )
                                        )
                                    )
                                },
                                valueRange = 0f..2f,
                                steps = 1
                            )
                        }
                    }

                    SettingSwitch(
                        stringResource(R.string.switch_adaptive),
                        config.adaptiveQuality
                    ) {
                        apply(config.copy(adaptiveQuality = it))
                    }

                    Card {
                        Column(
                            Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                stringResource(R.string.card_gpu),
                                style = MaterialTheme.typography.titleMedium
                            )

                            val info = gpu
                            if (info == null) {
                                Text(stringResource(R.string.gpu_intro))
                            } else {
                                Text(info.report(context))
                            }

                            Button(
                                onClick = {
                                    probing = true
                                    Background.run {
                                        val result = GpuProbe.probe(context)
                                        Background.post {
                                            gpu = result
                                            probing = false
                                        }
                                    }
                                },
                                enabled = !probing,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    stringResource(
                                        when {
                                            probing -> R.string.btn_detecting
                                            info == null -> R.string.btn_detect_gpu
                                            else -> R.string.btn_detect_gpu_again
                                        }
                                    )
                                )
                            }

                            if (info != null) {
                                OutlinedButton(
                                    onClick = {
                                        val clipboard = context.getSystemService(
                                            Context.CLIPBOARD_SERVICE
                                        ) as ClipboardManager
                                        clipboard.setPrimaryClip(
                                            ClipData.newPlainText(
                                                "GPU",
                                                info.report(context)
                                            )
                                        )
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.toast_report_copied),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(stringResource(R.string.btn_copy_report))
                                }
                            }
                        }
                    }

                    Card {
                        Column(
                            Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                stringResource(R.string.card_drivers),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(stringResource(R.string.drivers_intro))
                            Text(stringResource(R.string.drivers_warning))

                            if (drivers.isEmpty()) {
                                Text(stringResource(R.string.drivers_empty))
                            } else {
                                drivers.forEach { driver ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                driver.name,
                                                style = MaterialTheme.typography.titleSmall
                                            )
                                            val details = listOf(
                                                driver.driverVersion,
                                                driver.author
                                            ).filter { it.isNotBlank() }
                                                .joinToString(" · ")
                                            if (details.isNotEmpty()) {
                                                Text(
                                                    details,
                                                    style = MaterialTheme.typography.bodySmall
                                                )
                                            }
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                DriverManager.delete(context, driver.id)
                                                drivers = DriverManager.list(context)
                                            }
                                        ) {
                                            Text(stringResource(R.string.btn_delete))
                                        }
                                    }
                                }
                            }

                            Button(
                                onClick = {
                                    pickDriver.launch(
                                        arrayOf(
                                            "application/zip",
                                            "application/x-zip-compressed",
                                            "application/octet-stream"
                                        )
                                    )
                                },
                                enabled = !importingDriver,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    stringResource(
                                        if (importingDriver) R.string.btn_checking
                                        else R.string.btn_add_driver
                                    )
                                )
                            }
                        }
                    }
                }

                4 -> {
                    Text(
                        stringResource(R.string.title_widgets),
                        style = MaterialTheme.typography.headlineMedium
                    )

                    Card {
                        Column(
                            Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                stringResource(R.string.widget_size_title),
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(stringResource(R.string.widget_size_description))

                            Text(
                                stringResource(R.string.widget_audio_title),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                widgetAudioName
                                    ?: stringResource(R.string.widget_audio_not_selected)
                            )
                            OutlinedButton(
                                onClick = { pickWidgetAudio.launch(arrayOf("audio/*")) },
                                enabled = !importingWidgetAudio,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    stringResource(
                                        if (importingWidgetAudio) R.string.btn_loading
                                        else R.string.widget_audio_choose
                                    )
                                )
                            }

                            listOf(
                                listOf("1x1", "2x1"),
                                listOf("2x2", "4x1"),
                                listOf("4x2", "4x4")
                            ).forEach { rowSizes ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    rowSizes.forEach { size ->
                                        FilterChip(
                                            selected = widgetSize == size,
                                            onClick = { widgetSize = size },
                                            label = { Text(size.replace("x", "×")) }
                                        )
                                    }
                                }
                            }

                            Button(
                                enabled = widgetAudioName != null,
                                onClick = {
                                    val provider = when (widgetSize) {
                                        "1x1" -> Widget1x1Provider::class.java
                                        "2x1" -> Widget2x1Provider::class.java
                                        "2x2" -> Widget2x2Provider::class.java
                                        "4x1" -> Widget4x1Provider::class.java
                                        "4x2" -> Widget4x2Provider::class.java
                                        else -> Widget4x4Provider::class.java
                                    }
                                    val manager = AppWidgetManager.getInstance(context)
                                    if (manager.isRequestPinAppWidgetSupported) {
                                        val callbackIntent = Intent(context, WidgetPinReceiver::class.java)
                                        val callback = PendingIntent.getBroadcast(
                                            context,
                                            System.currentTimeMillis().toInt(),
                                            callbackIntent,
                                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                                        )
                                        val accepted = manager.requestPinAppWidget(
                                            ComponentName(context, provider),
                                            null,
                                            callback
                                        )
                                        Toast.makeText(
                                            context,
                                            context.getString(
                                                if (accepted) R.string.widget_pin_requested
                                                else R.string.widget_pin_failed
                                            ),
                                            Toast.LENGTH_LONG
                                        ).show()
                                    } else {
                                        Toast.makeText(
                                            context,
                                            R.string.widget_pin_unsupported,
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.widget_add_button))
                            }
                        }
                    }

                    Card {
                        Column(
                            Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                stringResource(R.string.widget_info_title),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(stringResource(R.string.widget_info_description))
                        }
                    }
                }

                5 -> {
                    Text(
                        stringResource(R.string.title_settings),
                        style = MaterialTheme.typography.headlineMedium
                    )

                    Card {
                        Column(
                            Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                stringResource(R.string.desktop_surface_title),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(stringResource(R.string.desktop_surface_description))
                            Button(
                                onClick = {
                                    context.startActivity(
                                        Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                    )
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.desktop_surface_open_settings))
                            }
                        }
                    }

                    Card {
                        Column(
                            Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                stringResource(R.string.card_language),
                                style = MaterialTheme.typography.titleMedium
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(
                                    LocaleHelper.SYSTEM to R.string.language_system,
                                    LocaleHelper.RU to R.string.language_ru,
                                    LocaleHelper.EN to R.string.language_en
                                ).forEach { (code, label) ->
                                    FilterChip(
                                        selected = language == code,
                                        onClick = {
                                            if (language != code) {
                                                store.saveLanguage(code)
                                                language = code
                                                (context as? Activity)?.recreate()
                                            }
                                        },
                                        label = { Text(stringResource(label)) }
                                    )
                                }
                            }
                        }
                    }

                    Card {
                        Column(
                            Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                stringResource(R.string.card_app_icon),
                                style = MaterialTheme.typography.titleMedium
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AppIcon.values().forEach { icon ->
                                    IconChoice(
                                        icon = icon,
                                        selected = icon == currentIcon,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        if (IconSwitcher.select(context, icon)) {
                                            currentIcon = icon
                                            Toast.makeText(
                                                context,
                                                context.getString(R.string.toast_icon_changed),
                                                Toast.LENGTH_LONG
                                            ).show()
                                        } else {
                                            Toast.makeText(
                                                context,
                                                context.getString(R.string.toast_icon_failed),
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Card {
                        Column(Modifier.padding(20.dp)) {
                            Text(
                                stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(stringResource(R.string.version_label, versionName))
                            Text(stringResource(R.string.material_you))
                        }
                    }

                    Card {
                        Column(Modifier.padding(20.dp)) {
                            Text(
                                stringResource(R.string.card_about),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(stringResource(R.string.about_text))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun IconChoice(
    icon: AppIcon,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    val borderColor =
        if (selected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outlineVariant
    val title = stringResource(icon.titleRes)

    Column(
        modifier = modifier.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Image(
            painter = painterResource(icon.previewRes),
            contentDescription = title,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(shape)
                .border(if (selected) 3.dp else 1.dp, borderColor, shape)
        )
        Text(
            title,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun SettingSlider(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    format: (Float) -> String,
    onFinished: (Float) -> Unit
) {
    var local by remember(value) { mutableFloatStateOf(value) }

    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(format(local), style = MaterialTheme.typography.bodyMedium)
        }
        Slider(
            value = local,
            onValueChange = { local = it },
            onValueChangeFinished = { onFinished(local) },
            valueRange = range
        )
    }
}

@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
fun SettingSwitch(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Card {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium
            )
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange
            )
        }
    }
}
