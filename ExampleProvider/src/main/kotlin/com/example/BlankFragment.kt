package com.example

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.core.widget.TextViewCompat
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.utils.UIHelper.colorFromAttribute

/**
 * A simple [BottomSheetDialogFragment] subclass.
 */
class BlankFragment : BottomSheetDialogFragment() {
    companion object {
        @Volatile var currentResources: Resources? = null
    }

    private val pluginResources: Resources? get() = currentResources

    // Helper function to get a drawable resource by name
    @SuppressLint("DiscouragedApi")
    @Suppress("SameParameterValue")
    private fun getDrawable(name: String): Drawable? {
        val resources = pluginResources ?: return null
        val id = resources.getIdentifier(name, "drawable", BuildConfig.LIBRARY_PACKAGE_NAME).takeIf { it != 0 } ?: return null
        return ResourcesCompat.getDrawable(resources, id, null)
    }

    // Helper function to get a string resource by name
    @SuppressLint("DiscouragedApi")
    @Suppress("SameParameterValue")
    private fun getString(name: String): String? {
        val resources = pluginResources ?: return null
        val id = resources.getIdentifier(name, "string", BuildConfig.LIBRARY_PACKAGE_NAME).takeIf { it != 0 } ?: return null
        return resources.getString(id)
    }

    // Generic findView function to find views by name
    @SuppressLint("DiscouragedApi")
    private fun <T : View> View.findViewByName(name: String): T? {
        val id = pluginResources?.getIdentifier(name, "id", BuildConfig.LIBRARY_PACKAGE_NAME)?.takeIf { it != 0 } ?: return null
        return findViewById(id)
    }

    @SuppressLint("DiscouragedApi")
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        // Inflate the layout for this fragment
        val resources = pluginResources ?: return null
        val layoutId = resources.getIdentifier("fragment_blank", "layout", BuildConfig.LIBRARY_PACKAGE_NAME).takeIf { it != 0 } ?: return null
        return inflater.inflate(resources.getLayout(layoutId), container, false)
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?
    ) {
        super.onViewCreated(view, savedInstanceState)

        // Initialize views
        val imageView: ImageView? = view.findViewByName("imageView")
        val imageView2: ImageView? = view.findViewByName("imageView2")
        val textView: TextView? = view.findViewByName("textView")
        val textView2: TextView? = view.findViewByName("textView2")

        // Set text and styling if the views are found
        textView?.apply {
            text = getString("hello_fragment")
            TextViewCompat.setTextAppearance(this, R.style.ResultInfoText)
        }

        textView2?.text = view.context.resources.getText(R.string.legal_notice_text)

        // Set image resources and tint if the views are found
        imageView?.apply {
            setImageDrawable(getDrawable("ic_android_24dp"))
            imageTintList = ColorStateList.valueOf(ResourcesCompat.getColor(view.context.resources, R.color.white, view.context.theme))
        }

        imageView2?.apply {
            setImageDrawable(getDrawable("ic_android_24dp"))
            imageTintList = ColorStateList.valueOf(view.context.colorFromAttribute(R.attr.white))
        }
    }
}