package com.duoplay.app.monetization

import android.app.Activity
import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * AdMob wrapper. TEST IDs only. Never put real ad unit IDs here.
 * Interstitial policy: none in the first 60 seconds of a session, and at most
 * one every 90 seconds. Rewarded ads only grant the reward inside
 * onUserEarnedReward.
 */
@Singleton
class AdsManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val sessionStartMs: Long = System.currentTimeMillis()
    private var lastInterstitialShownMs: Long = 0L
    private var interstitial: InterstitialAd? = null
    private var rewarded: RewardedAd? = null

    fun loadInterstitial() {
        InterstitialAd.load(
            context,
            INTERSTITIAL_AD_UNIT_ID,
            AdRequest.Builder().build(),
            object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: InterstitialAd) {
                    interstitial = ad
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    interstitial = null
                }
            },
        )
    }

    /**
     * Shows an interstitial only if the session is older than 60 seconds and
     * at least 90 seconds have passed since the last one. Returns true when an
     * ad was actually shown.
     */
    fun showInterstitial(activity: Activity): Boolean {
        val now = System.currentTimeMillis()
        if (now - sessionStartMs < FIRST_MINUTE_MS) return false
        if (now - lastInterstitialShownMs < MIN_INTERVAL_MS) return false
        val ad = interstitial ?: return false
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                interstitial = null
                loadInterstitial()
            }
        }
        lastInterstitialShownMs = now
        ad.show(activity)
        return true
    }

    fun loadRewarded() {
        RewardedAd.load(
            context,
            REWARDED_AD_UNIT_ID,
            AdRequest.Builder().build(),
            object : RewardedAdLoadCallback() {
                override fun onAdLoaded(ad: RewardedAd) {
                    rewarded = ad
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    rewarded = null
                }
            },
        )
    }

    /**
     * Shows a rewarded ad. [onReward] runs only inside onUserEarnedReward,
     * never on load, show, or dismiss.
     */
    fun showRewarded(activity: Activity, onReward: () -> Unit): Boolean {
        val ad = rewarded ?: return false
        ad.show(activity) {
            onReward()
        }
        rewarded = null
        loadRewarded()
        return true
    }

    @Composable
    fun BannerAd(modifier: Modifier = Modifier) {
        AndroidView(
            modifier = modifier.fillMaxWidth(),
            factory = { ctx ->
                AdView(ctx).apply {
                    setAdSize(AdSize.BANNER)
                    adUnitId = BANNER_AD_UNIT_ID
                    loadAd(AdRequest.Builder().build())
                }
            },
        )
    }

    companion object {
        const val BANNER_AD_UNIT_ID = "ca-app-pub-3940256099942544/6300978111"
        const val INTERSTITIAL_AD_UNIT_ID = "ca-app-pub-3940256099942544/1033173712"
        const val REWARDED_AD_UNIT_ID = "ca-app-pub-3940256099942544/5224354917"
        private const val FIRST_MINUTE_MS = 60_000L
        private const val MIN_INTERVAL_MS = 90_000L
    }
}
