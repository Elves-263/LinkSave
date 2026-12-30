package jp.linksave

import java.net.URI

private val ytId = Regex("[A-Za-z0-9_-]{11}")
private val nicoId = Regex("(?:sm|so|nm)[0-9]{1,12}")
private fun yt(id:String?) = id?.takeIf(ytId::matches)?.let{"https://www.youtube.com/watch?v=$it"}
private fun nico(id:String?) = id?.takeIf(nicoId::matches)?.let{"https://www.nicovideo.jp/watch/$it"}

fun mediaLink(pkg:String, uri:String?, id:String?, images:List<String?>):String? {
 for(raw in listOfNotNull(uri,id)){
  val u=runCatching{URI(raw.trim())}.getOrNull()?:continue
  if(u.scheme !in listOf("https","http") || u.userInfo!=null) continue
  val host=u.host?.lowercase()?:continue
  val path=u.path.orEmpty().trim('/').split('/')
  val match=when(host){
   "www.youtube.com","youtube.com","m.youtube.com","music.youtube.com" -> when(path.first()){
    "watch" -> yt(u.query?.split('&')?.firstOrNull{it.startsWith("v=")}?.drop(2))
    "shorts","live","embed" -> yt(path.getOrNull(1))
    else -> null
   }
   "youtu.be" -> yt(path.first())
   "www.nicovideo.jp","nicovideo.jp","sp.nicovideo.jp" -> if(path.first()=="watch")nico(path.getOrNull(1)) else null
   "nico.ms" -> nico(path.first())
   else -> null
  }
  if(match!=null)return match
 }
 if(pkg=="com.google.android.youtube" || pkg=="com.google.android.apps.youtube.music"){
  yt(id)?.let{return it}
 }
 if(pkg=="jp.nicovideo.android" || pkg=="jp.nicovideo.android.live")nico(id)?.let{return it}
 for(raw in images.filterNotNull()){
  val u=runCatching{URI(raw)}.getOrNull()?:continue
  if(u.scheme!="https" || u.host !in listOf("i.ytimg.com","img.youtube.com","i1.ytimg.com","i2.ytimg.com","i3.ytimg.com","i4.ytimg.com"))continue
  val path=u.path.trim('/').split('/')
  if(path.size>=3&&path[0] in listOf("vi","vi_webp"))yt(path[1])?.let{return it}
 }
 return null
}

fun sharedLink(text:String?):String? {
 val raw=link(text)?:return null
 return mediaLink("",raw,null,emptyList())?:raw
}
