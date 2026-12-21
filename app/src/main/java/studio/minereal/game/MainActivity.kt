package studio.minereal.game

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
    var prompt by remember { mutableStateOf("") }
    MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFB69CFF), secondary = Color(0xFFFF9A55), background = Color(0xFF090811), surface = Color(0xFF171522))) {
        Surface(Modifier.fillMaxSize(), color = Color(0xFF090811)) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item {
                    Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF342052), Color(0xFF171522))), RoundedCornerShape(24.dp)).padding(20.dp)) {
                        Text("MineReal-Game", fontSize = 27.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Text("MineReal_Studio · Локальная AI Development Studio", color = Color(0xFFD4C8EB), fontSize = 12.sp)
                        Spacer(Modifier.height(18.dp))
                        Text("Рабочее пространство готовится", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Text("Чат, IDE, агенты, проекты и тестирование — единая система.", color = Color(0xFFC7BED5))
                    }
                }
                item {
                    SectionTitle("СОСТОЯНИЕ УСТРОЙСТВА")
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MetricCard("ОЗУ всего", "${snapshot.totalRamMb / 1024} ГБ", Modifier.weight(1f))
                        MetricCard("Свободно", "${snapshot.availableRamMb / 1024} ГБ", Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    MetricCard("Хранилище", "Приватная область приложения", Modifier.fillMaxWidth())
                    Text("Сейчас доступны базовые показатели памяти. Мониторинг температуры и фоновой нагрузки подключается отдельным адаптером.", color = Color.Gray, fontSize = 11.sp)
                }
                item {
                    SectionTitle("КОМАНДА")
                    InfoCard("Главный разработчик", "Выбирает стратегию и распределяет работу")
                    InfoCard("4 постоянных агента", "Специализированные помощники")
                    InfoCard("+2 временных агента", "Подключаются при достатке ресурсов")
                }
                item {
                    SectionTitle("НОВАЯ ЗАДАЧА")
                    OutlinedTextField(value = prompt, onValueChange = { prompt = it }, modifier = Modifier.fillMaxWidth(), minLines = 3, label = { Text("Опиши приложение или игру") }, placeholder = { Text("Например: создай мобильное приложение...") })
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth()) { Text("Запуск разработки — подключается следующим этапом") }
                    Text("Пока локальный модельный движок и безопасное выполнение задач не подключены, приложение не запускает код и не имитирует готовые результаты.", color = Color.Gray, fontSize = 11.sp)
                }
                item {
                    SectionTitle("БЕЗОПАСНОСТЬ")
                    InfoCard("Изоляция данных", "Файлы хранятся в приватном каталоге приложения. Произвольного доступа к телефону нет.")
                    InfoCard("Граница защиты", "Приватная папка Android сама по себе не является виртуальной машиной. Запуск недоверенного кода потребует отдельного ограниченного исполнительного слоя.")
                    Text("Версия 0.1.0 · Фундамент проекта", color = Color.Gray, fontSize = 11.sp, modifier = Modifier.padding(vertical = 12.dp))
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
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp).background(Color(0xFF171522), RoundedCornerShape(14.dp)).padding(14.dp)) {
        Text(title, color = Color.White, fontWeight = FontWeight.SemiBold)
        Text(description, color = Color.LightGray, fontSize = 12.sp)
    }
}
