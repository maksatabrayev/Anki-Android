package com.ichi2.anki.noteeditor

import com.ichi2.anki.NoteEditorFragment
import timber.log.Timber

class NoteMultimediaDelegate(
    private val fragment: NoteEditorFragment,
) {
    fun onMultimediaActionStarted() {
        Timber.d("NoteMultimediaDelegate: multimedia action started")
    }

    fun onMultimediaActionFinished() {
        Timber.d("NoteMultimediaDelegate: multimedia action finished")
    }

    fun onAttachMedia() {
        Timber.d("NoteMultimediaDelegate: attach media requested")
    }
}
