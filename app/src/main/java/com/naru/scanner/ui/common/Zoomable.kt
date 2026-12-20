package com.naru.scanner.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch

/** زوم + سحب لعنصر واحد (صورة). لما مش متكبّر، السحب بصباع واحد بيروح للـ Pager. */
@Stable
class ZoomState(val maxScale: Float = 6f) {
    var scale by mutableFloatStateOf(1f)
    var tx by mutableFloatStateOf(0f)
    var ty by mutableFloatStateOf(0f)
    var size = IntSize.Zero

    fun clamp() {
        val mx = size.width * (scale - 1f) / 2f
        val my = size.height * (scale - 1f) / 2f
        tx = tx.coerceIn(-mx, mx)
        ty = ty.coerceIn(-my, my)
    }

    /** زوم حوالين نقطة (بإحداثيات العنصر). */
    fun zoomAt(k: Float, c: Offset) {
        val s1 = (scale * k).coerceIn(1f, maxScale)
        val kk = s1 / scale
        val cx = c.x - size.width / 2f
        val cy = c.y - size.height / 2f
        tx = cx - (cx - tx) * kk
        ty = cy - (cy - ty) * kk
        scale = s1
        clamp()
    }

    fun reset() { scale = 1f; tx = 0f; ty = 0f }
}

fun Modifier.zoomable(state: ZoomState, onTap: (() -> Unit)? = null): Modifier = composed {
    val scope = rememberCoroutineScope()
    val anim = remember { Animatable(1f) }
    this
        .onSizeChanged { state.size = it }
        .pointerInput(state) {
            var lastTap = 0L
            var lastPos = Offset.Zero
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                var multi = false
                var moved = false
                var lastC = Offset.Zero
                var lastSpan = 0f
                var last = down.position
                do {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    val pressed = ev.changes.filter { it.pressed }
                    if (pressed.size >= 2) {
                        val c = pressed.fold(Offset.Zero) { a, ch -> a + ch.position } / pressed.size.toFloat()
                        val span = pressed.sumOf { (it.position - c).getDistance().toDouble() }.toFloat() / pressed.size
                        if (multi && lastSpan > 1f && span > 1f) {
                            state.zoomAt(span / lastSpan, c)
                            state.tx += c.x - lastC.x
                            state.ty += c.y - lastC.y
                            state.clamp()
                        }
                        multi = true
                        lastC = c
                        lastSpan = span
                        moved = true
                        ev.changes.forEach { it.consume() }
                    } else if (pressed.size == 1) {
                        val p = pressed[0].position
                        if ((p - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                        if (state.scale > 1.01f && !multi) {
                            state.tx += p.x - last.x
                            state.ty += p.y - last.y
                            state.clamp()
                            pressed[0].consume()
                        }
                        last = p
                    }
                } while (ev.changes.any { it.pressed })
                if (state.scale < 1.02f) state.reset()
                if (!moved) {
                    val now = System.currentTimeMillis()
                    if (now - lastTap < 300 && (down.position - lastPos).getDistance() < 80f) {
                        lastTap = 0L
                        val target = if (state.scale > 1.05f) 1f else 2.5f
                        val from = state.scale
                        val c = down.position
                        scope.launch {
                            anim.snapTo(0f)
                            val t0x = state.tx; val t0y = state.ty
                            anim.animateTo(1f, tween(240)) {
                                val sNow = from + (target - from) * value
                                if (target == 1f) {
                                    state.scale = sNow
                                    state.tx = t0x * (1f - value)
                                    state.ty = t0y * (1f - value)
                                } else {
                                    state.zoomAt(sNow / state.scale, c)
                                }
                            }
                            if (target == 1f) state.reset()
                        }
                    } else {
                        lastTap = now
                        lastPos = down.position
                        onTap?.invoke()
                    }
                }
            }
        }
        .graphicsLayer {
            scaleX = state.scale
            scaleY = state.scale
            translationX = state.tx
            translationY = state.ty
        }
}
