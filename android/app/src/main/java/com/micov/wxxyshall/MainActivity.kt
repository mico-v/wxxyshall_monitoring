package com.micov.wxxyshall

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.micov.wxxyshall.ui.WxxyshallRoot
import com.micov.wxxyshall.ui.theme.WxxyshallTheme
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : FragmentActivity() {
    val warmDeepLink = MutableStateFlow<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val settings = (application as WxxyshallApp).container.appSettings
        setContent {
            val themeMode by settings.themeMode.collectAsStateWithLifecycle()
            WxxyshallTheme(themeMode) {
                WxxyshallRoot(this)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        warmDeepLink.value = intent.data
    }

    fun consumeWarmDeepLink() {
        warmDeepLink.value = null
    }
}
