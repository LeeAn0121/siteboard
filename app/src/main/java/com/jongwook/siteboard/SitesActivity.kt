package com.jongwook.siteboard

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager

class SitesActivity : SiteboardActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window,false)
        setContentView(R.layout.activity_sites)
        val container = findViewById<View>(R.id.siteWorkspaceContainer)
        ViewCompat.setOnApplyWindowInsetsListener(container) { view,insets ->
            view.updatePadding(bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom);insets
        }
        supportFragmentManager.registerFragmentLifecycleCallbacks(object : FragmentManager.FragmentLifecycleCallbacks() {
            override fun onFragmentViewCreated(fm: FragmentManager,f: Fragment,view: View,savedInstanceState: Bundle?) {
                val top = view.findViewById<LinearLayout>(R.id.layoutHeader) ?: return
                val toolbar = top.getChildAt(0) as? LinearLayout ?: return
                toolbar.addView(ImageButton(this@SitesActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(48),dp(48))
                    setImageResource(R.drawable.ic_chevron_right);rotation = 180f
                    imageTintList = ColorStateList.valueOf(AppAppearance.attr(context,R.attr.sbText))
                    val bg = android.util.TypedValue();theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless,bg,true);setBackgroundResource(bg.resourceId)
                    contentDescription = "뒤로";setOnClickListener { finish() }
                },0)
            }
        },false)
        if(savedInstanceState == null) supportFragmentManager.beginTransaction()
            .replace(R.id.siteWorkspaceContainer,ArchiveFragment.newInstance(intent.getStringExtra(MainActivity.EXTRA_ARCHIVE_FILTER))).commitNow()
    }
    private fun dp(value: Int) = (value*resources.displayMetrics.density).toInt()
}
