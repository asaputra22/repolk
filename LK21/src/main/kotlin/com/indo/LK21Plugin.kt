package com.indo

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class LK21Plugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(LK21())

        // Mendaftarkan extractor yang dipindahkan dari Source B (LayarKacaProvider)
        registerExtractorAPI(Lk21TurboExtractor())
        registerExtractorAPI(PlayCdnP2PExtractor())
        registerExtractorAPI(HowNetworkExtractor())
        registerExtractorAPI(CastExtractor())
        registerExtractorAPI(AbyssExtractor())
        registerExtractorAPI(AbyassExtractor())
    }
}