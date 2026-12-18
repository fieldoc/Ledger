# Certificate research: the 28 January 2028 claim (risk-android6-6)

Researched 14 Dec 2026. Read-only on the project. Tags: [VERIFIED] means I read or measured it from the source named. [INFERENCE] means my own reasoning.

## Verdict

The claim is true, with two corrections. First, the date is slightly earlier than "28 January": the GTS cross-certificates expire at 00:00:42 UTC on 28 Jan 2028, which is the evening of 27 Jan on the Pacific coast. Second, 28 Jan 2028 is the latest date, not the only risk. Google has said it may stop sending the cross-certificate at any time before then, and Android 6 has no other way to validate Google's chains. Separately, Anthropic's host is behind Cloudflare, which can switch certificate authority, and some of Cloudflare's choices would not work on Android 6 at all.

## 1. Roots in the Android 6.0.1 system store [VERIFIED]

Source: I downloaded the `cacerts` directory from AOSP at tag android-6.0.1_r81 (https://android.googlesource.com/platform/libcore/+archive/refs/tags/android-6.0.1_r81/luni/src/main/files/cacerts.tar.gz, 159 files) and read each subject and expiry with openssl.

Present and relevant:
- GlobalSign Root CA (the original "R1"), expires 28 Jan 2028 12:00 UTC.
- GlobalSign Root R3 (to 18 Mar 2029), ECC R4 and R5 (to 2038). GlobalSign R2 is present but expired 15 Dec 2021.
- USERTrust RSA and ECC (to 18 Jan 2038), Comodo roots, DigiCert Global Root CA, G2, G3, G4 (2031 to 2038), Go Daddy and Starfield G2 (2037).
- DST Root CA X3 is present but expired 30 Sep 2021. Baltimore CyberTrust is present but expired 12 May 2025.

Absent: every GTS Root (R1 to R4), ISRG Root X1 (Let's Encrypt), Amazon roots, Sectigo's own R46 root.

When GTS roots entered Android: I checked the AOSP `platform/system/ca-certificates` `files/` directory by subject hash at several tags. GTS Root R1 and R4 are absent at android-7.1.1_r1 and android-9.0.0_r1, and present at android-10.0.0_r1 (also 11 and 12). So Android 10 is the first release with them. ISRG Root X1 is absent in 6.0.1 and present from 7.1.1. (Later monthly patches to Android 9 or older could differ; irrelevant for a tablet stuck on 6.0.1.)

## 2. Chains served today [VERIFIED, `openssl s_client`, 14 Dec 2026]

- api.anthropic.com: leaf, then Google Trust Services WE1 (to 20 Feb 2029), then GTS Root R4 signed by "GlobalSign Root CA". Fronted by Cloudflare (`server: cloudflare` header) but the certificate is Google-issued. Leaf expires 17 Feb 2027.
- tasks.googleapis.com and www.googleapis.com: leaf, WE2, GTS Root R4 signed by GlobalSign Root CA.
- oauth2.googleapis.com: leaf, WR2, GTS Root R1 signed by GlobalSign Root CA (RSA chain).
- The cross-certificates: GTS Root R4 cross-cert notAfter 28 Jan 2028 00:00:42 GMT (issued 15 Nov 2023); GTS Root R1 cross-cert notAfter 28 Jan 2028 00:00:42 GMT (issued 19 Jun 2020). GlobalSign Root CA itself: 28 Jan 2028 12:00:00 GMT (AOSP file b0f3e76e.0, and https://support.globalsign.com/ca-certificates/root-certificates/globalsign-root-certificates).

So today an Android 6 device builds: leaf, WE2/WE1/WR2, cross-signed GTS root, then GlobalSign Root CA from its own store. That works. After the cross-cert expires there is no other path, because no GTS root is in the store. [INFERENCE on path building: the path logic is standard X.509; I did not run it on the tablet.]

Google says the same thing in its own words: the cross-certificate "expires January 28th, 2028" and before then "we will stop providing this extra certificate" once it is no longer needed for broad compatibility. Source: Google Online Security Blog, 15 Mar 2021, https://security.googleblog.com/2021/03/google-https-and-device-compatibility.html (I read the page HTML directly).

## 3. What Google has said [VERIFIED]

Same blog post. For old devices it says: apply security updates, and if the maker no longer provides them, "contact your provider or consider replacing your device." It says nothing about a new cross-sign, and none is possible past 2028 because the signer, GlobalSign Root CA, itself expires 28 Jan 2028 [INFERENCE: a CA cannot validly sign past its own expiry in the normal way]. For developers it says: use Google's published list of roots, and update your list over time (https://pki.goog/roots.pem; the pki.goog FAQ says never hard-code intermediates or roots, and trust all CAs in that list).

Important consequence: Google may stop sending the cross-certificate before 28 Jan 2028, with no date promised. The blog says "sometime between now and when it looks like it is no longer needed". A March 2025 Google page (https://developers.google.com/public-key-infrastructure/updates/march2025-alternate-chains) says the GlobalSign chain "maximizes compatibility with legacy clients" and that devices older than 2018 may need a trust-store update. It gives no cut-off date. I found no announcement of a cut-off. The earliest possible failure date is therefore unknown, and 28 Jan 2028 is the latest.

## 4. Play services and ProviderInstaller

- ProviderInstaller updates the security Provider (the TLS library). Google's page describes it only as updating "a device's security provider" against exploits and never mentions certificates: https://developer.android.com/privacy-and-security/security-gms-provider [VERIFIED for what the page says]. That it does not change which roots the app trusts is [INFERENCE]: the page says nothing about roots, and on Android the root list is the platform file store that the provider reads. I did not test it. Do not rely on ProviderInstaller to fix this.
- The app today: grep of `app/src/main` finds no `ProviderInstaller`, no `network_security_config`, no `networkSecurityConfig` in the manifest, and no bundled certificates. The only trust code is `data/repository/GoogleApiTransportFactory.kt`, which builds an `SSLContext` from the default `TrustManagerFactory` (device store only). `ClaudeHttpClient.kt` and `WeatherRepository.kt` use plain `HttpURLConnection` (per the reviewer; I did not re-read them). `targetSdk` is 35, `minSdk` 23.
- Play services dropped Android 6 in July 2026. Google's developer setup page now says a test device must run "Android 7.0 (API level 24) or higher" (https://developers.google.com/android/guides/setup) [VERIFIED]. Android Authority (24 Jul 2026) reports Google quietly raised the Play services minimum from 6.0 to 7.0 over the preceding few weeks, and a support page that read 6.0 in June now reads 7.0 (https://www.androidauthority.com/google-android-6-marshmallow-support-ended-3691168/); BGR (29 Jul 2026) reports the Play Store also blocks Android 6 (https://bgr.com/2225995/why-some-android-phones-no-longer-have-google-play-support/) [VERIFIED as reported by the press, I did not read Google's own support page]. Neither article says what happens to the Play services build already installed. My expectation is that it keeps working but no longer updates [INFERENCE]. This matters more than the certificate: if Google sign-in or token fetch later breaks on a frozen Play services build, the tablet cannot be fixed by an app update. It is also a reason not to count on Play services for security fixes on this tablet.
- Play services and the Google API client: sign-in tokens come through Play services (its own trust handling, unaffected by the app's store). The app's calls to tasks.googleapis.com and www.googleapis.com use the app's own transport and the system store, so they are exposed. oauth2.googleapis.com is hit by Play services for token refresh [INFERENCE: I did not trace which process makes that call].

## 5. api.openweathermap.org [VERIFIED]

Chain today: leaf (*.openweathermap.org, expires 25 Mar 2027), Sectigo Public Server Authentication CA OV R36 (to 21 Mar 2036), Sectigo Root R46 signed by USERTrust RSA (to 2038), then the self-signed USERTrust RSA root, which Android 6.0.1 has (to 18 Jan 2038). So the reviewer was right: unaffected by 2028. TLS 1.2 with ECDHE-RSA-AES256-GCM-SHA384 works with Android 6 ciphers. Small risk: if Sectigo stops shipping the USERTrust cross-sign, Android 6 would not trust R46 directly; no sign of that.

## 6. Things that could bite before January 2028

- Google stopping the cross-certificate early (section 3). Date unknown.
- Cloudflare changing the certificate authority for api.anthropic.com. Cloudflare's Universal SSL uses Let's Encrypt, Google Trust Services and SSL.com, and its docs say Let's Encrypt chains do not work on Android 7.0 and earlier (https://developers.cloudflare.com/ssl/reference/certificate-authorities/). Android 6.0.1 has no ISRG Root X1, and the old DST Root X3 cross-sign expired 30 Sep 2021, so a switch to Let's Encrypt or SSL.com would break Claude calls on the tablet at once, with no warning. Today Anthropic serves GTS [VERIFIED]; whether it can change is [INFERENCE] but the Cloudflare doc says Cloudflare controls CA choice for Universal certificates.
- TLS: both Google and Anthropic negotiate TLS 1.2 with ECDHE-ECDSA-AES128/256-GCM when the client offers only Android 6 style suites (tested with openssl, [VERIFIED]); they offer TLS 1.3 too. No sign of 1.2 being dropped. Android 6 enables TLS 1.2 by default on client sockets from API 20 [INFERENCE from platform knowledge, not re-verified here].
- Play services minimum now 7.0 (section 4).
- Leaf certificate renewals are not a problem by themselves: the leaves are short-lived but the intermediates (to 2029) and cross-certs are what the tablet depends on.

## Options for this owner

Only devices older than Android 10 are exposed, so the friend's copy matters only if it runs on such a device.

(a) Bundle roots in the app. Network security config is not available below API 24 (https://developer.android.com/privacy-and-security/security-config, which describes it as starting at Android 7.0 [the page shows defaults by targetSdk; the API 24 start is stated in the Android 7 docs; INFERENCE for the tablet because I did not test that API 23 ignores the file]). So on the tablet it would be ignored; do not rely on it. What works on API 23: build one `SSLContext` from a `KeyStore` that holds the default system roots plus bundled GTS Root R1 to R4 (and ISRG Root X1 and X2 as insurance), and use it in both places: `GoogleApiTransportFactory` (already has the right shape, so about 15 lines) and `ClaudeHttpClient` and `WeatherRepository` via `HttpsURLConnection.setSSLSocketFactory`. Cost: roughly an afternoon including a unit test, four to six PEM files in `res/raw`, and a reminder to re-fetch `https://pki.goog/roots.pem` now and then. It fixes the Google API client calls and Claude calls. It does not fix Play services' own token fetch, which uses its own trust handling. It can also be shipped before any date passes, and works on the friend's copy. Note the GTS roots expire 2036, so there is no short-term rot.

(b) Install the roots as user certificates on the tablet. On Android 6 (API 23) the platform trusts user-added CAs for every app, and the Android docs state that only from Android 7.0 does an app need to opt in to this [the security-config page says apps targeting API 23 or lower trust the user store by default; that targetSdk 35 does not change this on an API 23 device is [INFERENCE] from the fact that the restriction is implemented by the Android 7+ platform]. No app change at all. Cost: copy GTS Root R1 and R4 (and R2, R3) as .crt files to the tablet, then Settings, Security, Install from storage. Android 6 requires a screen lock (PIN, pattern or password) before it will install a user CA, and shows a permanent "network may be monitored" notice while one is installed. A wall tablet that sleeps without a lock needs a PIN set first. That is a real catch for a kiosk, but it is a one-off. It also works for Play services calls only if Play services honours the user store [INFERENCE: unknown]. The friend's device would need the same steps. It fixes everything the app does itself, today, and survives any change of Google's chain.

(c) Do nothing until nearer the date. Risk: Google can drop the cross-certificate sooner, Cloudflare can change the CA, and the failure would be sudden on a wall that nobody is watching, which is the exact case this app is meant to avoid. Cost today is zero, and the cost on the day is a bad evening.

## Recommendation

Do (a) in a small commit well before the end of 2027, ideally now, because it is the only option that keeps working for the friend's copy and needs no tablet settings, and it is a short change in two files. Use option (b) as the quick stopgap if the cross-certificate stops being sent early and the new build is not on the tablet yet. Whichever is done, test it on the tablet with its date set past 28 Jan 2028 (the check the verdict file suggested), because that is the only way to prove the path works on that device. Also add Let's Encrypt's ISRG Root X1 and X2 to the bundled set as insurance against Cloudflare switching CA.

## Not found or not settled

- I could not read the tablet's actual `/system/etc/security/cacerts` (no adb allowed); I used AOSP's 6.0.1 list, which the tablet should match for GlobalSign Root CA, but Lenovo could have changed it.
- I could not read Google's own support page on the Play services minimum, only press reports and the developer setup page.
- No Google statement on an earlier end for the cross-sign. No Anthropic or Cloudflare commitment on which CA api.anthropic.com will use.
- ProviderInstaller and root certificates: Google's page is silent; my "library only" answer is inference.
