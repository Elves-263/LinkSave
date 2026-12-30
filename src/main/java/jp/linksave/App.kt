package jp.linksave

import android.app.*
import android.content.*
import android.os.*
import android.provider.MediaStore
import android.graphics.Color
import android.view.*
import android.widget.*
import android.media.session.MediaController
import android.media.MediaMetadata
import android.media.session.*
import android.service.notification.NotificationListenerService
import com.yausername.youtubedl_android.*
import com.yausername.ffmpeg.FFmpeg
import org.json.*
import java.io.File
import java.util.UUID
import kotlin.concurrent.thread

val ui=Handler(Looper.getMainLooper())
val mint=Color.rgb(151,231,200)
fun Context.prefs()=getSharedPreferences("state",0)
fun Context.nm()=getSystemService(NotificationManager::class.java)
fun Context.note(title:String,sub:String):Notification.Builder {
 nm().createNotificationChannel(NotificationChannel("save","保存とリンク受付",NotificationManager.IMPORTANCE_LOW))
 return Notification.Builder(this,"save").apply{
  if(Build.VERSION.SDK_INT>=31)setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
 }.setSmallIcon(R.drawable.icon).setColor(mint)
 .setContentTitle(title).setContentText(sub).setOnlyAlertOnce(true).setOngoing(true)
 .setVisibility(Notification.VISIBILITY_PRIVATE)
}
fun Context.open(a:String)=PendingIntent.getActivity(this,a.hashCode(),Intent(this,if(a=="paste") Paste::class.java else Main::class.java).setAction(a),PendingIntent.FLAG_IMMUTABLE)
fun Context.act(a:String)=PendingIntent.getBroadcast(this,a.hashCode(),Intent(this,Actions::class.java).setAction(a),PendingIntent.FLAG_IMMUTABLE)
fun Notification.Builder.btn(s:String,p:PendingIntent)=addAction(Notification.Action.Builder(null,s,p).build())

fun Context.ready(){
 if(Probe.busy)return
 if(Offer.url!=null){Offer.show(this);return}
 if(Detection.showSuggestion(this))return
 val last=prefs().getString("last","未設定")
 val url=Detection.url
 val detail=Detection.status+Prefetch.label(url)
 val b=note(if(url==null)"リンクを貼り付けて保存" else "動画を検出",detail).setStyle(Notification.BigTextStyle().bigText(detail+"\n前回　$last"))
 if(url!=null)b.btn("形式を選ぶ",probeAction(url,true))
 if(Detection.allowed(this))b.btn("再確認",act("refresh"))
 nm().notify(1,b.btn("ペースト",open("paste")).build())
}
object Detection {
 var url:String?=null
 var status="再生情報を確認中"
 var change:(()->Unit)?=null
 var listener:Listener?=null
 fun allowed(c:Context)=c.nm().isNotificationListenerAccessGranted(ComponentName(c,Listener::class.java))
 fun update(c:Context,found:String?,text:String){
  if(url==found && status==text)return
  url=found;status=text;Prefetch.schedule(c,found);change?.invoke();c.ready()
 }
 private var watching=false
 private var lastBind=-60000L
 private lateinit var app:Context
 private val component get()=ComponentName(app,Listener::class.java)
 private val mgr get()=app.getSystemService(MediaSessionManager::class.java)
 private val controllers=mutableListOf<MediaController>()
 private val changed=MediaSessionManager.OnActiveSessionsChangedListener{refresh()}
 private val callback=object:MediaController.Callback(){
  override fun onMetadataChanged(m:MediaMetadata?){read()}
  override fun onPlaybackStateChanged(s:PlaybackState?){read()}
  override fun onSessionDestroyed(){ui.post{refresh()}}
 }
 private fun clear(){
  controllers.forEach{it.unregisterCallback(callback)}
  controllers.clear()
 }
 private fun stop(){
  forceRefresh()
  clear()
  if(watching)runCatching{mgr.removeOnActiveSessionsChangedListener(changed)}
  watching=false
 }
 fun check(c:Context){
  app=c.applicationContext
  if(!allowed(app)){stop();update(app,null,"通知アクセス未許可");return}
  if(listener==null && SystemClock.elapsedRealtime()-lastBind>30000){
   lastBind=SystemClock.elapsedRealtime()
   runCatching{NotificationListenerService.requestRebind(component)}
  }
  if(!watching)watching=runCatching{
   mgr.addOnActiveSessionsChangedListener(changed,component,ui)
  }.isSuccess
  refresh()
 }
 private fun refresh(){
  clear()
  try{
   controllers.addAll(mgr.getActiveSessions(component))
   controllers.forEach{it.registerCallback(callback,ui)}
   read()
  }catch(e:SecurityException){
   stop()
   update(app,null,if(allowed(app))"再生情報へのアクセス拒否" else "通知アクセス未許可")
  }catch(e:IllegalStateException){update(app,null,"再生情報を取得できません・再確認してください")}
 }
 private val recent=LookupCache()
 fun forceRefresh(){recent.clear();resetSearch()}
 fun verify(u:String,info:JSONObject):Boolean{
  val track=current?:return true
  val id=resolved?.id?:return true
  if(u!=url||u!="https://www.youtube.com/watch?v="+id)return true
  if(confirms(track,id,info)){
   recent.remember(track,id,SystemClock.elapsedRealtime())
   return true
  }
  recent.clear()
  resolved=MatchResult(null,"動画情報が不一致・共有を使用")
  read()
  return false
 }
 private var pendingSelection:Track?=null
 fun selectWhenReady(){if(resolved==null)pendingSelection=current}
 private var current:Track?=null
 private var resolved:MatchResult?=null
 @Volatile private var generation=0
 private val pool=java.util.concurrent.Executors.newSingleThreadExecutor()
 private var suggestionIndex=0
 private var dismissed=false
 private var searchId=""
 fun searching(id:String)=searchId==id&&id.isNotEmpty()
 fun showSuggestion(c:Context):Boolean{
  if(dismissed||url!=null)return false
  val list=resolved?.candidates?:return false
  val item=list.getOrNull(suggestionIndex)?:return false
  val key="$generation/$suggestionIndex"
  val detail="候補 "+(suggestionIndex+1)+"/"+list.size+"　"+item.author+"　"+(item.seconds/60)+":"+("%02d".format(item.seconds%60))
  val b=c.note(item.title,detail).setStyle(Notification.BigTextStyle().bigText(detail+"\n"+item.title+"\n再生中の動画か確認してください"))
  b.btn("この候補",c.probeAction("https://www.youtube.com/watch?v="+item.id))
  if(list.size>1)b.btn("次の候補",c.act("candidateNext/$key"))
  b.btn("再確認",c.act("refresh"))
  c.nm().notify(1,b.build())
  return true
 }
 fun suggestionAction(c:Context,a:String){
  if(a.substringAfter("/")!="$generation/$suggestionIndex")return
  val size=resolved?.candidates?.size?:return
  if(size==0)return
  if(a.startsWith("candidateClose/")){dismissed=true;read()} else suggestionIndex=(suggestionIndex+1)%size
  c.ready()
 }
 private fun endSearch(id:String){
  if(id==searchId)searchId=""
  LookupService.end(id)
 }
 fun resetSearch(){
  val previous=searchId
  if(previous.isNotEmpty()){
   endSearch(previous)
   thread{runCatching{Engine.dl.destroyProcessById(previous)}}
  }
  suggestionIndex=0;dismissed=false
  generation++;current=null;resolved=null;pendingSelection=null
 }
 private fun search(track:Track){
  if(current==track)return
  resetSearch()
  current=track
  val started=SystemClock.elapsedRealtime()
  recent.find(track,started)?.let{
   resolved=MatchResult(it,"照合済み")
   measureStage("lookup-cache",started)
   return
  }
  val token=generation
  ui.postDelayed({
   if(token==generation && allowed(app) && app.prefs().getBoolean("lookup",false)){
    val id=UUID.randomUUID().toString()
    searchId=id
    runCatching{app.startForegroundService(Intent(app,LookupService::class.java).putExtra("job",id))}
    pool.execute{
     val power=TransferLock(app,"Lookup")
     try{
      power.hold(60000L)
     if(token==generation && allowed(app) && app.prefs().getBoolean("lookup",false)){
      val result=try{
       Engine.init(app)
       var attempt=0
       searchTrack(track){query->
       check(token==generation && allowed(app) && app.prefs().getBoolean("lookup",false))
       val request=YoutubeDLRequest(query).addOption("--flat-playlist").addOption("--socket-timeout",10).addOption("--retries",1).addOption("-J")
       val localized=prefersJapanese(track)&&attempt!=1
       attempt++
       if(localized)request.addOption("--extractor-args","youtube:lang=ja")
       val json=Engine.dl.execute(request,id,false,null).out
       measureStage(if(localized)"search-ja" else "search-default",started)
       JSONObject(json)
       }
      }catch(e:Exception){
       val why=when{
        e.message.orEmpty().contains("SSL",true)->"通信証明書エラー"
        e.message.orEmpty().contains("timed out",true)->"検索タイムアウト"
        else->"検索失敗・再確認"
       }
       android.util.Log.w("LSLookup","search failed: "+e.javaClass.simpleName)
       MatchResult(null,why)
      }
      ui.post{if(token==generation){measureStage("lookup",started);resolved=result;read()}}
     }
     }finally{
      power.release()
      ui.post{endSearch(id)}
     }
    }
   }
  },350L)
 }
 private fun read(){
  if(!allowed(app)){stop();update(app,null,"通知アクセス未許可");return}
  val route=if(listener!=null)"接続済み" else if(watching)"直接監視" else "直接照会"
  val active=controllers.filter{it.playbackState?.state in listOf(PlaybackState.STATE_PLAYING,PlaybackState.STATE_BUFFERING,PlaybackState.STATE_CONNECTING)}
  val player=active.firstOrNull()?:controllers.firstOrNull{it.playbackState?.state==PlaybackState.STATE_PAUSED}
  if(player==null)resetSearch()
  if(player==null)return update(app,null,"$route・再生情報なし")
  val m=player.metadata
  val pkg=player.packageName
  val playerName=when(pkg){"com.google.android.youtube"->"YouTube";"jp.nicovideo.android"->"ニコニコ";else->pkg}
  val url=mediaLink(pkg,m?.getString(MediaMetadata.METADATA_KEY_MEDIA_URI),m?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID),
    listOf(MediaMetadata.METADATA_KEY_ART_URI,MediaMetadata.METADATA_KEY_ALBUM_ART_URI,MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI).map{m?.getString(it)})
  val state=if(active.isEmpty())"一時停止" else "再生中"
  if(url==null && pkg=="com.google.android.youtube" && app.prefs().getBoolean("lookup",false)){
   val title=m?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty().trim()
   val author=m?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty().ifBlank{m?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST).orEmpty()}.trim()
   val seconds=(m?.getLong(MediaMetadata.METADATA_KEY_DURATION)?:0L)/1000
   if(title.isNotEmpty()&&author.isNotEmpty()&&seconds>0){
    search(Track(title,author,seconds))
    val result=resolved
    val found=result?.id?.let{"https://www.youtube.com/watch?v="+it}
    val label=when{
     found!=null->"動画を照合済み"
     !result?.candidates.isNullOrEmpty() && !dismissed->"通知で候補を確認"
     else->result?.status?:"動画IDを検索中"
    }
    update(app,found,"YouTube・"+state+"・"+label)
    if(found!=null&&pendingSelection==current&&!Probe.busy&&Offer.url==null){
     pendingSelection=null
     runCatching{app.startForegroundService(app.probeIntent(found).putExtra("detected",true))}
    }
    return
   }
  }
  resetSearch()
  update(this.app,url,"$route・$playerName・$state・"+if(url!=null)"動画リンクあり" else "URLなし（共有を使用）")
 }
}
class Listener:NotificationListenerService(){
 private val refreshPlayer=Runnable{if(Detection.listener===this)Detection.check(this)}
 override fun onNotificationPosted(sbn:android.service.notification.StatusBarNotification){
  if(sbn.packageName!="com.google.android.youtube"&&sbn.packageName!="jp.nicovideo.android")return
  ui.removeCallbacks(refreshPlayer)
  ui.postDelayed(refreshPlayer,180)
 }
 override fun onListenerConnected(){
  Detection.listener=this
  Detection.check(this)
 }
 override fun onListenerDisconnected(){
  if(Detection.listener===this){Detection.listener=null;Detection.check(this)}
 }
}
class Paste:Activity(){
 var used=false
 override fun onWindowFocusChanged(f:Boolean){
  super.onWindowFocusChanged(f)
  if(f&&!used){
   used=true
   val s=getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString()
   val url=sharedLink(s)
   if(url!=null)startForegroundService(probeIntent(url))
   else nm().notify(5,note("動画リンクが見つかりません","URLをコピーして再度ペーストしてください").setOngoing(false).build())
   finish()
  }
 }
}
object Engine{
 fun inspect(url:String,id:String?,cancelled:()->Boolean={false}):JSONObject{
  val start=SystemClock.elapsedRealtime()
  check(!cancelled())
  val target=mediaLink("",url,null,emptyList())
  val youtube=target?.startsWith("https://www.youtube.com/watch?")==true
  val quick=if(youtube)runCatching{
   val req=request(url).addOption("--extractor-args","youtube:player_client=visionos;skip=hls").addOption("-J")
   JSONObject(dl.execute(req,id,false,null).out)
  }.getOrNull() else null
  check(!cancelled())
  if(quick!=null&&quick.optString("id")==target?.substringAfter("v=")&&hasHd(quick)){
   measureStage("inspect-hd",start)
   return quick
  }
  val full=JSONObject(dl.execute(request(url).addOption("-J"),id,false,null).out)
  if(youtube)check(full.optString("id")==target?.substringAfter("v="))
  check(!cancelled())
  measureStage("inspect-full",start)
  return full
 }

 val dl=YoutubeDL.getInstance()
 @Volatile private var path:String?=null
 @Synchronized fun init(c:Context){dl.init(c.applicationContext);FFmpeg.getInstance().init(c.applicationContext);path=File(c.cacheDir,"extractor").absolutePath}
 fun request(url:String)=YoutubeDLRequest(url).addOption("--no-playlist").addOption("--socket-timeout",20).apply{path?.let{addOption("--cache-dir",it)}}
}
object Queue{
 var running=false
 var paused=false
 var status=""
 var redraw:(()->Unit)?=null
 fun get(c:Context)=JSONArray(c.prefs().getString("jobs","[]"))
 fun save(c:Context,a:JSONArray){c.prefs().edit().putString("jobs",a.toString()).commit();redraw?.invoke()}
 fun start(c:Context){
  if(!running&&get(c).length()>0){paused=false;running=true;c.startForegroundService(Intent(c,Worker::class.java))}
 }
 fun add(c:Context,url:String,title:String,ch:Choice){
  save(c,get(c).put(JSONObject().put("uid",UUID.randomUUID().toString()).put("url",url).put("title",title).put("name",ch.name).put("fmt",ch.selector).put("type",ch.type)))
  if(!paused)start(c)
 }
}
object Offer {
 var url:String?=null
 private var title=""
 private var groups=listOf<FormatGroup>()
 private var group=-1
 private var index=0
 private var token=""
 private var last:String?=null
 fun begin(c:Context,u:String,name:String,choices:List<Choice>,id:String){
  url=u;title=name;groups=formatGroups(choices);group=-1;index=0;token=id
  last=c.prefs().getString("last",null)
  show(c)
 }
 fun show(c:Context){
  val selected=groups.getOrNull(group)
  val key="$token:$group:$index"
  if(selected==null){
   val hint=when{
    last==null->"形式を選択"
    groups.any{g->g.items.any{it.name==last}}->"前回　$last"
    else->"前回の指定は利用できません"
   }
   val b=c.note(title,"$hint　・　本体タップで戻る").setContentIntent(c.act("close:$key"))
   groups.forEachIndexed{n,g->b.btn(g.label,c.act("group$n:$key"))}
   c.nm().notify(1,b.build())
   return
  }
  val ch=selected.items[index]
  val b=c.note(title,(if(ch.name==last)"前回　" else "")+ch.name+"　"+(index+1)+"/"+selected.items.size)
  b.btn(if(Queue.get(c).length()>0)"追加" else "保存",c.act("add:$key"))
  if(selected.items.size>1)b.btn(if(selected.label=="音声")"次の音声形式" else "次の画質",c.act("next:$key"))
  b.btn("形式に戻る",c.act("back:$key"))
  c.nm().notify(1,b.build())
 }
 fun choose(c:Context,a:String){
  val u=url?:return c.ready()
  if(a.substringAfter(":")!="$token:$group:$index")return
  val action=a.substringBefore(":")
  val selected=groups.getOrNull(group)
  when{
   action=="close" -> url=null
   action=="back" -> {group=-1;index=0}
   action.startsWith("group") -> {
    val n=action.removePrefix("group").toIntOrNull()?:return
    index=groups.getOrNull(n)?.initial(last)?:return
    group=n
   }
   action=="next" && selected!=null -> index=selected.next(index)
   action=="add" && selected!=null -> {
    url=null
    Queue.add(c,u,title,selected.items[index])
   }
   else->return
  }
  c.ready()
 }
}
class Actions:BroadcastReceiver(){
 override fun onReceive(c:Context,i:Intent){
  if(i.action.orEmpty().startsWith("candidate")){Detection.suggestionAction(c,i.action!!);return}
  if(i.action.orEmpty().contains(":")){Offer.choose(c,i.action!!);return}
  when(i.action){
   "stop","pause"->Worker.instance?.interrupt(i.action=="pause")
   "resume"->Queue.start(c)
   "queue"->{
    val jobs=Queue.get(c)
    val lines=(0 until minOf(6,jobs.length())).joinToString("\n"){n->(n+1).toString()+"  "+jobs.getJSONObject(n).getString("title").take(38)}
    c.nm().notify(6,c.note("保存キュー "+jobs.length()+"件","現在の順番").setStyle(Notification.BigTextStyle().bigText(lines)).setOngoing(false).btn("閉じる",c.act("hideQueue")).build())
   }
   "hideQueue"->c.nm().cancel(6)
   "cancelProbe"->Probe.cancel()
   "dismissProbe"->c.ready()
   "refresh"->{Detection.forceRefresh();Detection.check(c);c.ready()}
   else->{Detection.check(c);c.ready()}
  }
 }
}
class Worker:Service(){
 private val power by lazy{TransferLock(this,"Download")}
 override fun onDestroy(){power.release();super.onDestroy()}
 companion object{var instance:Worker?=null}
 override fun onBind(i:Intent?)=null
 @Volatile var signal=""
 @Volatile var id=""
 fun interrupt(pause:Boolean){
  if(id.isEmpty()||signal!="")return
  signal=if(pause)"pause" else "stop"
  val key=id
  thread{for(job in listOf(key,"$key-0","$key-1"))Engine.dl.destroyProcessById(job)}
 }
 override fun onStartCommand(i:Intent?,flags:Int,startId:Int):Int{
  instance=this;next();return START_NOT_STICKY
 }
 fun next(){
  val a=Queue.get(this)
  if(a.length()==0||Queue.paused){
   power.release()
   Queue.running=false;Queue.status="";instance=null;stopForeground(STOP_FOREGROUND_REMOVE)
   if(Queue.paused)nm().notify(4,note("一時停止中","残り "+a.length()+" 件").btn("再開",act("resume")).build())
   Queue.redraw?.invoke();stopSelf();return
  }
  nm().cancel(4)
  val j=a.getJSONObject(0)
  id=j.getString("uid");signal=""
  val dir=File(filesDir,id)
  val title=j.getString("title")
  fun progress(line:String,p:Int=-1){
   Queue.status=line
   val b=note(title,line).setSubText("待機 "+(Queue.get(this).length()-1)+"件").setProgress(100,p.coerceAtLeast(0),p<0)
    .btn("一時停止",act("pause")).btn("中止",act("stop")).btn("キュー",act("queue"))
   b.setCategory(Notification.CATEGORY_PROGRESS)
   startForeground(2,b.build());Queue.redraw?.invoke()
  }
  progress("準備中")
  val started=SystemClock.elapsedRealtime()
  power.hold(30*60*1000L)
  thread{
   val result=runCatching{
    Engine.init(this);dir.mkdirs()
    val type=j.getString("type")
    val url=j.getString("url")
    val cached=RecentInfo.get(url)
    fun options(base:YoutubeDLRequest):YoutubeDLRequest {
    val req=base.addOption("--concurrent-fragments",4).addOption("-f",j.getString("fmt")).addOption("-o",File(dir,"media.%(ext)s").path).addOption("--newline").addOption("--no-mtime")
    if(type !in listOf("webm","mp4"))req.addOption("-x").addOption("--audio-format",type).addOption("--audio-quality","192K")
    else req.addOption("--merge-output-format",type)
    return req
    }
    check(signal=="")
    var time=0L
    fun transfer(req:YoutubeDLRequest){
    Engine.dl.execute(req,id,false){p,eta,line->
     if(signal.isNotEmpty())Engine.dl.destroyProcessById(id)
     val now=SystemClock.elapsedRealtime()
     if(now-time>750||line.startsWith("[Merger]")){
      time=now
      val msg=if(line.startsWith("[download]")&&line.contains("%"))line.substringAfter("]").trim() else if(line.startsWith("[Merger]"))"結合中" else "処理中"
      ui.post{if(signal==""&&id==j.getString("uid"))progress(msg,if(msg.contains("%"))p.toInt().coerceIn(0,100) else -1)}
     }
    }
    check(signal=="")
    }
    var reused=false
    var refreshed=false
    if(cached!=null&&type in listOf("mp4","webm")){
     val parts=runCatching{directParts(JSONObject(cached),j.getString("fmt"))}.getOrNull()
     if(parts!=null){
      val ffmpeg=File(applicationInfo.nativeLibraryDir,"libffmpeg.so")
      val root=File(noBackupFilesDir,"youtubedl-android/packages")
      val libs=listOf("python","ffmpeg").joinToString(":"){File(root,"$it/usr/lib").path}
      val key=id
      val cancelled={signal!=""||id!=key}
      val report={line:String,p:Int->
       ui.post{if(!cancelled())progress(line,p)}
       Unit
      }
      if(!useFreshStreams(parts.sumOf{it.bytes}))try{
       parallelSave(parts,dir,type,ffmpeg,libs,cancelled=cancelled,progress=report)
       measureStage("parallel-ok",started)
       reused=true
      }catch(e:Exception){
       check(!cancelled())
       val reason=e.message?.takeIf{it.matches(Regex("HTTP [0-9]+ sizeMatch=(true|false)|Mux failed|Size mismatch|Slow start"))}
       android.util.Log.i("LinkSaveTiming","parallel-error "+(reason?:e.javaClass.simpleName))
       measureStage("parallel-fallback",started)
      }
      if(!reused&&!cancelled()){
       refreshed=true
       val selectors=j.getString("fmt").split("+")
       val lock=Any()
       val completed=LongArray(2)
       val total=parts.sumOf{it.bytes}
       val fetch={n:Int,dst:File->
        val job="$key-$n"
        val req=Engine.request(url).addOption("-f",selectors[n]).addOption("-o",dst.path)
          .addOption("--newline").addOption("--no-mtime").addOption("--no-part")
          // Validate original bytes before the final FFmpeg remux. FixupM4a changes the length.
          .addOption("--fixup","never")
          .addOption("--no-continue").addOption("--force-overwrites")
        measureStage("stream-$n-start",started)
        Engine.dl.execute(req,job,false){pct,_,_->
         if(cancelled())Engine.dl.destroyProcessById(job)
         else if(pct>=0)synchronized(lock){
          completed[n]=(parts[n].bytes*pct.coerceAtMost(100f)/100).toLong()
          val now=SystemClock.elapsedRealtime()
          if(now-time>650){
           time=now
           val count=completed.sum()
           val percent=(100*count/total).toInt()
           report("%d%%　%.1f / %.1f MB".format(percent,count/1e6,total/1e6),percent)
          }
         }
        }
        measureStage("stream-$n-end",started)
       }
       try{
        report("映像と音声を並列取得中",-1)
        parallelSave(parts,dir,type,ffmpeg,libs,fetch,cancelled,report)
        measureStage("parallel-refresh-ok",started)
        reused=true
       }catch(failure:Exception){
        check(!cancelled())
        android.util.Log.i("LinkSaveTiming","refresh-error "+when(failure.message){
         "Mux failed","Size mismatch"->failure.message
         else->errorHint(failure)
        })
       }
      }
     }
    }
    if(cached!=null&&!reused&&!refreshed){
     val metadata=File.createTempFile("lsinfo",".json",cacheDir)
     try{
      val info=JSONObject(cached)
      for(field in listOf("requested_downloads","requested_formats","_filename","filepath"))info.remove(field)
      metadata.writeText(info.toString())
      transfer(options(YoutubeDLRequest(emptyList()).addOption("--load-info-json",metadata.absolutePath).addOption("--socket-timeout",15)))
      reused=true
     }catch(e:Exception){
      check(signal=="")
      android.util.Log.i("LinkSaveTiming","cache-error "+errorHint(e))
      measureStage("cache-retry",started)
     }finally{metadata.delete()}
    }
    if(!reused){check(signal=="");transfer(options(Engine.request(url)))}
    check(signal=="")
    measureStage(if(refreshed&&reused)"download-refreshed" else if(reused)"download-cache" else "download",started)
    val file=File(dir,"media."+type)
    check(file.length()>0)
    val values=ContentValues().apply{
     put("_display_name",title.replace(Regex("[^\\p{L}\\p{N} _.-]"),"_").take(90)+"."+type)
     put("relative_path","Download/LinkSave");put("is_pending",1)
     put("mime_type",when(type){"mp4","webm"->"video/$type";"m4a"->"audio/mp4";"opus"->"audio/ogg";else->"audio/mpeg"})
    }
    val uri=contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values)!!
    try{
     contentResolver.openOutputStream(uri)!!.use{o->file.inputStream().use{it.copyTo(o)}}
     check(signal=="");values.clear();values.put("is_pending",0);check(contentResolver.update(uri,values,null,null)>0)
    }catch(e:Exception){contentResolver.delete(uri,null,null);throw e}
   }
   ui.post{
    measureStage(if(result.isSuccess)"saved" else "interrupted",started)
    android.util.Log.i("LinkSaveTiming","interactiveAtFinish="+getSystemService(PowerManager::class.java).isInteractive)
    val q=Queue.get(this)
    if(result.isSuccess||signal!="pause"){
     if(q.optJSONObject(0)?.optString("uid")==id)q.remove(0)
     dir.deleteRecursively()
     if(result.isSuccess){prefs().edit().putString("last",j.getString("name")).apply();ready()}
     if(signal==""||result.isSuccess)nm().notify(id.hashCode(),note(if(result.isSuccess)"保存完了" else "保存失敗",if(result.isSuccess)title else errorHint(result.exceptionOrNull())).setOngoing(false).setAutoCancel(true).build())
    }else Queue.paused=true
    Queue.save(this,q);next()
   }
  }
 }
 override fun onTimeout(startId:Int,fgsType:Int){interrupt(true);stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()}
}

class Main:Activity(){
 lateinit var page:LinearLayout
 lateinit var list:LinearLayout
 lateinit var input:EditText
 lateinit var detectionLabel:TextView
 lateinit var message:TextView
 var serial=0
 fun LinearLayout.label(s:String,size:Int=15)=TextView(this@Main).also{
  it.text=s;it.textSize=size.toFloat();it.setTextColor(Color.WHITE);it.setPadding(8,18,8,10);addView(it)
 }
 fun LinearLayout.action(s:String,fn:()->Unit){
  addView(Button(this@Main).apply{text=s;isAllCaps=false;setTextColor(mint);setBackgroundColor(Color.rgb(46,53,50));setOnClickListener{fn()}})
 }
 override fun onCreate(state:Bundle?){
  super.onCreate(state)
  page=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setBackgroundColor(Color.rgb(29,33,32));setPadding(42,120,42,120)}
  setContentView(ScrollView(this).apply{setBackgroundColor(Color.rgb(29,33,32));addView(page)})
  page.label("↓  LinkSave",28)
  input=EditText(this).apply{hint="動画リンク";setSingleLine();inputType=17}
  page.addView(input)
  page.action("リンクを解析"){analyze(input.text.toString())}
  page.action("ペーストして解析"){analyze(getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString())}
  message=page.label("保存先　Download / LinkSave",13)
  list=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL};page.addView(list)
  page.label("自動検出",19)
  detectionLabel=page.label(Detection.status,14)
  page.addView(Switch(this).apply{
   text="YouTubeで動画IDを自動検索"
   isChecked=prefs().getBoolean("lookup",false)
   setOnCheckedChangeListener{_,value->
    prefs().edit().putBoolean("lookup",value).apply()
    Detection.forceRefresh();Detection.check(this@Main)
   }
  })
  page.label("オンにすると再生中・一時停止中のタイトルと投稿者をYouTube検索に送信します。タイトル・投稿者・長さが一致する候補が1件のときだけ採用します。",13)
  page.addView(Switch(this).apply{
   text="検出後に画質を先読み"
   isChecked=prefs().getBoolean("prefetch",true)
   setOnCheckedChangeListener{_,value->
    prefs().edit().putBoolean("prefetch",value).apply()
    Prefetch.schedule(this@Main,Detection.url);ready()
   }
  })
  page.label("通信と電池を使用します。動画の保存は通知で選択したときだけ開始します。",13)
  page.action("再確認"){Detection.forceRefresh();Detection.check(this);ready()}
  page.action("検出した動画を解析"){analyze(Detection.url)}
  page.label("設定",19)
  page.action("常駐通知を表示"){
   if(Build.VERSION.SDK_INT>=33&&!nm().areNotificationsEnabled())requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"),1) else ready()
  }
  page.label("自動検出は任意です。通知へのアクセスを許可すると、再生情報から対応する動画URLを確認します。取得できない場合は共有を使ってください。",13)
  page.action("通知アクセス設定"){startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))}
  page.action("yt-dlp を更新"){
   if(Queue.running)return@action
   message.text="更新中…"
   thread{
    val m=runCatching{Engine.init(this);Engine.dl.updateYoutubeDL(this);"更新確認完了"}.getOrDefault("更新できませんでした")
    ui.post{message.text=m}
   }
  }
  if(Build.VERSION.SDK_INT>=33&&!nm().areNotificationsEnabled())requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"),1)
  accept(intent)
 }
 override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<out String>,grantResults:IntArray){super.onRequestPermissionsResult(requestCode,permissions,grantResults);ready()}
 override fun onResume(){super.onResume();Detection.change={detectionLabel.text=Detection.status};Detection.check(this);detectionLabel.text=Detection.status;Queue.redraw={draw()};draw();ready()}
 override fun onPause(){Detection.change=null;Queue.redraw=null;super.onPause()}
 override fun onNewIntent(i:Intent){super.onNewIntent(i);accept(i)}
 fun accept(i:Intent){
  when(i.action){
   Intent.ACTION_SEND->analyze(i.getStringExtra(Intent.EXTRA_TEXT))


  }
 }
 fun draw(){
  list.removeAllViews()
  val a=Queue.get(this)
  list.label("保存キュー　"+a.length()+"件",20)
  if(a.length()>0&&!Queue.running)list.action("保存を再開"){Queue.start(this)}
  for(k in 0 until a.length()){
   val j=a.getJSONObject(k)
   list.label((k+1).toString()+"　"+j.getString("title")+"\n"+j.getString("name"))
   if(k==0){
    list.label(Queue.status,13)
    if(Queue.running){
     list.action("一時停止"){Worker.instance?.interrupt(true)}
     list.action("中止"){Worker.instance?.interrupt(false)}
    }
   }else{
    if(k>1)list.action("順番を上げる"){
     val t=a.get(k-1);a.put(k-1,j);a.put(k,t);Queue.save(this,a)
    }
    list.action("待機から削除"){a.remove(k);Queue.save(this,a)}
   }
  }
 }
 fun analyze(s:String?){
  val url=sharedLink(s)?:run{message.text="動画リンクが見つかりません";return}
  val token=++serial
  input.setText(url);message.text="保存できる形式を確認中…"
  thread{
   val res=runCatching{
    Engine.init(this)
    val cached=RecentInfo.get(url)
    val info=if(cached!=null)JSONObject(cached) else Prefetch.join(url)?:Engine.inspect(url,null)
    if(cached==null&&choices(info).isNotEmpty())RecentInfo.put(url,info)
    info.optString("title","動画") to choices(info)
   }
   ui.post{
    if(isDestroyed||isFinishing||token!=serial)return@post
    val data=res.getOrNull()
    if(data==null||data.second.isEmpty()){
     message.text="解析失敗　"+errorHint(res.exceptionOrNull());return@post
    }
    val (title,opts)=data
    val last=prefs().getString("last",null)
    val groups=formatGroups(opts)
    message.text=if(last!=null&&opts.none{it.name==last})"前回の形式は選べません。別の形式を選択してください。" else title
    fun selectGroup(){
     val labels=groups.map{g->g.label+(if(g.items.any{it.name==last})"　（前回）" else "")}
     AlertDialog.Builder(this).setTitle(title).setItems(labels.toTypedArray()){_,n->
      val group=groups[n]
      val rows=group.items.map{(if(it.name==last)"前回　" else "")+it.name}
      AlertDialog.Builder(this).setTitle(group.label).setItems(rows.toTypedArray()){_,i->
       Queue.add(this,url,title,group.items[i]);message.text="キューに追加しました";input.setText("")
      }.setNegativeButton("形式に戻る"){_,_->selectGroup()}.show()
     }.setNegativeButton("キャンセル",null).show()
    }
    selectGroup()
   }
  }
 }
}





