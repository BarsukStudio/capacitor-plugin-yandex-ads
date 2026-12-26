# capacitor-plugin-yandex-ads

Native Capacitor 8 plugin for Yandex Mobile Ads SDK 8.8.1 on Android and 8.7.1
on iOS through CocoaPods and Swift Package Manager. iOS 8.8.1 is built with Xcode 27: this
plugin compiles with Xcode 26.5, but an app does not link, so the pin waits for the newer Xcode.

Supported:

- sticky banner ads at the bottom of the screen, inside the safe area;
- interstitial ads;
- rewarded ads;
- load/show lifecycle events;
- user consent, age restriction, and location-tracking privacy flags.

The plugin intentionally contains no Cordova hooks, launcher activities, or `MainActivity` replacement.

In landscape, when the full-width sticky size is lower than 70 (a phone, not a
tablet), the banner is requested at most 360 wide: Yandex draws an empty block in a
wide strip that low, although it reports a load and an impression. On Android it is
empty at once, on iOS usually from the first refresh on, about a minute after the
load. An inline size is no way out: the SDK does not refresh it.

Banner load errors settle the pending bridge call but keep the native view alive.
The Yandex SDK refreshes a banner that has loaded once; it was not seen to retry a
first load that failed, so the app may repeat `showBanner()` with a bounded budget.
Explicit removal detaches listeners and destroys the view. Stale
callbacks from a removed/replaced view cannot settle the current banner request.
Device acceptance must cover an initial failure, refresh failure and Remove Ads.

Only one fullscreen ad is shown at a time: a second `showInterstitial()` or
`showRewarded()` rejects with `AD_SHOW_IN_PROGRESS`. Pass a `requestId` to a load or
a show to get it back in every event of that request.

Banner/interstitial/rewarded impression events include `impressionData`: the SDK's
raw JSON string; `null` on iOS or no field on Android when the SDK provides no
revenue data.
The bridge does not replace missing revenue with zero or emit a second impression event.

## Requirements

- Capacitor 8;
- Android `minSdkVersion` 24 or newer and `compileSdkVersion` 35 or newer;
- iOS 15 or newer;
- Xcode 16.4 or newer.

## Install

Until the package is published to npm, install it directly from this repository:

```bash
npm install git+https://github.com/BarsukStudio/capacitor-plugin-yandex-ads.git
npx cap sync
```

Production applications should pin a release tag or an exact commit instead of
following the repository branch.

For local development:

```bash
npm install /absolute/path/to/cordova-plugin-yandex-ads
npx cap sync
```

On Android, the SDK is published only in the Yandex repository since 8.7.0. Add it to
`allprojects.repositories` in the app's `android/build.gradle`:

```groovy
maven {
    url = "https://ads.maven.yandex.net/"
    content { includeGroup "com.yandex.android" }
}
```

On iOS, add the current Yandex `SKAdNetworkItems` list to the app's `Info.plist`. The SDK dependency itself is installed automatically by CocoaPods or Swift Package Manager.

## Usage

```ts
import { YandexAds } from 'capacitor-plugin-yandex-ads';

await YandexAds.initialize({
  // Set true only after your own consent UI has collected valid consent.
  userConsent: false,
  ageRestricted: false,
  locationTracking: false,
});

await YandexAds.showBanner({ adUnitId: 'demo-banner-yandex' });
await YandexAds.prepareInterstitial({ adUnitId: 'demo-interstitial-yandex' });
const interstitialResult = await YandexAds.showInterstitial();

await YandexAds.prepareRewarded({ adUnitId: 'demo-rewarded-yandex' });
const rewardedResult = await YandexAds.showRewarded();
if (rewardedResult.rewarded) {
  // Grant the reward here.
}
```

`initialize()` resolves when the SDK answers, or with `timedOut: true` 10 seconds after the SDK was started: the SDK sometimes never answers. Ads can be requested either way; whether they load after a timeout is up to the SDK. A newer `initialize()` call (a reloaded page) takes over a pending one, which is rejected with `INITIALIZATION_REPLACED`.

`prepareInterstitial()` and `prepareRewarded()` resolve only after an ad has loaded. `showInterstitial()` and `showRewarded()` resolve after the fullscreen ad closes. A rewarded result is `true` only when the native Yandex SDK emitted its reward callback. Lifecycle events remain available for UI and analytics.

The web implementation reports the plugin as unavailable. Route browser builds to a web ad provider before calling this API.

## API

<docgen-index>

* [`initialize(...)`](#initialize)
* [`resetAds()`](#resetads)
* [`setUserConsent(...)`](#setuserconsent)
* [`setAgeRestricted(...)`](#setagerestricted)
* [`setLocationTracking(...)`](#setlocationtracking)
* [`showBanner(...)`](#showbanner)
* [`removeBanner()`](#removebanner)
* [`prepareInterstitial(...)`](#prepareinterstitial)
* [`isInterstitialReady()`](#isinterstitialready)
* [`showInterstitial(...)`](#showinterstitial)
* [`prepareRewarded(...)`](#preparerewarded)
* [`isRewardedReady()`](#isrewardedready)
* [`showRewarded(...)`](#showrewarded)
* [`addListener('rewarded', ...)`](#addlistenerrewarded-)
* [`addListener('bannerFailedToLoad' | 'interstitialFailedToLoad' | 'interstitialFailedToShow' | 'rewardedFailedToLoad' | 'rewardedFailedToShow', ...)`](#addlistenerbannerfailedtoload--interstitialfailedtoload--interstitialfailedtoshow--rewardedfailedtoload--rewardedfailedtoshow-)
* [`addListener('bannerLoaded', ...)`](#addlistenerbannerloaded-)
* [`addListener('bannerImpression' | 'interstitialImpression' | 'rewardedImpression', ...)`](#addlistenerbannerimpression--interstitialimpression--rewardedimpression-)
* [`addListener(YandexAdsEventName, ...)`](#addlisteneryandexadseventname-)
* [`removeAllListeners()`](#removealllisteners)
* [Interfaces](#interfaces)
* [Type Aliases](#type-aliases)

</docgen-index>

<docgen-api>
<!--Update the source file JSDoc comments and rerun docgen to update the docs below-->

### initialize(...)

```typescript
initialize(options?: InitializeOptions | undefined) => Promise<InitializeResult>
```

| Param         | Type                                                            |
| ------------- | --------------------------------------------------------------- |
| **`options`** | <code><a href="#initializeoptions">InitializeOptions</a></code> |

**Returns:** <code>Promise&lt;<a href="#initializeresult">InitializeResult</a>&gt;</code>

--------------------


### resetAds()

```typescript
resetAds() => Promise<void>
```

Drops the banner, the loaded ads and the loads in progress, e.g. before a privacy choice changes.
A load in progress rejects with `ADS_RESET`; the call itself rejects with `AD_SHOW_IN_PROGRESS`
while a fullscreen ad is showing. The plugin outlives a WebView reload, so call it at startup too.

--------------------


### setUserConsent(...)

```typescript
setUserConsent(options: BooleanValue) => Promise<void>
```

| Param         | Type                                                  |
| ------------- | ----------------------------------------------------- |
| **`options`** | <code><a href="#booleanvalue">BooleanValue</a></code> |

--------------------


### setAgeRestricted(...)

```typescript
setAgeRestricted(options: BooleanValue) => Promise<void>
```

| Param         | Type                                                  |
| ------------- | ----------------------------------------------------- |
| **`options`** | <code><a href="#booleanvalue">BooleanValue</a></code> |

--------------------


### setLocationTracking(...)

```typescript
setLocationTracking(options: BooleanValue) => Promise<void>
```

| Param         | Type                                                  |
| ------------- | ----------------------------------------------------- |
| **`options`** | <code><a href="#booleanvalue">BooleanValue</a></code> |

--------------------


### showBanner(...)

```typescript
showBanner(options: BannerOptions) => Promise<BannerResult>
```

| Param         | Type                                                    |
| ------------- | ------------------------------------------------------- |
| **`options`** | <code><a href="#banneroptions">BannerOptions</a></code> |

**Returns:** <code>Promise&lt;<a href="#bannerresult">BannerResult</a>&gt;</code>

--------------------


### removeBanner()

```typescript
removeBanner() => Promise<void>
```

--------------------


### prepareInterstitial(...)

```typescript
prepareInterstitial(options: AdLoadOptions) => Promise<void>
```

| Param         | Type                                                    |
| ------------- | ------------------------------------------------------- |
| **`options`** | <code><a href="#adloadoptions">AdLoadOptions</a></code> |

--------------------


### isInterstitialReady()

```typescript
isInterstitialReady() => Promise<AdReadyResult>
```

**Returns:** <code>Promise&lt;<a href="#adreadyresult">AdReadyResult</a>&gt;</code>

--------------------


### showInterstitial(...)

```typescript
showInterstitial(options?: AdRequestOptions | undefined) => Promise<FullscreenAdResult>
```

| Param         | Type                                                          |
| ------------- | ------------------------------------------------------------- |
| **`options`** | <code><a href="#adrequestoptions">AdRequestOptions</a></code> |

**Returns:** <code>Promise&lt;<a href="#fullscreenadresult">FullscreenAdResult</a>&gt;</code>

--------------------


### prepareRewarded(...)

```typescript
prepareRewarded(options: AdLoadOptions) => Promise<void>
```

| Param         | Type                                                    |
| ------------- | ------------------------------------------------------- |
| **`options`** | <code><a href="#adloadoptions">AdLoadOptions</a></code> |

--------------------


### isRewardedReady()

```typescript
isRewardedReady() => Promise<AdReadyResult>
```

**Returns:** <code>Promise&lt;<a href="#adreadyresult">AdReadyResult</a>&gt;</code>

--------------------


### showRewarded(...)

```typescript
showRewarded(options?: AdRequestOptions | undefined) => Promise<RewardedAdResult>
```

| Param         | Type                                                          |
| ------------- | ------------------------------------------------------------- |
| **`options`** | <code><a href="#adrequestoptions">AdRequestOptions</a></code> |

**Returns:** <code>Promise&lt;<a href="#rewardedadresult">RewardedAdResult</a>&gt;</code>

--------------------


### addListener('rewarded', ...)

```typescript
addListener(eventName: 'rewarded', listenerFunc: (event: RewardEvent) => void) => Promise<PluginListenerHandle>
```

| Param              | Type                                                                    |
| ------------------ | ----------------------------------------------------------------------- |
| **`eventName`**    | <code>'rewarded'</code>                                                 |
| **`listenerFunc`** | <code>(event: <a href="#rewardevent">RewardEvent</a>) =&gt; void</code> |

**Returns:** <code>Promise&lt;<a href="#pluginlistenerhandle">PluginListenerHandle</a>&gt;</code>

--------------------


### addListener('bannerFailedToLoad' | 'interstitialFailedToLoad' | 'interstitialFailedToShow' | 'rewardedFailedToLoad' | 'rewardedFailedToShow', ...)

```typescript
addListener(eventName: 'bannerFailedToLoad' | 'interstitialFailedToLoad' | 'interstitialFailedToShow' | 'rewardedFailedToLoad' | 'rewardedFailedToShow', listenerFunc: (event: AdErrorEvent) => void) => Promise<PluginListenerHandle>
```

| Param              | Type                                                                                                                                              |
| ------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------- |
| **`eventName`**    | <code>'bannerFailedToLoad' \| 'interstitialFailedToLoad' \| 'interstitialFailedToShow' \| 'rewardedFailedToLoad' \| 'rewardedFailedToShow'</code> |
| **`listenerFunc`** | <code>(event: <a href="#aderrorevent">AdErrorEvent</a>) =&gt; void</code>                                                                         |

**Returns:** <code>Promise&lt;<a href="#pluginlistenerhandle">PluginListenerHandle</a>&gt;</code>

--------------------


### addListener('bannerLoaded', ...)

```typescript
addListener(eventName: 'bannerLoaded', listenerFunc: (event: BannerResult) => void) => Promise<PluginListenerHandle>
```

| Param              | Type                                                                      |
| ------------------ | ------------------------------------------------------------------------- |
| **`eventName`**    | <code>'bannerLoaded'</code>                                               |
| **`listenerFunc`** | <code>(event: <a href="#bannerresult">BannerResult</a>) =&gt; void</code> |

**Returns:** <code>Promise&lt;<a href="#pluginlistenerhandle">PluginListenerHandle</a>&gt;</code>

--------------------


### addListener('bannerImpression' | 'interstitialImpression' | 'rewardedImpression', ...)

```typescript
addListener(eventName: 'bannerImpression' | 'interstitialImpression' | 'rewardedImpression', listenerFunc: (event: AdImpressionEvent) => void) => Promise<PluginListenerHandle>
```

| Param              | Type                                                                                |
| ------------------ | ----------------------------------------------------------------------------------- |
| **`eventName`**    | <code>'bannerImpression' \| 'interstitialImpression' \| 'rewardedImpression'</code> |
| **`listenerFunc`** | <code>(event: <a href="#adimpressionevent">AdImpressionEvent</a>) =&gt; void</code> |

**Returns:** <code>Promise&lt;<a href="#pluginlistenerhandle">PluginListenerHandle</a>&gt;</code>

--------------------


### addListener(YandexAdsEventName, ...)

```typescript
addListener(eventName: YandexAdsEventName, listenerFunc: (event: AdEvent) => void) => Promise<PluginListenerHandle>
```

| Param              | Type                                                              |
| ------------------ | ----------------------------------------------------------------- |
| **`eventName`**    | <code><a href="#yandexadseventname">YandexAdsEventName</a></code> |
| **`listenerFunc`** | <code>(event: <a href="#adevent">AdEvent</a>) =&gt; void</code>   |

**Returns:** <code>Promise&lt;<a href="#pluginlistenerhandle">PluginListenerHandle</a>&gt;</code>

--------------------


### removeAllListeners()

```typescript
removeAllListeners() => Promise<void>
```

--------------------


### Interfaces


#### InitializeResult

| Prop           | Type                 | Description                                                                                   |
| -------------- | -------------------- | --------------------------------------------------------------------------------------------- |
| **`version`**  | <code>string</code>  |                                                                                               |
| **`timedOut`** | <code>boolean</code> | Answered by the limit (10 s from the SDK start), not by the SDK; ads can be requested anyway. |


#### InitializeOptions

| Prop                   | Type                 |
| ---------------------- | -------------------- |
| **`userConsent`**      | <code>boolean</code> |
| **`ageRestricted`**    | <code>boolean</code> |
| **`locationTracking`** | <code>boolean</code> |
| **`enableLogging`**    | <code>boolean</code> |


#### BooleanValue

| Prop        | Type                 |
| ----------- | -------------------- |
| **`value`** | <code>boolean</code> |


#### BannerResult

| Prop           | Type                |
| -------------- | ------------------- |
| **`adUnitId`** | <code>string</code> |
| **`width`**    | <code>number</code> |
| **`height`**   | <code>number</code> |


#### BannerOptions

| Prop           | Type                |
| -------------- | ------------------- |
| **`adUnitId`** | <code>string</code> |


#### AdLoadOptions

| Prop            | Type                | Description                           |
| --------------- | ------------------- | ------------------------------------- |
| **`adUnitId`**  | <code>string</code> |                                       |
| **`requestId`** | <code>string</code> | Returned in every event of this load. |


#### AdReadyResult

| Prop        | Type                 |
| ----------- | -------------------- |
| **`ready`** | <code>boolean</code> |


#### FullscreenAdResult

| Prop            | Type                 |
| --------------- | -------------------- |
| **`presented`** | <code>boolean</code> |


#### AdRequestOptions

| Prop            | Type                | Description                                                                             |
| --------------- | ------------------- | --------------------------------------------------------------------------------------- |
| **`requestId`** | <code>string</code> | Returned in every event of this show, so a late event is not taken for a newer request. |


#### RewardedAdResult

| Prop           | Type                 |
| -------------- | -------------------- |
| **`rewarded`** | <code>boolean</code> |


#### PluginListenerHandle

| Prop         | Type                                      |
| ------------ | ----------------------------------------- |
| **`remove`** | <code>() =&gt; Promise&lt;void&gt;</code> |


#### RewardEvent

| Prop         | Type                |
| ------------ | ------------------- |
| **`amount`** | <code>number</code> |
| **`type`**   | <code>string</code> |


#### AdErrorEvent

| Prop          | Type                |
| ------------- | ------------------- |
| **`code`**    | <code>number</code> |
| **`message`** | <code>string</code> |


#### AdImpressionEvent

| Prop                 | Type                        | Description                                                                        |
| -------------------- | --------------------------- | ---------------------------------------------------------------------------------- |
| **`impressionData`** | <code>string \| null</code> | The SDK's raw JSON string; absent or `null` when the SDK provides no revenue data. |


#### AdEvent

| Prop            | Type                | Description                                                                       |
| --------------- | ------------------- | --------------------------------------------------------------------------------- |
| **`adUnitId`**  | <code>string</code> |                                                                                   |
| **`requestId`** | <code>string</code> | Interstitial and rewarded events only; an empty string when the call passed none. |


### Type Aliases


#### YandexAdsEventName

<code>'bannerLoaded' | 'bannerClicked' | 'bannerImpression' | 'bannerFailedToLoad' | 'interstitialLoaded' | 'interstitialShown' | 'interstitialClicked' | 'interstitialImpression' | 'interstitialDismissed' | 'interstitialFailedToLoad' | 'interstitialFailedToShow' | 'rewardedLoaded' | 'rewardedShown' | 'rewardedClicked' | 'rewardedImpression' | 'rewardedDismissed' | 'rewardedFailedToLoad' | 'rewardedFailedToShow' | 'rewarded'</code>

</docgen-api>
