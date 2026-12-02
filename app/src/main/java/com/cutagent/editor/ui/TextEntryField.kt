package com.cutagent.editor.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Stable field/caret while the same panel remeasures for an animated keyboard. */
@Composable internal fun TextEntryField(text: String,onChange: (String)->Unit,requestKeyboard: Boolean,modifier: Modifier=Modifier,maxHeight: Dp=144.dp) {
    val focus=remember {FocusRequester()}
    val bringIntoView=remember {BringIntoViewRequester()}
    val scope=rememberCoroutineScope()
    val keyboard=LocalSoftwareKeyboardController.current
    LaunchedEffect(requestKeyboard) {
        if(requestKeyboard) {withFrameNanos {};focus.requestFocus();keyboard?.show()}
    }
    OutlinedTextField(text,onChange,label={Text("Your text")},minLines=1,maxLines=4,
        keyboardOptions=KeyboardOptions(capitalization=KeyboardCapitalization.Sentences,imeAction=ImeAction.Default),
        modifier=modifier.fillMaxWidth().heightIn(max=maxHeight.coerceAtLeast(56.dp)).focusRequester(focus).bringIntoViewRequester(bringIntoView).onFocusChanged {
            if(it.isFocused) scope.launch {withFrameNanos {};bringIntoView.bringIntoView()}
        })
}
