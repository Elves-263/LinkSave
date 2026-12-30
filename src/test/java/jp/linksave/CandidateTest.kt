package jp.linksave
import org.junit.Test
import org.junit.Assert.*
import org.json.*
class CandidateTest{
 val t=Track("長いシリーズのタイトルその123 カット版","投稿者",89)
 fun row(id:String,title:String=t.title,by:String=t.author,sec:Int=90)=JSONObject().put("title",title).put("id",id).put("channel",by).put("duration",sec)
 fun info(vararg rows:JSONObject)=JSONObject().put("entries",JSONArray(rows.toList()))
 @Test fun similarNeedsUser(){
  val r=match(t,info(row("12345678901",t.title+" 続編")))
  assertNull(r.id);assertEquals(1,r.candidates.size)
 }
 @Test fun sameNameDifferentChannel(){val r=match(t,info(row("12345678901",by="別人")));assertNull(r.id);assertEquals(1,r.candidates.size)}
 @Test fun ambiguous(){val r=match(t,info(row("12345678901"),row("abcdefghijk")));assertNull(r.id);assertEquals(2,r.candidates.size)}
 @Test fun unrelated(){assertTrue(match(t,info(row("12345678901","別作品"))).candidates.isEmpty())}
 @Test fun keepFirst(){var n=0;val r=searchTrack(t){if(++n==1)info(row("12345678901",t.title+"!")) else info()};assertEquals(1,r.candidates.size);assertNull(r.id)}
 @Test fun titleOnly(){val r=searchTrack(t){if(it=="ytsearch24:"+t.title)info(row("abcdefghijk")) else info()};assertEquals("abcdefghijk",r.id)}
}
