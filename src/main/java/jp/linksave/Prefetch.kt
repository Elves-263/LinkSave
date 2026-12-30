package jp.linksave

import android.content.Context
import android.os.SystemClock
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.FutureTask
import kotlin.concurrent.thread

object Prefetch {
 private class Job(val url:String,val id:String,val task:FutureTask<JSONObject>){
  @Volatile var claimed=false
 }
 @Volatile private var active:Job?=null
 private var target:String?=null
 fun owns(id:String)=active?.id==id
 fun label(url:String?)=when{
  url==null -> ""
  RecentInfo.get(url)!=null -> "・画質取得済み"
  active?.url==url -> "・画質を確認中"
  else -> ""
 }
 fun schedule(context:Context,url:String?){
  val app=context.applicationContext
  val next=url?.takeIf{app.prefs().getBoolean("prefetch",true)}
  if(target==next)return
  target=next
  val old=active
  if(old!=null&&!old.claimed&&old.url!=next){
   active=null
   thread{runCatching{Engine.dl.destroyProcessById(old.id)}}
  }
  if(next==null)return
  ui.postDelayed({
   if(target!=next || Detection.url!=next || !Detection.allowed(app) ||
      Probe.busy || Queue.running || RecentInfo.get(next)!=null || active?.url==next)return@postDelayed
   val id=UUID.randomUUID().toString()
   val task=FutureTask<JSONObject>{
    Engine.init(app)
    check(active?.id==id)
    val raw=Engine.inspect(next,id){active?.id!=id}
    val info=raw
    if(choices(info).isNotEmpty())RecentInfo.put(next,info)
    info
   }
   val job=Job(next,id,task)
   active=job
   runCatching{
    app.startForegroundService(android.content.Intent(app,PrepareService::class.java).putExtra("job",id))
   }.onFailure{android.util.Log.i("LinkSaveTiming","prefetch service unavailable")}
   app.ready()
   thread{
    val started=SystemClock.elapsedRealtime()
    val power=TransferLock(app,"Prefetch")
    try{
     power.hold(90000L)
     task.run()
     val result=runCatching{task.get()}.getOrNull()
     if(result!=null)ui.post{if(active===job&&Detection.url==next)Detection.verify(next,result)}
     measureStage(if(RecentInfo.get(next)!=null)"prefetch" else "prefetch-miss",started)
    }finally{
     power.release()
     ui.post{PrepareService.end(id)}
     ui.post{
      if(active===job){
       active=null
       if(!job.claimed)app.ready()
       ui.postDelayed({if(Detection.url==next&&!Probe.busy&&Offer.url==null)app.ready()},301000L)
      }
     }
    }
   }
  },100L)
 }
 fun join(url:String):JSONObject? {
  val job=active?.takeIf{it.url==url}?:return null
  job.claimed=true
  return runCatching{job.task.get()}.getOrNull()
 }
 fun cancelClaim(){
  val job=active?.takeIf{it.claimed}?:return
  thread{runCatching{Engine.dl.destroyProcessById(job.id)}}
 }
}


class PrepareService:android.app.Service(){
 companion object{
  private var current:PrepareService?=null
  fun end(id:String){
   val svc=current?:return
   if(svc.key==id){
    svc.stopForeground(STOP_FOREGROUND_REMOVE)
    svc.stopSelf()
    current=null
   }
  }
 }
 private var key=""
 override fun onBind(intent:android.content.Intent?)=null
 override fun onStartCommand(intent:android.content.Intent?,flags:Int,startId:Int):Int{
  key=intent?.getStringExtra("job").orEmpty()
  current=this
  startForeground(7,note("画質を先読み中","動画本体は保存していません").setProgress(0,0,true).build())
  if(!Prefetch.owns(key))end(key)
  return START_NOT_STICKY
 }
 override fun onDestroy(){if(current===this)current=null;super.onDestroy()}
 override fun onTimeout(startId:Int,fgsType:Int){end(key)}
}


