package com.scope.camera

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.*
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.Rational
import android.view.*
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
 private lateinit var preview: PreviewView
 private lateinit var guide: Guide
 private lateinit var provider: ProcessCameraProvider
 private var camera: androidx.camera.core.Camera? = null
 private var capture: ImageCapture? = null
 private var front=false
 private var flash=false
 private var auto=true
 private var zoomed=false
 private var last: Uri?=null
 private val worker=Executors.newSingleThreadExecutor()
 private val detector=ObjectDetection.getClient(ObjectDetectorOptions.Builder().setDetectorMode(ObjectDetectorOptions.STREAM_MODE).enableMultipleObjects().build())
 override fun onCreate(state:Bundle?){super.onCreate(state);window.statusBarColor=android.graphics.Color.BLACK;window.navigationBarColor=android.graphics.Color.BLACK
  val root=FrameLayout(this);root.setBackgroundColor(android.graphics.Color.BLACK);setContentView(root)
  val density=resources.displayMetrics.density
  fun dp(n:Int)=(n*density).toInt()
  val view=FrameLayout(this);root.addView(view,FrameLayout.LayoutParams(-1,0,Gravity.TOP).apply{height=resources.displayMetrics.widthPixels*4/3})
  preview=PreviewView(this);preview.scaleType=PreviewView.ScaleType.FILL_CENTER;view.addView(preview)
  guide=Guide(this);view.addView(guide)
  val bar=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER}
  root.addView(bar,FrameLayout.LayoutParams(-1,dp(210),Gravity.BOTTOM))
  val zooms=LinearLayout(this).apply{gravity=Gravity.CENTER};bar.addView(zooms)
  fun button(label:String,action:()->Unit):TextView {val b=TextView(this);b.text=label;b.textSize=16f;b.setTextColor(android.graphics.Color.WHITE);b.gravity=Gravity.CENTER;b.setPadding(dp(16),dp(12),dp(16),dp(12));b.background=glass();b.setOnClickListener{action()};return b}
  for(z in listOf(1f,2f,4f)){zooms.addView(button("${z.toInt()}×"){setZoom(z)})}
  val controls=LinearLayout(this).apply{gravity=Gravity.CENTER};bar.addView(controls)
  controls.addView(button("Gallery"){last?.let{u->try{startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u,"image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))}catch(_:Exception){}}})
  controls.addView(button("●"){shoot()})
  controls.addView(button("Flip"){front=!front;bind()})
  val modes=LinearLayout(this).apply{gravity=Gravity.CENTER};bar.addView(modes)
  val smart=button("AUTO"){auto=!auto;zoomed=false;guide.guidanceEnabled=auto;guide.invalidate()};modes.addView(smart)
  val fl=button("FLASH"){flash=!flash;flPlaceholder()};modes.addView(fl)
  modes.addView(button("RESET"){zoomed=false;setZoom(1f)})
  val scale=ScaleGestureDetector(this,object:ScaleGestureDetector.SimpleOnScaleGestureListener(){override fun onScale(d:ScaleGestureDetector):Boolean{camera?.cameraInfo?.zoomState?.value?.let{setZoom(it.zoomRatio*d.scaleFactor)};return true}})
  view.setOnTouchListener{_,e->scale.onTouchEvent(e);if(e.action==MotionEvent.ACTION_UP){val p=preview.meteringPointFactory.createPoint(e.x,e.y);camera?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(p).build())};true}
  if(ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED) start() else requestPermissions(arrayOf(Manifest.permission.CAMERA),1)
 }
 private fun flPlaceholder(){Toast.makeText(this,if(flash)"Flash on" else "Flash off",Toast.LENGTH_SHORT).show()}
 private fun glass()=android.graphics.drawable.GradientDrawable().apply{cornerRadius=50f;colors=intArrayOf(0x99404040.toInt(),0x77202020);setStroke(1,0x66ffffff)}
 private fun start(){val f=ProcessCameraProvider.getInstance(this);f.addListener({try{provider=f.get();bind()}catch(e:Exception){Toast.makeText(this,e.message,Toast.LENGTH_LONG).show()}},ContextCompat.getMainExecutor(this))}
 private fun bind(){if(!::provider.isInitialized)return
  val p=Preview.Builder().build().also{it.setSurfaceProvider(preview.surfaceProvider)}
  capture=ImageCapture.Builder().setTargetRotation(preview.display.rotation).setTargetAspectRatio(AspectRatio.RATIO_4_3).build()
  val a=ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
  a.setAnalyzer(worker){frame->analyze(frame)}
  try{provider.unbindAll();camera=provider.bindToLifecycle(this,if(front)CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA,p,capture,a);zoomed=false}catch(e:Exception){Toast.makeText(this,"Camera unavailable: "+e.message,Toast.LENGTH_LONG).show()}
 }
 private fun setZoom(z:Float){camera?.let{c->c.cameraInfo.zoomState.value?.let{c.cameraControl.setZoomRatio(z.coerceIn(it.minZoomRatio,it.maxZoomRatio))}}}
 @android.annotation.SuppressLint("UnsafeOptInUsageError")
 private fun analyze(frame:ImageProxy){val media=frame.image;if(media==null||!auto){frame.close();return}
  val rotation=frame.imageInfo.rotationDegrees;val w=if(rotation%180==0)frame.width else frame.height;val h=if(rotation%180==0)frame.height else frame.width
  try{detector.process(InputImage.fromMediaImage(media,rotation)).addOnSuccessListener{objects->val b=objects.maxByOrNull{it.boundingBox.width()*it.boundingBox.height()}?.boundingBox
   runOnUiThread{if(auto){guide.subject=b;guide.imageW=w;guide.imageH=h;guide.invalidate();if(b!=null&&!zoomed&&camera!=null){zoomed=true;val ratio=(w.toFloat()/b.width()).coerceIn(1f,2.5f);setZoom(ratio)}}}
  }.addOnCompleteListener{frame.close()}}catch(e:Exception){frame.close()}
 }
 private fun shoot(){val c=capture?:return;c.flashMode=if(flash)ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
  val name="SCOPE_"+SimpleDateFormat("yyyyMMdd_HHmmss",Locale.US).format(Date())
  val values=android.content.ContentValues().apply{put(MediaStore.Images.Media.DISPLAY_NAME,name);put(MediaStore.Images.Media.MIME_TYPE,"image/jpeg");if(android.os.Build.VERSION.SDK_INT>=29)put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/SCOPE")}
  val output=ImageCapture.OutputFileOptions.Builder(contentResolver,MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values).build()
  c.takePicture(output,ContextCompat.getMainExecutor(this),object:ImageCapture.OnImageSavedCallback{override fun onImageSaved(r:ImageCapture.OutputFileResults){last=r.savedUri;Toast.makeText(this@MainActivity,"Saved to Pictures/SCOPE",Toast.LENGTH_SHORT).show()};override fun onError(e:ImageCaptureException){Toast.makeText(this@MainActivity,e.message,Toast.LENGTH_LONG).show()}})
 }
 override fun onRequestPermissionsResult(r:Int,p:Array<out String>,g:IntArray){super.onRequestPermissionsResult(r,p,g);if(r==1&&g.firstOrNull()==PackageManager.PERMISSION_GRANTED)start()}
 override fun onDestroy(){super.onDestroy();worker.shutdown();detector.close()}
}
class Guide(context:android.content.Context):View(context){
 var subject:Rect?=null;var imageW=1;var imageH=1;var guidanceEnabled=true
 private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
 private fun line(c:Canvas,x:Float,y:Float,a:Float,b:Float){c.drawLine(x,y,a,b,paint)}
 override fun onDraw(c:Canvas){super.onDraw(c);val w=width.toFloat();val h=height.toFloat()
 paint.style=Paint.Style.STROKE;paint.strokeWidth=1f;paint.color=0x66ffffff
 for(i in 1..2){line(c,w*i/3,0f,w*i/3,h);line(c,0f,h*i/3,w,h*i/3)}
 if(!guidanceEnabled)return
 paint.color=0xffffd43b.toInt();paint.strokeWidth=3f
 val b=subject
 if(b!=null&&imageW>0&&imageH>0){val scale=maxOf(w/imageW,h/imageH);val ox=(w-imageW*scale)/2;val oy=(h-imageH*scale)/2
 val r=RectF(b.left*scale+ox,b.top*scale+oy,b.right*scale+ox,b.bottom*scale+oy);c.drawRoundRect(r,18f,18f,paint)
 paint.pathEffect=DashPathEffect(floatArrayOf(10f,10f),0f);line(c,r.centerX(),r.centerY(),w/3,h/3);paint.pathEffect=null}
 }
}