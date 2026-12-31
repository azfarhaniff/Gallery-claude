package com.azfar.gallery

import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.azfar.gallery.ui.GalleryScreen
import com.azfar.gallery.ui.GalleryTheme
import com.azfar.gallery.ui.GalleryViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: GalleryViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        setContent { GalleryTheme { GalleryScreen(viewModel) } }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
    }
}
