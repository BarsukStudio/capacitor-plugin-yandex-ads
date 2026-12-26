#!/usr/bin/env node
import assert from 'node:assert/strict';
import fs from 'node:fs';

const packageJson = JSON.parse(fs.readFileSync('package.json', 'utf8'));
const gitignore = fs.readFileSync('.gitignore', 'utf8');
const androidBuild = fs.readFileSync('android/build.gradle', 'utf8');
const podspec = fs.readFileSync('CapacitorPluginYandexAds.podspec', 'utf8');
const swiftPackage = fs.readFileSync('Package.swift', 'utf8');
const definitions = fs.readFileSync('src/definitions.ts', 'utf8');
const web = fs.readFileSync('src/web.ts', 'utf8');
const kotlin = fs.readFileSync('android/src/main/kotlin/com/barsukstudio/plugins/yandexads/YandexAdsPlugin.kt', 'utf8');
const swift = fs.readFileSync('ios/Sources/YandexAdsPlugin/YandexAdsPlugin.swift', 'utf8');
const readme = fs.readFileSync('README.md', 'utf8');

assert.equal(packageJson.name, 'capacitor-plugin-yandex-ads');
assert.doesNotMatch(
  gitignore,
  /^dist\/?$/m,
  'dist must stay tracked so immutable GitHub source archives remain installable',
);
for (const builtEntry of [
  'dist/esm/index.js',
  'dist/esm/index.d.ts',
  'dist/plugin.cjs.js',
  'dist/plugin.js',
]) {
  assert.equal(fs.existsSync(builtEntry), true, `${builtEntry} must be present in GitHub archives`);
}
assert.equal(
  packageJson.repository?.url,
  'https://github.com/BarsukStudio/capacitor-plugin-yandex-ads.git',
);
assert.equal(packageJson.scripts?.prepare, 'npm run build');
assert.ok(packageJson.files?.includes('dist/'));

assert.match(androidBuild, /com\.yandex\.android:mobileads:8\.8\.1/);
assert.match(podspec, /s\.dependency 'YandexMobileAds', '8\.7\.1'/);
assert.match(swiftPackage, /yandex-ads-sdk-ios\.git", exact: "8\.7\.1"/);

assert.match(definitions, /interface BannerResult \{\s*adUnitId: string;/);
assert.match(
  definitions,
  /eventName:[\s\S]{0,120}'bannerFailedToLoad'[\s\S]{0,240}listenerFunc: \(event: AdErrorEvent\)/,
);

// One method list for JavaScript, Android, iOS and the web stub.
const sorted = (matches) => [...matches].map((match) => match[1]).sort();
const methods = sorted(definitions.slice(definitions.indexOf('interface YandexAdsPlugin')).matchAll(/^  (\w+)\(/gm))
  .filter((name) => !/Listener/.test(name));
assert.deepEqual(sorted(kotlin.matchAll(/@PluginMethod\s+fun (\w+)\(/g)), methods);
assert.deepEqual(sorted(swift.matchAll(/CAPPluginMethod\(name: "(\w+)"/g)), methods);
assert.deepEqual(sorted(web.matchAll(/^  async (\w+)\(/gm)), methods);

// Both platforms ask for the narrow banner on a landscape phone; the wide one is drawn blank.
assert.match(kotlin, /isLandscape && stickySize\.getHeight\(context\) < 70\) \{\s*BannerAdSize\.sticky\(context, minOf\(bannerWidthDp, 360\)\)/);
assert.match(swift, /isLandscape && stickySize\.size\.height < 70\s*\? BannerAdSize\.sticky\(containerWidth: min\(width, 360\)\)/);

// Android 15 draws the app under the navigation bar: the banner is lifted when it is attached.
assert.match(kotlin, /\.addContentView\([\s\S]{0,300}?\)\s*keepBannerAboveSystemBars\(banner\)\s*banner\.loadAd/);
assert.match(kotlin, /private fun keepBannerAboveSystemBars\([\s\S]{0,900}?WindowInsetsCompat\.Type\.systemBars\(\)/);

// An SDK that never answers does not block ads until the app restarts.
assert.match(kotlin, /fun finishInitialization\([\s\S]{0,160}?initialized = true\s*call\.resolve/);
assert.match(swift, /func finishInitialization\([\s\S]{0,160}?initialized = true\s*call\.resolve/);
assert.match(kotlin, /postDelayed\(\{ finishInitialization\(timedOut = true\) \}, 10_000\)/);
assert.match(swift, /asyncAfter\(deadline: \.now\(\) \+ 10\) \{ \[weak self\] in\s*self\?\.finishInitialization\(timedOut: true\)/);

assert.match(readme, /BarsukStudio\/capacitor-plugin-yandex-ads\.git/);
assert.doesNotMatch(readme, /BarsukStudio\/cordova-plugin-yandex-ads/);
assert.match(readme, /userConsent: false/);

console.log('Yandex Ads package contract checks passed.');
