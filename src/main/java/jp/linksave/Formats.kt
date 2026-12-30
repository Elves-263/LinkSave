package jp.linksave
import org.json.*
fun link(s:String?)=Regex("https?://[^\\s<>\"　]+").find(s.orEmpty())?.value?.trimEnd('。',')','、')
data class Choice(val name:String,val selector:String,val type:String)
fun choices(info:JSONObject):List<Choice>{
 val arr=info.optJSONArray("formats")?:JSONArray().put(info)
 val fs=(0 until arr.length()).map{arr.getJSONObject(it)}.filter{!it.optBoolean("has_drm") && it.optString("format_id").matches(Regex("[a-zA-Z0-9_.-]+"))}
 fun JSONObject.hasCodec(k:String)=optString(k).let{it.isNotBlank()&&it!="none"&&it!="null"}
 // Prefer progressive/DASH HTTPS over manifest variants of the same resolution.
 val ranked=fs.sortedBy{if(it.optString("protocol")=="https"&&it.optLong("filesize")>0)1 else 0}
 val audio=ranked.filter{!it.hasCodec("vcodec")&&it.hasCodec("acodec")}
 val out=mutableListOf<Choice>()
 for(v in ranked.reversed()){
  val ext=v.optString("ext")
  if((v.has("vcodec")&&!v.hasCodec("vcodec"))||ext !in listOf("mp4","webm")||v.optInt("height")<=0)continue
  val a=audio.lastOrNull{it.optString("ext")==if(ext=="mp4")"m4a" else "webm"}
  val extra=if(v.hasCodec("acodec")||!v.has("acodec"))"" else if(a!=null)"+"+a.getString("format_id") else continue
  val fps=v.optInt("fps")
  out+=Choice(ext.uppercase()+"  "+v.optInt("height")+"p"+(if(fps>30)"  "+fps+"fps" else ""),v.getString("format_id")+extra,ext)
 }
 if(audio.isNotEmpty()||fs.any{it.hasCodec("acodec")}){
  for(t in listOf("m4a","opus","mp3"))out+=Choice("音声  "+t.uppercase()+(if(t=="mp3")" 192kbps" else ""),"bestaudio/best",t)
 }
 return out.distinctBy{it.name}
}


data class FormatGroup(val label:String,val items:List<Choice>){
 fun initial(last:String?)=items.indexOfFirst{it.name==last}.coerceAtLeast(0)
 fun next(index:Int)=(index+1)%items.size
}
fun formatGroups(options:List<Choice>):List<FormatGroup>{
 val groups=options.groupBy{when(it.type){"mp4"->"MP4";"webm"->"WebM";else->"音声"}}
 return listOf("MP4","WebM","音声").mapNotNull{label->
  val items=groups[label]?:return@mapNotNull null
  val sorted=if(label=="音声")items else items.sortedWith(
   compareByDescending<Choice>{it.name.substringAfter("  ").substringBefore("p").toIntOrNull()?:0}
   .thenByDescending{it.name.substringAfterLast(" ").removeSuffix("fps").toIntOrNull()?:0})
  FormatGroup(label,sorted)
 }
}

fun hasHd(info:JSONObject)=!info.optBoolean("is_live")&&choices(info).any{
 it.type=="mp4"&&(it.name.substringAfter("  ").substringBefore("p").toIntOrNull()?:0)>=720
}
