package com.ichi2.anki.noteeditor

import com.ichi2.anki.NoteEditorFragment
import timber.log.Timber

class ImageOcclusionDelegate(
    private val fragment: NoteEditorFragment,
) {
    fun onPrepareOcclusions() {
        Timber.d("ImageOcclusionDelegate: preparing occlusions")
    }

    fun onOcclusionImageSelected() {
        Timber.d("ImageOcclusionDelegate: occlusion image selected")
    }
}
