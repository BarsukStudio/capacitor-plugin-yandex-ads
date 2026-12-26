import type { PluginListenerHandle } from '@capacitor/core';

export interface InitializeOptions {
  userConsent?: boolean;
  ageRestricted?: boolean;
  locationTracking?: boolean;
  enableLogging?: boolean;
}

export interface InitializeResult {
  version: string;
  /** Answered by the limit (10 s from the SDK start), not by the SDK; ads can be requested anyway. */
  timedOut: boolean;
}

export interface BooleanValue {
  value: boolean;
}

export interface BannerOptions {
  adUnitId: string;
}

export interface AdRequestOptions {
  /** Returned in every event of this show, so a late event is not taken for a newer request. */
  requestId?: string;
}

export interface AdLoadOptions {
  adUnitId: string;
  /** Returned in every event of this load. */
  requestId?: string;
}

export interface BannerResult {
  adUnitId: string;
  width: number;
  height: number;
}

export interface AdReadyResult {
  ready: boolean;
}

export interface FullscreenAdResult {
  presented: boolean;
}

export interface RewardedAdResult extends FullscreenAdResult {
  rewarded: boolean;
}

export interface AdEvent {
  adUnitId: string;
  /** Interstitial and rewarded events only; an empty string when the call passed none. */
  requestId?: string;
}

export interface AdImpressionEvent extends AdEvent {
  /** The SDK's raw JSON string; absent or `null` when the SDK provides no revenue data. */
  impressionData?: string | null;
}

export interface AdErrorEvent extends AdEvent {
  code?: number;
  message: string;
}

export interface RewardEvent extends AdEvent {
  amount: number;
  type: string;
}

export type YandexAdsEventName =
  | 'bannerLoaded'
  | 'bannerClicked'
  | 'bannerImpression'
  | 'bannerFailedToLoad'
  | 'interstitialLoaded'
  | 'interstitialShown'
  | 'interstitialClicked'
  | 'interstitialImpression'
  | 'interstitialDismissed'
  | 'interstitialFailedToLoad'
  | 'interstitialFailedToShow'
  | 'rewardedLoaded'
  | 'rewardedShown'
  | 'rewardedClicked'
  | 'rewardedImpression'
  | 'rewardedDismissed'
  | 'rewardedFailedToLoad'
  | 'rewardedFailedToShow'
  | 'rewarded';

export interface YandexAdsPlugin {
  initialize(options?: InitializeOptions): Promise<InitializeResult>;
  /**
   * Drops the banner, the loaded ads and the loads in progress, e.g. before a privacy choice changes.
   * A load in progress rejects with `ADS_RESET`; the call itself rejects with `AD_SHOW_IN_PROGRESS`
   * while a fullscreen ad is showing. The plugin outlives a WebView reload, so call it at startup too.
   */
  resetAds(): Promise<void>;
  setUserConsent(options: BooleanValue): Promise<void>;
  setAgeRestricted(options: BooleanValue): Promise<void>;
  setLocationTracking(options: BooleanValue): Promise<void>;
  showBanner(options: BannerOptions): Promise<BannerResult>;
  removeBanner(): Promise<void>;
  prepareInterstitial(options: AdLoadOptions): Promise<void>;
  isInterstitialReady(): Promise<AdReadyResult>;
  showInterstitial(options?: AdRequestOptions): Promise<FullscreenAdResult>;
  prepareRewarded(options: AdLoadOptions): Promise<void>;
  isRewardedReady(): Promise<AdReadyResult>;
  showRewarded(options?: AdRequestOptions): Promise<RewardedAdResult>;

  addListener(eventName: 'rewarded', listenerFunc: (event: RewardEvent) => void): Promise<PluginListenerHandle>;
  addListener(
    eventName:
      | 'bannerFailedToLoad'
      | 'interstitialFailedToLoad'
      | 'interstitialFailedToShow'
      | 'rewardedFailedToLoad'
      | 'rewardedFailedToShow',
    listenerFunc: (event: AdErrorEvent) => void,
  ): Promise<PluginListenerHandle>;
  addListener(eventName: 'bannerLoaded', listenerFunc: (event: BannerResult) => void): Promise<PluginListenerHandle>;
  addListener(
    eventName: 'bannerImpression' | 'interstitialImpression' | 'rewardedImpression',
    listenerFunc: (event: AdImpressionEvent) => void,
  ): Promise<PluginListenerHandle>;
  addListener(eventName: YandexAdsEventName, listenerFunc: (event: AdEvent) => void): Promise<PluginListenerHandle>;
  removeAllListeners(): Promise<void>;
}
