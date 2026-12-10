package com.stride.rpg

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.stride.rpg.ui.StrideApp
import com.stride.rpg.ui.theme.StrideTheme
import com.stride.rpg.data.HttpStrideRepository
import com.stride.rpg.data.SecureTokenStore

class MainActivity : ComponentActivity() {
    private val viewModel: StrideViewModel by viewModels {
        val repository = HttpStrideRepository(BuildConfig.API_BASE_URL, SecureTokenStore(applicationContext))
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = StrideViewModel(repository, application) as T
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            StrideTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    StrideApp(viewModel = viewModel)
                }
            }
        }
    }
}
