package jp.linksave
import org.junit.Assert.*
import org.junit.Test
class LanguageTest {
 @Test fun japanese(){assertTrue(prefersJapanese(Track("麻雀の基本","channel",99)))}
 @Test fun author(){assertTrue(prefersJapanese(Track("123","チャンネル",20)))}
 @Test fun english(){assertFalse(prefersJapanese(Track("Rules","channel",13)))}
}
