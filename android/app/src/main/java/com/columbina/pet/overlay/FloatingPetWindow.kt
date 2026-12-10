package com.columbina.pet.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Animatable2
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.columbina.pet.data.ClipMeta
import com.columbina.pet.data.PetAssetManifest
import com.columbina.pet.data.PetConfig
import com.columbina.pet.data.QuoteRepository
import com.columbina.pet.data.VisibleInsets
import com.columbina.pet.sound.PetSoundPlayer
import com.columbina.pet.state.DockSide
import com.columbina.pet.state.PetBehaviorState
import com.columbina.pet.state.PetStateMachine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Tight-bounded floating pet window using native AnimatedImageDrawable,
 * async pre-decoded clip cache, and Choreographer-synced WindowManager updates.
 */
class FloatingPetWindow(
    private val context: Context,
    private val manifest: PetAssetManifest,
    private val soundPlayer: PetSoundPlayer,
    private val bubbleWindow: BubbleOverlayWindow,
    private val onOpenPanel: () -> Unit,
    private val onSleepStateChanged: (Boolean) -> Unit,
    private val onTestClipChanged: (String?) -> Unit = {}
) : PetStateMachine.Listener {

    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val decodeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val density = context.resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private val stateMachine = PetStateMachine(
        listener = this,
        idleCycleDurationMs = manifest.getClip("idle_float")?.durationMs ?: 3900L
    )
    private val predecodedCache = ConcurrentHashMap<String, Drawable>()

    private var container: FrameLayout? = null
    private var imageView: ImageView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isAdded = false

    private var currentDrawable: AnimatedImageDrawable? = null
    private var currentCallback: Animatable2.AnimationCallback? = null
    private var currentPlaybackToken = 0L
    private var clipStartElapsedMs = 0L
    private var fallbackEndRunnable: Runnable? = null

    private var currentClipName = "idle_float"
    private var isVisible = true
    private var config = PetConfig()
    private var defaultQuotes: List<String> = QuoteRepository.loadDefaultQuotes(context)
    private var lastQuote: String? = null

    // Window dimensions & position (petW/H = character size; winW/H = 1.35x render canvas)
    private var petW = 1
    private var petH = 1
    private var winW = 1
    private var winH = 1
    private var posX = 0
    private var posY = 0
    private var preLandscapeX: Int? = null
    private var preLandscapeY: Int? = null

    // Drag & fling state
    private var isDragging = false
    private var dragMoved = false
    private var lastNearEdge: Boolean? = null
    private var downRawX = 0f
    private var downRawY = 0f
    private var startWinX = 0
    private var startWinY = 0
    private var pendingDragX = 0
    private var pendingDragY = 0
    private var hasPendingDragMove = false
    private var dragCallbackScheduled = false
    private var lastDragLayoutNs = 0L
    private var velocityTracker: VelocityTracker? = null

    // Roam sub-pixel accumulator + 2x VSYNC Choreographer flush
    private var roamFloatX = 0f
    private var roamFloatY = 0f
    private var lastRoamLayoutNs = 0L

    // Fling physics loop
    private var isFlinging = false
    private var flingX = 0f
    private var flingY = 0f
    private var flingVx = 0f
    private var flingVy = 0f
    private var lastFrameNs = 0L

    // Choreographer-driven state machine tick loop
    private var tickRunning = false
    private var lastTickFrameNs = 0L

    private var scaleXSpring: SpringAnimation? = null
    private var scaleYSpring: SpringAnimation? = null

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                handleSingleTap()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                stateMachine.toggleSleep()
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                if (!dragMoved) {
                    onOpenPanel()
                }
            }
        }
    )

    private val vsyncTickCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!tickRunning || !isAdded) return
            val dtMs = if (lastTickFrameNs == 0L) {
                16L
            } else {
                ((frameTimeNanos - lastTickFrameNs) / 1_000_000L).coerceIn(1L, 80L)
            }
            lastTickFrameNs = frameTimeNanos

            if (isVisible && !isDragging && !isFlinging) {
                val safe = ScreenBoundsHelper.getSafeBounds(context)
                val insets = currentInsets()
                val limits = PetBoundsPhysics.computeWindowLimits(winW, winH, safe, insets)
                val edgeTol = (8 * density).roundToInt()
                val nearLeft = posX <= limits.minX + edgeTol
                val nearRight = posX >= limits.maxX - edgeTol
                stateMachine.updateEdgeProximity(nearLeft, nearRight)
                stateMachine.tick(dtMs, roamSpeedPxPerSec = 68f * density)
            }

            if (tickRunning) {
                Choreographer.getInstance().postFrameCallback(this)
            }
        }
    }

    private val dragFrameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            dragCallbackScheduled = false
            if (!isDragging || !isAdded) return

            if (hasPendingDragMove && frameTimeNanos - lastDragLayoutNs >= ROAM_LAYOUT_THROTTLE_NS) {
                hasPendingDragMove = false
                lastDragLayoutNs = frameTimeNanos
                val safe = ScreenBoundsHelper.getSafeBounds(context)
                moveWindowTo(pendingDragX, pendingDragY, safe, updateBubble = false)
            }

            currentDrawable?.let { d ->
                if (isVisible && !d.isRunning) {
                    d.start()
                }
                imageView?.postInvalidateOnAnimation()
            }

            if (isDragging && (hasPendingDragMove || currentDrawable?.isRunning == true)) {
                dragCallbackScheduled = true
                Choreographer.getInstance().postFrameCallback(this)
            }
        }
    }

    private val flingFrameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!isFlinging || !isAdded) return
            val dtSec = if (lastFrameNs == 0L) {
                0.016f
            } else {
                ((frameTimeNanos - lastFrameNs) / 1_000_000_000.0).toFloat().coerceIn(0.001f, 0.05f)
            }
            lastFrameNs = frameTimeNanos

            val safe = ScreenBoundsHelper.getSafeBounds(context)
            val insets = currentInsets()
            val step = PetBoundsPhysics.stepFling(
                x = flingX,
                y = flingY,
                vx = flingVx,
                vy = flingVy,
                dtSec = dtSec,
                winW = winW,
                winH = winH,
                safe = safe,
                insets = insets
            )
            flingX = step.x
            flingY = step.y
            flingVx = step.vx
            flingVy = step.vy

            moveWindowTo(flingX.roundToInt(), flingY.roundToInt(), safe)

            if (hypot(flingVx.toDouble(), flingVy.toDouble()) < 45.0 * density) {
                stopFling()
                stateMachine.onFlingEnd()
            } else {
                Choreographer.getInstance().postFrameCallback(this)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        if (isAdded) return

        computeWindowSize()
        val safe = ScreenBoundsHelper.getSafeBounds(context)
        val initialInsets = mapClipInsetsToCanvas(
            manifest.getClip("idle_float")?.visibleInsets ?: VisibleInsets.ZERO
        )
        posX = safe.right - winW + (winW * initialInsets.right).roundToInt() - (16 * density).roundToInt()
        posY = safe.top + (safe.height - winH) / 2
        val (cx, cy) = PetBoundsPhysics.clampPosition(posX, posY, winW, winH, safe, initialInsets)
        posX = cx
        posY = cy
        roamFloatX = posX.toFloat()
        roamFloatY = posY.toFloat()

        val iv = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            isClickable = false
            isFocusable = false
        }

        val root = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            addView(
                iv,
                FrameLayout.LayoutParams(
                    petW,
                    petH,
                    Gravity.CENTER
                )
            )
            setOnTouchListener { _, event -> handleTouch(event) }
        }

        scaleXSpring = SpringAnimation(iv, DynamicAnimation.SCALE_X, 1f).apply {
            spring = SpringForce(1f).apply {
                stiffness = SpringForce.STIFFNESS_MEDIUM
                dampingRatio = SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY
            }
        }
        scaleYSpring = SpringAnimation(iv, DynamicAnimation.SCALE_Y, 1f).apply {
            spring = SpringForce(1f).apply {
                stiffness = SpringForce.STIFFNESS_MEDIUM
                dampingRatio = SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY
            }
        }

        val flags = buildWindowFlags(config.clickThroughEnabled)
        val lp = WindowManager.LayoutParams(
            winW,
            winH,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = posX
            y = posY
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        container = root
        imageView = iv
        layoutParams = lp

        windowManager.addView(root, lp)
        isAdded = true
        applyOpacity()
        updateGestureExclusion(safe, initialInsets)
        prewarmCoreClips()
        stateMachine.start()
        startTickLoop()
    }

    fun applyConfig(newConfig: PetConfig) {
        val sizeChanged = newConfig.petWidthDp != config.petWidthDp
        val clickThroughChanged = newConfig.clickThroughEnabled != config.clickThroughEnabled
        val dockDepthChanged = newConfig.dockTuckedRatio != config.dockTuckedRatio
        config = newConfig
        soundPlayer.enabled = newConfig.soundEnabled
        soundPlayer.volume = newConfig.soundVolume

        stateMachine.roamEnabled = newConfig.roamEnabled
        stateMachine.autoSpiritEnabled = newConfig.autoSpiritEnabled
        stateMachine.edgeDockEnabled = newConfig.edgeDockEnabled
        stateMachine.landscapeTranslucentEnabled = newConfig.landscapeTranslucentEnabled
        stateMachine.landscapeAutoHideEnabled = newConfig.landscapeAutoHide

        if (!isAdded) return
        val root = container ?: return
        val lp = layoutParams ?: return

        if (sizeChanged) {
            computeWindowSize()
            lp.width = winW
            lp.height = winH
            imageView?.layoutParams = FrameLayout.LayoutParams(petW, petH, Gravity.CENTER)
            val safe = ScreenBoundsHelper.getSafeBounds(context)
            val insets = currentInsets()
            val (cx, cy) = PetBoundsPhysics.clampPosition(posX, posY, winW, winH, safe, insets)
            posX = cx
            posY = cy
            roamFloatX = posX.toFloat()
            roamFloatY = posY.toFloat()
            lp.x = posX
            lp.y = posY
            runCatching { windowManager.updateViewLayout(root, lp) }
            updateGestureExclusion(safe, insets)
            bubbleWindow.updateAnchor(posX, posY, winW, winH, safe, insets)
        }

        if (dockDepthChanged && stateMachine.dockSide != DockSide.NONE) {
            onEdgeDockChanged(stateMachine.dockSide)
        }

        if (clickThroughChanged) {
            lp.flags = buildWindowFlags(newConfig.clickThroughEnabled)
            runCatching { windowManager.updateViewLayout(root, lp) }
        }

        applyOpacity()
    }

    fun setPetVisible(visible: Boolean) {
        isVisible = visible
        val root = container ?: return
        if (visible) {
            root.visibility = View.VISIBLE
            if (!stateMachine.isScreenOff) {
                currentDrawable?.start()
                startTickLoop()
            }
        } else {
            stopFling()
            stopDragLoop()
            stopTickLoop()
            bubbleWindow.hide()
            currentDrawable?.stop()
            root.visibility = View.GONE
        }
    }

    fun toggleCrescentSleep() = stateMachine.toggleSleep()

    fun triggerSpiritInteraction() = stateMachine.triggerSpiritInteraction()

    fun playTestClip(clipName: String) = stateMachine.triggerSemanticAction(clipName)

    fun triggerRandomSpeech() {
        onShowSpeech(null)
    }

    fun setScreenOff(screenOff: Boolean) = stateMachine.setScreenOff(screenOff)

    fun setLandscape(landscape: Boolean) = stateMachine.setLandscape(landscape)

    // --- PetStateMachine.Listener ---

    override fun onPlayClip(clipName: String, onFinished: (() -> Unit)?) {
        playClip(clipName, onFinished)
    }

    override fun onShowSpeech(quoteOverride: String?) {
        if (!config.speechEnabled || !isVisible || stateMachine.isScreenOff || stateMachine.isLandscapeYielded) {
            return
        }
        val quote = if (!quoteOverride.isNullOrBlank()) {
            quoteOverride
        } else {
            val pool = config.customQuotes ?: defaultQuotes
            QuoteRepository.pickRandom(pool, lastQuote).also { lastQuote = it }
        }
        val safe = ScreenBoundsHelper.getSafeBounds(context)
        bubbleWindow.showQuote(quote, posX, posY, winW, winH, safe, currentInsets())
    }

    override fun onMoveStep(dxPx: Float, dyPx: Float) {
        if (!isAdded || isDragging || isFlinging) return
        val safe = ScreenBoundsHelper.getSafeBounds(context)
        val insets = currentInsets()
        val limits = PetBoundsPhysics.computeWindowLimits(winW, winH, safe, insets)

        roamFloatX += dxPx
        roamFloatY += dyPx

        if (roamFloatX <= limits.minX) {
            roamFloatX = limits.minX.toFloat()
            stateMachine.onRoamHitHorizontalWall(hitLeftWall = true)
        } else if (roamFloatX >= limits.maxX) {
            roamFloatX = limits.maxX.toFloat()
            stateMachine.onRoamHitHorizontalWall(hitLeftWall = false)
        }
        roamFloatY = roamFloatY.coerceIn(limits.minY.toFloat(), limits.maxY.toFloat())

        val targetX = roamFloatX.roundToInt()
        val targetY = roamFloatY.roundToInt()
        val nowNs = System.nanoTime()
        if ((targetX != posX || targetY != posY) && nowNs - lastRoamLayoutNs >= ROAM_LAYOUT_THROTTLE_NS) {
            lastRoamLayoutNs = nowNs
            moveWindowTo(targetX, targetY, safe)
            currentDrawable?.let { d ->
                if (isVisible && !d.isRunning) d.start()
            }
            imageView?.postInvalidateOnAnimation()
        }
    }

    override fun onEdgeDockChanged(side: DockSide) {
        val iv = imageView ?: return
        val safe = ScreenBoundsHelper.getSafeBounds(context)
        val rawInsets = rawClipInsets()
        val canvasInsets = currentInsets()
        val limits = PetBoundsPhysics.computeWindowLimits(winW, winH, safe, canvasInsets)
        val visibleW = (petW * (1f - rawInsets.left - rawInsets.right)).roundToInt()

        // Rotate around visible silhouette center inside ImageView (petW x petH)
        val ilPx = petW * rawInsets.left
        val irPx = petW * rawInsets.right
        val itPx = petH * rawInsets.top
        val ibPx = petH * rawInsets.bottom
        iv.pivotX = ilPx + (petW - ilPx - irPx) * 0.5f
        iv.pivotY = itPx + (petH - itPx - ibPx) * 0.5f

        val targetTilt = PetStateMachine.dockTiltDegrees(side)
        val tuckedPx = (visibleW * config.dockTuckedRatio.coerceIn(0.30f, 0.65f)).roundToInt()
        when (side) {
            DockSide.LEFT -> {
                // +45 deg clockwise: head tilts right into screen, body/feet tuck deeply into left edge
                iv.animate().rotation(targetTilt).setDuration(240L).start()
                val tuckedX = limits.minX - tuckedPx
                forceWindowPosition(tuckedX, posY, safe, canvasInsets)
            }
            DockSide.RIGHT -> {
                // -45 deg counter-clockwise: head tilts left into screen, body/feet tuck deeply into right edge
                iv.animate().rotation(targetTilt).setDuration(240L).start()
                val tuckedX = limits.maxX + tuckedPx
                forceWindowPosition(tuckedX, posY, safe, canvasInsets)
            }
            DockSide.NONE -> {
                iv.animate().rotation(0f).setDuration(200L).start()
                if (!stateMachine.isLandscapeYielded) {
                    moveWindowTo(posX, posY, safe)
                }
            }
        }
    }

    override fun onSleepStateChanged(sleeping: Boolean) {
        onSleepStateChanged.invoke(sleeping)
    }

    override fun onTestClipChanged(clipName: String?) {
        onTestClipChanged.invoke(clipName)
    }

    override fun onLandscapeYieldChanged(yielded: Boolean) {
        if (!isAdded) return
        val safe = ScreenBoundsHelper.getSafeBounds(context)
        val insets = currentInsets()
        val limits = PetBoundsPhysics.computeWindowLimits(winW, winH, safe, insets)
        val visibleW = (winW * (1f - insets.left - insets.right)).roundToInt()

        if (yielded) {
            preLandscapeX = posX
            preLandscapeY = posY
            bubbleWindow.hide()
            val tuckedX = limits.maxX + (visibleW * 0.35f).roundToInt()
            val tuckedY = safe.top + (safe.height - winH) / 2
            forceWindowPosition(tuckedX, tuckedY, safe, insets)
        } else {
            val targetX = preLandscapeX ?: posX
            val targetY = preLandscapeY ?: posY
            preLandscapeX = null
            preLandscapeY = null
            moveWindowTo(targetX, targetY, safe)
        }
        applyOpacity()
    }

    override fun onAnimationPauseChanged(paused: Boolean) {
        if (paused) {
            stopFling()
            stopDragLoop()
            stopTickLoop()
            bubbleWindow.hide()
            currentDrawable?.stop()
        } else if (isVisible) {
            currentDrawable?.start()
            startTickLoop()
        }
    }

    fun playClip(clipName: String, onFinished: (() -> Unit)? = null) {
        val meta: ClipMeta = manifest.getClip(clipName) ?: manifest.getClip("idle_float") ?: return
        if (imageView == null) return

        if (currentClipName == meta.name && onFinished == null && currentDrawable?.isRunning == true) {
            return
        }

        val prevClip = currentClipName
        val playedMs = if (clipStartElapsedMs > 0L) SystemClock.elapsedRealtime() - clipStartElapsedMs else 0L
        val reason = if (onFinished != null) "oneShotOrTransition" else "loopState"
        Log.d(
            TAG,
            "playClip: $prevClip -> ${meta.name} (reason=$reason, prevPlayedMs=$playedMs, expectedMs=${meta.durationMs})"
        )

        cancelPendingClipEnd()
        val token = ++currentPlaybackToken
        currentClipName = meta.name

        // Pre-warm paired looping follow-up clips in background (never cache loop=false clips)
        prewarmPairedFollowup(meta.name)

        // Only reuse pre-decoded cache for looping clips (loop=true && onFinished==null)
        val cached = if (meta.loop && onFinished == null) predecodedCache.remove(meta.name) else null
        if (cached != null) {
            applyDecodedDrawable(cached, meta, token, onFinished)
            replenishIfCoreClip(meta)
            return
        }

        decodeScope.launch {
            val decoded = decodeDrawableAsync(meta) ?: return@launch
            withContext(Dispatchers.Main.immediate) {
                if (token != currentPlaybackToken || imageView == null) return@withContext
                applyDecodedDrawable(decoded, meta, token, onFinished)
            }
        }
    }

    private fun applyDecodedDrawable(
        drawable: Drawable,
        meta: ClipMeta,
        token: Long,
        onFinished: (() -> Unit)?
    ) {
        val iv = imageView ?: return
        currentDrawable?.clearAnimationCallbacks()
        currentDrawable?.stop()
        clipStartElapsedMs = SystemClock.elapsedRealtime()

        if (drawable is AnimatedImageDrawable) {
            // CRITICAL: repeatCount = 0 plays ONCE; REPEAT_INFINITE loops forever.
            drawable.clearAnimationCallbacks()
            val playOnce = !meta.loop || onFinished != null
            drawable.repeatCount = if (playOnce) {
                0
            } else {
                AnimatedImageDrawable.REPEAT_INFINITE
            }
            if (onFinished != null) {
                val cb = object : Animatable2.AnimationCallback() {
                    override fun onAnimationEnd(d: Drawable?) {
                        if (token != currentPlaybackToken) return
                        val actualMs = SystemClock.elapsedRealtime() - clipStartElapsedMs
                        Log.d(TAG, "onAnimationEnd: ${meta.name} actualMs=$actualMs expectedMs=${meta.durationMs}")
                        cancelPendingClipEnd()
                        onFinished()
                    }
                }
                currentCallback = cb
                drawable.registerAnimationCallback(cb)
                val timeoutMs = maxOf(meta.durationMs + 1000L, 2500L)
                val fallback = Runnable {
                    if (token == currentPlaybackToken) {
                        val actualMs = SystemClock.elapsedRealtime() - clipStartElapsedMs
                        Log.w(TAG, "fallbackTimeout: ${meta.name} actualMs=$actualMs timeoutMs=$timeoutMs")
                        cancelPendingClipEnd()
                        onFinished()
                    }
                }
                fallbackEndRunnable = fallback
                mainHandler.postDelayed(fallback, timeoutMs)
            }
            currentDrawable = drawable
            iv.setImageDrawable(drawable)
            if (isVisible && !stateMachine.isScreenOff) {
                drawable.start()
                iv.post {
                    if (token == currentPlaybackToken && currentDrawable === drawable && isVisible && !stateMachine.isScreenOff && !drawable.isRunning) {
                        drawable.start()
                    }
                }
            }
        } else {
            currentDrawable = null
            iv.setImageDrawable(drawable)
        }

        if (isAdded && stateMachine.dockSide == DockSide.NONE && !stateMachine.isLandscapeYielded) {
            val safe = ScreenBoundsHelper.getSafeBounds(context)
            moveWindowTo(posX, posY, safe)
        }
    }

    private fun decodeDrawableAsync(meta: ClipMeta): Drawable? {
        return runCatching {
            val source = ImageDecoder.createSource(context.assets, meta.file)
            ImageDecoder.decodeDrawable(source)
        }.getOrNull()
    }

    private fun prewarmCoreClips() {
        decodeScope.launch {
            for (name in CORE_PREWARM_CLIPS) {
                if (predecodedCache.containsKey(name)) continue
                val meta = manifest.getClip(name) ?: continue
                if (!meta.loop) continue
                decodeDrawableAsync(meta)?.let { predecodedCache.putIfAbsent(name, it) }
            }
        }
    }

    private fun replenishIfCoreClip(meta: ClipMeta) {
        if (meta.loop && meta.name in CORE_PREWARM_CLIPS && !predecodedCache.containsKey(meta.name)) {
            decodeScope.launch {
                decodeDrawableAsync(meta)?.let { predecodedCache.putIfAbsent(meta.name, it) }
            }
        }
    }

    private fun prewarmPairedFollowup(clipName: String) {
        val followup = when (clipName) {
            "sleep_enter" -> "sleep_loop"
            "sleep_wake", "spirit_exit", "run_left_exit", "run_right_exit" -> "idle_float"
            else -> return
        }
        if (predecodedCache.containsKey(followup)) return
        val meta = manifest.getClip(followup) ?: return
        if (!meta.loop) return
        decodeScope.launch {
            decodeDrawableAsync(meta)?.let { predecodedCache.putIfAbsent(followup, it) }
        }
    }

    fun destroy() {
        stopTickLoop()
        stopFling()
        stopDragLoop()
        cancelPendingClipEnd()
        decodeScope.cancel()
        predecodedCache.clear()
        currentDrawable?.stop()
        currentDrawable = null
        if (isAdded) {
            container?.let { runCatching { windowManager.removeViewImmediate(it) } }
            isAdded = false
        }
        velocityTracker?.recycle()
        velocityTracker = null
        container = null
        imageView = null
        layoutParams = null
    }

    private fun handleSingleTap() {
        if (config.squishEnabled) {
            playBounceSpring()
        }
        soundPlayer.playClick()
        stateMachine.onSingleTap()
    }

    private fun playBounceSpring() {
        val iv = imageView ?: return
        scaleXSpring?.cancel()
        scaleYSpring?.cancel()
        iv.scaleX = 1.14f
        iv.scaleY = 0.88f
        scaleXSpring?.start()
        scaleYSpring?.start()
    }

    private fun isPointInPetHitBox(localX: Float, localY: Float): Boolean {
        val padX = (winW - petW) * 0.5f
        val padY = (winH - petH) * 0.5f
        val tol = 8f * density
        return localX >= padX - tol &&
            localX <= padX + petW + tol &&
            localY >= padY - tol &&
            localY <= padY + petH + tol
    }

    private fun handleTouch(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && !isPointInPetHitBox(event.x, event.y)) {
            return false
        }
        gestureDetector.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                stopFling()
                stopDragLoop()
                isDragging = true
                dragMoved = false
                hasPendingDragMove = false
                lastDragLayoutNs = 0L
                downRawX = event.rawX
                downRawY = event.rawY
                startWinX = posX
                startWinY = posY
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!isDragging) return false
                velocityTracker?.addMovement(event)
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!dragMoved && hypot(dx.toDouble(), dy.toDouble()) > touchSlop) {
                    dragMoved = true
                    bubbleWindow.hide()
                    stateMachine.onDragStart()
                }
                if (dragMoved) {
                    pendingDragX = (startWinX + dx).roundToInt()
                    pendingDragY = (startWinY + dy).roundToInt()
                    hasPendingDragMove = true
                    if (!dragCallbackScheduled) {
                        dragCallbackScheduled = true
                        Choreographer.getInstance().postFrameCallback(dragFrameCallback)
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasDragged = dragMoved
                isDragging = false
                dragMoved = false
                if (wasDragged && hasPendingDragMove) {
                    hasPendingDragMove = false
                    val safe = ScreenBoundsHelper.getSafeBounds(context)
                    moveWindowTo(pendingDragX, pendingDragY, safe, updateBubble = false)
                }
                stopDragLoop()
                velocityTracker?.addMovement(event)
                velocityTracker?.computeCurrentVelocity(1000, 1400f * density)
                val vx = velocityTracker?.xVelocity ?: 0f
                val vy = velocityTracker?.yVelocity ?: 0f
                velocityTracker?.recycle()
                velocityTracker = null

                if (wasDragged) {
                    roamFloatX = posX.toFloat()
                    roamFloatY = posY.toFloat()
                    val willFling = hypot(vx.toDouble(), vy.toDouble()) > 140.0 * density
                    stateMachine.onDragEnd(willFling)
                    if (willFling) {
                        startFling(vx, vy)
                    }
                }
                return true
            }
        }
        return false
    }

    private fun startTickLoop() {
        if (tickRunning) return
        tickRunning = true
        lastTickFrameNs = 0L
        Choreographer.getInstance().postFrameCallback(vsyncTickCallback)
    }

    private fun stopTickLoop() {
        tickRunning = false
        Choreographer.getInstance().removeFrameCallback(vsyncTickCallback)
    }

    private fun startFling(vx: Float, vy: Float) {
        isFlinging = true
        flingX = posX.toFloat()
        flingY = posY.toFloat()
        flingVx = vx
        flingVy = vy
        lastFrameNs = 0L
        Choreographer.getInstance().postFrameCallback(flingFrameCallback)
    }

    private fun stopFling() {
        isFlinging = false
        Choreographer.getInstance().removeFrameCallback(flingFrameCallback)
    }

    private fun stopDragLoop() {
        dragCallbackScheduled = false
        hasPendingDragMove = false
        Choreographer.getInstance().removeFrameCallback(dragFrameCallback)
    }

    private fun rawClipInsets(): VisibleInsets {
        return manifest.getClip(currentClipName)?.visibleInsets ?: VisibleInsets.ZERO
    }

    private fun mapClipInsetsToCanvas(raw: VisibleInsets): VisibleInsets {
        if (winW <= 0 || winH <= 0) return raw
        val padX = (winW - petW) * 0.5f
        val padY = (winH - petH) * 0.5f
        return VisibleInsets(
            left = ((padX + petW * raw.left) / winW).coerceIn(0f, 0.49f),
            top = ((padY + petH * raw.top) / winH).coerceIn(0f, 0.49f),
            right = ((padX + petW * raw.right) / winW).coerceIn(0f, 0.49f),
            bottom = ((padY + petH * raw.bottom) / winH).coerceIn(0f, 0.49f)
        )
    }

    private fun currentInsets(): VisibleInsets {
        return mapClipInsetsToCanvas(rawClipInsets())
    }

    private fun moveWindowTo(
        targetX: Int,
        targetY: Int,
        safe: PetBoundsPhysics.Bounds,
        updateBubble: Boolean = true
    ) {
        val root = container ?: return
        val lp = layoutParams ?: return
        val insets = currentInsets()
        val (cx, cy) = PetBoundsPhysics.clampPosition(targetX, targetY, winW, winH, safe, insets)
        if (cx == posX && cy == posY) return
        posX = cx
        posY = cy
        if (stateMachine.state != PetBehaviorState.ROAMING) {
            roamFloatX = posX.toFloat()
            roamFloatY = posY.toFloat()
        }
        lp.x = posX
        lp.y = posY
        runCatching { windowManager.updateViewLayout(root, lp) }
        updateGestureExclusion(safe, insets)
        if (updateBubble) {
            bubbleWindow.updateAnchor(posX, posY, winW, winH, safe, insets)
        }
    }

    private fun forceWindowPosition(
        targetX: Int,
        targetY: Int,
        safe: PetBoundsPhysics.Bounds,
        insets: VisibleInsets
    ) {
        val root = container ?: return
        val lp = layoutParams ?: return
        posX = targetX
        posY = targetY
        lp.x = posX
        lp.y = posY
        runCatching { windowManager.updateViewLayout(root, lp) }
        updateGestureExclusion(safe, insets)
    }

    private fun updateGestureExclusion(safe: PetBoundsPhysics.Bounds, insets: VisibleInsets = currentInsets()) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val root = container ?: return
        val edgeThreshold = (28 * density).roundToInt()
        val visLeft = posX + (winW * insets.left).roundToInt()
        val visRight = posX + winW - (winW * insets.right).roundToInt()
        val nearEdge = (visLeft - safe.left <= edgeThreshold) || (safe.right - visRight <= edgeThreshold)
        if (lastNearEdge == nearEdge) return
        lastNearEdge = nearEdge
        root.systemGestureExclusionRects = if (nearEdge) {
            listOf(Rect(0, 0, winW, winH))
        } else {
            emptyList()
        }
    }

    private fun computeWindowSize() {
        val wPx = (config.petWidthDp * density).roundToInt().coerceAtLeast(100)
        val aspect = manifest.baseHeight.toFloat() / manifest.baseWidth.coerceAtLeast(1).toFloat()
        petW = wPx
        petH = (wPx * aspect).roundToInt().coerceAtLeast(100)
        winW = (petW * CANVAS_MARGIN_SCALE).roundToInt()
        winH = (petH * CANVAS_MARGIN_SCALE).roundToInt()
    }

    private fun buildWindowFlags(clickThrough: Boolean): Int {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (clickThrough) {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        return flags
    }

    private fun applyOpacity() {
        val iv = imageView ?: return
        iv.alpha = PetStateMachine.computeEffectiveOpacity(
            baseOpacity = config.opacity,
            clickThrough = config.clickThroughEnabled,
            landscapeTranslucentActive = stateMachine.isLandscapeTranslucentActive
        )
    }

    private fun cancelPendingClipEnd() {
        fallbackEndRunnable?.let { mainHandler.removeCallbacks(it) }
        fallbackEndRunnable = null
        val prevCb = currentCallback
        if (prevCb != null) {
            currentDrawable?.unregisterAnimationCallback(prevCb)
            currentCallback = null
        }
    }

    companion object {
        private const val TAG = "ColumbinaPet"
        private const val CANVAS_MARGIN_SCALE = 1.35f
        private const val ROAM_LAYOUT_THROTTLE_NS = 33_000_000L
        private val CORE_PREWARM_CLIPS = setOf("idle_float", "held_dangle")
    }
}
