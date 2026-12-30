package jp.linksave
import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*
class FormatsTest {
 @Test fun links(){
  assertEquals("https://example.org/watch?v=1",link("共有 https://example.org/watch?v=1。"))
  assertNull(link("file:///tmp/sample"))
 }
 fun formats(s:String)=choices(JSONObject("""{"formats":[$s]}"""))
 val video="""{"format_id":"137","vcodec":"avc","acodec":"none","height":1080,"ext":"mp4"}"""
 val audio="""{"format_id":"140","acodec":"aac","vcodec":"none","ext":"m4a"}"""
 @Test fun preferDirect720(){
  val direct=video.replace("1080","720").replace("137","136").replace("{","""{"protocol":"https","filesize":123,""")
  val manifest=direct.replace("136","232").replace("https","m3u8")
  assertEquals("136+140",formats("$direct,$manifest,$audio").single{it.type=="mp4"}.selector)
 }
 @Test fun requireHd(){
  assertFalse(hasHd(JSONObject(video.replace("1080","360").replace("none","aac"))))
  assertFalse(hasHd(JSONObject(video)))
  assertTrue(hasHd(JSONObject(video.replace("1080","720").replace("none","aac"))))
 }
 @Test fun merge(){
  assertTrue(formats(video).isEmpty())
  val options=formats(video+","+audio)
  assertEquals("137+140",options.first().selector)
  assertTrue(options.any{it.type=="mp3"})
 }
 @Test fun rejectDrm(){assertTrue(formats(video.replace("{","{\"has_drm\":true,")+","+audio).none{it.type=="mp4"})}
 @Test fun combined(){assertEquals("137",formats(video.replace("none","aac")).first().selector)}
}
