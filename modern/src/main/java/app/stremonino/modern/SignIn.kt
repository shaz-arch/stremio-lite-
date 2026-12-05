package app.stremonino.modern

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.stremiolite.Http
import app.stremiolite.Stremio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Signing in with your Stremio account: a code to approve on another device, or email and password. */
@Composable
fun SignInScreen(tv: Boolean, doneIn: () -> Unit) {
    val act = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    // Already on this device as another profile: go to that one instead of making a second copy.
    val done: () -> Unit = {
        val dup = Profiles.sameAccount(Account.email, Account.authKey.orEmpty())
        if (dup != null && act != null) {
            val extra = Account.authKey
            if (extra != null) ModernPlatform.async({ runCatching { Stremio.logout(extra) } }) {}
            Profiles.useExisting(act, dup.id)
        } else doneIn()
    }
    var code by remember { mutableStateOf("") }
    var codeNote by remember { mutableStateOf("Getting a code…") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    // The code: approve it at link.stremio.com while signed in to Stremio there.
    LaunchedEffect(Unit) {
        val c = runCatching { withContext(Dispatchers.IO) { Stremio.linkCreate() } }.getOrNull()
        if (c == null) {
            codeNote = "Couldn't get a code. Use email and password instead."
            return@LaunchedEffect
        }
        code = c.code
        codeNote = "Waiting for you to approve it…"
        repeat(200) {
            delay(3000)
            val key = runCatching { withContext(Dispatchers.IO) { Stremio.linkRead(c.code) } }.getOrNull()
            if (key != null) {
                val mail = runCatching { withContext(Dispatchers.IO) { Stremio.userEmail(key) } }.getOrDefault("")
                Account.signedIn(key, mail)
                done()
                return@LaunchedEffect
            }
        }
        codeNote = "The code ran out. Come back to this screen for a new one."
    }

    var creating by remember { mutableStateOf(false) }
    var agreed by remember { mutableStateOf(false) }

    /** A new free Stremio account (after agreeing to Stremio's terms), signed straight in. */
    fun create() {
        val mail = email.trim()
        when {
            busy -> return
            !agreed -> { note = "Tick that you agree to Stremio's Terms of Service and Privacy Policy first."; return }
            !mail.contains('@') -> { note = "Type the email for the new account."; return }
            password.length < 6 -> { note = "Choose a password of 6 or more characters."; return }
        }
        busy = true
        note = "Creating your Stremio account…"
        ModernPlatform.async({ Stremio.register(mail, password) }) { r ->
            busy = false
            r.onSuccess { key -> Account.signedIn(key, mail); done() }
                .onFailure { e -> note = "Couldn't create it: " + (if (e is Stremio.ApiError) e.message else Http.describe(e)) }
        }
    }

    fun login() {
        if (busy || email.isBlank() || password.isEmpty()) return
        busy = true
        note = "Signing in…"
        val mail = email.trim()
        ModernPlatform.async({
            val key = Stremio.login(mail, password)
            key to (runCatching { Stremio.userEmail(key) }.getOrNull() ?: mail)
        }) { r ->
            busy = false
            r.onSuccess { (key, m) -> Account.signedIn(key, m); done() }
                .onFailure { e -> note = "Couldn't sign in: " + (if (e is Stremio.ApiError) e.message else Http.describe(e)) }
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Ink.text, unfocusedTextColor = Ink.text,
        focusedBorderColor = Ink.amber, unfocusedBorderColor = Ink.line,
        focusedLabelColor = Ink.amber, unfocusedLabelColor = Ink.dim, cursorColor = Ink.amber,
    )
    Box(Modifier.fillMaxSize().background(Ink.ground), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().statusBarsPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = if (tv) 48.dp else 32.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Text("Stremonino", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.display, color = Ink.text)
            if (Profiles.canCancel()) {
                // Adding a profile: its own Stremio account (a child's, a partner's…).
                Text("Add a profile: sign in with that person's Stremio account. It gets its own add-ons, Basket and history.",
                    fontFamily = Body, fontSize = T.body, color = Ink.dim)
                val act = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
                // Back to a profile that's signed in (this unfinished one is dropped).
                Profiles.signedInOthers().forEach { p -> Button("Back to ${p.name}", Modifier.fillMaxWidth()) { act?.let { Profiles.leaveNew(it, p.id) } } }
            } else Text("Sign in with your Stremio account: the same one Classic uses.", fontFamily = Body, fontSize = T.body, color = Ink.dim)

            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Ink.raised)
                    .border(1.dp, Ink.line, RoundedCornerShape(14.dp)).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("WITH A CODE", fontFamily = Mono, fontSize = T.small, color = Ink.amber)
                Text("On your phone or computer, open link.stremio.com and enter:", fontFamily = Body, fontSize = T.body, color = Ink.text)
                Text(code.ifEmpty { "· · · ·" }, fontFamily = Mono, fontWeight = FontWeight.Medium, fontSize = 40.sp, color = Ink.amber)
                Text(codeNote, fontFamily = Body, fontSize = T.label, color = Ink.dim)
            }

            Text("OR WITH EMAIL AND PASSWORD", fontFamily = Mono, fontSize = T.small, color = Ink.amber)
            OutlinedTextField(
                value = email, onValueChange = { email = it }, label = { Text("Email") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = password, onValueChange = { password = it }, label = { Text("Password") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )
            if (!creating) {
                Button(if (busy) "Signing in…" else "Sign in", Modifier.fillMaxWidth(), primary = true) { login() }
                Text("NEW TO STREMIO?", fontFamily = Mono, fontSize = T.small, color = Ink.amber)
                Button("Create a free Stremio account", Modifier.fillMaxWidth()) { creating = true; note = "" }
            } else {
                Text("A free Stremio account keeps your add-ons, library and watched marks, and works in Stremio's own apps too. " +
                    "Type the email and a password (6+ characters) above.", fontFamily = Body, fontSize = T.body, color = Ink.dim)
                Button((if (agreed) "✓ " else "☐ ") + "I agree to Stremio's Terms of Service (stremio.com/tos) and Privacy Policy (stremio.com/privacy)",
                    Modifier.fillMaxWidth()) { agreed = !agreed }
                Button(if (busy) "Creating…" else "Create the account", Modifier.fillMaxWidth(), primary = true) { create() }
                Button("I already have one: sign in", Modifier.fillMaxWidth()) { creating = false; note = "" }
            }
            if (note.isNotEmpty()) Text(note, fontFamily = Body, fontSize = T.label, color = Ink.dim)
        }
    }
}
