package com.barsukstudio.plugins.yandexads

import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.getcapacitor.JSObject
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.CapacitorPlugin
import com.yandex.mobile.ads.common.AdError
import com.yandex.mobile.ads.common.AdRequest
import com.yandex.mobile.ads.common.AdRequestError
import com.yandex.mobile.ads.common.ImpressionData
import com.yandex.mobile.ads.common.YandexAds
import com.yandex.mobile.ads.banner.BannerAdEventListener
import com.yandex.mobile.ads.banner.BannerAdSize
import com.yandex.mobile.ads.banner.BannerAdView
import com.yandex.mobile.ads.interstitial.InterstitialAd
import com.yandex.mobile.ads.interstitial.InterstitialAdEventListener
import com.yandex.mobile.ads.interstitial.InterstitialAdLoadListener
import com.yandex.mobile.ads.interstitial.InterstitialAdLoader
import com.yandex.mobile.ads.rewarded.Reward
import com.yandex.mobile.ads.rewarded.RewardedAd
import com.yandex.mobile.ads.rewarded.RewardedAdEventListener
import com.yandex.mobile.ads.rewarded.RewardedAdLoadListener
import com.yandex.mobile.ads.rewarded.RewardedAdLoader

@CapacitorPlugin(name = "YandexAds")
class YandexAdsPlugin : Plugin() {
    private var initialized = false
    private var initializingCall: PluginCall? = null

    private var bannerAdView: BannerAdView? = null
    private var bannerAdUnitId = ""
    private var bannerLoadCall: PluginCall? = null

    private var interstitialAdLoader: InterstitialAdLoader? = null
    private var interstitialAd: InterstitialAd? = null
    private var interstitialAdUnitId = ""
    private var interstitialLoadCall: PluginCall? = null
    private var interstitialShowCall: PluginCall? = null

    private var rewardedAdLoader: RewardedAdLoader? = null
    private var rewardedAd: RewardedAd? = null
    private var rewardedAdUnitId = ""
    private var rewardedLoadCall: PluginCall? = null
    private var rewardedShowCall: PluginCall? = null
    private var rewardedEarned = false

    @PluginMethod
    fun initialize(call: PluginCall) = runOnMainThread {
        call.getBoolean("userConsent")?.let(YandexAds::setUserConsent)
        call.getBoolean("ageRestricted")?.let(YandexAds::setAgeRestricted)
        call.getBoolean("locationTracking")?.let(YandexAds::setLocationTracking)
        call.getBoolean("enableLogging")?.let(YandexAds::enableLogging)

        if (initialized) {
            call.resolve(initializeResult(timedOut = false))
            return@runOnMainThread
        }

        val replacedCall = initializingCall
        initializingCall = call
        if (replacedCall != null) {
            // A WebView reload: the page that started the SDK is gone, the new one gets its answer.
            replacedCall.reject("A newer initialize() call replaced this one", "INITIALIZATION_REPLACED")
            return@runOnMainThread
        }
        YandexAds.initialize(context) { runOnMainThread { finishInitialization(timedOut = false) } }
        // The SDK sometimes never answers. Loads stop waiting then: it can also start itself
        // before the first ad request.
        Handler(Looper.getMainLooper()).postDelayed({ finishInitialization(timedOut = true) }, 10_000)
    }

    private fun finishInitialization(timedOut: Boolean) {
        val call = initializingCall ?: return
        initializingCall = null
        initialized = true
        call.resolve(initializeResult(timedOut))
    }

    // A WebView reload does not destroy this native plugin.
    @PluginMethod
    fun resetAds(call: PluginCall) = runOnMainThread {
        if (interstitialShowCall != null || rewardedShowCall != null) {
            call.reject("An ad is already showing", "AD_SHOW_IN_PROGRESS")
            return@runOnMainThread
        }
        val interstitialCall = interstitialLoadCall
        val rewardedCall = rewardedLoadCall
        interstitialLoadCall = null
        rewardedLoadCall = null
        interstitialAdLoader?.cancelLoading()
        rewardedAdLoader?.cancelLoading()
        interstitialAdLoader = null
        rewardedAdLoader = null
        interstitialCall?.reject("Privacy choices are changing", "ADS_RESET")
        rewardedCall?.reject("Privacy choices are changing", "ADS_RESET")
        bannerLoadCall?.reject("Privacy choices are changing", "ADS_RESET")
        bannerLoadCall = null
        destroyBannerAd()
        destroyInterstitialAd()
        destroyRewardedAd()
        call.resolve()
    }

    @PluginMethod
    fun setUserConsent(call: PluginCall) = setBoolean(call, YandexAds::setUserConsent)

    @PluginMethod
    fun setAgeRestricted(call: PluginCall) = setBoolean(call, YandexAds::setAgeRestricted)

    @PluginMethod
    fun setLocationTracking(call: PluginCall) = setBoolean(call, YandexAds::setLocationTracking)

    @PluginMethod
    fun showBanner(call: PluginCall) = runOnMainThread {
        val adUnitId = requireAdUnitId(call) ?: return@runOnMainThread
        if (!requireInitialized(call)) return@runOnMainThread
        if (bannerLoadCall != null) {
            call.reject("A banner load is already in progress", "LOAD_IN_PROGRESS")
            return@runOnMainThread
        }
        val currentActivity = activity
        if (currentActivity == null) {
            call.reject("Android Activity is unavailable", "ACTIVITY_UNAVAILABLE")
            return@runOnMainThread
        }

        destroyBannerAd()
        bannerAdUnitId = adUnitId
        bannerLoadCall = call
        // Size the creative to the safe window width, including landscape cutouts/navigation.
        val decorView = currentActivity.window.decorView
        val contentView = currentActivity.findViewById<ViewGroup>(android.R.id.content)
        val rootInsets = ViewCompat.getRootWindowInsets(decorView)
        var bannerWidthDp = context.resources.configuration.screenWidthDp
        if (rootInsets != null && decorView.width > 0) {
            val safeInsets = rootInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val parentWidth = if (contentView.width > 0) contentView.width else decorView.width
            val widthPixels = minOf(parentWidth, decorView.width - safeInsets.left - safeInsets.right)
            bannerWidthDp = (widthPixels / context.resources.displayMetrics.density).toInt()
        }
        val stickySize = BannerAdSize.sticky(context, bannerWidthDp)
        // Yandex reports a load and an impression but draws nothing in the wide low strip of a
        // landscape phone (SDK 8.6.0 and 8.8.1). Up to 400 dp wide it is drawn at 54 and 65 dp.
        // It has to stay a sticky size: the SDK does not refresh an inline one.
        val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val bannerSize = if (isLandscape && stickySize.getHeight(context) < 70) {
            BannerAdSize.sticky(context, minOf(bannerWidthDp, 360))
        } else {
            stickySize
        }
        val banner = BannerAdView(context)
        banner.apply {
            setAdSize(bannerSize)
            setBannerAdEventListener(object : BannerAdEventListener {
                override fun onAdLoaded() {
                    if (bannerAdView !== banner) return
                    val result = bannerResult(bannerAdUnitId, bannerSize)
                    notifyListeners("bannerLoaded", result)
                    bannerLoadCall?.resolve(result)
                    bannerLoadCall = null
                }

                override fun onAdFailedToLoad(error: AdRequestError) {
                    if (bannerAdView !== banner) return
                    val event = errorEvent(bannerAdUnitId, error.code, error.description)
                    notifyListeners("bannerFailedToLoad", event)
                    bannerLoadCall?.reject(error.description, "BANNER_LOAD_FAILED")
                    bannerLoadCall = null
                    // Keep the view alive: the SDK owns banner refresh and recovery.
                }

                override fun onAdClicked() {
                    if (bannerAdView !== banner) return
                    notifyListeners("bannerClicked", adEvent(bannerAdUnitId))
                }

                override fun onImpression(impressionData: ImpressionData?) {
                    if (bannerAdView !== banner) return
                    notifyListeners("bannerImpression", adEvent(bannerAdUnitId).put("impressionData", impressionData?.rawData))
                }
            })
        }
        bannerAdView = banner
        currentActivity.addContentView(
            banner,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START,
            ),
        )
        keepBannerAboveSystemBars(banner)
        banner.loadAd(AdRequest.Builder(adUnitId).build())
    }

    @PluginMethod
    fun removeBanner(call: PluginCall) = runOnMainThread {
        bannerLoadCall?.reject("Banner was removed", "BANNER_REMOVED")
        bannerLoadCall = null
        destroyBannerAd()
        call.resolve()
    }

    @PluginMethod
    fun prepareInterstitial(call: PluginCall) = runOnMainThread {
        val requestId = call.getString("requestId") ?: ""
        fun notifyRequest(event: String, payload: JSObject) {
            payload.put("requestId", requestId)
            notifyListeners(event, payload)
        }
        val adUnitId = requireAdUnitId(call) ?: return@runOnMainThread
        if (!requireInitialized(call)) return@runOnMainThread
        if (interstitialLoadCall != null) {
            call.reject("An interstitial load is already in progress", "LOAD_IN_PROGRESS")
            return@runOnMainThread
        }
        if (interstitialShowCall != null) {
            call.reject("An interstitial ad is already showing", "AD_SHOW_IN_PROGRESS")
            return@runOnMainThread
        }

        destroyInterstitialAd()
        interstitialAdUnitId = adUnitId
        interstitialLoadCall = call
        if (interstitialAdLoader == null) interstitialAdLoader = InterstitialAdLoader(context)
        val request = AdRequest.Builder(adUnitId).build()
        interstitialAdLoader?.loadAd(request, object : InterstitialAdLoadListener {
            override fun onAdLoaded(interstitialAd: InterstitialAd) {
                if (interstitialLoadCall !== call) return
                this@YandexAdsPlugin.interstitialAd = interstitialAd
                notifyRequest("interstitialLoaded", adEvent(interstitialAdUnitId))
                call.resolve()
                interstitialLoadCall = null
            }

            override fun onAdFailedToLoad(error: AdRequestError) {
                if (interstitialLoadCall !== call) return
                val event = errorEvent(interstitialAdUnitId, error.code, error.description)
                notifyRequest("interstitialFailedToLoad", event)
                call.reject(error.description, "INTERSTITIAL_LOAD_FAILED")
                interstitialLoadCall = null
            }
        })
    }

    @PluginMethod
    fun isInterstitialReady(call: PluginCall) = runOnMainThread {
        call.resolve(JSObject().put("ready", interstitialAd != null))
    }

    @PluginMethod
    fun showInterstitial(call: PluginCall) = runOnMainThread {
        val requestId = call.getString("requestId") ?: ""
        fun notifyRequest(event: String, payload: JSObject) {
            payload.put("requestId", requestId)
            notifyListeners(event, payload)
        }
        if (interstitialShowCall != null || rewardedShowCall != null) {
            call.reject("An ad is already showing", "AD_SHOW_IN_PROGRESS")
            return@runOnMainThread
        }
        val ad = interstitialAd
        val currentActivity = activity
        if (ad == null) {
            call.reject("Interstitial ad is not ready", "AD_NOT_READY")
            return@runOnMainThread
        }
        if (currentActivity == null) {
            call.reject("Android Activity is unavailable", "ACTIVITY_UNAVAILABLE")
            return@runOnMainThread
        }

        interstitialShowCall = call
        ad.setAdEventListener(object : InterstitialAdEventListener {
            override fun onAdShown() = notifyRequest("interstitialShown", adEvent(interstitialAdUnitId))
            override fun onAdClicked() = notifyRequest("interstitialClicked", adEvent(interstitialAdUnitId))
            override fun onAdImpression(impressionData: ImpressionData?) = notifyRequest("interstitialImpression", adEvent(interstitialAdUnitId).put("impressionData", impressionData?.rawData))
            override fun onAdDismissed() {
                if (interstitialShowCall !== call) return
                notifyRequest("interstitialDismissed", adEvent(interstitialAdUnitId))
                call.resolve(JSObject().put("presented", true))
                interstitialShowCall = null
                destroyInterstitialAd()
            }

            override fun onAdFailedToShow(adError: AdError) {
                if (interstitialShowCall !== call) return
                notifyRequest("interstitialFailedToShow", errorEvent(interstitialAdUnitId, null, adError.description))
                call.reject(adError.description, "INTERSTITIAL_SHOW_FAILED")
                interstitialShowCall = null
                destroyInterstitialAd()
            }
        })
        ad.show(currentActivity)
    }

    @PluginMethod
    fun prepareRewarded(call: PluginCall) = runOnMainThread {
        val requestId = call.getString("requestId") ?: ""
        fun notifyRequest(event: String, payload: JSObject) {
            payload.put("requestId", requestId)
            notifyListeners(event, payload)
        }
        val adUnitId = requireAdUnitId(call) ?: return@runOnMainThread
        if (!requireInitialized(call)) return@runOnMainThread
        if (rewardedLoadCall != null) {
            call.reject("A rewarded ad load is already in progress", "LOAD_IN_PROGRESS")
            return@runOnMainThread
        }
        if (rewardedShowCall != null) {
            call.reject("A rewarded ad is already showing", "AD_SHOW_IN_PROGRESS")
            return@runOnMainThread
        }

        destroyRewardedAd()
        rewardedAdUnitId = adUnitId
        rewardedLoadCall = call
        if (rewardedAdLoader == null) rewardedAdLoader = RewardedAdLoader(context)
        val request = AdRequest.Builder(adUnitId).build()
        rewardedAdLoader?.loadAd(request, object : RewardedAdLoadListener {
            override fun onAdLoaded(rewarded: RewardedAd) {
                if (rewardedLoadCall !== call) return
                rewardedAd = rewarded
                notifyRequest("rewardedLoaded", adEvent(rewardedAdUnitId))
                call.resolve()
                rewardedLoadCall = null
            }

            override fun onAdFailedToLoad(error: AdRequestError) {
                if (rewardedLoadCall !== call) return
                val event = errorEvent(rewardedAdUnitId, error.code, error.description)
                notifyRequest("rewardedFailedToLoad", event)
                call.reject(error.description, "REWARDED_LOAD_FAILED")
                rewardedLoadCall = null
            }
        })
    }

    @PluginMethod
    fun isRewardedReady(call: PluginCall) = runOnMainThread {
        call.resolve(JSObject().put("ready", rewardedAd != null))
    }

    @PluginMethod
    fun showRewarded(call: PluginCall) = runOnMainThread {
        val requestId = call.getString("requestId") ?: ""
        fun notifyRequest(event: String, payload: JSObject) {
            payload.put("requestId", requestId)
            notifyListeners(event, payload)
        }
        if (interstitialShowCall != null || rewardedShowCall != null) {
            call.reject("An ad is already showing", "AD_SHOW_IN_PROGRESS")
            return@runOnMainThread
        }
        val ad = rewardedAd
        val currentActivity = activity
        if (ad == null) {
            call.reject("Rewarded ad is not ready", "AD_NOT_READY")
            return@runOnMainThread
        }
        if (currentActivity == null) {
            call.reject("Android Activity is unavailable", "ACTIVITY_UNAVAILABLE")
            return@runOnMainThread
        }

        rewardedEarned = false
        rewardedShowCall = call
        ad.setAdEventListener(object : RewardedAdEventListener {
            override fun onAdShown() = notifyRequest("rewardedShown", adEvent(rewardedAdUnitId))
            override fun onAdClicked() = notifyRequest("rewardedClicked", adEvent(rewardedAdUnitId))
            override fun onAdImpression(impressionData: ImpressionData?) = notifyRequest("rewardedImpression", adEvent(rewardedAdUnitId).put("impressionData", impressionData?.rawData))
            override fun onRewarded(reward: Reward) {
                if (rewardedShowCall !== call) return
                rewardedEarned = true
                notifyRequest("rewarded", JSObject().apply {
                    put("adUnitId", rewardedAdUnitId)
                    put("amount", reward.amount)
                    put("type", reward.type)
                })
            }

            override fun onAdDismissed() {
                if (rewardedShowCall !== call) return
                notifyRequest("rewardedDismissed", adEvent(rewardedAdUnitId))
                call.resolve(JSObject().apply {
                    put("presented", true)
                    put("rewarded", rewardedEarned)
                })
                rewardedShowCall = null
                rewardedEarned = false
                destroyRewardedAd()
            }

            override fun onAdFailedToShow(adError: AdError) {
                if (rewardedShowCall !== call) return
                notifyRequest("rewardedFailedToShow", errorEvent(rewardedAdUnitId, null, adError.description))
                call.reject(adError.description, "REWARDED_SHOW_FAILED")
                rewardedShowCall = null
                rewardedEarned = false
                destroyRewardedAd()
            }
        })
        ad.show(currentActivity)
    }

    override fun handleOnDestroy() {
        runOnMainThread {
            bannerLoadCall?.reject("Plugin was destroyed", "PLUGIN_DESTROYED")
            interstitialLoadCall?.reject("Plugin was destroyed", "PLUGIN_DESTROYED")
            rewardedLoadCall?.reject("Plugin was destroyed", "PLUGIN_DESTROYED")
            interstitialShowCall?.reject("Plugin was destroyed", "PLUGIN_DESTROYED")
            rewardedShowCall?.reject("Plugin was destroyed", "PLUGIN_DESTROYED")
            initializingCall?.reject("Plugin was destroyed", "PLUGIN_DESTROYED")
            interstitialLoadCall = null
            rewardedLoadCall = null
            interstitialShowCall = null
            rewardedShowCall = null
            bannerLoadCall = null
            initializingCall = null
            interstitialAdLoader?.cancelLoading()
            rewardedAdLoader?.cancelLoading()
            interstitialAdLoader = null
            rewardedAdLoader = null
            destroyBannerAd()
            destroyInterstitialAd()
            destroyRewardedAd()
        }
    }

    private fun setBoolean(call: PluginCall, setter: (Boolean) -> Unit) = runOnMainThread {
        val value = call.getBoolean("value")
        if (value == null) {
            call.reject("value is required", "INVALID_ARGUMENT")
            return@runOnMainThread
        }
        setter(value)
        call.resolve()
    }

    private fun requireInitialized(call: PluginCall): Boolean {
        if (!initialized) call.reject("Call initialize() before loading ads", "NOT_INITIALIZED")
        return initialized
    }

    private fun requireAdUnitId(call: PluginCall): String? {
        val value = call.getString("adUnitId")?.trim()
        if (value.isNullOrEmpty()) call.reject("adUnitId is required", "INVALID_ARGUMENT")
        return value?.takeIf(String::isNotEmpty)
    }

    private fun initializeResult(timedOut: Boolean) =
        JSObject().put("version", YandexAds.libraryVersion).put("timedOut", timedOut)
    private fun adEvent(adUnitId: String) = JSObject().put("adUnitId", adUnitId)
    private fun bannerResult(adUnitId: String, bannerSize: BannerAdSize) = JSObject().apply {
        put("adUnitId", adUnitId)
        put("width", bannerSize.width)
        put("height", bannerSize.height)
    }
    private fun errorEvent(adUnitId: String, code: Int?, message: String) = JSObject().apply {
        put("adUnitId", adUnitId)
        code?.let { put("code", it) }
        put("message", message)
    }

    private fun destroyInterstitialAd() {
        interstitialAd?.setAdEventListener(null)
        interstitialAd = null
    }

    // BarsukStudio: addContentView attaches the banner to the activity content
    // frame, which is edge-to-edge on Android 15+ (targetSdk 35+). A bottom
    // gravity banner then draws under the navigation bar, so mirror the bottom
    // system bar inset as a margin. Older windows consume those insets before
    // the content frame sees them, which keeps the margin at 0 there.
    private fun keepBannerAboveSystemBars(banner: BannerAdView) {
        ViewCompat.setOnApplyWindowInsetsListener(banner) { view, insets ->
            val safeInsets = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val params = view.layoutParams as? FrameLayout.LayoutParams
            if (params != null && (params.bottomMargin != safeInsets.bottom ||
                params.leftMargin != safeInsets.left || params.rightMargin != safeInsets.right)) {
                params.leftMargin = safeInsets.left
                params.rightMargin = safeInsets.right
                params.bottomMargin = safeInsets.bottom
                view.layoutParams = params
            }
            insets
        }
        ViewCompat.requestApplyInsets(banner)
    }

    private fun destroyBannerAd() {
        bannerAdView?.setBannerAdEventListener(null)
        (bannerAdView?.parent as? ViewGroup)?.removeView(bannerAdView)
        bannerAdView?.destroy()
        bannerAdView = null
    }

    private fun destroyRewardedAd() {
        rewardedAd?.setAdEventListener(null)
        rewardedAd = null
    }

    private fun runOnMainThread(block: () -> Unit) {
        activity?.runOnUiThread(block) ?: bridge.executeOnMainThread(block)
    }
}
