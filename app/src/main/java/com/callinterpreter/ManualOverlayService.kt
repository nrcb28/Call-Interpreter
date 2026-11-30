package com.callinterpreter

import android.app.Service
import android.content.*
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.IBinder
import android.provider.Settings
import android.view.*
import android.text.TextWatcher
import android.text.Editable
import android.widget.*
import com.callinterpreter.core.Languages
import com.callinterpreter.core.OfflinePhrases
import kotlinx.coroutines.*

/** Best-effort manual overlay. No microphone, telephony capture, or foreground-service claim. */
class ManualOverlayService:Service() {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var view:LinearLayout?=null
    private var job:Job?=null
    private var registered=false
    private val wm by lazy { getSystemService(WINDOW_SERVICE) as WindowManager }
    private val lockReceiver=object:BroadcastReceiver(){ override fun onReceive(c:Context?,i:Intent?){stopSelf()} }
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(!Settings.canDrawOverlays(this)){stopSelf();return START_NOT_STICKY}
        if(view!=null) return START_NOT_STICKY
        val root=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; setPadding(16,12,16,12); setBackgroundColor(Color.rgb(245,248,250))
        }
        val header=TextView(this).apply { text="Call Interpreter · manual · arrastra aquí";setTextColor(Color.BLACK) }
        val status=TextView(this).apply {text="Sin audio remoto. Prepara modelos en la app.";setTextColor(Color.BLACK)}
        val text=EditText(this).apply {hint="Texto autorizado";maxLines=3;setTextColor(Color.BLACK)}
        val langNames=Languages.all.map { it.name }
        fun selector(default:String)=Spinner(this).apply {
            adapter=ArrayAdapter(this@ManualOverlayService,android.R.layout.simple_spinner_dropdown_item,langNames)
            setSelection(Languages.all.indexOfFirst { it.tag==default })
        }
        val from=selector("en");val to=selector("es")
        val consent=CheckBox(this).apply {setText("Texto autorizado");setTextColor(Color.BLACK)}
        val result=TextView(this).apply {setTextColor(Color.BLACK);maxLines=5}
        val engine=LocalTranslation()
        val params=WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels*0.68).toInt(),WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT
        ).apply {gravity=Gravity.TOP or Gravity.START;y=100;softInputMode=WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE}
        root.addView(header)
        var x=0;var y=0;var downX=0f;var downY=0f
        header.setOnTouchListener { _,event ->
            when(event.actionMasked){
                MotionEvent.ACTION_DOWN->{x=params.x;y=params.y;downX=event.rawX;downY=event.rawY;true}
                MotionEvent.ACTION_MOVE->{params.x=x+(event.rawX-downX).toInt();params.y=y+(event.rawY-downY).toInt();runCatching{wm.updateViewLayout(root,params)};true}
                MotionEvent.ACTION_UP->{header.performClick();true}
                else->false
            }
        }
        root.addView(status);root.addView(from);root.addView(to);root.addView(consent);root.addView(text)
        var generation=0L
        fun invalidate(){generation++;job?.cancel();result.text="";status.text="Texto o idioma modificado; vuelve a traducir."}
        text.addTextChangedListener(object:TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){invalidate()}
            override fun afterTextChanged(s:Editable?){}
        })
        val listener=object:AdapterView.OnItemSelectedListener{
            override fun onItemSelected(parent:AdapterView<*>?,view:View?,position:Int,id:Long){invalidate()}
            override fun onNothingSelected(parent:AdapterView<*>?){invalidate()}
        }
        from.onItemSelectedListener=listener;to.onItemSelectedListener=listener
        val translate=Button(this).apply {setText("Traducir localmente")}
        root.addView(translate);root.addView(result)
        translate.setOnClickListener {
            if(!consent.isChecked){status.text="Confirma autorización.";return@setOnClickListener}
            val input=text.text.toString().trim().take(4000)
            if(input.isEmpty())return@setOnClickListener
            val a=Languages.all[from.selectedItemPosition].tag
            val b=Languages.all[to.selectedItemPosition].tag
            if (a == b) {
                status.text = "Elige un idioma de destino distinto del original."
                return@setOnClickListener
            }
            job?.cancel();val epoch=++generation;result.text="";status.text="Procesando…"
            job=scope.launch {
                try {
                    val output=OfflinePhrases.exact(input,a,b)?:withTimeoutOrNull(6000){engine.translate(input,a,b)}
                    if(epoch==generation&&consent.isChecked&&Settings.canDrawOverlays(this@ManualOverlayService)){
                        result.text=output.orEmpty();status.text=if(output==null)"Tiempo de espera agotado." else "Traducción local · "+b
                    }
                }
                catch(e:CancellationException){throw e}
                catch(e:Exception){if(epoch==generation)status.text="Modelo no disponible; prepara el paquete en la app."}
            }
        }
        consent.setOnCheckedChangeListener { _,checked -> if(!checked){generation++;job?.cancel();text.setText("");result.text="";status.text="Autorización retirada."} }
        root.addView(Button(this).apply{setText("Abrir aplicación");setOnClickListener{startActivity(Intent(this@ManualOverlayService,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));stopSelf()}})
        root.addView(Button(this).apply{setText("Cerrar y borrar");setOnClickListener{stopSelf()}})
        try {
            wm.addView(root,params);view=root
            if(android.os.Build.VERSION.SDK_INT>=33)registerReceiver(lockReceiver,IntentFilter(Intent.ACTION_SCREEN_OFF),Context.RECEIVER_NOT_EXPORTED)
            else { @Suppress("DEPRECATION") registerReceiver(lockReceiver,IntentFilter(Intent.ACTION_SCREEN_OFF)) }
            registered=true
        } catch(e:RuntimeException){stopSelf()}
        return START_NOT_STICKY
    }
    override fun onDestroy(){
        scope.cancel()
        view?.let{runCatching{wm.removeViewImmediate(it)}};view=null
        if(registered)runCatching{unregisterReceiver(lockReceiver)}
        super.onDestroy()
    }
}
