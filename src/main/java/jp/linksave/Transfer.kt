package jp.linksave

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import java.io.File
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONObject

class TransferLock(c:Context,tag:String){
 private val lock=c.getSystemService(PowerManager::class.java)
  .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"LinkSave:"+tag).apply{setReferenceCounted(false)}
 fun hold(ms:Long){lock.acquire(ms)}
 fun release(){if(lock.isHeld)lock.release()}
}
object RecentInfo {
 private data class Entry(val time:Long,val text:String)
 private val entries=linkedMapOf<String,Entry>()
 @Synchronized fun put(url:String,info:JSONObject){
  if(info.optBoolean("is_live") || info.optString("_type")=="playlist")return
  val text=info.toString()
  if(text.length>3000000)return
  entries[url]=Entry(SystemClock.elapsedRealtime(),text)
  while(entries.size>3)entries.remove(entries.keys.first())
  ui.postDelayed({expire()},301000L)
 }
 @Synchronized private fun expire(){
  entries.entries.removeAll{SystemClock.elapsedRealtime()-it.value.time>=300000L}
 }
 @Synchronized fun get(url:String):String?{expire();return entries[url]?.text}
}
fun elapsed(start:Long)=SystemClock.elapsedRealtime()-start
fun measureStage(label:String,start:Long){Log.i("LinkSaveTiming",label+" ms="+elapsed(start))}
