package com.miahina.ongekimai

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.util.Base64
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.ActionBarDrawerToggle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.view.GravityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.viewpager2.widget.ViewPager2
import com.google.gson.Gson
import com.miahina.ongekimai.databinding.ActivityMainBinding
import com.miahina.ongekimai.databinding.DialogDaydreamCalcBinding
import com.yalantis.ucrop.UCrop
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : AppCompatActivity() {
    companion object {
        private const val TAG = "OngekiApp_Main"
        private const val KEY_CURRENT_SITE_ID = "current_site_id"
        private const val KEY_CURRENT_URL = "current_url"
        private const val KEY_IS_INTIMACY_VISIBLE = "is_intimacy_visible"
        private const val KEY_AUTH_CLEARED = "auth_cleared"
        private const val MAX_POPUP_WEBVIEWS = 5
        private const val FALLBACK_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }

    private lateinit var binding: ActivityMainBinding
    private lateinit var credentialManager: CredentialManager
    private lateinit var intimacyAdapter: IntimacyAdapter
    private lateinit var webView: WebView

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var updateManager: UpdateManager? = null

    private var daydreamDialog: AlertDialog? = null
    private var daydreamDialogBinding: DialogDaydreamCalcBinding? = null
    private var imagePreviewDialog: AlertDialog? = null
    private val previewImageBitmaps = mutableListOf<Bitmap>()
    private var imagePagerAdapter: ImagePagerAdapter? = null
    private val popupWebViews = mutableListOf<WebView>()

    private var currentSite: NetSite = NetSite.ONGEKI
    private var lastDefaultWebViewMode = -1
    private var isAuthCleared = false
    private var isAuthPromptShowing = false
    private var pendingRestoreUrl: String? = null
    private var pendingRestoreIntimacy = false

    private val requestNotificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        if (isGranted) {
            showToast("通知が許可されました。")
            NotificationHelper.scheduleDailyReminder(this)
        }
    }

    private val cropImageLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        val tempFile = File(cacheDir, "temp.png")
        val cropFile = File(cacheDir, "crop.png")
        when (result.resultCode) {
            RESULT_OK -> {
                val uri = data?.let { UCrop.getOutput(it) }
                if (uri == null) {
                    tempFile.delete()
                    cropFile.delete()
                    showToast("切り抜き結果の取得に失敗しました")
                    return@registerForActivityResult
                }
                val prefix = currentSite.filePrefix
                ioScope.launch {
                    val saved = try {
                        val bitmap = contentResolver.openInputStream(uri)?.use { stream ->
                            BitmapFactory.decodeStream(stream)
                        }
                        if (bitmap != null) {
                            saveBitmapToStorage(bitmap, prefix)
                        } else {
                            false
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to save cropped screenshot", e)
                        false
                    } finally {
                        tempFile.delete()
                        cropFile.delete()
                    }
                    withContext(Dispatchers.Main) {
                        if (!isFinishing && !isDestroyed) {
                            showToast(if (saved) "保存しました" else "画像の保存に失敗しました")
                        }
                    }
                }
            }
            UCrop.RESULT_ERROR -> {
                val error = data?.let { UCrop.getError(it) }
                Log.e(TAG, "uCrop error", error)
                tempFile.delete()
                cropFile.delete()
                showToast("画像の切り抜きに失敗しました")
            }
            else -> {
                tempFile.delete()
                cropFile.delete()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        credentialManager = CredentialManager(this)
        credentialManager.clearLegacyPlaintextPreferences()
        applySavedColorMode()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        webView = binding.webView
        updateManager = UpdateManager(this)

        if (savedInstanceState != null) {
            currentSite = NetSite.fromModeId(savedInstanceState.getInt(KEY_CURRENT_SITE_ID, 0))
            pendingRestoreUrl = savedInstanceState.getString(KEY_CURRENT_URL)
            pendingRestoreIntimacy = savedInstanceState.getBoolean(KEY_IS_INTIMACY_VISIBLE, false)
            isAuthCleared = savedInstanceState.getBoolean(KEY_AUTH_CLEARED, false)
        }

        // Edge-to-Edge WindowInsets適用
        ViewCompat.setOnApplyWindowInsetsListener(binding.drawerLayout) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            binding.appBarLayout.updatePadding(top = bars.top)
            binding.contentFrame.updatePadding(
                left = bars.left,
                right = bars.right,
                bottom = bars.bottom
            )
            binding.navigationView.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }

        // Toolbarの設定
        setSupportActionBar(binding.toolbar)
        supportActionBar?.title = siteTitle(currentSite)

        // Drawerの設定 (ハンバーガーメニュー)
        val toggle = ActionBarDrawerToggle(
            this, binding.drawerLayout, binding.toolbar,
            0, 0
        )
        binding.drawerLayout.addDrawerListener(toggle)
        toggle.syncState()

        // Navigation Drawerのクリックイベント
        binding.navigationView.setNavigationItemSelectedListener { item ->
            Log.d(TAG, "Navigation item clicked: ${item.title}")
            when (item.itemId) {
                R.id.nav_ongeki -> switchToSite(NetSite.ONGEKI)
                R.id.nav_maimai -> switchToSite(NetSite.MAIMAI)
                R.id.nav_chunithm -> switchToSite(NetSite.CHUNITHM)
                R.id.nav_intimacy -> {
                    Log.d(TAG, "Navigating to Intimacy Page")
                    switchPage(isHome = false)
                }
            }
            binding.drawerLayout.closeDrawer(GravityCompat.START)
            true
        }

        // 戻るボタンの制御
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.drawerLayout.isDrawerOpen(GravityCompat.START)) {
                    binding.drawerLayout.closeDrawer(GravityCompat.START)
                } else if (binding.pageIntimacy.isVisible) {
                    switchPage(isHome = true, title = siteTitle(currentSite))
                    binding.navigationView.setCheckedItem(siteNavId(currentSite))
                } else if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })

        // 初期画面表示
        if (pendingRestoreIntimacy) {
            switchPage(isHome = false)
            binding.navigationView.setCheckedItem(R.id.nav_intimacy)
        } else {
            switchPage(isHome = true, title = siteTitle(currentSite))
            binding.navigationView.setCheckedItem(siteNavId(currentSite))
        }

        // 通知・認証の初期化
        NotificationHelper.createNotificationChannel(this)
        checkAndRequestNotificationPermission()

        // WebView初期化
        initWebView(webView)
        binding.swipeRefreshLayout.setOnChildScrollUpCallback { _, _ -> webView.scrollY > 0 }

        if (credentialManager.isBiometricEnabled() && !isAuthCleared) {
            binding.root.visibility = View.INVISIBLE
            showBiometricPrompt()
        } else {
            isAuthCleared = true
            binding.root.visibility = View.VISIBLE
            loadInitialOrRestoredWebView()
        }

        // アップデートチェック
        updateManager?.checkForUpdates()

        // ボタンパネル設定
        val adapter = ButtonPagerAdapter(
            onTallyClick = { executeTally() },
            onGetJewelsClick = { executeGetJewels() },
            onAnalyzerClick = { executeAnalyzer() },
            onScoreLogClick = { executeScoreLog() },
            onChuniBookmarkletClick = { executeChuniBookmarklet() },
            onSelectiveScreenshotClick = { startSelectiveScreenshot() },
            onOverPrintClick = { executeOverPrint() },
            onDaydreamCalcClick = { showDaydreamCalculator() }
        )
        binding.buttonViewPager.adapter = adapter
        updatePageIndicator(0)
        binding.buttonViewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                updatePageIndicator(position)
            }
        })

        // 親密度テーブル設定
        intimacyAdapter = IntimacyAdapter(emptyList())
        binding.rvIntimacyTable.layoutManager = LinearLayoutManager(this)
        binding.rvIntimacyTable.adapter = intimacyAdapter

        // 保存された親密度データの読み込み
        loadSavedIntimacyData()

        binding.btnResetIntimacy.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("親密度データのリセット")
                .setMessage("保存されている親密度データをリセットしますか？")
                .setPositiveButton("リセット") { _, _ -> resetIntimacyData() }
                .setNegativeButton("キャンセル", null)
                .show()
        }

        binding.swipeRefreshLayout.setOnRefreshListener {
            vibratePhone()
            webView.reload()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_CURRENT_SITE_ID, currentSite.modeId)
        if (::webView.isInitialized) {
            outState.putString(KEY_CURRENT_URL, webView.url)
        }
        outState.putBoolean(KEY_IS_INTIMACY_VISIBLE, binding.pageIntimacy.isVisible)
        outState.putBoolean(KEY_AUTH_CLEARED, isAuthCleared)
    }

    private fun updatePageIndicator(position: Int) {
        val total = 3
        val indicator = (0 until total).joinToString(" ") { index ->
            if (index == position) "●" else "○"
        }
        binding.tvButtonPageIndicator.text = indicator
    }

    private fun siteTitle(site: NetSite): String = when (site) {
        NetSite.ONGEKI -> getString(R.string.menu_ongeki)
        NetSite.MAIMAI -> getString(R.string.menu_maimai)
        NetSite.CHUNITHM -> getString(R.string.menu_chunithm)
    }

    private fun siteNavId(site: NetSite): Int = when (site) {
        NetSite.ONGEKI -> R.id.nav_ongeki
        NetSite.MAIMAI -> R.id.nav_maimai
        NetSite.CHUNITHM -> R.id.nav_chunithm
    }

    private fun switchToSite(site: NetSite, forceReload: Boolean = false) {
        val shouldReload = forceReload || currentSite != site || webView.url.isNullOrBlank()
        currentSite = site
        if (shouldReload) {
            Log.d(TAG, "Switching to $site (Reload)")
            webView.stopLoading()
            webView.loadUrl(site.homeUrl)
        } else {
            Log.d(TAG, "Showing $site (Keep state)")
        }
        switchPage(isHome = true, title = siteTitle(site))
        binding.navigationView.setCheckedItem(siteNavId(site))
    }

    private fun loadInitialOrRestoredWebView() {
        val defaultMode = credentialManager.getDefaultWebView()
        lastDefaultWebViewMode = defaultMode
        val restoreUrl = pendingRestoreUrl
        pendingRestoreUrl = null
        val restoreIntimacy = pendingRestoreIntimacy
        pendingRestoreIntimacy = false

        if (!restoreUrl.isNullOrBlank() && NetSite.isHttpsUrl(restoreUrl)) {
            val detectedSite = NetSite.fromUrl(restoreUrl) ?: currentSite
            currentSite = detectedSite
            if (!restoreIntimacy) {
                switchPage(isHome = true, title = siteTitle(detectedSite))
                binding.navigationView.setCheckedItem(siteNavId(detectedSite))
            }
            webView.post {
                webView.loadUrl(restoreUrl)
            }
        } else {
            loadDefaultWebView()
        }
    }

    private fun vibratePhone() {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vibratorManager = getSystemService(VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vibratorManager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator?.hasVibrator() == true) {
                vibrator.vibrate(VibrationEffect.createOneShot(50, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to vibrate", e)
        }
    }

    private fun loadDefaultWebView() {
        val defaultMode = credentialManager.getDefaultWebView()
        val targetSite = NetSite.fromModeId(defaultMode)
        Log.d(TAG, "loadDefaultWebView: mode=$defaultMode, site=$targetSite")
        lastDefaultWebViewMode = defaultMode
        currentSite = targetSite

        webView.post {
            switchPage(isHome = true, title = siteTitle(targetSite))
            webView.stopLoading()
            webView.loadUrl(targetSite.homeUrl)
            binding.navigationView.setCheckedItem(siteNavId(targetSite))
        }
    }

    override fun onStart() {
        super.onStart()
        if (credentialManager.isBiometricEnabled() && !isAuthCleared && !isAuthPromptShowing) {
            showBiometricPrompt()
        }
    }

    override fun onResume() {
        super.onResume()
        if (::webView.isInitialized) {
            webView.onResume()
        }
        if (isAuthCleared) {
            val currentMode = credentialManager.getDefaultWebView()
            if (lastDefaultWebViewMode != -1 && lastDefaultWebViewMode != currentMode) {
                loadDefaultWebView()
            }
            loadSavedIntimacyData()
        }
    }

    override fun onPause() {
        if (::webView.isInitialized) {
            webView.onPause()
        }
        flushCookiesSafely()
        super.onPause()
    }

    override fun onDestroy() {
        updateManager?.cancel()
        updateManager = null
        ioScope.cancel()
        daydreamDialog?.dismiss()
        daydreamDialog = null
        daydreamDialogBinding = null
        imagePreviewDialog?.dismiss()
        imagePreviewDialog = null
        previewImageBitmaps.clear()
        imagePagerAdapter = null
        destroyAllPopupWebViews()
        if (::webView.isInitialized) {
            destroyWebView(webView)
        }
        super.onDestroy()
    }

    private fun flushCookiesSafely() {
        try {
            CookieManager.getInstance().flush()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to flush cookies", e)
        }
    }

    private fun showBiometricPrompt() {
        val biometricManager = BiometricManager.from(this)
        val authenticators =
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (biometricManager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            isAuthCleared = true
            binding.root.visibility = View.VISIBLE
            loadInitialOrRestoredWebView()
            return
        }

        isAuthPromptShowing = true
        val executor = ContextCompat.getMainExecutor(this)
        val biometricPrompt = BiometricPrompt(this, executor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                isAuthCleared = true
                isAuthPromptShowing = false
                binding.root.visibility = View.VISIBLE
                showToast("認証に成功しました")
                loadInitialOrRestoredWebView()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                super.onAuthenticationError(errorCode, errString)
                isAuthPromptShowing = false
                if (errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                    errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON
                ) {
                    finish()
                } else if (!isFinishing && !isDestroyed) {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("認証エラー")
                        .setMessage("認証できませんでした: $errString")
                        .setCancelable(false)
                        .setPositiveButton("再試行") { _, _ -> showBiometricPrompt() }
                        .setNegativeButton("終了") { _, _ -> finish() }
                        .show()
                }
            }
        })

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("生体認証")
            .setSubtitle("アプリを利用するために認証してください")
            .setAllowedAuthenticators(authenticators)
            .build()

        biometricPrompt.authenticate(promptInfo)
    }

    private fun switchPage(isHome: Boolean, title: String = "メイン(WebView)") {
        Log.d(TAG, "switchPage: isHome=$isHome, title=$title")
        if (isHome) {
            binding.pageHome.visibility = View.VISIBLE
            binding.pageIntimacy.visibility = View.GONE
            supportActionBar?.title = title
        } else {
            binding.pageHome.visibility = View.GONE
            binding.pageIntimacy.visibility = View.VISIBLE
            supportActionBar?.title = getString(R.string.menu_intimacy)
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.options_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_home -> {
                switchToSite(currentSite, forceReload = true)
                true
            }
            R.id.action_forward -> {
                if (webView.canGoForward()) {
                    webView.goForward()
                } else {
                    showToast("進むページがありません")
                }
                true
            }
            R.id.action_reload -> {
                if (binding.pageIntimacy.isVisible) {
                    loadSavedIntimacyData()
                } else {
                    webView.reload()
                }
                true
            }
            R.id.action_settings -> {
                startActivity(Intent(this, SettingsActivity::class.java))
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun initWebView(target: WebView) {
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(target, true)

        val defaultUa = try {
            WebSettings.getDefaultUserAgent(this).replace("; wv", "")
        } catch (_: Exception) {
            FALLBACK_USER_AGENT
        }

        target.settings.apply {
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            userAgentString = defaultUa
        }
        target.isLongClickable = true
        target.webViewClient = myWebViewClient
        target.webChromeClient = myWebChromeClient
        target.addJavascriptInterface(WebAppInterface(this), "AndroidBridge")
        target.setBackgroundColor(Color.WHITE)
    }

    private fun recreateWebView(urlToLoad: String) {
        val oldWebView = webView
        val parent = binding.swipeRefreshLayout
        parent.removeView(oldWebView)
        destroyWebView(oldWebView)

        val newWebView = WebView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        initWebView(newWebView)
        parent.addView(newWebView)
        webView = newWebView
        parent.setOnChildScrollUpCallback { _, _ -> webView.scrollY > 0 }
        newWebView.loadUrl(urlToLoad)
    }

    private fun destroyWebView(target: WebView) {
        try {
            target.stopLoading()
            target.removeJavascriptInterface("AndroidBridge")
            target.webChromeClient = null
            target.webViewClient = WebViewClient()
            (target.parent as? ViewGroup)?.removeView(target)
            target.clearHistory()
            target.removeAllViews()
            target.destroy()
        } catch (e: Exception) {
            Log.w(TAG, "Error destroying WebView", e)
        }
    }

    private fun destroyAllPopupWebViews() {
        val copy = popupWebViews.toList()
        popupWebViews.clear()
        copy.forEach { popup ->
            try {
                popup.stopLoading()
                popup.webChromeClient = null
                popup.webViewClient = WebViewClient()
                popup.destroy()
            } catch (e: Exception) {
                Log.w(TAG, "Error destroying popup WebView", e)
            }
        }
    }

    private fun removePopupWebView(popup: WebView) {
        if (popupWebViews.remove(popup)) {
            try {
                popup.stopLoading()
                popup.webChromeClient = null
                popup.webViewClient = WebViewClient()
                popup.destroy()
            } catch (e: Exception) {
                Log.w(TAG, "Error removing popup WebView", e)
            }
        }
    }

    // 💡 親密度データをUIに反映
    fun updateIntimacyDrawer(data: OverPrintData) {
        val json = Gson().toJson(data)
        credentialManager.saveIntimacyData(json)

        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            binding.tvItemsHeld.text = getString(
                R.string.items_held_format,
                data.item_big,
                data.item_mid,
                data.item_small
            )
            binding.tvMoney.text = getString(R.string.money_held_format, data.money_data)
            val goal = credentialManager.getIntimacyGoal()
            intimacyAdapter.updateData(
                data.friendly_data,
                goal,
                data.item_big,
                data.item_mid,
                data.item_small
            )
        }
    }

    private fun loadSavedIntimacyData() {
        val json = credentialManager.getIntimacyData()
        if (json.isNotEmpty()) {
            try {
                val data = Gson().fromJson(json, OverPrintData::class.java) ?: return
                binding.tvItemsHeld.text = getString(
                    R.string.items_held_format,
                    data.item_big,
                    data.item_mid,
                    data.item_small
                )
                binding.tvMoney.text = getString(R.string.money_held_format, data.money_data)
                val goal = credentialManager.getIntimacyGoal()
                intimacyAdapter.updateData(
                    data.friendly_data,
                    goal,
                    data.item_big,
                    data.item_mid,
                    data.item_small
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load saved intimacy data", e)
            }
        }
    }

    private fun resetIntimacyData() {
        credentialManager.saveIntimacyData("")
        binding.tvItemsHeld.text = getString(R.string.items_held_format, 0, 0, 0)
        binding.tvMoney.text = getString(R.string.money_held_format, "0")
        intimacyAdapter.updateData(emptyList())
        showToast("親密度データをリセットしました")
    }

    // 💡 ページを切り替える
    fun openIntimacyPage() {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            switchPage(isHome = false)
            binding.navigationView.setCheckedItem(R.id.nav_intimacy)
        }
    }

    @SuppressLint("WebViewClientOnReceivedSslError")
    private val myWebViewClient = object : WebViewClient() {
        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            super.onPageStarted(view, url, favicon)
            binding.webProgressBar.isVisible = true
            binding.webProgressBar.progress = 10
        }

        override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
            val url = error?.url ?: ""
            Log.e(TAG, "SSL Error: $error at $url")
            if (NetSite.isTrustedSegaDomain(url)) {
                Log.w(TAG, "Trusting SSL certificate for: $url")
                handler?.proceed()
            } else {
                handler?.cancel()
                binding.swipeRefreshLayout.isRefreshing = false
                binding.webProgressBar.isVisible = false
            }
        }

        override fun onReceivedError(
            view: WebView?,
            request: WebResourceRequest?,
            error: WebResourceError?
        ) {
            super.onReceivedError(view, request, error)
            Log.e(
                TAG,
                "Network Error: ${error?.description} (Code: ${error?.errorCode}) URL: ${request?.url}"
            )
            if (request?.isForMainFrame == true) {
                binding.swipeRefreshLayout.isRefreshing = false
                binding.webProgressBar.isVisible = false
                if (error?.errorCode != ERROR_CANCELLED) {
                    showToast("読み込みエラー: ${error?.description ?: "不明なエラー"}")
                }
            }
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            Log.d(TAG, "Page load finished: $url")
            binding.swipeRefreshLayout.isRefreshing = false
            binding.webProgressBar.isVisible = false
            flushCookiesSafely()

            if (url != null) {
                val detectedSite = NetSite.fromUrl(url)
                if (detectedSite != null && detectedSite != currentSite) {
                    currentSite = detectedSite
                    if (binding.pageHome.isVisible) {
                        supportActionBar?.title = siteTitle(detectedSite)
                        binding.navigationView.setCheckedItem(siteNavId(detectedSite))
                    }
                }
            }

            if (view != null && credentialManager.isCopyPasteEnabled()) {
                val js = loadJsFromAssets("enable_copy_paste.js")
                if (js.isNotEmpty()) {
                    view.evaluateJavascript(js, null)
                }
            }
            if (url != null) {
                handleAutoLogin(url)
            }
        }

        override fun onRenderProcessGone(
            view: WebView?,
            detail: RenderProcessGoneDetail?
        ): Boolean {
            Log.e(TAG, "WebView render process gone (didCrash=${detail?.didCrash()})")
            if (!isFinishing && !isDestroyed) {
                val reloadUrl = currentSite.homeUrl
                recreateWebView(reloadUrl)
                showToast("WebViewを再起動しました")
            }
            return true
        }
    }

    private val myWebChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            super.onProgressChanged(view, newProgress)
            if (newProgress >= 100) {
                binding.webProgressBar.isVisible = false
            } else {
                binding.webProgressBar.isVisible = true
                binding.webProgressBar.progress = newProgress
            }
        }

        @SuppressLint("SetJavaScriptEnabled")
        override fun onCreateWindow(
            v: WebView?,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message?
        ): Boolean {
            val context = v?.context ?: return false
            val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false

            while (popupWebViews.size >= MAX_POPUP_WEBVIEWS) {
                removePopupWebView(popupWebViews.first())
            }

            val newWebView = WebView(context)
            newWebView.settings.javaScriptEnabled = true
            newWebView.webChromeClient = this
            newWebView.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val targetUrl = request?.url?.toString() ?: return false
                    if (targetUrl.startsWith("about:")) {
                        // analyzer.js などの about:blank + document.write() 出力を妨げない
                        return false
                    }
                    if (NetSite.isTrustedSegaDomain(targetUrl)) {
                        webView.loadUrl(targetUrl)
                    } else if (NetSite.isHttpsUrl(targetUrl)) {
                        try {
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)))
                        } catch (_: ActivityNotFoundException) {
                            showToast("外部リンクを開けませんでした")
                        }
                    }
                    view?.let { removePopupWebView(it) }
                    return true
                }
            }
            popupWebViews.add(newWebView)
            transport.webView = newWebView
            resultMsg.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView?) {
            super.onCloseWindow(window)
            window?.let { removePopupWebView(it) }
        }
    }

    private fun handleAutoLogin(url: String) {
        if (!NetSite.isAutoLoginAllowed(url)) return
        val sid = credentialManager.getId()
        val pass = credentialManager.getPassword()
        if (sid.isNotEmpty() && pass.isNotEmpty()) {
            val js = BookmarkletHelper.buildAutoLoginScript(sid, pass)
            webView.evaluateJavascript(js, null)
        }
    }

    fun showToast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun isCurrentUrlOnSite(site: NetSite): Boolean =
        NetSite.fromUrl(webView.url) == site

    private fun executeTally() {
        if (NetSite.fromUrl(webView.url) == null) {
            showToast("オンゲキ / maimai / チュウニズムのプレイ履歴ページで実行してください")
            return
        }
        val js = loadJsFromAssets("on-mai_PlayTally.js")
        if (js.isNotEmpty()) {
            val b64 = Base64.encodeToString(js.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            webView.evaluateJavascript(
                BookmarkletHelper.buildBase64EvalScript(b64, "集計エラー: "),
                null
            )
        }
    }

    private fun executeGetJewels() {
        if (!isCurrentUrlOnSite(NetSite.ONGEKI)) {
            showToast("オンゲキ-NET上で実行してください")
            return
        }
        val js = loadJsFromAssets("get_jewels.js")
        if (js.isNotEmpty()) {
            val b64 = Base64.encodeToString(js.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            webView.evaluateJavascript(
                BookmarkletHelper.buildBase64EvalScript(b64, "ジュエル取得エラー: "),
                null
            )
        }
    }

    private fun executeAnalyzer() {
        if (!isCurrentUrlOnSite(NetSite.MAIMAI)) {
            showToast("maimai でらっくすNET上で実行してください")
            return
        }
        val js = loadJsFromAssets("analyzer.js")
        if (js.isNotEmpty()) {
            webView.evaluateJavascript(js, null)
        }
    }

    private fun executeScoreLog() {
        if (!isCurrentUrlOnSite(NetSite.ONGEKI)) {
            showToast("オンゲキ-NET上で実行してください")
            return
        }
        executeBookmarklet(
            rawJs = credentialManager.getScoreLogJs(),
            emptyMessage = "設定からScoreLogのブックマークレットを登録してください"
        )
    }

    private fun executeChuniBookmarklet() {
        if (!isCurrentUrlOnSite(NetSite.CHUNITHM)) {
            showToast("CHUNITHM-NET上で実行してください")
            return
        }
        executeBookmarklet(
            rawJs = credentialManager.getChuniBookmarkletJs(),
            emptyMessage = "設定からCHUNITHMのブックマークレットを登録してください"
        )
    }

    private fun executeBookmarklet(rawJs: String, emptyMessage: String) {
        val normalized = BookmarkletHelper.normalizeBookmarklet(rawJs)
        if (normalized.isEmpty()) {
            showToast(emptyMessage)
            return
        }
        try {
            val b64 = Base64.encodeToString(normalized.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            val script = BookmarkletHelper.buildBase64EvalScript(b64, "実行エラー: ")
            webView.evaluateJavascript(script, null)
        } catch (e: Exception) {
            Log.e(TAG, "Bookmarklet preparation failed", e)
            showToast("実行準備に失敗しました")
        }
    }

    private fun executeOverPrint() {
        if (!isCurrentUrlOnSite(NetSite.ONGEKI)) {
            showToast("オンゲキ-NET上で実行してください")
            return
        }
        showToast("親密度データを解析中...")
        val js = loadJsFromAssets("intimacy_data.js")
        if (js.isNotEmpty()) {
            webView.evaluateJavascript(js, null)
        }
    }

    private fun loadJsFromAssets(name: String): String = try {
        assets.open(name).bufferedReader(Charsets.UTF_8).use { it.readText() }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to load JS asset: $name", e)
        ""
    }

    private fun checkAndRequestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            NotificationHelper.scheduleDailyReminder(this)
        }
    }

    private fun applySavedColorMode() {
        val mode = when (credentialManager.getColorMode()) {
            1 -> AppCompatDelegate.MODE_NIGHT_NO
            2 -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(mode)
    }

    private fun startSelectiveScreenshot() {
        captureWebView { bmp ->
            if (bmp == null) {
                showToast("画面のキャプチャに失敗しました")
                return@captureWebView
            }
            ioScope.launch {
                val tempFile = File(cacheDir, "temp.png")
                val cropFile = File(cacheDir, "crop.png")
                val written = try {
                    tempFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to write temp screenshot", e)
                    false
                }
                withContext(Dispatchers.Main) {
                    if (isFinishing || isDestroyed) return@withContext
                    if (!written) {
                        showToast("一時画像の保存に失敗しました")
                        return@withContext
                    }
                    val intent = UCrop.of(Uri.fromFile(tempFile), Uri.fromFile(cropFile))
                        .withOptions(UCrop.Options().apply {
                            setToolbarTitle("保存範囲を選択")
                            setFreeStyleCropEnabled(true)
                        })
                        .getIntent(this@MainActivity)
                    cropImageLauncher.launch(intent)
                }
            }
        }
    }

    private fun captureWebView(cb: (Bitmap?) -> Unit) {
        val v = webView
        if (v.width <= 0 || v.height <= 0) {
            cb(null)
            return
        }
        val loc = IntArray(2)
        v.getLocationInWindow(loc)
        val decor = window.decorView
        val right = (loc[0] + v.width).coerceAtMost(decor.width)
        val bottom = (loc[1] + v.height).coerceAtMost(decor.height)
        val rect = Rect(loc[0].coerceAtLeast(0), loc[1].coerceAtLeast(0), right, bottom)
        if (rect.width() <= 0 || rect.height() <= 0) {
            cb(null)
            return
        }
        val bitmap = createBitmap(rect.width(), rect.height(), Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(
                window,
                rect,
                bitmap,
                { status -> cb(if (status == PixelCopy.SUCCESS) bitmap else null) },
                Handler(Looper.getMainLooper())
            )
        } catch (e: Exception) {
            Log.e(TAG, "PixelCopy failed", e)
            cb(null)
        }
    }

    private fun saveBitmapToStorage(bitmap: Bitmap, prefix: String): Boolean {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "${prefix}_${System.currentTimeMillis()}.png")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: return false
        return try {
            val stream = contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("Output stream is null")
            val compressed = stream.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (!compressed) {
                throw IllegalStateException("Bitmap compress returned false")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val completeValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                contentResolver.update(uri, completeValues, null, null)
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save bitmap to Downloads", e)
            try {
                contentResolver.delete(uri, null, null)
            } catch (_: Exception) {
            }
            false
        }
    }

    fun handleGeneratedImage(url: String) {
        if (url.startsWith("blob:")) {
            val escapedUrl = BookmarkletHelper.escapeJsString(url)
            val js = """
                (async function() {
                    try {
                        var b = await fetch('$escapedUrl').then(function(r) { return r.blob(); });
                        var r = new FileReader();
                        r.readAsDataURL(b);
                        r.onloadend = function() {
                            if (window.AndroidBridge && window.AndroidBridge.showPreviewImage) {
                                window.AndroidBridge.showPreviewImage(r.result);
                            }
                        };
                    } catch (e) {
                        if (window.AndroidBridge && window.AndroidBridge.logError) {
                            window.AndroidBridge.logError('blob read error: ' + e.message);
                        }
                    }
                })();
            """.trimIndent()
            webView.evaluateJavascript(js, null)
        } else if (url.startsWith("data:image")) {
            showImagePreviewDialog(url)
        }
    }

    fun showImagePreviewDialog(data: String) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            val bitmap = try {
                val bytes = Base64.decode(data.substringAfter(","), Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to decode preview image", e)
                null
            } ?: return@runOnUiThread

            if (imagePreviewDialog?.isShowing == true) {
                previewImageBitmaps.add(bitmap)
                imagePagerAdapter?.notifyItemInserted(previewImageBitmaps.size - 1)
                return@runOnUiThread
            }
            previewImageBitmaps.clear()
            previewImageBitmaps.add(bitmap)
            val vp = ViewPager2(this).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    (resources.displayMetrics.heightPixels * 0.6).toInt()
                )
                adapter = ImagePagerAdapter(previewImageBitmaps).also { imagePagerAdapter = it }
            }
            imagePreviewDialog = AlertDialog.Builder(this)
                .setTitle("画像プレビュー")
                .setView(vp)
                .setPositiveButton("すべて保存") { _, _ ->
                    val bitmapsToSave = previewImageBitmaps.toList()
                    val prefix = currentSite.filePrefix
                    ioScope.launch {
                        var savedCount = 0
                        bitmapsToSave.forEach { bmp ->
                            if (saveBitmapToStorage(bmp, prefix)) {
                                savedCount++
                            }
                        }
                        withContext(Dispatchers.Main) {
                            if (!isFinishing && !isDestroyed) {
                                val msg = if (savedCount == bitmapsToSave.size && savedCount > 0) {
                                    "${savedCount}件の画像を保存しました"
                                } else {
                                    "保存に成功: ${savedCount}/${bitmapsToSave.size}件"
                                }
                                showToast(msg)
                            }
                        }
                    }
                }
                .setNegativeButton("閉じる", null)
                .setOnDismissListener {
                    previewImageBitmaps.clear()
                    imagePagerAdapter = null
                    imagePreviewDialog = null
                }
                .show()
        }
    }

    private fun showDaydreamCalculator() {
        val dialogBinding = DialogDaydreamCalcBinding.inflate(layoutInflater)
        daydreamDialogBinding = dialogBinding
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.daydream_calc_title)
            .setView(dialogBinding.root)
            .setPositiveButton("閉じる", null)
            .setOnDismissListener {
                daydreamDialogBinding = null
                daydreamDialog = null
            }
            .create()
        daydreamDialog = dialog

        val textWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                calculateDaydream(dialogBinding)
            }
            override fun afterTextChanged(s: Editable?) {}
        }

        dialogBinding.etFairyCount.addTextChangedListener(textWatcher)
        dialogBinding.etCurrentJewels.addTextChangedListener(textWatcher)

        dialogBinding.btnFetchJewels.setOnClickListener {
            executeFetchJewelsForCalc()
        }

        // 初期表示を更新
        calculateDaydream(dialogBinding)
        dialog.show()
    }

    private fun calculateDaydream(dialogBinding: DialogDaydreamCalcBinding) {
        val count = dialogBinding.etFairyCount.text.toString().toIntOrNull() ?: 0
        val currentJewels = dialogBinding.etCurrentJewels.text.toString().toIntOrNull() ?: 0
        val result = DaydreamCalculator.calculate(count, currentJewels)

        dialogBinding.tvResultJewels.text = getString(R.string.result_required_jewels, result.requiredTotal)
        dialogBinding.tvRemainingJewels.text = getString(R.string.result_remaining_jewels, result.remaining)
    }

    fun updateDaydreamJewels(jewels: Int) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            daydreamDialogBinding?.let {
                it.etCurrentJewels.setText(jewels.toString())
                showToast("ジュエル数を更新しました: $jewels")
            }
        }
    }

    private fun executeFetchJewelsForCalc() {
        if (!isCurrentUrlOnSite(NetSite.ONGEKI)) {
            showToast("オンゲキ-NET上で実行してください")
            return
        }
        showToast("ジュエル数を取得中...")
        val js = loadJsFromAssets("dda_jewel_calculation.js")
        if (js.isNotEmpty()) {
            webView.evaluateJavascript(js, null)
        }
    }
}
