package app.pouchwise.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import kotlin.math.sqrt

/** Distance between two colours in OKLab; about 0.1 and more tells them apart at a glance. */
internal fun oklabDistance(x: Color, y: Color): Float {
    val (l1, a1, b1) = x.convert(ColorSpaces.Oklab)
    val (l2, a2, b2) = y.convert(ColorSpaces.Oklab)
    return sqrt((l1 - l2) * (l1 - l2) + (a1 - a2) * (a1 - a2) + (b1 - b2) * (b1 - b2))
}

/** How far a colour is from grey in OKLab. */
internal fun oklabChroma(c: Color): Float {
    val (_, a, b) = c.convert(ColorSpaces.Oklab)
    return sqrt(a * a + b * b)
}
