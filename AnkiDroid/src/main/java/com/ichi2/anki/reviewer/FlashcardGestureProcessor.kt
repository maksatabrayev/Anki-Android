package com.ichi2.anki.reviewer

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Resources
import android.hardware.SensorManager
import android.view.GestureDetector
import android.view.GestureDetector.SimpleOnGestureListener
import android.view.MotionEvent
import android.view.View
import android.webkit.WebView
import android.webkit.WebView.HitTestResult
import android.widget.FrameLayout
import com.ichi2.anki.cardviewer.Gesture
import com.ichi2.anki.cardviewer.GestureProcessor
import com.ichi2.utils.HashUtil.hashSetInit
import com.squareup.seismic.ShakeDetector
import timber.log.Timber
import java.util.function.Consumer

class FlashcardGestureProcessor(
    private val context: Context,
    private val resources: Resources,
    private val gestureProcessor: GestureProcessor,
    private val getTouchLayer: () -> FrameLayout?,
    private val isGesturesEnabled: () -> Boolean,
    private val getIsSelecting: () -> Boolean,
    private val setIsSelecting: (Boolean) -> Unit,
    private val isXScrolling: () -> Boolean,
    private val isYScrolling: () -> Boolean,
    private val onFling: () -> Unit,
    private val onSingleTap: () -> Boolean,
    private val processCardAction: (Consumer<WebView?>) -> Unit,
) {
    private val gestureDetectorImpl: MyGestureDetector = LinkDetectingGestureDetector()
    val gestureDetector: GestureDetector = GestureDetector(context, gestureDetectorImpl)

    val touchListener =
        View.OnTouchListener { _, event ->
            if (gestureDetector.onTouchEvent(event)) {
                return@OnTouchListener true
            }
            if (!gestureDetectorImpl.eventCanBeSentToWebView(event)) {
                return@OnTouchListener false
            }
            // Gesture listener is added before mCard is set
            processCardAction(Consumer { cardWebView ->
                if (cardWebView == null) return@Consumer
                cardWebView.dispatchTouchEvent(event)
            })
            false
        }

    fun onWebViewCreated(webView: WebView) = gestureDetectorImpl.onWebViewCreated(webView)

    fun onFillFlashcard() = gestureDetectorImpl.onFillFlashcard()

    fun startShakeDetector() = gestureDetectorImpl.startShakeDetector()

    fun stopShakeDetector() = gestureDetectorImpl.stopShakeDetector()

    internal open inner class MyGestureDetector : SimpleOnGestureListener() {
        override fun onFling(
            e1: MotionEvent?,
            e2: MotionEvent,
            velocityX: Float,
            velocityY: Float,
        ): Boolean {
            Timber.d("onFling")

            // #5741 - A swipe from the top caused delayedHide to be triggered,
            // accepting a gesture and quickly disabling the status bar, which wasn't ideal.
            // it would be lovely to use e1.getEdgeFlags(), but alas, it doesn't work.
            if (e1 != null && isTouchingEdge(e1)) {
                Timber.d("ignoring edge fling")
                return false
            }

            // Go back to immersive mode if the user had temporarily exited it (and then execute swipe gesture)
            onFling()
            if (e1 != null && isGesturesEnabled()) {
                try {
                    val dy = e2.y - e1.y
                    val dx = e2.x - e1.x
                    gestureProcessor.onFling(
                        dx,
                        dy,
                        velocityX,
                        velocityY,
                        getIsSelecting(),
                        isXScrolling(),
                        isYScrolling(),
                    )
                } catch (e: Exception) {
                    Timber.e(e, "onFling Exception")
                }
            }
            return false
        }

        private fun isTouchingEdge(e1: MotionEvent): Boolean {
            val layer = getTouchLayer() ?: return false
            val height = layer.height
            val width = layer.width
            val margin = NO_GESTURE_BORDER_DIP * resources.displayMetrics.density + 0.5f
            return e1.x < margin || e1.y < margin || height - e1.y < margin || width - e1.x < margin
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (isGesturesEnabled()) {
                gestureProcessor.onDoubleTap()
            }
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean = false

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            // Go back to immersive mode if the user had temporarily exited it (and ignore the tap gesture)
            if (onSingleTap()) {
                return true
            }
            executeTouchCommand(e)
            return false
        }

        protected open fun executeTouchCommand(e: MotionEvent) {
            val layer = getTouchLayer()
            if (isGesturesEnabled() && !getIsSelecting() && layer != null) {
                val height = layer.height
                val width = layer.width
                val posX = e.x
                val posY = e.y
                gestureProcessor.onTap(height, width, posX, posY)
            }
            setIsSelecting(false)
        }

        open fun onWebViewCreated(webView: WebView) {
            // intentionally blank
        }

        open fun onFillFlashcard() {
            // intentionally blank
        }

        open fun eventCanBeSentToWebView(event: MotionEvent): Boolean = true

        open fun startShakeDetector() {
            // intentionally blank
        }

        open fun stopShakeDetector() {
            // intentionally blank
        }
    }

    /** #6141 - blocks clicking links from executing "touch" gestures.
     * COULD_BE_BETTER: Make base class static and move this out of the CardViewer  */
    internal inner class LinkDetectingGestureDetector :
        MyGestureDetector(),
        ShakeDetector.Listener {
        private var shakeDetector: ShakeDetector? = null

        init {
            initShakeDetector()
        }

        private fun initShakeDetector() {
            Timber.d("Initializing shake detector")
            if (gestureProcessor.isBound(Gesture.SHAKE)) {
                val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
                shakeDetector =
                    ShakeDetector(this).apply {
                        start(sensorManager, SensorManager.SENSOR_DELAY_UI)
                    }
            }
        }

        override fun stopShakeDetector() {
            shakeDetector?.stop()
            shakeDetector = null
        }

        override fun startShakeDetector() {
            if (shakeDetector == null) {
                initShakeDetector()
            }
        }

        /** A list of events to process when listening to WebView touches   */
        private val desiredTouchEvents = hashSetInit<MotionEvent>(2)

        /** A list of events we sent to the WebView (to block double-processing)  */
        private val dispatchedTouchEvents = hashSetInit<MotionEvent>(2)

        override fun hearShake() {
            Timber.d("Shake detected!")
            gestureProcessor.onShake()
        }

        override fun onFillFlashcard() {
            Timber.d("Removing pending touch events for gestures")
            desiredTouchEvents.clear()
            dispatchedTouchEvents.clear()
        }

        override fun eventCanBeSentToWebView(event: MotionEvent): Boolean {
            // if we processed the event, we don't want to perform it again
            return !dispatchedTouchEvents.remove(event)
        }

        override fun executeTouchCommand(e: MotionEvent) {
            e.action = MotionEvent.ACTION_DOWN
            val upEvent = MotionEvent.obtainNoHistory(e)
            upEvent.action = MotionEvent.ACTION_UP

            // mark the events we want to process
            desiredTouchEvents.add(e)
            desiredTouchEvents.add(upEvent)

            // mark the events to can guard against double-processing
            dispatchedTouchEvents.add(e)
            dispatchedTouchEvents.add(upEvent)
            Timber.d("Dispatching touch events")
            processCardAction(Consumer { cardWebView ->
                if (cardWebView != null) {
                    cardWebView.dispatchTouchEvent(e)
                    cardWebView.dispatchTouchEvent(upEvent)
                } else {
                    Timber.w("FlashcardGestureProcessor:: cardWebView is null")
                }
            })
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onWebViewCreated(webView: WebView) {
            Timber.d("Initializing WebView touch handler")
            webView.setOnTouchListener { webViewAsView: View, motionEvent: MotionEvent ->
                if (!desiredTouchEvents.remove(motionEvent)) {
                    return@setOnTouchListener false
                }

                // We need an associated up event so the WebView doesn't keep a selection
                // But we don't want to handle this as a touch event.
                if (motionEvent.action == MotionEvent.ACTION_UP) {
                    return@setOnTouchListener true
                }
                val cardWebView = webViewAsView as WebView
                val result: HitTestResult =
                    try {
                        cardWebView.hitTestResult
                    } catch (e: Exception) {
                        Timber.w(e, "Cannot obtain HitTest result")
                        return@setOnTouchListener true
                    }
                if (isLinkClick(result)) {
                    Timber.v("Detected link click - ignoring gesture dispatch")
                    return@setOnTouchListener true
                }
                Timber.v("Executing continuation for click type: %d", result.type)
                super.executeTouchCommand(motionEvent)
                true
            }
        }

        private fun isLinkClick(result: HitTestResult?): Boolean {
            if (result == null) {
                return false
            }
            val type = result.type
            return (
                type == HitTestResult.SRC_ANCHOR_TYPE ||
                    type == HitTestResult.SRC_IMAGE_ANCHOR_TYPE
            )
        }
    }

    private companion object {
        private const val NO_GESTURE_BORDER_DIP = 24
    }
}
