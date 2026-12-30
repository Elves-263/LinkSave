package jp.linksave
import android.app.Service
import android.content.Intent
class LookupService:Service(){
 companion object{
  private var current:LookupService?=null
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
 override fun onBind(intent:Intent?)=null
 override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
  key=intent?.getStringExtra("job").orEmpty()
  current=this
  startForeground(8,note("YouTubeの動画を照合中","タイトル・投稿者・長さを確認しています").setProgress(0,0,true).build())
  if(!Detection.searching(key))end(key)
  return START_NOT_STICKY
 }
 override fun onDestroy(){if(current===this)current=null;super.onDestroy()}
 override fun onTimeout(startId:Int,fgsType:Int){end(key)}
}
