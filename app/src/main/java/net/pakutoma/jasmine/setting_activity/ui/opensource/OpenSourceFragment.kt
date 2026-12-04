package net.pakutoma.jasmine.setting_activity.ui.opensource

import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.MenuHost
import androidx.core.view.MenuProvider
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.navigation.fragment.findNavController
import de.psdev.licensesdialog.LicensesDialog
import de.psdev.licensesdialog.licenses.ApacheSoftwareLicense20
import de.psdev.licensesdialog.licenses.License
import de.psdev.licensesdialog.licenses.MITLicense
import de.psdev.licensesdialog.model.Notice
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.databinding.FragmentOpenSourceBinding
import net.pakutoma.jasmine.setting_activity.other.EsdbLicense
import net.pakutoma.jasmine.setting_activity.other.FineWeb2License
import net.pakutoma.jasmine.setting_activity.other.FineWebLicense
import net.pakutoma.jasmine.setting_activity.other.MozcLicense
import net.pakutoma.jasmine.setting_activity.other.NeologdLicense
import net.pakutoma.jasmine.setting_activity.other.SudachiLicense

class OpenSourceFragment : Fragment() {

    internal data class LicenseSpec(
        val label: String,
        val dialogTitle: String,
        val noticeName: String,
        val url: String,
        val copyright: String,
        val licenseFactory: () -> License,
    )

    private var _binding: FragmentOpenSourceBinding? = null
    private val binding get() = _binding!!

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        (activity as AppCompatActivity).supportActionBar?.apply {
            setDisplayHomeAsUpEnabled(true)
        }
    }

    override fun onResume() {
        super.onResume()
        (activity as AppCompatActivity).supportActionBar?.apply {
            setDisplayHomeAsUpEnabled(true)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentOpenSourceBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupToolbarAndMenu()

        val specs = buildLicenseSpecs()
        val arrayAdapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_list_item_1,
            specs.map { it.label }
        )
        binding.openSourceLicenseList.apply {
            adapter = arrayAdapter
            setOnItemClickListener { _, _, position, _ ->
                val spec = specs[position]
                showLicenseDialog(
                    title = spec.dialogTitle,
                    notice = Notice(
                        spec.noticeName,
                        spec.url,
                        spec.copyright,
                        spec.licenseFactory()
                    )
                )
            }
        }
    }

    private fun showLicenseDialog(title: String, notice: Notice) {
        LicensesDialog.Builder(requireContext())
            .setTitle(title)
            .setNotices(notice)
            .build()
            .show()
    }

    private fun setupToolbarAndMenu() {
        (activity as? AppCompatActivity)?.supportActionBar?.apply {
            title = getString(R.string.open_sorce_title)
            setDisplayHomeAsUpEnabled(true)
        }

        val menuHost: MenuHost = requireActivity()
        menuHost.addMenuProvider(object : MenuProvider {
            override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) = Unit

            override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
                return when (menuItem.itemId) {
                    android.R.id.home -> {
                        findNavController().popBackStack()
                        true
                    }

                    else -> false
                }
            }
        }, viewLifecycleOwner, Lifecycle.State.RESUMED)
    }

    companion object {
        internal fun buildLicenseSpecs(): List<LicenseSpec> {
            val specs = mutableListOf<LicenseSpec>()

            // Upstream fork
            specs += LicenseSpec(
                label = "Sumire Japanese Keyboard",
                dialogTitle = "MIT License",
                noticeName = "Sumire Japanese Keyboard",
                url = "https://github.com/kazumaproject/japanesekeyboard",
                copyright = "Copyright (c) 2024 Kazuma Naka",
                licenseFactory = { MITLicense() },
            )

            // AndroidX libraries (Apache 2.0)
            val androidxLibraries = listOf(
                "androidx.core:core-ktx",
                "androidx.appcompat:appcompat",
                "androidx.constraintlayout:constraintlayout",
                "androidx.fragment:fragment-ktx",
                "androidx.preference:preference-ktx",
                "androidx.lifecycle:lifecycle-viewmodel-ktx",
                "androidx.lifecycle:lifecycle-runtime-ktx",
                "androidx.lifecycle:lifecycle-livedata-ktx",
                "androidx.navigation:navigation-fragment-ktx",
                "androidx.navigation:navigation-ui-ktx",
                "androidx.room:room-runtime",
                "androidx.room:room-ktx",
                "androidx.hilt:hilt-navigation-fragment",
                "androidx.emoji2:emoji2",
                "androidx.window:window",
                "androidx.profileinstaller:profileinstaller",
                "androidx.recyclerview:recyclerview",
                "androidx.paging:paging-runtime-ktx",
            )
            androidxLibraries.forEach { name ->
                specs += LicenseSpec(
                    label = name,
                    dialogTitle = "Apache License 2.0",
                    noticeName = name,
                    url = "https://developer.android.com/jetpack/androidx",
                    copyright = "Copyright The Android Open Source Project",
                    licenseFactory = { ApacheSoftwareLicense20() },
                )
            }

            // Google libraries (Apache 2.0)
            specs += LicenseSpec(
                label = "com.google.android.material:material",
                dialogTitle = "Apache License 2.0",
                noticeName = "com.google.android.material:material",
                url = "https://github.com/material-components/material-components-android",
                copyright = "Copyright Google Inc.",
                licenseFactory = { ApacheSoftwareLicense20() },
            )
            specs += LicenseSpec(
                label = "com.google.android.flexbox:flexbox",
                dialogTitle = "Apache License 2.0",
                noticeName = "com.google.android.flexbox:flexbox",
                url = "https://github.com/google/flexbox-layout",
                copyright = "Copyright 2016 Google Inc.",
                licenseFactory = { ApacheSoftwareLicense20() },
            )
            specs += LicenseSpec(
                label = "com.google.dagger:hilt-android",
                dialogTitle = "Apache License 2.0",
                noticeName = "com.google.dagger:hilt-android",
                url = "https://github.com/google/dagger",
                copyright = "Copyright The Dagger Authors",
                licenseFactory = { ApacheSoftwareLicense20() },
            )
            specs += LicenseSpec(
                label = "com.google.code.gson:gson",
                dialogTitle = "Apache License 2.0",
                noticeName = "com.google.code.gson:gson",
                url = "https://github.com/google/gson",
                copyright = "Copyright 2008 Google Inc.",
                licenseFactory = { ApacheSoftwareLicense20() },
            )

            // Kotlin Coroutines (Apache 2.0)
            listOf(
                "org.jetbrains.kotlinx:kotlinx-coroutines-core",
                "org.jetbrains.kotlinx:kotlinx-coroutines-android",
            ).forEach { name ->
                specs += LicenseSpec(
                    label = name,
                    dialogTitle = "Apache License 2.0",
                    noticeName = name,
                    url = "https://github.com/Kotlin/kotlinx.coroutines",
                    copyright = "Copyright 2000-2024 JetBrains s.r.o. and Kotlin Programming Language contributors",
                    licenseFactory = { ApacheSoftwareLicense20() },
                )
            }

            // Other third-party libraries
            specs += LicenseSpec(
                label = "com.jakewharton.timber:timber",
                dialogTitle = "Apache License 2.0",
                noticeName = "com.jakewharton.timber:timber",
                url = "https://github.com/JakeWharton/timber",
                copyright = "Copyright 2013 Jake Wharton",
                licenseFactory = { ApacheSoftwareLicense20() },
            )
            specs += LicenseSpec(
                label = "de.psdev.licensesdialog:licensesdialog",
                dialogTitle = "Apache License 2.0",
                noticeName = "de.psdev.licensesdialog:licensesdialog",
                url = "https://github.com/PSDev/LicensesDialog",
                copyright = "Copyright 2013-2017 Philip Schiffer",
                licenseFactory = { ApacheSoftwareLicense20() },
            )
            listOf(
                "com.afollestad.material-dialogs:core:3.3.0",
                "com.afollestad.material-dialogs:color:3.3.0",
            ).forEach { name ->
                specs += LicenseSpec(
                    label = name,
                    dialogTitle = "Apache License 2.0",
                    noticeName = name,
                    url = "https://github.com/afollestad/material-dialogs",
                    copyright = "Copyright 2018 Aidan Follestad",
                    licenseFactory = { ApacheSoftwareLicense20() },
                )
            }
            specs += LicenseSpec(
                label = "com.github.MasayukiSuda:BubbleLayout",
                dialogTitle = "MIT License",
                noticeName = "com.github.MasayukiSuda:BubbleLayout",
                url = "https://github.com/MasayukiSuda/BubbleLayout",
                copyright = "Copyright 2016 MasayukiSuda",
                licenseFactory = { MITLicense() },
            )

            // Dictionaries and corpora
            specs += LicenseSpec(
                label = "Mozc",
                dialogTitle = "Copyright 2010-2021, Google Inc.",
                noticeName = "Mozc (system dictionaries and segmenter rules)",
                url = "https://github.com/google/mozc",
                copyright = "Copyright 2010-2021, Google Inc.",
                licenseFactory = { MozcLicense() },
            )
            specs += LicenseSpec(
                label = "SudachiDict",
                dialogTitle = "SudachiDict",
                noticeName = "SudachiDict",
                url = "https://github.com/WorksApplications/SudachiDict",
                copyright = "Copyright (c) 2017-2026 Works Applications Co., Ltd.",
                licenseFactory = { SudachiLicense() },
            )
            specs += LicenseSpec(
                label = "mecab-ipadic-neologd",
                dialogTitle = "mecab-ipadic-neologd",
                noticeName = "mecab-ipadic-neologd",
                url = "https://github.com/neologd/mecab-ipadic-neologd/blob/master/COPYING",
                copyright = "Copyright (C) 2015-2019 Toshinori Sato (@overlast)",
                licenseFactory = { NeologdLicense() },
            )
            specs += LicenseSpec(
                label = "English Speller Database (ESDB)",
                dialogTitle = "English Speller Database (ESDB)",
                noticeName = "English Speller Database (ESDB)",
                url = "https://wordlist.aspell.net/",
                copyright = "Copyright 2000-2026 by Kevin Atkinson",
                licenseFactory = { EsdbLicense() },
            )
            specs += LicenseSpec(
                label = "FineWeb English Corpus",
                dialogTitle = "FineWeb English Corpus",
                noticeName = "FineWeb English Corpus",
                url = "https://huggingface.co/datasets/HuggingFaceFW/fineweb",
                copyright = "HuggingFaceFW (ODC-By 1.0)",
                licenseFactory = { FineWebLicense() },
            )
            specs += LicenseSpec(
                label = "FineWeb-2 Japanese Corpus",
                dialogTitle = "FineWeb-2 Japanese Corpus",
                noticeName = "FineWeb-2 Japanese Corpus",
                url = "https://huggingface.co/datasets/HuggingFaceFW/fineweb-2",
                copyright = "HuggingFaceFW (ODC-By 1.0)",
                licenseFactory = { FineWeb2License() },
            )

            return specs
        }
    }
}
