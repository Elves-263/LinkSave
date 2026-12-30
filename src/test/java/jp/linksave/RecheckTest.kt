package jp.linksave
import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*
class RecheckTest {
 val t=Track("タイトル","投稿者",90)
 val id="12345678901"
 fun info()=JSONObject().put("id",id).put("title",t.title).put("channel",t.author).put("duration",89)
 @Test fun same(){assertTrue(confirms(t,id,info()))}
 @Test fun changedId(){assertFalse(confirms(t,id,info().put("id","abcdefghijk")))}
 @Test fun changedChannel(){assertFalse(confirms(t,id,info().put("channel","他人")))}
 @Test fun changedTime(){assertFalse(confirms(t,id,info().put("duration",97)))}
 @Test fun ttl(){val c=LookupCache();c.remember(t,id,1);assertEquals(id,c.find(t,300000));assertNull(c.find(t,300001))}
 @Test fun strict(){val c=LookupCache();c.remember(t,id,1);assertNull(c.find(t.copy(seconds=91),2));c.clear();assertNull(c.find(t,3))}
}
