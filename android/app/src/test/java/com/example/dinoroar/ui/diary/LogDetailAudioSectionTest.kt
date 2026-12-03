package com.example.dinoroar.ui.diary

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 日记音频试听区块与可拖动进度条纯状态逻辑单元测试。
 */
class LogDetailAudioSectionTest {

    @Test
    fun `idle state tap returns PLAY_NEW`() {
        val action = resolveAudioTapAction(
            state = AudioPlaybackUiState(),
            clickedUuid = "audio-1",
            isDownloading = false
        )
        assertEquals(AudioTapAction.PLAY_NEW, action)
    }

    @Test
    fun `playing same audio tap returns PAUSE`() {
        val action = resolveAudioTapAction(
            state = AudioPlaybackUiState(
                activeAudioUuid = "audio-1",
                isPlaying = true
            ),
            clickedUuid = "audio-1",
            isDownloading = false
        )
        assertEquals(AudioTapAction.PAUSE, action)
    }

    @Test
    fun `paused same audio tap returns RESUME`() {
        val action = resolveAudioTapAction(
            state = AudioPlaybackUiState(
                activeAudioUuid = "audio-1",
                isPlaying = false,
                currentPositionMs = 4_500L,
                durationMs = 15_000L
            ),
            clickedUuid = "audio-1",
            isDownloading = false
        )
        assertEquals(AudioTapAction.RESUME, action)
    }

    @Test
    fun `buffering same audio tap returns STOP`() {
        val action = resolveAudioTapAction(
            state = AudioPlaybackUiState(
                activeAudioUuid = "audio-1",
                isPlaying = true,
                bufferingAudioUuid = "audio-1"
            ),
            clickedUuid = "audio-1",
            isDownloading = false
        )
        assertEquals(AudioTapAction.STOP, action)
    }

    @Test
    fun `playing or paused audio A and tapping audio B returns PLAY_NEW`() {
        val whilePlaying = resolveAudioTapAction(
            state = AudioPlaybackUiState(
                activeAudioUuid = "audio-a",
                isPlaying = true,
                currentPositionMs = 3_200L,
                durationMs = 12_000L
            ),
            clickedUuid = "audio-b",
            isDownloading = false
        )
        val whilePaused = resolveAudioTapAction(
            state = AudioPlaybackUiState(
                activeAudioUuid = "audio-a",
                isPlaying = false,
                currentPositionMs = 3_200L,
                durationMs = 12_000L
            ),
            clickedUuid = "audio-b",
            isDownloading = false
        )
        assertEquals(AudioTapAction.PLAY_NEW, whilePlaying)
        assertEquals(AudioTapAction.PLAY_NEW, whilePaused)
    }

    @Test
    fun `downloading audio tap returns IGNORE regardless of playback state`() {
        val idleDownloading = resolveAudioTapAction(
            state = AudioPlaybackUiState(),
            clickedUuid = "audio-1",
            isDownloading = true
        )
        val switchingDownloading = resolveAudioTapAction(
            state = AudioPlaybackUiState(activeAudioUuid = "audio-a", isPlaying = true),
            clickedUuid = "audio-b",
            isDownloading = true
        )
        assertEquals(AudioTapAction.IGNORE, idleDownloading)
        assertEquals(AudioTapAction.IGNORE, switchingDownloading)
    }

    @Test
    fun `computeProgressFraction handles invalid duration and clamping`() {
        assertEquals(0f, computeProgressFraction(1_000L, 0L), 0.0001f)
        assertEquals(0f, computeProgressFraction(1_000L, -100L), 0.0001f)
        assertEquals(0f, computeProgressFraction(-500L, 10_000L), 0.0001f)
        assertEquals(0.25f, computeProgressFraction(2_500L, 10_000L), 0.0001f)
        assertEquals(1f, computeProgressFraction(15_000L, 10_000L), 0.0001f)
    }

    @Test
    fun `computeSeekTargetMs handles invalid duration and clamping`() {
        assertEquals(0L, computeSeekTargetMs(0.5f, 0L))
        assertEquals(0L, computeSeekTargetMs(0.5f, -500L))
        assertEquals(0L, computeSeekTargetMs(-0.2f, 20_000L))
        assertEquals(10_000L, computeSeekTargetMs(0.5f, 20_000L))
        assertEquals(20_000L, computeSeekTargetMs(1.4f, 20_000L))
    }

    @Test
    fun `resolveAudioDisplayTitle prefers trimmed title then filename then fallback`() {
        assertEquals(
            "恐龙叫声留念",
            resolveAudioDisplayTitle("  恐龙叫声留念  ", "REC_20261203_185411.m4a", 0)
        )
        assertEquals(
            "REC_20261203_185411.m4a",
            resolveAudioDisplayTitle("   ", " REC_20261203_185411.m4a ", 0)
        )
        assertEquals(
            "imported_3782003e.m4a",
            resolveAudioDisplayTitle(null, "imported_3782003e.m4a", 1)
        )
        assertEquals(
            "语音留念 #3",
            resolveAudioDisplayTitle(null, "   ", 2)
        )
    }

    @Test
    fun `formatAudioDuration formats negative zero seconds minutes and hours`() {
        assertEquals("00:00", formatAudioDuration(-500L))
        assertEquals("00:00", formatAudioDuration(0L))
        assertEquals("00:09", formatAudioDuration(9_500L))
        assertEquals("01:05", formatAudioDuration(65_000L))
        assertEquals("1:01:01", formatAudioDuration(3_661_000L))
    }
}
