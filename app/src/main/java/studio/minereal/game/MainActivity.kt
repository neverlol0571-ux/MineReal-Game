package studio.minereal.game

import android.net.Uri
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collect
import studio.minereal.game.core.*

private val LocalCardRadius = staticCompositionLocalOf { 16.dp }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MineRealApp() }
    }
}

@Composable
private fun MineRealApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf(DeviceMonitor.snapshot(context)) }
    val workspace = remember { WorkspaceRepository(context) }
    val workspaceTools = remember { ProjectWorkspaceTools(context, workspace) }
    val backupStore = remember { ProjectFileBackupStore(context, workspaceTools) }
    val projectInspector = remember { WorkspaceProjectInspector(workspaceTools) }
    val buildReadinessAnalyzer = remember { BuildReadinessAnalyzer(workspaceTools) }
    val orchestrator = remember { StudioTaskOrchestrator(context) }
    val chats = remember { ConversationStore(context) }
    val memoryStore = remember { ProjectMemoryStore(context) }
    val uiEvolution = remember { UiEvolutionEngine(context) }
    val uiLayoutEvolution = remember { UiLayoutEvolutionEngine(context) }
    val config = remember { RuntimeConfig(context) }
    val modelCatalog = remember { ModelCatalog(context).apply { storageBudgetGb = config.storageBudgetGb } }
    val modelRuntime = remember { LlamaCppModelRuntime(context) }
    val generationCoordinator = remember { GenerationCoordinator(modelCatalog, chats, modelRuntime) }
    val remoteGatewaySettings = remember { RemoteGatewaySettingsStore(context) }
    val remoteGeneration = remember { RemoteDevelopmentGateway(remoteGatewaySettings, chats) }
    val taskGeneration = remember { RoutingTaskGenerationProvider(generationCoordinator, remoteGeneration, remoteGatewaySettings) }
    val taskExecution = remember { LocalTaskExecutionService(orchestrator, chats, taskGeneration, workspaceTools, backupStore, memoryStore) }
    var selectedTab by remember { mutableStateOf("chat") }
    var generationBusy by remember { mutableStateOf(false) }
    var generatedDraft by remember { mutableStateOf("") }
    var revision by remember { mutableIntStateOf(0) }
    var projectName by remember { mutableStateOf("") }
    var workspaceFilePath by remember { mutableStateOf("README.md") }
    var workspaceFileContent by remember { mutableStateOf("") }
    var workspaceEntries by remember { mutableStateOf(emptyList<WorkspaceEntry>()) }
    var rollbackEntries by remember { mutableStateOf(emptyList<ProjectFileBackupStore.Backup>()) }
    var rollbackCandidate by remember { mutableStateOf<ProjectFileBackupStore.Backup?>(null) }
    var inspectionReport by remember { mutableStateOf("") }
    var inspectionBusy by remember { mutableStateOf(false) }
    var buildReadinessReport by remember { mutableStateOf("") }
    var buildReadinessBusy by remember { mutableStateOf(false) }
    var prompt by remember { mutableStateOf("") }
    var chatInput by remember { mutableStateOf("") }
    val uiStatePrefs = remember { context.getSharedPreferences("ui_state", Context.MODE_PRIVATE) }
    var selectedProjectId by remember { mutableStateOf(uiStatePrefs.getString("selected_project_id", "").orEmpty()) }
    var selectedChatId by remember { mutableStateOf(uiStatePrefs.getString("selected_chat_id", "").orEmpty()) }
    var uiTheme by remember { mutableStateOf(runCatching { uiEvolution.current() }.getOrDefault(UiTheme.DEFAULT)) }
    var uiLayout by remember { mutableStateOf(runCatching { uiLayoutEvolution.current() }.getOrDefault(UiLayoutProfile.DEFAULT)) }
    var automaticUiEvolution by remember { mutableStateOf(runCatching { uiEvolution.isAutomaticEnabled() }.getOrDefault(true)) }
    var memoryForProject by remember { mutableStateOf(false) }
    var memoryTitle by remember { mutableStateOf("") }
    var memoryContent by remember { mutableStateOf("") }
    var memoryBudget by remember { mutableIntStateOf(config.memoryBudgetGb) }
    var storageBudget by remember { mutableIntStateOf(config.storageBudgetGb) }
    var targetFps by remember { mutableIntStateOf(config.performanceTargetFps) }
    var networkEnabled by remember { mutableStateOf(config.allowNetworkTools) }
    var remoteEnabled by remember { mutableStateOf(remoteGatewaySettings.enabled) }
    var gatewayUrl by remember { mutableStateOf(remoteGatewaySettings.baseUrl) }
    var gatewayModel by remember { mutableStateOf(remoteGatewaySettings.modelId) }
    var gatewaySessionToken by remember { mutableStateOf("") }
    var gatewayTokenSaved by remember { mutableStateOf(remoteGatewaySettings.hasSessionToken) }
    var notice by remember { mutableStateOf("Локальный режим · сеть выключена") }
    val projects = remember(revision) { workspace.projects() }
    val models = remember(revision) { modelCatalog.models() }
    val decision = remember(snapshot) { AdaptiveResourceGovernor.decide(snapshot, appInForeground = true) }
    val tasksResult = remember(revision, selectedProjectId) { runCatching { orchestrator.tasks(selectedProjectId) } }
    val tasks = tasksResult.getOrDefault(emptyList())
    val taskLedgerError = tasksResult.exceptionOrNull()?.message
    val sessionsResult = remember(revision) { runCatching { chats.sessions().filterNot { it.title.startsWith("Внутреннее: UI evolution") } } }
    val sessions = sessionsResult.getOrDefault(emptyList())
    val messagesResult = remember(revision, selectedChatId) { runCatching { chats.messages(selectedChatId) } }
    val messages = messagesResult.getOrDefault(emptyList())
    val chatStorageError = sessionsResult.exceptionOrNull()?.message ?: messagesResult.exceptionOrNull()?.message
    val memoriesResult = remember(revision, selectedProjectId, memoryForProject) {
        runCatching {
            if (memoryForProject && selectedProjectId.isNotBlank()) memoryStore.list(MemoryScope.PROJECT, selectedProjectId)
            else if (!memoryForProject) memoryStore.list(MemoryScope.GLOBAL) else emptyList()
        }
    }
    val visibleMemories = memoriesResult.getOrDefault(emptyList())
    val memoryStorageError = memoriesResult.exceptionOrNull()?.message
    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            notice = withContext(Dispatchers.IO) { modelCatalog.importModel(uri) }
            revision++
        }
    }
    val archiveExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        if (uri != null) scope.launch {
            notice = withContext(Dispatchers.IO) { ProjectArchive.export(context, selectedProjectId, uri) }
        }
    }
    val archiveImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            notice = withContext(Dispatchers.IO) { ProjectArchive.import(context, uri) }
            revision++
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(5000)
            snapshot = withContext(Dispatchers.IO) { DeviceMonitor.snapshot(context) }
        }
    }
    LaunchedEffect(projects) {
        if (selectedProjectId.isBlank() && projects.isNotEmpty()) selectedProjectId = projects.first().id
        if (projects.none { it.id == selectedProjectId }) selectedProjectId = projects.firstOrNull()?.id.orEmpty()
    }
    LaunchedEffect(sessions) {
        if (sessions.none { it.id == selectedChatId }) selectedChatId = sessions.firstOrNull()?.id.orEmpty()
    }
    LaunchedEffect(selectedProjectId) {
        uiStatePrefs.edit().putString("selected_project_id", selectedProjectId).apply()
    }
    LaunchedEffect(selectedChatId) {
        uiStatePrefs.edit().putString("selected_chat_id", selectedChatId).apply()
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = themeColor(uiTheme.primary), secondary = themeColor(uiTheme.accent), background = themeColor(uiTheme.background), surface = themeColor(uiTheme.surface))) {
        CompositionLocalProvider(LocalCardRadius provides uiLayout.cardRadiusDp.dp) {
        Surface(Modifier.fillMaxSize(), color = themeColor(uiTheme.background)) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(uiLayout.contentPaddingDp.coerceIn(12, 18).dp), verticalArrangement = Arrangement.spacedBy(uiLayout.sectionGapDp.coerceIn(8, 14).dp)) {
                item {
                    Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(themeColor(uiTheme.gradientStart), themeColor(uiTheme.gradientEnd))), RoundedCornerShape(uiLayout.cardRadiusDp.dp)).padding(if (uiLayout.header == UiLayoutProfile.Header.HERO) 20.dp else 13.dp)) {
                        Text("MineReal-Game", fontSize = if (uiLayout.header == UiLayoutProfile.Header.HERO) 27.sp else 21.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Text("MineReal_Studio · Text AI · Media AI · Game Studio", color = Color(0xFFD4C8EB), fontSize = 12.sp)
                        Spacer(Modifier.height(14.dp))
                        Text("Рабочая среда разработчика", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Text("Проекты, архивы, история чатов, настройки ресурсов и каталог локальных моделей.", color = Color(0xFFC7BED5))
                    }
                }
                item {
                    NavigationBar(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = themeColor(uiTheme.surface),
                        tonalElevation = 0.dp
                    ) {
                        listOf(
                            Triple("chat", "Чат", Icons.Filled.Chat),
                            Triple("video", "Видео", Icons.Filled.Movie),
                            Triple("device", "Нагрузка", Icons.Filled.Memory),
                            Triple("studio", "Студия", Icons.Filled.Code),
                            Triple("settings", "Настройки", Icons.Filled.Settings)
                        ).forEach { (key, label, icon) ->
                            NavigationBarItem(
                                selected = selectedTab == key,
                                onClick = { selectedTab = key },
                                icon = { Icon(icon, contentDescription = label) },
                                label = { Text(label, fontSize = 10.sp) },
                                alwaysShowLabel = true,
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = themeColor(uiTheme.accent),
                                    selectedTextColor = themeColor(uiTheme.accent),
                                    indicatorColor = themeColor(uiTheme.gradientStart),
                                    unselectedIconColor = Color(0xFFBDB4CA),
                                    unselectedTextColor = Color(0xFFBDB4CA)
                                )
                            )
                        }
                    }
                }
                if (selectedTab == "device") {
                item {
                    SectionTitle("МОНИТОРИНГ УСТРОЙСТВА · ОБНОВЛЕНИЕ 5 СЕК")
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MetricCard("ОЗУ всего", "${snapshot.totalRamMb / 1024} ГБ", Modifier.weight(1f))
                        MetricCard("Свободно", "${snapshot.availableRamMb / 1024} ГБ", Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MetricCard("Память процесса", "${snapshot.processPssMb} МБ", Modifier.weight(1f))
                        MetricCard("Температура аккумулятора", snapshot.batteryTemperatureCelsius?.let { String.format(java.util.Locale.US, "%.1f °C", it) } ?: "Нет данных", Modifier.weight(1f))
                    }
                    InfoCard("Адаптивный режим: ${decision.mode}", "${decision.reason}. Уровень thermal status Android: ${snapshot.thermalStatus.takeIf { it >= 0 }?.let { "$it/6" } ?: "недоступен"}. Параллельных агентов: ${decision.maxConcurrentAgents}; лимит ответа: ${decision.generationTokenLimit} токенов.")
                    Text("Мониторинг только читает телеметрию. Бюджет ОЗУ и FPS — целевые настройки, а не резервирование или гарантия.", color = Color.Gray, fontSize = 11.sp)
                }
                }
                if (selectedTab == "studio") {
                item {
                    SectionTitle("GAME STUDIO · ПРОЕКТЫ И АРХИВЫ")
                    InfoCard("Среда разработки", "Создание и развитие игр, Android-приложений, сайтов и Telegram-ботов. Проекты, файлы и задачи хранятся локально в приватной рабочей области.")
                    OutlinedTextField(projectName, { projectName = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Название проекта") })
                    Button(onClick = { workspace.createProject(projectName); projectName = ""; revision++ }, modifier = Modifier.fillMaxWidth()) { Text("Создать проект") }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { archiveImporter.launch(arrayOf("application/zip", "application/octet-stream")) }, modifier = Modifier.weight(1f)) { Text("Импорт ZIP") }
                        OutlinedButton(onClick = { if (selectedProjectId.isNotBlank()) archiveExporter.launch("MineReal-project.zip") }, enabled = selectedProjectId.isNotBlank(), modifier = Modifier.weight(1f)) { Text("Экспорт ZIP") }
                    }
                    if (projects.isEmpty()) InfoCard("Проектов пока нет", "Создай проект или импортируй ZIP-архив.")
                    projects.forEach { project ->
                        val chosen = project.id == selectedProjectId
                        Surface(onClick = { selectedProjectId = project.id }, color = if (chosen) Color(0xFF302448) else Color(0xFF171522), shape = RoundedCornerShape(13.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(13.dp)) {
                                Text(project.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                                Text(if (chosen) "Выбран" else "Локальный проект", color = Color(0xFFBDB4CA), fontSize = 11.sp)
                            }
                        }
                    }
                }
                }
                if (selectedTab == "studio") {
                item {
                    SectionTitle("ФАЙЛЫ ПРОЕКТА")
                    if (selectedProjectId.isNotBlank()) {
                        OutlinedButton(onClick = {
                            if (!inspectionBusy) scope.launch {
                                inspectionBusy = true
                                inspectionReport = withContext(Dispatchers.IO) { projectInspector.inspect(selectedProjectId).render() }
                                inspectionBusy = false
                            }
                        }, enabled = !inspectionBusy, modifier = Modifier.fillMaxWidth()) {
                            Text(if (inspectionBusy) "Проверка проекта…" else "Проверить структуру и сборку")
                        }
                        if (inspectionReport.isNotBlank()) InfoCard("Диагностика проекта", inspectionReport)
                        OutlinedButton(onClick = {
                            if (!buildReadinessBusy) scope.launch {
                                buildReadinessBusy = true
                                buildReadinessReport = withContext(Dispatchers.IO) { buildReadinessAnalyzer.inspect(selectedProjectId).render() }
                                buildReadinessBusy = false
                            }
                        }, enabled = !buildReadinessBusy, modifier = Modifier.fillMaxWidth()) {
                            Text(if (buildReadinessBusy) "Подготовка проверки…" else "Проверить готовность к сборке APK")
                        }
                        if (buildReadinessReport.isNotBlank()) InfoCard("Готовность к сборке", buildReadinessReport)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                runCatching { workspaceTools.list(selectedProjectId) }
                                    .onSuccess { workspaceEntries = it; notice = "Файлов найдено: ${it.size}" }
                                    .onFailure { notice = it.message ?: "Ошибка просмотра файлов" }
                            }, modifier = Modifier.weight(1f)) { Text("Обновить список") }
                            OutlinedButton(onClick = {
                                runCatching { workspaceFileContent = workspaceTools.read(selectedProjectId, workspaceFilePath) }
                                    .onSuccess { notice = "Файл открыт" }
                                    .onFailure { notice = it.message ?: "Ошибка чтения" }
                            }, modifier = Modifier.weight(1f)) { Text("Открыть файл") }
                        }
                        workspaceEntries.take(40).forEach { entry ->
                            TextButton(onClick = {
                                if (!entry.directory) {
                                    workspaceFilePath = entry.path
                                    runCatching { workspaceFileContent = workspaceTools.read(selectedProjectId, entry.path) }
                                        .onFailure { notice = it.message ?: "Ошибка чтения" }
                                } else {
                                    notice = "Для вложенной папки укажи её путь вручную."
                                }
                            }) {
                                Text((if (entry.directory) "ПАПКА · " else "ФАЙЛ · ") + entry.path, color = Color(0xFFD8C9F5))
                            }
                        }
                        OutlinedTextField(workspaceFilePath, { workspaceFilePath = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Относительный путь") })
                        OutlinedTextField(workspaceFileContent, { workspaceFileContent = it }, Modifier.fillMaxWidth().heightIn(min = 180.dp), minLines = 8, label = { Text("Содержимое файла") })
                        Button(onClick = {
                            scope.launch {
                                val result = withContext(Dispatchers.IO) { workspaceTools.write(selectedProjectId, workspaceFilePath, workspaceFileContent) }
                                notice = result.message
                                if (result.success) workspaceEntries = withContext(Dispatchers.IO) { workspaceTools.list(selectedProjectId) }
                            }
                        }, enabled = selectedProjectId.isNotBlank() && workspaceFilePath.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Сохранить файл в проект") }
                        OutlinedButton(onClick = {
                            scope.launch { rollbackEntries = withContext(Dispatchers.IO) { backupStore.list(selectedProjectId) } }
                        }, modifier = Modifier.fillMaxWidth()) { Text("История резервных копий агента") }
                        rollbackEntries.take(8).forEach { backup ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${backup.fileCount} файлов · ${backup.createdAt}", color = Color.LightGray, fontSize = 11.sp)
                                TextButton(onClick = { rollbackCandidate = backup }) { Text("Откатить") }
                            }
                        }
                        rollbackCandidate?.let { backup ->
                            AlertDialog(
                                onDismissRequest = { rollbackCandidate = null },
                                title = { Text("Откатить изменения агента?") },
                                text = { Text("Будут восстановлены ${backup.fileCount} файлов. Текущие версии будут заменены.") },
                                confirmButton = { TextButton(onClick = {
                                    scope.launch {
                                        val result = withContext(Dispatchers.IO) { runCatching { backupStore.restore(selectedProjectId, backup.id) } }
                                        notice = result.getOrElse { it.message ?: "Ошибка отката" }
                                        workspaceEntries = withContext(Dispatchers.IO) { workspaceTools.list(selectedProjectId) }
                                        rollbackEntries = withContext(Dispatchers.IO) { backupStore.list(selectedProjectId) }
                                        rollbackCandidate = null
                                        revision++
                                    }
                                }) { Text("Подтвердить откат") } },
                                dismissButton = { TextButton(onClick = { rollbackCandidate = null }) { Text("Отмена") } }
                            )
                        }
                        Text("Game Studio: проекты приложений, игр, сайтов и ботов. Редактор работает только внутри приватной папки выбранного проекта. Лимит записи — 256 КБ за файл.", color = Color.Gray, fontSize = 11.sp)
                    } else InfoCard("Сначала выбери проект", "Файловая среда привязана к выбранному проекту.")
                }
                }
                if (selectedTab == "studio") {
                item {
                    SectionTitle("ЗАДАЧИ И АГЕНТЫ ПРОЕКТА")
                    taskLedgerError?.let { InfoCard("Очередь задач недоступна", "$it. Исходный файл не перезаписывался; сначала восстанови данные очереди.") }
                    orchestrator.eventLogWarning?.let { InfoCard("Журнал событий недоступен", "Сами задачи сохранены. Диагностический журнал: $it") }
                    OutlinedTextField(prompt, { prompt = it }, Modifier.fillMaxWidth(), minLines = 3, label = { Text("Задача для ИИ-разработчика") }, placeholder = { Text("Опиши приложение, игру или бота...") })
                    Button(onClick = {
                        runCatching {
                            val text = prompt.trim()
                            val role = when {
                                text.contains("регресс", true) || text.contains("безопас", true) || text.contains("защит", true) -> "tester_regression"
                                text.contains("тест", true) || text.contains("провер", true) -> "tester_functional"
                                text.contains("интерфейс", true) || text.contains("экран", true) || text.contains("дизайн", true) -> "programmer_ui"
                                text.contains("интеграц", true) || text.contains("хранилищ", true) || text.contains("api", true) -> "programmer_integration"
                                text.contains("исслед", true) || text.contains("сравн", true) || text.contains("вариант", true) -> "researcher"
                                text.contains("архитект", true) || text.contains("структур", true) -> "programmer_core"
                                text.contains("код", true) || text.contains("реализ", true) || text.contains("добав", true) -> "programmer_core"
                                else -> "universal"
                            }
                            orchestrator.enqueue(selectedProjectId, text, role)
                        }.onSuccess { notice = "Задача добавлена агенту"; prompt = ""; revision++ }
                         .onFailure { notice = it.message ?: "Ошибка" }
                    }, enabled = selectedProjectId.isNotBlank() && prompt.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Добавить задачу агенту") }
                    Button(onClick = {
                        if (!remoteEnabled && !config.selectedModelIsValid(modelCatalog)) {
                            notice = "Сначала импортируй и выбери GGUF-модель или включи удалённый шлюз"
                        } else {
                            generationBusy = true
                            scope.launch {
                                try {
                                    if (!remoteEnabled && !generationCoordinator.isLoaded(config.selectedModelPath)) {
                                        generationCoordinator.loadSelected(config.selectedModelPath).getOrThrow()
                                    }
                                    val planned = taskExecution.planAndQueue(selectedProjectId, prompt.trim())
                                    notice = "План создан: ${planned.size} этапа; зависимости сохранены"
                                    prompt = ""
                                    revision++
                                } catch (error: Throwable) {
                                    notice = error.message ?: "Не удалось создать план"
                                } finally { generationBusy = false }
                            }
                        }
                    }, enabled = selectedProjectId.isNotBlank() && prompt.isNotBlank() && !generationBusy, modifier = Modifier.fillMaxWidth()) {
                        Text(if (generationBusy) "Планирование…" else "Составить план разработки ИИ")
                    }
                    Button(onClick = {
                        if (!remoteEnabled && !config.selectedModelIsValid(modelCatalog)) {
                            notice = "Сначала импортируй и выбери GGUF-модель или включи удалённый шлюз"
                        } else {
                            generationBusy = true
                            scope.launch {
                                try {
                                    if (!remoteEnabled && !generationCoordinator.isLoaded(config.selectedModelPath)) {
                                        generationCoordinator.loadSelected(config.selectedModelPath).getOrThrow()
                                    }
                                    val result = taskExecution.runBatch(selectedProjectId, 12)
                                    notice = "Готово: ${result.completed}; ошибок: ${result.failed}; осталось: ${result.remaining}"
                                    workspaceEntries = withContext(Dispatchers.IO) { workspaceTools.list(selectedProjectId) }
                                    revision++
                                } catch (error: Throwable) {
                                    notice = error.message ?: "Ошибка выполнения очереди"
                                } finally { generationBusy = false }
                            }
                        }
                    }, enabled = selectedProjectId.isNotBlank() && !generationBusy && tasks.any { it.state == StudioTaskState.QUEUED }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (generationBusy) "Агенты работают…" else if (remoteEnabled) "Выполнить очередь через API" else "Выполнить очередь локальной моделью")
                    }
                    tasks.take(12).forEach { task ->
                        InfoCard("${task.roleId} · ${task.state.name} · попыток ${task.attempts}", task.result ?: task.error ?: task.prompt)
                    }
                    tasks.filter { !it.error.isNullOrBlank() }.take(3).forEach { task ->
                        InfoCard("ДИАГНОСТИКА · ${task.roleId}", task.error ?: "")
                    }
                    Text("При повторной попытке ошибка передаётся инженерному агенту вместе с исходной задачей. Повтор ограничен тремя попытками. Роли выполняются последовательно через выбранный локальный GGUF или удалённый API-шлюз; код автоматически не запускается, сборка проектов пока не подключена.", color = Color(0xFFFFC58A), fontSize = 11.sp)
                }
                }

                if (selectedTab == "video") {
                    item {
                        SectionTitle("МЕДИА · ИЗОБРАЖЕНИЯ И ВИДЕО")
                        InfoCard("Отдельный мультимодальный ИИ", "Целевой режим будет включать анализ изображений, создание изображений и генерацию видео. Для этого нужны отдельные совместимые модели и runtime; текущая текстовая GGUF-модель llama.cpp эти задачи не выполняет.")
                        InfoCard("Качество и устройство", "Качественная генерация видео обычно требует очень больших моделей, значительной видеопамяти и специализированного GPU-стека. На телефоне локальный запуск может быть недоступен или крайне медленным; проверка совместимости будет обязательной.")
                        InfoCard("Переключение режимов", "Видеорежим будет выгружать текстовую модель перед загрузкой совместимой видеомодели, чтобы не держать обе тяжёлые модели в памяти одновременно. Сейчас видеомодуль ещё не подключён — кнопка генерации не будет имитировать готовый результат.")
                        Text("Сеть выключена по умолчанию. Облачный видеосервис можно будет подключать только отдельным явным переключателем; локальный режим останется доступен.", color = Color(0xFFFFC58A), fontSize = 11.sp)
                    }
                }
                if (selectedTab == "chat") {
                item {
                    SectionTitle("ТЕКСТОВЫЙ ИИ · ЛОКАЛЬНЫЕ ЧАТЫ")
                    InfoCard("Локальный текстовый помощник", "Отвечает на сообщения через выбранную GGUF-модель. История чатов и заметки сохраняются на устройстве.")
                    chatStorageError?.let { InfoCard("Проблема с историей чатов", "$it. Повреждённые файлы не перезаписывались; проверь хранилище перед дальнейшими изменениями.") }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { runCatching { chats.createSession() }.onSuccess { selectedChatId = it.id; revision++ }.onFailure { notice = it.message ?: "Не удалось создать чат" } }, modifier = Modifier.weight(1f)) { Text("Новый чат") }
                        OutlinedButton(onClick = { if (selectedChatId.isNotBlank()) runCatching { chats.append(selectedChatId, "system", "Чат сохранён локально.") }.onSuccess { revision++ }.onFailure { notice = it.message ?: "Не удалось сохранить отметку" } }, enabled = selectedChatId.isNotBlank(), modifier = Modifier.weight(1f)) { Text("Сохранить отметку") }
                    }
                    sessions.forEach { session ->
                        TextButton(onClick = { selectedChatId = session.id; revision++ }) { Text((if (session.id == selectedChatId) "● " else "○ ") + session.title, color = Color.White) }
                    }
                    messages.takeLast(30).forEach { message -> InfoCard(message.role, message.text) }
                    OutlinedTextField(chatInput, { chatInput = it }, Modifier.fillMaxWidth(), minLines = 2, label = { Text("Сообщение") })
                    if (generatedDraft.isNotBlank()) InfoCard(if (generationBusy) "Ответ генерируется…" else "Последний ответ", generatedDraft)
                    Button(onClick = {
                        val targetChatResult = runCatching { if (selectedChatId.isBlank()) chats.createSession().id else selectedChatId }
                        if (targetChatResult.isFailure) {
                            notice = targetChatResult.exceptionOrNull()?.message ?: "Не удалось открыть чат"
                        } else {
                        val targetChat = targetChatResult.getOrThrow()
                        selectedChatId = targetChat
                        val userPrompt = chatInput.trim()
                        chatInput = ""
                        generatedDraft = ""
                        generationBusy = true
                        scope.launch {
                            try {
                                if (!generationCoordinator.isLoaded(config.selectedModelPath)) {
                                    val loadResult = generationCoordinator.loadSelected(config.selectedModelPath)
                                    loadResult.getOrThrow()
                                }
                                generationCoordinator.stream(targetChat, userPrompt, 512, selectedProjectId).collect { piece ->
                                    generatedDraft += piece
                                }
                                notice = "Ответ локальной модели сохранён"
                                if (uiEvolution.shouldRunAutomatic()) {
                                    uiEvolution.markAutomaticAttempt()
                                    var themeUpdated = false
                                    var layoutUpdated = false
                                    try {
                                        val internalChat = chats.createSession("Внутреннее: UI evolution")
                                        val themeProposal = StringBuilder()
                                        generationCoordinator.stream(internalChat.id, uiEvolution.modelPrompt(), 420, selectedProjectId).collect { themeProposal.append(it) }
                                        uiTheme = uiEvolution.applyModelProposal(themeProposal.toString())
                                        themeUpdated = true
                                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                        throw cancelled
                                    } catch (_: Throwable) {
                                        // A failed theme proposal must not prevent a layout proposal.
                                    }
                                    try {
                                        val layoutChat = chats.createSession("Внутреннее: UI layout evolution")
                                        val layoutProposal = StringBuilder()
                                        generationCoordinator.stream(layoutChat.id, uiLayoutEvolution.modelPrompt(), 180, selectedProjectId).collect { layoutProposal.append(it) }
                                        uiLayout = uiLayoutEvolution.applyModelProposal(layoutProposal.toString())
                                        layoutUpdated = true
                                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                        throw cancelled
                                    } catch (_: Throwable) {
                                        // Keep the last valid layout when the model returns an invalid proposal.
                                    }
                                    notice = when {
                                        themeUpdated && layoutUpdated -> "ИИ обновил тему «${uiTheme.name}» и компоновку «${uiLayout.name}»"
                                        themeUpdated -> "ИИ обновил тему «${uiTheme.name}»; компоновка оставлена без изменений"
                                        layoutUpdated -> "ИИ обновил компоновку «${uiLayout.name}»; тема оставлена без изменений"
                                        else -> "Ответ готов; дизайн остался прежним — предложения не прошли проверку"
                                    }
                                }
                                revision++
                            } catch (error: Throwable) {
                                notice = error.message ?: "Ошибка локальной генерации"
                            } finally {
                                generationBusy = false
                            }
                        }
                        }
                    }, enabled = chatInput.isNotBlank() && !generationBusy && config.selectedModelIsValid(modelCatalog), modifier = Modifier.fillMaxWidth()) {
                        Text(if (generationBusy) "Генерация…" else "Отправить локальной модели")
                    }
                    if (generationBusy) OutlinedButton(onClick = { generationCoordinator.cancel() }, modifier = Modifier.fillMaxWidth()) { Text("Остановить генерацию") }
                    Text("Ответы создаются локально через llama.cpp. Первая загрузка модели может занять время и потребовать значительный объём ОЗУ.", color = Color(0xFFFFC58A), fontSize = 11.sp)
                }
                }
                if (selectedTab == "settings") {
                item {
                    SectionTitle("ЛОКАЛЬНАЯ МОДЕЛЬ")
                    InfoCard("Импорт GGUF", "Файл копируется в приватное хранилище приложения и проверяется по заголовку с вычислением SHA-256. В списке моделей повторно читается только заголовок, чтобы не сканировать многогигабайтные файлы.")
                    Button(onClick = { modelPicker.launch(arrayOf("application/octet-stream", "*/*")) }, modifier = Modifier.fillMaxWidth()) { Text("Импортировать файл модели") }
                    if (models.isEmpty()) InfoCard("Каталог пуст", "Импортируй GGUF-файл, чтобы добавить модель в локальный каталог.")
                    models.forEach { model ->
                        val selected = config.selectedModelPath == model.path
                        Surface(color = if (selected) Color(0xFF302448) else Color(0xFF171522), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Text(model.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                                Text("${model.sizeBytes / (1024 * 1024)} МБ · ${if (model.validation.valid) "заголовок GGUF проверен · SHA-256 рассчитан при импорте" else "проверка не пройдена"}", color = Color.LightGray, fontSize = 11.sp)
                                val loadAdvice = ModelLoadAdvisor.assess(
                                    model.sizeBytes,
                                    snapshot.availableRamMb,
                                    snapshot.lowMemory,
                                    snapshot.thermalStatus
                                )
                                Text(loadAdvice.message, color = when (loadAdvice.risk) {
                                    ModelLoadRisk.HIGH, ModelLoadRisk.DEFER -> Color(0xFFFFA0A0)
                                    ModelLoadRisk.ELEVATED -> Color(0xFFFFC58A)
                                    else -> Color(0xFFBDB4CA)
                                }, fontSize = 11.sp)
                                if (!model.validation.valid) Text(model.validation.reason, color = Color(0xFFFFA0A0), fontSize = 11.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { config.selectedModelPath = model.path; revision++ }, enabled = model.validation.valid, modifier = Modifier.weight(1f)) { Text(if (selected) "Выбрана" else "Выбрать") }
                                    OutlinedButton(onClick = {
                                        if (modelCatalog.delete(model.path)) {
                                            if (config.selectedModelPath == model.path) config.selectedModelPath = ""
                                            notice = "Файл модели удалён из каталога"
                                            revision++
                                        } else notice = "Не удалось удалить файл модели"
                                    }) { Text("Удалить") }
                                }
                            }
                        }
                    }
                    InfoCard("Выбранная модель", models.firstOrNull { it.path == config.selectedModelPath && it.validation.valid }?.name ?: "Модель не выбрана или не прошла проверку GGUF")
                    Button(onClick = {
                        generationBusy = true
                        scope.launch {
                            try {
                                generationCoordinator.loadSelected(config.selectedModelPath).getOrThrow()
                                notice = "Модель загружена в локальный движок"
                            } catch (error: Throwable) {
                                notice = error.message ?: "Не удалось загрузить модель"
                            } finally { generationBusy = false }
                        }
                    }, enabled = config.selectedModelIsValid(modelCatalog) && !generationBusy, modifier = Modifier.fillMaxWidth()) { Text("Загрузить модель в память") }
                    OutlinedButton(onClick = { scope.launch { generationCoordinator.unload(); notice = "Модель выгружена" } }, enabled = modelRuntime.isLoaded && !generationBusy, modifier = Modifier.fillMaxWidth()) { Text("Выгрузить модель") }
                    Text(if (modelRuntime.isLoaded) "Состояние: модель загружена в память" else "Состояние: модель не загружена", color = Color(0xFFBDB4CA), fontSize = 11.sp)
                }
                }
                if (selectedTab == "settings") {
                item {
                    SectionTitle("САМООБНОВЛЯЮЩИЙСЯ ДИЗАЙН")
                    InfoCard("Текущая тема: ${uiTheme.name}", "Локальная модель может самостоятельно предлагать новые цветовые системы и градиенты. Изменения применяются только после проверки контраста.")
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text("Автоматически улучшать интерфейс", color = Color.White)
                            Text("Тема и компоновка · не чаще раза в 12 часов после обычного ответа ИИ", color = Color.Gray, fontSize = 11.sp)
                        }
                        Switch(checked = automaticUiEvolution, onCheckedChange = { enabled ->
                            runCatching { uiEvolution.setAutomaticEnabled(enabled) }
                                .onSuccess { automaticUiEvolution = enabled; notice = "Автоулучшение интерфейса обновлено" }
                                .onFailure { notice = it.message ?: "Не удалось сохранить настройку автоулучшения" }
                        })
                    }
                    OutlinedButton(onClick = {
                        runCatching { uiEvolution.restorePrevious() }
                            .onSuccess { previous -> if (previous != null) { uiTheme = previous; notice = "Предыдущая тема восстановлена" } else notice = "История тем пуста" }
                            .onFailure { notice = it.message ?: "Не удалось восстановить тему" }
                    }, enabled = runCatching { uiEvolution.history().isNotEmpty() }.getOrDefault(false), modifier = Modifier.fillMaxWidth()) {
                        Text("Вернуть предыдущий дизайн")
                    }
                    Text("ИИ постепенно меняет цвета и компоновку только через проверенные параметры. Он не переписывает экраны, логику приложения и не запускает сгенерированный код.", color = Color(0xFFFFC58A), fontSize = 11.sp)
                    Divider(color = Color(0xFF40364F))
                    SectionTitle("ЭВОЛЮЦИЯ КОМПОНОВКИ")
                    InfoCard("Профиль: ${uiLayout.name}", "Плотность: ${uiLayout.density}; заголовок: ${uiLayout.header}; форма карточек: ${uiLayout.cardShape}. Используются только заранее проверенные пресеты.")
                    Button(onClick = {
                        if (!config.selectedModelIsValid(modelCatalog)) {
                            notice = "Сначала импортируй и выбери GGUF-модель"
                        } else if (!generationBusy) {
                            generationBusy = true
                            scope.launch {
                                try {
                                    if (!generationCoordinator.isLoaded(config.selectedModelPath)) {
                                        generationCoordinator.loadSelected(config.selectedModelPath).getOrThrow()
                                    }
                                    val session = chats.createSession("Внутреннее: UI layout evolution")
                                    val output = StringBuilder()
                                    generationCoordinator.stream(session.id, uiLayoutEvolution.modelPrompt(), 180, selectedProjectId).collect { output.append(it) }
                                    uiLayout = uiLayoutEvolution.applyModelProposal(output.toString())
                                    notice = "Компоновка обновлена: ${uiLayout.name}"
                                } catch (error: Throwable) {
                                    notice = error.message ?: "Не удалось обновить компоновку"
                                } finally { generationBusy = false }
                            }
                        }
                    }, enabled = !generationBusy, modifier = Modifier.fillMaxWidth()) {
                        Text(if (generationBusy) "Модель работает…" else "Попросить ИИ изменить компоновку")
                    }
                    OutlinedButton(onClick = {
                        runCatching { uiLayoutEvolution.restorePrevious() }
                            .onSuccess { previous -> if (previous != null) { uiLayout = previous; notice = "Предыдущая компоновка восстановлена" } else notice = "История компоновки пуста" }
                            .onFailure { notice = it.message ?: "Не удалось восстановить компоновку" }
                    }, enabled = runCatching { uiLayoutEvolution.history().isNotEmpty() }.getOrDefault(false), modifier = Modifier.fillMaxWidth()) {
                        Text("Откатить компоновку")
                    }
                    Text("Автоматическая и ручная эволюция используют только плотность, стиль заголовка и форму карточек. Произвольный Compose-код не генерируется и не выполняется.", color = Color(0xFFFFC58A), fontSize = 11.sp)
                }
                }
                if (selectedTab == "settings") {
                item {
                    SectionTitle("РЕСУРСЫ И СЕТЬ")
                    InfoCard("Бюджет памяти: $memoryBudget ГБ", "Целевое ограничение планировщика. Android может завершить или ограничить процесс.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { memoryBudget = (memoryBudget - 1).coerceAtLeast(4) }) { Text("−") }
                        OutlinedButton(onClick = { memoryBudget = (memoryBudget + 1).coerceAtMost(8) }) { Text("+") }
                    }
                    InfoCard("Хранилище моделей: $storageBudget ГБ", "Лимит размера локального каталога GGUF-моделей. Занято сейчас: ${modelCatalog.usedBytes() / (1024L * 1024L * 1024L)} ГБ.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { storageBudget = (storageBudget - 1).coerceAtLeast(4) }) { Text("−1 ГБ") }
                        OutlinedButton(onClick = { storageBudget = (storageBudget + 1).coerceAtMost(128) }) { Text("+1 ГБ") }
                    }
                    InfoCard("Цель производительности: $targetFps FPS", "Это цель адаптации, не гарантия фактической частоты кадров.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { targetFps = (targetFps - 5).coerceAtLeast(15) }) { Text("−5") }
                        OutlinedButton(onClick = { targetFps = (targetFps + 5).coerceAtMost(60) }) { Text("+5") }
                    }
                    Button(onClick = {
                        runCatching {
                            config.memoryBudgetGb = memoryBudget
                            config.storageBudgetGb = storageBudget
                            config.performanceTargetFps = targetFps
                            modelCatalog.storageBudgetGb = storageBudget
                            check(config.memoryBudgetGb == memoryBudget && config.storageBudgetGb == storageBudget && config.performanceTargetFps == targetFps) { "Настройки не подтвердились при чтении" }
                        }.onSuccess {
                            notice = "Применено: ОЗУ ${config.memoryBudgetGb} ГБ · модели ${config.storageBudgetGb} ГБ · цель ${config.performanceTargetFps} FPS"
                        }.onFailure { notice = it.message ?: "Не удалось применить настройки" }
                    }, modifier = Modifier.fillMaxWidth()) { Text("Подтвердить и применить настройки") }
                    Text("Сохранено: ОЗУ ${config.memoryBudgetGb} ГБ · хранилище моделей ${config.storageBudgetGb} ГБ · ${config.performanceTargetFps} FPS. ОЗУ — мягкий бюджет планировщика; лимит хранилища применяется при импорте GGUF.", color = Color(0xFFBDB4CA), fontSize = 11.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Разрешить сетевые инструменты", color = Color.White)
                        Switch(checked = networkEnabled, onCheckedChange = { networkEnabled = it; config.allowNetworkTools = it })
                    }
                    Text("Сетевые инструменты по умолчанию выключены. Переключатель пока сохраняет настройку, но сетевой исполнитель не подключён.", color = Color.Gray, fontSize = 11.sp)
                    Divider(color = Color(0xFF40364F))
                    SectionTitle("УДАЛЁННЫЙ ИИ ДЛЯ GAME STUDIO")
                    InfoCard("Безопасное подключение", "OpenAI sk- ключ хранится только на сервере MineReal Gateway. Здесь вводится отдельный токен доступа к твоему шлюзу; он сохраняется в Android Keystore. Не вставляй сюда OpenAI API key.")
                    OutlinedTextField(gatewayUrl, { gatewayUrl = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("HTTPS-адрес MineReal Gateway") }, placeholder = { Text("https://твой-сервер.example") })
                    OutlinedTextField(gatewayModel, { gatewayModel = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("ID модели на сервере") })
                    OutlinedTextField(gatewaySessionToken, { gatewaySessionToken = it }, Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation(), label = { Text("Токен сессии шлюза") }, placeholder = { Text(if (gatewayTokenSaved) "Токен сохранён · введи новый для замены" else "Токен, выданный MineReal Gateway") })
                    Button(onClick = {
                        runCatching {
                            remoteGatewaySettings.saveConnection(gatewayUrl, gatewayModel, gatewaySessionToken)
                        }.onSuccess {
                            gatewaySessionToken = ""
                            gatewayTokenSaved = remoteGatewaySettings.hasSessionToken
                            notice = "Настройки удалённого шлюза сохранены"
                        }.onFailure { notice = it.message ?: "Не удалось сохранить шлюз" }
                    }, modifier = Modifier.fillMaxWidth()) { Text("Сохранить настройки шлюза") }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text("Использовать API в Game Studio", color = Color.White)
                            Text("Только для задач разработки приложений, игр и проектов", color = Color.Gray, fontSize = 11.sp)
                        }
                        Switch(checked = remoteEnabled, onCheckedChange = { enabled ->
                            runCatching { remoteGatewaySettings.setEnabled(enabled) }
                                .onSuccess {
                                    remoteEnabled = enabled
                                    notice = if (enabled) "Game Studio переключена на удалённый API" else "Game Studio переключена на локальную модель"
                                }
                                .onFailure { notice = it.message ?: "Не удалось переключить режим API" }
                        })
                    }
                    Text(if (gatewayTokenSaved) "Токен шлюза сохранён в Android Keystore." else "Токен шлюза не сохранён.", color = Color(0xFFBDB4CA), fontSize = 11.sp)
                    OutlinedButton(onClick = {
                        remoteGatewaySettings.clearSessionToken()
                        gatewayTokenSaved = false
                        remoteEnabled = false
                        notice = "Токен шлюза удалён; включён локальный режим"
                    }, enabled = gatewayTokenSaved, modifier = Modifier.fillMaxWidth()) { Text("Удалить токен шлюза") }
                }
                }
                if (selectedTab == "settings") {
                item {
                    SectionTitle("АГЕНТЫ И БЕЗОПАСНОСТЬ")
                    orchestrator.residentAgents.forEach { agent ->
                        val responsibility = when (agent.roleId) {
                            "programmer_core" -> "Ядро, алгоритмы, модели данных и основная логика."
                            "programmer_ui" -> "Compose-интерфейс, состояния экранов, доступность и UX."
                            "programmer_integration" -> "Интеграции модулей, API, хранилища и миграции."
                            "universal" -> "Универсальный ведущий помощник: анализ, координация и сведение решений."
                            "tester_functional" -> "Функциональные, негативные и граничные проверки."
                            "tester_regression" -> "Регрессия, надёжность, приватность и границы безопасности."
                            else -> "Исследование доступных материалов проекта и сравнение технических вариантов."
                        }
                        InfoCard(agent.title, responsibility)
                    }
                    InfoCard("Режим выполнения", "Семь специализированных ролей используют одну загруженную локальную модель и выполняют задачи последовательно; отдельные копии модели не запускаются.")
                    InfoCard("Приватная песочница", workspace.workspacePath())
                    InfoCard("Безопасность", "Проекты находятся в приватной папке приложения. Недоверенный код не запускается; root-доступ и доступ ко всем файлам телефона не запрашиваются.")
                    SectionTitle("ДОЛГОВРЕМЕННАЯ ПАМЯТЬ")
                    Text("Глобальные заметки доступны обычному помощнику во всех чатах. Память проекта передаётся только агентам выбранного проекта.", color = Color(0xFFBDB4CA), fontSize = 11.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !memoryForProject, onClick = { memoryForProject = false }, label = { Text("Глобальная") })
                        FilterChip(selected = memoryForProject, onClick = { memoryForProject = true }, enabled = selectedProjectId.isNotBlank(), label = { Text("Проект") })
                    }
                    OutlinedTextField(memoryTitle, { memoryTitle = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Название заметки") })
                    OutlinedTextField(memoryContent, { memoryContent = it }, modifier = Modifier.fillMaxWidth(), minLines = 2, label = { Text("Что ИИ должен помнить") })
                    Button(onClick = {
                        runCatching {
                            memoryStore.save(
                                if (memoryForProject) MemoryScope.PROJECT else MemoryScope.GLOBAL,
                                memoryTitle, memoryContent,
                                if (memoryForProject) selectedProjectId else null
                            )
                        }.onSuccess {
                            memoryTitle = ""
                            memoryContent = ""
                            notice = "Заметка сохранена локально"
                            revision++
                        }.onFailure { notice = it.message ?: "Не удалось сохранить заметку" }
                    }, enabled = memoryTitle.isNotBlank() && memoryContent.isNotBlank() &&
                        (!memoryForProject || selectedProjectId.isNotBlank()), modifier = Modifier.fillMaxWidth()) {
                        Text("Сохранить заметку")
                    }
                    if (memoryStorageError != null) {
                        InfoCard("Не удалось прочитать файл памяти", "$memoryStorageError. Существующий файл не изменён. Проверь резервную копию или восстанови данные перед повторным сохранением.")
                    } else if (visibleMemories.isEmpty()) {
                        InfoCard("Память пока пуста", if (memoryForProject) "Выбери проект и добавь заметку, относящуюся только к нему." else "Добавь глобальные сведения, которые должны учитываться в разных чатах.")
                    }
                    visibleMemories.forEach { entry ->
                        Surface(color = Color(0xFF171522), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(entry.title, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                    TextButton(onClick = {
                                        memoryStore.delete(entry.scope, entry.id, entry.projectId)
                                        revision++
                                        notice = "Заметка удалена"
                                    }) { Text("Удалить") }
                                }
                                Text(entry.content, color = Color.LightGray, fontSize = 12.sp)
                            }
                        }
                    }
                    InfoCard("Состояние", notice)
                    Text("Версия 0.4.0 · Локальные агенты, проекты, редактор файлов и модели", color = Color.Gray, fontSize = 11.sp, modifier = Modifier.padding(vertical = 12.dp))
                }
                }

            }
        }
        }
    }
}

private fun themeColor(hex: String): Color = Color(android.graphics.Color.parseColor(hex))

@Composable private fun SectionTitle(text: String) {
    Text(text, color = MaterialTheme.colorScheme.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
}
@Composable private fun MetricCard(title: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.background(Color(0xFF171522), RoundedCornerShape(LocalCardRadius.current)).padding(14.dp)) {
        Text(title, color = Color.Gray, fontSize = 11.sp)
        Spacer(Modifier.height(5.dp))
        Text(value, color = Color.White, fontWeight = FontWeight.SemiBold)
    }
}
@Composable private fun InfoCard(title: String, description: String) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(LocalCardRadius.current)).padding(horizontal = 13.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Text(description, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f), fontSize = 11.sp, lineHeight = 17.sp)
    }
}
