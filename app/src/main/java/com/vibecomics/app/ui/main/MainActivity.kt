package com.vibecomics.app.ui.main

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.vibecomics.app.R
import com.vibecomics.app.core.Prefs
import com.vibecomics.app.core.Session
import com.vibecomics.app.databinding.ActivityMainBinding
import com.vibecomics.app.ui.lock.LockActivity

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private var currentTag = "library"

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(if (Prefs.theme == "ios") R.style.Theme_VibeIOS else R.style.Theme_VibeGlass)
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        if (savedInstanceState == null) {
            show("library", LibraryFragment())
        } else {
            currentTag = savedInstanceState.getString("tag", "library")
        }

        b.nav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_library -> show("library", LibraryFragment())
                R.id.nav_online -> show("online", OnlineFragment())
                R.id.nav_stats -> show("stats", StatsFragment())
                R.id.nav_settings -> show("settings", SettingsFragment())
            }
            true
        }

        checkLock()
    }

    override fun onResume() {
        super.onResume()
        checkLock()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("tag", currentTag)
    }

    private fun checkLock() {
        if (Session.needsLock()) {
            startActivity(Intent(this, LockActivity::class.java))
        }
    }

    private fun show(tag: String, fragment: Fragment) {
        currentTag = tag
        supportFragmentManager.beginTransaction()
            .replace(R.id.container, fragment, tag)
            .commit()
    }

    fun selectTab(id: Int) {
        b.nav.selectedItemId = id
    }
}
