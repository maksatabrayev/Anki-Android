package com.ichi2.anki.reviewer

import android.content.Context
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.Lifecycle.State.RESUMED
import com.ichi2.anki.ReadText
import com.ichi2.anki.cardviewer.CardMediaPlayer
import com.ichi2.anki.cardviewer.SingleCardSide
import com.ichi2.anki.cardviewer.TTS
import com.ichi2.anki.legacyGetTtsTags
import com.ichi2.anki.libanki.Card
import com.ichi2.anki.libanki.Collection
import timber.log.Timber

class FlashcardMediaHandler(
    private val context: Context,
    private val lifecycle: Lifecycle,
    private val tts: TTS,
    private val cardMediaPlayerProvider: () -> CardMediaPlayer,
    private val getColUnsafe: () -> Collection,
    private val currentCardProvider: () -> Card?,
    private val displayAnswerProvider: () -> Boolean,
    private val launchCatchingTask: (suspend () -> Unit) -> Unit,
) {
    private var ttsInitialized = false
    private var replayOnTtsInit = false

    fun initializeTts(listener: ReadText.ReadTextListener) {
        tts.initialize(context, listener)
    }

    fun releaseTts() {
        tts.releaseTts(context)
    }

    fun markTtsInitialized() {
        ttsInitialized = true
        if (replayOnTtsInit) {
            playMedia(true)
        }
    }

    fun setMediaEnabled(enabled: Boolean) {
        launchCatchingTask {
            cardMediaPlayerProvider().setEnabled(enabled)
        }
    }

    fun stopTts() {
        ReadText.stopTts()
    }

    suspend fun stopCardMediaPlayer() {
        cardMediaPlayerProvider().stop()
        ReadText.stopTts()
    }

    fun playMedia(doMediaReplay: Boolean) {
        // this can occur due to OpChanges when the viewer is on another screen
        if (!lifecycle.currentState.isAtLeast(RESUMED)) {
            Timber.w("media is not played as the activity is inactive")
            return
        }
        val cardMediaPlayer = cardMediaPlayerProvider()
        if (cardMediaPlayer.config?.autoplay != true && !doMediaReplay) return
        // Use TTS if TTS preference enabled and no other media source
        val useTTS = tts.enabled && !cardMediaPlayer.hasMedia(displayAnswerProvider())
        // We need to play the media from the proper side of the card
        if (!useTTS) {
            launchCatchingTask {
                val side = if (displayAnswerProvider()) SingleCardSide.BACK else SingleCardSide.FRONT
                when (doMediaReplay) {
                    true -> cardMediaPlayer.replayAll(side)
                    false -> cardMediaPlayer.playAllForSide(side.toCardSide())
                }
            }
            return
        }

        val replayQuestion = cardMediaPlayer.config?.replayQuestion == true
        // Text to speech is in effect here
        // If the question is displayed or if the question should be replayed, read the question
        if (ttsInitialized) {
            if (!displayAnswerProvider() || (doMediaReplay && replayQuestion)) {
                readCardTts(SingleCardSide.FRONT)
            }
            if (displayAnswerProvider()) {
                readCardTts(SingleCardSide.BACK)
            }
        } else {
            replayOnTtsInit = true
        }
    }

    fun readCardTts(side: SingleCardSide) {
        val card = currentCardProvider() ?: return
        val col = getColUnsafe()
        val tags = legacyGetTtsTags(col, card, side, context)
        tts.readCardText(col, tags, card, side.toCardSide())
    }

    fun showSelectTtsDialogue() {
        if (!ttsInitialized) {
            return
        }
        val card = currentCardProvider() ?: return
        tts.selectTts(
            getColUnsafe(),
            context,
            card,
            if (displayAnswerProvider()) CardSide.ANSWER else CardSide.QUESTION,
        )
    }
}
