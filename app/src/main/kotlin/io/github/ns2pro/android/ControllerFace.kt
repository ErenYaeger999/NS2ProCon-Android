package io.github.ns2pro.android

import android.graphics.*
import android.graphics.Canvas as NativeCanvas
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.graphics.PathParser
import androidx.core.graphics.withSave
import io.github.ns2pro.protocol.Frame
import io.github.ns2pro.protocol.Grip
import io.github.ns2pro.protocol.Stick
import io.github.ns2pro.protocol.Target
import io.github.ns2pro.protocol.specials

// Port of NS2Pro.App/Controls/{ControllerFaceView,Switch2Mark}.cs,
// Copyright (c) 2026 ErenYaeger999 and NS2ProCon contributors, MIT.
// Paths retain the Windows viewbox, including its 70-unit front panel offset.
private object Shapes {
    private fun parse(data: String) = PathParser.createPathFromPathData(data).apply {
        fillType = Path.FillType.EVEN_ODD
    }
    val joyBody = parse("M 288 106 Q 306 106 306 125 L 306 866 Q 306 891 282 891 L 194 891 C 74 891 13 803 13 696 L 13 307 C 13 185 86 106 201 106 Z")
    val joyShoulder = parse("M 26 260 C 25 139 113 74 211 74 L 261 74 Q 286 74 286 108 L 248 140 Z")
    val L = parse("M 146 111 C 167 61 230 28 305 26 C 339 26 360 43 377 61 L 352 101 Z")
    val R = parse("M 599 61 C 616 43 637 26 671 26 C 746 28 809 61 830 111 L 624 101 Z")
    val shell = parse("M 147 101 C 185 63 273 39 381 42 L 594 42 C 702 39 790 63 828 101 C 865 149 883 280 899 398 L 925 534 C 938 607 911 666 865 672 C 823 678 790 639 759 586 L 713 506 C 705 491 691 486 670 486 L 305 486 C 284 486 270 491 262 506 L 216 586 C 185 639 152 678 110 672 C 64 666 37 607 50 534 L 76 398 C 92 280 110 149 147 101 Z")
    val panel = parse("M 158 112 C 220 72 340 64 488 65 C 636 64 756 72 818 112 C 853 179 864 298 840 373 C 822 430 785 460 728 461 L 248 461 C 191 460 154 430 136 373 C 112 298 123 179 158 112 Z")
    val home = parse("M 16 1 L 32 15 L 29 18 L 27 16 V 31 H 20 V 23 H 12 V 31 H 5 V 16 L 3 18 L 0 15 Z")
    val dpad = parse("M 338 280 Q 338 274 344 274 L 375 274 Q 381 274 381 280 L 381 318 L 420 318 Q 426 318 426 324 L 426 355 Q 426 361 420 361 L 381 361 L 381 400 Q 381 406 375 406 L 344 406 Q 338 406 338 400 L 338 361 L 299 361 Q 293 361 293 355 L 293 324 Q 293 318 299 318 L 338 318 Z")
    val up = parse("M 342 278 L 377 278 L 377 321 L 342 321 Z")
    val down = parse("M 342 358 L 377 358 L 377 402 L 342 402 Z")
    val left = parse("M 297 322 L 340 322 L 340 357 L 297 357 Z")
    val right = parse("M 379 322 L 422 322 L 422 357 L 379 357 Z")
    val plus = parse("M 23 15 H 27 V 22 H 34 V 26 H 27 V 33 H 23 V 26 H 16 V 22 H 23 Z")
    val minus = parse("M 16 22 H 34 V 26 H 16 Z")
    val trigger = parse("M 19 4 Q 88 -3 157 4 Q 168 6 170 19 L 175 60 Q 177 78 159 80 H 17 Q -1 78 1 60 L 6 19 Q 8 6 19 4 Z")
    val grip = parse("M 24 2 H 148 C 158 2 164 10 161 20 L 149 56 C 146 66 139 70 128 70 H 18 C 8 70 3 61 7 51 L 17 13 C 18 7 20 4 24 2 Z")
    val markL = parse("M65 0 H100 V200 H65 C29 200 0 171 0 135 V65 C0 29 29 0 65 0 Z M65 18 C39 18 18 39 18 65 V135 C18 161 39 182 65 182 H82 V18 Z M68 65 A19 19 0 1 1 30 65 A19 19 0 1 1 68 65 Z")
    val markR = parse("M117 0 H150 C186 0 215 29 215 65 V135 C215 171 186 200 150 200 H117 Z M188 132 A20 20 0 1 1 148 132 A20 20 0 1 1 188 132 Z")
    val mark2 = parse("M235 45 C252 14 278 0 314 0 C361 0 389 23 389 62 C389 90 372 110 344 133 L303 167 H391 V200 H236 V173 L311 110 C338 87 351 75 351 62 C351 44 337 35 317 35 C298 35 282 46 270 63 Z")
}

@Composable fun ControllerFace(grip: Grip, frame: Frame?, modifier: Modifier) {
    val renderer = remember { FaceRenderer() }
    Canvas(modifier.semantics { contentDescription = "${grip.title}，按键高亮，双摇杆实时移动" }) {
        drawIntoCanvas {
            if (grip == Grip.PAIR) renderer.drawPair(it.nativeCanvas,size.width,size.height,frame)
            else renderer.draw(it.nativeCanvas,size.width,size.height,frame)
        }
    }
}

private class FaceRenderer {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val masks = Target.entries.associate { it.label to it.raw } + specials
    private val bold = Typeface.create("sans-serif-medium",Typeface.NORMAL)
    private val gradients = HashMap<Int,LinearGradient>()
    private var keys = 0
    private val accent = 0xe60012
    private fun color(rgb: Int) = rgb or 0xff000000.toInt()
    private fun pressed(name: String) = keys and masks.getValue(name) != 0

    private fun fill(rgb: Int, shader: Shader? = null): Paint {
        paint.style = Paint.Style.FILL
        paint.shader = shader
        paint.color = color(rgb)
        return paint
    }
    private fun line(rgb: Int, width: Float) = fill(rgb).apply { strokeWidth = width; style = Paint.Style.STROKE }

    private fun shade(id: Int, x: Float, y: Float, width: Float, height: Float, top: Int, bottom: Int) =
        gradients.getOrPut(id) { LinearGradient(x,y,x+width*.3f,y+height,color(top),color(bottom),Shader.TileMode.CLAMP) }

    private fun NativeCanvas.label(text: String,x: Float,y: Float,size: Float,rgb: Int,
                             strong: Boolean = false, width: Float = 0f,spacing: Float = 0f) {
        val pen = fill(rgb)
        pen.typeface = if (strong) bold else Typeface.DEFAULT
        pen.textSize = size
        pen.textAlign = Paint.Align.CENTER
        pen.letterSpacing = spacing
        pen.textScaleX = 1f
        if (width > 0) pen.textScaleX = width / pen.measureText(text)
        drawText(text,x,y-(pen.descent()+pen.ascent())/2,pen)
    }

    private inline fun NativeCanvas.at(x: Float, y: Float, draw: NativeCanvas.() -> Unit) {
        withSave {
            translate(x,y)
            draw()
        }
    }

    private fun NativeCanvas.stick(name: String, x: Float, y: Float, r: Float, v: Stick?) = at(x,y) {
        fun disc(i: Int, factor: Float, top: Int,bottom: Int, edge: Int, width: Float) {
            val a = r*factor
            drawCircle(0f,0f,a,fill(top,shade(r.toInt()*10+i,-a,-a,2*a,2*a,top,bottom)))
            drawCircle(0f,0f,a,line(edge,width))
        }
        disc(0,1f,0x20282D,0x171F24,0x4A555D,2f)
        if (v != null) translate(20*v.x.toFloat(),-20*v.y.toFloat())
        disc(1,.71f,0x67737A,0x252F35,if (pressed(name)) accent else 0xBFC8CB,2f)
        disc(2,.64f,0x3B474F,0x202A31,0x151E24,3f)
        disc(3,.54f,0x3E4A52,0x2D3840,0x52616A,1f)
    }

    private fun keyPaint(name: String, r: Float) = if (pressed(name)) fill(accent)
        else fill(0x41484C,shade(200+r.toInt(),-r,-r,2*r,2*r,0x41484C,0x252C30))

    private fun NativeCanvas.roundKey(name: String,x: Float,y: Float,r: Float = 35f) = at(x,y + if (pressed(name)) 1 else -1) {
        drawCircle(0f,3f,r+1,fill(0x172025))
        drawCircle(0f,0f,r,keyPaint(name,r))
        drawCircle(0f,0f,r,line(0x131C22,2f))
        when (name) {
            "HOME" -> at(-16f,-16f) { drawPath(Shapes.home,fill(0xE8EDEE)) }
            "+","−" -> at(-25f,-24f) { drawPath(if (name == "+") Shapes.plus else Shapes.minus,fill(0xD4DCDD)) }
            else -> label(name,0f,0f,30f,0xD4DCDD)
        }
    }
    private fun NativeCanvas.square(name: String,x: Float,y: Float,r: Float) = at(x,y + if (pressed(name)) 2 else 0) {
        drawRoundRect(-r,-r,r,r,7f,7f,keyPaint(name,r))
        drawRoundRect(-r,-r,r,r,7f,7f,line(0x141D23,2f))
        if (name == "C") label("C",0f,0f,22f,0xC5CED1)
        else drawCircle(0f,0f,8f,line(0xC5CED1,2f))
    }
    private fun NativeCanvas.direction(name: String, shape: Path,x: Float,y: Float,icon: String) {
        if (pressed(name)) drawPath(shape,fill(accent))
        label(icon,x,y,12f,0xA6B1B7)
    }
    private fun NativeCanvas.rear(name: String,x: Float,y: Float,trigger: Boolean,mirror: Boolean) {
        val down = pressed(name)
        val h = if (trigger) 42f else 36f
        at(x-88,y-h+if (down) 2 else 0) {
            val path = if (trigger) Shapes.trigger else Shapes.grip
            withSave {
                if (mirror) scale(-1f,1f,88f,0f)
                drawPath(path,fill(if (down) accent else if (trigger) 0xD9DFE0 else 0x41494E))
                drawPath(path,line(if (trigger) 0x8F999F else 0x242C31,3f))
            }
            label(name,88f,h,36f,if (down) 0xffffff else if (trigger) 0x343C41 else 0xF0F3F4,true)
        }
    }

    private fun NativeCanvas.indicator(name: String, x: Float) = at(x,904f) {
        val down = pressed(name)
        drawRoundRect(-56f,-24f,56f,24f,12f,12f,fill(if (down) accent else 0xeeeeee))
        drawRoundRect(-56f,-24f,56f,24f,12f,12f,line(0xd2d2d2,2f))
        label(name,0f,0f,28f,if (down) 0xffffff else 0x454545,true)
    }

    fun drawPair(canvas: NativeCanvas,width: Float,height: Float,frame: Frame?) = canvas.withSave {
        keys = frame?.raw ?: 0
        val factor = minOf(width/812f,height/910f)
        translate((width-812*factor)/2,(height-910*factor)/2)
        scale(factor,factor)
        for (right in listOf(false,true)) {
            val trim = if (right) 0xf38162 else 0x57c9ed
            val shoulder = if (right) "R" else "L"
            val trigger = if (right) "ZR" else "ZL"
            val x = if (right) 648f else 164f
            at(x,32f) {
                drawRoundRect(-78f,-28f,78f,28f,17f,17f,fill(if (pressed(trigger)) accent else 0xe6ebed))
                label(trigger,0f,0f,31f,if (pressed(trigger)) 0xffffff else 0x333d43,true)
            }
            withSave {
                if (right) scale(-1f,1f,406f,0f)
                drawPath(Shapes.joyShoulder,fill(if (pressed(shoulder)) accent else 0x59646b))
                drawPath(Shapes.joyShoulder,line(0x1c252c,2f))
                drawRoundRect(298f,162f,332f,832f,17f,17f,fill(trim))
                drawRoundRect(312f,207f,334f,346f,10f,10f,fill(0x21282e))
                drawRoundRect(312f,615f,334f,754f,10f,10f,fill(0x21282e))
                drawCircle(321f,402f,10f,fill(0x263039))
                for (i in 0..3) drawCircle(321f,455f+i*29f,6f,
                    fill(if (frame != null && i == 0) 0xe7ffdc else 0x223039))
                drawPath(Shapes.joyBody,fill(0x343e45,shade(810,10f,110f,290f,772f,0x41494e,0x1b2227)))
                drawPath(Shapes.joyBody,line(0x161c20,4f))
            }
            label(shoulder,if (right) 602f else 210f,90f,23f,0xf8fafc,true)
            val sign = if (right) "+" else "−"
            at(if (right) 567f else 245f,165f) {
                drawRoundRect(-26f,-7f,26f,7f,3f,3f,fill(if (pressed(sign)) accent else 0xc8d1d6))
                if (right) drawRoundRect(-7f,-26f,7f,26f,3f,3f,paint)
            }
            val sy = if (right) 556f else 313f
            drawCircle(x,sy,94f,fill(if (pressed(if (right) "RS" else "LS")) accent else trim))
            stick(if (right) "RS" else "LS",x,sy,85f,if (right) frame?.right else frame?.left)
            val y = if (right) 313f else 556f
            roundKey(if (right) "X" else "↑",x,y-78f)
            roundKey(if (right) "B" else "↓",x,y+78f)
            roundKey(if (right) "Y" else "←",x-78f,y)
            roundKey(if (right) "A" else "→",x+78f,y)
            if (right) {
                drawCircle(605f,706f,40f,fill(0x6b767e))
                roundKey("HOME",605f,706f,33f)
                square("C",605f,804f,26f)
            } else square("截图",207f,706f,26f)
        }
    }

    fun draw(canvas: NativeCanvas,width: Float,height: Float,frame: Frame?) = canvas.withSave {
        keys = frame?.raw ?: 0
        val scale = minOf(width/975f,height/936f)
        translate((width-975*scale)/2,(height-936*scale)/2)
        scale(scale,scale)
        at(0f,70f) {
            for (i in 0..1) {
                val name = if (i==0) "L" else "R"
                val path = if (i==0) Shapes.L else Shapes.R
                drawPath(path, if (pressed(name)) fill(accent) else fill(0xD3D9DA,
                    shade(i,if (i==0) 146f else 599f,26f,231f,85f,0xD3D9DA,0x9CA7AC)))
            }
            drawPath(Shapes.shell,fill(0x3E474D,shade(2,46f,42f,883f,630f,0x3E474D,0x20272B)))
            drawPath(Shapes.shell,line(0x141C21,2f))
            drawPath(Shapes.panel,fill(0x41494E,shade(3,125f,65f,726f,396f,0x41494E,0x2A3237)))
            drawPath(Shapes.panel,line(0x1B2328,2f))
            stick("LS",250f,224f,80f,frame?.left)
            stick("RS",601f,351f,77f,frame?.right)
            roundKey("X",715f,163f)
            roundKey("Y",645f,224f)
            roundKey("A",785f,224f)
            roundKey("B",715f,285f)
            roundKey("−",382f,153f,21f)
            roundKey("+",593f,153f,21f)
            roundKey("HOME",541f,224f,28f)
            square("截图",433f,224f,19f)
            square("C",487f,415f,18f)
            drawPath(Shapes.dpad,fill(0x41484C,shade(4,293f,274f,133f,132f,0x41484C,0x252C30)))
            drawPath(Shapes.dpad,line(0x121A1F,5f))
            direction("↑",Shapes.up,359f,296f,"▲")
            direction("↓",Shapes.down,359f,382f,"▼")
            direction("←",Shapes.left,315f,339f,"◀")
            direction("→",Shapes.right,404f,339f,"▶")
            at(425f,76f) {
                scale(106f/330,106f/330)
                val ink = 0x192227
                drawPath(Shapes.markL,fill(ink))
                drawPath(Shapes.markR,fill(ink))
                drawPath(Shapes.mark2,fill(ink))
                label("NINTENDO",195.5f,233f,34f,ink,true,320f,.27f)
                label("SWITCH",195.5f,290f,59f,ink,true,391f,.02f)
            }
        }
        rear("ZL",230f,42f,true,false)
        rear("ZR",746f,42f,true,true)
        rear("GL",379.5f,810f,false,false)
        rear("GR",595.5f,810f,false,true)
        indicator("LS",403.5f)
        indicator("RS",571.5f)
    }
}
