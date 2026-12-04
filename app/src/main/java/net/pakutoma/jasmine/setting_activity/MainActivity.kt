package net.pakutoma.jasmine.setting_activity

import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.navigation.NavController
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.AppBarConfiguration
import androidx.navigation.ui.setupActionBarWithNavController
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.DynamicColorsOptions
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.databinding.ActivityMainBinding
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject
    lateinit var appPreference: AppPreference
    private lateinit var binding: ActivityMainBinding
    private lateinit var mainNavController: NavController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val seedColor = appPreference.seedColor
        if (seedColor != 0x00000000) {
            val options = DynamicColorsOptions.Builder()
                .setContentBasedSource(seedColor)
                .build()
            DynamicColors.applyToActivityIfAvailable(this, options)
        }
        enableEdgeToEdge()

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        mainNavController = findMainNavController()
        val appBarConfiguration = AppBarConfiguration(
            setOf(R.id.navigation_setting)
        )
        setupActionBarWithNavController(mainNavController, appBarConfiguration)
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onSupportNavigateUp(): Boolean {
        return currentNavController().navigateUp() || super.onSupportNavigateUp()
    }

    private fun handleIntent(intent: Intent?): Boolean {
        val extra = intent?.getStringExtra("openSettingActivity") ?: return false
        val navController = currentNavController()
        return when (extra) {
            "setting_fragment_request" -> {
                navController.popBackStack(R.id.navigation_setting, false)
                true
            }

            "dictionary_fragment_request" -> {
                navController.navigate(R.id.navigation_learn_dictionary)
                true
            }

            else -> false
        }
    }

    private fun currentNavController(): NavController {
        return if (::mainNavController.isInitialized) {
            mainNavController
        } else {
            findMainNavController().also { mainNavController = it }
        }
    }

    private fun findMainNavController(): NavController {
        val navHostFragment = supportFragmentManager
            .findFragmentById(R.id.nav_host_fragment_activity_main) as NavHostFragment
        return navHostFragment.navController
    }
}
