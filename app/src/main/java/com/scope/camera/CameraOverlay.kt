package com.scope.camera

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.*

class CameraOverlay(context: Context) : View(context) {
    var onAction: (String) -> Unit = {}
    var onFocus: (Float, Float) -> Unit = { _, _ -> }
    var onManualFrame: (RectF) -> Unit = {}
    var scaleDetector: ScaleGestureDetector? = null
    var cameraReady = false
    var cameraError: String? = null
    var guidanceEnabled = true
    var gridEnabled = true
    var flashEnabled = false
    var frontCamera = false
    var manualFrameMode = false
    var menuOpen = false
    var exposureOpen = false
    var ratioIndex = 0
    var timerSeconds = 0
    var zoom = 1f
    var minZoom = 1f
    var maxZoom = 1f
    var message = "Finding the frame"
    var subject: RectF? = null
        private set
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val hit = linkedMapOf<String, RectF>()
    private var downX = 0f
    private var downY = 0f
    private var dragX = 0f
    private var dragY = 0f
    private var drawing = false
    private fun dp(v: Float) = v * d
    private fun rect(x: Float, y: Float, w: Float, h: Float) = RectF(x, y, x + w, y + h)

    fun setDetectedSubject(box: RectF?, hint: String) { subject = box; message = hint; invalidate() }
    fun setZoomRange(min: Float, max: Float, current: Float) {
        minZoom = min.coerceAtLeast(0.1f); maxZoom = max.coerceAtLeast(minZoom)
        zoom = current.coerceIn(minZoom, maxZoom); invalidate()
    }
    fun setZoomValue(value: Float) { zoom = value.coerceIn(minZoom, maxZoom); invalidate() }

    private fun glass(c: Canvas, r: RectF, radius: Float = 24f, active: Boolean = false) {
        c.save()
        val path = Path().apply { addRoundRect(r, dp(radius), dp(radius), Path.Direction.CW) }
        c.clipPath(path)
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(r.left, r.top, r.right, r.bottom,
            intArrayOf(0x66585B62, 0x5530333A, 0x663A3C42), null, Shader.TileMode.CLAMP)
        c.drawRect(r, paint); paint.shader = null; c.restore()
        paint.style = Paint.Style.STROKE; paint.strokeWidth = dp(.8f)
        paint.color = if (active) 0xCCFFDA3D.toInt() else 0x66FFFFFF
        c.drawRoundRect(r, dp(radius), dp(radius), paint)
        paint.color = 0x44FFFFFF; paint.strokeWidth = dp(1f)
        c.drawLine(r.left + dp(13f), r.top + dp(1f), r.right - dp(13f), r.top + dp(1f), paint)
    }
    private fun label(c: Canvas, value: String, x: Float, y: Float, size: Float,
                      color: Int = Color.WHITE, center: Boolean = false, medium: Boolean = false) {
        paint.shader = null; paint.style = Paint.Style.FILL; paint.color = color
        paint.textSize = dp(size)
        paint.typeface = if (medium) Typeface.create("sans-serif-medium", 0) else Typeface.create("sans-serif", 0)
        paint.textAlign = if (center) Paint.Align.CENTER else Paint.Align.LEFT
        c.drawText(value, x, y, paint)
    }
    private fun stroke(color: Int, width: Float = 1.5f) {
        paint.shader = null; paint.style = Paint.Style.STROKE; paint.strokeWidth = dp(width)
        paint.strokeCap = Paint.Cap.ROUND; paint.strokeJoin = Paint.Join.ROUND; paint.color = color
    }
    override fun onDraw(c: Canvas) {
        super.onDraw(c); hit.clear()
        val w = width.toFloat(); val h = height.toFloat(); val top = dp(14f)
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(0f, 0f, 0f, dp(150f),
            intArrayOf(0xB8000000.toInt(), 0x44000000, Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, dp(150f), paint)
        paint.shader = LinearGradient(0f, h - dp(390f), 0f, h,
            intArrayOf(Color.TRANSPARENT, 0x55000000, 0xE8000000.toInt()), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, h - dp(390f), w, h, paint); paint.shader = null

        val previewTop = dp(66f); val previewBottom = h - dp(265f)
        if (gridEnabled && cameraReady) {
            stroke(0x55FFFFFF, .7f)
            for (i in 1..2) {
                val x = w * i / 3f; val y = previewTop + (previewBottom - previewTop) * i / 3f
                c.drawLine(x, previewTop, x, previewBottom, paint); c.drawLine(dp(10f), y, w-dp(10f), y, paint)
            }
        }
        val ratioBox = rect(dp(14f), top, dp(76f), dp(39f)); hit["ratio"] = ratioBox; glass(c, ratioBox, 19f)
        val ratios = listOf("3:4", "4:5", "1:1", "9:16")
        label(c, ratios[ratioIndex], ratioBox.centerX()-dp(8f), ratioBox.centerY()+dp(5f), 13f, Color.WHITE, true, true)
        label(c, "⌄", ratioBox.right-dp(18f), ratioBox.centerY()+dp(5f), 12f, 0xCCFFFFFF.toInt(), true)
        val manualBox = rect(w/2f-dp(23f), top, dp(46f), dp(39f)); hit["manual"] = manualBox; glass(c, manualBox, 19f, exposureOpen)
        drawAperture(c, manualBox.centerX(), manualBox.centerY(), dp(11f), 0xEEFFFFFF.toInt())
        val moreBox = rect(w-dp(60f), top, dp(46f), dp(39f)); hit["more"] = moreBox; glass(c, moreBox, 19f, menuOpen)
        for (i in -1..1) { paint.style=Paint.Style.FILL; paint.color=Color.WHITE; c.drawCircle(moreBox.centerX()+dp(i*8f), moreBox.centerY(), dp(1.7f), paint) }

        if (!cameraReady) {
            val msg = cameraError ?: "Starting camera…"
            val panel = RectF(dp(22f), h*.40f, w-dp(22f), h*.40f+dp(86f)); glass(c, panel, 22f)
            label(c, msg, w/2f, panel.centerY()-dp(3f), 14f, Color.WHITE, true, true)
            label(c, if(cameraError!=null) "Tap here to retry" else "Preparing live viewfinder", w/2f,
                panel.centerY()+dp(21f), 11f, 0xCCFFFFFF.toInt(), true)
            hit["retry"] = panel
        }
        if (cameraReady && guidanceEnabled) {
            subject?.let { b ->
                val padded = RectF((b.left-b.width()*.2f).coerceAtLeast(dp(12f)),
                    (b.top-b.height()*.2f).coerceAtLeast(previewTop+dp(8f)),
                    (b.right+b.width()*.2f).coerceAtMost(w-dp(12f)),
                    (b.bottom+b.height()*.2f).coerceAtMost(previewBottom-dp(6f)))
                stroke(0xFFFFDA3D.toInt(), 2.1f); c.drawRoundRect(padded, dp(13f), dp(13f), paint)
                drawCorners(c, padded, 0xFFFFDA3D.toInt())
                val tx=w*.64f; val ty=previewTop+(previewBottom-previewTop)*.43f
                stroke(0xE6FFDA3D.toInt(),1.8f); paint.pathEffect=DashPathEffect(floatArrayOf(dp(5f),dp(7f)),0f)
                c.drawLine(padded.centerX(),padded.centerY(),tx,ty,paint);paint.pathEffect=null
                stroke(0xFFFFDA3D.toInt(),2f);c.drawLine(tx-dp(10f),ty,tx+dp(10f),ty,paint);c.drawLine(tx,ty-dp(10f),tx,ty+dp(10f),paint)
            }
        }
        if (drawing) {
            val r=RectF(min(downX,dragX),min(downY,dragY),max(downX,dragX),max(downY,dragY))
            stroke(0xFFFFDA3D.toInt(),2f);c.drawRoundRect(r,dp(12f),dp(12f),paint)
        }
        val guideY=h-dp(255f)
        if(cameraReady){
            val guideBox=rect(w/2f-dp(111f),guideY-dp(18f),dp(222f),dp(34f));glass(c,guideBox,18f, true)
            hit["scan"] = guideBox
            label(c,message,w/2f,guideY+dp(4f),12f,if(message.contains("ready",true)) 0xFF7CF59E.toInt() else Color.WHITE,true,true)
        }
        val choices=buildList {
            if(minZoom<.9f)add(.5f)
            if(maxZoom>=1f)add(1f)
            if(maxZoom>=2f)add(2f)
            if(maxZoom>=4f)add(4f)
            if(isEmpty())add(minZoom)
        }
        val totalW=min(w-dp(34f),dp(choices.size*57f+20f));val chipW=totalW/choices.size
        val zoomBox=RectF(w/2f-totalW/2f,h-dp(209f),w/2f+totalW/2f,h-dp(170f));glass(c,zoomBox,21f)
        choices.forEachIndexed { index,z ->
            val cx=zoomBox.left+chipW*(index+.5f);val active=abs(zoom-z)<.12f
            val item=RectF(zoomBox.left+chipW*index,zoomBox.top,zoomBox.left+chipW*(index+1),zoomBox.bottom)
            hit["zoom:"+z]=item
            if(active){paint.style=Paint.Style.FILL;paint.color=0x553F3715;c.drawRoundRect(item,dp(18f),dp(18f),paint)}
            val value=if(z<1f)".5×" else z.toInt().toString()+"×"
            label(c,value,cx,zoomBox.centerY()+dp(5f),13f,if(active)0xFFFFDA3D.toInt() else Color.WHITE,true,active)
        }
        val rowY=h-dp(98f)
        val gallery=RectF(dp(28f),rowY-dp(23f),dp(76f),rowY+dp(25f));hit["gallery"]=gallery;glass(c,gallery,10f)
        stroke(0xDDFFFFFF.toInt(),1.2f);c.drawRoundRect(RectF(gallery.left+dp(6f),gallery.top+dp(6f),gallery.right-dp(6f),gallery.bottom-dp(6f)),dp(5f),dp(5f),paint)
        stroke(0xDDFFFFFF.toInt(),1f);c.drawLine(gallery.left+dp(10f),gallery.bottom-dp(12f),gallery.left+dp(21f),gallery.top+dp(20f),paint)
        c.drawLine(gallery.left+dp(21f),gallery.top+dp(20f),gallery.right-dp(10f),gallery.bottom-dp(12f),paint)
        val shutter=RectF(w/2f-dp(38f),rowY-dp(38f),w/2f+dp(38f),rowY+dp(38f));hit["capture"]=shutter
        paint.style=Paint.Style.STROKE;paint.strokeWidth=dp(2.5f);paint.color=Color.WHITE;c.drawCircle(w/2f,rowY,dp(35f),paint)
        paint.style=Paint.Style.FILL;paint.color=Color.WHITE;c.drawCircle(w/2f,rowY,dp(29f),paint)
        val flip=RectF(w-dp(76f),rowY-dp(23f),w-dp(28f),rowY+dp(25f));hit["flip"]=flip;glass(c,flip,24f);drawFlip(c,flip.centerX(),flip.centerY(),dp(12f),Color.WHITE)
        label(c,"PHOTO",w/2f,h-dp(26f),10f,0xDFFFFFFF.toInt(),true,true)
        label(c,"S C O P E",dp(16f),h-dp(23f),9f,0x99FFFFFF.toInt())
        if(menuOpen)drawMenu(c,w,h)
        if(exposureOpen)drawExposurePanel(c,w,h)
    }

    private fun drawMenu(c:Canvas,w:Float,h:Float){
        val panel=RectF(dp(14f),h-dp(370f),w-dp(14f),h-dp(260f));glass(c,panel,24f)
        label(c,"CAMERA TOOLS",panel.left+dp(18f),panel.top+dp(25f),10f,0xBBFFFFFF.toInt(),false,true)
        val items=listOf(Triple("grid","Grid",if(gridEnabled)"ON" else "OFF"),
            Triple("flash","Flash",if(flashEnabled)"ON" else "OFF"),
            Triple("timer","Timer",if(timerSeconds==0)"OFF" else timerSeconds.toString()+"s"),
            Triple("manualFrame","Draw frame","CUSTOM"))
        val cellW=panel.width()/4f
        items.forEachIndexed{i,item->val r=RectF(panel.left+i*cellW+dp(5f),panel.top+dp(37f),panel.left+(i+1)*cellW-dp(5f),panel.bottom-dp(10f))
            hit[item.first]=r;label(c,item.second,r.centerX(),r.centerY()-dp(2f),11f,Color.WHITE,true,true);label(c,item.third,r.centerX(),r.centerY()+dp(16f),9f,0xFFFFDA3D.toInt(),true)}
        hit["dismiss"]=RectF(0f,0f,w,panel.top)
    }
    private fun drawExposurePanel(c:Canvas,w:Float,h:Float){
        val panel=RectF(dp(18f),h-dp(370f),w-dp(18f),h-dp(270f));glass(c,panel,23f)
        label(c,"MANUAL EXPOSURE",panel.left+dp(18f),panel.top+dp(25f),10f,0xCCFFFFFF.toInt(),false,true)
        val minus=RectF(panel.left+dp(12f),panel.top+dp(40f),panel.left+dp(56f),panel.bottom-dp(10f))
        val plus=RectF(panel.right-dp(56f),panel.top+dp(40f),panel.right-dp(12f),panel.bottom-dp(10f))
        hit["exposure-"]=minus;hit["exposure+"]=plus
        label(c,"−",minus.centerX(),minus.centerY()+dp(7f),25f,Color.WHITE,true)
        label(c,"+",plus.centerX(),plus.centerY()+dp(7f),25f,Color.WHITE,true)
        label(c,"EV",w/2f,panel.centerY()+dp(5f),14f,0xFFFFDA3D.toInt(),true,true)
        hit["dismiss"]=RectF(0f,0f,w,panel.top)
    }
    private fun drawCorners(c:Canvas,r:RectF,color:Int){
        stroke(color,3f);val l=min(dp(17f),r.width()/4f);val t=min(dp(17f),r.height()/4f)
        c.drawLine(r.left,r.top+t,r.left,r.top,paint);c.drawLine(r.left,r.top,r.left+l,r.top,paint)
        c.drawLine(r.right-l,r.top,r.right,r.top,paint);c.drawLine(r.right,r.top,r.right,r.top+t,paint)
        c.drawLine(r.left,r.bottom-t,r.left,r.bottom,paint);c.drawLine(r.left,r.bottom,r.left+l,r.bottom,paint)
        c.drawLine(r.right-l,r.bottom,r.right,r.bottom,paint);c.drawLine(r.right,r.bottom-t,r.right,r.bottom,paint)
    }
    private fun drawAperture(c:Canvas,x:Float,y:Float,r:Float,color:Int){
        stroke(color,1.5f);c.drawCircle(x,y,r,paint)
        for(i in 0 until 6){val a=Math.toRadians(i*60.0);val a2=a+.52
            c.drawLine(x+cos(a).toFloat()*r*.42f,y+sin(a).toFloat()*r*.42f,
                x+cos(a2).toFloat()*r*.86f,y+sin(a2).toFloat()*r*.86f,paint)}
    }
    private fun drawFlip(c:Canvas,x:Float,y:Float,r:Float,color:Int){
        stroke(color,1.8f);c.drawArc(RectF(x-r,y-r,x+r,y+r),35f,145f,false,paint);c.drawArc(RectF(x-r,y-r,x+r,y+r),215f,145f,false,paint)
        c.drawLine(x+r*.55f,y-r*.85f,x+r,y-r*.65f,paint);c.drawLine(x+r*.55f,y-r*.85f,x+r*.58f,y-r*.35f,paint)
        c.drawLine(x-r*.55f,y+r*.85f,x-r,y+r*.65f,paint);c.drawLine(x-r*.55f,y+r*.85f,x-r*.58f,y+r*.35f,paint)
    }
    override fun onTouchEvent(e:MotionEvent):Boolean{
        scaleDetector?.onTouchEvent(e)
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{downX=e.x;downY=e.y;dragX=e.x;dragY=e.y;drawing=manualFrameMode;return true}
            MotionEvent.ACTION_MOVE->{if(drawing&&e.pointerCount==1){dragX=e.x;dragY=e.y;invalidate()};return true}
            MotionEvent.ACTION_UP->{
                if(drawing){drawing=false;manualFrameMode=false;val r=RectF(min(downX,e.x),min(downY,e.y),max(downX,e.x),max(downY,e.y))
                    if(r.width()>dp(35f)&&r.height()>dp(35f))onManualFrame(r)else onAction("manual");invalidate();return true}
                if(scaleDetector?.isInProgress==true)return true
                val key=hit.entries.lastOrNull{it.value.contains(e.x,e.y)}?.key
                if(key!=null){if(key=="dismiss"){menuOpen=false;exposureOpen=false;invalidate()}else onAction(key)}
                else onFocus(e.x,e.y)
                performClick();return true
            }
            MotionEvent.ACTION_CANCEL->{drawing=false;invalidate();return true}
        };return true
    }
    override fun performClick():Boolean{super.performClick();return true}
}
