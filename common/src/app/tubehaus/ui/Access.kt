package app.tubehaus.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The system's accessibility switches, kept up to date by the platform (iOS: Settings → Accessibility) */
object Access {
    var reduceMotion by mutableStateOf(false)
    var reduceTransparency by mutableStateOf(false)
    var highContrast by mutableStateOf(false)
}
