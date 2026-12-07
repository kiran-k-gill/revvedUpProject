package com.example.revvedup

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.revvedup.ui.theme.RevvedUpTheme
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

class MainActivity : ComponentActivity(), SensorEventListener {
    private lateinit var sensorManager: SensorManager
    private var accelerometer: Sensor? = null

    var currentAcceleration by mutableStateOf(0f)
    var xVal by mutableStateOf(0f)
    var yVal by mutableStateOf(0f)
    var zVal by mutableStateOf(0f)

    var shakeListener: (() -> Unit)? = null
    private var lastShakeTime: Long = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        setContent {
            RevvedUpTheme(darkTheme = true) {
                var currentUserId by remember { mutableStateOf(FirebaseAuth.getInstance().currentUser?.uid) }
                var currentScreen by remember { mutableStateOf(if (currentUserId != null) "Search" else "Login") }
                var selectedCar by remember { mutableStateOf<CarModel?>(null) }
                var garageList by remember { mutableStateOf<List<String>>(emptyList()) }
                var communityList by remember { mutableStateOf<List<String>>(emptyList()) }
                var highlightedCar by remember { mutableStateOf<String?>(null) }
                val context = applicationContext

                DisposableEffect(currentUserId) {
                    val uid = currentUserId
                    if (uid == null) {
                        garageList = emptyList()
                        onDispose { }
                    } else {
                        val userGarageRef = FirebaseDatabase.getInstance().reference.child("users").child(uid).child("garage")
                        val listener = object : ValueEventListener {
                            override fun onDataChange(snapshot: DataSnapshot) {
                                garageList = snapshot.children.mapNotNull { it.getValue(String::class.java) }
                            }
                            override fun onCancelled(error: DatabaseError) {}
                        }
                        userGarageRef.addValueEventListener(listener)
                        onDispose { userGarageRef.removeEventListener(listener) }
                    }
                }

                DisposableEffect(currentScreen) {
                    if (currentScreen == "Garage") {
                        val publicRef = FirebaseDatabase.getInstance().reference.child("public_builds")
                        val listener = object : ValueEventListener {
                            override fun onDataChange(snapshot: DataSnapshot) {
                                communityList = snapshot.children.mapNotNull { it.getValue(String::class.java) }
                            }
                            override fun onCancelled(error: DatabaseError) {}
                        }
                        publicRef.addValueEventListener(listener)
                        onDispose { publicRef.removeEventListener(listener) }
                    } else {
                        onDispose { }
                    }
                }

                LaunchedEffect(garageList) {
                    shakeListener = {
                        if (garageList.isNotEmpty()) {
                            highlightedCar = garageList.random()
                        }
                    }
                }

                if (currentScreen == "Login") {
                    LoginScreen(
                        onLoginSuccess = {
                            currentUserId = FirebaseAuth.getInstance().currentUser?.uid
                            currentScreen = "Search"
                        },
                        onNavigateToSignUp = { currentScreen = "SignUp" }
                    )
                } else if (currentScreen == "SignUp") {
                    SignUpScreen(
                        onSignUpSuccess = {
                            currentUserId = FirebaseAuth.getInstance().currentUser?.uid
                            currentScreen = "Search"
                        },
                        onBackToLogin = { currentScreen = "Login" }
                    )
                } else if (currentScreen == "Search") {
                    SearchScreen(
                        onCarSelected = { car ->
                            selectedCar = car
                            currentScreen = "Detail"
                        },
                        onNavigateToGarage = { currentScreen = "Garage" },
                        context = context
                    )
                } else if (currentScreen == "Detail") {
                    DetailScreen(
                        car = selectedCar,
                        onNavigateToModification = { currentScreen = "Modification" },
                        onBack = { currentScreen = "Search" }
                    )
                } else if (currentScreen == "Modification") {
                    ModificationScreen(
                        selectedCar = selectedCar,
                        onSaveBuild = { mods, carCost, modCost ->
                            val authId = currentUserId ?: FirebaseAuth.getInstance().currentUser?.uid ?: "guest"
                            val totalCost = carCost + modCost
                            val carName = if (selectedCar != null) "${selectedCar?.year} ${selectedCar?.make} ${selectedCar?.model}" else "Custom Vehicle"
                            val buildText = "$carName | Mods: $mods | Total Investment: \$${"%.2f".format(totalCost)} (Vehicle: \$${"%.2f".format(carCost)}, Mods: \$${"%.2f".format(modCost)})"
                            val publicBuildText = "$carName | Mods: $mods"

                            FirebaseDatabase.getInstance().reference.child("users").child(authId).child("garage").push().setValue(buildText)
                            FirebaseDatabase.getInstance().reference.child("public_builds").push().setValue(publicBuildText)

                            garageList = garageList + buildText
                            currentScreen = "Garage"
                        },
                        onBack = { currentScreen = "Detail" }
                    )
                } else if (currentScreen == "Garage") {
                    var communityBuilds by remember { mutableStateOf<List<String>>(emptyList()) }

                    LaunchedEffect(Unit) {
                        FirebaseDatabase.getInstance().reference.child("public_builds").get().addOnSuccessListener { snapshot ->
                            communityBuilds = snapshot.children.mapNotNull { it.getValue(String::class.java) }
                        }
                    }

                    GarageScreen(
                        garageList = garageList,
                        communityList = communityBuilds,
                        highlightedCar = highlightedCar,
                        onShakeDetected = {
                            if (garageList.isNotEmpty()) {
                                highlightedCar = garageList.random()
                            }
                        },
                        onBack = { currentScreen = "Search" },
                        onLogout = {
                            FirebaseAuth.getInstance().signOut()
                            currentUserId = null
                            garageList = emptyList()
                            communityBuilds = emptyList()
                            highlightedCar = null
                            currentScreen = "Login"
                        }
                    )
                }
            }
        }
    }

    override fun onAccuracyChanged(p0: Sensor?, p1: Int) {}

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type == Sensor.TYPE_ACCELEROMETER) {
            val x = event.values[0]
            val y = event.values[1]
            val z = event.values[2]
            xVal = x
            yVal = y
            zVal = z

            val accelerationVal = sqrt((x * x + y * y + z * z).toDouble()).toFloat()
            currentAcceleration = accelerationVal

            if (accelerationVal > 14.0f) {
                val currentTime = System.currentTimeMillis()
                if (currentTime - lastShakeTime > 1000) {
                    lastShakeTime = currentTime
                    shakeListener?.invoke()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        accelerometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(this)
    }
}

@Composable
fun LoginScreen(onLoginSuccess: () -> Unit, onNavigateToSignUp: () -> Unit) {
    val darkBackground = Color(0xFF121212)
    val autoAccent = Color(0xFF007AFF)
    val textPrimary = Color(0xFFFFFFFF)
    val textSecondary = Color(0xFFA0A0A0)

    val context = LocalContext.current
    val sharedPreferences = remember {
        context.getSharedPreferences("RevvedUpPrefs", Context.MODE_PRIVATE)
    }

    val savedEmail = remember { sharedPreferences.getString("saved_email", "") ?: "" }
    val savedPassword = remember { sharedPreferences.getString("saved_password", "") ?: "" }
    val savedRememberMe = remember { sharedPreferences.getBoolean("saved_remember", false) }

    var email by remember { mutableStateOf(if (savedRememberMe) savedEmail else "") }
    var password by remember { mutableStateOf(if (savedRememberMe) savedPassword else "") }
    var rememberMe by remember { mutableStateOf(savedRememberMe) }
    var errorMessage by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(darkBackground)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = stringResource(R.string.login_title),
            style = MaterialTheme.typography.headlineMedium,
            color = autoAccent,
            modifier = Modifier.padding(bottom = 24.dp)
        )

        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text(stringResource(R.string.email_label), color = textSecondary) },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = autoAccent, unfocusedBorderColor = Color.Gray, focusedTextColor = textPrimary),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(16.dp))

        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text(stringResource(R.string.password_label), color = textSecondary) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = autoAccent, unfocusedBorderColor = Color.Gray, focusedTextColor = textPrimary),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Switch(checked = rememberMe, onCheckedChange = { rememberMe = it }, colors = SwitchDefaults.colors(checkedThumbColor = autoAccent))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.remember_creds), color = textPrimary)
        }

        if (errorMessage.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(errorMessage, color = Color.Red)
        }

        Spacer(modifier = Modifier.height(24.dp))
        Button(
            onClick = {
                FirebaseAuth.getInstance().signInWithEmailAndPassword(email, password)
                    .addOnCompleteListener { task ->
                        if (task.isSuccessful) {
                            val editor = sharedPreferences.edit()
                            if (rememberMe) {
                                editor.putString("saved_email", email)
                                editor.putString("saved_password", password)
                                editor.putBoolean("saved_remember", true)
                            } else {
                                editor.clear()
                            }
                            editor.apply()
                            onLoginSuccess()
                        } else {
                            errorMessage = task.exception?.message ?: "Login failed"
                        }
                    }
            },
            colors = ButtonDefaults.buttonColors(containerColor = autoAccent, contentColor = Color.White),
            modifier = Modifier.fillMaxWidth().height(50.dp)
        ) {
            Text(stringResource(R.string.login_button), fontWeight = FontWeight.Bold)
        }

        Spacer(modifier = Modifier.height(12.dp))
        OutlinedButton(
            onClick = onNavigateToSignUp,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = autoAccent),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.signup_button))
        }
    }
}

@Composable
fun SignUpScreen(onSignUpSuccess: () -> Unit, onBackToLogin: () -> Unit) {
    val darkBackground = Color(0xFF121212)
    val autoAccent = Color(0xFF007AFF)
    val textPrimary = Color(0xFFFFFFFF)
    val textSecondary = Color(0xFFA0A0A0)

    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(darkBackground)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("Create Account", style = MaterialTheme.typography.headlineMedium, color = autoAccent, modifier = Modifier.padding(bottom = 24.dp))
        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text(stringResource(R.string.email_label), color = textSecondary) },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = autoAccent, unfocusedBorderColor = Color.Gray, focusedTextColor = textPrimary),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(16.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text(stringResource(R.string.password_label), color = textSecondary) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = autoAccent, unfocusedBorderColor = Color.Gray, focusedTextColor = textPrimary),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(16.dp))
        OutlinedTextField(
            value = confirmPassword,
            onValueChange = { confirmPassword = it },
            label = { Text("Confirm Password", color = textSecondary) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = autoAccent, unfocusedBorderColor = Color.Gray, focusedTextColor = textPrimary),
            modifier = Modifier.fillMaxWidth()
        )

        if (errorMessage.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(errorMessage, color = Color.Red)
        }
        Spacer(modifier = Modifier.height(24.dp))
        Button(
            onClick = {
                if (email.isBlank()) {
                    errorMessage = "Please enter an email address."
                } else if (password.length < 8) {
                    errorMessage = "Password must be at least 8 characters."
                } else if (password != confirmPassword) {
                    errorMessage = "Passwords do not match!"
                } else {
                    FirebaseAuth.getInstance().createUserWithEmailAndPassword(email, password)
                        .addOnCompleteListener { task ->
                            if (task.isSuccessful) {
                                onSignUpSuccess()
                            } else {
                                errorMessage = task.exception?.message ?: "Sign up failed"
                            }
                        }
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = autoAccent, contentColor = Color.White),
            modifier = Modifier.fillMaxWidth().height(50.dp)
        ) {
            Text(stringResource(R.string.signup_button), fontWeight = FontWeight.Bold)
        }
        Spacer(modifier = Modifier.height(12.dp))
        TextButton(onClick = onBackToLogin) {
            Text("Back to Login", color = textSecondary)
        }
    }
}

@Composable
fun SearchScreen(
    onCarSelected: (CarModel) -> Unit,
    onNavigateToGarage: () -> Unit,
    context: Context
) {
    val darkBackground = Color(0xFF121212)
    val darkCardSurface = Color(0xFF1E1E1E)
    val autoAccent = Color(0xFF007AFF)
    val textPrimary = Color(0xFFFFFFFF)
    val textSecondary = Color(0xFFA0A0A0)

    var make by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var year by remember { mutableStateOf("") }
    var vinInput by remember { mutableStateOf("") }
    var carResults by remember { mutableStateOf<List<CarModel>>(emptyList()) }

    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf("") }
    val isSpecFormValid = make.isNotBlank() && model.isNotBlank() && year.isNotBlank()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(darkBackground)
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(R.string.search_title), style = MaterialTheme.typography.headlineMedium, color = textPrimary)
            Button(
                onClick = onNavigateToGarage,
                colors = ButtonDefaults.buttonColors(containerColor = darkCardSurface, contentColor = autoAccent)
            ) {
                Text(stringResource(R.string.my_garage))
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text("Search by Specs", style = MaterialTheme.typography.titleMedium, color = autoAccent)
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = make,
                    onValueChange = { make = it },
                    label = { Text("Make (e.g., Toyota)", color = textSecondary) },
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = autoAccent, unfocusedBorderColor = Color.Gray, focusedTextColor = textPrimary),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("Model (e.g., Supra)", color = textSecondary) },
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = autoAccent, unfocusedBorderColor = Color.Gray, focusedTextColor = textPrimary),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = year,
                    onValueChange = { year = it },
                    label = { Text("Year (e.g., 2021)", color = textSecondary) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = autoAccent, unfocusedBorderColor = Color.Gray, focusedTextColor = textPrimary),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = {
                        if (!isSpecFormValid) {
                            errorMessage = "Please fill in Make, Model, and Year."
                            return@Button
                        }
                        errorMessage = ""
                        isLoading = true
                        CoroutineScope(Dispatchers.IO).launch {
                            try {
                                val apiKey = context.getString(R.string.cars_api_key)
                                val carManager = CarManager()
                                val results = carManager.retrieveCars(make, model, year.toIntOrNull(), apiKey)
                                withContext(Dispatchers.Main) {
                                    carResults = results
                                    isLoading = false
                                    if (results.isEmpty()) {
                                        errorMessage = "No results found. Check the make, model and year."
                                    }
                                }
                            } catch (e: Exception) {
                                withContext(Dispatchers.Main) {
                                    isLoading = false
                                    errorMessage = "Search failed: ${e.message}"
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = autoAccent, contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Text("Search by Specs", fontWeight = FontWeight.Bold)
                }
            }
            item {
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = Color.DarkGray)
            }
            item {
                Text("Search by VIN", style = MaterialTheme.typography.titleMedium, color = autoAccent)
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = vinInput,
                    onValueChange = { vinInput = it },
                    label = { Text("Enter 17-digit VIN", color = textSecondary) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = autoAccent, unfocusedBorderColor = Color.Gray, focusedTextColor = textPrimary),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = {
                        if (vinInput.isBlank()) {
                            errorMessage = "Please enter a VIN."
                            return@Button
                        }
                        errorMessage = ""
                        isLoading = true
                        CoroutineScope(Dispatchers.IO).launch {
                            try {
                                val apiKey = context.getString(R.string.cars_api_key)
                                val carManager = CarManager()
                                val results = carManager.searchByVin(vinInput, apiKey)
                                withContext(Dispatchers.Main) {
                                    carResults = results
                                    isLoading = false
                                }
                            } catch (e: Exception) {
                                withContext(Dispatchers.Main) {
                                    isLoading = false
                                    errorMessage = "VIN decoding failed. Please check the VIN."
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = autoAccent, contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Text("Decode VIN", fontWeight = FontWeight.Bold)
                }
            }
            if (errorMessage.isNotEmpty()) {
                item {
                    Text(errorMessage, color = Color.Red, style = MaterialTheme.typography.bodySmall)
                }
            }
            item {
                Spacer(modifier = Modifier.height(8.dp))
            }
            if (isLoading) {
                item {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = autoAccent)
                    }
                }
            } else {
                items(carResults) { car ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onCarSelected(car) },
                        colors = CardDefaults.cardColors(containerColor = darkCardSurface)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("${car.year} ${car.make} ${car.model}", style = MaterialTheme.typography.titleMedium, color = textPrimary)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                if (car.trimName.isNotEmpty()) car.trimName else "Fuel: ${car.fuel_type ?: "N/A"} | Trans: ${car.transmission ?: "N/A"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = textSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DetailScreen(
    car: CarModel?,
    onNavigateToModification: () -> Unit,
    onBack: () -> Unit
) {
    val darkBackground = Color(0xFF121212)
    val darkCardSurface = Color(0xFF1E1E1E)
    val autoAccent = Color(0xFF007AFF)
    val textPrimary = Color(0xFFFFFFFF)
    val textSecondary = Color(0xFFA0A0A0)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(darkBackground)
            .padding(24.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = onBack,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = autoAccent),
                modifier = Modifier.padding(bottom = 16.dp)
            ) {
                Text("Back to Search")
            }

            Text(
                text = "VEHICLE SPECIFICATIONS",
                style = MaterialTheme.typography.headlineMedium,
                color = textPrimary
            )

            Spacer(modifier = Modifier.height(20.dp))

            if (car != null) {
                val specs = listOfNotNull(
                    "Make" to car.make,
                    "Model" to car.model,
                    "Year" to car.year.toString(),
                    if (car.trimName.isNotEmpty()) "Generation" to car.trimName else null,
                    car.transmission?.let { "Transmission" to it },
                    car.fuel_type?.let { "Fuel Type" to it }
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = darkCardSurface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "${car.year} ${car.make.uppercase()} ${car.model.uppercase()}",
                            style = MaterialTheme.typography.titleLarge,
                            color = autoAccent,
                            fontWeight = FontWeight.Bold
                        )
                        HorizontalDivider(color = Color.DarkGray)

                        specs.forEach { (label, value) ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(text = label, color = textSecondary, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = value,
                                    color = textPrimary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                    modifier = Modifier.weight(1f).padding(start = 16.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = "No vehicle selected.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.Red
                )
            }
        }

        Button(
            onClick = onNavigateToModification,
            enabled = car != null,
            colors = ButtonDefaults.buttonColors(containerColor = autoAccent, contentColor = Color.White),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
        ) {
            Text("Proceed to Modifications", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun ModificationScreen(
    selectedCar: CarModel?,
    onSaveBuild: (mods: String, carCost: Double, modCost: Double) -> Unit,
    onBack: () -> Unit
) {
    val darkBackground = Color(0xFF121212)
    val darkCardSurface = Color(0xFF1E1E1E)
    val autoAccent = Color(0xFF007AFF)
    val textPrimary = Color(0xFFFFFFFF)
    val textSecondary = Color(0xFFA0A0A0)

    val presetMods = listOf("Turbo", "Cold Air Intake", "Exhaust", "ECU Tune", "Suspension", "Brakes")
    val selectedMods = remember { mutableStateListOf<String>() }
    var customModInput by remember { mutableStateOf("") }
    var vehiclePriceInput by remember { mutableStateOf("") }
    var modCostInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(darkBackground)
            .padding(24.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = onBack,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = autoAccent),
                modifier = Modifier.padding(bottom = 16.dp)
            ) {
                Text("Back")
            }

            Text(
                text = "Customize & Track Cost",
                style = MaterialTheme.typography.headlineMedium,
                color = textPrimary
            )

            if (selectedCar != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Modifying: ${selectedCar.year} ${selectedCar.make} ${selectedCar.model}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = autoAccent
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "Select Popular Modifications:",
                style = MaterialTheme.typography.titleSmall,
                color = autoAccent
            )

            Spacer(modifier = Modifier.height(12.dp))

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                items(presetMods) { mod ->
                    val isSelected = selectedMods.contains(mod)
                    Card(
                        colors = CardDefaults.cardColors(containerColor = darkCardSurface),
                        modifier = Modifier.clickable {
                            if (isSelected) {
                                selectedMods.remove(mod)
                            } else {
                                selectedMods.add(mod)
                            }
                        }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(end = 12.dp, top = 2.dp, bottom = 2.dp)
                        ) {
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = { checked ->
                                    if (checked) {
                                        selectedMods.add(mod)
                                    } else {
                                        selectedMods.remove(mod)
                                    }
                                },
                                colors = CheckboxDefaults.colors(checkedColor = autoAccent, uncheckedColor = Color.Gray)
                            )
                            Text(mod, color = textPrimary, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = customModInput,
                onValueChange = { customModInput = it },
                label = { Text("Other custom ideas", color = textSecondary) },
                placeholder = { Text("e.g. Carbon Fiber Hood", color = Color.Gray) },
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = autoAccent, unfocusedBorderColor = Color.Gray, focusedTextColor = textPrimary),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "Cost Tracker:",
                style = MaterialTheme.typography.titleSmall,
                color = autoAccent
            )

            Spacer(modifier = Modifier.height(8.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = vehiclePriceInput,
                    onValueChange = { vehiclePriceInput = it },
                    label = { Text("Vehicle Price ($)", color = textSecondary) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = autoAccent, unfocusedBorderColor = Color.Gray, focusedTextColor = textPrimary),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = modCostInput,
                    onValueChange = { modCostInput = it },
                    label = { Text("Mods Cost ($)", color = textSecondary) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = autoAccent, unfocusedBorderColor = Color.Gray, focusedTextColor = textPrimary),
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Button(
            onClick = {
                val combinedMods = mutableListOf<String>()
                combinedMods.addAll(selectedMods)
                if (customModInput.isNotBlank()) {
                    combinedMods.add(customModInput.trim())
                }
                val finalModString = if (combinedMods.isNotEmpty()) {
                    combinedMods.joinToString(", ")
                } else {
                    "No Modifications"
                }
                val carCost = vehiclePriceInput.toDoubleOrNull() ?: 0.0
                val modCost = modCostInput.toDoubleOrNull() ?: 0.0

                onSaveBuild(finalModString, carCost, modCost)
            },
            colors = ButtonDefaults.buttonColors(containerColor = autoAccent, contentColor = Color.White),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
        ) {
            Text("Save Build to Garage", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun GarageScreen(
    garageList: List<String>,
    communityList: List<String>,
    highlightedCar: String?,
    onShakeDetected: () -> Unit,
    onBack: () -> Unit,
    onLogout: () -> Unit
) {
    val darkBackground = Color(0xFF121212)
    val darkCardSurface = Color(0xFF1E1E1E)
    val autoAccent = Color(0xFF007AFF)
    val textPrimary = Color(0xFFFFFFFF)

    var activeTab by remember { mutableStateOf("MyGarage") }

    var totalVehicleCost = 0.0
    var totalModCost = 0.0

    if (activeTab == "MyGarage") {
        garageList.forEach { build ->
            val vehicleStr = build.substringAfter("Vehicle: \$", "").substringBefore(",")
            val modStr = build.substringAfter("Mods: \$", "").substringBefore(")")

            val vehicleCost = vehicleStr.replace(",", "").toDoubleOrNull() ?: 0.0
            val modCost = modStr.replace(",", "").toDoubleOrNull() ?: 0.0

            totalVehicleCost += vehicleCost
            totalModCost += modCost
        }
    }
    val totalGarageValue = totalVehicleCost + totalModCost

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(darkBackground)
            .padding(24.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onBack,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = autoAccent)
            ) {
                Text("Back to Search")
            }
            TextButton(onClick = onLogout) {
                Text("Log Out", color = Color.Red)
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = stringResource(R.string.my_garage),
            style = MaterialTheme.typography.headlineMedium,
            color = textPrimary
        )

        Spacer(modifier = Modifier.height(16.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { activeTab = "MyGarage" },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (activeTab == "MyGarage") autoAccent else darkCardSurface,
                    contentColor = if (activeTab == "MyGarage") Color.White else textPrimary
                ),
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.my_garage))
            }
            Button(
                onClick = { activeTab = "Community" },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (activeTab == "Community") autoAccent else darkCardSurface,
                    contentColor = if (activeTab == "Community") Color.White else textPrimary
                ),
                modifier = Modifier.weight(1f)
            ) {
                Text("Community Builds")
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        if (activeTab == "MyGarage" && garageList.isNotEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = darkCardSurface),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "TOTAL GARAGE INVESTMENT",
                        style = MaterialTheme.typography.labelSmall,
                        color = autoAccent,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "\$${"%,.2f".format(totalGarageValue)}",
                        style = MaterialTheme.typography.headlineLarge,
                        color = textPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = Color.DarkGray)
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("Vehicles Cost", style = MaterialTheme.typography.labelSmall, color = Color(0xFFA0A0A0))
                            Text("\$${"%,.2f".format(totalVehicleCost)}", style = MaterialTheme.typography.bodyMedium, color = textPrimary, fontWeight = FontWeight.SemiBold)
                        }
                        Column {
                            Text("Mods Invested", style = MaterialTheme.typography.labelSmall, color = Color(0xFFA0A0A0))
                            Text("\$${"%,.2f".format(totalModCost)}", style = MaterialTheme.typography.bodyMedium, color = autoAccent, fontWeight = FontWeight.SemiBold)
                        }
                        Column {
                            Text("Vehicle Count", style = MaterialTheme.typography.labelSmall, color = Color(0xFFA0A0A0))
                            Text("${garageList.size}", style = MaterialTheme.typography.bodyMedium, color = textPrimary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        if (activeTab == "MyGarage") {
            Card(
                colors = CardDefaults.cardColors(containerColor = darkCardSurface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Shake your phone to randomly highlight a vehicle build!",
                    style = MaterialTheme.typography.bodyMedium,
                    color = autoAccent,
                    modifier = Modifier.padding(16.dp)
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
        }

        if (highlightedCar != null && activeTab == "MyGarage") {
            Card(
                colors = CardDefaults.cardColors(containerColor = autoAccent),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "HIGHLIGHTED BUILD:",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = highlightedCar,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                }
            }
        }

        val displayList = if (activeTab == "MyGarage") garageList else communityList

        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(displayList) { buildText ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = darkCardSurface)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = buildText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = textPrimary
                        )
                    }
                }
            }
        }
    }
}