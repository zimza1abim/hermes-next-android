// Material keeps its motion settings internal until 1.5. This file alone reaches for them: when they open up or
// change, it stops compiling and nothing else does. Then drop the suppression.
@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.hermeswebui.android.assistant

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable

/** Sheets, menus and switches come from Material and move like the rest of the app. */
private object HermesMotionScheme : MotionScheme {
    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = Motion.glide()
    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = Motion.quick()
    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = Motion.glide()
    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = Motion.quick()
    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = Motion.quick()
    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = Motion.glide()
}

/** [MaterialTheme] with the app's own [Motion]. */
@Composable
internal fun MaterialThemeInMotion(colors: ColorScheme, shapes: Shapes, typography: Typography, content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = colors, motionScheme = HermesMotionScheme, shapes = shapes, typography = typography, content = content)
