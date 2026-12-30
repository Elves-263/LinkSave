package jp.linksave
import android.app.*
import android.content.*
import android.os.Build
import org.json.JSONObject
import java.util.UUID
import kotlin.concurrent.thread

fun Context.probeIntent(url:String)=Intent(this,Probe::class.java).putExtra("url",url)
fun Context.probeAction(url:String,detected:Boolean=false)=PendingIntent.getForegroundService(this,31*url.hashCode()+detected.hashCode(),probeIntent(url).putExtra("detected",detected),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

class Probe:Service(){
 companion object{
  var current:Probe?=null
  val busy get()=current!=null
  fun cancel(){current?.abort()}
 }
 private val power by lazy{TransferLock(this,"Probe")}
 @Volatile private var key=""
 override fun onBind(intent:Intent?)=null
 private fun finishProbe(){
  if(current!==this)return
  power.release()
  current=null
  stopForeground(STOP_FOREGROUND_DETACH)
  stopSelf()
 }
 private fun abort(){
  val id=key
  Prefetch.cancelClaim()
  key=""
  finishProbe()
  ready()
  thread{runCatching{Engine.dl.destroyProcessById(id)}}
 }
 override fun onTimeout(startId:Int,fgsType:Int){abort()}
 override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
  if(busy)return START_NOT_STICKY
  val url=intent?.getStringExtra("url")?:run{stopSelf();return START_NOT_STICKY}
  val detected=intent.getBooleanExtra("detected",false)
  current=this
  val id=UUID.randomUUID().toString()
  key=id
  val progress=note("保存形式を確認中…","画質と音声を取得しています").setProgress(0,0,true).btn("中止",act("cancelProbe"))
  if(Build.VERSION.SDK_INT>=31)progress.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
  startForeground(1,progress.build())
  if(detected){
   Detection.check(this)
   if(Detection.url!=url){
    finishProbe()
    Detection.selectWhenReady()
    ready()
    return START_NOT_STICKY
   }
  }
  power.hold(120000L)
  val started=android.os.SystemClock.elapsedRealtime()
  thread{
   val result=runCatching{
    Engine.init(this)
    if(key!=id)return@thread
    val cached=RecentInfo.get(url)
    val joined=if(cached==null)Prefetch.join(url) else null
    if(key!=id)return@thread
    val info=joined?:if(cached!=null)JSONObject(cached) else Engine.inspect(url,id){key!=id}
    if(cached==null&&joined==null)RecentInfo.put(url,info)
    measureStage(if(cached==null)"probe" else "probe-cache",started)
    Triple(info.optString("title","動画"),choices(info),info)
   }
   val data=result.getOrNull()
   ui.post{
    if(key!=id||current!==this)return@post
    finishProbe()
    if(detected&&(Detection.url!=url||(data!=null&&!Detection.verify(url,data.third)))){ready();return@post}
    if(data==null||data.second.isEmpty()){
     nm().notify(1,note("保存形式を取得できません",errorHint(result.exceptionOrNull())).btn("再試行",probeAction(url,detected)).btn("戻る",act("dismissProbe")).build())
    }else{
     Offer.begin(this,url,data.first,data.second,id)
    }
   }
  }
  return START_NOT_STICKY
 }
 override fun onDestroy(){power.release();if(current===this)current=null;super.onDestroy()}
}






