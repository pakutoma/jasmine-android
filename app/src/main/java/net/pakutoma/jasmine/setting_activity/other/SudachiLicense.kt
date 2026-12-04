package net.pakutoma.jasmine.setting_activity.other

import android.content.Context
import de.psdev.licensesdialog.licenses.ApacheSoftwareLicense20
import de.psdev.licensesdialog.licenses.License

class SudachiLicense : License() {
    override fun getName(): String = "SudachiDict License (Apache License 2.0)"

    override fun readSummaryTextFromResources(context: Context?): String =
        """
        SudachiDict (Works Applications Co., Ltd.)
        Copyright (c) 2017-2026 Works Applications Co., Ltd.
        Licensed under the Apache License, Version 2.0.

        Modifications in Jasmine:
        Extracted entries from SudachiDict (small_lex.csv, core_lex.csv, notcore_lex.csv),
        mapped POS tags to Mozc POS IDs, deduplicated against Mozc system dictionaries,
        calibrated entry costs using FineWeb-2, and compiled into binary assets.

        Upstream LEGAL notice:
        - small_lex.csv / matrix.def.zip contain parts of UniDic (Copyright (c) 2011-2013, The UniDic Consortium, BSD-3-Clause).
        - core_lex.csv / notcore_lex.csv contain parts of NEologd (mecab-unidic-neologd, Copyright (C) 2015-2019 Toshinori Sato / @overlast).
        """.trimIndent()

    override fun readFullTextFromResources(context: Context?): String {
        val apacheFull = context?.let { ApacheSoftwareLicense20().readFullTextFromResources(it) }.orEmpty()
        return buildString {
            appendLine(readSummaryTextFromResources(context))
            appendLine()
            appendLine("---")
            appendLine()
            appendLine("UniDic License (BSD 3-Clause License):")
            appendLine("Copyright (c) 2011-2013, The UniDic Consortium. All rights reserved.")
            appendLine("https://unidic.ninjal.ac.jp/")
            appendLine()
            appendLine("Redistribution and use in source and binary forms, with or without")
            appendLine("modification, are permitted provided that the following conditions are met:")
            appendLine(" * Redistributions of source code must retain the above copyright notice,")
            appendLine("   this list of conditions and the following disclaimer.")
            appendLine(" * Redistributions in binary form must reproduce the above copyright notice,")
            appendLine("   this list of conditions and the following disclaimer in the documentation")
            appendLine("   and/or other materials provided with the distribution.")
            appendLine(" * Neither the name of the UniDic Consortium nor the names of its contributors")
            appendLine("   may be used to endorse or promote products derived from this software")
            appendLine("   without specific prior written permission.")
            appendLine()
            appendLine("THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS \"AS IS\"")
            appendLine("AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE")
            appendLine("IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE")
            appendLine("ARE DISCLAIMED.")
            if (apacheFull.isNotBlank()) {
                appendLine()
                appendLine("---")
                appendLine()
                append(apacheFull)
            }
        }
    }

    override fun getVersion(): String = "2.0"

    override fun getUrl(): String = "https://github.com/WorksApplications/SudachiDict"
}
