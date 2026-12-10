package com.cutagent.editor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.cutagent.editor.EditorViewModel
import com.cutagent.editor.captions.CaptionConfig

/** Keys deliberately use remember, never rememberSaveable / Activity saved-state bundles. */
@Composable internal fun CaptionSettingsDialog(vm: EditorViewModel,onClose: ()->Unit) {
    var preferred by remember {mutableStateOf(vm.captionConfig.preferred)}
    var groq by remember {mutableStateOf(vm.captionConfig.groqKey)}
    var advanced by remember {mutableStateOf(vm.captionConfig.preferred in listOf("hosted","openai"))}
    var url by remember {mutableStateOf(vm.captionConfig.hostedUrl)}
    var token by remember {mutableStateOf(vm.captionConfig.hostedToken)}
    var openAi by remember {mutableStateOf(vm.captionConfig.openAiKey)}
    var gemini by remember {mutableStateOf(vm.captionConfig.geminiKey)}
    var model by remember {mutableStateOf(vm.captionConfig.geminiModel)}
    var backup by remember {mutableStateOf(vm.captionConfig.geminiBackup)}
    var wordTiming by remember {mutableStateOf(vm.captionConfig.wordTiming)}
    var validation by remember {mutableStateOf<String?>(null)}
    Dialog(onDismissRequest=onClose,properties=DialogProperties(usePlatformDefaultWidth=false,securePolicy=SecureFlagPolicy.SecureOn)) {
        Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Text("Caption settings",style=MaterialTheme.typography.titleLarge,modifier=Modifier.weight(1f))
                TextButton(onClick=onClose) {Text("Close")}
            }
            Text("Personal API keys are encrypted using Android Keystore and kept out of projects, backups and APKs. Leave an unused provider blank.",fontSize=12.sp,color=Muted)
            Choice("Preferred service",listOf("auto","groq","gemini","hosted","openai"),preferred,{preferred=it;if(it in listOf("hosted","openai")) advanced=true})
            Text("Auto uses Groq first, then a configured hosted server, otherwise Gemini. OpenAI is used only when explicitly selected. Gemini is the only runtime backup.",fontSize=12.sp,color=Muted)
            Text("Groq · recommended",style=MaterialTheme.typography.titleMedium)
            SecretField("Groq API key",groq,{groq=it.trim()})
            Text("Uses whisper-large-v3 for English translation and phrase timestamps. Groq's free plan has rate/audio limits; your account's limits and billing apply. Groq is separate from Grok.",fontSize=11.sp,color=Muted)
            Toggle("Sync highlighted words to speech",wordTiming,{wordTiming=it})
            Text("Sends the same audio once more to your Whisper service (Groq, hosted or OpenAI) for word timestamps, so the highlighted word follows the voice and skips pauses. Doubles requests and, for OpenAI, cost. Gemini cannot time words; its captions use estimated timing.",fontSize=11.sp,color=Muted)
            Text("Gemini backup",style=MaterialTheme.typography.titleMedium)
            SecretField("Gemini API key",gemini,{gemini=it.trim()})
            OutlinedTextField(model,{model=it.trim()},label={Text("Audio-capable Gemini model ID")},singleLine=true,modifier=Modifier.fillMaxWidth())
            Toggle("Use Gemini if the primary service fails",backup,{backup=it})
            Text("Gemini needs its own API key. Free-tier availability and quotas depend on your account/model; a billing-enabled key may incur charges. Audio is sent to Gemini when selected or when backup is used.",fontSize=11.sp,color=Muted)
            TextButton(onClick={advanced=!advanced}) {Text(if(advanced) "Hide hosted/OpenAI settings" else "Hosted server / OpenAI settings")}
            if(advanced) {
            Text("Your hosted Whisper",style=MaterialTheme.typography.titleMedium)
            OutlinedTextField(url,{url=it.trim()},label={Text("Full HTTPS translation endpoint")},placeholder={Text("https://your-server/v1/audio/translations")},singleLine=true,modifier=Modifier.fillMaxWidth())
            SecretField("Server access token",token,{token=it.trim()})
            Text("Use the supplied server or an endpoint that accepts OpenAI-style multipart audio and returns verbose_json segments. A URL alone does not host the model. Word sync uses the matching …/audio/transcriptions endpoint.",fontSize=11.sp,color=Muted)
            Text("OpenAI Whisper",style=MaterialTheme.typography.titleMedium)
            SecretField("OpenAI API key",openAi,{openAi=it.trim()})
            Text("whisper-1 · $0.006 per audio minute. Only called when its key is configured and selected by the routing above.",fontSize=11.sp,color=Muted)
            }
            validation?.let {Text(it,color=MaterialTheme.colorScheme.error,fontSize=12.sp)}
            Button(onClick={
                val config=CaptionConfig(preferred=preferred,hostedUrl=url,hostedToken=token,openAiKey=openAi,geminiKey=gemini,
                    geminiModel=model,geminiBackup=backup,groqKey=groq,wordTiming=wordTiming)
                val checked=runCatching {config.validate()}
                if(checked.isFailure) validation=checked.exceptionOrNull()?.message else {vm.saveCaptionConfig(config);onClose()}
            },enabled=!vm.busy && vm.captionSettingsReady,modifier=Modifier.fillMaxWidth()) {Text("Save caption settings")}
            TextButton(onClick={vm.clearCaptionCache()},enabled=!vm.busy) {Text("Clear cached recognition results")}
            Text("Clear the cache after changing the model behind the same hosted URL, or to request fresh recognition. Saved caption text and its edits are preserved.",fontSize=11.sp,color=Muted)
        }
    }
}

@Composable private fun SecretField(label: String,value: String,onValue: (String)->Unit) {
    OutlinedTextField(value,onValue,label={Text(label)},singleLine=true,visualTransformation=PasswordVisualTransformation(),
        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),modifier=Modifier.fillMaxWidth())
}
