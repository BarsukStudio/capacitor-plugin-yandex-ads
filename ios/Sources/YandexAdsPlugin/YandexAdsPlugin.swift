import Capacitor
import Foundation
import UIKit
import YandexMobileAds

@objc(YandexAdsPlugin)
public class YandexAdsPlugin: CAPPlugin, CAPBridgedPlugin {
    public let identifier = "YandexAdsPlugin"
    public let jsName = "YandexAds"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "resetAds", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "initialize", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "setUserConsent", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "setAgeRestricted", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "setLocationTracking", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "showBanner", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "removeBanner", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "prepareInterstitial", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "isInterstitialReady", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "showInterstitial", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "prepareRewarded", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "isRewardedReady", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "showRewarded", returnType: CAPPluginReturnPromise)
    ]

    private var interstitialAdLoader = InterstitialAdLoader()
    private var rewardedAdLoader = RewardedAdLoader()
    private var bannerAdView: BannerAdView?
    private var bannerLoadCall: CAPPluginCall?
    private var bannerAdUnitID = ""
    private var interstitialAd: InterstitialAd?
    private var rewardedAd: RewardedAd?
    private var interstitialAdUnitID = ""
    private var rewardedAdUnitID = ""
    private var interstitialShowCall: CAPPluginCall?
    private var rewardedShowCall: CAPPluginCall?
    private var rewardedEarned = false
    private var initialized = false
    private var initializingCall: CAPPluginCall?
    private var interstitialLoadCall: CAPPluginCall?
    private var rewardedLoadCall: CAPPluginCall?

    @objc func initialize(_ call: CAPPluginCall) {
        runOnMain { self.initializeOnMain(call) }
    }

    @MainActor private func initializeOnMain(_ call: CAPPluginCall) {
        call.getBool("userConsent").map(YandexAds.setUserConsent)
        call.getBool("ageRestricted").map(YandexAds.setAgeRestricted)
        call.getBool("locationTracking").map(YandexAds.setLocationTracking)
        if call.getBool("enableLogging") == true {
            YandexAds.enableLogging()
        }

        if initialized {
            call.resolve(["version": YandexAds.sdkVersion.stringValue, "timedOut": false])
            return
        }

        let replacedCall = initializingCall
        initializingCall = call
        if let replacedCall {
            // A WebView reload: the page that started the SDK is gone, the new one gets its answer.
            replacedCall.reject("A newer initialize() call replaced this one", "INITIALIZATION_REPLACED")
            return
        }
        YandexAds.initializeSDK { [weak self] in
            self?.runOnMain { self?.finishInitialization(timedOut: false) }
        }
        // The SDK sometimes never answers. Loads stop waiting then: it can also start itself
        // before the first ad request.
        DispatchQueue.main.asyncAfter(deadline: .now() + 10) { [weak self] in
            self?.finishInitialization(timedOut: true)
        }
    }

    private func finishInitialization(timedOut: Bool) {
        guard let call = initializingCall else { return }
        initializingCall = nil
        initialized = true
        call.resolve(["version": YandexAds.sdkVersion.stringValue, "timedOut": timedOut])
    }

    // WebView reloads keep this plugin alive. Retire native loads before privacy changes.
    @objc func resetAds(_ call: CAPPluginCall) {
        runOnMain {
            guard self.interstitialShowCall == nil, self.rewardedShowCall == nil else {
                call.reject("An ad is already showing", "AD_SHOW_IN_PROGRESS")
                return
            }
            let interstitialCall = self.interstitialLoadCall
            let rewardedCall = self.rewardedLoadCall
            self.interstitialLoadCall = nil
            self.rewardedLoadCall = nil
            self.interstitialAdLoader.cancelLoading()
            self.rewardedAdLoader.cancelLoading()
            self.interstitialAdLoader = InterstitialAdLoader()
            self.rewardedAdLoader = RewardedAdLoader()
            interstitialCall?.reject("Privacy choices are changing", "ADS_RESET")
            rewardedCall?.reject("Privacy choices are changing", "ADS_RESET")
            self.bannerLoadCall?.reject("Privacy choices are changing", "ADS_RESET")
            self.bannerLoadCall = nil
            self.destroyBannerAd()
            self.destroyInterstitialAd()
            self.destroyRewardedAd()
            call.resolve()
        }
    }

    @objc func setUserConsent(_ call: CAPPluginCall) {
        runOnMain { self.setBoolean(call, setter: YandexAds.setUserConsent) }
    }

    @objc func setAgeRestricted(_ call: CAPPluginCall) {
        runOnMain { self.setBoolean(call, setter: YandexAds.setAgeRestricted) }
    }

    @objc func setLocationTracking(_ call: CAPPluginCall) {
        runOnMain { self.setBoolean(call, setter: YandexAds.setLocationTracking) }
    }

    @objc func showBanner(_ call: CAPPluginCall) {
        runOnMain { self.showBannerOnMain(call) }
    }

    @MainActor private func showBannerOnMain(_ call: CAPPluginCall) {
        guard requireInitialized(call), let adUnitID = requireAdUnitID(call) else { return }
        guard bannerLoadCall == nil else {
            call.reject("A banner load is already in progress", "LOAD_IN_PROGRESS")
            return
        }
        guard let viewController = bridge?.viewController else {
            call.reject("iOS view controller is unavailable", "VIEW_CONTROLLER_UNAVAILABLE")
            return
        }

        destroyBannerAd()
        bannerAdUnitID = adUnitID
        bannerLoadCall = call
        // Fit the sticky banner between the side safe-area insets (Dynamic Island,
        // rounded corners) like Android; fall back to the full view while the guide is empty.
        let safeWidth = viewController.view.safeAreaLayoutGuide.layoutFrame.width
        let width = max(safeWidth > 0 ? safeWidth : viewController.view.bounds.width, 1)
        let stickySize = BannerAdSize.sticky(containerWidth: width)
        // Yandex counts an impression but draws nothing in the wide low strip of a landscape
        // iPhone, usually from the first refresh on (SDK 8.7.1). A narrow one is drawn. It has
        // to stay a sticky size: the SDK does not refresh an inline one.
        let isLandscape = viewController.view.bounds.width > viewController.view.bounds.height
        let bannerSize = isLandscape && stickySize.size.height < 70
            ? BannerAdSize.sticky(containerWidth: min(width, 360))
            : stickySize
        let banner = BannerAdView(adSize: bannerSize)
        banner.delegate = self
        bannerAdView = banner
        banner.displayAtBottom(in: viewController.view)
        banner.loadAd(with: AdRequest(adUnitID: adUnitID))
    }

    @objc func removeBanner(_ call: CAPPluginCall) {
        runOnMain {
            self.bannerLoadCall?.reject("Banner was removed", "BANNER_REMOVED")
            self.bannerLoadCall = nil
            self.destroyBannerAd()
            call.resolve()
        }
    }

    @objc func prepareInterstitial(_ call: CAPPluginCall) {
        runOnMain { self.prepareInterstitialOnMain(call) }
    }

    @MainActor private func prepareInterstitialOnMain(_ call: CAPPluginCall) {
        guard requireInitialized(call), let adUnitID = requireAdUnitID(call) else { return }
        guard interstitialLoadCall == nil else {
            call.reject("An interstitial load is already in progress", "LOAD_IN_PROGRESS")
            return
        }
        guard interstitialShowCall == nil else {
            call.reject("An interstitial ad is already showing", "AD_SHOW_IN_PROGRESS")
            return
        }

        destroyInterstitialAd()
        interstitialAdUnitID = adUnitID
        interstitialLoadCall = call
        interstitialAdLoader.loadAd(with: AdRequest(adUnitID: adUnitID)) { [weak self] result in
            guard let self, self.interstitialLoadCall === call else { return }
            self.interstitialLoadCall = nil
            switch result {
            case .success(let ad):
                self.interstitialAd = ad
                ad.delegate = self
                self.notifyRequest("interstitialLoaded", call: call, data: self.adEvent(adUnitID))
                call.resolve()
            case .failure(let error):
                self.notifyRequest("interstitialFailedToLoad", call: call, data: self.errorEvent(adUnitID, error))
                self.reject(call, error: error, code: "INTERSTITIAL_LOAD_FAILED")
            }
        }
    }

    @objc func isInterstitialReady(_ call: CAPPluginCall) {
        runOnMain {
            call.resolve(["ready": self.interstitialAd != nil])
        }
    }

    @objc func showInterstitial(_ call: CAPPluginCall) {
        runOnMain { self.showInterstitialOnMain(call) }
    }

    @MainActor private func showInterstitialOnMain(_ call: CAPPluginCall) {
        guard interstitialShowCall == nil, rewardedShowCall == nil else {
            call.reject("An ad is already showing", "AD_SHOW_IN_PROGRESS")
            return
        }
        guard let ad = interstitialAd else {
            call.reject("Interstitial ad is not ready", "AD_NOT_READY")
            return
        }
        guard let viewController = bridge?.viewController else {
            call.reject("iOS view controller is unavailable", "VIEW_CONTROLLER_UNAVAILABLE")
            return
        }
        interstitialShowCall = call
        ad.show(from: viewController)
    }

    @objc func prepareRewarded(_ call: CAPPluginCall) {
        runOnMain { self.prepareRewardedOnMain(call) }
    }

    @MainActor private func prepareRewardedOnMain(_ call: CAPPluginCall) {
        guard requireInitialized(call), let adUnitID = requireAdUnitID(call) else { return }
        guard rewardedLoadCall == nil else {
            call.reject("A rewarded ad load is already in progress", "LOAD_IN_PROGRESS")
            return
        }
        guard rewardedShowCall == nil else {
            call.reject("A rewarded ad is already showing", "AD_SHOW_IN_PROGRESS")
            return
        }

        destroyRewardedAd()
        rewardedAdUnitID = adUnitID
        rewardedLoadCall = call
        rewardedAdLoader.loadAd(with: AdRequest(adUnitID: adUnitID)) { [weak self] result in
            guard let self, self.rewardedLoadCall === call else { return }
            self.rewardedLoadCall = nil
            switch result {
            case .success(let ad):
                self.rewardedAd = ad
                ad.delegate = self
                self.notifyRequest("rewardedLoaded", call: call, data: self.adEvent(adUnitID))
                call.resolve()
            case .failure(let error):
                self.notifyRequest("rewardedFailedToLoad", call: call, data: self.errorEvent(adUnitID, error))
                self.reject(call, error: error, code: "REWARDED_LOAD_FAILED")
            }
        }
    }

    @objc func isRewardedReady(_ call: CAPPluginCall) {
        runOnMain {
            call.resolve(["ready": self.rewardedAd != nil])
        }
    }

    @objc func showRewarded(_ call: CAPPluginCall) {
        runOnMain { self.showRewardedOnMain(call) }
    }

    @MainActor private func showRewardedOnMain(_ call: CAPPluginCall) {
        guard interstitialShowCall == nil, rewardedShowCall == nil else {
            call.reject("An ad is already showing", "AD_SHOW_IN_PROGRESS")
            return
        }
        guard let ad = rewardedAd else {
            call.reject("Rewarded ad is not ready", "AD_NOT_READY")
            return
        }
        guard let viewController = bridge?.viewController else {
            call.reject("iOS view controller is unavailable", "VIEW_CONTROLLER_UNAVAILABLE")
            return
        }
        rewardedEarned = false
        rewardedShowCall = call
        ad.show(from: viewController)
    }

    @MainActor private func setBoolean(_ call: CAPPluginCall, setter: (Bool) -> Void) {
        guard let value = call.getBool("value") else {
            call.reject("value is required", "INVALID_ARGUMENT")
            return
        }
        setter(value)
        call.resolve()
    }

    @MainActor private func requireInitialized(_ call: CAPPluginCall) -> Bool {
        guard initialized else {
            call.reject("Call initialize() before loading ads", "NOT_INITIALIZED")
            return false
        }
        return true
    }

    @MainActor private func requireAdUnitID(_ call: CAPPluginCall) -> String? {
        guard let value = call.getString("adUnitId")?.trimmingCharacters(in: .whitespacesAndNewlines), !value.isEmpty else {
            call.reject("adUnitId is required", "INVALID_ARGUMENT")
            return nil
        }
        return value
    }

    @MainActor private func notifyRequest(_ event: String, call: CAPPluginCall, data: [String: Any]) {
        var payload = data
        payload["requestId"] = call.getString("requestId") ?? ""
        notifyListeners(event, data: payload)
    }

    @MainActor private func adEvent(_ adUnitID: String) -> [String: Any] {
        ["adUnitId": adUnitID]
    }

    @MainActor private func impressionEvent(_ adUnitID: String, _ impressionData: ImpressionData?) -> [String: Any] {
        var payload = adEvent(adUnitID)
        if let impressionData = impressionData {
            payload["impressionData"] = impressionData.rawData
        } else {
            payload["impressionData"] = NSNull()
        }
        return payload
    }

    @MainActor private func errorEvent(_ adUnitID: String, _ error: Error) -> [String: Any] {
        let nsError = error as NSError
        return ["adUnitId": adUnitID, "code": nsError.code, "message": nsError.localizedDescription]
    }

    @MainActor private func reject(_ call: CAPPluginCall, error: Error, code: String) {
        call.reject((error as NSError).localizedDescription, code, error)
    }

    @MainActor private func destroyInterstitialAd() {
        interstitialAd?.delegate = nil
        interstitialAd = nil
    }

    @MainActor private func destroyBannerAd() {
        bannerAdView?.delegate = nil
        bannerAdView?.removeFromSuperview()
        bannerAdView = nil
    }

    @MainActor private func destroyRewardedAd() {
        rewardedAd?.delegate = nil
        rewardedAd = nil
    }

    private func runOnMain(_ block: @escaping @MainActor () -> Void) {
        DispatchQueue.main.async(execute: block)
    }
}

@MainActor extension YandexAdsPlugin: BannerAdViewDelegate {
    public func bannerAdViewDidLoad(_ bannerAdView: BannerAdView) {
        guard self.bannerAdView === bannerAdView else { return }
        let size = bannerAdView.adContentSize()
        let result: [String: Any] = [
            "adUnitId": bannerAdUnitID,
            "width": size.width,
            "height": size.height
        ]
        notifyListeners("bannerLoaded", data: result)
        bannerLoadCall?.resolve(result)
        bannerLoadCall = nil
    }

    public func bannerAdViewDidFailLoading(_ bannerAdView: BannerAdView, error: Error) {
        guard self.bannerAdView === bannerAdView else { return }
        notifyListeners("bannerFailedToLoad", data: errorEvent(bannerAdUnitID, error))
        bannerLoadCall?.reject((error as NSError).localizedDescription, "BANNER_LOAD_FAILED", error)
        bannerLoadCall = nil
        // Keep the view alive: the SDK owns banner refresh and recovery.
    }

    public func bannerAdViewDidClick(_ bannerAdView: BannerAdView) {
        guard self.bannerAdView === bannerAdView else { return }
        notifyListeners("bannerClicked", data: adEvent(bannerAdUnitID))
    }

    public func bannerAdView(_ bannerAdView: BannerAdView, didTrackImpression impressionData: ImpressionData?) {
        guard self.bannerAdView === bannerAdView else { return }
        notifyListeners("bannerImpression", data: impressionEvent(bannerAdUnitID, impressionData))
    }
}

@MainActor extension YandexAdsPlugin: InterstitialAdDelegate {
    public func interstitialAdDidShow(_ interstitialAd: InterstitialAd) {
        guard self.interstitialAd === interstitialAd, let call = interstitialShowCall else { return }
        notifyRequest("interstitialShown", call: call, data: adEvent(interstitialAdUnitID))
    }

    public func interstitialAdDidDismiss(_ interstitialAd: InterstitialAd) {
        guard self.interstitialAd === interstitialAd, let call = interstitialShowCall else { return }
        notifyRequest("interstitialDismissed", call: call, data: adEvent(interstitialAdUnitID))
        call.resolve(["presented": true])
        interstitialShowCall = nil
        destroyInterstitialAd()
    }

    public func interstitialAdDidClick(_ interstitialAd: InterstitialAd) {
        guard self.interstitialAd === interstitialAd, let call = interstitialShowCall else { return }
        notifyRequest("interstitialClicked", call: call, data: adEvent(interstitialAdUnitID))
    }

    public func interstitialAd(_ interstitialAd: InterstitialAd, didTrackImpression impressionData: ImpressionData?) {
        guard self.interstitialAd === interstitialAd, let call = interstitialShowCall else { return }
        notifyRequest("interstitialImpression", call: call, data: impressionEvent(interstitialAdUnitID, impressionData))
    }

    public func interstitialAd(_ interstitialAd: InterstitialAd, didFailToShow error: Error) {
        guard self.interstitialAd === interstitialAd, let call = interstitialShowCall else { return }
        notifyRequest("interstitialFailedToShow", call: call, data: errorEvent(interstitialAdUnitID, error))
        call.reject((error as NSError).localizedDescription, "INTERSTITIAL_SHOW_FAILED", error)
        interstitialShowCall = nil
        destroyInterstitialAd()
    }
}

@MainActor extension YandexAdsPlugin: RewardedAdDelegate {
    public func rewardedAdDidShow(_ rewardedAd: RewardedAd) {
        guard self.rewardedAd === rewardedAd, let call = rewardedShowCall else { return }
        notifyRequest("rewardedShown", call: call, data: adEvent(rewardedAdUnitID))
    }

    public func rewardedAdDidDismiss(_ rewardedAd: RewardedAd) {
        guard self.rewardedAd === rewardedAd, let call = rewardedShowCall else { return }
        notifyRequest("rewardedDismissed", call: call, data: adEvent(rewardedAdUnitID))
        call.resolve(["presented": true, "rewarded": rewardedEarned])
        rewardedShowCall = nil
        rewardedEarned = false
        destroyRewardedAd()
    }

    public func rewardedAdDidClick(_ rewardedAd: RewardedAd) {
        guard self.rewardedAd === rewardedAd, let call = rewardedShowCall else { return }
        notifyRequest("rewardedClicked", call: call, data: adEvent(rewardedAdUnitID))
    }

    public func rewardedAd(_ rewardedAd: RewardedAd, didTrackImpression impressionData: ImpressionData?) {
        guard self.rewardedAd === rewardedAd, let call = rewardedShowCall else { return }
        notifyRequest("rewardedImpression", call: call, data: impressionEvent(rewardedAdUnitID, impressionData))
    }

    public func rewardedAd(_ rewardedAd: RewardedAd, didReward reward: Reward) {
        guard self.rewardedAd === rewardedAd, let call = rewardedShowCall else { return }
        rewardedEarned = true
        notifyRequest("rewarded", call: call, data: [
            "adUnitId": rewardedAdUnitID,
            "amount": reward.amount,
            "type": reward.type
        ])
    }

    public func rewardedAd(_ rewardedAd: RewardedAd, didFailToShow error: Error) {
        guard self.rewardedAd === rewardedAd, let call = rewardedShowCall else { return }
        notifyRequest("rewardedFailedToShow", call: call, data: errorEvent(rewardedAdUnitID, error))
        call.reject((error as NSError).localizedDescription, "REWARDED_SHOW_FAILED", error)
        rewardedShowCall = nil
        rewardedEarned = false
        destroyRewardedAd()
    }
}
