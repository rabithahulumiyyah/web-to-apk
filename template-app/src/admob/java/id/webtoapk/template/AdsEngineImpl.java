package id.webtoapk.template;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import com.google.android.gms.ads.AdError;
import com.google.android.gms.ads.AdListener;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.AdSize;
import com.google.android.gms.ads.AdView;
import com.google.android.gms.ads.FullScreenContentCallback;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.RequestConfiguration;
import com.google.android.gms.ads.interstitial.InterstitialAd;
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback;
import com.google.android.gms.ads.rewarded.RewardedAd;
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback;
import com.google.android.ump.ConsentDebugSettings;
import com.google.android.ump.ConsentInformation;
import com.google.android.ump.ConsentRequestParameters;
import com.google.android.ump.UserMessagingPlatform;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.json.JSONObject;

/**
 * Implementasi AdMob nyata. Hanya dikompilasi bila kelompok admob dipilih,
 * bersama dependensi play-services-ads + user-messaging-platform (UMP).
 * ID iklan hanya dari konfigurasi pengguna (BuildConfig) atau argumen
 * adUnitId yang formatnya valid; tidak ada ID contoh/test yang ditanam.
 */
final class AdsEngineImpl implements AdsEngine {
    private static final Pattern UNIT_ID =
            Pattern.compile("^ca-app-pub-\\d{16}/\\d{10}$");

    private final ProBridge bridge;
    private final Activity act;
    private ConsentInformation consentInformation;
    private boolean initialized;
    private boolean initializing;

    private AdView bannerView;
    private boolean bannerLoaded;
    private InterstitialAd interstitialAd;
    private RewardedAd rewardedAd;

    AdsEngineImpl(ProBridge bridge) {
        this.bridge = bridge;
        this.act = bridge.act;
    }

    @Override public void destroy() {
        if (bannerView != null) {
            try { bannerView.destroy(); } catch (Exception ignored) {}
            bannerView = null;
        }
        interstitialAd = null;
        rewardedAd = null;
    }

    @Override public boolean handle(String method, BridgeUtil.Args a,
                                    ProBridge.Cb cb) {
        switch (method) {
            case "adsInitialize": initialize(a, cb); return true;
            case "adsCanRequestAds":
                cb.ok(consent().canRequestAds());
                return true;
            case "adsGetConsentStatus":
                cb.ok(consentJson());
                return true;
            case "adsIsPrivacyOptionsRequired":
                cb.ok(isPrivacyOptionsRequired());
                return true;
            case "adsShowPrivacyOptionsForm":
                if (!isPrivacyOptionsRequired()) {
                    cb.ok(BridgeUtil.json("shown", false,
                            "reason", "privacy_options_not_required"));
                    return true;
                }
                UserMessagingPlatform.showPrivacyOptionsForm(act, formError -> {
                    if (formError != null) {
                        cb.err("consent_form_failed", formError.getMessage());
                    } else {
                        cb.ok(BridgeUtil.json("shown", true,
                                "consentStatus", consentStatusName(),
                                "canRequestAds", consent().canRequestAds()));
                    }
                });
                return true;
            case "adsResetConsent":
                consent().reset();
                cb.ok(true);
                return true;
            case "adsLoadBanner":
            case "loadBannerAd":
                if (!BuildConfig.ADMOB_BANNER_ENABLED) {
                    cb.err("ads_format_disabled", "Format banner dinonaktifkan.");
                    return true;
                }
                loadBanner(a, cb);
                return true;
            case "adsShowBanner":
            case "showBannerAd":
                if (!BuildConfig.ADMOB_BANNER_ENABLED) {
                    cb.err("ads_format_disabled", "Format banner dinonaktifkan.");
                    return true;
                }
                if (bannerView == null) {
                    loadBanner(a, new ProBridge.Cb() {
                        @Override public void ok(Object value) {
                            showBanner(cb);
                        }
                        @Override public void err(String code, String message) {
                            cb.err(code, message);
                        }
                    });
                } else {
                    showBanner(cb);
                }
                return true;
            case "adsHideBanner":
            case "hideBannerAd":
                if (bannerView != null) bannerView.setVisibility(View.GONE);
                cb.ok(true);
                return true;
            case "isBannerAdLoaded":
                cb.ok(bannerLoaded && bannerView != null);
                return true;
            case "adsLoadInterstitial":
            case "loadInterstitialAd":
                if (!BuildConfig.ADMOB_INTERSTITIAL_ENABLED) {
                    cb.err("ads_format_disabled",
                            "Format interstitial dinonaktifkan.");
                    return true;
                }
                loadInterstitial(a, cb);
                return true;
            case "adsShowInterstitial":
            case "showInterstitialAd":
                if (!BuildConfig.ADMOB_INTERSTITIAL_ENABLED) {
                    cb.err("ads_format_disabled",
                            "Format interstitial dinonaktifkan.");
                    return true;
                }
                showInterstitial(a, cb);
                return true;
            case "isInterstitialAdLoaded":
                cb.ok(interstitialAd != null);
                return true;
            case "adsLoadRewarded":
            case "loadRewardedAd":
                if (!BuildConfig.ADMOB_REWARDED_ENABLED) {
                    cb.err("ads_format_disabled", "Format rewarded dinonaktifkan.");
                    return true;
                }
                loadRewarded(a, cb);
                return true;
            case "adsShowRewarded":
            case "showRewardedAd":
                if (!BuildConfig.ADMOB_REWARDED_ENABLED) {
                    cb.err("ads_format_disabled", "Format rewarded dinonaktifkan.");
                    return true;
                }
                showRewarded(a, cb);
                return true;
            case "isRewardedAdLoaded":
                cb.ok(rewardedAd != null);
                return true;
            default:
                return false;
        }
    }

    private ConsentInformation consent() {
        if (consentInformation == null) {
            consentInformation = UserMessagingPlatform.getConsentInformation(act);
        }
        return consentInformation;
    }

    private boolean isPrivacyOptionsRequired() {
        return consent().getPrivacyOptionsRequirementStatus()
                == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED;
    }

    private String consentStatusName() {
        switch (consent().getConsentStatus()) {
            case ConsentInformation.ConsentStatus.NOT_REQUIRED:
                return "not_required";
            case ConsentInformation.ConsentStatus.REQUIRED:
                return "required";
            case ConsentInformation.ConsentStatus.OBTAINED:
                return "obtained";
            default:
                return "unknown";
        }
    }

    private JSONObject consentJson() {
        return BridgeUtil.json(
                "status", consentStatusName(),
                "statusCode", consent().getConsentStatus(),
                "canRequestAds", consent().canRequestAds(),
                "privacyOptionsRequired", isPrivacyOptionsRequired(),
                "initialized", initialized);
    }

    /**
     * Alur UMP Google: minta info consent, tampilkan form bila wajib, lalu
     * inisialisasi MobileAds hanya bila canRequestAds. Selesai (resolve)
     * dengan status akhir, termasuk bila pengguna menolak consent.
     */
    private void initialize(BridgeUtil.Args a, ProBridge.Cb cb) {
        if (initialized) {
            cb.ok(consentJson());
            return;
        }
        if (initializing) {
            bridge.main.postDelayed(() -> initialize(a, cb), 400);
            return;
        }
        initializing = true;
        ConsentRequestParameters.Builder paramsBuilder =
                new ConsentRequestParameters.Builder()
                        .setTagForUnderAgeOfConsent(BuildConfig.ADMOB_TFUA
                                || a.b("tagForUnderAgeOfConsent", false));
        if (BuildConfig.ADMOB_UMP_TEST) {
            ConsentDebugSettings.Builder debug =
                    new ConsentDebugSettings.Builder(act)
                            .setDebugGeography(
                                    ConsentDebugSettings.DebugGeography
                                            .DEBUG_GEOGRAPHY_EEA);
            for (String deviceId : testDeviceIds()) {
                debug.addTestDeviceHashedId(deviceId);
            }
            paramsBuilder.setConsentDebugSettings(debug.build());
        }
        ConsentRequestParameters params = paramsBuilder.build();
        consent().requestConsentInfoUpdate(act, params,
                () -> UserMessagingPlatform.loadAndShowConsentFormIfRequired(act,
                        formError -> finishInitialize(cb, formError == null
                                ? null : formError.getMessage())),
                formError -> finishInitialize(cb, formError.getMessage()));
    }

    private void finishInitialize(ProBridge.Cb cb, String consentError) {
        if (!consent().canRequestAds()) {
            initializing = false;
            JSONObject o = consentJson();
            BridgeUtil.put(o, "initialized", false);
            if (consentError != null) BridgeUtil.put(o, "consentError", consentError);
            cb.ok(o);
            return;
        }
        applyRequestConfiguration();
        MobileAds.initialize(act, status -> {
            initialized = true;
            initializing = false;
            JSONObject o = consentJson();
            BridgeUtil.put(o, "initialized", true);
            if (consentError != null) BridgeUtil.put(o, "consentError", consentError);
            bridge.emit("ads", BridgeUtil.json("state", "initialized",
                    "canRequestAds", true));
            cb.ok(o);
        });
    }

    private List<String> testDeviceIds() {
        List<String> ids = new ArrayList<>();
        for (String id : BuildConfig.ADMOB_TEST_DEVICE_IDS.split(",")) {
            String v = id.trim();
            if (!v.isEmpty()) ids.add(v);
        }
        return ids;
    }

    /** TFCD/TFUA, rating konten maksimum, dan perangkat uji dari konfigurasi. */
    private void applyRequestConfiguration() {
        RequestConfiguration.Builder builder = new RequestConfiguration.Builder()
                .setTagForChildDirectedTreatment(BuildConfig.ADMOB_TFCD
                        ? RequestConfiguration.TAG_FOR_CHILD_DIRECTED_TREATMENT_TRUE
                        : RequestConfiguration.TAG_FOR_CHILD_DIRECTED_TREATMENT_FALSE)
                .setTagForUnderAgeOfConsent(BuildConfig.ADMOB_TFUA
                        ? RequestConfiguration.TAG_FOR_UNDER_AGE_OF_CONSENT_TRUE
                        : RequestConfiguration.TAG_FOR_UNDER_AGE_OF_CONSENT_FALSE);
        switch (BuildConfig.ADMOB_MAX_CONTENT_RATING) {
            case "G":
                builder.setMaxAdContentRating(
                        RequestConfiguration.MAX_AD_CONTENT_RATING_G);
                break;
            case "PG":
                builder.setMaxAdContentRating(
                        RequestConfiguration.MAX_AD_CONTENT_RATING_PG);
                break;
            case "T":
                builder.setMaxAdContentRating(
                        RequestConfiguration.MAX_AD_CONTENT_RATING_T);
                break;
            case "MA":
                builder.setMaxAdContentRating(
                        RequestConfiguration.MAX_AD_CONTENT_RATING_MA);
                break;
            default:
                break;
        }
        List<String> ids = testDeviceIds();
        if (!ids.isEmpty()) builder.setTestDeviceIds(ids);
        MobileAds.setRequestConfiguration(builder.build());
    }

    /** Pastikan SDK siap sebelum memuat iklan; reject bila consent menolak. */
    private void ensureInitialized(ProBridge.Cb cb, Runnable ready) {
        if (initialized) {
            ready.run();
            return;
        }
        initialize(new BridgeUtil.Args(new org.json.JSONArray()), new ProBridge.Cb() {
            @Override public void ok(Object value) {
                if (initialized) {
                    ready.run();
                } else {
                    cb.err("consent_not_granted",
                            "Iklan belum bisa dimuat: persetujuan (consent) belum diberikan.");
                }
            }
            @Override public void err(String code, String message) {
                cb.err(code, message);
            }
        });
    }

    private String unitId(BridgeUtil.Args a, String configured, String label,
                          ProBridge.Cb cb) {
        String override = a.s("adUnitId", a.s("unitId", null));
        String id = override != null ? override : configured;
        if (id == null || id.isEmpty()) {
            cb.err("admob_id_missing",
                    "ID unit iklan " + label + " belum diisi di konfigurasi AdMob.");
            return null;
        }
        if (!UNIT_ID.matcher(id).matches()) {
            cb.err("admob_id_invalid",
                    "Format ID unit iklan " + label + " tidak valid.");
            return null;
        }
        return id;
    }

    private void emitAds(String format, String state, JSONObject extra) {
        JSONObject o = BridgeUtil.json("format", format, "state", state);
        if (extra != null) {
            org.json.JSONArray names = extra.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String key = names.optString(i);
                    BridgeUtil.put(o, key, extra.opt(key));
                }
            }
        }
        bridge.emit("ads", o);
    }

    private void loadBanner(BridgeUtil.Args a, ProBridge.Cb cb) {
        String unitId = unitId(a, BuildConfig.ADMOB_BANNER_ID, "banner", cb);
        if (unitId == null) return;
        ensureInitialized(cb, () -> {
            if (bannerView != null) {
                bridge.root.removeView(bannerView);
                bannerView.destroy();
                bannerView = null;
                bannerLoaded = false;
            }
            bannerView = new AdView(act);
            bannerView.setAdUnitId(unitId);
            String size = a.s("size", "adaptive");
            if ("banner".equals(size)) {
                bannerView.setAdSize(AdSize.BANNER);
            } else if ("large_banner".equals(size)) {
                bannerView.setAdSize(AdSize.LARGE_BANNER);
            } else if ("medium_rectangle".equals(size)) {
                bannerView.setAdSize(AdSize.MEDIUM_RECTANGLE);
            } else {
                int widthDp = (int) (act.getResources().getDisplayMetrics().widthPixels
                        / act.getResources().getDisplayMetrics().density);
                bannerView.setAdSize(AdSize
                        .getCurrentOrientationAnchoredAdaptiveBannerAdSize(act, widthDp));
            }
            boolean top = "top".equalsIgnoreCase(a.s("position", "bottom"));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    (top ? Gravity.TOP : Gravity.BOTTOM) | Gravity.CENTER_HORIZONTAL);
            bannerView.setVisibility(a.b("show", true) ? View.VISIBLE : View.GONE);
            bridge.root.addView(bannerView, lp);
            bannerView.setAdListener(new AdListener() {
                @Override public void onAdLoaded() {
                    bannerLoaded = true;
                    emitAds("banner", "loaded", null);
                    cb.ok(BridgeUtil.json("loaded", true, "format", "banner"));
                }
                @Override public void onAdFailedToLoad(LoadAdError error) {
                    bannerLoaded = false;
                    emitAds("banner", "failed", BridgeUtil.json(
                            "code", error.getCode(), "message", error.getMessage()));
                    cb.err("ad_load_failed", error.getMessage());
                }
                @Override public void onAdClicked() {
                    emitAds("banner", "clicked", null);
                }
                @Override public void onAdOpened() {
                    emitAds("banner", "opened", null);
                }
                @Override public void onAdClosed() {
                    emitAds("banner", "closed", null);
                }
                @Override public void onAdImpression() {
                    emitAds("banner", "impression", null);
                }
            });
            bannerView.loadAd(new AdRequest.Builder().build());
        });
    }

    private void showBanner(ProBridge.Cb cb) {
        if (bannerView == null) {
            cb.err("ad_not_loaded", "Banner belum dimuat.");
            return;
        }
        bannerView.setVisibility(View.VISIBLE);
        cb.ok(BridgeUtil.json("shown", true, "loaded", bannerLoaded));
    }

    private void loadInterstitial(BridgeUtil.Args a, ProBridge.Cb cb) {
        String unitId = unitId(a, BuildConfig.ADMOB_INTERSTITIAL_ID,
                "interstitial", cb);
        if (unitId == null) return;
        ensureInitialized(cb, () -> InterstitialAd.load(act, unitId,
                new AdRequest.Builder().build(),
                new InterstitialAdLoadCallback() {
                    @Override public void onAdLoaded(InterstitialAd ad) {
                        interstitialAd = ad;
                        emitAds("interstitial", "loaded", null);
                        cb.ok(BridgeUtil.json("loaded", true,
                                "format", "interstitial"));
                    }
                    @Override public void onAdFailedToLoad(LoadAdError error) {
                        interstitialAd = null;
                        emitAds("interstitial", "failed", BridgeUtil.json(
                                "code", error.getCode(),
                                "message", error.getMessage()));
                        cb.err("ad_load_failed", error.getMessage());
                    }
                }));
    }

    private void showInterstitial(BridgeUtil.Args a, ProBridge.Cb cb) {
        if (interstitialAd == null) {
            if (!a.b("loadIfNeeded", true)) {
                cb.err("ad_not_loaded",
                        "Interstitial belum dimuat. Panggil adsLoadInterstitial dulu.");
                return;
            }
            loadInterstitial(a, new ProBridge.Cb() {
                @Override public void ok(Object value) {
                    showInterstitialNow(cb);
                }
                @Override public void err(String code, String message) {
                    cb.err(code, message);
                }
            });
            return;
        }
        showInterstitialNow(cb);
    }

    private void showInterstitialNow(ProBridge.Cb cb) {
        InterstitialAd ad = interstitialAd;
        if (ad == null) {
            cb.err("ad_not_loaded", "Interstitial belum dimuat.");
            return;
        }
        ad.setFullScreenContentCallback(new FullScreenContentCallback() {
            @Override public void onAdShowedFullScreenContent() {
                interstitialAd = null;
                emitAds("interstitial", "shown", null);
            }
            @Override public void onAdDismissedFullScreenContent() {
                emitAds("interstitial", "dismissed", null);
                cb.ok(BridgeUtil.json("shown", true, "dismissed", true));
            }
            @Override public void onAdFailedToShowFullScreenContent(AdError error) {
                interstitialAd = null;
                emitAds("interstitial", "show_failed", BridgeUtil.json(
                        "code", error.getCode(), "message", error.getMessage()));
                cb.err("ad_show_failed", error.getMessage());
            }
            @Override public void onAdClicked() {
                emitAds("interstitial", "clicked", null);
            }
            @Override public void onAdImpression() {
                emitAds("interstitial", "impression", null);
            }
        });
        ad.show(act);
    }

    private void loadRewarded(BridgeUtil.Args a, ProBridge.Cb cb) {
        String unitId = unitId(a, BuildConfig.ADMOB_REWARDED_ID, "rewarded", cb);
        if (unitId == null) return;
        ensureInitialized(cb, () -> RewardedAd.load(act, unitId,
                new AdRequest.Builder().build(),
                new RewardedAdLoadCallback() {
                    @Override public void onAdLoaded(RewardedAd ad) {
                        rewardedAd = ad;
                        emitAds("rewarded", "loaded", null);
                        cb.ok(BridgeUtil.json("loaded", true, "format", "rewarded"));
                    }
                    @Override public void onAdFailedToLoad(LoadAdError error) {
                        rewardedAd = null;
                        emitAds("rewarded", "failed", BridgeUtil.json(
                                "code", error.getCode(),
                                "message", error.getMessage()));
                        cb.err("ad_load_failed", error.getMessage());
                    }
                }));
    }

    private void showRewarded(BridgeUtil.Args a, ProBridge.Cb cb) {
        if (rewardedAd == null) {
            if (!a.b("loadIfNeeded", true)) {
                cb.err("ad_not_loaded",
                        "Rewarded belum dimuat. Panggil adsLoadRewarded dulu.");
                return;
            }
            loadRewarded(a, new ProBridge.Cb() {
                @Override public void ok(Object value) {
                    showRewardedNow(cb);
                }
                @Override public void err(String code, String message) {
                    cb.err(code, message);
                }
            });
            return;
        }
        showRewardedNow(cb);
    }

    private void showRewardedNow(ProBridge.Cb cb) {
        RewardedAd ad = rewardedAd;
        if (ad == null) {
            cb.err("ad_not_loaded", "Rewarded belum dimuat.");
            return;
        }
        final JSONObject[] reward = {null};
        ad.setFullScreenContentCallback(new FullScreenContentCallback() {
            @Override public void onAdShowedFullScreenContent() {
                rewardedAd = null;
                emitAds("rewarded", "shown", null);
            }
            @Override public void onAdDismissedFullScreenContent() {
                emitAds("rewarded", "dismissed", BridgeUtil.json(
                        "reward", reward[0]));
                JSONObject o = BridgeUtil.json("shown", true, "dismissed", true,
                        "rewarded", reward[0] != null);
                BridgeUtil.put(o, "reward", reward[0]);
                cb.ok(o);
            }
            @Override public void onAdFailedToShowFullScreenContent(AdError error) {
                rewardedAd = null;
                emitAds("rewarded", "show_failed", BridgeUtil.json(
                        "code", error.getCode(), "message", error.getMessage()));
                cb.err("ad_show_failed", error.getMessage());
            }
            @Override public void onAdClicked() {
                emitAds("rewarded", "clicked", null);
            }
            @Override public void onAdImpression() {
                emitAds("rewarded", "impression", null);
            }
        });
        ad.show(act, rewardItem -> {
            reward[0] = BridgeUtil.json(
                    "type", rewardItem.getType(),
                    "amount", rewardItem.getAmount());
            emitAds("rewarded", "reward_earned", BridgeUtil.json(
                    "reward", reward[0]));
        });
    }
}
