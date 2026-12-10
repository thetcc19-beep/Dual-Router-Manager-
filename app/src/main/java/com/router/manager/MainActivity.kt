package com.router.manager

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        bindWifiNetwork()
        setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                RouterManagerApp()
            }
        }
    }

    private fun bindWifiNetwork() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        cm.requestNetwork(request, object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                cm.bindProcessToNetwork(network)
            }
        })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RouterManagerApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedBrand by remember { mutableStateOf("AUTO") }
    var routerIp by remember { mutableStateOf("192.168.0.1") }
    var adminPassword by remember { mutableStateOf("admin") }
    var isLoggedIn by remember { mutableStateOf(false) }

    var controller by remember { mutableStateOf<RouterController>(ZteController("192.168.0.1")) }
    var signal by remember { mutableStateOf<RouterSignal?>(null) }

    val rsrpHistory = remember { mutableStateListOf<Float>() }
    val sinrHistory = remember { mutableStateListOf<Float>() }
    val rsrqHistory = remember { mutableStateListOf<Float>() }
    val rssiHistory = remember { mutableStateListOf<Float>() }

    LaunchedEffect(selectedBrand, routerIp) {
        if (selectedBrand == "AUTO") {
            val huaweiTest = HuaweiController("192.168.8.1")
            val hSig = huaweiTest.getSignal()
            if (hSig != null) {
                controller = huaweiTest
                routerIp = "192.168.8.1"
            } else {
                controller = ZteController("192.168.0.1")
                routerIp = "192.168.0.1"
            }
        } else if (selectedBrand == "HUAWEI") {
            controller = HuaweiController(routerIp)
        } else {
            controller = ZteController(routerIp)
        }

        while (true) {
            val s = controller.getSignal()
            if (s != null) {
                signal = s
                s.rsrp.toFloatOrNull()?.let {
                    rsrpHistory.add(it)
                    if (rsrpHistory.size > 25) rsrpHistory.removeAt(0)
                }
                s.sinr.toFloatOrNull()?.let {
                    sinrHistory.add(it)
                    if (sinrHistory.size > 25) sinrHistory.removeAt(0)
                }
                s.rsrq.toFloatOrNull()?.let {
                    rsrqHistory.add(it)
                    if (rsrqHistory.size > 25) rsrqHistory.removeAt(0)
                }
                s.rssi.toFloatOrNull()?.let {
                    rssiHistory.add(it)
                    if (rssiHistory.size > 25) rssiHistory.removeAt(0)
                }
            }
            delay(2000)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("NGM Dual", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (signal != null) Color(0xFF16A34A) else Color.Red)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (signal != null) "${signal!!.brand} • ${signal!!.networkType}" else "Searching Router...",
                                fontSize = 12.sp,
                                color = Color.Gray
                            )
                        }
                    }
                },
                actions = {
                    TextButton(onClick = {
                        selectedBrand = when (selectedBrand) {
                            "AUTO" -> "ZTE"
                            "ZTE" -> "HUAWEI"
                            else -> "AUTO"
                        }
                        if (selectedBrand == "HUAWEI") routerIp = "192.168.8.1"
                        if (selectedBrand == "ZTE") routerIp = "192.168.0.1"
                        isLoggedIn = false
                    }) {
                        Text(selectedBrand, fontWeight = FontWeight.Bold)
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = Color.White) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.BarChart, contentDescription = "Home") },
                    label = { Text("Home") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.CellTower, contentDescription = "Radio") },
                    label = { Text("Radio") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Build, contentDescription = "Tools") },
                    label = { Text("Tools") }
                )
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFFF3F4F6))
                .padding(padding)
        ) {
            when (selectedTab) {
                0 -> HomeScreen(signal, rsrpHistory, sinrHistory, rsrqHistory, rssiHistory)
                1 -> RadioScreen(
                    isLoggedIn = isLoggedIn,
                    password = adminPassword,
                    onPasswordChange = { adminPassword = it },
                    onLogin = {
                        scope.launch {
                            val ok = controller.login(adminPassword)
                            isLoggedIn = ok
                            Toast.makeText(context, if (ok) "Login Success!" else "Login Failed!", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onLockBands = { bands ->
                        scope.launch {
                            if (!isLoggedIn) controller.login(adminPassword)
                            val ok = controller.lockBands(bands)
                            Toast.makeText(context, if (ok) "Band Locked!" else "Band Lock Failed", Toast.LENGTH_SHORT).show()
                        }
                    }
                )
                2 -> ToolsScreen(
                    routerIp = routerIp,
                    onIpChange = { routerIp = it },
                    onReboot = {
                        scope.launch {
                            if (!isLoggedIn) controller.login(adminPassword)
                            val ok = controller.reboot()
                            Toast.makeText(context, if (ok) "Rebooting Router..." else "Reboot Failed", Toast.LENGTH_SHORT).show()
                        }
                    }
                )
            }
        }
    }
}

@Composable
fun HomeScreen(
    signal: RouterSignal?,
    rsrpHist: List<Float>,
    sinrHist: List<Float>,
    rsrqHist: List<Float>,
    rssiHist: List<Float>
) {
    val scrollState = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            elevation = CardDefaults.cardElevation(2.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = signal?.model ?: "No Router Detected",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (signal != null) Color(0xFFE0E7FF) else Color(0xFFFEE2E2)
                    ) {
                        Text(
                            text = if (signal != null) "• Connected" else "• Offline",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            color = if (signal != null) Color(0xFF2563EB) else Color.Red,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${signal?.provider ?: "-"} • ${signal?.networkType ?: "-"} • ${signal?.band ?: "-"}",
                    color = Color(0xFF1D4ED8),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
                Text(
                    text = "WAN IP: ${signal?.wanIp ?: "0.0.0.0"}   |   Cell ID: ${signal?.cellId ?: "-"}",
                    color = Color.Gray,
                    fontSize = 12.sp
                )

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val rsrpVal = signal?.rsrp?.toIntOrNull() ?: -120
                    val rsrpColor = when {
                        rsrpVal >= -85 -> Color(0xFF16A34A)
                        rsrpVal >= -100 -> Color(0xFFD97706)
                        else -> Color(0xFFDC2626)
                    }
                    BigMetricBox(
                        modifier = Modifier.weight(1f),
                        title = "RSRP",
                        value = signal?.rsrp ?: "-",
                        unit = "dBm",
                        status = if (rsrpVal >= -85) "Excellent" else if (rsrpVal >= -100) "Fair" else "Weak",
                        accentColor = rsrpColor
                    )

                    val sinrVal = signal?.sinr?.toIntOrNull() ?: 0
                    val sinrColor = when {
                        sinrVal >= 13 -> Color(0xFF16A34A)
                        sinrVal >= 5 -> Color(0xFFD97706)
                        else -> Color(0xFFDC2626)
                    }
                    BigMetricBox(
                        modifier = Modifier.weight(1f),
                        title = "SINR",
                        value = signal?.sinr ?: "-",
                        unit = "dB",
                        status = if (sinrVal >= 13) "Good" else if (sinrVal >= 5) "Fair" else "Poor",
                        accentColor = sinrColor
                    )
                }
            }
        }

        Text("4G LTE Signals (Live Graph)", fontWeight = FontWeight.Bold, fontSize = 16.sp)

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SignalGraphCard(
                modifier = Modifier.weight(1f),
                title = "RSRP",
                valueText = "${signal?.rsrp ?: "-"}dBm",
                data = rsrpHist,
                minVal = -125f,
                maxVal = -65f,
                lineColor = Color(0xFFD97706)
            )
            SignalGraphCard(
                modifier = Modifier.weight(1f),
                title = "SINR",
                valueText = "${signal?.sinr ?: "-"}dB",
                data = sinrHist,
                minVal = -5f,
                maxVal = 30f,
                lineColor = Color(0xFF16A34A)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SignalGraphCard(
                modifier = Modifier.weight(1f),
                title = "RSRQ",
                valueText = "${signal?.rsrq ?: "-"}dB",
                data = rsrqHist,
                minVal = -20f,
                maxVal = -3f,
                lineColor = Color(0xFF16A34A)
            )
            SignalGraphCard(
                modifier = Modifier.weight(1f),
                title = "RSSI",
                valueText = "${signal?.rssi ?: "-"}dBm",
                data = rssiHist,
                minVal = -110f,
                maxVal = -50f,
                lineColor = Color(0xFF2563EB)
            )
        }
    }
}

@Composable
fun BigMetricBox(
    modifier: Modifier,
    title: String,
    value: String,
    unit: String,
    status: String,
    accentColor: Color
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFFF9FAFB),
        border = BorderStroke(1.dp, Color(0xFFE5E7EB))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(title, color = Color.Gray, fontSize = 12.sp)
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(value, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = accentColor)
                Spacer(Modifier.width(4.dp))
                Text(unit, fontSize = 12.sp, color = Color.Gray, modifier = Modifier.padding(bottom = 4.dp))
            }
            Spacer(Modifier.height(4.dp))
            Text(status, fontSize = 12.sp, color = accentColor, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
fun SignalGraphCard(
    modifier: Modifier,
    title: String,
    valueText: String,
    data: List<Float>,
    minVal: Float,
    maxVal: Float,
    lineColor: Color
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(title, fontSize = 12.sp, color = Color.Gray)
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(lineColor)
                )
            }
            Text(valueText, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = lineColor)
            Spacer(Modifier.height(8.dp))
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
            ) {
                if (data.size > 1) {
                    val path = Path()
                    val stepX = size.width / (data.size - 1)
                    data.forEachIndexed { index, value ->
                        val clamped = value.coerceIn(minVal, maxVal)
                        val ratio = (clamped - minVal) / (maxVal - minVal)
                        val y = size.height - (ratio * size.height)
                        val x = index * stepX
                        if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(
                        path = path,
                        color = lineColor,
                        style = Stroke(width = 5f, cap = StrokeCap.Round)
                    )
                }
            }
        }
    }
}

@Composable
fun RadioScreen(
    isLoggedIn: Boolean,
    password: String,
    onPasswordChange: (String) -> Unit,
    onLogin: () -> Unit,
    onLockBands: (List<Int>) -> Unit
) {
    val commonBands = listOf(1, 3, 5, 7, 8, 20, 28, 38, 40, 41)
    val selectedBands = remember { mutableStateListOf<Int>() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Router Admin Login", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = onPasswordChange,
                    label = { Text("Admin Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onLogin,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isLoggedIn) Color(0xFF16A34A) else Color(0xFF2563EB)
                    )
                ) {
                    Text(if (isLoggedIn) "Logged In (Ready)" else "Login to Router")
                }
            }
        }

        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Column(
