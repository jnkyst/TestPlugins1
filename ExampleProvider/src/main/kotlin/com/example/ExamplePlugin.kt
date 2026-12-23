package com.example

import android.content.Context
import android.content.ContextWrapper
import androidx.appcompat.app.AppCompatActivity
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class ExamplePlugin : Plugin() {
    override fun load(context: Context) {
        BlankFragment.currentResources = resources
        registerMainAPI(ExampleProvider())

        openSettings = { settingsContext ->
            val activity = activity(settingsContext)
            if (activity != null && !activity.isFinishing && !activity.supportFragmentManager.isStateSaved) {
                BlankFragment().show(activity.supportFragmentManager, "Frag")
            }
        }
    }

    private tailrec fun activity(context: Context?): AppCompatActivity? = when (context) {
        is AppCompatActivity -> context
        is ContextWrapper -> activity(context.baseContext)
        else -> null
    }
}
