package com.jongwook.siteboard

import android.os.Bundle
import android.content.Intent
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import com.jongwook.siteboard.databinding.ActivityMainBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : SiteboardActivity() {
    private var web: WebWorkspace? = null
    private lateinit var binding: ActivityMainBinding
    private lateinit var db: AppDatabase

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DriveBackupWorker.schedule(applicationContext)
        // Edge-to-edge: 콘텐츠가 시스템바 뒤까지 확장, 각 화면이 직접 insets 처리
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        SiteboardWidgetManager.refreshAll(applicationContext)

        // 하단 네비게이션 바 패딩 처리
        ViewCompat.setOnApplyWindowInsetsListener(binding.bottomNavigationView) { v, insets ->
            val navBar = insets.getInsets(WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.ime())
            v.updatePadding(bottom = navBar.bottom + (4 * resources.displayMetrics.density).toInt())
            insets
        }

        db = AppDatabase.getDatabase(this)
        lifecycleScope.launch(Dispatchers.IO) {
            AppDatabase.ensureBackupExists(applicationContext)
        }

        if (!intent.getBooleanExtra("classic_workspace", false)) {
            supportFragmentManager.fragments.toList().forEach { supportFragmentManager.beginTransaction().remove(it).commitNow() }
            binding.bottomNavigationView.visibility = android.view.View.GONE
            val browser = android.webkit.WebView(this)
            binding.mainContainer.addView(browser)
            ViewCompat.setOnApplyWindowInsetsListener(binding.root) { root, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
                root.setPadding(bars.left,bars.top,bars.right,bars.bottom)
                insets
            }
            val route = savedInstanceState?.getString("web_route") ?: webRoute(intent)
            web = WebWorkspace(this,browser).also { it.start(route) }
            onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    web?.back()
                }
            })
            if (savedInstanceState == null) openWidgetFilter(intent)
            return
        }
        configureNavigation()
        // Stable tab instances preserve search, scroll and menu position.
        binding.bottomNavigationView.setOnItemSelectedListener { item ->
            showTab(item.itemId)
            true
        }
        binding.bottomNavigationView.setOnItemReselectedListener { }
        val selectedTab = savedInstanceState?.getInt(STATE_SELECTED_TAB)
            ?.takeIf { binding.bottomNavigationView.menu.findItem(it) != null }
            ?: menuIdForTab(intent.getStringExtra(EXTRA_OPEN_TAB))
        showTab(selectedTab, if (savedInstanceState == null && selectedTab == R.id.nav_sites) intent.getStringExtra(EXTRA_ARCHIVE_FILTER) else null)
        binding.bottomNavigationView.selectedItemId = selectedTab
        if (savedInstanceState == null && intent.getStringExtra(EXTRA_OPEN_TAB) == TAB_ARCHIVE && binding.bottomNavigationView.menu.findItem(R.id.nav_sites) == null) {
            startActivity(Intent(this,SitesActivity::class.java).putExtra(EXTRA_ARCHIVE_FILTER,intent.getStringExtra(EXTRA_ARCHIVE_FILTER)))
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web?.let { outState.putString("web_route", it.route()) }
        outState.putInt(STATE_SELECTED_TAB, binding.bottomNavigationView.selectedItemId)
    }

    override fun onStop() {
        super.onStop()
        // 앱이 백그라운드로 전환될 때마다 Downloads에 로컬 백업 저장
        Thread { AppDatabase.backupToDownloads(applicationContext) }.start()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (web != null && intent.hasExtra(EXTRA_OPEN_TAB)) {
            binding.mainContainer.getChildAt(0).let { it as android.webkit.WebView }
                .evaluateJavascript("location.replace('#${webRoute(intent)}')", null)
            openWidgetFilter(intent)
        } else if (intent.hasExtra(EXTRA_OPEN_TAB)) openTabFromIntent(intent)
    }

    private fun webRoute(intent: Intent) = when(intent.getStringExtra(EXTRA_OPEN_TAB)) {
        TAB_ARCHIVE -> "sites"
        TAB_SETTINGS -> "settings"
        else -> "home"
    }

    private fun openWidgetFilter(intent: Intent) {
        if (intent.getStringExtra(EXTRA_OPEN_TAB) == TAB_ARCHIVE && intent.hasExtra(EXTRA_ARCHIVE_FILTER))
            startActivity(Intent(this,SitesActivity::class.java).putExtra(EXTRA_ARCHIVE_FILTER,intent.getStringExtra(EXTRA_ARCHIVE_FILTER)))
    }

    internal fun openClassic(tab: String) {
        startActivity(Intent(this,MainActivity::class.java).putExtra("classic_workspace",true).putExtra(EXTRA_OPEN_TAB,tab))
    }

    override fun onDestroy() {
        web?.let { binding.mainContainer.removeAllViews(); it.dispose() }
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        web?.resume()
    }

    private fun showTab(menuId: Int, archiveFilter: String? = null) {
        androidx.core.view.WindowInsetsControllerCompat(window, binding.root)
            .hide(WindowInsetsCompat.Type.ime())
        val tag = "main_tab_$menuId"
        var existing = supportFragmentManager.findFragmentByTag(tag)
        val matchesDestination = when (menuId) {
            R.id.nav_home -> existing is ConceptHomeFragment
            R.id.nav_sites -> existing is ArchiveFragment
            R.id.nav_settings -> existing is SettingsFragment
            else -> existing is HomeFragment
        }
        if (existing != null && !matchesDestination) {
            supportFragmentManager.beginTransaction().remove(existing).commitNow()
            existing = null
        }
        val target = existing ?: when (menuId) {
            R.id.nav_home -> ConceptHomeFragment()
            R.id.nav_sites -> ArchiveFragment.newInstance(archiveFilter)
            R.id.nav_settings -> SettingsFragment()
            else -> HomeFragment()
        }
        supportFragmentManager.beginTransaction().apply {
            supportFragmentManager.fragments.filter { it != target }.forEach { fragment ->
                hide(fragment)
                setMaxLifecycle(fragment, Lifecycle.State.STARTED)
            }
            if (existing == null) add(R.id.mainContainer, target, tag) else show(target)
            setMaxLifecycle(target, Lifecycle.State.RESUMED)
        }.commitNow()
    }

    private fun configureNavigation() {
        val menu = binding.bottomNavigationView.menu
        menu.clear()
        fun add(id: Int, title: String, icon: Int) { menu.add(0,id,menu.size(),title).setIcon(icon) }
        when(AppAppearance.current(this)) {
            AppearanceMode.NOTEBOOK -> {
                add(R.id.nav_home,"현장",R.drawable.ic_folder_outline)
                add(R.id.nav_archive,"기록",R.drawable.ic_board_outline)
            }
            AppearanceMode.JOURNAL -> {
                add(R.id.nav_home,"사진",R.drawable.ic_image_outline)
                add(R.id.nav_sites,"현장",R.drawable.ic_folder_outline)
            }
            AppearanceMode.INSPECTION -> {
                add(R.id.nav_home,"오늘",R.drawable.ic_calendar_outline)
                add(R.id.nav_sites,"현장",R.drawable.ic_folder_outline)
                add(R.id.nav_archive,"기록",R.drawable.ic_board_outline)
            }
        }
        if (intent.getStringExtra(EXTRA_OPEN_TAB) == "records" && menu.findItem(R.id.nav_archive) == null)
            add(R.id.nav_archive,"기록",R.drawable.ic_board_outline)
        add(R.id.nav_settings,"설정",R.drawable.ic_settings_outline)
    }

    fun openRecords() {
        binding.bottomNavigationView.selectedItemId = if(binding.bottomNavigationView.menu.findItem(R.id.nav_archive) != null) R.id.nav_archive else R.id.nav_home
    }
    fun openSettings() { binding.bottomNavigationView.selectedItemId = R.id.nav_settings }

    private fun openTabFromIntent(intent: Intent?) {
        val tab = intent?.getStringExtra(EXTRA_OPEN_TAB)
        if(tab == TAB_ARCHIVE && binding.bottomNavigationView.menu.findItem(R.id.nav_sites) == null) {
            startActivity(Intent(this,SitesActivity::class.java).putExtra(EXTRA_ARCHIVE_FILTER,intent?.getStringExtra(EXTRA_ARCHIVE_FILTER)))
            return
        }
        val menuId = menuIdForTab(tab)
        val filter = intent?.getStringExtra(EXTRA_ARCHIVE_FILTER)
        if (menuId == R.id.nav_sites && filter != null) {
            supportFragmentManager.findFragmentByTag("main_tab_$menuId")?.let {
                supportFragmentManager.beginTransaction().remove(it).commitNow()
            }
        }
        showTab(menuId,filter)
        binding.bottomNavigationView.selectedItemId = menuId
    }

    private fun menuIdForTab(tab: String?): Int = when(tab) {
        TAB_ARCHIVE -> if(binding.bottomNavigationView.menu.findItem(R.id.nav_sites) != null) R.id.nav_sites else R.id.nav_home
        "records" -> R.id.nav_archive
        TAB_SETTINGS -> R.id.nav_settings
        else -> R.id.nav_home
    }

    companion object {
        private const val STATE_SELECTED_TAB = "selected_tab"
        const val EXTRA_OPEN_TAB = "open_tab"
        const val EXTRA_ARCHIVE_FILTER = "archive_filter"
        const val TAB_HOME = "home"
        const val TAB_ARCHIVE = "archive"
        const val TAB_SETTINGS = "settings"
    }
}
