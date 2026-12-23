package ru.siriusbiotech.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import ru.siriusbiotech.app.data.AndroidAppRepository

class MainActivity : ComponentActivity() {
    private lateinit var repository: AndroidAppRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
        repository = AndroidAppRepository(applicationContext)
        setContent {
            App(repository)
        }
    }

    override fun onStart() {
        super.onStart()
        if (::repository.isInitialized) {
            repository.setForegroundActive(true)
            repository.stopBackgroundNotifications()
        }
    }

    override fun onStop() {
        super.onStop()
        if (::repository.isInitialized) repository.setForegroundActive(false)
        if (!isChangingConfigurations && ::repository.isInitialized) {
            repository.startBackgroundNotifications()
        }
    }
}
