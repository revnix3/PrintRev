package com.printrev.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.printrev.app.R

@Composable
fun TranslateScreen(vm: AppViewModel, onClose: () -> Unit) {
    SubPage(stringResource(R.string.tr_title), onClose) { }
}
