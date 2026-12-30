package jp.linksave
import org.json.*
import org.junit.Test
import org.junit.Assert.*
class SimilarTest {
 val t=Track("試験「同じ題名のシリーズ」第001話テスト", "作者@sample",89)
 fun item(id:String, title:String=t.title)=JSONObject().put("id",id).put("title",title).put("channel",t.author).put("duration",90)
 fun list(vararg rows:JSONObject)=JSONObject().put("entries",JSONArray(rows.toList()))
 @Test fun similar(){
  var n=0
  val result=searchTrack(t){if(++n==1)list(item("12345678901",t.title+"続編")) else list(item("abcdefghijk"))}
  assertEquals("abcdefghijk",result.id)
  assertEquals(2,n)
 }
 @Test fun ambiguous(){
  var n=0
  assertNull(searchTrack(t){n++;list(item("12345678901"),item("abcdefghijk"))}.id)
  assertEquals(1,n)
 }
 @Test fun invisible(){assertEquals("abcdefghijk",match(t,list(item("abcdefghijk","\u200B"+t.title))).id)}
 @Test fun direct(){assertEquals("https://www.youtube.com/watch?v=abcdefghijk",sharedLink("共有 https://youtu.be/abcdefghijk?si=test"))}
 @Test fun noLeak(){assertEquals("配信元が取得を拒否しました（403）",errorHint(Exception("HTTP 403 /secret")))}
}
