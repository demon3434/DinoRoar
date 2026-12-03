package com.example.dinoroar.ui.diary

import org.junit.Assert.assertEquals
import org.junit.Test

class LogCreateSttTextMergerTest {

    @Test
    fun `empty title strips trailing period while keeping exclamation`() {
        val r1 = smartMergeVoiceText("", "今天去恐龙博物馆。", SttTargetField.TITLE)
        assertEquals("今天去恐龙博物馆", r1.text)
        assertEquals(r1.text.length, r1.cursorOffset)

        val r2 = smartMergeVoiceText("", "太棒的一天！", SttTargetField.TITLE)
        assertEquals("太棒的一天！", r2.text)
    }

    @Test
    fun `content append with existing punctuation joins directly without newline`() {
        val res = smartMergeVoiceText(
            existing = "今天去公园看到了霸王龙。",
            incoming = "它张开大嘴吼叫了一声！",
            target = SttTargetField.CONTENT
        )
        assertEquals("今天去公园看到了霸王龙。它张开大嘴吼叫了一声！", res.text)
        assertEquals(res.text.length, res.cursorOffset)
    }

    @Test
    fun `content append without punctuation inserts chinese comma`() {
        val res = smartMergeVoiceText(
            existing = "今天和爸爸一起拼装三角龙",
            incoming = "拼了整整一个下午。",
            target = SttTargetField.CONTENT
        )
        assertEquals("今天和爸爸一起拼装三角龙，拼了整整一个下午。", res.text)
    }

    @Test
    fun `title append without punctuation inserts single space`() {
        val res = smartMergeVoiceText(
            existing = "恐龙乐园大冒险",
            incoming = "第二集。",
            target = SttTargetField.TITLE
        )
        assertEquals("恐龙乐园大冒险 第二集", res.text)
    }

    @Test
    fun `english words append with space`() {
        val r1 = smartMergeVoiceText(
            existing = "Hello",
            incoming = "dino world",
            target = SttTargetField.OWN_THOUGHTS
        )
        assertEquals("Hello dino world", r1.text)

        val r2 = smartMergeVoiceText(
            existing = "Hello.",
            incoming = "World!",
            target = SttTargetField.OWN_THOUGHTS
        )
        assertEquals("Hello. World!", r2.text)
    }

    @Test
    fun `mid sentence cursor insertion deduplicates adjacent punctuation`() {
        val existing = "今天去公园，看到了霸王龙。"
        val offset = existing.indexOf('看') // 在「，」之后插入
        val res = smartMergeVoiceText(
            existing = existing,
            incoming = "，还吃了冰淇淋，",
            target = SttTargetField.CONTENT,
            insertOffset = offset
        )
        // 前面已有「，」，剥离 incoming 首「，」保留末「，」以分隔后文
        assertEquals("今天去公园，还吃了冰淇淋，看到了霸王龙。", res.text)
        assertEquals("今天去公园，还吃了冰淇淋，".length, res.cursorOffset)
    }

    @Test
    fun `mid sentence insertion before existing punctuation avoids double stop`() {
        val existing = "今天真开心。"
        val offset = existing.indexOf('。')
        val res = smartMergeVoiceText(
            existing = existing,
            incoming = "和好朋友玩了很久。",
            target = SttTargetField.OWN_THOUGHTS,
            insertOffset = offset
        )
        assertEquals("今天真开心和好朋友玩了很久。", res.text)
        assertEquals("今天真开心和好朋友玩了很久".length, res.cursorOffset)
    }
}

