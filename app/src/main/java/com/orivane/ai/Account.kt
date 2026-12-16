package com.orivane.ai

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.security.MessageDigest
import java.util.UUID

object Account {
    private fun prefs(c: Context) = c.getSharedPreferences("account", Context.MODE_PRIVATE)

    fun name(c: Context): String = prefs(c).getString("name", "") ?: ""
    fun setName(c: Context, name: String) = prefs(c).edit().putString("name", name).apply()
    fun hasPin(c: Context): Boolean = prefs(c).getString("pin", null) != null

    private fun hash(salt: String, pin: String): String =
        MessageDigest.getInstance("SHA-256").digest((salt + pin).toByteArray())
            .joinToString("") { "%02x".format(it) }

    fun setPin(c: Context, pin: String) {
        val salt = UUID.randomUUID().toString()
        prefs(c).edit().putString("salt", salt).putString("pin", hash(salt, pin)).apply()
    }

    fun clearPin(c: Context) = prefs(c).edit().remove("pin").remove("salt").apply()

    fun checkPin(c: Context, pin: String): Boolean =
        hash(prefs(c).getString("salt", "") ?: "", pin) == prefs(c).getString("pin", null)
}

@Composable
fun AccountScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    var name by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Image(painterResource(R.drawable.ic_logo), "Orivane logo", Modifier.size(80.dp))
        Text("Create your Orivane account", fontSize = 26.sp)
        Text("This account lives only on this device. Nothing is sent to any server.")
        OutlinedTextField(name, { name = it.take(30) }, singleLine = true, label = { Text("Your name") })
        OutlinedTextField(
            pin, { pin = it.filter { c -> c.isDigit() }.take(4) }, singleLine = true,
            label = { Text("4-digit PIN (optional)") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
        )
        Text("A PIN is a simple lock. It isn't strong protection.", fontSize = 12.sp)
        Button(
            enabled = name.isNotBlank() && (pin.isEmpty() || pin.length == 4),
            onClick = {
                Account.setName(context, name.trim())
                if (pin.length == 4) Account.setPin(context, pin)
                onDone()
            }
        ) { Text("Create account") }
    }
}

@Composable
fun LockScreen(name: String, onUnlock: () -> Unit) {
    val context = LocalContext.current
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Image(painterResource(R.drawable.ic_logo), "Orivane logo", Modifier.size(80.dp))
        Text("Welcome back, $name", fontSize = 26.sp)
        OutlinedTextField(
            pin, { pin = it.filter { c -> c.isDigit() }.take(4); wrong = false }, singleLine = true,
            label = { Text("PIN") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
        )
        if (wrong) Text("Wrong PIN.")
        Button(
            enabled = pin.length == 4,
            onClick = { if (Account.checkPin(context, pin)) onUnlock() else { wrong = true; pin = "" } }
        ) { Text("Unlock") }
    }
}
