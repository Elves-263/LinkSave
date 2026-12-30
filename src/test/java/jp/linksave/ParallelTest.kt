package jp.linksave
import org.json.*
import org.junit.Assert.*
import org.junit.Test
class ParallelTest{
 fun row(id:String)=JSONObject().put("format_id",id).put("protocol","https").put("url","https://test.googlevideo.com/sample").put("filesize",37000)
 val video=row("398")
 val audio=row("140")
 val info=JSONObject().put("extractor_key","Youtube").put("formats",JSONArray().put(video).put(audio))
 fun pair()=directParts(info,"398+140")
 @Test fun both(){assertEquals(2,pair()?.size)}
 @Test fun missing(){audio.remove("filesize");assertNull(pair())}
 @Test fun restricted(){video.put("has_drm",true);assertNull(pair())}
 @Test fun stream(){info.put("is_live",true);assertNull(pair())}
 @Test fun host(){video.put("url","https://test.googlevideo.com.example.org/sample");assertNull(pair())}
 @Test fun single(){assertNull(directParts(info,"398"))}

 private val base=java.net.URL("https://a.googlevideo.com/path")
 @Test fun redirect(){
  assertEquals("b.googlevideo.com",redirectTarget(base,"https://b.googlevideo.com/test",4).host)
  assertEquals("/second",redirectTarget(base,"/second",0).path)
 }
 @Test fun denyRedirect(){
  for(location in listOf(null,"","http://a.googlevideo.com/path","https://a.googlevideo.com.evil.test","//example.com","https://user@b.googlevideo.com","https://b.googlevideo.com:9000"))
   assertTrue(runCatching{redirectTarget(base,location,0)}.isFailure)
  assertTrue(runCatching{redirectTarget(base,"/loop",5)}.isFailure)
 }

 @Test fun largeTransfers(){
  assertTrue(useFreshStreams(63000000))
  assertFalse(useFreshStreams(3600000))
 }
 @Test fun slow(){
  assertTrue(slowStart(3600000,180000,4100000000))
  assertFalse(slowStart(3600000,180000,3000000000))
  assertFalse(slowStart(3600000,700000,4100000000))
  assertFalse(slowStart(300000,180000,4100000000))
 }

 @Test fun filenames(){
  assertEquals(listOf("source-video.mp4","source-audio.m4a"),sourceNames("mp4"))
  assertEquals(listOf("source-video.webm","source-audio.webm"),sourceNames("webm"))
 }
}
