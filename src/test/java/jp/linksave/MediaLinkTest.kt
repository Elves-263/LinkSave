package jp.linksave
import org.junit.Test
import org.junit.Assert.*
class MediaLinkTest {
 val pkg="com.google.android.youtube"
 val id="Abcd_123-XY"
 val url="https://www.youtube.com/watch?v=$id"
 @Test fun fromId(){assertEquals(url,mediaLink(pkg,null,id,listOf()))}
 @Test fun fromArt(){assertEquals(url,mediaLink(pkg,null,null,listOf("https://i.ytimg.com/vi/$id/hqdefault.jpg")))}
 @Test fun fromUri(){assertEquals(url,mediaLink("browser","https://youtu.be/$id?t=4",null,listOf()))}
 @Test fun fromNico(){assertEquals("https://www.nicovideo.jp/watch/sm123",mediaLink("jp.nicovideo.android",null,"sm123",listOf()))}
 @Test fun rejectUnknown(){assertNull(mediaLink("browser","https://youtube.com.example.org/watch?v=$id",id,listOf()))}
 @Test fun preferCurrent(){assertEquals(url,mediaLink(pkg,"https://www.youtube.com/shorts/$id","01234567890",listOf()))}
}
