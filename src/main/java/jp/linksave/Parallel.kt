package jp.linksave

import org.json.JSONObject
import java.net.URL
import java.net.HttpURLConnection
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

data class Part(val address:URL,val bytes:Long,val headers:Map<String,String>)

internal fun validSource(u:URL)=u.protocol=="https"&&u.host.endsWith(".googlevideo.com")&&
 u.userInfo==null&&u.port in listOf(-1,443)&&u.host.matches(Regex("[a-zA-Z0-9.-]+"))

internal fun redirectTarget(base:URL,location:String?,hop:Int):URL{
 require(hop in 0 until 5&&!location.isNullOrBlank())
 return URL(base,location).also{require(validSource(it))}
}

private fun connectPart(part:Part,cancelled:()->Boolean):HttpURLConnection {
 var next=part.address
 var hops=0
 while(true){
  check(!cancelled()&&validSource(next))
  val conn=next.openConnection() as HttpURLConnection
  var keep=false
  try{
   conn.connectTimeout=6000;conn.readTimeout=8000;conn.instanceFollowRedirects=false
   part.headers.forEach{(k,v)->conn.setRequestProperty(k,v)}
   conn.setRequestProperty("Accept-Encoding","identity")
   val code=conn.responseCode
   if(code in listOf(301,302,303,307,308)){
    next=redirectTarget(next,conn.getHeaderField("Location"),hops++)
    continue
   }
   check(code==200 && conn.contentLengthLong==part.bytes){"HTTP $code sizeMatch="+(conn.contentLengthLong==part.bytes)}
   keep=true
   return conn
  }finally{if(!keep)conn.disconnect()}
 }
}

fun directParts(info:JSONObject,selection:String):List<Part>? {
 if(info.optBoolean("is_live")||info.optBoolean("has_drm")||info.optString("extractor_key")!="Youtube")return null
 val keys=selection.split('+')
 if(keys.size!=2||keys.distinct().size!=2)return null
 val rows=info.optJSONArray("formats")?:return null
 return keys.map{key->
  val f=(0 until rows.length()).map{rows.getJSONObject(it)}.firstOrNull{it.optString("format_id")==key}?:return null
  val u=runCatching{URL(f.getString("url"))}.getOrNull()?:return null
  if(!validSource(u))return null
  if(f.optString("protocol")!="https"||f.optBoolean("has_drm")||f.has("fragments"))return null
  val size=f.optLong("filesize")
  if(size !in 1..2_147_483_647L)return null
  val headers=f.optJSONObject("http_headers")?:JSONObject()
  Part(u,size,headers.keys().asSequence().filter{it.lowercase() in setOf("user-agent","accept","accept-language","referer","origin")}.associateWith{headers.getString(it)})
 }
}

internal fun useFreshStreams(total:Long)=total>=10L*1024*1024
internal fun slowStart(total:Long,done:Long,nanos:Long)=
 nanos>=4000000000L&&done<512*1024&&total-done>1024*1024

// yt-dlp strips a terminal .part even with --no-part.
internal fun sourceNames(ext:String)=listOf("source-video.$ext","source-audio."+(if(ext=="mp4")"m4a" else "webm"))

fun parallelSave(parts:List<Part>,dir:File,ext:String,ffmpeg:File,libs:String,
                 fetch:((Int,File)->Unit)?=null,cancelled:()->Boolean,progress:(String,Int)->Unit){
 val files=sourceNames(ext).map{File(dir,it)}
 val output=File(dir,"joined.$ext")
 val total=parts.sumOf{it.bytes}
 val read=AtomicLong()
 val failed=AtomicReference<Throwable?>()
 val started=System.nanoTime()
 val last=AtomicLong()
 fun checkActive(){check(!cancelled()&&failed.get()==null)}
 try{
  val threads=parts.mapIndexed{n,part->thread{
   try{
    checkActive()
    if(fetch!=null){
     fetch(n,files[n])
     check(files[n].length()==part.bytes){"Size mismatch"}
     return@thread
    }
    val conn=connectPart(part){cancelled()||failed.get()!=null}
    try{
     conn.inputStream.use{src->files[n].outputStream().buffered(131072).use{sink->
      val buf=ByteArray(65536)
      while(true){
       checkActive()
       val count=src.read(buf)
       if(count<0)break
       sink.write(buf,0,count)
       val done=read.addAndGet(count.toLong())
       val now=System.nanoTime()
       check(!slowStart(total,done,now-started)){"Slow start"}
       val prev=last.get()
       if(now-prev>650000000L&&last.compareAndSet(prev,now)){
        val pct=(done*100/total).toInt()
        val speed=done*1000.0/(now-started).coerceAtLeast(1)
        progress("%d%%　%.1f / %.1f MB　%.1f MB/s".format(pct,done/1e6,total/1e6,speed),pct)
       }
      }
     }}
     check(files[n].length()==part.bytes)
    }finally{conn.disconnect()}
   }catch(e:Exception){failed.compareAndSet(null,e)}
  }}
  threads.forEach{it.join()}
  failed.get()?.let{throw it}
  checkActive()
  progress("映像と音声を結合中",-1)
  val pb=ProcessBuilder(ffmpeg.path,"-nostdin","-loglevel","error","-y","-i",files[0].path,"-i",files[1].path,"-map","0:v:0","-map","1:a:0","-c","copy",output.path)
  pb.environment()["LD_LIBRARY_PATH"]=libs
  pb.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.to(File(dir,"mux.log")))
  val process=pb.start()
  try{
   while(!process.waitFor(250,TimeUnit.MILLISECONDS))checkActive()
   checkActive()
   check(process.exitValue()==0&&output.length()>0){"Mux failed"}
   check(output.renameTo(File(dir,"media.$ext")))
  }finally{if(process.isAlive)process.destroyForcibly()}
 }finally{files.forEach{it.delete()};output.delete();File(dir,"mux.log").delete()}
}
