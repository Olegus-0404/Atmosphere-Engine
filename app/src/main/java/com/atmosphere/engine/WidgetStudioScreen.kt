package com.atmosphere.engine

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.atmosphere.engine.core.WidgetDesign
import com.atmosphere.engine.core.WidgetStudioStore
import java.util.UUID

@Composable
fun WidgetStudioScreen() {
    val context = LocalContext.current
    var designs by remember { mutableStateOf(WidgetStudioStore.list(context)) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("Мой виджет") }
    var size by rememberSaveable { mutableStateOf("2x2") }
    var mediaType by rememberSaveable { mutableStateOf("NONE") }
    var mediaFile by rememberSaveable { mutableStateOf<String?>(null) }
    var mediaTitle by rememberSaveable { mutableStateOf<String?>(null) }
    var audioFile by rememberSaveable { mutableStateOf<String?>(null) }
    var audioTitle by rememberSaveable { mutableStateOf<String?>(null) }
    var audioEnabled by rememberSaveable { mutableStateOf(false) }
    var videoMode by rememberSaveable { mutableStateOf("ON_TAP") }
    var videoFps by rememberSaveable { mutableStateOf("30") }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }

    fun resetEditor() {
        editingId = null
        name = "Мой виджет"
        size = "2x2"
        mediaType = "NONE"
        mediaFile = null
        mediaTitle = null
        audioFile = null
        audioTitle = null
        audioEnabled = false
        videoMode = "ON_TAP"
        videoFps = "30"
    }

    fun importAsset(uri: Uri, kind: String) {
        val asset = WidgetStudioStore.importFile(context, uri, kind)
        if (asset == null) {
            Toast.makeText(context, "Не удалось импортировать файл", Toast.LENGTH_LONG).show()
            return
        }
        if (kind == "AUDIO") {
            audioFile = asset.fileName
            audioTitle = asset.title
            audioEnabled = true
        } else {
            mediaType = kind
            mediaFile = asset.fileName
            mediaTitle = asset.title
        }
        Toast.makeText(context, "Файл сохранён в Atmosfiks", Toast.LENGTH_SHORT).show()
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) importAsset(it, "PHOTO")
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) importAsset(it, "VIDEO")
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) importAsset(it, "AUDIO")
    }

    fun saveDraft(): WidgetDesign? {
        val cleanName = name.trim().ifBlank { "Мой виджет" }
        val design = WidgetDesign(
            id = editingId ?: UUID.randomUUID().toString(),
            name = cleanName,
            size = size,
            mediaType = if (mediaFile == null) "NONE" else mediaType,
            mediaFileName = mediaFile,
            mediaTitle = mediaTitle,
            audioEnabled = audioEnabled && audioFile != null,
            audioFileName = audioFile,
            audioTitle = audioTitle,
            videoMode = videoMode,
            videoFps = videoFps.toIntOrNull()?.coerceIn(1, 240) ?: 30
        )
        WidgetStudioStore.save(context, design)
        editingId = design.id
        designs = WidgetStudioStore.list(context)
        Toast.makeText(context, "Дизайн сохранён", Toast.LENGTH_SHORT).show()
        return design
    }

    fun edit(design: WidgetDesign) {
        editingId = design.id
        name = design.name
        size = design.size
        mediaType = design.mediaType
        mediaFile = design.mediaFileName
        mediaTitle = design.mediaTitle
        audioFile = design.audioFileName
        audioTitle = design.audioTitle
        audioEnabled = design.audioEnabled
        videoMode = design.videoMode
        videoFps = design.videoFps.toString()
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Widget Studio", style = MaterialTheme.typography.headlineMedium)
        Text("Создавай отдельные виджеты, сохраняй их и редактируй независимо друг от друга.")
        Button(onClick = { resetEditor() }, modifier = Modifier.fillMaxWidth()) {
            Text("＋ Создать виджет")
        }

        Card {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (editingId == null) "Новый дизайн" else "Редактирование дизайна", style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("Название виджета") }, modifier = Modifier.fillMaxWidth(), singleLine = true
                )
                Text("Размер")
                listOf("1x1", "2x1", "2x2", "4x1", "4x2", "4x4").chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { item ->
                            FilterChip(
                                selected = size == item,
                                onClick = { size = item },
                                label = { Text(item.replace("x", "×")) }
                            )
                        }
                    }
                }
                Text("Медиа")
                Text(mediaTitle ?: "Фото или видео не выбрано")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { imagePicker.launch(arrayOf("image/*")) }) { Text("Фото") }
                    OutlinedButton(onClick = { videoPicker.launch(arrayOf("video/*")) }) { Text("Видео") }
                }
                if (mediaFile != null) {
                    TextButton(onClick = { mediaFile = null; mediaTitle = null; mediaType = "NONE" }) {
                        Text("Убрать медиа")
                    }
                }
                if (mediaType == "VIDEO" && mediaFile != null) {
                    Text("Воспроизведение видео")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = videoMode == "ON_TAP", onClick = { videoMode = "ON_TAP" }, label = { Text("По нажатию") })
                        FilterChip(selected = videoMode == "AUTO", onClick = { videoMode = "AUTO" }, label = { Text("Автоматически") })
                    }
                    if (videoMode == "AUTO") {
                        Text("Автоматический цикл на рабочем столе использует службу специальных возможностей Atmosfiks. Если лаунчер не отдаёт координаты виджета, останется превью; по нажатию видео откроется отдельно.")
                    }
                }
                    OutlinedTextField(
                        value = videoFps,
                        onValueChange = { value ->
                            if (value.length <= 3 && value.all { it.isDigit() }) videoFps = value
                        },
                        label = { Text("Ограничение FPS (1–240)") },
                        supportingText = { Text("Частота кадров — подсказка Android для видеоповерхности; фактическое значение зависит от экрана и системы.") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                Text("Аудио")
                Text(audioTitle ?: "Аудиофайл не выбран")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { audioPicker.launch(arrayOf("audio/*")) }) { Text("Выбрать аудио") }
                    if (audioFile != null) {
                        TextButton(onClick = { audioFile = null; audioTitle = null; audioEnabled = false }) { Text("Убрать") }
                    }
                }
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Включить аудио по кнопке виджета")
                    Switch(checked = audioEnabled, onCheckedChange = { audioEnabled = it })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { saveDraft() }, modifier = Modifier.weight(1f)) { Text("Сохранить") }
                    OutlinedButton(onClick = { resetEditor() }, modifier = Modifier.weight(1f)) { Text("Сбросить") }
                }
                if (editingId != null) {
                    OutlinedButton(
                        onClick = { designs.firstOrNull { it.id == editingId }?.let { addWidget(context, it) } },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Добавить на рабочий стол") }
                }
            }
        }

        Text("Сохранённые виджеты (${designs.size})", style = MaterialTheme.typography.titleLarge)
        if (designs.isEmpty()) Text("Пока нет сохранённых дизайнов. Нажми «Создать виджет».")
        designs.forEach { design ->
            Card {
                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val preview = remember(design.id, design.mediaFileName, design.mediaType) {
                        WidgetStudioStore.previewBitmap(context, design)
                    }
                    if (preview != null) {
                        Image(bitmap = preview.asImageBitmap(), contentDescription = design.name, modifier = Modifier.size(76.dp))
                    } else {
                        Column(Modifier.size(76.dp).padding(6.dp), verticalArrangement = Arrangement.Center) {
                            Text("Atmosfiks", style = MaterialTheme.typography.labelMedium)
                            Text(design.size.replace("x", "×"))
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(design.name, style = MaterialTheme.typography.titleMedium)
                        Text("${design.size.replace("x", "×")} · ${when (design.mediaType) { "VIDEO" -> "Видео · ${design.videoFps} FPS"; "PHOTO" -> "Фото"; else -> "Без медиа" }}${if (design.audioEnabled) " · Аудио" else ""}")
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            TextButton(
                                onClick = { edit(design) },
                                modifier = Modifier.weight(1f)
                            ) { Text("Изменить") }
                            TextButton(
                                onClick = { addWidget(context, design) },
                                modifier = Modifier.weight(1f)
                            ) { Text("Добавить") }
                        }
                        OutlinedButton(
                            onClick = { deleteId = design.id },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Удалить из сохранённых")
                        }
                    }
                }
            }
        }
    }

    if (deleteId != null) {
        AlertDialog(
            onDismissRequest = { deleteId = null },
            title = { Text("Удалить сохранённый виджет?") },
            text = { Text("Дизайн исчезнет из сохранённых, его привязки и больше не используемые медиафайлы будут удалены. Android не разрешает приложению самостоятельно убирать закреплённый блок с рабочего стола: если он уже размещён, удали его долгим нажатием в лаунчере.") },
            confirmButton = {
                TextButton(onClick = {
                    deleteId?.let { id -> WidgetStudioStore.delete(context, id) }
                    BaseAtmosfiksWidgetProvider.refreshAll(context)
                    designs = WidgetStudioStore.list(context)
                    if (editingId == deleteId) resetEditor()
                    deleteId = null
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { deleteId = null }) { Text("Отмена") } }
        )
    }
}

private fun addWidget(context: Context, design: WidgetDesign) {
    val provider = when (design.size) {
        "1x1" -> Widget1x1Provider::class.java
        "2x1" -> Widget2x1Provider::class.java
        "2x2" -> Widget2x2Provider::class.java
        "4x1" -> Widget4x1Provider::class.java
        "4x2" -> Widget4x2Provider::class.java
        else -> Widget4x4Provider::class.java
    }
    val manager = AppWidgetManager.getInstance(context)
    if (!manager.isRequestPinAppWidgetSupported) {
        Toast.makeText(context, "Этот лаунчер не поддерживает закрепление виджетов из приложения", Toast.LENGTH_LONG).show()
        return
    }
    WidgetStudioStore.enqueuePending(context, design.id, design.size)
    val callbackIntent = Intent(context, WidgetPinReceiver::class.java).apply {
        putExtra(WidgetPinReceiver.EXTRA_DESIGN_ID, design.id)
    }
    val callback = PendingIntent.getBroadcast(
        context, design.id.hashCode(), callbackIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
    )
    val accepted = manager.requestPinAppWidget(ComponentName(context, provider), null, callback)
    if (!accepted) WidgetStudioStore.removePendingDesign(context, design.id)
    Toast.makeText(context, if (accepted) "Запрос на добавление отправлен" else "Не удалось добавить виджет", Toast.LENGTH_LONG).show()
}
