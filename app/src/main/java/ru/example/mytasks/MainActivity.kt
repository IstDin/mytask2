package ru.example.mytasks

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.room.withTransaction
import ru.example.mytasks.data.*
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private val Sky = Color(0xFFE7F3FF)
private val SkyStrong = Color(0xFF287DBB)
private val Pink = Color(0xFFFFEAF1)
private val PinkStrong = Color(0xFFB64F79)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val db = TaskDatabase.get(this)
        val vm = TasksViewModel(db.taskDao())
        setContent { TasksApp(vm) }
    }
}

class TasksViewModel(private val dao: TaskDao) : ViewModel() {
    val active = dao.activeTasks().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val archived = dao.archivedTasks().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun add(title: String, description: String) = viewModelScope.launch {
        if (title.isNotBlank()) dao.insert(TaskEntity(title = title.trim(), description = description.trim()))
    }

    fun setProgress(task: TaskEntity, value: Int) = viewModelScope.launch {
        dao.update(task.copy(progress = value.coerceIn(0, 100)))
    }

    fun setSubtasks(task: TaskEntity, values: List<Pair<String, Boolean>>) = viewModelScope.launch {
        val json = JSONArray()
        values.forEach { (label, done) ->
            json.put(JSONObject().put("label", label).put("done", done))
        }
        val auto = if (values.isEmpty()) task.progress else (values.count { it.second } * 100 / values.size)
        dao.update(task.copy(subTasksJson = json.toString(), progress = auto))
    }

    fun complete(task: TaskEntity) = viewModelScope.launch {
        dao.update(task.copy(archived = true, progress = 100, completedAt = System.currentTimeMillis()))
    }

    fun restore(task: TaskEntity) = viewModelScope.launch {
        dao.update(task.copy(archived = false, completedAt = null, progress = task.progress.coerceAtMost(99)))
    }

    fun delete(task: TaskEntity) = viewModelScope.launch { dao.delete(task.id) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TasksApp(vm: TasksViewModel) {
    val active by vm.active.collectAsState()
    val archived by vm.archived.collectAsState()
    var archiveTab by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    val tint = if (archiveTab) Pink else Sky
    val accent = if (archiveTab) PinkStrong else SkyStrong

    MaterialTheme(colorScheme = lightColorScheme(
        primary = accent,
        secondary = accent,
        background = tint,
        surface = Color.White
    )) {
        Scaffold(
            containerColor = tint,
            topBar = {
                TopAppBar(
                    title = { Text(if (archiveTab) "Архив задач" else "Новые задачи") },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = tint)
                )
            },
            floatingActionButton = {
                if (!archiveTab) FloatingActionButton(onClick = { showAdd = true }, containerColor = SkyStrong, contentColor = Color.White) {
                    Icon(Icons.Default.Add, contentDescription = "Добавить задачу")
                }
            },
            bottomBar = {
                NavigationBar(containerColor = Color.White) {
                    NavigationBarItem(
                        selected = !archiveTab,
                        onClick = { archiveTab = false },
                        icon = { Icon(Icons.Default.Add, contentDescription = null) },
                        label = { Text("Новые") }
                    )
                    NavigationBarItem(
                        selected = archiveTab,
                        onClick = { archiveTab = true },
                        icon = { Icon(Icons.Default.Archive, contentDescription = null) },
                        label = { Text("Архив") }
                    )
                }
            }
        ) { padding ->
            val list = if (archiveTab) archived else active
            if (list.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    Text(if (archiveTab) "В архиве пока пусто" else "Пока нет задач. Нажмите +, чтобы добавить первую.")
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(list, key = { it.id }) { task ->
                        TaskCard(
                            task = task,
                            archived = archiveTab,
                            onProgress = { vm.setProgress(task, it) },
                            onSubtasks = { vm.setSubtasks(task, it) },
                            onComplete = { vm.complete(task) },
                            onRestore = { vm.restore(task) },
                            onDelete = { vm.delete(task) }
                        )
                    }
                }
            }
        }
    }

    if (showAdd) {
        AddTaskDialog(
            onDismiss = { showAdd = false },
            onAdd = { title, description -> vm.add(title, description); showAdd = false }
        )
    }
}

@Composable
fun TaskCard(
    task: TaskEntity,
    archived: Boolean,
    onProgress: (Int) -> Unit,
    onSubtasks: (List<Pair<String, Boolean>>) -> Unit,
    onComplete: () -> Unit,
    onRestore: () -> Unit,
    onDelete: () -> Unit
) {
    var expanded by remember(task.id) { mutableStateOf(false) }
    var newSubtask by remember(task.id) { mutableStateOf("") }
    val subtasks = remember(task.subTasksJson) {
        runCatching {
            val arr = JSONArray(task.subTasksJson)
            (0 until arr.length()).map {
                val obj = arr.getJSONObject(it)
                obj.getString("label") to obj.getBoolean("done")
            }
        }.getOrDefault(emptyList())
    }
    val accent = if (archived) PinkStrong else SkyStrong

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { expanded = !expanded }) {
                    Text(task.title, style = MaterialTheme.typography.titleMedium, color = Color(0xFF263746))
                    if (task.description.isNotBlank()) {
                        Text(task.description, style = MaterialTheme.typography.bodySmall, color = Color.Gray, maxLines = if (expanded) Int.MAX_VALUE else 1)
                    }
                }
                IconButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "−" else "+", color = accent)
                }
                if (!archived) {
                    IconButton(onClick = onComplete) {
                        Icon(Icons.Default.Check, contentDescription = "Завершить", tint = SkyStrong)
                    }
                } else {
                    IconButton(onClick = onRestore) {
                        Icon(Icons.Default.Restore, contentDescription = "Вернуть", tint = PinkStrong)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${task.progress}%", color = accent, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(12.dp))
                LinearProgressIndicator(
                    progress = { task.progress / 100f },
                    modifier = Modifier.weight(1f),
                    color = accent,
                    trackColor = accent.copy(alpha = 0.15f)
                )
            }
            if (expanded) {
                Spacer(Modifier.height(12.dp))
                Text("Подзадачи", style = MaterialTheme.typography.titleSmall)
                subtasks.forEachIndexed { index, item ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = item.second,
                            onCheckedChange = { checked ->
                                onSubtasks(subtasks.mapIndexed { i, pair -> if (i == index) pair.first to checked else pair })
                            },
                            enabled = !archived
                        )
                        Text(item.first, modifier = Modifier.weight(1f), color = if (item.second) Color.Gray else Color.DarkGray)
                    }
                }
                if (!archived) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newSubtask,
                            onValueChange = { newSubtask = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            label = { Text("Новая подзадача") }
                        )
                        IconButton(onClick = {
                            if (newSubtask.isNotBlank()) {
                                onSubtasks(subtasks + (newSubtask.trim() to false))
                                newSubtask = ""
                            }
                        }) { Icon(Icons.Default.Add, contentDescription = "Добавить пункт") }
                    }
                    Text("Общий прогресс", style = MaterialTheme.typography.titleSmall)
                    Slider(value = task.progress.toFloat(), onValueChange = { onProgress(it.toInt()) }, valueRange = 0f..100f)
                    Text("Можно менять вручную; отметки подзадач пересчитывают процент автоматически.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    TextButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Удалить задачу")
                    }
                } else {
                    Text("Завершено: " + (task.completedAt?.let { java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date(it)) } ?: "—"),
                        style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                }
            }
        }
    }
}

@Composable
fun AddTaskDialog(onDismiss: () -> Unit, onAdd: (String, String) -> Unit) {
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Новая задача") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Название") }, singleLine = true)
                OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text("Описание") })
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(title, description) }, enabled = title.isNotBlank()) { Text("Добавить") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}
