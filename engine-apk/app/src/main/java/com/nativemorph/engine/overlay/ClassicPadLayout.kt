package com.nativemorph.engine.overlay

import android.content.Context
import android.view.KeyEvent

class ClassicPadLayout(
    context: Context,
    injector: GameInputInjector,
    private val cameraStick: Boolean = false,
    private val webKeys: Boolean = false,
) : TouchLayoutView(context, injector) {
    private val cam = CameraDrag(injector, context)

    override fun onLayoutChanged(w: Int, h: Int) {
        controls.clear()
        cam.bind(w.toFloat(), h.toFloat())
        val m = dp(30f)

        val dR = dp(62f)
        val dCx = m + dR
        val dCy = h * 0.66f
        addControl(
            DPad(
                dCx, dCy, dR,
                if (webKeys) intArrayOf(
                    // browser games read WASD, not the arrow keys
                    KeyEvent.KEYCODE_W,
                    KeyEvent.KEYCODE_S,
                    KeyEvent.KEYCODE_A,
                    KeyEvent.KEYCODE_D,
                ) else intArrayOf(
                    KeyEvent.KEYCODE_DPAD_UP,
                    KeyEvent.KEYCODE_DPAD_DOWN,
                    KeyEvent.KEYCODE_DPAD_LEFT,
                    KeyEvent.KEYCODE_DPAD_RIGHT,
                ),
            )
        )

        val bR = dp(34f)
        val bCx = w - m - dp(64f)
        val bCy = h * 0.68f
        val d = bR * 1.35f + dp(6f)
        addControl(KeyButton(bCx, bCy + d, bR, "A", KeyEvent.KEYCODE_SPACE))
        addControl(KeyButton(bCx + d, bCy, bR, "B", KeyEvent.KEYCODE_E))
        addControl(KeyButton(bCx - d, bCy, bR, "X", KeyEvent.KEYCODE_Q))
        addControl(KeyButton(bCx, bCy - d, bR, "Y", KeyEvent.KEYCODE_F))

        val sR = dp(18f)
        val sCy = dp(40f)
        addControl(KeyButton(w * 0.5f + dp(30f), sCy, sR, "ST", KeyEvent.KEYCODE_ENTER))
        addControl(KeyButton(w * 0.5f - dp(30f), sCy, sR, "SL", KeyEvent.KEYCODE_ESCAPE))

        addControl(Trigger(m + dp(46f), dp(30f), dp(26f), dp(13f), "L", KeyEvent.KEYCODE_SHIFT_LEFT))
        addControl(Trigger(w - m - dp(46f), dp(30f), dp(26f), dp(13f), "R", KeyEvent.KEYCODE_TAB))

        if (cameraStick) {
            val cR = dp(48f)
            val stick = Stick(w - m - dp(12f) - cR, h * 0.34f, cR)
            stick.onVector { dx, dy -> cam.vector(dx, dy) }
            stick.onRelease { cam.release() }
            addControl(stick)
        }
    }
}
