package jp.linksave
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale

data class Track(val title:String,val author:String,val seconds:Long)
data class Candidate(val id:String,val title:String,val author:String,val seconds:Long,val score:Int)
data class MatchResult(val id:String?,val status:String,val retry:Boolean=false,val candidates:List<Candidate> = emptyList())

private fun canonical(s:String)=Normalizer.normalize(s,Normalizer.Form.NFKC)
 .replace(Regex("[\\u200B\\uFEFF\\u200E\\u200F\\u2066-\\u2069]"),"").trim().replace(Regex("\\s+")," ")
private fun grams(s:String)=canonical(s).lowercase(Locale.ROOT).filter{it.isLetterOrDigit()}.windowed(2).toSet()

fun match(track:Track,info:JSONObject):MatchResult{
 val entries=info.optJSONArray("entries")?:return MatchResult(null,"候補なし",true)
 val exact=linkedMapOf<String,Candidate>()
 val suggestions=mutableListOf<Candidate>()
 val wanted=canonical(track.title)
 val by=canonical(track.author)
 val target=grams(wanted)
 var titles=0
 var authors=0
 for(i in 0 until entries.length()){
  val row=entries.optJSONObject(i)?:continue
  val id=row.optString("id")
  if(!id.matches(Regex("[A-Za-z0-9_-]{11}")))continue
  val title=canonical(row.optString("title"))
  val names=listOf("channel","uploader").map{canonical(row.optString(it))}.filter{it.isNotBlank()&&it!="null"}
  val duration=row.optLong("duration",0)
  if(title.isBlank()||title=="null"||names.isEmpty()||duration<=0||track.seconds<=0)continue
  val sameTitle=title==wanted
  val sameAuthor=by in names
  val delta=kotlin.math.abs(duration-track.seconds)
  if(sameTitle)titles++
  if(sameTitle&&sameAuthor)authors++
  val words=grams(title)
  val score=if(sameTitle)100 else 200*target.intersect(words).size/(target.size+words.size).coerceAtLeast(1)
  val item=Candidate(id,title,names.first(),duration,score+(if(sameAuthor)30 else 0)-delta.coerceAtMost(10).toInt())
  if(sameTitle&&sameAuthor&&delta<=2)exact[id]=item
  else if((sameTitle&&delta<=2)||(sameAuthor&&delta<=4&&score>=45))suggestions.add(item)
 }
 if(exact.size==1)return MatchResult(exact.keys.first(),"動画ID一致")
 if(exact.size>1)return MatchResult(null,"複数の動画が一致",false,exact.values.take(5))
 val reason=when{
  entries.length()==0 -> "検索結果なし"
  titles==0 -> "タイトル一致なし"
  authors==0 -> "投稿者一致なし"
  else -> "長さ一致なし"
 }
 return MatchResult(null,reason,true,suggestions.sortedByDescending{it.score}.distinctBy{it.id}.take(5))
}

fun searchTrack(track:Track,fetch:(String)->JSONObject):MatchResult{
 val title=canonical(track.title)
 val author=canonical(track.author)
 val short=title.codePoints().limit(18).toArray()
 val queries=linkedSetOf("$title $author",title,(String(short,0,short.size)+" "+author.substringBefore("@")).trim())
 val pool=org.json.JSONArray()
 var result=match(track,JSONObject().put("entries",pool))
 for(query in queries){
  if(query.isBlank())continue
  val info=try{fetch("ytsearch24:"+query)}catch(e:Exception){
   if(result.candidates.isNotEmpty())return result
   throw e
  }
  val entries=info.optJSONArray("entries")?:continue
  for(i in 0 until entries.length())entries.optJSONObject(i)?.let{pool.put(it)}
  result=match(track,JSONObject().put("entries",pool))
  if(!result.retry)return result
 }
 return result
}
fun errorHint(e:Throwable?):String {
 val msg=e?.message.orEmpty()
 return when{
  msg.contains("not available in your country",true)->"この地域では視聴できません"
  msg.contains("private video",true)->"非公開の動画です"
  msg.contains("sign in",true)||msg.contains("login required",true)->"ログインが必要です"
  msg.contains("requested format",true)->"選んだ形式を再取得してください"
  msg.contains("403")->"配信元が取得を拒否しました（403）"
  msg.contains("429")->"アクセス集中・時間をおいて再試行"
  msg.contains("timed out",true)->"通信がタイムアウトしました"
  msg.contains("no space",true)||msg.contains("ENOSPC")->"端末の空き容量が不足しています"
  e==null->"利用できる映像・音声の組み合わせがありません"
  else->"通信・公開状態・yt-dlpの更新を確認してください"
 }
}


fun confirms(track:Track,id:String,info:JSONObject):Boolean{
 if(info.optString("id")!=id || info.optBoolean("is_live"))return false
 val outcome=match(track,JSONObject().put("entries",org.json.JSONArray().put(info)))
 return outcome.id==id
}

class LookupCache {
 private data class Hit(val time:Long,val id:String)
 private val hits=linkedMapOf<Track,Hit>()
 fun remember(track:Track,id:String,now:Long){
  hits.remove(track)
  hits[track]=Hit(now,id)
  while(hits.size>3)hits.remove(hits.keys.first())
 }
 fun find(track:Track,now:Long):String?{
  hits.entries.removeAll{now-it.value.time !in 0L until 300000L}
  return hits[track]?.id
 }
 fun clear(){hits.clear()}
}

fun prefersJapanese(track:Track):Boolean =
 (track.title+track.author).any{it in '\u3041'..'\u3096'||it in '\u30a1'..'\u30fa'||it in '\uff66'..'\uff9d'}
