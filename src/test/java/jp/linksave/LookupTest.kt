package jp.linksave
import org.json.*
import org.junit.Test
import org.junit.Assert.*
class LookupTest {
 val track=Track("試験 A","作者",120)
 fun row(id:String)=JSONObject().put("title","試験　A").put("channel","作者").put("duration",121).put("id",id)
 fun find(vararg rows:JSONObject)=match(track,JSONObject().put("entries",JSONArray(rows.toList()))).id
 val a=row("12345678901")
 @Test fun exact(){assertEquals("12345678901",find(a,a))}
 @Test fun ambiguous(){assertNull(find(a,row("abcdefghijk")))}
 @Test fun wrongChannel(){assertNull(find(a.put("channel","別人")))}
 @Test fun wrongDuration(){assertNull(find(a.put("duration",123)))}
 @Test fun missing(){assertNull(find(a.put("duration",JSONObject.NULL)))}
}
