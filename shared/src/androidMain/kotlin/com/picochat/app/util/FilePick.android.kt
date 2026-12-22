package com.picochat.app.util

import androidx.activity.ComponentActivity
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.dialogs.init

/** Lets the file dialogs open from this activity. Call it in onCreate. */
fun ComponentActivity.registerFileDialogs() = FileKit.init(this)
