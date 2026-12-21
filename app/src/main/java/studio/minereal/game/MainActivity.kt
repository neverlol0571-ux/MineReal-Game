package studio.minereal.game

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import studio.minereal.game.core.DeviceMonitor
import studio.minereal.game.core.WorkspaceRepository

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MineRealApp() }
    }
}

@Composable
private fun MineRealApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val snapshot = remember { DeviceMonitor.snapshot(context) }
    val workspace = remember { WorkspaceRepository(context) }
    var revision by remember { mutableIntStateOf(0) }
    var projectName by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    var selectedProjectId by remember { mutableStateOf("") }
    val projects = remember(revision) { workspace.projects() }
    val tasks = remember(revision) { workspace.tasks() }
    LaunchedEffect(projects) {
        if (selectedProjectId.isBlank() && projects.isNotEmpty()) selectedProjectId = projects.first().id
        if (projects.none { it.id == selectedProjectId }) selectedProjectId = projects.firstOrNull()?.id.orEmpty()
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFB69CFF), secondary = Color(0xFFFF9A55), background = Color(0xFF090811), surface = Color(0xFF171522))) {
        Surface(Modifier.fillMaxSize(), color = Color(0xFF090811)) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item {
                    Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF342052), Color(0xFF171522))), RoundedCornerShape(24.dp)).padding(20.dp)) {
                        Text("MineReal-Game", fontSize = 27.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Text("MineReal_Studio · Local AI Development Studio", color = Color(0xFFD4C8EB), fontSize = 12.sp)
                        Spacer(Modifier.height(18.dp))
                        Text("Рабочая среда разработчика", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Text("Локальные проекты и очередь задач сохраняются на устройстве.", color = Color(0xFFC7BED5))
                    }
                }
                item {
                    SectionTitle("МОНИТОРИНГ УСТРОЙСТВА")
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MetricCard("ОЗУ всего", "${snapshot.totalRamMb / 1024} ГБ", Modifier.weight(1f))
                        MetricCard("Свободно", "${snapshot.availableRamMb / 1024} ГБ", Modifier.weight(1f))
                    }
                    Text("Показатели снимка на момент открытия экрана. Android сохраняет приоритет над приложением.", color = Color.Gray, fontSize = 11.sp)
                }
                item {
                    SectionTitle("ПРОЕКТЫ")
                    OutlinedTextField(value = projectName, onValueChange = { projectName = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Название нового проекта") })
                    Spacer(Modifier.height(7.dp))
                    Button(onClick = {
                        workspace.createProject(projectName)
                        projectName = ""
                        revision++
                    }, modifier = Modifier.fillMaxWidth()) { Text("Создать локальный проект") }
                    if (projects.isEmpty()) {
                        InfoCard("Проектов пока нет", "Создай первый проект. Его файлы будут находиться в приватной папке приложения.")
                    } else {
                        projects.forEach { project ->
                            val chosen = project.id == selectedProjectId
                            Surface(
                                onClick = { selectedProjectId = project.id },
                                color = if (chosen) Color(0xFF302448) else Color(0xFF171522),
                                shape = RoundedCornerShape(13.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(13.dp)) {
                                    Text(project.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                                    Text(if (chosen) "Выбран для новой задачи" else "Локальный проект", color = Color(0xFFBDB4CA), fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
                item {
                    SectionTitle("ОЧЕРЕДЬ РАЗРАБОТКИ")
                    OutlinedTextField(value = prompt, onValueChange = { prompt = it }, modifier = Modifier.fillMaxWidth(), minLines = 3, label = { Text("Задача для ИИ-разработчика") }, placeholder = { Text("Опиши приложение, игру или бота...") })
                    Spacer(Modifier.height(7.dp))
                    Button(
                        onClick = {
                            runCatching { workspace.enqueueTask(selectedProjectId, prompt) }
                            prompt = ""
                            revision++
                        },
                        enabled = selectedProjectId.isNotBlank() && prompt.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Сохранить задачу в очередь") }
                    Text("Важно: задачи пока только сохраняются локально. Исполнение подключится вместе с локальной моделью и безопасной средой запуска.", color = Color(0xFFFFC58A), fontSize = 11.sp)
                    if (tasks.isEmpty()) InfoCard("Очередь пуста", "Добавленные задачи сохраняются между запусками приложения.")
                }
                items(tasks, key = { it.id }) { task ->
                    InfoCard("Ожидает подключения ИИ · ${task.status}", task.prompt)
                }
                item {
                    SectionTitle("КОМАНДА АГЕНТОВ · ПЛАН")
                    InfoCard("Главный разработчик", "Архитектура, планирование, распределение задач и приёмка.")
                    InfoCard("Архитектор", "Структура проекта и совместимость компонентов.")
                    InfoCard("Инженер", "Реализация и интеграция.")
                    InfoCard("Тестировщик", "Проверки, регрессия и анализ ошибок.")
                    InfoCard("Специалист безопасности", "Зависимости, разрешения и границы изоляции.")
                    InfoCard("До двух временных агентов", "Планируемые дополнительные роли при наличии ресурсов.")
                }
                item {
                    SectionTitle("ПЕСОЧНИЦА И БЕЗОПАСНОСТЬ")
                    InfoCard("Приватное рабочее пространство", workspace.workspacePath())
                    InfoCard("Граница изоляции", "Файлы проекта изолированы от обычных файлов пользователя средствами Android. Запуск недоверенного кода пока отключён: для него потребуется отдельный ограниченный исполнитель.")
                    Text("Версия 0.2.0 · Локальные проекты и очередь задач", color = Color.Gray, fontSize = 11.sp, modifier = Modifier.padding(vertical = 12.dp))
                }
            }
        }
    }
}

@Composable private fun SectionTitle(text: String) {
    Text(text, color = Color(0xFFB69CFF), fontSize = 11.sp, fontWeight = FontWeight.Bold)
}
@Composable private fun MetricCard(title: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.background(Color(0xFF171522), RoundedCornerShape(16.dp)).padding(14.dp)) {
        Text(title, color = Color.Gray, fontSize = 11.sp)
        Spacer(Modifier.height(5.dp))
        Text(value, color = Color.White, fontWeight = FontWeight.SemiBold)
    }
}
@Composable private fun InfoCard(title: String, description: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).background(Color(0xFF171522), RoundedCornerShape(14.dp)).padding(14.dp)) {
        Text(title, color = Color.White, fontWeight = FontWeight.SemiBold)
        Text(description, color = Color.LightGray, fontSize = 12.sp)
    }
}
