package jp.linksave
import org.junit.Test
import org.junit.Assert.*
class GroupTest {
 private fun item(type:String,q:String)=Choice(type.uppercase()+"  "+q,q,type)
 private val groups=formatGroups(listOf(item("webm","720p"),item("mp4","480p"),item("m4a","M4A"),item("mp4","1080p"),item("mp3","MP3"),item("mp4","720p"),item("mp4","720p 60fps")))
 @Test fun order(){assertEquals(listOf("MP4","WebM","音声"),groups.map{it.label})}
 @Test fun quality(){assertEquals(listOf("1080p","720p 60fps","720p","480p"),groups.first().items.map{it.selector})}
 @Test fun previousAndWrap(){
  val g=groups.first()
  val n=g.initial("MP4  720p")
  assertEquals("480p",g.items[g.next(n)].selector)
  assertEquals("1080p",g.items[g.next(g.next(n))].selector)
 }
 @Test fun audioOnly(){assertEquals(listOf("音声"),formatGroups(groups.last().items).map{it.label})}
 @Test fun unavailable(){assertEquals(0,groups.first().initial("WEBM  720p"))}
}
